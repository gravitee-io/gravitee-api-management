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
package io.gravitee.apim.core.analytics_engine.use_case;

import io.gravitee.apim.core.UseCase;
import io.gravitee.apim.core.analytics_engine.domain_service.AnalyticsQueryContextLoaderResolver;
import io.gravitee.apim.core.analytics_engine.domain_service.AnalyticsQueryValidator;
import io.gravitee.apim.core.analytics_engine.domain_service.BucketNamesPostProcessor;
import io.gravitee.apim.core.analytics_engine.domain_service.EndUserDisplaySettingDomainService;
import io.gravitee.apim.core.analytics_engine.domain_service.QueryFilterTransformer;
import io.gravitee.apim.core.analytics_engine.domain_service.UnitEnrichmentPostProcessor;
import io.gravitee.apim.core.analytics_engine.model.AnalyticsQueryContext;
import io.gravitee.apim.core.analytics_engine.model.AnalyticsScope;
import io.gravitee.apim.core.analytics_engine.model.FacetMetricMeasuresRequest;
import io.gravitee.apim.core.analytics_engine.model.Filter;
import io.gravitee.apim.core.analytics_engine.model.TimeSeriesRequest;
import io.gravitee.apim.core.analytics_engine.model.TimeSeriesResponse;
import io.gravitee.apim.core.analytics_engine.query_service.AnalyticsEngineQueryService;
import io.gravitee.apim.core.analytics_engine.service_provider.AnalyticsQueryContextProvider;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.rest.api.service.common.ExecutionContext;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * @author Antoine CORDIER (antoine.cordier at graviteesource.com)
 * @author GraviteeSource Team
 */
@UseCase
public class ComputeTimeSeriesUseCase {

    private final AnalyticsQueryContextProvider queryContextProvider;

    private final AnalyticsQueryValidator validator;

    private final List<QueryFilterTransformer> filterTransformers;

    private final BucketNamesPostProcessor bucketNamesPostprocessor;

    private final UnitEnrichmentPostProcessor unitEnrichmentPostProcessor;

    private final AnalyticsQueryContextLoaderResolver contextLoader;

    private final EndUserDisplaySettingDomainService endUserDisplaySetting;

    public ComputeTimeSeriesUseCase(
        AnalyticsQueryContextProvider queryContextProvider,
        AnalyticsQueryValidator validator,
        List<QueryFilterTransformer> filterTransformers,
        BucketNamesPostProcessor bucketNamesPostprocessor,
        UnitEnrichmentPostProcessor unitEnrichmentPostProcessor,
        AnalyticsQueryContextLoaderResolver contextLoader,
        EndUserDisplaySettingDomainService endUserDisplaySetting
    ) {
        this.queryContextProvider = queryContextProvider;
        this.validator = validator;
        this.filterTransformers = filterTransformers;
        this.bucketNamesPostprocessor = bucketNamesPostprocessor;
        this.unitEnrichmentPostProcessor = unitEnrichmentPostProcessor;
        this.contextLoader = contextLoader;
        this.endUserDisplaySetting = endUserDisplaySetting;
    }

    public record Input(AuditInfo auditInfo, TimeSeriesRequest request, AnalyticsScope scope) {
        public Input(AuditInfo auditInfo, TimeSeriesRequest request) {
            this(auditInfo, request, AnalyticsScope.MANAGEMENT);
        }
    }

    public record Output(TimeSeriesResponse response) {}

    public Output execute(Input input) {
        input.request.endUserNamed().ifPresent(named -> endUserDisplaySetting.requireDisplayed(input.auditInfo.organizationId(), named));
        validator.validateTimeSeriesRequest(input.request);
        return compute(
            contextLoader.load(input.auditInfo, input.scope(), input.request.dataKind(queryContextProvider::identifiesCaller)),
            input.request
        );
    }

    /**
     * Runs a query already authorized by the caller.
     * {@code authorizedApiIds} is the only API set applied. Portal navigation and management permissions are not consulted.
     * The end-user setting ({@code logging.user.displayed}) still applies: a request naming an end-user field ({@code USER},
     * {@code NATIVE_PRINCIPAL}) is refused while the organization does not display the end user.
     */
    public Output executeForApis(AuditInfo auditInfo, TimeSeriesRequest request, Set<String> authorizedApiIds) {
        request.endUserNamed().ifPresent(named -> endUserDisplaySetting.requireDisplayed(auditInfo.organizationId(), named));
        validator.validateTimeSeriesRequest(request);
        return compute(AnalyticsQueryContext.forApis(auditInfo, authorizedApiIds), request);
    }

    private Output compute(AnalyticsQueryContext analyticsContext, TimeSeriesRequest request) {
        var queryContext = queryContextProvider.resolve(request);

        var responses = executeQueries(analyticsContext.executionContext(), analyticsContext, queryContext);

        var response = TimeSeriesResponse.merge(responses);

        var mappedResponse = bucketNamesPostprocessor.mapBucketNames(analyticsContext, request.facets(), response);

        var enriched = unitEnrichmentPostProcessor.enrichUnits(mappedResponse, request.metrics());

        return new Output(enriched);
    }

    private List<TimeSeriesResponse> executeQueries(
        ExecutionContext executionContext,
        AnalyticsQueryContext analyticsContext,
        Map<AnalyticsEngineQueryService, TimeSeriesRequest> queryContext
    ) {
        var responses = new ArrayList<TimeSeriesResponse>();

        queryContext.forEach((queryService, request) -> {
            var filters = transformFilters(analyticsContext, request.filters());
            var metrics = request
                .metrics()
                .stream()
                .map(m -> transformMetricFilters(analyticsContext, m))
                .toList();

            responses.add(
                queryService.searchTimeSeries(
                    executionContext,
                    new TimeSeriesRequest(
                        request.timeRange(),
                        request.interval(),
                        filters,
                        metrics,
                        request.facets(),
                        request.limit(),
                        request.ranges()
                    )
                )
            );
        });
        return responses;
    }

    private List<Filter> transformFilters(AnalyticsQueryContext context, List<Filter> filters) {
        List<Filter> result = new ArrayList<>(filters);
        for (var transformer : filterTransformers) {
            result = transformer.transform(context, result);
        }
        return result;
    }

    private FacetMetricMeasuresRequest transformMetricFilters(AnalyticsQueryContext context, FacetMetricMeasuresRequest metric) {
        if (metric.filters() == null || metric.filters().isEmpty()) {
            return metric;
        }
        return metric.withFilters(transformFilters(context, metric.filters()));
    }
}
