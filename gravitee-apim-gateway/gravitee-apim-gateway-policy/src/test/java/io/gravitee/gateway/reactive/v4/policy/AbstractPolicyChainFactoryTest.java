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
package io.gravitee.gateway.reactive.v4.policy;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.gravitee.definition.model.v4.flow.Flow;
import io.gravitee.definition.model.v4.flow.step.Step;
import io.gravitee.gateway.policy.PolicyInitializationException;
import io.gravitee.gateway.policy.PolicyMetadata;
import io.gravitee.gateway.reactive.api.ExecutionPhase;
import io.gravitee.gateway.reactive.api.policy.http.HttpPolicy;
import io.gravitee.gateway.reactive.policy.HttpPolicyChain;
import io.gravitee.gateway.reactive.policy.PolicyManager;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class AbstractPolicyChainFactoryTest {

    @Mock
    private PolicyManager policyManager;

    @Test
    void should_build_the_chain_of_a_factory_that_ignores_the_step_names() {
        // Given
        final HttpPolicy policy = mock(HttpPolicy.class);
        final Flow flow = new Flow();
        flow.setRequest(
            List.of(Step.builder().policy("policy-step").name("Add headers").description("Adds headers").enabled(true).build())
        );
        when(policyManager.create(eq(ExecutionPhase.REQUEST), any(PolicyMetadata.class))).thenReturn(policy);
        final NameUnawarePolicyChainFactory cut = new NameUnawarePolicyChainFactory(policyManager);

        // When
        final HttpPolicyChain policyChain = cut.create("flowchain-test", flow, ExecutionPhase.REQUEST);

        // Then
        assertThat(policyChain.getPolicyDescriptions()).containsExactly(Map.entry(policy, "Adds headers"));
        assertThat(policyChain.getPolicyNames()).isNullOrEmpty();
    }

    /**
     * Implements only the abstract {@code buildPolicyChain}, as the factories of other repositories do.
     */
    private static class NameUnawarePolicyChainFactory extends AbstractPolicyChainFactory<HttpPolicy, Flow, HttpPolicyChain> {

        NameUnawarePolicyChainFactory(final PolicyManager policyManager) {
            super("unit-test", policyManager);
        }

        @Override
        protected String getIdSuffix() {
            return "-name-unaware";
        }

        @Override
        protected List<Step> getSteps(final Flow flow, final ExecutionPhase phase) {
            return flow.getRequest();
        }

        @Override
        protected HttpPolicyChain buildPolicyChain(
            final String flowChainId,
            final Flow flow,
            final ExecutionPhase phase,
            final List<HttpPolicy> policies,
            final Map<HttpPolicy, String> descriptions
        ) {
            final HttpPolicyChain policyChain = new HttpPolicyChain(flowChainId, policies, phase);
            policyChain.setPolicyDescriptions(descriptions);
            return policyChain;
        }

        @Override
        protected PolicyMetadata buildPolicyMetadata(final Step step) {
            return new PolicyMetadata(step.getPolicy(), step.getConfiguration());
        }
    }

    @Test
    void should_fail_the_chain_creation_by_default_when_a_policy_cannot_be_initialized() {
        final Flow flow = mock(Flow.class);
        final Step step = mock(Step.class);
        when(step.isEnabled()).thenReturn(true);
        when(flow.getRequest()).thenReturn(List.of(step));
        when(policyManager.create(eq(ExecutionPhase.REQUEST), any(PolicyMetadata.class))).thenThrow(
            new PolicyInitializationException("broken", new IllegalStateException("Mock context failure"))
        );
        final AbstractPolicyChainFactory<HttpPolicy, Flow, HttpPolicyChain> cut = new WithoutFailureHandling(policyManager);

        assertThatThrownBy(() -> cut.create("flowchain-test", flow, ExecutionPhase.REQUEST)).isInstanceOf(
            PolicyInitializationException.class
        );
    }

    @Test
    void should_fail_the_chain_creation_when_the_hook_returns_null() {
        final Flow flow = mock(Flow.class);
        final Step step = mock(Step.class);
        when(step.isEnabled()).thenReturn(true);
        when(flow.getRequest()).thenReturn(List.of(step));
        when(policyManager.create(eq(ExecutionPhase.REQUEST), any(PolicyMetadata.class))).thenThrow(
            new PolicyInitializationException("broken", new IllegalStateException("Mock context failure"))
        );
        final AbstractPolicyChainFactory<HttpPolicy, Flow, HttpPolicyChain> cut = new WithoutFailureHandling(policyManager) {
            @Override
            protected HttpPolicy onPolicyInitializationFailure(
                String flowChainId,
                Step step,
                ExecutionPhase phase,
                PolicyInitializationException e
            ) {
                return null;
            }
        };

        assertThatThrownBy(() -> cut.create("flowchain-test", flow, ExecutionPhase.REQUEST)).isInstanceOf(
            PolicyInitializationException.class
        );
    }

    /** Stands for a factory compiled before the hook existed (e.g. the native Kafka one). */
    private static class WithoutFailureHandling extends AbstractPolicyChainFactory<HttpPolicy, Flow, HttpPolicyChain> {

        WithoutFailureHandling(PolicyManager policyManager) {
            super("unit-test", policyManager);
        }

        @Override
        protected String getIdSuffix() {
            return "-test";
        }

        @Override
        protected List<Step> getSteps(Flow flow, ExecutionPhase phase) {
            return flow.getRequest();
        }

        @Override
        protected HttpPolicyChain buildPolicyChain(
            String flowChainId,
            Flow flow,
            ExecutionPhase phase,
            List<HttpPolicy> policies,
            Map<HttpPolicy, String> descriptions
        ) {
            return new HttpPolicyChain(flowChainId, policies, phase);
        }

        @Override
        protected PolicyMetadata buildPolicyMetadata(Step step) {
            return new PolicyMetadata(step.getPolicy(), step.getConfiguration());
        }
    }
}
