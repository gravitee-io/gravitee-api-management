/*
 * Copyright © 2015 The Gravitee team (http://gravitee.io)
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.gravitee.gamma.rest.core.observability.filter.model;

import static io.gravitee.gamma.rest.core.observability.filter.model.FilterOperator.CONTAINS;
import static io.gravitee.gamma.rest.core.observability.filter.model.FilterOperator.EQ;
import static io.gravitee.gamma.rest.core.observability.filter.model.FilterOperator.EXISTS;
import static io.gravitee.gamma.rest.core.observability.filter.model.FilterOperator.GTE;
import static io.gravitee.gamma.rest.core.observability.filter.model.FilterOperator.IN;
import static io.gravitee.gamma.rest.core.observability.filter.model.FilterOperator.LTE;
import static io.gravitee.gamma.rest.core.observability.filter.model.FilterOperator.NOT_EXISTS;
import static io.gravitee.gamma.rest.core.observability.filter.model.FilterOperator.STARTS_WITH;

import io.gravitee.gamma.rest.core.observability.filter.model.FilterSpec.EnumValue;
import io.gravitee.gamma.rest.core.observability.filter.model.FilterSpec.Range;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Host-owned filters with a <b>fixed definition</b> that modules cannot extend (unlike
 * {@link ExtensibleFilters}). This is the <b>authoritative unified observability vocabulary</b>
 * (GMA-422): the single source of truth for the canonical filter names, types, operators, and the
 * two discovery axes ({@link Signal} × {@link ApiType}) shared by the logs and analytics surfaces.
 *
 * <p>Names are reconciled across the legacy logs and analytics engines (see GMA-422): e.g. the
 * gateway response time is {@code HTTP_GATEWAY_RESPONSE_TIME} (not the logs-side {@code RESPONSE_TIME})
 * and the MCP method is {@code MCP_PROXY_METHOD} (not {@code MCP_METHOD}).
 *
 * <p>Request-path filtering is <b>two filters, one per signal</b>, because they read two different
 * fields: {@link #HTTP_PATH} is ANALYTICS and reads {@code path-info}, the path after the context path
 * without the query string; {@link #URI} is LOGS and reads {@code uri}, the whole request target. A concrete URI
 * is a poor analytics dimension anyway — the query string splits every path into many buckets. {@link #URI} matches
 * by prefix: in its value {@code *} matches any sequence, {@code ?} any single character and {@code \} escapes the
 * next one. {@link #ENDPOINT} is also a prefix, but a literal one: {@code *}, {@code ?} and {@code \} are ordinary
 * characters. A path or a query matches both the form without a port and the default-port form
 * dynamic routing stores, and a fragment is ignored. A host copied with only the default port also
 * matches the bare host exactly.
 * {@link #HTTP_PATH_MAPPING} is ANALYTICS and reads {@code mapped-path}, the path-mapping template the
 * gateway writes for a request that matched a mapping and passed security: a request that matched none, or was
 * rejected by security (401, 403), has no value.
 *
 * <p>Operators advertised here are restricted to what the v4 analytics/logs engines actually
 * translate today: {@code EQ, IN} for KEYWORD/ENUM and for the identifier-shaped STRING filters
 * ({@link #AUTHZ_SUBJECT_ID}, {@link #AUTHZ_ACTION}, {@link #AUTHZ_RESOURCE_ID}, {@link #AUTHZ_PDP},
 * {@link #AUTHZ_MATCHED_POLICY}, {@link #AUTHZ_POLICY_VERSION}), {@code EQ} for the free-text
 * ones, {@code STARTS_WITH} for {@link #URI} (a wildcard prefix) and {@link #ENDPOINT} (a literal prefix of the
 * backend URI), {@code CONTAINS} where a
 * fragment is the only usable input ({@link #PAYLOAD}, {@link #AUTHZ_REASON}) and
 * {@code EQ, GTE, LTE} for measured NUMBER filters. {@link #ENDPOINT} also offers {@code EXISTS} and
 * {@code NOT_EXISTS}, which take no value, and its prefix is the same clause on logs and on analytics.
 * {@code NOT_IN} is intentionally absent until a translator supports it.
 *
 * <p>{@code signals} reflect what is served today (logs + analytics); traces join in a later lot.
 * The trace explorer keeps its own separate registry, so the signal sets here are unaffected by it.
 *
 * <p>Conceptually host-internal: although the enum is public (the registry, in the infra layer,
 * needs it), modules have no way to contribute to these — the contribution map is keyed by
 * {@link ExtensibleFilters}, and the registry rejects any module filter whose name collides with a
 * host-owned name (see {@link CommonFilters}).
 *
 * @author GraviteeSource Team
 */
