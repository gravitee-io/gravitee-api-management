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
package io.gravitee.gamma.rest.resources.settings;

import static io.gravitee.common.http.HttpStatusCode.FORBIDDEN_403;
import static io.gravitee.common.http.HttpStatusCode.OK_200;
import static io.gravitee.rest.api.service.common.DefaultRoleEntityDefinition.DEFAULT_ROLE_ORGANIZATION_USER;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.gravitee.gamma.rest.core.settings.SettingsFixture;
import io.gravitee.gamma.rest.resource.AbstractResourceTest;
import io.gravitee.gamma.rest.spring.ResourceContextConfiguration;
import io.gravitee.rest.api.model.MembershipMemberType;
import io.gravitee.rest.api.model.MembershipReferenceType;
import io.gravitee.rest.api.model.RoleEntity;
import io.gravitee.rest.api.model.permissions.OrganizationPermission;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import io.gravitee.rest.api.model.permissions.RoleScope;
import io.gravitee.rest.api.model.permissions.SystemRole;
import io.gravitee.rest.api.service.MembershipService;
import jakarta.inject.Inject;
import jakarta.ws.rs.core.Response;
import java.io.UncheckedIOException;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.test.context.ContextConfiguration;

@ContextConfiguration(classes = { ResourceContextConfiguration.class, SettingsTestConfiguration.class })
class SettingsResourceTest extends AbstractResourceTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    @Inject
    private SettingsFixture fixture;

    @Inject
    private MembershipService membershipService;

    @Override
    protected String contextPath() {
        return "/organizations";
    }

    @AfterEach
    void resetSettings() {
        fixture.reset();
        reset(membershipService);
    }

    @Test
    void should_read_the_settings_to_a_member_with_the_default_user_role() {
        // Given
        givenRoles(ORGANIZATION, defaultUserRole());
        fixture.otelStorage.givenTraceStorage(true);
        fixture.liveSessionSettings.givenMaxDuration(1_800_000);

        // When
        var response = settingsOf(ORGANIZATION);

        // Then
        assertThat(response.getStatus()).isEqualTo(OK_200);
        assertThat(response.readEntity(JsonNode.class)).isEqualTo(
            json(
                """
                { "otel": { "traceStorage": true, "logStorage": false }, "liveSessions": { "maxDuration": 1800000 } }
                """
            )
        );
    }

    @ParameterizedTest(name = "traces {0}, logs {1}")
    @CsvSource({ "false, false", "true, true", "true, false" })
    void should_tell_which_storage_the_management_api_is_configured_to_read(boolean traceStorage, boolean logStorage) {
        // Given
        givenRoles(ORGANIZATION, defaultUserRole());
        fixture.otelStorage.givenTraceStorage(traceStorage);
        fixture.otelStorage.givenLogStorage(logStorage);

        // When
        var otel = settingsOf(ORGANIZATION).readEntity(JsonNode.class).path("otel");

        // Then
        assertThat(otel).isEqualTo(JSON.createObjectNode().put("traceStorage", traceStorage).put("logStorage", logStorage));
    }

    @Test
    void should_read_sessions_of_an_hour_by_default() {
        // Given
        givenRoles(ORGANIZATION, defaultUserRole());

        // When
        var liveSessions = settingsOf(ORGANIZATION).readEntity(JsonNode.class).path("liveSessions");

        // Then
        assertThat(liveSessions).isEqualTo(json("{ \"maxDuration\": 3600000 }"));
    }

    @Test
    void should_read_the_settings_to_the_administrator_of_the_organization() {
        // Given
        givenRoles(
            ORGANIZATION,
            RoleEntity.builder().id("organization-admin").name(SystemRole.ADMIN.name()).scope(RoleScope.ORGANIZATION).system(true).build()
        );

        // When
        var response = settingsOf(ORGANIZATION);

        // Then
        assertThat(response.getStatus()).isEqualTo(OK_200);
    }

    /** The default roles can read the environments, a role an administrator edits may not. */
    @Test
    void should_read_the_settings_to_a_member_whose_role_cannot_read_the_environments() {
        // Given
        givenRoles(
            ORGANIZATION,
            RoleEntity.builder()
                .id("organization-auditor")
                .name("AUDITOR")
                .scope(RoleScope.ORGANIZATION)
                .permissions(Map.of(OrganizationPermission.ROLE.getName(), new char[] { RolePermissionAction.READ.getId() }))
                .build()
        );

        // When
        var response = settingsOf(ORGANIZATION);

        // Then
        assertThat(response.getStatus()).isEqualTo(OK_200);
    }

    @Test
    void should_refuse_a_caller_with_no_role_in_the_organization() {
        // When
        var response = settingsOf(ORGANIZATION);

        // Then
        assertThat(response.getStatus()).isEqualTo(FORBIDDEN_403);
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource({ "another organization, other-org", "an unknown organization, unknown-org" })
    void should_refuse_the_settings_of_an_organization_the_member_has_no_role_in(String caseName, String organizationId) {
        // Given
        givenRoles(ORGANIZATION, defaultUserRole());

        // When
        var response = settingsOf(organizationId);

        // Then
        assertThat(response.getStatus()).isEqualTo(FORBIDDEN_403);
    }

    private Response settingsOf(String organizationId) {
        return rootTarget(organizationId + "/settings").request().get();
    }

    private void givenRoles(String organizationId, RoleEntity... roles) {
        when(
            membershipService.getRoles(MembershipReferenceType.ORGANIZATION, organizationId, MembershipMemberType.USER, USER_NAME)
        ).thenReturn(Set.of(roles));
    }

    private static RoleEntity defaultUserRole() {
        return RoleEntity.builder()
            .id("organization-user")
            .name(DEFAULT_ROLE_ORGANIZATION_USER.getName())
            .scope(DEFAULT_ROLE_ORGANIZATION_USER.getScope())
            .defaultRole(true)
            .permissions(DEFAULT_ROLE_ORGANIZATION_USER.getPermissions())
            .build();
    }

    private static JsonNode json(String text) {
        try {
            return JSON.readTree(text);
        } catch (JsonProcessingException e) {
            throw new UncheckedIOException(e);
        }
    }
}
