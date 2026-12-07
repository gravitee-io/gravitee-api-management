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
package io.gravitee.gamma.module.platform.infra.service_provider;

import io.gravitee.apim.core.plugin.model.CustomPlugin;
import io.gravitee.gamma.module.platform.core.custom_plugin.port.service_provider.InstalledPluginsProvider;
import io.gravitee.plugin.core.api.ConfigurablePluginManager;
import io.gravitee.plugin.policy.PolicyPlugin;
import io.gravitee.plugin.resource.ResourcePlugin;

public class PluginManagerInstalledPluginsProvider implements InstalledPluginsProvider {

    private final ConfigurablePluginManager<PolicyPlugin<?>> policyPluginManager;
    private final ConfigurablePluginManager<ResourcePlugin<?>> resourcePluginManager;

    public PluginManagerInstalledPluginsProvider(
        ConfigurablePluginManager<PolicyPlugin<?>> policyPluginManager,
        ConfigurablePluginManager<ResourcePlugin<?>> resourcePluginManager
    ) {
        this.policyPluginManager = policyPluginManager;
        this.resourcePluginManager = resourcePluginManager;
    }

    @Override
    public boolean isInstalled(CustomPlugin.Type type, String pluginId) {
        return switch (type) {
            case POLICY -> policyPluginManager.get(pluginId, true) != null;
            case RESOURCE -> resourcePluginManager.get(pluginId, true) != null;
        };
    }
}
