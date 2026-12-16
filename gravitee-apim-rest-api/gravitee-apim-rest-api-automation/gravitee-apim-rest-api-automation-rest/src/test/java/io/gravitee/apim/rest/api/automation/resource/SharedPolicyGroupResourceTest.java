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

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import inmemory.SharedPolicyGroupCrudServiceInMemory;
import io.gravitee.apim.core.shared_policy_group.model.SharedPolicyGroup;
import io.gravitee.apim.core.shared_policy_group.use_case.CreateSharedPolicyGroupUseCase;
import io.gravitee.apim.core.shared_policy_group.use_case.DeleteSharedPolicyGroupUseCase;
import io.gravitee.apim.rest.api.automation.model.SharedPolicyGroupState;
import io.gravitee.apim.rest.api.automation.resource.base.AbstractResourceTest;
import io.gravitee.definition.model.v4.flow.step.Step;
import io.gravitee.rest.api.model.permissions.RolePermission;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import io.gravitee.rest.api.service.common.ExecutionContext;
import io.gravitee.rest.api.service.common.HRIDToUUID;
import jakarta.inject.Inject;
import jakarta.ws.rs.client.Entity;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * @author Antoine CORDIER (antoine.cordier at graviteesource.com)
 * @author GraviteeSource Team
 */
class SharedPolicyGroupResourceTest extends AbstractResourceTest {

    static final String HRID = "spg-foo";
    static final String GUID = "raw-legacy-uuid";
    static final ObjectMapper JSON = new ObjectMapper();

    @Inject
    SharedPolicyGroupCrudServiceInMemory sharedPolicyGroupCrudService;

    @Inject
    CreateSharedPolicyGroupUseCase createSharedPolicyGroupUseCase;

    @Inject
    DeleteSharedPolicyGroupUseCase deleteSharedPolicyGroupUseCase;

    @Override
    protected String contextPath() {
        return "/organizations/" + ORGANIZATION + "/environments/" + ENVIRONMENT + "/shared-policy-groups";
    }

    @AfterEach
    void tearDown() {
        sharedPolicyGroupCrudService.reset();
        reset(createSharedPolicyGroupUseCase, permissionService);
    }

    private void givenExistingSharedPolicyGroup() {
        givenExistingSharedPolicyGroup(List.of(Step.builder().name("step-name").build()));
    }

    private void givenExistingSharedPolicyGroup(List<Step> steps) {
        var spg = HRIDToUUID.sharedPolicyGroup().context(new ExecutionContext(ORGANIZATION, ENVIRONMENT)).hrid(HRID);
        sharedPolicyGroupCrudService.initWith(
            List.of(
                SharedPolicyGroup.builder()
                    .id(spg.id())
                    .crossId(spg.crossId())
                    .hrid(HRID)
                    .environmentId(ENVIRONMENT)
                    .organizationId(ORGANIZATION)
                    .steps(steps)
                    .build()
            )
        );
    }

    private void givenExistingSharedPolicyGroupWithLegacyId() {
        sharedPolicyGroupCrudService.initWith(
            List.of(
                SharedPolicyGroup.builder()
                    .id(GUID)
                    .crossId("legacy-cross-id")
                    .hrid(GUID)
                    .environmentId(ENVIRONMENT)
                    .organizationId(ORGANIZATION)
                    .build()
            )
        );
    }

    @Nested
    class Get {

        @BeforeEach
        void setUp() {
            givenExistingSharedPolicyGroup();
        }

        @Test
        void should_get_shared_policy_group_from_known_hrid() {
            try (var response = rootTarget().path(HRID).request().get()) {
                var state = response.readEntity(SharedPolicyGroupState.class);
                SoftAssertions.assertSoftly(soft -> {
                    soft.assertThat(state.getId()).isNotBlank();
                    soft.assertThat(state.getCrossId()).isNotBlank();
                    soft.assertThat(state.getHrid()).isEqualTo(HRID);
                    soft.assertThat(state.getEnvironmentId()).isEqualTo(ENVIRONMENT);
                    soft.assertThat(state.getOrganizationId()).isEqualTo(ORGANIZATION);
                    soft.assertThat(state.getSteps()).isNotEmpty();
                });
            }
        }