public enum StaticFilters {
    // --- Global / cross-cutting ----------------------------------------------------------------
    API("API", FilterType.KEYWORD, Defs.EQ_IN, null, null, Defs.LOGS_ANALYTICS, ApiType.ALL),
    APPLICATION("Application", FilterType.KEYWORD, Defs.EQ_IN, null, null, Defs.LOGS_ANALYTICS, Defs.APP_TYPES),
    PLAN("Plan", FilterType.KEYWORD, Defs.EQ_IN, null, null, Defs.LOGS_ANALYTICS, Defs.APP_TYPES),
    // Every kind a product can front, not HTTP alone: an AI Workspace is a product over LLM APIs, and
    // scoping this to HTTP left the filter unlistable there — its values endpoint answers "filter not
    // found", so the picker on an LLM dashboard came back empty.
    API_PRODUCT("API Product", FilterType.KEYWORD, Defs.EQ_IN, null, null, Defs.LOGS_ANALYTICS, Defs.HTTP_LLM_MCP_A2A),
    GATEWAY("Gateway", FilterType.KEYWORD, Defs.EQ_IN, null, null, Defs.ANALYTICS, Defs.HTTP_CONNECTION_KINDS_EDGE),
    TENANT("Tenant", FilterType.KEYWORD, Defs.EQ_IN, null, null, Defs.LOGS_ANALYTICS, Defs.GATEWAY_TYPES),
    ZONE("Zone", FilterType.KEYWORD, Defs.EQ_IN, null, null, Defs.ANALYTICS, Defs.HTTP_CONNECTION_KINDS_EDGE),

    // Every API kind but not the decision scope: a decision document carries no entrypoint, so the
    // decision search cannot apply this and would refuse it. Exact on both signals: without it, each
    // signal applies the registry's fail-open default; see NO_ENTRYPOINT_VALUE for unattributed requests.
    ENTRYPOINT("Entrypoint", FilterType.KEYWORD, Defs.EQ_IN, null, null, Defs.LOGS_ANALYTICS, ApiType.API_KINDS),

