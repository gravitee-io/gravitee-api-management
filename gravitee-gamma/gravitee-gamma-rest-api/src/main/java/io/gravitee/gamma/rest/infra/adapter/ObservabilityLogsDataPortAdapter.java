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
package io.gravitee.gamma.rest.infra.adapter;

import io.gravitee.apim.core.analytics.model.ApiDataKind;
import io.gravitee.apim.core.analytics.query_service.AnalyticsQueryService;
import io.gravitee.apim.core.api.crud_service.ApiCrudService;
import io.gravitee.apim.core.api.model.Api;
import io.gravitee.apim.core.api_product.model.ApiProduct;
import io.gravitee.apim.core.api_product.query_service.ApiProductQueryService;
import io.gravitee.apim.core.application.crud_service.ApplicationCrudService;
import io.gravitee.apim.core.exception.ValidationDomainException;
import io.gravitee.apim.core.gateway.model.BaseInstance;
import io.gravitee.apim.core.gateway.query_service.InstanceQueryService;
import io.gravitee.apim.core.log.crud_service.AggregatedMessageLogCrudService;
import io.gravitee.apim.core.log.crud_service.AuthzDecisionLogsCrudService;
import io.gravitee.apim.core.log.crud_service.ConnectionLogsCrudService;
import io.gravitee.apim.core.log.crud_service.GuardrailDecisionLogsCrudService;
import io.gravitee.apim.core.log.model.AggregatedMessageLog;
import io.gravitee.apim.core.log.model.AuthzDecisionLog;
import io.gravitee.apim.core.log.model.AuthzDecisionLogFilters;
import io.gravitee.apim.core.log.model.GuardrailDecisionLog;
import io.gravitee.apim.core.log.model.GuardrailDecisionLogFilters;
import io.gravitee.apim.core.log.model.SearchWindow;
import io.gravitee.apim.core.log.model.SecurityTokenProjection;
import io.gravitee.apim.core.plan.crud_service.PlanCrudService;
import io.gravitee.apim.core.plan.model.Plan;
import io.gravitee.apim.core.user.domain_service.UserContextLoader;
import io.gravitee.apim.core.user.model.UserContext;
import io.gravitee.common.http.HttpMethod;
import io.gravitee.definition.model.DefinitionVersion;
import io.gravitee.gamma.rest.core.observability.catalog.port.service_provider.AdditionalMetricGrammarPort;
import io.gravitee.gamma.rest.core.observability.filter.exception.UnsupportedObservabilityFilterException;
import io.gravitee.gamma.rest.core.observability.filter.model.FilterCondition;
import io.gravitee.gamma.rest.core.observability.filter.model.FilterOperator;
import io.gravitee.gamma.rest.core.observability.filter.model.FilterSpec;
import io.gravitee.gamma.rest.core.observability.filter.model.RecordType;
import io.gravitee.gamma.rest.core.observability.filter.model.StaticFilters;
import io.gravitee.gamma.rest.core.observability.filter.port.service_provider.EndUserDisplayPort;
import io.gravitee.gamma.rest.core.observability.logs.model.ApiReference;
import io.gravitee.gamma.rest.core.observability.logs.model.AuthzDecision;
import io.gravitee.gamma.rest.core.observability.logs.model.EntrypointScope;
import io.gravitee.gamma.rest.core.observability.logs.model.GuardrailDecision;
import io.gravitee.gamma.rest.core.observability.logs.model.HttpPayload;
import io.gravitee.gamma.rest.core.observability.logs.model.LogDetail;
import io.gravitee.gamma.rest.core.observability.logs.model.LogEntry;
import io.gravitee.gamma.rest.core.observability.logs.model.LogEntryWarning;
import io.gravitee.gamma.rest.core.observability.logs.model.LogsPage;
import io.gravitee.gamma.rest.core.observability.logs.model.LogsSearchQuery;
import io.gravitee.gamma.rest.core.observability.logs.model.MessageLog;
import io.gravitee.gamma.rest.core.observability.logs.model.MessageLogsPage;
import io.gravitee.gamma.rest.core.observability.logs.port.service_provider.ObservabilityLogsDataPort;
import io.gravitee.repository.analytics.engine.api.query.HttpStatusCodeGroups;
import io.gravitee.repository.log.v4.model.connection.IpAddressLiterals;
import io.gravitee.repository.log.v4.model.connection.NativeApiMetricKeys;
import io.gravitee.repository.log.v4.model.connection.NativeFailureOriginRules;
import io.gravitee.rest.api.model.BaseApplicationEntity;
import io.gravitee.rest.api.model.analytics.Range;
import io.gravitee.rest.api.model.analytics.SearchLogsFilters;
import io.gravitee.rest.api.model.common.PageableImpl;
import io.gravitee.rest.api.model.v4.log.SearchLogsResponse;
import io.gravitee.rest.api.model.v4.log.connection.BaseConnectionLog;
import io.gravitee.rest.api.model.v4.log.connection.ConnectionDiagnosticModel;
import io.gravitee.rest.api.model.v4.log.connection.ConnectionLogDetail;
import io.gravitee.rest.api.service.common.ExecutionContext;
import io.gravitee.rest.api.service.exceptions.ApplicationNotFoundException;
import io.gravitee.rest.api.service.exceptions.InstanceNotFoundException;
import io.gravitee.rest.api.service.exceptions.PlanNotFoundException;
import io.gravitee.rest.api.service.exceptions.TechnicalManagementException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.CustomLog;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * Adapter that delegates to the APIM platform's connection-log search infrastructure
 * ({@link ConnectionLogsCrudService}, {@link UserContextLoader}) and enriches the raw results
 * with display names (plans, applications, gateways, API products).
 *
 * @author GraviteeSource Team
 */
@CustomLog
@RequiredArgsConstructor
public class ObservabilityLogsDataPortAdapter implements ObservabilityLogsDataPort {

    /** Label of a request that went through no API Product, on the search rows and the detail alike. */
    private static final String STANDALONE_API_PRODUCT_NAME = "Standalone API";

    /**
     * Additional-metrics key the log search rows read their MCP method from
     * ({@code ConnectionLogAdapter.MCP_PROXY_METHOD_KEY}), repeated here so the detail agrees with its row.
     */
    private static final String MCP_PROXY_METHOD_KEY = "keyword_mcp-proxy_method";

    /**
     * Dashboard dimensions the logs search matches exactly, on the same field the analytics search reads.
     * The name is carried through; this module does not resolve it to a document field.
     */
    /** Visible for tests that pin this allowlist against the catalog. */
    static final Set<String> LOG_DIMENSIONS = Set.of(
        StaticFilters.CONSUMER_IP.filterName(),
        StaticFilters.HTTP_PATH.filterName(),
        StaticFilters.HTTP_PATH_MAPPING.filterName(),
        StaticFilters.HOST.filterName(),
        StaticFilters.GEO_IP_COUNTRY.filterName(),
        StaticFilters.GEO_IP_REGION.filterName(),
        StaticFilters.GEO_IP_CITY.filterName(),
        StaticFilters.GEO_IP_CONTINENT.filterName(),
        StaticFilters.HTTP_USER_AGENT_OS_NAME.filterName(),
        StaticFilters.HTTP_USER_AGENT_DEVICE.filterName(),
        StaticFilters.GATEWAY.filterName()
    );

