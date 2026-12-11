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

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class CustomPluginTest {

    @Nested
    class Schema {

        @Test
        void should_return_the_schema_the_manifest_names() {
            var plugin = aPlugin(Map.of("schema", "named.json"), Map.of("a-first.json", "{\"a\":1}", "named.json", "{\"named\":1}"));

            assertThat(plugin.schema()).contains("{\"named\":1}");
        }

        @Test
        void should_return_the_schema_the_manifest_names_with_the_schemas_directory() {
            var plugin = aPlugin(
                Map.of("schema", "schemas/named.json", "llm_proxy.schema", "schemas/llm.json"),
                Map.of("a-first.json", "{\"a\":1}", "named.json", "{\"named\":1}", "llm.json", "{\"llm\":1}")
            );

            assertThat(plugin.schema()).contains("{\"named\":1}");
            assertThat(plugin.schemaNamedByProperty("llm_proxy.schema")).contains("{\"llm\":1}");
        }

        @Test
        void should_return_the_first_root_schema_when_the_manifest_names_none() {
            var plugin = aPlugin(
                Map.of(),
                Map.of("display-gv-schema-form/a.json", "{\"sub\":1}", "schema-form.json", "{\"root\":1}", "z.json", "{\"z\":1}")
            );

            assertThat(plugin.schema()).contains("{\"root\":1}");
        }

        @Test
        void should_return_nothing_without_schemas() {
            assertThat(aPlugin(Map.of(), Map.of()).schema()).isEmpty();
        }

        @Test
        void should_return_the_first_schema_of_a_sub_folder() {
            var plugin = aPlugin(
                Map.of(),
                Map.of("schema-form.json", "{\"root\":1}", "display-gv-schema-form/schema-form.json", "{\"gv\":1}")
            );

            assertThat(plugin.schemaInSubFolder("display-gv-schema-form")).contains("{\"gv\":1}");
            assertThat(plugin.schemaInSubFolder("unknown")).isEmpty();
        }

        @Test
        void should_return_the_schema_a_property_names() {
            var plugin = aPlugin(
                Map.of("llm_proxy.schema", "llm.json"),
                Map.of("schema-form.json", "{\"root\":1}", "llm.json", "{\"llm\":1}")
            );

            assertThat(plugin.schemaNamedByProperty("llm_proxy.schema")).contains("{\"llm\":1}");
            assertThat(plugin.schemaNamedByProperty("http_proxy.schema")).isEmpty();
        }
    }

    @Nested
    class Documentation {

        @Test
        void should_return_the_documentation_the_manifest_names() {
            var plugin = aPluginWithDocs(Map.of("documentation", "named.adoc"), Map.of("a.md", "first", "named.adoc", "named"));

            assertThat(plugin.documentation()).contains(new CustomPlugin.Document("named.adoc", "named"));
        }

        @Test
        void should_return_the_documentation_the_manifest_names_with_the_docs_directory() {
            var plugin = aPluginWithDocs(Map.of("documentation", "docs/named.adoc"), Map.of("a.md", "first", "named.adoc", "named"));

            assertThat(plugin.documentation()).contains(new CustomPlugin.Document("named.adoc", "named"));
        }

        @Test
        void should_return_the_first_documentation_when_the_manifest_names_none() {
            var plugin = aPluginWithDocs(Map.of(), Map.of("b.md", "second", "a.md", "first"));

            assertThat(plugin.documentation()).contains(new CustomPlugin.Document("a.md", "first"));
        }

        @Test
        void should_return_the_documentation_a_property_names_or_fall_back() {
            var plugin = aPluginWithDocs(Map.of("llm_proxy.documentation", "llm.md"), Map.of("a.md", "first", "llm.md", "llm"));

            assertThat(plugin.documentationNamedByProperty("llm_proxy.documentation")).contains(new CustomPlugin.Document("llm.md", "llm"));
            assertThat(plugin.documentationNamedByProperty("http_proxy.documentation")).contains(
                new CustomPlugin.Document("a.md", "first")
            );
        }

        @Test
        void should_report_the_file_extension() {
            assertThat(new CustomPlugin.Document("README.MD", "x").extension()).isEqualTo("md");
            assertThat(new CustomPlugin.Document("README", "x").extension()).isEmpty();
        }
    }

    private static CustomPlugin aPlugin(Map<String, String> properties, Map<String, String> schemas) {
        return CustomPlugin.builder().pluginId("my-plugin").properties(properties).schemas(schemas).documentation(Map.of()).build();
    }

    private static CustomPlugin aPluginWithDocs(Map<String, String> properties, Map<String, String> documentation) {
        return CustomPlugin.builder().pluginId("my-plugin").properties(properties).schemas(Map.of()).documentation(documentation).build();
    }
}
