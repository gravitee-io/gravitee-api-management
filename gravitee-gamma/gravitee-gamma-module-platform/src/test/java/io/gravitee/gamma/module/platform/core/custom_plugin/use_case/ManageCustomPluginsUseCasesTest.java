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
package io.gravitee.gamma.module.platform.core.custom_plugin.use_case;

import static io.gravitee.gamma.module.platform.fixtures.CustomPluginFixture.ORGANIZATION_ID;
import static io.gravitee.gamma.module.platform.fixtures.CustomPluginFixture.auditInfo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.gravitee.apim.core.plugin.model.CustomPlugin;
import io.gravitee.gamma.module.platform.core.custom_plugin.exception.CustomPluginNotFoundException;
import io.gravitee.gamma.module.platform.core.custom_plugin.model.CustomPluginAuditEvent;
import io.gravitee.gamma.module.platform.fixtures.CustomPluginFixture;
import io.gravitee.gamma.module.platform.fixtures.PluginArchives;
import java.util.UUID;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class ManageCustomPluginsUseCasesTest {

    private final CustomPluginFixture fixture = new CustomPluginFixture();

    @Test
    void should_list_the_plugins_of_the_organization_of_every_type() {
        // Given
        fixture.givenACustomPolicy(ORGANIZATION_ID, "my-policy");
        fixture.givenACustomPolicy("OTHER_ORG", "other-policy");
        fixture.installCustomPluginUseCase.execute(
            new InstallCustomPluginUseCase.Input(
                UUID.randomUUID().toString(),
                auditInfo(ORGANIZATION_ID, "admin"),
                PluginArchives.anArchive("resource", "my-cache", "1.0.0")
            )
        );

        // When
        var all = fixture.listCustomPluginsUseCase.execute(new ListCustomPluginsUseCase.Input(ORGANIZATION_ID, null));
        var resources = fixture.listCustomPluginsUseCase.execute(
            new ListCustomPluginsUseCase.Input(ORGANIZATION_ID, CustomPlugin.Type.RESOURCE)
        );

        // Then
        assertThat(all.customPlugins()).extracting(CustomPlugin::getPluginId).containsExactly("my-policy", "my-cache");
        assertThat(resources.customPlugins()).extracting(CustomPlugin::getPluginId).containsExactly("my-cache");
    }

    @Test
    void should_get_a_plugin_of_the_organization() {
        var plugin = fixture.givenACustomPolicy(ORGANIZATION_ID, "my-policy");

        var output = fixture.getCustomPluginUseCase.execute(new GetCustomPluginUseCase.Input(ORGANIZATION_ID, plugin.getId()));

        assertThat(output.customPlugin()).isEqualTo(plugin);
    }

    @Test
    void should_not_get_the_plugin_of_another_organization() {
        var plugin = fixture.givenACustomPolicy("OTHER_ORG", "my-policy");

        assertThatThrownBy(() ->
            fixture.getCustomPluginUseCase.execute(new GetCustomPluginUseCase.Input(ORGANIZATION_ID, plugin.getId()))
        ).isInstanceOf(CustomPluginNotFoundException.class);
    }

    @Test
    void should_delete_a_plugin_of_the_organization() {
        var plugin = fixture.givenACustomPolicy(ORGANIZATION_ID, "my-policy");

        fixture.deleteCustomPluginUseCase.execute(
            new DeleteCustomPluginUseCase.Input(auditInfo(ORGANIZATION_ID, "remover"), plugin.getId())
        );

        assertThat(fixture.customPluginRepository.findById(plugin.getId())).isEmpty();
        assertThat(fixture.auditLog.entries())
            .last()
            .satisfies(entry -> {
                assertThat(entry.event()).isEqualTo(CustomPluginAuditEvent.CUSTOM_PLUGIN_DELETED);
                assertThat(entry.auditInfo().actor().userId()).isEqualTo("remover");
                assertThat(entry.before()).isEqualTo(plugin);
                assertThat(entry.after()).isNull();
            });
    }

    @Test
    void should_not_delete_the_plugin_of_another_organization() {
        var plugin = fixture.givenACustomPolicy("OTHER_ORG", "my-policy");

        assertThatThrownBy(() ->
            fixture.deleteCustomPluginUseCase.execute(
                new DeleteCustomPluginUseCase.Input(auditInfo(ORGANIZATION_ID, "remover"), plugin.getId())
            )
        ).isInstanceOf(CustomPluginNotFoundException.class);
        assertThat(fixture.customPluginRepository.findById(plugin.getId())).isPresent();
        assertThat(fixture.auditLog.entries()).noneMatch(entry -> entry.event() == CustomPluginAuditEvent.CUSTOM_PLUGIN_DELETED);
    }
}