    /**
     * Inclusive HTTP status bounds, sourced from the unified catalog ({@link StaticFilters#HTTP_STATUS})
     * so the adapter and the advertised filter range never drift apart. Used both to validate incoming
     * status values and to bound {@code GTE}/{@code LTE} range expansion.
     */
    private static final FilterSpec.Range HTTP_STATUS_RANGE = StaticFilters.HTTP_STATUS.toSpec().range();
    private static final int HTTP_STATUS_MIN = HTTP_STATUS_RANGE.min().intValue();
    private static final int HTTP_STATUS_MAX = HTTP_STATUS_RANGE.max().intValue();

    private final AggregatedMessageLogCrudService aggregatedMessageLogCrudService;
    private final ConnectionLogsCrudService connectionLogsCrudService;
    private final AuthzDecisionLogsCrudService authzDecisionLogsCrudService;
    private final GuardrailDecisionLogsCrudService guardrailDecisionLogsCrudService;
    private final AnalyticsQueryService analyticsQueryService;
    private final UserContextLoader userContextLoader;
    private final PlanCrudService planCrudService;
    private final ApplicationCrudService applicationCrudService;
    private final InstanceQueryService instanceQueryService;
    private final ApiProductQueryService apiProductQueryService;
    private final ApiCrudService apiCrudService;
    private final AdditionalMetricGrammarPort additionalMetricGrammar;
    private final EndUserDisplayPort endUserDisplay;

    @Override
    public List<AccessibleApi> loadAccessibleApis(String organizationId, String environmentId) {
        var auditInfo = currentAuditInfo(organizationId, environmentId);
        var userContext = userContextLoader.loadApis(new UserContext(auditInfo), ApiDataKind.PER_REQUEST);

        return userContext
            .apis()
            .orElseGet(Collections::emptyList)
            .stream()
            .map(api -> new AccessibleApi(api.getId(), api.getName(), ApiTypeAdapter.toObservability(api.getType())))
            .toList();
    }

    @Override
    public Optional<AccessibleApi> loadAccessibleApi(String organizationId, String environmentId, String apiId) {
        var auditInfo = currentAuditInfo(organizationId, environmentId);
        var userContext = userContextLoader.loadApi(new UserContext(auditInfo), apiId, ApiDataKind.PER_REQUEST);

        return userContext
            .apis()
            .orElseGet(Collections::emptyList)
            .stream()
            .findFirst()
            .map(api -> new AccessibleApi(api.getId(), api.getName(), ApiTypeAdapter.toObservability(api.getType())));
    }

    @Override
    public LogsPage searchLogs(String organizationId, String environmentId, LogsSearchQuery query) {
        var executionContext = new ExecutionContext(organizationId, environmentId);
        var pageable = new PageableImpl(query.page(), query.perPage());

        if (query.recordType() == RecordType.AUTHZ_DECISION) {
            return searchDecisionLogs(executionContext, query, pageable);
        }
        if (query.recordType() == RecordType.GUARDRAIL_DECISION) {
            return searchGuardrailDecisionLogs(executionContext, query, pageable);
        }

        var searchFilters = buildSearchFilters(query);
        var exportPage = query.maxRows() != null;
        var result = exportPage
            ? connectionLogsCrudService.searchApiConnectionLogs(
                executionContext,
                searchFilters.apiIds(),
                searchFilters,
                pageable,
                SearchWindow.export(query.maxRows()),
                List.of(DefinitionVersion.V4)
            )
            : connectionLogsCrudService.searchApiConnectionLogs(executionContext, searchFilters, pageable, List.of(DefinitionVersion.V4));

        var rawEntries = result.logs() == null ? List.<BaseConnectionLog>of() : result.logs();

        var entries = rawEntries
            .stream()
            .map(log -> mapToLogEntry(log, query.apisById(), query.displaysEndUser()))
            .toList();
        var enriched = enrichWithNames(executionContext, entries);

        if (exportPage) {
            // An export page is not counted, so the result window never flags it: the flag is only the body-match cut.
            return LogsPage.uncounted(enriched, result.totalIsLowerBound());
        }
        return page(enriched, result);
    }

