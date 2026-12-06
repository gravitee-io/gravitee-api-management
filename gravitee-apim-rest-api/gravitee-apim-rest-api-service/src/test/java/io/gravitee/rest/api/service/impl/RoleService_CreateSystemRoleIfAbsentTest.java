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

import static io.gravitee.rest.api.model.permissions.RoleScope.API;
import static io.gravitee.rest.api.model.permissions.RoleScope.APPLICATION;
import static io.gravitee.rest.api.model.permissions.RoleScope.ENVIRONMENT;
import static io.gravitee.rest.api.model.permissions.RoleScope.ORGANIZATION;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.repository.management.api.RoleRepository;
import io.gravitee.repository.management.model.Role;
import io.gravitee.repository.management.model.RoleReferenceType;
import io.gravitee.repository.management.model.RoleScope;
import io.gravitee.rest.api.model.NewRoleEntity;
import io.gravitee.rest.api.model.UpdateRoleEntity;
import io.gravitee.rest.api.model.permissions.ApiPermission;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import io.gravitee.rest.api.model.settings.ConsoleConfigEntity;
import io.gravitee.rest.api.model.settings.Enabled;
import io.gravitee.rest.api.model.settings.Management;
import io.gravitee.rest.api.service.AuditService;
import io.gravitee.rest.api.service.ConfigService;
import io.gravitee.rest.api.service.MembershipService;
import io.gravitee.rest.api.service.common.GraviteeContext;
import io.gravitee.rest.api.service.exceptions.SystemRoleRenameForbiddenException;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