        @Test
        void should_hide_steps_from_a_caller_who_cannot_update_shared_policy_groups() {
            when(
                permissionService.hasPermission(
                    any(),
                    eq(RolePermission.ENVIRONMENT_SHARED_POLICY_GROUP),
                    eq(ENVIRONMENT),
                    eq(RolePermissionAction.UPDATE)
                )
            ).thenReturn(false);

            try (var response = rootTarget().path(HRID).request().get()) {
                assertThat(response.getStatus()).isEqualTo(200);
                assertThat(response.readEntity(Map.class)).containsEntry("hrid", HRID).doesNotContainKey("steps");
            }
        }

        @Test
        void should_get_shared_policy_group_from_known_guid() {
            sharedPolicyGroupCrudService.reset();
            givenExistingSharedPolicyGroupWithLegacyId();

            try (var response = rootTarget().path(GUID).queryParam("hridContainsUUID", true).request().get()) {
                var state = response.readEntity(SharedPolicyGroupState.class);
                assertThat(state.getId()).isEqualTo(GUID);
            }
        }

        @Test
        void should_return_a_404_status_code_with_unknown_hrid() {
            try (var response = rootTarget().path("unknown").request().get()) {
                assertThat(response.getStatus()).isEqualTo(404);
            }
            assertThat(sharedPolicyGroupCrudService.storage()).isNotEmpty();
        }
    }

    @Nested
    class Delete {

        @BeforeEach
        void setUp() {
            givenExistingSharedPolicyGroup(List.of());
        }

        @Nested
        class Run {

            @Test
            void should_delete_shared_policy_group_and_return_no_content() {
                assertThat(sharedPolicyGroupCrudService.storage()).isNotEmpty();
                try (var response = rootTarget().path(HRID).request().delete()) {
                    assertThat(response.getStatus()).isEqualTo(204);
                }
                assertThat(sharedPolicyGroupCrudService.storage()).isEmpty();
            }

            @Test
            void should_delete_shared_policy_group_with_guid() {
                sharedPolicyGroupCrudService.reset();
                givenExistingSharedPolicyGroupWithLegacyId();

                assertThat(sharedPolicyGroupCrudService.storage()).isNotEmpty();
                try (var response = rootTarget().path(GUID).queryParam("hridContainsUUID", true).request().delete()) {
                    assertThat(response.getStatus()).isEqualTo(204);
                }
                assertThat(sharedPolicyGroupCrudService.storage()).isEmpty();
            }

            @Test
            void should_return_a_404_status_code_with_unknown_hrid() {
                try (var response = rootTarget().path("unknown").request().delete()) {
                    assertThat(response.getStatus()).isEqualTo(404);
                }
                assertThat(sharedPolicyGroupCrudService.storage()).isNotEmpty();
            }
        }

        @Nested
        class DryRun {

            @Test
            void should_not_delete_shared_policy_group_and_return_no_content() {
                assertThat(sharedPolicyGroupCrudService.storage()).isNotEmpty();
                try (var response = rootTarget().path(HRID).queryParam("dryRun", true).request().delete()) {
                    assertThat(response.getStatus()).isEqualTo(204);
                }
                assertThat(sharedPolicyGroupCrudService.storage()).isNotEmpty();
            }

            @Test
            void should_return_a_404_status_code_with_unknown_hrid() {
                try (var response = rootTarget().path("unknown").queryParam("dryRun", true).request().delete()) {
                    assertThat(response.getStatus()).isEqualTo(404);
                }
                assertThat(sharedPolicyGroupCrudService.storage()).isNotEmpty();
            }
        }
    }

    @Nested
    class Put {

        @Nested
        class Run {

            @BeforeEach
            void setUp() {
                givenTheCreationStores(UnaryOperator.identity());
            }

            /**
             * Answers like the creation: stores the shared policy group to create, changed by stored, so that a read finds it.
             */
            private void givenTheCreationStores(UnaryOperator<SharedPolicyGroup> stored) {
                when(createSharedPolicyGroupUseCase.execute(any(CreateSharedPolicyGroupUseCase.Input.class))).thenAnswer(invocation -> {
                    CreateSharedPolicyGroupUseCase.Input argument = invocation.getArgument(0);
                    var spgToCreate = argument.sharedPolicyGroupToCreate();
                    var created = SharedPolicyGroup.from(spgToCreate)
                        .toBuilder()
                        .id(spgToCreate.getId())
                        .environmentId(ENVIRONMENT)
                        .organizationId(ORGANIZATION)
                        .build();
                    return new CreateSharedPolicyGroupUseCase.Output(sharedPolicyGroupCrudService.create(stored.apply(created)));
                });
            }

