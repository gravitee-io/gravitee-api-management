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
package io.gravitee.rest.api.service.v4.impl;

import static io.gravitee.apim.core.utils.EncryptedValueMask.ENCRYPTED_VALUE_MASK;
import static io.gravitee.definition.model.DefinitionContext.MODE_FULLY_MANAGED;
import static io.gravitee.definition.model.DefinitionContext.ORIGIN_KUBERNETES;
import static io.gravitee.definition.model.DefinitionContext.ORIGIN_MANAGEMENT;
import static io.gravitee.repository.management.model.Api.AuditEvent.API_CREATED;
import static io.gravitee.repository.management.model.Api.AuditEvent.API_DELETED;
import static io.gravitee.repository.management.model.Api.AuditEvent.API_LOGGING_DISABLED;
import static io.gravitee.repository.management.model.Api.AuditEvent.API_LOGGING_ENABLED;
import static io.gravitee.repository.management.model.Api.AuditEvent.API_LOGGING_UPDATED;
import static io.gravitee.repository.management.model.Api.AuditEvent.API_UPDATED;
import static io.gravitee.repository.management.model.Audit.AuditProperties.ENCRYPTED;
import static io.gravitee.rest.api.model.api.ApiLifecycleState.CREATED;
import static io.gravitee.rest.api.model.api.ApiLifecycleState.PUBLISHED;
import static io.gravitee.rest.api.model.api.ApiLifecycleState.UNPUBLISHED;
import static java.util.Arrays.asList;
import static java.util.Collections.emptySet;
import static java.util.Collections.singleton;
import static java.util.Collections.singletonList;
import static org.assertj.core.api.AssertionsForClassTypes.assertThat;
import static org.assertj.core.api.AssertionsForClassTypes.assertThatThrownBy;
import static org.assertj.core.api.AssertionsForClassTypes.catchThrowable;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.Appender;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.gravitee.apim.core.api.domain_service.property.PropertyDomainService;
import io.gravitee.apim.core.api.exception.ApiPropertyEncryptedToPlainException;
import io.gravitee.apim.core.api.exception.ApiPropertyNotCiphertextException;
import io.gravitee.apim.core.api.query_service.ApiMetadataQueryService;
import io.gravitee.apim.core.api.service_provider.ApiLifecycleNotifier;
import io.gravitee.apim.core.api_product.domain_service.RemoveApiFromApiProductsDomainService;
import io.gravitee.apim.core.audit.model.AuditActor;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.exception.TechnicalDomainException;
import io.gravitee.apim.core.exception.ValidationDomainException;
import io.gravitee.apim.core.flow.crud_service.FlowCrudService;
import io.gravitee.apim.core.portal_page.domain_service.ApiDocumentationCleanupDomainService;
import io.gravitee.apim.core.subscription.domain_service.FederatedSubscriptionsClosureDomainService;
import io.gravitee.apim.core.subscription.model.DeletionWarning;
import io.gravitee.apim.core.subscription.model.FederatedAccessRequest;
import io.gravitee.apim.core.subscription_form.domain_service.RemoveApiFromSubscriptionFormDomainService;
import io.gravitee.common.event.EventManager;
import io.gravitee.common.http.HttpMethod;
import io.gravitee.common.util.DataEncryptor;
import io.gravitee.definition.jackson.datatype.GraviteeMapper;
import io.gravitee.definition.model.DefinitionVersion;
import io.gravitee.definition.model.flow.Operator;
import io.gravitee.definition.model.v4.ApiType;
import io.gravitee.definition.model.v4.analytics.Analytics;
import io.gravitee.definition.model.v4.analytics.logging.Logging;
import io.gravitee.definition.model.v4.analytics.logging.LoggingMode;
import io.gravitee.definition.model.v4.endpointgroup.Endpoint;
import io.gravitee.definition.model.v4.endpointgroup.EndpointGroup;
import io.gravitee.definition.model.v4.flow.Flow;
import io.gravitee.definition.model.v4.flow.selector.ChannelSelector;
import io.gravitee.definition.model.v4.flow.selector.ConditionSelector;
import io.gravitee.definition.model.v4.flow.selector.HttpSelector;
import io.gravitee.definition.model.v4.flow.step.Step;
import io.gravitee.definition.model.v4.listener.ListenerType;
import io.gravitee.definition.model.v4.listener.entrypoint.Dlq;
import io.gravitee.definition.model.v4.listener.entrypoint.Entrypoint;
import io.gravitee.definition.model.v4.listener.entrypoint.Qos;
import io.gravitee.definition.model.v4.listener.http.HttpListener;
import io.gravitee.definition.model.v4.listener.http.Path;
import io.gravitee.definition.model.v4.listener.subscription.SubscriptionListener;
import io.gravitee.definition.model.v4.listener.tcp.TcpListener;
import io.gravitee.definition.model.v4.plan.PlanStatus;
import io.gravitee.definition.model.v4.property.Property;
import io.gravitee.definition.model.v4.resource.Resource;
import io.gravitee.definition.model.v4.service.ApiServices;
import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.repository.management.api.ApiQualityRuleRepository;
import io.gravitee.repository.management.api.ApiRepository;
import io.gravitee.repository.management.api.EventLatestRepository;
import io.gravitee.repository.management.api.IntegrationRepository;
import io.gravitee.repository.management.api.ScoringReportRepository;
import io.gravitee.repository.management.api.search.EventCriteria;
import io.gravitee.repository.management.model.Api;
import io.gravitee.repository.management.model.ApiLifecycleState;
import io.gravitee.repository.management.model.Event;
import io.gravitee.repository.management.model.GroupEvent;
import io.gravitee.repository.management.model.LifecycleState;
import io.gravitee.repository.management.model.NotificationReferenceType;
import io.gravitee.rest.api.idp.api.authentication.UserDetails;
import io.gravitee.rest.api.model.EventType;
import io.gravitee.rest.api.model.MemberEntity;
import io.gravitee.rest.api.model.MembershipEntity;
import io.gravitee.rest.api.model.MembershipMemberType;
import io.gravitee.rest.api.model.MembershipReferenceType;
import io.gravitee.rest.api.model.MetadataFormat;
import io.gravitee.rest.api.model.PrimaryOwnerEntity;
import io.gravitee.rest.api.model.RoleEntity;
import io.gravitee.rest.api.model.SubscriptionEntity;
import io.gravitee.rest.api.model.UserEntity;
import io.gravitee.rest.api.model.Visibility;
import io.gravitee.rest.api.model.alert.AlertReferenceType;
import io.gravitee.rest.api.model.api.ApiDeploymentEntity;
import io.gravitee.rest.api.model.context.OriginContext;
import io.gravitee.rest.api.model.parameters.Key;
import io.gravitee.rest.api.model.parameters.ParameterReferenceType;
import io.gravitee.rest.api.model.permissions.RoleScope;
import io.gravitee.rest.api.model.permissions.SystemRole;
import io.gravitee.rest.api.model.v4.api.ApiEntity;
import io.gravitee.rest.api.model.v4.api.GenericApiEntity;
import io.gravitee.rest.api.model.v4.api.UpdateApiEntity;
import io.gravitee.rest.api.model.v4.api.properties.PropertyEntity;
import io.gravitee.rest.api.model.v4.plan.PlanEntity;
import io.gravitee.rest.api.service.AlertService;
import io.gravitee.rest.api.service.ApiMetadataService;
import io.gravitee.rest.api.service.AuditService;
import io.gravitee.rest.api.service.CategoryService;
import io.gravitee.rest.api.service.EventService;
import io.gravitee.rest.api.service.GenericNotificationConfigService;
import io.gravitee.rest.api.service.GroupService;
import io.gravitee.rest.api.service.MediaService;
import io.gravitee.rest.api.service.MembershipService;
import io.gravitee.rest.api.service.MetadataService;
import io.gravitee.rest.api.service.PageService;
import io.gravitee.rest.api.service.ParameterService;
import io.gravitee.rest.api.service.PortalNotificationConfigService;
import io.gravitee.rest.api.service.SubscriptionService;
import io.gravitee.rest.api.service.TopApiService;
import io.gravitee.rest.api.service.UserService;
import io.gravitee.rest.api.service.WorkflowService;
import io.gravitee.rest.api.service.common.ExecutionContext;
import io.gravitee.rest.api.service.common.GraviteeContext;
import io.gravitee.rest.api.service.converter.ApiConverter;
import io.gravitee.rest.api.service.converter.CategoryMapper;
import io.gravitee.rest.api.service.exceptions.ApiNotDeletableException;
import io.gravitee.rest.api.service.exceptions.ApiNotFoundException;
import io.gravitee.rest.api.service.exceptions.ApiRunningStateException;
import io.gravitee.rest.api.service.exceptions.EdgeApiNotDeletableException;
import io.gravitee.rest.api.service.exceptions.EndpointNameInvalidException;
import io.gravitee.rest.api.service.exceptions.InvalidDataException;
import io.gravitee.rest.api.service.exceptions.TagNotAllowedException;
import io.gravitee.rest.api.service.exceptions.TechnicalManagementException;
import io.gravitee.rest.api.service.impl.NotifierServiceImpl;
import io.gravitee.rest.api.service.processor.SynchronizationService;
import io.gravitee.rest.api.service.search.SearchEngineService;
import io.gravitee.rest.api.service.v4.ApiAuthorizationService;
import io.gravitee.rest.api.service.v4.ApiCategoryService;
import io.gravitee.rest.api.service.v4.ApiNotificationService;
import io.gravitee.rest.api.service.v4.ApiService;
import io.gravitee.rest.api.service.v4.ApiStateService;
import io.gravitee.rest.api.service.v4.FlowService;
import io.gravitee.rest.api.service.v4.PlanSearchService;
import io.gravitee.rest.api.service.v4.PlanService;
import io.gravitee.rest.api.service.v4.PrimaryOwnerService;
import io.gravitee.rest.api.service.v4.PropertiesService;
import io.gravitee.rest.api.service.v4.mapper.ApiMapper;
import io.gravitee.rest.api.service.v4.mapper.GenericApiMapper;
import io.gravitee.rest.api.service.v4.validation.ApiValidationService;
import io.gravitee.rest.api.service.v4.validation.TagsValidationService;
import java.security.GeneralSecurityException;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.slf4j.LoggerFactory;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * @author Guillaume LAMIRAND (guillaume.lamirand at graviteesource.com)
 * @author GraviteeSource Team
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
public class ApiServiceImplTest {

    private static final DataEncryptor REAL_DATA_ENCRYPTOR = new DataEncryptor(
        new MockEnvironment(),
        "api.properties.encryption.secret",
        "vvLJ4Q8Khvv9tm2tIPdkGEdmgKUruAL6"
    );
    private static final String API_ID = "id-api";
    private static final String API_NAME = "myAPI";
    private static final String USER_NAME = "myUser";
    private static final String PLAN_ID = "my-plan";
    private static final String SUBSCRIPTION_ID = "my-subscription";
    private final ObjectMapper objectMapper = new GraviteeMapper();

    @Mock
    private ApiRepository apiRepository;

    @Mock
    private MembershipService membershipService;

    @Mock
    private GroupService groupService;

    @Mock
    private PageService pageService;

    @Mock
    private UserService userService;

    @Mock
    private AuditService auditService;

    @Mock
    private SearchEngineService searchEngineService;

    @Mock
    private ParameterService parameterService;

    @Mock
    private GenericNotificationConfigService genericNotificationConfigService;

    @Mock
    private ApiMetadataService apiMetadataService;

    @Mock
    private CategoryService categoryService;

    @Mock
    private AlertService alertService;

    @Mock
    private PlanService planService;

    @Mock
    private PlanSearchService planSearchService;

    @Mock
    private SubscriptionService subscriptionService;

    @Mock
    private EventService eventService;

    @Mock
    private EventLatestRepository eventLatestRepository;

    @Mock
    private TopApiService topApiService;

    @Mock
    private FlowCrudService flowCrudService;

    @Mock
    private FlowService flowService;

    @Mock
    private PortalNotificationConfigService portalNotificationConfigService;

    @Mock
    private WorkflowService workflowService;

    @Mock
    private ApiQualityRuleRepository apiQualityRuleRepository;

    @Mock
    private ApiConverter apiConverter;

    @Mock
    private PrimaryOwnerService primaryOwnerService;

    @Mock
    private ApiValidationService apiValidationService;

    @Mock
    private MediaService mediaService;

    @Mock
    private PropertiesService propertiesService;

    @Mock
    private DataEncryptor dataEncryptor;

