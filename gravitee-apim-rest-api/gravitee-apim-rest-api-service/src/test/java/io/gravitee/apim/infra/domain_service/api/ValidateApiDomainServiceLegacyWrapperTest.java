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
package io.gravitee.apim.infra.domain_service.api;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import assertions.CoreAssertions;
import fixtures.core.model.ApiFixtures;
import fixtures.definition.FlowFixtures;
import io.gravitee.apim.core.api.domain_service.ApiLifecycleStateDomainService;
import io.gravitee.apim.core.api.domain_service.CategoryDomainService;
import io.gravitee.apim.core.api.domain_service.GroupValidationService;
import io.gravitee.apim.core.api.exception.ApiNotFoundException;
import io.gravitee.apim.core.api.exception.InvalidApiLifecycleStateException;
import io.gravitee.apim.core.api.exception.NativeApiWithMultipleFlowsException;
import io.gravitee.apim.core.api.exception.NativeProtocolChangeNotAllowedException;
import io.gravitee.apim.core.api.model.Api;
import io.gravitee.apim.core.cluster.domain_service.ClusterBindingPermissionDomainService;
import io.gravitee.apim.core.cluster.domain_service.ValidateApiClusterBindingService;
import io.gravitee.apim.core.cluster.exception.ClusterBindingNotAllowedException;
import io.gravitee.apim.core.exception.ValidationDomainException;
import io.gravitee.apim.core.flow.domain_service.FlowValidationDomainService;
import io.gravitee.apim.core.membership.model.PrimaryOwnerEntity;
import io.gravitee.apim.core.secret.domain_service.SecretReferencePermissionDomainService;
import io.gravitee.apim.infra.adapter.ApiAdapter;
import io.gravitee.apim.infra.adapter.PrimaryOwnerAdapter;
import io.gravitee.definition.model.v4.ApiType;
import io.gravitee.definition.model.v4.analytics.Analytics;
import io.gravitee.definition.model.v4.flow.Flow;
import io.gravitee.definition.model.v4.listener.ListenerType;
import io.gravitee.definition.model.v4.nativeapi.NativeAnalytics;
import io.gravitee.definition.model.v4.nativeapi.NativeApi;
import io.gravitee.definition.model.v4.nativeapi.NativeApiServices;
import io.gravitee.definition.model.v4.nativeapi.NativeEndpoint;
import io.gravitee.definition.model.v4.nativeapi.NativeEndpointGroup;
import io.gravitee.definition.model.v4.nativeapi.NativeEntrypoint;
import io.gravitee.definition.model.v4.nativeapi.NativeFlow;
import io.gravitee.definition.model.v4.nativeapi.kafka.KafkaListener;
import io.gravitee.definition.model.v4.resource.Resource;
import io.gravitee.definition.model.v4.service.ApiServices;
import io.gravitee.definition.model.v4.service.Service;
import io.gravitee.rest.api.idp.api.authentication.UserDetails;
import io.gravitee.rest.api.model.v4.api.NewApiEntity;
import io.gravitee.rest.api.service.common.ExecutionContext;
import io.gravitee.rest.api.service.exceptions.InvalidDataException;
import io.gravitee.rest.api.service.v4.exception.ListenerMissingException;
import io.gravitee.rest.api.service.v4.impl.validation.ListenerValidationServiceImpl;
import io.gravitee.rest.api.service.v4.validation.ApiValidationService;
import io.gravitee.rest.api.service.v4.validation.EndpointGroupsValidationService;
import io.gravitee.rest.api.service.v4.validation.ListenerValidationService;
import io.gravitee.rest.api.service.v4.validation.ResourcesValidationService;
import io.gravitee.rest.api.service.v4.validation.TagsValidationService;
import java.util.List;
import java.util.Set;
import org.assertj.core.api.Assertions;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.context.SecurityContextImpl;

@ExtendWith(MockitoExtension.class)
class ValidateApiDomainServiceLegacyWrapperTest {

    private static final PrimaryOwnerEntity PRIMARY_OWNER = PrimaryOwnerEntity.builder()
        .id("primary-owner-id")
        .displayName("John Doe")
        .email("john.doe@example.com")
        .type(PrimaryOwnerEntity.Type.USER)
        .build();
    private static final String ENVIRONMENT_ID = "environment-id";
    private static final String ORGANIZATION_ID = "organization-id";

    @Mock
    ApiValidationService apiValidationService;

    @Mock
    CategoryDomainService categoryDomainService;

    @Mock
    FlowValidationDomainService flowValidationDomainService;

    @Mock
    TagsValidationService tagsValidationService;

    @Mock
    GroupValidationService groupValidationService;

    @Mock
    ListenerValidationService listenerValidationService;

    @Mock
    EndpointGroupsValidationService endpointGroupsValidationService;

