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

import static io.gravitee.repository.management.model.MembershipMemberType.USER;
import static io.gravitee.repository.management.model.MembershipReferenceType.API;
import static io.gravitee.repository.management.model.MembershipReferenceType.GROUP;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.*;
import static org.mockito.Mockito.verify;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.gravitee.node.api.Node;
import io.gravitee.repository.management.api.CommandRepository;
import io.gravitee.repository.management.api.MembershipRepository;
import io.gravitee.repository.management.model.Command;
import io.gravitee.repository.management.model.Membership;
import io.gravitee.rest.api.model.MemberEntity;
import io.gravitee.rest.api.model.MembershipMemberType;
import io.gravitee.rest.api.model.MembershipReferenceType;
import io.gravitee.rest.api.model.RoleEntity;
import io.gravitee.rest.api.model.command.CommandTags;
import io.gravitee.rest.api.model.permissions.RoleScope;
import io.gravitee.rest.api.service.AuditService;
import io.gravitee.rest.api.service.MembershipService;
import io.gravitee.rest.api.service.RoleService;
import io.gravitee.rest.api.service.common.ExecutionContext;
import io.gravitee.rest.api.service.common.GraviteeContext;
import io.gravitee.rest.api.service.exceptions.ApiNotFoundException;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import lombok.SneakyThrows;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
public class MembershipService_GetUserMemberPermissionsTest {

    private static final String REFERENCE_ID = "ref-id";
    private static final String USER_ID = "user-id";
    private static final ExecutionContext EXECUTION_CONTEXT = GraviteeContext.getExecutionContext();

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Mock
    private Node node;

    @Mock
    private CommandRepository commandRepository;

    @Mock
    private MembershipRepository membershipRepository;

    @Mock
    private RoleService roleService;

    @Mock
    private AuditService auditService;

    private MembershipServiceImpl membershipService;

