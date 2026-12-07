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
package io.gravitee.gamma.module.platform.fixtures;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Builds the distribution zip of a plugin: a root jar holding the manifest, the schema next to it. */
public final class PluginArchives {

    public static final String SCHEMA = "{\"type\":\"object\",\"properties\":{\"header\":{\"type\":\"string\"}}}";

    private PluginArchives() {}

    public static InputStream aPolicyArchive(String pluginId, String version) {
        return anArchive("policy", pluginId, version);
    }

    public static InputStream anArchive(String type, String pluginId, String version) {
        Map<String, String> manifest = new LinkedHashMap<>();
        manifest.put("id", pluginId);
        manifest.put("name", "Plugin " + pluginId);
        manifest.put("version", version);
        manifest.put("description", "A " + type);
        manifest.put("class", "io.acme.Plugin");
        manifest.put("type", type);
        manifest.put("http_proxy", "REQUEST");
        StringBuilder properties = new StringBuilder();
        manifest.forEach((k, v) -> properties.append(k).append('=').append(v).append('\n'));

        byte[] jar = zip(Map.of("plugin.properties", properties.toString().getBytes(StandardCharsets.UTF_8)));
        return new ByteArrayInputStream(
            zip(Map.of(pluginId + "-" + version + ".jar", jar, "schemas/schema-form.json", SCHEMA.getBytes(StandardCharsets.UTF_8)))
        );
    }

    private static byte[] zip(Map<String, byte[]> entries) {
        try (var bytes = new ByteArrayOutputStream(); var zip = new ZipOutputStream(bytes)) {
            for (var entry : entries.entrySet()) {
                zip.putNextEntry(new ZipEntry(entry.getKey()));
                zip.write(entry.getValue());
                zip.closeEntry();
            }
            zip.finish();
            return bytes.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