    @Mock
    ResourcesValidationService resourcesValidationService;

    @Mock
    ApiLifecycleStateDomainService apiLifecycleStateDomainService;

    @Mock
    ClusterBindingPermissionDomainService clusterBindingPermissionDomainService;

    @Mock
    ValidateApiClusterBindingService validateApiClusterBindingService;

    @Mock
    SecretReferencePermissionDomainService secretReferencePermissionDomainService;

    @InjectMocks
    ValidateApiDomainServiceLegacyWrapper service;

    private static Api nativeApiWithAnalytics(NativeAnalytics analytics) {
        var base = ApiFixtures.aNativeApi();
        return base.toBuilder().apiDefinitionNativeV4(base.getApiDefinitionNativeV4().toBuilder().analytics(analytics).build()).build();
    }

    private static Api nativeApiWithEmptyListeners() {
        var base = ApiFixtures.aNativeApi();
        return base.toBuilder().apiDefinitionNativeV4(base.getApiDefinitionNativeV4().toBuilder().listeners(List.of()).build()).build();
    }

    private static void authenticateAs(String userId) {
        var authentication = mock(Authentication.class);
        when(authentication.getPrincipal()).thenReturn(new UserDetails(userId, "", List.of()));
        SecurityContextHolder.setContext(new SecurityContextImpl(authentication));
    }

    private ValidateApiDomainServiceLegacyWrapper wrapperWithRealListenerValidation() {
        var realListenerValidationService = new ListenerValidationServiceImpl(null, null, null, null, null);
        return new ValidateApiDomainServiceLegacyWrapper(
            apiValidationService,
            categoryDomainService,
            flowValidationDomainService,
            tagsValidationService,
            groupValidationService,
            realListenerValidationService,
            endpointGroupsValidationService,
            resourcesValidationService,
            apiLifecycleStateDomainService,
            clusterBindingPermissionDomainService,
            validateApiClusterBindingService,
            secretReferencePermissionDomainService
        );
    }

    @Nested
    class ValidateAndSanitizeForCreationApiHttpV4 {

        @Test
        void should_check_the_secret_references_of_the_whole_new_definition_against_the_authenticated_user() {
            var api = ApiFixtures.aProxyApiV4();
            authenticateAs("user-id");
            try {
                service.validateAndSanitizeForCreation(api, PRIMARY_OWNER, ENVIRONMENT_ID, ORGANIZATION_ID);
            } finally {
                SecurityContextHolder.clearContext();
            }

            verify(secretReferencePermissionDomainService).validate(
                eq(ORGANIZATION_ID),
                eq(ENVIRONMENT_ID),
                eq("user-id"),
                isNull(),
                same(api.getApiDefinitionHttpV4())
            );
        }

        @Test
        void should_call_legacy_service() {
            Api api = ApiFixtures.aProxyApiV4();
            service.validateAndSanitizeForCreation(api, PRIMARY_OWNER, ENVIRONMENT_ID, ORGANIZATION_ID);

            verify(apiValidationService).validateAndSanitizeNewApi(
                eq(new ExecutionContext(ORGANIZATION_ID, ENVIRONMENT_ID)),
                eq(ApiAdapter.INSTANCE.toNewApiEntity(api)),
                eq(PrimaryOwnerAdapter.INSTANCE.toRestEntity(PRIMARY_OWNER))
            );
        }