    @Override
    public Optional<LogDetail> getLogDetail(String organizationId, String environmentId, String apiId, String requestId) {
        var executionContext = new ExecutionContext(organizationId, environmentId);

        var metricsOpt = analyticsQueryService.findApiMetricsDetail(executionContext, apiId, requestId);
        var logDetailOpt = connectionLogsCrudService.searchApiConnectionLog(executionContext, apiId, requestId);

        if (metricsOpt.isEmpty() && logDetailOpt.isEmpty()) {
            return Optional.empty();
        }

        // The connection indices do not store the api type. Resolved here rather than left to the
        // client: a direct link to a detail has no list row to carry it from.
        //
        // Read by id rather than through loadAccessibleApi: that path enumerates every API the caller
        // can reach only to test one id, and the resource already ran checkApiLogReadPermissionOrCollapse
        // on this one. The environment filter is kept because the by-id read has no scope of its own,
        // and ApiTypeAdapter because the wire names differ from the definition enum (PROXY -> HTTP_PROXY).
        var api = apiCrudService.findById(apiId).filter(candidate -> candidate.belongsToEnvironment(environmentId));
        var apiType = api
            .map(found -> ApiTypeAdapter.toObservability(found.getType()))
            .map(Enum::name)
            .orElse(null);

        var builder = LogDetail.builder().requestId(requestId).apiId(apiId).apiName(api.map(Api::getName).orElse(null)).apiType(apiType);

        metricsOpt.ifPresent(metrics -> {
            var displaysEndUser = endUserDisplay.displaysEndUser(organizationId);
            builder
                .timestamp(parseTimestamp(metrics.getTimestamp()))
                .transactionId(metrics.getTransactionId())
                .traceId(metrics.getTraceId())
                .method(metrics.getMethod() != null ? metrics.getMethod().name() : null)
                .uri(metrics.getUri())
                .status(metrics.getStatus())
                .endpoint(metrics.getEndpoint())
                .entrypointId(metrics.getEntrypointId())
                .host(metrics.getHost())
                .mcpMethod(mcpMethodOf(metrics.getAdditionalMetrics()))
                .apiProductId(metrics.getApiProductId())
                .apiProductName(resolveApiProductName(environmentId, metrics.getApiProductId()))
                .planId(metrics.getPlanId())
                .subscriptionId(metrics.getSubscriptionId())
                .applicationId(metrics.getApplicationId())
                .gateway(metrics.getGateway())
                .remoteAddress(metrics.getRemoteAddress())
                .user(displaysEndUser ? metrics.getUser() : null)
                .requestContentLength(metrics.getRequestContentLength())
                .responseContentLength(metrics.getResponseContentLength())
                .gatewayLatency(metrics.getGatewayLatency())
                .gatewayResponseTime(metrics.getGatewayResponseTime())
                .endpointResponseTime(metrics.getEndpointResponseTime())
                .message(metrics.getMessage())
                .errorKey(metrics.getErrorKey())
                .errorComponentName(metrics.getErrorComponentName())
                .errorComponentType(metrics.getErrorComponentType())
                .warnings(mapWarnings(metrics.getWarnings()))
                .additionalMetrics(shownAdditionalMetrics(metrics.getAdditionalMetrics(), displaysEndUser))
                .customMetrics(metrics.getCustomMetrics());

            var nativeMetrics = NativeMetrics.from(metrics.getAdditionalMetrics());
            builder
                .connectionStatus(nativeMetrics.connectionStatus())
                .failureOrigin(nativeMetrics.failureOrigin(metrics.getErrorKey()))
                .clientId(nativeMetrics.clientId())
                .clientSoftwareName(nativeMetrics.clientSoftwareName())
                .clientSoftwareVersion(nativeMetrics.clientSoftwareVersion())
                .principal(displaysEndUser ? nativeMetrics.principal() : null)
                .brokerId(nativeMetrics.brokerId())
                .connectionDurationMs(nativeMetrics.connectionDurationMs());

            // securityType/securityToken are ROOT document fields every API type carries, unlike the
            // native-kafka keywords above which are simply absent on an HTTP document. Two independent
            // conditions, and conflating them is what made the first attempt at this wrong:
            //
            //   - SCOPE. This PR adds the pair for native Kafka connections, and no screen renders it for
            //     any other API type, so an HTTP document would carry a field nobody reads. Widening it is
            //     a product decision that belongs in its own change.
            //   - SAFETY. The token is the credential itself on an API-key plan, and a native Kafka API may
            //     carry one — so the allow-list below, not the native check, is what keeps the secret out.
            //     It fails closed; the scope check must never be mistaken for the guard.
            if (nativeMetrics.connectionStatus() != null) {
                builder.securityType(metrics.getSecurityType());
                if (SecurityTokenProjection.isTokenProjectable(metrics.getSecurityType())) {
                    builder.securityToken(metrics.getSecurityToken());
                }
            }

            var names = resolveDetailNames(executionContext, metrics);
            builder
                .planName(names.planName)
                .applicationName(names.applicationName)
                .gatewayHostname(names.gatewayHostname)
                .gatewayIp(names.gatewayIp);
        });

        logDetailOpt.ifPresent(log -> {
            builder
                .clientIdentifier(log.getClientIdentifier())
                .requestEnded(log.isRequestEnded())
                .entrypointRequest(mapRequest(log.getEntrypointRequest()))
                .entrypointResponse(mapResponse(log.getEntrypointResponse()))
                .endpointRequest(mapRequest(log.getEndpointRequest()))
                .endpointResponse(mapResponse(log.getEndpointResponse()));

            if (metricsOpt.isEmpty()) {
                builder.timestamp(parseTimestamp(log.getTimestamp()));
            }
        });

        return Optional.of(builder.build());
    }

    private static String mcpMethodOf(Map<String, Object> additionalMetrics) {
        return additionalMetrics != null && additionalMetrics.get(MCP_PROXY_METHOD_KEY) instanceof String mcpMethod ? mcpMethod : null;
    }

    /**
     * Mirrors {@link #enrichWithNames}: a request outside any API Product is labelled "Standalone API",
     * and the lookup is scoped to the environment.
     */
    private String resolveApiProductName(String environmentId, String apiProductId) {
        if (apiProductId == null) {
            return STANDALONE_API_PRODUCT_NAME;
        }
        return apiProductQueryService
            .findByEnvironmentIdAndIdIn(environmentId, Set.of(apiProductId))
            .stream()
            .map(ApiProduct::getName)
            .filter(Objects::nonNull)
            .findFirst()
            .orElse(null);
    }

    private record ResolvedNames(String planName, String applicationName, String gatewayHostname, String gatewayIp) {}

    private ResolvedNames resolveDetailNames(
        ExecutionContext executionContext,
        io.gravitee.rest.api.model.v4.analytics.ApiMetricsDetail metrics
    ) {
        String planName = null;
        String applicationName = null;
        String gatewayHostname = null;
        String gatewayIp = null;

        if (metrics.getPlanId() != null) {
            try {
                planName = planCrudService.getById(metrics.getPlanId()).getName();
            } catch (PlanNotFoundException | TechnicalManagementException e) {
                log.debug("Could not resolve plan name for planId={}", metrics.getPlanId(), e);
            }
        }

        if (metrics.getApplicationId() != null) {
            try {
                applicationName = applicationCrudService
                    .findById(metrics.getApplicationId(), executionContext.getEnvironmentId())
                    .getName();
            } catch (ApplicationNotFoundException | TechnicalManagementException e) {
                log.debug("Could not resolve application name for applicationId={}", metrics.getApplicationId(), e);
            }
        }

        if (metrics.getGateway() != null) {
            try {
                var instance = instanceQueryService.findById(executionContext, metrics.getGateway());
                gatewayHostname = instance.getHostname();
                gatewayIp = instance.getIp();
            } catch (InstanceNotFoundException e) {
                log.debug("Could not resolve gateway hostname for gatewayId={}", metrics.getGateway(), e);
            }
        }

        return new ResolvedNames(planName, applicationName, gatewayHostname, gatewayIp);
    }

    private static HttpPayload mapRequest(ConnectionLogDetail.Request request) {
        if (request == null) {
            return null;
        }
        return HttpPayload.builder()
            .method(request.getMethod())
            .uri(request.getUri())
            .headers(request.getHeaders())
            .body(request.getBody())
            .build();
    }

    private static HttpPayload mapResponse(ConnectionLogDetail.Response response) {
        if (response == null) {
            return null;
        }
        return HttpPayload.builder().status(response.getStatus()).headers(response.getHeaders()).body(response.getBody()).build();
    }

    /** The use case has already folded every ENTRYPOINT condition into the scope, so only the scope is mapped. */
    private static SearchLogsFilters.EntrypointScope toPlatformScope(EntrypointScope scope) {
        if (scope == null) {
            return null;
        }
        var kind = switch (scope.kind()) {
            case EXCLUDING -> SearchLogsFilters.EntrypointScope.Kind.EXCLUDING;
            case EXACTLY -> SearchLogsFilters.EntrypointScope.Kind.EXACTLY;
        };
        return new SearchLogsFilters.EntrypointScope(kind, scope.ids());
    }

