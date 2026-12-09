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
import static org.assertj.core.api.InstanceOfAssertFactories.MAP;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import inmemory.SharedPolicyGroupCrudServiceInMemory;
import io.gravitee.apim.core.api.model.crd.ApiCRDSpec;
import io.gravitee.apim.core.api.model.crd.PageCRD;
import io.gravitee.apim.core.api.model.crd.PlanCRD;
import io.gravitee.apim.core.api.use_case.ExportApiCRDUseCase;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.exception.TechnicalDomainException;
import io.gravitee.apim.core.shared_policy_group.model.SharedPolicyGroup;
import io.gravitee.apim.core.shared_policy_group.model.SharedPolicyGroupPolicyPlugin;
import io.gravitee.apim.rest.api.automation.helpers.HRIDHelper;
import io.gravitee.apim.rest.api.automation.model.ApiV4State;
import io.gravitee.apim.rest.api.automation.model.PlanSecurityType;
import io.gravitee.apim.rest.api.automation.model.PlanV4;
import io.gravitee.apim.rest.api.automation.model.StepV4;
import io.gravitee.apim.rest.api.automation.resource.base.AbstractResourceTest;
import io.gravitee.definition.model.Cors;
import io.gravitee.definition.model.RequestValidation;
import io.gravitee.definition.model.v4.analytics.Analytics;
import io.gravitee.definition.model.v4.analytics.tracing.MaskingType;
import io.gravitee.definition.model.v4.analytics.tracing.Tracing;
import io.gravitee.definition.model.v4.analytics.tracing.TracingMaskingStrategy;
import io.gravitee.definition.model.v4.analytics.tracing.TracingRedactionConfig;
import io.gravitee.definition.model.v4.analytics.tracing.TracingRedactionRule;
import io.gravitee.definition.model.v4.failover.Failover;
import io.gravitee.definition.model.v4.flow.Flow;
import io.gravitee.definition.model.v4.flow.step.Step;
import io.gravitee.definition.model.v4.listener.entrypoint.Entrypoint;
import io.gravitee.definition.model.v4.listener.http.HttpListener;
import io.gravitee.definition.model.v4.listener.http.Path;
import io.gravitee.definition.model.v4.plan.PlanSecurity;
import io.gravitee.rest.api.model.permissions.RolePermission;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import io.gravitee.rest.api.service.common.ExecutionContext;
import io.gravitee.rest.api.service.common.GraviteeContext;
import io.gravitee.rest.api.service.common.HRIDToUUID;
import io.gravitee.rest.api.service.exceptions.ApiNotFoundException;
import io.gravitee.rest.api.service.v4.ApiService;
import jakarta.inject.Inject;
import jakarta.validation.Valid;
import jakarta.ws.rs.NotFoundException;
import jakarta.ws.rs.client.Invocation;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Stream;
import org.assertj.core.api.SoftAssertions;
import org.assertj.core.groups.Tuple;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

class ApiResourceTest extends AbstractResourceTest {

    @Inject
    private ExportApiCRDUseCase exportApiCRDUseCase;

    @Inject
    private ApiService apiService;

    @Inject
    private SharedPolicyGroupCrudServiceInMemory sharedPolicyGroupCrudService;

    static final String API_ID = "api-id";
    static final String API_CROSS_ID = "api-cross-id";
    static final String HRID = "api-hrid";
    static final AuditInfo auditInfo = AuditInfo.builder().organizationId(ORGANIZATION).environmentId(ENVIRONMENT).build();

    @AfterEach
    void tearDown() {
        reset(exportApiCRDUseCase);
        sharedPolicyGroupCrudService.reset();
    }

    @Nested
    class GET {

        @Test
        void should_get_api_from_known_hrid() {
            try (var ctx = mockStatic(GraviteeContext.class)) {
                ctx.when(GraviteeContext::getExecutionContext).thenReturn(new ExecutionContext(ORGANIZATION, ENVIRONMENT));
                when(exportApiCRDUseCase.execute(any(ExportApiCRDUseCase.Input.class))).thenReturn(
                    new ExportApiCRDUseCase.Output(ApiCRDSpec.builder().id(API_ID).crossId(API_CROSS_ID).hrid(HRID).build())
                );
                var state = expectEntity(HRID, false);
                SoftAssertions.assertSoftly(soft -> {
                    assertThat(state.getId()).isEqualTo(API_ID);
                    assertThat(state.getHrid()).isEqualTo(HRID);
                    assertThat(state.getCrossId()).isEqualTo(API_CROSS_ID);
                    assertThat(state.getOrganizationId()).isEqualTo(ORGANIZATION);
                    assertThat(state.getEnvironmentId()).isEqualTo(ENVIRONMENT);
                });
            }
        }

