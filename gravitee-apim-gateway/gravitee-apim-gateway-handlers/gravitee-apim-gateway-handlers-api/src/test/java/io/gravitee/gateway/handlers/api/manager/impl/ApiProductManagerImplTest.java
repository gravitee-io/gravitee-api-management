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
package io.gravitee.gateway.handlers.api.manager.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import io.gravitee.common.event.EventListener;
import io.gravitee.common.event.EventManager;
import io.gravitee.common.event.impl.SimpleEvent;
import io.gravitee.definition.model.v4.flow.Flow;
import io.gravitee.definition.model.v4.flow.execution.FlowExecution;
import io.gravitee.definition.model.v4.flow.execution.FlowMode;
import io.gravitee.definition.model.v4.flow.selector.HttpSelector;
import io.gravitee.definition.model.v4.flow.step.Step;
import io.gravitee.definition.model.v4.plan.Plan;
import io.gravitee.definition.model.v4.plan.PlanSecurity;
import io.gravitee.definition.model.v4.plan.PlanStatus;
import io.gravitee.definition.model.v4.resource.Resource;
import io.gravitee.gateway.env.GatewayConfiguration;
import io.gravitee.gateway.handlers.api.ReactableApiProduct;
import io.gravitee.gateway.handlers.api.event.ApiProductChangedEvent;
import io.gravitee.gateway.handlers.api.event.ApiProductEventType;
import io.gravitee.gateway.handlers.api.manager.ActionOnApi;
import io.gravitee.gateway.handlers.api.manager.ApiProductChange;
import io.gravitee.gateway.handlers.api.registry.ApiProductRegistry;
import io.gravitee.gateway.handlers.api.secrets.ApiProductSecretDiscovery;
import io.gravitee.gateway.reactive.handlers.api.v4.product.ApiProductRuntimeRegistry;
import io.gravitee.node.api.license.ForbiddenFeatureException;
import io.gravitee.node.api.license.License;
import io.gravitee.node.api.license.LicenseManager;
import io.gravitee.secrets.api.discovery.Definition;
import io.gravitee.secrets.api.discovery.DefinitionMetadata;
import io.gravitee.secrets.api.event.SecretDiscoveryEvent;
import io.gravitee.secrets.api.event.SecretDiscoveryEventType;
import io.reactivex.rxjava3.core.Completable;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Date;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * @author Arpit Mishra (arpit.mishra at graviteesource.com)
 * @author GraviteeSource Team
 */