            /**
             * APIM completes a step configuration with the defaults of the policy schema when it stores it.
             */
            private SharedPolicyGroup withSchemaDefault(SharedPolicyGroup spg) {
                spg.getSteps().forEach(step -> step.setConfiguration("{\"addHeaders\":true,\"schemaDefault\":true}"));
                return spg;
            }

            @Test
            void should_answer_the_shared_policy_group_as_stored_which_a_get_reads_back() throws Exception {
                givenTheCreationStores(this::withSchemaDefault);

                String put;
                try (
                    var response = rootTarget().queryParam("dryRun", false).request().put(Entity.json(readJSON("shared-policy-group.json")))
                ) {
                    assertThat(response.getStatus()).isEqualTo(200);
                    assertThat(response.getHeaderString(AbstractResource.STORED_STATE_HEADER)).isEqualTo("true");
                    put = response.readEntity(String.class);
                }
                String get;
                try (var response = rootTarget().path(HRID).request().get()) {
                    assertThat(response.getStatus()).isEqualTo(200);
                    get = response.readEntity(String.class);
                }

                assertThat(JSON.readTree(put)).isEqualTo(JSON.readTree(get));
                assertThat(JSON.readTree(put).at("/steps/0/configuration/schemaDefault").asBoolean()).isTrue();
            }

            @Test
            void should_answer_the_request_when_the_caller_cannot_read_shared_policy_groups() throws Exception {
                givenTheCreationStores(this::withSchemaDefault);
                when(
                    permissionService.hasPermission(
                        any(),
                        eq(RolePermission.ENVIRONMENT_SHARED_POLICY_GROUP),
                        eq(ENVIRONMENT),
                        eq(RolePermissionAction.READ)
                    )
                ).thenReturn(false);

                try (
                    var response = rootTarget().queryParam("dryRun", false).request().put(Entity.json(readJSON("shared-policy-group.json")))
                ) {
                    assertThat(response.getStatus()).isEqualTo(200);
                    assertThat(response.getHeaderString(AbstractResource.STORED_STATE_HEADER)).isNull();
                    var answer = JSON.readTree(response.readEntity(String.class));
                    assertThat(answer.at("/steps/0/configuration").has("schemaDefault")).isFalse();
                    assertThat(answer.at("/steps/0/configuration/addHeaders").asBoolean()).isTrue();
                }
            }

            @Test
            void should_return_state_from_hrid() {
                var state = putAndReadEntity("shared-policy-group.json", false);
                var spg = HRIDToUUID.sharedPolicyGroup().context(new ExecutionContext(ORGANIZATION, ENVIRONMENT)).hrid(HRID);
                SoftAssertions.assertSoftly(soft -> {
                    soft.assertThat(state.getCrossId()).isEqualTo(spg.crossId());
                    soft.assertThat(state.getId()).isEqualTo(spg.id());
                    soft.assertThat(state.getOrganizationId()).isEqualTo(ORGANIZATION);
                    soft.assertThat(state.getEnvironmentId()).isEqualTo(ENVIRONMENT);
                    soft.assertThat(state.getHrid()).isEqualTo("spg-foo");
                });
            }

            @Test
            void should_return_state_from_cross_id() {
                var state = putAndReadEntity("shared-policy-group-with-cross-id-and-hrid.json", false);
                SoftAssertions.assertSoftly(soft -> {
                    soft.assertThat(state.getHrid()).isEqualTo("spg-foo");
                    soft.assertThat(state.getCrossId()).isEqualTo("spg-cross-id");
                    soft.assertThat(state.getId()).isNotBlank();
                    soft.assertThat(state.getOrganizationId()).isEqualTo(ORGANIZATION);
                    soft.assertThat(state.getEnvironmentId()).isEqualTo(ENVIRONMENT);
                });
            }

