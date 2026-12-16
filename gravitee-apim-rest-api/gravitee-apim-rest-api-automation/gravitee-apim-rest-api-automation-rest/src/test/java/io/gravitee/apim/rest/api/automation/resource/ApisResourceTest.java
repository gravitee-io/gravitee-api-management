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

import static io.gravitee.rest.api.model.permissions.RolePermission.API_DEFINITION;
import static io.gravitee.rest.api.model.permissions.RolePermission.ENVIRONMENT_API;
import static io.gravitee.rest.api.model.permissions.RolePermissionAction.CREATE;
import static io.gravitee.rest.api.model.permissions.RolePermissionAction.READ;
import static io.gravitee.rest.api.model.permissions.RolePermissionAction.UPDATE;
import static org.assertj.core.api.AssertionsForClassTypes.assertThat;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import inmemory.SharedPolicyGroupCrudServiceInMemory;
import io.gravitee.apim.core.api.domain_service.ValidateApiCRDDomainService;
import io.gravitee.apim.core.api.model.Api;
import io.gravitee.apim.core.api.model.crd.ApiCRDSpec;
import io.gravitee.apim.core.api.model.crd.ApiCRDStatus;
import io.gravitee.apim.core.api.query_service.ApiQueryService;
import io.gravitee.apim.core.api.use_case.ExportApiCRDUseCase;
import io.gravitee.apim.core.api.use_case.ImportApiCRDUseCase;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.cluster.exception.ClusterBindingNotAllowedException;
import io.gravitee.apim.core.shared_policy_group.model.SharedPolicyGroup;
import io.gravitee.apim.core.validation.Validator;
import io.gravitee.apim.rest.api.automation.helpers.SharedPolicyGroupIdHelper;
import io.gravitee.apim.rest.api.automation.model.ApiV4State;
import io.gravitee.apim.rest.api.automation.model.FlowMode;
import io.gravitee.apim.rest.api.automation.resource.base.AbstractResourceTest;
import io.gravitee.definition.model.v4.analytics.tracing.MaskingType;
import io.gravitee.definition.model.v4.flow.Flow;
import io.gravitee.definition.model.v4.flow.step.Step;
import io.gravitee.definition.model.v4.listener.http.HttpListener;
import io.gravitee.rest.api.model.context.OriginContext;
import io.gravitee.rest.api.model.permissions.RolePermission;
import io.gravitee.rest.api.service.common.ExecutionContext;
import io.gravitee.rest.api.service.common.HRIDToUUID;
import jakarta.inject.Inject;
import jakarta.ws.rs.client.Entity;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeSet;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javax.annotation.Nonnull;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;

