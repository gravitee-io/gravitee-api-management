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

import static io.gravitee.rest.api.model.permissions.RolePermissionAction.CREATE;
import static io.gravitee.rest.api.model.permissions.RolePermissionAction.DELETE;
import static io.gravitee.rest.api.model.permissions.RolePermissionAction.READ;
import static io.gravitee.rest.api.model.permissions.RolePermissionAction.UPDATE;
import static io.gravitee.rest.api.service.common.DefaultRoleEntityDefinition.ROLE_ENVIRONMENT_API_PUBLISHER;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import io.gravitee.repository.management.api.OrganizationRepository;
import io.gravitee.repository.management.model.Organization;
import io.gravitee.rest.api.model.RoleEntity;
import io.gravitee.rest.api.model.UpdateRoleEntity;
import io.gravitee.rest.api.model.permissions.EnvironmentPermission;
import io.gravitee.rest.api.model.permissions.RoleScope;
import io.gravitee.rest.api.service.RoleService;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.LoggerFactory;

@ExtendWith(MockitoExtension.class)
class ApiPublisherGuardrailReadOnlyUpgraderTest {

    private static final String ORGANIZATION_ID = "DEFAULT";
    private static final String GUARDRAIL = EnvironmentPermission.GUARDRAIL.getName();
    private static final String API = EnvironmentPermission.API.getName();

    @Mock
    RoleService roleService;

    @Mock
    OrganizationRepository organizationRepository;

    @Captor
    ArgumentCaptor<UpdateRoleEntity> roleCaptor;

    private final Logger logger = (Logger) LoggerFactory.getLogger(ApiPublisherGuardrailReadOnlyUpgrader.class);
    private final Level originalLevel = logger.getLevel();
    private final ListAppender<ILoggingEvent> logs = new ListAppender<>();

    ApiPublisherGuardrailReadOnlyUpgrader upgrader;

    @BeforeEach
    void setUp() {
        upgrader = new ApiPublisherGuardrailReadOnlyUpgrader(roleService, organizationRepository);
        logs.start();
        logger.addAppender(logs);
        logger.setLevel(Level.INFO);
    }

    @AfterEach
    void tearDown() {
        logger.detachAppender(logs);
        logger.setLevel(originalLevel);
    }

    @Test
    void should_leave_only_read_on_guardrails_to_an_api_publisher_holding_the_rights_it_was_given() throws Exception {
        givenTheApiPublisherRole(
            aPublisherWithGuardrailActions(new char[] { CREATE.getId(), READ.getId(), UPDATE.getId(), DELETE.getId() })
        );

        upgrader.upgrade();

        verify(roleService).update(any(), roleCaptor.capture());
        assertThat(roleCaptor.getValue().getName()).isEqualTo(ROLE_ENVIRONMENT_API_PUBLISHER.getName());
        assertThat(roleCaptor.getValue().getPermissions().get(GUARDRAIL)).containsExactly(READ.getId());
    }

    @Test
    void should_recognize_the_rights_it_was_given_whatever_their_order() throws Exception {
        givenTheApiPublisherRole(
            aPublisherWithGuardrailActions(new char[] { DELETE.getId(), UPDATE.getId(), READ.getId(), CREATE.getId() })
        );

        upgrader.upgrade();

        verify(roleService).update(any(), roleCaptor.capture());
        assertThat(roleCaptor.getValue().getPermissions().get(GUARDRAIL)).containsExactly(READ.getId());
    }

    @Test
    void should_report_success_so_that_it_runs_only_once() throws Exception {
        givenTheApiPublisherRole(
            aPublisherWithGuardrailActions(new char[] { CREATE.getId(), READ.getId(), UPDATE.getId(), DELETE.getId() })
        );

        assertThat(upgrader.upgrade()).isTrue();
    }

    @Test
    void should_change_nothing_when_run_again_on_what_it_wrote() throws Exception {
        var publisher = aPublisherWithGuardrailActions(new char[] { CREATE.getId(), READ.getId(), UPDATE.getId(), DELETE.getId() });
        givenTheApiPublisherRole(publisher);
        when(roleService.update(any(), any())).thenAnswer(invocation -> {
            publisher.setPermissions(invocation.<UpdateRoleEntity>getArgument(1).getPermissions());
            return publisher;
        });

        upgrader.upgrade();
        upgrader.upgrade();

        verify(roleService, times(1)).update(any(), any());
        assertThat(publisher.getPermissions().get(GUARDRAIL)).containsExactly(READ.getId());
    }

    @Test
    void should_leave_the_other_environment_roles_that_can_change_guardrails() throws Exception {
        char[] allActions = { CREATE.getId(), READ.getId(), UPDATE.getId(), DELETE.getId() };
        List<RoleEntity> roles = Arrays.asList(
            aRoleWithGuardrailActions(ROLE_ENVIRONMENT_API_PUBLISHER.getName(), allActions),
            aRoleWithGuardrailActions("ADMIN", allActions),
            aRoleWithGuardrailActions("GUARDRAIL_EDITOR", allActions)
        );
        when(organizationRepository.findAll()).thenReturn(Set.of(Organization.builder().id(ORGANIZATION_ID).build()));
        lenient()
            .when(roleService.findByScopeAndName(eq(RoleScope.ENVIRONMENT), anyString(), eq(ORGANIZATION_ID)))
            .thenAnswer(invocation ->
                roles
                    .stream()
                    .filter(role -> role.getName().equals(invocation.getArgument(1)))
                    .findFirst()
            );
        lenient().when(roleService.findByScope(RoleScope.ENVIRONMENT, ORGANIZATION_ID)).thenReturn(roles);
        lenient().when(roleService.findAllByOrganization(ORGANIZATION_ID)).thenReturn(roles);

        upgrader.upgrade();

        verify(roleService).update(any(), roleCaptor.capture());
        assertThat(roleCaptor.getAllValues())
            .extracting(UpdateRoleEntity::getName)
            .containsExactly(ROLE_ENVIRONMENT_API_PUBLISHER.getName());
    }

