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
package io.gravitee.rest.api.management.v2.rest.resource.environment;

import static assertions.MAPIAssertions.assertThat;
import static io.gravitee.common.http.HttpStatusCode.BAD_REQUEST_400;
import static io.gravitee.common.http.HttpStatusCode.FORBIDDEN_403;
import static io.gravitee.common.http.HttpStatusCode.OK_200;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import inmemory.GatewayTlsReadinessProviderInMemory;
import inmemory.TlsCaptureSettingsProviderInMemory;
import io.gravitee.apim.core.tls_capture.model.GatewayTlsReadiness;
import io.gravitee.repository.management.model.Parameter;
import io.gravitee.repository.management.model.ParameterReferenceType;
import io.gravitee.rest.api.management.v2.rest.model.TlsCaptureMode;
import io.gravitee.rest.api.management.v2.rest.model.TlsCaptureState;
import io.gravitee.rest.api.management.v2.rest.model.UpdateTlsCaptureSettings;
import io.gravitee.rest.api.management.v2.rest.resource.AbstractResourceTest;
import io.gravitee.rest.api.model.EnvironmentEntity;
import io.gravitee.rest.api.model.parameters.Key;
import io.gravitee.rest.api.model.permissions.RolePermission;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import io.gravitee.rest.api.service.common.GraviteeContext;
import jakarta.inject.Inject;
import jakarta.ws.rs.client.Entity;
import jakarta.ws.rs.client.WebTarget;
import jakarta.ws.rs.core.MediaType;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class EnvironmentTlsCaptureResourceTest extends AbstractResourceTest {

    private static final String ENVIRONMENT = "my-env";

    WebTarget tlsCaptureTarget;

    @Inject
    TlsCaptureSettingsProviderInMemory tlsCaptureSettingsProvider;

    @Inject
    GatewayTlsReadinessProviderInMemory gatewayTlsReadinessProvider;

    @Override
    protected String contextPath() {
        return "/environments/" + ENVIRONMENT;
    }

    @BeforeEach
    void setup() {
        tlsCaptureTarget = rootTarget().path("tls-capture");
        GraviteeContext.setCurrentEnvironment(ENVIRONMENT);
        GraviteeContext.setCurrentOrganization(ORGANIZATION);

        EnvironmentEntity environmentEntity = new EnvironmentEntity();
        environmentEntity.setId(ENVIRONMENT);
        environmentEntity.setOrganizationId(ORGANIZATION);
        when(environmentService.findById(ENVIRONMENT)).thenReturn(environmentEntity);
        when(environmentService.findByOrgAndIdOrHrid(ORGANIZATION, ENVIRONMENT)).thenReturn(environmentEntity);
        parametersQueryService.define(new Parameter(Key.TLS_CAPTURE_ENABLED.key(), "SYSTEM", ParameterReferenceType.ORGANIZATION, "true"));

        gatewayTlsReadinessProvider.initWith(
            List.of(
                new GatewayTlsReadiness(
                    "gw-1",
                    "gw-pqc.internal",
                    "10.0.0.10",
                    "4.15.0",
                    "25.0.5.1",
                    "Linux",
                    List.of("pqc"),
                    Instant.parse("2026-12-11T08:00:00Z"),
                    Instant.parse("2026-12-11T11:59:00Z"),
                    "started",
                    true,
                    "JDK 25.0.5.1 supports native ML-KEM hybrid key exchange",
                    false
                )
            )
        );
    }

    @AfterEach
    void cleanup() {
        tlsCaptureSettingsProvider.reset();
        gatewayTlsReadinessProvider.reset();
        GraviteeContext.cleanContext();
    }

    @Test
    void should_get_default_disabled_state_with_platform_and_instance_read_permissions() {
        when(
            permissionService.hasPermission(
                eq(GraviteeContext.getExecutionContext()),
                eq(RolePermission.ENVIRONMENT_SETTINGS),
                eq(ENVIRONMENT),
                eq(RolePermissionAction.READ)
            )
        ).thenReturn(false);
        when(
            permissionService.hasPermission(
                eq(GraviteeContext.getExecutionContext()),
                eq(RolePermission.ENVIRONMENT_PLATFORM),
                eq(ENVIRONMENT),
                eq(RolePermissionAction.READ)
            )
        ).thenReturn(true);

        var response = tlsCaptureTarget.request().get();

        assertThat(response)
            .hasStatus(OK_200)
            .asEntity(TlsCaptureState.class)
            .satisfies(state -> {
                assertThat(state.getEnabled()).isFalse();
                assertThat(state.getExpired()).isFalse();
                assertThat(state.getMode()).isEqualTo(TlsCaptureMode.CONTINUOUS);
                assertThat(state.getGateways()).hasSize(1);
                assertThat(state.getGateways().getFirst().getPqcCapable()).isTrue();
            });
    }

    @Test
    void should_omit_gateways_on_get_and_put_when_caller_lacks_environment_instance_read_permission() {
        when(
            permissionService.hasPermission(any(), eq(RolePermission.ENVIRONMENT_INSTANCE), eq(ENVIRONMENT), eq(RolePermissionAction.READ))
        ).thenReturn(false);

        var getResponse = tlsCaptureTarget.request().get();
        assertThat(getResponse)
            .hasStatus(OK_200)
            .asEntity(TlsCaptureState.class)
            .satisfies(state -> assertThat(state.getGateways()).isEmpty());

        var payload = new UpdateTlsCaptureSettings()
            .enabled(true)
            .mode(TlsCaptureMode.CONTINUOUS)
            .includePlainHttp(true)
            .includeCertificateMetadata(true);
        var putResponse = tlsCaptureTarget.request().put(Entity.json(payload));
        assertThat(putResponse)
            .hasStatus(OK_200)
            .asEntity(TlsCaptureState.class)
            .satisfies(state -> {
                assertThat(state.getEnabled()).isTrue();
                assertThat(state.getGateways()).isEmpty();
            });
    }

    @Test
    void should_return_403_on_get_when_user_lacks_both_settings_and_platform_read_permissions() {
        when(
            permissionService.hasPermission(any(), eq(RolePermission.ENVIRONMENT_SETTINGS), eq(ENVIRONMENT), eq(RolePermissionAction.READ))
        ).thenReturn(false);
        when(
            permissionService.hasPermission(any(), eq(RolePermission.ENVIRONMENT_PLATFORM), eq(ENVIRONMENT), eq(RolePermissionAction.READ))
        ).thenReturn(false);

        var response = tlsCaptureTarget.request().get();

        assertThat(response).hasStatus(FORBIDDEN_403);
    }

    @Test
    void should_update_settings_and_return_active_state() {
        var payload = new UpdateTlsCaptureSettings()
            .enabled(true)
            .mode(TlsCaptureMode.SNAPSHOT)
            .snapshotDurationHours(24)
            .includePlainHttp(true)
            .includeCertificateMetadata(false);

        var response = tlsCaptureTarget.request().put(Entity.json(payload));

        assertThat(response)
            .hasStatus(OK_200)
            .asEntity(TlsCaptureState.class)
            .satisfies(state -> {
                assertThat(state.getEnabled()).isTrue();
                assertThat(state.getMode()).isEqualTo(TlsCaptureMode.SNAPSHOT);
                assertThat(state.getSnapshotDurationHours()).isEqualTo(24);
                assertThat(state.getExpiresAt()).isNotNull();
                assertThat(state.getIncludeCertificateMetadata()).isFalse();
                assertThat(state.getGateways().getFirst().getCaptureHookActive()).isTrue();
            });
    }

    @Test
    void should_return_400_for_invalid_snapshot_duration_or_missing_body() {
        var missingDuration = new UpdateTlsCaptureSettings().enabled(true).mode(TlsCaptureMode.SNAPSHOT);
        assertThat(tlsCaptureTarget.request().put(Entity.json(missingDuration))).hasStatus(BAD_REQUEST_400);

        var belowMin = new UpdateTlsCaptureSettings().enabled(true).mode(TlsCaptureMode.SNAPSHOT).snapshotDurationHours(0);
        assertThat(tlsCaptureTarget.request().put(Entity.json(belowMin))).hasStatus(BAD_REQUEST_400);

        var aboveMax = new UpdateTlsCaptureSettings().enabled(true).mode(TlsCaptureMode.SNAPSHOT).snapshotDurationHours(8761);
        assertThat(tlsCaptureTarget.request().put(Entity.json(aboveMax))).hasStatus(BAD_REQUEST_400);

        assertThat(tlsCaptureTarget.request().put(Entity.entity("", MediaType.APPLICATION_JSON_TYPE))).hasStatus(BAD_REQUEST_400);
    }

    @Test
    void should_return_403_when_user_lacks_settings_update_permission() {
        when(
            permissionService.hasPermission(
                any(),
                eq(RolePermission.ENVIRONMENT_SETTINGS),
                eq(ENVIRONMENT),
                eq(RolePermissionAction.UPDATE)
            )
        ).thenReturn(false);

        var payload = new UpdateTlsCaptureSettings().enabled(true).mode(TlsCaptureMode.CONTINUOUS);

        var response = tlsCaptureTarget.request().put(Entity.json(payload));

        assertThat(response).hasStatus(FORBIDDEN_403);
    }

    @Test
    void should_return_403_on_get_and_put_when_feature_flag_is_disabled() {
        parametersQueryService.reset();

        var getResponse = tlsCaptureTarget.request().get();
        assertThat(getResponse).hasStatus(FORBIDDEN_403);

        var payload = new UpdateTlsCaptureSettings().enabled(true).mode(TlsCaptureMode.CONTINUOUS);
        var putResponse = tlsCaptureTarget.request().put(Entity.json(payload));
        assertThat(putResponse).hasStatus(FORBIDDEN_403);
    }
}
