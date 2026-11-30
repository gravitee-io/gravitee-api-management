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
package io.gravitee.apim.core.dashboard.model;

import io.gravitee.apim.core.analytics_engine.model.FilterSpec;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Stream;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * @author Antoine CORDIER (antoine.cordier at graviteesource.com)
 * @author GraviteeSource Team
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder(toBuilder = true)
public class Dashboard {

    private static final String END_USER = FilterSpec.Name.USER.name();

    private String id;
    private String environmentId;
    private String name;
    private String createdBy;
    private ZonedDateTime createdAt;
    private ZonedDateTime lastModified;
    private Map<String, String> labels;
    private List<DashboardWidget> widgets;

    /** Whether a widget's condition or per-metric condition holds an end-user value: the identity itself. */
    public boolean holdsEndUserValues() {
        return widgetFilters().anyMatch(filter -> END_USER.equals(filter.getName()) && filter.getValue() != null);
    }

    /** A copy whose end-user conditions keep their name and operator but lose their value. */
    public Dashboard withoutEndUserValues() {
        if (widgets == null) {
            return this;
        }
        return toBuilder().widgets(widgets.stream().map(Dashboard::withoutEndUserValues).toList()).build();
    }

    /** Whether a widget's request names the end user ({@code USER}) as a condition, a per-metric condition or a facet. */
    public boolean namesEndUser() {
        return Stream.ofNullable(widgets)
            .flatMap(List::stream)
            .map(DashboardWidget::getRequest)
            .filter(Objects::nonNull)
            .anyMatch(DashboardWidgetRequestMapper::namesEndUser);
    }

    private Stream<DashboardWidget.Filter> widgetFilters() {
        var requests = Stream.ofNullable(widgets).flatMap(List::stream).map(DashboardWidget::getRequest).filter(Objects::nonNull).toList();
        var requestFilters = requests.stream().flatMap(request -> Stream.ofNullable(request.getFilters()).flatMap(List::stream));
        var metricFilters = requests
            .stream()
            .flatMap(request -> Stream.ofNullable(request.getMetrics()).flatMap(List::stream))
            .flatMap(metric -> Stream.ofNullable(metric.getFilters()).flatMap(List::stream));
        return Stream.concat(requestFilters, metricFilters);
    }

    private static DashboardWidget withoutEndUserValues(DashboardWidget widget) {
        var request = widget.getRequest();
        if (request == null) {
            return widget;
        }
        var metrics = request.getMetrics() == null
            ? null
            : request
                .getMetrics()
                .stream()
                .map(metric -> metric.toBuilder().filters(withoutEndUserValues(metric.getFilters())).build())
                .toList();
        return widget
            .toBuilder()
            .request(request.toBuilder().filters(withoutEndUserValues(request.getFilters())).metrics(metrics).build())
            .build();
    }

    private static List<DashboardWidget.Filter> withoutEndUserValues(List<DashboardWidget.Filter> filters) {
        if (filters == null) {
            return null;
        }
        return filters
            .stream()
            .map(filter ->
                END_USER.equals(filter.getName()) ? new DashboardWidget.Filter(filter.getName(), filter.getOperator(), null) : filter
            )
            .toList();
    }
}
