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
package io.gravitee.gamma.module.platform.inmemory;

import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.plugin.model.CustomPlugin;
import io.gravitee.gamma.module.platform.core.custom_plugin.model.CustomPluginAuditEvent;
import io.gravitee.gamma.module.platform.core.custom_plugin.port.service_provider.CustomPluginAuditLog;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class CustomPluginAuditLogInMemory implements CustomPluginAuditLog {

    public record Entry(AuditInfo auditInfo, CustomPluginAuditEvent event, CustomPlugin before, CustomPlugin after) {}

    private final List<Entry> entries = new ArrayList<>();

    @Override
    public void record(AuditInfo auditInfo, CustomPluginAuditEvent event, CustomPlugin before, CustomPlugin after) {
        entries.add(new Entry(auditInfo, event, before, after));
    }

    public List<Entry> entries() {
        return Collections.unmodifiableList(entries);
    }
}