    // --- HTTP -----------------------------------------------------------------------------------
    HTTP_METHOD("HTTP Method", FilterType.ENUM, Defs.EQ_IN, Defs.HTTP_METHODS, null, Defs.LOGS_ANALYTICS, Defs.HTTP_CONNECTION_KINDS),
    HTTP_STATUS(
        "Status Code",
        FilterType.NUMBER,
        Defs.NUMBER_OPS,
        null,
        new Range(100, 599),
        Defs.LOGS_ANALYTICS,
        Defs.HTTP_CONNECTION_KINDS
    ),
    HTTP_STATUS_CODE_GROUP(
        "Status Code Group",
        FilterType.ENUM,
        Defs.EQ_IN,
        Defs.STATUS_CODE_GROUPS,
        null,
        Defs.LOGS_ANALYTICS,
        Defs.HTTP_CONNECTION_KINDS
    ),
    // Two fields, two names, one signal each — see the class javadoc. Advertising one of them on
    // both signals would make the same filter match the path on a dashboard and the full request URI
    // in the logs.
    HTTP_PATH("HTTP Path", FilterType.STRING, Defs.EQ_ONLY, null, null, Defs.ANALYTICS, Defs.HTTP_CONNECTION_KINDS),
    // AuthZ APIs write mapped-path too, but the engine ignores it on the AuthZ decision metrics and empties the operation/search ones.
    HTTP_PATH_MAPPING("Path mapping", FilterType.KEYWORD, Defs.EQ_IN, null, null, Defs.ANALYTICS, Defs.HTTP_CONNECTION_KINDS),
    URI("Request URI", FilterType.STRING, Defs.STARTS_WITH_ONLY, null, null, Defs.LOGS, Defs.HTTP_CONNECTION_KINDS),
    // Absolute backend URI, matched as typed, plus the default-port form. MESSAGE is absent: that connection document does not carry it.
    ENDPOINT("Endpoint", FilterType.STRING, Defs.ENDPOINT_OPS, null, null, Defs.LOGS_ANALYTICS, Defs.HTTP_LLM_MCP_A2A),
    HOST("Host", FilterType.KEYWORD, Defs.EQ_IN, null, null, Defs.ANALYTICS, Defs.HTTP_CONNECTION_KINDS),
    HTTP_GATEWAY_RESPONSE_TIME(
        "Gateway Response Time",
        FilterType.NUMBER,
        Defs.NUMBER_OPS,
        null,
        null,
        Defs.LOGS_ANALYTICS,
        Defs.HTTP_CONNECTION_KINDS
    ),
    HTTP_GATEWAY_LATENCY("Latency", FilterType.NUMBER, Defs.NUMBER_OPS, null, null, Defs.ANALYTICS, Defs.HTTP_CONNECTION_KINDS),
    HTTP_ENDPOINT_RESPONSE_TIME(
        "Endpoint Response Time",
        FilterType.NUMBER,
        Defs.NUMBER_OPS,
        null,
        null,
        Defs.ANALYTICS,
        Defs.HTTP_LLM_MCP_A2A
    ),
    HTTP_REQUEST_CONTENT_LENGTH("Request Size", FilterType.NUMBER, Defs.NUMBER_OPS, null, null, Defs.ANALYTICS, Defs.HTTP_LLM_MCP_A2A),
    HTTP_RESPONSE_CONTENT_LENGTH("Response Size", FilterType.NUMBER, Defs.NUMBER_OPS, null, null, Defs.ANALYTICS, Defs.HTTP_LLM_MCP_A2A),
    GEO_IP_COUNTRY("Country", FilterType.KEYWORD, Defs.EQ_IN, null, null, Defs.ANALYTICS, Defs.HTTP_CONNECTION_KINDS),
    GEO_IP_REGION("Region", FilterType.KEYWORD, Defs.EQ_IN, null, null, Defs.ANALYTICS, Defs.HTTP_CONNECTION_KINDS),
    GEO_IP_CITY("City", FilterType.KEYWORD, Defs.EQ_IN, null, null, Defs.ANALYTICS, Defs.HTTP_CONNECTION_KINDS),
    GEO_IP_CONTINENT("Continent", FilterType.KEYWORD, Defs.EQ_IN, null, null, Defs.ANALYTICS, Defs.HTTP_CONNECTION_KINDS),
    CONSUMER_IP("Consumer IP", FilterType.KEYWORD, Defs.EQ_IN, null, null, Defs.ANALYTICS, Defs.HTTP_CONNECTION_KINDS),
    USER("End user", FilterType.KEYWORD, Defs.EQ_IN, null, null, Defs.LOGS_ANALYTICS, Defs.HTTP_CONNECTION_KINDS),
    HTTP_USER_AGENT_OS_NAME("User Agent OS", FilterType.KEYWORD, Defs.EQ_IN, null, null, Defs.ANALYTICS, Defs.HTTP_CONNECTION_KINDS),
    HTTP_USER_AGENT_DEVICE("User Agent Device", FilterType.KEYWORD, Defs.EQ_IN, null, null, Defs.ANALYTICS, Defs.HTTP_CONNECTION_KINDS),
    // The analytics engine has no error-key dimension; the platform catalog serves it for logs only.
    ERROR_KEY("Error Key", FilterType.KEYWORD, Defs.EQ_IN, null, null, Defs.LOGS, Defs.HTTP_CONNECTION_KINDS_NATIVE),
    REQUEST_ID("Request ID", FilterType.KEYWORD, Defs.EQ_IN, null, null, Defs.LOGS, Defs.REQUEST_BEARING_KINDS),
    TRANSACTION_ID("Transaction ID", FilterType.KEYWORD, Defs.EQ_IN, null, null, Defs.LOGS, Defs.HTTP_CONNECTION_KINDS_NATIVE),
    // MESSAGE is deliberately absent: the connection-level body a payload search reads is never
    // recorded for a Message API — AnalyticsValidationServiceImpl rejects `logging.content.payload`
    // on that api type, only the `message*` flags are accepted. Message bodies live in the nested
    // message logs instead, which this filter does not search.
    PAYLOAD("Payload content", FilterType.STRING, Defs.CONTAINS_ONLY, null, null, Defs.LOGS, Defs.HTTP_LLM_MCP_A2A),

    // --- Authz decisions ------------------------------------------------------------------------
    AUTHZ_DECISION("Decision", FilterType.ENUM, Defs.EQ_IN, Defs.DECISIONS, null, Defs.LOGS_ANALYTICS, Defs.DECISION_RECORDS),
    AUTHZ_SUBJECT_ID("Subject", FilterType.STRING, Defs.EQ_IN, null, null, Defs.LOGS_ANALYTICS, Defs.DECISION_RECORDS),
    AUTHZ_ACTION("Action", FilterType.STRING, Defs.EQ_IN, null, null, Defs.LOGS_ANALYTICS, Defs.DECISION_RECORDS),
    AUTHZ_RESOURCE_ID("Resource", FilterType.STRING, Defs.EQ_IN, null, null, Defs.LOGS_ANALYTICS, Defs.DECISION_RECORDS),
    AUTHZ_CALLER("Caller kind", FilterType.ENUM, Defs.EQ_IN, Defs.AUTHZ_CALLERS, null, Defs.LOGS_ANALYTICS, Defs.DECISION_RECORDS),
    AUTHZ_STATUS("Outcome status", FilterType.ENUM, Defs.EQ_IN, Defs.AUTHZ_STATUSES, null, Defs.LOGS_ANALYTICS, Defs.DECISION_RECORDS),
    AUTHZ_INDETERMINATE_CAUSE(
        "Indeterminate cause",
        FilterType.ENUM,
        Defs.EQ_IN,
        Defs.AUTHZ_INDETERMINATE_CAUSES,
        null,
        Defs.LOGS,
        Defs.DECISION_RECORDS
    ),
    AUTHZ_ERROR_TYPE("Error type", FilterType.ENUM, Defs.EQ_IN, Defs.AUTHZ_ERROR_TYPES, null, Defs.LOGS, Defs.DECISION_RECORDS),
    AUTHZ_OPERATION("Operation", FilterType.ENUM, Defs.EQ_IN, Defs.AUTHZ_OPERATIONS, null, Defs.ANALYTICS, Set.of(ApiType.AUTHZ)),
    AUTHZ_SEARCH_TYPE("Search Type", FilterType.ENUM, Defs.EQ_IN, Defs.AUTHZ_SEARCH_TYPES, null, Defs.ANALYTICS, Set.of(ApiType.AUTHZ)),

