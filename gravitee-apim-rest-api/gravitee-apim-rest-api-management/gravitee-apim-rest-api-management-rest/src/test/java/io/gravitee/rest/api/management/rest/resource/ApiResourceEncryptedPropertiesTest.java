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
package io.gravitee.rest.api.management.rest.resource;

import static io.gravitee.apim.core.utils.EncryptedValueMask.ENCRYPTED_VALUE_MASK;
import static io.gravitee.common.http.HttpStatusCode.FORBIDDEN_403;
import static io.gravitee.common.http.HttpStatusCode.OK_200;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.gravitee.definition.model.Properties;
import io.gravitee.definition.model.Property;
import io.gravitee.rest.api.model.api.ApiEntity;
import io.gravitee.rest.api.model.api.DuplicateApiEntity;
import io.gravitee.rest.api.model.kubernetes.v1alpha1.ApiExportQuery;
import io.gravitee.rest.api.model.permissions.RolePermission;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import io.gravitee.rest.api.service.common.GraviteeContext;
import jakarta.ws.rs.client.Entity;
import jakarta.ws.rs.core.Response;
import java.util.Date;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class ApiResourceEncryptedPropertiesTest extends AbstractResourceTest {

    private static final String API = "my-api";

    @Override
    protected String contextPath() {
        return "apis/";
    }

    @BeforeEach
    void init() {
        var api = new ApiEntity();
        api.setId(API);
        api.setName(API);
        api.setVersion("1");
        api.setUpdatedAt(new Date());
        api.setProperties(new Properties(List.of(new Property("secret", "ciphertext", true))));
        doReturn(api).when(apiService).findById(GraviteeContext.getExecutionContext(), API);
        when(apiExportService.exportAsJson(any(), eq(API), anyString(), any(String[].class))).thenReturn("{\"with\":\"ciphertext\"}");
        when(apiExportService.exportAsMaskedJson(any(), eq(API), anyString(), any(String[].class))).thenReturn("{\"with\":\"mask\"}");
    }

    @AfterEach
    void cleanUp() {
        reset(apiService, apiExportService, apiDuplicatorService);
    }

    @Nested
    class Export {

        @Test
        void should_export_ciphertext_to_a_caller_who_can_update_the_api() {
            Response response = envTarget(API).path("export").request().get();

            assertThat(response.getStatus()).isEqualTo(OK_200);
            assertThat(response.readEntity(String.class)).contains("ciphertext");
        }

        @Test
        void should_export_the_mask_to_a_caller_who_can_only_read_the_api() {
            denyUpdate();

            Response response = envTarget(API).path("export").request().get();

            assertThat(response.getStatus()).isEqualTo(OK_200);
            assertThat(response.readEntity(String.class)).contains("mask");
        }
    }

    @Nested
    class Definition {

        @Test
        void should_return_ciphertext_to_a_caller_who_can_update_the_api() {
            Response response = envTarget(API).path("definition").request().get();

            assertThat(response.getStatus()).isEqualTo(OK_200);
            assertThat(response.readEntity(String.class)).contains("ciphertext");
        }

        @Test
        void should_return_the_mask_to_a_caller_who_can_only_read_the_api() {
            denyUpdate();

            Response response = envTarget(API).path("definition").request().get();

            assertThat(response.getStatus()).isEqualTo(OK_200);
            assertThat(response.readEntity(String.class)).contains("mask");
        }
    }

    @Nested
    class Get {

        @Test
        void should_return_ciphertext_to_a_caller_who_can_update_the_api() {
            Response response = envTarget(API).request().get();

            assertThat(response.getStatus()).isEqualTo(OK_200);
            assertThat(response.readEntity(String.class)).contains("ciphertext").doesNotContain(ENCRYPTED_VALUE_MASK);
        }

        @Test
        void should_return_the_mask_to_a_caller_who_can_only_read_the_api() {
            denyUpdate();

            Response response = envTarget(API).request().get();

            assertThat(response.getStatus()).isEqualTo(OK_200);
            assertThat(response.readEntity(String.class)).doesNotContain("ciphertext").contains(ENCRYPTED_VALUE_MASK);
        }
    }

    @Nested
    class Duplicate {

        @Test
        void should_refuse_a_caller_who_cannot_update_the_api_to_copy_its_encrypted_properties() {
            denyUpdate();

            Response response = envTarget(API).path("duplicate").request().post(Entity.json(aDuplicateApi()));

            assertThat(response.getStatus()).isEqualTo(FORBIDDEN_403);
            assertThat(response.readEntity(Map.class)).containsEntry("technicalCode", "permission.missing");
            verify(apiDuplicatorService, never()).duplicate(any(), any(), any());
        }

        @Test
        void should_duplicate_an_api_without_encrypted_properties_for_a_caller_who_cannot_update_it() {
            var api = new ApiEntity();
            api.setId(API);
            api.setName(API);
            api.setVersion("1");
            api.setUpdatedAt(new Date());
            api.setProperties(new Properties(List.of(new Property("plain", "visible"))));
            doReturn(api).when(apiService).findById(GraviteeContext.getExecutionContext(), API);
            denyUpdate();
            when(apiDuplicatorService.duplicate(any(), any(), any())).thenReturn(new ApiEntity());

            Response response = envTarget(API).path("duplicate").request().post(Entity.json(aDuplicateApi()));

            assertThat(response.getStatus()).isEqualTo(OK_200);
            verify(apiDuplicatorService).duplicate(any(), eq(api), any());
        }

        @Test
        void should_duplicate_encrypted_properties_for_a_caller_who_can_update_the_api() {
            when(apiDuplicatorService.duplicate(any(), any(), any())).thenReturn(new ApiEntity());

            Response response = envTarget(API).path("duplicate").request().post(Entity.json(aDuplicateApi()));

            assertThat(response.getStatus()).isEqualTo(OK_200);
        }

        private DuplicateApiEntity aDuplicateApi() {
            var duplicate = new DuplicateApiEntity();
            duplicate.setContextPath("/copy");
            duplicate.setVersion("1");
            return duplicate;
        }
    }

    @Nested
    class CustomResourceDefinition {

        @BeforeEach
        void stubByFlag() {
            // route by the flag so the test reads this request's own response, not a shared-mock invocation count
            when(
                apiExportService.exportAsCustomResourceDefinition(any(), eq(API), argThat(ApiExportQuery::isIncludeEncryptedValues))
            ).thenReturn("value: ciphertext");
            when(
                apiExportService.exportAsCustomResourceDefinition(any(), eq(API), argThat(query -> !query.isIncludeEncryptedValues()))
            ).thenReturn("value: mask");
        }

        @Test
        void should_export_ciphertext_to_a_caller_who_can_update_the_api() {
            Response response = envTarget(API).path("crd").request().get();

            assertThat(response.getStatus()).isEqualTo(OK_200);
            assertThat(response.readEntity(String.class)).contains("ciphertext");
        }

        @Test
        void should_export_the_mask_to_a_caller_who_can_only_read_the_api() {
            denyUpdate();

            Response response = envTarget(API).path("crd").request().get();

            assertThat(response.getStatus()).isEqualTo(OK_200);
            assertThat(response.readEntity(String.class)).contains("mask");
        }
    }

    private void denyUpdate() {
        when(
            permissionService.hasPermission(
                GraviteeContext.getExecutionContext(),
                RolePermission.API_DEFINITION,
                API,
                RolePermissionAction.UPDATE
            )
        ).thenReturn(false);
    }
}
