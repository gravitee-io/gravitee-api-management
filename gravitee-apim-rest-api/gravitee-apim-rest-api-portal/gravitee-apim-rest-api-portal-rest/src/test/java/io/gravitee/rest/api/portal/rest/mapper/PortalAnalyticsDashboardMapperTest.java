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
package io.gravitee.rest.api.portal.rest.mapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.gravitee.apim.core.dashboard.model.DashboardWidget;
import io.gravitee.rest.api.portal.rest.model.AnalyticsStringFilter;
import java.util.List;
import org.junit.jupiter.api.Test;

class PortalAnalyticsDashboardMapperTest {

    @Test
    void should_omit_a_filter_the_portal_schema_cannot_represent() {
        var request = DashboardWidget.Request.builder()
            .filters(
                List.of(
                    DashboardWidget.Filter.builder().name("HTTP_METHOD").operator("EQ").value("GET").build(),
                    DashboardWidget.Filter.builder().name("ENDPOINT").operator("EXISTS").value(null).build(),
                    DashboardWidget.Filter.builder().name("HTTP_PATH").operator("STARTS_WITH").value("/pets").build()
                )
            )
            .build();

        var mapped = PortalAnalyticsDashboardMapper.INSTANCE.map(request);

        assertEquals(1, mapped.getFilters().size());
        var kept = (AnalyticsStringFilter) mapped.getFilters().getFirst().getActualInstance();
        assertEquals("HTTP_METHOD", kept.getName().getValue());
        assertEquals("GET", kept.getValue());
    }

    @Test
    void should_omit_an_unrepresentable_filter_on_a_metric() {
        var metric = DashboardWidget.MetricRequest.builder()
            .name("HTTP_REQUESTS")
            .measures(List.of("COUNT"))
            .filters(List.of(DashboardWidget.Filter.builder().name("ENDPOINT").operator("NOT_EXISTS").value(null).build()))
            .build();

        var mapped = PortalAnalyticsDashboardMapper.INSTANCE.map(metric);

        assertTrue(mapped.getFilters() == null || mapped.getFilters().isEmpty());
    }
}
