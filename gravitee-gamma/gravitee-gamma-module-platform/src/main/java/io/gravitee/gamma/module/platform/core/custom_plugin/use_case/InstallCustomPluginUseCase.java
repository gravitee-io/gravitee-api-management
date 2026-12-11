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

import io.gravitee.apim.core.UseCase;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.plugin.model.CustomPlugin;
import io.gravitee.common.utils.TimeProvider;
import io.gravitee.gamma.module.platform.core.custom_plugin.domain_service.PluginArchiveReaderDomainService;
import io.gravitee.gamma.module.platform.core.custom_plugin.exception.CustomPluginShadowsInstalledPluginException;
import io.gravitee.gamma.module.platform.core.custom_plugin.model.CustomPluginAuditEvent;
import io.gravitee.gamma.module.platform.core.custom_plugin.model.PluginArchive;
import io.gravitee.gamma.module.platform.core.custom_plugin.port.repository.CustomPluginRepository;
import io.gravitee.gamma.module.platform.core.custom_plugin.port.service_provider.CustomPluginAuditLog;
import io.gravitee.gamma.module.platform.core.custom_plugin.port.service_provider.InstalledPluginsProvider;
import java.io.InputStream;
import java.util.Locale;
import lombok.RequiredArgsConstructor;

/**
 * Declares a plugin to the organization from its archive. Uploading an archive with the plugin id of a custom plugin
 * already declared replaces it, which is how a new version is installed.
 */
@UseCase
@RequiredArgsConstructor
public class InstallCustomPluginUseCase {

    private final PluginArchiveReaderDomainService pluginArchiveReader;
    private final CustomPluginRepository customPluginRepository;
    private final InstalledPluginsProvider installedPluginsProvider;
    private final CustomPluginAuditLog auditLog;

    /** @param id the id the plugin gets when the organization does not hold it yet */
    public record Input(String id, AuditInfo auditInfo, InputStream archive) {}

    public record Output(CustomPlugin customPlugin, boolean created) {}

    public Output execute(Input input) {
        PluginArchive archive = pluginArchiveReader.read(input.archive());
        CustomPlugin.Type type = CustomPlugin.Type.valueOf(archive.type().name());

        // An installed plugin would win over the custom one everywhere it is served: refuse rather than store a
        // plugin no one would ever see.
        if (installedPluginsProvider.isInstalled(type, archive.pluginId())) {
            throw new CustomPluginShadowsInstalledPluginException(type.name().toLowerCase(Locale.ROOT), archive.pluginId());
        }

        var auditInfo = input.auditInfo();
        var now = TimeProvider.now();
        var existing = customPluginRepository.findByPluginId(auditInfo.organizationId(), type, archive.pluginId());
        if (existing.isPresent()) {
            var replaced = customPluginRepository.update(withArchive(existing.get().toBuilder(), archive).updatedAt(now).build());
            auditLog.record(auditInfo, CustomPluginAuditEvent.CUSTOM_PLUGIN_UPDATED, existing.get(), replaced);
            return new Output(replaced, false);
        }

        var created = customPluginRepository.create(
            withArchive(CustomPlugin.builder(), archive)
                .id(input.id())
                .organizationId(auditInfo.organizationId())
                .type(type)
                .createdBy(auditInfo.actor().userId())
                .createdAt(now)
                .updatedAt(now)
                .build()
        );
        auditLog.record(auditInfo, CustomPluginAuditEvent.CUSTOM_PLUGIN_CREATED, null, created);
        return new Output(created, true);
    }

    private static CustomPlugin.CustomPluginBuilder withArchive(CustomPlugin.CustomPluginBuilder builder, PluginArchive archive) {
        return builder
            .pluginId(archive.pluginId())
            .name(archive.name())
            .version(archive.version())
            .description(archive.description())
            .category(archive.category())
            .feature(archive.feature())
            .properties(archive.properties())
            .schemas(archive.schemas())
            .documentation(archive.documentation())
            .icon(archive.icon())
            .checksum(archive.checksum());
    }
}
