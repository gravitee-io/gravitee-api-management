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
import io.gravitee.apim.core.observability.model.NumberRange;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.stream.Stream;

/**
 * @author Antoine CORDIER (antoine.cordier at graviteesource.com)
 * @author GraviteeSource Team
 */
public record TimeSeriesRequest(
    TimeRange timeRange,
    Long interval,
    List<Filter> filters,
    List<FacetMetricMeasuresRequest> metrics,
    List<FacetName> facets,
    Integer limit,
    List<NumberRange> ranges
) {
    public TimeSeriesRequest(TimeRange timeRange, Long interval, List<Filter> filters) {
        this(timeRange, interval, filters, List.of(), List.of(), null, List.of());
    }

    public TimeSeriesRequest emptyMetrics() {
        return new TimeSeriesRequest(timeRange, interval, filters, new ArrayList<>(), facets, limit, ranges);
    }

    public TimeSeriesRequest withFilters(List<Filter> filters) {
        return new TimeSeriesRequest(timeRange, interval, filters, metrics, facets, limit, ranges);
    }

    public ApiDataKind dataKind(Predicate<AdditionalMetricField> identifiesCaller) {
        return FilterSpec.dataKindOf(
            filters,
            Stream.ofNullable(metrics).flatMap(List::stream).map(FacetMetricMeasuresRequest::filters),
            facets,
            identifiesCaller
        );
    }

    /** The first end-user field this request names, as a condition, a per-metric condition or a facet. */
    public Optional<FilterSpec.Name> endUserNamed() {
        return FilterSpec.endUserNamed(
            filters,
            Stream.ofNullable(metrics).flatMap(List::stream).map(FacetMetricMeasuresRequest::filters),
            facets
        );
    }
}