        @Test
        void should_get_listener_tracing_and_failover_settings() {
            var maskingStrategy = new TracingMaskingStrategy();
            maskingStrategy.setType(MaskingType.PARTIAL);
            maskingStrategy.setReplacement("#");
            maskingStrategy.setPrefixLength(7);
            maskingStrategy.setSuffixLength(2);
            var rule = new TracingRedactionRule();
            rule.setAttributeNamePattern("http.request.header.authorization");
            rule.setValuePattern("^Bearer ");
            rule.setMaskingStrategy(maskingStrategy);
            var redaction = new TracingRedactionConfig();
            redaction.setDefaultReplacement("[MASKED]");
            redaction.setRules(List.of(rule));
            var tracing = new Tracing();
            tracing.setEnabled(true);
            tracing.setRedaction(redaction);
            var spec = ApiCRDSpec.builder()
                .id(API_ID)
                .crossId(API_CROSS_ID)
                .hrid(HRID)
                .listeners(
                    List.of(
                        HttpListener.builder()
                            .paths(List.of(Path.builder().path("/test-hrid").build()))
                            .pathMappings(Set.of("/products/:productId"))
                            .cors(Cors.builder().enabled(true).allowPrivateNetwork(true).build())
                            .requestValidation(RequestValidation.builder().rejectNullByte(true).build())
                            .entrypoints(List.of(Entrypoint.builder().type("http-proxy").build()))
                            .build()
                    )
                )
                .analytics(Analytics.builder().enabled(true).tracing(tracing).build())
                .failover(
                    Failover.builder().enabled(true).failureCondition("{#response.status >= 500}").forceNextEndpointOnFailure(true).build()
                )
                .build();

            try (var ctx = mockStatic(GraviteeContext.class)) {
                ctx.when(GraviteeContext::getExecutionContext).thenReturn(new ExecutionContext(ORGANIZATION, ENVIRONMENT));
                when(exportApiCRDUseCase.execute(any(ExportApiCRDUseCase.Input.class))).thenReturn(new ExportApiCRDUseCase.Output(spec));

                var state = expectEntity(HRID, false);

                var listener = state.getListeners().getFirst().getHttpListener();
                var stateRedaction = state.getAnalytics().getTracing().getRedaction();
                var stateRule = stateRedaction.getRules().getFirst();
                SoftAssertions.assertSoftly(soft -> {
                    soft.assertThat(listener.getPathMappings()).containsExactly("/products/:productId");
                    soft.assertThat(listener.getCors().getAllowPrivateNetwork()).isTrue();
                    soft.assertThat(listener.getRequestValidation().getRejectNullByte()).isTrue();
                    soft.assertThat(stateRedaction.getDefaultReplacement()).isEqualTo("[MASKED]");
                    soft.assertThat(stateRule.getAttributeNamePattern()).isEqualTo("http.request.header.authorization");
                    soft.assertThat(stateRule.getValuePattern()).isEqualTo("^Bearer ");
                    soft.assertThat(stateRule.getMaskingStrategy().getType().getValue()).isEqualTo("PARTIAL");
                    soft.assertThat(stateRule.getMaskingStrategy().getReplacement()).isEqualTo("#");
                    soft.assertThat(stateRule.getMaskingStrategy().getPrefixLength()).isEqualTo(7);
                    soft.assertThat(stateRule.getMaskingStrategy().getSuffixLength()).isEqualTo(2);
                    soft.assertThat(state.getFailover().getFailureCondition()).isEqualTo("{#response.status >= 500}");
                    soft.assertThat(state.getFailover().getForceNextEndpointOnFailure()).isTrue();
                });
            }
        }

        @Test
        void should_read_encrypted_property_values_when_caller_can_update_the_api() {
            try (var ctx = mockStatic(GraviteeContext.class)) {
                ctx.when(GraviteeContext::getExecutionContext).thenReturn(new ExecutionContext(ORGANIZATION, ENVIRONMENT));
                // clean the shared mock so the verify counts only this test's call
                reset(exportApiCRDUseCase);
                when(exportApiCRDUseCase.execute(any(ExportApiCRDUseCase.Input.class))).thenReturn(
                    new ExportApiCRDUseCase.Output(ApiCRDSpec.builder().id(API_ID).crossId(API_CROSS_ID).hrid(HRID).build())
                );

                expectEntity(HRID, false);

                verify(exportApiCRDUseCase).execute(argThat(ExportApiCRDUseCase.Input::includeEncryptedValues));
            }
        }

