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
package io.gravitee.apim.core.tls_capture.use_case;

import io.gravitee.apim.core.UseCase;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.exception.NotAllowedDomainException;
import io.gravitee.apim.core.exception.ValidationDomainException;
import io.gravitee.apim.core.parameters.model.ParameterContext;
import io.gravitee.apim.core.parameters.query_service.ParametersQueryService;
import io.gravitee.apim.core.tls_capture.model.GatewayTlsReadiness;
import io.gravitee.apim.core.tls_capture.model.TlsCaptureMode;
import io.gravitee.apim.core.tls_capture.model.TlsCaptureSettings;
import io.gravitee.apim.core.tls_capture.model.TlsCaptureState;
import io.gravitee.apim.core.tls_capture.service_provider.GatewayTlsReadinessProvider;
import io.gravitee.apim.core.tls_capture.service_provider.TlsCaptureSettingsProvider;
import io.gravitee.common.utils.TimeProvider;
import io.gravitee.rest.api.model.parameters.Key;
import io.gravitee.rest.api.model.parameters.ParameterReferenceType;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;
import lombok.RequiredArgsConstructor;

@UseCase
@RequiredArgsConstructor
public class UpdateTlsCaptureSettingsUseCase {

    static final int MIN_SNAPSHOT_HOURS = 1;
    static final int MAX_SNAPSHOT_HOURS = 8760;

    private final TlsCaptureSettingsProvider settingsProvider;
    private final GatewayTlsReadinessProvider gatewayReadinessProvider;
    private final ParametersQueryService parametersQueryService;

    public Output execute(Input input) {
        var auditInfo = Objects.requireNonNull(input.auditInfo(), "auditInfo must not be null");
        if (
            !parametersQueryService.findAsBoolean(
                Key.TLS_CAPTURE_ENABLED,
                new ParameterContext(auditInfo.environmentId(), auditInfo.organizationId(), ParameterReferenceType.SYSTEM)
            )
        ) {
            throw new NotAllowedDomainException("TLS capture feature is disabled.");
        }
        if (input.mode() == null) {
            throw new ValidationDomainException("TLS capture mode is required.");
        }
        var now = TimeProvider.instantNow();
        Integer snapshotHours = null;
        Instant expiresAt = null;
        if (input.mode() == TlsCaptureMode.SNAPSHOT) {
            snapshotHours = validateSnapshotDuration(input.snapshotDurationHours(), input.enabled());
            if (input.enabled()) {
                var existing = settingsProvider.findByEnvironment(auditInfo.environmentId());
                boolean preserveActiveWindow =
                    existing != null &&
                    existing.isActiveAt(now) &&
                    existing.mode() == TlsCaptureMode.SNAPSHOT &&
                    Objects.equals(existing.snapshotDurationHours(), snapshotHours);
                expiresAt = preserveActiveWindow ? existing.expiresAt() : now.plus(snapshotHours, ChronoUnit.HOURS);
            }
        }

        String actor = auditInfo.actor() != null ? auditInfo.actor().userId() : null;
        var toSave = new TlsCaptureSettings(
            input.enabled(),
            input.mode(),
            snapshotHours,
            expiresAt,
            input.includePlainHttp(),
            input.includeCertificateMetadata(),
            now,
            actor
        );
        var saved = settingsProvider.save(toSave, auditInfo);
        List<GatewayTlsReadiness> gateways = input.includeGateways()
            ? gatewayReadinessProvider.listGateways(auditInfo.organizationId(), auditInfo.environmentId(), saved.isActiveAt(now))
            : List.of();
        return new Output(TlsCaptureState.from(saved, now, gateways));
    }

    private static Integer validateSnapshotDuration(Integer hours, boolean required) {
        if (hours == null) {
            if (required) {
                throw new ValidationDomainException(
                    "Snapshot duration must be between " + MIN_SNAPSHOT_HOURS + " and " + MAX_SNAPSHOT_HOURS + " hours."
                );
            }
            return null;
        }
        if (hours < MIN_SNAPSHOT_HOURS || hours > MAX_SNAPSHOT_HOURS) {
            throw new ValidationDomainException(
                "Snapshot duration must be between " + MIN_SNAPSHOT_HOURS + " and " + MAX_SNAPSHOT_HOURS + " hours."
            );
        }
        return hours;
    }

    public record Input(
        boolean enabled,
        TlsCaptureMode mode,
        Integer snapshotDurationHours,
        boolean includePlainHttp,
        boolean includeCertificateMetadata,
        AuditInfo auditInfo,
        boolean includeGateways
    ) {
        public Input(
            boolean enabled,
            TlsCaptureMode mode,
            Integer snapshotDurationHours,
            boolean includePlainHttp,
            boolean includeCertificateMetadata,
            AuditInfo auditInfo
        ) {
            this(enabled, mode, snapshotDurationHours, includePlainHttp, includeCertificateMetadata, auditInfo, true);
        }
    }

    public record Output(TlsCaptureState state) {}
}
