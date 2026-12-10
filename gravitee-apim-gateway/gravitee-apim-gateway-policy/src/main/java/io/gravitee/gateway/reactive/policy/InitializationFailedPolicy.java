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

import io.gravitee.gateway.policy.PolicyInitializationException;
import io.gravitee.gateway.reactive.api.ExecutionFailure;
import io.gravitee.gateway.reactive.api.ExecutionPhase;
import io.gravitee.gateway.reactive.api.context.http.HttpMessageExecutionContext;
import io.gravitee.gateway.reactive.api.context.http.HttpPlainExecutionContext;
import io.gravitee.gateway.reactive.api.policy.http.HttpPolicy;
import io.reactivex.rxjava3.core.Completable;
import java.util.function.Supplier;
import lombok.CustomLog;

/**
 * Stands in a policy chain for a step whose policy cannot be initialized: every request or message reaching the step is rejected,
 * so a broken policy never lets traffic bypass it.
 *
 * @author GraviteeSource Team
 */
@CustomLog
public class InitializationFailedPolicy implements HttpPolicy {

    public static final String FAILURE_KEY = "POLICY_INITIALIZATION_FAILED";
    public static final String FAILURE_MESSAGE = "Internal Server Error";

    private final String id;
    private final PolicyInitializationException cause;

    public InitializationFailedPolicy(String id, PolicyInitializationException cause) {
        this.id = id;
        this.cause = cause;
    }

    /**
     * Creates the policy of a step, or the policy standing for it when it cannot be initialized.
     */
    public static HttpPolicy createOrReject(
        Supplier<HttpPolicy> creation,
        String chainId,
        String stepName,
        String policyId,
        ExecutionPhase phase
    ) {
        try {
            return creation.get();
        } catch (PolicyInitializationException e) {
            return forStep(chainId, stepName, policyId, phase, e);
        }
    }

    /**
     * Logs the failure once for the chain being built and returns the policy that stands for the step.
     */
    public static InitializationFailedPolicy forStep(
        String chainId,
        String stepName,
        String policyId,
        ExecutionPhase phase,
        PolicyInitializationException cause
    ) {
        log.error(
            "Step [{}] of policy chain [{}] cannot be initialized: requests reaching it on phase [{}] are rejected with [{}]",
            stepName != null ? stepName : policyId,
            chainId,
            phase,
            FAILURE_KEY,
            cause
        );
        return new InitializationFailedPolicy(policyId, cause);
    }

    @Override
    public String id() {
        return id;
    }

    @Override
    public Completable onRequest(HttpPlainExecutionContext ctx) {
        return ctx.interruptWith(failure());
    }

    @Override
    public Completable onResponse(HttpPlainExecutionContext ctx) {
        return ctx.interruptWith(failure());
    }

    @Override
    public Completable onMessageRequest(HttpMessageExecutionContext ctx) {
        return ctx.request().onMessage(message -> ctx.interruptMessageWith(failure()));
    }

    @Override
    public Completable onMessageResponse(HttpMessageExecutionContext ctx) {
        return ctx.response().onMessage(message -> ctx.interruptMessageWith(failure()));
    }

    private ExecutionFailure failure() {
        // The message reaches the client: the cause stays in the logs only.
        return new ExecutionFailure(500).key(FAILURE_KEY).message(FAILURE_MESSAGE).cause(cause);
    }
}
