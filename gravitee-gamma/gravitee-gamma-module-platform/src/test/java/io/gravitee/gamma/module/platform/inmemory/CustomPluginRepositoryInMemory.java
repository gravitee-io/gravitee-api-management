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
package io.gravitee.gamma.module.platform.inmemory;

import io.gravitee.apim.core.exception.ConflictDomainException;
import io.gravitee.apim.core.plugin.model.CustomPlugin;
import io.gravitee.gamma.module.platform.core.custom_plugin.port.repository.CustomPluginRepository;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

public class CustomPluginRepositoryInMemory implements CustomPluginRepository {

    private final Map<String, CustomPlugin> storage = new LinkedHashMap<>();

    @Override
    public List<CustomPlugin> findByOrganization(String organizationId, CustomPlugin.Type type) {
        return storage
            .values()
            .stream()
            .filter(p -> p.getOrganizationId().equals(organizationId) && p.getType() == type)
            .sorted(Comparator.comparing(CustomPlugin::getPluginId))
            .toList();
    }

    @Override
    public Optional<CustomPlugin> findById(String id) {
        return Optional.ofNullable(storage.get(id));
    }

    @Override
    public Optional<CustomPlugin> findByPluginId(String organizationId, CustomPlugin.Type type, String pluginId) {
        return findByOrganization(organizationId, type)
            .stream()
            .filter(p -> p.getPluginId().equals(pluginId))
            .findFirst();
    }

    @Override
    public CustomPlugin create(CustomPlugin customPlugin) {
        if (findByPluginId(customPlugin.getOrganizationId(), customPlugin.getType(), customPlugin.getPluginId()).isPresent()) {
            throw new ConflictDomainException(
                "Custom plugin [" + customPlugin.getPluginId() + "] already exists",
                customPlugin.getPluginId()
            );
        }
        storage.put(customPlugin.getId(), customPlugin);
        return customPlugin;
    }

    @Override
    public CustomPlugin update(CustomPlugin customPlugin) {
        if (!storage.containsKey(customPlugin.getId())) {
            throw new IllegalStateException("No custom plugin found with id [" + customPlugin.getId() + "]");
        }
        storage.put(customPlugin.getId(), customPlugin);
        return customPlugin;
    }

    @Override
    public void delete(String id) {
        storage.remove(id);
    }
}
