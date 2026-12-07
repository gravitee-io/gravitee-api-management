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

import io.gravitee.common.component.AbstractLifecycleComponent;
import io.gravitee.gateway.core.classloader.DefaultClassLoader;
import io.gravitee.gateway.core.component.ComponentProvider;
import io.gravitee.gateway.policy.PolicyConfigurationFactory;
import io.gravitee.gateway.policy.PolicyInitializationException;
import io.gravitee.gateway.policy.PolicyManifest;
import io.gravitee.gateway.policy.PolicyMetadata;
import io.gravitee.gateway.policy.impl.PolicyLoader;
import io.gravitee.gateway.reactive.api.ExecutionPhase;
import io.gravitee.gateway.reactive.api.policy.base.BasePolicy;
import io.gravitee.plugin.core.api.ConfigurablePluginManager;
import io.gravitee.plugin.policy.PolicyClassLoaderFactory;
import io.gravitee.plugin.policy.PolicyPlugin;
import io.gravitee.policy.api.PolicyConfiguration;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import lombok.CustomLog;

/**
 * @author Guillaume LAMIRAND (guillaume.lamirand at graviteesource.com)
 * @author GraviteeSource Team
 */
@CustomLog
public abstract class AbstractPolicyManager extends AbstractLifecycleComponent<PolicyManager> implements PolicyManager {

    protected final Map<String, PolicyManifest> manifests;
    protected final PolicyFactoryManager policyFactoryManager;
    protected final PolicyConfigurationFactory policyConfigurationFactory;
    protected final PolicyLoader policyLoader;
    private final Map<String, Throwable> initializationFailures = new ConcurrentHashMap<>();

    protected AbstractPolicyManager(
        DefaultClassLoader classLoader,
        PolicyFactoryManager policyFactoryManager,
        PolicyConfigurationFactory policyConfigurationFactory,
        ConfigurablePluginManager<PolicyPlugin<?>> policyPluginManager,
        PolicyClassLoaderFactory policyClassLoaderFactory,
        ComponentProvider componentProvider
    ) {
        this.manifests = new ConcurrentHashMap<>();
        this.policyFactoryManager = policyFactoryManager;
        this.policyConfigurationFactory = policyConfigurationFactory;
        this.policyLoader = new PolicyLoader(classLoader, policyPluginManager, policyClassLoaderFactory, componentProvider);
    }

    @Override
    protected void doStart() throws Exception {
        // Load policies
        manifests.putAll(policyLoader.load(dependencies(), initializationFailures::put));

        // Activate policy context
        policyLoader.activatePolicyContext(manifests, initializationFailures::put);
    }

    @Override
    protected void doStop() throws Exception {
        // Deactivate policy context
        policyLoader.disablePolicyContext(manifests, policyFactoryManager::cleanup);

        // Be sure to remove all references to policies.
        manifests.clear();
        initializationFailures.clear();
    }

    @Override
    public <P extends BasePolicy> P create(final ExecutionPhase executionPhase, final PolicyMetadata policyMetadata) {
        final Throwable loadFailure = initializationFailures.get(policyMetadata.getName());
        if (loadFailure != null) {
            throw new PolicyInitializationException(policyMetadata.getName(), loadFailure);
        }

        PolicyManifest manifest = manifests.get(policyMetadata.getName());
        if (manifest != null) {
            PolicyConfiguration policyConfiguration = policyConfigurationFactory.create(
                manifest.configuration(),
                policyMetadata.getConfiguration()
            );

            return policyFactoryManager.get(manifest).create(executionPhase, manifest, policyConfiguration, policyMetadata);
        }

        log.error("Policy [{}] is not among the loaded policies, its step is skipped", policyMetadata.getName());
        return null;
    }

    protected abstract Set<io.gravitee.definition.model.Policy> dependencies();
}
