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
import static io.gravitee.rest.api.management.v2.rest.resource.api.ApiDefinitionFixtures.nativeApi;
import static io.gravitee.rest.api.management.v2.rest.resource.api.ApiDefinitionFixtures.v2Api;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.when;

import io.gravitee.common.data.domain.Page;
import io.gravitee.definition.model.Properties;
import io.gravitee.definition.model.v4.property.Property;
import io.gravitee.rest.api.management.v2.rest.model.Api;
import io.gravitee.rest.api.management.v2.rest.model.ApiSearchQuery;
import io.gravitee.rest.api.management.v2.rest.model.ApisResponse;
import io.gravitee.rest.api.management.v2.rest.model.GenericApi;
import io.gravitee.rest.api.model.permissions.RolePermission;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import io.gravitee.rest.api.model.v4.api.ApiEntity;
import io.gravitee.rest.api.model.v4.api.GenericApiEntity;
import io.gravitee.rest.api.model.v4.nativeapi.NativeApiEntity;
import io.gravitee.rest.api.service.common.GraviteeContext;
import jakarta.ws.rs.client.Entity;
import jakarta.ws.rs.core.Response;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * The API list and the API search return the stored value of an encrypted property only to a caller who can update
 * the API, API by API, as the single API read does.
 */
class ApisResource_EncryptedPropertiesTest extends AbstractApisResourceTest {

    private static final String HTTP_API = "http-api";
    private static final String NATIVE_API = "native-api";
    private static final String V2_API = "v2-api";
    private static final String PLAIN_VALUE = "visible";
    private static final String STORED_VALUE = "ciphertext";

    enum ListEndpoint {
        LIST,
        SEARCH,
    }

    @AfterEach
    void resetSharedMocks() {
        // The resource mocks are Spring singletons, shared with the test classes run after this one.
        reset(apiServiceV4, apiSearchServiceV4, apiStateServiceV4);
        GraviteeContext.cleanContext();
    }

    @ParameterizedTest
    @EnumSource(ListEndpoint.class)
    void should_return_the_mask_to_a_caller_who_cannot_update_the_api(ListEndpoint endpoint) {
        givenApis(
            withEncryptedProperty(httpApi(HTTP_API)),
            withEncryptedProperty(nativeApi(NATIVE_API)),
            withEncryptedProperty(v2Api(V2_API))
        );
        givenNoDefinitionUpdate(HTTP_API);
        givenNoDefinitionUpdate(NATIVE_API);
        givenNoDefinitionUpdate(V2_API);

        List<Api> apis = call(endpoint);

        assertThat(propertyValues(apis.get(0))).containsExactly(PLAIN_VALUE, ENCRYPTED_VALUE_MASK);
        assertThat(propertyValues(apis.get(1))).containsExactly(PLAIN_VALUE, ENCRYPTED_VALUE_MASK);
        assertThat(propertyValues(apis.get(2))).containsExactly(PLAIN_VALUE, ENCRYPTED_VALUE_MASK);
    }

    @ParameterizedTest
    @EnumSource(ListEndpoint.class)
    void should_return_the_stored_value_to_a_caller_who_can_update_the_api(ListEndpoint endpoint) {
        givenApis(
            withEncryptedProperty(httpApi(HTTP_API)),
            withEncryptedProperty(nativeApi(NATIVE_API)),
            withEncryptedProperty(v2Api(V2_API))
        );

        List<Api> apis = call(endpoint);

        assertThat(propertyValues(apis.get(0))).containsExactly(PLAIN_VALUE, STORED_VALUE);
        assertThat(propertyValues(apis.get(1))).containsExactly(PLAIN_VALUE, STORED_VALUE);
        assertThat(propertyValues(apis.get(2))).containsExactly(PLAIN_VALUE, STORED_VALUE);
    }

    @ParameterizedTest
    @EnumSource(ListEndpoint.class)
    void should_decide_api_by_api(ListEndpoint endpoint) {
        givenApis(withEncryptedProperty(httpApi(HTTP_API)), withEncryptedProperty(v2Api(V2_API)));
        givenNoDefinitionUpdate(HTTP_API);

        List<Api> apis = call(endpoint);

        assertThat(propertyValues(apis.get(0))).containsExactly(PLAIN_VALUE, ENCRYPTED_VALUE_MASK);
        assertThat(propertyValues(apis.get(1))).containsExactly(PLAIN_VALUE, STORED_VALUE);
    }

    private static List<String> propertyValues(Api api) {
        return ((GenericApi) api.getActualInstance()).getProperties()
            .stream()
            .map(io.gravitee.rest.api.management.v2.rest.model.Property::getValue)
            .toList();
    }

    private static GenericApiEntity withEncryptedProperty(ApiEntity api) {
        api.setProperties(v4Properties());
        return api;
    }

    private static GenericApiEntity withEncryptedProperty(NativeApiEntity api) {
        api.setProperties(v4Properties());
        return api;
    }

    private static GenericApiEntity withEncryptedProperty(io.gravitee.rest.api.model.api.ApiEntity api) {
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

    private static List<Property> v4Properties() {
        return List.of(new Property("plain", PLAIN_VALUE), new Property("secret", STORED_VALUE, true, false));
    }

    private List<Api> call(ListEndpoint endpoint) {
        Response response = switch (endpoint) {
            case LIST -> rootTarget().request().get();
            case SEARCH -> rootTarget("_search").request().post(Entity.json(new ApiSearchQuery()));
        };
        assertThat(response.getStatus()).isEqualTo(OK_200);
        return response.readEntity(ApisResponse.class).getData();
    }

    private void givenApis(GenericApiEntity... apis) {
        var content = new ArrayList<GenericApiEntity>(List.of(apis));
        var page = new Page<>(content, 1, content.size(), content.size());
        when(apiServiceV4.findAll(any(), anyString(), anyBoolean(), any(), any(), any())).thenReturn(page);
        when(
            apiSearchServiceV4.search(any(), anyString(), anyBoolean(), any(), any(), anyBoolean(), anyBoolean(), any(), any())
        ).thenReturn(page);
    }

    private void givenNoDefinitionUpdate(String apiId) {
        when(
            permissionService.hasPermission(any(), eq(RolePermission.API_DEFINITION), eq(apiId), eq(RolePermissionAction.UPDATE))
        ).thenReturn(false);
    }
}
