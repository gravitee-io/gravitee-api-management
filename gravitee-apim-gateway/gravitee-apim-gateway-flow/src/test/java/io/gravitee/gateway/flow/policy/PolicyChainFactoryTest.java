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
package io.gravitee.gateway.flow.policy;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.gravitee.gateway.api.ExecutionContext;
import io.gravitee.gateway.policy.Policy;
import io.gravitee.gateway.policy.PolicyInitializationException;
import io.gravitee.gateway.policy.PolicyManager;
import io.gravitee.gateway.policy.PolicyMetadata;
import io.gravitee.gateway.policy.StreamType;
import io.gravitee.gateway.policy.impl.InitializationFailedLegacyPolicy;
import io.gravitee.policy.api.PolicyChain;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * @author GraviteeSource Team
 */
@ExtendWith(MockitoExtension.class)
class PolicyChainFactoryTest {

    @Mock
    private PolicyManager policyManager;

    @Mock
    private ExecutionContext executionContext;

    @Test
    void should_reject_requests_reaching_a_step_whose_policy_cannot_be_initialized() throws Exception {
        final PolicyMetadata broken = new PolicyMetadata("broken", "{}");
        final PolicyMetadata next = new PolicyMetadata("next", "{}");
        final Policy nextPolicy = mock(Policy.class);
        when(policyManager.create(StreamType.ON_REQUEST, broken)).thenThrow(
            new PolicyInitializationException("broken", new IllegalStateException("Mock context failure"))
        );
        when(policyManager.create(StreamType.ON_REQUEST, next)).thenReturn(nextPolicy);
        final List<Policy> chainPolicies = new ArrayList<>();

        new PolicyChainFactory(policyManager).create(List.of(broken, next), StreamType.ON_REQUEST, executionContext, policies -> {
            chainPolicies.addAll(policies);
            return null;
        });

        assertThat(chainPolicies).hasSize(2);
        assertThat(chainPolicies.get(0)).isInstanceOf(InitializationFailedLegacyPolicy.class);
        assertThat(chainPolicies.get(1)).isSameAs(nextPolicy);

        final PolicyChain policyChain = mock(PolicyChain.class);
        chainPolicies.get(0).execute(policyChain, executionContext);
        verify(policyChain).failWith(argThat(result -> result.statusCode() == 500 && "POLICY_INITIALIZATION_FAILED".equals(result.key())));
    }

    @Test
    void should_still_skip_a_policy_not_applicable_to_the_stream() {
        final PolicyMetadata notApplicable = new PolicyMetadata("on-request-only", "{}");
        when(policyManager.create(StreamType.ON_RESPONSE, notApplicable)).thenReturn(null);
        final List<Policy> chainPolicies = new ArrayList<>();

        new PolicyChainFactory(policyManager).create(List.of(notApplicable), StreamType.ON_RESPONSE, executionContext, policies -> {
            chainPolicies.addAll(policies);
            return null;
        });

        assertThat(chainPolicies).isEmpty();
    }
}