            @Test
            void should_accept_step_values_longer_than_64_characters() {
                try (
                    var response = rootTarget()
                        .queryParam("dryRun", false)
                        .request()
                        .put(Entity.json(readJSON("shared-policy-group-with-long-fields.json")))
                ) {
                    assertThat(response.getStatus()).isEqualTo(200);
                }
            }

            @Test
            void should_reject_with_cross_id_and_no_hrid() {
                try (
                    var response = rootTarget()
                        .queryParam("dryRun", false)
                        .request()
                        .put(Entity.json(readJSON("shared-policy-group-with-cross-id-and-no-hrid.json")))
                ) {
                    assertThat(response.getStatus()).isEqualTo(400);
                }
            }

            @Test
            void should_reject_edge_api_type() {
                try (
                    var response = rootTarget()
                        .queryParam("dryRun", false)
                        .request()
                        .put(Entity.json(readJSON("shared-policy-group-with-edge-type.json")))
                ) {
                    assertThat(response.getStatus()).isEqualTo(400);
                }
            }
        }

        @Nested
        class DryRun {

            @Test
            void should_not_mark_its_answer_as_the_stored_state() {
                try (
                    var response = rootTarget().queryParam("dryRun", true).request().put(Entity.json(readJSON("shared-policy-group.json")))
                ) {
                    assertThat(response.getStatus()).isEqualTo(200);
                    assertThat(response.getHeaderString(AbstractResource.STORED_STATE_HEADER)).isNull();
                }
            }

            @Test
            void should_return_state_from_hrid() {
                var state = putAndReadEntity("shared-policy-group.json", true);
                SoftAssertions.assertSoftly(soft -> {
                    soft.assertThat(state.getCrossId()).isNotBlank();
                    soft.assertThat(state.getId()).isNotBlank();
                    soft.assertThat(state.getOrganizationId()).isEqualTo(ORGANIZATION);
                    soft.assertThat(state.getEnvironmentId()).isEqualTo(ENVIRONMENT);
                    soft.assertThat(state.getHrid()).isEqualTo("spg-foo");
                });
            }

            @Test
            void should_return_state_from_cross_id_no_hrid() {
                try (
                    var response = rootTarget()
                        .queryParam("dryRun", true)
                        .request()
                        .put(Entity.json(readJSON("shared-policy-group-with-cross-id-and-no-hrid.json")))
                ) {
                    assertThat(response.getStatus()).isEqualTo(400);
                }
            }

            @Test
            void should_reject_edge_api_type() {
                try (
                    var response = rootTarget()
                        .queryParam("dryRun", true)
                        .request()
                        .put(Entity.json(readJSON("shared-policy-group-with-edge-type.json")))
                ) {
                    assertThat(response.getStatus()).isEqualTo(400);
                }
            }
        }

        private SharedPolicyGroupState putAndReadEntity(String spec, boolean dryRun) {
            try (var response = rootTarget().queryParam("dryRun", dryRun).request().put(Entity.json(readJSON(spec)))) {
                return response.readEntity(SharedPolicyGroupState.class);
            }
        }
    }

    @Nested
    class InvalidSpec {

        @Test
        void should_return_400_when_api_type_is_native() {
            putInvalidSpecAndAssertBadRequest(readJSON("shared-policy-group.json").replace("\"PROXY\"", "\"NATIVE\""));
        }

        @Test
        void should_return_400_when_phase_is_entrypoint_connect() {
            putInvalidSpecAndAssertBadRequest(readJSON("shared-policy-group.json").replace("\"REQUEST\"", "\"ENTRYPOINT_CONNECT\""));
        }

        @Test
        void should_return_400_when_phase_is_interact() {
            putInvalidSpecAndAssertBadRequest(readJSON("shared-policy-group.json").replace("\"REQUEST\"", "\"INTERACT\""));
        }

        @Test
        void should_return_400_when_proxy_api_type_has_subscribe_phase() {
            putInvalidSpecAndAssertBadRequest(readJSON("shared-policy-group.json").replace("\"REQUEST\"", "\"SUBSCRIBE\""));
        }

        private void putInvalidSpecAndAssertBadRequest(String spec) {
            try (var response = rootTarget().request().put(Entity.json(spec))) {
                assertThat(response.getStatus()).isEqualTo(400);
            }
        }
    }
}
