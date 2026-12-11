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

import static io.gravitee.apim.core.gateway.model.Instance.DEBUG_PLUGIN_ID;
import static io.gravitee.common.http.HttpStatusCode.NOT_FOUND_404;
import static io.gravitee.common.http.HttpStatusCode.OK_200;
import static jakarta.ws.rs.client.Entity.json;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import fixtures.core.model.ApiFixtures;
import inmemory.ApiCrudServiceInMemory;
import inmemory.InMemoryAlternative;
import inmemory.InstanceQueryServiceInMemory;
import inmemory.PlanQueryServiceInMemory;
import io.gravitee.apim.core.gateway.model.Instance;
import io.gravitee.common.http.HttpStatusCode;
import io.gravitee.definition.model.Proxy;
import io.gravitee.definition.model.VirtualHost;
import io.gravitee.node.api.license.License;
import io.gravitee.node.api.license.LicenseManager;
import io.gravitee.rest.api.model.DebugApiEntity;
import io.gravitee.rest.api.model.EventEntity;
import io.gravitee.rest.api.model.EventType;
import io.gravitee.rest.api.model.PlanEntity;
import io.gravitee.rest.api.model.PlanSecurityType;
import io.gravitee.rest.api.model.PlanStatus;
import io.gravitee.rest.api.model.PluginEntity;
import io.gravitee.rest.api.model.permissions.RolePermission;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import io.gravitee.rest.api.service.common.GraviteeContext;
import jakarta.inject.Inject;
import jakarta.ws.rs.client.Entity;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import java.util.Date;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * @author Antoine CORDIER (antoine.cordier at graviteesource.com)
 * @author GraviteeSource Team
 */
public class ApiResourceDebugTest extends AbstractResourceTest {

    private static final String API = "my-api";

    @Inject
    private LicenseManager licenseManager;

    private License license;

    @Inject
    private ApiCrudServiceInMemory apiCrudServiceInMemory;

    @Inject
    private InstanceQueryServiceInMemory instanceQueryServiceInMemory;

    @Inject
    private PlanQueryServiceInMemory planQueryServiceInMemory;

    @Override
    protected String contextPath() {
        return "apis/";
    }

    @BeforeEach
    public void init() throws Exception {
        // The in-memory services are shared by every test class of the Spring context: start from empty ones
        Stream.of(apiCrudServiceInMemory, instanceQueryServiceInMemory, planQueryServiceInMemory).forEach(InMemoryAlternative::reset);
        GraviteeContext.setCurrentEnvironment("DEFAULT");
        license = mock(License.class);
        when(licenseManager.getPlatformLicense()).thenReturn(license);
    }

    @AfterEach
    public void tearDown() {
        Stream.of(apiCrudServiceInMemory, instanceQueryServiceInMemory, planQueryServiceInMemory).forEach(InMemoryAlternative::reset);
    }

    @Test
    public void shouldReturnUnauthorizedWithoutLicense() {
        when(license.isFeatureEnabled("apim-debug-mode")).thenReturn(false);
        when(permissionService.hasPermission(any(), any(), any())).thenReturn(true);
        final Response response = envTarget(API).path("_debug").request().post(json(null));
        assertEquals(HttpStatusCode.FORBIDDEN_403, response.getStatus());
    }

    @Test
    public void shouldNotDebugApiNotFound() {
        when(license.isFeatureEnabled("apim-debug-mode")).thenReturn(true);
        final Response response = envTarget(API + "/_debug")
            .request()
            .post(
                Entity.entity(
                    DebugApiEntity.builder()
                        .graviteeDefinitionVersion("2.0.0")
                        .proxy(Proxy.builder().virtualHosts(List.of(new VirtualHost("/"))).build())
                        .build(),
                    MediaType.APPLICATION_JSON
                )
            );
        assertThat(response.getStatus()).isEqualTo(NOT_FOUND_404);
    }