        @Test
        void should_update_api_with_sanitized_value() {
            var api = ApiFixtures.aProxyApiV4()
                .toBuilder()
                .apiDefinitionHttpV4(
                    ApiFixtures.aProxyApiV4()
                        .getApiDefinitionHttpV4()
                        .toBuilder()
                        .services(
                            ApiServices.builder()
                                .dynamicProperty(Service.builder().configuration("configuration-to-sanitize").build())
                                .build()
                        )
                        .build()
                )
                .build();
            doAnswer(invocation -> {
                NewApiEntity entity = invocation.getArgument(1);
                entity.setName("sanitized");
                entity.setApiVersion("sanitized");
                entity.setType(ApiType.MESSAGE);
                entity.setDescription("sanitized");
                entity.setGroups(Set.of("sanitized"));
                entity.setTags(Set.of("sanitized"));
                entity.setListeners(List.of());
                entity.setEndpointGroups(List.of());
                entity.setAnalytics(Analytics.builder().enabled(true).build());
                entity.setFlowExecution(null);
                entity.setFlows(List.of(FlowFixtures.aSimpleFlowV4()));

                return null;
            })
                .when(apiValidationService)
                .validateAndSanitizeNewApi(any(), any(), any());

            doAnswer(invocation -> {
                Service dynamicProperties = invocation.getArgument(0);
                dynamicProperties.setConfiguration("sanitized");
                return null;
            })
                .when(apiValidationService)
                .validateDynamicProperties(any());

            doAnswer(invocation -> invocation.<List<Flow>>getArgument(1))
                .when(flowValidationDomainService)
                .validateAndSanitizeHttpV4(any(), any(), any());

            var sanitizedResources = List.of(Resource.builder().name("sanitized").build());
            when(apiValidationService.validateAndSanitize(any())).thenReturn(sanitizedResources);

            var result = service.validateAndSanitizeForCreation(api, PRIMARY_OWNER, ENVIRONMENT_ID, ORGANIZATION_ID);

            CoreAssertions.assertThat(result)
                .hasName("sanitized")
                .hasVersion("sanitized")
                .hasType(ApiType.MESSAGE)
                .hasDescription("sanitized")
                .hasOnlyGroups(Set.of("sanitized"))
                .hasOnlyTags(Set.of("sanitized"));

            SoftAssertions.assertSoftly(soft -> {
                soft.assertThat(result.getApiDefinitionHttpV4().getListeners()).isEmpty();
                soft.assertThat(result.getApiDefinitionHttpV4().getEndpointGroups()).isEmpty();
                soft.assertThat(result.getApiDefinitionHttpV4().getAnalytics()).isEqualTo(Analytics.builder().enabled(true).build());
                soft.assertThat(result.getApiDefinitionHttpV4().getFlows()).containsExactly(FlowFixtures.aSimpleFlowV4());
                soft.assertThat(result.getApiDefinitionHttpV4().getFlowExecution()).isNull();
                soft
                    .assertThat(result.getApiDefinitionHttpV4().getServices().getDynamicProperty().getConfiguration())
                    .isEqualTo("sanitized");
                soft.assertThat(result.getApiDefinitionHttpV4().getResources()).isEqualTo(sanitizedResources);
            });
        }

        @Test
        void should_sanitize_resources() {
            var api = ApiFixtures.aProxyApiV4();
            var sanitizedResources = List.of(Resource.builder().name("sanitized").build());
            when(apiValidationService.validateAndSanitize(any())).thenReturn(sanitizedResources);

            var result = service.validateAndSanitizeForCreation(api, PRIMARY_OWNER, ENVIRONMENT_ID, ORGANIZATION_ID);

            Assertions.assertThat(result.getApiDefinitionHttpV4().getResources()).isEqualTo(sanitizedResources);
        }

        @Test
        void should_throw_when_validation_fails() {
            doThrow(new RuntimeException("error")).when(apiValidationService).validateAndSanitizeNewApi(any(), any(), any());

            var throwable = Assertions.catchThrowable(() ->
                service.validateAndSanitizeForCreation(ApiFixtures.aProxyApiV4(), PRIMARY_OWNER, ENVIRONMENT_ID, ORGANIZATION_ID)
            );

            Assertions.assertThat(throwable).isInstanceOf(RuntimeException.class);
        }
    }

    @Nested
    class ValidateAndSanitizeForCreationApiNativeV4 {

        @Test
        void should_check_the_secret_references_of_the_new_api_against_the_authenticated_user() {
            var api = ApiFixtures.aNativeApi();
            when(endpointGroupsValidationService.validateAndSanitizeNativeV4(any())).thenAnswer(invocation -> invocation.getArgument(0));
            authenticateAs("user-id");
            try {
                service.validateAndSanitizeForCreation(api, PRIMARY_OWNER, ENVIRONMENT_ID, ORGANIZATION_ID);
            } finally {
                SecurityContextHolder.clearContext();
            }

            verify(secretReferencePermissionDomainService).validate(
                eq(ORGANIZATION_ID),
                eq(ENVIRONMENT_ID),
                eq("user-id"),
                isNull(),
                any(NativeApi.class)
            );
        }

        @Test
        void should_check_the_cluster_bindings_of_the_new_api_against_the_authenticated_user() {
            var api = ApiFixtures.aNativeApiBoundToCluster("api-id", ENVIRONMENT_ID, Api.LifecycleState.STOPPED, "prod", "plain");
            when(endpointGroupsValidationService.validateAndSanitizeNativeV4(any())).thenAnswer(invocation -> invocation.getArgument(0));
            authenticateAs("user-id");
            try {
                service.validateAndSanitizeForCreation(api, PRIMARY_OWNER, ENVIRONMENT_ID, ORGANIZATION_ID);
            } finally {
                SecurityContextHolder.clearContext();
            }

            verify(clusterBindingPermissionDomainService).validate(
                eq(ORGANIZATION_ID),
                eq(ENVIRONMENT_ID),
                eq("user-id"),
                isNull(NativeApi.class),
                any(NativeApi.class)
            );
        }

