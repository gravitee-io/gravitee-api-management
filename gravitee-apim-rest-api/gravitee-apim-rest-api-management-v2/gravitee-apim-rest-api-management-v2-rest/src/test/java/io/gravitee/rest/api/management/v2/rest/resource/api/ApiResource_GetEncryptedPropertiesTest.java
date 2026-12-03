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
import static io.gravitee.common.http.HttpStatusCode.OK_200;
import static io.gravitee.rest.api.management.v2.rest.resource.api.ApiDefinitionFixtures.httpApi;
import static io.gravitee.rest.api.management.v2.rest.resource.api.ApiDefinitionFixtures.v2Api;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import io.gravitee.definition.model.Properties;
import io.gravitee.definition.model.v4.property.Property;
import io.gravitee.rest.api.management.v2.rest.model.GenericApi;
import io.gravitee.rest.api.model.permissions.RolePermission;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import io.gravitee.rest.api.model.v4.api.GenericApiEntity;
import jakarta.ws.rs.core.Response;
import java.util.Date;
import java.util.List;
import org.junit.jupiter.api.Test;

class ApiResource_GetEncryptedPropertiesTest extends ApiResourceTest {

    private static final String PLAIN_VALUE = "visible";
    private static final String STORED_VALUE = "ciphertext";

    @Override
    protected String contextPath() {
        return "/environments/" + ENVIRONMENT + "/apis";
    }

    @Test
    void should_return_the_mask_of_a_v4_api_to_a_caller_who_cannot_update_it() {
        givenApi(v4ApiWithEncryptedProperty());
        givenNoDefinitionUpdate();

        assertThat(propertyValues()).containsExactly(PLAIN_VALUE, ENCRYPTED_VALUE_MASK);
    }

    @Test
    void should_return_the_mask_of_a_v2_api_to_a_caller_who_cannot_update_it() {
        givenApi(v2ApiWithEncryptedProperty());
        givenNoDefinitionUpdate();

        assertThat(propertyValues()).containsExactly(PLAIN_VALUE, ENCRYPTED_VALUE_MASK);
    }

    @Test
    void should_return_the_stored_value_to_a_caller_who_can_update_the_api() {
        givenApi(v4ApiWithEncryptedProperty());

        assertThat(propertyValues()).containsExactly(PLAIN_VALUE, STORED_VALUE);
    }

    private List<String> propertyValues() {
        Response response = rootTarget(API).request().get();
        assertThat(response.getStatus()).isEqualTo(OK_200);
        return response.readEntity(io.gravitee.rest.api.management.v2.rest.model.Api.class).getActualInstance() instanceof GenericApi api
            ? api.getProperties().stream().map(io.gravitee.rest.api.management.v2.rest.model.Property::getValue).toList()
            : List.of();
    }

    private static GenericApiEntity v4ApiWithEncryptedProperty() {
        var api = httpApi(API);
        api.setUpdatedAt(new Date());
        api.setProperties(List.of(new Property("plain", PLAIN_VALUE), new Property("secret", STORED_VALUE, true, false)));
        return api;
    }

    private static GenericApiEntity v2ApiWithEncryptedProperty() {
        var api = v2Api(API);
        api.setUpdatedAt(new Date());
        var properties = new Properties();
        properties.setProperties(
            List.of(
                io.gravitee.definition.model.Property.builder().key("plain").value(PLAIN_VALUE).build(),
                io.gravitee.definition.model.Property.builder().key("secret").value(STORED_VALUE).encrypted(true).build()
            )
        );
        api.setProperties(properties);
        return api;
    }

    private void givenApi(GenericApiEntity api) {
        when(apiSearchServiceV4.findGenericById(any(), eq(API), anyBoolean(), anyBoolean(), anyBoolean())).thenReturn(api);
    }

    private void givenNoDefinitionUpdate() {
        when(
            permissionService.hasPermission(any(), eq(RolePermission.API_DEFINITION), eq(API), eq(RolePermissionAction.UPDATE))
        ).thenReturn(false);
    }
}
