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
import static io.gravitee.rest.api.service.common.DefaultRoleEntityDefinition.DEFAULT_ROLE_ENVIRONMENT_USER;

import io.gravitee.node.api.upgrader.Upgrader;
import io.gravitee.node.api.upgrader.UpgraderException;
import io.gravitee.repository.management.api.OrganizationRepository;
import io.gravitee.rest.api.model.RoleEntity;
import io.gravitee.rest.api.model.UpdateRoleEntity;
import io.gravitee.rest.api.model.permissions.EnvironmentPermission;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import io.gravitee.rest.api.service.RoleService;
import io.gravitee.rest.api.service.common.ExecutionContext;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.CustomLog;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

/**
 * Removes the {@code DOCUMENTATION} permission from the environment {@code USER} role of existing installations, as new
 * ones no longer get it from {@code DEFAULT_ROLE_ENVIRONMENT_USER}. The role is changed only while its whole permission
 * map still equals a profile Gravitee shipped, so a role an administrator customized is never altered. The default role
 * and the {@code USER} role are reported with a warning when they still grant {@code DOCUMENTATION} afterwards; other
 * roles granting it are deliberate documentation readers and are left alone. Idempotent.
 */
@CustomLog
@Component
public class EnvironmentUserDocumentationPermissionUpgrader implements Upgrader {

    private static final String DOCUMENTATION = EnvironmentPermission.DOCUMENTATION.getName();
    private static final String USER_ROLE = DEFAULT_ROLE_ENVIRONMENT_USER.getName();

    /*
     * The environment USER role as shipped, once the earlier role upgraders have run: the definition of the version that
     * created the organization, plus SHARED_POLICY_GROUP, GUARDRAIL and HITL_DECISIONS, which upgraders also grant to
     * existing roles. INTEGRATION and API_PRODUCT were only added to the definition, so older organizations lack them.
     * GUARDRAIL is granted by its upgrader only, so an organization created after that upgrader ran lacks it.
     */
    private static final Map<String, Set<Character>> PROFILE_BEFORE_INTEGRATIONS = Map.of(
        EnvironmentPermission.API.getName(),
        actions(READ),
        EnvironmentPermission.APPLICATION.getName(),
        actions(CREATE, READ, UPDATE, DELETE),
        EnvironmentPermission.GROUP.getName(),
        actions(READ),
        DOCUMENTATION,
        actions(READ),
        EnvironmentPermission.SHARED_POLICY_GROUP.getName(),
        actions(READ),
        EnvironmentPermission.GUARDRAIL.getName(),
        actions(READ),
        EnvironmentPermission.HITL_DECISIONS.getName(),
        actions(READ, UPDATE)
    );
    private static final Map<String, Set<Character>> PROFILE_BEFORE_API_PRODUCTS = with(
        PROFILE_BEFORE_INTEGRATIONS,
        EnvironmentPermission.INTEGRATION.getName(),
        actions(READ)
    );
    private static final Map<String, Set<Character>> CURRENT_PROFILE = with(
        PROFILE_BEFORE_API_PRODUCTS,
        EnvironmentPermission.API_PRODUCT.getName(),
        actions(READ)
    );
    private static final Map<String, Set<Character>> PROFILE_AFTER_GUARDRAIL_UPGRADE = without(
        CURRENT_PROFILE,
        EnvironmentPermission.GUARDRAIL.getName()
    );
    private static final List<Map<String, Set<Character>>> STOCK_PROFILES = List.of(
        PROFILE_BEFORE_INTEGRATIONS,
        PROFILE_BEFORE_API_PRODUCTS,
        CURRENT_PROFILE,
        PROFILE_AFTER_GUARDRAIL_UPGRADE
    );

    private final RoleService roleService;
    private final OrganizationRepository organizationRepository;

    @Autowired
    public EnvironmentUserDocumentationPermissionUpgrader(RoleService roleService, @Lazy OrganizationRepository organizationRepository) {
        this.roleService = roleService;
        this.organizationRepository = organizationRepository;
    }

    @Override
    public boolean upgrade() throws UpgraderException {
        return this.wrapException(() -> {
            organizationRepository
                .findAll()
                .forEach(organization -> {
                    ExecutionContext executionContext = new ExecutionContext(organization);
                    roleService
                        .findByScope(ENVIRONMENT, executionContext.getOrganizationId())
                        .forEach(role -> upgradeRole(executionContext, role));
                });
            return true;
        });
    }

    private void upgradeRole(ExecutionContext executionContext, RoleEntity role) {
        if (role.getPermissions() == null || !role.getPermissions().containsKey(DOCUMENTATION)) {
            return;
        }
        if (isStockUserRole(role)) {
            removeDocumentation(executionContext, role);
        } else if (role.isDefaultRole() || USER_ROLE.equals(role.getName())) {
            log.warn(
                "     - <ENVIRONMENT> {} of organization {}: still grants the DOCUMENTATION permission, which the default USER role " +
                    "no longer holds. The role was customized, so it was left unchanged: review it and remove DOCUMENTATION " +
                    "unless its members manage documentation.",
                role.getName(),
                executionContext.getOrganizationId()
            );
        }
    }

    private static boolean isStockUserRole(RoleEntity role) {
        return USER_ROLE.equals(role.getName()) && STOCK_PROFILES.contains(actionsByPermission(role.getPermissions()));
    }

    private void removeDocumentation(ExecutionContext executionContext, RoleEntity role) {
        Map<String, char[]> permissions = new HashMap<>(role.getPermissions());
        permissions.remove(DOCUMENTATION);

        UpdateRoleEntity updatedRole = UpdateRoleEntity.from(role);
        updatedRole.setPermissions(permissions);

        roleService.update(executionContext, updatedRole);
        log.info(
            "     - <ENVIRONMENT> {} of organization {}: removed the DOCUMENTATION permission",
            role.getName(),
            executionContext.getOrganizationId()
        );
    }

    private static Map<String, Set<Character>> actionsByPermission(Map<String, char[]> permissions) {
        return permissions.entrySet().stream().collect(Collectors.toMap(Map.Entry::getKey, entry -> actions(entry.getValue())));
    }

    private static Set<Character> actions(char[] actions) {
        Set<Character> set = new HashSet<>();
        if (actions != null) {
            for (char action : actions) {
                set.add(action);
            }
        }
        return set;
    }

    private static Set<Character> actions(RolePermissionAction... actions) {
        return Stream.of(actions).map(RolePermissionAction::getId).collect(Collectors.toSet());
    }

    private static Map<String, Set<Character>> with(Map<String, Set<Character>> profile, String permission, Set<Character> actions) {
        Map<String, Set<Character>> extended = new HashMap<>(profile);
        extended.put(permission, actions);
        return Map.copyOf(extended);
    }

    private static Map<String, Set<Character>> without(Map<String, Set<Character>> profile, String permission) {
        Map<String, Set<Character>> reduced = new HashMap<>(profile);
        reduced.remove(permission);
        return Map.copyOf(reduced);
    }

    @Override
    public int getOrder() {
        return UpgraderOrder.ENVIRONMENT_USER_DOCUMENTATION_PERMISSION_UPGRADER;
    }
}
