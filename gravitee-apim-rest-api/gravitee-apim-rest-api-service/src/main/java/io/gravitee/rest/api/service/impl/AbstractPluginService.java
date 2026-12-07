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
import io.gravitee.node.logging.NodeLoggerFactory;
import io.gravitee.plugin.core.api.ConfigurablePlugin;
import io.gravitee.plugin.core.api.ConfigurablePluginManager;
import io.gravitee.plugin.core.api.Plugin;
import io.gravitee.plugin.core.api.PluginDocumentation;
import io.gravitee.plugin.core.api.PluginMoreInformation;
import io.gravitee.plugin.core.internal.PluginManifestProperties;
import io.gravitee.rest.api.model.platform.plugin.PlatformPluginEntity;
import io.gravitee.rest.api.service.JsonSchemaService;
import io.gravitee.rest.api.service.PluginService;
import io.gravitee.rest.api.service.exceptions.PluginNotFoundException;
import io.gravitee.rest.api.service.exceptions.TechnicalManagementException;
import java.io.IOException;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;
import org.slf4j.Logger;

/**
 * Serves installed plugins from the plugin manager and, for the plugin types that have some, the custom plugins of
 * the current organization from their stored metadata. An installed plugin always wins over a custom plugin of the
 * same id.
 *
 * @author David BRASSELY (david.brassely at graviteesource.com)
 * @author GraviteeSource Team
 */
