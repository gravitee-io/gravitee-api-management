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

import java.time.Instant;

/**
 * Effective TLS handshake and certificate telemetry capture policy for an environment.
 *
 * @param enabled whether TLS telemetry is recorded on request metrics
 * @param includePlainHttp whether unencrypted inbound HTTP requests record plain-HTTP telemetry
 * @param includeCertificateMetadata whether peer certificate metadata (key, signature, expiry, SHA-256 fingerprint) is recorded
 * @param expiresAt optional snapshot expiration instant; once reached, capture stops automatically
 */
public record TlsCapturePolicy(boolean enabled, boolean includePlainHttp, boolean includeCertificateMetadata, Instant expiresAt) {
    public static final String CONTEXT_ATTRIBUTE = "gravitee.attribute.tls.capture.policy";
    public static final String ENVIRONMENT_ATTRIBUTE = "gravitee.attribute.tls.capture.environment";
    public static final TlsCapturePolicy DISABLED = new TlsCapturePolicy(false, false, false, null);
    public static final TlsCapturePolicy ENABLED_DEFAULT = new TlsCapturePolicy(true, true, true, null);

    public boolean isActiveAt(Instant now) {
        return enabled && (expiresAt == null || (now != null && now.isBefore(expiresAt)));
    }
}
