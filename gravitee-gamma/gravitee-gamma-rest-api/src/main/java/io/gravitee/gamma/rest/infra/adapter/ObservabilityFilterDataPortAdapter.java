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

import io.gravitee.apim.core.analytics_engine.model.AnalyticsScope;
import io.gravitee.apim.core.analytics_engine.use_case.GetFilterValuesUseCase;
import io.gravitee.apim.core.analytics_engine.use_case.ResolveFilterLabelsUseCase;
import io.gravitee.apim.core.audit.model.AuditActor;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.exception.ValidationDomainException;
import io.gravitee.gamma.rest.core.observability.filter.exception.FilterCatalogDriftException;
import io.gravitee.gamma.rest.core.observability.filter.model.ApiType;
import io.gravitee.gamma.rest.core.observability.filter.model.FilterValue;
import io.gravitee.gamma.rest.core.observability.filter.model.FilterValuesPage;
import io.gravitee.gamma.rest.core.observability.filter.port.service_provider.EntrypointScopeProvider;
import io.gravitee.gamma.rest.core.observability.filter.port.service_provider.ObservabilityFilterDataPort;
import io.gravitee.rest.api.idp.api.authentication.UserDetails;
import io.gravitee.rest.api.service.common.ExecutionContext;
import io.gravitee.rest.api.service.common.GraviteeContext;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * {@link ObservabilityFilterDataPort} adapter that delegates to the platform's analytics use cases
 * ({@link GetFilterValuesUseCase}, {@link ResolveFilterLabelsUseCase}) — they already own the
 * Elasticsearch distinct-value translation, the management-DB name lookups, and the caller-scoped
 * authorized-API set. This reuses the proven logs/analytics machinery instead of re-implementing it,
 * keeping the unified Gamma surface a thin, vocabulary-driven facade over it.
 *
 * <p>The audit/actor context (organization, environment, user) is read from the ambient request
 * state ({@link GraviteeContext} + the Spring security principal), mirroring how the apim management
 * resources build their {@link AuditInfo}.
 *
 * @author GraviteeSource Team
 */
@RequiredArgsConstructor
public class ObservabilityFilterDataPortAdapter implements ObservabilityFilterDataPort {

    private final GetFilterValuesUseCase getFilterValuesUseCase;
    private final ResolveFilterLabelsUseCase resolveFilterLabelsUseCase;
    private final EntrypointScopeProvider entrypointScopeProvider;

    @Override
    public FilterValuesPage listKeywordValues(
        String filterName,
        String query,
        Long from,
        Long to,
        int page,
        int perPage,
        Set<ApiType> apiTypes,
        String apiProduct
    ) {
        try {
            Instant fromInstant = from != null ? Instant.ofEpochMilli(from) : null;
            Instant toInstant = to != null ? Instant.ofEpochMilli(to) : null;
            Set<io.gravitee.definition.model.v4.ApiType> platformApiTypes = apiTypes == null || apiTypes.isEmpty()
                ? Set.of()
                : apiTypes
                    .stream()
                    .flatMap(apiType -> ApiTypeAdapter.toDefinition(apiType).stream())
                    .collect(Collectors.toSet());
            var output = getFilterValuesUseCase.execute(
                new GetFilterValuesUseCase.Input(
                    currentAuditInfo(),
                    filterName,
                    fromInstant,
                    toInstant,
                    page,
                    perPage,
                    query,
                    platformApiTypes,
                    AnalyticsScope.MANAGEMENT,
                    apiTypes == null ? Set.of() : entrypointScopeProvider.entrypointsAdding(apiTypes),
                    apiProduct
                )
            );
            var valuesPage = output.valuesPage();
            List<FilterValue> data = valuesPage.data().stream().map(ObservabilityFilterDataPortAdapter::toCoreValue).toList();
            // Every platform path reports a total (OBS-253). The lower bound below only guards a path that
            // stops doing so: it reads as the last page, so the dropdown stops loading there.
            long total = valuesPage.totalFilteredCount() != null
                ? valuesPage.totalFilteredCount()
                : (long) (page - 1) * perPage + data.size();
            return new FilterValuesPage(data, total);
        } catch (ValidationDomainException | UnsupportedOperationException e) {
            // Page bounds and unlistable filters are refused by the use case before this call, so what the
            // platform rejects here is a filter its catalog or its store does not know: drift, not caller input.
            throw new FilterCatalogDriftException(filterName, e);
        }
    }

    @Override
    public List<ResolvedLabels> resolveLabels(List<ResolveRequest> requests, String apiProduct) {
        var entries = requests
            .stream()
            .map(r -> new ResolveFilterLabelsUseCase.Entry(r.filterName(), r.ids()))
            .toList();
        var output = resolveFilterLabelsUseCase.execute(new ResolveFilterLabelsUseCase.Input(currentAuditInfo(), entries, apiProduct));
        return output
            .entries()
            .stream()
            .map(e -> new ResolvedLabels(e.filterName(), e.labels()))
            .toList();
    }

    /**
     * id-based filters carry the entity id in {@code FilterValue.id} and the display name in
     * {@code value}; the unified wire contract sends the id as the value and the name as the label.
     * Direct-value filters have a {@code null} id, so the raw value is the wire value with no label.
     */
    private static FilterValue toCoreValue(io.gravitee.apim.core.analytics_engine.model.FilterValue value) {
        return value.id() != null ? new FilterValue(value.id(), value.value()) : new FilterValue(value.value(), null);
    }

    private static AuditInfo currentAuditInfo() {
        ExecutionContext executionContext = GraviteeContext.getExecutionContext();
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        AuditActor actor;
        if (authentication != null && authentication.getPrincipal() instanceof UserDetails user) {
            actor = AuditActor.builder().userId(user.getUsername()).userSource(user.getSource()).userSourceId(user.getSourceId()).build();
        } else {
            String userId = (authentication != null && authentication.getPrincipal() != null)
                ? authentication.getPrincipal().toString()
                : "unknown";
            actor = AuditActor.builder().userId(userId).build();
        }
        return AuditInfo.builder()
            .organizationId(executionContext.getOrganizationId())
            .environmentId(executionContext.getEnvironmentId())
            .actor(actor)
            .build();
    }
}
