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
package io.gravitee.rest.api.service.impl;

import static io.gravitee.rest.api.model.permissions.EnvironmentPermission.DOCUMENTATION;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.repository.management.api.RoleRepository;
import io.gravitee.repository.management.model.Role;
import io.gravitee.repository.management.model.RoleReferenceType;
import io.gravitee.repository.management.model.RoleScope;
import io.gravitee.rest.api.model.RoleEntity;
import io.gravitee.rest.api.model.UpdateRoleEntity;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import io.gravitee.rest.api.model.settings.ConsoleConfigEntity;
import io.gravitee.rest.api.model.settings.Enabled;
import io.gravitee.rest.api.model.settings.Management;
import io.gravitee.rest.api.service.AuditService;
import io.gravitee.rest.api.service.ConfigService;
import io.gravitee.rest.api.service.MembershipService;
import io.gravitee.rest.api.service.common.GraviteeContext;
import io.gravitee.rest.api.service.exceptions.RoleNotFoundException;
import java.util.Collections;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

/**
 * @author Nicolas GERAUD (nicolas.geraud at graviteesource.com)
 * @author GraviteeSource Team
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class RoleService_UpdateTest {

    @InjectMocks
    private RoleServiceImpl roleService = new RoleServiceImpl();

    @Mock
    private RoleRepository mockRoleRepository;

    @Mock
    private AuditService auditService;

    @Mock
    private ConfigService configService;

    @Mock
    private MembershipService membershipService;

    @Test
    public void shouldUpdate() throws TechnicalException {
        UpdateRoleEntity updateRoleEntityMock = mock(UpdateRoleEntity.class);
        when(updateRoleEntityMock.getId()).thenReturn("updated_mock_role");
        when(updateRoleEntityMock.getName()).thenReturn("update mock role");
        when(updateRoleEntityMock.getScope()).thenReturn(io.gravitee.rest.api.model.permissions.RoleScope.ENVIRONMENT);
        when(updateRoleEntityMock.getPermissions()).thenReturn(
            Collections.singletonMap(DOCUMENTATION.getName(), new char[] { RolePermissionAction.CREATE.getId() })
        );
        Role roleMock = mock(Role.class);
        when(roleMock.getId()).thenReturn("updated_mock_role");
        when(roleMock.getName()).thenReturn("new mock role");
        when(roleMock.getScope()).thenReturn(RoleScope.ENVIRONMENT);
        when(roleMock.getPermissions()).thenReturn(new int[] { 3008 });
        when(roleMock.getReferenceType()).thenReturn(RoleReferenceType.ORGANIZATION);
        when(roleMock.getReferenceId()).thenReturn(GraviteeContext.getCurrentOrganization());
        when(
            mockRoleRepository.update(
                argThat(
                    role ->
                        role.getReferenceId().equals(GraviteeContext.getCurrentOrganization()) &&
                        role.getReferenceType() == RoleReferenceType.ORGANIZATION
                )
            )
        ).thenReturn(roleMock);

        when(mockRoleRepository.findById("updated_mock_role")).thenReturn(Optional.of(roleMock));

        ConsoleConfigEntity consoleConfig = new ConsoleConfigEntity();
        Management management = new Management();
        management.setSystemRoleEdition(new Enabled(true));
        consoleConfig.setManagement(management);
        when(configService.getConsoleConfig(any())).thenReturn(consoleConfig);

        RoleEntity entity = roleService.update(GraviteeContext.getExecutionContext(), updateRoleEntityMock);

        assertNotNull(entity, "no entoty created");
        assertEquals("updated_mock_role", entity.getId(), "invalid id");
        assertEquals("new mock role", entity.getName(), "invalid name");
        assertEquals(io.gravitee.rest.api.model.permissions.RoleScope.ENVIRONMENT, entity.getScope(), "invalid scope");
        assertFalse(entity.getPermissions().isEmpty(), "no permissions found");
        assertTrue(entity.getPermissions().containsKey(DOCUMENTATION.getName()), "invalid Permission name");
        char[] perms = entity.getPermissions().get(DOCUMENTATION.getName());
        assertEquals(1, perms.length, "not enough permissions");
        assertEquals(RolePermissionAction.CREATE.getId(), perms[0], "not the good permission");
        verify(membershipService).invalidateCacheForRoleAndSendCommand("updated_mock_role", GraviteeContext.getExecutionContext());
    }

    @Test
    public void shouldNotUpdateIfNotExists() throws TechnicalException {
        assertThrows(RoleNotFoundException.class, () -> {
            UpdateRoleEntity updateRoleEntityMock = mock(UpdateRoleEntity.class);
            when(updateRoleEntityMock.getId()).thenReturn("updated_mock_role");
            when(updateRoleEntityMock.getName()).thenReturn("update mock role");
            when(updateRoleEntityMock.getScope()).thenReturn(io.gravitee.rest.api.model.permissions.RoleScope.ENVIRONMENT);

            when(mockRoleRepository.findById("updated_mock_role")).thenReturn(Optional.empty());

            ConsoleConfigEntity consoleConfig = new ConsoleConfigEntity();
            Management management = new Management();
            management.setSystemRoleEdition(new Enabled(true));
            consoleConfig.setManagement(management);
            when(configService.getConsoleConfig(any())).thenReturn(consoleConfig);

            roleService.update(GraviteeContext.getExecutionContext(), updateRoleEntityMock);

            fail("should fail because not exists");
        });
    }
}