public abstract class AbstractPluginService<T extends ConfigurablePlugin, E extends PlatformPluginEntity>
    extends TransactionalService
    implements PluginService<E> {

    protected final Logger log = NodeLoggerFactory.getLogger(this.getClass());

    protected final JsonSchemaService jsonSchemaService;

    protected ConfigurablePluginManager<T> pluginManager;

    public AbstractPluginService(JsonSchemaService jsonSchemaService, ConfigurablePluginManager<T> pluginManager) {
        this.jsonSchemaService = jsonSchemaService;
        this.pluginManager = pluginManager;
    }

    /** The custom plugin of the current organization with this id. Plugin types without custom plugins keep the default. */
    protected Optional<CustomPlugin> findCustomPlugin(String pluginId) {
        return Optional.empty();
    }

    /** The custom plugins of the current organization. Plugin types without custom plugins keep the default. */
    protected List<CustomPlugin> listCustomPlugins() {
        return List.of();
    }

    protected Set<T> list() {
        try {
            log.debug("List all plugins");
            final Collection<T> plugins = pluginManager.findAll(true);

            return new HashSet<>(plugins);
        } catch (Exception ex) {
            throw new TechnicalManagementException("An error occurs while trying to list all policies", ex);
        }
    }

    /** The custom plugins of the current organization that no installed plugin shadows. */
    protected Stream<ManifestOnlyPlugin> listCustom() {
        return listCustomPlugins()
            .stream()
            .filter(customPlugin -> !isInstalled(customPlugin.getPluginId()))
            .map(ManifestOnlyPlugin::new);
    }

    protected T get(String pluginId) {
        log.debug("Find plugin by ID: {}", pluginId);
        T plugin = pluginManager.get(pluginId, true);

        if (plugin == null) {
            throw new PluginNotFoundException(pluginId);
        }

        return plugin;
    }

    /** The installed plugin with this id, otherwise the custom plugin of the current organization. */
    protected Plugin getInstalledOrCustom(String pluginId) {
        T plugin = pluginManager.get(pluginId, true);
        if (plugin != null) {
            return plugin;
        }
        return findCustomPlugin(pluginId)
            .<Plugin>map(ManifestOnlyPlugin::new)
            .orElseThrow(() -> new PluginNotFoundException(pluginId));
    }

    private boolean isInstalled(String pluginId) {
        return pluginManager.get(pluginId, true) != null;
    }

    /** Asked only when the plugin manager has nothing, so installed plugins are served exactly as before. */
    private Optional<CustomPlugin> customFallback(String pluginId) {
        return isInstalled(pluginId) ? Optional.empty() : findCustomPlugin(pluginId);
    }

    @Override
    public String getSchema(String pluginId) {
        try {
            log.debug("Find plugin schema by ID: {}", pluginId);
            String schema = pluginManager.getSchema(pluginId, true);
            if (schema != null) {
                return schema;
            }
        } catch (IOException ioex) {
            throw new TechnicalManagementException("An error occurs while trying to get plugin schema for plugin " + pluginId, ioex);
        }
        return customFallback(pluginId).flatMap(CustomPlugin::schema).orElse(null);
    }

    /** The schema the given manifest property names, or {@code null}: no fallback on the default schema. */
    protected String getSchemaNamedByProperty(String pluginId, String propertyKey) throws IOException {
        String schema = pluginManager.getSchema(pluginId, propertyKey, false, true);
        if (schema != null) {
            return schema;
        }
        return customFallback(pluginId)
            .flatMap(customPlugin -> customPlugin.schemaNamedByProperty(propertyKey))
            .orElse(null);
    }

    /** The first schema of the given sub folder of {@code schemas/}, or {@code null}. */
    protected String getSchemaInSubFolder(String pluginId, String subFolder) throws IOException {
        String schema = pluginManager.getSchema(pluginId, subFolder, true);
        if (schema != null) {
            return schema;
        }
        return customFallback(pluginId)
            .flatMap(customPlugin -> customPlugin.schemaInSubFolder(subFolder))
            .orElse(null);
    }

    @Override
    public String getIcon(String pluginId) {
        try {
            log.debug("Find plugin icon by ID: {}", pluginId);
            String icon = pluginManager.getIcon(pluginId, true);
            if (icon != null) {
                return icon;
            }
        } catch (IOException ioex) {
            throw new TechnicalManagementException("An error occurs while trying to get plugin icon for plugin " + pluginId, ioex);
        }
        return customFallback(pluginId).map(CustomPlugin::getIcon).orElse(null);
    }

    @Override
    public String getDocumentation(String pluginId) {
        try {
            log.debug("Find plugin documentation by ID: {}", pluginId);
            String documentation = pluginManager.getDocumentation(pluginId, true);
            if (documentation != null) {
                return documentation;
            }
        } catch (IOException ioex) {
            throw new TechnicalManagementException("An error occurs while trying to get plugin documentation for plugin " + pluginId, ioex);
        }
        return customFallback(pluginId).flatMap(CustomPlugin::documentation).map(CustomPlugin.Document::content).orElse(null);
    }

    protected PluginDocumentation getPluginDocumentation(String pluginId) throws IOException {
        PluginDocumentation documentation = pluginManager.getPluginDocumentation(pluginId);
        if (documentation != null) {
            return documentation;
        }
        return customFallback(pluginId).flatMap(CustomPlugin::documentation).map(AbstractPluginService::toPluginDocumentation).orElse(null);
    }

    /** The documentation the given manifest property names, otherwise the default documentation. */
    protected PluginDocumentation getPluginDocumentationNamedByProperty(String pluginId, String propertyKey) throws IOException {
        PluginDocumentation documentation = pluginManager.getPluginDocumentation(pluginId, propertyKey, true, true);
        if (documentation != null) {
            return documentation;
        }
        return customFallback(pluginId)
            .flatMap(customPlugin -> customPlugin.documentationNamedByProperty(propertyKey))
            .map(AbstractPluginService::toPluginDocumentation)
            .orElse(null);
    }

    private static PluginDocumentation toPluginDocumentation(CustomPlugin.Document document) {
        PluginDocumentation.Language language = switch (document.extension()) {
            case "md" -> PluginDocumentation.Language.MARKDOWN;
            case "adoc" -> PluginDocumentation.Language.ASCIIDOC;
            default -> null;
        };
        return new PluginDocumentation(document.content(), language);
    }

    protected PlatformPluginEntity convert(Plugin plugin) {
        PlatformPluginEntity entity = new PlatformPluginEntity();

        entity.setId(plugin.id());
        entity.setDescription(plugin.manifest().description());
        entity.setName(plugin.manifest().name());
        entity.setCategory(plugin.manifest().category());
        entity.setVersion(plugin.manifest().version());
        entity.setFeature(plugin.manifest().feature());
        entity.setDeployed(plugin.deployed());

        return entity;
    }

    protected String validateConfiguration(String pluginId, String configuration) {
        if (pluginId != null && configuration != null) {
            String schema = getSchema(pluginId);
            return jsonSchemaService.validate(schema, configuration);
        }
        return configuration;
    }

    @Override
    public PluginMoreInformation getMoreInformation(String pluginId) {
        try {
            log.debug("Find plugin more information by ID: {}", pluginId);
            PluginMoreInformation moreInformation = pluginManager.getMoreInformation(pluginId, true);
            if (moreInformation != null) {
                return moreInformation;
            }
        } catch (IOException ioex) {
            throw new TechnicalManagementException(
                "An error occurs while trying to get plugin more information for plugin " + pluginId,
                ioex
            );
        }
        return customFallback(pluginId).map(AbstractPluginService::toMoreInformation).orElse(null);
    }

    /** No schema image: it would be a file of the archive, and only the configuration files are kept. */
    private static PluginMoreInformation toMoreInformation(CustomPlugin customPlugin) {
        PluginMoreInformation moreInformation = new PluginMoreInformation();
        customPlugin.property(PluginManifestProperties.MORE_INFO_DESCRIPTION_PROPERTY).ifPresent(moreInformation::setDescription);
        customPlugin
            .property(PluginManifestProperties.MORE_INFO_DOCUMENTATION_URL_PROPERTY)
            .ifPresent(moreInformation::setDocumentationUrl);
        return moreInformation;
    }
}
