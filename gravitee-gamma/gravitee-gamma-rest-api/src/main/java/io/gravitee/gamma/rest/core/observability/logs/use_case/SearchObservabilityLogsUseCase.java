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
package io.gravitee.gamma.rest.core.observability.logs.use_case;

import io.gravitee.apim.core.UseCase;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.exception.ValidationDomainException;
import io.gravitee.common.utils.TimeProvider;
import io.gravitee.gamma.rest.core.observability.capabilities.domain_service.LogsReadDomainService;
import io.gravitee.gamma.rest.core.observability.exception.InvalidObservabilityQueryException;
import io.gravitee.gamma.rest.core.observability.filter.domain_service.EndUserDisplayDomainService;
import io.gravitee.gamma.rest.core.observability.filter.domain_service.ObservabilityFilterValidator;
import io.gravitee.gamma.rest.core.observability.filter.exception.UnsupportedObservabilityFilterException;
import io.gravitee.gamma.rest.core.observability.filter.model.ApiType;
import io.gravitee.gamma.rest.core.observability.filter.model.ExtensibleFilters;
import io.gravitee.gamma.rest.core.observability.filter.model.FilterCondition;
import io.gravitee.gamma.rest.core.observability.filter.model.FilterOperator;
import io.gravitee.gamma.rest.core.observability.filter.model.RecordType;
import io.gravitee.gamma.rest.core.observability.filter.model.Signal;
import io.gravitee.gamma.rest.core.observability.filter.model.StaticFilters;
import io.gravitee.gamma.rest.core.observability.filter.port.service_provider.EntrypointScopeProvider;
import io.gravitee.gamma.rest.core.observability.logs.domain_service.AccessibleApiScopeDomainService;
import io.gravitee.gamma.rest.core.observability.logs.domain_service.LogsExportAuditDomainService;
import io.gravitee.gamma.rest.core.observability.logs.exception.InvalidLogsExportException;
import io.gravitee.gamma.rest.core.observability.logs.exception.LogsExportForbiddenException;
import io.gravitee.gamma.rest.core.observability.logs.model.ApiReference;
import io.gravitee.gamma.rest.core.observability.logs.model.EntrypointScope;
import io.gravitee.gamma.rest.core.observability.logs.model.ExportLimits;
import io.gravitee.gamma.rest.core.observability.logs.model.ExportPageRead;
import io.gravitee.gamma.rest.core.observability.logs.model.LogsPage;
import io.gravitee.gamma.rest.core.observability.logs.model.LogsPageRequest;
import io.gravitee.gamma.rest.core.observability.logs.model.LogsSearchQuery;
import io.gravitee.gamma.rest.core.observability.logs.port.service_provider.ExportLimitsPort;
import io.gravitee.gamma.rest.core.observability.logs.port.service_provider.ObservabilityLogsDataPort;
import io.gravitee.gamma.rest.core.observability.logs.port.service_provider.ObservabilityLogsDataPort.AccessibleApi;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.AllArgsConstructor;

/**
 * Environment-wide log search returning light rows from the {@code v4-metrics} index. Validates
 * every incoming {@link FilterCondition} against the unified filter registry for the
 * {@link Signal#LOGS} signal, computes the RBAC-scoped API set via
 * {@link AccessibleApiScopeDomainService}, resolves the entrypoint scope (exact when the caller named
 * entrypoints, the registry's logs exclusion otherwise), and delegates the actual search to the data port.
 *
 * @author GraviteeSource Team
 */
@UseCase
@AllArgsConstructor
public class SearchObservabilityLogsUseCase {

    private final ObservabilityLogsDataPort logsDataPort;
    private final ObservabilityFilterValidator filterValidator;
    private final AccessibleApiScopeDomainService accessibleApiScope;
    private final EntrypointScopeProvider entrypointScopeProvider;
    private final EndUserDisplayDomainService endUserDisplay;
    private final ExportLimitsPort exportLimitsPort;
    private final LogsExportAuditDomainService exportAudit;
    private final LogsReadDomainService logsRead;

