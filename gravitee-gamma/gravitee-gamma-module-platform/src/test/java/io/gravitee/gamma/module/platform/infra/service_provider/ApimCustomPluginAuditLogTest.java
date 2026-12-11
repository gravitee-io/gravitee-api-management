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

import static io.gravitee.gamma.module.platform.fixtures.CustomPluginFixture.auditInfo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import io.gravitee.apim.core.audit.domain_service.AuditDomainService;
import io.gravitee.apim.core.audit.model.AuditProperties;
import io.gravitee.apim.core.audit.model.OrganizationAuditLogEntity;
import io.gravitee.apim.core.plugin.model.CustomPlugin;
import io.gravitee.gamma.module.platform.core.custom_plugin.model.CustomPluginAuditEvent;
import java.util.Map;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class ApimCustomPluginAuditLogTest {

    private final AuditDomainService auditDomainService = mock(AuditDomainService.class);
    private final ApimCustomPluginAuditLog auditLog = new ApimCustomPluginAuditLog(auditDomainService);

    @Test
    void should_record_an_organization_audit_entry_without_schemas_or_documentation() {
        var before = aPlugin("1.0.0", "aaa");
        var after = aPlugin("2.0.0", "bbb");

        auditLog.record(auditInfo("ORG", "admin"), CustomPluginAuditEvent.CUSTOM_PLUGIN_UPDATED, before, after);

        var captor = ArgumentCaptor.forClass(OrganizationAuditLogEntity.class);
        verify(auditDomainService).createOrganizationAuditLog(captor.capture());
        var entry = captor.getValue();
        assertThat(entry.organizationId()).isEqualTo("ORG");
        assertThat(entry.actor().userId()).isEqualTo("admin");
        assertThat(entry.event()).isEqualTo(CustomPluginAuditEvent.CUSTOM_PLUGIN_UPDATED);
        assertThat(entry.properties()).containsExactly(Map.entry(AuditProperties.CUSTOM_PLUGIN, "my-policy"));
        assertThat(entry.oldValue()).isEqualTo(
            new ApimCustomPluginAuditLog.AuditedCustomPlugin("POLICY", "my-policy", "My policy", "1.0.0", "aaa")
        );
        assertThat(entry.newValue()).isEqualTo(
            new ApimCustomPluginAuditLog.AuditedCustomPlugin("POLICY", "my-policy", "My policy", "2.0.0", "bbb")
        );
        assertThat(entry.createdAt()).isNotNull();
    }

    @Test
    void should_record_a_deletion_with_no_new_value() {
        auditLog.record(auditInfo("ORG", "admin"), CustomPluginAuditEvent.CUSTOM_PLUGIN_DELETED, aPlugin("1.0.0", "aaa"), null);

        var captor = ArgumentCaptor.forClass(OrganizationAuditLogEntity.class);
        verify(auditDomainService).createOrganizationAuditLog(captor.capture());
        assertThat(captor.getValue().newValue()).isNull();
        assertThat(captor.getValue().properties()).containsEntry(AuditProperties.CUSTOM_PLUGIN, "my-policy");
    }

    private static CustomPlugin aPlugin(String version, String checksum) {
        return CustomPlugin.builder()
            .id("cp-1")
            .organizationId("ORG")
            .type(CustomPlugin.Type.POLICY)
            .pluginId("my-policy")
            .name("My policy")
            .version(version)
            .checksum(checksum)
            .schemas(Map.of("schema-form.json", "{}"))
            .documentation(Map.of("README.md", "# doc"))
            .build();
    }
}