        @Test
        void should_mask_encrypted_property_values_when_caller_can_only_read_the_api() {
            try (var ctx = mockStatic(GraviteeContext.class)) {
                ctx.when(GraviteeContext::getExecutionContext).thenReturn(new ExecutionContext(ORGANIZATION, ENVIRONMENT));
                when(
                    permissionService.hasPermission(any(), eq(RolePermission.API_DEFINITION), any(), eq(RolePermissionAction.UPDATE))
                ).thenReturn(false);
                reset(exportApiCRDUseCase);
                when(exportApiCRDUseCase.execute(any(ExportApiCRDUseCase.Input.class))).thenReturn(
                    new ExportApiCRDUseCase.Output(ApiCRDSpec.builder().id(API_ID).crossId(API_CROSS_ID).hrid(HRID).build())
                );

                expectEntity(HRID, false);

                verify(exportApiCRDUseCase).execute(argThat(input -> !input.includeEncryptedValues()));
            }
        }

        @Test
        void should_get_api_from_known_guid() {
            try (var ctx = mockStatic(GraviteeContext.class)) {
                ctx.when(GraviteeContext::getExecutionContext).thenReturn(new ExecutionContext(ORGANIZATION, ENVIRONMENT));
                when(exportApiCRDUseCase.execute(any(ExportApiCRDUseCase.Input.class))).thenReturn(
                    new ExportApiCRDUseCase.Output(ApiCRDSpec.builder().id(API_ID).crossId(API_CROSS_ID).hrid(API_ID).build())
                );
                var state = expectEntity(API_ID, true);
                SoftAssertions.assertSoftly(soft -> {
                    assertThat(state.getId()).isEqualTo(API_ID);
                    assertThat(state.getHrid()).isEqualTo(API_ID);
                    assertThat(state.getCrossId()).isEqualTo(API_CROSS_ID);
                    assertThat(state.getOrganizationId()).isEqualTo(ORGANIZATION);
                    assertThat(state.getEnvironmentId()).isEqualTo(ENVIRONMENT);
                });
            }
        }

        @Test
        void should_get_api_from_known_id_and_populate_hrid() {
            try (var ctx = mockStatic(GraviteeContext.class)) {
                ctx.when(GraviteeContext::getExecutionContext).thenReturn(new ExecutionContext(ORGANIZATION, ENVIRONMENT));
                Map<String, @Valid PageCRD> pages = new LinkedHashMap<>();
                pages.put("Home", PageCRD.builder().id("pages-abc").name("Home").build());
                pages.put("General Conditions", PageCRD.builder().id("pages-xyz").parentId("pages-abc").name("General Conditions").build());
                var flow = List.of(
                    Flow.builder()
                        .request(
                            List.of(
                                Step.builder()
                                    .name("No Op")
                                    .policy(SharedPolicyGroupPolicyPlugin.SHARED_POLICY_GROUP_POLICY_ID)
                                    .configuration(
                                        """
                                        {
                                            "sharedPolicyGroupId": "666"
                                        }
                                        """
                                    )
                                    .build()
                            )
                        )
                        .build()
                );
                var planFlow = List.copyOf(flow);
                when(exportApiCRDUseCase.execute(any(ExportApiCRDUseCase.Input.class))).thenReturn(
                    new ExportApiCRDUseCase.Output(
                        ApiCRDSpec.builder()
                            .id(API_ID)
                            .crossId(API_CROSS_ID)
                            .name("Test HRID")
                            .plans(
                                Map.of(
                                    "Keyless plan",
                                    PlanCRD.builder().name("Keyless plan").generalConditions("pages-xyz").flows(planFlow).build()
                                )
                            )
                            .pages(pages)
                            .flows(flow)
                            .build()
                    )
                );
                var state = expectEntityFromUUIDWithPopulatedHRIDs(API_ID);
                SoftAssertions.assertSoftly(soft -> {
                    assertThat(state.getId()).isEqualTo(API_ID);
                    assertThat(state.getHrid()).isEqualTo("test-hrid");
                    assertThat(state.getCrossId()).isEqualTo(API_CROSS_ID);
                    assertThat(state.getPlans()).isNotEmpty();
                    assertThat(state.getPlans())
                        .first()
                        .extracting("hrid", "generalConditionsHrid")
                        .containsExactly("keyless-plan", "general-conditions");
                    assertThat(state.getPages())
                        .extracting("hrid", "parentHrid")
                        .containsExactly(Tuple.tuple("home", null), Tuple.tuple("general-conditions", "home"));
                    assertThat(state.getFlows()).isNotEmpty();
                    assertThat(state.getFlows().getFirst().getRequest()).isNotEmpty();
                    assertThat(state.getFlows().getFirst().getRequest().getFirst())
                        .extracting(StepV4::getConfiguration)
                        .asInstanceOf(MAP)
                        .containsEntry("hrid", "no-op")
                        .doesNotContainKey("sharedPolicyGroupId");
                    assertThat(state.getPlans().getFirst().getFlows()).isNotEmpty();
                    assertThat(state.getPlans().getFirst().getFlows().getFirst().getRequest()).isNotEmpty();
                    assertThat(state.getPlans().getFirst().getFlows().getFirst().getRequest().getFirst())
                        .extracting(StepV4::getConfiguration)
                        .asInstanceOf(MAP)
                        .containsEntry("hrid", "no-op")
                        .doesNotContainKey("sharedPolicyGroupId");
                    assertThat(state.getOrganizationId()).isEqualTo(ORGANIZATION);
                    assertThat(state.getEnvironmentId()).isEqualTo(ENVIRONMENT);
                });
            }
        }

