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
package io.gravitee.rest.api.management.v2.rest.resource.api;

import static io.gravitee.apim.core.member.model.SystemRole.PRIMARY_OWNER;
import static io.gravitee.apim.core.utils.EncryptedValueMask.ENCRYPTED_VALUE_MASK;
import static io.gravitee.common.http.HttpStatusCode.FORBIDDEN_403;
import static io.gravitee.common.http.HttpStatusCode.OK_200;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLMapper;
import fixtures.core.model.ApiCRDFixtures;
import inmemory.ApiCRDExportDomainServiceInMemory;
import io.gravitee.apim.core.api.model.crd.ApiCRDSpec;
import io.gravitee.apim.core.api.model.crd.PlanCRD;
import io.gravitee.apim.core.api.model.property.EncryptableProperty;
import io.gravitee.apim.core.membership.model.Role;
import io.gravitee.apim.core.user.model.BaseUserEntity;
import io.gravitee.apim.core.validation.Validator;
import io.gravitee.apim.infra.adapter.ApiCRDAdapter;
import io.gravitee.definition.model.v4.ApiType;
import io.gravitee.definition.model.v4.endpointgroup.Endpoint;
import io.gravitee.definition.model.v4.endpointgroup.EndpointGroup;
import io.gravitee.definition.model.v4.flow.execution.FlowExecution;
import io.gravitee.definition.model.v4.flow.execution.FlowMode;
import io.gravitee.definition.model.v4.listener.http.HttpListener;
import io.gravitee.definition.model.v4.listener.http.Path;
import io.gravitee.definition.model.v4.plan.PlanSecurity;
import io.gravitee.repository.management.model.Parameter;
import io.gravitee.repository.management.model.ParameterReferenceType;
import io.gravitee.repository.management.model.Plan;
import io.gravitee.rest.api.model.Visibility;
import io.gravitee.rest.api.model.api.ApiLifecycleState;
import io.gravitee.rest.api.model.parameters.Key;
import io.gravitee.rest.api.model.permissions.RolePermission;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import io.gravitee.rest.api.model.v4.api.ApiEntity;
import io.gravitee.rest.api.model.v4.api.ExportApiEntity;
import io.gravitee.rest.api.service.common.GraviteeContext;
import io.gravitee.rest.api.service.v4.mapper.PlanMapper;
import jakarta.ws.rs.client.ClientBuilder;
import jakarta.ws.rs.client.Entity;
import jakarta.ws.rs.core.Response;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * @author Antoine CORDIER (antoine.cordier at graviteesource.com)
 * @author GraviteeSource Team
 */
public class ApiResource_ExportCRDTest extends ApiResourceTest {

    private static final YAMLMapper YAML = new YAMLMapper();

    @Autowired
    private ApiCRDExportDomainServiceInMemory apiCRDExportDomainService;

    @Override
    protected String contextPath() {
        return "/environments/" + ENVIRONMENT + "/apis/" + API + "/_export/crd";
    }

    @AfterEach
    public void tearDown() {
        apiCRDExportDomainService.reset();
        super.tearDown();
    }

    @Test
    public void should_not_export_when_no_definition_permission() {
        when(
            permissionService.hasPermission(
                GraviteeContext.getExecutionContext(),
                RolePermission.API_DEFINITION,
                API,
                RolePermissionAction.READ
            )
        ).thenReturn(false);
        Response response = rootTarget().request().get();
        assertThat(response.getStatus()).isEqualTo(FORBIDDEN_403);
    }

    @Test
    public void should_export() throws JsonProcessingException {
        Response response = rootTarget().request().get();

        assertThat(response.getStatus()).isEqualTo(OK_200);

        var yamlNode = YAML.readTree(response.readEntity(String.class));

        SoftAssertions.assertSoftly(soft -> {
            soft.assertThat(yamlNode.get("metadata")).isNotNull();
            soft.assertThat(yamlNode.get("metadata").get("name").asText()).isEqualTo("api-name");
            soft.assertThat(yamlNode.get("spec")).isNotNull();
            soft.assertThat(yamlNode.get("spec").get("id").asText()).isEqualTo(ApiCRDFixtures.API_ID);
            soft.assertThat(yamlNode.get("spec").get("crossId").asText()).isEqualTo(ApiCRDFixtures.API_CROSS_ID);
            soft.assertThat(yamlNode.get("spec").get("name").asText()).isEqualTo(ApiCRDFixtures.API_NAME);
            soft.assertThat(yamlNode.get("spec").get("plans")).isNotEmpty();
            soft.assertThat(yamlNode.get("spec").get("plans").get(ApiCRDFixtures.PLAN_NAME)).isNotNull();
            soft.assertThat(yamlNode.get("spec").get("listeners")).isNotEmpty();
            soft.assertThat(yamlNode.get("spec").get("endpointGroups")).isNotEmpty();
        });
    }

