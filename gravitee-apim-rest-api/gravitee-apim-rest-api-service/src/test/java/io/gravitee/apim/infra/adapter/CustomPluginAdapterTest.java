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
package io.gravitee.apim.infra.adapter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.gravitee.apim.core.plugin.model.CustomPlugin;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Date;
import java.util.Map;
import org.junit.jupiter.api.Test;

class CustomPluginAdapterTest {

    private static final Instant CREATED = Instant.parse("2026-01-02T03:04:05Z");
    private static final Instant UPDATED = Instant.parse("2026-02-03T04:05:06Z");

    @Test
    void should_round_trip_a_plugin_through_the_repository_model() {
        var plugin = CustomPlugin.builder()
            .id("cp-1")
            .organizationId("DEFAULT")
            .type(CustomPlugin.Type.POLICY)
            .pluginId("my-policy")
            .name("My policy")
            .version("1.0.0")
            .description("A policy")
            .category("security")
            .feature("apim-custom")
            .properties(Map.of("http_proxy", "REQUEST", "schema", "schema-form.json"))
            .schemas(Map.of("schema-form.json", "{\"type\":\"object\"}", "display-gv-schema-form/schema-form.json", "{}"))
            .documentation(Map.of("README.md", "# Doc"))
            .icon("data:image/png;base64,AAAA")
            .checksum("abcd")
            .createdBy("admin")
            .createdAt(CREATED.atZone(ZoneId.systemDefault()))
            .updatedAt(UPDATED.atZone(ZoneId.systemDefault()))
            .build();

        var stored = CustomPluginAdapter.INSTANCE.toRepository(plugin);

        assertThat(stored.getType()).isEqualTo(io.gravitee.repository.management.model.CustomPlugin.Type.POLICY);
        assertThat(stored.getCreatedAt()).isEqualTo(Date.from(CREATED));
        assertThat(stored.getDefinition()).contains("\"http_proxy\":\"REQUEST\"").contains("README.md");
        assertThat(CustomPluginAdapter.INSTANCE.toEntity(stored)).usingRecursiveComparison().isEqualTo(plugin);
    }

    @Test
    void should_read_an_empty_definition_as_empty_maps() {
        var stored = io.gravitee.repository.management.model.CustomPlugin.builder().id("cp-1").definition("{}").build();

        var plugin = CustomPluginAdapter.INSTANCE.toEntity(stored);

        assertThat(plugin.getProperties()).isEmpty();
        assertThat(plugin.getSchemas()).isEmpty();
        assertThat(plugin.getDocumentation()).isEmpty();
    }

    @Test
    void should_fail_on_an_unreadable_definition() {
        var stored = io.gravitee.repository.management.model.CustomPlugin.builder().id("cp-1").definition("not json").build();

        assertThatThrownBy(() -> CustomPluginAdapter.INSTANCE.toEntity(stored))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("cp-1");
    }
}