        @Test
        void should_get_api_from_known_id_and_populate_hrid_with_null_pages_and_plans() {
            try (var ctx = mockStatic(GraviteeContext.class)) {
                ctx.when(GraviteeContext::getExecutionContext).thenReturn(new ExecutionContext(ORGANIZATION, ENVIRONMENT));
                when(exportApiCRDUseCase.execute(any(ExportApiCRDUseCase.Input.class))).thenReturn(
                    new ExportApiCRDUseCase.Output(
                        ApiCRDSpec.builder().id(API_ID).crossId(API_CROSS_ID).name("Test HRID").pages(null).plans(null).build()
                    )
                );
                var state = expectEntityFromUUIDWithPopulatedHRIDs(API_ID);
                SoftAssertions.assertSoftly(soft -> {
                    assertThat(state.getId()).isEqualTo(API_ID);
                    assertThat(state.getHrid()).isEqualTo("test-hrid");
                    assertThat(state.getPages()).isEmpty();
                    assertThat(state.getPlans()).isEmpty();
                });
            }
        }

        @Test
        void should_preserve_existing_non_uuid_hrid() {
            try (var ctx = mockStatic(GraviteeContext.class)) {
                ctx.when(GraviteeContext::getExecutionContext).thenReturn(new ExecutionContext(ORGANIZATION, ENVIRONMENT));
                when(exportApiCRDUseCase.execute(any(ExportApiCRDUseCase.Input.class))).thenReturn(
                    new ExportApiCRDUseCase.Output(
                        ApiCRDSpec.builder()
                            .id(API_ID)
                            .crossId(API_CROSS_ID)
                            .name("Test HRID")
                            .hrid("my-custom-hrid")
                            .pages(null)
                            .plans(null)
                            .build()
                    )
                );
                var state = expectEntityFromUUIDWithPopulatedHRIDs(API_ID);
                assertThat(state.getHrid()).isEqualTo("my-custom-hrid");
            }
        }

        @Test
        void should_read_the_hrid_of_a_shared_policy_group_step_from_its_stored_cross_id() {
            try (var ctx = mockStatic(GraviteeContext.class)) {
                ctx.when(GraviteeContext::getExecutionContext).thenReturn(new ExecutionContext(ORGANIZATION, ENVIRONMENT));
                var crossId = givenSharedPolicyGroupImportedWithHrid("ns-spg");
                // GKO 4.12 wrote the step with a blank hrid next to the group's crossId
                givenExportedSharedPolicyGroupStep(
                    """
                    { "hrid": "", "sharedPolicyGroupId": "%s" }
                    """.formatted(crossId)
                );

                var state = expectEntity(HRID, false);

                assertThat(state.getFlows().getFirst().getRequest().getFirst())
                    .extracting(StepV4::getConfiguration)
                    .asInstanceOf(MAP)
                    .containsExactly(Map.entry("hrid", "ns-spg"));
            }
        }