    AUTHZ_PDP("PDP Gateway", FilterType.STRING, Defs.EQ_IN, null, null, Defs.LOGS_ANALYTICS, Defs.DECISION_RECORDS),
    AUTHZ_MATCHED_POLICY("Matched policy", FilterType.STRING, Defs.EQ_IN, null, null, Defs.LOGS, Defs.DECISION_RECORDS),
    AUTHZ_POLICY_VERSION("Engine generation", FilterType.STRING, Defs.EQ_IN, null, null, Defs.LOGS, Defs.DECISION_RECORDS),

    AUTHZ_REASON("Reason", FilterType.STRING, Defs.CONTAINS_ONLY, null, null, Defs.LOGS, Defs.DECISION_RECORDS),

    // --- Guardrail decisions ---------------------------------------------------------------------
    GUARDRAIL("Guardrail", FilterType.STRING, Defs.EQ_IN, null, null, Defs.LOGS, Defs.GUARDRAIL_DECISION_RECORDS),
    GUARDRAIL_OUTCOME("Decision", FilterType.ENUM, Defs.EQ_IN, Defs.GUARDRAIL_OUTCOMES, null, Defs.LOGS, Defs.GUARDRAIL_DECISION_RECORDS),
    // One box over what a row shows: the request id, the guardrail policy and its rules, the proxy.
    GUARDRAIL_SEARCH("Search", FilterType.STRING, Defs.CONTAINS_ONLY, null, null, Defs.LOGS, Defs.GUARDRAIL_DECISION_RECORDS),

    // --- LLM ------------------------------------------------------------------------------------
    LLM_PROXY_MODEL("LLM Model", FilterType.KEYWORD, Defs.EQ_IN, null, null, Defs.LOGS_ANALYTICS, Set.of(ApiType.LLM)),
    LLM_PROXY_PROVIDER("LLM Provider", FilterType.KEYWORD, Defs.EQ_IN, null, null, Defs.LOGS_ANALYTICS, Set.of(ApiType.LLM)),

    // --- MCP ------------------------------------------------------------------------------------
    MCP_PROXY_METHOD("MCP Method", FilterType.KEYWORD, Defs.EQ_IN, null, null, Defs.LOGS_ANALYTICS, Set.of(ApiType.MCP)),
    MCP_PROXY_TOOL("MCP Tool", FilterType.KEYWORD, Defs.EQ_IN, null, null, Defs.LOGS_ANALYTICS, Set.of(ApiType.MCP)),
    MCP_PROXY_RESOURCE("MCP Resource", FilterType.KEYWORD, Defs.EQ_IN, null, null, Defs.LOGS_ANALYTICS, Set.of(ApiType.MCP)),
    MCP_PROXY_PROMPT("MCP Prompt", FilterType.KEYWORD, Defs.EQ_IN, null, null, Defs.LOGS_ANALYTICS, Set.of(ApiType.MCP)),

    // --- Message --------------------------------------------------------------------------------
    MESSAGE_OPERATION_TYPE(
        "Operation",
        FilterType.ENUM,
        Defs.EQ_IN,
        Defs.MESSAGE_OPERATIONS,
        null,
        Defs.ANALYTICS,
        Set.of(ApiType.MESSAGE)
    ),
    MESSAGE_CONNECTOR_TYPE("Connector Type", FilterType.KEYWORD, Defs.EQ_IN, null, null, Defs.ANALYTICS, Set.of(ApiType.MESSAGE)),
    MESSAGE_SIZE("Message Size", FilterType.NUMBER, Defs.NUMBER_OPS, null, null, Defs.ANALYTICS, Set.of(ApiType.MESSAGE)),
    MESSAGE_COUNT("Message Count", FilterType.NUMBER, Defs.NUMBER_OPS, null, null, Defs.ANALYTICS, Set.of(ApiType.MESSAGE)),
    MESSAGE_ERROR_COUNT("Errors", FilterType.NUMBER, Defs.NUMBER_OPS, null, null, Defs.ANALYTICS, Set.of(ApiType.MESSAGE)),

