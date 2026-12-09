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

import static io.gravitee.apim.core.utils.EncryptedValueMask.ENCRYPTED_VALUE_MASK;
import static io.gravitee.common.http.HttpStatusCode.FORBIDDEN_403;
import static io.gravitee.common.http.HttpStatusCode.OK_200;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.dataformat.yaml.YAMLMapper;
import fixtures.core.model.ApiCRDFixtures;
import inmemory.ApiCRDExportDomainServiceInMemory;
import io.gravitee.apim.core.api.model.crd.ApiCRDSpec;
import io.gravitee.apim.core.api.model.property.EncryptableProperty;
import io.gravitee.rest.api.model.permissions.RolePermission;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import io.gravitee.rest.api.service.common.GraviteeContext;
import jakarta.ws.rs.core.Response;
import java.util.List;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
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
    public void should_not_export_when_caller_cannot_read_the_plan_gateway_details() {
        when(
            permissionService.hasPermission(
                GraviteeContext.getExecutionContext(),
                RolePermission.API_GATEWAY_DEFINITION,
                API,
                RolePermissionAction.READ
            )
        ).thenReturn(false);

        Response response = rootTarget().request().get();

        assertThat(response.getStatus()).isEqualTo(FORBIDDEN_403);
    }

    @Test
    public void should_not_export_when_caller_cannot_read_the_plans() {
        when(
            permissionService.hasPermission(GraviteeContext.getExecutionContext(), RolePermission.API_PLAN, API, RolePermissionAction.READ)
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
}
