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
package io.gravitee.rest.api.management.v2.rest.resource.api_product;

import static io.gravitee.apim.core.utils.EncryptedValueMask.ENCRYPTED_VALUE_MASK;
import static io.gravitee.common.http.HttpStatusCode.NOT_FOUND_404;
import static io.gravitee.common.http.HttpStatusCode.OK_200;
import static io.gravitee.rest.api.management.v2.rest.resource.api.ApiDefinitionFixtures.httpApi;
import static io.gravitee.rest.api.management.v2.rest.resource.api.ApiDefinitionFixtures.nativeApi;
import static io.gravitee.rest.api.management.v2.rest.resource.api.ApiDefinitionFixtures.v2Api;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.gravitee.apim.core.api_product.exception.ApiProductNotFoundException;
import io.gravitee.apim.core.api_product.use_case.GetApiProductApisUseCase;
import io.gravitee.apim.core.api_product.use_case.VerifyApiProductExistsUseCase;
import io.gravitee.common.data.domain.Page;
import io.gravitee.definition.model.DefinitionVersion;
import io.gravitee.definition.model.v4.property.Property;
import io.gravitee.rest.api.management.v2.rest.model.Api;
import io.gravitee.rest.api.management.v2.rest.model.ApisResponse;
import io.gravitee.rest.api.management.v2.rest.resource.AbstractResourceTest;
import io.gravitee.rest.api.model.EnvironmentEntity;
import io.gravitee.rest.api.model.permissions.RolePermission;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import io.gravitee.rest.api.model.v4.api.ApiEntity;
import io.gravitee.rest.api.model.v4.api.GenericApiEntity;
import io.gravitee.rest.api.service.common.GraviteeContext;
import jakarta.inject.Inject;
import jakarta.ws.rs.core.Response;
import java.util.Collection;
import java.util.List;
import java.util.function.Function;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

class ApiProductApisResourceTest extends AbstractResourceTest {

    private static final String ENV_ID = "my-env";
    private static final String API_PRODUCT_ID = "c45b8e66-4d2a-47ad-9b8e-664d2a97ad88";

    @Inject
    private VerifyApiProductExistsUseCase verifyApiProductExistsUseCase;

    @Inject
    private GetApiProductApisUseCase getApiProductApisUseCase;

    @Override
    protected String contextPath() {
        return "/environments/" + ENV_ID + "/api-products/" + API_PRODUCT_ID + "/apis";
    }

    @BeforeEach
    void init() {
        super.setUp();
        GraviteeContext.cleanContext();

        EnvironmentEntity environmentEntity = new EnvironmentEntity();
        environmentEntity.setId(ENV_ID);
        environmentEntity.setOrganizationId(ORGANIZATION);
        when(environmentService.findById(ENV_ID)).thenReturn(environmentEntity);
        when(environmentService.findByOrgAndIdOrHrid(ORGANIZATION, ENV_ID)).thenReturn(environmentEntity);

        GraviteeContext.setCurrentEnvironment(ENV_ID);
        GraviteeContext.setCurrentOrganization(ORGANIZATION);
    }

    @AfterEach
    public void tearDown() {
        super.tearDown();
        GraviteeContext.cleanContext();
        reset(verifyApiProductExistsUseCase, getApiProductApisUseCase);
    }

    private void givenApiProductExists() {
        doNothing().when(verifyApiProductExistsUseCase).execute(any());
    }

    private void givenApiProductMissing() {
        doThrow(new ApiProductNotFoundException(API_PRODUCT_ID)).when(verifyApiProductExistsUseCase).execute(any());
    }

    @Nested
    class GetApiProductApisTest {

        @Test
        void should_return_404_when_api_product_not_found() {
            when(getApiProductApisUseCase.execute(any())).thenThrow(new ApiProductNotFoundException(API_PRODUCT_ID));

            Response response = rootTarget().request().get();

            assertThat(response.getStatus()).isEqualTo(NOT_FOUND_404);
        }

        @Test
        void should_return_empty_list_when_product_has_no_apis() {
            givenApiProductExists();
            when(getApiProductApisUseCase.execute(any())).thenReturn(new GetApiProductApisUseCase.Output(new Page<>(List.of(), 1, 10, 0)));

            Response response = rootTarget().queryParam("page", 1).queryParam("perPage", 10).request().get();

            assertThat(response.getStatus()).isEqualTo(OK_200);
            ApisResponse result = response.readEntity(ApisResponse.class);
            assertAll(
                () -> assertThat(result.getData()).isEmpty(),
                () -> assertThat(result.getPagination()).isNotNull(),
                () -> assertThat(result.getPagination().getTotalCount()).isEqualTo(0),
                () -> assertThat(result.getLinks()).isNotNull()
            );
        }

        @Test
        void should_return_apis_page_when_product_has_apis() {
            givenApiProductExists();

            var genericApi = new ApiEntity();
            genericApi.setId("api-1");
            genericApi.setName("My API");
            genericApi.setDefinitionVersion(DefinitionVersion.V4);

            when(getApiProductApisUseCase.execute(any())).thenReturn(
                new GetApiProductApisUseCase.Output(new Page<>(List.of(genericApi), 1, 10, 2))
            );

            Response response = rootTarget().queryParam("page", 1).queryParam("perPage", 10).request().get();

            assertThat(response.getStatus()).isEqualTo(OK_200);
            ApisResponse result = response.readEntity(ApisResponse.class);
            assertAll(
                () -> assertThat(result.getData()).hasSize(1),
                () -> assertThat(result.getData().get(0).getApiV4().getId()).isEqualTo("api-1"),
                () -> assertThat(result.getData().get(0).getApiV4().getName()).isEqualTo("My API"),
                () -> assertThat(result.getPagination()).isNotNull(),
                () -> assertThat(result.getPagination().getTotalCount()).isEqualTo(2),
                () -> assertThat(result.getLinks()).isNotNull()
            );
        }