    @Test
    void should_keep_the_other_permissions_of_the_api_publisher() throws Exception {
        givenTheApiPublisherRole(
            aPublisherWithGuardrailActions(new char[] { CREATE.getId(), READ.getId(), UPDATE.getId(), DELETE.getId() })
        );

        upgrader.upgrade();

        verify(roleService).update(any(), roleCaptor.capture());
        assertThat(roleCaptor.getValue().getPermissions().get(API)).containsExactly(READ.getId());
    }

    @Test
    void should_leave_an_api_publisher_whose_guardrail_rights_an_administrator_changed() throws Exception {
        givenTheApiPublisherRole(aPublisherWithGuardrailActions(new char[] { CREATE.getId(), READ.getId(), UPDATE.getId() }));

        upgrader.upgrade();

        verify(roleService, never()).update(any(), any());
        assertThat(logLines(Level.WARN)).singleElement().asString().contains("can still change guardrails");
    }

    @Test
    void should_warn_about_a_changed_api_publisher_that_can_still_change_guardrails() throws Exception {
        givenTheApiPublisherRole(aPublisherWithGuardrailActions(new char[] { CREATE.getId() }));

        upgrader.upgrade();

        assertThat(logLines(Level.WARN)).singleElement().asString().contains("can still change guardrails");
    }

    @Test
    void should_not_warn_about_a_changed_api_publisher_that_cannot_change_guardrails() throws Exception {
        givenTheApiPublisherRole(aPublisherWithGuardrailActions(new char[0]));

        upgrader.upgrade();

        verify(roleService, never()).update(any(), any());
        assertThat(logLines(Level.WARN)).isEmpty();
    }

    @Test
    void should_leave_an_api_publisher_that_already_reads_guardrails_only() throws Exception {
        givenTheApiPublisherRole(aPublisherWithGuardrailActions(new char[] { READ.getId() }));

        upgrader.upgrade();

        verify(roleService, never()).update(any(), any());
        assertThat(logLines(Level.WARN)).isEmpty();
    }

    @Test
    void should_leave_an_api_publisher_without_the_guardrail_permission() throws Exception {
        givenTheApiPublisherRole(aPublisherWithGuardrailActions(null));

        upgrader.upgrade();

        verify(roleService, never()).update(any(), any());
    }

    @Test
    void should_do_nothing_when_the_api_publisher_role_is_absent() throws Exception {
        givenTheApiPublisherRole(null);

        upgrader.upgrade();

        verify(roleService, never()).update(any(), any());
    }

    @Test
    void should_not_change_the_permissions_map_of_the_role_it_reads() throws Exception {
        var publisher = aPublisherWithGuardrailActions(new char[] { CREATE.getId(), READ.getId(), UPDATE.getId(), DELETE.getId() });
        var readOnly = Map.copyOf(publisher.getPermissions());
        publisher.setPermissions(readOnly);
        givenTheApiPublisherRole(publisher);

        upgrader.upgrade();

        verify(roleService).update(any(), roleCaptor.capture());
        assertThat(publisher.getPermissions()).isSameAs(readOnly);
        assertThat(roleCaptor.getValue().getPermissions().get(GUARDRAIL)).containsExactly(READ.getId());
    }

    private void givenTheApiPublisherRole(RoleEntity publisher) throws Exception {
        when(organizationRepository.findAll()).thenReturn(Set.of(Organization.builder().id(ORGANIZATION_ID).build()));
        when(
            roleService.findByScopeAndName(eq(RoleScope.ENVIRONMENT), eq(ROLE_ENVIRONMENT_API_PUBLISHER.getName()), eq(ORGANIZATION_ID))
        ).thenReturn(Optional.ofNullable(publisher));
    }

    private RoleEntity aPublisherWithGuardrailActions(char[] guardrailActions) {
        return aRoleWithGuardrailActions(ROLE_ENVIRONMENT_API_PUBLISHER.getName(), guardrailActions);
    }

    private RoleEntity aRoleWithGuardrailActions(String name, char[] guardrailActions) {
        Map<String, char[]> permissions = new HashMap<>();
        permissions.put(API, new char[] { READ.getId() });
        if (guardrailActions != null) {
            permissions.put(GUARDRAIL, guardrailActions);
        }
        return RoleEntity.builder().id(name).name(name).scope(RoleScope.ENVIRONMENT).permissions(permissions).build();
    }

    private List<String> logLines(Level level) {
        return logs.list
            .stream()
            .filter(event -> level.equals(event.getLevel()))
            .map(ILoggingEvent::getFormattedMessage)
            .toList();
    }
}
