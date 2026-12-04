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
package io.gravitee.gamma.rest.infra.adapter;

import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.exception.TechnicalDomainException;
import io.gravitee.apim.core.generic_event.domain_service.GenericEventPublicationDomainService;
import io.gravitee.apim.core.generic_event.model.GenericEvent;
import io.gravitee.apim.core.generic_event.model.PublicationOptions;
import io.gravitee.apim.core.json.JsonProcessingException;
import io.gravitee.apim.core.json.JsonSerializer;
import io.gravitee.gamma.rest.core.live_session.model.LiveSession;
import io.gravitee.gamma.rest.core.live_session.port.service_provider.LiveSessionOverlayPort;
import io.gravitee.runtime.overlay.definition.tracing.TracingPayload;
import lombok.RequiredArgsConstructor;

/**
 * Publishes a live session as a generic event, the form the gateways read an overlay in. The event always expires: a
 * gateway keeps an overlay without an expiry until it is withdrawn.
 *
 * @author GraviteeSource Team
 */
@RequiredArgsConstructor
public class LiveSessionOverlayPortAdapter implements LiveSessionOverlayPort {

    private final GenericEventPublicationDomainService publications;
    private final JsonSerializer jsonSerializer;

    @Override
    public void publish(LiveSession session, AuditInfo auditInfo) {
        publications.publish(event(session), PublicationOptions.latestOnly(), auditInfo);
    }

    /** The event of the publication, so that the withdrawal replaces its row. */
    @Override
    public void withdraw(LiveSession session, AuditInfo auditInfo) {
        publications.withdraw(event(session), PublicationOptions.latestOnly(), auditInfo);
    }

    private GenericEvent event(LiveSession session) {
        return GenericEvent.builder()
            .kind(TracingPayload.KIND)
            .id(session.id())
            .expiresAt(session.expiresAt())
            .payload(payload(session))
            .build();
    }

    private String payload(LiveSession session) {
        try {
            var filters = session.filters();
            return jsonSerializer.serialize(
                new TracingPayload(session.apiId(), session.includeBodies(), filters.methods(), filters.paths(), filters.statuses())
            );
        } catch (JsonProcessingException e) {
            throw new TechnicalDomainException("Failed to serialize the overlay of live session '" + session.id() + "'", e);
        }
    }
}