    /**
     * @param export reads one page of an export: uncounted, refused rather than clamped, cut at the export's cap, and
     *     recorded in the audit trail of the environment once read, unless the audit store fails: the failure is logged
     *     and the page is still served
     * @param auditInfo who reads, whose actor the audit entry names; an export page needs one naming a user, a search page
     *     none
     */
    public record Input(
        String organizationId,
        String environmentId,
        List<FilterCondition> filters,
        Instant from,
        Instant to,
        Integer page,
        Integer perPage,
        boolean export,
        AuditInfo auditInfo
    ) {
        public Input {
            if (export && (auditInfo == null || auditInfo.actor() == null || auditInfo.actor().userId() == null)) {
                throw new IllegalArgumentException("An export page is audited: it needs the user who reads it");
            }
        }

        public Input(
            String organizationId,
            String environmentId,
            List<FilterCondition> filters,
            Instant from,
            Instant to,
            Integer page,
            Integer perPage
        ) {
            this(organizationId, environmentId, filters, from, to, page, perPage, false, null);
        }
    }

    /**
     * @param exportLimits served on every search: the export panel needs the cap before an export starts
     * @param endUserDisplayed whether the organization shows the end user of a call; when not, no row carries one
     */
    public record Output(LogsPage data, int page, int perPage, ExportLimits exportLimits, boolean endUserDisplayed) {
        /** Whether the matches fill an export; absent when the page did not count them. */
        public Optional<Boolean> capReached() {
            var totalCount = data.totalCount();
            return totalCount.isPresent() ? Optional.of(exportLimits.reachedBy(totalCount.getAsLong())) : Optional.empty();
        }
    }

    public Output execute(Input input) {
        var exportReadableApis = input.export ? Optional.of(exportReadableApis(input)) : Optional.<List<AccessibleApi>>empty();
        var exportLimits = exportLimitsPort.exportLimits();
        var pageRequest = input.export
            ? LogsPageRequest.export(input.page, input.perPage, exportLimits)
            : LogsPageRequest.search(input.page, input.perPage);
        int page = pageRequest.page();
        int perPage = pageRequest.perPage();

        var conditions = withUriEqAsStartsWith(input.filters != null ? input.filters : List.<FilterCondition>of());

        filterValidator.validate(conditions, Signal.LOGS);
        var endUserDisplayed = endUserDisplay.displaysEndUser(input.organizationId);
        endUserDisplay.requireDisplayedIfNamed(endUserDisplayed, conditions.stream().map(FilterCondition::name));
        validateTimeRange(input.from, input.to);

        var recordType = extractRecordType(conditions);
        if (pageRequest.export()) {
            requireExportable(recordType);
        }
        var effectiveConditions = removeScopeConditions(conditions);
        EntrypointScope entrypointScope = null;
        if (recordType == RecordType.AUTHZ_DECISION) {
            rejectConditionsTheDecisionSearchCannotApply(effectiveConditions, recordType, DECISION_SUPPORTED_FILTERS);
        } else if (recordType == RecordType.GUARDRAIL_DECISION) {
            rejectConditionsTheDecisionSearchCannotApply(effectiveConditions, recordType, GUARDRAIL_DECISION_SUPPORTED_FILTERS);
        } else {
            rejectDecisionFiltersOnTheRequestSearch(effectiveConditions);
            // Entrypoints only exist on request documents: a decision search carries no scope.
            entrypointScope = resolveEntrypointScope(effectiveConditions);
            effectiveConditions = removeEntrypointConditions(effectiveConditions);
        }

        var accessibleApis = exportReadableApis.orElseGet(() -> logsDataPort.loadAccessibleApis(input.organizationId, input.environmentId));

        var userApiFilter = extractApiFilter(conditions);
        var effectiveApiTypes = narrowApiTypes(conditions);
        // Only a request scoped by kind reads calls by entrypoint; decisions carry none.
        var addingEntrypoints = recordType != RecordType.REQUEST || !hasApiTypeCondition(conditions)
            ? Set.<String>of()
            : entrypointScopeProvider.entrypointsAdding(effectiveApiTypes);
        var scope = accessibleApiScope.computeScope(accessibleApis, effectiveApiTypes, userApiFilter, addingEntrypoints);

        LogsPage result;
        if (scope.apiIds().isEmpty()) {
            result = pageRequest.export() ? LogsPage.EMPTY_UNCOUNTED : LogsPage.EMPTY;
        } else {
            var query = LogsSearchQuery.builder()
                .apiIds(scope.apiIds())
                .apisById(scope.apisById())
                .conditions(effectiveConditions)
                .from(input.from.toEpochMilli())
                .to(input.to.toEpochMilli())
                .page(page)
                .perPage(perPage)
                .maxRows(pageRequest.maxRows())
                .displaysEndUser(endUserDisplayed)
                .recordType(recordType)
                .entrypointScope(entrypointScope)
                .trafficScope(scope.trafficScope())
                .textApiIds(
                    recordType == RecordType.GUARDRAIL_DECISION ? apisNamed(searchText(effectiveConditions), scope.apisById()) : Set.of()
                )
                .build();

            result = logsDataPort.searchLogs(input.organizationId, input.environmentId, query);
        }

        // Once the page is read: a page refused or failing reads nothing. A page whose filters leave no API in scope is
        // recorded all the same, with no rows.
        if (pageRequest.export()) {
            recordExportPage(input, conditions, recordType, pageRequest, result);
        }
        return new Output(result, page, perPage, exportLimits, endUserDisplayed);
    }