    private SearchLogsFilters buildSearchFilters(LogsSearchQuery query) {
        var builder = SearchLogsFilters.builder();
        builder.apiIds(query.apiIds());
        builder.from(query.from());
        builder.to(query.to());

        Set<String> applicationIds = new HashSet<>();
        Set<String> planIds = new HashSet<>();
        Set<HttpMethod> methods = new HashSet<>();
        Set<String> mcpMethods = new HashSet<>();
        Set<Integer> statuses = new HashSet<>();
        List<SearchLogsFilters.StatusRange> statusRanges = new ArrayList<>();
        Set<String> statusCodeGroups = new HashSet<>();
        var statusAccumulator = new NumericRangeAccumulator<Integer>("HTTP_STATUS");
        Set<String> requestIds = new HashSet<>();
        Set<String> transactionIds = new HashSet<>();
        Set<String> errorKeys = new HashSet<>();
        String bodyText = null;
        Set<String> apiProductIds = new HashSet<>();
        Set<String> users = new HashSet<>();
        Set<String> llmProxyModels = new HashSet<>();
        Set<String> llmProxyProviders = new HashSet<>();
        Set<String> mcpProxyTools = new HashSet<>();
        Set<String> mcpProxyResources = new HashSet<>();
        Set<String> mcpProxyPrompts = new HashSet<>();
        Set<String> nativeConnectionStatuses = new HashSet<>();
        Set<String> failureOrigins = new HashSet<>();
        Set<String> tenants = new HashSet<>();
        Set<String> nativeClientIds = new HashSet<>();
        Set<String> nativeClientSoftwareNames = new HashSet<>();
        Set<String> nativeClientSoftwareVersions = new HashSet<>();
        Set<String> nativePrincipals = new HashSet<>();
        String uri = null;
        String endpoint = null;
        List<SearchLogsFilters.DimensionCondition> dimensions = new ArrayList<>();
        List<Range> responseTimeRanges = new ArrayList<>();
        var responseTimeAccumulator = new NumericRangeAccumulator<Long>("HTTP_GATEWAY_RESPONSE_TIME");
        List<SearchLogsFilters.AdditionalMetricCondition> additionalMetrics = new ArrayList<>();

        for (FilterCondition condition : query.conditions()) {
            var values = condition.values() != null ? condition.values() : List.<String>of();
            switch (condition.name()) {
                case "APPLICATION" -> applicationIds.addAll(values);
                case "PLAN" -> planIds.addAll(values);
                case "HTTP_METHOD" -> methods.addAll(values.stream().map(this::toHttpMethod).toList());
                case "HTTP_STATUS" -> {
                    if (!values.isEmpty()) {
                        if (condition.operator() == FilterOperator.EQ) {
                            values.forEach(value -> statuses.add(parseHttpStatus(value)));
                        } else {
                            applyNumericBound(statusAccumulator, condition.operator(), parseHttpStatus(values.getFirst()));
                        }
                    }
                }
                case "HTTP_STATUS_CODE_GROUP" -> addStatusCodeGroupFilter(values, statusCodeGroups);
                case "URI" -> {
                    if (!values.isEmpty()) uri = values.getFirst();
                }
                case "ENDPOINT" -> {
                    if (values.isEmpty() || values.stream().allMatch(value -> value == null || value.isBlank())) {
                        throw UnsupportedObservabilityFilterException.blankValue("ENDPOINT");
                    }
                    endpoint = values
                        .stream()
                        .filter(v -> v != null && !v.isBlank())
                        .findFirst()
                        .orElse(null);
                }
                case "HTTP_GATEWAY_RESPONSE_TIME" -> {
                    if (!values.isEmpty()) {
                        applyNumericBound(responseTimeAccumulator, condition.operator(), parseResponseTime(values.getFirst()));
                    }
                }
                case "MCP_PROXY_METHOD" -> mcpMethods.addAll(values);
                case "USER" -> users.addAll(values);
                case "LLM_PROXY_MODEL" -> llmProxyModels.addAll(values);
                case "LLM_PROXY_PROVIDER" -> llmProxyProviders.addAll(values);
                case "MCP_PROXY_TOOL" -> mcpProxyTools.addAll(values);
                case "MCP_PROXY_RESOURCE" -> mcpProxyResources.addAll(values);
                case "MCP_PROXY_PROMPT" -> mcpProxyPrompts.addAll(values);
                case "NATIVE_CONNECTION_STATUS" -> nativeConnectionStatuses.addAll(values);
                case "NATIVE_CLIENT_ID" -> nativeClientIds.addAll(values);
                case "NATIVE_CLIENT_SOFTWARE_NAME" -> nativeClientSoftwareNames.addAll(values);
                case "NATIVE_CLIENT_SOFTWARE_VERSION" -> nativeClientSoftwareVersions.addAll(values);
                case "NATIVE_PRINCIPAL" -> nativePrincipals.addAll(values);
                case "FAILURE_ORIGIN" -> failureOrigins.addAll(values);
                case "REQUEST_ID" -> requestIds.addAll(values);
                case "TRANSACTION_ID" -> transactionIds.addAll(values);
                case "ERROR_KEY" -> errorKeys.addAll(values);
                case "API_PRODUCT" -> apiProductIds.addAll(values);
                case "TENANT" -> tenants.addAll(values);
                case "PAYLOAD" -> {
                    if (values.isEmpty() || values.stream().allMatch(value -> value == null || value.isBlank())) {
                        throw UnsupportedObservabilityFilterException.blankValue("PAYLOAD");
                    }
                    bodyText = values
                        .stream()
                        .filter(v -> v != null && !v.isBlank())
                        .findFirst()
                        .orElse(null);
                }
                default -> {
                    if (LOG_DIMENSIONS.contains(condition.name())) {
                        dimensions.add(toDimensionCondition(condition, values));
                    } else {
                        additionalMetrics.add(toAdditionalMetricCondition(condition, values));
                    }
                }
            }
        }

        if (statusAccumulator.hasValue()) {
            var b = statusAccumulator.build();
            statusRanges.add(SearchLogsFilters.StatusRange.builder().gte(b.gte()).lte(b.lte()).build());
        }

        if (responseTimeAccumulator.hasValue()) {
            var b = responseTimeAccumulator.build();
            responseTimeRanges.add(new Range(b.gte(), b.lte()));
        }

        builder.applicationIds(applicationIds);
        builder.planIds(planIds);
        builder.methods(methods);
        builder.mcpMethods(mcpMethods);
        builder.statuses(statuses);
        builder.statusRanges(statusRanges);
        builder.statusCodeGroups(statusCodeGroups);
        builder.entrypointScope(toPlatformScope(query.entrypointScope()));
        if (query.trafficScope() != null) {
            builder.trafficScope(new SearchLogsFilters.TrafficScope(query.trafficScope().apiIds(), query.trafficScope().entrypointIds()));
        }
        builder.requestIds(requestIds);
        builder.transactionIds(transactionIds);
        builder.errorKeys(errorKeys);
        builder.apiProductIds(apiProductIds);
        builder.users(users);
        builder.llmProxyModels(llmProxyModels);
        builder.llmProxyProviders(llmProxyProviders);
        builder.mcpProxyTools(mcpProxyTools);
        builder.mcpProxyResources(mcpProxyResources);
        builder.mcpProxyPrompts(mcpProxyPrompts);
        builder.nativeConnectionStatuses(nativeConnectionStatuses);
        builder.nativeClientIds(nativeClientIds);
        builder.nativeClientSoftwareNames(nativeClientSoftwareNames);
        builder.nativeClientSoftwareVersions(nativeClientSoftwareVersions);
        builder.nativePrincipals(nativePrincipals);
        builder.failureOrigins(failureOrigins);
        builder.tenants(tenants);
        builder.uri(uri);
        builder.endpoint(endpoint);
        builder.dimensions(dimensions);
        builder.bodyText(bodyText);
        builder.responseTimeRanges(responseTimeRanges);
        builder.additionalMetrics(additionalMetrics);

        return builder.build();
    }