    // --- Native (Kafka) -------------------------------------------------------------------------
    NATIVE_CONNECTION_STATUS(
        "Native Connection Status",
        FilterType.ENUM,
        Defs.EQ_IN,
        Defs.NATIVE_CONNECTION_STATUSES,
        null,
        Defs.LOGS_ANALYTICS,
        Set.of(ApiType.NATIVE)
    ),
    /**
     * Derived (never stored in ES): the logs search translates each requested origin into a
     * boolean predicate over the error key + native connection status, mirroring the
     * classification of {@code FailureOriginClassifier}/{@code NativeFailureOriginRules}.
     * LOGS-only until the analytics engine learns the same translation.
     */
    FAILURE_ORIGIN("Failure Origin", FilterType.ENUM, Defs.EQ_IN, Defs.FAILURE_ORIGINS, null, Defs.LOGS, Set.of(ApiType.NATIVE)),
    /**
     * Analytics counterpart of {@link #FAILURE_ORIGIN}: the side the gateway <em>stored</em>, rather
     * than the origin the logs derive from the error key. Two names for one idea is a smell, but the
     * alternative is worse — the analytics engine cannot replay the classification rules inside an
     * aggregation, and advertising the logs' vocabulary over raw values would lie about what is
     * being grouped. They agree in practice: the classifier trusts the stored side first.
     */
    NATIVE_FAILURE_SIDE(
        "Failure Side",
        FilterType.ENUM,
        Defs.EQ_IN,
        Defs.NATIVE_FAILURE_SIDES,
        null,
        Defs.ANALYTICS,
        Set.of(ApiType.NATIVE)
    ),
    /** Kafka {@code client.id} — the only attribution left once a connection fails before authenticating. */
    NATIVE_CLIENT_ID("Kafka Client ID", FilterType.KEYWORD, Defs.EQ_IN, null, null, Defs.LOGS_ANALYTICS, Set.of(ApiType.NATIVE)),
    /**
     * KIP-511 client library name, e.g. {@code librdkafka} or {@code apache-kafka-java}. Answers the
     * fleet question ("who is still on this client?"). {@link #NATIVE_CLIENT_SOFTWARE_VERSION} narrows it
     * further — ordering a version keyword is meaningless, but selecting one is not.
     *
     * <p>Values include the literal {@code unknown} the gateway writes for a client that advertised
     * none — that is a real population to be able to select, not an absence.
     *
     * <p>Served by both signals, like {@link #NATIVE_CLIENT_ID}: the analytics definition now declares
     * the dimension and NativeApiFieldResolver translates it, so an ANALYTICS query filtering on it is
     * evaluated rather than accepted and quietly dropped. Gamma runs the same core engine through
     * ObservabilityAnalyticsDataPortAdapter, so leaving this LOGS-only would have made the same filter
     * work through management-v2 and fail here.
     */
    NATIVE_CLIENT_SOFTWARE_NAME(
        "Kafka Client Library",
        FilterType.KEYWORD,
        Defs.EQ_IN,
        null,
        null,
        Defs.LOGS_ANALYTICS,
        Set.of(ApiType.NATIVE)
    ),
    /**
     * KIP-511 client library version, e.g. {@code 2.6.1}. LOGS-only on purpose: several clients share
     * version numbers, so a version detached from its library identifies nothing and would make a
     * meaningless grouping. Combined with {@link #NATIVE_CLIENT_SOFTWARE_NAME} it answers "who is on
     * librdkafka 1.8", which the library filter alone cannot.
     */
    NATIVE_CLIENT_SOFTWARE_VERSION(
        "Kafka Client Library Version",
        FilterType.KEYWORD,
        Defs.EQ_IN,
        null,
        null,
        Defs.LOGS,
        Set.of(ApiType.NATIVE)
    ),
    /**
     * Authenticated Kafka principal, validated by the broker or by an OAuth2/JWT plan; identifying, like
     * {@link #NATIVE_CLIENT_ID}. It can be personal data: offered only while {@code logging.user.displayed} is on, like
     * {@link #USER}.
     */
    NATIVE_PRINCIPAL("Kafka Principal", FilterType.KEYWORD, Defs.EQ_IN, null, null, Defs.LOGS_ANALYTICS, Set.of(ApiType.NATIVE)),
    /**
     * Dimensions of the Kafka event metrics, ANALYTICS-only: they live in the {@code event-metrics} data
     * stream, which the logs signal does not read. Both are KEYWORD rather than ENUM — a topic name
     * is unbounded, and the set of Kafka protocol operations grows with the protocol. Neither is
     * resolvable from the management database, so the filter bar offers no value suggestions for
     * them until a value lookup over the event-metrics index is wired in; faceting (Top topics, Top
     * operations) works regardless. The values endpoint answers 400 for both; see
     * {@link #withoutValueListing()}.
     */
    NATIVE_TOPIC("Kafka Topic", FilterType.KEYWORD, Defs.EQ_IN, null, null, Defs.ANALYTICS, Set.of(ApiType.NATIVE)),
    NATIVE_OPERATION("Kafka Operation", FilterType.KEYWORD, Defs.EQ_IN, null, null, Defs.ANALYTICS, Set.of(ApiType.NATIVE)),

