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
package io.gravitee.gamma.module.platform.rest.resource.dto.custom_plugin;

import io.gravitee.apim.core.plugin.model.CustomPlugin;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;

public final class CustomPluginDtos {

    private CustomPluginDtos() {}

    public record CustomPluginsResponse(List<CustomPluginSummary> data) {}

    public record CustomPluginSummary(
        String id,
        String type,
        String pluginId,
        String name,
        String version,
        String description,
        String category,
        String icon,
        String createdAt,
        String updatedAt
    ) {
        public static CustomPluginSummary of(CustomPlugin plugin) {
            return new CustomPluginSummary(
                plugin.getId(),
                plugin.getType().name(),
                plugin.getPluginId(),
                plugin.getName(),
                plugin.getVersion(),
                plugin.getDescription(),
                plugin.getCategory(),
                plugin.getIcon(),
                toIsoString(plugin.getCreatedAt()),
                toIsoString(plugin.getUpdatedAt())
            );
        }
    }

    public record CustomPluginDetail(
        String id,
        String type,
        String pluginId,
        String name,
        String version,
        String description,
        String category,
        String feature,
        String icon,
        String checksum,
        Map<String, String> properties,
        Map<String, String> schemas,
        Map<String, String> documentation,
        String createdBy,
        String createdAt,
        String updatedAt
    ) {
        public static CustomPluginDetail of(CustomPlugin plugin) {
            return new CustomPluginDetail(
                plugin.getId(),
                plugin.getType().name(),
                plugin.getPluginId(),
                plugin.getName(),
                plugin.getVersion(),
                plugin.getDescription(),
                plugin.getCategory(),
                plugin.getFeature(),
                plugin.getIcon(),
                plugin.getChecksum(),
                plugin.getProperties(),
                plugin.getSchemas(),
                plugin.getDocumentation(),
                plugin.getCreatedBy(),
                toIsoString(plugin.getCreatedAt()),
                toIsoString(plugin.getUpdatedAt())
            );
        }
    }

    /**
     * ISO-8601: the rest-api ObjectMapper writes an {@code Instant} as fractional epoch seconds, which JavaScript would
     * read as milliseconds.
     */
    private static String toIsoString(ZonedDateTime dateTime) {
        return dateTime == null ? null : dateTime.toInstant().toString();
    }
}
