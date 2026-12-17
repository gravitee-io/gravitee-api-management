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
package io.gravitee.apim.core.tls_capture.model;

import java.time.Instant;

public record TlsCaptureSettings(
    boolean enabled,
    TlsCaptureMode mode,
    Integer snapshotDurationHours,
    Instant expiresAt,
    boolean includePlainHttp,
    boolean includeCertificateMetadata,
    Instant updatedAt,
    String updatedBy
) {
    public static TlsCaptureSettings defaultDisabled() {
        return new TlsCaptureSettings(false, TlsCaptureMode.CONTINUOUS, null, null, true, true, null, null);
    }

    public boolean isExpiredAt(Instant now) {
        return enabled && mode == TlsCaptureMode.SNAPSHOT && expiresAt != null && !now.isBefore(expiresAt);
    }

    public boolean isActiveAt(Instant now) {
        return enabled && !isExpiredAt(now);
    }
}