class ApisResourceTest extends AbstractResourceTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    @Inject
    private ImportApiCRDUseCase importApiCRDUseCase;

    @Inject
    private ExportApiCRDUseCase exportApiCRDUseCase;

    @Inject
    private ValidateApiCRDDomainService validateApiCRDDomainService;

    @Inject
    private ApiQueryService apiQueryService;

    @Inject
    private SharedPolicyGroupCrudServiceInMemory sharedPolicyGroupCrudService;

    private ApiCRDSpec storedSpec;

    @AfterEach
    void tearDown() {
        reset(importApiCRDUseCase);
        reset(exportApiCRDUseCase);
        reset(validateApiCRDDomainService);
        reset(apiQueryService);
        reset(permissionService);
        apiCrudService.reset();
        sharedPolicyGroupCrudService.reset();
    }

    @Nested
    class Authorization {

        private static final String EXISTING_API_ID = "existing-api-id";

        @BeforeEach
        void setUp() {
            givenTheImportStores(
                ApiCRDStatus.builder().id(EXISTING_API_ID).organizationId(ORGANIZATION).environmentId(ENVIRONMENT).build()
            );
            when(validateApiCRDDomainService.validateAndSanitize(any(ValidateApiCRDDomainService.Input.class))).thenAnswer(call ->
                Validator.Result.ofValue(call.getArgument(0))
            );
        }

        @Test
        void should_return_403_when_the_caller_cannot_update_the_existing_api() {
            givenExistingApi();
            when(permissionService.hasPermission(any(), eq(API_DEFINITION), eq(EXISTING_API_ID), eq(UPDATE))).thenReturn(false);

            assertThat(status(false)).isEqualTo(403);
            verify(importApiCRDUseCase, never()).execute(any());
        }

        @Test
        void should_return_403_on_dry_run_when_the_caller_cannot_update_the_existing_api() {
            givenExistingApi();
            when(permissionService.hasPermission(any(), eq(API_DEFINITION), eq(EXISTING_API_ID), eq(UPDATE))).thenReturn(false);

            assertThat(status(true)).isEqualTo(403);
            verify(validateApiCRDDomainService, never()).validateAndSanitize(any());
        }

        @ParameterizedTest
        @ValueSource(booleans = { false, true })
        void should_return_403_when_the_caller_cannot_read_the_existing_api(boolean dryRun) {
            givenExistingApi();
            when(permissionService.hasPermission(any(), eq(API_DEFINITION), eq(EXISTING_API_ID), eq(READ))).thenReturn(false);

            assertThat(status(dryRun)).isEqualTo(403);
            verify(importApiCRDUseCase, never()).execute(any());
        }

        @Test
        void should_update_the_existing_api_with_update_on_it_and_no_create_on_the_environment() {
            givenExistingApi();
            when(permissionService.hasPermission(any(), eq(ENVIRONMENT_API), eq(ENVIRONMENT), eq(CREATE))).thenReturn(false);

            assertThat(status(false)).isEqualTo(200);
            verify(importApiCRDUseCase).execute(any());
        }

        @ParameterizedTest
        @ValueSource(strings = { "API_PLAN", "API_GATEWAY_DEFINITION" })
        void should_return_403_when_the_caller_cannot_read_the_plan_gateway_details_of_the_existing_api(String permission) {
            givenExistingApi();
            when(permissionService.hasPermission(any(), eq(RolePermission.valueOf(permission)), eq(EXISTING_API_ID), eq(READ))).thenReturn(
                false
            );

            assertThat(status(false)).isEqualTo(403);
            verify(importApiCRDUseCase, never()).execute(any());
        }

        @ParameterizedTest
        @ValueSource(strings = { "API_PLAN", "API_GATEWAY_DEFINITION" })
        void should_return_403_on_dry_run_when_the_caller_cannot_read_the_plan_gateway_details_of_the_existing_api(String permission) {
            givenExistingApi();
            when(permissionService.hasPermission(any(), eq(RolePermission.valueOf(permission)), eq(EXISTING_API_ID), eq(READ))).thenReturn(
                false
            );

            assertThat(status(true)).isEqualTo(403);
            verify(validateApiCRDDomainService, never()).validateAndSanitize(any());
        }

        @Test
        void should_create_the_api_without_plan_gateway_read() {
            when(permissionService.hasPermission(any(), eq(RolePermission.API_GATEWAY_DEFINITION), any(), eq(READ))).thenReturn(false);

            assertThat(status(false)).isEqualTo(200);
            verify(importApiCRDUseCase).execute(any());
        }

        @Test
        void should_return_403_when_creating_without_create_on_the_environment() {
            when(permissionService.hasPermission(any(), eq(ENVIRONMENT_API), eq(ENVIRONMENT), eq(CREATE))).thenReturn(false);

            assertThat(status(false)).isEqualTo(403);
            verify(importApiCRDUseCase, never()).execute(any());
        }

        @Test
        void should_create_the_api_with_create_on_the_environment() {
            assertThat(status(false)).isEqualTo(200);
            verify(importApiCRDUseCase).execute(any());
        }

        @ParameterizedTest
        @ValueSource(booleans = { false, true })
        void should_return_403_when_the_caller_cannot_update_the_api_named_by_the_id_of_a_spec_without_cross_id(boolean dryRun) {
            apiCrudService.initWith(List.of(anApiManagedByAutomation()));
            when(permissionService.hasPermission(any(), eq(API_DEFINITION), eq("api-id"), eq(UPDATE))).thenReturn(false);

            assertThat(statusWithUuidAndNoCrossId(dryRun)).isEqualTo(403);
            verify(importApiCRDUseCase, never()).execute(any());
            verify(validateApiCRDDomainService, never()).validateAndSanitize(any());
        }

        @Test
        void should_update_the_api_named_by_the_id_of_a_spec_without_cross_id_with_update_on_it() {
            apiCrudService.initWith(List.of(anApiManagedByAutomation()));
            when(permissionService.hasPermission(any(), eq(ENVIRONMENT_API), eq(ENVIRONMENT), eq(CREATE))).thenReturn(false);

            assertThat(statusWithUuidAndNoCrossId(false)).isEqualTo(200);
            verify(importApiCRDUseCase).execute(any());
        }

        private void givenExistingApi() {
            var crossId = HRIDToUUID.api()
                .context(AuditInfo.builder().organizationId(ORGANIZATION).environmentId(ENVIRONMENT).build())
                .hrid("api-hrid")
                .crossId();
            when(apiQueryService.findByEnvironmentIdAndCrossId(ENVIRONMENT, crossId)).thenReturn(
                Optional.of(Api.builder().id(EXISTING_API_ID).environmentId(ENVIRONMENT).crossId(crossId).build())
            );
        }

        private int status(boolean dryRun) {
            try (
                var response = rootTarget()
                    .queryParam("dryRun", dryRun)
                    .request()
                    .accept(MediaType.APPLICATION_JSON_TYPE)
                    .put(Entity.json(readJSON("api-with-hrid.json")))
            ) {
                return response.getStatus();
            }
        }

        @ParameterizedTest
        @ValueSource(booleans = { false, true })
        void should_return_400_when_the_id_of_a_spec_without_cross_id_names_an_api_created_in_the_console(boolean dryRun) {
            apiCrudService.initWith(
                List.of(Api.builder().id("api-id").environmentId(ENVIRONMENT).originContext(new OriginContext.Management()).build())
            );

            assertThat(statusWithUuidAndNoCrossId(dryRun)).isEqualTo(400);
            verify(importApiCRDUseCase, never()).execute(any());
        }

        private static Api anApiManagedByAutomation() {
            return Api.builder()
                .id("api-id")
                .environmentId(ENVIRONMENT)
                .originContext(
                    new OriginContext.Kubernetes(OriginContext.Kubernetes.Mode.FULLY_MANAGED, OriginContext.Origin.KUBERNETES.name())
                )
                .build();
        }

        private int statusWithUuidAndNoCrossId(boolean dryRun) {
            var spec = readJSON("api-with-uuid.json").replace("\"crossId\": \"api-cross-id\",", "");
            try (
                var response = rootTarget()
                    .queryParam("dryRun", dryRun)
                    .queryParam("hridContainsUUID", true)
                    .request()
                    .accept(MediaType.APPLICATION_JSON_TYPE)
                    .put(Entity.json(spec))
            ) {
                return response.getStatus();
            }
        }
    }

    @Nested
    class Run {

        @BeforeEach
        void setUp() {
            givenTheImportStores(
                ApiCRDStatus.builder().id("api-id").crossId("api-cross-id").organizationId(ORGANIZATION).environmentId(ENVIRONMENT).build()
            );
        }

        @Test
        void should_return_state_from_hrid() {
            var state = expectEntity("api-with-hrid.json");
            SoftAssertions.assertSoftly(soft -> {
                soft.assertThat(state.getCrossId()).isEqualTo("api-cross-id");
                soft.assertThat(state.getId()).isEqualTo("api-id");
                soft.assertThat(state.getOrganizationId()).isEqualTo(ORGANIZATION);
                soft.assertThat(state.getEnvironmentId()).isEqualTo(ENVIRONMENT);
                soft.assertThat(state.getHrid()).isEqualTo("api-hrid");
            });
        }

        @Test
        void should_return_generated_plan_ids() {
            givenTheImportStores(
                ApiCRDStatus.builder()
                    .id("api-id")
                    .crossId("api-cross-id")
                    .organizationId(ORGANIZATION)
                    .environmentId(ENVIRONMENT)
                    .plans(Map.of("KEY_LESS", "plan-id"))
                    .build()
            );

            var state = expectEntity("api-with-hrid.json");

            assertThat(state.getPlans().getFirst().getId()).isEqualTo("plan-id");
        }

        @Test
        void should_return_state_from_dotted_hrid() {
            var state = expectEntity("api-with-dotted-hrid.json");
            SoftAssertions.assertSoftly(soft -> {
                soft.assertThat(state.getCrossId()).isEqualTo("api-cross-id");
                soft.assertThat(state.getId()).isEqualTo("api-id");
                soft.assertThat(state.getOrganizationId()).isEqualTo(ORGANIZATION);
                soft.assertThat(state.getEnvironmentId()).isEqualTo(ENVIRONMENT);
                soft.assertThat(state.getHrid()).isEqualTo("api-hrid.dotted");
            });
        }

        @ParameterizedTest
        @ValueSource(booleans = { false, true })
        void should_mark_only_a_write_answer_as_the_stored_state(boolean dryRun) {
            when(validateApiCRDDomainService.validateAndSanitize(any(ValidateApiCRDDomainService.Input.class))).thenAnswer(call ->
                Validator.Result.ofValue(call.getArgument(0))
            );

            try (
                var response = rootTarget()
                    .queryParam("dryRun", dryRun)
                    .request()
                    .accept(MediaType.APPLICATION_JSON_TYPE)
                    .put(Entity.json(readJSON("api-with-hrid.json")))
            ) {
                assertThat(response.getStatus()).isEqualTo(200);
                assertThat(response.getHeaderString(AbstractResource.STORED_STATE_HEADER)).isEqualTo(dryRun ? null : "true");
            }
        }

        @ParameterizedTest
        @ValueSource(booleans = { false, true })
        void should_accept_lowercase_enum_values(boolean dryRun) {
            when(validateApiCRDDomainService.validateAndSanitize(any(ValidateApiCRDDomainService.Input.class))).thenAnswer(call ->
                Validator.Result.ofValue(call.getArgument(0))
            );

            var state = expectEntity("api-with-lowercase-flow-mode.json", dryRun, false);

            SoftAssertions.assertSoftly(soft -> {
                soft.assertThat(state.getHrid()).isEqualTo("api-hrid");
            });
        }

        @ParameterizedTest
        @ValueSource(booleans = { false, true })
        void should_read_a_hyphenated_flow_mode(boolean dryRun) {
            when(validateApiCRDDomainService.validateAndSanitize(any(ValidateApiCRDDomainService.Input.class))).thenAnswer(call ->
                Validator.Result.ofValue(call.getArgument(0))
            );

            var state = expectEntity("api-with-hyphenated-flow-mode.json", dryRun, false);

            assertThat(state.getFlowExecution().getMode()).isEqualTo(FlowMode.BEST_MATCH);
        }

        @ParameterizedTest
        @ValueSource(strings = { "best-match", "BEST-MATCH", "Best-Match", "best_match" })
        void should_read_every_spelling_of_best_match_gko_4_11_accepted(String mode) {
            try (
                var response = rootTarget()
                    .queryParam("dryRun", false)
                    .request()
                    .accept(MediaType.APPLICATION_JSON_TYPE)
                    .put(Entity.json(readJSON("api-with-hyphenated-flow-mode.json").replace("best-match", mode)))
            ) {
                assertThat(response.getStatus()).isEqualTo(200);
                assertThat(response.readEntity(ApiV4State.class).getFlowExecution().getMode()).isEqualTo(FlowMode.BEST_MATCH);
            }
        }

        @Test
        void should_reject_an_unknown_flow_mode() {
            try (
                var response = rootTarget()
                    .queryParam("dryRun", false)
                    .request()
                    .accept(MediaType.APPLICATION_JSON_TYPE)
                    .put(Entity.json(readJSON("api-with-hyphenated-flow-mode.json").replace("best-match", "best match")))
            ) {
                assertThat(response.getStatus()).isEqualTo(400);
                assertThat(response.readEntity(String.class)).doesNotContain("io.gravitee");
            }
        }

        @Test
        void should_reject_a_flow_mode_that_is_not_a_string() {
            try (
                var response = rootTarget()
                    .queryParam("dryRun", false)
                    .request()
                    .accept(MediaType.APPLICATION_JSON_TYPE)
                    .put(Entity.json(readJSON("api-with-hyphenated-flow-mode.json").replace("\"best-match\"", "{}")))
            ) {
                assertThat(response.getStatus()).isEqualTo(400);
                assertThat(response.readEntity(String.class)).doesNotContain("NullPointerException").doesNotContain("io.gravitee");
            }
        }

        @ParameterizedTest
        @ValueSource(ints = { 257, 4000 })
        void should_accept_a_step_description_up_to_4000_characters(int length) {
            try (var response = putWithStepDescription(length)) {
                assertThat(response.getStatus()).isEqualTo(200);
            }
        }

        @Test
        void should_reject_a_step_description_over_4000_characters() {
            try (var response = putWithStepDescription(4001)) {
                assertThat(response.getStatus()).isEqualTo(400);
            }
        }

        private Response putWithStepDescription(int length) {
            var flow = """
                { "enabled": true, "request": [ { "enabled": true, "policy": "transform-headers", "description": "%s" } ] }
                """.formatted("d".repeat(length));
            return rootTarget()
                .queryParam("dryRun", false)
                .request()
                .accept(MediaType.APPLICATION_JSON_TYPE)
                .put(Entity.json(readJSON("api-with-hrid.json").replaceFirst("\"flows\": \\[]", "\"flows\": [" + flow + "]")));
        }

        @ParameterizedTest
        @ValueSource(booleans = { false, true })
        void should_accept_values_longer_than_64_characters(boolean dryRun) {
            when(validateApiCRDDomainService.validateAndSanitize(any(ValidateApiCRDDomainService.Input.class))).thenAnswer(call ->
                Validator.Result.ofValue(call.getArgument(0))
            );

            var state = expectEntity("api-with-long-fields.json", dryRun, false);

            SoftAssertions.assertSoftly(soft -> {
                soft
                    .assertThat(state.getLabels())
                    .containsExactly("repro-18469-this-label-is-deliberately-longer-than-sixty-four-characters-0123456789");
                soft.assertThat(state.getVersion()).hasSize(65);
                soft.assertThat(state.getPlans().getFirst().getName()).hasSize(65);
                soft.assertThat(state.getPages().getFirst().getName()).hasSize(65);
            });
        }

        @Test
        void should_return_state_from_guid() {
            givenTheImportStores(
                ApiCRDStatus.builder()
                    .id("api-hrid")
                    .crossId("api-cross-id")
                    .organizationId(ORGANIZATION)
                    .environmentId(ENVIRONMENT)
                    .build()
            );

            var state = expectEntity("api-with-hrid.json", false, true);
            SoftAssertions.assertSoftly(soft -> {
                // The hrid sent is the API's id: the import stores no hrid, and a GET answers none
                soft.assertThat(state.getHrid()).isNull();
                soft.assertThat(state.getCrossId()).isEqualTo("api-cross-id");
                soft.assertThat(state.getId()).isEqualTo("api-hrid");
                soft.assertThat(state.getOrganizationId()).isEqualTo(ORGANIZATION);
                soft.assertThat(state.getEnvironmentId()).isEqualTo(ENVIRONMENT);
            });
        }

        @Test
        void should_return_state_from_cross_id_hrid() {
            var state = expectEntity("api-with-cross-id-and-hrid.json");
            SoftAssertions.assertSoftly(soft -> {
                soft.assertThat(state.getCrossId()).isEqualTo("api-cross-id");
                soft.assertThat(state.getId()).isEqualTo("api-id");
                soft.assertThat(state.getOrganizationId()).isEqualTo(ORGANIZATION);
                soft.assertThat(state.getEnvironmentId()).isEqualTo(ENVIRONMENT);
                soft.assertThat(state.getHrid()).isEqualTo("api-hrid");
            });
        }

        @Test
        void should_return_state_from_cross_id_no_hrid() {
            try (
                var response = rootTarget()
                    .queryParam("dryRun", false)
                    .request()
                    .accept(MediaType.APPLICATION_JSON_TYPE)
                    .put(Entity.json(readJSON("api-with-no-hrid.json")))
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
                    .accept(MediaType.APPLICATION_JSON_TYPE)
                    .put(Entity.json(readJSON("api-with-edge-type.json")))
            ) {
                assertThat(response.getStatus()).isEqualTo(400);
            }
        }

        @Test
        void should_reject_authz_api_type() {
            try (
                var response = rootTarget()
                    .queryParam("dryRun", false)
                    .request()
                    .accept(MediaType.APPLICATION_JSON_TYPE)
                    .put(Entity.json(readJSON("api-with-authz-type.json")))
            ) {
                assertThat(response.getStatus()).isEqualTo(400);
            }
        }

        @Test
        void should_import_listener_tracing_and_failover_settings() {
            expectEntity("api-with-listener-tracing-and-failover-settings.json");

            var input = ArgumentCaptor.forClass(ImportApiCRDUseCase.Input.class);
            verify(importApiCRDUseCase).execute(input.capture());
            var spec = input.getValue().spec();
            var listener = (HttpListener) spec.getListeners().getFirst();
            var redaction = spec.getAnalytics().getTracing().getRedaction();
            var rule = redaction.getRules().getFirst();
            SoftAssertions.assertSoftly(soft -> {
                soft.assertThat(listener.getPathMappings()).containsExactly("/products/:productId");
                soft.assertThat(listener.getCors().isAllowPrivateNetwork()).isTrue();
                soft.assertThat(listener.getRequestValidation().isRejectNullByte()).isTrue();
                soft.assertThat(redaction.getDefaultReplacement()).isEqualTo("[MASKED]");
                soft.assertThat(rule.getAttributeNamePattern()).isEqualTo("http.request.header.authorization");
                soft.assertThat(rule.getValuePattern()).isEqualTo("^Bearer ");
                soft.assertThat(rule.getMaskingStrategy().getType()).isEqualTo(MaskingType.PARTIAL);
                soft.assertThat(rule.getMaskingStrategy().getReplacement()).isEqualTo("#");
                soft.assertThat(rule.getMaskingStrategy().getPrefixLength()).isEqualTo(7);
                soft.assertThat(rule.getMaskingStrategy().getSuffixLength()).isEqualTo(2);
                soft.assertThat(spec.getFailover().getFailureCondition()).isEqualTo("{#response.status >= 500}");
                soft.assertThat(spec.getFailover().isForceNextEndpointOnFailure()).isTrue();
            });
        }

        @Test
        void should_resolve_page_parent_and_general_conditions_with_uuid() {
            expectEntity("api-with-uuid-and-page-references.json", false, true);

            var input = ArgumentCaptor.forClass(ImportApiCRDUseCase.Input.class);
            verify(importApiCRDUseCase).execute(input.capture());
            var spec = input.getValue().spec();
            SoftAssertions.assertSoftly(soft -> {
                soft.assertThat(spec.getPages().get("terms").getParentId()).isEqualTo("9a2b2c1e-3f4d-4e5f-8a6b-7c8d9e0f1a2b");
                soft.assertThat(spec.getPlans().get("KEY_LESS").getGeneralConditions()).isEqualTo("4c5d6e7f-8a9b-4c0d-9e1f-2a3b4c5d6e7f");
            });
        }

        @Test
        void should_leave_an_unknown_parent_hrid_unresolved_with_uuid() {
            try (
                var response = rootTarget()
                    .queryParam("dryRun", false)
                    .queryParam("hridContainsUUID", true)
                    .request()
                    .accept(MediaType.APPLICATION_JSON_TYPE)
                    .put(
                        Entity.json(
                            readJSON("api-with-uuid-and-page-references.json").replace(
                                "\"parentHrid\": \"docs-folder\"",
                                "\"parentHrid\": \"no-such-page\""
                            )
                        )
                    )
            ) {
                assertThat(response.getStatus()).isEqualTo(200);
            }

            var input = ArgumentCaptor.forClass(ImportApiCRDUseCase.Input.class);
            verify(importApiCRDUseCase).execute(input.capture());
            assertThat(input.getValue().spec().getPages().get("terms").getParentId()).isNull();
        }

        @Test
        void should_return_400_and_no_fqcn_when_use_case_throws_validation_domain_exception() {
            when(importApiCRDUseCase.execute(any(ImportApiCRDUseCase.Input.class))).thenThrow(
                new io.gravitee.apim.core.exception.ValidationDomainException("bad payload")
            );
            try (
                var response = rootTarget()
                    .queryParam("dryRun", false)
                    .request()
                    .accept(MediaType.APPLICATION_JSON_TYPE)
                    .put(Entity.json(readJSON("api-with-hrid.json")))
            ) {
                var body = response.readEntity(io.gravitee.rest.api.management.v2.rest.model.Error.class);
                SoftAssertions.assertSoftly(soft -> {
                    soft.assertThat(response.getStatus()).isEqualTo(400);
                    soft.assertThat(body.getMessage()).doesNotContain("io.gravitee.apim.core");
                    soft.assertThat(body.getMessage()).contains("bad payload");
                });
            }
        }

        @Test
        void should_return_403_when_use_case_throws_not_allowed_domain_exception() {
            when(importApiCRDUseCase.execute(any(ImportApiCRDUseCase.Input.class))).thenThrow(
                new ClusterBindingNotAllowedException("Production")
            );
            try (
                var response = rootTarget()
                    .queryParam("dryRun", false)
                    .request()
                    .accept(MediaType.APPLICATION_JSON_TYPE)
                    .put(Entity.json(readJSON("api-with-hrid.json")))
            ) {
                var body = response.readEntity(io.gravitee.rest.api.management.v2.rest.model.Error.class);
                SoftAssertions.assertSoftly(soft -> {
                    soft.assertThat(response.getStatus()).isEqualTo(403);
                    soft.assertThat(body.getMessage()).contains("[Production]");
                });
            }
        }

        @Test
        void should_return_state_from_hrid_and_have_spg_hrid_replaced() {
            var state = expectEntity("api-with-hrid-spg-hrid.json");
            SoftAssertions.assertSoftly(soft -> {
                soft.assertThat(state.getCrossId()).isEqualTo("api-cross-id");
                soft.assertThat(state.getId()).isEqualTo("api-id");
                soft.assertThat(state.getOrganizationId()).isEqualTo(ORGANIZATION);
                soft.assertThat(state.getEnvironmentId()).isEqualTo(ENVIRONMENT);
                soft.assertThat(state.getHrid()).isEqualTo("api-hrid");
            });

            verify(importApiCRDUseCase, atMostOnce()).execute(
                argThat(
                    input ->
                        input
                            .spec()
                            .getPlans()
                            .values()
                            .stream()
                            .flatMap(p -> p.getFlows().stream())
                            .map(f -> (Flow) f)
                            .flatMap(f ->
                                Stream.concat(
                                    Stream.concat(f.getRequest().stream(), f.getResponse().stream()),
                                    Stream.concat(f.getSubscribe().stream(), f.getPublish().stream())
                                )
                            )
                            .map(Step::getConfiguration)
                            .allMatch(assertion()) &&
                        input
                            .spec()
                            .getFlows()
                            .stream()
                            .map(f -> (Flow) f)
                            .flatMap(f ->
                                Stream.concat(
                                    Stream.concat(f.getRequest().stream(), f.getResponse().stream()),
                                    Stream.concat(f.getSubscribe().stream(), f.getPublish().stream())
                                )
                            )
                            .map(Step::getConfiguration)
                            .allMatch(assertion())
                )
            );
        }

        @Test
        void should_return_the_stored_hrid_of_a_shared_policy_group_step_sent_with_a_blank_hrid() {
            var crossId = HRIDToUUID.sharedPolicyGroup().context(new ExecutionContext(ORGANIZATION, ENVIRONMENT)).hrid("ns-spg").crossId();
            sharedPolicyGroupCrudService.initWith(
                List.of(
                    SharedPolicyGroup.builder()
                        .id("spg-id")
                        .crossId(crossId)
                        .hrid("ns-spg")
                        .environmentId(ENVIRONMENT)
                        .organizationId(ORGANIZATION)
                        .build()
                )
            );
            // GKO 4.12 sends the group's crossId next to a blank hrid
            var spec = readJSON("api-with-hrid.json").replace(
                "\"flows\": [],",
                """
                "flows": [{
                    "enabled": true,
                    "request": [{
                        "name": "Shared policy group",
                        "enabled": true,
                        "policy": "shared-policy-group-policy",
                        "configuration": { "hrid": "", "sharedPolicyGroupId": "%s" }
                    }]
                }],
                """.formatted(crossId)
            );

            try (var response = rootTarget().request().accept(MediaType.APPLICATION_JSON_TYPE).put(Entity.json(spec))) {
                assertThat(response.getStatus()).isEqualTo(200);
                var state = response.readEntity(ApiV4State.class);
                assertThat(state.getFlows().getFirst().getRequest().getFirst().getConfiguration()).isEqualTo(Map.of("hrid", "ns-spg"));
            }
        }

        @Nonnull
        private static Predicate<String> assertion() {
            return s ->
                s.contains(SharedPolicyGroupIdHelper.SHARED_POLICY_GROUP_ID_FIELD) &&
                !s.contains(ApisResource.HRID_FIELD) &&
                !s.contains("test-spg-hrid");
        }
    }

    @Nested
    class AnswerOfAWrite {

        @BeforeEach
        void setUp() {
            givenTheImportStores(
                ApiCRDStatus.builder().id("api-id").crossId("api-cross-id").organizationId(ORGANIZATION).environmentId(ENVIRONMENT).build(),
                AnswerOfAWrite::storeAsApimDoes
            );
        }

        @Test
        void should_answer_the_api_as_apim_stored_it() throws Exception {
            var spec = readJSON("api-with-hrid.json")
                .replace("\"path\": \"/test-hrid\"", "\"path\": \"qa-x\"")
                .replace("\"entrypoints\": [", "\"cors\": { \"enabled\": true, \"allowHeaders\": [\"Content-Type\"] }, \"entrypoints\": [")
                .replace("\"validation\": \"AUTO\",", "\"validation\": \"AUTO\", \"comment_required\": false,");

            JsonNode putAnswer;
            try (
                var response = rootTarget()
                    .queryParam("dryRun", false)
                    .request()
                    .accept(MediaType.APPLICATION_JSON_TYPE)
                    .put(Entity.json(spec))
            ) {
                assertThat(response.getStatus()).isEqualTo(200);
                putAnswer = JSON.readTree(response.readEntity(String.class));
            }
            JsonNode getAnswer;
            try (var response = rootTarget().path("api-hrid").request().accept(MediaType.APPLICATION_JSON_TYPE).get()) {
                assertThat(response.getStatus()).isEqualTo(200);
                getAnswer = JSON.readTree(response.readEntity(String.class));
            }

            assertThat(putAnswer.at("/listeners/0/paths/0/path").asText()).isEqualTo("/qa-x/");
            assertThat(putAnswer).isEqualTo(getAnswer);
        }

        // What APIM's import rewrites in this spec: the listener path gets its slashes, CORS headers are lowercased
        private static ApiCRDSpec storeAsApimDoes(ApiCRDSpec spec) {
            var listener = (HttpListener) spec.getListeners().getFirst();
            listener.getPaths().forEach(path -> path.setPath("/" + path.getPath() + "/"));
            var cors = listener.getCors();
            cors.setAccessControlAllowHeaders(
                cors.getAccessControlAllowHeaders().stream().map(String::toLowerCase).collect(Collectors.toCollection(TreeSet::new))
            );
            return spec;
        }
    }

    @Nested
    class DryRun {

        boolean dryRun = true;

        @Test
        void should_return_state_from_hrid() {
            when(validateApiCRDDomainService.validateAndSanitize(any(ValidateApiCRDDomainService.Input.class))).thenAnswer(call ->
                Validator.Result.ofValue(call.getArgument(0))
            );

            var state = expectEntity("api-with-hrid.json", dryRun);
            SoftAssertions.assertSoftly(soft -> {
                soft
                    .assertThat(state.getCrossId())
                    .isEqualTo(HRIDToUUID.api().context(new ExecutionContext(ORGANIZATION, ENVIRONMENT)).hrid("api-hrid").crossId());
                soft
                    .assertThat(state.getId())
                    .isEqualTo(HRIDToUUID.api().context(new ExecutionContext(ORGANIZATION, ENVIRONMENT)).hrid("api-hrid").id());
                soft.assertThat(state.getOrganizationId()).isEqualTo(ORGANIZATION);
                soft.assertThat(state.getEnvironmentId()).isEqualTo(ENVIRONMENT);
                soft.assertThat(state.getHrid()).isEqualTo("api-hrid");
            });
        }

        @Test
        void should_return_state_from_cross_id() {
            when(validateApiCRDDomainService.validateAndSanitize(any(ValidateApiCRDDomainService.Input.class))).thenAnswer(call ->
                Validator.Result.ofValue(call.getArgument(0))
            );

            var state = expectEntity("api-with-cross-id-and-hrid.json", dryRun);
            SoftAssertions.assertSoftly(soft -> {
                soft
                    .assertThat(state.getId())
                    .isEqualTo(HRIDToUUID.api().context(new ExecutionContext(ORGANIZATION, ENVIRONMENT)).hrid("api-hrid").id());
                soft.assertThat(state.getCrossId()).isEqualTo("api-cross-id");
                soft.assertThat(state.getHrid()).isEqualTo("api-hrid");
                soft.assertThat(state.getOrganizationId()).isEqualTo(ORGANIZATION);
                soft.assertThat(state.getEnvironmentId()).isEqualTo(ENVIRONMENT);
            });
        }

        @Test
        void should_return_state_with_guid() {
            when(validateApiCRDDomainService.validateAndSanitize(any(ValidateApiCRDDomainService.Input.class))).thenAnswer(call ->
                Validator.Result.ofValue(call.getArgument(0))
            );

            try (
                var response = rootTarget()
                    .queryParam("dryRun", dryRun)
                    .queryParam("hridContainsUUID", true)
                    .request()
                    .accept(MediaType.APPLICATION_JSON_TYPE)
                    .put(Entity.json(readJSON("api-with-uuid.json")));
            ) {
                assertThat(response.getStatus()).isEqualTo(200);
                var state = response.readEntity(ApiV4State.class);
                SoftAssertions.assertSoftly(soft -> {
                    soft.assertThat(state.getId()).isEqualTo("api-id");
                    soft.assertThat(state.getCrossId()).isEqualTo("api-cross-id");
                    soft.assertThat(state.getOrganizationId()).isEqualTo(ORGANIZATION);
                    soft.assertThat(state.getEnvironmentId()).isEqualTo(ENVIRONMENT);
                });
            }
        }

        @Test
        void should_return_400_when_the_id_names_an_api_of_another_environment() {
            when(validateApiCRDDomainService.validateAndSanitize(any(ValidateApiCRDDomainService.Input.class))).thenAnswer(call ->
                Validator.Result.ofValue(call.getArgument(0))
            );
            apiCrudService.initWith(List.of(Api.builder().id("api-id").environmentId("other-environment").crossId("api-cross-id").build()));

            try (
                var response = rootTarget()
                    .queryParam("dryRun", dryRun)
                    .queryParam("hridContainsUUID", true)
                    .request()
                    .accept(MediaType.APPLICATION_JSON_TYPE)
                    .put(Entity.json(readJSON("api-with-uuid.json")))
            ) {
                assertThat(response.getStatus()).isEqualTo(400);
            }
        }

        @Test
        void should_return_state_from_cross_id_no_hrid() {
            try (
                var response = rootTarget()
                    .queryParam("dryRun", dryRun)
                    .request()
                    .accept(MediaType.APPLICATION_JSON_TYPE)
                    .put(Entity.json(readJSON("api-with-no-hrid.json")))
            ) {
                assertThat(response.getStatus()).isEqualTo(400);
            }
        }

        @Test
        void should_reject_edge_api_type() {
            try (
                var response = rootTarget()
                    .queryParam("dryRun", dryRun)
                    .request()
                    .accept(MediaType.APPLICATION_JSON_TYPE)
                    .put(Entity.json(readJSON("api-with-edge-type.json")))
            ) {
                assertThat(response.getStatus()).isEqualTo(400);
            }
        }

        @Test
        void should_reject_authz_api_type() {
            try (
                var response = rootTarget()
                    .queryParam("dryRun", dryRun)
                    .request()
                    .accept(MediaType.APPLICATION_JSON_TYPE)
                    .put(Entity.json(readJSON("api-with-authz-type.json")))
            ) {
                assertThat(response.getStatus()).isEqualTo(400);
            }
        }
    }

    @Nested
    class IgnoreGroups {

        @BeforeEach
        void setUp() {
            givenTheImportStores(ApiCRDStatus.builder().id("api-id").organizationId(ORGANIZATION).environmentId(ENVIRONMENT).build());
            when(validateApiCRDDomainService.validateAndSanitize(any(ValidateApiCRDDomainService.Input.class))).thenAnswer(call ->
                Validator.Result.ofValue(call.getArgument(0))
            );
        }

        @Test
        void should_pass_ignore_groups_to_the_use_case() {
            put("api-with-hrid.json", false, true);

            var input = ArgumentCaptor.forClass(ImportApiCRDUseCase.Input.class);
            verify(importApiCRDUseCase).execute(input.capture());
            assertThat(input.getValue().spec().isIgnoreGroups()).isTrue();
        }

        @Test
        void should_not_ignore_groups_by_default() {
            put("api-with-hrid.json", false, null);

            var input = ArgumentCaptor.forClass(ImportApiCRDUseCase.Input.class);
            verify(importApiCRDUseCase).execute(input.capture());
            assertThat(input.getValue().spec().isIgnoreGroups()).isFalse();
        }

        @Test
        void should_pass_ignore_groups_to_the_dry_run_validation() {
            put("api-with-hrid.json", true, true);

            var input = ArgumentCaptor.forClass(ValidateApiCRDDomainService.Input.class);
            verify(validateApiCRDDomainService).validateAndSanitize(input.capture());
            assertThat(input.getValue().spec().isIgnoreGroups()).isTrue();
        }

        private void put(String spec, boolean dryRun, Boolean ignoreGroups) {
            var target = rootTarget().queryParam("dryRun", dryRun);
            if (ignoreGroups != null) {
                target = target.queryParam("ignoreGroups", ignoreGroups);
            }
            try (var response = target.request().accept(MediaType.APPLICATION_JSON_TYPE).put(Entity.json(readJSON(spec)))) {
                assertThat(response.getStatus()).isEqualTo(200);
            }
        }
    }

    @Override
    protected String contextPath() {
        return "/organizations/" + ORGANIZATION + "/environments/" + ENVIRONMENT + "/apis";
    }

    private void givenTheImportStores(ApiCRDStatus status) {
        givenTheImportStores(status, UnaryOperator.identity());
    }

    /**
     * The import answers this status and stores the spec it was given, rewritten by asApim; the export reads it back.
     */
    private void givenTheImportStores(ApiCRDStatus status, UnaryOperator<ApiCRDSpec> asApim) {
        when(importApiCRDUseCase.execute(any(ImportApiCRDUseCase.Input.class))).thenAnswer(call -> {
            ImportApiCRDUseCase.Input input = call.getArgument(0);
            storedSpec = asApim.apply(input.spec());
            storedSpec.setId(status.getId());
            storedSpec.setCrossId(status.getCrossId());
            if (status.getPlans() != null && storedSpec.getPlans() != null) {
                storedSpec.getPlans().forEach((key, plan) -> plan.setId(status.getPlans().getOrDefault(key, plan.getId())));
            }
            return new ImportApiCRDUseCase.Output(status);
        });
        when(exportApiCRDUseCase.execute(any(ExportApiCRDUseCase.Input.class))).thenAnswer(call ->
            new ExportApiCRDUseCase.Output(storedSpec)
        );
    }

    private ApiV4State expectEntity(String spec) {
        return expectEntity(spec, false, false);
    }

    private ApiV4State expectEntity(String spec, boolean dryRun) {
        return expectEntity(spec, dryRun, false);
    }

    private ApiV4State expectEntity(String spec, boolean dryRun, boolean hridContainsUUID) {
        try (
            var response = rootTarget()
                .queryParam("dryRun", dryRun)
                .queryParam("hridContainsUUID", hridContainsUUID)
                .request()
                .accept(MediaType.APPLICATION_JSON_TYPE)
                .put(Entity.json(readJSON(spec)))
        ) {
            assertThat(response.getStatus()).isEqualTo(200);
            return response.readEntity(ApiV4State.class);
        }
    }
}
