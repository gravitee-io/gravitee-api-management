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
package io.gravitee.rest.api.service.impl;

import static io.gravitee.definition.model.DefinitionContext.ORIGIN_MANAGEMENT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ser.PropertyFilter;
import com.fasterxml.jackson.databind.ser.impl.SimpleFilterProvider;
import io.gravitee.apim.core.api.service_provider.ApiLifecycleNotifier;
import io.gravitee.apim.core.audit.model.AuditActor;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.exception.TechnicalDomainException;
import io.gravitee.apim.core.exception.ValidationDomainException;
import io.gravitee.apim.core.portal_page.domain_service.ApiDocumentationCleanupDomainService;
import io.gravitee.apim.core.subscription.domain_service.FederatedSubscriptionsClosureDomainService;
import io.gravitee.apim.core.subscription_form.domain_service.RemoveApiFromSubscriptionFormDomainService;
import io.gravitee.definition.jackson.datatype.GraviteeMapper;
import io.gravitee.definition.model.DefinitionVersion;
import io.gravitee.definition.model.v4.ApiType;
import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.repository.management.api.ApiQualityRuleRepository;
import io.gravitee.repository.management.api.ApiRepository;
import io.gravitee.repository.management.model.*;
import io.gravitee.repository.management.model.flow.FlowReferenceType;
import io.gravitee.rest.api.idp.api.authentication.UserDetails;
import io.gravitee.rest.api.model.EventType;
import io.gravitee.rest.api.model.MembershipReferenceType;
import io.gravitee.rest.api.model.PlanEntity;
import io.gravitee.rest.api.model.PlanStatus;
import io.gravitee.rest.api.model.SubscriptionEntity;
import io.gravitee.rest.api.model.alert.AlertReferenceType;
import io.gravitee.rest.api.service.*;
import io.gravitee.rest.api.service.common.ExecutionContext;
import io.gravitee.rest.api.service.common.GraviteeContext;
import io.gravitee.rest.api.service.configuration.flow.FlowService;
import io.gravitee.rest.api.service.converter.ApiConverter;
import io.gravitee.rest.api.service.converter.CategoryMapper;
import io.gravitee.rest.api.service.exceptions.ApiNotDeletableException;
import io.gravitee.rest.api.service.exceptions.ApiNotFoundException;
import io.gravitee.rest.api.service.exceptions.ApiRunningStateException;
import io.gravitee.rest.api.service.exceptions.EdgeApiNotDeletableException;
import io.gravitee.rest.api.service.jackson.filter.ApiPermissionFilter;
import io.gravitee.rest.api.service.search.SearchEngineService;
import io.gravitee.rest.api.service.v4.ApiCategoryService;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.context.SecurityContextImpl;