    @Test
    public void shouldDebugApi() {
        when(license.isFeatureEnabled("apim-debug-mode")).thenReturn(true);
        apiCrudServiceInMemory.initWith(List.of(ApiFixtures.aProxyApiV2().toBuilder().id(API).build()));
        instanceQueryServiceInMemory.initWith(
            List.of(
                Instance.builder()
                    .id("gateway")
                    .startedAt(new Date())
                    .clusterPrimaryNode(true)
                    .environments(Set.of("DEFAULT"))
                    .plugins(Set.of(PluginEntity.builder().id(DEBUG_PLUGIN_ID).build()))
                    .tags(List.of())
                    .build()
            )
        );

        final Response response = envTarget(API + "/_debug")
            .request()
            .post(
                Entity.entity(
                    DebugApiEntity.builder()
                        .id(API)
                        .graviteeDefinitionVersion("2.0.0")
                        .proxy(Proxy.builder().virtualHosts(List.of(new VirtualHost("/"))).build())
                        .plans(
                            Set.of(PlanEntity.builder().id("plan").status(PlanStatus.PUBLISHED).security(PlanSecurityType.KEY_LESS).build())
                        )
                        .build(),
                    MediaType.APPLICATION_JSON
                )
            );
        assertThat(response.getStatus()).isEqualTo(OK_200);
        final EventEntity eventEntity = response.readEntity(EventEntity.class);
        assertThat(eventEntity).extracting(EventEntity::getType).isEqualTo(EventType.DEBUG_API);
    }

    @Test
    public void shouldDebugWithTheStoredPlansAndLeaveTheirGatewayDetailsOutForACallerWhoCannotReadThem() {
        givenADebuggableApiWithAStoredPlan();
        when(
            permissionService.hasPermission(
                GraviteeContext.getExecutionContext(),
                RolePermission.API_GATEWAY_DEFINITION,
                API,
                RolePermissionAction.READ
            )
        ).thenReturn(false);

        // The plan summaries the Console has for such a caller carry no plan definition
        final Response response = envTarget(API + "/_debug")
            .request()
            .post(Entity.entity(aDebugRequest(Set.of()), MediaType.APPLICATION_JSON));

        assertThat(response.getStatus()).isEqualTo(OK_200);
        assertThat(response.readEntity(EventEntity.class).getPayload()).contains("stored-plan").doesNotContain("stored-config");
    }

    @Test
    public void shouldDebugWithThePlansOfTheRequestForACallerWhoCanReadThem() {
        givenADebuggableApiWithAStoredPlan();

        final Response response = envTarget(API + "/_debug")
            .request()
            .post(
                Entity.entity(
                    aDebugRequest(
                        Set.of(
                            PlanEntity.builder().id("sent-plan").status(PlanStatus.PUBLISHED).security(PlanSecurityType.KEY_LESS).build()
                        )
                    ),
                    MediaType.APPLICATION_JSON
                )
            );

        assertThat(response.getStatus()).isEqualTo(OK_200);
        assertThat(response.readEntity(EventEntity.class).getPayload()).contains("sent-plan").doesNotContain("stored-plan");
    }

    private void givenADebuggableApiWithAStoredPlan() {
        when(license.isFeatureEnabled("apim-debug-mode")).thenReturn(true);
        apiCrudServiceInMemory.initWith(List.of(ApiFixtures.aProxyApiV2().toBuilder().id(API).build()));
        instanceQueryServiceInMemory.initWith(
            List.of(
                Instance.builder()
                    .id("gateway")
                    .startedAt(new Date())
                    .clusterPrimaryNode(true)
                    .environments(Set.of("DEFAULT"))
                    .plugins(Set.of(PluginEntity.builder().id(DEBUG_PLUGIN_ID).build()))
                    .tags(List.of())
                    .build()
            )
        );
        var storedPlan = fixtures.core.model.PlanFixtures.aPlanV2().setApiId(API);
        storedPlan.setId("stored-plan");
        storedPlan.getPlanDefinitionV2().setId("stored-plan");
        storedPlan.getPlanDefinitionV2().setSecurityDefinition("stored-config");
        planQueryServiceInMemory.initWith(List.of(storedPlan));
    }

    private static DebugApiEntity aDebugRequest(Set<PlanEntity> plans) {
        return DebugApiEntity.builder()
            .id(API)
            .graviteeDefinitionVersion("2.0.0")
            .proxy(Proxy.builder().virtualHosts(List.of(new VirtualHost("/"))).build())
            .plans(plans)
            .build();
    }
}
