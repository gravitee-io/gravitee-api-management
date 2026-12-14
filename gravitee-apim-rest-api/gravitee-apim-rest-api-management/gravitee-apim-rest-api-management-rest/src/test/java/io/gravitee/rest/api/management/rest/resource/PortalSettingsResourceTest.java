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
package io.gravitee.rest.api.management.rest.resource;

import static io.gravitee.common.http.HttpStatusCode.BAD_REQUEST_400;
import static io.gravitee.common.http.HttpStatusCode.FORBIDDEN_403;
import static io.gravitee.common.http.HttpStatusCode.NOT_FOUND_404;
import static io.gravitee.common.http.HttpStatusCode.OK_200;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.JsonNode;
import io.gravitee.rest.api.model.permissions.RolePermission;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import io.gravitee.rest.api.model.settings.BrandedSenderConfig;
import io.gravitee.rest.api.model.settings.Email;
import io.gravitee.rest.api.model.settings.Enabled;
import io.gravitee.rest.api.model.settings.PortalSettingsEntity;
import io.gravitee.rest.api.service.common.ExecutionContext;
import io.gravitee.rest.api.service.exceptions.EnvironmentNotFoundException;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Validation;
import jakarta.ws.rs.client.Entity;
import jakarta.ws.rs.client.WebTarget;
import jakarta.ws.rs.core.Response;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/**
 * @author GraviteeSource Team
 */
public class PortalSettingsResourceTest extends AbstractResourceTest {

    private static final String CERTIFICATE_SETTINGS =
        "{\"portalNext\": {\"csrUpload\": {\"enabled\": true}, \"certificateDownload\": {\"enabled\": false}}}";

    @Override
    protected String contextPath() {
        return "";
    }

    private WebTarget settingsTarget() {
        return envTarget("settings");
    }

    @BeforeEach
    public void init() {
        reset(configService, environmentService);
    }

    @Test
    void should_ignore_the_root_preference_when_saving_other_settings_through_the_legacy_portal_endpoint() {
        var response = envTarget("portal")
            .request()
            .post(Entity.json("{\"portalNextDefaultAtRoot\":false,\"company\":{\"name\":\"Updated\"}}"));

        assertEquals(OK_200, response.getStatus());
        var settings = ArgumentCaptor.forClass(PortalSettingsEntity.class);
        verify(configService).save(any(ExecutionContext.class), settings.capture());
        assertNull(settings.getValue().getPortalNextDefaultAtRoot());
        assertEquals("Updated", settings.getValue().getCompany().getName());
    }

    @Test
    void should_require_read_permission_before_resetting_and_returning_all_settings() {
        when(
            permissionService.hasPermission(any(), eq(RolePermission.ENVIRONMENT_SETTINGS), any(), eq(RolePermissionAction.READ))
        ).thenReturn(false);

        var response = settingsTarget().path("portal-next/default-at-root/reset").request().post(Entity.json(""));

        assertEquals(FORBIDDEN_403, response.getStatus());
        verify(configService, never()).resetPortalNextDefaultAtRoot(any());
    }

    @Test
    void should_reset_the_root_preference_and_return_inherited_settings() {
        var refreshed = new PortalSettingsEntity();
        when(configService.resetPortalNextDefaultAtRoot(any())).thenReturn(refreshed);

        var response = settingsTarget().path("portal-next/default-at-root/reset").request().post(Entity.json(""));

        assertEquals(OK_200, response.getStatus());
        var result = response.readEntity(JsonNode.class);
        assertTrue(result.get("portalNextDefaultAtRootInherited").asBoolean());
        assertFalse(result.has("portalNextDefaultAtRoot"));
    }

    @Test
    void should_reject_non_boolean_preferences_instead_of_coercing_them() {
        for (String value : List.of("1", "\"true\"", "\"false\"")) {
            var response = settingsTarget().request().post(Entity.json("{\"portalNextDefaultAtRoot\":" + value + "}"));
            assertEquals(BAD_REQUEST_400, response.getStatus(), value);
        }
        verify(configService, never()).save(any(), any(PortalSettingsEntity.class));
    }