        @Test
        void should_keep_the_blank_hrid_of_a_shared_policy_group_step_when_a_put_of_the_stored_hrid_would_name_another_group() {
            try (var ctx = mockStatic(GraviteeContext.class)) {
                ctx.when(GraviteeContext::getExecutionContext).thenReturn(new ExecutionContext(ORGANIZATION, ENVIRONMENT));
                // SharedPolicyGroupHRIDUpgrader gave the groups it found their random crossId as hrid
                var crossId = UUID.randomUUID().toString();
                givenSharedPolicyGroup(crossId, crossId);
                givenExportedSharedPolicyGroupStep(
                    """
                    { "hrid": "", "sharedPolicyGroupId": "%s" }
                    """.formatted(crossId)
                );

                var state = expectEntity(HRID, false);

                assertThat(state.getFlows().getFirst().getRequest().getFirst())
                    .extracting(StepV4::getConfiguration)
                    .asInstanceOf(MAP)
                    .containsExactly(Map.entry("hrid", ""));
            }
        }

        @Test
        void should_prefer_the_stored_hrid_of_a_shared_policy_group_step_to_the_one_built_from_its_name() {
            try (var ctx = mockStatic(GraviteeContext.class)) {
                ctx.when(GraviteeContext::getExecutionContext).thenReturn(new ExecutionContext(ORGANIZATION, ENVIRONMENT));
                var crossId = givenSharedPolicyGroupImportedWithHrid("ns-spg");
                // The console writes no hrid
                givenExportedSharedPolicyGroupStep(
                    """
                    { "sharedPolicyGroupId": "%s" }
                    """.formatted(crossId)
                );

                var state = expectEntityFromUUIDWithPopulatedHRIDs(API_ID);

                assertThat(state.getFlows().getFirst().getRequest().getFirst())
                    .extracting(StepV4::getConfiguration)
                    .asInstanceOf(MAP)
                    .containsExactly(Map.entry("hrid", "ns-spg"));
            }
        }

        private String givenSharedPolicyGroupImportedWithHrid(String hrid) {
            var crossId = HRIDToUUID.sharedPolicyGroup().context(auditInfo).hrid(hrid).crossId();
            givenSharedPolicyGroup(crossId, hrid);
            return crossId;
        }

        private void givenSharedPolicyGroup(String crossId, String hrid) {
            sharedPolicyGroupCrudService.initWith(
                List.of(
                    SharedPolicyGroup.builder()
                        .id("spg-id")
                        .crossId(crossId)
                        .hrid(hrid)
                        .environmentId(ENVIRONMENT)
                        .organizationId(ORGANIZATION)
                        .build()
                )
            );
        }

        private void givenExportedSharedPolicyGroupStep(String configuration) {
            var flow = List.of(
                Flow.builder()
                    .request(
                        List.of(
                            Step.builder()
                                .name("Shared policy group")
                                .policy(SharedPolicyGroupPolicyPlugin.SHARED_POLICY_GROUP_POLICY_ID)
                                .configuration(configuration)
                                .build()
                        )
                    )
                    .build()
            );
            when(exportApiCRDUseCase.execute(any(ExportApiCRDUseCase.Input.class))).thenReturn(
                new ExportApiCRDUseCase.Output(
                    ApiCRDSpec.builder().id(API_ID).crossId(API_CROSS_ID).hrid(HRID).name("Test HRID").flows(flow).build()
                )
            );
        }

        @ParameterizedTest
        @MethodSource("securityTypes")
        void should_get_api_with_security_plan_type(String securityType, PlanSecurityType expectedType) {
            try (var ctx = mockStatic(GraviteeContext.class)) {
                ctx.when(GraviteeContext::getExecutionContext).thenReturn(new ExecutionContext(ORGANIZATION, ENVIRONMENT));

                when(exportApiCRDUseCase.execute(any(ExportApiCRDUseCase.Input.class))).thenReturn(
                    new ExportApiCRDUseCase.Output(
                        ApiCRDSpec.builder()
                            .id(API_ID)
                            .crossId(API_CROSS_ID)
                            .hrid(HRID)
                            .plans(Map.of("plan", PlanCRD.builder().security(PlanSecurity.builder().type(securityType).build()).build()))
                            .build()
                    )
                );

                var state = expectEntity(HRID, false);

                SoftAssertions.assertSoftly(soft -> {
                    assertThat(state.getId()).isEqualTo(API_ID);
                    assertThat(state.getHrid()).isEqualTo(HRID);
                    assertThat(state.getCrossId()).isEqualTo(API_CROSS_ID);
                    assertThat(state.getOrganizationId()).isEqualTo(ORGANIZATION);
                    assertThat(state.getEnvironmentId()).isEqualTo(ENVIRONMENT);
                    assertThat(state.getPlans()).hasSize(1);
                    assertThat(state.getPlans().stream().findFirst())
                        .get()
                        .extracting(PlanV4::getSecurity)
                        .extracting(io.gravitee.apim.rest.api.automation.model.PlanSecurity::getType)
                        .isEqualTo(expectedType);
                });
            }
        }