    private static SearchLogsFilters.DimensionCondition toDimensionCondition(FilterCondition condition, List<String> values) {
        if (values.isEmpty()) {
            throw UnsupportedObservabilityFilterException.blankValue(condition.name());
        }
        if (values.stream().allMatch(value -> value == null || value.isBlank())) {
            throw UnsupportedObservabilityFilterException.blankValue(condition.name());
        }
        var nonBlank = values
            .stream()
            .filter(value -> value != null && !value.isBlank())
            .toList();
        if (StaticFilters.CONSUMER_IP.filterName().equals(condition.name())) {
            nonBlank
                .stream()
                .filter(value -> !IpAddressLiterals.isLiteral(value))
                .findFirst()
                .ifPresent(value -> {
                    throw UnsupportedObservabilityFilterException.invalidIpAddress(condition.name(), value);
                });
        }
        var operator = switch (condition.operator()) {
            case EQ -> SearchLogsFilters.DimensionCondition.Operator.EQ;
            case IN -> SearchLogsFilters.DimensionCondition.Operator.IN;
            default -> throw new IllegalStateException(
                "Operator " + condition.operator() + " should have been rejected by filter validation"
            );
        };
        return new SearchLogsFilters.DimensionCondition(condition.name(), operator, nonBlank);
    }

    private SearchLogsFilters.AdditionalMetricCondition toAdditionalMetricCondition(FilterCondition condition, List<String> values) {
        if (additionalMetricGrammar.parse(condition.name()).isEmpty()) {
            throw UnsupportedObservabilityFilterException.searchTranslationNotSupported(condition.name());
        }
        var operator = switch (condition.operator()) {
            case EQ -> SearchLogsFilters.AdditionalMetricCondition.Operator.EQ;
            case IN -> SearchLogsFilters.AdditionalMetricCondition.Operator.IN;
            case GTE -> SearchLogsFilters.AdditionalMetricCondition.Operator.GTE;
            case LTE -> SearchLogsFilters.AdditionalMetricCondition.Operator.LTE;
            default -> throw new IllegalStateException(
                "Operator " + condition.operator() + " should have been rejected by filter validation"
            );
        };
        return new SearchLogsFilters.AdditionalMetricCondition(condition.name(), operator, values);
    }

    private LogsPage searchDecisionLogs(ExecutionContext executionContext, LogsSearchQuery query, PageableImpl pageable) {
        var filters = AuthzDecisionLogFilters.builder()
            .apiIds(query.apiIds())
            .from(query.from())
            .to(query.to())
            .decisions(valuesOf(query.conditions(), StaticFilters.AUTHZ_DECISION.filterName()))
            .subjectIds(valuesOf(query.conditions(), StaticFilters.AUTHZ_SUBJECT_ID.filterName()))
            .actions(valuesOf(query.conditions(), StaticFilters.AUTHZ_ACTION.filterName()))
            .resourceIds(valuesOf(query.conditions(), StaticFilters.AUTHZ_RESOURCE_ID.filterName()))
            .callers(valuesOf(query.conditions(), StaticFilters.AUTHZ_CALLER.filterName()))
            .statuses(valuesOf(query.conditions(), StaticFilters.AUTHZ_STATUS.filterName()))
            .indeterminateCauses(valuesOf(query.conditions(), StaticFilters.AUTHZ_INDETERMINATE_CAUSE.filterName()))
            .errorTypes(valuesOf(query.conditions(), StaticFilters.AUTHZ_ERROR_TYPE.filterName()))
            .targetPdpIds(valuesOf(query.conditions(), StaticFilters.AUTHZ_PDP.filterName()))
            .matchedPolicyNames(valuesOf(query.conditions(), StaticFilters.AUTHZ_MATCHED_POLICY.filterName()))
            .policyGenerations(valuesOf(query.conditions(), StaticFilters.AUTHZ_POLICY_VERSION.filterName()))
            .requestIds(valuesOf(query.conditions(), StaticFilters.REQUEST_ID.filterName()))
            .reasonContains(firstValueOf(query.conditions(), StaticFilters.AUTHZ_REASON.filterName()))
            .build();
        var result = authzDecisionLogsCrudService.searchDecisionLogs(executionContext, filters, pageable);
        var entries = result
            .logs()
            .stream()
            .map(decision -> mapDecisionToLogEntry(decision, query.apisById()))
            .toList();
        return page(entries, result);
    }

    private static LogsPage page(List<LogEntry> entries, SearchLogsResponse<?> result) {
        return result.totalIsLowerBound() ? LogsPage.lowerBound(entries, result.total()) : new LogsPage(entries, result.total());
    }

    @Override
    public Optional<LogEntry> getDecision(String organizationId, String environmentId, String apiId, String eventId) {
        // Resolving the api through the accessible set is what scopes this read: an api the caller
        // cannot see yields empty, which the resource collapses into the same 404 as "no such decision".
        return loadAccessibleApi(organizationId, environmentId, apiId).flatMap(api ->
            authzDecisionLogsCrudService
                .findDecisionLog(new ExecutionContext(organizationId, environmentId), apiId, eventId)
                .map(decision ->
                    mapDecisionToLogEntry(
                        decision,
                        Map.of(apiId, new ApiReference(api.name(), api.type() == null ? null : api.type().name()))
                    )
                )
        );
    }