    @Test
    void should_pass_an_explicit_classic_preference_to_the_service() {
        var response = settingsTarget().request().post(Entity.json("{\"portalNextDefaultAtRoot\":false}"));

        assertEquals(OK_200, response.getStatus());
        var settings = ArgumentCaptor.forClass(PortalSettingsEntity.class);
        verify(configService).save(any(ExecutionContext.class), settings.capture());
        assertFalse(settings.getValue().getPortalNextDefaultAtRoot());
    }

    @Test
    void should_allow_unrelated_edits_when_the_request_echoes_the_saved_preference_without_update_permission() {
        when(
            permissionService.hasPermission(any(), eq(RolePermission.ENVIRONMENT_SETTINGS), any(), eq(RolePermissionAction.UPDATE))
        ).thenReturn(false);
        when(configService.getPortalNextDefaultAtRoot(any())).thenReturn(false);

        var response = settingsTarget().request().post(Entity.json("{\"portalNextDefaultAtRoot\":false}"));

        assertEquals(OK_200, response.getStatus());
        assertFalse(response.readEntity(JsonNode.class).get("portalNextDefaultAtRoot").booleanValue());
        verify(configService).save(any(ExecutionContext.class), any(PortalSettingsEntity.class));
    }

    @Test
    void should_return_the_stored_preference_when_the_client_omits_it_or_sends_null() {
        when(configService.getPortalNextDefaultAtRoot(any())).thenReturn(true);
        for (String payload : List.of("{}", "{\"portalNextDefaultAtRoot\":null,\"portalNextDefaultAtRootInherited\":true}")) {
            var response = settingsTarget().request().post(Entity.json(payload));

            assertEquals(OK_200, response.getStatus());
            var result = response.readEntity(JsonNode.class);
            assertTrue(result.get("portalNextDefaultAtRoot").booleanValue());
            assertFalse(result.get("portalNextDefaultAtRootInherited").booleanValue());
        }
    }

    @Test
    void should_deny_reading_the_preference_without_settings_read_permission() {
        when(
            permissionService.hasPermission(any(), eq(RolePermission.ENVIRONMENT_SETTINGS), any(), eq(RolePermissionAction.READ))
        ).thenReturn(false);

        assertEquals(FORBIDDEN_403, settingsTarget().request().get().getStatus());
        verify(configService, never()).getPortalSettings(any());
    }

    @Test
    void should_require_update_permission_to_change_or_reset_the_root_preference() {
        when(
            permissionService.hasPermission(any(), eq(RolePermission.ENVIRONMENT_SETTINGS), any(), eq(RolePermissionAction.UPDATE))
        ).thenReturn(false);

        when(configService.getPortalNextDefaultAtRoot(any())).thenReturn(true);
        var save = settingsTarget().request().post(Entity.json("{\"portalNextDefaultAtRoot\":false}"));
        var reset = settingsTarget().path("portal-next/default-at-root/reset").request().post(Entity.json(""));

        assertEquals(FORBIDDEN_403, save.getStatus());
        assertEquals(FORBIDDEN_403, reset.getStatus());
        verify(configService, never()).save(any(), any(PortalSettingsEntity.class));
        verify(configService, never()).resetPortalNextDefaultAtRoot(any());
    }

    @Test
    public void shouldResetBrandedSendersAndReturnRefreshedInheritedSettings() {
        PortalSettingsEntity refreshed = new PortalSettingsEntity();
        refreshed.getEmail().setBrandedSendersInherited(true);
        when(configService.resetPortalBrandedSenders(any(ExecutionContext.class))).thenReturn(refreshed);

        final Response response = settingsTarget().path("email/branded-senders/reset").request().post(Entity.json(""));
        response.bufferEntity();

        assertEquals(OK_200, response.getStatus(), response.readEntity(String.class));
        assertTrue(response.readEntity(PortalSettingsEntity.class).getEmail().isBrandedSendersInherited());
        verify(configService).resetPortalBrandedSenders(any(ExecutionContext.class));
    }

    @Test
    public void shouldReturn404WhenEnvironmentDoesNotExist() {
        when(environmentService.findById(any())).thenThrow(new EnvironmentNotFoundException("unknown-env"));

        final Response response = settingsTarget().path("email/branded-senders/reset").request().post(Entity.json(""));

        assertEquals(NOT_FOUND_404, response.getStatus(), response.readEntity(String.class));
        verify(configService, never()).resetPortalBrandedSenders(any(ExecutionContext.class));
    }

