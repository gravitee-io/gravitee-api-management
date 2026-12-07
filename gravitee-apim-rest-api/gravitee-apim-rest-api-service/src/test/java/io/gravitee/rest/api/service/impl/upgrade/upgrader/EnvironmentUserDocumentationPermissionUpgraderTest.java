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
import static io.gravitee.rest.api.model.permissions.RoleScope.ENVIRONMENT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import io.gravitee.node.api.upgrader.UpgraderException;
import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.repository.management.api.OrganizationRepository;
import io.gravitee.repository.management.model.Organization;
import io.gravitee.rest.api.model.RoleEntity;
import io.gravitee.rest.api.model.UpdateRoleEntity;
import io.gravitee.rest.api.model.permissions.EnvironmentPermission;
import io.gravitee.rest.api.service.RoleService;
import io.gravitee.rest.api.service.common.ExecutionContext;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.LoggerFactory;

@ExtendWith(MockitoExtension.class)
class EnvironmentUserDocumentationPermissionUpgraderTest {

    private static final String ORGANIZATION_ID = "org-id";
    private static final String DOCUMENTATION = EnvironmentPermission.DOCUMENTATION.getName();

    @Mock
    RoleService roleService;

    @Mock
    OrganizationRepository organizationRepository;

    private final Logger logger = (Logger) LoggerFactory.getLogger(EnvironmentUserDocumentationPermissionUpgrader.class);
    private final Level originalLevel = logger.getLevel();
    private final ListAppender<ILoggingEvent> logs = new ListAppender<>();
    private EnvironmentUserDocumentationPermissionUpgrader upgrader;