        @Test
        void should_refuse_a_caller_who_cannot_read_the_plan_gateway_details() {
            when(
                permissionService.hasPermission(any(), eq(RolePermission.API_GATEWAY_DEFINITION), any(), eq(RolePermissionAction.READ))
            ).thenReturn(false);

            try (var response = rootTarget().path(HRID).request().get()) {
                assertThat(response.getStatus()).isEqualTo(403);
            }
            verify(exportApiCRDUseCase, never()).execute(any());
        }

        @Test
        void should_refuse_a_caller_who_cannot_read_the_plans() {
            when(permissionService.hasPermission(any(), eq(RolePermission.API_PLAN), any(), eq(RolePermissionAction.READ))).thenReturn(
                false
            );

            try (var response = rootTarget().path(HRID).request().get()) {
                assertThat(response.getStatus()).isEqualTo(403);
            }
            verify(exportApiCRDUseCase, never()).execute(any());
        }

        @Test
        void should_return_a_404_status_code_with_unknown_hrid() {
            when(exportApiCRDUseCase.execute(any(ExportApiCRDUseCase.Input.class))).thenThrow(
                new NotFoundException("No API found with hrid: unknown")
            );

            expectNotFound("unknown");
        }

        @ParameterizedTest
        @MethodSource("setHridHeaderValues")
        void should_never_export_an_api_the_caller_has_no_permission_on(List<String> setHridHeaderValues) throws Exception {
            var uuid = UUID.randomUUID().toString();
            var hridDerivedId = HRIDToUUID.api().context(auditInfo).hrid(uuid).id();
            grantApiDefinitionOnlyOn(hridDerivedId);
            when(exportApiCRDUseCase.execute(any(ExportApiCRDUseCase.Input.class))).thenReturn(
                new ExportApiCRDUseCase.Output(ApiCRDSpec.builder().id(hridDerivedId).crossId(API_CROSS_ID).hrid(uuid).name("api").build())
            );

            // java.net.http sends each value on its own header line; the JAX-RS client would join them into one
            var request = HttpRequest.newBuilder(rootTarget().path(uuid).getUri()).GET();
            setHridHeaderValues.forEach(value -> request.header(HRIDHelper.HEADER_X_GRAVITEE_SET_HRID, value));
            try (var client = HttpClient.newHttpClient()) {
                var status = client.send(request.build(), HttpResponse.BodyHandlers.discarding()).statusCode();
                assertThat(status).isIn(200, 403);
            }

            verify(exportApiCRDUseCase, never()).execute(argThat(input -> uuid.equals(input.apiId())));
        }

        @Test
        void should_never_export_an_api_the_caller_has_no_permission_on_with_hrid_contains_uuid() {
            var uuid = UUID.randomUUID().toString();
            grantApiDefinitionOnlyOn(HRIDToUUID.api().context(auditInfo).hrid(uuid).id());

            try (var response = rootTarget().queryParam("hridContainsUUID", true).path(uuid).request().get()) {
                assertThat(response.getStatus()).isEqualTo(403);
            }

            verify(exportApiCRDUseCase, never()).execute(argThat(input -> uuid.equals(input.apiId())));
        }

        private static Stream<Arguments> setHridHeaderValues() {
            return Stream.of(
                Arguments.of(List.of()),
                Arguments.of(List.of("true")),
                Arguments.of(List.of("true", "true")),
                Arguments.of(List.of("true", "false")),
                Arguments.of(List.of("false", "true"))
            );
        }

        private void expectNotFound(String hrid) {
            try (var response = rootTarget().path(hrid).request().get()) {
                assertThat(response.getStatus()).isEqualTo(404);
            }
        }