    private void recordExportPage(
        Input input,
        List<FilterCondition> conditions,
        RecordType recordType,
        LogsPageRequest pageRequest,
        LogsPage result
    ) {
        var read = new ExportPageRead(
            conditions,
            input.from.toString(),
            input.to.toString(),
            recordType,
            pageRequest.page(),
            pageRequest.perPage(),
            result.data().size(),
            pageRequest.maxRows()
        );
        exportAudit.audit(input.organizationId, input.environmentId, input.auditInfo.actor(), read, TimeProvider.instantNow());
    }

    /**
     * The readable APIs of an export page, loaded once through the rule of the {@code logsRead} capability: they open the
     * gate, then scope the page. Refused before any setting is read when there are none.
     */
    private List<AccessibleApi> exportReadableApis(Input input) {
        var readableApis = logsRead.readableApis(input.organizationId, input.environmentId);
        if (readableApis.isEmpty()) {
            throw LogsExportForbiddenException.noLogAccess();
        }
        return readableApis;
    }

    /** An export reads request logs only. */
    private static void requireExportable(RecordType recordType) {
        if (recordType != RecordType.REQUEST) {
            throw InvalidLogsExportException.requestLogsOnly(recordType.name());
        }
    }

    /**
     * {@code EQ} on {@code URI} is the deprecated spelling of {@code STARTS_WITH}: the request URI has always been
     * matched by prefix, and links saved while the catalog advertised {@code EQ} must keep resolving.
     */
    private static List<FilterCondition> withUriEqAsStartsWith(List<FilterCondition> conditions) {
        return conditions
            .stream()
            .map(condition ->
                StaticFilters.URI.name().equals(condition.name()) && condition.operator() == FilterOperator.EQ
                    ? new FilterCondition(condition.name(), FilterOperator.STARTS_WITH, condition.values())
                    : condition
            )
            .toList();
    }

    private static void validateTimeRange(Instant from, Instant to) {
        if (from == null) {
            throw InvalidObservabilityQueryException.missingTimeRangeBound("from");
        }
        if (to == null) {
            throw InvalidObservabilityQueryException.missingTimeRangeBound("to");
        }
        if (from.isAfter(to)) {
            throw InvalidObservabilityQueryException.invalidTimeRange();
        }
    }

    /**
     * Which document contract the caller wants. Absent means request logs, so every existing consumer
     * keeps its behaviour untouched. A multi-valued condition is refused rather than truncated: the two
     * record kinds live in different indices with different shapes, so asking for both is a second
     * search, not a wider filter.
     */
    private static RecordType extractRecordType(List<FilterCondition> conditions) {
        var values = conditions
            .stream()
            .filter(c -> ExtensibleFilters.RECORD_TYPE.filterName().equals(c.name()))
            .flatMap(c -> c.values().stream())
            .distinct()
            .toList();
        if (values.size() > 1) {
            throw new ValidationDomainException(
                "Filter 'RECORD_TYPE' accepts a single value, was " + values + ". Search one record kind at a time.",
                "observability.filter.multiple_record_types"
            );
        }
        return values.stream().findFirst().map(RecordType::fromNameOrDefault).orElse(RecordType.REQUEST);
    }

