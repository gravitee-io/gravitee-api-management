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
package io.gravitee.repository.management;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.gravitee.repository.exceptions.DuplicateKeyException;
import io.gravitee.repository.management.model.CustomPlugin;
import java.util.Date;
import org.junit.jupiter.api.Test;

public class CustomPluginRepositoryTest extends AbstractManagementRepositoryTest {

    @Override
    protected String getTestCasesPath() {
        return "/data/custom-plugin-tests/";
    }

    @Test
    public void should_list_the_plugins_of_one_organization_and_type_ordered_by_plugin_id() throws Exception {
        var plugins = customPluginRepository.findByOrganizationIdAndType("DEFAULT", CustomPlugin.Type.POLICY);

        assertThat(plugins).extracting(CustomPlugin::getPluginId).containsExactly("another-policy", "my-header-policy");
    }

    @Test
    public void should_list_nothing_for_an_organization_without_plugins() throws Exception {
        assertThat(customPluginRepository.findByOrganizationIdAndType("UNKNOWN_ORG", CustomPlugin.Type.POLICY)).isEmpty();
    }

    @Test
    public void should_find_a_plugin_by_organization_type_and_plugin_id_with_every_field() throws Exception {
        var found = customPluginRepository.findByOrganizationIdAndTypeAndPluginId("DEFAULT", CustomPlugin.Type.POLICY, "my-header-policy");

        assertThat(found).hasValueSatisfying(plugin -> {
            assertThat(plugin.getId()).isEqualTo("cp-1");
            assertThat(plugin.getOrganizationId()).isEqualTo("DEFAULT");
            assertThat(plugin.getType()).isEqualTo(CustomPlugin.Type.POLICY);
            assertThat(plugin.getName()).isEqualTo("My header policy");
            assertThat(plugin.getVersion()).isEqualTo("1.2.0");
            assertThat(plugin.getDescription()).isEqualTo("Adds a header");
            assertThat(plugin.getCategory()).isEqualTo("transformation");
            assertThat(plugin.getFeature()).isEqualTo("apim-custom-feature");
            assertThat(plugin.getDefinition()).isEqualTo("{\"properties\":{\"http_proxy\":\"REQUEST\"}}");
            assertThat(plugin.getIcon()).isEqualTo("data:image/svg+xml;base64,PHN2Zy8+");
            assertThat(plugin.getChecksum()).isEqualTo("abc123");
            assertThat(plugin.getCreatedBy()).isEqualTo("admin");
            assertThat(plugin.getCreatedAt()).isEqualTo(new Date(1000000000000L));
            assertThat(plugin.getUpdatedAt()).isEqualTo(new Date(1111111111111L));
        });
    }

    @Test
    public void should_not_find_a_plugin_of_another_type_or_organization() throws Exception {
        assertThat(
            customPluginRepository.findByOrganizationIdAndTypeAndPluginId("DEFAULT", CustomPlugin.Type.RESOURCE, "my-header-policy")
        ).isEmpty();
        assertThat(customPluginRepository.findByOrganizationIdAndTypeAndPluginId("OTHER_ORG", CustomPlugin.Type.POLICY, "my-header-policy"))
            .get()
            .extracting(CustomPlugin::getId)
            .isEqualTo("cp-4");
    }

    @Test
    public void should_create_a_plugin() throws Exception {
        var plugin = aPlugin("cp-new", "DEFAULT", CustomPlugin.Type.RESOURCE, "new-resource");

        var created = customPluginRepository.create(plugin);

        assertThat(created).usingRecursiveComparison().isEqualTo(plugin);
        assertThat(customPluginRepository.findById("cp-new")).get().usingRecursiveComparison().isEqualTo(plugin);
    }

    @Test
    public void should_refuse_a_second_plugin_with_the_same_type_and_plugin_id_in_an_organization() {
        var duplicate = aPlugin("cp-duplicate", "DEFAULT", CustomPlugin.Type.POLICY, "my-header-policy");

        assertThatThrownBy(() -> customPluginRepository.create(duplicate)).isInstanceOf(DuplicateKeyException.class);
    }

    @Test
    public void should_accept_the_same_plugin_id_for_another_type() throws Exception {
        customPluginRepository.create(aPlugin("cp-other-type", "DEFAULT", CustomPlugin.Type.RESOURCE, "my-header-policy"));

        assertThat(
            customPluginRepository.findByOrganizationIdAndTypeAndPluginId("DEFAULT", CustomPlugin.Type.RESOURCE, "my-header-policy")
        ).isPresent();
    }

    @Test
    public void should_update_a_plugin() throws Exception {
        var existing = customPluginRepository.findById("cp-3").orElseThrow();
        var edited = existing.toBuilder().version("2.1.0").definition("{\"schemas\":{}}").updatedAt(new Date(1200000000000L)).build();

        var updated = customPluginRepository.update(edited);

        assertThat(updated).usingRecursiveComparison().isEqualTo(edited);
        assertThat(customPluginRepository.findById("cp-3")).get().usingRecursiveComparison().isEqualTo(edited);
    }

    @Test
    public void should_fail_to_update_a_plugin_that_does_not_exist() {
        var missing = aPlugin("cp-missing", "DEFAULT", CustomPlugin.Type.POLICY, "missing");

        assertThatThrownBy(() -> customPluginRepository.update(missing)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    public void should_delete_a_plugin() throws Exception {
        customPluginRepository.delete("cp-2");

        assertThat(customPluginRepository.findById("cp-2")).isEmpty();
        assertThat(customPluginRepository.findByOrganizationIdAndType("DEFAULT", CustomPlugin.Type.POLICY)).hasSize(1);
    }

    @Test
    public void should_delete_every_plugin_of_one_organization_only() throws Exception {
        customPluginRepository.deleteByOrganizationId("DEFAULT");

        assertThat(customPluginRepository.findByOrganizationIdAndType("DEFAULT", CustomPlugin.Type.POLICY)).isEmpty();
        assertThat(customPluginRepository.findByOrganizationIdAndType("DEFAULT", CustomPlugin.Type.RESOURCE)).isEmpty();
        assertThat(customPluginRepository.findByOrganizationIdAndType("OTHER_ORG", CustomPlugin.Type.POLICY)).hasSize(1);
    }

    private static CustomPlugin aPlugin(String id, String organizationId, CustomPlugin.Type type, String pluginId) {
        return CustomPlugin.builder()
            .id(id)
            .organizationId(organizationId)
            .type(type)
            .pluginId(pluginId)
            .name("A plugin")
            .version("1.0.0")
            .description("A description")
            .category("others")
            .definition("{}")
            .icon("data:image/png;base64,AAAA")
            .checksum("0011")
            .createdBy("admin")
            .createdAt(new Date(1000000000000L))
            .updatedAt(new Date(1000000000000L))
            .build();
    }
}
