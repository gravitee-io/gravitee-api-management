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

import static io.gravitee.common.http.HttpStatusCode.OK_200;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.gravitee.definition.model.Proxy;
import io.gravitee.definition.model.VirtualHost;
import io.gravitee.definition.model.flow.Flow;
import io.gravitee.rest.api.model.PlanEntity;
import io.gravitee.rest.api.model.Visibility;
import io.gravitee.rest.api.model.api.ApiEntity;
import io.gravitee.rest.api.model.api.ApiLifecycleState;
import io.gravitee.rest.api.model.api.UpdateApiEntity;
import io.gravitee.rest.api.model.permissions.RolePermission;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import io.gravitee.rest.api.service.common.GraviteeContext;
import jakarta.ws.rs.client.Entity;
import jakarta.ws.rs.core.Response;
import java.util.Date;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * The API read and update endpoints for a caller who cannot read the API definition (API flows) or the plan gateway details
 * (API_PLAN[READ] and API_GATEWAY_DEFINITION[READ]).
 */
public class ApiResourcePlanAndFlowReadTest extends AbstractResourceTest {

    private static final String API = "my-api";

    private ApiEntity storedApi;

    @Override
    protected String contextPath() {
        return "apis/";
    }

    @BeforeEach
    public void init() {
        storedApi = new ApiEntity();
        storedApi.setId(API);
        storedApi.setName(API);
        storedApi.setVersion("1");
        storedApi.setUpdatedAt(new Date());
        storedApi.setProxy(aProxy());
        storedApi.setFlows(List.of(aFlow("stored")));
        storedApi.setPlans(Set.of(aPlan("stored-plan")));
        doReturn(storedApi).when(apiService).findById(GraviteeContext.getExecutionContext(), API);
        doReturn(storedApi).when(apiService).update(eq(GraviteeContext.getExecutionContext()), eq(API), any(), eq(true));
    }

    @AfterEach
    public void cleanUp() {
        reset(apiService);
    }

    @Test
    public void update_should_take_flows_and_plans_from_the_request_for_a_caller_who_can_read_them() {
        Response response = envTarget(API).request().put(Entity.json(anUpdate()));

        assertThat(response.getStatus()).isEqualTo(OK_200);
        verify(apiService).update(
            eq(GraviteeContext.getExecutionContext()),
            eq(API),
            argThat(update -> update.getFlows().isEmpty() && update.getPlans().size() == 1),
            eq(true)
        );
    }

    @Test
    public void update_should_keep_stored_flows_for_a_caller_who_cannot_read_the_definition() {
        deny(RolePermission.API_DEFINITION);

        Response response = envTarget(API).request().put(Entity.json(anUpdate()));

        assertThat(response.getStatus()).isEqualTo(OK_200);
        verify(apiService).update(
            eq(GraviteeContext.getExecutionContext()),
            eq(API),
            argThat(update -> storedApi.getFlows().equals(update.getFlows())),
            eq(true)
        );
    }

    @Test
    public void update_should_leave_plans_unchanged_for_a_caller_who_cannot_read_the_plan_gateway_details() {
        deny(RolePermission.API_GATEWAY_DEFINITION);

        Response response = envTarget(API).request().put(Entity.json(anUpdate()));

        assertThat(response.getStatus()).isEqualTo(OK_200);
        verify(apiService).update(eq(GraviteeContext.getExecutionContext()), eq(API), argThat(update -> update.getPlans() == null), eq(true));
    }

    private UpdateApiEntity anUpdate() {
        var update = new UpdateApiEntity();
        update.setName(API);
        update.setVersion("1");
        update.setDescription("description");
        update.setVisibility(Visibility.PUBLIC);
        update.setLifecycleState(ApiLifecycleState.CREATED);
        update.setProxy(aProxy());
        update.setFlows(List.of());
        update.setPlans(Set.of(aPlan("sent-plan")));
        return update;
    }

    private void deny(RolePermission permission) {
        when(
            permissionService.hasPermission(GraviteeContext.getExecutionContext(), permission, API, RolePermissionAction.READ)
        ).thenReturn(false);
    }

    private static Proxy aProxy() {
        var proxy = new Proxy();
        proxy.setVirtualHosts(List.of(new VirtualHost("/test")));
        return proxy;
    }

    private static Flow aFlow(String name) {
        var flow = new Flow();
        flow.setName(name);
        return flow;
    }

    private static PlanEntity aPlan(String id) {
        var plan = new PlanEntity();
        plan.setId(id);
        plan.setName(id);
        plan.setApi(API);
        return plan;
    }
}