    // --- Edge -----------------------------------------------------------------------------------
    EDGE_PROVIDER("Edge Provider", FilterType.KEYWORD, Defs.EQ_IN, null, null, Defs.ANALYTICS, Set.of(ApiType.EDGE)),
    EDGE_PROCESS("Edge Process", FilterType.KEYWORD, Defs.EQ_IN, null, null, Defs.ANALYTICS, Set.of(ApiType.EDGE)),
    EDGE_CLIENT("Edge Client", FilterType.KEYWORD, Defs.EQ_IN, null, null, Defs.ANALYTICS, Set.of(ApiType.EDGE)),
    EDGE_TYPE("Edge Type", FilterType.KEYWORD, Defs.EQ_IN, null, null, Defs.ANALYTICS, Set.of(ApiType.EDGE));

    private final String label;
    private final FilterType type;
    private final List<FilterOperator> operators;
    private final List<EnumValue> enumValues;
    private final Range range;
    private final Set<Signal> signals;
    private final Set<ApiType> apiTypes;

    StaticFilters(
        String label,
        FilterType type,
        List<FilterOperator> operators,
        List<EnumValue> enumValues,
        Range range,
        Set<Signal> signals,
        Set<ApiType> apiTypes
    ) {
        this.label = label;
        this.type = type;
        this.operators = operators;
        this.enumValues = enumValues;
        this.range = range;
        this.signals = signals;
        this.apiTypes = apiTypes;
    }

    /** Stable filter name echoed on the wire (the enum constant name). */
    public String filterName() {
        return name();
    }

    /**
     * The spec without catalog flags: the flags of a built-in reading an additional metric come from the platform's
     * key set, set by {@code AdditionalMetricCatalogDomainService#filterCatalog}.
     */
    public FilterSpec toSpec() {
        return new FilterSpec(name(), label, type, operators, enumValues, range, signals, apiTypes);
    }

    /** KEYWORD filters whose store holds no value pool to list: the values endpoint refuses them with a 400. */
    private static final Set<String> WITHOUT_VALUE_LISTING = Set.of(NATIVE_TOPIC.name(), NATIVE_OPERATION.name());

    /**
     * Synthetic {@link #ENTRYPOINT} value for documents written without an entrypoint id: requests refused
     * before an entrypoint was selected on gateways predating report-time attribution, and requests no
     * entrypoint matches. Offered by the values endpoint after the stored ids; both signals translate it to a
     * field-missing predicate. Same token as the platform registry, which a test pins.
     */
    public static final String NO_ENTRYPOINT_VALUE = "(none)";

    public static final String NO_ENTRYPOINT_LABEL = "No entrypoint (refused before routing)";

    public static Set<String> withoutValueListing() {
        return WITHOUT_VALUE_LISTING;
    }

    /**
     * Served only when the organization displays the end user ({@code logging.user.displayed}): the end user of an HTTP
     * call and the authenticated principal of a native Kafka connection, which names its caller just as much. The
     * principal is also reachable as the additional metric holding it, so that name counts too.
     */
    public static boolean isEndUser(String name) {
        return name != null && (END_USER.contains(name) || NATIVE_PRINCIPAL_ADDITIONAL_METRIC.equals(name));
    }

    public static Set<String> endUserNames() {
        return END_USER;
    }

    private static final Set<String> END_USER = Set.of(USER.name(), NATIVE_PRINCIPAL.name());

    /** {@code additional-metrics.} + {@code NativeApiMetricKeys.PRINCIPAL}, pinned by {@code StaticFiltersContractTest}. */
    static final String NATIVE_PRINCIPAL_ADDITIONAL_METRIC = "additional-metrics.keyword_native-kafka_principal";

    /** Fields holding a person or a client identifier, as the platform catalog classifies them (pinned by a test). */
    private static final Set<String> IDENTIFYING = Set.of(
        CONSUMER_IP.name(),
        USER.name(),
        NATIVE_CLIENT_ID.name(),
        NATIVE_PRINCIPAL.name(),
        AUTHZ_SUBJECT_ID.name()
    );

    /** A query using one of these, as condition or facet, reads the calls themselves. */
    public static Set<String> identifying() {
        return IDENTIFYING;
    }

    /**
     * Fields the product ties to fewer kinds than the engine carries them for: every HTTP connection document holds
     * the LLM and MCP proxy fields and the API product, but they describe LLM, MCP and product traffic.
     */
    private static final Set<StaticFilters> KIND_SPECIFIC = EnumSet.of(
        LLM_PROXY_MODEL,
        LLM_PROXY_PROVIDER,
        MCP_PROXY_METHOD,
        MCP_PROXY_TOOL,
        MCP_PROXY_RESOURCE,
        MCP_PROXY_PROMPT,
        API_PRODUCT
    );