        @Test
        void should_refuse_a_new_api_on_a_cluster_the_gateway_cannot_resolve() {
            var api = ApiFixtures.aNativeApiBoundToCluster("api-id", ENVIRONMENT_ID, Api.LifecycleState.STOPPED, "prod", "plain");
            when(endpointGroupsValidationService.validateAndSanitizeNativeV4(any())).thenAnswer(invocation -> invocation.getArgument(0));
            doThrow(new InvalidDataException("The API cannot be saved because its cluster {prod} is not deployed."))
                .when(validateApiClusterBindingService)
                .validateSavable(ENVIRONMENT_ID, ApiType.NATIVE, null, api.getApiDefinitionNativeV4().getEndpointGroups());

            assertThatThrownBy(() -> service.validateAndSanitizeForCreation(api, PRIMARY_OWNER, ENVIRONMENT_ID, ORGANIZATION_ID))
                .isInstanceOf(InvalidDataException.class)
                .hasMessage("The API cannot be saved because its cluster {prod} is not deployed.");
        }

        @Test
        void should_refuse_a_cluster_binding_on_permission_before_checking_the_cluster() {
            var api = ApiFixtures.aNativeApiBoundToCluster("api-id", ENVIRONMENT_ID, Api.LifecycleState.STOPPED, "prod", "plain");
            when(endpointGroupsValidationService.validateAndSanitizeNativeV4(any())).thenAnswer(invocation -> invocation.getArgument(0));
            doThrow(new ClusterBindingNotAllowedException("Production"))
                .when(clusterBindingPermissionDomainService)
                .validate(any(), any(), any(), isNull(NativeApi.class), any(NativeApi.class));

            assertThatThrownBy(() ->
                service.validateAndSanitizeForCreation(api, PRIMARY_OWNER, ENVIRONMENT_ID, ORGANIZATION_ID)
            ).isInstanceOf(ClusterBindingNotAllowedException.class);
            verify(validateApiClusterBindingService, never()).validateSavable(any(), any(), any(), any());
        }

        @Test
        void should_call_legacy_service() {
            Api api = ApiFixtures.aNativeApi();
            service.validateAndSanitizeForCreation(api, PRIMARY_OWNER, ENVIRONMENT_ID, ORGANIZATION_ID);

            verify(apiValidationService).validateDynamicProperties(any());
        }

        @Test
        void should_update_api_with_sanitized_value() {
            var api = ApiFixtures.aNativeApi()
                .toBuilder()
                .description("sani<img src=\"../../../image.png\">tized")
                .apiDefinitionNativeV4(
                    ApiFixtures.aNativeApi()
                        .getApiDefinitionNativeV4()
                        .toBuilder()
                        .services(
                            NativeApiServices.builder()
                                .dynamicProperty(Service.builder().configuration("configuration-to-sanitize").build())
                                .build()
                        )
                        .analytics(NativeAnalytics.builder().enabled(true).build())
                        .build()
                )
                .build();

            doAnswer(invocation -> Set.of("sanitized"))
                .when(tagsValidationService)
                .validateAndSanitize(any(), any(), any());

            doAnswer(invocation -> Set.of("sanitized"))
                .when(groupValidationService)
                .validateAndSanitize(any(), any(), any(), anyBoolean());

            doAnswer(invocationOnMock -> Set.of("sanitized"))
                .when(categoryDomainService)
                .toCategoryId(any(), any());

            doAnswer(invocation ->
                List.of(KafkaListener.builder().entrypoints(List.of(NativeEntrypoint.builder().type("sanitized").build())).build())
            )
                .when(listenerValidationService)
                .validateAndSanitizeNativeV4(any(), any(), any(), any());

            doAnswer(invocation ->
                List.of(
                    NativeEndpointGroup.builder()
                        .type("sanitized")
                        .endpoints(List.of(NativeEndpoint.builder().name("sanitized").type("sanitized").build()))
                        .build()
                )
            )
                .when(endpointGroupsValidationService)
                .validateAndSanitizeNativeV4(any());

            doAnswer(invocation -> {
                Service dynamicProperties = invocation.getArgument(0);
                dynamicProperties.setConfiguration("sanitized");
                return null;
            })
                .when(apiValidationService)
                .validateDynamicProperties(any());

            doAnswer(invocation -> List.of(FlowFixtures.aNativeFlowV4()))
                .when(flowValidationDomainService)
                .validateAndSanitizeNativeV4(any(), any(), any());

            var sanitizedResources = List.of(Resource.builder().name("sanitized").build());
            when(apiValidationService.validateAndSanitize(any())).thenReturn(sanitizedResources);

            var result = service.validateAndSanitizeForCreation(api, PRIMARY_OWNER, ENVIRONMENT_ID, ORGANIZATION_ID);

            CoreAssertions.assertThat(result)
                .hasName(api.getName())
                .hasVersion(api.getVersion())
                .hasType(ApiType.NATIVE)
                .hasDescription("sanitized")
                .hasOnlyGroups(Set.of("sanitized"))
                .hasOnlyTags(Set.of("sanitized"))
                .hasOnlyCategories(Set.of("sanitized"));

            SoftAssertions.assertSoftly(soft -> {
                soft
                    .assertThat(result.getApiDefinitionNativeV4().getListeners())
                    .hasSize(1)
                    .first()
                    .isInstanceOf(KafkaListener.class)
                    .hasFieldOrPropertyWithValue("type", ListenerType.KAFKA)
                    .extracting(l -> l.getEntrypoints().getFirst())
                    .hasFieldOrPropertyWithValue("type", "sanitized");
                soft
                    .assertThat(result.getApiDefinitionNativeV4().getEndpointGroups())
                    .hasSize(1)
                    .first()
                    .isInstanceOf(NativeEndpointGroup.class)
                    .hasFieldOrPropertyWithValue("type", "sanitized")
                    .extracting(ls -> ls.getEndpoints().getFirst())
                    .isInstanceOf(NativeEndpoint.class)
                    .hasFieldOrPropertyWithValue("name", "sanitized")
                    .hasFieldOrPropertyWithValue("type", "sanitized");
                soft.assertThat(result.getApiDefinitionNativeV4().getFlows()).containsExactly(FlowFixtures.aNativeFlowV4());
                soft
                    .assertThat(result.getApiDefinitionNativeV4().getServices().getDynamicProperty().getConfiguration())
                    .isEqualTo("sanitized");
                soft.assertThat(result.getApiDefinitionNativeV4().getAnalytics().isEnabled()).isTrue();
                soft.assertThat(result.getApiDefinitionNativeV4().getResources()).isEqualTo(sanitizedResources);
            });
        }

