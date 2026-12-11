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
import io.gravitee.plugin.core.api.Plugin;
import io.gravitee.plugin.core.api.PluginManifest;
import java.net.URL;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Map;

/**
 * A custom plugin seen through the plugin API, so that the manifest-driven logic written for installed plugins (flow
 * phases, license feature, …) applies to it unchanged. It has no class, no installation path and no dependencies:
 * the Management API never loads its code.
 */
public record ManifestOnlyPlugin(CustomPlugin customPlugin) implements Plugin {
    @Override
    public String id() {
        return customPlugin.getPluginId();
    }

    @Override
    public String clazz() {
        return null;
    }

    @Override
    public String type() {
        return customPlugin.getType().name().toLowerCase(Locale.ROOT);
    }

    @Override
    public Path path() {
        return null;
    }

    @Override
    public PluginManifest manifest() {
        return new PluginManifest() {
            @Override
            public String id() {
                return customPlugin.getPluginId();
            }

            @Override
            public String name() {
                return customPlugin.getName();
            }

            @Override
            public String description() {
                return customPlugin.getDescription();
            }

            @Override
            public String category() {
                return customPlugin.getCategory();
            }

            @Override
            public String version() {
                return customPlugin.getVersion();
            }

            @Override
            public String plugin() {
                return null;
            }

            @Override
            public String type() {
                return ManifestOnlyPlugin.this.type();
            }

            @Override
            public String feature() {
                return customPlugin.getFeature();
            }

            @Override
            public Map<String, String> properties() {
                return customPlugin.getProperties() == null ? Map.of() : customPlugin.getProperties();
            }
        };
    }

    @Override
    public URL[] dependencies() {
        return new URL[0];
    }

    @Override
    public boolean deployed() {
        return true;
    }
}