@ExtendWith(MockitoExtension.class)
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class ApiProductManagerImplTest {

    @Mock
    private ApiProductRegistry apiProductRegistry;

    @Mock
    private EventManager eventManager;

    @Mock
    private LicenseManager licenseManager;

    @Mock
    private License license;

    @Mock
    private GatewayConfiguration gatewayConfiguration;

    @Mock
    private ApiProductRuntimeRegistry apiProductRuntimeRegistry;

    @Mock
    private ApiProductSecretDiscovery secretDiscovery;

    private ApiProductManagerImpl manager;

    @BeforeEach
    void setUp() {
        lenient().when(licenseManager.getOrganizationLicenseOrPlatform(any())).thenReturn(license);
        lenient().when(license.isFeatureEnabled("apim-api-products")).thenReturn(true);
        lenient().when(gatewayConfiguration.shardingTags()).thenReturn(Optional.of(List.of("internal")));
        lenient().when(gatewayConfiguration.hasMatchingTags(any())).thenReturn(true);
        manager = new ApiProductManagerImpl(
            apiProductRegistry,
            apiProductRuntimeRegistry,
            eventManager,
            licenseManager,
            gatewayConfiguration,
            secretDiscovery
        );
    }

    @Nested
    class RegistrationTest {

        @Test
        void should_register_new_api_product() {
            ReactableApiProduct apiProduct = createApiProduct("product-1", "env-1", new Date());

            manager.register(apiProduct);

            assertThat(manager.get("product-1")).isNotNull();
            verify(apiProductRegistry).register(apiProduct);
        }

        @Test
        void should_register_multiple_api_products() {
            ReactableApiProduct apiProduct1 = createApiProduct("product-1", "env-1", new Date());
            ReactableApiProduct apiProduct2 = createApiProduct("product-2", "env-1", new Date());

            manager.register(apiProduct1);
            manager.register(apiProduct2);

            assertThat(manager.get("product-1")).isNotNull();
            assertThat(manager.get("product-2")).isNotNull();
            assertThat(manager.getApiProducts()).hasSize(2);
        }

        @Test
        void should_update_existing_api_product_with_newer_deployed_date() {
            Date oldDate = new Date(System.currentTimeMillis() - 10000);
            Date newDate = new Date();

            ReactableApiProduct oldProduct = createApiProduct("product-1", "env-1", oldDate);
            ReactableApiProduct newProduct = createApiProduct("product-1", "env-1", newDate);
            newProduct.setName("Updated Product");

            manager.register(oldProduct);
            manager.register(newProduct);

            ReactableApiProduct retrieved = manager.get("product-1");
            assertThat(retrieved).isNotNull();
            assertThat(retrieved.getName()).isEqualTo("Updated Product");
            verify(apiProductRegistry, times(2)).register(any(ReactableApiProduct.class));
        }

        @Test
        void should_not_update_existing_api_product_with_older_deployed_date() {
            Date newDate = new Date();
            Date oldDate = new Date(System.currentTimeMillis() - 10000);

            ReactableApiProduct newProduct = createApiProduct("product-1", "env-1", newDate);
            newProduct.setName("Newer Product");

            ReactableApiProduct oldProduct = createApiProduct("product-1", "env-1", oldDate);
            oldProduct.setName("Older Product");

            manager.register(newProduct);
            manager.register(oldProduct);

            ReactableApiProduct retrieved = manager.get("product-1");
            assertThat(retrieved).isNotNull();
            assertThat(retrieved.getName()).isEqualTo("Newer Product");
            verify(apiProductRegistry, times(1)).register(any(ReactableApiProduct.class));
        }

        @Test
        void should_get_all_api_products() {
            ReactableApiProduct apiProduct1 = createApiProduct("product-1", "env-1", new Date());
            ReactableApiProduct apiProduct2 = createApiProduct("product-2", "env-1", new Date());
            ReactableApiProduct apiProduct3 = createApiProduct("product-3", "env-2", new Date());

            manager.register(apiProduct1);
            manager.register(apiProduct2);
            manager.register(apiProduct3);

            Collection<ReactableApiProduct> allProducts = manager.getApiProducts();
            assertThat(allProducts).hasSize(3);
        }
    }

    @Nested
    class UnregistrationTest {

        @Test
        void should_unregister_existing_api_product() {
            ReactableApiProduct apiProduct = createApiProduct("product-1", "env-1", new Date());
            manager.register(apiProduct);

            assertThat(manager.get("product-1")).isNotNull();

            manager.unregister("product-1");

            assertThat(manager.get("product-1")).isNull();
            verify(apiProductRegistry).remove("product-1", "env-1");
        }

        @Test
        void should_remove_from_registry_before_emitting_undeploy_event() {
            ReactableApiProduct apiProduct = createApiProduct("product-1", "env-1", new Date());
            manager.register(apiProduct);

            InOrder inOrder = inOrder(apiProductRegistry, eventManager);
            manager.unregister("product-1");

            inOrder.verify(apiProductRegistry).remove("product-1", "env-1");
            inOrder.verify(eventManager).publishEvent(eq(ApiProductEventType.UNDEPLOY), any(ApiProductChangedEvent.class));
        }

        @Test
        void should_not_fail_when_unregistering_non_existent_product() {
            manager.unregister("non-existent");

            verify(apiProductRegistry, never()).remove(any(), any());
        }

        @Test
        void should_unregister_only_specified_product() {
            ReactableApiProduct apiProduct1 = createApiProduct("product-1", "env-1", new Date());
            ReactableApiProduct apiProduct2 = createApiProduct("product-2", "env-1", new Date());

            manager.register(apiProduct1);
            manager.register(apiProduct2);

            manager.unregister("product-1");

            assertThat(manager.get("product-1")).isNull();
            assertThat(manager.get("product-2")).isNotNull();
        }
    }

    @Nested
    class GetTest {

        @Test
        void should_return_null_for_non_existent_product() {
            ReactableApiProduct retrieved = manager.get("non-existent");
            assertThat(retrieved).isNull();
        }

        @Test
        void should_return_registered_product() {
            ReactableApiProduct apiProduct = createApiProduct("product-1", "env-1", new Date());
            manager.register(apiProduct);

            ReactableApiProduct retrieved = manager.get("product-1");
            assertThat(retrieved).isNotNull();
            assertThat(retrieved.getId()).isEqualTo("product-1");
        }
    }

    @Nested
    class DeploymentLifecycleTest {

        @Test
        void should_deploy_then_update_then_undeploy() {
            Date deployDate = new Date();
            ReactableApiProduct initialProduct = createApiProduct("product-1", "env-1", deployDate);
            initialProduct.setVersion("1.0");

            // Deploy
            manager.register(initialProduct);
            assertThat(manager.get("product-1")).isNotNull();
            assertThat(manager.get("product-1").getVersion()).isEqualTo("1.0");

            // Update
            Date updateDate = new Date(deployDate.getTime() + 5000);
            ReactableApiProduct updatedProduct = createApiProduct("product-1", "env-1", updateDate);
            updatedProduct.setVersion("2.0");
            manager.register(updatedProduct);
            assertThat(manager.get("product-1").getVersion()).isEqualTo("2.0");

            // Undeploy
            manager.unregister("product-1");
            assertThat(manager.get("product-1")).isNull();

            verify(apiProductRegistry, times(2)).register(any(ReactableApiProduct.class));
            verify(apiProductRegistry).remove("product-1", "env-1");
        }

        @Test
        void should_handle_multiple_updates_with_same_deployment_date() {
            Date deployDate = new Date();
            ReactableApiProduct product1 = createApiProduct("product-1", "env-1", deployDate);
            product1.setVersion("1.0");

            ReactableApiProduct product2 = createApiProduct("product-1", "env-1", deployDate);
            product2.setVersion("1.1");

            manager.register(product1);
            manager.register(product2);

            // Since dates are the same, no update should occur (not before)
            assertThat(manager.get("product-1").getVersion()).isEqualTo("1.0");
            verify(apiProductRegistry, times(1)).register(any(ReactableApiProduct.class));
        }
    }

    @Nested
    class RegistryIntegrationTest {

        @Test
        void should_register_product_in_registry_on_deploy() {
            ReactableApiProduct apiProduct = createApiProduct("product-1", "env-1", new Date());

            manager.register(apiProduct);

            verify(apiProductRegistry).register(apiProduct);
        }

        @Test
        void should_remove_product_from_registry_on_undeploy() {
            ReactableApiProduct apiProduct = createApiProduct("product-1", "env-1", new Date());

            manager.register(apiProduct);
            manager.unregister("product-1");

            verify(apiProductRegistry).remove("product-1", "env-1");
        }

        @Test
        void should_update_product_in_registry_on_update() {
            Date oldDate = new Date(System.currentTimeMillis() - 10000);
            Date newDate = new Date();

            ReactableApiProduct oldProduct = createApiProduct("product-1", "env-1", oldDate);
            ReactableApiProduct newProduct = createApiProduct("product-1", "env-1", newDate);

            manager.register(oldProduct);
            manager.register(newProduct);

            verify(apiProductRegistry, times(2)).register(any(ReactableApiProduct.class));
        }
    }

    @Nested
    class RegisterWithCallbackTest {

        @Test
        void should_run_beforeEmit_callback_before_emitting_event_on_deploy() {
            ReactableApiProduct apiProduct = createApiProduct("product-1", "env-1", new Date());
            boolean[] callbackRan = { false };

            manager.register(apiProduct, change -> Completable.fromRunnable(() -> callbackRan[0] = true)).blockingAwait();

            assertThat(callbackRan[0]).isTrue();
            verify(apiProductRegistry).register(apiProduct);
            verify(eventManager).publishEvent(eq(ApiProductEventType.DEPLOY), any(ApiProductChangedEvent.class));
        }

        @Test
        void should_run_beforeEmit_callback_before_emitting_event_on_update() {
            Date oldDate = new Date(System.currentTimeMillis() - 10000);
            Date newDate = new Date();
            ReactableApiProduct oldProduct = createApiProduct("product-1", "env-1", oldDate);
            ReactableApiProduct newProduct = createApiProduct("product-1", "env-1", newDate);
            newProduct.setApiIds(Set.of("api-1", "api-2", "api-3"));
            boolean[] callbackRan = { false };

            manager.register(oldProduct);
            manager.register(newProduct, change -> Completable.fromRunnable(() -> callbackRan[0] = true)).blockingAwait();

            assertThat(callbackRan[0]).isTrue();
            verify(eventManager).publishEvent(eq(ApiProductEventType.UPDATE), any(ApiProductChangedEvent.class));
        }

        @Test
        void should_emit_update_event_with_union_of_previous_and_current_member_api_ids() {
            Date oldDate = new Date(System.currentTimeMillis() - 10000);
            Date newDate = new Date();

            ReactableApiProduct oldProduct = createApiProduct("product-1", "env-1", oldDate);
            oldProduct.setApiIds(Set.of("api-1", "api-2"));

            ReactableApiProduct newProduct = createApiProduct("product-1", "env-1", newDate);
            newProduct.setApiIds(Set.of("api-2", "api-3"));

            manager.register(oldProduct);

            ArgumentCaptor<ApiProductChangedEvent> eventCaptor = ArgumentCaptor.forClass(ApiProductChangedEvent.class);
            manager.register(newProduct);

            verify(eventManager).publishEvent(eq(ApiProductEventType.UPDATE), eventCaptor.capture());
            assertThat(eventCaptor.getValue().getApiIds()).containsExactlyInAnyOrder("api-1", "api-2", "api-3");
        }

        @Test
        void should_deploy_successfully_when_no_op_beforeEmit() {
            ReactableApiProduct apiProduct = createApiProduct("product-1", "env-1", new Date());

            manager.register(apiProduct, change -> Completable.complete()).blockingAwait();

            verify(apiProductRegistry).register(apiProduct);
            verify(eventManager).publishEvent(eq(ApiProductEventType.DEPLOY), any(ApiProductChangedEvent.class));
        }

        @Test
        void should_not_run_beforeEmit_when_product_not_deployed_or_updated() {
            ReactableApiProduct existingProduct = createApiProduct("product-1", "env-1", new Date());
            manager.register(existingProduct);

            Date olderDate = new Date(System.currentTimeMillis() - 10000);
            ReactableApiProduct olderProduct = createApiProduct("product-1", "env-1", olderDate);
            olderProduct.setName("Older");
            boolean[] callbackRan = { false };

            manager.register(olderProduct, change -> Completable.fromRunnable(() -> callbackRan[0] = true)).blockingAwait();

            assertThat(callbackRan[0]).isFalse();
            verify(apiProductRegistry, times(1)).register(any(ReactableApiProduct.class));
        }
    }

    @Nested
    class ChangeAwareUpdateTest {

        private final Date oldDate = new Date(System.currentTimeMillis() - 10000);
        private final Date newDate = new Date();

        @Test
        void should_update_only_the_index_when_only_the_name_changes() {
            ReactableApiProduct newProduct = createApiProduct("product-1", "env-1", newDate);
            newProduct.setName("Renamed");
            manager.register(createApiProduct("product-1", "env-1", oldDate));

            manager.register(newProduct);

            assertThat(manager.get("product-1")).isSameAs(newProduct);
            verify(apiProductRegistry).register(newProduct);
            verify(eventManager, never()).publishEvent(eq(ApiProductEventType.UPDATE), any(ApiProductChangedEvent.class));
        }

        @Test
        void should_notify_member_apis_without_resyncing_them_when_only_a_plan_flow_changes() {
            ReactableApiProduct oldProduct = createApiProduct("product-1", "env-1", oldDate);
            oldProduct.setPlans(List.of(plan("plan-1")));
            Plan withFlow = plan("plan-1");
            withFlow.setFlows(List.of(Flow.builder().name("flow").build()));
            ReactableApiProduct newProduct = createApiProduct("product-1", "env-1", newDate);
            newProduct.setPlans(List.of(withFlow));
            manager.register(oldProduct);

            manager.register(newProduct);

            ArgumentCaptor<ApiProductChangedEvent> event = ArgumentCaptor.forClass(ApiProductChangedEvent.class);
            verify(eventManager).publishEvent(eq(ApiProductEventType.UPDATE), event.capture());
            assertThat(event.getValue().getApiIds()).containsExactlyInAnyOrder("api-1", "api-2");
            assertThat(event.getValue().getApiIdsToResync()).isEmpty();
        }

        @Test
        void should_resync_only_the_added_and_removed_apis() {
            ReactableApiProduct oldProduct = createApiProduct("product-1", "env-1", oldDate);
            oldProduct.setApiIds(Set.of("api-1", "api-2"));
            ReactableApiProduct newProduct = createApiProduct("product-1", "env-1", newDate);
            newProduct.setApiIds(Set.of("api-2", "api-3"));
            manager.register(oldProduct);

            manager.register(newProduct);

            ArgumentCaptor<ApiProductChangedEvent> event = ArgumentCaptor.forClass(ApiProductChangedEvent.class);
            verify(eventManager).publishEvent(eq(ApiProductEventType.UPDATE), event.capture());
            assertThat(event.getValue().getApiIds()).containsExactlyInAnyOrder("api-1", "api-2", "api-3");
            assertThat(event.getValue().getApiIdsToResync()).containsExactlyInAnyOrder("api-1", "api-3");
        }

        @Test
        void should_resync_every_member_api_on_first_deployment() {
            manager.register(createApiProduct("product-1", "env-1", newDate));

            ArgumentCaptor<ApiProductChangedEvent> event = ArgumentCaptor.forClass(ApiProductChangedEvent.class);
            verify(eventManager).publishEvent(eq(ApiProductEventType.DEPLOY), event.capture());
            assertThat(event.getValue().getApiIdsToResync()).containsExactlyInAnyOrder("api-1", "api-2");
        }

        @Test
        void should_hand_the_change_against_the_deployed_product_to_the_before_publish_step() {
            ReactableApiProduct oldProduct = createApiProduct("product-1", "env-1", oldDate);
            oldProduct.setPlans(List.of(plan("plan-1"), plan("plan-2")));
            ReactableApiProduct newProduct = createApiProduct("product-1", "env-1", newDate);
            newProduct.setPlans(List.of(plan("plan-1"), plan("plan-3")));
            manager.register(oldProduct);
            List<ApiProductChange> changes = new ArrayList<>();

            manager.register(newProduct, change -> Completable.fromRunnable(() -> changes.add(change))).blockingAwait();

            assertThat(changes).hasSize(1);
            assertThat(changes.getFirst().planIdsToEvict()).containsExactly("plan-2");
            assertThat(changes.getFirst().planIdsToLoadSubscriptionsFor()).containsExactly("plan-3");
        }

        @Test
        void should_restore_the_deployed_version_when_the_before_publish_step_fails() {
            ReactableApiProduct oldProduct = createApiProduct("product-1", "env-1", oldDate);
            oldProduct.setPlans(List.of(plan("plan-1")));
            ReactableApiProduct failedProduct = createApiProduct("product-1", "env-1", newDate);
            failedProduct.setPlans(List.of(plan("plan-1"), plan("plan-2")));
            manager.register(oldProduct);

            manager
                .register(failedProduct, change -> Completable.error(new IllegalStateException("repository down")))
                .test()
                .assertError(e -> "repository down".equals(e.getMessage()));

            assertThat(manager.get("product-1")).isSameAs(oldProduct);
            verify(apiProductRegistry, times(2)).register(oldProduct);
            verify(eventManager, never()).publishEvent(eq(ApiProductEventType.UPDATE), any(ApiProductChangedEvent.class));
        }

        @Test
        void should_load_again_the_plan_a_failed_update_could_not_load() {
            ReactableApiProduct oldProduct = createApiProduct("product-1", "env-1", oldDate);
            oldProduct.setPlans(List.of(plan("plan-1")));
            ReactableApiProduct failedProduct = createApiProduct("product-1", "env-1", new Date(oldDate.getTime() + 1));
            failedProduct.setPlans(List.of(plan("plan-1"), plan("plan-2")));
            ReactableApiProduct nextProduct = createApiProduct("product-1", "env-1", newDate);
            nextProduct.setPlans(List.of(plan("plan-1"), plan("plan-2")));
            manager.register(oldProduct);
            manager
                .register(failedProduct, change -> Completable.error(new IllegalStateException("repository down")))
                .test()
                .assertError(IllegalStateException.class);
            List<ApiProductChange> changes = new ArrayList<>();

            manager.register(nextProduct, change -> Completable.fromRunnable(() -> changes.add(change))).blockingAwait();

            assertThat(changes.getFirst().planIdsToLoadSubscriptionsFor()).containsExactly("plan-2");
        }

        @Test
        void should_keep_a_newer_version_stored_while_a_failed_update_was_loading() {
            ReactableApiProduct oldProduct = createApiProduct("product-1", "env-1", oldDate);
            ReactableApiProduct failedProduct = createApiProduct("product-1", "env-1", new Date(oldDate.getTime() + 1));
            ReactableApiProduct newerProduct = createApiProduct("product-1", "env-1", newDate);
            manager.register(oldProduct);

            manager
                .register(failedProduct, change ->
                    Completable.fromRunnable(() -> manager.register(newerProduct)).andThen(
                        Completable.error(new IllegalStateException("repository down"))
                    )
                )
                .test()
                .assertError(IllegalStateException.class);

            assertThat(manager.get("product-1")).isSameAs(newerProduct);
            verify(apiProductRegistry, times(1)).register(oldProduct);
            verify(apiProductRegistry, never()).remove("product-1", "env-1");
        }

        @Test
        void should_forget_a_first_deployment_whose_before_publish_step_fails() {
            ReactableApiProduct product = createApiProduct("product-1", "env-1", newDate);

            manager
                .register(product, change -> Completable.error(new IllegalStateException("repository down")))
                .test()
                .assertError(e -> "repository down".equals(e.getMessage()));

            assertThat(manager.get("product-1")).isNull();
            verify(apiProductRegistry).remove("product-1", "env-1");
            verify(eventManager, never()).publishEvent(eq(ApiProductEventType.DEPLOY), any(ApiProductChangedEvent.class));
        }

        @Test
        void should_resync_every_member_api_when_the_only_plan_is_retagged_away_from_this_gateway() {
            when(gatewayConfiguration.hasMatchingTags(Set.of("external"))).thenReturn(false);
            Plan internal = plan("plan-1");
            internal.setTags(Set.of("internal"));
            Plan external = plan("plan-1");
            external.setTags(Set.of("external"));
            ReactableApiProduct oldProduct = createApiProduct("product-1", "env-1", oldDate);
            oldProduct.setPlans(List.of(internal));
            ReactableApiProduct newProduct = createApiProduct("product-1", "env-1", newDate);
            newProduct.setPlans(List.of(external));
            manager.register(oldProduct);

            manager.register(newProduct);

            ArgumentCaptor<ApiProductChangedEvent> event = ArgumentCaptor.forClass(ApiProductChangedEvent.class);
            verify(eventManager).publishEvent(eq(ApiProductEventType.UPDATE), event.capture());
            assertThat(event.getValue().getApiIdsToResync()).containsExactlyInAnyOrder("api-1", "api-2");
        }

        private Plan plan(String id) {
            return Plan.builder()
                .id(id)
                .name("Plan " + id)
                .security(PlanSecurity.builder().type("api-key").build())
                .status(PlanStatus.PUBLISHED)
                .build();
        }
    }

    @Nested
    class RuntimeTest {

        private final Date oldDate = new Date(System.currentTimeMillis() - 10000);
        private final Date newDate = new Date();

        @Test
        void should_publish_the_runtime_before_emitting_the_deploy_event() {
            ReactableApiProduct product = createApiProduct("product-1", "env-1", newDate);

            manager.register(product);

            InOrder inOrder = inOrder(apiProductRuntimeRegistry, eventManager);
            inOrder.verify(apiProductRuntimeRegistry).deploy(product);
            inOrder.verify(eventManager).publishEvent(eq(ApiProductEventType.DEPLOY), any(ApiProductChangedEvent.class));
        }

        @Test
        void should_keep_the_runtime_when_only_the_name_changes() {
            ReactableApiProduct oldProduct = createApiProduct("product-1", "env-1", oldDate);
            ReactableApiProduct renamed = createApiProduct("product-1", "env-1", newDate);
            renamed.setName("Renamed");
            manager.register(oldProduct);

            manager.register(renamed);

            verify(apiProductRuntimeRegistry, never()).deploy(renamed);
        }

        @Test
        void should_swap_the_runtime_when_a_plan_flow_changes() {
            ReactableApiProduct oldProduct = createApiProduct("product-1", "env-1", oldDate);
            ReactableApiProduct withFlow = createApiProduct("product-1", "env-1", newDate);
            Plan plan = Plan.builder()
                .id("plan-1")
                .status(PlanStatus.PUBLISHED)
                .flows(List.of(Flow.builder().name("flow").build()))
                .build();
            withFlow.setPlans(List.of(plan));
            manager.register(oldProduct);

            manager.register(withFlow);

            verify(apiProductRuntimeRegistry).deploy(withFlow);
        }

        @Test
        void should_swap_the_runtime_when_the_flow_mode_changes() {
            ReactableApiProduct oldProduct = createApiProduct("product-1", "env-1", oldDate);
            ReactableApiProduct bestMatch = createApiProduct("product-1", "env-1", newDate);
            FlowExecution flowExecution = new FlowExecution();
            flowExecution.setMode(FlowMode.BEST_MATCH);
            bestMatch.setFlowExecution(flowExecution);
            manager.register(oldProduct);

            manager.register(bestMatch);

            verify(apiProductRuntimeRegistry).deploy(bestMatch);
        }

        @Test
        void should_swap_the_runtime_when_only_resources_change() {
            Resource resource = Resource.builder().name("cache").type("cache").configuration("{}").enabled(true).build();
            ReactableApiProduct oldProduct = createApiProduct("product-1", "env-1", oldDate);
            ReactableApiProduct withResources = createApiProduct("product-1", "env-1", newDate);
            withResources.setResources(List.of(resource));
            manager.register(oldProduct);

            manager.register(withResources);

            verify(apiProductRuntimeRegistry).deploy(withResources);
        }

        @Test
        void should_put_back_the_previous_runtime_when_an_update_fails() {
            ReactableApiProduct oldProduct = createApiProduct("product-1", "env-1", oldDate);
            ReactableApiProduct failed = createApiProduct("product-1", "env-1", newDate);
            failed.setApiIds(Set.of("api-3"));
            manager.register(oldProduct);

            manager
                .register(failed, change -> Completable.error(new IllegalStateException("repository down")))
                .test()
                .assertError(IllegalStateException.class);

            InOrder inOrder = inOrder(apiProductRuntimeRegistry);
            inOrder.verify(apiProductRuntimeRegistry).deploy(failed);
            inOrder.verify(apiProductRuntimeRegistry).deploy(oldProduct);
        }

        @Test
        void should_remove_the_runtime_of_a_failed_first_deployment() {
            ReactableApiProduct product = createApiProduct("product-1", "env-1", newDate);

            manager
                .register(product, change -> Completable.error(new IllegalStateException("repository down")))
                .test()
                .assertError(IllegalStateException.class);

            verify(apiProductRuntimeRegistry).remove("product-1", "env-1");
        }

        @Test
        void should_remove_the_runtime_on_undeploy() {
            manager.register(createApiProduct("product-1", "env-1", newDate));

            manager.unregister("product-1");

            verify(apiProductRuntimeRegistry).remove("product-1", "env-1");
        }

        @Test
        void should_refuse_a_first_deployment_whose_runtime_cannot_start() {
            ReactableApiProduct product = createApiProduct("product-1", "env-1", newDate);
            doThrow(new IllegalStateException("runtime cannot start")).when(apiProductRuntimeRegistry).deploy(product);
            List<ApiProductChange> beforeEmitCalls = new ArrayList<>();

            manager
                .register(product, change -> {
                    beforeEmitCalls.add(change);
                    return Completable.complete();
                })
                .test()
                .assertError(e -> "runtime cannot start".equals(e.getMessage()));

            assertThat(manager.get("product-1")).isNull();
            assertThat(beforeEmitCalls).isEmpty();
            verify(apiProductRegistry, never()).register(product);
            verify(eventManager, never()).publishEvent(eq(ApiProductEventType.DEPLOY), any(ApiProductChangedEvent.class));
        }

        @Test
        void should_refuse_an_update_whose_runtime_cannot_start_and_keep_the_deployed_version() {
            ReactableApiProduct oldProduct = createApiProduct("product-1", "env-1", oldDate);
            ReactableApiProduct newProduct = createApiProduct("product-1", "env-1", newDate);
            newProduct.setApiIds(Set.of("api-1", "api-2", "api-3"));
            manager.register(oldProduct);
            doThrow(new IllegalStateException("runtime cannot start")).when(apiProductRuntimeRegistry).deploy(newProduct);
            List<ApiProductChange> beforeEmitCalls = new ArrayList<>();

            manager
                .register(newProduct, change -> {
                    beforeEmitCalls.add(change);
                    return Completable.complete();
                })
                .test()
                .assertError(e -> "runtime cannot start".equals(e.getMessage()));

            assertThat(manager.get("product-1")).isSameAs(oldProduct);
            assertThat(beforeEmitCalls).isEmpty();
            verify(apiProductRegistry, never()).register(newProduct);
            verify(eventManager, never()).publishEvent(eq(ApiProductEventType.UPDATE), any(ApiProductChangedEvent.class));
        }

        @Test
        void should_still_restore_the_deployed_version_when_its_runtime_cannot_be_put_back() {
            ReactableApiProduct oldProduct = createApiProduct("product-1", "env-1", oldDate);
            ReactableApiProduct failed = createApiProduct("product-1", "env-1", newDate);
            failed.setApiIds(Set.of("api-3"));
            manager.register(oldProduct);
            lenient()
                .doThrow(new IllegalStateException("runtime cannot start"))
                .when(apiProductRuntimeRegistry)
                .deploy(argThat(product -> product == oldProduct));

            manager
                .register(failed, change -> Completable.error(new IllegalStateException("repository down")))
                .test()
                .assertError(e -> "repository down".equals(e.getMessage()));

            assertThat(manager.get("product-1")).isSameAs(oldProduct);
            verify(apiProductRegistry, times(2)).register(oldProduct);
        }

        @Test
        void should_not_touch_the_runtime_when_an_update_that_only_renamed_the_product_fails() {
            ReactableApiProduct oldProduct = createApiProduct("product-1", "env-1", oldDate);
            ReactableApiProduct renamed = createApiProduct("product-1", "env-1", newDate);
            renamed.setName("Renamed");
            manager.register(oldProduct);
            clearInvocations(apiProductRuntimeRegistry);

            manager
                .register(renamed, change -> Completable.error(new IllegalStateException("repository down")))
                .test()
                .assertError(IllegalStateException.class);

            assertThat(manager.get("product-1")).isSameAs(oldProduct);
            verifyNoInteractions(apiProductRuntimeRegistry);
        }
    }

    @Nested
    class EdgeCasesTest {

        @Test
        void should_handle_null_deployed_date_gracefully() {
            ReactableApiProduct productWithoutDate = createApiProduct("product-1", "env-1", null);

            manager.register(productWithoutDate);

            assertThat(manager.get("product-1")).isNotNull();
        }

        @Test
        void should_handle_product_with_empty_api_ids() {
            ReactableApiProduct apiProduct = ReactableApiProduct.builder()
                .id("product-1")
                .name("Empty Product")
                .version("1.0")
                .apiIds(Set.of())
                .environmentId("env-1")
                .deployedAt(new Date())
                .build();

            manager.register(apiProduct);

            assertThat(manager.get("product-1")).isNotNull();
            assertThat(manager.get("product-1").getApiIds()).isEmpty();
        }

        @Test
        void should_not_register_when_license_does_not_allow_api_product() {
            when(license.isFeatureEnabled("apim-api-products")).thenReturn(false);
            ReactableApiProduct apiProduct = createApiProduct("product-1", "env-1", new Date());

            manager.register(apiProduct);

            assertThat(manager.get("product-1")).isNull();
            verify(apiProductRegistry, never()).register(any());
        }

        @Test
        void should_handle_concurrent_registrations() throws InterruptedException {
            Thread thread1 = new Thread(() -> {
                for (int i = 0; i < 50; i++) {
                    manager.register(createApiProduct("product-" + i, "env-1", new Date()));
                }
            });

            Thread thread2 = new Thread(() -> {
                for (int i = 50; i < 100; i++) {
                    manager.register(createApiProduct("product-" + i, "env-1", new Date()));
                }
            });

            thread1.start();
            thread2.start();
            thread1.join();
            thread2.join();

            assertThat(manager.getApiProducts()).hasSize(100);
        }
    }

    @Nested
    class ShardingTagFilterTest {

        @Test
        void should_not_deploy_when_product_tags_do_not_match_gateway() {
            when(gatewayConfiguration.hasMatchingTags(Set.of("external"))).thenReturn(false);

            ReactableApiProduct apiProduct = createApiProduct("product-1", "env-1", new Date());
            apiProduct.setTags(Set.of("external"));

            manager.register(apiProduct);

            assertThat(manager.get("product-1")).isNull();
            verify(apiProductRegistry, never()).register(any());
        }

        @Test
        void should_deploy_when_product_tags_match_gateway() {
            when(gatewayConfiguration.hasMatchingTags(Set.of("internal"))).thenReturn(true);

            ReactableApiProduct apiProduct = createApiProduct("product-1", "env-1", new Date());
            apiProduct.setTags(Set.of("internal"));

            manager.register(apiProduct);

            assertThat(manager.get("product-1")).isNotNull();
            verify(apiProductRegistry).register(apiProduct);
        }

        @Test
        void should_undeploy_previously_deployed_product_when_tags_change_to_non_matching() {
            when(gatewayConfiguration.hasMatchingTags(Set.of("internal"))).thenReturn(true);
            when(gatewayConfiguration.hasMatchingTags(Set.of("external"))).thenReturn(false);

            ReactableApiProduct apiProduct = createApiProduct("product-1", "env-1", new Date(System.currentTimeMillis() - 10000));
            apiProduct.setTags(Set.of("internal"));
            manager.register(apiProduct);
            assertThat(manager.get("product-1")).isNotNull();

            ReactableApiProduct updatedProduct = createApiProduct("product-1", "env-1", new Date());
            updatedProduct.setTags(Set.of("external"));
            manager.register(updatedProduct);

            assertThat(manager.get("product-1")).isNull();
            verify(apiProductRegistry).remove("product-1", "env-1");
        }

        @Test
        void should_deploy_product_with_empty_tags_regardless_of_gateway_tags() {
            ReactableApiProduct apiProduct = createApiProduct("product-1", "env-1", new Date());
            apiProduct.setTags(null);

            manager.register(apiProduct);

            assertThat(manager.get("product-1")).isNotNull();
            verify(apiProductRegistry).register(apiProduct);
        }
    }

    @Nested
    class RequiredActionForTest {

        @Test
        void should_deploy_a_product_whose_tags_match() {
            when(gatewayConfiguration.hasMatchingTags(Set.of("internal"))).thenReturn(true);

            ReactableApiProduct apiProduct = createApiProduct("product-1", "env-1", new Date());
            apiProduct.setTags(Set.of("internal"));

            assertThat(manager.requiredActionFor(apiProduct)).isEqualTo(ActionOnApi.DEPLOY);
        }

        @Test
        void should_deploy_a_matching_product_that_is_already_deployed() {
            when(gatewayConfiguration.hasMatchingTags(Set.of("internal"))).thenReturn(true);

            ReactableApiProduct deployed = createApiProduct("product-1", "env-1", new Date(System.currentTimeMillis() - 10000));
            deployed.setTags(Set.of("internal"));
            manager.register(deployed);

            ReactableApiProduct incoming = createApiProduct("product-1", "env-1", new Date());
            incoming.setTags(Set.of("internal"));

            assertThat(manager.requiredActionFor(incoming)).isEqualTo(ActionOnApi.DEPLOY);
        }

        @Test
        void should_undeploy_a_deployed_product_retagged_away_from_the_gateway() {
            when(gatewayConfiguration.hasMatchingTags(Set.of("internal"))).thenReturn(true);
            when(gatewayConfiguration.hasMatchingTags(Set.of("external"))).thenReturn(false);

            ReactableApiProduct deployed = createApiProduct("product-1", "env-1", new Date(System.currentTimeMillis() - 10000));
            deployed.setTags(Set.of("internal"));
            manager.register(deployed);

            ReactableApiProduct retagged = createApiProduct("product-1", "env-1", new Date());
            retagged.setTags(Set.of("external"));

            assertThat(manager.requiredActionFor(retagged)).isEqualTo(ActionOnApi.UNDEPLOY);
            assertThat(manager.get("product-1")).isSameAs(deployed);
        }

        @Test
        void should_ignore_a_product_outside_the_shard_that_is_not_deployed() {
            when(gatewayConfiguration.hasMatchingTags(Set.of("external"))).thenReturn(false);

            ReactableApiProduct apiProduct = createApiProduct("product-1", "env-1", new Date());
            apiProduct.setTags(Set.of("external"));

            assertThat(manager.requiredActionFor(apiProduct)).isEqualTo(ActionOnApi.NONE);
        }
    }

    @Nested
    class PluginLicenseTest {

        private final Date oldDate = new Date(System.currentTimeMillis() - 10000);
        private final Date newDate = new Date();

        @Test
        void should_not_deploy_a_product_with_a_policy_the_license_does_not_allow() throws Exception {
            ReactableApiProduct product = createApiProduct("product-1", "env-1", newDate);
            product.setFlows(List.of(flowWith("ee-policy")));
            forbid("ee-policy");

            manager.register(product);

            assertThat(manager.get("product-1")).isNull();
            verify(apiProductRuntimeRegistry, never()).deploy(any());
            verify(apiProductRegistry, never()).register(any());
            verify(eventManager, never()).publishEvent(eq(ApiProductEventType.DEPLOY), any(ApiProductChangedEvent.class));
        }

        @Test
        void should_refuse_an_update_adding_an_unlicensed_policy_and_keep_the_deployed_version() throws Exception {
            ReactableApiProduct deployed = createApiProduct("product-1", "env-1", oldDate);
            ReactableApiProduct withEePolicy = createApiProduct("product-1", "env-1", newDate);
            withEePolicy.setPlans(
                List.of(Plan.builder().id("plan-1").status(PlanStatus.PUBLISHED).flows(List.of(flowWith("ee-policy"))).build())
            );
            forbid("ee-policy");
            manager.register(deployed);
            clearInvocations(apiProductRuntimeRegistry, apiProductRegistry, eventManager);

            manager.register(withEePolicy);

            assertThat(manager.get("product-1")).isSameAs(deployed);
            verifyNoInteractions(apiProductRuntimeRegistry, apiProductRegistry);
            verify(eventManager, never()).publishEvent(any(ApiProductEventType.class), any(ApiProductChangedEvent.class));
        }

        @Test
        void should_check_the_security_flows_and_resources_of_the_plans_served_here_and_the_product() throws Exception {
            when(gatewayConfiguration.hasMatchingTags(Set.of("other-shard"))).thenReturn(false);
            ReactableApiProduct product = createApiProduct("product-1", "env-1", newDate);
            product.setPlans(
                List.of(
                    Plan.builder()
                        .id("served")
                        .status(PlanStatus.PUBLISHED)
                        .security(PlanSecurity.builder().type("jwt").build())
                        .flows(List.of(flowWith("plan-policy")))
                        .build(),
                    Plan.builder()
                        .id("other-shard")
                        .status(PlanStatus.PUBLISHED)
                        .tags(Set.of("other-shard"))
                        .security(PlanSecurity.builder().type("oauth2").build())
                        .flows(List.of(flowWith("other-shard-policy")))
                        .build()
                )
            );
            product.setFlows(List.of(flowWith("product-policy")));
            product.setResources(
                List.of(
                    Resource.builder().name("cache").type("cache-redis").enabled(true).build(),
                    Resource.builder().name("off").type("disabled-resource").enabled(false).build()
                )
            );

            manager.register(product);

            @SuppressWarnings("unchecked")
            ArgumentCaptor<Collection<LicenseManager.Plugin>> plugins = ArgumentCaptor.forClass(Collection.class);
            verify(licenseManager).validatePluginFeatures(eq("org-1"), plugins.capture());
            assertThat(plugins.getValue()).containsExactlyInAnyOrder(
                new LicenseManager.Plugin("policy", "jwt"),
                new LicenseManager.Plugin("policy", "plan-policy"),
                new LicenseManager.Plugin("policy", "product-policy"),
                new LicenseManager.Plugin("resource", "cache-redis")
            );
        }

        @Test
        void should_check_a_security_type_under_the_id_of_the_policy_the_runtime_loads() throws Exception {
            ReactableApiProduct product = createApiProduct("product-1", "env-1", newDate);
            product.setPlans(
                List.of(
                    Plan.builder()
                        .id("plan-1")
                        .status(PlanStatus.PUBLISHED)
                        .security(PlanSecurity.builder().type("API_KEY").build())
                        .build()
                )
            );

            manager.register(product);

            @SuppressWarnings("unchecked")
            ArgumentCaptor<Collection<LicenseManager.Plugin>> plugins = ArgumentCaptor.forClass(Collection.class);
            verify(licenseManager).validatePluginFeatures(eq("org-1"), plugins.capture());
            assertThat(plugins.getValue()).containsExactly(new LicenseManager.Plugin("policy", "api-key"));
        }

        @Test
        void should_check_again_on_an_update_that_keeps_the_runtime() throws Exception {
            ReactableApiProduct deployed = createApiProduct("product-1", "env-1", oldDate);
            ReactableApiProduct renamed = createApiProduct("product-1", "env-1", newDate);
            renamed.setName("Renamed");
            manager.register(deployed);
            doThrow(new ForbiddenFeatureException(List.of(new LicenseManager.ForbiddenFeature("apim-en-policy", "policy"))))
                .when(licenseManager)
                .validatePluginFeatures(eq("org-1"), anyCollection());

            manager.register(renamed);

            assertThat(manager.get("product-1")).isSameAs(deployed);
        }

        @Test
        void should_undeploy_a_product_retagged_away_even_when_it_now_uses_an_unlicensed_policy() throws Exception {
            when(gatewayConfiguration.hasMatchingTags(Set.of("internal"))).thenReturn(true);
            when(gatewayConfiguration.hasMatchingTags(Set.of("external"))).thenReturn(false);
            ReactableApiProduct deployed = createApiProduct("product-1", "env-1", oldDate);
            deployed.setTags(Set.of("internal"));
            manager.register(deployed);
            ReactableApiProduct retagged = createApiProduct("product-1", "env-1", newDate);
            retagged.setTags(Set.of("external"));
            retagged.setFlows(List.of(flowWith("ee-policy")));
            forbid("ee-policy");

            manager.register(retagged);

            assertThat(manager.get("product-1")).isNull();
            verify(apiProductRuntimeRegistry).remove("product-1", "env-1");
        }

        private void forbid(String policyId) throws Exception {
            lenient()
                .doThrow(new ForbiddenFeatureException(List.of(new LicenseManager.ForbiddenFeature("apim-en-policy", policyId))))
                .when(licenseManager)
                .validatePluginFeatures(
                    eq("org-1"),
                    argThat(plugins -> plugins != null && plugins.contains(new LicenseManager.Plugin("policy", policyId)))
                );
        }
    }

    @Nested
    class SecretsTest {

        private final Date oldDate = new Date(System.currentTimeMillis() - 10000);
        private final Date newDate = new Date();

        @Test
        void should_redeploy_the_runtime_of_a_product_whose_secret_value_changed() {
            manager.register(createApiProduct("product-1", "env-1", newDate));

            secretValueChanged("api-product", "product-1", "env-1");

            verify(apiProductRuntimeRegistry).redeploy("product-1", "env-1");
        }

        @Test
        void should_ignore_a_secret_value_change_of_another_kind_or_an_unknown_product() {
            manager.register(createApiProduct("product-1", "env-1", newDate));

            secretValueChanged("api-v4", "product-1", "env-1");
            secretValueChanged("api-product", "unknown", "env-1");

            verify(apiProductRuntimeRegistry, never()).redeploy(any(), any());
        }

        @Test
        void should_keep_serving_when_the_runtime_cannot_be_rebuilt_after_a_secret_value_change() {
            manager.register(createApiProduct("product-1", "env-1", newDate));
            doThrow(new IllegalStateException("vault down")).when(apiProductRuntimeRegistry).redeploy("product-1", "env-1");

            secretValueChanged("api-product", "product-1", "env-1");

            assertThat(manager.get("product-1")).isNotNull();
        }

        @Test
        void should_hold_the_secrets_of_a_deployed_version_until_a_later_version_replaces_its_runtime() {
            ReactableApiProduct v1 = createApiProduct("product-1", "env-1", oldDate);
            ReactableApiProduct v2 = createApiProduct("product-1", "env-1", newDate);
            v2.setPlans(List.of(Plan.builder().id("plan-1").status(PlanStatus.PUBLISHED).flows(List.of(flowWith("plan-policy"))).build()));

            manager.register(v1);
            verify(secretDiscovery).bind(v1);

            manager.register(v2);
            InOrder inOrder = inOrder(secretDiscovery);
            inOrder.verify(secretDiscovery).bind(v2);
            inOrder.verify(secretDiscovery).release(v1);
        }

        @Test
        void should_keep_the_secrets_of_the_runtime_version_on_an_update_that_keeps_the_runtime() {
            ReactableApiProduct v1 = createApiProduct("product-1", "env-1", oldDate);
            ReactableApiProduct renamed = createApiProduct("product-1", "env-1", newDate);
            renamed.setName("Renamed");
            manager.register(v1);

            manager.register(renamed);

            verify(secretDiscovery, never()).bind(renamed);
            verify(secretDiscovery, never()).release(v1);
        }

        @Test
        void should_keep_the_secrets_of_the_deployed_version_when_an_update_fails() {
            ReactableApiProduct v1 = createApiProduct("product-1", "env-1", oldDate);
            ReactableApiProduct failed = createApiProduct("product-1", "env-1", newDate);
            failed.setApiIds(Set.of("api-3"));
            manager.register(v1);

            manager
                .register(failed, change -> Completable.error(new IllegalStateException("repository down")))
                .test()
                .assertError(IllegalStateException.class);

            verify(secretDiscovery, never()).bind(failed);
            verify(secretDiscovery, never()).release(v1);
        }

        @Test
        void should_put_back_the_version_the_runtime_was_built_from_when_an_update_fails() {
            ReactableApiProduct v1 = createApiProduct("product-1", "env-1", new Date(System.currentTimeMillis() - 20000));
            ReactableApiProduct renamed = createApiProduct("product-1", "env-1", oldDate);
            renamed.setName("Renamed");
            ReactableApiProduct failed = createApiProduct("product-1", "env-1", newDate);
            failed.setApiIds(Set.of("api-3"));
            manager.register(v1);
            manager.register(renamed);

            manager
                .register(failed, change -> Completable.error(new IllegalStateException("repository down")))
                .test()
                .assertError(IllegalStateException.class);

            InOrder inOrder = inOrder(apiProductRuntimeRegistry);
            inOrder.verify(apiProductRuntimeRegistry).deploy(failed);
            inOrder.verify(apiProductRuntimeRegistry).deploy(v1);
            assertThat(manager.get("product-1")).isSameAs(renamed);
        }

        @Test
        void should_release_the_secrets_of_an_undeployed_product() {
            ReactableApiProduct v1 = createApiProduct("product-1", "env-1", newDate);
            manager.register(v1);

            manager.unregister("product-1");

            verify(secretDiscovery).release(v1);
        }

        @Test
        void should_never_hold_the_secrets_of_a_first_deployment_that_fails() {
            ReactableApiProduct product = createApiProduct("product-1", "env-1", newDate);

            manager
                .register(product, change -> Completable.error(new IllegalStateException("repository down")))
                .test()
                .assertError(IllegalStateException.class);

            verify(secretDiscovery, never()).bind(product);
        }

        @Test
        void should_build_the_runtime_from_a_copy_equal_to_the_received_version() {
            HttpSelector selector = new HttpSelector();
            selector.setPath("/orders/:id");
            FlowExecution flowExecution = new FlowExecution();
            flowExecution.setMode(FlowMode.BEST_MATCH);
            ReactableApiProduct received = createApiProduct("product-1", "env-1", newDate);
            received.setTags(Set.of("internal"));
            received.setFlowExecution(flowExecution);
            received.setPlans(
                List.of(
                    Plan.builder()
                        .id("plan-1")
                        .name("Plan")
                        .status(PlanStatus.PUBLISHED)
                        .security(PlanSecurity.builder().type("api-key").configuration("{\"propagateApiKey\":true}").build())
                        .flows(
                            List.of(
                                Flow.builder()
                                    .name("plan flow")
                                    .selectors(List.of(selector))
                                    .request(
                                        List.of(
                                            Step.builder()
                                                .name("step")
                                                .policy("plan-policy")
                                                .configuration("{\"a\":1}")
                                                .condition("{#true}")
                                                .build()
                                        )
                                    )
                                    .build()
                            )
                        )
                        .build()
                )
            );
            received.setFlows(List.of(flowWith("product-policy")));
            received.setResources(List.of(Resource.builder().name("cache").type("cache").configuration("{\"ttl\":10}").build()));

            manager.register(received);

            ArgumentCaptor<ReactableApiProduct> runtimeVersion = ArgumentCaptor.forClass(ReactableApiProduct.class);
            verify(apiProductRuntimeRegistry).deploy(runtimeVersion.capture());
            assertThat(runtimeVersion.getValue()).isNotSameAs(received).isEqualTo(received);
            assertThat(runtimeVersion.getValue().getId()).isEqualTo("product-1");
            assertThat(runtimeVersion.getValue().getPlans().getFirst()).isNotSameAs(received.getPlans().getFirst());
            assertThat(runtimeVersion.getValue().getResources().getFirst()).isNotSameAs(received.getResources().getFirst());
            assertThat(runtimeVersion.getValue().getFlows().getFirst()).isNotSameAs(received.getFlows().getFirst());
        }

        @Test
        void should_build_the_runtime_from_the_plans_served_here_only_so_no_other_plan_has_its_secrets_discovered() {
            when(gatewayConfiguration.hasMatchingTags(Set.of("other-shard"))).thenReturn(false);
            ReactableApiProduct received = createApiProduct("product-1", "env-1", newDate);
            received.setPlans(
                List.of(
                    Plan.builder().id("published").status(PlanStatus.PUBLISHED).build(),
                    Plan.builder().id("deprecated").status(PlanStatus.DEPRECATED).build(),
                    Plan.builder().id("staging").status(PlanStatus.STAGING).build(),
                    Plan.builder().id("closed").status(PlanStatus.CLOSED).build(),
                    Plan.builder().id("other-shard").status(PlanStatus.PUBLISHED).tags(Set.of("other-shard")).build()
                )
            );

            manager.register(received);

            ArgumentCaptor<ReactableApiProduct> runtimeVersion = ArgumentCaptor.forClass(ReactableApiProduct.class);
            verify(apiProductRuntimeRegistry).deploy(runtimeVersion.capture());
            assertThat(runtimeVersion.getValue().getPlans()).extracting(Plan::getId).containsExactly("published", "deprecated");
            assertThat(manager.get("product-1").getPlans()).hasSize(5);
            verify(secretDiscovery).bind(same(runtimeVersion.getValue()));
        }

        @Test
        void should_build_the_runtime_from_its_own_copy_and_keep_the_received_version_as_deployed() {
            ReactableApiProduct received = withSecretInPlanSecurity(createApiProduct("product-1", "env-1", newDate));
            rewriteSecretsOfTheRuntimeVersion();

            manager.register(received);

            ArgumentCaptor<ReactableApiProduct> runtimeVersion = ArgumentCaptor.forClass(ReactableApiProduct.class);
            verify(apiProductRuntimeRegistry).deploy(runtimeVersion.capture());
            assertThat(runtimeVersion.getValue()).isNotSameAs(received);
            assertThat(securityConfigurationOf(runtimeVersion.getValue())).isEqualTo(REWRITTEN);
            assertThat(securityConfigurationOf(manager.get("product-1"))).isEqualTo(SECRET_REF);
            verify(secretDiscovery).bind(runtimeVersion.getValue());
        }

        @Test
        void should_neither_reload_subscriptions_nor_rebuild_the_runtime_when_only_the_name_of_a_product_with_secrets_changes() {
            ReactableApiProduct deployed = withSecretInPlanSecurity(createApiProduct("product-1", "env-1", oldDate));
            ReactableApiProduct renamed = withSecretInPlanSecurity(createApiProduct("product-1", "env-1", newDate));
            renamed.setName("Renamed");
            rewriteSecretsOfTheRuntimeVersion();
            manager.register(deployed);
            clearInvocations(apiProductRuntimeRegistry);
            List<ApiProductChange> changes = new ArrayList<>();

            manager
                .register(renamed, change -> {
                    changes.add(change);
                    return Completable.complete();
                })
                .test()
                .assertComplete();

            assertThat(changes.getFirst().planIdsToLoadSubscriptionsFor()).isEmpty();
            assertThat(changes.getFirst().affectsMemberApis()).isFalse();
            verify(apiProductRuntimeRegistry, never()).deploy(any());
        }

        private static final String SECRET_REF = "{\"resolverParameter\":\"{#secrets.get('/vault/secret/product:key')}\"}";
        private static final String REWRITTEN =
            "{\"resolverParameter\":\"{#secrets.fromGrant('grant-1', #secret_field_access_control_var)}\"}";

        private ReactableApiProduct withSecretInPlanSecurity(ReactableApiProduct product) {
            product.setPlans(
                List.of(
                    Plan.builder()
                        .id("plan-1")
                        .status(PlanStatus.PUBLISHED)
                        .security(PlanSecurity.builder().type("jwt").configuration(SECRET_REF).build())
                        .build()
                )
            );
            return product;
        }

        /** Does what secret discovery does to the version a runtime is built from. */
        private void rewriteSecretsOfTheRuntimeVersion() {
            doAnswer(invocation -> {
                ReactableApiProduct runtimeVersion = invocation.getArgument(0);
                runtimeVersion.getPlans().forEach(plan -> plan.getSecurity().setConfiguration(REWRITTEN));
                return null;
            })
                .when(apiProductRuntimeRegistry)
                .deploy(any());
        }

        private static String securityConfigurationOf(ReactableApiProduct product) {
            return product.getPlans().getFirst().getSecurity().getConfiguration();
        }

        @SuppressWarnings("unchecked")
        private void secretValueChanged(String kind, String id, String envId) {
            ArgumentCaptor<EventListener<SecretDiscoveryEventType, SecretDiscoveryEvent>> listener = ArgumentCaptor.forClass(
                EventListener.class
            );
            verify(eventManager).subscribeForEvents(listener.capture(), eq(SecretDiscoveryEventType.VALUE_CHANGED));
            listener
                .getValue()
                .onEvent(
                    new SimpleEvent<>(
                        SecretDiscoveryEventType.VALUE_CHANGED,
                        new SecretDiscoveryEvent(envId, new Definition(kind, id), new DefinitionMetadata("1"))
                    )
                );
        }
    }

    private static Flow flowWith(String policyId) {
        return Flow.builder().name("flow-" + policyId).request(List.of(Step.builder().policy(policyId).build())).build();
    }

    private ReactableApiProduct createApiProduct(String id, String environmentId, Date deployedAt) {
        return ReactableApiProduct.builder()
            .id(id)
            .name("Product " + id)
            .version("1.0")
            .description("Test product")
            .apiIds(Set.of("api-1", "api-2"))
            .environmentId(environmentId)
            .environmentHrid("env-hrid")
            .organizationId("org-1")
            .organizationHrid("org-hrid")
            .deployedAt(deployedAt)
            .build();
    }
}