    /** The kinds this catalog declares on a kind-specific field; empty for every other field. */
    public static Optional<Set<ApiType>> kindSpecificApiTypes(String field) {
        return KIND_SPECIFIC.stream()
            .filter(filter -> filter.name().equals(field))
            .findFirst()
            .map(filter -> filter.apiTypes);
    }

    /**
     * Shared constants for the catalog above. They live in a nested class (not as enum static
     * fields) because Java forbids an enum constant's constructor from referencing the enum's own
     * static fields — referencing a separate class's static members is fine.
     */
    private static final class Defs {

        private static final List<FilterOperator> EQ_IN = List.of(EQ, IN);
        private static final List<FilterOperator> EQ_ONLY = List.of(EQ);
        private static final List<FilterOperator> CONTAINS_ONLY = List.of(CONTAINS);
        private static final List<FilterOperator> STARTS_WITH_ONLY = List.of(STARTS_WITH);
        private static final List<FilterOperator> ENDPOINT_OPS = List.of(STARTS_WITH, EXISTS, NOT_EXISTS);
        private static final List<FilterOperator> NUMBER_OPS = List.of(EQ, GTE, LTE);

        private static final Set<Signal> LOGS = Set.of(Signal.LOGS);
        private static final Set<Signal> ANALYTICS = Set.of(Signal.ANALYTICS);
        private static final Set<Signal> LOGS_ANALYTICS = Set.of(Signal.LOGS, Signal.ANALYTICS);

        private static final Set<ApiType> HTTP_PROXY = Set.of(ApiType.HTTP_PROXY);
        private static final Set<ApiType> HTTP_LLM_MCP_A2A = Set.of(ApiType.HTTP_PROXY, ApiType.LLM, ApiType.MCP, ApiType.A2A);

        /**
         * Kinds whose observability rows are HTTP connection documents, MESSAGE included: the
         * connection leg of a Message API is an HTTP request, which is why the analytics catalog
         * already declares MESSAGE on every {@code HTTP_*} metric. Filters reading a field of that
         * document (method, status, path, response time) therefore apply to it unchanged.
         *
         * <p>The boundary is the document, not the signal: {@code FilterAdapter.HTTP_FILTER_NAMES}
         * carries host and latency alongside the rest, so the analytics-only filters belong here too.
         * Splitting them off would make MESSAGE follow the signal, which was never why it was excluded.
         */
        private static final Set<ApiType> HTTP_CONNECTION_KINDS = Set.of(
            ApiType.HTTP_PROXY,
            ApiType.LLM,
            ApiType.MCP,
            ApiType.A2A,
            ApiType.MESSAGE
        );

        private static final Set<ApiType> HTTP_CONNECTION_KINDS_NATIVE = Set.of(
            ApiType.HTTP_PROXY,
            ApiType.LLM,
            ApiType.MCP,
            ApiType.A2A,
            ApiType.MESSAGE,
            ApiType.NATIVE
        );
        private static final Set<ApiType> APP_TYPES = Set.of(
            ApiType.HTTP_PROXY,
            ApiType.LLM,
            ApiType.MCP,
            ApiType.A2A,
            ApiType.MESSAGE,
            ApiType.NATIVE
        );
        private static final Set<ApiType> GATEWAY_TYPES = Set.of(ApiType.HTTP_PROXY, ApiType.LLM, ApiType.MCP, ApiType.A2A, ApiType.EDGE);

        /** {@link #HTTP_CONNECTION_KINDS} and Edge, whose documents carry the gateway that wrote them and its zone. */
        private static final Set<ApiType> HTTP_CONNECTION_KINDS_EDGE = Set.of(
            ApiType.HTTP_PROXY,
            ApiType.LLM,
            ApiType.MCP,
            ApiType.A2A,
            ApiType.MESSAGE,
            ApiType.EDGE
        );
        private static final Set<ApiType> DECISION_RECORDS = Set.of(ApiType.AUTHZ_DECISION);
        private static final Set<ApiType> GUARDRAIL_DECISION_RECORDS = Set.of(ApiType.GUARDRAIL_DECISION);

        /**
         * Every kind whose rows carry a request id, decisions included. Named rather than
         * {@link ApiType#ALL}: that would also advertise the filter for EDGE, which the logs search
         * does not serve.
         *
         * <p>AUTHZ is absent too, though the logs search does serve it — a pre-existing gap, not a
         * decision taken here: an authz API is offered neither {@code REQUEST_ID} nor
         * {@code TRANSACTION_ID}.
         */
        private static final Set<ApiType> REQUEST_BEARING_KINDS = Set.of(
            ApiType.HTTP_PROXY,
            ApiType.LLM,
            ApiType.MCP,
            ApiType.A2A,
            ApiType.MESSAGE,
            ApiType.NATIVE,
            ApiType.AUTHZ_DECISION
        );

