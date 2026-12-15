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
import static io.gravitee.rest.api.service.common.DefaultRoleEntityDefinition.ROLE_ENVIRONMENT_API_PUBLISHER;

import io.gravitee.node.api.upgrader.Upgrader;
import io.gravitee.node.api.upgrader.UpgraderException;
import io.gravitee.repository.management.api.OrganizationRepository;
import io.gravitee.rest.api.model.RoleEntity;
import io.gravitee.rest.api.model.UpdateRoleEntity;
import io.gravitee.rest.api.model.permissions.EnvironmentPermission;
import io.gravitee.rest.api.service.RoleService;
import io.gravitee.rest.api.service.common.ExecutionContext;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import lombok.CustomLog;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

/**
 * Leaves the environment {@code API_PUBLISHER} role of existing installations with read-only access to guardrails, as
 * new ones get from {@code ROLE_ENVIRONMENT_API_PUBLISHER}. The role is changed only while its guardrail actions are
 * still the create, read, update and delete it was given, so actions an administrator set are kept. Other roles are
 * left alone.
 */
@CustomLog
@Component
public class ApiPublisherGuardrailReadOnlyUpgrader implements Upgrader {

    private static final String GUARDRAIL = EnvironmentPermission.GUARDRAIL.getName();
    private static final String API_PUBLISHER = ROLE_ENVIRONMENT_API_PUBLISHER.getName();
    private static final Set<Character> GIVEN_ACTIONS = Set.of(CREATE.getId(), READ.getId(), UPDATE.getId(), DELETE.getId());
    private static final Set<Character> WRITE_ACTIONS = Set.of(CREATE.getId(), UPDATE.getId(), DELETE.getId());

    private final RoleService roleService;
    private final OrganizationRepository organizationRepository;

    @Autowired
    public ApiPublisherGuardrailReadOnlyUpgrader(RoleService roleService, @Lazy OrganizationRepository organizationRepository) {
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
                        .findByScopeAndName(ENVIRONMENT, API_PUBLISHER, executionContext.getOrganizationId())
                        .ifPresent(role -> upgradeRole(executionContext, role));
                });
            return true;
        });
    }

    private void upgradeRole(ExecutionContext executionContext, RoleEntity role) {
        char[] guardrailActions = role.getPermissions() == null ? null : role.getPermissions().get(GUARDRAIL);
        if (guardrailActions == null) {
            return;
        }
        Set<Character> actions = actions(guardrailActions);
        if (GIVEN_ACTIONS.equals(actions)) {
            keepReadOnly(executionContext, role);
        } else if (actions.stream().anyMatch(WRITE_ACTIONS::contains)) {
            log.warn(
                "     - <ENVIRONMENT> {} of organization {}: was customized, so it was left unchanged and can still change guardrails. " +
                    "The default {} role only reads them now: review its guardrail actions.",
                role.getName(),
                executionContext.getOrganizationId(),
                API_PUBLISHER
            );
        }
    }

    private void keepReadOnly(ExecutionContext executionContext, RoleEntity role) {
        // A copy: UpdateRoleEntity.from() hands back the role's own map, which may be read-only.
        Map<String, char[]> permissions = new HashMap<>(role.getPermissions());
        permissions.put(GUARDRAIL, new char[] { READ.getId() });

        UpdateRoleEntity updatedRole = UpdateRoleEntity.from(role);
        updatedRole.setPermissions(permissions);

        roleService.update(executionContext, updatedRole);
        log.info(
            "     - <ENVIRONMENT> {} of organization {}: guardrails are now read-only",
            role.getName(),
            executionContext.getOrganizationId()
        );
    }

    private static Set<Character> actions(char[] actions) {
        Set<Character> set = new HashSet<>();
        for (char action : actions) {
            set.add(action);
        }
        return set;
    }

    @Override
    public int getOrder() {
        return UpgraderOrder.API_PUBLISHER_GUARDRAIL_READ_ONLY_UPGRADER;
    }
}
