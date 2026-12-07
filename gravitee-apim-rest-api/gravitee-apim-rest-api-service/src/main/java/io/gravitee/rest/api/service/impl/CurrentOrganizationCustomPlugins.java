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
package io.gravitee.rest.api.service.impl;

import io.gravitee.apim.core.plugin.model.CustomPlugin;
import io.gravitee.apim.core.plugin.query_service.CustomPluginQueryService;
import io.gravitee.rest.api.service.common.GraviteeContext;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Component;

/**
 * The custom plugins of the organization the current request runs in.
 */
@Component
public class CurrentOrganizationCustomPlugins {

    private final CustomPluginQueryService customPluginQueryService;

    public CurrentOrganizationCustomPlugins(CustomPluginQueryService customPluginQueryService) {
        this.customPluginQueryService = customPluginQueryService;
    }

    public List<CustomPlugin> findAll(CustomPlugin.Type type) {
        var organizationId = GraviteeContext.getCurrentOrganization();
        return organizationId == null ? List.of() : customPluginQueryService.findAll(organizationId, type);
    }

    public Optional<CustomPlugin> find(CustomPlugin.Type type, String pluginId) {
        var organizationId = GraviteeContext.getCurrentOrganization();
        return organizationId == null || pluginId == null
            ? Optional.empty()
            : customPluginQueryService.findByPluginId(organizationId, type, pluginId);
    }
}