        private static final List<EnumValue> HTTP_METHODS = List.of(
            self("CONNECT"),
            self("DELETE"),
            self("GET"),
            self("HEAD"),
            self("OPTIONS"),
            self("PATCH"),
            self("POST"),
            self("PUT"),
            self("TRACE"),
            new EnumValue("OTHER", "Other")
        );

        private static final List<EnumValue> STATUS_CODE_GROUPS = List.of(
            new EnumValue("1XX", "1xx Informational"),
            new EnumValue("2XX", "2xx Success"),
            new EnumValue("3XX", "3xx Redirection"),
            new EnumValue("4XX", "4xx Client Error"),
            new EnumValue("5XX", "5xx Server Error")
        );

        private static final List<EnumValue> MESSAGE_OPERATIONS = List.of(self("Publish"), self("Subscribe"));

        private static final List<EnumValue> FAILURE_ORIGINS = List.of(
            new EnumValue("NONE", "No failure"),
            new EnumValue("CLIENT_TO_GATEWAY", "Client \u2194 Gateway"),
            new EnumValue("GATEWAY_TO_BROKER", "Gateway \u2194 Broker"),
            new EnumValue("GATEWAY_INTERNAL", "Gateway internal"),
            new EnumValue("UNKNOWN", "Undetermined")
        );

        /**
         * Raw values written by the gateway. Labels borrow the logs' user-facing wording so the two
         * screens read the same, even though the underlying vocabularies differ.
         */
        private static final List<EnumValue> NATIVE_FAILURE_SIDES = List.of(
            new EnumValue("DOWNSTREAM", "Client \u2194 Gateway"),
            new EnumValue("UPSTREAM", "Gateway \u2194 Broker"),
            new EnumValue("INTERNAL", "Gateway internal")
        );

        private static final List<EnumValue> NATIVE_CONNECTION_STATUSES = List.of(
            new EnumValue("CONNECTED", "Connected"),
            new EnumValue("DISCONNECTED", "Disconnected"),
            new EnumValue("CONNECTION_ERROR", "Connection error"),
            new EnumValue("SESSION_ERROR", "Session error"),
            new EnumValue("INTERNAL_ERROR", "Internal error")
        );

        /**
         * What produced the decision, as the reporter writes it (lowercase wire values). {@code reactor}
         * is deliberately absent: it was renamed to {@code gateway} in gravitee-reporter-api 2.7.1, so
         * only pre-2.7.1 documents carry it and nothing emits it today.
         */
        private static final List<EnumValue> AUTHZ_CALLERS = List.of(
            new EnumValue("pep", "PEP policy"),
            new EnumValue("gateway", "AuthZEN endpoint"),
            new EnumValue("authzen", "AuthZEN policy"),
            new EnumValue("unknown", "Unknown")
        );

        private static final List<EnumValue> AUTHZ_STATUSES = List.of(new EnumValue("success", "Success"), new EnumValue("error", "Error"));

        private static final List<EnumValue> AUTHZ_INDETERMINATE_CAUSES = List.of(
            new EnumValue("NOT_APPLICABLE", "Not applicable"),
            new EnumValue("TIMEOUT", "Timeout"),
            new EnumValue("ERROR", "Error"),
            new EnumValue("NOT_READY", "Not ready")
        );

        private static final List<EnumValue> AUTHZ_ERROR_TYPES = List.of(
            new EnumValue("evaluation_timeout", "Evaluation timeout"),
            new EnumValue("pdp_unavailable", "PDP unavailable"),
            new EnumValue("evaluation_failed", "Evaluation failed"),
            new EnumValue("agent_unresolved", "Agent unresolved")
        );

        private static final List<EnumValue> AUTHZ_OPERATIONS = List.of(
            new EnumValue("evaluation", "Evaluation"),
            new EnumValue("evaluations", "Batch evaluation"),
            new EnumValue("search", "Search")
        );

        private static final List<EnumValue> AUTHZ_SEARCH_TYPES = List.of(
            new EnumValue("subject", "Subject"),
            new EnumValue("resource", "Resource"),
            new EnumValue("action", "Action")
        );

        /** What a Guardrail run concluded, as the gateway writes it. */
        private static final List<EnumValue> GUARDRAIL_OUTCOMES = List.of(
            new EnumValue("ALLOW", "Allow"),
            new EnumValue("DENY", "Deny"),
            new EnumValue("TRANSFORM", "Transform"),
            new EnumValue("INDETERMINATE", "Indeterminate")
        );

        private static final List<EnumValue> DECISIONS = List.of(
            new EnumValue("PERMIT", "Permit"),
            new EnumValue("FORBID", "Forbid"),
            new EnumValue("NOT_APPLICABLE", "Not applicable")
        );

        /** Enum value whose display label is identical to its wire value. */
        private static EnumValue self(String value) {
            return new EnumValue(value, value);
        }

        private Defs() {}
    }
}
