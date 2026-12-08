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
package fixtures.core.model;

import io.gravitee.apim.core.dashboard.model.DashboardWidget;
import java.time.Instant;
import java.util.List;

public final class DashboardWidgetFixtures {

    private static final DashboardWidget.TimeRange TIME_RANGE = DashboardWidget.TimeRange.builder()
        .from(Instant.parse("2025-10-07T06:50:30Z"))
        .to(Instant.parse("2025-12-07T11:35:30Z"))
        .build();

    private DashboardWidgetFixtures() {}

    /** One widget per way a request names the end user: a condition, a per-metric condition, a facet, a time-series facet. */
    public static List<DashboardWidget> namingTheEndUser() {
        return naming("USER", "alice", "HTTP_REQUESTS");
    }

    /** The same four ways, naming the Kafka principal of a native connection, hidden with the end user. */
    public static List<DashboardWidget> namingTheKafkaPrincipal() {
        return naming("NATIVE_PRINCIPAL", "orders-service", "NATIVE_CONNECTIONS_SUMMARY");
    }

    public static DashboardWidget measuresFilteringOnTheEndUser() {
        return namingTheEndUser().getFirst();
    }

    private static List<DashboardWidget> naming(String field, String value, String metric) {
        var condition = DashboardWidget.Filter.builder().name(field).operator("EQ").value(value).build();
        return List.of(
            widget(DashboardWidget.Request.builder().type("measures").filters(List.of(condition)).metrics(List.of(count(metric, null)))),
            widget(DashboardWidget.Request.builder().type("measures").metrics(List.of(count(metric, List.of(condition))))),
            widget(DashboardWidget.Request.builder().type("facets").by(List.of(field)).metrics(List.of(count(metric, null)))),
            widget(
                DashboardWidget.Request.builder()
                    .type("time-series")
                    .interval(3_600_000L)
                    .by(List.of(field))
                    .metrics(List.of(count(metric, null)))
            )
        );
    }

    private static DashboardWidget.MetricRequest count(String metric, List<DashboardWidget.Filter> filters) {
        return DashboardWidget.MetricRequest.builder().name(metric).measures(List.of("COUNT")).filters(filters).build();
    }

    private static DashboardWidget widget(DashboardWidget.Request.RequestBuilder request) {
        return DashboardWidget.builder()
            .id("end-user")
            .title("End user")
            .type("stats")
            .layout(DashboardWidget.Layout.builder().cols(1).rows(1).x(0).y(0).build())
            .request(request.timeRange(TIME_RANGE).build())
            .build();
    }
}
