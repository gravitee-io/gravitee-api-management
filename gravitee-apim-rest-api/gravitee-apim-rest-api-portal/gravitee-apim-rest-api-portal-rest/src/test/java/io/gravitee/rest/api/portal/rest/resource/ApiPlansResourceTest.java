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
package io.gravitee.rest.api.portal.rest.resource;

import static io.gravitee.common.http.HttpStatusCode.NOT_FOUND_404;
import static io.gravitee.common.http.HttpStatusCode.OK_200;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.when;

import com.jayway.jsonpath.JsonPath;
import fixtures.core.model.IntegrationFixture;
import inmemory.ApiCrudServiceInMemory;
import inmemory.IntegrationCrudServiceInMemory;
import inmemory.PlanCrudServiceInMemory;
import io.gravitee.apim.core.api.model.Api;
import io.gravitee.apim.core.integration.model.IntegrationAgentState;
import io.gravitee.definition.model.DefinitionVersion;
import io.gravitee.definition.model.federation.FederatedPlan;
import io.gravitee.definition.model.v4.plan.PlanSecurity;
import io.gravitee.rest.api.model.*;
import io.gravitee.rest.api.model.api.ApiEntity;
import io.gravitee.rest.api.model.context.OriginContext;
import io.gravitee.rest.api.model.federation.FederatedApiEntity;
import io.gravitee.rest.api.model.v4.api.GenericApiEntity;
import io.gravitee.rest.api.model.v4.plan.GenericPlanEntity;
import io.gravitee.rest.api.portal.rest.model.Error;
import io.gravitee.rest.api.portal.rest.model.ErrorResponse;
import io.gravitee.rest.api.portal.rest.model.Plan;
import io.gravitee.rest.api.portal.rest.model.PlanUsageConfiguration;
import io.gravitee.rest.api.portal.rest.model.PlansResponse;
import io.gravitee.rest.api.portal.rest.model.TimePeriodConfiguration;
import io.gravitee.rest.api.service.common.GraviteeContext;
import jakarta.ws.rs.core.Response;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * @author Florent CHAMFROY (florent.chamfroy at graviteesource.com)
 * @author GraviteeSource Team
 */
public class ApiPlansResourceTest extends AbstractResourceTest {

    private static final String API = "my-api";
    protected PlanEntity plan1;
    protected PlanEntity plan2;
    protected PlanEntity planWrongStatus;

    @Autowired
    private PlanCrudServiceInMemory planCrudService;

    @Autowired
    private ApiCrudServiceInMemory apiCrudService;

    @Autowired
    private IntegrationCrudServiceInMemory integrationCrudService;

    protected String contextPath() {
        return "apis/";
    }

    @AfterEach
    void tearDown() {
        planCrudService.reset();
        apiCrudService.reset();
        integrationCrudService.reset();
    }

    @BeforeEach
    public void init() throws IOException {
        resetAllMocks();

        ApiEntity apiEntity = new ApiEntity();
        apiEntity.setId(API);
        apiEntity.setVisibility(Visibility.PUBLIC);
        when(apiSearchService.findGenericById(GraviteeContext.getExecutionContext(), API, false, false, false)).thenReturn(apiEntity);
        when(accessControlService.canConsumeApiFromPortal(GraviteeContext.getExecutionContext(), apiEntity)).thenReturn(true);

        plan1 = new PlanEntity();
        plan1.setId("A");
        plan1.setSecurity(PlanSecurityType.API_KEY);
        plan1.setReferenceId(API);
        plan1.setReferenceType(GenericPlanEntity.ReferenceType.API);
        plan1.setValidation(PlanValidationType.AUTO);
        plan1.setStatus(PlanStatus.PUBLISHED);

        plan2 = new PlanEntity();
        plan2.setId("B");
        plan2.setReferenceId(API);
        plan2.setReferenceType(GenericPlanEntity.ReferenceType.API);
        plan2.setSecurity(PlanSecurityType.KEY_LESS);
        plan2.setValidation(PlanValidationType.MANUAL);
        plan2.setStatus(PlanStatus.PUBLISHED);

        planWrongStatus = new PlanEntity();
        planWrongStatus.setId("C");
        planWrongStatus.setReferenceId(API);
        planWrongStatus.setReferenceType(GenericPlanEntity.ReferenceType.API);
        planWrongStatus.setSecurity(PlanSecurityType.KEY_LESS);
        planWrongStatus.setValidation(PlanValidationType.MANUAL);
        planWrongStatus.setStatus(PlanStatus.STAGING);

        when(planSearchService.findByApi(eq(GraviteeContext.getExecutionContext()), isA(GenericApiEntity.class), eq(true))).thenReturn(
            Set.of(plan1, plan2, planWrongStatus)
        );

        when(planMapper.convert(any(GenericPlanEntity.class))).thenCallRealMethod();
    }