    @Test
    public void should_export_encrypted_property_values_to_a_caller_who_can_update_the_api() throws JsonProcessingException {
        apiCRDExportDomainService.initWith(List.of(aSpecWithAnEncryptedProperty()));

        Response response = rootTarget().request().get();

        assertThat(response.getStatus()).isEqualTo(OK_200);
        var yamlNode = YAML.readTree(response.readEntity(String.class));
        assertThat(yamlNode.at("/spec/properties/0/value").asText()).isEqualTo("ciphertext");
    }

    @Test
    public void should_mask_encrypted_property_values_for_a_caller_who_can_only_read_the_api() throws JsonProcessingException {
        when(
            permissionService.hasPermission(
                GraviteeContext.getExecutionContext(),
                RolePermission.API_DEFINITION,
                API,
                RolePermissionAction.UPDATE
            )
        ).thenReturn(false);
        apiCRDExportDomainService.initWith(List.of(aSpecWithAnEncryptedProperty()));

        Response response = rootTarget().request().get();

        assertThat(response.getStatus()).isEqualTo(OK_200);
        var yamlNode = YAML.readTree(response.readEntity(String.class));
        assertThat(yamlNode.at("/spec/properties/0/value").asText()).isEqualTo(ENCRYPTED_VALUE_MASK);
        assertThat(yamlNode.at("/spec/properties/0/encrypted").asBoolean()).isTrue();
    }

    @Test
    public void should_export_plan_security_configuration_to_a_plan_reader_with_gateway_definition_access() throws JsonProcessingException {
        apiCRDExportDomainService.initWith(List.of(aSpecWithAJwtPlan()));

        Response response = rootTarget().request().get();

        assertThat(response.getStatus()).isEqualTo(OK_200);
        assertThat(response.readEntity(String.class)).contains("signing-key");
    }

    @Test
    public void should_keep_only_the_plan_security_type_for_a_caller_without_gateway_definition_access() throws JsonProcessingException {
        when(
            permissionService.hasPermission(
                GraviteeContext.getExecutionContext(),
                RolePermission.API_GATEWAY_DEFINITION,
                API,
                RolePermissionAction.READ
            )
        ).thenReturn(false);
        apiCRDExportDomainService.initWith(List.of(aSpecWithAJwtPlan()));

        Response response = rootTarget().request().get();

        assertThat(response.getStatus()).isEqualTo(OK_200);
        var export = response.readEntity(String.class);
        assertThat(export).doesNotContain("signing-key");
        assertThat(YAML.readTree(export).at("/spec/plans/" + ApiCRDFixtures.PLAN_NAME + "/security/type").asText()).isEqualTo("JWT");
    }

    private static ApiCRDSpec aSpecWithAJwtPlan() {
        return ApiCRDFixtures.newBaseSpec()
            .id(API)
            .plans(
                Map.of(
                    ApiCRDFixtures.PLAN_NAME,
                    PlanCRD.builder()
                        .name(ApiCRDFixtures.PLAN_NAME)
                        .id(ApiCRDFixtures.PLAN_ID)
                        .security(new PlanSecurity("jwt", "{\"resolverParameter\":\"signing-key\"}"))
                        .build()
                )
            )
            .build();
    }

    private static ApiCRDSpec aSpecWithAnEncryptedProperty() {
        return ApiCRDFixtures.newBaseSpec()
            .id(API)
            .properties(List.of(EncryptableProperty.builder().key("secret").value("ciphertext").encrypted(true).build()))
            .build();
    }

    @Test
    public void should_export_created_api_as_unpublished() throws JsonProcessingException {
        apiCRDExportDomainService.initWith(List.of(ApiCRDFixtures.newBaseSpec().id(API).lifecycleState("CREATED").build()));

        Response response = rootTarget().request().get();

        assertThat(response.getStatus()).isEqualTo(OK_200);
        var yamlNode = YAML.readTree(response.readEntity(String.class));
        assertThat(yamlNode.get("spec").get("lifecycleState").asText()).isEqualTo("UNPUBLISHED");
    }

