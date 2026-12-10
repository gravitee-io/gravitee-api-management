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
package io.gravitee.gateway.reactive.policy;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import io.gravitee.definition.model.ExecutionMode;
import io.gravitee.definition.model.flow.Flow;
import io.gravitee.definition.model.flow.Step;
import io.gravitee.gateway.policy.PolicyInitializationException;
import io.gravitee.gateway.policy.PolicyMetadata;
import io.gravitee.gateway.reactive.api.ExecutionPhase;
import io.gravitee.gateway.reactive.api.policy.Policy;
import io.gravitee.gateway.reactive.api.policy.http.HttpPolicy;
import io.gravitee.gateway.reactive.core.context.DefaultExecutionContext;
import io.gravitee.gateway.reactive.core.context.interruption.InterruptionFailureException;
import io.gravitee.node.container.spring.SpringEnvironmentConfiguration;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.env.StandardEnvironment;

/**
 * @author Jeoffrey HAEYAERT (jeoffrey.haeyaert at graviteesource.com)
 * @author GraviteeSource Team
 */
@ExtendWith(MockitoExtension.class)
class HttpPolicyChainFactoryTest {

    @Mock
    private PolicyManager policyManager;

    private HttpPolicyChainFactory cut;

    @BeforeEach
    public void init() {
        cut = new HttpPolicyChainFactory("unit-test", policyManager, false);
    }

    @Test
    public void shouldCreatePolicyChainForRequestPhase() {
        final Policy policy = mock(Policy.class);
        final Flow flow = mock(Flow.class);
        final Step step1 = mock(Step.class);
        final Step step2 = mock(Step.class);

        when(step1.isEnabled()).thenReturn(true);
        when(step2.isEnabled()).thenReturn(true);
        when(flow.getPre()).thenReturn(List.of(step1, step2));

        when(policyManager.create(eq(ExecutionPhase.REQUEST), any(PolicyMetadata.class))).thenReturn(policy);

        when(step1.getPolicy()).thenReturn("policy-step1");
        when(step1.getConfiguration()).thenReturn("config-step1");
        when(step1.getCondition()).thenReturn("condition-step1");

        when(step2.getPolicy()).thenReturn("policy-step2");
        when(step2.getConfiguration()).thenReturn("config-step2");
        when(step2.getCondition()).thenReturn("condition-step2");

        final HttpPolicyChain policyChain = cut.create("fowchain-test", flow, ExecutionPhase.REQUEST);
        assertNotNull(policyChain);

        verify(policyManager, times(1)).create(
            eq(ExecutionPhase.REQUEST),
            argThat(
                metadata ->
                    metadata.getName().equals("policy-step1") &&
                    metadata.getConfiguration().equals("config-step1") &&
                    metadata.getCondition().equals("condition-step1")
            )
        );

        verify(policyManager, times(1)).create(
            eq(ExecutionPhase.REQUEST),
            argThat(
                metadata ->
                    metadata.getName().equals("policy-step2") &&
                    metadata.getConfiguration().equals("config-step2") &&
                    metadata.getCondition().equals("condition-step2") &&
                    metadata.metadata().get(PolicyMetadata.MetadataKeys.EXECUTION_MODE).equals(ExecutionMode.V4_EMULATION_ENGINE)
            )
        );

        verifyNoMoreInteractions(policyManager);
    }

    @Test
    public void shouldCreatePolicyChainWithoutDisabledSteps() {
        final Policy policy = mock(Policy.class);
        final Flow flow = mock(Flow.class);
        final Step step1 = mock(Step.class);
        final Step step2 = mock(Step.class);

        when(step1.isEnabled()).thenReturn(false);
        when(step2.isEnabled()).thenReturn(true);
        when(flow.getPre()).thenReturn(List.of(step1, step2));

        when(policyManager.create(eq(ExecutionPhase.REQUEST), any(PolicyMetadata.class))).thenReturn(policy);

        when(step2.getPolicy()).thenReturn("policy-step2");
        when(step2.getConfiguration()).thenReturn("config-step2");
        when(step2.getCondition()).thenReturn("condition-step2");

        final HttpPolicyChain policyChain = cut.create("fowchain-test", flow, ExecutionPhase.REQUEST);
        assertNotNull(policyChain);

        verify(policyManager, times(1)).create(
            eq(ExecutionPhase.REQUEST),
            argThat(
                metadata ->
                    metadata.getName().equals("policy-step2") &&
                    metadata.getConfiguration().equals("config-step2") &&
                    metadata.getCondition().equals("condition-step2") &&
                    metadata.metadata().get(PolicyMetadata.MetadataKeys.EXECUTION_MODE).equals(ExecutionMode.V4_EMULATION_ENGINE)
            )
        );

        verifyNoMoreInteractions(policyManager);
    }

