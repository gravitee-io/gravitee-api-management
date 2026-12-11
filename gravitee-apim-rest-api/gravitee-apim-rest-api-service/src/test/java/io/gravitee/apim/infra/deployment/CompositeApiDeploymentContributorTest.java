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
package io.gravitee.apim.infra.deployment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import fakes.spring.MutableObjectProvider;
import io.gravitee.apim.core.deployment.service_provider.ApiDeploymentContributions;
import io.gravitee.apim.core.deployment.service_provider.ApiDeploymentContributor;
import io.gravitee.apim.core.exception.TechnicalDomainException;
import io.gravitee.definition.model.v4.Api;
import io.gravitee.definition.model.v4.plan.Plan;
import io.gravitee.definition.model.v4.plan.PlanStatus;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class CompositeApiDeploymentContributorTest {

    private static final String ORGANIZATION_ID = "organization-id";
    private static final String ENVIRONMENT_ID = "environment-id";
    private static final String API_ID = "api-id";

    /** The contributors asked, in order, by name: per test, so the class carries no execution-order constraint. */
    static final class Asked {

        private final List<String> names = new ArrayList<>();

        void remember(String name) {
            names.add(name);
        }

        List<String> names() {
            return names;
        }
    }

    private final Asked asked = new Asked();

    /** A contributor managing the APIs of one id only, as a module managing its own APIs does. */
    private record Managing(String name, String apiId, List<Plan> plans, Asked asked) implements ApiDeploymentContributor {
        @Override
        public Optional<List<Plan>> plans(String organizationId, String environmentId, Api definition) {
            assertThat(List.of(organizationId, environmentId))
                .as("context handed to a contributor")
                .containsExactly(ORGANIZATION_ID, ENVIRONMENT_ID);
            asked.remember(name);
            return apiId.equals(definition.getId()) ? Optional.of(plans) : Optional.empty();
        }
    }

    /** A contributor giving the same answer for every API. */
    private record Answering(Optional<List<Plan>> answer) implements ApiDeploymentContributor {
        @Override
        public Optional<List<Plan>> plans(String organizationId, String environmentId, Api definition) {
            return answer;
        }
    }

    private static Api definition(String apiId) {
        return Api.builder().id(apiId).build();
    }

    private static Plan plan(String id) {
        return Plan.builder().id(id).status(PlanStatus.PUBLISHED).build();
    }

    /** Declared in the reverse of their {@link Order}, so asking them in declaration order fails the order test. */
    @Configuration
    static class ContributorsConfig {

        @Bean
        @Order(2)
        ApiDeploymentContributor second(Asked asked) {
            return new Managing("second", API_ID, List.of(plan("second-plan")), asked);
        }

        @Bean
        @Order(1)
        ApiDeploymentContributor first(Asked asked) {
            return new Managing("first", "another-api-id", List.of(plan("first-plan")), asked);
        }
    }

    private AnnotationConfigApplicationContext contextHoldingTheContributors() {
        var context = new AnnotationConfigApplicationContext();
        context.registerBean(Asked.class, () -> asked);
        context.register(CompositeApiDeploymentContributor.class, ContributorsConfig.class);
        context.refresh();
        return context;
    }

    @Test
    void should_be_the_port_an_injection_point_receives() {
        try (var context = contextHoldingTheContributors()) {
            assertThat(context.getBean(ApiDeploymentContributions.class)).isInstanceOf(CompositeApiDeploymentContributor.class);
        }
    }

    @Test
    void should_answer_the_plans_of_the_contributor_managing_the_api_asking_contributors_in_order() {
        try (var context = contextHoldingTheContributors()) {
            var plans = context.getBean(ApiDeploymentContributions.class).plans(ORGANIZATION_ID, ENVIRONMENT_ID, definition(API_ID));

            assertThat(plans).hasValueSatisfying(list -> assertThat(list).extracting(Plan::getId).containsExactly("second-plan"));
            assertThat(asked.names()).as("contributors asked").containsExactly("first", "second");
        }
    }

    @Test
    void should_answer_empty_when_no_contributor_manages_the_api() {
        try (var context = contextHoldingTheContributors()) {
            assertThat(
                context.getBean(ApiDeploymentContributions.class).plans(ORGANIZATION_ID, ENVIRONMENT_ID, definition("unmanaged-api-id"))
            ).isEmpty();
        }
    }

    @Test
    void should_answer_empty_when_the_platform_holds_no_contributor() {
        var composite = new CompositeApiDeploymentContributor(new MutableObjectProvider<>());

        assertThat(composite.plans(ORGANIZATION_ID, ENVIRONMENT_ID, definition(API_ID))).isEmpty();
    }

    @Test
    void should_refuse_an_api_two_contributors_manage_naming_both() {
        // Given
        var contributors = new MutableObjectProvider<ApiDeploymentContributor>();
        contributors
            .add(new Managing("first", API_ID, List.of(plan("first-plan")), asked))
            .add(new Answering(Optional.of(List.of(plan("second-plan")))));
        var composite = new CompositeApiDeploymentContributor(contributors);

        // When
        var thrown = catchThrowable(() -> composite.plans(ORGANIZATION_ID, ENVIRONMENT_ID, definition(API_ID)));

        // Then
        assertThat(thrown)
            .isInstanceOf(TechnicalDomainException.class)
            .hasMessageContaining(API_ID)
            .hasMessageContaining(Managing.class.getName())
            .hasMessageContaining(Answering.class.getName());
    }

    @Test
    void should_fail_naming_a_contributor_that_fails() {
        // Given
        var failure = new IllegalStateException("module failure");
        ApiDeploymentContributor failing = new ApiDeploymentContributor() {
            @Override
            public Optional<List<Plan>> plans(String organizationId, String environmentId, Api definition) {
                throw failure;
            }
        };
        var composite = new CompositeApiDeploymentContributor(new MutableObjectProvider<ApiDeploymentContributor>().add(failing));

        // When
        var thrown = catchThrowable(() -> composite.plans(ORGANIZATION_ID, ENVIRONMENT_ID, definition(API_ID)));

        // Then
        assertThat(thrown)
            .isInstanceOf(TechnicalDomainException.class)
            .hasMessageContaining(failing.getClass().getName())
            .hasMessageContaining(API_ID)
            .hasCause(failure);
    }

    @Test
    void should_fail_naming_a_contributor_that_answers_null() {
        // Given
        var composite = new CompositeApiDeploymentContributor(
            new MutableObjectProvider<ApiDeploymentContributor>().add(new Answering(null))
        );

        // When
        var thrown = catchThrowable(() -> composite.plans(ORGANIZATION_ID, ENVIRONMENT_ID, definition(API_ID)));

        // Then
        assertThat(thrown).isInstanceOf(TechnicalDomainException.class).hasMessageContaining(Answering.class.getName());
    }

    @Test
    void should_leave_the_plans_to_the_store_for_a_contributor_that_does_not_manage_them() {
        var contributors = new MutableObjectProvider<ApiDeploymentContributor>().add(new ApiDeploymentContributor() {});

        assertThat(
            new CompositeApiDeploymentContributor(contributors).plans(ORGANIZATION_ID, ENVIRONMENT_ID, definition(API_ID))
        ).isEmpty();
    }

    @Test
    void should_answer_an_empty_list_a_contributor_gives_rather_than_the_stored_plans() {
        var contributors = new MutableObjectProvider<ApiDeploymentContributor>().add(new Managing("module", API_ID, List.of(), asked));

        assertThat(new CompositeApiDeploymentContributor(contributors).plans(ORGANIZATION_ID, ENVIRONMENT_ID, definition(API_ID))).contains(
            List.of()
        );
    }

    @Test
    void should_ask_a_contributor_the_context_gained_after_a_first_resolution() {
        try (var context = contextHoldingTheContributors()) {
            var composite = context.getBean(ApiDeploymentContributions.class);
            assertThat(composite.plans(ORGANIZATION_ID, ENVIRONMENT_ID, definition("late-api-id"))).isEmpty();
            context.getBeanFactory().registerSingleton("late", new Managing("late", "late-api-id", List.of(plan("late-plan")), asked));

            var plans = composite.plans(ORGANIZATION_ID, ENVIRONMENT_ID, definition("late-api-id"));

            assertThat(plans).hasValueSatisfying(list -> assertThat(list).extracting(Plan::getId).containsExactly("late-plan"));
        }
    }
}
