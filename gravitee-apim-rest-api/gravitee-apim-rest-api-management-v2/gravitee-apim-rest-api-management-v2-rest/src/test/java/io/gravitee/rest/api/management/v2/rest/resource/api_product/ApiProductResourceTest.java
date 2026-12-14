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
package io.gravitee.rest.api.management.v2.rest.resource.api_product;

import static io.gravitee.common.http.HttpStatusCode.ACCEPTED_202;
import static io.gravitee.common.http.HttpStatusCode.BAD_REQUEST_400;
import static io.gravitee.common.http.HttpStatusCode.FORBIDDEN_403;
import static io.gravitee.common.http.HttpStatusCode.NOT_FOUND_404;
import static io.gravitee.common.http.HttpStatusCode.NO_CONTENT_204;
import static io.gravitee.common.http.HttpStatusCode.OK_200;
import static jakarta.ws.rs.client.Entity.json;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import assertions.MAPIAssertions;
import fixtures.core.model.LicenseFixtures;
import io.gravitee.apim.core.api_product.exception.ApiProductNotFoundException;
import io.gravitee.apim.core.api_product.model.ApiProduct;
import io.gravitee.apim.core.api_product.model.ApiProductFlows;
import io.gravitee.apim.core.api_product.model.ApiProductKind;
import io.gravitee.apim.core.api_product.model.ApiProductKindFilter;
import io.gravitee.apim.core.api_product.use_case.DeleteApiProductUseCase;
import io.gravitee.apim.core.api_product.use_case.DeployApiProductUseCase;
import io.gravitee.apim.core.api_product.use_case.GetApiProductFlowsUseCase;
import io.gravitee.apim.core.api_product.use_case.GetApiProductsUseCase;
import io.gravitee.apim.core.api_product.use_case.UpdateApiProductFlowsUseCase;
import io.gravitee.apim.core.api_product.use_case.UpdateApiProductUseCase;
import io.gravitee.apim.core.api_product.use_case.VerifyApiProductDeployUseCase;
import io.gravitee.apim.core.api_product.use_case.VerifyApiProductExistsUseCase;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.exception.ValidationDomainException;
import io.gravitee.definition.model.v4.flow.Flow;
import io.gravitee.definition.model.v4.flow.execution.FlowExecution;
import io.gravitee.definition.model.v4.flow.execution.FlowMode;
import io.gravitee.definition.model.v4.resource.Resource;
import io.gravitee.node.api.license.LicenseManager;
import io.gravitee.rest.api.management.v2.rest.model.FlowV4;
import io.gravitee.rest.api.management.v2.rest.resource.AbstractResourceTest;
import io.gravitee.rest.api.model.EnvironmentEntity;
import io.gravitee.rest.api.model.permissions.RolePermission;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import io.gravitee.rest.api.service.common.GraviteeContext;
import io.gravitee.rest.api.service.exceptions.InvalidDataException;
import io.gravitee.rest.api.service.exceptions.TagNotAllowedException;
import jakarta.inject.Inject;
import jakarta.ws.rs.client.Entity;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import java.time.ZonedDateTime;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class ApiProductResourceTest extends AbstractResourceTest {

    private static final String ENV_ID = "my-env";
    private static final String API_PRODUCT_ID = "c45b8e66-4d2a-47ad-9b8e-664d2a97ad88";

    @Inject
    private GetApiProductsUseCase getApiProductByIdUseCase;

    @Inject
    private DeleteApiProductUseCase deleteApiProductUseCase;

    @Inject
    private DeployApiProductUseCase deployApiProductUseCase;

    @Inject
    private UpdateApiProductUseCase updateApiProductUseCase;

    @Inject
    private VerifyApiProductExistsUseCase verifyApiProductExistsUseCase;

    @Inject
    private VerifyApiProductDeployUseCase verifyApiProductDeployUseCase;

    @Inject
    private GetApiProductFlowsUseCase getApiProductFlowsUseCase;

    @Inject
    private UpdateApiProductFlowsUseCase updateApiProductFlowsUseCase;

    @Inject
    private LicenseManager licenseManager;

    @Override
    protected String contextPath() {
        return "/environments/" + ENV_ID + "/api-products/" + API_PRODUCT_ID;
    }

    @BeforeEach
    void init() {
        super.setUp();
        GraviteeContext.cleanContext();

        EnvironmentEntity environmentEntity = new EnvironmentEntity();
        environmentEntity.setId(ENV_ID);
        environmentEntity.setOrganizationId(ORGANIZATION);
        when(environmentService.findById(ENV_ID)).thenReturn(environmentEntity);
        when(environmentService.findByOrgAndIdOrHrid(ORGANIZATION, ENV_ID)).thenReturn(environmentEntity);

        GraviteeContext.setCurrentEnvironment(ENV_ID);
        GraviteeContext.setCurrentOrganization(ORGANIZATION);
        when(licenseManager.getOrganizationLicenseOrPlatform(any())).thenReturn(LicenseFixtures.anEnterpriseLicense());
        // These endpoints manage classic products, so that is what sits under the id unless a test says otherwise.
        when(getApiProductByIdUseCase.execute(any())).thenReturn(
            GetApiProductsUseCase.Output.single(
                Optional.of(ApiProduct.builder().id(API_PRODUCT_ID).environmentId(ENV_ID).apiIds(new HashSet<>()).build())
            )
        );
    }

    @AfterEach
    public void tearDown() {
        super.tearDown();
        GraviteeContext.cleanContext();
        reset(
            getApiProductByIdUseCase,
            deleteApiProductUseCase,
            deployApiProductUseCase,
            updateApiProductUseCase,
            verifyApiProductExistsUseCase,
            verifyApiProductDeployUseCase,
            getApiProductFlowsUseCase,
            updateApiProductFlowsUseCase
        );
        when(licenseManager.getOrganizationLicenseOrPlatform(any())).thenReturn(LicenseFixtures.anEnterpriseLicense());
    }

    @Nested
    class GetApiProductByIdTest {

        @Test
        void should_get_api_product_by_id() {
            ApiProduct apiProduct = ApiProduct.builder()
                .id(API_PRODUCT_ID)
                .environmentId(ENV_ID)
                .name("My API Product")
                .description("Product description")
                .version("1.0.0")
                .createdAt(ZonedDateTime.now())
                .updatedAt(ZonedDateTime.now())
                .apiIds(new HashSet<>())
                .build();

            when(getApiProductByIdUseCase.execute(any())).thenReturn(GetApiProductsUseCase.Output.single(Optional.of(apiProduct)));

            final Response response = rootTarget().request().get();

            assertThat(response.getStatus()).isEqualTo(OK_200);

            var result = response.readEntity(io.gravitee.rest.api.management.v2.rest.model.ApiProduct.class);

            assertAll(
                () -> assertThat(result.getId()).isEqualTo(API_PRODUCT_ID),
                () -> assertThat(result.getName()).isEqualTo("My API Product"),
                () -> assertThat(result.getDescription()).isEqualTo("Product description"),
                () -> assertThat(result.getVersion()).isEqualTo("1.0.0"),
                () -> assertThat(result.getEnvironmentId()).isEqualTo(ENV_ID)
            );
        }

        @Test
        void should_not_expose_the_flow_mode_which_has_its_own_endpoint() {
            var flowExecution = new FlowExecution();
            flowExecution.setMode(FlowMode.BEST_MATCH);
            var apiProduct = ApiProduct.builder()
                .id(API_PRODUCT_ID)
                .environmentId(ENV_ID)
                .name("My API Product")
                .version("1.0.0")
                .flowExecution(flowExecution)
                .build();
            when(getApiProductByIdUseCase.execute(any())).thenReturn(GetApiProductsUseCase.Output.single(Optional.of(apiProduct)));

            final Response response = rootTarget().request().get();

            assertThat(response.getStatus()).isEqualTo(OK_200);
            assertThat(response.readEntity(String.class)).doesNotContain("flowExecution").doesNotContain("best-match");
        }

        @Test
        void should_return_resources_on_get_by_id() {
            Resource cache = Resource.builder().name("cache").type("cache").configuration("{\"ttl\":10}").enabled(true).build();
            ApiProduct apiProduct = ApiProduct.builder()
                .id(API_PRODUCT_ID)
                .environmentId(ENV_ID)
                .name("My API Product")
                .resources(List.of(cache))
                .build();

            when(getApiProductByIdUseCase.execute(any())).thenReturn(GetApiProductsUseCase.Output.single(Optional.of(apiProduct)));

            try (Response response = rootTarget().request().get()) {
                assertThat(response.getStatus()).isEqualTo(OK_200);
                var result = response.readEntity(io.gravitee.rest.api.management.v2.rest.model.ApiProduct.class);
                assertThat(result.getResources())
                    .singleElement()
                    .satisfies(resource -> {
                        assertThat(resource.getName()).isEqualTo("cache");
                        assertThat(resource.getType()).isEqualTo("cache");
                        assertThat(resource.getEnabled()).isTrue();
                        assertThat(resource.getConfiguration()).isNotNull();
                    });
            }
        }

        @Test
        void should_return_groups_deployment_state_and_membership_flag_on_get_by_id() {
            ApiProduct apiProduct = ApiProduct.builder()
                .id(API_PRODUCT_ID)
                .environmentId(ENV_ID)
                .name("My API Product")
                .groups(Set.of("group-1"))
                .deploymentState(ApiProduct.DeploymentState.NEED_REDEPLOY)
                .disableMembershipNotifications(true)
                .build();

            when(getApiProductByIdUseCase.execute(any())).thenReturn(GetApiProductsUseCase.Output.single(Optional.of(apiProduct)));

            try (Response response = rootTarget().request().get()) {
                assertThat(response.getStatus()).isEqualTo(OK_200);
                var result = response.readEntity(io.gravitee.rest.api.management.v2.rest.model.ApiProduct.class);
                assertThat(result.getGroups()).containsExactly("group-1");
                assertThat(result.getDeploymentState()).isEqualTo(
                    io.gravitee.rest.api.management.v2.rest.model.ApiProductDeploymentState.NEED_REDEPLOY
                );
                assertThat(result.getDisableMembershipNotifications()).isTrue();
            }
        }

        @Test
        void should_return_404_when_api_product_not_found() {
            when(getApiProductByIdUseCase.execute(any())).thenReturn(GetApiProductsUseCase.Output.single(Optional.empty()));

            final Response response = rootTarget().request().get();

            assertThat(response.getStatus()).isEqualTo(NOT_FOUND_404);
        }

        @Test
        void should_return_404_when_api_product_belongs_to_different_environment() {
            when(getApiProductByIdUseCase.execute(any())).thenReturn(GetApiProductsUseCase.Output.single(Optional.empty()));

            final Response response = rootTarget().request().get();

            assertThat(response.getStatus()).isEqualTo(NOT_FOUND_404);
        }

        @Test
        public void should_return_403_if_incorrect_permissions() {
            shouldReturn403(RolePermission.API_PRODUCT_DEFINITION, API_PRODUCT_ID, RolePermissionAction.READ, () ->
                rootTarget().request().get()
            );
        }
    }

    @Nested
    class SpecializedProductFenceTest {

        @BeforeEach
        void theCheckRefusesWhatThisSurfaceDoesNotManage() {
            // The kind rule itself lives in VerifyApiProductExistsUseCase and is tested there; what belongs
            // here is that every fenced route asks for it and stops when it is refused.
            doThrow(new ApiProductNotFoundException(API_PRODUCT_ID)).when(verifyApiProductExistsUseCase).execute(any());
        }

        @Test
        void should_ask_for_the_classic_kind_rather_than_bare_existence() {
            rootTarget().path("plans").request().get();

            var captor = ArgumentCaptor.forClass(VerifyApiProductExistsUseCase.Input.class);
            verify(verifyApiProductExistsUseCase).execute(captor.capture());
            // Environment and kind go to one lookup rather than one check each.
            assertThat(captor.getValue().apiProductId()).isEqualTo(API_PRODUCT_ID);
            assertThat(captor.getValue().kindFilter()).isEqualTo(ApiProductKindFilter.classicOnly());
        }

        @Test
        void should_not_delete_a_product_this_surface_does_not_manage() {
            final Response response = rootTarget().request().delete();

            assertThat(response.getStatus()).isEqualTo(NOT_FOUND_404);
            // Deleting a workspace here would close every member's subscription and stop its proxy.
            verify(deleteApiProductUseCase, never()).execute(any());
        }

        @Test
        void should_not_update_a_product_this_surface_does_not_manage() {
            var rename = new io.gravitee.rest.api.management.v2.rest.model.UpdateApiProduct();
            rename.setName("Renamed");
            rename.setVersion("1.0.0");
            final Response response = rootTarget().request().put(Entity.json(rename));

            assertThat(response.getStatus()).isEqualTo(NOT_FOUND_404);
            verify(updateApiProductUseCase, never()).execute(any());
        }

        @Test
        void should_not_deploy_a_product_this_surface_does_not_manage() {
            final Response response = rootTarget().path("deployments").request().post(Entity.json(null));

            assertThat(response.getStatus()).isEqualTo(NOT_FOUND_404);
            verify(deployApiProductUseCase, never()).execute(any());
        }

        @Test
        void should_not_reach_the_plans_of_a_product_this_surface_does_not_manage() {
            // A workspace's plans carry its budget: editing one here would edit the cost-ratelimit it enforces.
            assertThat(rootTarget().path("plans").request().get().getStatus()).isEqualTo(NOT_FOUND_404);
        }

        @Test
        void should_not_reach_the_subscriptions_of_a_product_this_surface_does_not_manage() {
            assertThat(rootTarget().path("subscriptions").request().get().getStatus()).isEqualTo(NOT_FOUND_404);
        }

        @Test
        void should_not_reach_the_notification_settings_of_a_product_this_surface_does_not_manage() {
            // This sub-tree writes: a POST, two PUTs and a DELETE.
            assertThat(rootTarget().path("notificationSettings").request().get().getStatus()).isEqualTo(NOT_FOUND_404);
        }

        @Test
        void should_not_reach_the_members_of_a_product_this_surface_does_not_manage() {
            assertThat(rootTarget().path("members").request().get().getStatus()).isEqualTo(NOT_FOUND_404);
        }
    }

    @Nested
    class DeleteApiProductTest {

        @Test
        void should_delete_api_product() {
            final Response response = rootTarget().request().delete();

            MAPIAssertions.assertThat(response).hasStatus(NO_CONTENT_204);

            var captor = ArgumentCaptor.forClass(DeleteApiProductUseCase.Input.class);
            verify(deleteApiProductUseCase).execute(captor.capture());
            SoftAssertions.assertSoftly(soft -> {
                var input = captor.getValue();
                soft.assertThat(input.apiProductId()).isEqualTo(API_PRODUCT_ID);
                soft.assertThat(input.auditInfo()).isInstanceOf(AuditInfo.class);
            });
        }

        @Test
        void should_return_404_when_api_product_belongs_to_different_environment() {
            doThrow(new ApiProductNotFoundException(API_PRODUCT_ID)).when(deleteApiProductUseCase).execute(any());

            final Response response = rootTarget().request().delete();

            assertThat(response.getStatus()).isEqualTo(NOT_FOUND_404);
        }

        @Test
        public void should_return_403_if_incorrect_permissions() {
            shouldReturn403(RolePermission.API_PRODUCT_DEFINITION, API_PRODUCT_ID, RolePermissionAction.DELETE, () ->
                rootTarget().request().delete()
            );
        }
    }

    @Nested
    class UpdateApiProductTest {

        @BeforeEach
        void initUpdateApiProductTests() {
            // Tag validation loads the existing product when the update payload carries a tags list.
            when(getApiProductByIdUseCase.execute(any())).thenReturn(
                GetApiProductsUseCase.Output.single(
                    Optional.of(
                        ApiProduct.builder().id(API_PRODUCT_ID).environmentId(ENV_ID).name("Existing Product").tags(Set.of()).build()
                    )
                )
            );
        }

        @Test
        void should_update_api_product() {
            ApiProduct updatedApiProduct = ApiProduct.builder()
                .id(API_PRODUCT_ID)
                .environmentId(ENV_ID)
                .name("Updated Product")
                .description("Updated description")
                .version("2.0.0")
                .createdAt(ZonedDateTime.now().minusDays(1))
                .updatedAt(ZonedDateTime.now())
                .apiIds(Set.of("api-1", "api-2"))
                .build();

            when(updateApiProductUseCase.execute(any())).thenReturn(new UpdateApiProductUseCase.Output(updatedApiProduct));

            var updatePayload = new io.gravitee.rest.api.management.v2.rest.model.UpdateApiProduct();
            updatePayload.setName("Updated Product");
            updatePayload.setDescription("Updated description");
            updatePayload.setVersion("2.0.0");

            io.gravitee.rest.api.management.v2.rest.model.ApiProduct updatedResponse;
            try (Response response = rootTarget().request().put(json(updatePayload))) {
                assertThat(response.getStatus()).isEqualTo(OK_200);
                updatedResponse = response.readEntity(io.gravitee.rest.api.management.v2.rest.model.ApiProduct.class);
            }

            assertAll(
                () -> assertThat(updatedResponse.getId()).isEqualTo(API_PRODUCT_ID),
                () -> assertThat(updatedResponse.getName()).isEqualTo("Updated Product"),
                () -> assertThat(updatedResponse.getDescription()).isEqualTo("Updated description"),
                () -> assertThat(updatedResponse.getVersion()).isEqualTo("2.0.0"),
                () -> assertThat(updatedResponse.getEnvironmentId()).isEqualTo(ENV_ID),
                () -> assertThat(updatedResponse.getCreatedAt()).isNotNull(),
                () -> assertThat(updatedResponse.getUpdatedAt()).isNotNull()
            );

            var captor = ArgumentCaptor.forClass(UpdateApiProductUseCase.Input.class);
            verify(updateApiProductUseCase).execute(captor.capture());
            SoftAssertions.assertSoftly(soft -> {
                var input = captor.getValue();
                soft.assertThat(input.apiProductId()).isEqualTo(API_PRODUCT_ID);
                soft.assertThat(input.updateApiProduct().getName()).isEqualTo("Updated Product");
                soft.assertThat(input.updateApiProduct().getTags()).isNull();
                soft.assertThat(input.updateApiProduct().getGroups()).isNull();
                soft.assertThat(input.updateApiProduct().getResources()).isNull();
                soft.assertThat(input.updateApiProduct().getDisableMembershipNotifications()).isNull();
                soft.assertThat(input.auditInfo()).isInstanceOf(AuditInfo.class);
            });
        }

        @Test
        void should_update_api_product_analytics() {
            var analytics = io.gravitee.definition.model.v4.analytics.Analytics.builder().enabled(false).build();
            ApiProduct updatedApiProduct = ApiProduct.builder()
                .id(API_PRODUCT_ID)
                .environmentId(ENV_ID)
                .name("Existing Product")
                .analytics(analytics)
                .build();

            when(updateApiProductUseCase.execute(any())).thenReturn(new UpdateApiProductUseCase.Output(updatedApiProduct));

            var updatePayload = new io.gravitee.rest.api.management.v2.rest.model.UpdateApiProduct();
            updatePayload.setName("Existing Product");
            updatePayload.setVersion("1.0.0");
            updatePayload.setAnalytics(new io.gravitee.rest.api.management.v2.rest.model.Analytics().enabled(false));

            try (Response response = rootTarget().request().put(json(updatePayload))) {
                assertThat(response.getStatus()).isEqualTo(OK_200);
            }

            var captor = ArgumentCaptor.forClass(UpdateApiProductUseCase.Input.class);
            verify(updateApiProductUseCase).execute(captor.capture());
            var input = captor.getValue().updateApiProduct();
            assertThat(input.getAnalytics()).isNotNull();
            assertThat(input.getAnalytics().isEnabled()).isFalse();
        }

        @Test
        void should_clear_api_product_analytics_when_sent_as_null() {
            ApiProduct updatedApiProduct = ApiProduct.builder().id(API_PRODUCT_ID).environmentId(ENV_ID).name("Existing Product").build();

            when(updateApiProductUseCase.execute(any())).thenReturn(new UpdateApiProductUseCase.Output(updatedApiProduct));

            var updatePayload = new io.gravitee.rest.api.management.v2.rest.model.UpdateApiProduct();
            updatePayload.setName("Existing Product");
            updatePayload.setVersion("1.0.0");
            updatePayload.setAnalytics(null);

            try (Response response = rootTarget().request().put(json(updatePayload))) {
                assertThat(response.getStatus()).isEqualTo(OK_200);
            }

            var captor = ArgumentCaptor.forClass(UpdateApiProductUseCase.Input.class);
            verify(updateApiProductUseCase).execute(captor.capture());
            assertThat(captor.getValue().updateApiProduct().getAnalytics()).isNull();
        }

        @Test
        void should_update_api_product_resources() {
            Resource cache = Resource.builder().name("cache").type("cache").configuration("{\"ttl\":10}").enabled(true).build();
            ApiProduct updatedApiProduct = ApiProduct.builder()
                .id(API_PRODUCT_ID)
                .environmentId(ENV_ID)
                .name("Existing Product")
                .resources(List.of(cache))
                .build();

            when(updateApiProductUseCase.execute(any())).thenReturn(new UpdateApiProductUseCase.Output(updatedApiProduct));

            var updatePayload = new io.gravitee.rest.api.management.v2.rest.model.UpdateApiProduct();
            updatePayload.setName("Existing Product");
            updatePayload.setVersion("1.0.0");
            updatePayload.setResources(
                List.of(
                    new io.gravitee.rest.api.management.v2.rest.model.Resource()
                        .name("cache")
                        .type("cache")
                        .enabled(true)
                        .configuration(new LinkedHashMap<>(Map.of("ttl", 10)))
                )
            );

            io.gravitee.rest.api.management.v2.rest.model.ApiProduct updatedResponse;
            try (Response response = rootTarget().request().put(json(updatePayload))) {
                assertThat(response.getStatus()).isEqualTo(OK_200);
                updatedResponse = response.readEntity(io.gravitee.rest.api.management.v2.rest.model.ApiProduct.class);
            }

            assertThat(updatedResponse.getResources())
                .singleElement()
                .satisfies(resource -> {
                    assertThat(resource.getName()).isEqualTo("cache");
                    assertThat(resource.getType()).isEqualTo("cache");
                    assertThat(resource.getEnabled()).isTrue();
                    assertThat(resource.getConfiguration()).isNotNull();
                });

            var captor = ArgumentCaptor.forClass(UpdateApiProductUseCase.Input.class);
            verify(updateApiProductUseCase).execute(captor.capture());
            assertThat(captor.getValue().updateApiProduct().getResources())
                .singleElement()
                .satisfies(resource -> {
                    assertThat(resource.getName()).isEqualTo("cache");
                    assertThat(resource.getType()).isEqualTo("cache");
                    assertThat(resource.isEnabled()).isTrue();
                    assertThat(resource.getConfiguration()).contains("ttl");
                });
        }

        @Test
        void should_keep_resources_when_update_body_omits_them() {
            Resource cache = Resource.builder().name("cache").type("cache").configuration("{\"ttl\":10}").enabled(true).build();
            var stored = ApiProduct.builder()
                .id(API_PRODUCT_ID)
                .environmentId(ENV_ID)
                .name("Existing Product")
                .version("1.0.0")
                .resources(List.of(cache))
                .build();

            stubStoredProductUpdate(stored);

            var updatePayload = new io.gravitee.rest.api.management.v2.rest.model.UpdateApiProduct();
            updatePayload.setName("Existing Product");
            updatePayload.setVersion("1.0.0");

            io.gravitee.rest.api.management.v2.rest.model.ApiProduct updatedResponse;
            try (Response response = rootTarget().request().put(json(updatePayload))) {
                assertThat(response.getStatus()).isEqualTo(OK_200);
                updatedResponse = response.readEntity(io.gravitee.rest.api.management.v2.rest.model.ApiProduct.class);
            }

            assertThat(updatedResponse.getResources())
                .singleElement()
                .satisfies(resource -> assertThat(resource.getName()).isEqualTo("cache"));

            var captor = ArgumentCaptor.forClass(UpdateApiProductUseCase.Input.class);
            verify(updateApiProductUseCase).execute(captor.capture());
            assertThat(captor.getValue().updateApiProduct().getResources()).isNull();
        }

        @Test
        void should_clear_api_product_resources_when_sent_as_empty_list() {
            Resource cache = Resource.builder().name("cache").type("cache").configuration("{\"ttl\":10}").enabled(true).build();
            var stored = ApiProduct.builder()
                .id(API_PRODUCT_ID)
                .environmentId(ENV_ID)
                .name("Existing Product")
                .version("1.0.0")
                .resources(List.of(cache))
                .build();

            stubStoredProductUpdate(stored);

            var updatePayload = new io.gravitee.rest.api.management.v2.rest.model.UpdateApiProduct();
            updatePayload.setName("Existing Product");
            updatePayload.setVersion("1.0.0");
            updatePayload.setResources(List.of());

            io.gravitee.rest.api.management.v2.rest.model.ApiProduct updatedResponse;
            try (Response response = rootTarget().request().put(json(updatePayload))) {
                assertThat(response.getStatus()).isEqualTo(OK_200);
                updatedResponse = response.readEntity(io.gravitee.rest.api.management.v2.rest.model.ApiProduct.class);
            }

            assertThat(updatedResponse.getResources()).isEmpty();

            var captor = ArgumentCaptor.forClass(UpdateApiProductUseCase.Input.class);
            verify(updateApiProductUseCase).execute(captor.capture());
            assertThat(captor.getValue().updateApiProduct().getResources()).isEmpty();
        }

        @Test
        void should_update_api_ids_when_body_omits_name_and_version() {
            var stored = ApiProduct.builder()
                .id(API_PRODUCT_ID)
                .environmentId(ENV_ID)
                .name("Existing Product")
                .version("1.0.0")
                .apiIds(Set.of("api-1"))
                .build();

            stubStoredProductUpdate(stored);

            io.gravitee.rest.api.management.v2.rest.model.ApiProduct updatedResponse;
            try (Response response = rootTarget().request().put(json("{\"apiIds\":[\"api-1\",\"api-2\"]}"))) {
                assertThat(response.getStatus()).isEqualTo(OK_200);
                updatedResponse = response.readEntity(io.gravitee.rest.api.management.v2.rest.model.ApiProduct.class);
            }

            assertAll(
                () -> assertThat(updatedResponse.getName()).isEqualTo("Existing Product"),
                () -> assertThat(updatedResponse.getVersion()).isEqualTo("1.0.0"),
                () -> assertThat(updatedResponse.getApiIds()).containsExactlyInAnyOrder("api-1", "api-2")
            );

            var captor = ArgumentCaptor.forClass(UpdateApiProductUseCase.Input.class);
            verify(updateApiProductUseCase).execute(captor.capture());
            SoftAssertions.assertSoftly(soft -> {
                var input = captor.getValue().updateApiProduct();
                soft.assertThat(input.getName()).isNull();
                soft.assertThat(input.getVersion()).isNull();
                soft.assertThat(input.getApiIds()).containsExactlyInAnyOrder("api-1", "api-2");
            });
        }

        @Test
        void should_clear_api_ids_when_body_has_only_empty_api_ids() {
            var stored = ApiProduct.builder()
                .id(API_PRODUCT_ID)
                .environmentId(ENV_ID)
                .name("Existing Product")
                .version("1.0.0")
                .apiIds(Set.of("api-1", "api-2"))
                .build();

            stubStoredProductUpdate(stored);

            try (Response response = rootTarget().request().put(json("{\"apiIds\":[]}"))) {
                assertThat(response.getStatus()).isEqualTo(OK_200);
            }

            var captor = ArgumentCaptor.forClass(UpdateApiProductUseCase.Input.class);
            verify(updateApiProductUseCase).execute(captor.capture());
            assertThat(captor.getValue().updateApiProduct().getApiIds()).isEmpty();
        }

        @Test
        void should_return_400_when_name_is_blank() {
            try (Response response = rootTarget().request().put(json("{\"name\":\"\"}"))) {
                assertThat(response.getStatus()).isEqualTo(BAD_REQUEST_400);
            }

            verify(updateApiProductUseCase, never()).execute(any());
        }

        @Test
        void should_return_400_if_execute_fails_with_invalid_data_exception() {
            when(updateApiProductUseCase.execute(any())).thenThrow(new InvalidDataException("Name is required."));

            try (
                Response response = rootTarget().request().put(json(new io.gravitee.rest.api.management.v2.rest.model.UpdateApiProduct()))
            ) {
                assertThat(response.getStatus()).isEqualTo(BAD_REQUEST_400);
            }
        }

        @Test
        void should_return_400_if_missing_body() {
            try (Response response = rootTarget().request().put(json(""))) {
                assertThat(response.getStatus()).isEqualTo(BAD_REQUEST_400);
            }
        }

        @Test
        void should_return_404_when_api_product_belongs_to_different_environment() {
            when(updateApiProductUseCase.execute(any())).thenThrow(new ApiProductNotFoundException(API_PRODUCT_ID));

            var updatePayload = new io.gravitee.rest.api.management.v2.rest.model.UpdateApiProduct();
            updatePayload.setName("Updated Product");
            updatePayload.setVersion("1.0.0");

            try (Response response = rootTarget().request().put(json(updatePayload))) {
                assertThat(response.getStatus()).isEqualTo(NOT_FOUND_404);
            }
        }

        @Test
        void should_return_403_when_license_does_not_allow_api_product() {
            when(updateApiProductUseCase.execute(any())).thenThrow(
                new io.gravitee.rest.api.service.exceptions.ForbiddenFeatureException("api-product")
            );

            var updatePayload = new io.gravitee.rest.api.management.v2.rest.model.UpdateApiProduct();
            updatePayload.setName("Updated Product");
            updatePayload.setVersion("1.0.0");

            final Response response = rootTarget().request().put(json(updatePayload));

            assertThat(response.getStatus()).isEqualTo(FORBIDDEN_403);
        }

        @Test
        public void should_return_403_if_incorrect_permissions() {
            shouldReturn403(RolePermission.API_PRODUCT_DEFINITION, API_PRODUCT_ID, RolePermissionAction.UPDATE, () ->
                rootTarget().request().put(json(""))
            );
        }

        @Test
        void should_return_400_when_user_not_allowed_to_use_restricted_tag() {
            when(updateApiProductUseCase.execute(any())).thenThrow(new TagNotAllowedException(new String[] { "restricted-tag" }));

            var updatePayload = new io.gravitee.rest.api.management.v2.rest.model.UpdateApiProduct();
            updatePayload.setName("Updated Product");
            updatePayload.setVersion("1.0.0");
            updatePayload.setTags(List.of("restricted-tag"));

            try (Response response = rootTarget().request().put(json(updatePayload))) {
                assertThat(response.getStatus()).isEqualTo(BAD_REQUEST_400);
            }
        }
    }

    @Nested
    class DeployApiProductTest {

        @Test
        void should_deploy_api_product() {
            ApiProduct apiProduct = ApiProduct.builder()
                .id(API_PRODUCT_ID)
                .environmentId(ENV_ID)
                .name("My API Product")
                .description("Product description")
                .version("1.0.0")
                .createdAt(ZonedDateTime.now())
                .updatedAt(ZonedDateTime.now())
                .apiIds(new HashSet<>())
                .build();

            when(deployApiProductUseCase.execute(any())).thenReturn(new DeployApiProductUseCase.Output(apiProduct));

            final Response response = rootTarget().path("deployments").request().post(json(Map.of()));

            assertThat(response.getStatus()).isEqualTo(ACCEPTED_202);
            var captor = ArgumentCaptor.forClass(DeployApiProductUseCase.Input.class);
            verify(deployApiProductUseCase).execute(captor.capture());
            SoftAssertions.assertSoftly(soft -> {
                var input = captor.getValue();
                soft.assertThat(input.apiProductId()).isEqualTo(API_PRODUCT_ID);
                soft.assertThat(input.auditInfo()).isInstanceOf(AuditInfo.class);
            });
        }

        @Test
        void should_return_404_when_api_product_not_found() {
            when(deployApiProductUseCase.execute(any())).thenThrow(new ApiProductNotFoundException(API_PRODUCT_ID));

            final Response response = rootTarget().path("deployments").request().post(json(Map.of()));

            assertThat(response.getStatus()).isEqualTo(NOT_FOUND_404);
        }

        @Test
        void should_return_404_when_api_product_belongs_to_different_environment() {
            when(deployApiProductUseCase.execute(any())).thenThrow(new ApiProductNotFoundException(API_PRODUCT_ID));

            final Response response = rootTarget().path("deployments").request().post(json(Map.of()));

            assertThat(response.getStatus()).isEqualTo(NOT_FOUND_404);
        }

        @Test
        void should_return_403_when_license_does_not_allow_api_product() {
            when(deployApiProductUseCase.execute(any())).thenThrow(
                new io.gravitee.rest.api.service.exceptions.ForbiddenFeatureException("api-product")
            );

            final Response response = rootTarget().path("deployments").request().post(json(Map.of()));

            assertThat(response.getStatus()).isEqualTo(FORBIDDEN_403);
        }

        @Test
        public void should_return_403_if_incorrect_permissions() {
            shouldReturn403(RolePermission.API_PRODUCT_DEFINITION, API_PRODUCT_ID, RolePermissionAction.UPDATE, () ->
                rootTarget().path("deployments").request().post(json(Map.of()))
            );
        }
    }

    @Nested
    class VerifyApiProductDeploymentTest {

        @Test
        void should_verify_deployment() {
            when(verifyApiProductDeployUseCase.execute(any())).thenReturn(new VerifyApiProductDeployUseCase.Output(true, null));

            final Response response = rootTarget().path("deployments/_verify").request().get();

            assertThat(response.getStatus()).isEqualTo(OK_200);
        }

        @Test
        void should_return_404_when_api_product_belongs_to_different_environment() {
            doThrow(new ApiProductNotFoundException(API_PRODUCT_ID)).when(verifyApiProductExistsUseCase).execute(any());

            final Response response = rootTarget().path("deployments/_verify").request().get();

            assertThat(response.getStatus()).isEqualTo(NOT_FOUND_404);
        }

        @Test
        public void should_return_403_if_incorrect_permissions() {
            shouldReturn403(RolePermission.API_PRODUCT_DEFINITION, API_PRODUCT_ID, RolePermissionAction.READ, () ->
                rootTarget().path("deployments/_verify").request().get()
            );
        }
    }

    @Nested
    class ApiProductFlowsTest {

        @Test
        void should_get_the_flows_and_the_flow_mode() {
            var flowExecution = new FlowExecution();
            flowExecution.setMode(FlowMode.BEST_MATCH);
            flowExecution.setMatchRequired(true);
            when(getApiProductFlowsUseCase.execute(new GetApiProductFlowsUseCase.Input(ENV_ID, API_PRODUCT_ID))).thenReturn(
                new GetApiProductFlowsUseCase.Output(
                    new ApiProductFlows(flowExecution, List.of(Flow.builder().name("first").build(), Flow.builder().name("second").build()))
                )
            );

            final Response response = rootTarget().path("flows").request().get();

            assertThat(response.getStatus()).isEqualTo(OK_200);
            var body = response.readEntity(io.gravitee.rest.api.management.v2.rest.model.ApiProductFlows.class);
            assertThat(body.getFlowExecution().getMode()).isEqualTo(io.gravitee.rest.api.management.v2.rest.model.FlowMode.BEST_MATCH);
            assertThat(body.getFlowExecution().getMatchRequired()).isTrue();
            assertThat(body.getFlows()).extracting(FlowV4::getName).containsExactly("first", "second");
        }

        @Test
        void should_return_404_when_getting_the_flows_of_an_unknown_product() {
            when(getApiProductFlowsUseCase.execute(any())).thenThrow(new ApiProductNotFoundException(API_PRODUCT_ID));

            final Response response = rootTarget().path("flows").request().get();

            assertThat(response.getStatus()).isEqualTo(NOT_FOUND_404);
        }

        @Test
        void should_return_404_when_getting_the_flows_of_a_product_of_another_environment() {
            doThrow(new ApiProductNotFoundException(API_PRODUCT_ID)).when(verifyApiProductExistsUseCase).execute(any());

            final Response response = rootTarget().path("flows").request().get();

            assertThat(response.getStatus()).isEqualTo(NOT_FOUND_404);
            verify(getApiProductFlowsUseCase, never()).execute(any());
        }

        @Test
        void should_return_403_when_reading_flows_without_permission() {
            shouldReturn403(RolePermission.API_PRODUCT_DEFINITION, API_PRODUCT_ID, RolePermissionAction.READ, () ->
                rootTarget().path("flows").request().get()
            );
        }

        @Test
        void should_replace_the_flows_and_the_flow_mode() {
            when(updateApiProductFlowsUseCase.execute(any())).thenAnswer(invocation ->
                new UpdateApiProductFlowsUseCase.Output(invocation.<UpdateApiProductFlowsUseCase.Input>getArgument(0).apiProductFlows())
            );

            final Response response = rootTarget()
                .path("flows")
                .request()
                .put(
                    json(
                        Map.of(
                            "flowExecution",
                            Map.of("mode", "BEST_MATCH", "matchRequired", true),
                            "flows",
                            List.of(
                                Map.of("name", "first", "request", List.of(Map.of("policy", "transform-headers"))),
                                Map.of("name", "second")
                            )
                        )
                    )
                );

            assertThat(response.getStatus()).isEqualTo(OK_200);
            var captor = ArgumentCaptor.forClass(UpdateApiProductFlowsUseCase.Input.class);
            verify(updateApiProductFlowsUseCase).execute(captor.capture());
            var input = captor.getValue();
            assertThat(input.apiProductId()).isEqualTo(API_PRODUCT_ID);
            assertThat(input.auditInfo().environmentId()).isEqualTo(ENV_ID);
            assertThat(input.apiProductFlows().flowExecution().getMode()).isEqualTo(FlowMode.BEST_MATCH);
            assertThat(input.apiProductFlows().flowExecution().isMatchRequired()).isTrue();
            assertThat(input.apiProductFlows().flows()).extracting(Flow::getName).containsExactly("first", "second");
            assertThat(input.apiProductFlows().flows().get(0).getRequest()).extracting("policy").containsExactly("transform-headers");
            var body = response.readEntity(io.gravitee.rest.api.management.v2.rest.model.ApiProductFlows.class);
            assertThat(body.getFlows()).extracting(FlowV4::getName).containsExactly("first", "second");
        }

        @Test
        void should_store_the_default_mode_when_the_mode_is_left_out() {
            when(updateApiProductFlowsUseCase.execute(any())).thenAnswer(invocation ->
                new UpdateApiProductFlowsUseCase.Output(invocation.<UpdateApiProductFlowsUseCase.Input>getArgument(0).apiProductFlows())
            );

            rootTarget().path("flows").request().put(json(Map.of("flowExecution", Map.of("matchRequired", true), "flows", List.of())));

            var captor = ArgumentCaptor.forClass(UpdateApiProductFlowsUseCase.Input.class);
            verify(updateApiProductFlowsUseCase).execute(captor.capture());
            assertThat(captor.getValue().apiProductFlows().flowExecution().getMode()).isEqualTo(FlowMode.DEFAULT);
            assertThat(captor.getValue().apiProductFlows().flows()).isEmpty();
        }

        @Test
        void should_return_400_when_the_flows_are_left_out() {
            final Response response = rootTarget().path("flows").request().put(json(Map.of("flowExecution", Map.of("mode", "DEFAULT"))));

            assertThat(response.getStatus()).isEqualTo(BAD_REQUEST_400);
            verify(updateApiProductFlowsUseCase, never()).execute(any());
        }

        @Test
        void should_return_400_for_an_interact_step() {
            final Response response = rootTarget()
                .path("flows")
                .request()
                .put(json(Map.of("flows", List.of(Map.of("name", "native", "interact", List.of(Map.of("policy", "transform-headers")))))));

            assertThat(response.getStatus()).isEqualTo(BAD_REQUEST_400);
            verify(updateApiProductFlowsUseCase, never()).execute(any());
        }

        @Test
        void should_return_400_for_an_authenticated_connect_step() {
            final Response response = rootTarget()
                .path("flows")
                .request()
                .put(
                    json(Map.of("flows", List.of(Map.of("name", "native", "authenticatedConnect", List.of(Map.of("policy", "mqtt-acl"))))))
                );

            assertThat(response.getStatus()).isEqualTo(BAD_REQUEST_400);
            verify(updateApiProductFlowsUseCase, never()).execute(any());
        }

        @Test
        void should_return_400_when_the_use_case_refuses_the_flows() {
            when(updateApiProductFlowsUseCase.execute(any())).thenThrow(new ValidationDomainException("Flow 'x' has publish steps"));

            final Response response = rootTarget().path("flows").request().put(json(Map.of("flows", List.of(Map.of("name", "x")))));

            assertThat(response.getStatus()).isEqualTo(BAD_REQUEST_400);
        }

        @Test
        void should_return_404_when_replacing_the_flows_of_a_product_of_another_environment() {
            doThrow(new ApiProductNotFoundException(API_PRODUCT_ID)).when(verifyApiProductExistsUseCase).execute(any());

            final Response response = rootTarget().path("flows").request().put(json(Map.of("flows", List.of())));

            assertThat(response.getStatus()).isEqualTo(NOT_FOUND_404);
            verify(updateApiProductFlowsUseCase, never()).execute(any());
        }

        @Test
        void should_return_403_when_the_license_does_not_allow_api_products() {
            when(updateApiProductFlowsUseCase.execute(any())).thenThrow(
                new io.gravitee.rest.api.service.exceptions.ForbiddenFeatureException("api-product")
            );

            final Response response = rootTarget().path("flows").request().put(json(Map.of("flows", List.of())));

            assertThat(response.getStatus()).isEqualTo(FORBIDDEN_403);
        }

        @Test
        void should_return_403_when_replacing_flows_without_permission() {
            shouldReturn403(RolePermission.API_PRODUCT_DEFINITION, API_PRODUCT_ID, RolePermissionAction.UPDATE, () ->
                rootTarget().path("flows").request().put(json(Map.of("flows", List.of())))
            );
            verify(updateApiProductFlowsUseCase, never()).execute(any());
        }
    }

    private void stubStoredProductUpdate(ApiProduct stored) {
        when(updateApiProductUseCase.execute(any())).thenAnswer(invocation -> {
            var input = (UpdateApiProductUseCase.Input) invocation.getArgument(0);
            var updated = stored.toBuilder().build();
            updated.update(input.updateApiProduct());
            return new UpdateApiProductUseCase.Output(updated);
        });
    }
}
