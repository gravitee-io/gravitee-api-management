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
package io.gravitee.apim.core.plugin.model;

import java.time.ZonedDateTime;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.function.Predicate;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * A policy or resource plugin an organization declared to the Management API from its archive, without its code:
 * the gateway runs the plugin from its own installation, the control plane only reads what the archive describes.
 *
 * <p>Schemas and documentation are keyed by their path under the archive's {@code schemas/} and {@code docs/}
 * directories, and are resolved the way the plugin manager resolves them for plugins installed on disk.</p>
 */
@Data
@Builder(toBuilder = true)
@NoArgsConstructor
@AllArgsConstructor
public class CustomPlugin {

    private static final String SCHEMA_PROPERTY = "schema";
    private static final String DOCUMENTATION_PROPERTY = "documentation";
    private static final String SCHEMAS_DIR = "schemas/";
    private static final String DOCS_DIR = "docs/";

    private String id;
    private String organizationId;
    private Type type;

    /** The manifest {@code id}, as API definitions reference the plugin. */
    private String pluginId;

    private String name;
    private String version;
    private String description;
    private String category;
    private String feature;

    /** Manifest properties other than id, name, version, description, class and type. */
    private Map<String, String> properties;

    private Map<String, String> schemas;
    private Map<String, String> documentation;

    /** Data URI. */
    private String icon;

    private String checksum;
    private String createdBy;
    private ZonedDateTime createdAt;
    private ZonedDateTime updatedAt;

    public enum Type {
        POLICY,
        RESOURCE,
    }

    public record Document(String fileName, String content) {
        public String extension() {
            int dot = fileName.lastIndexOf('.');
            return dot < 0 ? "" : fileName.substring(dot + 1).toLowerCase();
        }
    }

    public Optional<String> property(String key) {
        return Optional.ofNullable(properties).map(p -> p.get(key));
    }

    /** The schema the manifest names, otherwise the first one at the root of {@code schemas/}. */
    public Optional<String> schema() {
        return property(SCHEMA_PROPERTY)
            .flatMap(this::schemaAt)
            .or(() -> first(schemas, key -> !key.contains("/")).map(Map.Entry::getValue));
    }

    public Optional<String> schemaInSubFolder(String subFolder) {
        return first(schemas, key -> key.startsWith(subFolder + "/")).map(Map.Entry::getValue);
    }

    /** The schema the given manifest property names, with no fallback. */
    public Optional<String> schemaNamedByProperty(String propertyKey) {
        return property(propertyKey).flatMap(this::schemaAt);
    }

    /** The documentation the manifest names, otherwise the first file of {@code docs/}. */
    public Optional<Document> documentation() {
        return property(DOCUMENTATION_PROPERTY)
            .flatMap(this::documentAt)
            .or(() -> first(documentation, key -> true).map(e -> new Document(e.getKey(), e.getValue())));
    }

    /** The documentation the given manifest property names, otherwise the default one. */
    public Optional<Document> documentationNamedByProperty(String propertyKey) {
        return property(propertyKey).flatMap(this::documentAt).or(this::documentation);
    }

    /** A manifest may name the file with or without its directory, as the upload accepts both. */
    private Optional<String> schemaAt(String path) {
        String key = withoutDirectory(path, SCHEMAS_DIR);
        return Optional.ofNullable(schemas).map(s -> s.get(key));
    }

    private Optional<Document> documentAt(String path) {
        String key = withoutDirectory(path, DOCS_DIR);
        return Optional.ofNullable(documentation)
            .map(d -> d.get(key))
            .map(content -> new Document(key, content));
    }

    private static String withoutDirectory(String path, String directory) {
        return path.startsWith(directory) ? path.substring(directory.length()) : path;
    }

    /** Sorted, so that "the first file" does not depend on the store's map order. */
    private static Optional<Map.Entry<String, String>> first(Map<String, String> files, Predicate<String> keyFilter) {
        if (files == null) {
            return Optional.empty();
        }
        return new TreeMap<>(files)
            .entrySet()
            .stream()
            .filter(e -> keyFilter.test(e.getKey()))
            .findFirst();
    }
}
