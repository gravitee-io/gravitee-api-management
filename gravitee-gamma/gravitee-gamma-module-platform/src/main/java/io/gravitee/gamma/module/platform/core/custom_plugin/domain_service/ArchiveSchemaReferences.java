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
package io.gravitee.gamma.module.platform.core.custom_plugin.domain_service;

import com.fasterxml.jackson.core.JsonPointer;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.gravitee.gamma.module.platform.core.custom_plugin.exception.InvalidPluginArchiveException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Deque;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Replaces each {@code $ref} to another schema of the archive, such as
 * {@code schema-form-ssl.json#/gioExternalDefinitions/sslOptions}, with the part of that schema it points to.
 *
 * <p>Only {@code #...} references may reach the validator: it resolves any other one against the schema's
 * {@code $id}, which an uploaded schema controls, and can read it from the Management API classpath. Resolving
 * siblings here, from the archive alone, keeps the plugins that split their schema over several files.</p>
 *
 * <p>A {@code #...} reference that leads back to itself without going deeper into the configuration, such as
 * {@code {"$ref": "#"}}, sends the validator into infinite recursion on every validation, so it is refused.
 * Recursion through {@code properties} or {@code items}, as in a tree, ends with the configuration and is kept.</p>
 */
final class ArchiveSchemaReferences {

    private static final String REF = "$ref";
    private static final List<String> LOCAL_REFERENCE_KEYWORDS = List.of(REF, "$dynamicRef", "$recursiveRef");
    /** Keywords that apply their subschemas to the same value, without going deeper into the configuration. */
    private static final List<String> IN_PLACE_SCHEMA_KEYWORDS = List.of("not", "if", "then", "else");
    private static final List<String> IN_PLACE_SCHEMA_ARRAY_KEYWORDS = List.of("allOf", "anyOf", "oneOf");
    private static final List<String> IN_PLACE_SCHEMA_MAP_KEYWORDS = List.of("dependentSchemas", "dependencies");
    /** Inlining copies a target each time it is referenced: bounded, so references cannot multiply one another. */
    private static final int MAX_INLINED_NODES = 50_000;
    /** The validator recurses once per in-place step: a long chain overflows its stack as a cycle does. */
    private static final int MAX_IN_PLACE_DEPTH = 64;

    private final Map<String, JsonNode> schemas;
    private final Deque<String> resolving = new ArrayDeque<>();
    private int inlinedNodes;

    private ArchiveSchemaReferences(Map<String, JsonNode> schemas) {
        this.schemas = schemas;
    }

    /**
     * @param schemas every schema of the archive, keyed by its path under {@code schemas/}
     * @return the schema at {@code path}, or a copy of it with its references to other schemas inlined
     * @throws InvalidPluginArchiveException when a reference cannot be resolved from the archive, or loops in place
     */
    static JsonNode inline(Map<String, JsonNode> schemas, String path) {
        JsonNode inlined = new ArchiveSchemaReferences(schemas).resolve(schemas.get(path).deepCopy(), path, false);
        new InPlaceCycles(inlined, path).require(inlined);
        return inlined;
    }

    /**
     * @param inSibling whether {@code node} was copied from another schema: its {@code #...} references point into
     *     that schema, not into the one being stored, so they are inlined too
     */
    private JsonNode resolve(JsonNode node, String file, boolean inSibling) {
        JsonNode ref = node.isObject() ? node.get(REF) : null;
        if (ref != null && ref.isTextual() && (inSibling || !ref.asText().startsWith("#"))) {
            return inlineReference((ObjectNode) node, ref.asText(), file);
        }
        if (node.isObject()) {
            for (Iterator<Map.Entry<String, JsonNode>> fields = node.fields(); fields.hasNext(); ) {
                Map.Entry<String, JsonNode> field = fields.next();
                field.setValue(resolve(field.getValue(), file, inSibling));
            }
        } else if (node.isArray()) {
            for (int i = 0; i < node.size(); i++) {
                ((ArrayNode) node).set(i, resolve(node.get(i), file, inSibling));
            }
        }
        return node;
    }

    private JsonNode inlineReference(ObjectNode referring, String ref, String file) {
        int hash = ref.indexOf('#');
        String targetPath = hash < 0 ? ref : ref.substring(0, hash);
        String fragment = hash < 0 ? "" : ref.substring(hash + 1);
        String targetFile = targetPath.isEmpty() ? file : siblingOf(file, targetPath, ref);
        JsonNode targetSchema = schemas.get(targetFile);
        if (targetSchema == null) {
            throw invalid(file, ref, "points to a file that is not a schema of the archive");
        }
        JsonNode target = targetSchema.at(pointer(fragment, file, ref));
        if (target.isMissingNode()) {
            throw invalid(file, ref, "points to nothing in " + targetFile);
        }

        String key = targetFile + "#" + fragment;
        if (resolving.contains(key)) {
            throw new InvalidPluginArchiveException("Plugin schema " + file + " has a circular $ref through " + key);
        }
        inlinedNodes += countNodes(target);
        if (inlinedNodes > MAX_INLINED_NODES) {
            throw new InvalidPluginArchiveException(
                "Plugin schema " + file + " has $ref that expand to more than " + MAX_INLINED_NODES + " nodes"
            );
        }

        resolving.push(key);
        JsonNode inlined = resolve(target.deepCopy(), targetFile, true);
        resolving.pop();

        if (!inlined.isObject()) {
            return inlined;
        }
        ObjectNode merged = (ObjectNode) inlined;
        referring
            .fields()
            .forEachRemaining(field -> {
                if (!field.getKey().equals(REF)) {
                    merged.set(field.getKey(), field.getValue());
                }
            });
        return merged;
    }

    /** A plain relative path from the referring schema's directory: no scheme, no authority, no parent segment. */
    private static String siblingOf(String file, String targetPath, String ref) {
        if (
            targetPath.contains(":") ||
            targetPath.startsWith("/") ||
            targetPath.contains("\\") ||
            Arrays.asList(targetPath.split("/")).contains("..")
        ) {
            throw invalid(file, ref, "must be '#...' or the path of another schema of the archive");
        }
        int slash = file.lastIndexOf('/');
        return slash < 0 ? targetPath : file.substring(0, slash + 1) + targetPath;
    }

    private static JsonPointer pointer(String fragment, String file, String ref) {
        if (!fragment.isEmpty() && !fragment.startsWith("/")) {
            throw invalid(file, ref, "must use a JSON pointer, such as '#/definitions/name'");
        }
        try {
            return JsonPointer.compile(fragment);
        } catch (IllegalArgumentException e) {
            throw invalid(file, ref, "is not a valid JSON pointer");
        }
    }

    /** Depth-first search over the edges along which a validator stays on the same value. */
    private static final class InPlaceCycles {

        private final JsonNode root;
        private final String file;
        private final Set<JsonNode> onPath = Collections.newSetFromMap(new IdentityHashMap<>());
        private final Set<JsonNode> cleared = Collections.newSetFromMap(new IdentityHashMap<>());

        private InPlaceCycles(JsonNode root, String file) {
            this.root = root;
            this.file = file;
        }

        /** Visits every schema of the document, so that a cycle reached from nowhere else is still found. */
        void require(JsonNode node) {
            if (node.isObject()) {
                follow(node);
            }
            node.forEach(this::require);
        }

        private void follow(JsonNode schema) {
            if (cleared.contains(schema)) {
                return;
            }
            if (!onPath.add(schema)) {
                throw new InvalidPluginArchiveException(
                    "Plugin schema " + file + " has a circular $ref that never goes deeper into the configuration"
                );
            }
            if (onPath.size() > MAX_IN_PLACE_DEPTH) {
                throw new InvalidPluginArchiveException(
                    "Plugin schema " + file + " chains more than " + MAX_IN_PLACE_DEPTH + " $ref or combinators in place"
                );
            }
            inPlaceSubschemas(schema).forEach(this::follow);
            onPath.remove(schema);
            cleared.add(schema);
        }

        private List<JsonNode> inPlaceSubschemas(JsonNode schema) {
            List<JsonNode> next = new ArrayList<>();
            LOCAL_REFERENCE_KEYWORDS.forEach(keyword -> {
                JsonNode ref = schema.get(keyword);
                if (ref != null && ref.isTextual()) {
                    next.add(target(keyword, ref.asText()));
                }
            });
            IN_PLACE_SCHEMA_KEYWORDS.forEach(keyword -> addIfObject(next, schema.get(keyword)));
            IN_PLACE_SCHEMA_ARRAY_KEYWORDS.forEach(keyword -> {
                JsonNode schemas = schema.get(keyword);
                if (schemas != null && schemas.isArray()) {
                    schemas.forEach(subschema -> addIfObject(next, subschema));
                }
            });
            IN_PLACE_SCHEMA_MAP_KEYWORDS.forEach(keyword -> {
                JsonNode schemas = schema.get(keyword);
                if (schemas != null && schemas.isObject()) {
                    schemas.forEach(subschema -> addIfObject(next, subschema));
                }
            });
            return next;
        }

        private JsonNode target(String keyword, String ref) {
            if (!ref.startsWith("#")) {
                throw new InvalidPluginArchiveException(
                    "Plugin schema " + file + " has a " + keyword + " outside the schema itself: only '#...' references are allowed"
                );
            }
            JsonNode target = root.at(pointer(ref.substring(1), file, ref));
            if (target.isMissingNode()) {
                throw invalid(file, ref, "points to nothing in the schema");
            }
            return target;
        }

        private static void addIfObject(List<JsonNode> schemas, JsonNode node) {
            if (node != null && node.isObject()) {
                schemas.add(node);
            }
        }
    }

    private static int countNodes(JsonNode node) {
        int count = 1;
        for (JsonNode child : node) {
            count += countNodes(child);
        }
        return count;
    }

    private static InvalidPluginArchiveException invalid(String file, String ref, String reason) {
        return new InvalidPluginArchiveException("Plugin schema " + file + " has a $ref '" + ref + "' that " + reason);
    }
}
