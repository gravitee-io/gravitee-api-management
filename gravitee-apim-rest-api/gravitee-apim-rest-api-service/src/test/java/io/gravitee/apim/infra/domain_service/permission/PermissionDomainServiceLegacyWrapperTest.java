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
package io.gravitee.apim.infra.domain_service.permission;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.gravitee.rest.api.model.MembershipMemberType;
import io.gravitee.rest.api.model.MembershipReferenceType;
import io.gravitee.rest.api.model.RoleEntity;
import io.gravitee.rest.api.model.permissions.RoleScope;
import io.gravitee.rest.api.service.MembershipService;
import io.gravitee.rest.api.service.PermissionService;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.context.SecurityContextHolder;

class PermissionDomainServiceLegacyWrapperTest {

    private static final String ORGANIZATION_ID = "organization-id";
    private static final String USER_ID = "user-id";

    private final MembershipService membershipService = mock(MembershipService.class);
    private final PermissionDomainServiceLegacyWrapper service = new PermissionDomainServiceLegacyWrapper(
        membershipService,
        mock(PermissionService.class)
    );

    @Test
    void should_tell_an_organization_admin_without_any_security_context() {
        SecurityContextHolder.clearContext();
        givenRoles(role(RoleScope.ORGANIZATION, "ADMIN"));

        assertThat(service.hasOrganizationAdminRole(ORGANIZATION_ID, USER_ID)).isTrue();
    }

    @Test
    void should_not_tell_an_organization_user_an_admin() {
        givenRoles(role(RoleScope.ORGANIZATION, "USER"));

        assertThat(service.hasOrganizationAdminRole(ORGANIZATION_ID, USER_ID)).isFalse();
    }

    @Test
    void should_not_tell_an_admin_of_another_scope_an_organization_admin() {
        givenRoles(role(RoleScope.ENVIRONMENT, "ADMIN"));

        assertThat(service.hasOrganizationAdminRole(ORGANIZATION_ID, USER_ID)).isFalse();
    }

    private void givenRoles(RoleEntity... roles) {
        when(
            membershipService.getRoles(MembershipReferenceType.ORGANIZATION, ORGANIZATION_ID, MembershipMemberType.USER, USER_ID)
        ).thenReturn(Set.of(roles));
    }

    private static RoleEntity role(RoleScope scope, String name) {
        return RoleEntity.builder().scope(scope).name(name).build();
    }
}