    /** Predicates the decision search can express, on top of the api scope and the time range. */
    // Package-private so a test can assert set equality against the catalog: a filter offered on the
    // decisions screen but missing here is advertised and then refused with a 400.
    static final Set<String> DECISION_SUPPORTED_FILTERS = Set.of(
        StaticFilters.AUTHZ_DECISION.filterName(),
        StaticFilters.AUTHZ_SUBJECT_ID.filterName(),
        StaticFilters.AUTHZ_ACTION.filterName(),
        StaticFilters.AUTHZ_RESOURCE_ID.filterName(),
        StaticFilters.AUTHZ_CALLER.filterName(),
        StaticFilters.AUTHZ_STATUS.filterName(),
        StaticFilters.AUTHZ_INDETERMINATE_CAUSE.filterName(),
        StaticFilters.AUTHZ_ERROR_TYPE.filterName(),
        StaticFilters.AUTHZ_PDP.filterName(),
        StaticFilters.AUTHZ_MATCHED_POLICY.filterName(),
        StaticFilters.AUTHZ_REASON.filterName(),
        StaticFilters.AUTHZ_POLICY_VERSION.filterName(),
        StaticFilters.REQUEST_ID.filterName()
    );

    /**
     * Anything the decision search cannot express would be accepted and then dropped —
     * indistinguishable, to the caller, from a filter that matched everything.
     */
    private static void rejectConditionsTheDecisionSearchCannotApply(
        List<FilterCondition> conditions,
        RecordType recordType,
        Set<String> supported
    ) {
        var unsupported = conditions
            .stream()
            .map(FilterCondition::name)
            .filter(name -> !supported.contains(name))
            .distinct()
            .sorted()
            .toList();
        if (!unsupported.isEmpty()) {
            throw new ValidationDomainException(
                "Filters " +
                    unsupported +
                    " do not apply to RECORD_TYPE=" +
                    recordType.name() +
                    ". Supported: API, API_TYPE, " +
                    supported.stream().sorted().collect(Collectors.joining(", ")) +
                    " and the time range.",
                "observability.filter.not_applicable_to_decisions"
            );
        }
    }

    /** The predicates the Guardrail decision search can express, on top of the api scope and the time range. */
    // Package-private so a test can assert set equality against the catalog, like the allowlist above.
    static final Set<String> GUARDRAIL_DECISION_SUPPORTED_FILTERS = Set.of(
        StaticFilters.GUARDRAIL.filterName(),
        StaticFilters.GUARDRAIL_OUTCOME.filterName(),
        StaticFilters.GUARDRAIL_SEARCH.filterName()
    );

    /** Filters only decision records carry; {@code REQUEST_ID} is the one the request search reads too. */
    // Package-private so a test can assert set equality against the catalog, like the allowlist above.
    static final Set<String> DECISION_ONLY_FILTERS = DECISION_SUPPORTED_FILTERS.stream()
        .filter(name -> !StaticFilters.REQUEST_ID.filterName().equals(name))
        .collect(Collectors.toUnmodifiableSet());

    /**
     * Request documents hold none of the decision fields, so such a condition can only mean the caller forgot
     * to ask for decision records. Said so, rather than the translator's generic "not yet supported".
     */
    private static void rejectDecisionFiltersOnTheRequestSearch(List<FilterCondition> conditions) {
        conditions
            .stream()
            .map(FilterCondition::name)
            .filter(DECISION_ONLY_FILTERS::contains)
            .findFirst()
            .ifPresent(name -> {
                throw UnsupportedObservabilityFilterException.requiresDecisionRecordType(name);
            });
        conditions
            .stream()
            .map(FilterCondition::name)
            .filter(GUARDRAIL_DECISION_SUPPORTED_FILTERS::contains)
            .findFirst()
            .ifPresent(name -> {
                throw UnsupportedObservabilityFilterException.requiresGuardrailDecisionRecordType(name);
            });
    }

