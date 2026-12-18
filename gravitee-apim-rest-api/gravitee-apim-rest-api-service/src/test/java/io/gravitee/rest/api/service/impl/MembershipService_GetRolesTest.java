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

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.gravitee.repository.management.api.MembershipRepository;
import io.gravitee.repository.management.model.Membership;
import io.gravitee.rest.api.model.MembershipMemberType;
import io.gravitee.rest.api.model.MembershipReferenceType;
import io.gravitee.rest.api.model.RoleEntity;
import io.gravitee.rest.api.model.permissions.RoleScope;
import io.gravitee.rest.api.service.MembershipService;
import io.gravitee.rest.api.service.RoleService;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * getRoles caches its answer per member and reference. A caller that adds to
 * the Set it receives (AuthoritiesProvider adds the organization and
 * environment roles to the platform ones) must not change what the next caller
 * reads, nor iterate a Set another request is adding to.
 */
@ExtendWith(MockitoExtension.class)
class MembershipService_GetRolesTest {

    private static final String USER_ID = "user-id";
    private static final String PLATFORM_ROLE_ID = "platform-role";

    private MembershipService membershipService;

    @Mock
    private MembershipRepository membershipRepository;

    @Mock
    private RoleService roleService;

    @BeforeEach
    void setUp() {
        membershipService = new MembershipServiceImpl(
            null,
            null,
            null,
            null,
            null,
            null,
            membershipRepository,
            roleService,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null
        );
    }

    @Test
    void should_keep_the_cached_roles_when_a_caller_adds_to_its_result() throws Exception {
        RoleEntity platformRole = role(PLATFORM_ROLE_ID, RoleScope.PLATFORM, "USER");
        RoleEntity environmentAdmin = role("environment-admin", RoleScope.ENVIRONMENT, "ADMIN");
        Membership membership = new Membership();
        membership.setRoleId(PLATFORM_ROLE_ID);
        when(
            membershipRepository.findByMemberIdAndMemberTypeAndReferenceTypeAndReferenceId(
                USER_ID,
                io.gravitee.repository.management.model.MembershipMemberType.USER,
                io.gravitee.repository.management.model.MembershipReferenceType.PLATFORM,
                "DEFAULT"
            )
        ).thenReturn(Set.of(membership));
        when(roleService.findById(PLATFORM_ROLE_ID)).thenReturn(platformRole);

        Set<RoleEntity> first = platformRoles();
        first.add(environmentAdmin);
        Set<RoleEntity> second = platformRoles();

        assertThat(second).containsExactly(platformRole);
        assertThat(second).isNotSameAs(first);
        verify(membershipRepository, times(1)).findByMemberIdAndMemberTypeAndReferenceTypeAndReferenceId(
            USER_ID,
            io.gravitee.repository.management.model.MembershipMemberType.USER,
            io.gravitee.repository.management.model.MembershipReferenceType.PLATFORM,
            "DEFAULT"
        );
    }

    private Set<RoleEntity> platformRoles() {
        return membershipService.getRoles(MembershipReferenceType.PLATFORM, "DEFAULT", MembershipMemberType.USER, USER_ID);
    }

    private static RoleEntity role(String id, RoleScope scope, String name) {
        RoleEntity role = new RoleEntity();
        role.setId(id);
        role.setScope(scope);
        role.setName(name);
        return role;
    }
}
