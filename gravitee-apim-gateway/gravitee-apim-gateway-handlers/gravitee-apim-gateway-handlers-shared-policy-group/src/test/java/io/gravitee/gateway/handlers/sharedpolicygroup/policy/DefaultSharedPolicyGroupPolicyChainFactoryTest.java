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
package io.gravitee.gateway.handlers.sharedpolicygroup.policy;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import io.gravitee.definition.model.flow.Flow;
import io.gravitee.definition.model.v4.flow.step.Step;
import io.gravitee.gateway.core.component.ComponentProvider;
import io.gravitee.gateway.policy.PolicyInitializationException;
import io.gravitee.gateway.policy.PolicyMetadata;
import io.gravitee.gateway.reactive.api.ExecutionPhase;
import io.gravitee.gateway.reactive.api.policy.Policy;
import io.gravitee.gateway.reactive.api.policy.http.HttpPolicy;
import io.gravitee.gateway.reactive.core.context.DefaultExecutionContext;
import io.gravitee.gateway.reactive.core.context.MutableRequest;
import io.gravitee.gateway.reactive.core.context.MutableResponse;
import io.gravitee.gateway.reactive.core.context.interruption.InterruptionFailureException;
import io.gravitee.gateway.reactive.policy.HttpPolicyChain;
import io.gravitee.gateway.reactive.policy.PolicyManager;
import io.gravitee.gateway.reactive.policy.tracing.TracingPolicyHook;
import io.gravitee.node.api.Node;
import io.gravitee.node.api.configuration.Configuration;
import io.gravitee.reporter.api.v4.metric.Metrics;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.LoggerFactory;

/**
 * @author Yann TAVERNIER (yann.tavernier at graviteesource.com)
 * @author GraviteeSource Team
 */