    @Mock
    private ApiNotificationService apiNotificationService;

    @Mock
    private ApiAuthorizationService apiAuthorizationService;

    @Mock
    private TagsValidationService tagsValidationService;

    @Mock
    private ApiCategoryService apiCategoryService;

    @Mock
    private RemoveApiFromApiProductsDomainService removeApiFromApiProductsDomainService;

    @Mock
    private RemoveApiFromSubscriptionFormDomainService removeApiFromSubscriptionFormDomainService;

    @Mock
    private ApiDocumentationCleanupDomainService apiDocumentationCleanupDomainService;

    @Mock
    private ApiMetadataQueryService apiMetadataQueryService;

    @Mock
    private IntegrationRepository integrationRepository;

    @Mock
    private ScoringReportRepository scoringReportRepository;

    @Mock
    private ApiLifecycleNotifier apiLifecycleNotifier;

    @Mock
    private EventManager eventManager;

    @InjectMocks
    private SynchronizationService synchronizationService = Mockito.spy(new SynchronizationService(this.objectMapper));

    private ApiService apiService;
    private UpdateApiEntity updateApiEntity;
    private Api api;
    private Api updatedApi;
    private ApiStateService apiStateService;

    @AfterAll
    public static void cleanSecurityContextHolder() {
        // reset authentication to avoid side effect during test executions.
        SecurityContextHolder.setContext(
            new SecurityContext() {
                @Override
                public Authentication getAuthentication() {
                    return null;
                }

                @Override
                public void setAuthentication(Authentication authentication) {}
            }
        );
    }

    @BeforeEach
    public void setUp() {
        var apiMapper = new ApiMapper(
            new ObjectMapper(),
            planService,
            flowService,
            parameterService,
            workflowService,
            new CategoryMapper(categoryService)
        );
        GenericApiMapper genericApiMapper = new GenericApiMapper(apiMapper, apiConverter);
        apiService = new ApiServiceImpl(
            apiRepository,
            apiMapper,
            genericApiMapper,
            primaryOwnerService,
            apiValidationService,
            parameterService,
            workflowService,
            auditService,
            membershipService,
            genericNotificationConfigService,
            apiMetadataService,
            flowCrudService,
            searchEngineService,
            planService,
            planSearchService,
            subscriptionService,
            eventService,
            pageService,
            apiDocumentationCleanupDomainService,
            topApiService,
            portalNotificationConfigService,
            alertService,
            apiQualityRuleRepository,
            scoringReportRepository,
            mediaService,
            propertiesService,
            apiNotificationService,
            tagsValidationService,
            apiAuthorizationService,
            groupService,
            apiCategoryService,
            removeApiFromApiProductsDomainService,
            removeApiFromSubscriptionFormDomainService,
            apiMetadataQueryService,
            new PropertyDomainService(dataEncryptor),
            apiLifecycleNotifier
        );
        var apiSearchService = new ApiSearchServiceImpl(
            apiRepository,
            apiMapper,
            genericApiMapper,
            primaryOwnerService,
            categoryService,
            searchEngineService,
            apiAuthorizationService,
            integrationRepository,
            apiMetadataQueryService
        );
        apiStateService = new ApiStateServiceImpl(
            apiSearchService,
            apiRepository,
            apiMapper,
            genericApiMapper,
            apiNotificationService,
            primaryOwnerService,
            auditService,
            eventService,
            eventLatestRepository,
            objectMapper,
            apiMetadataService,
            apiValidationService,
            planSearchService,
            apiConverter,
            synchronizationService,
            eventManager,
            searchEngineService,
            mock(io.gravitee.apim.core.deployment.service_provider.ApiDeploymentGate.class),
            apiLifecycleNotifier
        );
        //        when(virtualHostService.sanitizeAndValidate(any(), any())).thenAnswer(invocation -> invocation.getArgument(1));
        reset(searchEngineService);
        UserEntity admin = new UserEntity();
        admin.setId(USER_NAME);

        updateApiEntity = new UpdateApiEntity();
        updateApiEntity.setId(API_ID);
        updateApiEntity.setApiVersion("v1");
        updateApiEntity.setName(API_NAME);
        updateApiEntity.setDescription("Ma description");

        api = new Api();
        api.setId(API_ID);
        api.setEnvironmentId(GraviteeContext.getExecutionContext().getEnvironmentId());
        api.setDefinitionVersion(DefinitionVersion.V4);
        api.setType(ApiType.PROXY);

        updatedApi = new Api();
        updatedApi.setId(API_ID);
        updatedApi.setName(API_NAME);
        updatedApi.setEnvironmentId(GraviteeContext.getExecutionContext().getEnvironmentId());

        when(apiMetadataService.fetchMetadataForApi(any(ExecutionContext.class), any(ApiEntity.class))).thenAnswer(invocation ->
            invocation.getArgument(1)
        );
    }

    @Test
    public void should_cleanup_api_documentation_in_the_api_environment_before_deleting_the_api() throws TechnicalException {
        api.setEnvironmentId("api-environment");
        api.setLifecycleState(LifecycleState.STOPPED);
        when(apiRepository.findById(API_ID)).thenReturn(Optional.of(api));

        apiService.delete(GraviteeContext.getExecutionContext(), API_ID, false);

        var inOrder = inOrder(pageService, apiDocumentationCleanupDomainService, apiRepository);
        inOrder.verify(pageService).deleteAllByApi(GraviteeContext.getExecutionContext(), API_ID);
        inOrder.verify(apiDocumentationCleanupDomainService).cleanupForApi("api-environment", API_ID);
        inOrder.verify(apiRepository).delete(API_ID);
        verifyNoMoreInteractions(apiDocumentationCleanupDomainService);
    }

    @Test
    public void should_not_delete_the_api_when_documentation_cleanup_fails() throws TechnicalException {
        api.setEnvironmentId("api-environment");
        api.setLifecycleState(LifecycleState.STOPPED);
        when(apiRepository.findById(API_ID)).thenReturn(Optional.of(api));
        var failure = new TechnicalDomainException("Unable to delete API documentation");
        doThrow(failure).when(apiDocumentationCleanupDomainService).cleanupForApi("api-environment", API_ID);

        assertThatThrownBy(() -> apiService.delete(GraviteeContext.getExecutionContext(), API_ID, false)).isSameAs(failure);

        verify(apiRepository, never()).delete(anyString());
    }