        private ApiV4State expectEntity(String hrid, boolean legacy) {
            try (
                var response = rootTarget().queryParam("legacy", legacy).path(hrid).request().accept(MediaType.APPLICATION_JSON_TYPE).get()
            ) {
                return response.readEntity(ApiV4State.class);
            }
        }

        private ApiV4State expectEntityFromUUIDWithPopulatedHRIDs(String hrid) {
            try (
                var response = rootTarget()
                    .path(hrid)
                    .request()
                    .header(HRIDHelper.HEADER_X_GRAVITEE_SET_HRID, true)
                    .accept(MediaType.APPLICATION_JSON_TYPE)
                    .get()
            ) {
                return response.readEntity(ApiV4State.class);
            }
        }

        private static Stream<Arguments> securityTypes() {
            return Stream.of(
                Arguments.of("API_KEY", PlanSecurityType.API_KEY),
                Arguments.of("KEY_LESS", PlanSecurityType.KEY_LESS),
                Arguments.of("OAUTH2", PlanSecurityType.OAUTH2),
                Arguments.of("JWT", PlanSecurityType.JWT),
                Arguments.of("MTLS", PlanSecurityType.MTLS)
            );
        }
    }

    @Nested
    class DELETE {

        @AfterEach
        void tearDown() {
            reset(apiService, apiSearchServiceV4);
        }

        @Test
        void should_delete_api_and_return_no_content() {
            expectNoContent(HRID);

            verify(apiService).delete(any(), eq(HRIDToUUID.api().context(auditInfo).hrid(HRID).id()), eq(true));
        }

        @Test
        void should_delete_api_and_return_no_content_with_valid_guid() {
            expectNoContent(API_ID, true);

            verify(apiService).delete(any(), eq(API_ID), eq(true));
        }

        @Test
        void should_return_a_404_status_code_with_unknown_hrid() {
            doThrow(new ApiNotFoundException("unknown")).when(apiService).delete(any(), any(), eq(true));

            expectNotFound("unknown");
        }

        @Test
        void should_return_a_404_status_code_and_not_delete_an_api_outside_the_environment() {
            when(
                apiSearchServiceV4.findRepositoryApiById(
                    argThat(executionContext -> ENVIRONMENT.equals(executionContext.getEnvironmentId())),
                    eq(API_ID)
                )
            ).thenThrow(new ApiNotFoundException(API_ID));

            try (var response = rootTarget().queryParam("hridContainsUUID", true).path(API_ID).request().delete()) {
                assertThat(response.getStatus()).isEqualTo(404);
            }
            verify(apiService, never()).delete(any(), any(), anyBoolean());
        }

        @Test
        void should_return_a_500_status_code_when_documentation_cleanup_fails() {
            var apiId = HRIDToUUID.api().context(auditInfo).hrid(HRID).id();
            doThrow(new TechnicalDomainException("Failed to clean up API documentation"))
                .when(apiService)
                .delete(any(), eq(apiId), eq(true));

            try (var response = rootTarget().path(HRID).request().delete()) {
                assertThat(response.getStatus()).isEqualTo(500);
            }

            verify(apiService).delete(any(), eq(apiId), eq(true));
        }

        @Test
        void should_return_a_403_status_code_without_delete_permission() {
            when(
                permissionService.hasPermission(any(), eq(RolePermission.API_DEFINITION), any(), any(RolePermissionAction[].class))
            ).thenReturn(false);

            try (var response = rootTarget().path(HRID).request().delete()) {
                assertThat(response.getStatus()).isEqualTo(403);
            }

            verifyNoInteractions(apiService);
        }

        @Test
        void should_never_delete_an_api_the_caller_has_no_permission_on() {
            var uuid = UUID.randomUUID().toString();
            grantApiDefinitionOnlyOn(HRIDToUUID.api().context(auditInfo).hrid(uuid).id());

            try (var response = rootTarget().queryParam("hridContainsUUID", true).path(uuid).request().delete()) {
                assertThat(response.getStatus()).isEqualTo(403);
            }

            verify(apiService, never()).delete(any(), eq(uuid), anyBoolean());
        }

        private void expectNoContent(String hrid) {
            expectNoContent(hrid, false);
        }

        private void expectNoContent(String hrid, boolean hridContainsUUID) {
            try (var response = rootTarget().queryParam("hridContainsUUID", hridContainsUUID).path(hrid).request().delete()) {
                assertThat(response.getStatus()).isEqualTo(204);
            }
        }