        @Test
        void should_sanitize_resources() {
            var api = ApiFixtures.aNativeApi();
            var sanitizedResources = List.of(Resource.builder().name("sanitized").build());
            when(apiValidationService.validateAndSanitize(any())).thenReturn(sanitizedResources);

            var result = service.validateAndSanitizeForCreation(api, PRIMARY_OWNER, ENVIRONMENT_ID, ORGANIZATION_ID);

            Assertions.assertThat(result.getApiDefinitionNativeV4().getResources()).isEqualTo(sanitizedResources);
        }

        @Test
        void should_throw_when_multiple_api_flows() {
            var baseApi = ApiFixtures.aNativeApi();
            var nativeApi = baseApi
                .toBuilder()
                .apiDefinitionNativeV4(
                    baseApi
                        .getApiDefinitionNativeV4()
                        .toBuilder()
                        .flows(List.of(NativeFlow.builder().id("flow-1").build(), NativeFlow.builder().id("flow-1").build()))
                        .build()
                )
                .build();

            doThrow(new NativeApiWithMultipleFlowsException())
                .when(flowValidationDomainService)
                .validateAndSanitizeNativeV4(
                    eq(nativeApi.getApiDefinitionNativeV4().getFlows()),
                    eq(nativeApi.getApiDefinitionNativeV4()),
                    eq(FlowValidationDomainService.NativeFlowLevel.API)
                );

            var throwable = Assertions.catchThrowable(() ->
                service.validateAndSanitizeForCreation(nativeApi, PRIMARY_OWNER, ENVIRONMENT_ID, ORGANIZATION_ID)
            );

            Assertions.assertThat(throwable).isInstanceOf(NativeApiWithMultipleFlowsException.class);
        }

        @Test
        void should_replace_null_analytics_with_defaults() {
            var api = nativeApiWithAnalytics(null);

            var result = service.validateAndSanitizeForCreation(api, PRIMARY_OWNER, ENVIRONMENT_ID, ORGANIZATION_ID);

            var analytics = result.getApiDefinitionNativeV4().getAnalytics();
            Assertions.assertThat(analytics).isNotNull();
            Assertions.assertThat(analytics.isEnabled()).isTrue();
            Assertions.assertThat(analytics.isReporterMetricsEnabled()).isTrue();
        }

        @Test
        void should_throw_when_listeners_empty() {
            var serviceWithRealListenerValidation = wrapperWithRealListenerValidation();
            var api = nativeApiWithEmptyListeners();

            var throwable = Assertions.catchThrowable(() ->
                serviceWithRealListenerValidation.validateAndSanitizeForCreation(api, PRIMARY_OWNER, ENVIRONMENT_ID, ORGANIZATION_ID)
            );

            Assertions.assertThat(throwable).isInstanceOf(ListenerMissingException.class);
        }
    }

    @Nested
    class ValidateAndSanitizeForUpdateApiNativeV4 {

