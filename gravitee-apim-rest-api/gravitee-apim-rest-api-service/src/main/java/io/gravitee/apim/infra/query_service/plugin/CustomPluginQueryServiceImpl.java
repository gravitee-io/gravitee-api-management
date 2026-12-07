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
package io.gravitee.apim.infra.query_service.plugin;

import io.gravitee.apim.core.plugin.model.CustomPlugin;
import io.gravitee.apim.core.plugin.query_service.CustomPluginQueryService;
import io.gravitee.apim.infra.adapter.CustomPluginAdapter;
import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.repository.management.api.CustomPluginRepository;
import io.gravitee.rest.api.service.exceptions.TechnicalManagementException;
import java.util.List;
import java.util.Optional;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

@Service
public class CustomPluginQueryServiceImpl implements CustomPluginQueryService {

    private final CustomPluginRepository customPluginRepository;

    public CustomPluginQueryServiceImpl(@Lazy CustomPluginRepository customPluginRepository) {
        this.customPluginRepository = customPluginRepository;
    }

    @Override
    public List<CustomPlugin> findAll(String organizationId, CustomPlugin.Type type) {
        try {
            return customPluginRepository
                .findByOrganizationIdAndType(organizationId, toRepositoryType(type))
                .stream()
                .map(CustomPluginAdapter.INSTANCE::toEntity)
                .toList();
        } catch (TechnicalException e) {
            throw new TechnicalManagementException("An error occurs while listing the custom plugins of organization " + organizationId, e);
        }
    }

    @Override
    public Optional<CustomPlugin> findByPluginId(String organizationId, CustomPlugin.Type type, String pluginId) {
        try {
            return customPluginRepository
                .findByOrganizationIdAndTypeAndPluginId(organizationId, toRepositoryType(type), pluginId)
                .map(CustomPluginAdapter.INSTANCE::toEntity);
        } catch (TechnicalException e) {
            throw new TechnicalManagementException(
                "An error occurs while finding custom plugin " + pluginId + " of organization " + organizationId,
                e
            );
        }
    }

    private static io.gravitee.repository.management.model.CustomPlugin.Type toRepositoryType(CustomPlugin.Type type) {
        return io.gravitee.repository.management.model.CustomPlugin.Type.valueOf(type.name());
    }
}
