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
package io.gravitee.rest.api.management.v2.rest.mapper;

import io.gravitee.apim.core.analytics_engine.model.FilterValue;
import io.gravitee.apim.core.analytics_engine.model.FilterValuesPage;
import io.gravitee.apim.core.observability.model.NumberRange;
import io.gravitee.rest.api.management.v2.rest.model.Pagination;
import io.gravitee.rest.api.management.v2.rest.model.analytics.engine.ApiName;
import io.gravitee.rest.api.management.v2.rest.model.analytics.engine.ApiSpec;
import io.gravitee.rest.api.management.v2.rest.model.analytics.engine.ApiSpecsResponse;
import io.gravitee.rest.api.management.v2.rest.model.analytics.engine.FacetSpec;
import io.gravitee.rest.api.management.v2.rest.model.analytics.engine.FacetSpecsResponse;
import io.gravitee.rest.api.management.v2.rest.model.analytics.engine.FilterName;
import io.gravitee.rest.api.management.v2.rest.model.analytics.engine.FilterSpec;
import io.gravitee.rest.api.management.v2.rest.model.analytics.engine.FilterSpecRange;
import io.gravitee.rest.api.management.v2.rest.model.analytics.engine.FilterSpecsResponse;
import io.gravitee.rest.api.management.v2.rest.model.analytics.engine.FilterValueItem;
import io.gravitee.rest.api.management.v2.rest.model.analytics.engine.FilterValuesResponse;
import io.gravitee.rest.api.management.v2.rest.model.analytics.engine.MetricSpec;
import io.gravitee.rest.api.management.v2.rest.model.analytics.engine.MetricSpecsResponse;
import io.gravitee.rest.api.management.v2.rest.model.analytics.engine.ObservabilityFilterName;
import io.gravitee.rest.api.management.v2.rest.pagination.PaginationInfo;
import io.gravitee.rest.api.management.v2.rest.resource.param.PaginationParam;
import java.util.List;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.MappingConstants;
import org.mapstruct.ValueMapping;
import org.mapstruct.factory.Mappers;

@Mapper
public interface AnalyticsDefinitionMapper {
    AnalyticsDefinitionMapper INSTANCE = Mappers.getMapper(AnalyticsDefinitionMapper.class);

    ApiSpec mapApiSpec(io.gravitee.apim.core.analytics_engine.model.ApiSpec apiSpec);

    List<ApiSpec> mapApiSpecs(List<io.gravitee.apim.core.analytics_engine.model.ApiSpec> apiSpecs);

    default ApiSpecsResponse toApiSpecsResponse(List<io.gravitee.apim.core.analytics_engine.model.ApiSpec> apiSpecs) {
        return new ApiSpecsResponse().data(mapApiSpecs(apiSpecs));
    }

    MetricSpec mapMetricSpec(io.gravitee.apim.core.analytics_engine.model.MetricSpec metricSpec);

    // The analytics engine rejects the observability-only filters (AnalyticsQueryValidator) — they
    // must never appear on analytics metric filter lists.
    @ValueMapping(source = "PAYLOAD", target = MappingConstants.THROW_EXCEPTION)
    @ValueMapping(source = "ERROR_KEY", target = MappingConstants.THROW_EXCEPTION)
    @ValueMapping(source = "REQUEST_ID", target = MappingConstants.THROW_EXCEPTION)
    @ValueMapping(source = "TRANSACTION_ID", target = MappingConstants.THROW_EXCEPTION)
    // LOGS-only, like the four above: no analytics dimension, so it must never appear on a metric filter list.
    @ValueMapping(source = "NATIVE_CLIENT_SOFTWARE_VERSION", target = MappingConstants.THROW_EXCEPTION)
    // LOGS-only too: uri is the only path a log document carries, and HTTP_PATH is its analytics counterpart.
    @ValueMapping(source = "URI", target = MappingConstants.THROW_EXCEPTION)
    // Internal: built by the back end from a module's API kinds, never part of the catalog.
    @ValueMapping(source = "TRAFFIC_SCOPE", target = MappingConstants.THROW_EXCEPTION)
    FilterName mapAnalyticsFilterName(io.gravitee.apim.core.analytics_engine.model.FilterSpec.Name name);

    List<MetricSpec> mapMetricSpecs(List<io.gravitee.apim.core.analytics_engine.model.MetricSpec> metricSpecs);

    default MetricSpecsResponse toMetricSpecsResponse(List<io.gravitee.apim.core.analytics_engine.model.MetricSpec> metricSpecs) {
        return new MetricSpecsResponse().data(mapMetricSpecs(metricSpecs));
    }

    FacetSpec mapFacetSpec(io.gravitee.apim.core.analytics_engine.model.FacetSpec facetSpec);

    List<FacetSpec> mapFacetSpecs(List<io.gravitee.apim.core.analytics_engine.model.FacetSpec> facetSpecs);

    default FacetSpecsResponse toFacetSpecsResponse(List<io.gravitee.apim.core.analytics_engine.model.FacetSpec> facetSpecs) {
        return new FacetSpecsResponse().data(mapFacetSpecs(facetSpecs));
    }

    @Mapping(source = "from", target = "min")
    @Mapping(source = "to", target = "max")
    FilterSpecRange mapRange(NumberRange range);

    @Mapping(source = "apis", target = "apiTypes")
    FilterSpec mapFilterSpec(io.gravitee.apim.core.analytics_engine.model.FilterSpec filterSpec);

    @ValueMapping(source = "TRAFFIC_SCOPE", target = MappingConstants.THROW_EXCEPTION)
    ObservabilityFilterName mapObservabilityFilterName(io.gravitee.apim.core.analytics_engine.model.FilterSpec.Name name);

    ApiName mapApiSpecName(io.gravitee.apim.core.analytics_engine.model.ApiSpec.Name name);

    List<ApiName> mapApiSpecNames(List<io.gravitee.apim.core.analytics_engine.model.ApiSpec.Name> names);

    List<FilterSpec> mapFilterSpecs(List<io.gravitee.apim.core.analytics_engine.model.FilterSpec> filterSpecs);

    default FilterSpecsResponse toFilterSpecsResponse(List<io.gravitee.apim.core.analytics_engine.model.FilterSpec> filterSpecs) {
        return new FilterSpecsResponse().data(mapFilterSpecs(filterSpecs));
    }

    FilterValueItem mapFilterValue(FilterValue filterValue);

    List<FilterValueItem> mapFilterValues(List<FilterValue> filterValues);

    default FilterValuesResponse toFilterValuesResponse(FilterValuesPage page, int pageNumber, int perPage) {
        var data = mapFilterValues(page.data());
        var total = page.totalFilteredCount();
        var pagination = total == null
            ? new Pagination().page(pageNumber).perPage(perPage).pageItemsCount(data.size())
            : PaginationInfo.computePaginationInfo(total, data.size(), new PaginationParam(pageNumber, perPage));
        return new FilterValuesResponse().data(data).pagination(pagination);
    }
}
