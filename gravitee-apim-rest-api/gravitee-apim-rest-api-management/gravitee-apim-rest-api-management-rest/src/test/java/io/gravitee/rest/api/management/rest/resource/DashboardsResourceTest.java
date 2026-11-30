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
package io.gravitee.rest.api.management.rest.resource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.when;

import io.gravitee.common.http.HttpStatusCode;
import io.gravitee.repository.management.model.DashboardType;
import io.gravitee.rest.api.model.DashboardEntity;
import io.gravitee.rest.api.model.DashboardReferenceType;
import io.gravitee.rest.api.service.DashboardService;
import jakarta.inject.Inject;
import jakarta.ws.rs.core.GenericType;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

public class DashboardsResourceTest extends AbstractResourceTest {

    @Inject
    private DashboardService dashboardService;

    @Override
    protected String contextPath() {
        return "configuration/dashboards/";
    }

    @BeforeEach
    public void init() {
        reset(dashboardService);
    }

    @Test
    public void should_list_the_dashboards_explaining_the_hidden_end_user() {
        var stored = DashboardEntity.builder().id("users").definition("[stored]").build();
        var shown = DashboardEntity.builder().id("users").definition("[shown]").build();
        when(dashboardService.findByReferenceAndType(eq(DashboardReferenceType.ENVIRONMENT), any(), eq(DashboardType.HOME))).thenReturn(
            List.of(stored)
        );
        when(dashboardService.explainingHiddenEndUser(any(), eq(List.of(stored)))).thenReturn(List.of(shown));

        var response = envTarget().queryParam("type", DashboardType.HOME).request().get();

        assertThat(response.getStatus()).isEqualTo(HttpStatusCode.OK_200);
        assertThat(response.readEntity(new GenericType<List<DashboardEntity>>() {}))
            .extracting(DashboardEntity::getDefinition)
            .containsExactly("[shown]");
    }

    @Test
    public void should_get_a_dashboard_explaining_the_hidden_end_user() {
        when(permissionService.hasPermission(any(), any(), any(), any())).thenReturn(true);
        var stored = DashboardEntity.builder().id("users").definition("[stored]").build();
        var shown = DashboardEntity.builder().id("users").definition("[shown]").build();
        when(dashboardService.findByReferenceAndId(eq(DashboardReferenceType.ENVIRONMENT), any(), eq("users"))).thenReturn(stored);
        when(dashboardService.explainingHiddenEndUser(any(), eq(List.of(stored)))).thenReturn(List.of(shown));

        var response = envTarget().path("users").request().get();

        assertThat(response.getStatus()).isEqualTo(HttpStatusCode.OK_200);
        assertThat(response.readEntity(DashboardEntity.class).getDefinition()).isEqualTo("[shown]");
    }
}
