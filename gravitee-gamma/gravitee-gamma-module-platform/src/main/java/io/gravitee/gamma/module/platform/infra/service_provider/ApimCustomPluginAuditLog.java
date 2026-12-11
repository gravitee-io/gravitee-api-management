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
package io.gravitee.gamma.module.platform.infra.service_provider;

import io.gravitee.apim.core.audit.domain_service.AuditDomainService;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.audit.model.AuditProperties;
import io.gravitee.apim.core.audit.model.OrganizationAuditLogEntity;
import io.gravitee.apim.core.plugin.model.CustomPlugin;
import io.gravitee.common.utils.TimeProvider;
import io.gravitee.gamma.module.platform.core.custom_plugin.model.CustomPluginAuditEvent;
import io.gravitee.gamma.module.platform.core.custom_plugin.port.service_provider.CustomPluginAuditLog;
import java.util.Map;

/** Records custom plugin changes in the APIM audit trail of their organization. */
public class ApimCustomPluginAuditLog implements CustomPluginAuditLog {

    /**
     * What the audit entry keeps of a plugin: enough to tell which archive was declared, without the schemas,
     * documentation and icon, which would bloat every entry's patch.
     */
    record AuditedCustomPlugin(String type, String pluginId, String name, String version, String checksum) {
        static AuditedCustomPlugin of(CustomPlugin plugin) {
            return plugin == null
                ? null
                : new AuditedCustomPlugin(
                    plugin.getType().name(),
                    plugin.getPluginId(),
                    plugin.getName(),
                    plugin.getVersion(),
                    plugin.getChecksum()
                );
        }
    }

    private final AuditDomainService auditDomainService;

    public ApimCustomPluginAuditLog(AuditDomainService auditDomainService) {
        this.auditDomainService = auditDomainService;
    }

    @Override
    public void record(AuditInfo auditInfo, CustomPluginAuditEvent event, CustomPlugin before, CustomPlugin after) {
        var plugin = after != null ? after : before;
        auditDomainService.createOrganizationAuditLog(
            OrganizationAuditLogEntity.builder()
                .organizationId(auditInfo.organizationId())
                .actor(auditInfo.actor())
                .event(event)
                .properties(Map.of(AuditProperties.CUSTOM_PLUGIN, plugin.getPluginId()))
                .oldValue(AuditedCustomPlugin.of(before))
                .newValue(AuditedCustomPlugin.of(after))
                .createdAt(TimeProvider.now())
                .build()
        );
    }
}