/**
 * @author Azize ELAMRANI (azize.elamrani at graviteesource.com)
 * @author GraviteeSource Team
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
public class ApiService_DeleteTest {

    private static final String API_ID = "id-api";
    private static final String PLAN_ID = "my-plan";
    private static final String SUBSCRIPTION_ID = "my-subscription";

    @InjectMocks
    private ApiServiceImpl apiService = new ApiServiceImpl();

    @Spy
    private ObjectMapper objectMapper = new GraviteeMapper();

    @Mock
    private ApiRepository apiRepository;

    private final PlanService planService = mock(PlanService.class);

    private final FlowService flowService = mock(FlowService.class);

    @Mock
    private MembershipService membershipService;

    @Mock
    private EventService eventService;

    @Mock
    private SubscriptionService subscriptionService;

    @Mock
    private FederatedSubscriptionsClosureDomainService federatedSubscriptionsClosureDomainService;

    @Mock
    private AuditService auditService;

    @Mock
    private TopApiService topApiService;

    @Mock
    private AlertService alertService;

    @Mock
    private PageService pageService;

    @Mock
    private GenericNotificationConfigService genericNotificationConfigService;

    @Mock
    private PortalNotificationConfigService portalNotificationConfigService;

    @Mock
    private ApiQualityRuleRepository apiQualityRuleRepository;

    @Mock
    private SearchEngineService searchEngineService;

    @Mock
    private CategoryService categoryService;

    private final ParameterService parameterService = mock(ParameterService.class);

    @Mock
    private MediaService mediaService;

    @Mock
    private ApiMetadataService apiMetadataService;

    private CategoryMapper categoryMapper = spy(new CategoryMapper(mock(CategoryService.class)));

    @Mock
    private ApiCategoryService apiCategoryService;

    @Mock
    private RemoveApiFromSubscriptionFormDomainService removeApiFromSubscriptionFormDomainService;

    @Mock
    private ApiDocumentationCleanupDomainService apiDocumentationCleanupDomainService;

    @Mock
    private ApiLifecycleNotifier apiLifecycleNotifier;

    private ApiConverter apiConverter = Mockito.spy(
        new ApiConverter(objectMapper, planService, flowService, categoryMapper, parameterService, mock(WorkflowService.class))
    );

    private Api api;
    private PlanEntity planEntity;

    @BeforeEach
    public void setUp() throws TechnicalException {
        PropertyFilter apiMembershipTypeFilter = new ApiPermissionFilter();
        objectMapper.setFilterProvider(
            new SimpleFilterProvider(Collections.singletonMap("apiMembershipTypeFilter", apiMembershipTypeFilter))
        );
        api = new Api();
        api.setId(API_ID);
        api.setEnvironmentId("api-environment");
        planEntity = new PlanEntity();
        planEntity.setId(PLAN_ID);
        planEntity.setApi(API_ID);

        lenient().when(apiRepository.findById(API_ID)).thenReturn(Optional.of(api));
        lenient().when(planService.findByApi(GraviteeContext.getExecutionContext(), API_ID)).thenReturn(Collections.singleton(planEntity));
    }

    @Test
    public void should_cleanup_api_documentation_in_the_api_environment_before_deleting_the_api() throws TechnicalException {
        api.setLifecycleState(LifecycleState.STOPPED);

        apiService.delete(GraviteeContext.getExecutionContext(), API_ID, false);

        var inOrder = inOrder(pageService, apiDocumentationCleanupDomainService, apiRepository);
        inOrder.verify(pageService).deleteAllByApi(GraviteeContext.getExecutionContext(), API_ID);
        inOrder.verify(apiDocumentationCleanupDomainService).cleanupForApi("api-environment", API_ID);
        inOrder.verify(apiRepository).delete(API_ID);
        verifyNoMoreInteractions(apiDocumentationCleanupDomainService);
    }

    @Test
    public void should_not_delete_the_api_when_documentation_cleanup_fails() throws TechnicalException {
        api.setLifecycleState(LifecycleState.STOPPED);
        var failure = new TechnicalDomainException("Unable to delete API documentation");
        doThrow(failure).when(apiDocumentationCleanupDomainService).cleanupForApi("api-environment", API_ID);

        assertThatThrownBy(() -> apiService.delete(GraviteeContext.getExecutionContext(), API_ID, false)).isSameAs(failure);

        verify(apiRepository, never()).delete(anyString());
    }

    @Test
    void should_notify_the_deletion_of_the_api_once_with_the_caller_just_before_deleting_it() throws TechnicalException {
        // Given
        api.setLifecycleState(LifecycleState.STOPPED);
        var user = new UserDetails("user-1", "", Collections.emptyList());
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
        inOrder.verify(removeApiFromSubscriptionFormDomainService).removeApi("api-environment", API_ID);
        inOrder
            .verify(apiLifecycleNotifier)
            .onApiDeleted(
                API_ID,
                AuditInfo.builder()
                    .organizationId("organization-1")
                    .environmentId("environment-1")
                    .actor(AuditActor.builder().userId("user-1").userSource("memory").userSourceId("source-id").build())
                    .build()
            );
        inOrder.verify(apiRepository).delete(API_ID);
        verifyNoMoreInteractions(apiLifecycleNotifier);
    }

    @Test
    void should_not_delete_the_api_when_a_lifecycle_listener_fails() throws TechnicalException {
        // Given
        api.setLifecycleState(LifecycleState.STOPPED);
        var failure = new TechnicalDomainException("Failed to delete the live sessions of API " + API_ID);
        doThrow(failure).when(apiLifecycleNotifier).onApiDeleted(eq(API_ID), any());

        // When
        var throwable = catchThrowable(() -> apiService.delete(GraviteeContext.getExecutionContext(), API_ID, false));

        // Then
        assertThat(throwable).isSameAs(failure);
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

        assertThatThrownBy(() -> apiService.delete(GraviteeContext.getExecutionContext(), API_ID, false)).isInstanceOf(
            ApiRunningStateException.class
        );

        verifyNoInteractions(apiDocumentationCleanupDomainService);
        verify(apiRepository, never()).delete(anyString());
    }

    @Test
    public void should_not_cleanup_documentation_when_the_api_has_a_published_plan() throws TechnicalException {
        api.setLifecycleState(LifecycleState.STOPPED);
        planEntity.setStatus(PlanStatus.PUBLISHED);

        assertThatThrownBy(() -> apiService.delete(GraviteeContext.getExecutionContext(), API_ID, false)).isInstanceOf(
            ApiNotDeletableException.class
        );

        verifyNoInteractions(apiDocumentationCleanupDomainService);
        verify(apiRepository, never()).delete(anyString());
    }

    @Test
    void should_not_delete_an_edge_api() throws TechnicalException {
        // Given
        api.setLifecycleState(LifecycleState.STOPPED);
        api.setDefinitionVersion(DefinitionVersion.V4);
        api.setType(ApiType.EDGE);

        // When / Then
        assertThatThrownBy(() -> apiService.delete(GraviteeContext.getExecutionContext(), API_ID, true)).isInstanceOf(
            EdgeApiNotDeletableException.class
        );
        verify(apiRepository, never()).delete(anyString());
        verifyNoInteractions(planService);
    }

    @Test
    public void shouldNotDeleteBecauseRunningState() throws TechnicalException {
        assertThrows(ApiRunningStateException.class, () -> {
            api.setLifecycleState(LifecycleState.STARTED);
            api.setOrigin(ORIGIN_MANAGEMENT);
            apiService.delete(GraviteeContext.getExecutionContext(), API_ID, false);
        });
    }

    @Test
    void should_close_the_subscriptions_of_a_federated_api_before_its_plans() throws TechnicalException {
        api.setDefinitionVersion(DefinitionVersion.FEDERATED);
        api.setLifecycleState(LifecycleState.STOPPED);
        SubscriptionEntity subscription = new SubscriptionEntity();
        subscription.setId("subscription-id");
        when(subscriptionService.findByApi(GraviteeContext.getExecutionContext(), API_ID)).thenReturn(Collections.singleton(subscription));
        when(planService.close(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(planEntity);

        apiService.delete(GraviteeContext.getExecutionContext(), API_ID, true);

        InOrder inOrder = inOrder(federatedSubscriptionsClosureDomainService, planService, apiRepository);
        inOrder.verify(federatedSubscriptionsClosureDomainService).checkLeftoversAcknowledged(List.of("subscription-id"), false);
        inOrder.verify(federatedSubscriptionsClosureDomainService).closeAll(eq(List.of("subscription-id")), any());
        inOrder.verify(planService).close(GraviteeContext.getExecutionContext(), PLAN_ID);
        inOrder.verify(apiRepository).delete(API_ID);
    }

    @Test
    void should_delete_nothing_of_a_federated_api_while_a_close_is_refused() throws TechnicalException {
        api.setDefinitionVersion(DefinitionVersion.FEDERATED);
        api.setLifecycleState(LifecycleState.STOPPED);
        doThrow(new ValidationDomainException("The provider could not remove the access"))
            .when(federatedSubscriptionsClosureDomainService)
            .closeAll(any(), any());

        assertThatThrownBy(() -> apiService.delete(GraviteeContext.getExecutionContext(), API_ID, true)).isInstanceOf(
            ValidationDomainException.class
        );

        verify(planService, never()).close(any(), any());
        verify(apiRepository, never()).delete(any());
    }

    @Test
    void should_close_no_subscription_of_a_federated_api_that_still_has_a_published_plan() throws TechnicalException {
        api.setDefinitionVersion(DefinitionVersion.FEDERATED);
        api.setLifecycleState(LifecycleState.STOPPED);
        planEntity.setStatus(PlanStatus.PUBLISHED);

        assertThatThrownBy(() -> apiService.delete(GraviteeContext.getExecutionContext(), API_ID, false)).isInstanceOf(
            ApiNotDeletableException.class
        );

        verifyNoInteractions(federatedSubscriptionsClosureDomainService);
    }

    @Test
    void should_not_involve_the_federated_closure_for_a_v2_api() throws TechnicalException {
        api.setDefinitionVersion(DefinitionVersion.V2);
        api.setLifecycleState(LifecycleState.STOPPED);
        when(planService.findByApi(GraviteeContext.getExecutionContext(), API_ID)).thenReturn(Collections.emptySet());

        apiService.delete(GraviteeContext.getExecutionContext(), API_ID, false);

        verifyNoInteractions(federatedSubscriptionsClosureDomainService);
    }

    @Test
    public void shouldDeleteBecauseNoPlan() throws TechnicalException {
        api.setLifecycleState(LifecycleState.STOPPED);
        when(planService.findByApi(GraviteeContext.getExecutionContext(), API_ID)).thenReturn(Collections.emptySet());

        apiService.delete(GraviteeContext.getExecutionContext(), API_ID, false);
        verify(membershipService, times(1)).deleteReference(GraviteeContext.getExecutionContext(), MembershipReferenceType.API, API_ID);
        verify(mediaService, times(1)).deleteAllByApi(API_ID);
        verify(apiMetadataService, times(1)).deleteAllByApi(eq(GraviteeContext.getExecutionContext()), eq(API_ID));
        verify(flowService, times(1)).save(FlowReferenceType.API, API_ID, null);
        verify(removeApiFromSubscriptionFormDomainService, times(1)).removeApi("api-environment", API_ID);
        verify(alertService, times(1)).deleteAll(AlertReferenceType.API, API_ID);
    }

    @Test
    public void shouldNotDeleteBecausePlanNotClosed() throws TechnicalException {
        assertThrows(ApiNotDeletableException.class, () -> {
            api.setLifecycleState(LifecycleState.STOPPED);
            planEntity.setStatus(PlanStatus.PUBLISHED);

            apiService.delete(GraviteeContext.getExecutionContext(), API_ID, false);
            verify(membershipService, times(1)).deleteReference(GraviteeContext.getExecutionContext(), MembershipReferenceType.API, API_ID);
        });
    }

    @Test
    public void shouldDeleteBecausePlanClosed() throws TechnicalException {
        api.setLifecycleState(LifecycleState.STOPPED);
        planEntity.setStatus(PlanStatus.CLOSED);

        apiService.delete(GraviteeContext.getExecutionContext(), API_ID, false);

        verify(planService, times(1)).delete(GraviteeContext.getExecutionContext(), PLAN_ID);
        verify(membershipService, times(1)).deleteReference(GraviteeContext.getExecutionContext(), MembershipReferenceType.API, API_ID);
        verify(flowService, times(1)).save(FlowReferenceType.API, API_ID, null);
    }

    @Test
    public void shouldDeleteBecausePlanStaging() throws TechnicalException {
        api.setLifecycleState(LifecycleState.STOPPED);
        planEntity.setStatus(PlanStatus.STAGING);

        apiService.delete(GraviteeContext.getExecutionContext(), API_ID, false);

        verify(planService, times(1)).delete(GraviteeContext.getExecutionContext(), PLAN_ID);
        verify(apiQualityRuleRepository, times(1)).deleteByApi(API_ID);
        verify(membershipService, times(1)).deleteReference(GraviteeContext.getExecutionContext(), MembershipReferenceType.API, API_ID);
        verify(mediaService, times(1)).deleteAllByApi(API_ID);
        verify(apiMetadataService, times(1)).deleteAllByApi(eq(GraviteeContext.getExecutionContext()), eq(API_ID));
        verify(flowService, times(1)).save(FlowReferenceType.API, API_ID, null);
    }

    @Test
    public void shouldDeleteStoppedApiWithKubernetesOrigin() throws Exception {
        api.setOrigin(Api.ORIGIN_KUBERNETES);

        apiService.delete(GraviteeContext.getExecutionContext(), API_ID, false);

        verify(apiRepository).findById(eq(API_ID));
        verify(apiRepository).delete(eq(API_ID));
        verify(pageService).deleteAllByApi(eq(GraviteeContext.getExecutionContext()), eq(API_ID));
        verify(apiDocumentationCleanupDomainService).cleanupForApi("api-environment", API_ID);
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
        when(planService.findByApi(GraviteeContext.getExecutionContext(), API_ID)).thenReturn(Collections.singleton(planEntity));
        when(planService.close(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(closedPlan);

        apiService.delete(GraviteeContext.getExecutionContext(), API_ID, true);

        verify(planService).close(eq(GraviteeContext.getExecutionContext()), eq(PLAN_ID));
        verify(planService).delete(eq(GraviteeContext.getExecutionContext()), eq(PLAN_ID));
        verify(apiRepository).delete(eq(API_ID));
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
    public void shouldWriteUnPublishEvent() throws Exception {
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
    public void shouldWriteUnpublishEventWhenSyncedFromKubernetesButPublishedToGateways() throws Exception {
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
    public void shouldNotWriteUnpublishedEventWhenSyncedFromKubernetes() throws Exception {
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
}