        @Test
        void should_check_the_cluster_bindings_the_update_changes_against_the_authenticated_user() {
            var existingApi = ApiFixtures.aNativeApiBoundToCluster("api-id", ENVIRONMENT_ID, Api.LifecycleState.STOPPED, "prod", "plain");
            var newApi = ApiFixtures.aNativeApiBoundToCluster("api-id", ENVIRONMENT_ID, Api.LifecycleState.STOPPED, "prod", "sasl");
            when(endpointGroupsValidationService.validateAndSanitizeNativeV4(any())).thenAnswer(invocation -> invocation.getArgument(0));
            authenticateAs("user-id");
            try {
                service.validateAndSanitizeForUpdate(existingApi, newApi, PRIMARY_OWNER, ENVIRONMENT_ID, ORGANIZATION_ID);
            } finally {
                SecurityContextHolder.clearContext();
            }

            verify(clusterBindingPermissionDomainService).validate(
                ORGANIZATION_ID,
                ENVIRONMENT_ID,
                "user-id",
                existingApi.getApiDefinitionNativeV4(),
                newApi.getApiDefinitionNativeV4()
            );
        }

        @Test
        void should_refuse_an_update_binding_a_cluster_the_gateway_cannot_resolve() {
            var existingApi = ApiFixtures.aNativeApiBoundToCluster("api-id", ENVIRONMENT_ID, Api.LifecycleState.STOPPED, "prod", "plain");
            var newApi = ApiFixtures.aNativeApiBoundToCluster("api-id", ENVIRONMENT_ID, Api.LifecycleState.STOPPED, "prod", "sasl");
            when(endpointGroupsValidationService.validateAndSanitizeNativeV4(any())).thenAnswer(invocation -> invocation.getArgument(0));
            doThrow(new InvalidDataException("The API cannot be saved because its cluster {prod} is not deployed."))
                .when(validateApiClusterBindingService)
                .validateSavable(
                    ENVIRONMENT_ID,
                    ApiType.NATIVE,
                    existingApi.getApiDefinitionNativeV4().getEndpointGroups(),
                    newApi.getApiDefinitionNativeV4().getEndpointGroups()
                );

            assertThatThrownBy(() ->
                service.validateAndSanitizeForUpdate(existingApi, newApi, PRIMARY_OWNER, ENVIRONMENT_ID, ORGANIZATION_ID)
            )
                .isInstanceOf(InvalidDataException.class)
                .hasMessage("The API cannot be saved because its cluster {prod} is not deployed.");
        }

        @Test
        void should_not_name_a_user_for_a_call_without_one() {
            var existingApi = ApiFixtures.aNativeApiBoundToCluster("api-id", ENVIRONMENT_ID, Api.LifecycleState.STOPPED, "prod", "plain");
            var newApi = ApiFixtures.aNativeApiBoundToCluster("api-id", ENVIRONMENT_ID, Api.LifecycleState.STOPPED, "prod", "sasl");
            when(endpointGroupsValidationService.validateAndSanitizeNativeV4(any())).thenAnswer(invocation -> invocation.getArgument(0));

            service.validateAndSanitizeForUpdate(existingApi, newApi, PRIMARY_OWNER, ENVIRONMENT_ID, ORGANIZATION_ID);

            verify(clusterBindingPermissionDomainService).validate(
                ORGANIZATION_ID,
                ENVIRONMENT_ID,
                null,
                existingApi.getApiDefinitionNativeV4(),
                newApi.getApiDefinitionNativeV4()
            );
        }

        @Test
        void should_call_legacy_service() {
            Api existingApi = ApiFixtures.aNativeApi();
            Api newApi = ApiFixtures.aNativeApi();
            service.validateAndSanitizeForUpdate(existingApi, newApi, PRIMARY_OWNER, ENVIRONMENT_ID, ORGANIZATION_ID);

            verify(apiValidationService).validateDynamicProperties(any());
        }

