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

import io.gravitee.apim.core.exception.ValidationDomainException;
import io.gravitee.apim.core.plugin.model.CustomPlugin;
import io.gravitee.common.utils.TimeProvider;
import io.gravitee.gamma.module.platform.core.custom_plugin.exception.CustomPluginShadowsInstalledPluginException;
import io.gravitee.gamma.module.platform.core.custom_plugin.model.CustomPluginAuditEvent;
import io.gravitee.gamma.module.platform.fixtures.CustomPluginFixture;
import io.gravitee.gamma.module.platform.fixtures.PluginArchives;
import java.io.ByteArrayInputStream;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class InstallCustomPluginUseCaseTest {

    private static final Instant NOW = Instant.parse("2026-11-10T10:00:00Z");

    private CustomPluginFixture fixture;

    @BeforeEach
    void setUp() {
        TimeProvider.overrideClock(Clock.fixed(NOW, ZoneId.systemDefault()));
        fixture = new CustomPluginFixture();
    }

    @AfterEach
    void tearDown() {
        TimeProvider.overrideClock(Clock.systemDefaultZone());
    }

    @Test
    void should_declare_a_new_plugin_from_its_archive() {
        // When
        var output = fixture.installCustomPluginUseCase.execute(
            new InstallCustomPluginUseCase.Input(
                "cp-1",
                auditInfo(ORGANIZATION_ID, "admin"),
                PluginArchives.aPolicyArchive("my-policy", "1.0.0")
            )
        );

        // Then
        assertThat(output.created()).isTrue();
        assertThat(output.customPlugin()).satisfies(plugin -> {
            assertThat(plugin.getId()).isEqualTo("cp-1");
            assertThat(plugin.getOrganizationId()).isEqualTo(ORGANIZATION_ID);
            assertThat(plugin.getType()).isEqualTo(CustomPlugin.Type.POLICY);
            assertThat(plugin.getPluginId()).isEqualTo("my-policy");
            assertThat(plugin.getProperties()).containsEntry("http_proxy", "REQUEST").doesNotContainKey("class");
            assertThat(plugin.schema()).contains(PluginArchives.SCHEMA);
            assertThat(plugin.getCreatedBy()).isEqualTo("admin");
            assertThat(plugin.getCreatedAt().toInstant()).isEqualTo(NOW);
        });
        assertThat(fixture.customPluginRepository.findById("cp-1")).isPresent();
        assertThat(fixture.auditLog.entries())
            .singleElement()
            .satisfies(entry -> {
                assertThat(entry.event()).isEqualTo(CustomPluginAuditEvent.CUSTOM_PLUGIN_CREATED);
                assertThat(entry.auditInfo().actor().userId()).isEqualTo("admin");
                assertThat(entry.before()).isNull();
                assertThat(entry.after()).isEqualTo(output.customPlugin());
            });
    }

    @Test
    void should_replace_the_plugin_when_its_plugin_id_is_uploaded_again() {
        // Given
        var first = fixture.givenACustomPolicy(ORGANIZATION_ID, "my-policy");

        // When
        var output = fixture.installCustomPluginUseCase.execute(
            new InstallCustomPluginUseCase.Input(
                "cp-2",
                auditInfo(ORGANIZATION_ID, "someone-else"),
                PluginArchives.aPolicyArchive("my-policy", "2.0.0")
            )
        );

        // Then
        assertThat(output.created()).isFalse();
        assertThat(output.customPlugin().getId()).isEqualTo(first.getId());
        assertThat(output.customPlugin().getVersion()).isEqualTo("2.0.0");
        assertThat(output.customPlugin().getCreatedBy()).isEqualTo("admin");
        assertThat(fixture.customPluginRepository.findByOrganization(ORGANIZATION_ID, CustomPlugin.Type.POLICY)).hasSize(1);
        assertThat(fixture.auditLog.entries())
            .last()
            .satisfies(entry -> {
                assertThat(entry.event()).isEqualTo(CustomPluginAuditEvent.CUSTOM_PLUGIN_UPDATED);
                assertThat(entry.auditInfo().actor().userId()).isEqualTo("someone-else");
                assertThat(entry.before().getVersion()).isEqualTo("1.0.0");
                assertThat(entry.after().getVersion()).isEqualTo("2.0.0");
            });
    }

    @Test
    void should_keep_the_plugins_of_organizations_apart() {
        // Given
        fixture.givenACustomPolicy("OTHER_ORG", "my-policy");

        // When
        var output = fixture.installCustomPluginUseCase.execute(
            new InstallCustomPluginUseCase.Input(
                "cp-1",
                auditInfo(ORGANIZATION_ID, "admin"),
                PluginArchives.aPolicyArchive("my-policy", "1.0.0")
            )
        );

        // Then
        assertThat(output.created()).isTrue();
    }

    @Test
    void should_refuse_a_plugin_an_installed_plugin_would_shadow() {
        // Given
        fixture.installedPluginsProvider.install(CustomPlugin.Type.POLICY, "rate-limit");

        // When / Then
        assertThatThrownBy(() ->
            fixture.installCustomPluginUseCase.execute(
                new InstallCustomPluginUseCase.Input(
                    "cp-1",
                    auditInfo(ORGANIZATION_ID, "admin"),
                    PluginArchives.aPolicyArchive("rate-limit", "1.0.0")
                )
            )
        ).isInstanceOf(CustomPluginShadowsInstalledPluginException.class);
        assertThat(fixture.customPluginRepository.findById("cp-1")).isEmpty();
        assertThat(fixture.auditLog.entries()).isEmpty();
    }

    @Test
    void should_refuse_an_invalid_archive() {
        assertThatThrownBy(() ->
            fixture.installCustomPluginUseCase.execute(
                new InstallCustomPluginUseCase.Input(
                    "cp-1",
                    auditInfo(ORGANIZATION_ID, "admin"),
                    new ByteArrayInputStream("not a zip".getBytes())
                )
            )
        ).isInstanceOf(ValidationDomainException.class);
    }
}