    @BeforeEach
    public void init() {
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
            auditService,
            null,
            null,
            node,
            objectMapper,
            commandRepository,
            null,
            null,
            null,
            null
        );
        membershipService = spy(membershipService);
    }

    @Test
    public void should_cached_user_permissions() {
        MemberEntity member = new MemberEntity();
        member.setPermissions(Map.of("API", new char[] { 'C', 'R', 'U', 'D' }));

        // First call
        doReturn(member).when(membershipService).getUserMember(EXECUTION_CONTEXT, MembershipReferenceType.API, REFERENCE_ID, USER_ID);

        Map<String, char[]> permissions1 = membershipService.getUserMemberPermissions(
            EXECUTION_CONTEXT,
            MembershipReferenceType.API,
            REFERENCE_ID,
            USER_ID
        );

        assertThat(permissions1).containsKey("API");
        assertThat(permissions1.get("API")).containsExactly('C', 'R', 'U', 'D');

        // Second call - should use cache
        Map<String, char[]> permissions2 = membershipService.getUserMemberPermissions(
            EXECUTION_CONTEXT,
            MembershipReferenceType.API,
            REFERENCE_ID,
            USER_ID
        );

        assertThat(permissions2).isSameAs(permissions1);
        verify(membershipService, times(1)).getUserMember(EXECUTION_CONTEXT, MembershipReferenceType.API, REFERENCE_ID, USER_ID);
    }

    @SneakyThrows
    @Test
    public void should_cached_invalidate_cache() {
        MemberEntity member = new MemberEntity();
        member.setPermissions(Map.of("API", new char[] { 'R' }));

        doReturn(member).when(membershipService).getUserMember(EXECUTION_CONTEXT, MembershipReferenceType.API, REFERENCE_ID, USER_ID);

        // First call to fill cache
        membershipService.getUserMemberPermissions(EXECUTION_CONTEXT, MembershipReferenceType.API, REFERENCE_ID, USER_ID);

        // Invalidate cache
        membershipService.invalidateRoleCacheAndSendCommand("API", REFERENCE_ID, "USER", USER_ID, EXECUTION_CONTEXT);

        // Second call - should call getUserMember again
        membershipService.getUserMemberPermissions(EXECUTION_CONTEXT, MembershipReferenceType.API, REFERENCE_ID, USER_ID);

        verify(membershipService, times(2)).getUserMember(EXECUTION_CONTEXT, MembershipReferenceType.API, REFERENCE_ID, USER_ID);
        verify(commandRepository).create(any());
    }

    @SneakyThrows
    @Test
    public void should_invalidate_all_user_permission_entries_for_a_reference() {
        MemberEntity member = new MemberEntity();
        member.setPermissions(Map.of("APPLICATION", new char[] { 'R' }));

        String otherUser = "other-user";
        String otherReference = REFERENCE_ID + "-other";
        doReturn(member)
            .when(membershipService)
            .getUserMember(EXECUTION_CONTEXT, MembershipReferenceType.APPLICATION, REFERENCE_ID, USER_ID);
        doReturn(member)
            .when(membershipService)
            .getUserMember(EXECUTION_CONTEXT, MembershipReferenceType.APPLICATION, REFERENCE_ID, otherUser);
        doReturn(member)
            .when(membershipService)
            .getUserMember(EXECUTION_CONTEXT, MembershipReferenceType.APPLICATION, otherReference, USER_ID);

        membershipService.getUserMemberPermissions(EXECUTION_CONTEXT, MembershipReferenceType.APPLICATION, REFERENCE_ID, USER_ID);
        membershipService.getUserMemberPermissions(EXECUTION_CONTEXT, MembershipReferenceType.APPLICATION, REFERENCE_ID, otherUser);
        membershipService.getUserMemberPermissions(EXECUTION_CONTEXT, MembershipReferenceType.APPLICATION, otherReference, USER_ID);

        membershipService.invalidatePermissionCacheForReferenceAndSendCommand(
            MembershipReferenceType.APPLICATION.name(),
            REFERENCE_ID,
            EXECUTION_CONTEXT
        );

        membershipService.getUserMemberPermissions(EXECUTION_CONTEXT, MembershipReferenceType.APPLICATION, REFERENCE_ID, USER_ID);
        membershipService.getUserMemberPermissions(EXECUTION_CONTEXT, MembershipReferenceType.APPLICATION, REFERENCE_ID, otherUser);
        membershipService.getUserMemberPermissions(EXECUTION_CONTEXT, MembershipReferenceType.APPLICATION, otherReference, USER_ID);

        verify(membershipService, times(2)).getUserMember(EXECUTION_CONTEXT, MembershipReferenceType.APPLICATION, REFERENCE_ID, USER_ID);
        verify(membershipService, times(2)).getUserMember(EXECUTION_CONTEXT, MembershipReferenceType.APPLICATION, REFERENCE_ID, otherUser);
        verify(membershipService, times(1)).getUserMember(EXECUTION_CONTEXT, MembershipReferenceType.APPLICATION, otherReference, USER_ID);
        ArgumentCaptor<Command> commandCaptor = ArgumentCaptor.forClass(Command.class);
        verify(commandRepository).create(commandCaptor.capture());
        JsonNode content = objectMapper.readTree(commandCaptor.getValue().getContent());
        assertThat(content.get("invalidateAllMembers").asBoolean()).isTrue();
        assertThat(content.get("memberType").asText()).isEqualTo("USER");
        assertThat(content.get("memberId").asText()).isEmpty();
    }

    @SneakyThrows
    @Test
    public void should_send_the_eviction_of_an_edited_role_to_the_other_nodes() {
        when(membershipRepository.findByRoleId("role-id")).thenReturn(Set.of());

        membershipService.invalidateCacheForRoleAndSendCommand("role-id", EXECUTION_CONTEXT);

        verify(membershipRepository).findByRoleId("role-id");
        ArgumentCaptor<Command> commandCaptor = ArgumentCaptor.forClass(Command.class);
        verify(commandRepository).create(commandCaptor.capture());
        assertThat(commandCaptor.getValue().getTags()).containsExactly(CommandTags.GROUP_DEFAULT_ROLES_UPDATE.name());
        JsonNode content = objectMapper.readTree(commandCaptor.getValue().getContent());
        assertThat(content.get("roleId").asText()).isEqualTo("role-id");
        // A node that does not know roleId reads a single-member eviction that matches no cached entry.
        assertThat(content.get("memberType").asText()).isEqualTo("USER");
        assertThat(content.get("memberId").asText()).isEmpty();
        assertThat(content.has("invalidateAllMembers")).isFalse();
    }

    @SneakyThrows
    @Test
    public void should_reload_the_permissions_of_the_members_of_every_group_holding_an_edited_role_with_one_lookup() {
        MemberEntity member = new MemberEntity();
        member.setPermissions(Map.of("DEFINITION", new char[] { 'R', 'U' }));
        String otherGroupMember = "other-group-member";
        doReturn(member).when(membershipService).getUserMember(EXECUTION_CONTEXT, MembershipReferenceType.API, REFERENCE_ID, USER_ID);
        doReturn(member)
            .when(membershipService)
            .getUserMember(EXECUTION_CONTEXT, MembershipReferenceType.API, REFERENCE_ID, otherGroupMember);
        membershipService.getUserMemberPermissions(EXECUTION_CONTEXT, MembershipReferenceType.API, REFERENCE_ID, USER_ID);
        membershipService.getUserMemberPermissions(EXECUTION_CONTEXT, MembershipReferenceType.API, REFERENCE_ID, otherGroupMember);
        when(membershipRepository.findByRoleId("role-id")).thenReturn(
            Set.of(
                new Membership(
                    "m-1",
                    "group-1",
                    io.gravitee.repository.management.model.MembershipMemberType.GROUP,
                    "api-1",
                    API,
                    "role-id"
                ),
                new Membership(
                    "m-2",
                    "group-1",
                    io.gravitee.repository.management.model.MembershipMemberType.GROUP,
                    "api-2",
                    API,
                    "role-id"
                ),
                new Membership(
                    "m-3",
                    "group-2",
                    io.gravitee.repository.management.model.MembershipMemberType.GROUP,
                    "api-3",
                    API,
                    "role-id"
                )
            )
        );
        when(
            membershipRepository.findByReferencesAndRoleId(
                eq(GROUP),
                argThat(ids -> Set.copyOf(ids).equals(Set.of("group-1", "group-2"))),
                isNull()
            )
        ).thenReturn(
            Set.of(
                new Membership("m-4", USER_ID, USER, "group-1", GROUP, "group-role-id"),
                new Membership("m-5", otherGroupMember, USER, "group-2", GROUP, "group-role-id")
            )
        );

        membershipService.invalidateCacheForRole("role-id");

        membershipService.getUserMemberPermissions(EXECUTION_CONTEXT, MembershipReferenceType.API, REFERENCE_ID, USER_ID);
        membershipService.getUserMemberPermissions(EXECUTION_CONTEXT, MembershipReferenceType.API, REFERENCE_ID, otherGroupMember);
        verify(membershipService, times(2)).getUserMember(EXECUTION_CONTEXT, MembershipReferenceType.API, REFERENCE_ID, USER_ID);
        verify(membershipService, times(2)).getUserMember(EXECUTION_CONTEXT, MembershipReferenceType.API, REFERENCE_ID, otherGroupMember);
        verify(membershipRepository, never()).findByReferenceAndRoleId(any(), any(), any());
        verify(membershipRepository, times(1)).findByReferencesAndRoleId(any(), any(), any());
    }

    @SneakyThrows
    @Test
    public void should_reload_the_permissions_on_a_reference_whose_groups_changed() {
        MemberEntity member = new MemberEntity();
        member.setPermissions(Map.of("DEFINITION", new char[] { 'R' }));
        doReturn(member).when(membershipService).getUserMember(EXECUTION_CONTEXT, MembershipReferenceType.API, REFERENCE_ID, USER_ID);
        membershipService.getUserMemberPermissions(EXECUTION_CONTEXT, MembershipReferenceType.API, REFERENCE_ID, USER_ID);

        membershipService.invalidatePermissionCacheIfGroupsChanged(
            EXECUTION_CONTEXT,
            MembershipReferenceType.API,
            REFERENCE_ID,
            Set.of("group-1", "group-2"),
            Set.of("group-1")
        );

        membershipService.getUserMemberPermissions(EXECUTION_CONTEXT, MembershipReferenceType.API, REFERENCE_ID, USER_ID);
        verify(membershipService, times(2)).getUserMember(EXECUTION_CONTEXT, MembershipReferenceType.API, REFERENCE_ID, USER_ID);
        verify(commandRepository).create(any());
    }

    @SneakyThrows
    @Test
    public void should_keep_the_permissions_on_a_reference_whose_groups_did_not_change() {
        MemberEntity member = new MemberEntity();
        member.setPermissions(Map.of("DEFINITION", new char[] { 'R' }));
        doReturn(member).when(membershipService).getUserMember(EXECUTION_CONTEXT, MembershipReferenceType.API, REFERENCE_ID, USER_ID);
        membershipService.getUserMemberPermissions(EXECUTION_CONTEXT, MembershipReferenceType.API, REFERENCE_ID, USER_ID);

        membershipService.invalidatePermissionCacheIfGroupsChanged(
            EXECUTION_CONTEXT,
            MembershipReferenceType.API,
            REFERENCE_ID,
            null,
            Set.of()
        );

        membershipService.getUserMemberPermissions(EXECUTION_CONTEXT, MembershipReferenceType.API, REFERENCE_ID, USER_ID);
        verify(membershipService, times(1)).getUserMember(EXECUTION_CONTEXT, MembershipReferenceType.API, REFERENCE_ID, USER_ID);
        verifyNoInteractions(commandRepository);
    }

    @SneakyThrows
    @Test
    public void should_invalidate_the_permissions_a_user_derives_from_a_group_when_their_group_role_changes() {
        MemberEntity member = new MemberEntity();
        member.setPermissions(Map.of("SUBSCRIPTION", new char[] { 'C', 'R', 'U', 'D' }));
        String otherUser = "other-user";
        doReturn(member)
            .when(membershipService)
            .getUserMember(EXECUTION_CONTEXT, MembershipReferenceType.API_PRODUCT, REFERENCE_ID, USER_ID);
        doReturn(member)
            .when(membershipService)
            .getUserMember(EXECUTION_CONTEXT, MembershipReferenceType.API_PRODUCT, REFERENCE_ID, otherUser);
        membershipService.getUserMemberPermissions(EXECUTION_CONTEXT, MembershipReferenceType.API_PRODUCT, REFERENCE_ID, USER_ID);
        membershipService.getUserMemberPermissions(EXECUTION_CONTEXT, MembershipReferenceType.API_PRODUCT, REFERENCE_ID, otherUser);

        // The product permissions of a group member come from the group: changing the member's group role must not leave them cached.
        membershipService.invalidateRoleCacheAndSendCommand("GROUP", "group-id", "USER", USER_ID, EXECUTION_CONTEXT);

        membershipService.getUserMemberPermissions(EXECUTION_CONTEXT, MembershipReferenceType.API_PRODUCT, REFERENCE_ID, USER_ID);
        membershipService.getUserMemberPermissions(EXECUTION_CONTEXT, MembershipReferenceType.API_PRODUCT, REFERENCE_ID, otherUser);
        verify(membershipService, times(2)).getUserMember(EXECUTION_CONTEXT, MembershipReferenceType.API_PRODUCT, REFERENCE_ID, USER_ID);
        verify(membershipService, times(1)).getUserMember(EXECUTION_CONTEXT, MembershipReferenceType.API_PRODUCT, REFERENCE_ID, otherUser);
    }

    @SneakyThrows
    @Test
    public void should_reload_the_permissions_of_the_group_members_when_the_group_default_api_product_role_is_written() {
        MemberEntity member = new MemberEntity();
        member.setPermissions(Map.of("SUBSCRIPTION", new char[] { 'C', 'R', 'U', 'D' }));
        String otherUser = "other-user";
        String otherGroupMember = "other-group-member";
        doReturn(member)
            .when(membershipService)
            .getUserMember(EXECUTION_CONTEXT, MembershipReferenceType.API_PRODUCT, REFERENCE_ID, USER_ID);
        doReturn(member)
            .when(membershipService)
            .getUserMember(EXECUTION_CONTEXT, MembershipReferenceType.API_PRODUCT, REFERENCE_ID, otherUser);
        doReturn(member)
            .when(membershipService)
            .getUserMember(EXECUTION_CONTEXT, MembershipReferenceType.API_PRODUCT, REFERENCE_ID, otherGroupMember);
        when(membershipRepository.findByReferencesAndRoleId(GROUP, List.of("group-id"), null)).thenReturn(
            Set.of(
                new Membership("membership-id", USER_ID, USER, "group-id", GROUP, "role-id"),
                new Membership("other-membership-id", otherGroupMember, USER, "group-id", GROUP, "role-id")
            )
        );
        membershipService.getUserMemberPermissions(EXECUTION_CONTEXT, MembershipReferenceType.API_PRODUCT, REFERENCE_ID, USER_ID);
        membershipService.getUserMemberPermissions(EXECUTION_CONTEXT, MembershipReferenceType.API_PRODUCT, REFERENCE_ID, otherUser);
        membershipService.getUserMemberPermissions(EXECUTION_CONTEXT, MembershipReferenceType.API_PRODUCT, REFERENCE_ID, otherGroupMember);

        when(roleService.findByScopeAndName(RoleScope.API_PRODUCT, "USER", EXECUTION_CONTEXT.getOrganizationId())).thenReturn(
            Optional.of(RoleEntity.builder().id("role-id").name("USER").scope(RoleScope.API_PRODUCT).build())
        );

        // The write GroupService makes for a group's default API Product role.
        membershipService.addRoleToMemberOnReference(
            EXECUTION_CONTEXT,
            new MembershipService.MembershipReference(MembershipReferenceType.API_PRODUCT, null),
            new MembershipService.MembershipMember("group-id", null, MembershipMemberType.GROUP),
            new MembershipService.MembershipRole(RoleScope.API_PRODUCT, "USER")
        );

        membershipService.getUserMemberPermissions(EXECUTION_CONTEXT, MembershipReferenceType.API_PRODUCT, REFERENCE_ID, USER_ID);
        membershipService.getUserMemberPermissions(EXECUTION_CONTEXT, MembershipReferenceType.API_PRODUCT, REFERENCE_ID, otherUser);
        membershipService.getUserMemberPermissions(EXECUTION_CONTEXT, MembershipReferenceType.API_PRODUCT, REFERENCE_ID, otherGroupMember);
        verify(membershipService, times(2)).getUserMember(EXECUTION_CONTEXT, MembershipReferenceType.API_PRODUCT, REFERENCE_ID, USER_ID);
        verify(membershipService, times(1)).getUserMember(EXECUTION_CONTEXT, MembershipReferenceType.API_PRODUCT, REFERENCE_ID, otherUser);
        verify(membershipService, times(2)).getUserMember(
            EXECUTION_CONTEXT,
            MembershipReferenceType.API_PRODUCT,
            REFERENCE_ID,
            otherGroupMember
        );
    }

    @Test
    public void should_propagate_api_not_found_exception_when_api_does_not_exist() {
        // getUserMember throws when the referenced API no longer exists. The exception is a RuntimeException,
        // so Guava's cache wraps it in an UncheckedExecutionException. getUserMemberPermissions must unwrap it
        // and propagate the original ApiNotFoundException so the REST layer maps it to 404 (not 500).
        doThrow(new ApiNotFoundException(REFERENCE_ID))
            .when(membershipService)
            .getUserMember(EXECUTION_CONTEXT, MembershipReferenceType.API, REFERENCE_ID, USER_ID);

        assertThatThrownBy(() ->
            membershipService.getUserMemberPermissions(EXECUTION_CONTEXT, MembershipReferenceType.API, REFERENCE_ID, USER_ID)
        ).isInstanceOf(ApiNotFoundException.class);
    }
}