        @Test
        void should_update_api_with_sanitized_value() {
            var exisitingApi = ApiFixtures.aNativeApi()
                .toBuilder()
                .apiLifecycleState(Api.ApiLifecycleState.UNPUBLISHED)
                .description("old description")
                .apiDefinitionNativeV4(
                    ApiFixtures.aNativeApi()
                        .getApiDefinitionNativeV4()
                        .toBuilder()
                        .services(
                            NativeApiServices.builder()
                                .dynamicProperty(Service.builder().configuration("configuration-to-sanitize").build())
                                .build()
                        )
                        .build()
                )
                .build();

            var newApi = ApiFixtures.aNativeApi()
                .toBuilder()
                .apiLifecycleState(Api.ApiLifecycleState.PUBLISHED)
                .description("sani<img src=\"../../../image.png\">tized")
                .apiDefinitionNativeV4(
                    ApiFixtures.aNativeApi()
                        .getApiDefinitionNativeV4()
                        .toBuilder()
                        .services(
                            NativeApiServices.builder()
                                .dynamicProperty(Service.builder().configuration("configuration-to-sanitize").build())
                                .build()
                        )
                        .resources(List.of(Resource.builder().name("not clean").build()))
                        .build()
                )
                .build();

            doAnswer(invocation -> Set.of("sanitized"))
                .when(tagsValidationService)
                .validateAndSanitize(any(), any(), any());

            doAnswer(invocation -> Set.of("sanitized"))
                .when(groupValidationService)
                .validateAndSanitize(any(), any(), any(), anyBoolean());

            doAnswer(invocation ->
                List.of(KafkaListener.builder().entrypoints(List.of(NativeEntrypoint.builder().type("sanitized").build())).build())
            )
                .when(listenerValidationService)
                .validateAndSanitizeNativeV4(any(), any(), any(), any());

            doAnswer(invocation ->
                List.of(
                    NativeEndpointGroup.builder()
                        .type("sanitized")
                        .endpoints(List.of(NativeEndpoint.builder().name("sanitized").type("sanitized").build()))
                        .build()
                )
            )
                .when(endpointGroupsValidationService)
                .validateAndSanitizeNativeV4(any());

            doAnswer(invocation -> {
                Service dynamicProperties = invocation.getArgument(0);
                dynamicProperties.setConfiguration("sanitized");
                return null;
            })
                .when(apiValidationService)
                .validateDynamicProperties(any());

            doAnswer(invocation -> List.of(FlowFixtures.aNativeFlowV4()))
                .when(flowValidationDomainService)
                .validateAndSanitizeNativeV4(any(), any(), any());

            when(apiLifecycleStateDomainService.validateAndSanitizeForUpdate(any(), any(), any())).thenReturn(
                Api.ApiLifecycleState.PUBLISHED
            );

            var sanitizedResourcesFromValidationService = List.of(Resource.builder().name("sanitized").build());
            when(apiValidationService.validateAndSanitize(any())).thenReturn(sanitizedResourcesFromValidationService);

            var result = service.validateAndSanitizeForUpdate(exisitingApi, newApi, PRIMARY_OWNER, ENVIRONMENT_ID, ORGANIZATION_ID);

            CoreAssertions.assertThat(result)
                .hasName(newApi.getName())
                .hasVersion(newApi.getVersion())
                .hasApiLifecycleState(Api.ApiLifecycleState.PUBLISHED)
                .hasType(ApiType.NATIVE)
                .hasDescription("sanitized")
                .hasOnlyGroups(Set.of("sanitized"))
                .hasOnlyTags(Set.of("sanitized"));

            SoftAssertions.assertSoftly(soft -> {
                soft
                    .assertThat(result.getApiDefinitionNativeV4().getListeners())
                    .hasSize(1)
                    .first()
                    .isInstanceOf(KafkaListener.class)
                    .hasFieldOrPropertyWithValue("type", ListenerType.KAFKA)
                    .extracting(l -> l.getEntrypoints().getFirst())
                    .hasFieldOrPropertyWithValue("type", "sanitized");
                soft
                    .assertThat(result.getApiDefinitionNativeV4().getEndpointGroups())
                    .hasSize(1)
                    .first()
                    .isInstanceOf(NativeEndpointGroup.class)
                    .hasFieldOrPropertyWithValue("type", "sanitized")
                    .extracting(ls -> ls.getEndpoints().getFirst())
                    .isInstanceOf(NativeEndpoint.class)
                    .hasFieldOrPropertyWithValue("name", "sanitized")
                    .hasFieldOrPropertyWithValue("type", "sanitized");
                soft.assertThat(result.getApiDefinitionNativeV4().getFlows()).containsExactly(FlowFixtures.aNativeFlowV4());
                soft
                    .assertThat(result.getApiDefinitionNativeV4().getServices().getDynamicProperty().getConfiguration())
                    .isEqualTo("sanitized");
                soft.assertThat(result.getApiDefinitionNativeV4().getResources()).isEqualTo(sanitizedResourcesFromValidationService);
            });
        }

        @Test
        void should_sanitize_resources() {
            var existingApi = ApiFixtures.aNativeApi();
            var newApi = ApiFixtures.aNativeApi();
            var sanitizedResources = List.of(Resource.builder().name("sanitized").build());
            when(apiValidationService.validateAndSanitize(any())).thenReturn(sanitizedResources);

            var result = service.validateAndSanitizeForUpdate(existingApi, newApi, PRIMARY_OWNER, ENVIRONMENT_ID, ORGANIZATION_ID);

            Assertions.assertThat(result.getApiDefinitionNativeV4().getResources()).isEqualTo(sanitizedResources);
        }

