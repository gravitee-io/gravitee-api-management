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
package io.gravitee.gamma.module.platform.core.custom_plugin.port.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.gravitee.apim.core.exception.ConflictDomainException;
import io.gravitee.apim.core.plugin.model.CustomPlugin;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
public abstract class CustomPluginRepositoryContractTest {

    protected CustomPluginRepository repository;

    protected abstract CustomPluginRepository newRepository();

    @BeforeEach
    void setUp() {
        repository = newRepository();
    }

    @Test
    void should_list_the_plugins_of_an_organization_and_type_ordered_by_plugin_id() {
        repository.create(aPlugin("1", "ORG", CustomPlugin.Type.POLICY, "zeta"));
        repository.create(aPlugin("2", "ORG", CustomPlugin.Type.POLICY, "alpha"));
        repository.create(aPlugin("3", "ORG", CustomPlugin.Type.RESOURCE, "beta"));
        repository.create(aPlugin("4", "OTHER", CustomPlugin.Type.POLICY, "gamma"));

        assertThat(repository.findByOrganization("ORG", CustomPlugin.Type.POLICY))
            .extracting(CustomPlugin::getPluginId)
            .containsExactly("alpha", "zeta");
    }

    @Test
    void should_find_a_plugin_by_id_and_by_plugin_id() {
        var created = repository.create(aPlugin("1", "ORG", CustomPlugin.Type.POLICY, "alpha"));

        assertThat(repository.findById("1")).contains(created);
        assertThat(repository.findByPluginId("ORG", CustomPlugin.Type.POLICY, "alpha")).contains(created);
        assertThat(repository.findByPluginId("ORG", CustomPlugin.Type.RESOURCE, "alpha")).isEmpty();
    }

    @Test
    void should_refuse_a_second_plugin_with_the_same_type_and_plugin_id() {
        repository.create(aPlugin("1", "ORG", CustomPlugin.Type.POLICY, "alpha"));

        assertThatThrownBy(() -> repository.create(aPlugin("2", "ORG", CustomPlugin.Type.POLICY, "alpha"))).isInstanceOf(
            ConflictDomainException.class
        );
    }

    @Test
    void should_update_and_delete_a_plugin() {
        var created = repository.create(aPlugin("1", "ORG", CustomPlugin.Type.POLICY, "alpha"));

        repository.update(created.toBuilder().version("2.0.0").build());
        assertThat(repository.findById("1")).get().extracting(CustomPlugin::getVersion).isEqualTo("2.0.0");

        repository.delete("1");
        assertThat(repository.findById("1")).isEmpty();
    }

    protected static CustomPlugin aPlugin(String id, String organizationId, CustomPlugin.Type type, String pluginId) {
        return CustomPlugin.builder()
            .id(id)
            .organizationId(organizationId)
            .type(type)
            .pluginId(pluginId)
            .name("Plugin " + pluginId)
            .version("1.0.0")
            .properties(Map.of("http_proxy", "REQUEST"))
            .schemas(Map.of("schema-form.json", "{}"))
            .documentation(Map.of())
            .checksum("00")
            .build();
    }
}