    @Test
    public void shouldGetApiPlansWithPublicAPI() {
        doReturn(true).when(groupService).isUserAuthorizedToAccessApiData(any(), any(), any());

        final Response response = target(API).path("plans").request().get();
        assertEquals(OK_200, response.getStatus());

        PlansResponse plansResponse = response.readEntity(PlansResponse.class);

        List<Plan> plans = plansResponse.getData();
        assertNotNull(plans);
        assertEquals(2, plans.size());
    }

    @Test
    void should_hide_a_federated_mtls_plan_whose_product_is_not_confirmed_certificate_only() {
        doReturn(true).when(groupService).isUserAuthorizedToAccessApiData(any(), any(), any());
        var federatedApi = FederatedApiEntity.builder().id(API).visibility(Visibility.PUBLIC).build();
        when(apiSearchService.findGenericById(GraviteeContext.getExecutionContext(), API, false, false, false)).thenReturn(federatedApi);
        when(accessControlService.canConsumeApiFromPortal(GraviteeContext.getExecutionContext(), federatedApi)).thenReturn(true);
        // A federated mTLS plan whose API and integration are unknown: its brokers cannot be resolved.
        planCrudService.initWith(List.of(federatedMtlsPlan(plan1.getId())));

        final Response response = target(API).path("plans").request().get();

        assertEquals(OK_200, response.getStatus());
        assertThat(response.readEntity(PlansResponse.class).getData()).extracting(Plan::getId).containsExactly(plan2.getId());
    }

    @Test
    void should_list_a_federated_mtls_plan_whose_product_is_confirmed_certificate_only() {
        doReturn(true).when(groupService).isUserAuthorizedToAccessApiData(any(), any(), any());
        var federatedApi = FederatedApiEntity.builder().id(API).visibility(Visibility.PUBLIC).build();
        when(apiSearchService.findGenericById(GraviteeContext.getExecutionContext(), API, false, false, false)).thenReturn(federatedApi);
        when(accessControlService.canConsumeApiFromPortal(GraviteeContext.getExecutionContext(), federatedApi)).thenReturn(true);
        planCrudService.initWith(List.of(federatedMtlsPlan(plan1.getId())));
        apiCrudService.initWith(
            List.of(Api.builder().id(API).name("Orders").originContext(new OriginContext.Integration("integration-1")).build())
        );
        var confirmed = new IntegrationAgentState.Broker("ms-1", "cs-1", "EXISTS", "DISABLED", null, null, null);
        integrationCrudService.initWith(
            List.of(
                IntegrationFixture.anApiIntegration()
                    .withId("integration-1")
                    .withAgentState(IntegrationAgentState.initial().withBrokers(Map.of("product-1", List.of(confirmed))))
            )
        );

        final Response response = target(API).path("plans").request().get();

        assertEquals(OK_200, response.getStatus());
        assertThat(response.readEntity(PlansResponse.class).getData())
            .extracting(Plan::getId)
            .containsExactlyInAnyOrder(plan1.getId(), plan2.getId());
    }

    @Test
    void should_not_hide_a_plan_of_an_api_that_is_not_federated() {
        doReturn(true).when(groupService).isUserAuthorizedToAccessApiData(any(), any(), any());
        planCrudService.initWith(List.of(federatedMtlsPlan(plan1.getId())));

        final Response response = target(API).path("plans").request().get();

        assertEquals(OK_200, response.getStatus());
        assertThat(response.readEntity(PlansResponse.class).getData())
            .extracting(Plan::getId)
            .containsExactlyInAnyOrder(plan1.getId(), plan2.getId());
    }

    private static io.gravitee.apim.core.plan.model.Plan federatedMtlsPlan(String id) {
        var definition = FederatedPlan.builder().id(id).stableId("product-1").security(PlanSecurity.builder().type("mtls").build()).build();
        return io.gravitee.apim.core.plan.model.Plan.builder()
            .id(id)
            .referenceId(API)
            .referenceType(GenericPlanEntity.ReferenceType.API)
            .definitionVersion(DefinitionVersion.FEDERATED)
            .federatedPlanDefinition(definition)
            .build();
    }