    @Test
    public void should_not_cleanup_documentation_when_the_api_is_missing() throws TechnicalException {
        when(apiRepository.findById(API_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> apiService.delete(GraviteeContext.getExecutionContext(), API_ID, false)).isInstanceOf(
            ApiNotFoundException.class
        );

        verifyNoInteractions(apiDocumentationCleanupDomainService);
        verify(apiRepository, never()).delete(anyString());
    }

    @Test
    public void should_not_cleanup_documentation_when_the_api_is_running() throws TechnicalException {
        api.setLifecycleState(LifecycleState.STARTED);
        api.setOrigin(ORIGIN_MANAGEMENT);
        when(apiRepository.findById(API_ID)).thenReturn(Optional.of(api));

        assertThatThrownBy(() -> apiService.delete(GraviteeContext.getExecutionContext(), API_ID, false)).isInstanceOf(
            ApiRunningStateException.class
        );

        verifyNoInteractions(apiDocumentationCleanupDomainService);
        verify(apiRepository, never()).delete(anyString());
    }

    @Test
    public void should_not_cleanup_documentation_when_the_api_has_a_published_plan() throws TechnicalException {
        api.setLifecycleState(LifecycleState.STOPPED);
        when(apiRepository.findById(API_ID)).thenReturn(Optional.of(api));
        var plan = new PlanEntity();
        plan.setId(PLAN_ID);
        plan.setStatus(PlanStatus.PUBLISHED);
        when(planSearchService.findByApi(eq(GraviteeContext.getExecutionContext()), any(GenericApiEntity.class), eq(false))).thenReturn(
            singleton(plan)
        );

        assertThatThrownBy(() -> apiService.delete(GraviteeContext.getExecutionContext(), API_ID, false)).isInstanceOf(
            ApiNotDeletableException.class
        );

        verifyNoInteractions(apiDocumentationCleanupDomainService);
        verify(apiRepository, never()).delete(anyString());
    }

    @Test
    public void should_not_delete_because_running_state() throws TechnicalException {
        assertThrows(ApiRunningStateException.class, () -> {
            Api api = new Api();
            api.setId(API_ID);
            api.setLifecycleState(LifecycleState.STARTED);
            api.setOrigin(ORIGIN_MANAGEMENT);
            when(apiRepository.findById(API_ID)).thenReturn(Optional.of(api));

            apiService.delete(GraviteeContext.getExecutionContext(), API_ID, false);
        });
    }

    @Test
    void should_not_delete_an_edge_api() throws TechnicalException {
        // Given
        Api api = new Api();
        api.setId(API_ID);
        api.setLifecycleState(LifecycleState.STOPPED);
        api.setDefinitionVersion(DefinitionVersion.V4);
        api.setType(ApiType.EDGE);
        when(apiRepository.findById(API_ID)).thenReturn(Optional.of(api));

        // When / Then
        assertThrows(EdgeApiNotDeletableException.class, () -> apiService.delete(GraviteeContext.getExecutionContext(), API_ID, true));
        verify(apiRepository, never()).delete(anyString());
        verifyNoInteractions(planService);
    }

    @Test
    public void should_delete_with_no_plan() throws TechnicalException {
        Api api = new Api();
        api.setId(API_ID);
        api.setLifecycleState(LifecycleState.STOPPED);
        api.setDefinitionVersion(DefinitionVersion.V4);
        api.setType(ApiType.NATIVE);

        when(apiRepository.findById(API_ID)).thenReturn(Optional.of(api));

        apiService.delete(GraviteeContext.getExecutionContext(), API_ID, false);

        verify(membershipService, times(1)).deleteReference(GraviteeContext.getExecutionContext(), MembershipReferenceType.API, API_ID);
        verify(mediaService, times(1)).deleteAllByApi(API_ID);
        verify(apiMetadataService, times(1)).deleteAllByApi(eq(GraviteeContext.getExecutionContext()), eq(API_ID));
        verify(flowCrudService, times(1)).saveApiFlows(API_ID, null);
        verify(searchEngineService, times(1)).delete(
            eq(GraviteeContext.getExecutionContext()),
            argThat(indexableApi -> indexableApi instanceof GenericApiEntity && indexableApi.getId().equals(API_ID))
        );
        verify(removeApiFromApiProductsDomainService, times(1)).removeApiFromApiProducts(eq(API_ID), any(), any(), any());
        verify(alertService, times(1)).deleteAll(AlertReferenceType.API, API_ID);
    }

    @Test
    public void should_remove_api_from_all_api_products_when_deleting() throws TechnicalException {
        Api api = new Api();
        api.setId(API_ID);
        api.setLifecycleState(LifecycleState.STOPPED);
        api.setDefinitionVersion(DefinitionVersion.V4);
        api.setType(ApiType.NATIVE);

        when(apiRepository.findById(API_ID)).thenReturn(Optional.of(api));

        apiService.delete(GraviteeContext.getExecutionContext(), API_ID, false);

        verify(removeApiFromApiProductsDomainService, times(1)).removeApiFromApiProducts(eq(API_ID), any(), any(), any());
    }

    @Test
    public void should_remove_api_from_its_subscription_form_when_deleting() throws TechnicalException {
        Api api = new Api();
        api.setId(API_ID);
        api.setEnvironmentId("api-environment");
        api.setLifecycleState(LifecycleState.STOPPED);
        api.setDefinitionVersion(DefinitionVersion.V4);
        api.setType(ApiType.NATIVE);

        when(apiRepository.findById(API_ID)).thenReturn(Optional.of(api));

        apiService.delete(GraviteeContext.getExecutionContext(), API_ID, false);

        // Unmapped while the API still exists, so a failed unmapping leaves the deletion retryable.
        var inOrder = inOrder(removeApiFromSubscriptionFormDomainService, apiRepository);
        inOrder.verify(removeApiFromSubscriptionFormDomainService).removeApi("api-environment", API_ID);
        inOrder.verify(apiRepository).delete(API_ID);
    }

    @Test
    public void shouldNotDeleteBecausePublishedPlan() throws TechnicalException {
        assertThrows(ApiNotDeletableException.class, () -> {
            Api api = new Api();
            api.setId(API_ID);
            api.setLifecycleState(LifecycleState.STOPPED);

            when(apiRepository.findById(API_ID)).thenReturn(Optional.of(api));
            PlanEntity planEntity = new PlanEntity();
            planEntity.setId(PLAN_ID);
            planEntity.setStatus(PlanStatus.PUBLISHED);
            when(planSearchService.findByApi(eq(GraviteeContext.getExecutionContext()), any(GenericApiEntity.class), eq(false))).thenReturn(
                singleton(planEntity)
            );

            apiService.delete(GraviteeContext.getExecutionContext(), API_ID, false);
            verify(membershipService, times(1)).deleteReference(GraviteeContext.getExecutionContext(), MembershipReferenceType.API, API_ID);
        });
    }

    @Test
    public void shouldDeleteWithClosedPlan() throws TechnicalException {
        Api api = new Api();
        api.setId(API_ID);
        api.setLifecycleState(LifecycleState.STOPPED);

        when(apiRepository.findById(API_ID)).thenReturn(Optional.of(api));
        PlanEntity planEntity = new PlanEntity();
        planEntity.setId(PLAN_ID);
        planEntity.setStatus(PlanStatus.CLOSED);
        when(planSearchService.findByApi(eq(GraviteeContext.getExecutionContext()), any(GenericApiEntity.class), eq(false))).thenReturn(
            singleton(planEntity)
        );

        apiService.delete(GraviteeContext.getExecutionContext(), API_ID, false);

        verify(planService, times(1)).delete(GraviteeContext.getExecutionContext(), PLAN_ID);
        verify(membershipService, times(1)).deleteReference(GraviteeContext.getExecutionContext(), MembershipReferenceType.API, API_ID);
        verify(flowCrudService, times(1)).saveApiFlows(API_ID, null);
    }

    @Test
    public void shouldDeleteWithStatingPlanV4() throws TechnicalException {
        Api api = new Api();
        api.setId(API_ID);
        api.setLifecycleState(LifecycleState.STOPPED);

        when(apiRepository.findById(API_ID)).thenReturn(Optional.of(api));
        PlanEntity planEntity = new PlanEntity();
        planEntity.setId(PLAN_ID);
        planEntity.setStatus(PlanStatus.STAGING);
        when(planSearchService.findByApi(eq(GraviteeContext.getExecutionContext()), any(GenericApiEntity.class), eq(false))).thenReturn(
            singleton(planEntity)
        );

        apiService.delete(GraviteeContext.getExecutionContext(), API_ID, false);

        verify(planService, times(1)).delete(GraviteeContext.getExecutionContext(), PLAN_ID);
        verify(apiQualityRuleRepository, times(1)).deleteByApi(API_ID);
        verify(membershipService, times(1)).deleteReference(GraviteeContext.getExecutionContext(), MembershipReferenceType.API, API_ID);
        verify(mediaService, times(1)).deleteAllByApi(API_ID);
        verify(apiMetadataService, times(1)).deleteAllByApi(eq(GraviteeContext.getExecutionContext()), eq(API_ID));
        verify(flowCrudService, times(1)).saveApiFlows(API_ID, null);
    }

    @Test
    public void shouldDeleteWithStatingPlanV2() throws TechnicalException {
        Api api = new Api();
        api.setId(API_ID);
        api.setLifecycleState(LifecycleState.STOPPED);

        when(apiRepository.findById(API_ID)).thenReturn(Optional.of(api));
        io.gravitee.rest.api.model.PlanEntity planEntity = new io.gravitee.rest.api.model.PlanEntity();
        planEntity.setId(PLAN_ID);
        planEntity.setStatus(io.gravitee.rest.api.model.PlanStatus.STAGING);
        when(planSearchService.findByApi(eq(GraviteeContext.getExecutionContext()), any(GenericApiEntity.class), eq(false))).thenReturn(
            singleton(planEntity)
        );

        apiService.delete(GraviteeContext.getExecutionContext(), API_ID, false);

        verify(planService, times(1)).delete(GraviteeContext.getExecutionContext(), PLAN_ID);
        verify(apiQualityRuleRepository, times(1)).deleteByApi(API_ID);
        verify(membershipService, times(1)).deleteReference(GraviteeContext.getExecutionContext(), MembershipReferenceType.API, API_ID);
        verify(mediaService, times(1)).deleteAllByApi(API_ID);
        verify(apiMetadataService, times(1)).deleteAllByApi(eq(GraviteeContext.getExecutionContext()), eq(API_ID));
        verify(flowCrudService, times(1)).saveApiFlows(API_ID, null);
    }

    @Test
    public void shouldDeleteStoppedApiWithKubernetesOrigin() throws Exception {
        api.setOrigin(Api.ORIGIN_KUBERNETES);
        when(apiRepository.findById(API_ID)).thenReturn(Optional.of(api));

        apiService.delete(GraviteeContext.getExecutionContext(), API_ID, false);

        verify(apiRepository).findById(eq(API_ID));
        verify(apiRepository).delete(eq(API_ID));
        verify(pageService).deleteAllByApi(eq(GraviteeContext.getExecutionContext()), eq(API_ID));
        verify(apiDocumentationCleanupDomainService).cleanupForApi(api.getEnvironmentId(), API_ID);
        verify(topApiService).delete(eq(GraviteeContext.getExecutionContext()), eq(API_ID));
        verify(searchEngineService).delete(eq(GraviteeContext.getExecutionContext()), argThat(_api -> _api.getId().equals(API_ID)));
        verify(membershipService).deleteReference(eq(GraviteeContext.getExecutionContext()), eq(MembershipReferenceType.API), eq(API_ID));
        verify(genericNotificationConfigService).deleteReference(eq(NotificationReferenceType.API), eq(API_ID));
        verify(portalNotificationConfigService).deleteReference(eq(NotificationReferenceType.API), eq(API_ID));
        verify(apiQualityRuleRepository).deleteByApi(eq(API_ID));
        verify(mediaService).deleteAllByApi(eq(API_ID));
        verify(apiMetadataService).deleteAllByApi(eq(GraviteeContext.getExecutionContext()), eq(API_ID));
    }

    @Test
    public void shouldCloseAndDeletePlansForApiWithKubernetesOrigin() throws Exception {
        api.setOrigin(Api.ORIGIN_KUBERNETES);

        when(apiRepository.findById(API_ID)).thenReturn(Optional.of(api));

        final PlanEntity planEntity = new PlanEntity();
        planEntity.setId(PLAN_ID);
        planEntity.setStatus(PlanStatus.PUBLISHED);
        final PlanEntity closedPlan = new PlanEntity();
        closedPlan.setId(PLAN_ID);
        closedPlan.setStatus(PlanStatus.CLOSED);
        when(planSearchService.findByApi(eq(GraviteeContext.getExecutionContext()), any(GenericApiEntity.class), eq(false))).thenReturn(
            Collections.singleton(planEntity)
        );
        when(planService.close(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(closedPlan);

        apiService.delete(GraviteeContext.getExecutionContext(), API_ID, true);

        verify(planService).close(eq(GraviteeContext.getExecutionContext()), eq(PLAN_ID));
        verify(planService).delete(eq(GraviteeContext.getExecutionContext()), eq(PLAN_ID));
        verify(apiRepository).delete(eq(API_ID));
    }

    @Test
    void should_close_the_subscriptions_of_a_federated_api_before_its_plans_and_end_the_watch_once_it_is_deleted() throws Exception {
        var closure = mock(FederatedSubscriptionsClosureDomainService.class);
        ReflectionTestUtils.setField(apiService, "federatedSubscriptionsClosureDomainService", closure);
        api.setDefinitionVersion(DefinitionVersion.FEDERATED);
        when(apiRepository.findById(API_ID)).thenReturn(Optional.of(api));
        final PlanEntity planEntity = new PlanEntity();
        planEntity.setId(PLAN_ID);
        planEntity.setStatus(PlanStatus.PUBLISHED);
        when(planSearchService.findByApi(eq(GraviteeContext.getExecutionContext()), any(GenericApiEntity.class), eq(false))).thenReturn(
            Collections.singleton(planEntity)
        );
        SubscriptionEntity subscription = new SubscriptionEntity();
        subscription.setId(SUBSCRIPTION_ID);
        when(subscriptionService.findByApi(GraviteeContext.getExecutionContext(), API_ID)).thenReturn(Collections.singleton(subscription));
        var leftovers = List.of(io.gravitee.apim.core.subscription.model.SubscriptionEntity.builder().id(SUBSCRIPTION_ID).build());
        when(closure.leftovers(List.of(SUBSCRIPTION_ID))).thenReturn(leftovers);
        when(closure.closeAll(eq(List.of(SUBSCRIPTION_ID)), any())).thenReturn(new DeletionWarning(List.of("vpn-a"), true));

        var warning = apiService.delete(GraviteeContext.getExecutionContext(), API_ID, true, true);

        assertThat(warning).isEqualTo(
            new DeletionWarning(List.of("vpn-a"), true, List.of(new FederatedAccessRequest(SUBSCRIPTION_ID, null, null, false)))
        );

        InOrder inOrder = inOrder(closure, planService, subscriptionService, apiRepository);
        inOrder.verify(closure).checkLeftoversAcknowledged(List.of(SUBSCRIPTION_ID), true);
        inOrder.verify(closure).closeAll(eq(List.of(SUBSCRIPTION_ID)), any());
        inOrder.verify(closure).leftovers(List.of(SUBSCRIPTION_ID));
        inOrder.verify(planService).close(GraviteeContext.getExecutionContext(), PLAN_ID);
        inOrder.verify(subscriptionService).delete(GraviteeContext.getExecutionContext(), SUBSCRIPTION_ID);
        inOrder.verify(apiRepository).delete(API_ID);
        inOrder.verify(closure).endWatchedLeftovers(eq(leftovers), any());
    }

    @Test
    void should_keep_watching_the_leftovers_of_a_federated_api_whose_deletion_fails() throws Exception {
        var closure = mock(FederatedSubscriptionsClosureDomainService.class);
        ReflectionTestUtils.setField(apiService, "federatedSubscriptionsClosureDomainService", closure);
        api.setDefinitionVersion(DefinitionVersion.FEDERATED);
        when(apiRepository.findById(API_ID)).thenReturn(Optional.of(api));
        SubscriptionEntity subscription = new SubscriptionEntity();
        subscription.setId(SUBSCRIPTION_ID);
        when(subscriptionService.findByApi(GraviteeContext.getExecutionContext(), API_ID)).thenReturn(Collections.singleton(subscription));
        doThrow(new TechnicalException("API deletion failed")).when(apiRepository).delete(API_ID);

        assertThatThrownBy(() -> apiService.delete(GraviteeContext.getExecutionContext(), API_ID, true, true)).isInstanceOf(
            TechnicalManagementException.class
        );

        verify(apiRepository).delete(API_ID);
        verify(closure, never()).endWatchedLeftovers(any(), any());
    }

    @Test
    void should_delete_nothing_of_a_federated_api_when_its_leftovers_are_not_acknowledged() throws Exception {
        var closure = mock(FederatedSubscriptionsClosureDomainService.class);
        ReflectionTestUtils.setField(apiService, "federatedSubscriptionsClosureDomainService", closure);
        api.setDefinitionVersion(DefinitionVersion.FEDERATED);
        when(apiRepository.findById(API_ID)).thenReturn(Optional.of(api));
        SubscriptionEntity subscription = new SubscriptionEntity();
        subscription.setId(SUBSCRIPTION_ID);
        when(subscriptionService.findByApi(GraviteeContext.getExecutionContext(), API_ID)).thenReturn(Collections.singleton(subscription));
        doThrow(new ValidationDomainException("Access at the provider may remain"))
            .when(closure)
            .checkLeftoversAcknowledged(List.of(SUBSCRIPTION_ID), false);

        assertThatThrownBy(() -> apiService.delete(GraviteeContext.getExecutionContext(), API_ID, true)).isInstanceOf(
            ValidationDomainException.class
        );

        verify(closure, never()).closeAll(any(), any());
        verify(planService, never()).close(any(), any());
        verify(subscriptionService, never()).delete(any(), any());
        verify(apiRepository, never()).delete(any());
    }

    @Test
    void should_not_involve_the_federated_closure_for_a_non_federated_api() throws Exception {
        var closure = mock(FederatedSubscriptionsClosureDomainService.class);
        ReflectionTestUtils.setField(apiService, "federatedSubscriptionsClosureDomainService", closure);
        when(apiRepository.findById(API_ID)).thenReturn(Optional.of(api));

        apiService.delete(GraviteeContext.getExecutionContext(), API_ID, false);

        verifyNoInteractions(closure);
        verify(apiRepository).delete(API_ID);
    }

    @Test
    public void shouldDeleteSubscriptionsAndApiWithKubernetesOrigin() throws Exception {
        api.setOrigin(Api.ORIGIN_KUBERNETES);
        when(apiRepository.findById(API_ID)).thenReturn(Optional.of(api));

        SubscriptionEntity subscription = new SubscriptionEntity();
        subscription.setId(SUBSCRIPTION_ID);
        when(subscriptionService.findByApi(GraviteeContext.getExecutionContext(), API_ID)).thenReturn(Collections.singleton(subscription));

        apiService.delete(GraviteeContext.getExecutionContext(), API_ID, false);

        verify(subscriptionService).findByApi(eq(GraviteeContext.getExecutionContext()), eq(API_ID));
        verify(subscriptionService).delete(eq(GraviteeContext.getExecutionContext()), eq(SUBSCRIPTION_ID));
        verify(apiRepository).delete(eq(API_ID));
    }

    @Test
    public void shouldDeleteAndWriteEvent() throws Exception {
        when(apiRepository.findById(API_ID)).thenReturn(Optional.of(api));

        SubscriptionEntity subscription = new SubscriptionEntity();
        subscription.setId(SUBSCRIPTION_ID);
        when(subscriptionService.findByApi(GraviteeContext.getExecutionContext(), API_ID)).thenReturn(Collections.singleton(subscription));

        apiService.delete(GraviteeContext.getExecutionContext(), API_ID, false);

        verify(eventService, times(1)).createApiEvent(
            any(ExecutionContext.class),
            anySet(),
            anyString(),
            eq(EventType.UNPUBLISH_API),
            eq(API_ID),
            anyMap()
        );
    }

    @Test
    public void shouldDeleteAndWriteEventWhenSyncedFromKubernetesButPublishedToGateways() throws Exception {
        api.setSyncFrom(Api.ORIGIN_KUBERNETES);
        when(apiRepository.findById(API_ID)).thenReturn(Optional.of(api));
        when(eventService.isApiPublishedToGateways(API_ID)).thenReturn(true);

        apiService.delete(GraviteeContext.getExecutionContext(), API_ID, false);

        InOrder inOrder = inOrder(eventService);
        inOrder.verify(eventService).isApiPublishedToGateways(API_ID);
        inOrder.verify(eventService).deleteApiEvents(API_ID);
        inOrder
            .verify(eventService)
            .createApiEvent(any(ExecutionContext.class), anySet(), anyString(), eq(EventType.UNPUBLISH_API), eq(API_ID), anyMap());
    }

    @Test
    public void shouldDeleteWithoutWritingEventWhenSyncedFromKubernetes() throws Exception {
        api.setSyncFrom(Api.ORIGIN_KUBERNETES);
        when(apiRepository.findById(API_ID)).thenReturn(Optional.of(api));

        SubscriptionEntity subscription = new SubscriptionEntity();
        subscription.setId(SUBSCRIPTION_ID);
        when(subscriptionService.findByApi(GraviteeContext.getExecutionContext(), API_ID)).thenReturn(Collections.singleton(subscription));

        apiService.delete(GraviteeContext.getExecutionContext(), API_ID, false);

        verify(eventService, never()).createApiEvent(
            any(ExecutionContext.class),
            anySet(),
            anyString(),
            eq(EventType.UNPUBLISH_API),
            eq(API_ID),
            anyMap()
        );
    }

    @Test
    public void should_not_mark_the_deletion_audit_when_the_api_held_an_encrypted_property() throws Exception {
        givenStoredProperties(List.of(new Property("secret-key", "ciphertext", true, false)));
        when(apiRepository.findById(API_ID)).thenReturn(Optional.of(api));

        apiService.delete(GraviteeContext.getExecutionContext(), API_ID, false);

        verify(auditService).createApiAuditLog(
            eq(GraviteeContext.getExecutionContext()),
            argThat(data -> data.getEvent().equals(API_DELETED) && !data.getProperties().containsKey(ENCRYPTED)),
            eq(API_ID)
        );
    }

    @Test
    public void shouldDeleteScoringReport() throws Exception {
        when(apiRepository.findById(API_ID)).thenReturn(Optional.of(api));

        apiService.delete(GraviteeContext.getExecutionContext(), API_ID, false);

        verify(scoringReportRepository).deleteByApi(eq(API_ID));
        verify(apiRepository).delete(eq(API_ID));
    }

    @Test
    void should_notify_the_deletion_of_the_api_once_with_the_caller_just_before_deleting_it() throws Exception {
        // Given
        api.setLifecycleState(LifecycleState.STOPPED);
        when(apiRepository.findById(API_ID)).thenReturn(Optional.of(api));
        var user = new UserDetails(USER_NAME, "", Collections.emptyList());
        user.setSource("memory");
        user.setSourceId("source-id");
        SecurityContextHolder.setContext(
            new SecurityContextImpl(UsernamePasswordAuthenticationToken.authenticated(user, "", Collections.emptyList()))
        );

        try {
            // When
            apiService.delete(new ExecutionContext("organization-1", "environment-1"), API_ID, false);
        } finally {
            SecurityContextHolder.clearContext();
        }

        // Then
        var inOrder = inOrder(removeApiFromSubscriptionFormDomainService, apiLifecycleNotifier, apiRepository);
        inOrder.verify(removeApiFromSubscriptionFormDomainService).removeApi(api.getEnvironmentId(), API_ID);
        inOrder
            .verify(apiLifecycleNotifier)
            .onApiDeleted(
                API_ID,
                AuditInfo.builder()
                    .organizationId("organization-1")
                    .environmentId("environment-1")
                    .actor(AuditActor.builder().userId(USER_NAME).userSource("memory").userSourceId("source-id").build())
                    .build()
            );
        inOrder.verify(apiRepository).delete(API_ID);
        verifyNoMoreInteractions(apiLifecycleNotifier);
    }

    @Test
    void should_not_delete_the_api_when_a_lifecycle_listener_fails() throws Exception {
        // Given
        api.setLifecycleState(LifecycleState.STOPPED);
        when(apiRepository.findById(API_ID)).thenReturn(Optional.of(api));
        var failure = new TechnicalDomainException("Failed to delete the live sessions of API " + API_ID);
        doThrow(failure).when(apiLifecycleNotifier).onApiDeleted(eq(API_ID), any());

        // When
        var throwable = catchThrowable(() -> apiService.delete(GraviteeContext.getExecutionContext(), API_ID, false));

        // Then
        assertThat(throwable).isSameAs(failure);
        verify(apiRepository, never()).delete(anyString());
    }

    /*
    Create by import tests
     */
    @Test
    public void should_not_expose_property_values_when_the_import_creation_fails() throws TechnicalException {
        ApiEntity apiEntity = fakeApiEntityV4();
        apiEntity.setProperties(List.of(new Property("plain-key", "super-secret-value", false, false)));
        ExecutionContext executionContext = GraviteeContext.getExecutionContext();
        doReturn(Optional.empty()).when(apiRepository).findById(anyString());
        doReturn(apiEntity.getPrimaryOwner())
            .when(primaryOwnerService)
            .getPrimaryOwner(executionContext, USER_NAME, apiEntity.getPrimaryOwner());
        doReturn(emptySet()).when(groupService).findByEvent(GraviteeContext.getCurrentEnvironment(), GroupEvent.API_CREATE);
        doReturn(false).when(parameterService).findAsBoolean(executionContext, Key.API_REVIEW_ENABLED, ParameterReferenceType.ENVIRONMENT);
        doThrow(new TechnicalException("repository unavailable")).when(apiRepository).create(any());
        Appender<ILoggingEvent> appender = mock(Appender.class);
        Logger logger = (Logger) LoggerFactory.getLogger(ApiServiceImpl.class);
        logger.addAppender(appender);
        try {
            assertThatThrownBy(() -> apiService.createWithImport(executionContext, apiEntity, USER_NAME))
                .isInstanceOf(TechnicalManagementException.class)
                .hasMessageNotContaining("super-secret-value");
            verify(appender, atLeastOnce()).doAppend(any());
            verify(appender, never()).doAppend(argThat(event -> event.getFormattedMessage().contains("super-secret-value")));
        } finally {
            logger.detachAppender(appender);
        }
    }

    @Test
    public void should_mark_the_creation_audit_when_an_imported_api_holds_an_encrypted_property() throws TechnicalException {
        ApiEntity apiEntity = fakeApiEntityV4();
        apiEntity.setProperties(List.of(new Property("secret-key", "ciphertext", true, false)));
        ExecutionContext executionContext = GraviteeContext.getExecutionContext();
        doReturn(Optional.empty()).when(apiRepository).findById(anyString());
        doReturn(apiEntity.getPrimaryOwner())
            .when(primaryOwnerService)
            .getPrimaryOwner(executionContext, USER_NAME, apiEntity.getPrimaryOwner());
        doReturn(emptySet()).when(groupService).findByEvent(GraviteeContext.getCurrentEnvironment(), GroupEvent.API_CREATE);
        doReturn(new ApiEntity()).when(apiMetadataService).fetchMetadataForApi(any(), any());
        doReturn(false).when(parameterService).findAsBoolean(executionContext, Key.API_REVIEW_ENABLED, ParameterReferenceType.ENVIRONMENT);
        Api createdApi = new Api();
        createdApi.setId(API_ID);
        createdApi.setCreatedAt(new Date());
        doReturn(createdApi).when(apiRepository).create(any());

        apiService.createWithImport(executionContext, apiEntity, USER_NAME);

        verify(auditService).createApiAuditLog(
            eq(executionContext),
            argThat(data -> data.getEvent().equals(API_CREATED) && "true".equals(data.getProperties().get(ENCRYPTED))),
            eq(API_ID)
        );
    }

    @Test
    public void shouldCreateFromImportWhenDefaultAlertsCannotBeCreated() throws TechnicalException {
        ApiEntity apiEntity = fakeApiEntityV4();
        ExecutionContext executionContext = GraviteeContext.getExecutionContext();
        doReturn(Optional.empty()).when(apiRepository).findById(anyString());
        doReturn(apiEntity.getPrimaryOwner())
            .when(primaryOwnerService)
            .getPrimaryOwner(executionContext, USER_NAME, apiEntity.getPrimaryOwner());
        doReturn(emptySet()).when(groupService).findByEvent(GraviteeContext.getCurrentEnvironment(), GroupEvent.API_CREATE);
        doReturn(new ApiEntity()).when(apiMetadataService).fetchMetadataForApi(any(), any());
        doReturn(false).when(parameterService).findAsBoolean(executionContext, Key.API_REVIEW_ENABLED, ParameterReferenceType.ENVIRONMENT);
        doThrow(new NullPointerException()).when(alertService).createDefaults(executionContext, AlertReferenceType.API, API_ID);

        Api createdApi = new Api();
        createdApi.setId(API_ID);
        createdApi.setCreatedAt(new Date());
        doReturn(createdApi).when(apiRepository).create(any());
        var result = apiService.createWithImport(executionContext, apiEntity, USER_NAME);

        assertThat(result).isNotNull();
        verify(searchEngineService).index(eq(executionContext), any(), eq(false));
    }

    @Test
    public void shouldCreateFromImport() throws TechnicalException {
        ApiEntity apiEntity = fakeApiEntityV4();
        ExecutionContext executionContext = GraviteeContext.getExecutionContext();
        doReturn(Optional.empty()).when(apiRepository).findById(anyString());
        doReturn(apiEntity.getPrimaryOwner())
            .when(primaryOwnerService)
            .getPrimaryOwner(executionContext, USER_NAME, apiEntity.getPrimaryOwner());
        doReturn(emptySet()).when(groupService).findByEvent(GraviteeContext.getCurrentEnvironment(), GroupEvent.API_CREATE);
        doReturn(new ApiEntity()).when(apiMetadataService).fetchMetadataForApi(any(), any());
        doReturn(false).when(parameterService).findAsBoolean(executionContext, Key.API_REVIEW_ENABLED, ParameterReferenceType.ENVIRONMENT);

        Api createdApi = new Api();
        createdApi.setId(API_ID);
        createdApi.setCreatedAt(new Date());
        doReturn(createdApi).when(apiRepository).create(any());
        var result = apiService.createWithImport(executionContext, apiEntity, USER_NAME);

        assertThat(result).isNotNull();
        assertThat(result.getId()).isNotEmpty();

        verify(alertService).createDefaults(executionContext, AlertReferenceType.API, API_ID);
        verify(primaryOwnerService).getPrimaryOwner(executionContext, USER_NAME, apiEntity.getPrimaryOwner());
        verify(apiValidationService).validateAndSanitizeImportApiForCreation(executionContext, apiEntity, apiEntity.getPrimaryOwner());

        ArgumentCaptor<Api> repositoryApiCaptor = ArgumentCaptor.forClass(Api.class);
        verify(apiRepository).create(repositoryApiCaptor.capture());

        testRepositoryApi(repositoryApiCaptor.getValue());

        verify(auditService).createApiAuditLog(
            eq(executionContext),
            argThat(
                auditLogData ->
                    auditLogData.getProperties().isEmpty() &&
                    auditLogData.getEvent().equals(API_CREATED) &&
                    auditLogData.getOldValue() == null &&
                    auditLogData.getNewValue() instanceof Api
            ),
            eq(API_ID)
        );
        verify(membershipService).addRoleToMemberOnReference(
            GraviteeContext.getExecutionContext(),
            new MembershipService.MembershipReference(MembershipReferenceType.API, API_ID),
            new MembershipService.MembershipMember(USER_NAME, null, MembershipMemberType.USER),
            new MembershipService.MembershipRole(RoleScope.API, SystemRole.PRIMARY_OWNER.name())
        );
        verify(genericNotificationConfigService).create(
            argThat(notifConfig -> notifConfig.getNotifier().equals(NotifierServiceImpl.DEFAULT_EMAIL_NOTIFIER_ID))
        );
        verify(apiMetadataService).create(
            eq(GraviteeContext.getExecutionContext()),
            argThat(
                newApiMetadataEntity ->
                    newApiMetadataEntity.getFormat().equals(MetadataFormat.MAIL) &&
                    newApiMetadataEntity.getName().equals(MetadataService.METADATA_EMAIL_SUPPORT_KEY)
            )
        );
        verify(flowCrudService).saveApiFlows(API_ID, apiEntity.getFlows());
        verify(apiMetadataService).fetchMetadataForApi(eq(executionContext), any(ApiEntity.class));
        verify(searchEngineService).index(eq(executionContext), any(GenericApiEntity.class), eq(false));

        assertNull(apiEntity.getAllowedInApiProducts());
    }

    @Test
    public void should_not_set_allowedInApiProducts_for_non_proxy_v4_imports() throws TechnicalException {
        ApiEntity apiEntity = fakeApiEntityV4();
        apiEntity.setType(ApiType.MESSAGE);
        ExecutionContext executionContext = GraviteeContext.getExecutionContext();
        doReturn(Optional.empty()).when(apiRepository).findById(anyString());
        doReturn(apiEntity.getPrimaryOwner())
            .when(primaryOwnerService)
            .getPrimaryOwner(executionContext, USER_NAME, apiEntity.getPrimaryOwner());
        doReturn(emptySet()).when(groupService).findByEvent(GraviteeContext.getCurrentEnvironment(), GroupEvent.API_CREATE);
        doReturn(new ApiEntity()).when(apiMetadataService).fetchMetadataForApi(any(), any());
        doReturn(false).when(parameterService).findAsBoolean(executionContext, Key.API_REVIEW_ENABLED, ParameterReferenceType.ENVIRONMENT);

        Api createdApi = new Api();
        createdApi.setId(API_ID);
        createdApi.setCreatedAt(new Date());
        doReturn(createdApi).when(apiRepository).create(any());

        apiService.createWithImport(executionContext, apiEntity, USER_NAME);

        // For non‑PROXY V4 APIs, allowedInApiProducts should be cleared (null)
        assertNull(apiEntity.getAllowedInApiProducts());
    }

    @Test
    public void should_respect_explicit_allowedInApiProducts_true_on_import() throws TechnicalException {
        ApiEntity apiEntity = fakeApiEntityV4();
        apiEntity.setAllowedInApiProducts(true);
        ExecutionContext executionContext = GraviteeContext.getExecutionContext();
        doReturn(Optional.empty()).when(apiRepository).findById(anyString());
        doReturn(apiEntity.getPrimaryOwner())
            .when(primaryOwnerService)
            .getPrimaryOwner(executionContext, USER_NAME, apiEntity.getPrimaryOwner());
        doReturn(emptySet()).when(groupService).findByEvent(GraviteeContext.getCurrentEnvironment(), GroupEvent.API_CREATE);
        doReturn(new ApiEntity()).when(apiMetadataService).fetchMetadataForApi(any(), any());
        doReturn(false).when(parameterService).findAsBoolean(executionContext, Key.API_REVIEW_ENABLED, ParameterReferenceType.ENVIRONMENT);

        Api createdApi = new Api();
        createdApi.setId(API_ID);
        createdApi.setCreatedAt(new Date());
        doReturn(createdApi).when(apiRepository).create(any());

        apiService.createWithImport(executionContext, apiEntity, USER_NAME);

        // When explicitly set to true on import, it must be respected (not overwritten with default false)
        assertTrue(Boolean.TRUE.equals(apiEntity.getAllowedInApiProducts()));
    }

    private void testRepositoryApi(Api api) {
        assertNotNull(api.getId());
        assertFalse(api.getId().isEmpty());
        assertEquals(GraviteeContext.getCurrentEnvironment(), api.getEnvironmentId());
        assertNotNull(api.getCreatedAt());
        assertEquals(api.getCreatedAt(), api.getUpdatedAt());
        assertEquals(ApiLifecycleState.CREATED, api.getApiLifecycleState());
        assertEquals(LifecycleState.STOPPED, api.getLifecycleState());
        assertEquals(io.gravitee.repository.management.model.Visibility.PUBLIC, api.getVisibility());
        assertNull(api.getGroups());
        assertNotNull(api.getDefinition());
        assertTrue(api.getDefinition().contains("id"));
    }

    /*
    Update tests
     */
    @Test
    public void shouldUpdate() throws TechnicalException {
        prepareUpdate();

        final ApiEntity apiEntity = apiService.update(GraviteeContext.getExecutionContext(), API_ID, updateApiEntity, USER_NAME);

        assertNotNull(apiEntity);
        assertEquals(API_NAME, apiEntity.getName());
        verify(searchEngineService, times(1)).index(eq(GraviteeContext.getExecutionContext()), any(), eq(false));
    }

    @Test
    public void should_preserve_hrid_when_update_entity_does_not_provide_one() throws TechnicalException {
        prepareUpdate();
        api.setHrid("api-hrid");
        updateApiEntity.setHrid(null);

        apiService.update(GraviteeContext.getExecutionContext(), API_ID, updateApiEntity, USER_NAME);

        verify(apiRepository).update(argThat(updated -> "api-hrid".equals(updated.getHrid())));
    }

    @Test
    public void should_keep_the_stored_internal_flow_on_update() throws Exception {
        prepareUpdate();
        var internalFlow = Flow.builder()
            .name("internal")
            .request(List.of(Step.builder().policy("guardrail-run").configuration("{\"guardrailId\":\"guardrail-id\"}").build()))
            .build();
        io.gravitee.definition.model.v4.Api storedDefinition = new io.gravitee.definition.model.v4.Api();
        storedDefinition.setId(API_ID);
        storedDefinition.setInternalFlow(internalFlow);
        api.setDefinition(objectMapper.writeValueAsString(storedDefinition));

        apiService.update(GraviteeContext.getExecutionContext(), API_ID, updateApiEntity, USER_NAME);

        ArgumentCaptor<Api> repositoryApiCaptor = ArgumentCaptor.forClass(Api.class);
        verify(apiRepository).update(repositoryApiCaptor.capture());
        var updatedDefinition = objectMapper.readValue(
            repositoryApiCaptor.getValue().getDefinition(),
            io.gravitee.definition.model.v4.Api.class
        );
        assertThat(updatedDefinition.getInternalFlow()).isEqualTo(internalFlow);
    }

    @Test
    public void should_use_hrid_from_update_entity_when_provided() throws TechnicalException {
        prepareUpdate();
        api.setHrid("old-hrid");
        updateApiEntity.setHrid("new-hrid");

        apiService.update(GraviteeContext.getExecutionContext(), API_ID, updateApiEntity, USER_NAME);

        verify(apiRepository).update(argThat(updated -> "new-hrid".equals(updated.getHrid())));
    }

    @Test
    public void shouldUpdatePlans() throws TechnicalException {
        prepareUpdate();

        PlanEntity plan1 = new PlanEntity();
        plan1.setId("plan1");
        PlanEntity plan2 = new PlanEntity();
        plan2.setId("plan2");
        updateApiEntity.setPlans(Set.of(plan1, plan2));

        apiService.update(GraviteeContext.getExecutionContext(), API_ID, updateApiEntity, USER_NAME);

        verify(planService, times(1)).createOrUpdatePlan(any(), same(plan1));
        verify(planService, times(1)).createOrUpdatePlan(any(), same(plan2));
    }

    @Test
    public void shouldUpdateAndRemovedGroupsAreNotPartOfNotificationAnymore() throws TechnicalException {
        prepareUpdate();

        api.setGroups(Set.of("group1", "group2"));
        updateApiEntity.setGroups(Set.of("group1"));

        final ApiEntity apiEntity = apiService.update(GraviteeContext.getExecutionContext(), API_ID, updateApiEntity, USER_NAME);

        assertNotNull(apiEntity);
        verify(portalNotificationConfigService, times(1)).removeGroupIds(any(), eq(Set.of("group2")));
    }

    @Test
    public void shouldUpdateAndAddGroup() throws TechnicalException {
        prepareUpdate();

        api.setGroups(null);
        updateApiEntity.setGroups(Set.of("group1"));

        final ApiEntity apiEntity = apiService.update(GraviteeContext.getExecutionContext(), API_ID, updateApiEntity, USER_NAME);

        assertNotNull(apiEntity);
        verify(portalNotificationConfigService, never()).removeGroupIds(any(), any());
    }

    @Test
    public void shouldUpdateFlows() throws TechnicalException {
        prepareUpdate();

        List<Flow> apiFlows = List.of(mock(Flow.class), mock(Flow.class));
        updateApiEntity.setFlows(apiFlows);

        apiService.update(GraviteeContext.getExecutionContext(), API_ID, updateApiEntity, USER_NAME);

        verify(flowCrudService, times(1)).saveApiFlows(API_ID, apiFlows);
    }

    @Test
    public void shouldNotUpdateBecauseNotFound() throws TechnicalException {
        assertThrows(ApiNotFoundException.class, () -> {
            prepareUpdate();

            when(apiRepository.findById(API_ID)).thenReturn(Optional.empty());

            apiService.update(GraviteeContext.getExecutionContext(), API_ID, updateApiEntity, USER_NAME);
        });
    }

    @Test
    public void shouldNotUpdateBecauseTechnicalException() throws TechnicalException {
        assertThrows(TechnicalManagementException.class, () -> {
            prepareUpdate();

            when(apiRepository.update(any())).thenThrow(TechnicalException.class);

            apiService.update(GraviteeContext.getExecutionContext(), API_ID, updateApiEntity, USER_NAME);
        });
    }

    @Test
    public void shouldNotUpdateBecauseValidationException() throws TechnicalException {
        assertThrows(EndpointNameInvalidException.class, () -> {
            prepareUpdate();
            doThrow(EndpointNameInvalidException.class).when(apiValidationService).validateAndSanitizeUpdateApi(any(), any(), any(), any());

            apiService.update(GraviteeContext.getExecutionContext(), API_ID, updateApiEntity, USER_NAME);
        });
    }

    @Test
    public void shouldNotDuplicateLabels() throws TechnicalException {
        prepareUpdate();
        updateApiEntity.setLabels(asList("label1", "label1"));

        final ApiEntity apiEntity = apiService.update(GraviteeContext.getExecutionContext(), API_ID, updateApiEntity, USER_NAME);
        verify(apiRepository).update(argThat(api -> api.getLabels().size() == 1));
        assertNotNull(apiEntity);
        verify(searchEngineService, times(1)).index(eq(GraviteeContext.getExecutionContext()), any(), eq(false));
    }

    @Test
    public void shouldPreserveStoredLabelsOrderWhenUpdateLabelsAreNull() throws TechnicalException {
        prepareUpdate();
        api.setLabels(asList("z-label", "a-label", "m-label"));
        updateApiEntity.setLabels(null);

        final ApiEntity apiEntity = apiService.update(GraviteeContext.getExecutionContext(), API_ID, updateApiEntity, USER_NAME);

        ArgumentCaptor<Api> repositoryApiCaptor = ArgumentCaptor.forClass(Api.class);
        verify(apiRepository).update(repositoryApiCaptor.capture());
        assertThat(repositoryApiCaptor.getValue().getLabels()).isEqualTo(asList("z-label", "a-label", "m-label"));
        assertNotNull(apiEntity);
    }

    @Test
    public void update_shouldNotChangeImages() throws TechnicalException {
        prepareUpdate();
        updateApiEntity.setLabels(asList("label1", "label1"));

        final ApiEntity apiEntity = apiService.update(GraviteeContext.getExecutionContext(), API_ID, updateApiEntity, USER_NAME);
        verify(apiRepository).update(
            argThat(updateArg -> {
                // Update should not change images, as there is a dedicated resource for that
                assertThat(updateArg.getPicture()).isEqualTo(api.getPicture());
                assertThat(updateArg.getBackground()).isEqualTo(api.getBackground());
                return true;
            })
        );
        assertNotNull(apiEntity);
        verify(searchEngineService, times(1)).index(eq(GraviteeContext.getExecutionContext()), any(), eq(false));
    }

    @Test
    public void shouldNotUpdate_NewPlanNotAllowed() throws TechnicalException {
        assertThrows(InvalidDataException.class, () -> {
            prepareUpdate();
            PlanEntity updatedPlan = new PlanEntity();
            updatedPlan.setName("Plan Malicious");
            updatedPlan.setStatus(PlanStatus.PUBLISHED);
            updateApiEntity.setPlans(Set.of(updatedPlan));

            ApiEntity apiEntity = apiService.update(GraviteeContext.getExecutionContext(), API_ID, updateApiEntity, true, USER_NAME);
            verify(apiNotificationService, times(1)).triggerUpdateNotification(eq(GraviteeContext.getExecutionContext()), eq(apiEntity));
        });
    }

    @Test
    public void shouldNotUpdate_PlanClosed() throws TechnicalException {
        assertThrows(InvalidDataException.class, () -> {
            prepareUpdate();

            PlanEntity updatedPlan = new PlanEntity();
            updatedPlan.setId("MALICIOUS");
            updatedPlan.setName("Plan Malicious");
            updatedPlan.setStatus(PlanStatus.PUBLISHED);
            updateApiEntity.setPlans(Set.of(updatedPlan));

            PlanEntity originalPlan = new PlanEntity();
            originalPlan.setId("MALICIOUS");
            originalPlan.setStatus(PlanStatus.CLOSED);
            when(planService.findByApi(any(), eq(API_ID))).thenReturn(Set.of(originalPlan));

            ApiEntity apiEntity = apiService.update(GraviteeContext.getExecutionContext(), API_ID, updateApiEntity, true, USER_NAME);
            verify(apiNotificationService, times(1)).triggerUpdateNotification(eq(GraviteeContext.getExecutionContext()), eq(apiEntity));
        });
    }

    @Test
    public void shouldUpdate_PlanStatusNotChanged() throws TechnicalException {
        prepareUpdate();

        PlanEntity updatedPlan = new PlanEntity();
        updatedPlan.setId("MALICIOUS");
        updatedPlan.setName("Plan Malicious");
        updatedPlan.setStatus(PlanStatus.CLOSED);
        updateApiEntity.setPlans(Set.of(updatedPlan));

        PlanEntity originalPlan = new PlanEntity();
        originalPlan.setId("MALICIOUS");
        originalPlan.setStatus(PlanStatus.CLOSED);
        when(planService.findByApi(any(), eq(API_ID))).thenReturn(Set.of(originalPlan));

        ApiEntity apiEntity = apiService.update(GraviteeContext.getExecutionContext(), API_ID, updateApiEntity, true, USER_NAME);
        verify(apiNotificationService, times(1)).triggerUpdateNotification(eq(GraviteeContext.getExecutionContext()), eq(apiEntity));
    }

    @Test
    public void should_not_update_when_an_encrypted_property_is_made_plain() throws Exception {
        prepareUpdate();
        givenStoredProperties(List.of(new Property("secret-key", "encrypted-value", true, false)));
        updateApiEntity.setProperties(List.of(new PropertyEntity("secret-key", "plain-value", false, false)));

        assertThrows(ApiPropertyEncryptedToPlainException.class, () ->
            apiService.update(GraviteeContext.getExecutionContext(), API_ID, updateApiEntity, USER_NAME)
        );
        verify(apiRepository, never()).update(any());
        verify(auditService, never()).createApiAuditLog(any(), any(), any());
    }

    @Test
    public void should_not_update_when_a_changed_plaintext_is_flagged_encrypted() throws Exception {
        prepareUpdate();
        givenStoredProperties(List.of(new Property("secret-key", "encrypted-value", true, false)));
        when(dataEncryptor.decrypt("plain-value")).thenThrow(new GeneralSecurityException("bad padding"));
        updateApiEntity.setProperties(List.of(new PropertyEntity("secret-key", "plain-value", false, true)));

        assertThrows(ApiPropertyNotCiphertextException.class, () ->
            apiService.update(GraviteeContext.getExecutionContext(), API_ID, updateApiEntity, USER_NAME)
        );
        verify(apiRepository, never()).update(any());
    }

    @Test
    public void should_update_when_an_encrypted_dynamic_property_is_echoed_back() throws Exception {
        prepareUpdate();
        givenStoredProperties(List.of(new Property("secret-key", "encrypted-value", true, true)));
        when(propertiesService.encryptProperties(any(), any())).thenAnswer(invocation -> invocation.getArgument(1));
        updateApiEntity.setProperties(List.of(new PropertyEntity("secret-key", "encrypted-value", false, true, true)));

        assertDoesNotThrow(() -> apiService.update(GraviteeContext.getExecutionContext(), API_ID, updateApiEntity, USER_NAME));
        verify(dataEncryptor, never()).decrypt(anyString());
    }

    @Test
    public void should_mark_the_update_audit_and_keep_plaintext_out_when_an_encrypted_value_is_renewed() throws Exception {
        prepareUpdate();
        givenStoredProperties(List.of(new Property("secret-key", "old-ciphertext", true, false)));
        when(propertiesService.encryptProperties(any(), any())).thenReturn(
            List.of(new PropertyEntity("secret-key", "new-ciphertext", true, true))
        );
        updateApiEntity.setProperties(List.of(new PropertyEntity("secret-key", "new-plaintext", true, false)));

        apiService.update(GraviteeContext.getExecutionContext(), API_ID, updateApiEntity, USER_NAME);

        verify(apiRepository).update(
            argThat(
                persisted -> persisted.getDefinition().contains("new-ciphertext") && !persisted.getDefinition().contains("new-plaintext")
            )
        );
        verify(auditService).createApiAuditLog(
            eq(GraviteeContext.getExecutionContext()),
            argThat(data -> data.getEvent().equals(API_UPDATED) && "true".equals(data.getProperties().get(ENCRYPTED))),
            eq(API_ID)
        );
    }

    @Test
    public void should_not_mark_the_update_audit_when_no_property_is_encrypted() throws Exception {
        prepareUpdate();
        givenStoredProperties(List.of(new Property("plain-key", "v1", false, false)));
        when(propertiesService.encryptProperties(any(), any())).thenAnswer(invocation -> invocation.getArgument(1));
        updateApiEntity.setProperties(List.of(new PropertyEntity("plain-key", "v2", false, false)));

        apiService.update(GraviteeContext.getExecutionContext(), API_ID, updateApiEntity, USER_NAME);

        verify(auditService).createApiAuditLog(
            eq(GraviteeContext.getExecutionContext()),
            argThat(data -> data.getEvent().equals(API_UPDATED) && !data.getProperties().containsKey(ENCRYPTED)),
            eq(API_ID)
        );
    }

    @Test
    public void should_not_mark_the_update_audit_when_a_plain_property_is_added_beside_an_unchanged_encrypted_one() throws Exception {
        prepareUpdate();
        givenStoredProperties(List.of(new Property("secret-key", "ciphertext", true, false)));
        when(propertiesService.encryptProperties(any(), any())).thenAnswer(invocation -> invocation.getArgument(1));
        updateApiEntity.setProperties(
            List.of(new PropertyEntity("secret-key", "ciphertext", false, true), new PropertyEntity("plain-c", "plain-c", false, false))
        );

        apiService.update(GraviteeContext.getExecutionContext(), API_ID, updateApiEntity, USER_NAME);

        verify(auditService).createApiAuditLog(
            eq(GraviteeContext.getExecutionContext()),
            argThat(data -> data.getEvent().equals(API_UPDATED) && !data.getProperties().containsKey(ENCRYPTED)),
            eq(API_ID)
        );
    }

    @Test
    public void should_not_mark_the_update_audit_when_the_mask_is_sent_back_beside_a_new_plain_property() throws Exception {
        prepareUpdate();
        givenStoredProperties(List.of(new Property("secret-key", "ciphertext", true, false)));
        PropertiesService realPropertiesService = new PropertiesServiceImpl(dataEncryptor);
        when(propertiesService.encryptProperties(any(), any())).thenAnswer(invocation ->
            realPropertiesService.encryptProperties(invocation.getArgument(0), invocation.getArgument(1))
        );
        updateApiEntity.setProperties(
            List.of(
                new PropertyEntity("secret-key", ENCRYPTED_VALUE_MASK, false, true),
                new PropertyEntity("plain-c", "plain-c", false, false)
            )
        );

        apiService.update(GraviteeContext.getExecutionContext(), API_ID, updateApiEntity, USER_NAME);

        verify(apiRepository).update(
            argThat(
                persisted -> persisted.getDefinition().contains("ciphertext") && !persisted.getDefinition().contains(ENCRYPTED_VALUE_MASK)
            )
        );
        verify(auditService).createApiAuditLog(
            eq(GraviteeContext.getExecutionContext()),
            argThat(data -> data.getEvent().equals(API_UPDATED) && !data.getProperties().containsKey(ENCRYPTED)),
            eq(API_ID)
        );
    }

    @Test
    public void should_not_mark_the_update_audit_when_an_encrypted_value_is_resubmitted_as_the_same_plaintext() throws Exception {
        prepareUpdate();
        String storedCiphertext = REAL_DATA_ENCRYPTOR.encrypt("s3cret");
        givenStoredProperties(List.of(new Property("secret-key", storedCiphertext, true, false)));
        PropertiesService realPropertiesService = new PropertiesServiceImpl(REAL_DATA_ENCRYPTOR);
        when(propertiesService.encryptProperties(any(), any())).thenAnswer(invocation ->
            realPropertiesService.encryptProperties(invocation.getArgument(0), invocation.getArgument(1))
        );
        updateApiEntity.setProperties(List.of(new PropertyEntity("secret-key", "s3cret", true, false)));

        apiService.update(GraviteeContext.getExecutionContext(), API_ID, updateApiEntity, USER_NAME);

        verify(apiRepository).update(argThat(persisted -> persisted.getDefinition().contains(storedCiphertext)));
        verify(auditService).createApiAuditLog(
            eq(GraviteeContext.getExecutionContext()),
            argThat(data -> data.getEvent().equals(API_UPDATED) && !data.getProperties().containsKey(ENCRYPTED)),
            eq(API_ID)
        );
    }

    @Test
    public void should_not_mark_the_update_audit_when_only_the_name_of_an_api_holding_an_encrypted_property_changes() throws Exception {
        prepareUpdate();
        givenStoredProperties(List.of(new Property("secret-key", "ciphertext", true, false)));
        when(propertiesService.encryptProperties(any(), any())).thenAnswer(invocation -> invocation.getArgument(1));
        updateApiEntity.setName("renamed");
        updateApiEntity.setProperties(List.of(new PropertyEntity("secret-key", "ciphertext", false, true)));

        apiService.update(GraviteeContext.getExecutionContext(), API_ID, updateApiEntity, USER_NAME);

        verify(auditService).createApiAuditLog(
            eq(GraviteeContext.getExecutionContext()),
            argThat(data -> data.getEvent().equals(API_UPDATED) && !data.getProperties().containsKey(ENCRYPTED)),
            eq(API_ID)
        );
    }

    @Test
    public void should_not_mark_the_update_audit_when_an_encrypted_property_is_removed() throws Exception {
        prepareUpdate();
        givenStoredProperties(List.of(new Property("secret-key", "ciphertext", true, false), new Property("plain", "value", false, false)));
        when(propertiesService.encryptProperties(any(), any())).thenAnswer(invocation -> invocation.getArgument(1));
        updateApiEntity.setProperties(List.of(new PropertyEntity("plain", "value", false, false)));

        apiService.update(GraviteeContext.getExecutionContext(), API_ID, updateApiEntity, USER_NAME);

        verify(auditService).createApiAuditLog(
            eq(GraviteeContext.getExecutionContext()),
            argThat(data -> data.getEvent().equals(API_UPDATED) && !data.getProperties().containsKey(ENCRYPTED)),
            eq(API_ID)
        );
    }

    @Test
    public void should_not_mark_the_update_audit_when_only_the_tags_of_an_api_holding_an_encrypted_property_change() throws Exception {
        prepareUpdate();
        givenStoredProperties(List.of(new Property("secret-key", "ciphertext", true, false)));
        when(propertiesService.encryptProperties(any(), any())).thenAnswer(invocation -> invocation.getArgument(1));
        updateApiEntity.setTags(Set.of("new-tag"));
        updateApiEntity.setProperties(List.of(new PropertyEntity("secret-key", "ciphertext", false, true)));

        apiService.update(GraviteeContext.getExecutionContext(), API_ID, updateApiEntity, USER_NAME);

        verify(auditService).createApiAuditLog(
            eq(GraviteeContext.getExecutionContext()),
            argThat(data -> data.getEvent().equals(API_UPDATED) && !data.getProperties().containsKey(ENCRYPTED)),
            eq(API_ID)
        );
    }

    @Test
    public void should_not_mark_the_update_audit_when_only_the_plans_of_an_api_holding_an_encrypted_property_change() throws Exception {
        prepareUpdate();
        givenStoredProperties(List.of(new Property("secret-key", "ciphertext", true, false)));
        when(propertiesService.encryptProperties(any(), any())).thenAnswer(invocation -> invocation.getArgument(1));
        PlanEntity plan = new PlanEntity();
        plan.setId("plan");
        updateApiEntity.setPlans(Set.of(plan));
        updateApiEntity.setProperties(List.of(new PropertyEntity("secret-key", "ciphertext", false, true)));

        apiService.update(GraviteeContext.getExecutionContext(), API_ID, updateApiEntity, USER_NAME);

        verify(planService).createOrUpdatePlan(any(), same(plan));
        verify(auditService).createApiAuditLog(
            eq(GraviteeContext.getExecutionContext()),
            argThat(data -> data.getEvent().equals(API_UPDATED) && !data.getProperties().containsKey(ENCRYPTED)),
            eq(API_ID)
        );
    }

    @Test
    public void should_not_audit_when_encryption_fails_on_update() throws Exception {
        prepareUpdate();
        when(propertiesService.encryptProperties(any(), any())).thenThrow(
            new TechnicalManagementException("Unable to encrypt property [secret-key]")
        );
        updateApiEntity.setProperties(List.of(new PropertyEntity("secret-key", "plain-value", true, false)));

        assertThrows(TechnicalManagementException.class, () ->
            apiService.update(GraviteeContext.getExecutionContext(), API_ID, updateApiEntity, USER_NAME)
        );
        verify(auditService, never()).createApiAuditLog(any(), any(), any());
    }

    private void givenStoredProperties(List<Property> properties) throws JsonProcessingException {
        io.gravitee.definition.model.v4.Api apiDefinition = new io.gravitee.definition.model.v4.Api();
        apiDefinition.setId(API_ID);
        apiDefinition.setName(API_NAME);
        apiDefinition.setListeners(singletonList(HttpListener.builder().paths(List.of(Path.builder().path("/context").build())).build()));
        apiDefinition.setProperties(properties);
        api.setDefinition(objectMapper.writeValueAsString(apiDefinition));
    }

    @Test
    public void shouldNotUpdate_TagUsedByPlanHasBeenRemoved() throws TechnicalException {
        prepareUpdate();

        api.setName(API_NAME);
        api.setApiLifecycleState(ApiLifecycleState.CREATED);
        when(apiRepository.findById(API_ID)).thenReturn(Optional.of(api));

        PlanEntity updatedPlan = new PlanEntity();
        updatedPlan.setId("TAGPLAN");
        updatedPlan.setName("Plan");
        updatedPlan.setTags(Set.of("tag"));
        updatedPlan.setStatus(PlanStatus.PUBLISHED);
        updateApiEntity.setPlans(Set.of(updatedPlan));

        PlanEntity originalPlan = new PlanEntity();
        originalPlan.setId("TAGPLAN");
        originalPlan.setStatus(PlanStatus.PUBLISHED);
        when(planService.findByApi(any(), eq(API_ID))).thenReturn(Set.of(originalPlan));

        doThrow(new TagNotAllowedException(new String[0]))
            .when(tagsValidationService)
            .validatePlanTagsAgainstApiTags(any(Set.class), any(Set.class));

        assertThatThrownBy(() ->
            apiService.update(GraviteeContext.getExecutionContext(), API_ID, updateApiEntity, true, USER_NAME)
        ).isInstanceOf(InvalidDataException.class);

        verify(apiRepository, never()).update(any());
    }

    @Test
    public void shouldUpdate_PlanStatusChanged_authorized() throws TechnicalException {
        prepareUpdate();

        PlanEntity updatedPlan = new PlanEntity();
        updatedPlan.setId("VALID");
        updatedPlan.setName("Plan VALID");
        updatedPlan.setStatus(PlanStatus.CLOSED);
        updateApiEntity.setPlans(Set.of(updatedPlan));

        PlanEntity originalPlan = new PlanEntity();
        originalPlan.setId("VALID");
        originalPlan.setStatus(PlanStatus.PUBLISHED);
        when(planService.findByApi(any(), eq(API_ID))).thenReturn(Set.of(originalPlan));

        ApiEntity apiEntity = apiService.update(GraviteeContext.getExecutionContext(), API_ID, updateApiEntity, true, USER_NAME);
        verify(apiNotificationService, times(1)).triggerUpdateNotification(eq(GraviteeContext.getExecutionContext()), eq(apiEntity));
    }

    @Test
    public void shouldUpdateKeepingKubernetesOrigin() throws TechnicalException {
        prepareUpdate();

        api.setOrigin(ORIGIN_KUBERNETES);
        api.setMode(Api.MODE_FULLY_MANAGED);

        when(apiRepository.findById(API_ID)).thenReturn(Optional.of(api));

        apiService.update(GraviteeContext.getExecutionContext(), API_ID, updateApiEntity, true, USER_NAME);

        verify(apiRepository, times(1)).update(
            argThat(api -> ORIGIN_KUBERNETES.equals(api.getOrigin()) && MODE_FULLY_MANAGED.equals(api.getMode()))
        );
    }

    // TODO FCY: should be moved into right test class once healthcheck is moved to HTTP endpoint plugin
    //    @Test(expected = InvalidDataException.class)
    //    public void shouldNotUpdateWithInvalidSchedule() throws TechnicalException {
    //        prepareUpdate();
    //        Services services = new Services();
    //        HealthCheckService healthCheckService = mock(HealthCheckService.class);
    //        when(healthCheckService.getSchedule()).thenReturn("**");
    //        services.put(HealthCheckService.class, healthCheckService);
    //        updateApiEntity.setServices(services);
    //        final io.gravitee.rest.api.model.api.ApiEntity apiEntity = apiService.update(GraviteeContext.getExecutionContext(), API_ID, updateApiEntity, USER_NAME);
    //
    //        assertNotNull(apiEntity);
    //        assertEquals(API_NAME, apiEntity.getName());
    //        verify(apiNotificationService, times(1)).triggerUpdateNotification(eq(GraviteeContext.getExecutionContext()), eq(apiEntity));
    //    }
    //
    //    @Test
    //    public void shouldUpdateWithValidSchedule() throws TechnicalException {
    //        prepareUpdate();
    //        Services services = new Services();
    //        HealthCheckService healthCheckService = new HealthCheckService();
    //        healthCheckService.setSchedule("1,2 */100 5-8 * * *");
    //        services.put(HealthCheckService.class, healthCheckService);
    //        updateApiEntity.setServices(services);
    //        final io.gravitee.rest.api.model.api.ApiEntity apiEntity = apiService.update(GraviteeContext.getExecutionContext(), API_ID, updateApiEntity, USER_NAME);
    //
    //        assertNotNull(apiEntity);
    //        assertEquals(API_NAME, apiEntity.getName());
    //        verify(searchEngineService, times(1)).index(eq(GraviteeContext.getExecutionContext()), any(), eq(false));
    //        verify(apiNotificationService, times(1)).triggerUpdateNotification(eq(GraviteeContext.getExecutionContext()), eq(apiEntity));
    //    }

    @Test
    public void shouldPublishApi() throws TechnicalException {
        prepareUpdate();
        // from UNPUBLISHED state
        api.setApiLifecycleState(ApiLifecycleState.UNPUBLISHED);
        updateApiEntity.setLifecycleState(PUBLISHED);
        updatedApi.setApiLifecycleState(ApiLifecycleState.PUBLISHED);
        ApiEntity apiEntity = apiService.update(GraviteeContext.getExecutionContext(), API_ID, updateApiEntity, USER_NAME);
        assertNotNull(apiEntity);
        assertEquals(io.gravitee.rest.api.model.api.ApiLifecycleState.PUBLISHED, apiEntity.getLifecycleState());

        verify(apiRepository).update(argThat(api -> api.getApiLifecycleState().equals(ApiLifecycleState.PUBLISHED)));
        clearInvocations(apiRepository);

        // from CREATED state
        api.setApiLifecycleState(ApiLifecycleState.CREATED);
        updateApiEntity.setLifecycleState(PUBLISHED);
        updatedApi.setApiLifecycleState(ApiLifecycleState.PUBLISHED);

        apiEntity = apiService.update(GraviteeContext.getExecutionContext(), API_ID, updateApiEntity, USER_NAME);
        assertNotNull(apiEntity);
        assertEquals(io.gravitee.rest.api.model.api.ApiLifecycleState.PUBLISHED, apiEntity.getLifecycleState());
        verify(apiRepository).update(argThat(api -> api.getApiLifecycleState().equals(ApiLifecycleState.PUBLISHED)));

        verify(apiNotificationService, times(2)).triggerUpdateNotification(eq(GraviteeContext.getExecutionContext()), eq(apiEntity));
    }

    @Test
    public void shouldUnpublishApi() throws TechnicalException {
        prepareUpdate();
        api.setApiLifecycleState(ApiLifecycleState.PUBLISHED);
        updateApiEntity.setLifecycleState(UNPUBLISHED);
        updatedApi.setApiLifecycleState(ApiLifecycleState.UNPUBLISHED);

        final ApiEntity apiEntity = apiService.update(GraviteeContext.getExecutionContext(), API_ID, updateApiEntity, USER_NAME);
        assertNotNull(apiEntity);
        assertEquals(UNPUBLISHED, apiEntity.getLifecycleState());

        verify(apiRepository).update(argThat(api -> api.getApiLifecycleState().equals(ApiLifecycleState.UNPUBLISHED)));
        verify(searchEngineService, times(1)).index(eq(GraviteeContext.getExecutionContext()), any(), eq(false));
        verify(apiNotificationService, times(1)).triggerUpdateNotification(eq(GraviteeContext.getExecutionContext()), eq(apiEntity));
    }

    @Test
    public void shouldCreateAuditApiLoggingDisabledWhenSwitchingLogging() throws TechnicalException, JsonProcessingException {
        when(
            parameterService.findAsBoolean(
                GraviteeContext.getExecutionContext(),
                Key.LOGGING_AUDIT_TRAIL_ENABLED,
                ParameterReferenceType.ENVIRONMENT
            )
        ).thenReturn(true);

        prepareUpdate();

        io.gravitee.definition.model.v4.Api apiDefinition = new io.gravitee.definition.model.v4.Api();
        apiDefinition.setId(API_ID);
        apiDefinition.setName(API_NAME);

        HttpListener httpListener = HttpListener.builder().paths(List.of(Path.builder().path("/old").build())).build();
        apiDefinition.setListeners(singletonList(httpListener));
        Analytics analytics = new Analytics();
        analytics.setEnabled(true);
        Logging logging = new Logging();
        logging.setMode(LoggingMode.builder().entrypoint(true).endpoint(true).build());
        logging.setCondition("condition");
        analytics.setLogging(logging);
        apiDefinition.setAnalytics(analytics);
        api.setDefinition(objectMapper.writeValueAsString(apiDefinition));

        Analytics updatedAnalytics = new Analytics();
        updatedAnalytics.setEnabled(true);
        updateApiEntity.setAnalytics(updatedAnalytics);

        apiService.update(GraviteeContext.getExecutionContext(), API_ID, updateApiEntity, USER_NAME);

        verify(auditService).createApiAuditLog(
            eq(GraviteeContext.getExecutionContext()),
            argThat(auditLogData -> auditLogData.getProperties().isEmpty() && auditLogData.getEvent().equals(API_LOGGING_DISABLED)),
            eq(API_ID)
        );
    }

    @Test
    public void shouldCreateAuditApiLoggingEnabledWhenSwitchingLogging() throws TechnicalException, JsonProcessingException {
        when(
            parameterService.findAsBoolean(
                GraviteeContext.getExecutionContext(),
                Key.LOGGING_AUDIT_TRAIL_ENABLED,
                ParameterReferenceType.ENVIRONMENT
            )
        ).thenReturn(true);

        prepareUpdate();

        io.gravitee.definition.model.v4.Api apiDefinition = new io.gravitee.definition.model.v4.Api();
        apiDefinition.setId(API_ID);
        apiDefinition.setName(API_NAME);

        HttpListener httpListener = HttpListener.builder().paths(List.of(Path.builder().path("/old").build())).build();
        apiDefinition.setListeners(singletonList(httpListener));
        api.setDefinition(objectMapper.writeValueAsString(apiDefinition));

        Analytics analytics = new Analytics();
        analytics.setEnabled(true);
        Logging logging = new Logging();
        logging.setMode(LoggingMode.builder().entrypoint(true).endpoint(true).build());
        logging.setCondition("condition");
        analytics.setLogging(logging);
        updateApiEntity.setAnalytics(analytics);

        apiService.update(GraviteeContext.getExecutionContext(), API_ID, updateApiEntity, USER_NAME);

        verify(auditService).createApiAuditLog(
            eq(GraviteeContext.getExecutionContext()),
            argThat(auditLogData -> auditLogData.getProperties().isEmpty() && auditLogData.getEvent().equals(API_LOGGING_ENABLED)),
            eq(API_ID)
        );
    }

    @Test
    public void shouldCreateAuditApiLoggingUpdatedWhenSwitchingLogging() throws TechnicalException, JsonProcessingException {
        when(
            parameterService.findAsBoolean(
                GraviteeContext.getExecutionContext(),
                Key.LOGGING_AUDIT_TRAIL_ENABLED,
                ParameterReferenceType.ENVIRONMENT
            )
        ).thenReturn(true);

        prepareUpdate();

        io.gravitee.definition.model.v4.Api apiDefinition = new io.gravitee.definition.model.v4.Api();
        apiDefinition.setId(API_ID);
        apiDefinition.setName(API_NAME);

        HttpListener httpListener = HttpListener.builder().paths(List.of(Path.builder().path("/old").build())).build();

        Analytics analytics = new Analytics();
        analytics.setEnabled(true);
        Logging logging = new Logging();
        logging.setMode(LoggingMode.builder().endpoint(true).entrypoint(true).build());
        logging.setCondition("condition");
        analytics.setLogging(logging);
        apiDefinition.setAnalytics(analytics);
        api.setDefinition(objectMapper.writeValueAsString(apiDefinition));

        logging.setCondition("condition2");
        updateApiEntity.setAnalytics(analytics);

        ApiEntity apiEntity = apiService.update(GraviteeContext.getExecutionContext(), API_ID, updateApiEntity, USER_NAME);

        verify(auditService).createApiAuditLog(
            eq(GraviteeContext.getExecutionContext()),
            argThat(auditLogData -> auditLogData.getProperties().isEmpty() && auditLogData.getEvent().equals(API_LOGGING_UPDATED)),
            eq(API_ID)
        );
        verify(apiNotificationService, times(1)).triggerUpdateNotification(eq(GraviteeContext.getExecutionContext()), eq(apiEntity));
    }

    @Test
    public void shouldDeployApi() throws TechnicalException {
        final Event previousPublishedEvent = new Event();
        previousPublishedEvent.setProperties(Map.of(Event.EventProperties.DEPLOYMENT_NUMBER.getValue(), "3"));

        when(apiValidationService.canDeploy(any(), any())).thenReturn(true);
        when(apiRepository.findById(API_ID)).thenReturn(Optional.of(api));
        when(apiRepository.update(api)).thenReturn(api);
        when(eventLatestRepository.search(any(EventCriteria.class), eq(Event.EventProperties.API_ID), eq(0L), eq(1L))).thenReturn(
            List.of(previousPublishedEvent)
        );

        final ApiDeploymentEntity apiDeploymentEntity = new ApiDeploymentEntity();
        apiDeploymentEntity.setDeploymentLabel("deploy-label");
        final ApiEntity result = (ApiEntity) apiStateService.deploy(
            GraviteeContext.getExecutionContext(),
            API_ID,
            USER_NAME,
            apiDeploymentEntity
        );

        verify(eventService).createApiEvent(
            any(ExecutionContext.class),
            anySet(),
            anyString(),
            eq(EventType.PUBLISH_API),
            eq(api),
            argThat(
                properties ->
                    properties.get(Event.EventProperties.USER.getValue()).equals(USER_NAME) &&
                    properties.get(Event.EventProperties.DEPLOYMENT_NUMBER.getValue()).equals("4") &&
                    properties.get(Event.EventProperties.DEPLOYMENT_LABEL.getValue()).equals(apiDeploymentEntity.getDeploymentLabel())
            )
        );
        verify(apiNotificationService).triggerDeployNotification(any(ExecutionContext.class), eq(result));
    }

    @Test
    public void shouldFindByEnvironmentIdAndCrossId() throws TechnicalException {
        when(apiRepository.findByEnvironmentIdAndCrossId("environment", "api-cross-id")).thenReturn(Optional.of(api));

        final Optional<ApiEntity> result = apiService.findByEnvironmentIdAndCrossId("environment", "api-cross-id");
        assertThat(result).isNotEmpty();
        assertThat(result.get().getId()).isEqualTo(api.getId());
    }

    private void prepareUpdate() throws TechnicalException {
        prepareUpdate("endpointGroupName", "endpointName", "/context");
    }

    private void prepareUpdate(String endpointGroupName, String endpointName, String path) throws TechnicalException {
        prepareUpdateApiEntity(endpointGroupName, endpointName, path);

        when(apiRepository.update(any())).thenReturn(updatedApi);

        when(membershipService.getPrimaryOwner(any(), eq(MembershipReferenceType.API), eq(updatedApi.getId()))).thenReturn(
            MembershipEntity.builder().memberType(MembershipMemberType.USER).build()
        );

        api.setName(API_NAME);
        api.setApiLifecycleState(ApiLifecycleState.CREATED);
        api.setPicture("picture");
        api.setBackground("background");
        when(apiRepository.findById(API_ID)).thenReturn(Optional.of(api));

        RoleEntity poRoleEntity = new RoleEntity();
        poRoleEntity.setName(SystemRole.PRIMARY_OWNER.name());
        poRoleEntity.setScope(RoleScope.API);

        MemberEntity po = new MemberEntity();
        po.setId(USER_NAME);
        po.setReferenceId(API_ID);
        po.setReferenceType(MembershipReferenceType.API);
        po.setRoles(Collections.singletonList(poRoleEntity));
    }

    private void prepareUpdateApiEntity(String endpointGroupName, String endpointName, String path) {
        updateApiEntity.setName(API_NAME);
        updateApiEntity.setApiVersion("v1");
        updateApiEntity.setDescription("Ma description");
        updateApiEntity.setDefinitionVersion(DefinitionVersion.V4);
        updateApiEntity.setType(ApiType.MESSAGE);

        EndpointGroup endpointGroup = new EndpointGroup();
        endpointGroup.setName(endpointGroupName);
        Endpoint endpoint = new Endpoint();
        endpoint.setName(endpointName);
        endpointGroup.setEndpoints(singletonList(endpoint));
        updateApiEntity.setEndpointGroups(singletonList(endpointGroup));
        updateApiEntity.setLifecycleState(CREATED);

        HttpListener listener = HttpListener.builder().paths(List.of(Path.builder().path(path).build())).build();
        updateApiEntity.setListeners(singletonList(listener));
    }

    private ApiEntity fakeApiEntityV4() {
        var apiEntity = new ApiEntity();
        apiEntity.setDefinitionVersion(DefinitionVersion.V4);
        apiEntity.setId("");
        apiEntity.setCrossId(API_ID);
        apiEntity.setName(API_NAME);
        apiEntity.setApiVersion("v1.0");
        apiEntity.setBackground("background");
        apiEntity.setPicture("picture");
        apiEntity.setDescription("description");
        apiEntity.setLabels(List.of("label"));
        apiEntity.setType(ApiType.PROXY);
        apiEntity.setVisibility(Visibility.PUBLIC);

        apiEntity.setOriginContext(new OriginContext.Management());
        PrimaryOwnerEntity primaryOwnerEntity = new PrimaryOwnerEntity();
        primaryOwnerEntity.setId(USER_NAME);
        primaryOwnerEntity.setType("USER");
        primaryOwnerEntity.setDisplayName(USER_NAME);
        apiEntity.setPrimaryOwner(primaryOwnerEntity);

        HttpListener httpListener = HttpListener.builder()
            .paths(List.of(Path.builder().host("my.fake.host").path("/test").build()))
            .pathMappings(Set.of("/test"))
            .build();

        SubscriptionListener subscriptionListener = new SubscriptionListener();
        Entrypoint entrypoint = new Entrypoint();
        entrypoint.setType("Entrypoint type");
        entrypoint.setQos(Qos.AT_LEAST_ONCE);
        entrypoint.setDlq(new Dlq("my-endpoint"));
        entrypoint.setConfiguration("{\"nice\": \"configuration\"}");
        subscriptionListener.setEntrypoints(List.of(entrypoint));
        subscriptionListener.setType(ListenerType.SUBSCRIPTION);

        TcpListener tcpListener = new TcpListener();
        tcpListener.setType(ListenerType.TCP);
        tcpListener.setEntrypoints(List.of(entrypoint));

        apiEntity.setListeners(List.of(httpListener, subscriptionListener, tcpListener));
        apiEntity.setProperties(List.of(new Property()));
        apiEntity.setServices(new ApiServices());
        apiEntity.setResources(List.of(new Resource()));
        apiEntity.setResponseTemplates(Map.of("key", new HashMap<>()));
        apiEntity.setUpdatedAt(new Date());
        apiEntity.setAnalytics(new Analytics());

        EndpointGroup endpointGroup = new EndpointGroup();
        endpointGroup.setType("http-get");
        Endpoint endpoint = new Endpoint();
        endpoint.setType("http-get");
        endpoint.setConfiguration(
            "{\n" +
                "                        \"bootstrapServers\": \"kafka:9092\",\n" +
                "                        \"topics\": [\n" +
                "                            \"demo\"\n" +
                "                        ],\n" +
                "                        \"producer\": {\n" +
                "                            \"enabled\": false\n" +
                "                        },\n" +
                "                        \"consumer\": {\n" +
                "                            \"encodeMessageId\": true,\n" +
                "                            \"enabled\": true,\n" +
                "                            \"autoOffsetReset\": \"earliest\"\n" +
                "                        }\n" +
                "                    }"
        );
        endpointGroup.setEndpoints(List.of(endpoint));
        apiEntity.setEndpointGroups(List.of(endpointGroup));

        Flow flow = new Flow();
        flow.setName("flowName");
        flow.setEnabled(true);

        Step step = new Step();
        step.setEnabled(true);
        step.setPolicy("my-policy");
        step.setCondition("my-condition");
        flow.setRequest(List.of(step));
        flow.setTags(Set.of("tag1", "tag2"));

        HttpSelector httpSelector = new HttpSelector();
        httpSelector.setPath("/test");
        httpSelector.setMethods(Set.of(HttpMethod.GET, HttpMethod.POST));
        httpSelector.setPathOperator(Operator.STARTS_WITH);

        ChannelSelector channelSelector = new ChannelSelector();
        channelSelector.setChannel("my-channel");
        channelSelector.setChannelOperator(Operator.STARTS_WITH);
        channelSelector.setOperations(Set.of(ChannelSelector.Operation.SUBSCRIBE));
        channelSelector.setEntrypoints(Set.of("my-entrypoint"));

        ConditionSelector conditionSelector = new ConditionSelector();
        conditionSelector.setCondition("my-condition");

        flow.setSelectors(List.of(httpSelector, channelSelector, conditionSelector));
        apiEntity.setFlows(List.of(flow));

        return apiEntity;
    }
}