    @Test
    public void shouldReturn403WhenMissingUpdatePermission() {
        when(permissionService.hasPermission(any(), any(), any(), any())).thenReturn(false);

        final Response response = settingsTarget().path("email/branded-senders/reset").request().post(Entity.json(""));

        assertEquals(FORBIDDEN_403, response.getStatus(), response.readEntity(String.class));
        verify(configService, never()).resetPortalBrandedSenders(any(ExecutionContext.class));
    }

    @Test
    public void shouldLetTheServiceDecideOnSenderValuesWhenSaving() {
        // The console sends the whole settings object back, including sender values locked by gravitee.yml or stored
        // before the sender checks got stricter. The request-level validation must not reject them, or no setting on
        // the page can be saved; the service validates only the sender values that are actually changed.
        PortalSettingsEntity settings = new PortalSettingsEntity();
        settings.getEmail().setFrom("\"user@my.domain\"");
        settings
            .getEmail()
            .setBrandedSenders(
                List.of(BrandedSenderConfig.builder().domains(List.of("example.com")).from("Example, Inc <noreply@example.com>").build())
            );

        final Response response = settingsTarget().request().post(Entity.json(settings));

        assertEquals(OK_200, response.getStatus(), response.readEntity(String.class));
        verify(configService).save(any(ExecutionContext.class), any(PortalSettingsEntity.class));
    }

    @Test
    public void shouldReturn400WhenTheServiceRejectsAnEditedSender() {
        var violations = Validation.buildDefaultValidatorFactory().getValidator().validateValue(Email.class, "from", "not-an-email");
        doThrow(new ConstraintViolationException(violations))
            .when(configService)
            .save(any(ExecutionContext.class), any(PortalSettingsEntity.class));

        final Response response = settingsTarget().request().post(Entity.json(new PortalSettingsEntity()));

        assertEquals(BAD_REQUEST_400, response.getStatus());
        assertEquals(
            "must be a valid email address, optionally with a display name (e.g. \"Name <user@example.com>\")",
            response.readEntity(JsonNode.class).get("message").asText()
        );
    }

    @Test
    public void should_save_csr_upload_and_certificate_download() {
        final Response response = settingsTarget().request().post(Entity.json(CERTIFICATE_SETTINGS));

        assertEquals(OK_200, response.getStatus(), response.readEntity(String.class));
        ArgumentCaptor<PortalSettingsEntity> saved = ArgumentCaptor.forClass(PortalSettingsEntity.class);
        verify(configService).save(any(ExecutionContext.class), saved.capture());
        assertTrue(saved.getValue().getPortalNext().getCsrUpload().isEnabled());
        assertFalse(saved.getValue().getPortalNext().getCertificateDownload().isEnabled());
    }

    @Test
    public void should_return_csr_upload_and_certificate_download() {
        PortalSettingsEntity settings = new PortalSettingsEntity();
        settings.getPortalNext().setCsrUpload(new Enabled(true));
        settings.getPortalNext().setCertificateDownload(new Enabled(false));
        when(configService.getPortalSettings(any(ExecutionContext.class))).thenReturn(settings);

        final Response response = settingsTarget().request().get();

        assertEquals(OK_200, response.getStatus());
        JsonNode portalNext = response.readEntity(JsonNode.class).get("portalNext");
        assertTrue(portalNext.get("csrUpload").get("enabled").asBoolean());
        assertFalse(portalNext.get("certificateDownload").get("enabled").asBoolean());
    }

    @Test
    public void should_refuse_to_save_without_the_environment_settings_permission() {
        when(
            permissionService.hasPermission(
                any(),
                eq(RolePermission.ENVIRONMENT_SETTINGS),
                any(),
                eq(RolePermissionAction.CREATE),
                eq(RolePermissionAction.UPDATE),
                eq(RolePermissionAction.DELETE)
            )
        ).thenReturn(false);

        final Response response = settingsTarget().request().post(Entity.json(CERTIFICATE_SETTINGS));

        assertEquals(FORBIDDEN_403, response.getStatus());
        verify(configService, never()).save(any(ExecutionContext.class), any(PortalSettingsEntity.class));
    }
}
