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
package io.gravitee.apim.core.audit.domain_service;

import io.gravitee.apim.core.DomainService;
import io.gravitee.apim.core.audit.model.event.AuditEvent;
import java.util.Arrays;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Audit events defined outside APIM, for example by a Gamma module. A module runs in its own class loader, out of reach
 * of the class path scan that lists APIM's own events, so it registers its events here once it starts.
 */
@DomainService
public class AuditEventRegistry {

    // Names only: holding a module's classes would keep its class loader alive after the module is unloaded.
    private final Set<String> eventNames = ConcurrentHashMap.newKeySet();

    public void register(AuditEvent... events) {
        Arrays.stream(events).map(AuditEvent::name).forEach(eventNames::add);
    }

    public Set<String> registeredEventNames() {
        return Set.copyOf(eventNames);
    }
}