    private LogsPage searchGuardrailDecisionLogs(ExecutionContext executionContext, LogsSearchQuery query, PageableImpl pageable) {
        var text = firstValueOf(query.conditions(), StaticFilters.GUARDRAIL_SEARCH.filterName());
        var filters = GuardrailDecisionLogFilters.builder()
            .apiIds(query.apiIds())
            .from(query.from())
            .to(query.to())
            .guardrailIds(valuesOf(query.conditions(), StaticFilters.GUARDRAIL.filterName()))
            .outcomes(valuesOf(query.conditions(), StaticFilters.GUARDRAIL_OUTCOME.filterName()))
            .text(text)
            .textApiIds(query.textApiIds() == null ? Set.of() : query.textApiIds())
            .build();
        var result = guardrailDecisionLogsCrudService.searchDecisionLogs(executionContext, filters, pageable);
        var entries = result
            .logs()
            .stream()
            .map(decision -> mapGuardrailDecisionToLogEntry(decision, query.apisById()))
            .toList();
        return page(entries, result);
    }

    private LogEntry mapGuardrailDecisionToLogEntry(GuardrailDecisionLog decision, Map<String, ApiReference> apisById) {
        var apiRef = apisById != null ? apisById.get(decision.apiId()) : null;
        return LogEntry.builder()
            .apiId(decision.apiId())
            .apiName(apiRef != null ? apiRef.name() : null)
            .apiType(apiRef != null ? apiRef.apiType() : null)
            .timestamp(decision.timestamp() == null ? null : Instant.ofEpochMilli(decision.timestamp()))
            .requestId(decision.requestId())
            .guardrail(
                GuardrailDecision.builder()
                    .eventId(decision.eventId())
                    .guardrailId(decision.guardrailId())
                    .revision(decision.revision())
                    .checkpoint(decision.checkpoint())
                    .outcome(decision.outcome())
                    .enforced(decision.enforced())
                    .transformationType(decision.transformationType())
                    .verdict(decision.verdict())
                    .steps(stepsOf(decision.steps()))
                    .findings(findingsOf(decision.findings()))
                    .durationNanos(decision.durationNanos())
                    .build()
            )
            .build();
    }

    private static List<GuardrailDecision.Step> stepsOf(List<GuardrailDecisionLog.Step> steps) {
        if (steps == null) {
            return List.of();
        }
        return steps
            .stream()
            .map(step -> new GuardrailDecision.Step(step.guardrailPolicy(), step.verdict(), step.reason()))
            .toList();
    }

    private static List<GuardrailDecision.Finding> findingsOf(List<GuardrailDecisionLog.Finding> findings) {
        if (findings == null) {
            return List.of();
        }
        return findings
            .stream()
            .map(finding -> new GuardrailDecision.Finding(finding.guardrailPolicy(), finding.rule(), finding.location(), finding.effect()))
            .toList();
    }

