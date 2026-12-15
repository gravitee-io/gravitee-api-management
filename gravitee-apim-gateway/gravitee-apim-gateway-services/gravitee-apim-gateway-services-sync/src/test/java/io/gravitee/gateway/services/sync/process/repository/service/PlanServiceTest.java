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
package io.gravitee.gateway.services.sync.process.repository.service;

import static org.assertj.core.api.Assertions.assertThat;

import io.gravitee.gateway.services.sync.process.repository.synchronizer.api.ApiReactorDeployable;
import io.gravitee.gateway.services.sync.process.repository.synchronizer.apiproduct.ApiProductReactorDeployable;
import io.gravitee.repository.management.model.Plan;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.platform.commons.function.Try;
import org.junit.platform.commons.util.ReflectionUtils;

/**
 * @author Guillaume LAMIRAND (guillaume.lamirand at graviteesource.com)
 * @author GraviteeSource Team
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class PlanServiceTest {

    private PlanService cut;

    @BeforeEach
    public void beforeEach() {
        cut = new PlanService();
    }

    @Nested
    class RegisterTest {

        @Test
        void should_register() {
            cut.register(ApiReactorDeployable.builder().apiId("api").build());
            ReflectionUtils.tryToReadFieldValue(PlanService.class, "plansPerApi", cut).andThen(plansPerApi -> {
                Map<String, Set<String>> map = (Map<String, Set<String>>) plansPerApi;
                assertThat(map).containsKey("api");
                assertThat(map.get("api")).isEmpty();
                return Try.success(true);
            });
        }

        @Test
        void should_not_register_null() {
            cut.register((ApiReactorDeployable) null);
            ReflectionUtils.tryToReadFieldValue(PlanService.class, "plansPerApi", cut).andThen(plansPerApi -> {
                Map<String, Set<String>> map = (Map<String, Set<String>>) plansPerApi;
                assertThat(map).isEmpty();
                return Try.success(true);
            });
        }

        @Test
        void should_return_no_previous_plans_on_first_register() {
            assertThat(cut.register(ApiReactorDeployable.builder().apiId("api").subscribablePlans(Set.of("plan-1")).build())).isEmpty();
        }

        @Test
        void should_return_the_plans_registered_before() {
            cut.register(ApiReactorDeployable.builder().apiId("api").subscribablePlans(Set.of("plan-1", "plan-2")).build());

            Set<String> previousPlans = cut.register(
                ApiReactorDeployable.builder().apiId("api").subscribablePlans(Set.of("plan-2")).build()
            );

            assertThat(previousPlans).containsExactlyInAnyOrder("plan-1", "plan-2");
            assertThat(cut.isDeployed("api", "plan-1")).isFalse();
        }

        @Test
        void should_return_no_previous_plans_when_registering_null() {
            assertThat(cut.register((ApiReactorDeployable) null)).isEmpty();
        }
    }

    @Nested
    class UnregisterTest {

        @Test
        void should_unregister() {
            ReflectionUtils.tryToReadFieldValue(PlanService.class, "plansPerApi", cut)
                .andThen(plansPerApi -> {
                    Map<String, Set<String>> map = (Map<String, Set<String>>) plansPerApi;
                    map.put("api", Set.of("plan"));
                    return Try.success(plansPerApi);
                })
                .andThen(plansPerApi -> {
                    cut.unregister(ApiReactorDeployable.builder().apiId("api").build());
                    return Try.success(plansPerApi);
                })
                .andThen(plansPerApi -> {
                    Map<String, Set<String>> map = (Map<String, Set<String>>) plansPerApi;
                    assertThat(map).doesNotContainKey("api");
                    return Try.success(true);
                });
        }

        @Test
        void should_not_register_null() {
            ReflectionUtils.tryToReadFieldValue(PlanService.class, "plansPerApi", cut)
                .andThen(plansPerApi -> {
                    Map<String, Set<String>> map = (Map<String, Set<String>>) plansPerApi;
                    map.put("api", Set.of("plan"));
                    return Try.success(plansPerApi);
                })
                .andThen(plansPerApi -> {
                    cut.unregister((ApiReactorDeployable) null);
                    return Try.success(plansPerApi);
                })
                .andThen(plansPerApi -> {
                    Map<String, Set<String>> map = (Map<String, Set<String>>) plansPerApi;
                    assertThat(map).containsKey("api");
                    return Try.success(true);
                });
        }
    }

    @Nested
    class IsDeployedTest {

        @Test
        void should_plan_being_deployed() {
            ReflectionUtils.tryToReadFieldValue(PlanService.class, "plansPerApi", cut)
                .andThen(plansPerApi -> {
                    Map<String, Set<String>> map = (Map<String, Set<String>>) plansPerApi;
                    map.put("api", Set.of("plan"));
                    return Try.success(plansPerApi);
                })
                .andThen(plansPerApi -> {
                    assertThat(cut.isDeployed("api", "plan")).isTrue();
                    return Try.success(plansPerApi);
                });
        }

        @Test
        void should_not_plan_being_deployed_when_wrong_plan() {
            ReflectionUtils.tryToReadFieldValue(PlanService.class, "plansPerApi", cut)
                .andThen(plansPerApi -> {
                    Map<String, Set<String>> map = (Map<String, Set<String>>) plansPerApi;
                    map.put("api", Set.of("plan"));
                    return Try.success(plansPerApi);
                })
                .andThen(plansPerApi -> {
                    assertThat(cut.isDeployed("api", "wrong_plan")).isFalse();
                    return Try.success(plansPerApi);
                });
        }

        @Test
        void should_not_plan_being_deployed_when_wrong_api() {
            ReflectionUtils.tryToReadFieldValue(PlanService.class, "plansPerApi", cut)
                .andThen(plansPerApi -> {
                    Map<String, Set<String>> map = (Map<String, Set<String>>) plansPerApi;
                    map.put("api", Set.of("plan"));
                    return Try.success(plansPerApi);
                })
                .andThen(plansPerApi -> {
                    assertThat(cut.isDeployed("wrong_api", "plan")).isFalse();
                    return Try.success(plansPerApi);
                });
        }
    }

    @Nested
    class ApiProductReactorDeployableTest {

        @Test
        void should_register_api_product_deployable() {
            cut.register(ApiProductReactorDeployable.builder().apiProductId("product-1").subscribablePlans(Set.of("plan-1")).build());

            assertThat(cut.isDeployed("product-1", "plan-1", Plan.PlanReferenceType.API_PRODUCT)).isTrue();
        }

        @Test
        void should_not_register_api_product_when_null() {
            cut.register((ApiProductReactorDeployable) null);

            assertThat(cut.isDeployed("product-1", "plan-1", Plan.PlanReferenceType.API_PRODUCT)).isFalse();
        }

        @Test
        void should_unregister_api_product_deployable() {
            cut.register(ApiProductReactorDeployable.builder().apiProductId("product-1").subscribablePlans(Set.of("plan-1")).build());
            cut.unregister(ApiProductReactorDeployable.builder().apiProductId("product-1").build());

            assertThat(cut.isDeployed("product-1", "plan-1", Plan.PlanReferenceType.API_PRODUCT)).isFalse();
        }

        @Test
        void should_return_false_when_plan_not_deployed_for_api_product() {
            cut.register(ApiProductReactorDeployable.builder().apiProductId("product-1").subscribablePlans(Set.of("plan-1")).build());

            assertThat(cut.isDeployed("product-1", "other-plan", Plan.PlanReferenceType.API_PRODUCT)).isFalse();
        }

        @Test
        void should_return_false_when_reference_id_null_for_is_deployed() {
            assertThat(cut.isDeployed(null, "plan-1", Plan.PlanReferenceType.API_PRODUCT)).isFalse();
        }

        @Test
        void should_return_false_when_plan_id_null_for_is_deployed() {
            assertThat(cut.isDeployed("product-1", null, Plan.PlanReferenceType.API_PRODUCT)).isFalse();
        }

        @Test
        void should_return_false_when_reference_type_null_for_is_deployed() {
            assertThat(cut.isDeployed("product-1", "plan-1", null)).isFalse();
        }

        @Test
        void should_return_no_previous_plans_on_first_api_product_register() {
            assertThat(cut.register(apiProduct("plan-1"))).isEmpty();
        }

        @Test
        void should_return_the_api_product_plans_registered_before() {
            cut.register(apiProduct("plan-1", "plan-2"));

            Set<String> previousPlans = cut.register(apiProduct("plan-2"));

            assertThat(previousPlans).containsExactlyInAnyOrder("plan-1", "plan-2");
            assertThat(cut.isDeployed("product", "plan-1", Plan.PlanReferenceType.API_PRODUCT)).isFalse();
            assertThat(cut.isDeployed("product", "plan-2", Plan.PlanReferenceType.API_PRODUCT)).isTrue();
        }

        @Test
        void should_return_no_previous_plans_when_registering_a_null_api_product() {
            assertThat(cut.register((ApiProductReactorDeployable) null)).isEmpty();
        }

        @Test
        void should_restore_the_previous_plans_of_an_api_product_whose_deployment_failed() {
            cut.register(apiProduct("plan-1", "plan-2"));
            ApiProductReactorDeployable failed = apiProduct("plan-2");
            Set<String> previousPlans = cut.register(failed);

            cut.restore(failed, previousPlans);

            assertThat(cut.isDeployed("product", "plan-1", Plan.PlanReferenceType.API_PRODUCT)).isTrue();
            assertThat(cut.isDeployed("product", "plan-2", Plan.PlanReferenceType.API_PRODUCT)).isTrue();
            assertThat(cut.register(apiProduct("plan-2"))).containsExactlyInAnyOrder("plan-1", "plan-2");
        }

        @Test
        void should_unregister_an_api_product_whose_first_deployment_failed() {
            ApiProductReactorDeployable failed = apiProduct("plan-1");
            Set<String> previousPlans = cut.register(failed);

            cut.restore(failed, previousPlans);

            assertThat(cut.isDeployed("product", "plan-1", Plan.PlanReferenceType.API_PRODUCT)).isFalse();
            assertThat(cut.register(apiProduct("plan-1"))).isEmpty();
        }

        @Test
        void should_keep_the_api_product_plans_registered_since_by_another_deployment() {
            cut.register(apiProduct("plan-1"));
            ApiProductReactorDeployable failed = apiProduct("plan-2");
            Set<String> previousPlans = cut.register(failed);
            cut.register(apiProduct("plan-3"));

            cut.restore(failed, previousPlans);

            assertThat(cut.isDeployed("product", "plan-3", Plan.PlanReferenceType.API_PRODUCT)).isTrue();
            assertThat(cut.isDeployed("product", "plan-1", Plan.PlanReferenceType.API_PRODUCT)).isFalse();
        }

        private ApiProductReactorDeployable apiProduct(String... plans) {
            return ApiProductReactorDeployable.builder().apiProductId("product").subscribablePlans(Set.of(plans)).build();
        }
    }
}
