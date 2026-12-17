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
package io.gravitee.gateway.reactive.core.tls;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.gravitee.gateway.api.genericevent.GenericEvent;
import io.gravitee.gateway.api.genericevent.GenericEventSubscriber;
import java.time.Instant;
import java.util.Locale;
import java.util.Set;
import lombok.CustomLog;

/**
 * Feeds {@link DefaultTlsCaptureRegistry} from {@code gateway.tls-capture} generic events so TLS telemetry can be
 * enabled, disabled, or run as a timed snapshot per environment without restarting gateways.
 */
@CustomLog
public class TlsCaptureEventSubscriber implements GenericEventSubscriber {

    public static final String KIND = "gateway.tls-capture";
    public static final String EVENT_ID = "default";
    private static final Set<String> VALID_MODES = Set.of("OFF", "CONTINUOUS", "SNAPSHOT");

    private final DefaultTlsCaptureRegistry registry;
    private final ObjectMapper objectMapper;

    public TlsCaptureEventSubscriber(DefaultTlsCaptureRegistry registry, ObjectMapper objectMapper) {
        this.registry = registry;
        this.objectMapper = objectMapper;
    }

    @Override
    public void onUpsert(GenericEvent event) {
        if (event == null || !KIND.equals(event.kind())) {
            return;
        }
        if (!EVENT_ID.equals(event.id())) {
            log.warn("Ignoring TLS capture generic event with unexpected id [{}] in environment [{}]", event.id(), event.environmentId());
            return;
        }
        if (event.environmentId() == null || event.environmentId().isBlank()) {
            log.warn("Ignoring TLS capture generic event [{}] with blank environment id", event.id());
            return;
        }
        try {
            if (event.payload() == null || event.payload().isBlank()) {
                throw new IllegalArgumentException("Empty TLS capture payload");
            }
            var payload = objectMapper.readValue(event.payload(), Payload.class);
            if (payload == null) {
                throw new IllegalArgumentException("Null TLS capture payload");
            }
            if (payload.mode() != null && !payload.mode().isBlank()) {
                var normalizedMode = payload.mode().trim().toUpperCase(Locale.ROOT);
                if (!VALID_MODES.contains(normalizedMode)) {
                    throw new IllegalArgumentException("Unsupported TLS capture mode: " + payload.mode());
                }
            }
            var expiresAt = parseExpiresAt(payload.expiresAt(), event.expiresAt());
            var enabled = Boolean.TRUE.equals(payload.enabled());
            var policy = enabled
                ? new TlsCapturePolicy(
                    true,
                    !Boolean.FALSE.equals(payload.includePlainHttp()),
                    !Boolean.FALSE.equals(payload.includeCertificateMetadata()),
                    expiresAt
                )
                : TlsCapturePolicy.DISABLED;
            registry.upsert(event.environmentId(), policy);
            log.info(
                "Applied TLS capture policy for environment [{}]: enabled={}, includePlainHttp={}, includeCertificateMetadata={}, expiresAt={}",
                event.environmentId(),
                policy.enabled(),
                policy.includePlainHttp(),
                policy.includeCertificateMetadata(),
                policy.expiresAt()
            );
        } catch (JsonProcessingException e) {
            log.warn(
                "Unable to read TLS capture generic event [{}] in environment [{}]: {}; failing closed",
                event.id(),
                event.environmentId(),
                e.getClass().getSimpleName()
            );
            registry.upsert(event.environmentId(), TlsCapturePolicy.DISABLED);
        } catch (RuntimeException e) {
            log.error(
                "Unable to apply TLS capture generic event [{}] in environment [{}]; failing closed",
                event.id(),
                event.environmentId(),
                e
            );
            registry.upsert(event.environmentId(), TlsCapturePolicy.DISABLED);
        }
    }

    @Override
    public void onRemove(GenericEvent event) {
        if (event == null || !KIND.equals(event.kind())) {
            return;
        }
        if (!EVENT_ID.equals(event.id())) {
            log.warn(
                "Ignoring removal of TLS capture generic event with unexpected id [{}] in environment [{}]",
                event.id(),
                event.environmentId()
            );
            return;
        }
        registry.remove(event.environmentId());
        log.info("Removed TLS capture override for environment [{}]", event.environmentId());
    }

    private static Instant parseExpiresAt(String payloadExpiresAt, Instant envelopeExpiresAt) {
        if (payloadExpiresAt != null && !payloadExpiresAt.isBlank()) {
            return Instant.parse(payloadExpiresAt.trim());
        }
        return envelopeExpiresAt;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record Payload(Boolean enabled, String mode, Boolean includePlainHttp, Boolean includeCertificateMetadata, String expiresAt) {}
}
