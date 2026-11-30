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

    private static final DashboardWidget.Filter END_USER_CONDITION = DashboardWidget.Filter.builder()
        .name("USER")
        .operator("EQ")
        .value("alice")
        .build();

    private DashboardWidgetFixtures() {}

    /** One widget per way a request names the end user: a condition, a per-metric condition, a facet, a time-series facet. */
    public static List<DashboardWidget> namingTheEndUser() {
        return List.of(
            widget(
                DashboardWidget.Request.builder().type("measures").filters(List.of(END_USER_CONDITION)).metrics(List.of(httpRequests()))
            ),
            widget(DashboardWidget.Request.builder().type("measures").metrics(List.of(httpRequests(List.of(END_USER_CONDITION))))),
            widget(DashboardWidget.Request.builder().type("facets").by(List.of("USER")).metrics(List.of(httpRequests()))),
            widget(
                DashboardWidget.Request.builder()
                    .type("time-series")
                    .interval(3_600_000L)
                    .by(List.of("USER"))
                    .metrics(List.of(httpRequests()))
            )
        );
    }

    public static DashboardWidget measuresFilteringOnTheEndUser() {
        return namingTheEndUser().getFirst();
    }

    private static DashboardWidget.MetricRequest httpRequests() {
        return httpRequests(null);
    }

    private static DashboardWidget.MetricRequest httpRequests(List<DashboardWidget.Filter> filters) {
        return DashboardWidget.MetricRequest.builder().name("HTTP_REQUESTS").measures(List.of("COUNT")).filters(filters).build();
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
