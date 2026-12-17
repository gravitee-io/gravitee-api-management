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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import inmemory.GatewayTlsReadinessProviderInMemory;
import inmemory.ParametersQueryServiceInMemory;
import inmemory.TlsCaptureSettingsProviderInMemory;
import io.gravitee.apim.core.audit.model.AuditActor;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.exception.NotAllowedDomainException;
import io.gravitee.apim.core.exception.ValidationDomainException;
import io.gravitee.apim.core.tls_capture.model.GatewayTlsReadiness;
import io.gravitee.apim.core.tls_capture.model.TlsCaptureMode;
import io.gravitee.apim.core.tls_capture.model.TlsCaptureSettings;
import io.gravitee.common.utils.TimeProvider;
import io.gravitee.repository.management.model.Parameter;
import io.gravitee.repository.management.model.ParameterReferenceType;
import io.gravitee.rest.api.model.parameters.Key;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class TlsCaptureUseCasesTest {

    private static final Instant NOW = Instant.parse("2026-12-11T12:00:00Z");

    private final TlsCaptureSettingsProviderInMemory settingsProvider = new TlsCaptureSettingsProviderInMemory();
    private final GatewayTlsReadinessProviderInMemory gatewayProvider = new GatewayTlsReadinessProviderInMemory();
    private final ParametersQueryServiceInMemory parametersQueryService = new ParametersQueryServiceInMemory();
    private final GetTlsCaptureStateUseCase getUseCase = new GetTlsCaptureStateUseCase(
        settingsProvider,
        gatewayProvider,
        parametersQueryService
    );
    private final UpdateTlsCaptureSettingsUseCase updateUseCase = new UpdateTlsCaptureSettingsUseCase(
        settingsProvider,
        gatewayProvider,
        parametersQueryService
    );

    private static final AuditInfo AUDIT = AuditInfo.builder()
        .organizationId("ORG")
        .environmentId("DEFAULT")
        .actor(AuditActor.builder().userId("admin").build())
        .build();

    @BeforeEach
    void setUp() {
        TimeProvider.overrideClock(Clock.fixed(NOW, ZoneOffset.UTC));
        parametersQueryService.define(new Parameter(Key.TLS_CAPTURE_ENABLED.key(), "SYSTEM", ParameterReferenceType.ORGANIZATION, "true"));
        gatewayProvider.initWith(
            List.of(
                new GatewayTlsReadiness(
                    "gw-1",
                    "gw-pqc.internal",
                    "10.0.0.1",
                    "4.15.0",
                    "25.0.5.1",
                    "Linux",
                    List.of(),
                    NOW,
                    NOW,
                    "started",
                    true,
                    "JDK 25.0.5.1 supports native ML-KEM hybrid key exchange",
                    false
                )
            )
        );
    }

    @AfterEach
    void tearDown() {
        parametersQueryService.reset();
        TimeProvider.overrideClock(Clock.systemDefaultZone());
    }

    @Test
    void should_enable_timed_snapshot_and_compute_expiry() {
        var result = updateUseCase.execute(
            new UpdateTlsCaptureSettingsUseCase.Input(true, TlsCaptureMode.SNAPSHOT, 168, true, false, AUDIT)
        );

        assertThat(result.state().enabled()).isTrue();
        assertThat(result.state().expired()).isFalse();
        assertThat(result.state().mode()).isEqualTo(TlsCaptureMode.SNAPSHOT);
        assertThat(result.state().snapshotDurationHours()).isEqualTo(168);
        assertThat(result.state().expiresAt()).isEqualTo(NOW.plusSeconds(168L * 3600));
        assertThat(result.state().includeCertificateMetadata()).isFalse();
        assertThat(result.state().gateways()).singleElement().extracting(GatewayTlsReadiness::captureHookActive).isEqualTo(true);
    }

    @Test
    void should_preserve_existing_expiry_when_toggling_flags_on_active_snapshot_with_same_duration() {
        var originalExpiresAt = NOW.plusSeconds(12 * 3600);
        settingsProvider.initWith(
            "DEFAULT",
            new TlsCaptureSettings(true, TlsCaptureMode.SNAPSHOT, 24, originalExpiresAt, true, true, NOW.minusSeconds(12 * 3600), "admin")
        );

        var result = updateUseCase.execute(
            new UpdateTlsCaptureSettingsUseCase.Input(true, TlsCaptureMode.SNAPSHOT, 24, false, false, AUDIT)
        );

        assertThat(result.state().expiresAt()).isEqualTo(originalExpiresAt);
        assertThat(result.state().includePlainHttp()).isFalse();
        assertThat(result.state().includeCertificateMetadata()).isFalse();

        // Changing snapshot duration starts a fresh window from now.
        var extended = updateUseCase.execute(
            new UpdateTlsCaptureSettingsUseCase.Input(true, TlsCaptureMode.SNAPSHOT, 48, false, false, AUDIT)
        );
        assertThat(extended.state().expiresAt()).isEqualTo(NOW.plusSeconds(48L * 3600));
    }

    @Test
    void should_report_expired_snapshot_as_inactive() {
        settingsProvider.initWith(
            "DEFAULT",
            new TlsCaptureSettings(true, TlsCaptureMode.SNAPSHOT, 24, NOW.minusSeconds(60), true, true, NOW.minusSeconds(86460), "admin")
        );

        var result = getUseCase.execute(new GetTlsCaptureStateUseCase.Input("ORG", "DEFAULT"));

        assertThat(result.state().enabled()).isFalse();
        assertThat(result.state().expired()).isTrue();
        assertThat(result.state().gateways()).singleElement().extracting(GatewayTlsReadiness::captureHookActive).isEqualTo(false);
    }

    @Test
    void should_omit_gateways_when_include_gateways_is_false() {
        var getResult = getUseCase.execute(new GetTlsCaptureStateUseCase.Input("ORG", "DEFAULT", false));
        assertThat(getResult.state().gateways()).isEmpty();

        var putResult = updateUseCase.execute(
            new UpdateTlsCaptureSettingsUseCase.Input(true, TlsCaptureMode.CONTINUOUS, null, true, true, AUDIT, false)
        );
        assertThat(putResult.state().gateways()).isEmpty();
    }

    @Test
    void should_reject_when_feature_flag_is_disabled() {
        parametersQueryService.reset();

        assertThatThrownBy(() -> getUseCase.execute(new GetTlsCaptureStateUseCase.Input("ORG", "DEFAULT"))).isInstanceOf(
            NotAllowedDomainException.class
        );
        assertThatThrownBy(() ->
            updateUseCase.execute(new UpdateTlsCaptureSettingsUseCase.Input(true, TlsCaptureMode.CONTINUOUS, null, true, true, AUDIT))
        ).isInstanceOf(NotAllowedDomainException.class);
    }

    @Test
    void should_reject_null_audit_info_and_invalid_snapshot_duration() {
        assertThatThrownBy(() ->
            updateUseCase.execute(new UpdateTlsCaptureSettingsUseCase.Input(true, TlsCaptureMode.CONTINUOUS, null, true, true, null))
        ).isInstanceOf(NullPointerException.class);

        assertThatThrownBy(() ->
            updateUseCase.execute(new UpdateTlsCaptureSettingsUseCase.Input(true, TlsCaptureMode.SNAPSHOT, null, true, true, AUDIT))
        ).isInstanceOf(ValidationDomainException.class);

        assertThatThrownBy(() ->
            updateUseCase.execute(new UpdateTlsCaptureSettingsUseCase.Input(true, TlsCaptureMode.SNAPSHOT, 0, true, true, AUDIT))
        ).isInstanceOf(ValidationDomainException.class);

        assertThatThrownBy(() ->
            updateUseCase.execute(new UpdateTlsCaptureSettingsUseCase.Input(false, TlsCaptureMode.SNAPSHOT, 9000, true, true, AUDIT))
        ).isInstanceOf(ValidationDomainException.class);
    }
}
