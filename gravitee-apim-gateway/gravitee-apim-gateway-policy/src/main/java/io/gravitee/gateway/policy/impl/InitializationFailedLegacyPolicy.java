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
package io.gravitee.gateway.policy.impl;

import io.gravitee.common.http.HttpStatusCode;
import io.gravitee.gateway.api.ExecutionContext;
import io.gravitee.gateway.policy.Policy;
import io.gravitee.gateway.policy.PolicyInitializationException;
import io.gravitee.gateway.reactive.policy.InitializationFailedPolicy;
import io.gravitee.policy.api.PolicyChain;
import io.gravitee.policy.api.PolicyResult;
import java.util.Set;
import lombok.CustomLog;

/**
 * Legacy (v3 engine) counterpart of {@link InitializationFailedPolicy}: fails the chain
 * for every request reaching a step whose policy cannot be initialized.
 *
 * @author GraviteeSource Team
 */
@CustomLog
public class InitializationFailedLegacyPolicy implements Policy {

    private final String id;

    public InitializationFailedLegacyPolicy(String id) {
        this.id = id;
    }

    /**
     * Returns the policy that stands for the step. Legacy chains are built for every request, so the failure is logged with its cause
     * only the first time a policy is reported in {@code reportedPolicies}.
     */
    public static InitializationFailedLegacyPolicy forStep(
        String policyId,
        PolicyInitializationException cause,
        Set<String> reportedPolicies
    ) {
        if (reportedPolicies.add(policyId)) {
            log.error(
                "Policy [{}] cannot be initialized: requests reaching its steps are rejected with [{}]",
                policyId,
                InitializationFailedPolicy.FAILURE_KEY,
                cause
            );
        } else {
            log.debug("Policy [{}] cannot be initialized: request rejected with [{}]", policyId, InitializationFailedPolicy.FAILURE_KEY);
        }
        return new InitializationFailedLegacyPolicy(policyId);
    }

    @Override
    public String id() {
        return id;
    }

    @Override
    public void execute(PolicyChain chain, ExecutionContext context) {
        chain.failWith(
            PolicyResult.failure(
                InitializationFailedPolicy.FAILURE_KEY,
                HttpStatusCode.INTERNAL_SERVER_ERROR_500,
                InitializationFailedPolicy.FAILURE_MESSAGE
            )
        );
    }
}