        private void expectNotFound(String hrid) {
            try (var response = rootTarget().path(hrid).request().delete()) {
                assertThat(response.getStatus()).isEqualTo(404);
            }
        }
    }

    @Nested
    class OutsideTheEnvironment {

        private final String apiId = UUID.randomUUID().toString();

        @AfterEach
        void tearDown() {
            reset(apiService, apiSearchServiceV4);
        }

        @Test
        void should_answer_get_on_an_api_outside_the_environment_as_the_resource_does_on_no_api_when_permission_is_denied() {
            givenTheResourceFindsNoApiOnGet();
            var answerOfTheResource = answer(Invocation.Builder::get);

            denyApiDefinition();
            givenApiOutsideTheEnvironment();

            expectSameNotFound(answer(Invocation.Builder::get), answerOfTheResource);
            verify(exportApiCRDUseCase).execute(any(ExportApiCRDUseCase.Input.class));
        }

        @Test
        void should_answer_get_on_an_api_outside_the_environment_as_the_resource_does_on_no_api_when_permission_is_granted() {
            givenTheResourceFindsNoApiOnGet();
            var answerOfTheResource = answer(Invocation.Builder::get);

            givenApiOutsideTheEnvironment();

            expectSameNotFound(answer(Invocation.Builder::get), answerOfTheResource);
            verify(exportApiCRDUseCase).execute(any(ExportApiCRDUseCase.Input.class));
        }

        @Test
        void should_answer_delete_on_an_api_outside_the_environment_as_the_resource_does_on_no_api_when_permission_is_denied() {
            givenTheResourceFindsNoApiOnDelete();
            var answerOfTheResource = answer(Invocation.Builder::delete);

            denyApiDefinition();
            givenApiOutsideTheEnvironment();

            expectSameNotFound(answer(Invocation.Builder::delete), answerOfTheResource);
            verify(apiService).delete(any(), eq(apiId), anyBoolean());
        }

        @Test
        void should_answer_delete_on_an_api_outside_the_environment_as_the_resource_does_on_no_api_when_permission_is_granted() {
            givenTheResourceFindsNoApiOnDelete();
            var answerOfTheResource = answer(Invocation.Builder::delete);

            givenApiOutsideTheEnvironment();

            expectSameNotFound(answer(Invocation.Builder::delete), answerOfTheResource);
            verify(apiService).delete(any(), eq(apiId), anyBoolean());
        }

        private void givenTheResourceFindsNoApiOnGet() {
            when(exportApiCRDUseCase.execute(any(ExportApiCRDUseCase.Input.class))).thenThrow(new ApiNotFoundException(apiId));
        }

        private void givenTheResourceFindsNoApiOnDelete() {
            doThrow(new ApiNotFoundException(apiId)).when(apiService).delete(any(), eq(apiId), anyBoolean());
        }

        private void denyApiDefinition() {
            doReturn(false)
                .when(permissionService)
                .hasPermission(any(), eq(RolePermission.API_DEFINITION), eq(apiId), any(RolePermissionAction[].class));
        }

        private void givenApiOutsideTheEnvironment() {
            when(apiSearchServiceV4.findRepositoryApiById(any(), eq(apiId))).thenThrow(new ApiNotFoundException(apiId));
        }

        private Answer answer(Function<Invocation.Builder, Response> call) {
            try (var response = call.apply(rootTarget().queryParam("hridContainsUUID", true).path(apiId).request())) {
                return new Answer(response.getStatus(), response.readEntity(String.class));
            }
        }
    }

    private static void expectSameNotFound(Answer answer, Answer answerOfTheResource) {
        assertThat(answerOfTheResource.status()).isEqualTo(404);
        assertThat(answer).isEqualTo(answerOfTheResource);
    }

    private record Answer(int status, String body) {}

    private void grantApiDefinitionOnlyOn(String apiId) {
        when(
            permissionService.hasPermission(any(), eq(RolePermission.API_DEFINITION), any(), any(RolePermissionAction[].class))
        ).thenReturn(false);
        when(
            permissionService.hasPermission(any(), eq(RolePermission.API_DEFINITION), eq(apiId), any(RolePermissionAction[].class))
        ).thenReturn(true);
    }

    @Override
    protected String contextPath() {
        return "/organizations/" + ORGANIZATION + "/environments/" + ENVIRONMENT + "/apis";
    }
}