    @BeforeEach
    void setUp() {
        upgrader = new EnvironmentUserDocumentationPermissionUpgrader(roleService, organizationRepository);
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
    void should_remove_documentation_from_a_user_role_matching_the_current_stock_profile() throws Exception {
        givenOrganizations(ORGANIZATION_ID);
        givenEnvironmentRoles(ORGANIZATION_ID, role("USER", true, currentStockProfile()));

        assertThat(upgrader.upgrade()).isTrue();

        UpdateRoleEntity update = singleUpdate();
        assertThat(update.getId()).isEqualTo("USER-id");
        assertThat(update.getName()).isEqualTo("USER");
        assertThat(update.getScope()).isEqualTo(ENVIRONMENT);
        assertThat(update.isDefaultRole()).isTrue();
        assertThat(actionsByPermission(update.getPermissions())).isEqualTo(
            actionsByPermission(withoutDocumentation(currentStockProfile()))
        );
        assertThat(logLines(Level.WARN)).isEmpty();
    }

    @Test
    void should_remove_documentation_from_a_user_role_created_before_api_products() throws Exception {
        givenOrganizations(ORGANIZATION_ID);
        givenEnvironmentRoles(ORGANIZATION_ID, role("USER", true, profileBeforeApiProducts()));

        upgrader.upgrade();

        assertThat(actionsByPermission(singleUpdate().getPermissions())).isEqualTo(
            actionsByPermission(withoutDocumentation(profileBeforeApiProducts()))
        );
    }

    @Test
    void should_remove_documentation_from_a_user_role_created_before_integrations() throws Exception {
        givenOrganizations(ORGANIZATION_ID);
        givenEnvironmentRoles(ORGANIZATION_ID, role("USER", true, profileBeforeIntegrations()));

        upgrader.upgrade();

        assertThat(actionsByPermission(singleUpdate().getPermissions())).isEqualTo(
            actionsByPermission(withoutDocumentation(profileBeforeIntegrations()))
        );
    }

    @Test
    void should_remove_documentation_from_a_user_role_created_after_the_guardrail_upgrade() throws Exception {
        Map<String, char[]> permissions = currentStockProfile();
        permissions.remove(EnvironmentPermission.GUARDRAIL.getName());
        givenOrganizations(ORGANIZATION_ID);
        givenEnvironmentRoles(ORGANIZATION_ID, role("USER", true, permissions));

        upgrader.upgrade();

        assertThat(actionsByPermission(singleUpdate().getPermissions())).isEqualTo(actionsByPermission(withoutDocumentation(permissions)));
        assertThat(logLines(Level.WARN)).isEmpty();
    }

    @Test
    void should_match_a_stock_profile_whatever_the_order_of_its_actions() throws Exception {
        Map<String, char[]> permissions = currentStockProfile();
        permissions.put(EnvironmentPermission.HITL_DECISIONS.getName(), new char[] { UPDATE.getId(), READ.getId() });
        permissions.put(
            EnvironmentPermission.APPLICATION.getName(),
            new char[] { DELETE.getId(), UPDATE.getId(), READ.getId(), CREATE.getId() }
        );
        givenOrganizations(ORGANIZATION_ID);
        givenEnvironmentRoles(ORGANIZATION_ID, role("USER", true, permissions));

        upgrader.upgrade();

        assertThat(singleUpdate().getPermissions()).doesNotContainKey(DOCUMENTATION);
    }

    @Test
    void should_keep_and_report_a_user_role_whose_other_permissions_were_widened() throws Exception {
        Map<String, char[]> permissions = currentStockProfile();
        permissions.put(EnvironmentPermission.GROUP.getName(), new char[] { CREATE.getId(), READ.getId(), UPDATE.getId() });
        givenOrganizations(ORGANIZATION_ID);
        givenEnvironmentRoles(ORGANIZATION_ID, role("USER", true, permissions));

        upgrader.upgrade();

        verify(roleService, never()).update(any(), any());
        assertThat(logLines(Level.WARN)).singleElement().asString().contains("USER", ORGANIZATION_ID, "DOCUMENTATION");
    }

    @Test
    void should_keep_and_report_a_user_role_missing_a_stock_permission() throws Exception {
        Map<String, char[]> permissions = currentStockProfile();
        permissions.remove(EnvironmentPermission.GROUP.getName());
        givenOrganizations(ORGANIZATION_ID);
        givenEnvironmentRoles(ORGANIZATION_ID, role("USER", true, permissions));

        upgrader.upgrade();

        verify(roleService, never()).update(any(), any());
        assertThat(logLines(Level.WARN)).singleElement().asString().contains("USER", ORGANIZATION_ID);
    }

    @Test
    void should_keep_and_report_a_user_role_whose_documentation_grant_was_widened() throws Exception {
        Map<String, char[]> permissions = currentStockProfile();
        permissions.put(DOCUMENTATION, new char[] { CREATE.getId(), READ.getId(), UPDATE.getId() });
        givenOrganizations(ORGANIZATION_ID);
        givenEnvironmentRoles(ORGANIZATION_ID, role("USER", true, permissions));

        upgrader.upgrade();

        verify(roleService, never()).update(any(), any());
        assertThat(logLines(Level.WARN)).singleElement().asString().contains("USER", ORGANIZATION_ID);
    }

    @Test
    void should_remove_documentation_from_a_stock_user_role_that_is_no_longer_the_default_role() throws Exception {
        givenOrganizations(ORGANIZATION_ID);
        givenEnvironmentRoles(ORGANIZATION_ID, role("USER", false, currentStockProfile()));

        upgrader.upgrade();

        assertThat(singleUpdate().getPermissions()).doesNotContainKey(DOCUMENTATION);
        assertThat(logLines(Level.WARN)).isEmpty();
    }

    @Test
    void should_keep_and_report_a_customized_user_role_that_is_no_longer_the_default_role() throws Exception {
        Map<String, char[]> permissions = currentStockProfile();
        permissions.put(EnvironmentPermission.API.getName(), new char[] { CREATE.getId(), READ.getId() });
        givenOrganizations(ORGANIZATION_ID);
        givenEnvironmentRoles(ORGANIZATION_ID, role("USER", false, permissions));

        upgrader.upgrade();

        verify(roleService, never()).update(any(), any());
        assertThat(logLines(Level.WARN)).singleElement().asString().contains("USER", ORGANIZATION_ID);
    }

    @Test
    void should_keep_and_report_a_renamed_default_role_still_granting_documentation() throws Exception {
        givenOrganizations(ORGANIZATION_ID);
        givenEnvironmentRoles(
            ORGANIZATION_ID,
            role("USER", false, withoutDocumentation(currentStockProfile())),
            role("CONSUMER", true, currentStockProfile())
        );

        upgrader.upgrade();

        verify(roleService, never()).update(any(), any());
        assertThat(logLines(Level.WARN)).singleElement().asString().contains("CONSUMER", ORGANIZATION_ID, "DOCUMENTATION");
    }

    @Test
    void should_neither_update_nor_report_a_dedicated_documentation_reader_role() throws Exception {
        givenOrganizations(ORGANIZATION_ID);
        givenEnvironmentRoles(
            ORGANIZATION_ID,
            role("DOCUMENTATION_READER", false, new HashMap<>(Map.of(DOCUMENTATION, new char[] { READ.getId() })))
        );

        upgrader.upgrade();

        verify(roleService, never()).update(any(), any());
        assertThat(logLines(Level.WARN)).isEmpty();
    }

    @Test
    void should_neither_update_nor_report_the_admin_system_role() throws Exception {
        RoleEntity admin = role(
            "ADMIN",
            false,
            new HashMap<>(Map.of(DOCUMENTATION, new char[] { CREATE.getId(), READ.getId(), UPDATE.getId(), DELETE.getId() }))
        );
        admin.setSystem(true);
        givenOrganizations(ORGANIZATION_ID);
        givenEnvironmentRoles(ORGANIZATION_ID, admin);

        upgrader.upgrade();

        verify(roleService, never()).update(any(), any());
        assertThat(logLines(Level.WARN)).isEmpty();
    }

    @Test
    void should_do_nothing_on_a_user_role_that_no_longer_grants_documentation() throws Exception {
        givenOrganizations(ORGANIZATION_ID);
        givenEnvironmentRoles(ORGANIZATION_ID, role("USER", true, withoutDocumentation(currentStockProfile())));

        upgrader.upgrade();

        verify(roleService, never()).update(any(), any());
        assertThat(logLines(Level.WARN)).isEmpty();
    }

    @Test
    void should_do_nothing_on_a_user_role_without_permissions() throws Exception {
        givenOrganizations(ORGANIZATION_ID);
        givenEnvironmentRoles(ORGANIZATION_ID, role("USER", true, null));

        upgrader.upgrade();

        verify(roleService, never()).update(any(), any());
        assertThat(logLines(Level.WARN)).isEmpty();
    }

    @Test
    void should_process_each_organization() throws Exception {
        givenOrganizations("org-a", "org-b");
        givenEnvironmentRoles("org-a", role("USER", true, currentStockProfile()));
        givenEnvironmentRoles("org-b", role("USER", true, profileBeforeIntegrations()));

        upgrader.upgrade();

        ArgumentCaptor<ExecutionContext> contexts = ArgumentCaptor.forClass(ExecutionContext.class);
        verify(roleService, times(2)).update(contexts.capture(), any(UpdateRoleEntity.class));
        assertThat(contexts.getAllValues()).extracting(ExecutionContext::getOrganizationId).containsExactly("org-a", "org-b");
    }

    @Test
    void should_fail_when_organizations_cannot_be_read() throws Exception {
        when(organizationRepository.findAll()).thenThrow(new TechnicalException("db error"));

        assertThatThrownBy(() -> upgrader.upgrade()).isInstanceOf(UpgraderException.class);
    }

    @Test
    void should_run_after_the_upgraders_that_shape_the_environment_user_role() {
        assertThat(upgrader.getOrder())
            .isGreaterThan(UpgraderOrder.DEFAULT_ROLES_UPGRADER)
            .isGreaterThan(UpgraderOrder.GUARDRAIL_ROLES_UPGRADER)
            .isGreaterThan(UpgraderOrder.GAMMA_HITL_PERMISSIONS_UPGRADER);
    }

    private static Map<String, char[]> profileBeforeIntegrations() {
        Map<String, char[]> permissions = new HashMap<>();
        permissions.put(EnvironmentPermission.API.getName(), new char[] { READ.getId() });
        permissions.put(
            EnvironmentPermission.APPLICATION.getName(),
            new char[] { CREATE.getId(), READ.getId(), UPDATE.getId(), DELETE.getId() }
        );
        permissions.put(EnvironmentPermission.GROUP.getName(), new char[] { READ.getId() });
        permissions.put(DOCUMENTATION, new char[] { READ.getId() });
        permissions.put(EnvironmentPermission.SHARED_POLICY_GROUP.getName(), new char[] { READ.getId() });
        permissions.put(EnvironmentPermission.GUARDRAIL.getName(), new char[] { READ.getId() });
        permissions.put(EnvironmentPermission.HITL_DECISIONS.getName(), new char[] { READ.getId(), UPDATE.getId() });
        return permissions;
    }

    private static Map<String, char[]> profileBeforeApiProducts() {
        Map<String, char[]> permissions = profileBeforeIntegrations();
        permissions.put(EnvironmentPermission.INTEGRATION.getName(), new char[] { READ.getId() });
        return permissions;
    }

    private static Map<String, char[]> currentStockProfile() {
        Map<String, char[]> permissions = profileBeforeApiProducts();
        permissions.put(EnvironmentPermission.API_PRODUCT.getName(), new char[] { READ.getId() });
        return permissions;
    }

    private static Map<String, char[]> withoutDocumentation(Map<String, char[]> permissions) {
        Map<String, char[]> copy = new HashMap<>(permissions);
        copy.remove(DOCUMENTATION);
        return copy;
    }

    private static Map<String, String> actionsByPermission(Map<String, char[]> permissions) {
        return permissions.entrySet().stream().collect(Collectors.toMap(Map.Entry::getKey, entry -> sorted(entry.getValue())));
    }

    private static String sorted(char[] actions) {
        char[] copy = actions.clone();
        Arrays.sort(copy);
        return new String(copy);
    }

    private static RoleEntity role(String name, boolean defaultRole, Map<String, char[]> permissions) {
        return RoleEntity.builder()
            .id(name + "-id")
            .name(name)
            .scope(ENVIRONMENT)
            .defaultRole(defaultRole)
            .permissions(permissions)
            .build();
    }

    private void givenOrganizations(String... organizationIds) throws TechnicalException {
        var organizations = new LinkedHashSet<Organization>();
        for (String organizationId : organizationIds) {
            organizations.add(Organization.builder().id(organizationId).build());
        }
        when(organizationRepository.findAll()).thenReturn(organizations);
    }

    private void givenEnvironmentRoles(String organizationId, RoleEntity... roles) {
        when(roleService.findByScope(ENVIRONMENT, organizationId)).thenReturn(List.of(roles));
    }

    private UpdateRoleEntity singleUpdate() {
        ArgumentCaptor<UpdateRoleEntity> update = ArgumentCaptor.forClass(UpdateRoleEntity.class);
        verify(roleService).update(any(ExecutionContext.class), update.capture());
        return update.getValue();
    }

    private List<String> logLines(Level level) {
        return logs.list
            .stream()
            .filter(event -> level.equals(event.getLevel()))
            .map(ILoggingEvent::getFormattedMessage)
            .toList();
    }
}