    @Test
    public void shouldCreatePolicyChainOnceAndPutInCache() {
        final Policy policy = mock(Policy.class);
        final Flow flow = mock(Flow.class);
        final Step step1 = mock(Step.class);
        final Step step2 = mock(Step.class);

        when(step1.isEnabled()).thenReturn(true);
        when(step2.isEnabled()).thenReturn(true);
        when(flow.getPre()).thenReturn(List.of(step1, step2));

        when(policyManager.create(eq(ExecutionPhase.REQUEST), any(PolicyMetadata.class))).thenReturn(policy);

        when(step1.getPolicy()).thenReturn("policy-step1");
        when(step1.getConfiguration()).thenReturn("config-step1");
        when(step1.getCondition()).thenReturn("condition-step1");

        when(step2.getPolicy()).thenReturn("policy-step2");
        when(step2.getConfiguration()).thenReturn("config-step2");
        when(step2.getCondition()).thenReturn("condition-step2");

        for (int i = 0; i < 10; i++) {
            cut.create("fowchain-test", flow, ExecutionPhase.REQUEST);
        }

        verify(policyManager, times(1)).create(
            eq(ExecutionPhase.REQUEST),
            argThat(
                metadata ->
                    metadata.getName().equals("policy-step1") &&
                    metadata.getConfiguration().equals("config-step1") &&
                    metadata.getCondition().equals("condition-step1") &&
                    metadata.metadata().get(PolicyMetadata.MetadataKeys.EXECUTION_MODE).equals(ExecutionMode.V4_EMULATION_ENGINE)
            )
        );

        verify(policyManager, times(1)).create(
            eq(ExecutionPhase.REQUEST),
            argThat(
                metadata ->
                    metadata.getName().equals("policy-step2") &&
                    metadata.getConfiguration().equals("config-step2") &&
                    metadata.getCondition().equals("condition-step2") &&
                    metadata.metadata().get(PolicyMetadata.MetadataKeys.EXECUTION_MODE).equals(ExecutionMode.V4_EMULATION_ENGINE)
            )
        );

        verifyNoMoreInteractions(policyManager);
    }

    @Test
    public void shouldCreatePolicyChainForResponsePhase() {
        final Policy policy = mock(Policy.class);
        final Flow flow = mock(Flow.class);
        final Step step1 = mock(Step.class);

        when(step1.isEnabled()).thenReturn(true);
        when(flow.getPost()).thenReturn(List.of(step1));

        when(policyManager.create(eq(ExecutionPhase.RESPONSE), any(PolicyMetadata.class))).thenReturn(policy);

        final HttpPolicyChain policyChain = cut.create("fowchain-test", flow, ExecutionPhase.RESPONSE);
        assertNotNull(policyChain);

        verify(policyManager, times(1)).create(eq(ExecutionPhase.RESPONSE), any(PolicyMetadata.class));
        verifyNoMoreInteractions(policyManager);
    }

    @Test
    public void shouldFilterNullPoliciesReturnedByPolicyManager() {
        final Policy policy = mock(Policy.class);
        final Flow flow = mock(Flow.class);
        final Step step1 = mock(Step.class);
        final Step step2 = mock(Step.class);

        when(step1.isEnabled()).thenReturn(true);
        when(step2.isEnabled()).thenReturn(true);
        when(flow.getPre()).thenReturn(List.of(step1, step2));

        when(policyManager.create(eq(ExecutionPhase.REQUEST), any(PolicyMetadata.class))).thenReturn(null).thenReturn(policy);

        when(step1.getPolicy()).thenReturn("policy-step1");
        when(step1.getConfiguration()).thenReturn("config-step1");
        when(step1.getCondition()).thenReturn("condition-step1");

        when(step2.getPolicy()).thenReturn("policy-step2");
        when(step2.getConfiguration()).thenReturn("config-step2");
        when(step2.getCondition()).thenReturn("condition-step2");

        final HttpPolicyChain policyChain = cut.create("fowchain-test", flow, ExecutionPhase.REQUEST);
        assertNotNull(policyChain);

        verify(policyManager, times(2)).create(eq(ExecutionPhase.REQUEST), any(PolicyMetadata.class));

        verifyNoMoreInteractions(policyManager);
    }

    @Test
    public void shouldNoCreateAnyPolicyWhenUnsupportedPhase() {
        final Flow flow = mock(Flow.class);

        final HttpPolicyChain policyChain = cut.create("fowchain-test", flow, ExecutionPhase.MESSAGE_REQUEST);
        assertNotNull(policyChain);

        verifyNoInteractions(policyManager);
    }

