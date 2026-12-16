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
package io.gravitee.apim.rest.api.automation.resource;

import static io.gravitee.rest.api.model.permissions.RolePermission.ENVIRONMENT_GROUP;
import static io.gravitee.rest.api.model.permissions.RolePermissionAction.CREATE;
import static io.gravitee.rest.api.model.permissions.RolePermissionAction.READ;
import static io.gravitee.rest.api.model.permissions.RolePermissionAction.UPDATE;
import static org.assertj.core.api.AssertionsForClassTypes.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.gravitee.apim.core.group.model.Group;
import io.gravitee.apim.core.group.model.crd.GroupCRDStatus;
import io.gravitee.apim.core.group.use_case.ImportGroupCRDUseCase;
import io.gravitee.apim.core.group.use_case.ValidateGroupCRDUseCase;
import io.gravitee.apim.core.member.model.RoleScope;
import io.gravitee.apim.rest.api.automation.model.GroupDefaultMemberRoles;
import io.gravitee.apim.rest.api.automation.model.GroupState;
import io.gravitee.apim.rest.api.automation.resource.base.AbstractResourceTest;
import io.gravitee.rest.api.model.MemberEntity;
import io.gravitee.rest.api.model.MembershipMemberType;
import io.gravitee.rest.api.model.MembershipReferenceType;
import io.gravitee.rest.api.model.RoleEntity;
import io.gravitee.rest.api.model.UserEntity;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import io.gravitee.rest.api.service.UserService;
import io.gravitee.rest.api.service.common.ExecutionContext;
import io.gravitee.rest.api.service.common.HRIDToUUID;
import jakarta.inject.Inject;
import jakarta.ws.rs.client.Entity;
import jakarta.ws.rs.core.MediaType;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;