@ExtendWith(MockitoExtension.class)
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class RoleService_CreateSystemRoleIfAbsentTest {

    private static final String ORGANIZATION_ID = GraviteeContext.getDefaultOrganization();

    private static final NewRoleEntity LOG_READER = new NewRoleEntity(
        "LOG_READER",
        "Reads the logs of an API.",
        API,
        false,
        Map.of(ApiPermission.LOG.getName(), new char[] { RolePermissionAction.READ.getId() })
    );

    @InjectMocks
    private RoleServiceImpl roleService = new RoleServiceImpl();

    @Mock
    private RoleRepository roleRepository;

    @Mock
    private AuditService auditService;

    @Mock
    private ConfigService configService;

    @Mock
    private MembershipService membershipService;

    @BeforeEach
    void setUp() throws TechnicalException {
        var management = new Management();
        management.setSystemRoleEdition(new Enabled(false));
        var consoleConfig = new ConsoleConfigEntity();
        consoleConfig.setManagement(management);
        when(configService.getConsoleConfig(any())).thenReturn(consoleConfig);
        when(roleRepository.create(any())).thenAnswer(invocation -> invocation.getArgument(0));
    }

    @Nested
    class CreateSystemRoleIfAbsent {

        @Test
        void should_create_the_role_as_a_system_role_of_the_organization() throws TechnicalException {
            // Given
            givenStoredLogReader(Optional.empty());

            // When
            roleService.createSystemRoleIfAbsent(GraviteeContext.getExecutionContext(), LOG_READER);

            // Then
            var created = ArgumentCaptor.forClass(Role.class);
            verify(roleRepository).create(created.capture());
            assertThat(created.getValue().getName()).isEqualTo("LOG_READER");
            assertThat(created.getValue().getScope()).isEqualTo(RoleScope.API);
            assertThat(created.getValue().isSystem()).isTrue();
            assertThat(created.getValue().isDefaultRole()).isFalse();
            assertThat(created.getValue().getReferenceId()).isEqualTo(ORGANIZATION_ID);
            assertThat(created.getValue().getPermissions()).containsExactly(
                ApiPermission.LOG.getMask() + RolePermissionAction.READ.getMask()
            );
        }

        @Test
        void should_leave_an_existing_role_of_that_name_as_it_is() throws TechnicalException {
            // Given
            givenStoredLogReader(
                Optional.of(Role.builder().id("edited").name("LOG_READER").scope(RoleScope.API).permissions(new int[0]).build())
            );

            // When
            roleService.createSystemRoleIfAbsent(GraviteeContext.getExecutionContext(), LOG_READER);

            // Then
            verify(roleRepository, never()).create(any());
            verify(roleRepository, never()).update(any());
        }

        @Test
        void should_keep_creating_a_role_through_create_as_a_non_system_role() throws TechnicalException {
            // Given
            when(roleRepository.findByScopeAndNameAndReferenceIdAndReferenceType(any(), any(), any(), any())).thenReturn(Optional.empty());

            // When
            roleService.create(GraviteeContext.getExecutionContext(), LOG_READER);

            // Then
            var created = ArgumentCaptor.forClass(Role.class);
            verify(roleRepository).create(created.capture());
            assertThat(created.getValue().isSystem()).isFalse();
        }

        @Test
        void should_create_the_role_under_an_id_of_its_organization_scope_and_name_so_that_two_nodes_cannot_both_store_one()
            throws TechnicalException {
            // Given
            when(roleRepository.findByScopeAndNameAndReferenceIdAndReferenceType(any(), any(), any(), any())).thenReturn(Optional.empty());

            // When
            roleService.createSystemRoleIfAbsent(GraviteeContext.getExecutionContext(), LOG_READER);

            // Then
            var created = ArgumentCaptor.forClass(Role.class);
            verify(roleRepository).create(created.capture());
            assertThat(created.getValue().getId())
                .isEqualTo(RoleServiceImpl.systemRoleId(ORGANIZATION_ID, LOG_READER))
                .isNotEqualTo(RoleServiceImpl.systemRoleId("other-org", LOG_READER));
        }

        @Test
        void should_leave_the_role_another_node_created_meanwhile_as_it_is() throws TechnicalException {
            // Given
            var stored = Role.builder().id("other-node").name("LOG_READER").scope(RoleScope.API).permissions(new int[0]).build();
            givenStoredLogReader(Optional.empty(), Optional.empty(), Optional.of(stored));
            when(roleRepository.create(any())).thenThrow(new IllegalStateException("duplicate key"));

            // When / Then
            assertThatCode(() ->
                roleService.createSystemRoleIfAbsent(GraviteeContext.getExecutionContext(), LOG_READER)
            ).doesNotThrowAnyException();
        }

        @Test
        void should_fail_when_the_role_could_not_be_stored_and_no_other_node_stored_it() throws TechnicalException {
            // Given
            when(roleRepository.findByScopeAndNameAndReferenceIdAndReferenceType(any(), any(), any(), any())).thenReturn(Optional.empty());
            when(roleRepository.create(any())).thenThrow(new IllegalStateException("store down"));

            // When / Then
            assertThatThrownBy(() -> roleService.createSystemRoleIfAbsent(GraviteeContext.getExecutionContext(), LOG_READER)).hasMessage(
                "store down"
            );
        }

        @Test
        void should_find_the_role_under_the_name_it_is_stored_with_whatever_the_spelling_asked() throws TechnicalException {
            // Given
            var spelledOtherwise = new NewRoleEntity(" Log reader ", LOG_READER.getDescription(), API, false, LOG_READER.getPermissions());
            givenStoredLogReader(
                Optional.of(Role.builder().id("stored").name("LOG_READER").scope(RoleScope.API).permissions(new int[0]).build())
            );

            // When
            roleService.createSystemRoleIfAbsent(GraviteeContext.getExecutionContext(), spelledOtherwise);

            // Then
            verify(roleRepository, never()).create(any());
            assertThat(RoleServiceImpl.systemRoleId(ORGANIZATION_ID, spelledOtherwise)).isEqualTo(
                RoleServiceImpl.systemRoleId(ORGANIZATION_ID, LOG_READER)
            );
        }

        @Test
        void should_fail_with_the_store_s_refusal_when_the_role_cannot_be_read_back_either() throws TechnicalException {
            // Given
            when(roleRepository.findByScopeAndNameAndReferenceIdAndReferenceType(any(), any(), any(), any()))
                .thenReturn(Optional.empty(), Optional.empty())
                .thenThrow(new TechnicalException("store unreachable"));
            when(roleRepository.create(any())).thenThrow(new IllegalStateException("store down"));

            // When
            var thrown = catchThrowable(() -> roleService.createSystemRoleIfAbsent(GraviteeContext.getExecutionContext(), LOG_READER));

            // Then
            assertThat(thrown).hasMessage("store down");
            assertThat(thrown.getSuppressed()).hasSize(1);
        }

        @Test
        void should_refuse_a_default_role_since_everyone_of_the_scope_would_hold_it_for_good() {
            // Given
            var asDefault = new NewRoleEntity("LOG_READER", LOG_READER.getDescription(), API, true, LOG_READER.getPermissions());

            // When / Then
            assertThatThrownBy(() -> roleService.createSystemRoleIfAbsent(GraviteeContext.getExecutionContext(), asDefault)).isInstanceOf(
                IllegalArgumentException.class
            );
            verifyNoInteractions(roleRepository);
        }

        @Test
        void should_refuse_a_role_of_the_organization_or_environment_scope() {
            for (var scope : List.of(ORGANIZATION, ENVIRONMENT)) {
                // Given
                var role = new NewRoleEntity("READER", "Reads.", scope, false, Map.of());

                // When / Then
                assertThatThrownBy(() -> roleService.createSystemRoleIfAbsent(GraviteeContext.getExecutionContext(), role)).isInstanceOf(
                    IllegalArgumentException.class
                );
            }
            verifyNoInteractions(roleRepository);
        }
    }

    @Nested
    class Update {

        @Test
        void should_keep_a_system_role_undeletable_when_its_permissions_are_updated() throws TechnicalException {
            // Given
            givenStoredRole("log-reader", "LOG_READER", true);

            // When
            roleService.update(GraviteeContext.getExecutionContext(), anUpdate("log-reader", "LOG_READER"));

            // Then
            var updated = ArgumentCaptor.forClass(Role.class);
            verify(roleRepository).update(updated.capture());
            assertThat(updated.getValue().isSystem()).isTrue();
        }

        @Test
        void should_refuse_to_rename_a_system_role_so_that_it_is_still_found_under_its_name() throws TechnicalException {
            // Given
            givenStoredRole("log-reader", "LOG_READER", true);

            // When / Then
            assertThatThrownBy(() ->
                roleService.update(GraviteeContext.getExecutionContext(), anUpdate("log-reader", "LOGS"))
            ).isInstanceOf(SystemRoleRenameForbiddenException.class);
            verify(roleRepository, never()).update(any());
        }

        @Test
        void should_let_a_role_that_is_not_a_system_role_be_renamed() throws TechnicalException {
            // Given
            givenStoredRole("log-reader", "LOG_READER", false);

            // When
            roleService.update(GraviteeContext.getExecutionContext(), anUpdate("log-reader", "LOGS"));

            // Then
            var updated = ArgumentCaptor.forClass(Role.class);
            verify(roleRepository).update(updated.capture());
            assertThat(updated.getValue().getName()).isEqualTo("LOGS");
        }

        @Test
        void should_refuse_to_move_a_system_role_to_another_scope_so_that_it_is_still_found_in_its_own() throws TechnicalException {
            // Given
            givenStoredRole("log-reader", "LOG_READER", true);
            var update = anUpdate("log-reader", "LOG_READER");
            update.setScope(APPLICATION);

            // When / Then
            assertThatThrownBy(() -> roleService.update(GraviteeContext.getExecutionContext(), update))
                .isInstanceOf(SystemRoleRenameForbiddenException.class)
                .extracting(thrown -> ((SystemRoleRenameForbiddenException) thrown).getParameters())
                .isEqualTo(Map.of("scope", "API", "name", "LOG_READER"));
            verify(roleRepository, never()).update(any());
        }
    }

    @SafeVarargs
    private void givenStoredLogReader(Optional<Role> first, Optional<Role>... next) throws TechnicalException {
        when(
            roleRepository.findByScopeAndNameAndReferenceIdAndReferenceType(
                RoleScope.API,
                "LOG_READER",
                ORGANIZATION_ID,
                RoleReferenceType.ORGANIZATION
            )
        ).thenReturn(first, next);
    }

    private void givenStoredRole(String id, String name, boolean system) throws TechnicalException {
        var stored = Role.builder()
            .id(id)
            .name(name)
            .scope(RoleScope.API)
            .referenceType(RoleReferenceType.ORGANIZATION)
            .referenceId(ORGANIZATION_ID)
            .system(system)
            .permissions(new int[] { ApiPermission.LOG.getMask() + RolePermissionAction.READ.getMask() })
            .build();
        when(roleRepository.findById(id)).thenReturn(Optional.of(stored));
        when(roleRepository.update(any())).thenAnswer(invocation -> invocation.getArgument(0));
    }

    private static UpdateRoleEntity anUpdate(String id, String name) {
        var update = new UpdateRoleEntity();
        update.setId(id);
        update.setName(name);
        update.setScope(API);
        update.setPermissions(Map.of(ApiPermission.LOG.getName(), new char[] { RolePermissionAction.READ.getId() }));
        return update;
    }
}