    @Test
    void should_serialize_a_dynamic_rate_limit_without_limit() {
        doReturn(true).when(groupService).isUserAuthorizedToAccessApiData(any(), any(), any());
        var dynamicRateLimit = new TimePeriodConfiguration();
        dynamicRateLimit.setDynamic(true);
        var usageConfiguration = new PlanUsageConfiguration();
        usageConfiguration.setRateLimit(dynamicRateLimit);
        var plan = new Plan();
        plan.setId("A");
        plan.setUsageConfiguration(usageConfiguration);
        doReturn(plan).when(planMapper).convert(any(GenericPlanEntity.class));

        String body = target(API).path("plans").request().get(String.class);

        Map<String, Object> rateLimit = JsonPath.read(body, "$.data[0].usage_configuration.rate_limit");
        assertThat(rateLimit).as("serialized rate limit").containsEntry("dynamic", true).doesNotContainKey("limit");
    }

    @Test
    public void shouldGetApiPlansWithPublicAPI_WithGCU() {
        PageEntity page = new PageEntity();
        final String PAGE_ID = "PAGE_ID_CGU";
        page.setId(PAGE_ID);
        page.setPublished(true);
        page.setContent("Some CGU");
        page.setType(PageType.MARKDOWN.name());
        doReturn(page).when(pageService).findById(any(), any());

        plan1.setGeneralConditions(PAGE_ID);
        plan2.setGeneralConditions(PAGE_ID);

        doReturn(true).when(groupService).isUserAuthorizedToAccessApiData(any(), any(), any());

        final Response response = target(API).path("plans").request().get();
        assertEquals(OK_200, response.getStatus());

        PlansResponse plansResponse = response.readEntity(PlansResponse.class);

        List<Plan> plans = plansResponse.getData();
        assertNotNull(plans);
        assertEquals(2, plans.size());
        for (Plan plan : plans) {
            assertEquals(PAGE_ID, plan.getGeneralConditions());
        }
    }

    @Test
    public void shouldGetApiPlansWithPrivateAPIAndReadPermission() {
        doReturn(true).when(groupService).isUserAuthorizedToAccessApiData(any(), any(), any());
        doReturn(true).when(permissionService).hasPermission(any(), any(), any());

        final Response response = target(API).path("plans").request().get();
        assertEquals(OK_200, response.getStatus());

        PlansResponse plansResponse = response.readEntity(PlansResponse.class);

        List<Plan> plans = plansResponse.getData();
        assertNotNull(plans);
        assertEquals(2, plans.size());
    }

    @Test
    public void shouldGetNoApiPlan() {
        doReturn(false).when(groupService).isUserAuthorizedToAccessApiData(any(), any(), any());

        final Response response = target(API).path("plans").request().get();
        assertEquals(OK_200, response.getStatus());

        PlansResponse plansResponse = response.readEntity(PlansResponse.class);

        List<Plan> plans = plansResponse.getData();
        assertNotNull(plans);
        assertEquals(0, plans.size());
    }

    @Test
    public void should_have_NotFound_with_private_API_and_no_READ_permission() {
        when(permissionService.hasPermission(any(), any(), any(), any())).thenReturn(false);

        ApiEntity mockApi = new ApiEntity();
        mockApi.setId(API);
        mockApi.setVisibility(Visibility.PRIVATE);
        when(apiSearchService.findGenericById(GraviteeContext.getExecutionContext(), API, false, false, false)).thenReturn(mockApi);

        final Response response = target(API).path("plans").request().get();
        assertEquals(NOT_FOUND_404, response.getStatus());

        ErrorResponse errorResponse = response.readEntity(ErrorResponse.class);
        List<Error> errors = errorResponse.getErrors();
        assertNotNull(errors);
        assertEquals(1, errors.size());
        Error error = errors.get(0);
        assertNotNull(error);
        assertEquals("errors.api.notFound", error.getCode());
        assertEquals("404", error.getStatus());
        assertEquals("Api [" + API + "] cannot be found.", error.getMessage());
    }

    @Test
    public void should_have_NotFound_with_public_API_exposed_in_no_portal_and_no_READ_permission() {
        when(permissionService.hasPermission(any(), any(), any(), any())).thenReturn(false);
        when(
            accessControlService.canConsumeApiFromPortal(eq(GraviteeContext.getExecutionContext()), any(GenericApiEntity.class))
        ).thenReturn(false);

        final Response response = target(API).path("plans").request().get();

        assertEquals(NOT_FOUND_404, response.getStatus());
    }
}