        @Test
        void should_pass_pagination_and_query_to_use_case() {
            givenApiProductExists();
            when(getApiProductApisUseCase.execute(any())).thenReturn(new GetApiProductApisUseCase.Output(new Page<>(List.of(), 2, 20, 0)));

            rootTarget().queryParam("page", 2).queryParam("perPage", 20).queryParam("query", "search-term").request().get();

            verify(getApiProductApisUseCase).execute(
                argThat(
                    input ->
                        API_PRODUCT_ID.equals(input.apiProductId()) &&
                        "search-term".equals(input.query()) &&
                        input.pageable().getPageNumber() == 2 &&
                        input.pageable().getPageSize() == 20
                )
            );
        }

        static Stream<Arguments> apisOfEachDefinitionType() {
            return Stream.of(
                Arguments.of(
                    httpApi("api-1"),
                    (Function<Api, Collection<?>>) api -> api.getApiV4().getEndpointGroups(),
                    (Function<Api, Collection<?>>) api -> api.getApiV4().getFlows()
                ),
                Arguments.of(
                    nativeApi("api-1"),
                    (Function<Api, Collection<?>>) api -> api.getApiV4().getEndpointGroups(),
                    (Function<Api, Collection<?>>) api -> api.getApiV4().getFlows()
                ),
                Arguments.of(
                    v2Api("api-1"),
                    (Function<Api, Collection<?>>) api -> api.getApiV2().getProxy().getGroups(),
                    (Function<Api, Collection<?>>) api -> api.getApiV2().getFlows()
                )
            );
        }

        @ParameterizedTest
        @MethodSource("apisOfEachDefinitionType")
        void should_return_api_without_endpoints_and_flows_when_caller_cannot_read_its_definition(
            GenericApiEntity api,
            Function<Api, Collection<?>> endpoints,
            Function<Api, Collection<?>> flows
        ) {
            givenApiProductExists();
            when(getApiProductApisUseCase.execute(any())).thenReturn(
                new GetApiProductApisUseCase.Output(new Page<>(List.of(api), 1, 10, 1))
            );
            when(
                permissionService.hasPermission(any(), eq(RolePermission.API_DEFINITION), eq("api-1"), eq(RolePermissionAction.READ))
            ).thenReturn(false);

            Response response = rootTarget().request().get();

            assertThat(response.getStatus()).isEqualTo(OK_200);
            var result = response.readEntity(ApisResponse.class).getData().getFirst();
            assertThat(endpoints.apply(result)).isNullOrEmpty();
            assertThat(flows.apply(result)).isNullOrEmpty();
        }

        @ParameterizedTest
        @MethodSource("apisOfEachDefinitionType")
        void should_return_api_with_endpoints_and_flows_when_caller_can_read_its_definition(
            GenericApiEntity api,
            Function<Api, Collection<?>> endpoints,
            Function<Api, Collection<?>> flows
        ) {
            givenApiProductExists();
            when(getApiProductApisUseCase.execute(any())).thenReturn(
                new GetApiProductApisUseCase.Output(new Page<>(List.of(api), 1, 10, 1))
            );

            Response response = rootTarget().request().get();

            assertThat(response.getStatus()).isEqualTo(OK_200);
            var result = response.readEntity(ApisResponse.class).getData().getFirst();
            assertThat(endpoints.apply(result)).hasSize(1);
            assertThat(flows.apply(result)).hasSize(1);
        }

        @Test
        void should_return_the_mask_of_an_encrypted_property_to_a_caller_who_cannot_update_the_api() {
            givenApiProductWithAnEncryptedProperty();
            when(
                permissionService.hasPermission(any(), eq(RolePermission.API_DEFINITION), eq("api-1"), eq(RolePermissionAction.UPDATE))
            ).thenReturn(false);

            assertThat(propertyValuesOfTheProductApi()).containsExactly("visible", ENCRYPTED_VALUE_MASK);
        }

        @Test
        void should_return_the_stored_value_of_an_encrypted_property_to_a_caller_who_can_update_the_api() {
            givenApiProductWithAnEncryptedProperty();

            assertThat(propertyValuesOfTheProductApi()).containsExactly("visible", "ciphertext");
        }

        private void givenApiProductWithAnEncryptedProperty() {
            givenApiProductExists();
            ApiEntity api = httpApi("api-1");
            api.setProperties(List.of(new Property("plain", "visible"), new Property("secret", "ciphertext", true, false)));
            when(getApiProductApisUseCase.execute(any())).thenReturn(
                new GetApiProductApisUseCase.Output(new Page<>(List.of(api), 1, 10, 1))
            );
        }

        private List<String> propertyValuesOfTheProductApi() {
            Response response = rootTarget().request().get();

            assertThat(response.getStatus()).isEqualTo(OK_200);
            return response
                .readEntity(ApisResponse.class)
                .getData()
                .getFirst()
                .getApiV4()
                .getProperties()
                .stream()
                .map(property -> property.getValue())
                .toList();
        }
    }
}