    private static Set<String> valuesOf(List<FilterCondition> conditions, String filterName) {
        if (conditions == null) {
            return Set.of();
        }
        return conditions
            .stream()
            .filter(c -> filterName.equals(c.name()))
            .flatMap(c -> c.values().stream())
            .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    /**
     * CONTAINS takes a single needle. Blank entries are skipped rather than taken: the validator only
     * refuses a condition whose values are <em>all</em> blank, so a leading blank would otherwise drop
     * the clause and hand back the unfiltered set under an active filter chip.
     */
    private static String firstValueOf(List<FilterCondition> conditions, String filterName) {
        return valuesOf(conditions, filterName)
            .stream()
            .filter(v -> v != null && !v.isBlank())
            .findFirst()
            .orElse(null);
    }

    private LogEntry mapDecisionToLogEntry(AuthzDecisionLog decision, Map<String, ApiReference> apisById) {
        var apiRef = apisById != null ? apisById.get(decision.apiId()) : null;
        return LogEntry.builder()
            .apiId(decision.apiId())
            .apiName(apiRef != null ? apiRef.name() : null)
            .apiType(apiRef != null ? apiRef.apiType() : null)
            .timestamp(decision.timestamp() == null ? null : Instant.ofEpochMilli(decision.timestamp()))
            .requestId(decision.requestId())
            .gateway(decision.gatewayId())
            .authz(
                AuthzDecision.builder()
                    .eventId(decision.eventId())
                    .decision(decision.decision())
                    .outcome(decision.outcome())
                    .enforced(decision.enforced())
                    .indeterminateCause(decision.indeterminateCause())
                    .status(decision.status())
                    .caller(decision.caller())
                    .targetPdpId(decision.targetPdpId())
                    .policyGeneration(decision.policyGeneration())
                    .matchedRules(matchedRulesOf(decision.matchedRules()))
                    .reasons(decision.reasons())
                    .subjectType(decision.subjectType())
                    .subjectId(decision.subjectId())
                    .action(decision.action())
                    .resourceType(decision.resourceType())
                    .resourceId(decision.resourceId())
                    .batchId(decision.batchId())
                    .batchIndex(decision.batchIndex())
                    .batchSize(decision.batchSize())
                    .durationNanos(decision.durationNanos())
                    .errorType(decision.errorType())
                    .build()
            )
            .additionalMetrics(decision.additionalMetrics())
            .build();
    }

    private static List<AuthzDecision.MatchedRule> matchedRulesOf(List<AuthzDecisionLog.MatchedRule> matchedRules) {
        if (matchedRules == null) {
            return null;
        }
        return matchedRules
            .stream()
            .map(rule -> new AuthzDecision.MatchedRule(rule.id(), rule.name(), rule.version(), rule.effect()))
            .toList();
    }

    private LogEntry mapToLogEntry(BaseConnectionLog log, Map<String, ApiReference> apisById, boolean displaysEndUser) {
        var apiRef = apisById != null ? apisById.get(log.getApiId()) : null;
        var nativeMetrics = NativeMetrics.from(log.getAdditionalMetrics());
        return LogEntry.builder()
            .apiId(log.getApiId())
            .apiName(apiRef != null ? apiRef.name() : null)
            .apiType(apiRef != null ? apiRef.apiType() : null)
            .timestamp(parseTimestamp(log.getTimestamp()))
            .requestId(log.getRequestId())
            .method(log.getMethod() != null ? log.getMethod().name() : null)
            .clientIdentifier(log.getClientIdentifier())
            .planId(log.getPlanId())
            .applicationId(log.getApplicationId())
            .transactionId(log.getTransactionId())
            .traceId(log.getTraceId())
            .status(log.getStatus())
            .requestEnded(log.isRequestEnded())
            .gatewayResponseTime(safeToInteger(log.getGatewayResponseTime()))
            .gateway(log.getGateway())
            .uri(log.getUri())
            .endpoint(log.getEndpoint())
            .entrypointId(log.getEntrypointId())
            .host(log.getHost())
            .subscriptionId(log.getSubscriptionId())
            .user(displaysEndUser ? log.getUser() : null)
            .message(log.getMessage())
            .errorKey(log.getErrorKey())
            .errorComponentName(log.getErrorComponentName())
            .errorComponentType(log.getErrorComponentType())
            .warnings(mapWarnings(log.getWarnings()))
            .additionalMetrics(shownAdditionalMetrics(log.getAdditionalMetrics(), displaysEndUser))
            .customMetrics(log.getCustomMetrics())
            .mcpMethod(log.getMcpMethod())
            .apiProductId(log.getApiProductId())
            .connectionStatus(nativeMetrics.connectionStatus())
            .failureOrigin(nativeMetrics.failureOrigin(log.getErrorKey()))
            .clientId(nativeMetrics.clientId())
            .clientSoftwareName(nativeMetrics.clientSoftwareName())
            .clientSoftwareVersion(nativeMetrics.clientSoftwareVersion())
            .principal(displaysEndUser ? nativeMetrics.principal() : null)
            .brokerId(nativeMetrics.brokerId())
            .connectionDurationMs(nativeMetrics.connectionDurationMs())
            .build();
    }

    /** The raw map carries the Kafka principal too: it leaves with the {@code principal} field while the end user is hidden. */
    private static Map<String, Object> shownAdditionalMetrics(Map<String, Object> additionalMetrics, boolean displaysEndUser) {
        if (displaysEndUser || additionalMetrics == null || !additionalMetrics.containsKey(NativeApiMetricKeys.PRINCIPAL)) {
            return additionalMetrics;
        }
        var shown = new LinkedHashMap<>(additionalMetrics);
        shown.remove(NativeApiMetricKeys.PRINCIPAL);
        return shown;
    }

    /**
     * Key used by gravitee-reactor-native-kafka < 7.1 which mistakenly reported the connection
     * duration as a keyword (string) instead of the long-typed {@code long_…} key APIM reads.
     * Kept as a read fallback so documents indexed by those versions still expose their duration.
     */
    private static final String LEGACY_KEYWORD_CONNECTION_DURATION_MS = "keyword_native-kafka_connection-duration-ms";

    /**
     * Native Kafka connection fields hoisted from the {@code additional-metrics} map written by the
     * native gateway reporter. A row is a native connection log iff the connection-status metric is
     * present — the failure origin is only derived in that case, so HTTP error keys never go through
     * the Kafka classification table.
     */
    private record NativeMetrics(
        String connectionStatus,
        String clientId,
        String clientSoftwareName,
        String clientSoftwareVersion,
        String principal,
        String brokerId,
        Long connectionDurationMs,
        String failureSide
    ) {
        static NativeMetrics from(Map<String, Object> additionalMetrics) {
            if (additionalMetrics == null || additionalMetrics.isEmpty()) {
                return new NativeMetrics(null, null, null, null, null, null, null, null);
            }
            var duration = additionalMetrics.get(NativeApiMetricKeys.CONNECTION_DURATION_MS);
            if (duration == null) {
                duration = additionalMetrics.get(LEGACY_KEYWORD_CONNECTION_DURATION_MS);
            }
            return new NativeMetrics(
                asStringOrNull(additionalMetrics.get(NativeApiMetricKeys.CONNECTION_STATUS)),
                asStringOrNull(additionalMetrics.get(NativeApiMetricKeys.CLIENT_ID)),
                asStringOrNull(additionalMetrics.get(NativeApiMetricKeys.CLIENT_SOFTWARE_NAME)),
                asStringOrNull(additionalMetrics.get(NativeApiMetricKeys.CLIENT_SOFTWARE_VERSION)),
                asStringOrNull(additionalMetrics.get(NativeApiMetricKeys.PRINCIPAL)),
                asStringOrNull(additionalMetrics.get(NativeApiMetricKeys.BROKER_ID)),
                asLongOrNull(duration),
                asStringOrNull(additionalMetrics.get(NativeApiMetricKeys.FAILURE_SIDE))
            );
        }

        /**
         * The failure side written by the gateway at the catch point is authoritative; without it,
         * fall back to classifying the error key refined by the connection status.
         */
        io.gravitee.gamma.rest.core.observability.logs.model.FailureOrigin failureOrigin(String errorKey) {
            if (failureSide != null) {
                switch (failureSide) {
                    case NativeFailureOriginRules.FAILURE_SIDE_DOWNSTREAM:
                        return io.gravitee.gamma.rest.core.observability.logs.model.FailureOrigin.CLIENT_TO_GATEWAY;
                    case NativeFailureOriginRules.FAILURE_SIDE_UPSTREAM:
                        return io.gravitee.gamma.rest.core.observability.logs.model.FailureOrigin.GATEWAY_TO_BROKER;
                    case NativeFailureOriginRules.FAILURE_SIDE_INTERNAL:
                        return io.gravitee.gamma.rest.core.observability.logs.model.FailureOrigin.GATEWAY_INTERNAL;
                    default:
                    // Unrecognized side value: fall through to the heuristic.
                }
            }
            return connectionStatus != null ? FailureOriginClassifier.classify(errorKey, connectionStatus) : null;
        }

        private static String asStringOrNull(Object value) {
            return value != null ? String.valueOf(value) : null;
        }

        private static Long asLongOrNull(Object value) {
            if (value instanceof Number number) {
                return number.longValue();
            }
            if (value instanceof String text) {
                try {
                    return Long.parseLong(text.trim());
                } catch (NumberFormatException e) {
                    return null;
                }
            }
            return null;
        }
    }

    private List<LogEntry> enrichWithNames(ExecutionContext executionContext, List<LogEntry> entries) {
        var planIds = entries.stream().map(LogEntry::planId).filter(Objects::nonNull).distinct().toList();
        var planNameById = planIds.isEmpty()
            ? Map.<String, String>of()
            : planCrudService
                .findByIds(planIds)
                .stream()
                .filter(p -> p.getName() != null)
                .collect(Collectors.toMap(Plan::getId, Plan::getName, (a, b) -> a));

        var appIds = entries.stream().map(LogEntry::applicationId).filter(Objects::nonNull).distinct().toList();
        var appNameById = appIds.isEmpty()
            ? Map.<String, String>of()
            : applicationCrudService
                .findByIds(appIds, executionContext.getEnvironmentId())
                .stream()
                .filter(a -> a.getName() != null)
                .collect(Collectors.toMap(BaseApplicationEntity::getId, BaseApplicationEntity::getName, (a, b) -> a));

        var gatewayIds = entries.stream().map(LogEntry::gateway).filter(Objects::nonNull).distinct().toList();
        var gatewayHostnameById = gatewayIds.isEmpty()
            ? Map.<String, String>of()
            : instanceQueryService
                .findByIds(executionContext, gatewayIds)
                .stream()
                .filter(i -> i.getHostname() != null)
                .collect(Collectors.toMap(BaseInstance::getId, BaseInstance::getHostname, (a, b) -> a));

        var apiProductIds = entries.stream().map(LogEntry::apiProductId).filter(Objects::nonNull).collect(Collectors.toSet());
        var apiProductNameById = apiProductIds.isEmpty()
            ? Map.<String, String>of()
            : apiProductQueryService
                .findByEnvironmentIdAndIdIn(executionContext.getEnvironmentId(), apiProductIds)
                .stream()
                .filter(p -> p.getName() != null)
                .collect(Collectors.toMap(ApiProduct::getId, ApiProduct::getName, (a, b) -> a));

        return entries
            .stream()
            .map(entry ->
                entry
                    .toBuilder()
                    .planName(lookup(planNameById, entry.planId()))
                    .applicationName(lookup(appNameById, entry.applicationId()))
                    .gatewayHostname(lookup(gatewayHostnameById, entry.gateway()))
                    .apiProductName(
                        entry.apiProductId() == null ? STANDALONE_API_PRODUCT_NAME : lookup(apiProductNameById, entry.apiProductId())
                    )
                    .build()
            )
            .toList();
    }

    /**
     * Null-safe map lookup: the enrichment maps fall back to {@link Map#of()} (immutable, which throws
     * on {@code get(null)}) when there is nothing to resolve, and a log row may carry a null
     * plan/application/gateway id (e.g. anonymous calls). Guarding here keeps a single missing id from
     * failing the whole search.
     */
    private static String lookup(Map<String, String> namesById, String id) {
        return id == null ? null : namesById.get(id);
    }

    private static Instant parseTimestamp(String timestamp) {
        if (timestamp == null) {
            return null;
        }
        try {
            return OffsetDateTime.parse(timestamp).toInstant();
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private static Integer safeToInteger(long value) {
        return (int) Math.min(Integer.MAX_VALUE, value);
    }

    private HttpMethod toHttpMethod(String method) {
        try {
            return HttpMethod.valueOf(method);
        } catch (IllegalArgumentException e) {
            return HttpMethod.OTHER;
        }
    }

    private static List<LogEntryWarning> mapWarnings(List<ConnectionDiagnosticModel> warnings) {
        if (warnings == null) {
            return List.of();
        }
        return warnings
            .stream()
            .map(w -> new LogEntryWarning(w.getComponentType(), w.getComponentName(), w.getKey(), w.getMessage()))
            .toList();
    }

    private static void addStatusCodeGroupFilter(List<String> values, Set<String> statusCodeGroups) {
        for (String group : values) {
            HttpStatusCodeGroups.resolve(group).orElseThrow(() ->
                new ValidationDomainException("Unknown HTTP status code group: " + group)
            );
            statusCodeGroups.add(group.toUpperCase(java.util.Locale.ROOT));
        }
    }

    private static long parseResponseTime(String value) {
        if (value == null) {
            throw new ValidationDomainException("Invalid response time value: null");
        }
        try {
            return Long.parseLong(value.trim());
        } catch (NumberFormatException e) {
            throw new ValidationDomainException("Invalid response time value: " + value);
        }
    }

    private static int parseHttpStatus(String value) {
        if (value == null) {
            throw new ValidationDomainException("Invalid HTTP status code value: null");
        }
        int status;
        try {
            status = Integer.parseInt(value.trim());
        } catch (NumberFormatException e) {
            throw new ValidationDomainException("Invalid HTTP status code value: " + value);
        }
        if (status < HTTP_STATUS_MIN || status > HTTP_STATUS_MAX) {
            throw new ValidationDomainException(
                "Invalid HTTP status code: " + value + ". Must be between " + HTTP_STATUS_MIN + " and " + HTTP_STATUS_MAX + "."
            );
        }
        return status;
    }

    private static <T extends Comparable<T>> void applyNumericBound(
        NumericRangeAccumulator<T> accumulator,
        FilterOperator operator,
        T value
    ) {
        switch (operator) {
            case GTE -> accumulator.setGte(value);
            case LTE -> accumulator.setLte(value);
            case EQ -> accumulator.setBoth(value);
            default -> throw new IllegalStateException("Operator " + operator + " should have been rejected by filter validation");
        }
    }

    private static io.gravitee.apim.core.audit.model.AuditInfo currentAuditInfo(String organizationId, String environmentId) {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        io.gravitee.apim.core.audit.model.AuditActor actor;
        if (authentication != null && authentication.getName() != null) {
            actor = io.gravitee.apim.core.audit.model.AuditActor.builder().userId(authentication.getName()).build();
        } else {
            actor = io.gravitee.apim.core.audit.model.AuditActor.builder().userId("unknown").build();
        }
        return io.gravitee.apim.core.audit.model.AuditInfo.builder()
            .organizationId(organizationId)
            .environmentId(environmentId)
            .actor(actor)
            .build();
    }

    /**
     * Messages are stored per connection in a dedicated index, so this reads a different source from
     * every other method here — the connection documents say a client connected, these say what
     * flowed. An API that records no message logs simply has none, which surfaces as an empty page
     * rather than an error: the message content flags are off by default.
     */
    @Override
    public MessageLogsPage searchMessages(
        String organizationId,
        String environmentId,
        String apiId,
        String requestId,
        int page,
        int perPage
    ) {
        var executionContext = new ExecutionContext(organizationId, environmentId);
        var result = aggregatedMessageLogCrudService.searchApiAggregatedMessageLog(
            executionContext,
            apiId,
            requestId,
            new PageableImpl(page, perPage)
        );

        // Keep the total even when this page is empty: a page past the end is not the same as a
        // connection that recorded nothing, and the client needs the count to paginate back.
        var logs = result.logs() == null ? List.<AggregatedMessageLog>of() : result.logs();

        return new MessageLogsPage(logs.stream().map(ObservabilityLogsDataPortAdapter::mapToMessageLog).toList(), result.total());
    }

    private static MessageLog mapToMessageLog(AggregatedMessageLog log) {
        return MessageLog.builder()
            .requestId(log.getRequestId())
            .apiId(log.getApiId())
            .timestamp(log.getTimestamp())
            .clientIdentifier(log.getClientIdentifier())
            .correlationId(log.getCorrelationId())
            .parentCorrelationId(log.getParentCorrelationId())
            .operation(log.getOperation() != null ? log.getOperation().name() : null)
            .entrypoint(mapToMessage(log.getEntrypoint()))
            .endpoint(mapToMessage(log.getEndpoint()))
            .build();
    }

    private static MessageLog.Message mapToMessage(AggregatedMessageLog.Message message) {
        if (message == null) {
            return null;
        }
        return MessageLog.Message.builder()
            .id(message.getId())
            .timestamp(message.getTimestamp())
            .connectorId(message.getConnectorId())
            .payload(message.getPayload())
            .error(message.isError())
            .headers(message.getHeaders())
            .metadata(message.getMetadata())
            .build();
    }
}
