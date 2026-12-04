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
package io.gravitee.rest.api.service.impl.upgrade.upgrader;

import static io.gravitee.rest.api.model.permissions.RoleScope.AI_HUB;
import static io.gravitee.rest.api.service.common.DefaultRoleEntityDefinition.AI_HUB_ROLE_OWNER;
import static io.gravitee.rest.api.service.common.DefaultRoleEntityDefinition.AI_HUB_ROLE_USER;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.gravitee.node.api.upgrader.UpgraderException;
import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.repository.management.api.OrganizationRepository;
import io.gravitee.repository.management.model.Organization;
import io.gravitee.rest.api.model.RoleEntity;
import io.gravitee.rest.api.model.permissions.AiHubPermission;
import io.gravitee.rest.api.service.RoleService;
import io.gravitee.rest.api.service.common.ExecutionContext;
import io.gravitee.rest.api.service.common.GraviteeContext;
import java.util.Arrays;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class AiHubRolesUpgraderTest {

    private static final String ORGANIZATION_ID = GraviteeContext.getDefaultOrganization();

    private static final Set<AiHubPermission> USER_READS = Set.of(
        AiHubPermission.DEFINITION,
        AiHubPermission.MEMBER,
        AiHubPermission.MODEL,
        AiHubPermission.ROUTING,
        AiHubPermission.TOOL,
        AiHubPermission.ACCESS,
        AiHubPermission.BUDGET
    );

    @InjectMocks
    AiHubRolesUpgrader upgrader;

    @Mock
    RoleService roleService;

    @Mock
    OrganizationRepository organizationRepository;

    @Test
    void should_fail_the_upgrade_when_the_organizations_cannot_be_read() throws TechnicalException {
        // Given
        when(organizationRepository.findAll()).thenThrow(new RuntimeException());

        // When / Then
        assertThatThrownBy(() -> upgrader.upgrade()).isInstanceOf(UpgraderException.class);
    }

    @Test
    void should_create_the_ai_hub_roles_an_organization_does_not_have() throws UpgraderException, TechnicalException {
        // Given
        var organization = givenOrganization();
        when(roleService.findByScopeAndName(AI_HUB, AI_HUB_ROLE_OWNER.getName(), ORGANIZATION_ID)).thenReturn(Optional.empty());
        when(roleService.findByScopeAndName(AI_HUB, AI_HUB_ROLE_USER.getName(), ORGANIZATION_ID)).thenReturn(Optional.empty());

        // When
        upgrader.upgrade();

        // Then
        var executionContext = new ExecutionContext(organization);
        verify(roleService).create(executionContext, AI_HUB_ROLE_OWNER);
        verify(roleService).create(executionContext, AI_HUB_ROLE_USER);
        verify(roleService).createOrUpdateSystemRoles(executionContext, ORGANIZATION_ID);
    }

    @Test
    void should_leave_the_ai_hub_roles_an_organization_already_has() throws UpgraderException, TechnicalException {
        // Given
        givenOrganization();
        when(roleService.findByScopeAndName(AI_HUB, AI_HUB_ROLE_OWNER.getName(), ORGANIZATION_ID)).thenReturn(
            Optional.of(new RoleEntity())
        );
        when(roleService.findByScopeAndName(AI_HUB, AI_HUB_ROLE_USER.getName(), ORGANIZATION_ID)).thenReturn(Optional.of(new RoleEntity()));

        // When
        upgrader.upgrade();

        // Then
        verify(roleService, never()).create(any(), eq(AI_HUB_ROLE_OWNER));
        verify(roleService, never()).create(any(), eq(AI_HUB_ROLE_USER));
        verify(roleService).createOrUpdateSystemRoles(any(), eq(ORGANIZATION_ID));
    }

    @Test
    void should_let_the_owner_do_everything_on_every_part_of_the_hub() {
        assertThat(AI_HUB_ROLE_OWNER.getPermissions()).containsOnlyKeys(
            Arrays.stream(AiHubPermission.values()).map(AiHubPermission::getName).toArray(String[]::new)
        );
        assertThat(AI_HUB_ROLE_OWNER.getPermissions().values()).allSatisfy(rights ->
            assertThat(rights).containsExactly('C', 'R', 'U', 'D')
        );
        assertThat(AI_HUB_ROLE_OWNER.isDefaultRole()).isFalse();
    }

    @Test
    void should_let_the_user_read_what_the_hub_offers_and_its_limits_only_and_be_the_role_a_member_gets_by_default() {
        assertThat(AI_HUB_ROLE_USER.getPermissions()).containsOnlyKeys(
            USER_READS.stream().map(AiHubPermission::getName).toArray(String[]::new)
        );
        assertThat(AI_HUB_ROLE_USER.getPermissions().values()).allSatisfy(rights -> assertThat(rights).containsExactly('R'));
        assertThat(AI_HUB_ROLE_USER.isDefaultRole()).isTrue();
    }

    @Test
    void should_use_the_ai_hub_roles_upgrader_order() {
        assertThat(upgrader.getOrder()).isEqualTo(UpgraderOrder.AI_HUB_ROLES_UPGRADER);
    }

    private Organization givenOrganization() throws TechnicalException {
        var organization = Organization.builder().id(ORGANIZATION_ID).build();
        when(organizationRepository.findAll()).thenReturn(Set.of(organization));
        return organization;
    }
}
