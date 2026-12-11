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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.entry;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.gravitee.apim.core.exception.ValidationDomainException;
import io.gravitee.gamma.module.platform.core.custom_plugin.domain_service.PluginArchiveReaderDomainService.Limits;
import io.gravitee.gamma.module.platform.core.custom_plugin.exception.InvalidPluginArchiveException;
import io.gravitee.gamma.module.platform.core.custom_plugin.model.PluginArchive;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Random;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class PluginArchiveReaderDomainServiceTest {

    private static final String SCHEMA = "{\"type\":\"object\",\"properties\":{\"name\":{\"type\":\"string\"}}}";
    private static final String SVG = "<svg xmlns=\"http://www.w3.org/2000/svg\" onload=\"alert(1)\"/>";
    private static final byte[] PNG = { (byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0x0D, 'I', 'H', 'D', 'R' };
    private static final byte[] JPEG = { (byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0, 0x10, 'J', 'F', 'I', 'F' };

    private final PluginArchiveReaderDomainService reader = new PluginArchiveReaderDomainService();

    @Nested
    class Valid_archives {

        @Test
        void should_read_a_policy_distribution_zip() {
            byte[] jar = archive(
                Map.of("plugin.properties", manifest(Map.of("icon", "my-policy.png", "category", "security", "feature", "apim-custom")))
            );
            byte[] zip = archive(
                ordered(
                    "gravitee-policy-my-policy-1.0.0.jar",
                    jar,
                    "lib/dependency-1.0.jar",
                    archive(Map.of("Dep.class", "x")),
                    "schemas/schema-form.json",
                    SCHEMA,
                    "docs/README.md",
                    "# My policy",
                    "my-policy.png",
                    PNG
                )
            );

            PluginArchive plugin = reader.read(new ByteArrayInputStream(zip));

            assertThat(plugin.type()).isEqualTo(PluginArchive.Type.POLICY);
            assertThat(plugin.pluginId()).isEqualTo("my-policy");
            assertThat(plugin.name()).isEqualTo("My policy");
            assertThat(plugin.version()).isEqualTo("1.0.0");
            assertThat(plugin.description()).isEqualTo("Does things");
            assertThat(plugin.category()).isEqualTo("security");
            assertThat(plugin.feature()).isEqualTo("apim-custom");
            assertThat(plugin.properties()).containsOnly(
                entry("icon", "my-policy.png"),
                entry("category", "security"),
                entry("feature", "apim-custom")
            );
            assertThat(plugin.schemas()).containsOnly(entry("schema-form.json", SCHEMA));
            assertThat(plugin.documentation()).containsOnly(entry("README.md", "# My policy"));
            assertThat(plugin.icon()).isEqualTo("data:image/png;base64," + Base64.getEncoder().encodeToString(PNG));
            assertThat(plugin.checksum()).hasSize(64).matches("[0-9a-f]+");
        }

        @Test
        void should_read_a_bare_jar_plugin() {
            byte[] jar = archive(
                ordered(
                    "io/acme/MyResource.class",
                    "not loaded",
                    "plugin.properties",
                    manifest(Map.of("type", "resource", "id", "my-resource", "icon", "icon.png")),
                    "schemas/schema-form.json",
                    SCHEMA,
                    "icon.png",
                    PNG
                )
            );

            PluginArchive plugin = reader.read(new ByteArrayInputStream(jar));

            assertThat(plugin.type()).isEqualTo(PluginArchive.Type.RESOURCE);
            assertThat(plugin.pluginId()).isEqualTo("my-resource");
            assertThat(plugin.schemas()).containsOnlyKeys("schema-form.json");
            assertThat(plugin.icon()).startsWith("data:image/png;base64,");
            assertThat(plugin.documentation()).isEmpty();
            assertThat(plugin.category()).isNull();
        }

        @Test
        void should_fall_back_to_the_jar_for_schemas_docs_and_icon() {
            byte[] jar = archive(
                ordered(
                    "plugin.properties",
                    manifest(Map.of("icon", "logo.jpg")),
                    "schemas/schema-form.json",
                    SCHEMA,
                    "docs/README.md",
                    "inside jar",
                    "logo.jpg",
                    JPEG
                )
            );
            byte[] zip = archive(Map.of("my-policy.jar", jar));

            PluginArchive plugin = reader.read(new ByteArrayInputStream(zip));

            assertThat(plugin.schemas()).containsOnly(entry("schema-form.json", SCHEMA));
            assertThat(plugin.documentation()).containsOnly(entry("README.md", "inside jar"));
            assertThat(plugin.icon()).startsWith("data:image/jpeg;base64,");
        }

        @Test
        void should_prefer_zip_root_files_over_the_jar() {
            byte[] jar = archive(ordered("plugin.properties", manifest(Map.of()), "docs/README.md", "inside jar"));
            byte[] zip = archive(ordered("my-policy.jar", jar, "docs/README.md", "at zip root"));

            PluginArchive plugin = reader.read(new ByteArrayInputStream(zip));

            assertThat(plugin.documentation()).containsOnly(entry("README.md", "at zip root"));
        }

        @Test
        void should_key_nested_schemas_by_their_path_under_schemas() {
            String displaySchema = "{\"type\":\"object\"}";
            byte[] jar = archive(Map.of("plugin.properties", manifest(Map.of())));
            byte[] zip = archive(
                ordered(
                    "my-policy.jar",
                    jar,
                    "schemas/schema-form.json",
                    SCHEMA,
                    "schemas/display-gv-schema-form/schema-form.json",
                    displaySchema
                )
            );

            PluginArchive plugin = reader.read(new ByteArrayInputStream(zip));

            assertThat(plugin.schemas()).containsOnly(
                entry("schema-form.json", SCHEMA),
                entry("display-gv-schema-form/schema-form.json", displaySchema)
            );
        }

        @ParameterizedTest
        @ValueSource(
            strings = {
                "^[a-z0-9-]+$",
                "^(abc)+$",
                "^\\d{3}-\\d{4}$",
                "^[(+)]+$",
                "^\\(a+\\)+$",
                "^(a?b)+$",
                "^(https?://)?[^/]+$",
                "^(?:-?[a-z]){1,8}$",
                "^(?<word>\\p{L}{2,})$",
                "(?i)^abc$",
                "^\\Q(a?){9}\\E$",
                "^\\d+(\\.\\d+)+$",
                "^(a+)+$",
            }
        )
        void should_accept_a_schema_pattern_that_compiles(String pattern) {
            String schema = "{\"type\":\"object\",\"properties\":{\"name\":{\"type\":\"string\",\"pattern\":" + json(pattern) + "}}}";
            byte[] jar = archive(ordered("plugin.properties", manifest(Map.of()), "schemas/schema-form.json", schema));

            assertThat(reader.read(new ByteArrayInputStream(jar)).schemas()).containsKey("schema-form.json");
        }

        @ParameterizedTest
        @ValueSource(strings = { "\"$ref\":\"#/definitions/name\"", "\"$schema\":\"http://json-schema.org/draft-07/schema#\"" })
        void should_accept_a_local_ref_and_a_standard_meta_schema(String keyword) {
            String schema = "{" + keyword + ",\"definitions\":{\"name\":{\"type\":\"string\"}}}";
            byte[] jar = archive(ordered("plugin.properties", manifest(Map.of()), "schemas/schema-form.json", schema));

            assertThat(reader.read(new ByteArrayInputStream(jar)).schemas()).containsKey("schema-form.json");
        }

        @Test
        void should_inline_a_reference_to_another_schema_of_the_archive() {
            String main =
                "{\"type\":\"object\",\"properties\":{\"ssl\":{\"$ref\":\"schema-form-ssl.json#/gioExternalDefinitions/sslOptions\",\"title\":\"SSL\"}}}";
            String ssl =
                "{\"gioExternalDefinitions\":{\"sslOptions\":{\"type\":\"object\",\"properties\":{\"trustAll\":{\"$ref\":\"#/definitions/flag\"}}}},\"definitions\":{\"flag\":{\"type\":\"boolean\"}}}";
            byte[] jar = archive(
                ordered("plugin.properties", manifest(Map.of()), "schemas/schema-form.json", main, "schemas/schema-form-ssl.json", ssl)
            );

            PluginArchive plugin = reader.read(new ByteArrayInputStream(jar));

            assertThat(tree(plugin.schemas().get("schema-form.json"))).isEqualTo(
                tree(
                    "{\"type\":\"object\",\"properties\":{\"ssl\":{\"type\":\"object\",\"properties\":{\"trustAll\":{\"type\":\"boolean\"}},\"title\":\"SSL\"}}}"
                )
            );
            assertThat(tree(plugin.schemas().get("schema-form-ssl.json"))).isEqualTo(
                tree(
                    "{\"gioExternalDefinitions\":{\"sslOptions\":{\"type\":\"object\",\"properties\":{\"trustAll\":{\"$ref\":\"#/definitions/flag\"}}}},\"definitions\":{\"flag\":{\"type\":\"boolean\"}}}"
                )
            );
        }

        @Test
        void should_resolve_a_reference_from_the_directory_of_the_referring_schema() {
            String display = "{\"$ref\":\"common.json\"}";
            String common = "{\"type\":\"string\"}";
            byte[] jar = archive(
                ordered(
                    "plugin.properties",
                    manifest(Map.of()),
                    "schemas/display-gv-schema-form/schema-form.json",
                    display,
                    "schemas/display-gv-schema-form/common.json",
                    common
                )
            );

            PluginArchive plugin = reader.read(new ByteArrayInputStream(jar));

            assertThat(tree(plugin.schemas().get("display-gv-schema-form/schema-form.json"))).isEqualTo(tree(common));
        }

        @ParameterizedTest
        @ValueSource(
            strings = {
                "{\"type\":\"object\",\"properties\":{\"children\":{\"type\":\"array\",\"items\":{\"$ref\":\"#\"}}}}",
                "{\"type\":\"object\",\"properties\":{\"next\":{\"$ref\":\"#\"}}}",
                "{\"definitions\":{\"node\":{\"properties\":{\"kids\":{\"items\":{\"$ref\":\"#/definitions/node\"}}}}},\"$ref\":\"#/definitions/node\"}",
            }
        )
        void should_accept_a_recursive_schema_that_goes_deeper_into_the_configuration(String schema) {
            byte[] jar = archive(ordered("plugin.properties", manifest(Map.of()), "schemas/schema-form.json", schema));

            assertThat(reader.read(new ByteArrayInputStream(jar)).schemas()).containsKey("schema-form.json");
        }

        @Test
        void should_accept_an_id_on_the_root_and_properties_named_after_identifiers() {
            String schema =
                "{\"$id\":\"urn:root\",\"type\":\"object\",\"properties\":{\"$id\":{\"type\":\"string\"},\"$anchor\":{\"type\":\"string\"}}}";
            byte[] jar = archive(ordered("plugin.properties", manifest(Map.of()), "schemas/schema-form.json", schema));

            assertThat(reader.read(new ByteArrayInputStream(jar)).schemas()).containsKey("schema-form.json");
        }

        @Test
        void should_accept_a_property_named_ref() {
            String schema = "{\"type\":\"object\",\"properties\":{\"$ref\":{\"type\":\"string\"}}}";
            byte[] jar = archive(ordered("plugin.properties", manifest(Map.of()), "schemas/schema-form.json", schema));

            assertThat(reader.read(new ByteArrayInputStream(jar)).schemas()).containsKey("schema-form.json");
        }

        @ParameterizedTest
        @ValueSource(strings = { "icon.svg", "icon.gif" })
        void should_keep_the_plugin_without_its_icon_when_the_icon_is_not_png_or_jpeg(String icon) {
            byte[] jar = archive(ordered("plugin.properties", manifest(Map.of("icon", icon)), icon, SVG));

            PluginArchive plugin = reader.read(new ByteArrayInputStream(jar));

            assertThat(plugin.pluginId()).isEqualTo("my-policy");
            assertThat(plugin.icon()).isNull();
        }

        @Test
        void should_accept_a_property_named_pattern() {
            String schema = "{\"type\":\"object\",\"properties\":{\"pattern\":{\"type\":\"string\"}}}";
            byte[] jar = archive(ordered("plugin.properties", manifest(Map.of()), "schemas/schema-form.json", schema));

            assertThat(reader.read(new ByteArrayInputStream(jar)).schemas()).containsKey("schema-form.json");
        }

        @Test
        void should_ignore_the_class_key() {
            byte[] jar = archive(Map.of("plugin.properties", manifest(Map.of("class", "io.acme.DoesNotExist"))));

            PluginArchive plugin = reader.read(new ByteArrayInputStream(jar));

            assertThat(plugin.properties()).doesNotContainKey("class");
        }

        @Test
        void should_compute_a_stable_checksum_of_the_archive() {
            byte[] jar = archive(Map.of("plugin.properties", manifest(Map.of())));
            byte[] otherJar = archive(Map.of("plugin.properties", manifest(Map.of("version", "2.0.0"))));

            String first = reader.read(new ByteArrayInputStream(jar)).checksum();
            String second = reader.read(new ByteArrayInputStream(jar)).checksum();
            String other = reader.read(new ByteArrayInputStream(otherJar)).checksum();

            assertThat(first).isEqualTo(second).isNotEqualTo(other);
        }

        @Test
        void should_ignore_path_traversal_and_absolute_entries() {
            byte[] jar = archive(
                ordered(
                    "plugin.properties",
                    manifest(Map.of()),
                    "../schemas/evil.json",
                    "not json",
                    "schemas/../../evil.json",
                    "not json",
                    "/schemas/abs.json",
                    "not json",
                    "docs/../README.md",
                    "evil"
                )
            );

            PluginArchive plugin = reader.read(new ByteArrayInputStream(jar));

            assertThat(plugin.schemas()).isEmpty();
            assertThat(plugin.documentation()).isEmpty();
        }
    }

    @Nested
    class Invalid_archives {

        @Test
        void should_reject_a_zip_without_plugin_properties() {
            byte[] zip = archive(Map.of("my-policy.jar", archive(Map.of("Foo.class", "x")), "schemas/schema-form.json", SCHEMA));

            assertInvalid(zip, "plugin.properties");
        }

        @Test
        void should_reject_an_archive_that_is_not_a_zip() {
            assertInvalid("definitely not a zip".getBytes(StandardCharsets.UTF_8), "plugin.properties");
        }

        @Test
        void should_reject_a_zip_with_several_root_jars() {
            byte[] jar = archive(Map.of("plugin.properties", manifest(Map.of())));
            byte[] zip = archive(Map.of("a.jar", jar, "b.jar", jar));

            assertInvalid(zip, "jar");
        }

        @Test
        void should_reject_a_missing_required_key() {
            Map<String, String> manifest = new LinkedHashMap<>(defaultManifest());
            manifest.remove("version");

            assertInvalid(archive(Map.of("plugin.properties", toProperties(manifest))), "version");
        }

        @Test
        void should_reject_an_unsupported_type() {
            assertInvalid(archive(Map.of("plugin.properties", manifest(Map.of("type", "endpoint-connector")))), "type");
        }

        @Test
        void should_reject_an_invalid_id() {
            assertInvalid(archive(Map.of("plugin.properties", manifest(Map.of("id", "../My Policy")))), "id");
        }

        @Test
        void should_reject_a_schema_that_is_not_json() {
            byte[] jar = archive(ordered("plugin.properties", manifest(Map.of()), "schemas/schema-form.json", "{not json"));

            assertInvalid(jar, "schema-form.json");
        }

        @Test
        void should_reject_a_schema_that_is_not_a_json_object() {
            byte[] jar = archive(ordered("plugin.properties", manifest(Map.of()), "schemas/schema-form.json", "[1, 2]"));

            assertInvalid(jar, "schema-form.json");
        }

        @Test
        void should_reject_an_icon_whose_content_is_not_the_image_its_name_says() {
            byte[] jar = archive(ordered("plugin.properties", manifest(Map.of("icon", "icon.png")), "icon.png", SVG));

            assertInvalid(jar, "icon.png");
        }

        @ParameterizedTest
        @ValueSource(
            strings = {
                "http://169.254.169.254/latest/meta-data/",
                "file:///etc/passwd",
                "classpath:schema.json",
                "missing.json#/a",
                "//host/other.json",
                "../other.json",
                "other.json#anchor",
            }
        )
        void should_reject_a_ref_that_is_neither_local_nor_another_schema_of_the_archive(String ref) {
            String schema = "{\"type\":\"object\",\"properties\":{\"name\":{\"$ref\":" + json(ref) + "}}}";
            byte[] jar = archive(
                ordered("plugin.properties", manifest(Map.of()), "schemas/schema-form.json", schema, "schemas/other.json", "{}")
            );

            assertInvalid(jar, "$ref");
        }

        @ParameterizedTest
        @ValueSource(
            strings = {
                "{\"type\":\"object\",\"properties\":{\"v\":{\"$id\":\"urn:x\",\"$ref\":\"#\"}}}",
                "{\"type\":\"object\",\"properties\":{\"v\":{\"$id\":\"urn:x\",\"allOf\":[{\"$ref\":\"#\"}]}}}",
                "{\"type\":\"object\",\"properties\":{\"v\":{\"$anchor\":\"here\"}}}",
                "{\"type\":\"object\",\"properties\":{\"v\":{\"$dynamicAnchor\":\"here\"}}}",
                "{\"type\":\"object\",\"definitions\":{\"unused\":{\"$id\":\"urn:y\"}}}",
            }
        )
        void should_reject_an_identifier_below_the_schema_root(String schema) {
            byte[] jar = archive(ordered("plugin.properties", manifest(Map.of()), "schemas/schema-form.json", schema));

            assertInvalid(jar, "below its root");
        }

        @ParameterizedTest
        @ValueSource(
            strings = {
                "{\"$ref\":\"#\"}",
                "{\"type\":\"object\",\"properties\":{\"v\":{\"$ref\":\"#/properties/v\"}}}",
                "{\"definitions\":{\"a\":{\"$ref\":\"#/definitions/b\"},\"b\":{\"$ref\":\"#/definitions/a\"}}}",
                "{\"type\":\"object\",\"allOf\":[{\"$ref\":\"#\"}]}",
                "{\"definitions\":{\"a\":{\"anyOf\":[{\"not\":{\"$ref\":\"#/definitions/a\"}}]}}}",
            }
        )
        void should_reject_a_local_ref_cycle_that_never_goes_deeper_into_the_configuration(String schema) {
            byte[] jar = archive(ordered("plugin.properties", manifest(Map.of()), "schemas/schema-form.json", schema));

            assertInvalid(jar, "circular");
        }

        @Test
        void should_reject_a_long_chain_of_local_refs() {
            StringBuilder definitions = new StringBuilder();
            for (int i = 0; i < 5_000; i++) {
                definitions.append("\"d").append(i).append("\":{\"$ref\":\"#/definitions/d").append(i + 1).append("\"},");
            }
            definitions.append("\"d5000\":{\"type\":\"string\"}");
            String schema = "{\"definitions\":{" + definitions + "},\"$ref\":\"#/definitions/d0\"}";
            byte[] jar = archive(ordered("plugin.properties", manifest(Map.of()), "schemas/schema-form.json", schema));

            assertInvalid(jar, "chains more than");
        }

        @Test
        void should_reject_a_local_ref_to_a_missing_pointer() {
            String schema = "{\"properties\":{\"v\":{\"$ref\":\"#/definitions/missing\"}}}";
            byte[] jar = archive(ordered("plugin.properties", manifest(Map.of()), "schemas/schema-form.json", schema));

            assertInvalid(jar, "$ref");
        }

        @ParameterizedTest
        @ValueSource(
            strings = {
                "{\"$dynamicRef\":\"\"}",
                "{\"properties\":{\"v\":{\"$recursiveRef\":\"\"}}}",
                "{\"properties\":{\"v\":{\"$dynamicRef\":\"other.json#/definitions/a\"}}}",
            }
        )
        void should_reject_a_dynamic_or_recursive_ref_outside_the_schema(String schema) {
            byte[] jar = archive(ordered("plugin.properties", manifest(Map.of()), "schemas/schema-form.json", schema));

            assertInvalid(jar, "only '#...' references are allowed");
        }

        @Test
        void should_reject_a_ref_to_a_missing_pointer_of_another_schema() {
            String schema = "{\"$ref\":\"other.json#/definitions/missing\"}";
            byte[] jar = archive(
                ordered("plugin.properties", manifest(Map.of()), "schemas/schema-form.json", schema, "schemas/other.json", "{}")
            );

            assertInvalid(jar, "$ref");
        }

        @Test
        void should_reject_circular_references_between_schemas() {
            byte[] jar = archive(
                ordered(
                    "plugin.properties",
                    manifest(Map.of()),
                    "schemas/a.json",
                    "{\"properties\":{\"b\":{\"$ref\":\"b.json\"}}}",
                    "schemas/b.json",
                    "{\"properties\":{\"a\":{\"$ref\":\"a.json\"}}}"
                )
            );

            assertInvalid(jar, "circular");
        }

        @Test
        void should_reject_references_that_expand_beyond_the_inlining_budget() {
            StringBuilder doubling = new StringBuilder("{\"definitions\":{\"d0\":{\"type\":\"string\"}");
            for (int i = 1; i <= 30; i++) {
                doubling.append(",\"d").append(i).append("\":{\"allOf\":[{\"$ref\":\"#/definitions/d").append(i - 1);
                doubling.append("\"},{\"$ref\":\"#/definitions/d").append(i - 1).append("\"}]}");
            }
            doubling.append("}}");
            String main = "{\"$ref\":\"bomb.json#/definitions/d30\"}";
            byte[] jar = archive(
                ordered("plugin.properties", manifest(Map.of()), "schemas/schema-form.json", main, "schemas/bomb.json", doubling.toString())
            );

            assertInvalid(jar, "$ref");
        }

        @Test
        void should_reject_a_meta_schema_outside_json_schema_org() {
            String schema = "{\"$schema\":\"http://internal.example/meta.json\",\"type\":\"object\"}";
            byte[] jar = archive(ordered("plugin.properties", manifest(Map.of()), "schemas/schema-form.json", schema));

            assertInvalid(jar, "$schema");
        }

        @Test
        void should_reject_a_pattern_properties_key_that_does_not_compile() {
            String schema = "{\"type\":\"object\",\"patternProperties\":{\"(a\":{\"type\":\"string\"}}}";
            byte[] jar = archive(ordered("plugin.properties", manifest(Map.of()), "schemas/schema-form.json", schema));

            assertInvalid(jar, "does not compile");
        }

        @Test
        void should_reject_a_pattern_that_does_not_compile_or_is_too_long() {
            String invalid = "{\"type\":\"string\",\"pattern\":\"(a\"}";
            String tooLong = "{\"type\":\"string\",\"pattern\":\"" + "a".repeat(513) + "\"}";

            assertInvalid(archive(ordered("plugin.properties", manifest(Map.of()), "schemas/schema-form.json", invalid)), "pattern");
            assertInvalid(archive(ordered("plugin.properties", manifest(Map.of()), "schemas/schema-form.json", tooLong)), "pattern");
        }

        @ParameterizedTest
        @CsvSource({ "id, 129", "name, 257", "version, 65", "description, 1025", "category, 65", "feature, 129" })
        void should_reject_a_manifest_value_longer_than_its_column(String key, int length) {
            String value = key.equals("id") ? "a".repeat(length) : "x".repeat(length);

            assertInvalid(archive(Map.of("plugin.properties", manifest(Map.of(key, value)))), key);
        }

        @Test
        void should_reject_a_declared_icon_that_is_missing() {
            assertInvalid(archive(Map.of("plugin.properties", manifest(Map.of("icon", "icon.png")))), "icon.png");
        }

        @Test
        void should_reject_a_declared_schema_that_is_missing() {
            assertInvalid(archive(Map.of("plugin.properties", manifest(Map.of("schema", "schema-form.json")))), "schema-form.json");
        }

        @Test
        void should_reject_a_declared_documentation_that_is_missing() {
            assertInvalid(archive(Map.of("plugin.properties", manifest(Map.of("documentation", "README.md")))), "README.md");
        }

        @Test
        void should_reject_an_oversized_schema_entry() {
            String bigSchema = "{\"description\":\"" + "a".repeat(1024 * 1024) + "\"}";
            byte[] jar = archive(ordered("plugin.properties", manifest(Map.of()), "schemas/schema-form.json", bigSchema));

            assertInvalid(jar, "schemas/schema-form.json");
        }

        @Test
        void should_reject_an_oversized_upload() {
            var limitedReader = new PluginArchiveReaderDomainService(Limits.DEFAULT.withMaxUploadBytes(1024));
            byte[] jar = archive(ordered("plugin.properties", manifest(Map.of()), "docs/README.md", randomText(4096)));

            assertThatThrownBy(() -> limitedReader.read(new ByteArrayInputStream(jar)))
                .isInstanceOf(InvalidPluginArchiveException.class)
                .hasMessageContaining("size");
        }

        @Test
        void should_reject_schemas_and_documentation_larger_than_the_retained_budget() {
            var limitedReader = new PluginArchiveReaderDomainService(Limits.DEFAULT.withMaxRetainedBytes(1024));
            byte[] jar = archive(
                ordered(
                    "plugin.properties",
                    manifest(Map.of()),
                    "schemas/schema-form.json",
                    "{\"description\":\"" + "a".repeat(600) + "\"}",
                    "docs/README.md",
                    "b".repeat(600)
                )
            );

            assertThatThrownBy(() -> limitedReader.read(new ByteArrayInputStream(jar)))
                .isInstanceOf(InvalidPluginArchiveException.class)
                .hasMessageContaining("total size");
        }

        @Test
        void should_reject_a_decompression_bomb_in_an_unread_entry() {
            var limitedReader = new PluginArchiveReaderDomainService(Limits.DEFAULT.withMaxTotalUncompressedBytes(1024 * 1024));
            byte[] jar = archive(ordered("plugin.properties", manifest(Map.of()), "lib/bomb.bin", "\0".repeat(4 * 1024 * 1024)));

            assertThat(jar.length).isLessThan(64 * 1024);
            assertThatThrownBy(() -> limitedReader.read(new ByteArrayInputStream(jar)))
                .isInstanceOf(InvalidPluginArchiveException.class)
                .hasMessageContaining("uncompressed");
        }

        @Test
        void should_reject_too_many_entries() {
            var limitedReader = new PluginArchiveReaderDomainService(Limits.DEFAULT.withMaxEntries(3));
            byte[] jar = archive(ordered("plugin.properties", manifest(Map.of()), "a", "a", "b", "b", "c", "c"));

            assertThatThrownBy(() -> limitedReader.read(new ByteArrayInputStream(jar)))
                .isInstanceOf(InvalidPluginArchiveException.class)
                .hasMessageContaining("entries");
        }

        private void assertInvalid(byte[] archive, String messagePart) {
            assertThatThrownBy(() -> reader.read(new ByteArrayInputStream(archive)))
                .isInstanceOf(InvalidPluginArchiveException.class)
                .isInstanceOf(ValidationDomainException.class)
                .hasMessageContaining(messagePart);
        }
    }

    private static JsonNode tree(String document) {
        try {
            return new ObjectMapper().readTree(document);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static String json(String value) {
        return "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    private static Map<String, String> defaultManifest() {
        Map<String, String> manifest = new LinkedHashMap<>();
        manifest.put("id", "my-policy");
        manifest.put("name", "My policy");
        manifest.put("version", "1.0.0");
        manifest.put("description", "Does things");
        manifest.put("class", "io.acme.MyPolicy");
        manifest.put("type", "policy");
        return manifest;
    }

    private static String manifest(Map<String, String> overrides) {
        Map<String, String> manifest = defaultManifest();
        manifest.putAll(overrides);
        return toProperties(manifest);
    }

    private static String toProperties(Map<String, String> manifest) {
        StringBuilder sb = new StringBuilder();
        manifest.forEach((k, v) -> sb.append(k).append('=').append(v).append('\n'));
        return sb.toString();
    }

    private static String randomText(int length) {
        var random = new Random(42);
        StringBuilder sb = new StringBuilder(length);
        for (int i = 0; i < length; i++) {
            sb.append((char) ('a' + random.nextInt(26)));
        }
        return sb.toString();
    }

    /** Alternating name/content pairs, kept in order; content is a String or a byte[]. */
    private static Map<String, Object> ordered(Object... nameAndContent) {
        Map<String, Object> entries = new LinkedHashMap<>();
        for (int i = 0; i < nameAndContent.length; i += 2) {
            entries.put((String) nameAndContent[i], nameAndContent[i + 1]);
        }
        return entries;
    }

    private static byte[] archive(Map<String, ?> entries) {
        try (var bytes = new ByteArrayOutputStream(); var zip = new ZipOutputStream(bytes)) {
            for (var e : entries.entrySet()) {
                zip.putNextEntry(new ZipEntry(e.getKey()));
                zip.write(e.getValue() instanceof byte[] b ? b : ((String) e.getValue()).getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
            zip.finish();
            return bytes.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
