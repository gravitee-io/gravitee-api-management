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
package io.gravitee.gamma.module.platform.core.custom_plugin.model;

import java.util.Map;

/**
 * What a plugin archive describes, read without loading any of its code.
 *
 * @param properties the manifest entries other than {@code id}, {@code name}, {@code version}, {@code description},
 *     {@code class} and {@code type}
 * @param schemas JSON schemas keyed by their path under {@code schemas/}, e.g. {@code display-gv-schema-form/schema-form.json}
 * @param documentation documentation files keyed by their file name under {@code docs/}
 * @param icon the declared icon as a data URI, or {@code null} when the manifest declares none
 * @param checksum hex SHA-256 of the uploaded archive
 */
public record PluginArchive(
    Type type,
    String pluginId,
    String name,
    String version,
    String description,
    String category,
    String feature,
    Map<String, String> properties,
    Map<String, String> schemas,
    Map<String, String> documentation,
    String icon,
    String checksum
) {
    public PluginArchive {
        properties = Map.copyOf(properties);
        schemas = Map.copyOf(schemas);
        documentation = Map.copyOf(documentation);
    }

    public enum Type {
        POLICY,
        RESOURCE,
    }
}
