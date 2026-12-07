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
package io.gravitee.gamma.module.platform.infra.adapter;

import io.gravitee.apim.core.exception.ConflictDomainException;
import io.gravitee.apim.core.exception.TechnicalDomainException;
import io.gravitee.apim.core.plugin.model.CustomPlugin;
import io.gravitee.apim.infra.adapter.CustomPluginAdapter;
import io.gravitee.gamma.module.platform.core.custom_plugin.port.repository.CustomPluginRepository;
import io.gravitee.repository.exceptions.DuplicateKeyException;
import io.gravitee.repository.exceptions.TechnicalException;
import java.util.List;
import java.util.Optional;

/**
 * Stores custom plugins through the APIM repository, where the Management API reads them back to serve them as
 * plugins. {@link CustomPluginAdapter} owns the stored format on both sides.
 */
public class CustomPluginRepositoryAdapter implements CustomPluginRepository {

    private final io.gravitee.repository.management.api.CustomPluginRepository repository;

    public CustomPluginRepositoryAdapter(io.gravitee.repository.management.api.CustomPluginRepository repository) {
        this.repository = repository;
    }

    @Override
    public List<CustomPlugin> findByOrganization(String organizationId, CustomPlugin.Type type) {
        try {
            return repository
                .findByOrganizationIdAndType(organizationId, toRepositoryType(type))
                .stream()
                .map(CustomPluginAdapter.INSTANCE::toEntity)
                .toList();
        } catch (TechnicalException e) {
            throw new TechnicalDomainException("Failed to list the custom plugins of organization " + organizationId, e);
        }
    }

    @Override
    public Optional<CustomPlugin> findById(String id) {
        try {
            return repository.findById(id).map(CustomPluginAdapter.INSTANCE::toEntity);
        } catch (TechnicalException e) {
            throw new TechnicalDomainException("Failed to find custom plugin " + id, e);
        }
    }

    @Override
    public Optional<CustomPlugin> findByPluginId(String organizationId, CustomPlugin.Type type, String pluginId) {
        try {
            return repository
                .findByOrganizationIdAndTypeAndPluginId(organizationId, toRepositoryType(type), pluginId)
                .map(CustomPluginAdapter.INSTANCE::toEntity);
        } catch (TechnicalException e) {
            throw new TechnicalDomainException("Failed to find custom plugin " + pluginId + " of organization " + organizationId, e);
        }
    }

    @Override
    public CustomPlugin create(CustomPlugin customPlugin) {
        try {
            return CustomPluginAdapter.INSTANCE.toEntity(repository.create(CustomPluginAdapter.INSTANCE.toRepository(customPlugin)));
        } catch (DuplicateKeyException e) {
            throw new ConflictDomainException(
                "Custom plugin [" + customPlugin.getPluginId() + "] was declared concurrently, upload it again to replace it.",
                customPlugin.getPluginId()
            );
        } catch (TechnicalException e) {
            throw new TechnicalDomainException("Failed to create custom plugin " + customPlugin.getPluginId(), e);
        }
    }

    @Override
    public CustomPlugin update(CustomPlugin customPlugin) {
        try {
            return CustomPluginAdapter.INSTANCE.toEntity(repository.update(CustomPluginAdapter.INSTANCE.toRepository(customPlugin)));
        } catch (TechnicalException e) {
            throw new TechnicalDomainException("Failed to update custom plugin " + customPlugin.getId(), e);
        }
    }

    @Override
    public void delete(String id) {
        try {
            repository.delete(id);
        } catch (TechnicalException e) {
            throw new TechnicalDomainException("Failed to delete custom plugin " + id, e);
        }
    }

    private static io.gravitee.repository.management.model.CustomPlugin.Type toRepositoryType(CustomPlugin.Type type) {
        return io.gravitee.repository.management.model.CustomPlugin.Type.valueOf(type.name());
    }
}
