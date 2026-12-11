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

import io.gravitee.gateway.handlers.sharedpolicygroup.ReactableSharedPolicyGroup;
import io.gravitee.gateway.handlers.sharedpolicygroup.reactor.SharedPolicyGroupReactor;
import io.gravitee.gateway.handlers.sharedpolicygroup.registry.SharedPolicyGroupRegistry;
import io.gravitee.gateway.reactive.api.context.ContextAttributes;
import io.gravitee.gateway.reactive.api.context.InternalContextAttributes;
import io.gravitee.gateway.reactive.api.context.base.BaseExecutionContext;
import io.gravitee.gateway.reactive.api.context.http.HttpBaseExecutionContext;
import io.gravitee.gateway.reactive.api.context.http.HttpPlainExecutionContext;
import io.gravitee.gateway.reactive.api.policy.http.HttpPolicy;
import io.gravitee.gateway.reactive.policy.tracing.SpanIdentityPolicy;
import io.gravitee.gateway.reactive.policy.tracing.TracingPolicyHook;
import io.reactivex.rxjava3.core.Completable;
import java.util.Optional;
import java.util.function.Supplier;
import lombok.CustomLog;

/**
 * @author Yann TAVERNIER (yann.tavernier at graviteesource.com)
 * @author GraviteeSource Team
 */
@CustomLog
public class SharedPolicyGroupPolicy implements HttpPolicy, SpanIdentityPolicy {

    public static final String POLICY_ID = "shared-policy-group-policy";

    private final String id;
    public final io.gravitee.definition.model.sharedpolicygroup.SharedPolicyGroupPolicyConfiguration policyConfiguration;

    public SharedPolicyGroupPolicy() {
        this(POLICY_ID, null);
    }

    public SharedPolicyGroupPolicy(
        io.gravitee.definition.model.sharedpolicygroup.SharedPolicyGroupPolicyConfiguration policyConfiguration
    ) {
        this(POLICY_ID, policyConfiguration);
    }

    public SharedPolicyGroupPolicy(
        String id,
        io.gravitee.definition.model.sharedpolicygroup.SharedPolicyGroupPolicyConfiguration policyConfiguration
    ) {
        this.id = id;
        this.policyConfiguration = policyConfiguration;
    }

    @Override
    public String id() {
        return id;
    }

    @Override
    public Completable onRequest(HttpPlainExecutionContext ctx) {
        return executeSharedPolicyGroup(ctx);
    }

    @Override
    public Completable onResponse(HttpPlainExecutionContext ctx) {
        return executeSharedPolicyGroup(ctx);
    }

    private Completable executeSharedPolicyGroup(HttpPlainExecutionContext ctx) {
        final Optional<SharedPolicyGroupReactor> reactor = getReactor(ctx);
        exposeSpanIdentity(ctx, reactor);
        return reactor.map(r -> r.policyChain().execute(ctx)).orElseGet(warnNotFoundAndComplete(ctx));
    }

    @Override
    public void exposeSpanIdentity(BaseExecutionContext ctx) {
        exposeSpanIdentity(ctx, getReactor(ctx));
    }

    private void exposeSpanIdentity(BaseExecutionContext ctx, Optional<SharedPolicyGroupReactor> reactor) {
        if (Boolean.FALSE.equals(ctx.getInternalAttribute(InternalContextAttributes.ATTR_INTERNAL_TRACING_ENABLED))) {
            return;
        }
        ctx.putInternalAttribute(TracingPolicyHook.ATTR_SHARED_POLICY_GROUP_ID_PREFIX + id, policyConfiguration.getSharedPolicyGroupId());
        reactor
            .map(SharedPolicyGroupReactor::reactableSharedPolicyGroup)
            .map(ReactableSharedPolicyGroup::getDefinition)
            .ifPresent(definition -> {
                putIfPresent(ctx, TracingPolicyHook.ATTR_SHARED_POLICY_GROUP_NAME_PREFIX + id, definition.getName());
                putIfPresent(ctx, TracingPolicyHook.ATTR_SHARED_POLICY_GROUP_VERSION_PREFIX + id, definition.getVersion());
            });
    }

    private static void putIfPresent(BaseExecutionContext ctx, String key, String value) {
        if (value != null) {
            ctx.putInternalAttribute(key, value);
        }
    }

    /**
     * To be removed when Message Reactor implementation will use {@link this#warnNotFoundAndComplete(HttpBaseExecutionContext)}
     * @param environmentId
     * @return
     */
    @Deprecated(forRemoval = true)
    protected Supplier<Completable> warnNotFoundAndComplete(String environmentId) {
        return () -> {
            log.warn(
                "No Shared Policy Group found for id {} on environment {}",
                policyConfiguration.getSharedPolicyGroupId(),
                environmentId
            );
            return Completable.complete();
        };
    }

    protected Supplier<Completable> warnNotFoundAndComplete(HttpBaseExecutionContext ctx) {
        return () -> {
            ctx
                .withLogger(log)
                .warn(
                    "No Shared Policy Group found for id {} on environment {}",
                    policyConfiguration.getSharedPolicyGroupId(),
                    ctx.getAttribute(ContextAttributes.ATTR_ENVIRONMENT)
                );
            return Completable.complete();
        };
    }

    private Optional<SharedPolicyGroupReactor> getReactor(BaseExecutionContext ctx) {
        final SharedPolicyGroupRegistry sharedPolicyGroupRegistry = ctx.getComponent(SharedPolicyGroupRegistry.class);
        return Optional.ofNullable(
            sharedPolicyGroupRegistry.get(
                policyConfiguration.getSharedPolicyGroupId(),
                ctx.getAttribute(ContextAttributes.ATTR_ENVIRONMENT)
            )
        );
    }
}