        @Test
        void should_throw_when_multiple_api_flows() {
            var baseApi = ApiFixtures.aNativeApi();
            var nativeApi = baseApi
                .toBuilder()
                .apiDefinitionNativeV4(
                    baseApi
                        .getApiDefinitionNativeV4()
                        .toBuilder()
                        .flows(List.of(NativeFlow.builder().id("flow-1").build(), NativeFlow.builder().id("flow-1").build()))
                        .build()
                )
                .build();

            doThrow(new NativeApiWithMultipleFlowsException())
                .when(flowValidationDomainService)
                .validateAndSanitizeNativeV4(
                    eq(nativeApi.getApiDefinitionNativeV4().getFlows()),
                    eq(nativeApi.getApiDefinitionNativeV4()),
                    eq(FlowValidationDomainService.NativeFlowLevel.API)
                );

            var throwable = Assertions.catchThrowable(() ->
                service.validateAndSanitizeForUpdate(ApiFixtures.aNativeApi(), nativeApi, PRIMARY_OWNER, ENVIRONMENT_ID, ORGANIZATION_ID)
            );

            Assertions.assertThat(throwable).isInstanceOf(NativeApiWithMultipleFlowsException.class);
        }

        @Test
        void should_throw_when_api_lifecycle_state_invalid() {
            var newApi = ApiFixtures.aNativeApi().toBuilder().apiLifecycleState(Api.ApiLifecycleState.PUBLISHED).build();
            var existingApi = ApiFixtures.aNativeApi().toBuilder().apiLifecycleState(Api.ApiLifecycleState.DEPRECATED).build();

            doThrow(new InvalidApiLifecycleStateException(Api.ApiLifecycleState.PUBLISHED.name()))
                .when(apiLifecycleStateDomainService)
                .validateAndSanitizeForUpdate(
                    eq(existingApi.getId()),
                    eq(Api.ApiLifecycleState.DEPRECATED),
                    eq(Api.ApiLifecycleState.PUBLISHED)
                );

            var throwable = Assertions.catchThrowable(() ->
                service.validateAndSanitizeForUpdate(existingApi, newApi, PRIMARY_OWNER, ENVIRONMENT_ID, ORGANIZATION_ID)
            );

            Assertions.assertThat(throwable).isInstanceOf(InvalidApiLifecycleStateException.class);
        }

        @Test
        void should_refuse_to_turn_a_kafka_api_into_an_mqtt_api() {
            var kafkaApi = ApiFixtures.aNativeApi();
            var mqttApi = ApiFixtures.aNativeMqttApi();

            assertThatThrownBy(() ->
                service.validateAndSanitizeForUpdate(kafkaApi, mqttApi, PRIMARY_OWNER, ENVIRONMENT_ID, ORGANIZATION_ID)
            )
                .isInstanceOf(NativeProtocolChangeNotAllowedException.class)
                .hasMessage("You are not allowed to change the protocol of a native API from [kafka] to [mqtt]");
        }

        @Test
        void should_refuse_to_turn_an_mqtt_api_into_a_kafka_api() {
            var mqttApi = ApiFixtures.aNativeMqttApi();
            var kafkaApi = ApiFixtures.aNativeApi();

            assertThatThrownBy(() ->
                service.validateAndSanitizeForUpdate(mqttApi, kafkaApi, PRIMARY_OWNER, ENVIRONMENT_ID, ORGANIZATION_ID)
            )
                .isInstanceOf(NativeProtocolChangeNotAllowedException.class)
                .hasMessage("You are not allowed to change the protocol of a native API from [mqtt] to [kafka]");
        }

        @Test
        void should_update_an_mqtt_api_that_keeps_its_protocol() {
            var result = service.validateAndSanitizeForUpdate(
                ApiFixtures.aNativeMqttApi(),
                ApiFixtures.aNativeMqttApi(),
                PRIMARY_OWNER,
                ENVIRONMENT_ID,
                ORGANIZATION_ID
            );

            Assertions.assertThat(result.getApiDefinitionNativeV4()).isNotNull();
        }

        @Test
        void should_throw_when_listeners_empty() {
            var serviceWithRealListenerValidation = wrapperWithRealListenerValidation();
            var existingApi = ApiFixtures.aNativeApi();
            var newApi = nativeApiWithEmptyListeners();

            var throwable = Assertions.catchThrowable(() ->
                serviceWithRealListenerValidation.validateAndSanitizeForUpdate(
                    existingApi,
                    newApi,
                    PRIMARY_OWNER,
                    ENVIRONMENT_ID,
                    ORGANIZATION_ID
                )
            );

            Assertions.assertThat(throwable).isInstanceOf(ListenerMissingException.class);
        }
    }
}
