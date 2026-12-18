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
package io.gravitee.apim.core.analytics_engine.model;

import io.gravitee.apim.core.analytics.model.ApiDataKind;
import io.gravitee.apim.core.observability.model.AdditionalMetricField;
import io.gravitee.apim.core.observability.model.FilterOperator;
import io.gravitee.apim.core.observability.model.FilterType;
import io.gravitee.apim.core.observability.model.NumberRange;
import io.gravitee.apim.core.observability.model.Signal;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Stream;

public record FilterSpec(
    Name name,
    String label,
    FilterType type,
    List<String> enumValues,
    NumberRange range,
    List<FilterOperator> operators,
    List<ApiSpec.Name> apis,
    Set<Signal> signals
) {
    /**
     * The {@code USER} key of the calls without an end user, in a facet bucket as in a condition. The repository writes it
     * as {@code EndUser.NONE}, which core may not import: a test pins the two equal.
     */
    public static final String NO_END_USER_VALUE = "__no_end_user__";

    /**
     * Normalises the optional {@code signals} entry of the definition file — see {@link Signal#DEFAULT}.
     *
     * <p>Done here rather than in the accessor so the record stays consistent with itself: {@code equals} and
     * {@code hashCode} read the backing field, so an accessor-only default would make two specs that behave
     * identically compare unequal.
     */
    public FilterSpec {
        signals = signals == null || signals.isEmpty() ? Signal.DEFAULT : Set.copyOf(signals);
    }

    /**
     * Copy carrying a different {@code apis} list. Callers used to rebuild the whole record positionally,
     * which made every new component a change in each of them.
     */
    public FilterSpec withApis(List<ApiSpec.Name> apis) {
        return new FilterSpec(name, label, type, enumValues, range, operators, apis, signals);
    }

    /** {@code true} when this filter is advertised for, and translatable by, the given signal. */
    public boolean appliesTo(Signal signal) {
        return signals.contains(signal);
    }

    public enum Name implements FilterName {
        API,
        APPLICATION,
        PLAN,
        API_PRODUCT,
        GATEWAY,
        TENANT,
        ZONE,
        HTTP_METHOD,
        HTTP_STATUS_CODE_GROUP,
        HTTP_STATUS,
        HTTP_PATH,
        HTTP_PATH_MAPPING,
        HOST,
        GEO_IP_COUNTRY,
        GEO_IP_REGION,
        GEO_IP_CITY,
        GEO_IP_CONTINENT,
        CONSUMER_IP,
        USER,
        HTTP_USER_AGENT_OS_NAME,
        HTTP_USER_AGENT_DEVICE,
        MESSAGE_CONNECTOR_TYPE,
        MESSAGE_CONNECTOR_ID,
        MESSAGE_OPERATION_TYPE,
        MESSAGE_SIZE,
        MESSAGE_COUNT,
        MESSAGE_ERROR_COUNT,
        HTTP_ENDPOINT_RESPONSE_TIME,
        HTTP_GATEWAY_LATENCY,
        HTTP_GATEWAY_RESPONSE_TIME,
        HTTP_REQUEST_CONTENT_LENGTH,
        HTTP_RESPONSE_CONTENT_LENGTH,
        LLM_PROXY_MODEL,
        LLM_PROXY_PROVIDER,
        MCP_PROXY_METHOD,
        MCP_PROXY_TOOL,
        MCP_PROXY_RESOURCE,
        MCP_PROXY_PROMPT,
        EDGE_PROVIDER,
        EDGE_PROCESS,
        EDGE_CLIENT,
        EDGE_TYPE,
        EDGE_VERSION,
        EDGE_MODEL,
        EDGE_TOOL,
        API_TYPE,
        NATIVE_CONNECTION_STATUS,
        NATIVE_FAILURE_SIDE,
        NATIVE_CLIENT_ID,
        NATIVE_CLIENT_SOFTWARE_NAME,
        NATIVE_PRINCIPAL,
        NATIVE_CLIENT_SOFTWARE_VERSION,
        NATIVE_TOPIC,
        NATIVE_OPERATION,
        URI,
        ENDPOINT,
        ENTRYPOINT,
        ERROR_KEY,
        REQUEST_ID,
        TRANSACTION_ID,
        PAYLOAD,
        AUTHZ_DECISION,
        AUTHZ_OPERATION,
        AUTHZ_STATUS,
        AUTHZ_CALLER,
        AUTHZ_SUBJECT_ID,
        AUTHZ_ACTION,
        AUTHZ_RESOURCE_ID,
        AUTHZ_REASON,
        AUTHZ_PDP,
        AUTHZ_SEARCH_TYPE,
        /** Internal: carries a {@link TrafficScope}, built by the back end and absent from the catalog. */
        TRAFFIC_SCOPE;

        /** Built by the back end itself: never in the catalog, never offered to nor accepted from a caller. */
        public boolean isInternal() {
            return this == TRAFFIC_SCOPE;
        }

        /** Holds a person or a client identifier: a query using it, as condition or facet, reads the requests themselves. */
        public boolean isIdentifying() {
            return this == CONSUMER_IP || this == USER || this == NATIVE_CLIENT_ID || this == NATIVE_PRINCIPAL || this == AUTHZ_SUBJECT_ID;
        }

        /**
         * Names who made the call, shown only while the organization displays the end user ({@code logging.user.displayed}):
         * the end user of an HTTP call and the authenticated principal of a native Kafka connection.
         */
        public boolean isEndUser() {
            return this == USER || this == NATIVE_PRINCIPAL;
        }
    }

    /** The data a query reads: the requests themselves as soon as one condition or facet identifies a caller. */
    static ApiDataKind dataKindOf(
        List<Filter> filters,
        Stream<List<Filter>> metricFilters,
        List<FacetName> facets,
        Predicate<AdditionalMetricField> identifiesCaller
    ) {
        var conditions = Stream.concat(Stream.ofNullable(filters), metricFilters).filter(Objects::nonNull).flatMap(List::stream);
        var identifyingCondition = conditions
            .map(Filter::name)
            .filter(Objects::nonNull)
            .anyMatch(name -> identifies(name, identifiesCaller));
        var identifyingFacet = Stream.ofNullable(facets)
            .flatMap(List::stream)
            .anyMatch(facet -> identifies(facet, identifiesCaller));
        return identifyingCondition || identifyingFacet ? ApiDataKind.PER_REQUEST : ApiDataKind.AGGREGATES;
    }

    /**
     * The first end-user field ({@link Name#isEndUser()}) a condition, a per-metric condition or a facet names, under its
     * built-in name or as the additional metric holding it ({@code additional-metrics.keyword_native-kafka_principal}).
     */
    static Optional<Name> endUserNamed(List<Filter> filters, Stream<List<Filter>> metricFilters, List<FacetName> facets) {
        var namedByCondition = Stream.concat(Stream.ofNullable(filters), metricFilters)
            .filter(Objects::nonNull)
            .flatMap(List::stream)
            .map(Filter::name)
            .flatMap(name -> endUserOf(name).stream());
        var namedByFacet = Stream.ofNullable(facets)
            .flatMap(List::stream)
            .flatMap(facet -> endUserOf(facet).stream());
        return Stream.concat(namedByCondition, namedByFacet).findFirst();
    }

    /** The end-user field a filter name designates: a built-in end-user name, or the additional metric holding one. */
    public static Optional<Name> endUserOf(FilterName name) {
        return switch (name) {
            case Name builtIn -> Optional.of(builtIn).filter(Name::isEndUser);
            case AdditionalMetricName additionalMetric -> EndUserField.named(additionalMetric.name());
        };
    }

    private static Optional<Name> endUserOf(FacetName name) {
        return switch (name) {
            case FacetSpec.Name builtIn -> Optional.of(Name.valueOf(builtIn.name())).filter(Name::isEndUser);
            case AdditionalMetricName additionalMetric -> EndUserField.named(additionalMetric.name());
        };
    }

    /**
     * An additional metric field reads as the built-in keeping its values under the field's key, if any: an aggregate
     * otherwise, discovered fields being traffic data opened by the analytics right (OBS-70, security rule).
     */
    private static boolean identifies(FilterName name, Predicate<AdditionalMetricField> identifiesCaller) {
        return switch (name) {
            case Name builtIn -> builtIn.isIdentifying();
            case AdditionalMetricName additionalMetric -> identifiesCaller.test(additionalMetric.field());
        };
    }

    private static boolean identifies(FacetName facet, Predicate<AdditionalMetricField> identifiesCaller) {
        return switch (facet) {
            case FacetSpec.Name builtIn -> builtIn.isIdentifying();
            case AdditionalMetricName additionalMetric -> identifiesCaller.test(additionalMetric.field());
        };
    }
}
