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
package io.gravitee.apim.infra.tls_capture;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.event.model.Event;
import io.gravitee.apim.core.event.query_service.EventLatestQueryService;
import io.gravitee.apim.core.generic_event.domain_service.GenericEventPublicationDomainService;
import io.gravitee.apim.core.generic_event.model.GenericEvent;
import io.gravitee.apim.core.generic_event.model.PublicationOptions;
import io.gravitee.apim.core.tls_capture.model.TlsCaptureMode;
import io.gravitee.apim.core.tls_capture.model.TlsCaptureSettings;
import io.gravitee.apim.core.tls_capture.service_provider.TlsCaptureSettingsProvider;
import io.gravitee.rest.api.model.EventType;
import io.gravitee.rest.api.service.exceptions.TechnicalManagementException;
import java.time.Instant;
import java.util.Locale;
import java.util.Set;
import lombok.CustomLog;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * Persists and broadcasts environment TLS capture settings as {@code gateway.tls-capture} generic events so every
 * connected gateway picks up toggles and timed snapshots without restarts, and the control plane reads persisted state
 * back from {@code events_latest} across restarts.
 * <p>
 * The generic-event envelope itself has no expiration ({@code expiresAt = null}) so {@code PurgeGenericEventsUseCase}
 * never deletes persisted environment settings when a timed snapshot expires; snapshot expiration lives strictly in
 * the JSON payload and is enforced independently by the control plane and gateway registry.
 */
@CustomLog
@Service
@RequiredArgsConstructor
public class GenericEventTlsCaptureSettingsProvider implements TlsCaptureSettingsProvider {

    public static final String KIND = "gateway.tls-capture";
    public static final String EVENT_ID = "default";

    private final GenericEventPublicationDomainService genericEventPublicationDomainService;
    private final EventLatestQueryService eventLatestQueryService;
    private final ObjectMapper objectMapper;

    @Override
    public TlsCaptureSettings findByEnvironment(String environmentId) {
        if (environmentId == null || environmentId.isBlank()) {
            return TlsCaptureSettings.defaultDisabled();
        }
        var latestEventId = GenericEvent.latestEventId(environmentId, KIND, EVENT_ID);
        var events = eventLatestQueryService.findLatestByEntityIds(
            Set.of(latestEventId),
            EventType.PUBLISH_GENERIC_EVENT,
            Event.EventProperties.GENERIC_EVENT_ID
        );
        if (events == null || events.isEmpty()) {
            return TlsCaptureSettings.defaultDisabled();
        }
        return parseEvent(events.getFirst());
    }

    @Override
    public TlsCaptureSettings save(TlsCaptureSettings settings, AuditInfo auditInfo) {
        var payload = new Payload(
            settings.enabled(),
            settings.mode().name(),
            settings.snapshotDurationHours(),
            settings.expiresAt() != null ? settings.expiresAt().toString() : null,
            settings.includePlainHttp(),
            settings.includeCertificateMetadata(),
            settings.updatedBy()
        );
        var payloadJson = serializePayload(payload);
        var genericEvent = GenericEvent.builder()
            .kind(KIND)
            .id(EVENT_ID)
            .environmentId(auditInfo.environmentId())
            .organizationId(auditInfo.organizationId())
            // Keep the events_latest row durable: snapshot expiration is stored in the JSON payload.
            .expiresAt(null)
            .payload(payloadJson)
            .build();
        var publication = genericEventPublicationDomainService.publish(genericEvent, PublicationOptions.withHistory(), auditInfo);
        var updatedAt = publication.genericEvent() != null && publication.genericEvent().updatedAt() != null
            ? publication.genericEvent().updatedAt()
            : settings.updatedAt();
        return new TlsCaptureSettings(
            settings.enabled(),
            settings.mode(),
            settings.snapshotDurationHours(),
            settings.expiresAt(),
            settings.includePlainHttp(),
            settings.includeCertificateMetadata(),
            updatedAt,
            settings.updatedBy()
        );
    }

    private String serializePayload(Payload payload) {
        try {
            return objectMapper.writeValueAsString(payload);
        } catch (JsonProcessingException e) {
            throw new TechnicalManagementException("Failed to serialize TLS capture settings payload", e);
        }
    }

    private TlsCaptureSettings parseEvent(Event event) {
        if (event == null || event.getPayload() == null || event.getPayload().isBlank()) {
            return TlsCaptureSettings.defaultDisabled();
        }
        try {
            Envelope envelope = objectMapper.readValue(event.getPayload(), Envelope.class);
            if (envelope == null || envelope.payload() == null) {
                log.warn("Persisted TLS capture generic event [{}] has no payload; failing closed", event.getId());
                return TlsCaptureSettings.defaultDisabled();
            }
            Payload payload = envelope.payload();
            TlsCaptureMode mode = parseMode(payload.mode());
            if (mode == null) {
                log.warn("Persisted TLS capture generic event [{}] has invalid mode [{}]; failing closed", event.getId(), payload.mode());
                return TlsCaptureSettings.defaultDisabled();
            }

            boolean enabled = Boolean.TRUE.equals(payload.enabled());
            boolean includePlainHttp = !Boolean.FALSE.equals(payload.includePlainHttp());
            boolean includeCertificateMetadata = !Boolean.FALSE.equals(payload.includeCertificateMetadata());
            Instant expiresAt = resolveExpiresAt(payload.expiresAt(), envelope.expiresAt(), event);
            Instant updatedAt = envelope.updatedAt() != null
                ? envelope.updatedAt()
                : (event.getUpdatedAt() != null ? event.getUpdatedAt().toInstant() : null);
            String updatedBy = payload.updatedBy();
            if ((updatedBy == null || updatedBy.isBlank()) && event.getProperties() != null) {
                updatedBy = event.getProperties().get(Event.EventProperties.USER);
            }

            return new TlsCaptureSettings(
                enabled,
                mode,
                payload.snapshotDurationHours(),
                expiresAt,
                includePlainHttp,
                includeCertificateMetadata,
                updatedAt,
                updatedBy
            );
        } catch (Exception e) {
            log.warn("Unable to parse persisted TLS capture generic event [{}]: {}", event.getId(), e.getClass().getSimpleName());
            return TlsCaptureSettings.defaultDisabled();
        }
    }

    private static TlsCaptureMode parseMode(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return TlsCaptureMode.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    private static Instant resolveExpiresAt(String payloadExpiresAt, Instant envelopeExpiresAt, Event event) {
        if (payloadExpiresAt != null && !payloadExpiresAt.isBlank()) {
            return Instant.parse(payloadExpiresAt.trim());
        }
        if (envelopeExpiresAt != null) {
            return envelopeExpiresAt;
        }
        return event.getExpiresAt() != null ? event.getExpiresAt().toInstant() : null;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record Envelope(Instant expiresAt, Instant updatedAt, Payload payload) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record Payload(
        Boolean enabled,
        String mode,
        Integer snapshotDurationHours,
        String expiresAt,
        Boolean includePlainHttp,
        Boolean includeCertificateMetadata,
        String updatedBy
    ) {}
}