@ExtendWith(MockitoExtension.class)
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class DefaultSharedPolicyGroupPolicyChainFactoryTest {

    public static final Step STEP_FOR_ALREADY_REGISTERED_CHAIN = Step.builder()
        .name("in-a-registered-chain")
        .policy("policy")
        .enabled(true)
        .build();
    public static final String SHARED_GROUP_POLICY_ID = "shared-group-policy-id";
    public static final String ENV_ID = "envId";

    @Mock
    private PolicyManager policyManager;

    @Mock
    private Configuration configuration;

    private DefaultSharedPolicyGroupPolicyChainFactory cut;

    @BeforeEach
    void setUp() {
        cut = new DefaultSharedPolicyGroupPolicyChainFactory("id", policyManager, false);
    }

    @Test
    void should_add_tracing_hook() {
        cut = new DefaultSharedPolicyGroupPolicyChainFactory("id", policyManager, true);
        assertThat(cut.policyHooks).hasSize(1).first().isInstanceOf(TracingPolicyHook.class);
    }

    @Test
    void should_not_create_policy_chain_from_a_flow() {
        assertThatThrownBy(() -> cut.create("id", Flow.builder().build(), ExecutionPhase.REQUEST))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessage("Cannot build a policy chain from a Flow for Shared Policy Group");
    }

    @Test
    void should_not_create_policy_chain_if_already_registered_and_return_it() {
        final List<Step> steps = List.of(STEP_FOR_ALREADY_REGISTERED_CHAIN);
        final HttpPolicyChain expectedPolicyChain = new HttpPolicyChain("result", List.of(), ExecutionPhase.REQUEST);
        cut.policyChains.put(
            cut.getSharedPolicyGroupKey(SHARED_GROUP_POLICY_ID, ENV_ID, steps, ExecutionPhase.REQUEST),
            expectedPolicyChain
        );
        final HttpPolicyChain result = cut.create(SHARED_GROUP_POLICY_ID, ENV_ID, steps, ExecutionPhase.REQUEST);

        assertThat(result).isEqualTo(expectedPolicyChain);

        verify(policyManager, never()).create(any(), any());
    }

    @ParameterizedTest
    @MethodSource("provideTestData")
    void should_create_policy_chain(List<Step> steps, ExecutionPhase phase) {
        Logger logger = (Logger) LoggerFactory.getLogger(DefaultSharedPolicyGroupPolicyChainFactory.class);

        // create and start a ListAppender
        ListAppender<ILoggingEvent> listAppender = new ListAppender<>();
        listAppender.start();
        logger.addAppender(listAppender);

        lenient()
            .when(policyManager.create(any(), any()))
            .thenAnswer(answer -> fakePolicy(answer.<PolicyMetadata>getArgument(1).getName()));
        final HttpPolicyChain result = cut.create(SHARED_GROUP_POLICY_ID, ENV_ID, steps, phase);
        int nestedSharedPolicyGroupLog = 0;
        for (Step step : steps) {
            final boolean isSharedPolicyGroup = step.getPolicy().equals(SharedPolicyGroupPolicy.POLICY_ID);
            if (isSharedPolicyGroup && step.isEnabled()) {
                nestedSharedPolicyGroupLog++;
            }
            verify(policyManager, step.isEnabled() && !isSharedPolicyGroup ? times(1) : never()).create(
                eq(phase),
                argThat(policyMetadata -> policyMetadata.getName().equals(step.getPolicy()))
            );
        }

        assertThat(listAppender.list)
            .hasSize(nestedSharedPolicyGroupLog)
            .allMatch(
                log ->
                    log.getLevel().equals(Level.WARN) &&
                    log.getMessage().equals("Nested Shared Policy Group is not supported. The Shared Policy Group {} will be ignored")
            );
    }

    @Test
    void should_set_policy_descriptions_when_steps_have_descriptions() {
        final Policy policy1 = fakePolicy("policy-1");
        final Policy policy2 = fakePolicy("policy-2");
        final List<Step> steps = List.of(
            Step.builder().policy("policy-1").description("description-1").enabled(true).build(),
            Step.builder().policy("policy-2").description("description-2").enabled(true).build()
        );
        when(policyManager.create(any(), any())).thenReturn(policy1).thenReturn(policy2);

        final HttpPolicyChain result = cut.create(SHARED_GROUP_POLICY_ID, ENV_ID, steps, ExecutionPhase.REQUEST);

        assertThat(result.getPolicyDescriptions())
            .isNotNull()
            .hasSize(2)
            .containsEntry(policy1, "description-1")
            .containsEntry(policy2, "description-2");
    }

    @Test
    void should_not_set_descriptions_when_steps_have_no_descriptions() {
        final List<Step> steps = List.of(Step.builder().policy("policy-1").enabled(true).build());
        when(policyManager.create(any(), any())).thenAnswer(answer -> fakePolicy(answer.<PolicyMetadata>getArgument(1).getName()));

        final HttpPolicyChain result = cut.create(SHARED_GROUP_POLICY_ID, ENV_ID, steps, ExecutionPhase.REQUEST);

        assertThat(result.getPolicyDescriptions()).isNull();
    }

    @Test
    void should_not_include_description_for_disabled_step() {
        final Policy policy = fakePolicy("policy-1");
        final List<Step> steps = List.of(
            Step.builder().policy("policy-disabled").description("should-not-appear").enabled(false).build(),
            Step.builder().policy("policy-1").description("description-1").enabled(true).build()
        );
        when(policyManager.create(any(), any())).thenReturn(policy);

        final HttpPolicyChain result = cut.create(SHARED_GROUP_POLICY_ID, ENV_ID, steps, ExecutionPhase.REQUEST);

        assertThat(result.getPolicyDescriptions()).isNotNull().hasSize(1).containsEntry(policy, "description-1");
    }

    @Test
    void should_not_include_description_for_nested_spg_step() {
        final Policy policy = fakePolicy("policy-1");
        final List<Step> steps = List.of(
            Step.builder().policy(SharedPolicyGroupPolicy.POLICY_ID).description("should-not-appear").enabled(true).build(),
            Step.builder().policy("policy-1").description("description-1").enabled(true).build()
        );
        when(policyManager.create(any(), any())).thenReturn(policy);

        final HttpPolicyChain result = cut.create(SHARED_GROUP_POLICY_ID, ENV_ID, steps, ExecutionPhase.REQUEST);

        assertThat(result.getPolicyDescriptions()).isNotNull().hasSize(1).containsEntry(policy, "description-1");
    }

    @Test
    void should_only_include_descriptions_for_steps_that_have_them() {
        final Policy policyWithDesc = fakePolicy("policy-with-desc");
        final Policy policyWithoutDesc = fakePolicy("policy-without-desc");
        final List<Step> steps = List.of(
            Step.builder().policy("policy-with-desc").description("description-1").enabled(true).build(),
            Step.builder().policy("policy-without-desc").enabled(true).build()
        );
        when(policyManager.create(any(), any())).thenReturn(policyWithDesc).thenReturn(policyWithoutDesc);

        final HttpPolicyChain result = cut.create(SHARED_GROUP_POLICY_ID, ENV_ID, steps, ExecutionPhase.REQUEST);

        assertThat(result.getPolicyDescriptions()).isNotNull().hasSize(1).containsEntry(policyWithDesc, "description-1");
    }

    @Test
    void should_set_the_names_of_the_steps_that_have_one() {
        // Given
        final Policy namedPolicy = fakePolicy("policy-1");
        final Policy unnamedPolicy = fakePolicy("policy-2");
        final List<Step> steps = List.of(
            Step.builder().policy("policy-1").name("Add headers").enabled(true).build(),
            Step.builder().policy("policy-2").enabled(true).build()
        );
        when(policyManager.create(any(), any())).thenReturn(namedPolicy).thenReturn(unnamedPolicy);

        // When
        final HttpPolicyChain result = cut.create(SHARED_GROUP_POLICY_ID, ENV_ID, steps, ExecutionPhase.REQUEST);

        // Then
        assertThat(result.getPolicyNames()).isNotNull().hasSize(1).containsEntry(namedPolicy, "Add headers");
    }

    @Test
    void should_not_set_names_when_steps_have_no_name() {
        // Given
        final List<Step> steps = List.of(Step.builder().policy("policy-1").enabled(true).build());
        when(policyManager.create(any(), any())).thenAnswer(answer -> fakePolicy(answer.<PolicyMetadata>getArgument(1).getName()));

        // When
        final HttpPolicyChain result = cut.create(SHARED_GROUP_POLICY_ID, ENV_ID, steps, ExecutionPhase.REQUEST);

        // Then
        assertThat(result.getPolicyNames()).isNull();
    }

    public static Stream<Arguments> provideTestData() {
        return Stream.of(
            Arguments.of(List.of(Step.builder().policy("policy").enabled(true).build()), ExecutionPhase.REQUEST),
            Arguments.of(List.of(Step.builder().policy("policy").enabled(false).build()), ExecutionPhase.REQUEST),
            Arguments.of(
                List.of(
                    Step.builder().policy("policy-1").enabled(false).build(),
                    Step.builder().policy(SharedPolicyGroupPolicy.POLICY_ID).enabled(false).build(),
                    Step.builder().policy(SharedPolicyGroupPolicy.POLICY_ID).enabled(true).build()
                ),
                ExecutionPhase.REQUEST
            )
        );
    }

    Policy fakePolicy(String id) {
        return new Policy() {
            @Override
            public String id() {
                return id;
            }
        };
    }

    @Test
    void should_reject_requests_reaching_a_step_whose_policy_cannot_be_initialized() {
        final HttpPolicy nextPolicy = mock(HttpPolicy.class);
        final List<Step> steps = List.of(
            Step.builder().name("broken-step").policy("broken").enabled(true).build(),
            Step.builder().name("next-step").policy("next").enabled(true).build()
        );
        when(
            policyManager.create(eq(ExecutionPhase.REQUEST), argThat(metadata -> metadata != null && "broken".equals(metadata.getName())))
        ).thenThrow(new PolicyInitializationException("broken", new IllegalStateException("Mock context failure")));
        when(
            policyManager.create(eq(ExecutionPhase.REQUEST), argThat(metadata -> metadata != null && "next".equals(metadata.getName())))
        ).thenReturn(nextPolicy);

        final HttpPolicyChain policyChain = cut.create(SHARED_GROUP_POLICY_ID, ENV_ID, steps, ExecutionPhase.REQUEST);

        final ComponentProvider componentProvider = mock(ComponentProvider.class);
        lenient().when(componentProvider.getComponent(Node.class)).thenReturn(mock(Node.class));
        final DefaultExecutionContext ctx = new DefaultExecutionContext(
            mock(MutableRequest.class),
            mock(MutableResponse.class)
        ).componentProvider(componentProvider);
        ctx.metrics(mock(Metrics.class));
        policyChain
            .execute(ctx)
            .test()
            .assertError(
                error ->
                    error instanceof InterruptionFailureException interruption &&
                    "POLICY_INITIALIZATION_FAILED".equals(interruption.getExecutionFailure().key())
            );
        verify(nextPolicy, never()).onRequest(any());
    }
}
