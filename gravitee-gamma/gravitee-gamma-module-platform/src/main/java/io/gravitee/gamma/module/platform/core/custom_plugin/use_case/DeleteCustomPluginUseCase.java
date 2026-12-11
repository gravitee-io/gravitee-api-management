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
import io.gravitee.gamma.module.platform.core.custom_plugin.exception.CustomPluginNotFoundException;
import io.gravitee.gamma.module.platform.core.custom_plugin.model.CustomPluginAuditEvent;
import io.gravitee.gamma.module.platform.core.custom_plugin.port.repository.CustomPluginRepository;
import io.gravitee.gamma.module.platform.core.custom_plugin.port.service_provider.CustomPluginAuditLog;
import lombok.RequiredArgsConstructor;

/**
 * APIs that use the plugin are left as they are: their next save fails validation until the plugin is declared again.
 */
@UseCase
@RequiredArgsConstructor
public class DeleteCustomPluginUseCase {

    private final CustomPluginRepository customPluginRepository;
    private final CustomPluginAuditLog auditLog;

    public record Input(AuditInfo auditInfo, String id) {}

    public record Output() {}

    public Output execute(Input input) {
        var customPlugin = customPluginRepository
            .findById(input.id())
            .filter(plugin -> plugin.getOrganizationId().equals(input.auditInfo().organizationId()))
            .orElseThrow(() -> new CustomPluginNotFoundException(input.id()));
        customPluginRepository.delete(customPlugin.getId());
        auditLog.record(input.auditInfo(), CustomPluginAuditEvent.CUSTOM_PLUGIN_DELETED, customPlugin, null);
        return new Output();
    }
}
