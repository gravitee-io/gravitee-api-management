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

import io.gravitee.gateway.reactive.api.ComponentType;
import io.gravitee.gateway.reactive.api.ExecutionPhase;
import io.gravitee.gateway.reactive.api.context.base.BaseExecutionContext;
import io.gravitee.gateway.reactive.api.context.http.HttpExecutionContext;
import io.gravitee.gateway.reactive.api.hook.Hookable;
import io.gravitee.gateway.reactive.api.hook.HttpHook;
import io.gravitee.gateway.reactive.api.hook.PolicyHook;
import io.gravitee.gateway.reactive.api.hook.PolicyMessageHook;
import io.gravitee.gateway.reactive.api.policy.http.HttpPolicy;
import io.gravitee.gateway.reactive.core.context.ComponentScope;
import io.gravitee.gateway.reactive.core.context.HttpExecutionContextInternal;
import io.gravitee.gateway.reactive.core.hook.HookHelper;
import io.gravitee.gateway.reactive.policy.tracing.TracingPolicyHook;
import io.reactivex.rxjava3.core.Completable;
import jakarta.annotation.Nonnull;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import lombok.CustomLog;

/**
 * PolicyChain is responsible for executing a given list of policies respecting the original order.
 * Policy execution must occur in an ordered sequence, one by one.
 * It is the responsibility of the chain to handle any policy execution error and stop the entire execution of the policy chain.
 *
 * @author Jeoffrey HAEYAERT (jeoffrey.haeyaert at graviteesource.com)
 * @author GraviteeSource Team
 */
@CustomLog
public class HttpPolicyChain extends AbstractPolicyChain<HttpPolicy> implements Hookable<HttpHook> {

    private List<PolicyHook> policyHooks;
    private List<PolicyMessageHook> policyMessageHooks;
    private Map<HttpPolicy, String> policyNames;
    private Map<HttpPolicy, String> policyDescriptions;

    /**
     * Creates a policy chain with the given list of policies.
     *
     * @param id an arbitrary id that helps to identify the policy chain at execution time.
     * @param policies the list of the policies to be part of the execution chain.
     * @param phase the execution phase that will be used to determine the method of the policies to execute.
     */
    public HttpPolicyChain(@Nonnull String id, @Nonnull List<HttpPolicy> policies, @Nonnull ExecutionPhase phase) {
        super(id, policies, phase);
    }

    public void setPolicyNames(final Map<HttpPolicy, String> names) {
        this.policyNames = names;
    }

    public Map<HttpPolicy, String> getPolicyNames() {
        return policyNames;
    }

    public void setPolicyDescriptions(final Map<HttpPolicy, String> descriptions) {
        this.policyDescriptions = descriptions;
    }

    public Map<HttpPolicy, String> getPolicyDescriptions() {
        return policyDescriptions;
    }

    @Override
    public void addHooks(final List<HttpHook> hooks) {
        if (this.policyHooks == null) {
            this.policyHooks = new ArrayList<>();
        }
        if (this.policyMessageHooks == null) {
            this.policyMessageHooks = new ArrayList<>();
        }
        hooks.forEach(hook -> {
            if (hook instanceof PolicyHook) {
                this.policyHooks.add((PolicyHook) hook);
            } else if (hook instanceof PolicyMessageHook) {
                this.policyMessageHooks.add((PolicyMessageHook) hook);
            }
        });
    }

    /**
     * Executes all registered onResponse actions for each policy in reverse order.
     *
     * This method checks if the provided execution context is an instance of HttpExecutionContextInternal
     * and if there are any onResponse actions to execute. For each policy, it retrieves the corresponding
     * onResponse action and executes it within the appropriate component scope. If no actions are found,
     * the method completes immediately.
     *
     * @param ctx the HTTP execution context containing the onResponse actions.
     * @return a Completable that completes when all actions have been executed.
     */
    public Completable executeActionsOnResponse(HttpExecutionContext ctx) {
        if (!(ctx instanceof HttpExecutionContextInternal internalCtx) || internalCtx.getOnResponseActions() == null) {
            return Completable.complete();
        }

        return reversedPolicies().concatMapCompletable(policy -> {
            var onResponseAction = internalCtx.getOnResponseAction(policy);

            if (onResponseAction != null) {
                ComponentScope.push(ctx, ComponentType.POLICY, policy.id());
                return onResponseAction.apply(ctx).doFinally(() -> ComponentScope.remove(ctx, ComponentType.POLICY, policy.id()));
            }

            return Completable.complete();
        });
    }

    @Override
    protected Completable executePolicy(final BaseExecutionContext baseCtx, final HttpPolicy policy) {
        try {
            baseCtx.withLogger(log).debug("Executing policy {} on phase {} in policy chain {}", policy.id(), phase, id);

            HttpExecutionContext ctx = (HttpExecutionContext) baseCtx;
            ctx.putInternalAttribute(TracingPolicyHook.ATTR_CURRENT_POLICY_NAME, policyNames != null ? policyNames.get(policy) : null);
            ctx.putInternalAttribute(
                TracingPolicyHook.ATTR_CURRENT_POLICY_DESCRIPTION,
                policyDescriptions != null ? policyDescriptions.get(policy) : null
            );
            return switch (phase) {
                case REQUEST -> HookHelper.hook(() -> policy.onRequest(ctx), policy.id(), policyHooks, ctx, phase);
                case RESPONSE -> HookHelper.hook(() -> policy.onResponse(ctx), policy.id(), policyHooks, ctx, phase);
                case MESSAGE_REQUEST -> HookHelper.hook(() -> policy.onMessageRequest(ctx), policy.id(), policyMessageHooks, ctx, phase);
                case MESSAGE_RESPONSE -> HookHelper.hook(() -> policy.onMessageResponse(ctx), policy.id(), policyMessageHooks, ctx, phase);
                default -> Completable.error(new IllegalArgumentException("Execution phase unknown"));
            };
        } catch (Exception e) {
            // Capture any error that could occur during policy execution assembly (e.g. NPE, IllegalArgumentException, ...) and rethrow it properly in a reactive way.
            return Completable.error(e);
        }
    }
}