class GroupsResourceTest extends AbstractResourceTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    @Inject
    private ImportGroupCRDUseCase importGroupCRDUseCase;

    @Inject
    private UserService userService;

    @Inject
    private ValidateGroupCRDUseCase validateGroupCRDUseCase;

    @AfterEach
    void tearDown() {
        reset(importGroupCRDUseCase);
        reset(validateGroupCRDUseCase);
        reset(membershipService, userService);
        groupQueryServiceInMemory.reset();
    }

    /**
     * Answers like the import: stores the group of the input under the status' id, so that a read finds it.
     */
    private ImportGroupCRDUseCase.Output storeTheGroup(ImportGroupCRDUseCase.Input input, GroupCRDStatus status) {
        groupQueryServiceInMemory.reset();
        groupQueryServiceInMemory.initWith(List.of(input.spec().toBuilder().id(status.getId()).build().toGroup(ENVIRONMENT)));
        return new ImportGroupCRDUseCase.Output(status);
    }

    private void givenTheImportStores(GroupCRDStatus status) {
        when(importGroupCRDUseCase.execute(any(ImportGroupCRDUseCase.Input.class))).thenAnswer(call ->
            storeTheGroup(call.getArgument(0, ImportGroupCRDUseCase.Input.class), status)
        );
    }

    private void givenStoredMember(String groupId, String userId, String sourceId) {
        var member = MemberEntity.builder()
            .id(userId)
            .type(MembershipMemberType.USER)
            .referenceType(MembershipReferenceType.GROUP)
            .referenceId(groupId)
            .roles(List.of(RoleEntity.builder().scope(io.gravitee.rest.api.model.permissions.RoleScope.API).name("USER").build()))
            .build();
        when(membershipService.getMembersByReference(any(), eq(MembershipReferenceType.GROUP), eq(groupId))).thenReturn(Set.of(member));
        var user = new UserEntity();
        user.setId(userId);
        user.setSource("gravitee");
        user.setSourceId(sourceId);
        when(userService.findByIds(any(), eq(Set.of(userId)))).thenReturn(Set.of(user));
    }

    @Nested
    class Run {

        @BeforeEach
        void setUp() {
            givenTheImportStores(GroupCRDStatus.builder().id("group-id").members(0).build());
        }

        @Test
        void should_answer_the_group_as_stored_which_a_get_reads_back() throws Exception {
            var groupId = HRIDToUUID.group().context(new ExecutionContext(ORGANIZATION, ENVIRONMENT)).hrid("my-group").id();
            givenTheImportStores(GroupCRDStatus.builder().id(groupId).members(1).build());
            // Under ignoreMembers APIM keeps the members it holds: here one added in the console, not the request's.
            givenStoredMember(groupId, "user-admin", "admin");
            // Stored though the request omits them (GKO-3413).
            when(groupService.findById(any(), eq(groupId))).thenReturn(storedDefaultMemberRoles());

            String put;
            try (
                var response = rootTarget()
                    .queryParam("ignoreMembers", true)
                    .request()
                    .accept(MediaType.APPLICATION_JSON_TYPE)
                    .put(Entity.json(readJSON("group-with-members.json")))
            ) {
                assertThat(response.getStatus()).isEqualTo(200);
                assertThat(response.getHeaderString(AbstractResource.STORED_STATE_HEADER)).isEqualTo("true");
                put = response.readEntity(String.class);
            }
            String get;
            try (var response = rootTarget().path("my-group").request().get()) {
                assertThat(response.getStatus()).isEqualTo(200);
                get = response.readEntity(String.class);
            }

            assertThat(JSON.readTree(put)).isEqualTo(JSON.readTree(get));
            var state = JSON.readValue(put, GroupState.class);
            SoftAssertions.assertSoftly(soft -> {
                soft
                    .assertThat(state.getMembers())
                    .singleElement()
                    .satisfies(m -> assertThat(m.getSourceId()).isEqualTo("admin"));
                soft.assertThat(state.getDefaultMemberRoles()).isEqualTo(new GroupDefaultMemberRoles().api("USER"));
            });
        }

        private io.gravitee.rest.api.model.GroupEntity storedDefaultMemberRoles() {
            var group = new io.gravitee.rest.api.model.GroupEntity();
            group.setRoles(Map.of(io.gravitee.rest.api.model.permissions.RoleScope.API, "USER"));
            return group;
        }

        @Test
        void should_answer_the_import_errors_with_the_stored_group() {
            givenTheImportStores(
                GroupCRDStatus.builder()
                    .id("group-id")
                    .members(0)
                    .errors(new GroupCRDStatus.Errors(List.of(), List.of("unknown role")))
                    .build()
            );

            var state = expectEntity("group-with-name.json");

            assertThat(state.getErrors().getWarning()).isEqualTo(List.of("unknown role"));
        }

        @Test
        void should_return_state_from_name() {
            var state = expectEntity("group-with-name.json");
            SoftAssertions.assertSoftly(soft -> {
                soft.assertThat(state.getId()).isEqualTo("group-id");
                soft.assertThat(state.getHrid()).isEqualTo("my-group");
                soft.assertThat(state.getName()).isEqualTo("my-group");
                soft.assertThat(state.getNotifyMembers()).isTrue();
                soft.assertThat(state.getOrganizationId()).isEqualTo(ORGANIZATION);
                soft.assertThat(state.getEnvironmentId()).isEqualTo(ENVIRONMENT);
            });
        }

        @Test
        void should_return_state_with_members() {
            givenTheImportStores(GroupCRDStatus.builder().id("group-id").members(1).build());
            givenStoredMember("group-id", "user-1", "user@example.com");

            var state = expectEntity("group-with-members.json");
            SoftAssertions.assertSoftly(soft -> {
                soft.assertThat(state.getId()).isEqualTo("group-id");
                soft.assertThat(state.getMemberCount()).isEqualTo(1L);
                soft.assertThat(state.getMembers()).hasSize(1);
            });
        }

        @Test
        void should_leave_out_a_member_whose_user_no_longer_exists() {
            givenTheImportStores(GroupCRDStatus.builder().id("group-id").members(2).build());
            var member = MemberEntity.builder()
                .id("user-1")
                .type(MembershipMemberType.USER)
                .referenceType(MembershipReferenceType.GROUP)
                .referenceId("group-id")
                .roles(List.of(RoleEntity.builder().scope(io.gravitee.rest.api.model.permissions.RoleScope.API).name("USER").build()))
                .build();
            var orphan = member.toBuilder().id("user-gone").build();
            when(membershipService.getMembersByReference(any(), eq(MembershipReferenceType.GROUP), eq("group-id"))).thenReturn(
                Set.of(member, orphan)
            );
            var user = new UserEntity();
            user.setId("user-1");
            user.setSource("gravitee");
            user.setSourceId("user@example.com");
            when(userService.findByIds(any(), any())).thenReturn(Set.of(user));

            var state = expectEntity("group-with-members.json");

            SoftAssertions.assertSoftly(soft -> {
                soft.assertThat(state.getMembers()).hasSize(1);
                soft.assertThat(state.getMembers().getFirst().getSourceId()).isEqualTo("user@example.com");
            });
        }

        @Test
        void should_use_name_as_id_when_hrid_contains_uuid() {
            when(importGroupCRDUseCase.execute(any(ImportGroupCRDUseCase.Input.class))).thenAnswer(call -> {
                ImportGroupCRDUseCase.Input input = call.getArgument(0, ImportGroupCRDUseCase.Input.class);
                return storeTheGroup(input, GroupCRDStatus.builder().id(input.spec().getId()).members(0).build());
            });

            var state = expectEntity("group-with-name.json", false, true);
            assertThat(state.getId()).isEqualTo("my-group");
        }
    }

    @Nested
    class DryRun {

        boolean dryRun = true;

        @Test
        void should_return_state_from_validation() {
            when(validateGroupCRDUseCase.execute(any(ImportGroupCRDUseCase.Input.class))).thenReturn(
                new ImportGroupCRDUseCase.Output(GroupCRDStatus.builder().id("generated-id").members(0).build())
            );

            var state = expectEntity("group-with-name.json", dryRun);
            SoftAssertions.assertSoftly(soft -> {
                soft.assertThat(state.getId()).isEqualTo("generated-id");
                soft.assertThat(state.getName()).isEqualTo("my-group");
            });
        }

        @Test
        void should_return_state_with_errors() {
            when(validateGroupCRDUseCase.execute(any(ImportGroupCRDUseCase.Input.class))).thenReturn(
                new ImportGroupCRDUseCase.Output(
                    GroupCRDStatus.builder()
                        .id("generated-id")
                        .members(0)
                        .errors(new GroupCRDStatus.Errors(java.util.List.of(), java.util.List.of("unknown role")))
                        .build()
                )
            );

            var state = expectEntity("group-with-name.json", dryRun);
            SoftAssertions.assertSoftly(soft -> {
                soft.assertThat(state.getId()).isEqualTo("generated-id");
                soft.assertThat(state.getErrors()).isNotNull();
                soft.assertThat(state.getErrors().getWarning()).contains("unknown role");
            });
        }
    }

    @Nested
    class DefaultMemberRolesAndIgnoreMembers {

        @BeforeEach
        void setUp() {
            reset(groupService);
            givenTheImportStores(GroupCRDStatus.builder().id("group-id").members(0).build());
            when(validateGroupCRDUseCase.execute(any(ImportGroupCRDUseCase.Input.class))).thenReturn(
                new ImportGroupCRDUseCase.Output(GroupCRDStatus.builder().id("group-id").members(0).build())
            );
        }

        private void givenStoredDefaultMemberRoles(Map<io.gravitee.rest.api.model.permissions.RoleScope, String> roles) {
            var group = new io.gravitee.rest.api.model.GroupEntity();
            group.setRoles(roles);
            when(groupService.findById(any(), eq("group-id"))).thenReturn(group);
        }

        @Test
        void should_pass_default_member_roles_to_the_use_case_and_answer_the_stored_ones() {
            givenStoredDefaultMemberRoles(
                Map.of(
                    io.gravitee.rest.api.model.permissions.RoleScope.API,
                    "USER",
                    io.gravitee.rest.api.model.permissions.RoleScope.APPLICATION,
                    "USER",
                    io.gravitee.rest.api.model.permissions.RoleScope.API_PRODUCT,
                    "USER"
                )
            );
            var state = expectEntity("group-with-default-member-roles.json");

            var input = ArgumentCaptor.forClass(ImportGroupCRDUseCase.Input.class);
            verify(importGroupCRDUseCase).execute(input.capture());
            SoftAssertions.assertSoftly(soft -> {
                soft
                    .assertThat(input.getValue().spec().getDefaultMemberRoles())
                    .containsExactlyInAnyOrderEntriesOf(
                        Map.of(RoleScope.API, "USER", RoleScope.APPLICATION, "USER", RoleScope.API_PRODUCT, "USER")
                    );
                soft.assertThat(input.getValue().spec().isIgnoreMembers()).isFalse();
                soft.assertThat(state.getDefaultMemberRoles().getApiProduct()).isEqualTo("USER");
            });
        }

        @Test
        void should_leave_default_member_roles_undeclared_when_absent() {
            expectEntity("group-with-name.json");

            var input = ArgumentCaptor.forClass(ImportGroupCRDUseCase.Input.class);
            verify(importGroupCRDUseCase).execute(input.capture());
            assertThat(input.getValue().spec().getDefaultMemberRoles()).isNull();
        }

        @Test
        void should_answer_the_stored_default_member_roles_when_the_spec_omits_them() {
            givenStoredDefaultMemberRoles(Map.of(io.gravitee.rest.api.model.permissions.RoleScope.API, "OWNER"));

            var state = expectEntity("group-with-name.json");

            assertThat(state.getDefaultMemberRoles()).isEqualTo(new GroupDefaultMemberRoles().api("OWNER"));
        }

        @Test
        void should_declare_no_default_member_roles_when_empty() {
            var state = expectEntity("group-with-empty-default-member-roles.json");
            assertThat(state.getDefaultMemberRoles()).isEqualTo(new GroupDefaultMemberRoles());

            var input = ArgumentCaptor.forClass(ImportGroupCRDUseCase.Input.class);
            verify(importGroupCRDUseCase).execute(input.capture());
            assertThat(input.getValue().spec().getDefaultMemberRoles()).isEqualTo(Map.of());
        }

        @ParameterizedTest
        @ValueSource(booleans = { true, false })
        void should_pass_ignore_members_to_the_use_case(boolean dryRun) {
            try (
                var response = rootTarget()
                    .queryParam("dryRun", dryRun)
                    .queryParam("ignoreMembers", true)
                    .request()
                    .accept(MediaType.APPLICATION_JSON_TYPE)
                    .put(Entity.json(readJSON("group-with-members.json")))
            ) {
                assertThat(response.getStatus()).isEqualTo(200);
            }

            var input = ArgumentCaptor.forClass(ImportGroupCRDUseCase.Input.class);
            if (dryRun) {
                verify(validateGroupCRDUseCase).execute(input.capture());
            } else {
                verify(importGroupCRDUseCase).execute(input.capture());
            }
            assertThat(input.getValue().spec().isIgnoreMembers()).isTrue();
        }
    }

    @Nested
    class Authorization {

        private final String groupId = HRIDToUUID.group().context(new ExecutionContext(ORGANIZATION, ENVIRONMENT)).hrid("my-group").id();

        @BeforeEach
        void setUp() {
            givenTheImportStores(GroupCRDStatus.builder().id(groupId).members(0).build());
            when(validateGroupCRDUseCase.execute(any(ImportGroupCRDUseCase.Input.class))).thenReturn(
                new ImportGroupCRDUseCase.Output(GroupCRDStatus.builder().id(groupId).members(0).build())
            );
        }

        @AfterEach
        void tearDown() {
            reset(permissionService);
            groupQueryServiceInMemory.reset();
        }

        @Test
        void should_return_403_when_the_caller_cannot_update_the_existing_group() {
            givenGroup(groupId, ENVIRONMENT);
            denyGroupPermission(UPDATE);

            assertThat(put(readJSON("group-with-name.json"), false, false)).isEqualTo(403);
            verify(importGroupCRDUseCase, never()).execute(any());
        }

        @Test
        void should_return_403_on_dry_run_when_the_caller_cannot_update_the_existing_group() {
            givenGroup(groupId, ENVIRONMENT);
            denyGroupPermission(UPDATE);

            assertThat(put(readJSON("group-with-name.json"), true, false)).isEqualTo(403);
            verify(validateGroupCRDUseCase, never()).execute(any());
        }

        @Test
        void should_update_the_existing_group_with_update_and_no_create() {
            givenGroup(groupId, ENVIRONMENT);
            denyGroupPermission(CREATE);

            assertThat(put(readJSON("group-with-name.json"), false, false)).isEqualTo(200);
            verify(importGroupCRDUseCase).execute(any());
        }

        @Test
        void should_return_403_when_the_caller_cannot_create_a_new_group() {
            denyGroupPermission(CREATE);

            assertThat(put(readJSON("group-with-name.json"), false, false)).isEqualTo(403);
            verify(importGroupCRDUseCase, never()).execute(any());
        }

        @Test
        void should_create_a_new_group_with_create_and_no_update() {
            denyGroupPermission(UPDATE);

            assertThat(put(readJSON("group-with-name.json"), false, false)).isEqualTo(200);
            verify(importGroupCRDUseCase).execute(any());
        }

        @Test
        void should_authorize_a_group_of_another_environment_as_a_creation() {
            givenGroup(groupId, "other-environment");
            denyGroupPermission(UPDATE);

            assertThat(put(readJSON("group-with-name.json"), false, false)).isEqualTo(200);
            verify(importGroupCRDUseCase).execute(any());
        }

        @Test
        void should_return_403_when_an_upper_case_id_names_an_existing_group_the_caller_cannot_update() {
            var existingId = "abc0a85b-9924-4981-bd71-69295353f5ff";
            givenGroup(existingId, ENVIRONMENT);
            denyGroupPermission(UPDATE);

            var spec = "{\"hrid\": \"" + existingId.toUpperCase() + "\", \"name\": \"my-group\"}";
            assertThat(put(spec, false, true)).isEqualTo(403);
            verify(importGroupCRDUseCase, never()).execute(any());
        }

        @Test
        void should_answer_the_request_members_when_the_caller_cannot_read_groups() {
            // One added in the console: a caller without READ must not learn it from the answer.
            givenStoredMember(groupId, "user-admin", "admin");
            denyGroupPermission(READ);

            var state = expectEntity("group-with-members.json");

            assertThat(state.getMembers().size()).isEqualTo(1);
            assertThat(state.getMembers().getFirst().getSourceId()).isEqualTo("user@example.com");
            verify(importGroupCRDUseCase).execute(any());
        }

        @Test
        void should_not_mark_the_request_it_answers_to_a_caller_who_cannot_read_groups_as_the_stored_state() {
            denyGroupPermission(READ);

            try (
                var response = rootTarget()
                    .request()
                    .accept(MediaType.APPLICATION_JSON_TYPE)
                    .put(Entity.json(readJSON("group-with-members.json")))
            ) {
                assertThat(response.getStatus()).isEqualTo(200);
                assertThat(response.getHeaderString(AbstractResource.STORED_STATE_HEADER)).isNull();
            }
        }

        private void givenGroup(String id, String environmentId) {
            groupQueryServiceInMemory.initWith(List.of(Group.builder().id(id).environmentId(environmentId).name("my-group").build()));
        }

        private void denyGroupPermission(RolePermissionAction action) {
            when(permissionService.hasPermission(any(), eq(ENVIRONMENT_GROUP), eq(ENVIRONMENT), eq(action))).thenReturn(false);
        }

        private int put(String spec, boolean dryRun, boolean hridContainsUUID) {
            try (
                var response = rootTarget()
                    .queryParam("dryRun", dryRun)
                    .queryParam("hridContainsUUID", hridContainsUUID)
                    .request()
                    .accept(MediaType.APPLICATION_JSON_TYPE)
                    .put(Entity.json(spec))
            ) {
                return response.getStatus();
            }
        }
    }

    @Override
    protected String contextPath() {
        return "/organizations/" + ORGANIZATION + "/environments/" + ENVIRONMENT + "/groups";
    }

    private GroupState expectEntity(String spec) {
        return expectEntity(spec, false, false);
    }

    private GroupState expectEntity(String spec, boolean dryRun) {
        return expectEntity(spec, dryRun, false);
    }

    private GroupState expectEntity(String spec, boolean dryRun, boolean hridContainsUUID) {
        try (
            var response = rootTarget()
                .queryParam("dryRun", dryRun)
                .queryParam("hridContainsUUID", hridContainsUUID)
                .request()
                .accept(MediaType.APPLICATION_JSON_TYPE)
                .put(Entity.json(readJSON(spec)))
        ) {
            assertThat(response.getStatus()).isEqualTo(200);
            return response.readEntity(GroupState.class);
        }
    }
}