    @ParameterizedTest
    @EnumSource(FlowMode.class)
    public void should_export_flow_execution_mode_as_the_enum_name(FlowMode mode) throws JsonProcessingException {
        var flowExecution = new FlowExecution();
        flowExecution.setMode(mode);
        apiCRDExportDomainService.initWith(List.of(ApiCRDFixtures.newBaseSpec().id(API).flowExecution(flowExecution).build()));

        Response response = rootTarget().request().get();

        assertThat(response.getStatus()).isEqualTo(OK_200);
        var yamlNode = YAML.readTree(response.readEntity(String.class));
        assertThat(yamlNode.get("spec").get("flowExecution").get("mode").asText()).isEqualTo(mode.name());
    }

    @Test
    public void should_export_plans_that_the_crd_import_accepts() throws JsonProcessingException {
        givenTheCrdImportCanRun();
        var export = exportOfAnApiWithAStoredPlan();
        apiCRDExportDomainService.initWith(List.of(ApiCRDAdapter.INSTANCE.toCRDSpec(export, export.getApiEntity(), null)));
        var exportedSpec = YAML.readTree(rootTarget().request().get(String.class)).get("spec");

        var importUri = rootTarget().getUri().toString().replace(API + "/_export/crd", "_import/crd");
        var importTarget = ClientBuilder.newClient().target(importUri);
        try (
            var response = importTarget
                .queryParam("dryRun", true)
                .request()
                .put(Entity.json(new ObjectMapper().writeValueAsString(exportedSpec)))
        ) {
            var body = response.readEntity(String.class);
            assertThat(body).doesNotContainPattern("plans\\[[^]]+\\]\\.type");
            assertThat(response.getStatus()).as(body).isEqualTo(OK_200);
        }
    }

    private void givenTheCrdImportCanRun() {
        when(verifyApiPathDomainService.validateAndSanitize(any())).thenAnswer(call -> Validator.Result.ofValue(call.getArgument(0)));
        parametersQueryService.define(
            new Parameter(Key.PLAN_SECURITY_APIKEY_ENABLED.key(), ENVIRONMENT, ParameterReferenceType.ENVIRONMENT, "true")
        );
        // The dry run resolves the primary owner of an API to create, as the import does
        parametersQueryService.define(
            new Parameter(Key.API_PRIMARY_OWNER_MODE.key(), ENVIRONMENT, ParameterReferenceType.ENVIRONMENT, "USER")
        );
        givenExistingUsers(
            List.of(BaseUserEntity.builder().id(USER_NAME).firstname("John").lastname("Doe").email("john.doe@gravitee.io").build())
        );
        roleQueryService.initWith(
            List.of(
                Role.builder()
                    .id("primary_owner_id")
                    .name(PRIMARY_OWNER.name())
                    .scope(Role.Scope.API)
                    .referenceType(Role.ReferenceType.ORGANIZATION)
                    .referenceId(ORGANIZATION)
                    .build()
            )
        );
    }

    private static ExportApiEntity exportOfAnApiWithAStoredPlan() {
        return ExportApiEntity.builder()
            .apiEntity(
                ApiEntity.builder()
                    .id(API)
                    .crossId("api-cross-id")
                    .name("api-name")
                    .apiVersion("1.0")
                    .type(ApiType.PROXY)
                    // A stored API always has both, and the CRD import needs them to create the API
                    .lifecycleState(ApiLifecycleState.CREATED)
                    .visibility(Visibility.PUBLIC)
                    .listeners(List.of(HttpListener.builder().paths(List.of(new Path("/api-path"))).build()))
                    .endpointGroups(
                        List.of(
                            EndpointGroup.builder()
                                .name("default-group")
                                .type("http-proxy")
                                .endpoints(
                                    List.of(
                                        Endpoint.builder()
                                            .name("default")
                                            .type("http-proxy")
                                            .configuration("{\"target\":\"https://api.gravitee.io/echo\"}")
                                            .build()
                                    )
                                )
                                .build()
                        )
                    )
                    .build()
            )
            .plans(
                Set.of(
                    new PlanMapper().toEntity(
                        Plan.builder()
                            .id("plan-id")
                            .name("rt-plan")
                            .type(Plan.PlanType.API)
                            .security(Plan.PlanSecurityType.API_KEY)
                            .validation(Plan.PlanValidationType.AUTO)
                            .status(Plan.Status.PUBLISHED)
                            .mode(Plan.PlanMode.STANDARD)
                            .referenceId(API)
                            .referenceType(Plan.PlanReferenceType.API)
                            .build(),
                        List.of()
                    )
                )
            )
            .build();
    }
}