    private static Set<String> extractApiFilter(List<FilterCondition> conditions) {
        return conditions
            .stream()
            .filter(c -> "API".equals(c.name()))
            .flatMap(c -> c.values().stream())
            .collect(Collectors.toSet());
    }

    private static boolean hasApiTypeCondition(List<FilterCondition> conditions) {
        return conditions.stream().anyMatch(c -> "API_TYPE".equals(c.name()));
    }

    /**
     * Narrows {@link ApiType#SEARCHED_ON_LOGS} when the caller supplies an explicit
     * {@code API_TYPE} filter. Values are intersected with the supported set so that an
     * unsupported type (e.g. {@code EDGE}) simply yields an empty scope instead of an error.
     */
    private static Set<ApiType> narrowApiTypes(List<FilterCondition> conditions) {
        var requested = conditions
            .stream()
            .filter(c -> "API_TYPE".equals(c.name()))
            .flatMap(c -> c.values().stream())
            .flatMap(v -> {
                try {
                    return Stream.of(ApiType.valueOf(v));
                } catch (IllegalArgumentException e) {
                    return Stream.empty();
                }
            })
            .collect(Collectors.toSet());

        if (requested.isEmpty()) {
            return ApiType.SEARCHED_ON_LOGS;
        }
        requested.retainAll(ApiType.SEARCHED_ON_LOGS);
        return requested;
    }

    private static List<FilterCondition> removeScopeConditions(List<FilterCondition> conditions) {
        return conditions
            .stream()
            .filter(
                c -> !"API".equals(c.name()) && !"API_TYPE".equals(c.name()) && !ExtensibleFilters.RECORD_TYPE.filterName().equals(c.name())
            )
            .toList();
    }

    /**
     * An explicit {@code ENTRYPOINT} condition is exact. Without one, the search leaves out only the entrypoints
     * the registry keeps outside the logs scope, so an entrypoint the registry does not know and a request
     * refused before an entrypoint was selected both stay visible. The scope replaces the conditions it was
     * built from: the data port translates it as a single predicate.
     */
    private EntrypointScope resolveEntrypointScope(List<FilterCondition> conditions) {
        var explicitValues = conditions
            .stream()
            .filter(SearchObservabilityLogsUseCase::isEntrypointCondition)
            .flatMap(condition -> condition.values().stream())
            .toList();
        return explicitValues.isEmpty()
            ? EntrypointScope.excluding(entrypointScopeProvider.excludedFromLogs())
            : EntrypointScope.exactly(explicitValues);
    }

    private static List<FilterCondition> removeEntrypointConditions(List<FilterCondition> conditions) {
        return conditions
            .stream()
            .filter(condition -> !isEntrypointCondition(condition))
            .toList();
    }

    private static boolean isEntrypointCondition(FilterCondition condition) {
        return StaticFilters.ENTRYPOINT.filterName().equals(condition.name());
    }

    private static String searchText(List<FilterCondition> conditions) {
        return conditions
            .stream()
            .filter(condition -> StaticFilters.GUARDRAIL_SEARCH.filterName().equals(condition.name()))
            .flatMap(condition -> condition.values().stream())
            .findFirst()
            .orElse(null);
    }

    /** The APIs of the scope whose name holds the search text, in any case: the proxy name a row shows is searchable too. */
    private static Set<String> apisNamed(String text, Map<String, ApiReference> apisById) {
        if (text == null || text.isBlank() || apisById == null) {
            return Set.of();
        }
        var needle = text.trim().toLowerCase(Locale.ROOT);
        return apisById
            .entrySet()
            .stream()
            .filter(entry -> entry.getValue() != null && entry.getValue().name() != null)
            .filter(entry -> entry.getValue().name().toLowerCase(Locale.ROOT).contains(needle))
            .map(Map.Entry::getKey)
            .collect(Collectors.toSet());
    }
}
