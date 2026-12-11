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

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.gravitee.apim.core.DomainService;
import io.gravitee.gamma.module.platform.core.custom_plugin.exception.InvalidPluginArchiveException;
import io.gravitee.gamma.module.platform.core.custom_plugin.model.PluginArchive;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import lombok.With;

/**
 * Reads the metadata of an uploaded policy or resource plugin: either the distribution {@code .zip} the gateway
 * installs (one root-level jar holding {@code plugin.properties}) or the bare plugin jar.
 *
 * <p>The archive is untrusted. It is only ever decompressed in memory, under size, entry-count and
 * uncompressed-byte budgets, and its classes are never loaded: the manifest {@code class} is ignored.
 * {@code schemas/**}, {@code docs/*} and the icon are taken from the zip root first, then from the jar.
 */
@DomainService
public class PluginArchiveReaderDomainService {

    private static final String MANIFEST = "plugin.properties";
    private static final String SCHEMAS_DIR = "schemas/";
    private static final String DOCS_DIR = "docs/";
    private static final Set<String> REQUIRED_KEYS = Set.of("id", "name", "version", "description", "class", "type");
    private static final Pattern PLUGIN_ID = Pattern.compile("[a-z0-9._-]+");
    /**
     * Raster formats only: the Console inlines an SVG icon into its pages with sanitizing bypassed, so an uploaded
     * SVG could run script in the browser of anyone opening a policy studio. Any other declared icon is dropped
     * rather than refused, since most plugins ship an SVG one.
     */
    private static final Map<String, String> ICON_MEDIA_TYPES = Map.of("png", "image/png", "jpg", "image/jpeg", "jpeg", "image/jpeg");
    private static final Map<String, byte[]> ICON_SIGNATURES = Map.of(
        "image/png",
        new byte[] { (byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A },
        "image/jpeg",
        new byte[] { (byte) 0xFF, (byte) 0xD8, (byte) 0xFF }
    );
    /** The widths of the columns these manifest values are stored in. */
    private static final Map<String, Integer> MAX_MANIFEST_LENGTHS = Map.of(
        "id",
        128,
        "name",
        256,
        "version",
        64,
        "description",
        1024,
        "category",
        64,
        "feature",
        128
    );
    private static final int MAX_SCHEMA_PATTERN_LENGTH = 512;
    private static final Set<String> REFERENCE_KEYWORDS = Set.of("$ref", "$dynamicRef", "$recursiveRef");
    /** Keywords that would make {@code #...} resolve against a subschema rather than the document checked here. */
    private static final Set<String> IDENTIFIER_KEYWORDS = Set.of("$id", "$anchor", "$dynamicAnchor");
    /** Meta-schemas the validator knows without fetching them. */
    private static final List<String> STANDARD_META_SCHEMA_PREFIXES = List.of("http://json-schema.org/", "https://json-schema.org/");
    private static final ObjectMapper JSON = new ObjectMapper();

    @With
    public record Limits(
        long maxUploadBytes,
        long maxTotalUncompressedBytes,
        int maxEntries,
        long maxManifestBytes,
        long maxSchemaBytes,
        long maxDocumentationBytes,
        long maxIconBytes,
        /** Schemas and documentation kept, all together: they are stored in a single value, read back on each use. */
        long maxRetainedBytes
    ) {
        private static final long KB = 1024;
        private static final long MB = 1024 * KB;

        public static final Limits DEFAULT = new Limits(50 * MB, 256 * MB, 10_000, 64 * KB, MB, MB, 512 * KB, 4 * MB);
    }

    private final Limits limits;

    public PluginArchiveReaderDomainService() {
        this(Limits.DEFAULT);
    }

    public PluginArchiveReaderDomainService(Limits limits) {
        this.limits = limits;
    }

    /**
     * @throws InvalidPluginArchiveException when the archive is malformed, exceeds a limit, or describes an
     *     unsupported or invalid plugin
     */
    public PluginArchive read(InputStream upload) {
        byte[] archive = readUpload(upload);
        var budget = new Budget();

        Contents outer = scan(archive, budget, true);
        if (outer.rootJars.size() > 1) {
            throw new InvalidPluginArchiveException("Plugin archive must contain a single root-level jar, found " + outer.rootJars.size());
        }
        Contents jar = outer.rootJars.isEmpty() ? new Contents() : scan(outer.rootJars.get(0), budget, false);
        byte[] manifestBytes = outer.rootJars.isEmpty() ? outer.manifest : jar.manifest;
        if (manifestBytes == null) {
            throw new InvalidPluginArchiveException("Plugin archive does not contain a plugin.properties manifest");
        }

        Map<String, String> manifest = parseManifest(manifestBytes);
        MAX_MANIFEST_LENGTHS.forEach((key, maxLength) -> {
            String value = manifest.get(key);
            if (value != null && value.length() > maxLength) {
                throw new InvalidPluginArchiveException("Plugin manifest key '" + key + "' is longer than " + maxLength + " characters");
            }
        });
        PluginArchive.Type type = parseType(manifest.get("type"));
        String pluginId = manifest.get("id");
        if (!PLUGIN_ID.matcher(pluginId).matches()) {
            throw new InvalidPluginArchiveException("Plugin id '" + pluginId + "' must match " + PLUGIN_ID.pattern());
        }

        Map<String, String> schemas = schemas(jar.schemas, outer.schemas);
        requireDeclared(manifest.get("schema"), SCHEMAS_DIR, schemas, "schema");
        Map<String, String> documentation = merged(jar.docs, outer.docs);
        requireDeclared(manifest.get("documentation"), DOCS_DIR, documentation, "documentation");
        requireWithinRetainedBudget(schemas, documentation);
        String icon = icon(manifest.get("icon"), outer, jar);

        Map<String, String> properties = new HashMap<>(manifest);
        REQUIRED_KEYS.forEach(properties::remove);

        return new PluginArchive(
            type,
            pluginId,
            manifest.get("name"),
            manifest.get("version"),
            manifest.get("description"),
            manifest.get("category"),
            manifest.get("feature"),
            properties,
            schemas,
            documentation,
            icon,
            sha256(archive)
        );
    }

    private byte[] readUpload(InputStream upload) {
        try {
            byte[] bytes = upload.readNBytes(Math.toIntExact(limits.maxUploadBytes() + 1));
            if (bytes.length > limits.maxUploadBytes()) {
                throw new InvalidPluginArchiveException("Plugin archive exceeds the maximum size of " + limits.maxUploadBytes() + " bytes");
            }
            return bytes;
        } catch (IOException e) {
            throw new InvalidPluginArchiveException("Unable to read the plugin archive", e);
        }
    }

    /** Collects the entries a plugin can describe itself with; every other entry is drained against the budget. */
    private Contents scan(byte[] archive, Budget budget, boolean allowRootJar) {
        var contents = new Contents();
        try (var zip = new ZipInputStream(new ByteArrayInputStream(archive))) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                budget.countEntry();
                String name = entry.getName();
                if (entry.isDirectory() || !isSafe(name)) {
                    drain(zip, budget);
                } else if (name.equals(MANIFEST)) {
                    contents.manifest = readEntry(zip, name, limits.maxManifestBytes(), budget);
                } else if (allowRootJar && isRootLevel(name) && name.toLowerCase(Locale.ROOT).endsWith(".jar")) {
                    contents.rootJars.add(readEntry(zip, name, limits.maxUploadBytes(), budget));
                } else if (name.startsWith(SCHEMAS_DIR)) {
                    contents.schemas.put(name.substring(SCHEMAS_DIR.length()), readEntry(zip, name, limits.maxSchemaBytes(), budget));
                } else if (name.startsWith(DOCS_DIR) && isRootLevel(name.substring(DOCS_DIR.length()))) {
                    contents.docs.put(
                        name.substring(DOCS_DIR.length()),
                        utf8(readEntry(zip, name, limits.maxDocumentationBytes(), budget))
                    );
                } else if (isRootLevel(name) && ICON_MEDIA_TYPES.containsKey(extension(name))) {
                    contents.rootImages.put(name, readEntry(zip, name, limits.maxIconBytes(), budget));
                } else {
                    drain(zip, budget);
                }
            }
        } catch (IOException | IllegalArgumentException e) {
            throw new InvalidPluginArchiveException("Plugin archive is not a valid zip file", e);
        }
        return contents;
    }

    private static boolean isSafe(String name) {
        if (name.isEmpty() || name.startsWith("/") || name.contains("\\") || name.contains(":")) {
            return false;
        }
        for (String segment : name.split("/")) {
            if (segment.equals("..")) {
                return false;
            }
        }
        return true;
    }

    private static boolean isRootLevel(String name) {
        return !name.isEmpty() && !name.contains("/");
    }

    private byte[] readEntry(ZipInputStream zip, String name, long maxBytes, Budget budget) throws IOException {
        var out = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int read;
        while ((read = zip.read(buffer)) != -1) {
            budget.consume(read);
            if (out.size() + read > maxBytes) {
                throw new InvalidPluginArchiveException(
                    "Plugin archive entry " + name + " exceeds the maximum size of " + maxBytes + " bytes"
                );
            }
            out.write(buffer, 0, read);
        }
        return out.toByteArray();
    }

    private static void drain(ZipInputStream zip, Budget budget) throws IOException {
        byte[] buffer = new byte[8192];
        int read;
        while ((read = zip.read(buffer)) != -1) {
            budget.consume(read);
        }
    }

    private static Map<String, String> parseManifest(byte[] bytes) {
        var properties = new Properties();
        try {
            properties.load(new StringReader(utf8(bytes)));
        } catch (IOException | IllegalArgumentException e) {
            throw new InvalidPluginArchiveException("Plugin manifest plugin.properties is malformed", e);
        }
        Map<String, String> manifest = new HashMap<>();
        properties.stringPropertyNames().forEach(key -> manifest.put(key, properties.getProperty(key).trim()));
        for (String key : REQUIRED_KEYS) {
            if (manifest.getOrDefault(key, "").isEmpty()) {
                throw new InvalidPluginArchiveException("Plugin manifest plugin.properties is missing the required key '" + key + "'");
            }
        }
        return manifest;
    }

    private static PluginArchive.Type parseType(String type) {
        return switch (type.toLowerCase(Locale.ROOT)) {
            case "policy" -> PluginArchive.Type.POLICY;
            case "resource" -> PluginArchive.Type.RESOURCE;
            default -> throw new InvalidPluginArchiveException(
                "Plugin type '" + type + "' is not supported: only policy and resource plugins can be uploaded"
            );
        };
    }

    private static Map<String, String> schemas(Map<String, byte[]> fromJar, Map<String, byte[]> fromZip) {
        Map<String, String> raw = new HashMap<>();
        merged(fromJar, fromZip).forEach((path, bytes) -> raw.put(path, utf8(bytes)));
        Map<String, JsonNode> parsed = new HashMap<>();
        raw.forEach((path, schema) -> parsed.put(path, parseSchema(path, schema)));

        Map<String, String> schemas = new HashMap<>();
        parsed.forEach((path, root) -> {
            JsonNode inlined = ArchiveSchemaReferences.inline(parsed, path);
            requireSafeKeywords(path, inlined, true);
            schemas.put(path, inlined.equals(root) ? raw.get(path) : inlined.toString());
        });
        return schemas;
    }

    private static JsonNode parseSchema(String path, String schema) {
        JsonNode root;
        try {
            root = JSON.readTree(schema);
        } catch (JsonProcessingException e) {
            throw new InvalidPluginArchiveException("Plugin schema " + path + " is not valid JSON", e);
        }
        if (root == null || !root.isObject()) {
            throw new InvalidPluginArchiveException("Plugin schema " + path + " must be a JSON object");
        }
        return root;
    }

    private static <V> Map<String, V> merged(Map<String, V> fallback, Map<String, V> preferred) {
        Map<String, V> merged = new HashMap<>(fallback);
        merged.putAll(preferred);
        return merged;
    }

    private static void requireDeclared(String declared, String directory, Map<String, String> files, String key) {
        if (declared == null || declared.isEmpty()) {
            return;
        }
        String path = declared.startsWith(directory) ? declared.substring(directory.length()) : declared;
        if (!files.containsKey(path)) {
            throw new InvalidPluginArchiveException(
                "Plugin manifest declares " + key + " '" + declared + "' but the archive does not contain it"
            );
        }
    }

    private void requireWithinRetainedBudget(Map<String, String> schemas, Map<String, String> documentation) {
        long retained = Stream.concat(schemas.values().stream(), documentation.values().stream())
            .mapToLong(content -> content.getBytes(StandardCharsets.UTF_8).length)
            .sum();
        if (retained > limits.maxRetainedBytes()) {
            throw new InvalidPluginArchiveException(
                "Plugin schemas and documentation exceed the maximum total size of " + limits.maxRetainedBytes() + " bytes"
            );
        }
    }

    private static String icon(String declared, Contents outer, Contents jar) {
        String mediaType = declared == null ? null : ICON_MEDIA_TYPES.get(extension(declared));
        if (mediaType == null) {
            return null;
        }
        byte[] bytes = outer.rootImages.getOrDefault(declared, jar.rootImages.get(declared));
        if (bytes == null) {
            throw new InvalidPluginArchiveException("Plugin manifest declares icon '" + declared + "' but the archive does not contain it");
        }
        if (!startsWith(bytes, ICON_SIGNATURES.get(mediaType))) {
            throw new InvalidPluginArchiveException("Plugin icon '" + declared + "' is not a " + mediaType + " image");
        }
        return "data:" + mediaType + ";base64," + Base64.getEncoder().encodeToString(bytes);
    }

    /**
     * Configurations of every API of the organization are validated against these schemas on the Management API.
     * Patterns must compile and stay short; how long one runs is bounded by the validator, which stops a match after a
     * time limit. References and meta-schemas must not make the validator fetch anything on the schema's behalf, and
     * only the root may identify a schema: the references checked at upload resolve against the document root.
     */
    private static void requireSafeKeywords(String path, JsonNode node, boolean root) {
        if (node.isObject()) {
            if (!root) {
                IDENTIFIER_KEYWORDS.forEach(keyword -> {
                    JsonNode identifier = node.get(keyword);
                    if (identifier != null && identifier.isTextual()) {
                        throw new InvalidPluginArchiveException(
                            "Plugin schema " +
                                path +
                                " sets " +
                                keyword +
                                " below its root: only the root may set $id, $anchor or $dynamicAnchor"
                        );
                    }
                });
            }
            JsonNode pattern = node.get("pattern");
            if (pattern != null && pattern.isTextual()) {
                requireSafePattern(path, pattern.asText());
            }
            JsonNode patternProperties = node.get("patternProperties");
            if (patternProperties != null && patternProperties.isObject()) {
                patternProperties.fieldNames().forEachRemaining(key -> requireSafePattern(path, key));
            }
            REFERENCE_KEYWORDS.forEach(keyword -> {
                JsonNode reference = node.get(keyword);
                if (reference != null && reference.isTextual() && !reference.asText().startsWith("#")) {
                    throw new InvalidPluginArchiveException(
                        "Plugin schema " + path + " has a " + keyword + " outside the schema itself: only '#...' references are allowed"
                    );
                }
            });
            JsonNode metaSchema = node.get("$schema");
            if (
                metaSchema != null &&
                metaSchema.isTextual() &&
                STANDARD_META_SCHEMA_PREFIXES.stream().noneMatch(metaSchema.asText()::startsWith)
            ) {
                throw new InvalidPluginArchiveException(
                    "Plugin schema " + path + " has a $schema that is not a standard json-schema.org meta-schema"
                );
            }
        }
        node.forEach(child -> requireSafeKeywords(path, child, false));
    }

    private static void requireSafePattern(String path, String pattern) {
        if (pattern.length() > MAX_SCHEMA_PATTERN_LENGTH) {
            throw new InvalidPluginArchiveException(
                "Plugin schema " + path + " has a pattern longer than " + MAX_SCHEMA_PATTERN_LENGTH + " characters"
            );
        }
        try {
            Pattern.compile(pattern);
        } catch (PatternSyntaxException e) {
            throw new InvalidPluginArchiveException("Plugin schema " + path + " has a pattern that does not compile", e);
        }
    }

    private static boolean startsWith(byte[] bytes, byte[] prefix) {
        return bytes.length >= prefix.length && Arrays.equals(Arrays.copyOf(bytes, prefix.length), prefix);
    }

    private static String extension(String name) {
        int dot = name.lastIndexOf('.');
        return dot < 0 ? "" : name.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    private static String utf8(byte[] bytes) {
        return new String(bytes, StandardCharsets.UTF_8);
    }

    private static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is a mandatory JDK algorithm", e);
        }
    }

    private static final class Contents {

        private byte[] manifest;
        private final List<byte[]> rootJars = new ArrayList<>();
        private final Map<String, byte[]> schemas = new HashMap<>();
        private final Map<String, String> docs = new HashMap<>();
        private final Map<String, byte[]> rootImages = new HashMap<>();
    }

    /** Shared by the outer archive and its jar, so nesting cannot multiply what one upload may cost. */
    private final class Budget {

        private int entries;
        private long uncompressedBytes;

        void countEntry() {
            if (++entries > limits.maxEntries()) {
                throw new InvalidPluginArchiveException("Plugin archive contains more than " + limits.maxEntries() + " entries");
            }
        }

        void consume(long bytes) {
            uncompressedBytes += bytes;
            if (uncompressedBytes > limits.maxTotalUncompressedBytes()) {
                throw new InvalidPluginArchiveException(
                    "Plugin archive exceeds the maximum uncompressed size of " + limits.maxTotalUncompressedBytes() + " bytes"
                );
            }
        }
    }
}
