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

import io.gravitee.definition.model.v4.flow.AbstractFlow;
import io.gravitee.definition.model.v4.flow.step.Step;
import io.gravitee.gateway.policy.PolicyInitializationException;
import io.gravitee.gateway.policy.PolicyMetadata;
import io.gravitee.gateway.reactive.api.ExecutionPhase;
import io.gravitee.gateway.reactive.api.policy.base.BasePolicy;
import io.gravitee.gateway.reactive.policy.AbstractPolicyChain;
import io.gravitee.gateway.reactive.policy.PolicyManager;
import io.gravitee.node.api.cache.Cache;
import io.gravitee.node.api.cache.CacheConfiguration;
import io.gravitee.node.plugin.cache.common.InMemoryCache;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * {@link AbstractPolicyChainFactory} that can be instantiated per-api or per-organization, and optimized to maximize the reuse of created {@link AbstractPolicyChain} thanks to a cache.
 *
 * <b>WARNING</b>: this factory must absolutely be created per api to ensure proper cache destruction when deploying / un-deploying the api.
 *
 * @author Jeoffrey HAEYAERT (jeoffrey.haeyaert at graviteesource.com)
 * @author GraviteeSource Team
 */
public abstract class AbstractPolicyChainFactory<T extends BasePolicy, F extends AbstractFlow, PC extends AbstractPolicyChain<T>>
    implements PolicyChainFactory<PC, F> {

    public static final long CACHE_MAX_SIZE = 15;
    public static final long CACHE_TIME_TO_IDLE_IN_MS = 3_600_000;
    protected static final String ID_SEPARATOR = "-";

    protected final PolicyManager policyManager;
    protected final Cache<String, PC> policyChains;

    public AbstractPolicyChainFactory(final String id, final PolicyManager policyManager) {
        this.policyManager = policyManager;

        final CacheConfiguration cacheConfiguration = CacheConfiguration.builder()
            .maxSize(CACHE_MAX_SIZE)
            .timeToIdleInMs(CACHE_TIME_TO_IDLE_IN_MS)
            .build();

        this.policyChains = new InMemoryCache<>(id + getIdSuffix(), cacheConfiguration);
    }

    protected abstract String getIdSuffix();

    protected abstract List<Step> getSteps(F flow, ExecutionPhase phase);

    protected abstract PC buildPolicyChain(String flowChainId, F flow, ExecutionPhase phase, List<T> policies, Map<T, String> descriptions);

    /**
     * Same as {@link #buildPolicyChain(String, AbstractFlow, ExecutionPhase, List, Map)}, with the names of the steps.
     * Overriding it is optional, so that the factories which ignore the names keep compiling.
     */
    protected PC buildPolicyChain(
        String flowChainId,
        F flow,
        ExecutionPhase phase,
        List<T> policies,
        Map<T, String> names,
        Map<T, String> descriptions
    ) {
        return buildPolicyChain(flowChainId, flow, phase, policies, descriptions);
    }

    protected abstract PolicyMetadata buildPolicyMetadata(Step step);

    /**
     * Creates a policy chain from the provided flow, for the given execution phase.
     * The policies composing the policy chain depends on the specified execution phase and the API type (Native vs HTTP):
     *
     * @param flowChainId the flow chain id in which one the policy chain will be executed
     * @param flow the flow where to extract the policies to create the policy chain.
     * @param phase the execution phase used to select the relevant steps list in the flow.
     *
     * @return the created {@link AbstractPolicyChain}.
     */
    @Override
    public PC create(final String flowChainId, F flow, ExecutionPhase phase) {
        final String key = getFlowKey(flow, phase);
        PC policyChain = policyChains.get(key);
        if (policyChain != null) {
            return policyChain;
        }
        policyChain = createChain(flowChainId, flow, phase);
        policyChains.put(key, policyChain);
        return policyChain;
    }

    private PC createChain(final String flowChainId, F flow, ExecutionPhase phase) {
        final List<T> policies = new ArrayList<>();
        final Map<T, String> names = new IdentityHashMap<>();
        final Map<T, String> descriptions = new IdentityHashMap<>();
        for (Step step : getSteps(flow, phase)) {
            if (!step.isEnabled()) continue;
            T policy;
            try {
                policy = policyManager.create(phase, buildPolicyMetadata(step));
            } catch (PolicyInitializationException e) {
                policy = onPolicyInitializationFailure(flowChainId, step, phase, e);
                if (policy == null) {
                    throw e;
                }
            }
            if (policy == null) continue;
            policies.add(policy);
            String name = step.getName();
            if (name != null && !name.isBlank()) names.put(policy, name);
            String desc = step.getDescription();
            if (desc != null && !desc.isBlank()) descriptions.put(policy, desc);
        }
        return buildPolicyChain(flowChainId, flow, phase, policies, names, descriptions);
    }

    /**
     * Provides the policy standing in the chain for a step whose policy cannot be initialized.
     * Rethrows by default, failing the whole chain creation. Returning {@code null} also fails it: the step is never skipped.
     */
    protected T onPolicyInitializationFailure(String flowChainId, Step step, ExecutionPhase phase, PolicyInitializationException e) {
        throw e;
    }

    private String getFlowKey(F flow, ExecutionPhase phase) {
        return flow.hashCode() + "-" + phase.name();
    }
}