    @Test
    void should_set_policy_descriptions_when_steps_have_descriptions() throws Exception {
        final HttpPolicy policy1 = mock(HttpPolicy.class);
        final HttpPolicy policy2 = mock(HttpPolicy.class);
        final Flow flow = mock(Flow.class);
        final Step step1 = mock(Step.class);
        final Step step2 = mock(Step.class);

        when(step1.isEnabled()).thenReturn(true);
        when(step2.isEnabled()).thenReturn(true);
        when(step1.getDescription()).thenReturn("description-1");
        when(step2.getDescription()).thenReturn("description-2");
        when(step1.getPolicy()).thenReturn("policy-step1");
        when(step1.getConfiguration()).thenReturn("config-step1");
        when(step1.getCondition()).thenReturn("condition-step1");
        when(step2.getPolicy()).thenReturn("policy-step2");
        when(step2.getConfiguration()).thenReturn("config-step2");
        when(step2.getCondition()).thenReturn("condition-step2");
        when(flow.getPre()).thenReturn(List.of(step1, step2));
        when(policyManager.create(eq(ExecutionPhase.REQUEST), any(PolicyMetadata.class))).thenReturn(policy1).thenReturn(policy2);

        final HttpPolicyChain policyChain = cut.create("flowchain-test", flow, ExecutionPhase.REQUEST);

        assertThat(policyChain.getPolicyDescriptions()).containsEntry(policy1, "description-1").containsEntry(policy2, "description-2");
    }

    @Test
    void should_not_set_descriptions_when_steps_have_no_descriptions() {
        final HttpPolicy policy1 = mock(HttpPolicy.class);
        final Flow flow = mock(Flow.class);
        final Step step1 = mock(Step.class);

        when(step1.isEnabled()).thenReturn(true);
        when(step1.getDescription()).thenReturn(null);
        when(step1.getPolicy()).thenReturn("policy-step1");
        when(step1.getConfiguration()).thenReturn("config-step1");
        when(step1.getCondition()).thenReturn("condition-step1");
        when(flow.getPre()).thenReturn(List.of(step1));
        when(policyManager.create(eq(ExecutionPhase.REQUEST), any(PolicyMetadata.class))).thenReturn(policy1);

        final HttpPolicyChain policyChain = cut.create("flowchain-test", flow, ExecutionPhase.REQUEST);

        assertThat(policyChain.getPolicyDescriptions()).isNull();
    }

    @Test
    void should_set_the_names_of_the_steps_that_have_one() {
        // Given
        final HttpPolicy namedPolicy = mock(HttpPolicy.class);
        final HttpPolicy unnamedPolicy = mock(HttpPolicy.class);
        final Flow flow = new Flow();
        flow.setPre(List.of(step("policy-step1", "Add the organization header"), step("policy-step2", null)));
        when(policyManager.create(eq(ExecutionPhase.REQUEST), any(PolicyMetadata.class))).thenReturn(namedPolicy).thenReturn(unnamedPolicy);

        // When
        final HttpPolicyChain policyChain = cut.create("flowchain-test", flow, ExecutionPhase.REQUEST);

        // Then
        assertThat(policyChain.getPolicyNames()).hasSize(1).containsEntry(namedPolicy, "Add the organization header");
    }

    @Test
    void should_not_set_names_when_steps_have_no_name() {
        // Given
        final Flow flow = new Flow();
        flow.setPre(List.of(step("policy-step1", " ")));
        when(policyManager.create(eq(ExecutionPhase.REQUEST), any(PolicyMetadata.class))).thenReturn(mock(HttpPolicy.class));

        // When
        final HttpPolicyChain policyChain = cut.create("flowchain-test", flow, ExecutionPhase.REQUEST);

        // Then
        assertThat(policyChain.getPolicyNames()).isNull();
    }

    private static Step step(String policy, String name) {
        final Step step = new Step();
        step.setPolicy(policy);
        step.setName(name);
        step.setEnabled(true);
        return step;
    }

    @Test
    void should_reject_requests_reaching_a_step_whose_policy_cannot_be_initialized() {
        final HttpPolicy nextPolicy = mock(HttpPolicy.class);
        final Flow flow = mock(Flow.class);
        final Step brokenStep = mock(Step.class);
        final Step nextStep = mock(Step.class);
        when(brokenStep.isEnabled()).thenReturn(true);
        when(brokenStep.getPolicy()).thenReturn("broken");
        when(nextStep.isEnabled()).thenReturn(true);
        when(nextStep.getPolicy()).thenReturn("next");
        when(flow.getPre()).thenReturn(List.of(brokenStep, nextStep));
        when(
            policyManager.create(eq(ExecutionPhase.REQUEST), argThat(metadata -> metadata != null && "broken".equals(metadata.getName())))
        ).thenThrow(new PolicyInitializationException("broken", new IllegalStateException("Mock context failure")));
        when(
            policyManager.create(eq(ExecutionPhase.REQUEST), argThat(metadata -> metadata != null && "next".equals(metadata.getName())))
        ).thenReturn(nextPolicy);

        final HttpPolicyChain policyChain = cut.create("flowchain-test", flow, ExecutionPhase.REQUEST);

        final DefaultExecutionContext ctx = TestExecutionContexts.httpExecutionContext();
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
