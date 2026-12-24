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
package io.gravitee.rest.api.service.common;

import static io.gravitee.rest.api.model.permissions.RolePermissionAction.CREATE;
import static io.gravitee.rest.api.model.permissions.RolePermissionAction.DELETE;
import static io.gravitee.rest.api.model.permissions.RolePermissionAction.READ;
import static io.gravitee.rest.api.model.permissions.RolePermissionAction.UPDATE;
import static io.gravitee.rest.api.service.common.DefaultRoleEntityDefinition.DEFAULT_ROLE_API_USER;
import static io.gravitee.rest.api.service.common.DefaultRoleEntityDefinition.DEFAULT_ROLE_ENVIRONMENT_USER;
import static io.gravitee.rest.api.service.common.DefaultRoleEntityDefinition.ROLE_API_OWNER;
import static io.gravitee.rest.api.service.common.DefaultRoleEntityDefinition.ROLE_API_REVIEWER;
import static io.gravitee.rest.api.service.common.DefaultRoleEntityDefinition.ROLE_ENVIRONMENT_API_PUBLISHER;
import static io.gravitee.rest.api.service.common.DefaultRoleEntityDefinition.ROLE_ENVIRONMENT_EDGE_MANAGER;
import static io.gravitee.rest.api.service.common.DefaultRoleEntityDefinition.ROLE_ENVIRONMENT_FEDERATION_AGENT;
import static io.gravitee.rest.api.service.common.DefaultRoleEntityDefinition.ROLE_ENVIRONMENT_GAMMA_AUTHZ_ADMIN;
import static io.gravitee.rest.api.service.common.DefaultRoleEntityDefinition.ROLE_ENVIRONMENT_GAMMA_IDENTITY_ADMIN;
import static io.gravitee.rest.api.service.common.DefaultRoleEntityDefinition.apiPrimaryOwnerPermissions;
import static org.assertj.core.api.Assertions.assertThat;

import io.gravitee.rest.api.model.permissions.ApiPermission;
import io.gravitee.rest.api.model.permissions.EnvironmentPermission;
import io.gravitee.rest.api.model.permissions.Permission;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class DefaultRoleEntityDefinitionTest {

    @Test
    void default_environment_user_role_grants_read_and_update_on_hitl_decisions_only() {
        Map<String, char[]> permissions = DEFAULT_ROLE_ENVIRONMENT_USER.getPermissions();

        assertThat(permissions.get(EnvironmentPermission.HITL_DECISIONS.getName())).containsExactlyInAnyOrder(READ.getId(), UPDATE.getId());
        assertThat(permissions).doesNotContainKeys(
            EnvironmentPermission.HITL_RULES.getName(),
            EnvironmentPermission.HITL_NOTIFICATIONS.getName()
        );
    }

    @Test
    void no_default_environment_role_grants_the_client_certificate_permission() {
        // The environment ADMIN system role holds every environment permission; a signing service gets a custom role.
        String clientCertificate = EnvironmentPermission.CLIENT_CERTIFICATE.getName();

        assertThat(DEFAULT_ROLE_ENVIRONMENT_USER.getPermissions()).doesNotContainKey(clientCertificate);
        assertThat(ROLE_ENVIRONMENT_API_PUBLISHER.getPermissions()).doesNotContainKey(clientCertificate);
        assertThat(ROLE_ENVIRONMENT_FEDERATION_AGENT.getPermissions()).doesNotContainKey(clientCertificate);
        assertThat(ROLE_ENVIRONMENT_EDGE_MANAGER.getPermissions()).doesNotContainKey(clientCertificate);
        assertThat(ROLE_ENVIRONMENT_GAMMA_IDENTITY_ADMIN.getPermissions()).doesNotContainKey(clientCertificate);
        assertThat(ROLE_ENVIRONMENT_GAMMA_AUTHZ_ADMIN.getPermissions()).doesNotContainKey(clientCertificate);
    }

    @Test
    void no_default_environment_role_grants_the_federated_subscription_permission() {
        // The environment ADMIN system role holds every environment permission.
        String federatedSubscription = EnvironmentPermission.FEDERATED_SUBSCRIPTION.getName();

        assertThat(
            List.of(
                DEFAULT_ROLE_ENVIRONMENT_USER,
                ROLE_ENVIRONMENT_API_PUBLISHER,
                ROLE_ENVIRONMENT_FEDERATION_AGENT,
                ROLE_ENVIRONMENT_EDGE_MANAGER,
                ROLE_ENVIRONMENT_GAMMA_IDENTITY_ADMIN,
                ROLE_ENVIRONMENT_GAMMA_AUTHZ_ADMIN
            )
        ).allSatisfy(role -> assertThat(role.getPermissions()).doesNotContainKey(federatedSubscription));
    }

    @Test
    void default_api_publisher_role_reads_guardrails_only() {
        assertThat(ROLE_ENVIRONMENT_API_PUBLISHER.getPermissions().get(EnvironmentPermission.GUARDRAIL.getName())).containsExactly(
            READ.getId()
        );
    }

    @Test
    void default_environment_user_role_grants_no_documentation_management() {
        assertThat(DEFAULT_ROLE_ENVIRONMENT_USER.getPermissions()).doesNotContainKey(EnvironmentPermission.DOCUMENTATION.getName());
    }

    @Test
    void only_the_api_owner_role_grants_crud_on_live_sessions() {
        String liveSession = ApiPermission.LIVE_SESSION.getName();

        assertThat(ROLE_API_OWNER.getPermissions().get(liveSession)).containsExactlyInAnyOrder(
            CREATE.getId(),
            READ.getId(),
            UPDATE.getId(),
            DELETE.getId()
        );
        assertThat(DEFAULT_ROLE_API_USER.getPermissions()).doesNotContainKey(liveSession);
        assertThat(ROLE_API_REVIEWER.getPermissions()).doesNotContainKey(liveSession);
    }

    @Test
    void api_primary_owner_holds_every_api_permission_but_reviews() {
        Permission[] expected = EnumSet.complementOf(EnumSet.of(ApiPermission.REVIEWS)).toArray(Permission[]::new);

        assertThat(apiPrimaryOwnerPermissions())
            .containsExactlyInAnyOrder(expected)
            .contains(ApiPermission.LIVE_SESSION)
            .isNotSameAs(apiPrimaryOwnerPermissions());
    }
}
