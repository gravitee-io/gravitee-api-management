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

import static io.gravitee.repository.management.model.Subscription.AuditEvent.SUBSCRIPTION_PAUSED_BY_CONSUMER;
import static io.gravitee.repository.management.model.Subscription.AuditEvent.SUBSCRIPTION_RESUMED_BY_CONSUMER;
import static io.gravitee.repository.management.model.Subscription.Status.ACCEPTED;
import static io.gravitee.repository.management.model.Subscription.Status.PAUSED;
import static io.gravitee.repository.management.model.Subscription.Status.PENDING;
import static io.gravitee.repository.management.model.Subscription.Status.REJECTED;
import static io.gravitee.rest.api.model.v4.plan.PlanValidationType.AUTO;
import static io.gravitee.rest.api.model.v4.plan.PlanValidationType.MANUAL;
import static io.gravitee.rest.api.service.impl.AbstractService.ENVIRONMENT_ADMIN;
import static java.util.Arrays.asList;
import static java.util.Collections.singleton;
import static java.util.Collections.singletonList;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.AdditionalAnswers.returnsFirstArg;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.anyMap;
import static org.mockito.Mockito.anyString;
import static org.mockito.Mockito.argThat;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.nullable;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.gravitee.apim.core.application_certificate.domain_service.FederatedMtlsCertificateRulesDomainService;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.exception.ValidationDomainException;
import io.gravitee.apim.core.federated_subscription_status.crud_service.FederatedSubscriptionStatusCrudService;
import io.gravitee.apim.core.federated_subscription_status.model.FederatedSubscriptionStatus;
import io.gravitee.apim.core.installation.query_service.InstallationAccessQueryService;
import io.gravitee.apim.core.integration.domain_service.CertificateOnlyAccessDomainService;
import io.gravitee.apim.core.membership.domain_service.ApplicationPrimaryOwnerDomainService;
import io.gravitee.apim.core.notification.model.UserNotificationTemplateData;
import io.gravitee.apim.core.subscription.domain_service.AcceptSubscriptionDomainService;
import io.gravitee.apim.core.subscription.domain_service.FederatedMtlsWithdrawalDomainService;
import io.gravitee.apim.core.subscription.domain_service.RejectSubscriptionDomainService;
import io.gravitee.apim.core.subscription.exception.FederatedMtlsApprovalHeldException;
import io.gravitee.apim.core.subscription.model.FederatedSubscriptionMetadata;
import io.gravitee.apim.infra.adapter.SubscriptionAdapter;
import io.gravitee.apim.infra.adapter.SubscriptionAdapterImpl;
import io.gravitee.apim.infra.json.jackson.JacksonJsonDeserializer;
import io.gravitee.apim.infra.json.jackson.JacksonJsonSerializer;
import io.gravitee.common.data.domain.Page;
import io.gravitee.definition.model.DefinitionVersion;
import io.gravitee.definition.model.v4.listener.subscription.SubscriptionListener;
import io.gravitee.definition.model.v4.plan.PlanMode;
import io.gravitee.repository.exceptions.DuplicateKeyException;
import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.repository.management.api.ApiKeyRepository;
import io.gravitee.repository.management.api.ApiProductsRepository;
import io.gravitee.repository.management.api.SubscriptionRepository;
import io.gravitee.repository.management.api.search.Order;
import io.gravitee.repository.management.api.search.Sortable;
import io.gravitee.repository.management.api.search.SubscriptionCriteria;
import io.gravitee.repository.management.model.ApiKey;
import io.gravitee.repository.management.model.ApiProduct;
import io.gravitee.repository.management.model.ApplicationStatus;
import io.gravitee.repository.management.model.NotificationReferenceType;
import io.gravitee.repository.management.model.Subscription;
import io.gravitee.repository.management.model.SubscriptionReferenceType;
import io.gravitee.rest.api.idp.api.authentication.UserDetails;
import io.gravitee.rest.api.model.ApiKeyEntity;
import io.gravitee.rest.api.model.ApiKeyMode;
import io.gravitee.rest.api.model.ApiModel;
import io.gravitee.rest.api.model.ApplicationEntity;
import io.gravitee.rest.api.model.EnvironmentEntity;
import io.gravitee.rest.api.model.GroupEntity;
import io.gravitee.rest.api.model.NewSubscriptionEntity;
import io.gravitee.rest.api.model.PageEntity;
import io.gravitee.rest.api.model.PlanEntity;
import io.gravitee.rest.api.model.PlanSecurityType;
import io.gravitee.rest.api.model.PlanStatus;
import io.gravitee.rest.api.model.PlanValidationType;
import io.gravitee.rest.api.model.PrimaryOwnerEntity;
import io.gravitee.rest.api.model.ProcessSubscriptionEntity;
import io.gravitee.rest.api.model.SubscriptionConfigurationEntity;
import io.gravitee.rest.api.model.SubscriptionEntity;
import io.gravitee.rest.api.model.SubscriptionStatus;
import io.gravitee.rest.api.model.TransferSubscriptionEntity;
import io.gravitee.rest.api.model.UpdateSubscriptionConfigurationEntity;
import io.gravitee.rest.api.model.UpdateSubscriptionEntity;
import io.gravitee.rest.api.model.UserEntity;
import io.gravitee.rest.api.model.api.ApiEntity;
import io.gravitee.rest.api.model.application.AgentSettings;
import io.gravitee.rest.api.model.application.ApplicationSettings;
import io.gravitee.rest.api.model.application.SimpleApplicationSettings;
import io.gravitee.rest.api.model.application.TlsSettings;
import io.gravitee.rest.api.model.common.Pageable;
import io.gravitee.rest.api.model.common.SortableImpl;
import io.gravitee.rest.api.model.pagedresult.Metadata;
import io.gravitee.rest.api.model.subscription.ReferenceDisplayInfo;
import io.gravitee.rest.api.model.subscription.SubscriptionMetadataQuery;
import io.gravitee.rest.api.model.subscription.SubscriptionQuery;
import io.gravitee.rest.api.model.v4.api.GenericApiEntity;
import io.gravitee.rest.api.model.v4.plan.BasePlanEntity;
import io.gravitee.rest.api.model.v4.plan.GenericPlanEntity;
import io.gravitee.rest.api.service.ApiKeyService;
import io.gravitee.rest.api.service.ApplicationService;
import io.gravitee.rest.api.service.AuditService;
import io.gravitee.rest.api.service.EnvironmentService;
import io.gravitee.rest.api.service.GroupService;
import io.gravitee.rest.api.service.MembershipService;
import io.gravitee.rest.api.service.NotifierService;
import io.gravitee.rest.api.service.PageService;
import io.gravitee.rest.api.service.UserService;
import io.gravitee.rest.api.service.common.GraviteeContext;
import io.gravitee.rest.api.service.exceptions.ApplicationPrimaryOwnerSuspendedException;
import io.gravitee.rest.api.service.exceptions.InvalidDataException;
import io.gravitee.rest.api.service.exceptions.PlanAlreadyClosedException;
import io.gravitee.rest.api.service.exceptions.PlanAlreadySubscribedException;
import io.gravitee.rest.api.service.exceptions.PlanGeneralConditionAcceptedException;
import io.gravitee.rest.api.service.exceptions.PlanGeneralConditionRevisionException;
import io.gravitee.rest.api.service.exceptions.PlanMtlsAlreadySubscribedException;
import io.gravitee.rest.api.service.exceptions.PlanNotFoundException;
import io.gravitee.rest.api.service.exceptions.PlanNotSubscribableException;
import io.gravitee.rest.api.service.exceptions.PlanNotSubscribableWithSharedApiKeyException;
import io.gravitee.rest.api.service.exceptions.PlanNotYetPublishedException;
import io.gravitee.rest.api.service.exceptions.PlanOAuth2OrJWTAlreadySubscribedException;
import io.gravitee.rest.api.service.exceptions.PlanRestrictedException;
import io.gravitee.rest.api.service.exceptions.SubscriptionConsumerStatusNotUpdatableException;
import io.gravitee.rest.api.service.exceptions.SubscriptionFailureCustomerStatusRequiredException;
import io.gravitee.rest.api.service.exceptions.SubscriptionFailureException;
import io.gravitee.rest.api.service.exceptions.SubscriptionMetadataNotUpdatableException;
import io.gravitee.rest.api.service.exceptions.SubscriptionNotClosedException;
import io.gravitee.rest.api.service.exceptions.SubscriptionNotFoundException;
import io.gravitee.rest.api.service.exceptions.SubscriptionNotPausableException;
import io.gravitee.rest.api.service.exceptions.SubscriptionNotPausedException;
import io.gravitee.rest.api.service.exceptions.SubscriptionNotRestorableException;
import io.gravitee.rest.api.service.exceptions.SubscriptionNotUpdatableException;
import io.gravitee.rest.api.service.exceptions.TechnicalManagementException;
import io.gravitee.rest.api.service.exceptions.TransferNotAllowedException;
import io.gravitee.rest.api.service.notification.ApiHook;
import io.gravitee.rest.api.service.notification.ApiProductHook;
import io.gravitee.rest.api.service.notification.ApplicationHook;
import io.gravitee.rest.api.service.notification.NotificationParamsBuilder;
import io.gravitee.rest.api.service.v4.ApiEntrypointService;
import io.gravitee.rest.api.service.v4.ApiSearchService;
import io.gravitee.rest.api.service.v4.ApiTemplateService;
import io.gravitee.rest.api.service.v4.PlanSearchService;
import io.gravitee.rest.api.service.v4.validation.SubscriptionValidationService;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.Collection;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiFunction;
import java.util.stream.Stream;
import org.apache.commons.lang3.time.FastDateFormat;
import org.assertj.core.api.Assertions;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.mockito.stubbing.Answer;
import org.slf4j.LoggerFactory;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * @author David BRASSELY (david.brassely at graviteesource.com)
 * @author GraviteeSource Team
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class SubscriptionServiceTest {

    private static final String SUBSCRIPTION_ID = "my-subscription";
    private static final String APPLICATION_ID = "my-application";
    private static final String PLAN_ID = "my-plan";
    private static final String API_ID = "my-api";
    private static final String PAGE_ID = "my-page-gcu";
    private static final String USER_ID = "user";
    private static final String SUBSCRIBER_ID = "subscriber";
    private static final String RFC_3339_DATE_FORMAT = "yyyy-MM-dd'T'HH:mm:ss.SSSZ";
    private static final FastDateFormat dateFormatter = FastDateFormat.getInstance(RFC_3339_DATE_FORMAT);

    @InjectMocks
    private SubscriptionServiceImpl subscriptionService = new SubscriptionServiceImpl();

    @Mock
    private FederatedSubscriptionStatusCrudService federatedSubscriptionStatusCrudService;

    @Mock
    private PlanSearchService planSearchService;

    @Mock
    private ApplicationService applicationService;

    @Mock
    private ApiSearchService apiSearchService;

    @Mock
    private ApiTemplateService apiTemplateService;

    @Mock
    private ApiKeyService apiKeyService;

    @Mock
    private SubscriptionRepository subscriptionRepository;

    @Mock
    private Subscription subscription;

    private ApplicationEntity application;

    @Mock
    private ApiEntity apiEntity;

    @Mock
    private ApiModel apiModelEntity;

    @Mock
    PrimaryOwnerEntity primaryOwnerEntity;

    @Mock
    private AuditService auditService;

    @Mock
    private NotifierService notifierService;

    @Mock
    private GroupService groupService;

    @Mock
    private InstallationAccessQueryService installationAccessQueryService;

    @Mock
    private UserService userService;

    @Mock
    private PageEntity generalConditionPage;

    @Mock
    private PageService pageService;

    @Mock
    private ApiEntrypointService apiEntrypointService;

    @Mock
    private SubscriptionValidationService subscriptionValidationService;

    @Spy
    private final SubscriptionAdapter subscriptionAdapter = createSubscriptionAdapter();

    @Mock
    private AcceptSubscriptionDomainService acceptSubscriptionDomainService;

    @Mock
    private FederatedMtlsCertificateRulesDomainService federatedMtlsCertificateRulesDomainService;

    @Mock
    private ApplicationPrimaryOwnerDomainService applicationPrimaryOwnerDomainService;

    @Mock
    private CertificateOnlyAccessDomainService certificateOnlyAccessDomainService;

    @Mock
    private RejectSubscriptionDomainService rejectSubscriptionDomainService;

    @Mock
    private EnvironmentService environmentService;

    @Spy
    private ObjectMapper objectMapper = new ObjectMapper();

    private PlanEntity planEntity;

    private io.gravitee.rest.api.model.v4.plan.PlanEntity planEntityV4;

    @Mock
    private ApiKeyRepository apiKeyRepository;

    @Mock
    private ApiProductsRepository apiProductsRepository;

    @Mock
    private MembershipService membershipService;

    @Mock
    private FederatedMtlsWithdrawalDomainService federatedMtlsWithdrawalDomainService;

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
        GraviteeContext.cleanContext();
    }

    @BeforeEach
    public void before() {
        planEntity = new PlanEntity();
        planEntity.setId(PLAN_ID);
        planEntity.setApi(API_ID);
        planEntity.setReferenceId(API_ID);
        planEntity.setReferenceType(GenericPlanEntity.ReferenceType.API);
        planEntity.setEnvironmentId(GraviteeContext.getDefaultEnvironment());

        planEntityV4 = new io.gravitee.rest.api.model.v4.plan.PlanEntity();
        planEntityV4.setId(PLAN_ID);
        planEntityV4.setApiId(API_ID);
        planEntityV4.setReferenceId(API_ID);
        planEntityV4.setReferenceType(GenericPlanEntity.ReferenceType.API);
        planEntityV4.setEnvironmentId(GraviteeContext.getDefaultEnvironment());

        application = new ApplicationEntity();
        application.setId(APPLICATION_ID);
        application.setEnvironmentId(GraviteeContext.getDefaultEnvironment());
    }

    private static SubscriptionAdapter createSubscriptionAdapter() {
        SubscriptionAdapterImpl adapter = new SubscriptionAdapterImpl();
        adapter.setJsonDeserializer(new JacksonJsonDeserializer());
        adapter.setJsonSerializer(new JacksonJsonSerializer());
        return adapter;
    }

    @Test
    public void shouldFindById() throws TechnicalException {
        when(subscription.getStatus()).thenReturn(ACCEPTED);
        when(subscription.getEnvironmentId()).thenReturn(GraviteeContext.getDefaultEnvironment());
        when(subscriptionRepository.findById(SUBSCRIPTION_ID)).thenReturn(Optional.of(subscription));

        final SubscriptionEntity subscriptionEntity = subscriptionService.findById(SUBSCRIPTION_ID);
        assertNotNull(subscriptionEntity);
        assertEquals(GraviteeContext.getDefaultEnvironment(), subscriptionEntity.getEnvironmentId());
    }

    @Test
    public void shouldNotFindByIdBecauseNotExists() throws TechnicalException {
        assertThrows(SubscriptionNotFoundException.class, () -> {
            when(subscriptionRepository.findById(SUBSCRIPTION_ID)).thenReturn(Optional.empty());

            subscriptionService.findById(SUBSCRIPTION_ID);
        });
    }

    @Test
    public void shouldNotFindByIdBecauseTechnicalException() throws TechnicalException {
        assertThrows(TechnicalManagementException.class, () -> {
            when(subscriptionRepository.findById(SUBSCRIPTION_ID)).thenThrow(TechnicalException.class);

            subscriptionService.findById(SUBSCRIPTION_ID);
        });
    }

    @Test
    public void shouldFindByApplication() throws TechnicalException {
        Subscription sub1 = new Subscription();
        sub1.setId("subscription-1");
        sub1.setStatus(ACCEPTED);
        sub1.setApplication(APPLICATION_ID);

        Subscription sub2 = new Subscription();
        sub2.setId("subscription-2");
        sub2.setStatus(REJECTED);
        sub2.setApplication(APPLICATION_ID);

        when(subscriptionRepository.search(SubscriptionCriteria.builder().applications(singleton(APPLICATION_ID)).build())).thenReturn(
            asList(sub1, sub2)
        );

        Collection<SubscriptionEntity> subscriptions = subscriptionService.findByApplicationAndPlan(
            GraviteeContext.getExecutionContext(),
            APPLICATION_ID,
            null
        );

        assertEquals(2, subscriptions.size());
    }

    @Test
    public void should_return_no_subscription_when_user_has_no_active_application() throws TechnicalException {
        SecurityContextHolder.setContext(generateSecurityContext());
        when(applicationService.findByUser(GraviteeContext.getExecutionContext(), "tester")).thenReturn(Set.of());
        Subscription otherUserSubscription = new Subscription();
        otherUserSubscription.setId("other-user-subscription");
        otherUserSubscription.setStatus(ACCEPTED);
        when(subscriptionRepository.search(any(SubscriptionCriteria.class))).thenReturn(List.of(otherUserSubscription));

        Collection<SubscriptionEntity> subscriptions = subscriptionService.findByApplicationAndPlan(
            GraviteeContext.getExecutionContext(),
            null,
            null
        );

        assertThat(subscriptions).isEmpty();
    }

    @Test
    public void should_return_no_subscription_when_not_authenticated_and_no_application_given() throws TechnicalException {
        SecurityContextHolder.clearContext();
        Subscription anySubscription = new Subscription();
        anySubscription.setId("any-subscription");
        anySubscription.setStatus(ACCEPTED);
        when(subscriptionRepository.search(any(SubscriptionCriteria.class))).thenReturn(List.of(anySubscription));

        Collection<SubscriptionEntity> subscriptions = subscriptionService.findByApplicationAndPlan(
            GraviteeContext.getExecutionContext(),
            null,
            null
        );

        assertThat(subscriptions).isEmpty();
    }

    @Test
    public void shouldFindByApi() throws TechnicalException {
        Subscription sub1 = new Subscription();
        sub1.setId("subscription-1");
        sub1.setStatus(ACCEPTED);
        sub1.setApi(API_ID);
        sub1.setReferenceId(API_ID);
        sub1.setReferenceType(io.gravitee.repository.management.model.SubscriptionReferenceType.API);

        Subscription sub2 = new Subscription();
        sub2.setId("subscription-2");
        sub2.setStatus(REJECTED);
        sub2.setApi(API_ID);
        sub2.setReferenceId(API_ID);
        sub2.setReferenceType(io.gravitee.repository.management.model.SubscriptionReferenceType.API);

        when(
            subscriptionRepository.search(
                argThat(
                    criteria ->
                        criteria.getApis() != null &&
                        criteria.getApis().contains(API_ID) &&
                        criteria.getReferenceIds() != null &&
                        criteria.getReferenceIds().contains(API_ID) &&
                        criteria.getReferenceType() == io.gravitee.repository.management.model.SubscriptionReferenceType.API
                )
            )
        ).thenReturn(asList(sub1, sub2));

        Collection<SubscriptionEntity> subscriptions = subscriptionService.findByApi(GraviteeContext.getExecutionContext(), API_ID);

        assertEquals(2, subscriptions.size());
    }

    @Test
    public void shouldNotFindByApplicationBecauseTechnicalException() throws TechnicalException {
        assertThrows(TechnicalManagementException.class, () -> {
            when(subscriptionRepository.search(any(SubscriptionCriteria.class))).thenThrow(TechnicalException.class);

            subscriptionService.findByApplicationAndPlan(GraviteeContext.getExecutionContext(), APPLICATION_ID, null);
        });
    }

    @Test
    public void shouldFindByPlan() throws TechnicalException {
        Subscription sub1 = new Subscription();
        sub1.setId("subscription-1");
        sub1.setStatus(ACCEPTED);

        Subscription sub2 = new Subscription();
        sub2.setId("subscription-2");
        sub2.setStatus(REJECTED);

        when(subscriptionRepository.search(SubscriptionCriteria.builder().plans(singleton(PLAN_ID)).build())).thenReturn(
            asList(sub1, sub2)
        );

        Collection<SubscriptionEntity> subscriptions = subscriptionService.findByPlan(GraviteeContext.getExecutionContext(), PLAN_ID);

        assertEquals(2, subscriptions.size());
    }

    @Test
    public void shouldNotFindByPlanBecauseTechnicalException() throws TechnicalException {
        assertThrows(TechnicalManagementException.class, () -> {
            when(subscriptionRepository.search(any(SubscriptionCriteria.class))).thenThrow(TechnicalException.class);

            subscriptionService.findByPlan(GraviteeContext.getExecutionContext(), PLAN_ID);
        });
    }

    @Test
    public void shouldNotCreateBecausePlanNotPublished() {
        assertThrows(PlanNotYetPublishedException.class, () -> {
            // Stub
            planEntity.setStatus(PlanStatus.STAGING);
            when(planSearchService.findById(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(planEntity);

            // Run
            subscriptionService.create(GraviteeContext.getExecutionContext(), new NewSubscriptionEntity(PLAN_ID, APPLICATION_ID));
        });
    }

    @Test
    public void shouldNotCreateBecausePlanAlreadyClosed() {
        assertThrows(PlanAlreadyClosedException.class, () -> {
            // Stub
            planEntity.setStatus(PlanStatus.CLOSED);
            when(planSearchService.findById(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(planEntity);

            // Run
            subscriptionService.create(GraviteeContext.getExecutionContext(), new NewSubscriptionEntity(PLAN_ID, APPLICATION_ID));
        });
    }

    @Test
    public void shouldNotCreateBecausePlanAlreadyDeprecated() {
        assertThrows(PlanNotSubscribableException.class, () -> {
            // Stub
            planEntity.setStatus(PlanStatus.DEPRECATED);
            when(planSearchService.findById(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(planEntity);

            // Run
            subscriptionService.create(GraviteeContext.getExecutionContext(), new NewSubscriptionEntity(PLAN_ID, APPLICATION_ID));
        });
    }

    @Test
    public void shouldNotCreateBecausePlanKeyless() {
        assertThrows(PlanNotSubscribableException.class, () -> {
            // Stub
            planEntity.setSecurity(PlanSecurityType.KEY_LESS);
            when(planSearchService.findById(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(planEntity);

            // Run
            subscriptionService.create(GraviteeContext.getExecutionContext(), new NewSubscriptionEntity(PLAN_ID, APPLICATION_ID));
        });
    }

    @Test
    public void should_refuse_a_subscription_to_a_federated_plan_not_found_in_provider() throws Exception {
        planEntityV4.setDefinitionVersion(DefinitionVersion.FEDERATED);
        planEntityV4.setStatus(io.gravitee.definition.model.v4.plan.PlanStatus.PUBLISHED);
        planEntityV4.setNotFoundInProviderSince(new Date());
        when(planSearchService.findById(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(planEntityV4);

        var exception = assertThrows(PlanNotSubscribableException.class, () ->
            subscriptionService.create(GraviteeContext.getExecutionContext(), new NewSubscriptionEntity(PLAN_ID, APPLICATION_ID))
        );

        assertTrue(exception.getMessage().contains("not found in the latest version of its provider product"));
        verify(subscriptionRepository, never()).create(any());
    }

    @Test
    public void should_not_transfer_a_subscription_to_a_federated_plan_not_found_in_provider() throws Exception {
        final TransferSubscriptionEntity transferSubscription = new TransferSubscriptionEntity();
        transferSubscription.setId(SUBSCRIPTION_ID);
        transferSubscription.setPlan(PLAN_ID);
        when(subscriptionRepository.findById(SUBSCRIPTION_ID)).thenReturn(Optional.of(subscription));
        when(subscription.getPlan()).thenReturn(PLAN_ID);
        when(subscription.getIdentifier()).thenReturn(API_ID);
        planEntityV4.setDefinitionVersion(DefinitionVersion.FEDERATED);
        planEntityV4.setStatus(io.gravitee.definition.model.v4.plan.PlanStatus.PUBLISHED);
        planEntityV4.setNotFoundInProviderSince(new Date());
        when(planSearchService.findById(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(planEntityV4);

        assertThrows(TransferNotAllowedException.class, () ->
            subscriptionService.transfer(GraviteeContext.getExecutionContext(), transferSubscription, USER_ID)
        );
        verify(subscriptionRepository, never()).update(any());
    }

    @Test
    public void should_not_create_when_plan_belongs_to_another_environment() throws Exception {
        // Stub
        planEntity.setEnvironmentId("another-environment");
        when(planSearchService.findById(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(planEntity);
        when(applicationService.findById(GraviteeContext.getExecutionContext(), APPLICATION_ID)).thenReturn(application);
        when(apiTemplateService.findByIdForTemplates(GraviteeContext.getExecutionContext(), API_ID)).thenReturn(apiModelEntity);
        when(subscriptionRepository.create(any())).thenAnswer(returnsFirstArg());
        SecurityContextHolder.setContext(generateSecurityContext());

        // Run
        assertThrows(PlanNotFoundException.class, () ->
            subscriptionService.create(GraviteeContext.getExecutionContext(), new NewSubscriptionEntity(PLAN_ID, APPLICATION_ID))
        );

        // Verify
        verify(subscriptionRepository, never()).create(any());
    }

    @Test
    public void shouldNotCreateBecauseSharedModeAndExistingApiKeyPlanSubscription() throws Exception {
        assertThrows(PlanNotSubscribableWithSharedApiKeyException.class, () -> {
            final String existingApiKeyPlanId = "existing-api-key-plan";

            planEntity.setSecurity(PlanSecurityType.API_KEY);
            when(planSearchService.findById(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(planEntity);

            application.setApiKeyMode(ApiKeyMode.SHARED);
            when(applicationService.findById(eq(GraviteeContext.getExecutionContext()), eq(APPLICATION_ID))).thenReturn(application);

            PlanEntity existingApiKeyPlan = new PlanEntity();
            existingApiKeyPlan.setId(existingApiKeyPlanId);
            existingApiKeyPlan.setSecurity(PlanSecurityType.API_KEY);
            existingApiKeyPlan.setReferenceId(API_ID);
            existingApiKeyPlan.setReferenceType(GenericPlanEntity.ReferenceType.API);

            Subscription existingSubscription = buildTestSubscription(
                "sub-1",
                API_ID,
                ACCEPTED,
                existingApiKeyPlanId,
                APPLICATION_ID,
                null
            );

            when(planSearchService.findById(GraviteeContext.getExecutionContext(), existingApiKeyPlanId)).thenReturn(existingApiKeyPlan);

            when(
                subscriptionRepository.search(
                    SubscriptionCriteria.builder()
                        .referenceIds(Set.of(API_ID))
                        .referenceType(SubscriptionReferenceType.API)
                        .applications(Set.of(APPLICATION_ID))
                        .build()
                )
            ).thenReturn(List.of(existingSubscription));
            // Run
            subscriptionService.create(GraviteeContext.getExecutionContext(), new NewSubscriptionEntity(PLAN_ID, APPLICATION_ID));
        });
    }

    @Test
    public void shouldNotCreateBecauseExistingMtlsPlanSubscription() throws Exception {
        assertThrows(PlanMtlsAlreadySubscribedException.class, () -> {
            final String existingMtlsPlanId = "existing-mtls-plan";

            planEntity.setSecurity(PlanSecurityType.MTLS);
            when(planSearchService.findById(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(planEntity);

            when(applicationService.findById(eq(GraviteeContext.getExecutionContext()), eq(APPLICATION_ID))).thenReturn(application);

            PlanEntity existingApiKeyPlan = new PlanEntity();
            existingApiKeyPlan.setId(existingMtlsPlanId);
            existingApiKeyPlan.setSecurity(PlanSecurityType.MTLS);
            existingApiKeyPlan.setReferenceId(API_ID);
            existingApiKeyPlan.setReferenceType(GenericPlanEntity.ReferenceType.API);

            Subscription existingSubscription = buildTestSubscription("sub-1", API_ID, ACCEPTED, existingMtlsPlanId, APPLICATION_ID, null);

            when(planSearchService.findById(GraviteeContext.getExecutionContext(), existingMtlsPlanId)).thenReturn(existingApiKeyPlan);

            when(
                subscriptionRepository.search(
                    SubscriptionCriteria.builder()
                        .referenceIds(Set.of(API_ID))
                        .referenceType(SubscriptionReferenceType.API)
                        .applications(Set.of(APPLICATION_ID))
                        .build()
                )
            ).thenReturn(List.of(existingSubscription));
            // Run
            subscriptionService.create(GraviteeContext.getExecutionContext(), new NewSubscriptionEntity(PLAN_ID, APPLICATION_ID));
        });
    }

    @Test
    public void shouldCreateWithoutProcess() throws Exception {
        // Prepare data
        planEntity.setValidation(PlanValidationType.MANUAL);

        // Stub
        when(planSearchService.findById(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(planEntity);
        when(applicationService.findById(GraviteeContext.getExecutionContext(), APPLICATION_ID)).thenReturn(application);
        when(apiTemplateService.findByIdForTemplates(GraviteeContext.getExecutionContext(), API_ID)).thenReturn(apiModelEntity);
        when(subscriptionRepository.create(any())).thenAnswer(returnsFirstArg());

        SecurityContextHolder.setContext(generateSecurityContext());

        final NewSubscriptionEntity newSubscriptionEntity = new NewSubscriptionEntity(PLAN_ID, APPLICATION_ID);

        // Run
        final SubscriptionEntity subscriptionEntity = subscriptionService.create(
            GraviteeContext.getExecutionContext(),
            newSubscriptionEntity
        );

        // Verify
        ArgumentCaptor<Subscription> subscriptionCaptor = ArgumentCaptor.forClass(Subscription.class);
        verify(subscriptionRepository, times(1)).create(subscriptionCaptor.capture());
        verify(subscriptionRepository, never()).update(any(Subscription.class));
        verifyNoInteractions(rejectSubscriptionDomainService, acceptSubscriptionDomainService);
        verify(subscriptionValidationService, times(1)).validateAndSanitize(any(), eq(newSubscriptionEntity));
        assertNotNull(subscriptionEntity.getId());
        assertNotNull(subscriptionEntity.getApplication());
        assertNotNull(subscriptionEntity.getCreatedAt());

        // Verify referenceId and referenceType are set (fallback to API_ID and API type for legacy plans)
        Subscription createdSubscription = subscriptionCaptor.getValue();
        assertEquals(API_ID, createdSubscription.getReferenceId());
        assertEquals(SubscriptionReferenceType.API, createdSubscription.getReferenceType());
    }

    @Test
    public void should_refuse_to_create_a_subscription_for_an_application_whose_primary_owner_is_suspended() throws Exception {
        planEntity.setValidation(PlanValidationType.AUTO);
        when(planSearchService.findById(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(planEntity);
        when(applicationService.findById(GraviteeContext.getExecutionContext(), APPLICATION_ID)).thenReturn(application);
        doThrow(new ApplicationPrimaryOwnerSuspendedException(APPLICATION_ID))
            .when(applicationPrimaryOwnerDomainService)
            .assertNotSuspended(GraviteeContext.getExecutionContext().getOrganizationId(), APPLICATION_ID);

        assertThrows(ApplicationPrimaryOwnerSuspendedException.class, () ->
            subscriptionService.create(GraviteeContext.getExecutionContext(), new NewSubscriptionEntity(PLAN_ID, APPLICATION_ID))
        );
        verify(subscriptionRepository, never()).create(any());
        verifyNoInteractions(acceptSubscriptionDomainService);
    }

    @Test
    public void shouldCreateWithReferenceIdAndReferenceTypeForApiProductPlan() throws Exception {
        // Prepare data - API Product plan with referenceId and referenceType
        String apiProductId = "api-product-id";

        // Use planEntityV4 which supports referenceId and referenceType
        planEntityV4.setValidation(MANUAL);
        planEntityV4.setReferenceId(apiProductId);
        planEntityV4.setReferenceType(io.gravitee.rest.api.model.v4.plan.GenericPlanEntity.ReferenceType.API_PRODUCT);

        // Stub
        when(planSearchService.findById(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(planEntityV4);
        when(applicationService.findById(GraviteeContext.getExecutionContext(), APPLICATION_ID)).thenReturn(application);
        when(subscriptionRepository.create(any())).thenAnswer(returnsFirstArg());
        ApiProduct apiProduct = new ApiProduct();
        apiProduct.setId(apiProductId);
        apiProduct.setName("API Product");
        when(apiProductsRepository.findById(apiProductId)).thenReturn(Optional.of(apiProduct));

        SecurityContextHolder.setContext(generateSecurityContext());

        final NewSubscriptionEntity newSubscriptionEntity = new NewSubscriptionEntity(PLAN_ID, APPLICATION_ID);

        // Run
        final SubscriptionEntity subscriptionEntity = subscriptionService.create(
            GraviteeContext.getExecutionContext(),
            newSubscriptionEntity
        );

        // Verify
        ArgumentCaptor<Subscription> subscriptionCaptor = ArgumentCaptor.forClass(Subscription.class);
        verify(subscriptionRepository, times(1)).create(subscriptionCaptor.capture());
        verify(subscriptionRepository, never()).update(any(Subscription.class));
        verifyNoInteractions(rejectSubscriptionDomainService, acceptSubscriptionDomainService);
        verify(subscriptionValidationService, times(1)).validateAndSanitize(any(), eq(newSubscriptionEntity));
        // Verify apiTemplateService is NOT called for API Product subscriptions
        verify(apiTemplateService, never()).findByIdForTemplates(any(), anyString());
        verify(notifierService).trigger(
            eq(GraviteeContext.getExecutionContext()),
            eq(ApiProductHook.SUBSCRIPTION_NEW),
            eq(apiProductId),
            anyMap()
        );
        verify(notifierService).trigger(
            eq(GraviteeContext.getExecutionContext()),
            eq(ApplicationHook.SUBSCRIPTION_NEW),
            eq(APPLICATION_ID),
            anyMap()
        );
        assertNotNull(subscriptionEntity.getId());
        assertNotNull(subscriptionEntity.getApplication());
        assertNotNull(subscriptionEntity.getCreatedAt());

        // Verify referenceId and referenceType are set from plan
        Subscription createdSubscription = subscriptionCaptor.getValue();
        assertEquals(apiProductId, createdSubscription.getReferenceId());
        assertEquals(SubscriptionReferenceType.API_PRODUCT, createdSubscription.getReferenceType());
    }

    private static final String OAUTH2_CLIENT_ID_REQUIRED = "A client_id is required to subscribe to an OAuth2 or JWT plan.";
    private static final String OAUTH2_OR_JWT_ALREADY_SUBSCRIBED =
        "An other OAuth2 or JWT plan is already subscribed by the same application.";

    @Test
    public void shouldRefuseOAuth2ApiProductSubscriptionWithoutClientId() throws Exception {
        String apiProductId = "api-product-id";
        when(planSearchService.findById(any(), anyString())).thenReturn(productPlan(PLAN_ID, apiProductId, "oauth2"));
        when(applicationService.findById(GraviteeContext.getExecutionContext(), APPLICATION_ID)).thenReturn(application);
        when(subscriptionRepository.search(any(SubscriptionCriteria.class))).thenReturn(List.of());

        PlanNotSubscribableException exception = assertThrows(PlanNotSubscribableException.class, () ->
            subscriptionService.create(GraviteeContext.getExecutionContext(), new NewSubscriptionEntity(PLAN_ID, APPLICATION_ID))
        );

        assertEquals(OAUTH2_CLIENT_ID_REQUIRED, exception.getMessage());
    }

    @Test
    public void shouldRefuseJwtApiProductSubscriptionWithoutClientIdWithTheSameMessage() throws Exception {
        String apiProductId = "api-product-id";
        when(planSearchService.findById(any(), anyString())).thenReturn(productPlan(PLAN_ID, apiProductId, "jwt"));
        when(applicationService.findById(GraviteeContext.getExecutionContext(), APPLICATION_ID)).thenReturn(application);
        when(subscriptionRepository.search(any(SubscriptionCriteria.class))).thenReturn(List.of());

        PlanNotSubscribableException exception = assertThrows(PlanNotSubscribableException.class, () ->
            subscriptionService.create(GraviteeContext.getExecutionContext(), new NewSubscriptionEntity(PLAN_ID, APPLICATION_ID))
        );

        assertEquals(OAUTH2_CLIENT_ID_REQUIRED, exception.getMessage());
    }

    @Test
    public void shouldStoreClientIdWhenSubscribingToOAuth2ApiProductPlan() throws Exception {
        String apiProductId = "api-product-id";
        when(planSearchService.findById(any(), anyString())).thenReturn(productPlan(PLAN_ID, apiProductId, "oauth2"));
        when(subscriptionRepository.search(any(SubscriptionCriteria.class))).thenReturn(List.of());
        when(subscriptionRepository.create(any())).thenAnswer(returnsFirstArg());
        SecurityContextHolder.setContext(generateSecurityContext());

        ApplicationSettings settings = new ApplicationSettings();
        SimpleApplicationSettings clientSettings = new SimpleApplicationSettings();
        clientSettings.setClientId("product-client");
        settings.setApp(clientSettings);
        application.setType("SIMPLE");
        application.setSettings(settings);
        when(applicationService.findById(GraviteeContext.getExecutionContext(), APPLICATION_ID)).thenReturn(application);

        subscriptionService.create(GraviteeContext.getExecutionContext(), new NewSubscriptionEntity(PLAN_ID, APPLICATION_ID));

        ArgumentCaptor<Subscription> subscriptionCaptor = ArgumentCaptor.forClass(Subscription.class);
        verify(subscriptionRepository).create(subscriptionCaptor.capture());
        assertEquals("product-client", subscriptionCaptor.getValue().getClientId());
        assertEquals(apiProductId, subscriptionCaptor.getValue().getReferenceId());
        assertEquals(SubscriptionReferenceType.API_PRODUCT, subscriptionCaptor.getValue().getReferenceType());
    }

    @Test
    public void shouldRefuseOAuth2ApiProductSubscriptionWhenJwtPlanIsAlreadySubscribed() throws Exception {
        String apiProductId = "api-product-id";
        Subscription existing = new Subscription();
        existing.setId("jwt-subscription");
        existing.setPlan("jwt-plan");
        existing.setStatus(ACCEPTED);
        existing.setApplication(APPLICATION_ID);

        when(planSearchService.findById(any(), anyString())).thenAnswer(invocation -> {
            String planId = invocation.getArgument(1);
            return productPlan(planId, apiProductId, "jwt-plan".equals(planId) ? "jwt" : "oauth2");
        });
        when(applicationService.findById(GraviteeContext.getExecutionContext(), APPLICATION_ID)).thenReturn(applicationWithClientId());
        when(subscriptionRepository.search(any(SubscriptionCriteria.class))).thenReturn(List.of(existing));

        PlanOAuth2OrJWTAlreadySubscribedException exception = assertThrows(PlanOAuth2OrJWTAlreadySubscribedException.class, () ->
            subscriptionService.create(GraviteeContext.getExecutionContext(), new NewSubscriptionEntity(PLAN_ID, APPLICATION_ID))
        );

        assertEquals(OAUTH2_OR_JWT_ALREADY_SUBSCRIBED, exception.getMessage());
        verify(subscriptionRepository, never()).create(any());
    }

    @Test
    public void shouldAllowOAuth2ApiProductSubscriptionWhenOnlyApiKeySubscriptionExists() throws Exception {
        String apiProductId = "api-product-id";
        Subscription existing = new Subscription();
        existing.setId("api-key-subscription");
        existing.setPlan("api-key-plan");
        existing.setStatus(ACCEPTED);
        existing.setApplication(APPLICATION_ID);

        when(planSearchService.findById(any(), anyString())).thenAnswer(invocation -> {
            String planId = invocation.getArgument(1);
            return productPlan(planId, apiProductId, "api-key-plan".equals(planId) ? "api-key" : "oauth2");
        });
        when(subscriptionRepository.search(any(SubscriptionCriteria.class))).thenReturn(List.of(existing));
        when(subscriptionRepository.create(any())).thenAnswer(returnsFirstArg());
        when(applicationService.findById(GraviteeContext.getExecutionContext(), APPLICATION_ID)).thenReturn(applicationWithClientId());
        SecurityContextHolder.setContext(generateSecurityContext());

        subscriptionService.create(GraviteeContext.getExecutionContext(), new NewSubscriptionEntity(PLAN_ID, APPLICATION_ID));

        ArgumentCaptor<Subscription> subscriptionCaptor = ArgumentCaptor.forClass(Subscription.class);
        verify(subscriptionRepository).create(subscriptionCaptor.capture());
        assertEquals("product-client", subscriptionCaptor.getValue().getClientId());
    }

    @Test
    public void shouldAcceptOAuth2ApiProductSubscription() throws Exception {
        String apiProductId = "api-product-id";
        Subscription subscription = buildTestSubscription(
            SUBSCRIPTION_ID,
            apiProductId,
            PENDING,
            PLAN_ID,
            APPLICATION_ID,
            SUBSCRIBER_ID,
            SubscriptionReferenceType.API_PRODUCT
        );
        when(subscriptionRepository.findById(SUBSCRIPTION_ID)).thenReturn(Optional.of(subscription));
        when(planSearchService.findById(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(
            productPlan(PLAN_ID, apiProductId, "oauth2")
        );
        when(acceptSubscriptionDomainService.autoAccept(any(String.class), any(), any(), any(), any(), any())).thenAnswer(invocation -> {
            Subscription stored = subscriptionRepository.findById(invocation.getArgument(0)).orElseThrow();
            GenericPlanEntity plan = planSearchService.findById(GraviteeContext.getExecutionContext(), stored.getPlan());
            if (
                stored.getReferenceType() != SubscriptionReferenceType.API_PRODUCT ||
                plan.getPlanSecurity() == null ||
                !"oauth2".equals(plan.getPlanSecurity().getType())
            ) {
                throw new AssertionError("expected an OAuth2 API Product subscription");
            }
            return io.gravitee.apim.core.subscription.model.SubscriptionEntity.builder()
                .id(stored.getId())
                .status(io.gravitee.apim.core.subscription.model.SubscriptionEntity.Status.ACCEPTED)
                .planId(stored.getPlan())
                .referenceId(stored.getReferenceId())
                .referenceType(io.gravitee.apim.core.subscription.model.SubscriptionReferenceType.API_PRODUCT)
                .build();
        });
        ProcessSubscriptionEntity processSubscription = new ProcessSubscriptionEntity();
        processSubscription.setId(SUBSCRIPTION_ID);
        processSubscription.setAccepted(true);

        SubscriptionEntity accepted = subscriptionService.process(GraviteeContext.getExecutionContext(), processSubscription, USER_ID);

        assertEquals(SubscriptionStatus.ACCEPTED, accepted.getStatus());
        assertEquals(apiProductId, accepted.getReferenceId());
        assertEquals(SubscriptionReferenceType.API_PRODUCT.name(), accepted.getReferenceType());
        assertEquals(PLAN_ID, accepted.getPlan());
        verify(acceptSubscriptionDomainService).autoAccept(eq(SUBSCRIPTION_ID), any(), eq(null), eq(null), eq(null), any());
    }

    @Test
    public void shouldPauseOAuth2ApiProductSubscription() throws Exception {
        String apiProductId = "api-product-id";
        Subscription subscription = buildTestSubscription(
            SUBSCRIPTION_ID,
            apiProductId,
            ACCEPTED,
            PLAN_ID,
            APPLICATION_ID,
            SUBSCRIBER_ID,
            SubscriptionReferenceType.API_PRODUCT
        );
        when(subscriptionRepository.findById(SUBSCRIPTION_ID)).thenReturn(Optional.of(subscription));
        when(subscriptionRepository.update(any())).thenAnswer(returnsFirstArg());
        when(apiKeyService.findBySubscription(GraviteeContext.getExecutionContext(), SUBSCRIPTION_ID)).thenReturn(List.of());
        when(planSearchService.findById(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(
            productPlan(PLAN_ID, apiProductId, "oauth2")
        );
        when(applicationService.findById(GraviteeContext.getExecutionContext(), APPLICATION_ID)).thenReturn(application);
        ApiProduct apiProduct = new ApiProduct();
        apiProduct.setId(apiProductId);
        apiProduct.setName("API Product");
        when(apiProductsRepository.findById(apiProductId)).thenReturn(Optional.of(apiProduct));

        SubscriptionEntity paused = subscriptionService.pause(GraviteeContext.getExecutionContext(), SUBSCRIPTION_ID);

        assertEquals(SubscriptionStatus.PAUSED, paused.getStatus());
        verify(apiTemplateService, never()).findByIdForTemplates(any(), anyString());
        verify(notifierService).trigger(
            eq(GraviteeContext.getExecutionContext()),
            eq(ApiProductHook.SUBSCRIPTION_PAUSED),
            eq(apiProductId),
            anyMap()
        );
    }

    private io.gravitee.rest.api.model.v4.plan.PlanEntity productPlan(String planId, String apiProductId, String securityType) {
        io.gravitee.rest.api.model.v4.plan.PlanEntity plan = new io.gravitee.rest.api.model.v4.plan.PlanEntity();
        plan.setId(planId);
        plan.setReferenceId(apiProductId);
        plan.setReferenceType(GenericPlanEntity.ReferenceType.API_PRODUCT);
        plan.setEnvironmentId(GraviteeContext.getDefaultEnvironment());
        plan.setMode(PlanMode.STANDARD);
        plan.setStatus(io.gravitee.definition.model.v4.plan.PlanStatus.PUBLISHED);
        plan.setValidation(MANUAL);
        plan.setSecurity(io.gravitee.definition.model.v4.plan.PlanSecurity.builder().type(securityType).build());
        return plan;
    }

    private ApplicationEntity applicationWithClientId() {
        ApplicationSettings settings = new ApplicationSettings();
        SimpleApplicationSettings clientSettings = new SimpleApplicationSettings();
        clientSettings.setClientId("product-client");
        settings.setApp(clientSettings);
        ApplicationEntity subscriber = new ApplicationEntity();
        subscriber.setId(APPLICATION_ID);
        subscriber.setType("SIMPLE");
        subscriber.setSettings(settings);
        subscriber.setEnvironmentId(GraviteeContext.getDefaultEnvironment());
        return subscriber;
    }

    @Test
    public void shouldPauseApiProductSubscription() throws Exception {
        String apiProductId = "api-product-id";
        Subscription subscription = buildTestSubscription(
            SUBSCRIPTION_ID,
            apiProductId,
            ACCEPTED,
            PLAN_ID,
            APPLICATION_ID,
            SUBSCRIBER_ID,
            SubscriptionReferenceType.API_PRODUCT
        );
        subscription.setEndingAt(new Date());

        final ApiKeyEntity apiKey = new ApiKeyEntity();
        apiKey.setKey("api-key");
        apiKey.setRevoked(false);

        planEntityV4.setReferenceId(apiProductId);
        planEntityV4.setReferenceType(io.gravitee.rest.api.model.v4.plan.GenericPlanEntity.ReferenceType.API_PRODUCT);

        when(subscriptionRepository.findById(SUBSCRIPTION_ID)).thenReturn(Optional.of(subscription));
        when(subscriptionRepository.update(subscription)).thenReturn(subscription);
        when(apiKeyService.findBySubscription(GraviteeContext.getExecutionContext(), SUBSCRIPTION_ID)).thenReturn(singletonList(apiKey));
        when(planSearchService.findById(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(planEntityV4);
        when(applicationService.findById(GraviteeContext.getExecutionContext(), APPLICATION_ID)).thenReturn(application);
        ApiProduct apiProduct = new ApiProduct();
        apiProduct.setId(apiProductId);
        apiProduct.setName("API Product");
        when(apiProductsRepository.findById(apiProductId)).thenReturn(Optional.of(apiProduct));
        application.setPrimaryOwner(new PrimaryOwnerEntity());

        subscriptionService.pause(GraviteeContext.getExecutionContext(), SUBSCRIPTION_ID);

        verify(apiKeyService).update(GraviteeContext.getExecutionContext(), apiKey);
        verify(apiTemplateService, never()).findByIdForTemplates(any(), anyString());
        verify(notifierService).trigger(
            eq(GraviteeContext.getExecutionContext()),
            eq(ApiProductHook.SUBSCRIPTION_PAUSED),
            eq(apiProductId),
            anyMap()
        );
        verify(notifierService).trigger(
            eq(GraviteeContext.getExecutionContext()),
            eq(ApplicationHook.SUBSCRIPTION_PAUSED),
            eq(APPLICATION_ID),
            anyMap()
        );
    }

    @Test
    public void shouldResumeApiProductSubscription() throws Exception {
        String apiProductId = "api-product-id";
        Subscription subscription = buildTestSubscription(
            SUBSCRIPTION_ID,
            apiProductId,
            PAUSED,
            PLAN_ID,
            APPLICATION_ID,
            SUBSCRIBER_ID,
            SubscriptionReferenceType.API_PRODUCT
        );

        final ApiKeyEntity apiKey = new ApiKeyEntity();
        apiKey.setKey("api-key");
        apiKey.setRevoked(false);

        planEntityV4.setReferenceId(apiProductId);
        planEntityV4.setReferenceType(io.gravitee.rest.api.model.v4.plan.GenericPlanEntity.ReferenceType.API_PRODUCT);

        when(subscriptionRepository.findById(SUBSCRIPTION_ID)).thenReturn(Optional.of(subscription));
        when(subscriptionRepository.update(subscription)).thenReturn(subscription);
        when(apiKeyService.findBySubscription(GraviteeContext.getExecutionContext(), SUBSCRIPTION_ID)).thenReturn(singletonList(apiKey));
        when(planSearchService.findById(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(planEntityV4);
        when(applicationService.findById(GraviteeContext.getExecutionContext(), APPLICATION_ID)).thenReturn(application);
        ApiProduct apiProduct = new ApiProduct();
        apiProduct.setId(apiProductId);
        apiProduct.setName("API Product");
        when(apiProductsRepository.findById(apiProductId)).thenReturn(Optional.of(apiProduct));
        application.setPrimaryOwner(new PrimaryOwnerEntity());

        subscriptionService.resume(GraviteeContext.getExecutionContext(), SUBSCRIPTION_ID);

        verify(apiKeyService).update(GraviteeContext.getExecutionContext(), apiKey);
        verify(apiTemplateService, never()).findByIdForTemplates(any(), anyString());
        verify(notifierService).trigger(
            eq(GraviteeContext.getExecutionContext()),
            eq(ApiProductHook.SUBSCRIPTION_RESUMED),
            eq(apiProductId),
            anyMap()
        );
        verify(notifierService).trigger(
            eq(GraviteeContext.getExecutionContext()),
            eq(ApplicationHook.SUBSCRIPTION_RESUMED),
            eq(APPLICATION_ID),
            anyMap()
        );
    }

    @Test
    public void shouldUpdateApiProductSubscription() throws Exception {
        String apiProductId = "api-product-id";
        UpdateSubscriptionEntity updatedSubscription = new UpdateSubscriptionEntity();
        updatedSubscription.setId(SUBSCRIPTION_ID);

        Subscription subscription = buildTestSubscription(
            SUBSCRIPTION_ID,
            apiProductId,
            ACCEPTED,
            PLAN_ID,
            APPLICATION_ID,
            SUBSCRIBER_ID,
            SubscriptionReferenceType.API_PRODUCT
        );

        planEntityV4.setReferenceId(apiProductId);
        planEntityV4.setReferenceType(io.gravitee.rest.api.model.v4.plan.GenericPlanEntity.ReferenceType.API_PRODUCT);

        when(subscriptionRepository.findById(SUBSCRIPTION_ID)).thenReturn(Optional.of(subscription));
        when(subscriptionRepository.update(any())).thenAnswer(returnsFirstArg());
        when(planSearchService.findById(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(planEntityV4);

        subscriptionService.update(GraviteeContext.getExecutionContext(), updatedSubscription);

        verify(subscriptionRepository, times(1)).update(any(Subscription.class));
        verify(apiKeyService, never()).findBySubscription(GraviteeContext.getExecutionContext(), SUBSCRIPTION_ID);
        verify(subscriptionValidationService, times(1)).validateAndSanitize(any(), any(UpdateSubscriptionEntity.class), eq(APPLICATION_ID));
    }

    @Test
    public void shouldFailApiProductSubscription() throws TechnicalException {
        String apiProductId = "api-product-id";
        Subscription subscription = buildTestSubscription(
            SUBSCRIPTION_ID,
            apiProductId,
            ACCEPTED,
            PLAN_ID,
            APPLICATION_ID,
            SUBSCRIBER_ID,
            SubscriptionReferenceType.API_PRODUCT
        );
        subscription.setId(SUBSCRIPTION_ID);
        final long yesterday = Instant.now().minus(1, ChronoUnit.DAYS).toEpochMilli();
        final Date initialUpdateDate = new Date(yesterday);
        subscription.setUpdatedAt(initialUpdateDate);

        EnvironmentEntity environmentEntity = new EnvironmentEntity();
        environmentEntity.setId("DEFAULT");
        environmentEntity.setOrganizationId("DEFAULT");

        planEntityV4.setId(PLAN_ID);
        planEntityV4.setReferenceId(apiProductId);
        planEntityV4.setReferenceType(io.gravitee.rest.api.model.v4.plan.GenericPlanEntity.ReferenceType.API_PRODUCT);

        ApplicationEntity applicationEntity = mock(ApplicationEntity.class);
        PrimaryOwnerEntity primaryOwnerEntity = mock(PrimaryOwnerEntity.class);

        when(subscriptionRepository.findById(SUBSCRIPTION_ID)).thenReturn(Optional.of(subscription));
        when(subscriptionRepository.update(subscription)).thenReturn(subscription);
        when(environmentService.findById(any())).thenReturn(environmentEntity);
        when(planSearchService.findById(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(planEntityV4);
        when(applicationService.findById(any(), any())).thenReturn(applicationEntity);
        when(applicationEntity.getPrimaryOwner()).thenReturn(primaryOwnerEntity);
        when(applicationEntity.getId()).thenReturn(APPLICATION_ID);
        ApiProduct apiProduct = new ApiProduct();
        apiProduct.setId(apiProductId);
        apiProduct.setName("API Product");
        when(apiProductsRepository.findById(apiProductId)).thenReturn(Optional.of(apiProduct));

        final String failureCause = "💥 Endpoint not available";
        subscriptionService.fail(SUBSCRIPTION_ID, failureCause);

        verify(subscriptionRepository).findById(SUBSCRIPTION_ID);
        ArgumentCaptor<Subscription> subscriptionCaptor = ArgumentCaptor.forClass(Subscription.class);
        verify(subscriptionRepository).update(subscriptionCaptor.capture());

        final Subscription subscriptionCaptured = subscriptionCaptor.getValue();
        assertThat(subscriptionCaptured.getConsumerPausedAt()).isNull();
        assertThat(subscriptionCaptured.getConsumerStatus()).isEqualTo(Subscription.ConsumerStatus.FAILURE);
        assertThat(subscriptionCaptured.getFailureCause()).isEqualTo(failureCause);
        assertThat(subscriptionCaptured.getUpdatedAt()).isAfter(initialUpdateDate);
        verify(apiTemplateService, never()).findByIdForTemplates(any(), anyString());
        verify(notifierService).trigger(
            eq(GraviteeContext.getExecutionContext()),
            eq(ApiProductHook.SUBSCRIPTION_FAILED),
            eq(apiProductId),
            anyMap()
        );
        verify(notifierService).trigger(
            eq(GraviteeContext.getExecutionContext()),
            eq(ApplicationHook.SUBSCRIPTION_FAILED),
            eq(APPLICATION_ID),
            anyMap()
        );
    }

    @Test
    public void shouldCreateWithClientCertificateForMtlsPlan() throws Exception {
        // Prepare data
        planEntity.setValidation(PlanValidationType.MANUAL);
        planEntity.setSecurity(PlanSecurityType.MTLS);
        application.setSettings(ApplicationSettings.builder().tls(TlsSettings.builder().clientCertificate("certificate").build()).build());

        // Stub
        when(planSearchService.findById(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(planEntity);
        when(applicationService.findById(GraviteeContext.getExecutionContext(), APPLICATION_ID)).thenReturn(application);
        when(apiTemplateService.findByIdForTemplates(GraviteeContext.getExecutionContext(), API_ID)).thenReturn(apiModelEntity);
        when(subscriptionRepository.create(any())).thenAnswer(returnsFirstArg());

        SecurityContextHolder.setContext(generateSecurityContext());

        final NewSubscriptionEntity newSubscriptionEntity = new NewSubscriptionEntity(PLAN_ID, APPLICATION_ID);

        // Run
        final SubscriptionEntity subscriptionEntity = subscriptionService.create(
            GraviteeContext.getExecutionContext(),
            newSubscriptionEntity
        );

        // Verify
        ArgumentCaptor<Subscription> subscriptionArgumentCaptor = ArgumentCaptor.forClass(Subscription.class);
        verify(subscriptionRepository, times(1)).create(subscriptionArgumentCaptor.capture());
        verify(subscriptionRepository, never()).update(any(Subscription.class));
        verifyNoInteractions(rejectSubscriptionDomainService, acceptSubscriptionDomainService);
        verify(subscriptionValidationService, times(1)).validateAndSanitize(any(), eq(newSubscriptionEntity));
        assertThat(subscriptionEntity.getId()).isNotNull();
        assertThat(subscriptionEntity.getApplication()).isNotNull();
        assertThat(subscriptionEntity.getCreatedAt()).isNotNull();
        assertThat(subscriptionEntity.getClientCertificate()).isEqualTo("certificate");
        assertThat(subscriptionArgumentCaptor.getValue().getClientCertificate()).isEqualTo(
            Base64.getEncoder().encodeToString("certificate".getBytes())
        );
    }

    @Test
    public void shouldRecordTheApplicationCommonNameOnAFederatedMtlsSubscription() throws Exception {
        planEntity.setSecurity(PlanSecurityType.MTLS);
        application.setSettings(ApplicationSettings.builder().tls(TlsSettings.builder().clientCertificate("certificate").build()).build());
        when(planSearchService.findById(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(planEntity);
        when(applicationService.findById(GraviteeContext.getExecutionContext(), APPLICATION_ID)).thenReturn(application);
        when(apiTemplateService.findByIdForTemplates(GraviteeContext.getExecutionContext(), API_ID)).thenReturn(apiModelEntity);
        when(subscriptionRepository.create(any())).thenAnswer(returnsFirstArg());
        when(federatedMtlsCertificateRulesDomainService.checkSubscribe(eq(PLAN_ID), eq(APPLICATION_ID), any())).thenReturn(
            Optional.of("consumer_alpha")
        );
        SecurityContextHolder.setContext(generateSecurityContext());

        subscriptionService.create(GraviteeContext.getExecutionContext(), new NewSubscriptionEntity(PLAN_ID, APPLICATION_ID));

        ArgumentCaptor<Subscription> created = ArgumentCaptor.forClass(Subscription.class);
        verify(subscriptionRepository).create(created.capture());
        assertThat(created.getValue().getFederatedMtlsCommonName()).isEqualTo("consumer_alpha");
        assertThat(created.getValue().getMetadata()).as("no metadata sent, none stored").isNull();
        ArgumentCaptor<AuditInfo> caller = ArgumentCaptor.forClass(AuditInfo.class);
        verify(federatedMtlsCertificateRulesDomainService, times(2)).checkSubscribe(eq(PLAN_ID), eq(APPLICATION_ID), caller.capture());
        assertThat(caller.getValue().organizationId()).isEqualTo(GraviteeContext.getExecutionContext().getOrganizationId());
        assertThat(caller.getValue().environmentId()).isEqualTo(GraviteeContext.getExecutionContext().getEnvironmentId());
        assertThat(caller.getValue().actor()).isNotNull();
        verify(subscriptionRepository, never()).delete(any());
        verify(certificateOnlyAccessDomainService).holdReason(PLAN_ID);
    }

    @Test
    public void should_not_create_a_federated_mtls_subscription_while_certificate_only_access_is_not_confirmed() throws Exception {
        planEntity.setSecurity(PlanSecurityType.MTLS);
        application.setSettings(ApplicationSettings.builder().tls(TlsSettings.builder().clientCertificate("certificate").build()).build());
        when(planSearchService.findById(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(planEntity);
        when(applicationService.findById(GraviteeContext.getExecutionContext(), APPLICATION_ID)).thenReturn(application);
        when(certificateOnlyAccessDomainService.holdReason(PLAN_ID)).thenReturn(
            Optional.of("certificate-only access is not confirmed: Broker of Orders could not be resolved")
        );
        SecurityContextHolder.setContext(generateSecurityContext());

        assertThatThrownBy(() ->
            subscriptionService.create(GraviteeContext.getExecutionContext(), new NewSubscriptionEntity(PLAN_ID, APPLICATION_ID))
        )
            .isInstanceOf(ValidationDomainException.class)
            .hasMessage("Subscribing to a federated mTLS plan is refused: the plan does not accept new subscriptions for now")
            .satisfies(error -> assertThat(error.getMessage()).doesNotContain("Orders", "certificate-only"));
        verify(subscriptionRepository, never()).create(any());
        verify(federatedMtlsCertificateRulesDomainService, never()).checkSubscribe(any(), any(), any());
    }

    @Test
    public void should_delete_the_provider_status_with_the_subscription() throws Exception {
        when(subscriptionRepository.findById(SUBSCRIPTION_ID)).thenReturn(Optional.of(subscription));

        subscriptionService.delete(GraviteeContext.getExecutionContext(), SUBSCRIPTION_ID);

        InOrder inOrder = inOrder(subscriptionRepository, federatedSubscriptionStatusCrudService);
        inOrder.verify(subscriptionRepository).delete(SUBSCRIPTION_ID);
        inOrder.verify(federatedSubscriptionStatusCrudService).delete(SUBSCRIPTION_ID);
    }

    @Test
    public void shouldRemoveAFederatedMtlsSubscriptionWhenACertificateWithAnotherCnWasStoredMeanwhile() throws Exception {
        planEntity.setSecurity(PlanSecurityType.MTLS);
        application.setSettings(ApplicationSettings.builder().tls(TlsSettings.builder().clientCertificate("certificate").build()).build());
        when(planSearchService.findById(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(planEntity);
        when(applicationService.findById(GraviteeContext.getExecutionContext(), APPLICATION_ID)).thenReturn(application);
        when(subscriptionRepository.create(any())).thenAnswer(returnsFirstArg());
        // The second check runs once the subscription is stored and sees the certificate written in between.
        when(federatedMtlsCertificateRulesDomainService.checkSubscribe(eq(PLAN_ID), eq(APPLICATION_ID), any()))
            .thenReturn(Optional.of("consumer_alpha"))
            .thenThrow(new ValidationDomainException("the active certificates must share one CN"));
        SecurityContextHolder.setContext(generateSecurityContext());

        assertThatThrownBy(() ->
            subscriptionService.create(GraviteeContext.getExecutionContext(), new NewSubscriptionEntity(PLAN_ID, APPLICATION_ID))
        )
            .isInstanceOf(ValidationDomainException.class)
            .hasMessageContaining("one CN");
        ArgumentCaptor<Subscription> created = ArgumentCaptor.forClass(Subscription.class);
        verify(subscriptionRepository).create(created.capture());
        verify(subscriptionRepository).delete(created.getValue().getId());
    }

    @Test
    public void shouldRemoveAFederatedMtlsSubscriptionWhenTheCnChangedMeanwhile() throws Exception {
        planEntity.setSecurity(PlanSecurityType.MTLS);
        application.setSettings(ApplicationSettings.builder().tls(TlsSettings.builder().clientCertificate("certificate").build()).build());
        when(planSearchService.findById(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(planEntity);
        when(applicationService.findById(GraviteeContext.getExecutionContext(), APPLICATION_ID)).thenReturn(application);
        when(subscriptionRepository.create(any())).thenAnswer(returnsFirstArg());
        when(federatedMtlsCertificateRulesDomainService.checkSubscribe(eq(PLAN_ID), eq(APPLICATION_ID), any()))
            .thenReturn(Optional.of("consumer_alpha"))
            .thenReturn(Optional.of("consumer_beta"));
        SecurityContextHolder.setContext(generateSecurityContext());

        assertThatThrownBy(() ->
            subscriptionService.create(GraviteeContext.getExecutionContext(), new NewSubscriptionEntity(PLAN_ID, APPLICATION_ID))
        )
            .isInstanceOf(ValidationDomainException.class)
            .hasMessageContaining("changed while subscribing");
        ArgumentCaptor<Subscription> created = ArgumentCaptor.forClass(Subscription.class);
        verify(subscriptionRepository).create(created.capture());
        verify(subscriptionRepository).delete(created.getValue().getId());
    }

    @Test
    public void shouldKeepTheCnRefusalWhenRemovingTheSubscriptionFails() throws Exception {
        planEntity.setSecurity(PlanSecurityType.MTLS);
        application.setSettings(ApplicationSettings.builder().tls(TlsSettings.builder().clientCertificate("certificate").build()).build());
        when(planSearchService.findById(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(planEntity);
        when(applicationService.findById(GraviteeContext.getExecutionContext(), APPLICATION_ID)).thenReturn(application);
        when(subscriptionRepository.create(any())).thenAnswer(returnsFirstArg());
        when(federatedMtlsCertificateRulesDomainService.checkSubscribe(eq(PLAN_ID), eq(APPLICATION_ID), any()))
            .thenReturn(Optional.of("consumer_alpha"))
            .thenReturn(Optional.of("consumer_beta"));
        doThrow(new TechnicalException("storage unavailable")).when(subscriptionRepository).delete(any());
        SecurityContextHolder.setContext(generateSecurityContext());

        assertThatThrownBy(() ->
            subscriptionService.create(GraviteeContext.getExecutionContext(), new NewSubscriptionEntity(PLAN_ID, APPLICATION_ID))
        )
            .isInstanceOf(ValidationDomainException.class)
            .hasMessageContaining("changed while subscribing")
            .satisfies(refusal ->
                assertThat(refusal.getSuppressed()).extracting(Throwable::getMessage).containsExactly("storage unavailable")
            );
    }

    @Test
    public void shouldNotCreateMtlsSubscriptionWhenFederatedMtlsCertificateRulesAreBroken() throws Exception {
        planEntity.setSecurity(PlanSecurityType.MTLS);
        application.setSettings(ApplicationSettings.builder().tls(TlsSettings.builder().clientCertificate("certificate").build()).build());
        when(planSearchService.findById(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(planEntity);
        when(applicationService.findById(GraviteeContext.getExecutionContext(), APPLICATION_ID)).thenReturn(application);
        doThrow(new ValidationDomainException("the active certificates must share one CN"))
            .when(federatedMtlsCertificateRulesDomainService)
            .checkSubscribe(eq(PLAN_ID), eq(APPLICATION_ID), any());
        SecurityContextHolder.setContext(generateSecurityContext());

        assertThatThrownBy(() ->
            subscriptionService.create(GraviteeContext.getExecutionContext(), new NewSubscriptionEntity(PLAN_ID, APPLICATION_ID))
        )
            .isInstanceOf(ValidationDomainException.class)
            .hasMessageContaining("one CN");
        verify(subscriptionRepository, never()).create(any());
    }

    @Test
    public void shouldCreateWithClientCertificateWithoutSavingCertificateForOtherPlanThanMtls() throws Exception {
        // Prepare data
        planEntity.setValidation(PlanValidationType.MANUAL);
        planEntity.setSecurity(PlanSecurityType.API_KEY);
        application.setSettings(ApplicationSettings.builder().tls(TlsSettings.builder().clientCertificate("certificate").build()).build());

        // Stub
        when(planSearchService.findById(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(planEntity);
        when(applicationService.findById(GraviteeContext.getExecutionContext(), APPLICATION_ID)).thenReturn(application);
        when(apiTemplateService.findByIdForTemplates(GraviteeContext.getExecutionContext(), API_ID)).thenReturn(apiModelEntity);
        when(subscriptionRepository.create(any())).thenAnswer(returnsFirstArg());

        SecurityContextHolder.setContext(generateSecurityContext());

        final NewSubscriptionEntity newSubscriptionEntity = new NewSubscriptionEntity(PLAN_ID, APPLICATION_ID);

        // Run
        final SubscriptionEntity subscriptionEntity = subscriptionService.create(
            GraviteeContext.getExecutionContext(),
            newSubscriptionEntity
        );

        // Verify
        ArgumentCaptor<Subscription> subscriptionArgumentCaptor = ArgumentCaptor.forClass(Subscription.class);
        verify(subscriptionRepository, times(1)).create(subscriptionArgumentCaptor.capture());
        verify(subscriptionRepository, never()).update(any(Subscription.class));
        verifyNoInteractions(rejectSubscriptionDomainService, acceptSubscriptionDomainService);
        verify(subscriptionValidationService, times(1)).validateAndSanitize(any(), eq(newSubscriptionEntity));
        assertThat(subscriptionEntity.getId()).isNotNull();
        assertThat(subscriptionEntity.getApplication()).isNotNull();
        assertThat(subscriptionEntity.getCreatedAt()).isNotNull();
        assertThat(subscriptionEntity.getClientCertificate()).isNull();
        assertThat(subscriptionArgumentCaptor.getValue().getClientCertificate()).isNull();
    }

    @Test
    public void should_create_with_exclusive_apiKeyMode() throws Exception {
        // Prepare data
        planEntity.setValidation(PlanValidationType.MANUAL);
        planEntity.setSecurity(PlanSecurityType.API_KEY);
        application.setApiKeyMode(ApiKeyMode.UNSPECIFIED);

        // Stub
        when(planSearchService.findById(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(planEntity);
        when(applicationService.findById(GraviteeContext.getExecutionContext(), APPLICATION_ID)).thenReturn(application);
        when(apiTemplateService.findByIdForTemplates(GraviteeContext.getExecutionContext(), API_ID)).thenReturn(apiModelEntity);
        when(subscriptionRepository.create(any())).thenAnswer(returnsFirstArg());

        SecurityContextHolder.setContext(generateSecurityContext());

        final NewSubscriptionEntity newSubscriptionEntity = new NewSubscriptionEntity(PLAN_ID, APPLICATION_ID);
        newSubscriptionEntity.setApiKeyMode(ApiKeyMode.EXCLUSIVE);

        // Run
        final SubscriptionEntity subscriptionEntity = subscriptionService.create(
            GraviteeContext.getExecutionContext(),
            newSubscriptionEntity
        );

        // Verify
        verify(applicationService, times(1)).updateApiKeyMode(GraviteeContext.getExecutionContext(), APPLICATION_ID, ApiKeyMode.EXCLUSIVE);
        assertNotNull(subscriptionEntity.getId());
        assertNotNull(subscriptionEntity.getApplication());
        assertNotNull(subscriptionEntity.getCreatedAt());
    }

    @Test
    public void should_create_second_subscription_with_shared_apiKeyMode() throws Exception {
        // Prepare data
        planEntity.setValidation(PlanValidationType.MANUAL);
        planEntity.setSecurity(PlanSecurityType.API_KEY);
        application.setApiKeyMode(ApiKeyMode.UNSPECIFIED);

        // Stub
        when(planSearchService.findById(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(planEntity);
        when(applicationService.findById(GraviteeContext.getExecutionContext(), APPLICATION_ID)).thenReturn(application);
        when(apiTemplateService.findByIdForTemplates(GraviteeContext.getExecutionContext(), API_ID)).thenReturn(apiModelEntity);
        when(subscriptionRepository.create(any())).thenAnswer(returnsFirstArg());

        var otherPlan = new PlanEntity();
        otherPlan.setId("planId");
        otherPlan.setSecurity(PlanSecurityType.API_KEY);
        otherPlan.setReferenceId(API_ID);
        otherPlan.setReferenceType(GenericPlanEntity.ReferenceType.API);
        when(planSearchService.findById(GraviteeContext.getExecutionContext(), otherPlan.getId())).thenReturn(otherPlan);

        var otherSubscription = new Subscription();
        otherSubscription.setPlan(otherPlan.getId());
        otherSubscription.setStatus(ACCEPTED);
        when(subscriptionRepository.search(any(SubscriptionCriteria.class))).thenReturn(List.of(otherSubscription));

        SecurityContextHolder.setContext(generateSecurityContext());

        final NewSubscriptionEntity newSubscriptionEntity = new NewSubscriptionEntity(PLAN_ID, APPLICATION_ID);
        newSubscriptionEntity.setApiKeyMode(ApiKeyMode.SHARED);

        // Run
        final SubscriptionEntity subscriptionEntity = subscriptionService.create(
            GraviteeContext.getExecutionContext(),
            newSubscriptionEntity
        );

        // Verify
        verify(subscriptionRepository, times(1)).search(
            argThat(
                criteria ->
                    criteria.getApplications().contains(APPLICATION_ID) &&
                    criteria.getStatuses() != null &&
                    criteria.getStatuses().containsAll(List.of(ACCEPTED.name(), PAUSED.name(), PENDING.name()))
            )
        );
        verify(applicationService, times(1)).updateApiKeyMode(GraviteeContext.getExecutionContext(), APPLICATION_ID, ApiKeyMode.SHARED);
        assertNotNull(subscriptionEntity.getId());
        assertNotNull(subscriptionEntity.getApplication());
        assertNotNull(subscriptionEntity.getCreatedAt());
    }

    @Test
    public void should_create_second_subscription_with_exclusive_apiKeyMode_by_default() throws Exception {
        // Prepare data
        planEntity.setValidation(PlanValidationType.MANUAL);
        planEntity.setSecurity(PlanSecurityType.API_KEY);
        application.setApiKeyMode(ApiKeyMode.UNSPECIFIED);

        // Stub
        when(planSearchService.findById(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(planEntity);
        when(applicationService.findById(GraviteeContext.getExecutionContext(), APPLICATION_ID)).thenReturn(application);
        when(apiTemplateService.findByIdForTemplates(GraviteeContext.getExecutionContext(), API_ID)).thenReturn(apiModelEntity);
        when(subscriptionRepository.create(any())).thenAnswer(returnsFirstArg());

        var otherPlan = new PlanEntity();
        otherPlan.setId("planId");
        otherPlan.setSecurity(PlanSecurityType.API_KEY);
        otherPlan.setReferenceId(API_ID);
        otherPlan.setReferenceType(GenericPlanEntity.ReferenceType.API);
        when(planSearchService.findById(GraviteeContext.getExecutionContext(), otherPlan.getId())).thenReturn(otherPlan);

        var otherSubscription = new Subscription();
        otherSubscription.setPlan(otherPlan.getId());
        otherSubscription.setStatus(ACCEPTED);
        when(subscriptionRepository.search(any(SubscriptionCriteria.class))).thenReturn(List.of(otherSubscription));

        SecurityContextHolder.setContext(generateSecurityContext());

        final NewSubscriptionEntity newSubscriptionEntity = new NewSubscriptionEntity(PLAN_ID, APPLICATION_ID);

        // Run
        final SubscriptionEntity subscriptionEntity = subscriptionService.create(
            GraviteeContext.getExecutionContext(),
            newSubscriptionEntity
        );

        // Verify
        verify(subscriptionRepository, times(1)).search(
            argThat(
                criteria ->
                    criteria.getApplications().contains(APPLICATION_ID) &&
                    criteria.getStatuses() != null &&
                    criteria.getStatuses().containsAll(List.of(ACCEPTED.name(), PAUSED.name(), PENDING.name()))
            )
        );
        verify(applicationService, times(1)).updateApiKeyMode(GraviteeContext.getExecutionContext(), APPLICATION_ID, ApiKeyMode.EXCLUSIVE);
        assertNotNull(subscriptionEntity.getId());
        assertNotNull(subscriptionEntity.getApplication());
        assertNotNull(subscriptionEntity.getCreatedAt());
    }

    @Test
    public void shouldCreateWithSubscriptionPlanWithoutProcess() throws Exception {
        // Prepare data
        planEntityV4.setValidation(io.gravitee.rest.api.model.v4.plan.PlanValidationType.MANUAL);
        planEntityV4.setMode(PlanMode.PUSH);

        // Stub
        when(planSearchService.findById(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(planEntityV4);
        when(applicationService.findById(GraviteeContext.getExecutionContext(), APPLICATION_ID)).thenReturn(application);
        when(apiTemplateService.findByIdForTemplates(GraviteeContext.getExecutionContext(), API_ID)).thenReturn(apiModelEntity);
        when(subscriptionRepository.create(any())).thenAnswer(returnsFirstArg());

        SecurityContextHolder.setContext(generateSecurityContext());

        ArgumentCaptor<Subscription> subscriptionCapture = ArgumentCaptor.forClass(Subscription.class);

        // Run
        final SubscriptionEntity subscriptionEntity = subscriptionService.create(
            GraviteeContext.getExecutionContext(),
            new NewSubscriptionEntity(PLAN_ID, APPLICATION_ID)
        );

        // Verify
        verify(subscriptionRepository, times(1)).create(subscriptionCapture.capture());
        verify(subscriptionRepository, never()).update(any(Subscription.class));
        verify(apiKeyService, never()).generate(eq(GraviteeContext.getExecutionContext()), any(), any(), anyString());
        verify(subscriptionValidationService, times(1)).validateAndSanitize(any(), any(NewSubscriptionEntity.class));
        assertEquals(Subscription.Type.PUSH, subscriptionCapture.getValue().getType());
        assertNotNull(subscriptionEntity.getId());
        assertNotNull(subscriptionEntity.getApplication());
        assertNotNull(subscriptionEntity.getCreatedAt());
    }

    @Test
    public void shouldCreateWithoutProcess_AcceptedGCU() throws Exception {
        // Prepare data
        planEntity.setGeneralConditions(PAGE_ID);
        planEntity.setValidation(PlanValidationType.MANUAL);
        PageEntity.PageRevisionId pageRevisionId = new PageEntity.PageRevisionId(PAGE_ID, 2);
        when(generalConditionPage.getContentRevisionId()).thenReturn(pageRevisionId);

        // Stub
        when(planSearchService.findById(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(planEntity);
        when(applicationService.findById(GraviteeContext.getExecutionContext(), APPLICATION_ID)).thenReturn(application);
        when(apiTemplateService.findByIdForTemplates(GraviteeContext.getExecutionContext(), API_ID)).thenReturn(apiModelEntity);
        when(subscriptionRepository.create(any())).thenAnswer(returnsFirstArg());
        when(pageService.findById(PAGE_ID)).thenReturn(generalConditionPage);

        SecurityContextHolder.setContext(generateSecurityContext());

        // Run
        final NewSubscriptionEntity newSubscriptionEntity = new NewSubscriptionEntity(PLAN_ID, APPLICATION_ID);
        newSubscriptionEntity.setGeneralConditionsContentRevision(new PageEntity.PageRevisionId(PAGE_ID, 2));
        newSubscriptionEntity.setGeneralConditionsAccepted(true);
        final SubscriptionEntity subscriptionEntity = subscriptionService.create(
            GraviteeContext.getExecutionContext(),
            newSubscriptionEntity
        );

        // Verify
        ArgumentCaptor<Subscription> subscriptionCapture = ArgumentCaptor.forClass(Subscription.class);
        verify(subscriptionRepository, times(1)).create(subscriptionCapture.capture());
        verify(subscriptionRepository, never()).update(any(Subscription.class));
        verify(apiKeyService, never()).generate(eq(GraviteeContext.getExecutionContext()), any(), any(), anyString());

        assertNotNull(subscriptionEntity.getId());
        assertNotNull(subscriptionEntity.getApplication());
        assertNotNull(subscriptionEntity.getCreatedAt());

        Subscription capturedSubscription = subscriptionCapture.getValue();
        assertNotNull(capturedSubscription);
        assertEquals(subscriptionEntity.getId(), capturedSubscription.getId());
        assertEquals(subscriptionEntity.getApplication(), capturedSubscription.getApplication());
        assertEquals(newSubscriptionEntity.getGeneralConditionsAccepted(), capturedSubscription.getGeneralConditionsAccepted());
        assertEquals(
            newSubscriptionEntity.getGeneralConditionsContentRevision().getPageId(),
            capturedSubscription.getGeneralConditionsContentPageId()
        );
        assertEquals(
            Integer.valueOf(newSubscriptionEntity.getGeneralConditionsContentRevision().getRevision()),
            capturedSubscription.getGeneralConditionsContentRevision()
        );
    }

    @Test
    public void shouldNotCreateWithoutProcess_AcceptedOutdatedGCU() {
        assertThrows(PlanGeneralConditionRevisionException.class, () -> {
            // Prepare data
            planEntity.setGeneralConditions(PAGE_ID);
            PageEntity.PageRevisionId pageRevisionId = new PageEntity.PageRevisionId(PAGE_ID, 2);
            when(generalConditionPage.getContentRevisionId()).thenReturn(pageRevisionId);

            // Stub
            when(planSearchService.findById(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(planEntity);
            when(pageService.findById(PAGE_ID)).thenReturn(generalConditionPage);

            SecurityContextHolder.setContext(generateSecurityContext());

            // Run
            final NewSubscriptionEntity newSubscriptionEntity = new NewSubscriptionEntity(PLAN_ID, APPLICATION_ID);
            newSubscriptionEntity.setGeneralConditionsContentRevision(new PageEntity.PageRevisionId(PAGE_ID, 1));
            newSubscriptionEntity.setGeneralConditionsAccepted(true);
            subscriptionService.create(GraviteeContext.getExecutionContext(), newSubscriptionEntity);
        });
    }

    @Test
    public void shouldNotCreateWithoutProcess_NotAcceptedGCU() {
        assertThrows(PlanGeneralConditionAcceptedException.class, () -> {
            // Prepare data
            planEntity.setGeneralConditions(PAGE_ID);

            // Stub
            when(planSearchService.findById(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(planEntity);

            SecurityContextHolder.setContext(generateSecurityContext());

            // Run
            final NewSubscriptionEntity newSubscriptionEntity = new NewSubscriptionEntity(PLAN_ID, APPLICATION_ID);
            newSubscriptionEntity.setGeneralConditionsContentRevision(
                new PageEntity.PageRevisionId(planEntity.getGeneralConditions() + "-1", 2)
            );
            newSubscriptionEntity.setGeneralConditionsAccepted(false);
            subscriptionService.create(GraviteeContext.getExecutionContext(), newSubscriptionEntity);
        });
    }

    @Test
    public void shouldNotCreateWithoutProcess_AcceptedGCU_WithoutGCUContent() {
        assertThrows(PlanGeneralConditionAcceptedException.class, () -> {
            // Prepare data
            planEntity.setGeneralConditions(PAGE_ID);
            SecurityContextHolder.setContext(generateSecurityContext());

            // Stub
            when(planSearchService.findById(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(planEntity);

            // Run
            final NewSubscriptionEntity newSubscriptionEntity = new NewSubscriptionEntity(PLAN_ID, APPLICATION_ID);
            newSubscriptionEntity.setGeneralConditionsContentRevision(null);
            newSubscriptionEntity.setGeneralConditionsAccepted(true);
            subscriptionService.create(GraviteeContext.getExecutionContext(), newSubscriptionEntity);
        });
    }

    @Test
    public void shouldCreateWithAutomaticSubscription() throws Exception {
        // Prepare data
        planEntity.setValidation(PlanValidationType.AUTO);
        planEntity.setSecurity(PlanSecurityType.API_KEY);

        SecurityContextHolder.setContext(generateSecurityContext());

        // Stub
        when(planSearchService.findById(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(planEntity);

        ApplicationSettings settings = new ApplicationSettings();
        SimpleApplicationSettings clientSettings = new SimpleApplicationSettings();
        clientSettings.setClientId("my-client-id");
        settings.setApp(clientSettings);
        ApplicationEntity subscriberApplication = new ApplicationEntity();
        subscriberApplication.setId(SUBSCRIBER_ID);
        subscriberApplication.setType("SIMPLE");
        subscriberApplication.setSettings(settings);
        when(applicationService.findById(GraviteeContext.getExecutionContext(), APPLICATION_ID)).thenReturn(subscriberApplication);
        when(apiTemplateService.findByIdForTemplates(GraviteeContext.getExecutionContext(), API_ID)).thenReturn(apiModelEntity);
        when(subscriptionRepository.create(any())).thenAnswer(
            (Answer<Subscription>) invocation -> {
                Subscription subscription1 = (Subscription) invocation.getArguments()[0];
                subscription1.setId(SUBSCRIPTION_ID);
                return subscription1;
            }
        );

        when(acceptSubscriptionDomainService.autoAccept(any(String.class), any(), any(), any(), any(), any())).thenReturn(
            io.gravitee.apim.core.subscription.model.SubscriptionEntity.builder().id(SUBSCRIPTION_ID).applicationId(APPLICATION_ID).build()
        );

        // Run
        final SubscriptionEntity subscriptionEntity = subscriptionService.create(
            GraviteeContext.getExecutionContext(),
            new NewSubscriptionEntity(PLAN_ID, APPLICATION_ID)
        );

        // Verify
        verify(subscriptionRepository, times(1)).create(argThat(sub -> sub.getClientId() == null));
        verify(acceptSubscriptionDomainService, times(1)).autoAccept(eq(SUBSCRIPTION_ID), any(), eq(null), any(), eq(null), any());
        assertThat(subscriptionEntity.getId()).isNotNull();
        assertThat(subscriptionEntity.getApplication()).isNotNull();
    }

    @Test
    public void shouldCreateForAgentApplicationResolvingClientIdFromAgentSettings() throws Exception {
        // An AGENT application carries its client_id in its agent settings, and a JWT plan subscription must
        // resolve it from there rather than from absent oauth settings.
        planEntity.setValidation(PlanValidationType.AUTO);
        planEntity.setSecurity(PlanSecurityType.JWT);

        SecurityContextHolder.setContext(generateSecurityContext());

        when(planSearchService.findById(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(planEntity);

        ApplicationSettings settings = new ApplicationSettings();
        settings.setAgent(new AgentSettings("agent.support", "agent-client-id"));
        ApplicationEntity subscriberApplication = new ApplicationEntity();
        subscriberApplication.setId(SUBSCRIBER_ID);
        subscriberApplication.setType("AGENT");
        subscriberApplication.setSettings(settings);
        when(applicationService.findById(GraviteeContext.getExecutionContext(), APPLICATION_ID)).thenReturn(subscriberApplication);
        when(apiTemplateService.findByIdForTemplates(GraviteeContext.getExecutionContext(), API_ID)).thenReturn(apiModelEntity);
        when(subscriptionRepository.create(any())).thenAnswer(
            (Answer<Subscription>) invocation -> {
                Subscription subscription1 = (Subscription) invocation.getArguments()[0];
                subscription1.setId(SUBSCRIPTION_ID);
                return subscription1;
            }
        );

        when(acceptSubscriptionDomainService.autoAccept(any(String.class), any(), any(), any(), any(), any())).thenReturn(
            io.gravitee.apim.core.subscription.model.SubscriptionEntity.builder().id(SUBSCRIPTION_ID).applicationId(APPLICATION_ID).build()
        );

        final SubscriptionEntity subscriptionEntity = subscriptionService.create(
            GraviteeContext.getExecutionContext(),
            new NewSubscriptionEntity(PLAN_ID, APPLICATION_ID)
        );

        verify(subscriptionRepository, times(1)).create(argThat(sub -> "agent-client-id".equals(sub.getClientId())));
        assertThat(subscriptionEntity.getId()).isNotNull();
    }

    private SecurityContext generateSecurityContext() {
        return new SecurityContext() {
            @Override
            public Authentication getAuthentication() {
                return new Authentication() {
                    @Override
                    public Collection<? extends GrantedAuthority> getAuthorities() {
                        return null;
                    }

                    @Override
                    public Object getCredentials() {
                        return null;
                    }

                    @Override
                    public Object getDetails() {
                        return null;
                    }

                    @Override
                    public Object getPrincipal() {
                        return new UserDetails("tester", "password", Collections.emptyList());
                    }

                    @Override
                    public boolean isAuthenticated() {
                        return false;
                    }

                    @Override
                    public void setAuthenticated(boolean isAuthenticated) throws IllegalArgumentException {}

                    @Override
                    public String getName() {
                        return null;
                    }
                };
            }

            @Override
            public void setAuthentication(Authentication authentication) {}
        };
    }

    @Test
    public void shouldNotSubscribe_applicationWithoutClientId() {
        assertThrows(PlanNotSubscribableException.class, () -> {
            // Prepare data
            planEntity.setSecurity(PlanSecurityType.OAUTH2);

            SecurityContextHolder.setContext(generateSecurityContext());

            // Stub
            when(planSearchService.findById(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(planEntity);
            when(applicationService.findById(GraviteeContext.getExecutionContext(), APPLICATION_ID)).thenReturn(application);

            // Run
            subscriptionService.create(GraviteeContext.getExecutionContext(), new NewSubscriptionEntity(PLAN_ID, APPLICATION_ID));
        });
    }

    @Test
    public void shouldNotUpdateSubscriptionBecauseDoesNoExist() throws Exception {
        assertThrows(SubscriptionNotFoundException.class, () -> {
            UpdateSubscriptionEntity updatedSubscription = new UpdateSubscriptionEntity();
            updatedSubscription.setId(SUBSCRIPTION_ID);

            // Stub
            when(subscriptionRepository.findById(SUBSCRIPTION_ID)).thenReturn(Optional.empty());

            subscriptionService.update(GraviteeContext.getExecutionContext(), updatedSubscription);
        });
    }

    @Test
    public void shouldNotUpdateSubscriptionBecauseBadStatus() throws Exception {
        assertThrows(SubscriptionNotUpdatableException.class, () -> {
            UpdateSubscriptionEntity updatedSubscription = new UpdateSubscriptionEntity();
            updatedSubscription.setId(SUBSCRIPTION_ID);

            Subscription subscription = buildTestSubscription(REJECTED);

            // Stub
            when(subscriptionRepository.findById(SUBSCRIPTION_ID)).thenReturn(Optional.of(subscription));

            // Run
            subscriptionService.update(GraviteeContext.getExecutionContext(), updatedSubscription);
        });
    }

    @Test
    public void shouldUpdateSubscriptionWithoutEndingDate() throws Exception {
        UpdateSubscriptionEntity updatedSubscription = new UpdateSubscriptionEntity();
        updatedSubscription.setId(SUBSCRIPTION_ID);

        Subscription subscription = buildTestSubscription(ACCEPTED);

        // Stub
        when(subscriptionRepository.findById(SUBSCRIPTION_ID)).thenReturn(Optional.of(subscription));
        when(subscriptionRepository.update(any())).thenAnswer(returnsFirstArg());
        when(planSearchService.findById(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(planEntity);

        // Run
        subscriptionService.update(GraviteeContext.getExecutionContext(), updatedSubscription);

        // Verify
        verify(subscriptionRepository, times(1)).update(any(Subscription.class));
        verify(apiKeyService, never()).findBySubscription(GraviteeContext.getExecutionContext(), SUBSCRIPTION_ID);
        verify(subscriptionValidationService, times(1)).validateAndSanitize(any(), any(UpdateSubscriptionEntity.class), eq(APPLICATION_ID));
    }

    @Test
    public void should_not_create_a_subscription_whose_webhook_retry_condition_is_not_valid_el() throws Exception {
        when(planSearchService.findById(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(planEntity);
        when(applicationService.findById(GraviteeContext.getExecutionContext(), APPLICATION_ID)).thenReturn(application);
        final NewSubscriptionEntity newSubscriptionEntity = new NewSubscriptionEntity(PLAN_ID, APPLICATION_ID);
        doThrow(new InvalidDataException("retry.validityCondition is not a valid EL expression"))
            .when(subscriptionValidationService)
            .validateAndSanitize(any(), eq(newSubscriptionEntity));

        assertThatThrownBy(() -> subscriptionService.create(GraviteeContext.getExecutionContext(), newSubscriptionEntity))
            .isInstanceOf(InvalidDataException.class)
            .hasMessage("retry.validityCondition is not a valid EL expression");
        verify(subscriptionRepository, never()).create(any());
    }

    @Test
    public void should_not_update_a_subscription_whose_webhook_retry_condition_is_not_valid_el() throws Exception {
        UpdateSubscriptionEntity updatedSubscription = new UpdateSubscriptionEntity();
        updatedSubscription.setId(SUBSCRIPTION_ID);
        when(subscriptionRepository.findById(SUBSCRIPTION_ID)).thenReturn(Optional.of(buildTestSubscription(ACCEPTED)));
        when(planSearchService.findById(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(planEntity);
        doThrow(new InvalidDataException("retry.retryCondition is not a valid EL expression"))
            .when(subscriptionValidationService)
            .validateAndSanitize(any(), eq(updatedSubscription), eq(APPLICATION_ID));

        assertThatThrownBy(() -> subscriptionService.update(GraviteeContext.getExecutionContext(), updatedSubscription))
            .isInstanceOf(InvalidDataException.class)
            .hasMessage("retry.retryCondition is not a valid EL expression");
        verify(subscriptionRepository, never()).update(any());
    }

    @Test
    public void shouldUpdateSubscriptionWithConfiguration() throws Exception {
        UpdateSubscriptionEntity updatedSubscription = new UpdateSubscriptionEntity();
        updatedSubscription.setId(SUBSCRIPTION_ID);
        SubscriptionConfigurationEntity subscriptionConfiguration = new SubscriptionConfigurationEntity();
        subscriptionConfiguration.setEntrypointId("entrypointId");
        subscriptionConfiguration.setEntrypointConfiguration("configuration");
        updatedSubscription.setConfiguration(subscriptionConfiguration);

        Subscription subscription = buildTestSubscription(ACCEPTED);

        // Stub
        when(subscriptionRepository.findById(SUBSCRIPTION_ID)).thenReturn(Optional.of(subscription));
        when(subscriptionRepository.update(any())).thenAnswer(returnsFirstArg());
        planEntity.setSecurity(PlanSecurityType.API_KEY);
        when(planSearchService.findById(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(planEntity);

        // Run
        subscriptionService.update(GraviteeContext.getExecutionContext(), updatedSubscription);

        // Verify
        verify(subscriptionRepository, times(1)).update(any(Subscription.class));
        verify(apiKeyService, never()).findBySubscription(GraviteeContext.getExecutionContext(), SUBSCRIPTION_ID);
        verify(subscriptionValidationService, times(1)).validateAndSanitize(any(), eq(updatedSubscription), eq(APPLICATION_ID));
    }

    @Test
    public void shouldUpdateSubscriptionWithClientId() throws Exception {
        UpdateSubscriptionEntity updatedSubscription = new UpdateSubscriptionEntity();
        updatedSubscription.setId(SUBSCRIPTION_ID);

        Subscription subscription = buildTestSubscription(ACCEPTED);
        subscription.setClientId("old-client-id");

        // Stub
        when(subscriptionRepository.findById(SUBSCRIPTION_ID)).thenReturn(Optional.of(subscription));
        when(subscriptionRepository.update(any())).thenAnswer(returnsFirstArg());
        when(planSearchService.findById(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(planEntity);

        // Run
        subscriptionService.update(GraviteeContext.getExecutionContext(), updatedSubscription, s -> {
            if (s.getClientId() != null) {
                s.setClientId("my-client-id");
            }
        });

        // Verify
        verify(subscriptionRepository, times(1)).update(argThat(s -> "my-client-id".equals(s.getClientId())));
    }

    @Test
    public void shouldUpdateSubscriptionWithPendingStatus() throws Exception {
        UpdateSubscriptionEntity updatedSubscription = new UpdateSubscriptionEntity();
        updatedSubscription.setId(SUBSCRIPTION_ID);

        Subscription subscription = buildTestSubscription(PENDING);

        // Stub
        when(subscriptionRepository.findById(SUBSCRIPTION_ID)).thenReturn(Optional.of(subscription));
        when(subscriptionRepository.update(any())).thenAnswer(returnsFirstArg());
        when(planSearchService.findById(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(planEntity);

        // Run
        subscriptionService.update(GraviteeContext.getExecutionContext(), updatedSubscription);

        // Verify
        verify(subscriptionRepository, times(1)).update(any());
    }

    @Test
    public void shouldUpdateSubscriptionWithPausedStatus() throws Exception {
        UpdateSubscriptionEntity updatedSubscription = new UpdateSubscriptionEntity();
        updatedSubscription.setId(SUBSCRIPTION_ID);

        Subscription subscription = buildTestSubscription(PAUSED);

        // Stub
        when(subscriptionRepository.findById(SUBSCRIPTION_ID)).thenReturn(Optional.of(subscription));
        when(subscriptionRepository.update(any())).thenAnswer(returnsFirstArg());
        when(planSearchService.findById(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(planEntity);

        // Run
        subscriptionService.update(GraviteeContext.getExecutionContext(), updatedSubscription);

        // Verify
        verify(subscriptionRepository, times(1)).update(any());
    }

    @Test
    public void shouldFailSubscription() throws TechnicalException {
        Subscription subscription = buildTestSubscription(ACCEPTED);
        subscription.setId(SUBSCRIPTION_ID);
        final long yesterday = Instant.now().minus(1, ChronoUnit.DAYS).toEpochMilli();
        final Date initialUpdateDate = new Date(yesterday);
        subscription.setUpdatedAt(initialUpdateDate);

        EnvironmentEntity environmentEntity = new EnvironmentEntity();
        environmentEntity.setId("DEFAULT");
        environmentEntity.setOrganizationId("DEFAULT");

        PlanEntity planEntity = new PlanEntity();
        planEntity.setId("A");
        planEntity.setStatus(PlanStatus.PUBLISHED);
        planEntity.setReferenceId(API_ID);
        planEntity.setReferenceType(GenericPlanEntity.ReferenceType.API);

        ApplicationEntity applicationEntity = mock(ApplicationEntity.class);

        PrimaryOwnerEntity primaryOwnerEntity = mock(PrimaryOwnerEntity.class);

        when(subscriptionRepository.findById(SUBSCRIPTION_ID)).thenReturn(Optional.of(subscription));
        when(subscriptionRepository.update(subscription)).thenReturn(subscription);
        when(environmentService.findById(any())).thenReturn(environmentEntity);
        when(planSearchService.findById(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(planEntity);
        when(applicationService.findById(any(), any())).thenReturn(applicationEntity);
        when(applicationEntity.getPrimaryOwner()).thenReturn(primaryOwnerEntity);

        final String failureCause = "💥 Endpoint not available";
        subscriptionService.fail(SUBSCRIPTION_ID, failureCause);

        verify(subscriptionRepository).findById(SUBSCRIPTION_ID);
        ArgumentCaptor<Subscription> subscriptionCaptor = ArgumentCaptor.forClass(Subscription.class);
        verify(subscriptionRepository).update(subscriptionCaptor.capture());

        final Subscription subscriptionCaptured = subscriptionCaptor.getValue();
        assertThat(subscriptionCaptured.getConsumerPausedAt()).isNull();
        assertThat(subscriptionCaptured.getConsumerStatus()).isEqualTo(Subscription.ConsumerStatus.FAILURE);
        assertThat(subscriptionCaptured.getFailureCause()).isEqualTo(failureCause);
        assertThat(subscriptionCaptured.getUpdatedAt()).isAfter(initialUpdateDate);
        verify(notifierService).trigger(
            eq(GraviteeContext.getExecutionContext()),
            eq(ApiHook.SUBSCRIPTION_FAILED),
            eq(NotificationReferenceType.API),
            eq(API_ID),
            anyMap()
        );
        verify(notifierService).trigger(
            eq(GraviteeContext.getExecutionContext()),
            eq(ApplicationHook.SUBSCRIPTION_FAILED),
            nullable(String.class),
            anyMap()
        );
    }

    @Test
    public void shouldNotFailSubscriptionBecauseDoesNotExist() throws TechnicalException {
        Subscription subscription = buildTestSubscription(ACCEPTED);
        subscription.setId(SUBSCRIPTION_ID);
        final Date initialUpdateDate = new Date();
        subscription.setUpdatedAt(initialUpdateDate);

        when(subscriptionRepository.findById(SUBSCRIPTION_ID)).thenReturn(Optional.empty());

        Assertions.assertThatThrownBy(() -> subscriptionService.fail(SUBSCRIPTION_ID, "💥 Endpoint not available")).isInstanceOf(
            SubscriptionNotFoundException.class
        );

        verify(subscriptionRepository, never()).update(any());
    }

    @Test
    public void shouldNotFailSubscriptionBecauseTechnicalException() throws TechnicalException {
        Subscription subscription = buildTestSubscription(ACCEPTED);
        subscription.setId(SUBSCRIPTION_ID);
        final Date initialUpdateDate = new Date();
        subscription.setUpdatedAt(initialUpdateDate);

        when(subscriptionRepository.findById(SUBSCRIPTION_ID)).thenReturn(Optional.of(subscription));
        final TechnicalException exceptionThrown = new TechnicalException("🛠 Technical exception");
        when(subscriptionRepository.update(subscription)).thenThrow(exceptionThrown);

        assertThatThrownBy(() -> subscriptionService.fail(SUBSCRIPTION_ID, "💥 Endpoint not available"))
            .isInstanceOf(TechnicalManagementException.class)
            .hasMessageStartingWith("An error occurs while trying to fail subscription ")
            .hasMessageEndingWith(SUBSCRIPTION_ID)
            .hasCause(exceptionThrown);
    }

    @Test
    public void shouldNotPauseByConsumerBecauseInFailure() throws Exception {
        final String failureCause = "failure-cause";
        Subscription subscription = buildTestSubscription(ACCEPTED);
        subscription.setConsumerStatus(Subscription.ConsumerStatus.FAILURE);
        subscription.setFailureCause(failureCause);

        when(subscriptionRepository.findById(SUBSCRIPTION_ID)).thenReturn(Optional.of(subscription));
        io.gravitee.rest.api.model.v4.api.ApiModel apiModel = mock(io.gravitee.rest.api.model.v4.api.ApiModel.class);
        when(apiTemplateService.findByIdForTemplates(GraviteeContext.getExecutionContext(), API_ID)).thenReturn(apiModel);
        when(planSearchService.findById(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(planEntity);
        when(applicationService.findById(GraviteeContext.getExecutionContext(), APPLICATION_ID)).thenReturn(application);

        assertThatThrownBy(() -> subscriptionService.pauseConsumer(GraviteeContext.getExecutionContext(), SUBSCRIPTION_ID))
            .isInstanceOf(SubscriptionFailureException.class)
            .hasMessage("Subscription [" + SUBSCRIPTION_ID + "] is in failure state: " + failureCause);
    }

    @Test
    public void shouldNotPauseSubscriptionBecauseDoesNoExist() throws Exception {
        assertThrows(SubscriptionNotFoundException.class, () -> {
            // Stub
            when(subscriptionRepository.findById(SUBSCRIPTION_ID)).thenReturn(Optional.empty());

            subscriptionService.pause(GraviteeContext.getExecutionContext(), SUBSCRIPTION_ID);
        });
    }

    @Test
    public void shouldPauseSubscription() throws Exception {
        Subscription subscription = buildTestSubscription(ACCEPTED);
        subscription.setEndingAt(new Date());

        final ApiKeyEntity apiKey = new ApiKeyEntity();
        apiKey.setKey("api-key");
        apiKey.setRevoked(false);

        when(subscriptionRepository.findById(SUBSCRIPTION_ID)).thenReturn(Optional.of(subscription));
        when(subscriptionRepository.update(subscription)).thenReturn(subscription);
        when(apiKeyService.findBySubscription(GraviteeContext.getExecutionContext(), SUBSCRIPTION_ID)).thenReturn(singletonList(apiKey));
        when(apiTemplateService.findByIdForTemplates(GraviteeContext.getExecutionContext(), API_ID)).thenReturn(apiModelEntity);
        when(planSearchService.findById(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(planEntity);
        when(applicationService.findById(GraviteeContext.getExecutionContext(), APPLICATION_ID)).thenReturn(application);
        application.setPrimaryOwner(new PrimaryOwnerEntity());

        subscriptionService.pause(GraviteeContext.getExecutionContext(), SUBSCRIPTION_ID);

        verify(apiKeyService).update(GraviteeContext.getExecutionContext(), apiKey);
        verify(notifierService).trigger(
            eq(GraviteeContext.getExecutionContext()),
            eq(ApiHook.SUBSCRIPTION_PAUSED),
            eq(NotificationReferenceType.API),
            eq(API_ID),
            argThat(params ->
                SUBSCRIPTION_ID.equals(((SubscriptionEntity) params.get(NotificationParamsBuilder.PARAM_SUBSCRIPTION)).getId())
            )
        );
        verify(notifierService).trigger(
            eq(GraviteeContext.getExecutionContext()),
            eq(ApplicationHook.SUBSCRIPTION_PAUSED),
            anyString(),
            argThat(params ->
                SUBSCRIPTION_ID.equals(((SubscriptionEntity) params.get(NotificationParamsBuilder.PARAM_SUBSCRIPTION)).getId())
            )
        );
    }

    @Test
    public void shouldResumeSubscription() throws Exception {
        Subscription subscription = buildTestSubscription(PAUSED);
        subscription.setPausedAt(new Date());

        final ApiKeyEntity apiKey = new ApiKeyEntity();
        apiKey.setKey("api-key");
        apiKey.setRevoked(false);

        when(subscriptionRepository.findById(SUBSCRIPTION_ID)).thenReturn(Optional.of(subscription));
        when(subscriptionRepository.update(subscription)).thenReturn(subscription);
        when(apiKeyService.findBySubscription(GraviteeContext.getExecutionContext(), SUBSCRIPTION_ID)).thenReturn(singletonList(apiKey));
        when(apiTemplateService.findByIdForTemplates(GraviteeContext.getExecutionContext(), API_ID)).thenReturn(apiModelEntity);
        when(planSearchService.findById(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(planEntity);
        when(applicationService.findById(GraviteeContext.getExecutionContext(), APPLICATION_ID)).thenReturn(application);
        application.setPrimaryOwner(new PrimaryOwnerEntity());

        subscriptionService.resume(GraviteeContext.getExecutionContext(), SUBSCRIPTION_ID);

        verify(apiKeyService).update(GraviteeContext.getExecutionContext(), apiKey);
        verify(notifierService).trigger(
            eq(GraviteeContext.getExecutionContext()),
            eq(ApiHook.SUBSCRIPTION_RESUMED),
            eq(NotificationReferenceType.API),
            eq(API_ID),
            argThat(params ->
                SUBSCRIPTION_ID.equals(((SubscriptionEntity) params.get(NotificationParamsBuilder.PARAM_SUBSCRIPTION)).getId())
            )
        );
        verify(notifierService).trigger(
            eq(GraviteeContext.getExecutionContext()),
            eq(ApplicationHook.SUBSCRIPTION_RESUMED),
            anyString(),
            argThat(params ->
                SUBSCRIPTION_ID.equals(((SubscriptionEntity) params.get(NotificationParamsBuilder.PARAM_SUBSCRIPTION)).getId())
            )
        );
    }

    @Test
    public void should_refuse_to_resume_a_subscription_of_an_application_whose_primary_owner_is_suspended() throws Exception {
        Subscription subscription = buildTestSubscription(PAUSED);
        subscription.setPausedAt(new Date());
        when(subscriptionRepository.findById(SUBSCRIPTION_ID)).thenReturn(Optional.of(subscription));
        doThrow(new ApplicationPrimaryOwnerSuspendedException(APPLICATION_ID))
            .when(applicationPrimaryOwnerDomainService)
            .assertNotSuspended(GraviteeContext.getExecutionContext().getOrganizationId(), APPLICATION_ID);

        assertThrows(ApplicationPrimaryOwnerSuspendedException.class, () ->
            subscriptionService.resume(GraviteeContext.getExecutionContext(), SUBSCRIPTION_ID)
        );
        verify(subscriptionRepository, never()).update(any());
    }

    @Test
    public void shouldProcessButReject() {
        // Prepare data
        ProcessSubscriptionEntity processSubscription = new ProcessSubscriptionEntity();
        processSubscription.setId(SUBSCRIPTION_ID);
        processSubscription.setAccepted(false);
        processSubscription.setReason("my reason");

        // Stub
        when(rejectSubscriptionDomainService.reject(any(String.class), any(), any())).thenReturn(
            io.gravitee.apim.core.subscription.model.SubscriptionEntity.builder()
                .id(SUBSCRIPTION_ID)
                .applicationId(APPLICATION_ID)
                .status(io.gravitee.apim.core.subscription.model.SubscriptionEntity.Status.REJECTED)
                .processedBy(USER_ID)
                .build()
        );

        // Run
        final SubscriptionEntity subscriptionEntity = subscriptionService.process(
            GraviteeContext.getExecutionContext(),
            processSubscription,
            USER_ID
        );

        // Verify
        verify(rejectSubscriptionDomainService).reject(eq(SUBSCRIPTION_ID), eq("my reason"), any());

        assertThat(subscriptionEntity.getStatus()).isEqualTo(SubscriptionStatus.REJECTED);
        assertThat(subscriptionEntity.getProcessedBy()).isEqualTo(USER_ID);
    }

    @Test
    public void shouldProcessWithAvailableCustomApiKeyForAcceptedSubscription() {
        // Prepare data
        final String customApiKey = "customApiKey";

        ProcessSubscriptionEntity processSubscription = new ProcessSubscriptionEntity();
        processSubscription.setId(SUBSCRIPTION_ID);
        processSubscription.setAccepted(true);
        processSubscription.setCustomApiKey(customApiKey);

        planEntity.setSecurity(PlanSecurityType.API_KEY);

        // Stub
        when(acceptSubscriptionDomainService.autoAccept(any(String.class), any(), any(), any(), any(), any())).thenReturn(
            io.gravitee.apim.core.subscription.model.SubscriptionEntity.builder()
                .id(SUBSCRIPTION_ID)
                .processedBy(USER_ID)
                .status(io.gravitee.apim.core.subscription.model.SubscriptionEntity.Status.ACCEPTED)
                .build()
        );

        // Run
        final SubscriptionEntity subscriptionEntity = subscriptionService.process(
            GraviteeContext.getExecutionContext(),
            processSubscription,
            USER_ID
        );

        // Verify
        verify(acceptSubscriptionDomainService, times(1)).autoAccept(
            eq(SUBSCRIPTION_ID),
            any(),
            eq(null),
            eq(null),
            eq(customApiKey),
            any()
        );
        assertThat(subscriptionEntity.getStatus()).isEqualTo(SubscriptionStatus.ACCEPTED);
        assertThat(subscriptionEntity.getProcessedBy()).isEqualTo(USER_ID);
    }

    @Test
    public void shouldNotCreateBecauseNoClientId_oauth2() {
        assertThrows(PlanNotSubscribableException.class, () -> {
            // Stub
            planEntity.setSecurity(PlanSecurityType.OAUTH2);
            when(planSearchService.findById(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(planEntity);
            when(applicationService.findById(GraviteeContext.getExecutionContext(), APPLICATION_ID)).thenReturn(application);

            // Run
            subscriptionService.create(GraviteeContext.getExecutionContext(), new NewSubscriptionEntity(PLAN_ID, APPLICATION_ID));
        });
    }

    @Test
    public void shouldNotCreateBecauseNoClientId_jwt() {
        assertThrows(PlanNotSubscribableException.class, () -> {
            // Stub
            planEntity.setSecurity(PlanSecurityType.OAUTH2);
            when(planSearchService.findById(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(planEntity);
            when(applicationService.findById(GraviteeContext.getExecutionContext(), APPLICATION_ID)).thenReturn(application);

            // Run
            subscriptionService.create(GraviteeContext.getExecutionContext(), new NewSubscriptionEntity(PLAN_ID, APPLICATION_ID));
        });
    }

    @Test
    public void shouldNotCreateBecauseExistingSubscription_oauth2() {
        assertThrows(PlanNotSubscribableException.class, () -> {
            planEntity.setSecurity(PlanSecurityType.OAUTH2);
            planEntity.setStatus(PlanStatus.PUBLISHED);

            when(applicationService.findById(GraviteeContext.getExecutionContext(), APPLICATION_ID)).thenReturn(application);
            when(planSearchService.findById(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(planEntity);

            // Run
            subscriptionService.create(GraviteeContext.getExecutionContext(), new NewSubscriptionEntity(PLAN_ID, APPLICATION_ID));
        });
    }

    @Test
    public void shouldTransferSubscription() throws Exception {
        final TransferSubscriptionEntity transferSubscription = new TransferSubscriptionEntity();
        transferSubscription.setId(SUBSCRIPTION_ID);
        transferSubscription.setPlan(PLAN_ID);

        when(subscription.getApplication()).thenReturn(APPLICATION_ID);
        when(subscription.getPlan()).thenReturn(PLAN_ID);
        when(subscription.getStatus()).thenReturn(ACCEPTED);
        when(subscription.getReferenceId()).thenReturn(API_ID);
        when(subscription.getReferenceType()).thenReturn(SubscriptionReferenceType.API);
        when(subscription.getIdentifier()).thenReturn(API_ID);

        when(subscriptionRepository.findById(SUBSCRIPTION_ID)).thenReturn(Optional.of(subscription));
        when(subscriptionRepository.update(any())).thenReturn(subscription);
        planEntity.setStatus(PlanStatus.PUBLISHED);
        planEntity.setSecurity(PlanSecurityType.API_KEY);
        planEntity.setReferenceId(API_ID);
        when(planSearchService.findById(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(planEntity);
        when(applicationService.findById(GraviteeContext.getExecutionContext(), APPLICATION_ID)).thenReturn(application);
        application.setPrimaryOwner(new PrimaryOwnerEntity());

        subscriptionService.transfer(GraviteeContext.getExecutionContext(), transferSubscription, USER_ID);

        verify(notifierService).trigger(
            eq(GraviteeContext.getExecutionContext()),
            eq(ApiHook.SUBSCRIPTION_TRANSFERRED),
            eq(NotificationReferenceType.API),
            eq(API_ID),
            anyMap()
        );
        verify(notifierService).trigger(
            eq(GraviteeContext.getExecutionContext()),
            eq(ApplicationHook.SUBSCRIPTION_TRANSFERRED),
            anyString(),
            anyMap()
        );
        verify(subscription).setUpdatedAt(any());
    }

    @Test
    public void shouldIncludeSubscribedByUserInApiSubscriptionNotificationParams() throws Exception {
        final TransferSubscriptionEntity transferSubscription = new TransferSubscriptionEntity();
        transferSubscription.setId(SUBSCRIPTION_ID);
        transferSubscription.setPlan(PLAN_ID);

        String subscribedByDisplayName = "Subscriber Display Name";
        UserEntity subscribedByUser = UserEntity.builder().firstname("Subscriber").lastname("Display Name").build();

        when(subscription.getId()).thenReturn(SUBSCRIPTION_ID);
        when(subscription.getApplication()).thenReturn(APPLICATION_ID);
        when(subscription.getPlan()).thenReturn(PLAN_ID);
        when(subscription.getStatus()).thenReturn(ACCEPTED);
        when(subscription.getReferenceId()).thenReturn(API_ID);
        when(subscription.getReferenceType()).thenReturn(SubscriptionReferenceType.API);
        when(subscription.getIdentifier()).thenReturn(API_ID);
        when(subscription.getSubscribedBy()).thenReturn(SUBSCRIBER_ID);

        when(subscriptionRepository.findById(SUBSCRIPTION_ID)).thenReturn(Optional.of(subscription));
        when(subscriptionRepository.update(any())).thenReturn(subscription);
        planEntity.setStatus(PlanStatus.PUBLISHED);
        planEntity.setSecurity(PlanSecurityType.API_KEY);
        planEntity.setReferenceId(API_ID);
        when(planSearchService.findById(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(planEntity);
        when(applicationService.findById(GraviteeContext.getExecutionContext(), APPLICATION_ID)).thenReturn(application);
        application.setPrimaryOwner(new PrimaryOwnerEntity());
        when(apiTemplateService.findByIdForTemplates(GraviteeContext.getExecutionContext(), API_ID)).thenReturn(apiModelEntity);
        when(userService.findById(eq(GraviteeContext.getExecutionContext()), eq(SUBSCRIBER_ID))).thenReturn(subscribedByUser);

        subscriptionService.transfer(GraviteeContext.getExecutionContext(), transferSubscription, USER_ID);

        verify(notifierService).trigger(
            eq(GraviteeContext.getExecutionContext()),
            eq(ApiHook.SUBSCRIPTION_TRANSFERRED),
            eq(NotificationReferenceType.API),
            eq(API_ID),
            argThat(
                params ->
                    params.containsKey(NotificationParamsBuilder.PARAM_USER) &&
                    subscribedByDisplayName.equals(
                        ((UserNotificationTemplateData) params.get(NotificationParamsBuilder.PARAM_USER)).getDisplayName()
                    )
            )
        );
        verify(notifierService).trigger(
            eq(GraviteeContext.getExecutionContext()),
            eq(ApplicationHook.SUBSCRIPTION_TRANSFERRED),
            anyString(),
            argThat(
                params ->
                    params.containsKey(NotificationParamsBuilder.PARAM_USER) &&
                    subscribedByDisplayName.equals(
                        ((UserNotificationTemplateData) params.get(NotificationParamsBuilder.PARAM_USER)).getDisplayName()
                    )
            )
        );
    }

    @Test
    public void shouldTransferSubscriptionWithDepecratedApiKey() throws Exception {
        final TransferSubscriptionEntity transferSubscription = new TransferSubscriptionEntity();
        transferSubscription.setId(SUBSCRIPTION_ID);
        transferSubscription.setPlan(PLAN_ID);

        when(subscription.getId()).thenReturn(SUBSCRIPTION_ID);
        when(subscription.getApplication()).thenReturn(APPLICATION_ID);
        when(subscription.getPlan()).thenReturn(PLAN_ID);
        when(subscription.getStatus()).thenReturn(ACCEPTED);
        when(subscription.getReferenceId()).thenReturn(API_ID);
        when(subscription.getReferenceType()).thenReturn(SubscriptionReferenceType.API);
        when(subscription.getIdentifier()).thenReturn(API_ID);

        when(subscriptionRepository.findById(SUBSCRIPTION_ID)).thenReturn(Optional.of(subscription));
        when(subscriptionRepository.update(any())).thenReturn(subscription);
        ApiKey apiKey = new ApiKey();
        apiKey.setSubscription(SUBSCRIPTION_ID);
        apiKey.setPlan("old-plan");
        when(apiKeyRepository.findBySubscription(SUBSCRIPTION_ID)).thenReturn(Set.of(apiKey));
        planEntity.setStatus(PlanStatus.PUBLISHED);
        planEntity.setSecurity(PlanSecurityType.API_KEY);
        planEntity.setReferenceId(API_ID);
        when(planSearchService.findById(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(planEntity);
        when(applicationService.findById(GraviteeContext.getExecutionContext(), APPLICATION_ID)).thenReturn(application);
        application.setPrimaryOwner(new PrimaryOwnerEntity());

        subscriptionService.transfer(GraviteeContext.getExecutionContext(), transferSubscription, USER_ID);

        verify(notifierService).trigger(
            eq(GraviteeContext.getExecutionContext()),
            eq(ApiHook.SUBSCRIPTION_TRANSFERRED),
            eq(NotificationReferenceType.API),
            eq(API_ID),
            anyMap()
        );
        verify(notifierService).trigger(
            eq(GraviteeContext.getExecutionContext()),
            eq(ApplicationHook.SUBSCRIPTION_TRANSFERRED),
            anyString(),
            anyMap()
        );
        verify(subscription).setUpdatedAt(any());
        verify(apiKeyRepository).update(any());
        assertThat(apiKey.getUpdatedAt()).isNotNull();
        assertThat(apiKey.getPlan()).isEqualTo(PLAN_ID);
    }

    @Test
    public void shouldTransferSubscriptionWithNewApiKey() throws Exception {
        final TransferSubscriptionEntity transferSubscription = new TransferSubscriptionEntity();
        transferSubscription.setId(SUBSCRIPTION_ID);
        transferSubscription.setPlan(PLAN_ID);

        when(subscription.getId()).thenReturn(SUBSCRIPTION_ID);
        when(subscription.getApplication()).thenReturn(APPLICATION_ID);
        when(subscription.getPlan()).thenReturn(PLAN_ID);
        when(subscription.getStatus()).thenReturn(ACCEPTED);
        when(subscription.getReferenceId()).thenReturn(API_ID);
        when(subscription.getReferenceType()).thenReturn(SubscriptionReferenceType.API);
        when(subscription.getIdentifier()).thenReturn(API_ID);

        when(subscriptionRepository.findById(SUBSCRIPTION_ID)).thenReturn(Optional.of(subscription));
        when(subscriptionRepository.update(any())).thenReturn(subscription);
        ApiKey apiKey = new ApiKey();
        apiKey.setSubscriptions(List.of(SUBSCRIPTION_ID));
        when(apiKeyRepository.findBySubscription(SUBSCRIPTION_ID)).thenReturn(Set.of(apiKey));
        planEntity.setStatus(PlanStatus.PUBLISHED);
        planEntity.setSecurity(PlanSecurityType.API_KEY);
        planEntity.setReferenceId(API_ID);
        when(planSearchService.findById(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(planEntity);
        when(applicationService.findById(GraviteeContext.getExecutionContext(), APPLICATION_ID)).thenReturn(application);
        application.setPrimaryOwner(new PrimaryOwnerEntity());

        subscriptionService.transfer(GraviteeContext.getExecutionContext(), transferSubscription, USER_ID);

        verify(notifierService).trigger(
            eq(GraviteeContext.getExecutionContext()),
            eq(ApiHook.SUBSCRIPTION_TRANSFERRED),
            eq(NotificationReferenceType.API),
            eq(API_ID),
            anyMap()
        );
        verify(notifierService).trigger(
            eq(GraviteeContext.getExecutionContext()),
            eq(ApplicationHook.SUBSCRIPTION_TRANSFERRED),
            anyString(),
            anyMap()
        );
        verify(subscription).setUpdatedAt(any());
        verify(apiKeyRepository).update(any());
        assertThat(apiKey.getUpdatedAt()).isNotNull();
    }

    @Test
    public void shouldNotTransferSubscription_onPlanWithGeneralConditions() throws Exception {
        assertThrows(TransferNotAllowedException.class, () -> {
            final TransferSubscriptionEntity transferSubscription = new TransferSubscriptionEntity();
            transferSubscription.setId(SUBSCRIPTION_ID);
            transferSubscription.setPlan(PLAN_ID);

            when(subscriptionRepository.findById(SUBSCRIPTION_ID)).thenReturn(Optional.of(subscription));
            when(subscription.getPlan()).thenReturn(PLAN_ID);
            planEntity.setStatus(PlanStatus.PUBLISHED);
            planEntity.setSecurity(PlanSecurityType.API_KEY);
            planEntity.setGeneralConditions("general-conditions-page-id");
            when(planSearchService.findById(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(planEntity);

            subscriptionService.transfer(GraviteeContext.getExecutionContext(), transferSubscription, USER_ID);
        });
    }

    @Test
    public void shouldNotTransferSubscription_onPlanAttachedToAnotherApi() throws Exception {
        assertThrows(TransferNotAllowedException.class, () -> {
            final TransferSubscriptionEntity transferSubscription = new TransferSubscriptionEntity();
            transferSubscription.setId(SUBSCRIPTION_ID);
            transferSubscription.setPlan(PLAN_ID);

            when(subscription.getPlan()).thenReturn(PLAN_ID);
            when(subscriptionRepository.findById(SUBSCRIPTION_ID)).thenReturn(Optional.of(subscription));
            planEntity.setStatus(PlanStatus.PUBLISHED);
            planEntity.setSecurity(PlanSecurityType.API_KEY);
            planEntity.setApi("another");
            planEntity.setReferenceId("another");
            planEntity.setReferenceType(GenericPlanEntity.ReferenceType.API);
            when(planSearchService.findById(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(planEntity);

            subscriptionService.transfer(GraviteeContext.getExecutionContext(), transferSubscription, USER_ID);
        });
    }

    @Test
    public void shouldNotTransferSubscription_onNonPublishedPlan() throws Exception {
        assertThrows(TransferNotAllowedException.class, () -> {
            final TransferSubscriptionEntity transferSubscription = new TransferSubscriptionEntity();
            transferSubscription.setId(SUBSCRIPTION_ID);
            transferSubscription.setPlan(PLAN_ID);

            when(subscription.getPlan()).thenReturn(PLAN_ID);
            when(subscriptionRepository.findById(SUBSCRIPTION_ID)).thenReturn(Optional.of(subscription));
            planEntity.setStatus(PlanStatus.STAGING);
            planEntity.setSecurity(PlanSecurityType.API_KEY);
            planEntity.setApi("another");
            when(planSearchService.findById(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(planEntity);

            subscriptionService.transfer(GraviteeContext.getExecutionContext(), transferSubscription, USER_ID);
        });
    }

    @Test
    public void shouldNotTransferSubscription_onStandardPlanFromPushPlan() throws Exception {
        assertThrows(TransferNotAllowedException.class, () -> {
            final TransferSubscriptionEntity transferSubscription = new TransferSubscriptionEntity();
            transferSubscription.setId(SUBSCRIPTION_ID);
            transferSubscription.setPlan(PLAN_ID);

            when(subscription.getPlan()).thenReturn("push-plan-id");
            when(subscriptionRepository.findById(SUBSCRIPTION_ID)).thenReturn(Optional.of(subscription));
            planEntity.setStatus(PlanStatus.PUBLISHED);
            planEntity.setSecurity(PlanSecurityType.API_KEY);
            planEntity.setApi("another");
            when(planSearchService.findById(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(planEntity);
            PlanEntity pushPlan = new PlanEntity();
            pushPlan.setStatus(PlanStatus.PUBLISHED);
            pushPlan.setApi("another");
            pushPlan.setReferenceId("another");
            pushPlan.setReferenceType(GenericPlanEntity.ReferenceType.API);
            when(planSearchService.findById(GraviteeContext.getExecutionContext(), "push-plan-id")).thenReturn(pushPlan);

            subscriptionService.transfer(GraviteeContext.getExecutionContext(), transferSubscription, USER_ID);
        });
    }

    @Test
    public void shouldNotTransferSubscription_onPushPlanFromStandardPlan() throws Exception {
        assertThrows(TransferNotAllowedException.class, () -> {
            final TransferSubscriptionEntity transferSubscription = new TransferSubscriptionEntity();
            transferSubscription.setId(SUBSCRIPTION_ID);
            transferSubscription.setPlan("push-plan-id");

            when(subscription.getPlan()).thenReturn(PLAN_ID);
            when(subscriptionRepository.findById(SUBSCRIPTION_ID)).thenReturn(Optional.of(subscription));
            planEntity.setStatus(PlanStatus.PUBLISHED);
            planEntity.setSecurity(PlanSecurityType.API_KEY);
            planEntity.setReferenceType(GenericPlanEntity.ReferenceType.API);
            planEntity.setReferenceId("another");
            when(planSearchService.findById(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(planEntity);
            PlanEntity pushPlan = new PlanEntity();
            pushPlan.setStatus(PlanStatus.PUBLISHED);
            pushPlan.setApi("another");
            pushPlan.setReferenceId("another");
            pushPlan.setReferenceType(GenericPlanEntity.ReferenceType.API);
            when(planSearchService.findById(GraviteeContext.getExecutionContext(), "push-plan-id")).thenReturn(pushPlan);

            subscriptionService.transfer(GraviteeContext.getExecutionContext(), transferSubscription, USER_ID);
        });
    }

    @Test
    public void shouldNotTransferSubscription_onPlanWithDifferentSecurity() throws Exception {
        assertThrows(TransferNotAllowedException.class, () -> {
            final TransferSubscriptionEntity transferSubscription = new TransferSubscriptionEntity();
            transferSubscription.setId(SUBSCRIPTION_ID);
            transferSubscription.setPlan(PLAN_ID);

            when(subscription.getPlan()).thenReturn("JWT-plan-id");
            when(subscriptionRepository.findById(SUBSCRIPTION_ID)).thenReturn(Optional.of(subscription));
            planEntity.setStatus(PlanStatus.PUBLISHED);
            planEntity.setSecurity(PlanSecurityType.API_KEY);
            planEntity.setApi("another");
            when(planSearchService.findById(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(planEntity);
            PlanEntity jwtPlan = new PlanEntity();
            jwtPlan.setStatus(PlanStatus.PUBLISHED);
            jwtPlan.setSecurity(PlanSecurityType.JWT);
            jwtPlan.setApi("another");
            jwtPlan.setReferenceId("another");
            jwtPlan.setReferenceType(GenericPlanEntity.ReferenceType.API);
            when(planSearchService.findById(GraviteeContext.getExecutionContext(), "JWT-plan-id")).thenReturn(jwtPlan);

            subscriptionService.transfer(GraviteeContext.getExecutionContext(), transferSubscription, USER_ID);
        });
    }

    @Test
    public void shouldNotCreateBecauseRestricted() {
        assertThrows(PlanRestrictedException.class, () -> {
            // Stub
            planEntity.setExcludedGroups(List.of("excl1", "excl2"));
            planEntity.setApi("api1");

            when(planSearchService.findById(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(planEntity);
            final GroupEntity group = new GroupEntity();
            group.setId("excl2");

            final SecurityContext securityContext = mock(SecurityContext.class);
            Authentication authMock = new TestingAuthenticationToken(null, null, "USER");
            when(securityContext.getAuthentication()).thenReturn(authMock);
            SecurityContextHolder.setContext(securityContext);

            // Run
            subscriptionService.create(GraviteeContext.getExecutionContext(), new NewSubscriptionEntity(PLAN_ID, APPLICATION_ID));
        });
    }

    @Test
    public void shouldCreateWithGroupRestriction_BecauseAdmin() throws Exception {
        // Prepare data
        planEntity.setExcludedGroups(List.of("excl1", "excl2"));
        planEntity.setApi("api1");
        planEntity.setReferenceId("api1");
        planEntity.setReferenceType(GenericPlanEntity.ReferenceType.API);
        when(planSearchService.findById(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(planEntity);

        // Stub
        when(planSearchService.findById(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(planEntity);
        when(applicationService.findById(GraviteeContext.getExecutionContext(), APPLICATION_ID)).thenReturn(application);
        when(apiTemplateService.findByIdForTemplates(GraviteeContext.getExecutionContext(), "api1")).thenReturn(apiModelEntity);

        when(subscriptionRepository.create(any())).thenAnswer(
            (Answer<Subscription>) invocation -> {
                Subscription subscription = (Subscription) invocation.getArguments()[0];
                subscription.setId(SUBSCRIPTION_ID);
                return subscription;
            }
        );

        final SecurityContext securityContext = mock(SecurityContext.class);
        UserDetails principal = new UserDetails("toto", "pwdtoto", List.of(new SimpleGrantedAuthority(ENVIRONMENT_ADMIN)));
        Authentication authMock = new TestingAuthenticationToken(principal, null, ENVIRONMENT_ADMIN);
        when(securityContext.getAuthentication()).thenReturn(authMock);
        SecurityContextHolder.setContext(securityContext);

        // Run
        final SubscriptionEntity subscriptionEntity = subscriptionService.create(
            GraviteeContext.getExecutionContext(),
            new NewSubscriptionEntity(PLAN_ID, APPLICATION_ID)
        );

        // Verify
        verify(subscriptionRepository, times(1)).create(any(Subscription.class));
        assertNotNull(subscriptionEntity.getId());
        assertNotNull(subscriptionEntity.getApplication());
        assertNotNull(subscriptionEntity.getCreatedAt());
    }

    @Test
    public void search_pageable_with_apikey_should_find_api_keys_by_key_and_filter_results_according_to_query() throws TechnicalException {
        SubscriptionQuery query = new SubscriptionQuery();
        query.setApiKey("searched-api-key");
        query.setApis(List.of("api-id-1", "api-id-3"));
        query.setStatuses(List.of(SubscriptionStatus.PENDING, SubscriptionStatus.ACCEPTED));

        when(apiKeyService.findByKey(GraviteeContext.getExecutionContext(), "searched-api-key")).thenReturn(
            List.of(
                buildTestApiKeyForSubscription("subscription-1"),
                buildTestApiKeyForSubscription("subscription-2"),
                buildTestApiKeyForSubscription("subscription-3"),
                buildTestApiKeyForSubscription("subscription-4")
            )
        );

        // subscription1 should be returned cause matches api and status query
        Subscription subscription1 = buildTestSubscription("sub1", "api-id-1", ACCEPTED);
        when(subscriptionRepository.findByIdIn(List.of("subscription-1"))).thenReturn(List.of(subscription1));

        // subscription2 should be filtered cause API id doesn't match
        Subscription subscription2 = buildTestSubscription("sub2", "api-id-2", PENDING);
        when(subscriptionRepository.findByIdIn(List.of("subscription-2"))).thenReturn(List.of(subscription2));

        // subscription3 should be returned cause matches api and status query
        Subscription subscription3 = buildTestSubscription("sub3", "api-id-3", PENDING);
        when(subscriptionRepository.findByIdIn(List.of("subscription-3"))).thenReturn(List.of(subscription3));

        // subscription4 should be filtered cause status doesn't match
        Subscription subscription4 = buildTestSubscription("sub4", "api-id-4", PAUSED);
        when(subscriptionRepository.findByIdIn(List.of("subscription-4"))).thenReturn(List.of(subscription4));

        Page<SubscriptionEntity> page = subscriptionService.search(
            GraviteeContext.getExecutionContext(),
            query,
            Mockito.mock(Pageable.class)
        );

        assertEquals(2, page.getTotalElements());
        assertEquals("sub1", page.getContent().get(0).getId());
        assertEquals("sub3", page.getContent().get(1).getId());
    }

    @Test
    public void search_pageable_with_apikey_should_only_return_subscriptions_of_the_requested_api_product() throws TechnicalException {
        SubscriptionQuery query = SubscriptionQuery.builder()
            .apiKey("searched-api-key")
            .referenceId("api-product-1")
            .referenceType(GenericPlanEntity.ReferenceType.API_PRODUCT)
            .build();

        when(apiKeyService.findByKey(GraviteeContext.getExecutionContext(), "searched-api-key")).thenReturn(
            List.of(
                buildTestApiKeyForSubscription("subscription-1"),
                buildTestApiKeyForSubscription("subscription-2"),
                buildTestApiKeyForSubscription("subscription-3"),
                buildTestApiKeyForSubscription("subscription-4")
            )
        );

        Subscription onRequestedProduct = buildTestSubscription(
            "sub1",
            "api-product-1",
            ACCEPTED,
            null,
            null,
            null,
            SubscriptionReferenceType.API_PRODUCT
        );
        Subscription onAnotherProduct = buildTestSubscription(
            "sub2",
            "api-product-2",
            ACCEPTED,
            null,
            null,
            null,
            SubscriptionReferenceType.API_PRODUCT
        );
        Subscription onAnApi = buildTestSubscription("sub3", "api-id-1", ACCEPTED);
        Subscription onAnApiWithTheProductId = buildTestSubscription("sub4", "api-product-1", ACCEPTED);
        when(subscriptionRepository.findByIdIn(List.of("subscription-1"))).thenReturn(List.of(onRequestedProduct));
        when(subscriptionRepository.findByIdIn(List.of("subscription-2"))).thenReturn(List.of(onAnotherProduct));
        when(subscriptionRepository.findByIdIn(List.of("subscription-3"))).thenReturn(List.of(onAnApi));
        when(subscriptionRepository.findByIdIn(List.of("subscription-4"))).thenReturn(List.of(onAnApiWithTheProductId));

        Page<SubscriptionEntity> page = subscriptionService.search(
            GraviteeContext.getExecutionContext(),
            query,
            Mockito.mock(Pageable.class)
        );

        assertEquals(1, page.getTotalElements());
        assertEquals("sub1", page.getContent().get(0).getId());
    }

    @Test
    public void search_pageable_with_apikey_should_only_return_subscriptions_of_the_requested_reference_types() throws TechnicalException {
        SubscriptionQuery query = SubscriptionQuery.builder()
            .apiKey("searched-api-key")
            .referenceTypes(Set.of(GenericPlanEntity.ReferenceType.API_PRODUCT))
            .build();

        when(apiKeyService.findByKey(GraviteeContext.getExecutionContext(), "searched-api-key")).thenReturn(
            List.of(buildTestApiKeyForSubscription("subscription-1"), buildTestApiKeyForSubscription("subscription-2"))
        );
        Subscription onAProduct = buildTestSubscription(
            "sub1",
            "api-product-1",
            ACCEPTED,
            null,
            null,
            null,
            SubscriptionReferenceType.API_PRODUCT
        );
        Subscription onAnApi = buildTestSubscription("sub2", "api-id-1", ACCEPTED);
        when(subscriptionRepository.findByIdIn(List.of("subscription-1"))).thenReturn(List.of(onAProduct));
        when(subscriptionRepository.findByIdIn(List.of("subscription-2"))).thenReturn(List.of(onAnApi));

        Page<SubscriptionEntity> page = subscriptionService.search(
            GraviteeContext.getExecutionContext(),
            query,
            Mockito.mock(Pageable.class)
        );

        assertEquals(1, page.getTotalElements());
        assertEquals("sub1", page.getContent().get(0).getId());
    }

    @Test
    public void shouldGetMetadataWithNoSubscriptions() {
        SubscriptionMetadataQuery query = new SubscriptionMetadataQuery("DEFAULT", "DEFAULT", List.of());
        Metadata metadata = subscriptionService.getMetadata(GraviteeContext.getExecutionContext(), query);
        assertNotNull(metadata);
        assertTrue(metadata.toMap().isEmpty());
    }

    @Test
    public void shouldGetAllMetadataWithSubscriptions() {
        when(apiEntity.getId()).thenReturn(API_ID);
        when(apiSearchService.findGenericByEnvironmentAndIdIn(GraviteeContext.getExecutionContext(), Set.of(API_ID))).thenReturn(
            Set.of(apiEntity)
        );
        when(apiEntity.getPrimaryOwner()).thenReturn(primaryOwnerEntity);
        when(primaryOwnerEntity.getDisplayName()).thenReturn("Primary Owner Display Name");
        final SubscriptionEntity subscriptionEntity = new SubscriptionEntity();
        subscriptionEntity.setId(SUBSCRIPTION_ID);
        subscriptionEntity.setApplication(APPLICATION_ID);
        subscriptionEntity.setReferenceId(API_ID);
        subscriptionEntity.setReferenceType("API");
        subscriptionEntity.setSubscribedBy(SUBSCRIBER_ID);
        subscriptionEntity.setPlan(PLAN_ID);
        SubscriptionMetadataQuery query = new SubscriptionMetadataQuery("DEFAULT", "DEFAULT", List.of(subscriptionEntity))
            .withApplications(true)
            .withPlans(true)
            .withApis(true)
            .withSubscribers(true)
            .includeDetails();

        Metadata metadata = subscriptionService.getMetadata(GraviteeContext.getExecutionContext(), query);
        assertFalse(metadata.toMap().isEmpty());

        assertNotNull(metadata);
        Mockito.verify(applicationService, times(1)).findByIdsAndStatus(
            eq(GraviteeContext.getExecutionContext()),
            eq(Set.of(APPLICATION_ID)),
            eq(ApplicationStatus.ACTIVE)
        );
        Mockito.verify(apiSearchService, times(1)).findGenericByEnvironmentAndIdIn(
            eq(GraviteeContext.getExecutionContext()),
            eq(Set.of(API_ID))
        );
        Mockito.verify(planSearchService, times(1)).findByIdIn(eq(GraviteeContext.getExecutionContext()), eq(Set.of(PLAN_ID)));
        Mockito.verify(userService, times(1)).findByIds(eq(GraviteeContext.getExecutionContext()), eq(Set.of(SUBSCRIBER_ID)));
        Mockito.verify(apiEntrypointService, times(1)).getApiEntrypoints(GraviteeContext.getExecutionContext(), apiEntity);
    }

    @Test
    public void shouldIncludeApplicationPrimaryOwnerInSubscriptionMetadata() throws TechnicalException {
        String appPrimaryOwnerId = "app-owner-id";
        String appPrimaryOwnerName = "App Owner Name";
        String appPrimaryOwnerEmail = "app.owner@example.com";

        PrimaryOwnerEntity appPrimaryOwner = new PrimaryOwnerEntity();
        appPrimaryOwner.setId(appPrimaryOwnerId);
        appPrimaryOwner.setDisplayName(appPrimaryOwnerName);
        appPrimaryOwner.setEmail(appPrimaryOwnerEmail);

        io.gravitee.rest.api.model.application.ApplicationListItem applicationListItem =
            io.gravitee.rest.api.model.application.ApplicationListItem.builder()
                .id(APPLICATION_ID)
                .name("Test Application")
                .description("Test Application Description")
                .status("ACTIVE")
                .primaryOwner(appPrimaryOwner)
                .build();

        final SubscriptionEntity subscriptionEntity = new SubscriptionEntity();
        subscriptionEntity.setId(SUBSCRIPTION_ID);
        subscriptionEntity.setApplication(APPLICATION_ID);
        subscriptionEntity.setReferenceId(API_ID);
        subscriptionEntity.setReferenceType("API");
        subscriptionEntity.setPlan(PLAN_ID);
        subscriptionEntity.setSubscribedBy(SUBSCRIBER_ID);

        when(
            applicationService.findByIdsAndStatus(
                eq(GraviteeContext.getExecutionContext()),
                eq(Set.of(APPLICATION_ID)),
                eq(ApplicationStatus.ACTIVE)
            )
        ).thenReturn(Set.of(applicationListItem));
        SubscriptionMetadataQuery query = new SubscriptionMetadataQuery("DEFAULT", "DEFAULT", List.of(subscriptionEntity)).withApplications(
            true
        );

        Metadata metadata = subscriptionService.getMetadata(GraviteeContext.getExecutionContext(), query);

        assertNotNull(metadata);
        assertFalse(metadata.toMap().isEmpty());
        Mockito.verify(applicationService, times(1)).findByIdsAndStatus(
            eq(GraviteeContext.getExecutionContext()),
            eq(Set.of(APPLICATION_ID)),
            eq(ApplicationStatus.ACTIVE)
        );
        Map<String, Map<String, Object>> metadataMap = metadata.toMap();
        assertTrue(metadataMap.containsKey(APPLICATION_ID));
        Map<String, Object> appMetadata = metadataMap.get(APPLICATION_ID);
        assertNotNull(appMetadata);
        assertEquals("Test Application", appMetadata.get("name"));
    }

    @Test
    public void shouldGetMetadataForApiProductSubscription_applicationAndPlan() throws TechnicalException {
        String apiProductId = "api-product-id";
        String appPrimaryOwnerId = "app-owner-id";
        String appPrimaryOwnerName = "Product App Owner";

        PrimaryOwnerEntity appPrimaryOwner = new PrimaryOwnerEntity();
        appPrimaryOwner.setId(appPrimaryOwnerId);
        appPrimaryOwner.setDisplayName(appPrimaryOwnerName);
        appPrimaryOwner.setEmail("product.app.owner@example.com");
        appPrimaryOwner.setType("USER");

        io.gravitee.rest.api.model.application.ApplicationListItem applicationListItem =
            io.gravitee.rest.api.model.application.ApplicationListItem.builder()
                .id(APPLICATION_ID)
                .name("API Product Application")
                .description("Application subscribed to API Product")
                .status("ACTIVE")
                .type("WEB")
                .primaryOwner(appPrimaryOwner)
                .build();

        io.gravitee.rest.api.model.v4.plan.PlanEntity planEntityV4 = new io.gravitee.rest.api.model.v4.plan.PlanEntity();
        planEntityV4.setId(PLAN_ID);
        planEntityV4.setReferenceId(apiProductId);
        planEntityV4.setReferenceType(io.gravitee.rest.api.model.v4.plan.GenericPlanEntity.ReferenceType.API_PRODUCT);
        planEntityV4.setName("Plan Name");
        planEntityV4.setMode(PlanMode.STANDARD);

        final SubscriptionEntity subscriptionEntity = new SubscriptionEntity();
        subscriptionEntity.setId(SUBSCRIPTION_ID);
        subscriptionEntity.setApplication(APPLICATION_ID);
        subscriptionEntity.setReferenceId(apiProductId);
        subscriptionEntity.setReferenceType("API_PRODUCT");
        subscriptionEntity.setPlan(PLAN_ID);
        subscriptionEntity.setStatus(SubscriptionStatus.ACCEPTED);

        when(
            applicationService.findByIdsAndStatus(
                eq(GraviteeContext.getExecutionContext()),
                eq(Set.of(APPLICATION_ID)),
                eq(ApplicationStatus.ACTIVE)
            )
        ).thenReturn(Set.of(applicationListItem));
        when(planSearchService.findByIdIn(eq(GraviteeContext.getExecutionContext()), eq(Set.of(PLAN_ID)))).thenReturn(Set.of(planEntityV4));

        SubscriptionMetadataQuery query = new SubscriptionMetadataQuery("DEFAULT", "DEFAULT", List.of(subscriptionEntity))
            .withApplications(true)
            .withPlans(true);

        Metadata metadata = subscriptionService.getMetadata(GraviteeContext.getExecutionContext(), query);

        assertNotNull(metadata);
        assertFalse(metadata.toMap().isEmpty());
        verify(applicationService, times(1)).findByIdsAndStatus(
            eq(GraviteeContext.getExecutionContext()),
            eq(Set.of(APPLICATION_ID)),
            eq(ApplicationStatus.ACTIVE)
        );
        verify(planSearchService, times(1)).findByIdIn(eq(GraviteeContext.getExecutionContext()), eq(Set.of(PLAN_ID)));
        verify(apiSearchService, never()).findGenericByEnvironmentAndIdIn(any(), any());

        Map<String, Map<String, Object>> metadataMap = metadata.toMap();
        assertTrue(metadataMap.containsKey(APPLICATION_ID));
        assertEquals("API Product Application", metadataMap.get(APPLICATION_ID).get("name"));

        assertTrue(metadataMap.containsKey(PLAN_ID));
        assertEquals("Plan Name", metadataMap.get(PLAN_ID).get("name"));
        assertEquals("STANDARD", metadataMap.get(PLAN_ID).get("planMode"));
    }

    @Test
    public void shouldGetEmptyMetadataWithSubscriptions() {
        final SubscriptionEntity subscriptionEntity = new SubscriptionEntity();
        subscriptionEntity.setId(SUBSCRIPTION_ID);
        subscriptionEntity.setApplication(APPLICATION_ID);
        subscriptionEntity.setApi(API_ID);
        subscriptionEntity.setSubscribedBy(SUBSCRIBER_ID);
        subscriptionEntity.setPlan(PLAN_ID);
        SubscriptionMetadataQuery query = new SubscriptionMetadataQuery("DEFAULT", "DEFAULT", List.of(subscriptionEntity))
            .withApplications(false)
            .withPlans(false)
            .withApis(false)
            .withSubscribers(false)
            .excludeDetails();

        Metadata metadata = subscriptionService.getMetadata(GraviteeContext.getExecutionContext(), query);

        assertNotNull(metadata);
        Mockito.verify(applicationService, times(0)).findByIdsAndStatus(
            eq(GraviteeContext.getExecutionContext()),
            eq(Set.of(APPLICATION_ID)),
            eq(ApplicationStatus.ACTIVE)
        );
        Mockito.verify(apiSearchService, times(0)).findGenericByEnvironmentAndIdIn(
            eq(GraviteeContext.getExecutionContext()),
            eq(Set.of(API_ID))
        );
        Mockito.verify(planSearchService, times(0)).findByIdIn(eq(GraviteeContext.getExecutionContext()), eq(Set.of(PLAN_ID)));
        Mockito.verify(userService, times(0)).findByIds(eq(GraviteeContext.getExecutionContext()), eq(Set.of(SUBSCRIBER_ID)));
        Mockito.verify(apiEntrypointService, times(0)).getApiEntrypoints(GraviteeContext.getExecutionContext(), apiEntity);
    }

    @Test
    public void shouldFillApiMetadataAfterService() {
        when(apiEntity.getId()).thenReturn(API_ID);
        when(apiSearchService.findGenericByEnvironmentAndIdIn(GraviteeContext.getExecutionContext(), Set.of(API_ID))).thenReturn(
            Set.of(apiEntity)
        );
        when(apiEntity.getPrimaryOwner()).thenReturn(primaryOwnerEntity);
        when(primaryOwnerEntity.getDisplayName()).thenReturn("Primary Owner Display Name");
        final SubscriptionEntity subscriptionEntity = new SubscriptionEntity();
        subscriptionEntity.setId(SUBSCRIPTION_ID);
        subscriptionEntity.setApplication(APPLICATION_ID);
        subscriptionEntity.setReferenceId(API_ID);
        subscriptionEntity.setReferenceType("API");
        subscriptionEntity.setSubscribedBy(SUBSCRIBER_ID);
        subscriptionEntity.setPlan(PLAN_ID);
        BiFunction<Metadata, GenericApiEntity, GenericApiEntity> delegate = mock(BiFunction.class);
        SubscriptionMetadataQuery query = new SubscriptionMetadataQuery("DEFAULT", "DEFAULT", List.of(subscriptionEntity))
            .withApis(true)
            .fillApiMetadata(delegate);

        Metadata metadata = subscriptionService.getMetadata(GraviteeContext.getExecutionContext(), query);
        assertFalse(metadata.toMap().isEmpty());

        assertNotNull(metadata);
        Mockito.verify(applicationService, times(0)).findByIdsAndStatus(
            eq(GraviteeContext.getExecutionContext()),
            eq(Set.of(APPLICATION_ID)),
            eq(ApplicationStatus.ACTIVE)
        );
        Mockito.verify(apiSearchService, times(1)).findGenericByEnvironmentAndIdIn(
            eq(GraviteeContext.getExecutionContext()),
            eq(Set.of(API_ID))
        );
        Mockito.verify(planSearchService, times(0)).findByIdIn(eq(GraviteeContext.getExecutionContext()), eq(Set.of(PLAN_ID)));
        Mockito.verify(userService, times(0)).findByIds(eq(GraviteeContext.getExecutionContext()), eq(Set.of(SUBSCRIBER_ID)));
        Mockito.verify(apiEntrypointService, times(0)).getApiEntrypoints(GraviteeContext.getExecutionContext(), apiEntity);
        Mockito.verify(delegate, times(1)).apply(any(Metadata.class), eq(apiEntity));
    }

    @Test
    public void search_should_not_fill_planSecurity_nor_apiKeys_if_boolean_to_false() throws TechnicalException {
        SubscriptionQuery query = new SubscriptionQuery();
        query.setApis(List.of("api-id-1"));

        Subscription subscription1 = buildTestSubscription("sub1", "api-id-1", ACCEPTED, "plan-id", null, null);
        when(subscriptionRepository.search(any(), any(), any())).thenReturn(new Page<>(List.of(subscription1), 1, 1, 1));

        Page<SubscriptionEntity> page = subscriptionService.search(
            GraviteeContext.getExecutionContext(),
            query,
            Mockito.mock(Pageable.class),
            false,
            false
        );

        assertEquals("sub1", page.getContent().get(0).getId());
        assertNull(page.getContent().get(0).getSecurity());
        assertNull(page.getContent().get(0).getKeys());
        verifyNoInteractions(planSearchService);
        verifyNoInteractions(apiKeyService);
    }

    @Test
    public void search_should_fill_plan_security_if_boolean_to_true() throws TechnicalException {
        SubscriptionQuery query = new SubscriptionQuery();
        query.setApis(List.of("api-id-1"));

        Subscription subscription1 = buildTestSubscription("sub1", "api-id-1", ACCEPTED, "plan-id", null, null);
        when(subscriptionRepository.search(any(), any(), any())).thenReturn(new Page<>(List.of(subscription1), 1, 1, 1));

        PlanEntity foundPlan = new PlanEntity();
        foundPlan.setId("plan-id");
        foundPlan.setSecurity(PlanSecurityType.OAUTH2);
        foundPlan.setReferenceId("api-id-1");
        foundPlan.setReferenceType(GenericPlanEntity.ReferenceType.API);
        when(planSearchService.findByIdIn(GraviteeContext.getExecutionContext(), Set.of("plan-id"))).thenReturn(Set.of(foundPlan));

        Page<SubscriptionEntity> page = subscriptionService.search(
            GraviteeContext.getExecutionContext(),
            query,
            Mockito.mock(Pageable.class),
            false,
            true
        );

        assertEquals("sub1", page.getContent().get(0).getId());
        assertEquals("OAUTH2", page.getContent().get(0).getSecurity());
        assertNull(page.getContent().get(0).getKeys());
        verifyNoInteractions(apiKeyService);
    }

    @Test
    public void search_should_fill_apikeys_if_boolean_to_true() throws TechnicalException {
        SubscriptionQuery query = new SubscriptionQuery();
        query.setApis(List.of("api-id-1"));

        Subscription subscription1 = buildTestSubscription("sub1", "api-id-1", ACCEPTED, "plan-id", null, null);
        when(subscriptionRepository.search(any(), any(), any())).thenReturn(new Page<>(List.of(subscription1), 1, 1, 1));

        ApiKeyEntity apiKey = new ApiKeyEntity();
        apiKey.setKey("my-api-key");
        when(apiKeyService.findBySubscription(GraviteeContext.getExecutionContext(), "sub1")).thenReturn(List.of(apiKey));

        Page<SubscriptionEntity> page = subscriptionService.search(
            GraviteeContext.getExecutionContext(),
            query,
            Mockito.mock(Pageable.class),
            true,
            false
        );

        assertEquals("sub1", page.getContent().get(0).getId());
        assertNull(page.getContent().get(0).getSecurity());
        assertEquals("my-api-key", page.getContent().get(0).getKeys().get(0));
        verifyNoInteractions(planSearchService);
    }

    @Test
    public void shouldUpdateSubscriptionWithEndingDateAndSetApiKeyExpirationIfNotSharedApikey() throws Exception {
        UpdateSubscriptionEntity updatedSubscription = new UpdateSubscriptionEntity();
        updatedSubscription.setId(SUBSCRIPTION_ID);
        updatedSubscription.setEndingAt(new Date());

        application.setApiKeyMode(ApiKeyMode.UNSPECIFIED);

        Subscription subscription = buildTestSubscription(ACCEPTED);
        subscription.setEndingAt(updatedSubscription.getEndingAt());

        // Stub
        when(subscriptionRepository.findById(SUBSCRIPTION_ID)).thenReturn(Optional.of(subscription));
        when(subscriptionRepository.update(any())).thenAnswer(returnsFirstArg());
        planEntity.setSecurity(PlanSecurityType.API_KEY);
        when(planSearchService.findById(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(planEntity);

        List<ApiKeyEntity> apiKeys = List.of(
            buildTestApiKey("apikey-1", false, false),
            buildTestApiKey("apikey-2", true, false),
            buildTestApiKey("apikey-3", false, false),
            buildTestApiKey("apikey-4", false, true)
        );
        when(apiKeyService.findBySubscription(GraviteeContext.getExecutionContext(), SUBSCRIPTION_ID)).thenReturn(apiKeys);

        // Run
        subscriptionService.update(GraviteeContext.getExecutionContext(), updatedSubscription);

        // verify apikey 1 and 3 expiration date has been updated as they are not revoked nor expired
        verify(subscriptionRepository, times(1)).update(subscription);
        verify(apiKeyService, times(1)).findBySubscription(GraviteeContext.getExecutionContext(), SUBSCRIPTION_ID);
        verify(apiKeyService, times(1)).update(
            eq(GraviteeContext.getExecutionContext()),
            argThat(apiKey -> apiKey.getId().equals("apikey-1") && apiKey.getExpireAt().equals(updatedSubscription.getEndingAt()))
        );
        verify(apiKeyService, times(1)).update(
            eq(GraviteeContext.getExecutionContext()),
            argThat(apiKey -> apiKey.getId().equals("apikey-3") && apiKey.getExpireAt().equals(updatedSubscription.getEndingAt()))
        );
        verifyNoMoreInteractions(apiKeyService);
    }

    @Test
    public void shouldUpdateSubscriptionWithEndingDateAndDontSetApiKeyExpirationIfSharedApikey() throws Exception {
        UpdateSubscriptionEntity updatedSubscription = new UpdateSubscriptionEntity();
        updatedSubscription.setId(SUBSCRIPTION_ID);
        updatedSubscription.setEndingAt(new Date());

        application.setApiKeyMode(ApiKeyMode.SHARED);

        Subscription subscription = buildTestSubscription(ACCEPTED);
        subscription.setEndingAt(updatedSubscription.getEndingAt());

        // Stub
        when(subscriptionRepository.findById(SUBSCRIPTION_ID)).thenReturn(Optional.of(subscription));
        when(subscriptionRepository.update(any())).thenAnswer(returnsFirstArg());
        planEntity.setSecurity(PlanSecurityType.API_KEY);
        when(planSearchService.findById(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(planEntity);

        List<ApiKeyEntity> apiKeys = List.of(
            buildTestApiKey("apikey-1", false, false),
            buildTestApiKey("apikey-2", true, false),
            buildTestApiKey("apikey-3", false, false),
            buildTestApiKey("apikey-4", false, true)
        );
        when(apiKeyService.findBySubscription(GraviteeContext.getExecutionContext(), SUBSCRIPTION_ID)).thenReturn(apiKeys);

        // Run
        subscriptionService.update(GraviteeContext.getExecutionContext(), updatedSubscription);

        // subscription has been updated, but no API Key has been updated because they are shared with other subscriptions
        verify(subscriptionRepository, times(1)).update(subscription);
        verify(apiKeyService, times(1)).findBySubscription(GraviteeContext.getExecutionContext(), SUBSCRIPTION_ID);
        verifyNoMoreInteractions(apiKeyService);
    }

    @Test
    public void shouldNotUpdateSubscriptionConfigurationCauseNotFound() {
        assertThrows(SubscriptionNotFoundException.class, () -> {
            UpdateSubscriptionConfigurationEntity updateSubscriptionConfigurationEntity = new UpdateSubscriptionConfigurationEntity();
            updateSubscriptionConfigurationEntity.setSubscriptionId(SUBSCRIPTION_ID);

            subscriptionService.update(GraviteeContext.getExecutionContext(), updateSubscriptionConfigurationEntity);
        });
    }

    @Test
    public void shouldNotUpdateSubscriptionCauseClosed() throws TechnicalException {
        assertThrows(SubscriptionNotUpdatableException.class, () -> {
            UpdateSubscriptionConfigurationEntity updateSubscriptionConfigurationEntity = new UpdateSubscriptionConfigurationEntity();
            updateSubscriptionConfigurationEntity.setSubscriptionId(SUBSCRIPTION_ID);

            when(subscription.getStatus()).thenReturn(Subscription.Status.CLOSED);
            when(subscriptionRepository.findById(SUBSCRIPTION_ID)).thenReturn(Optional.of(subscription));

            subscriptionService.update(GraviteeContext.getExecutionContext(), updateSubscriptionConfigurationEntity);
        });
    }

    @Test
    public void should_keep_the_webhook_conditions_as_sent() throws Exception {
        io.gravitee.rest.api.model.v4.plan.PlanEntity planV4 = new io.gravitee.rest.api.model.v4.plan.PlanEntity();
        planV4.setValidation(AUTO);
        planV4.setMode(PlanMode.PUSH);
        when(planSearchService.findById(eq(GraviteeContext.getExecutionContext()), eq(PLAN_ID))).thenReturn(planV4);
        Subscription subscription = new Subscription();
        subscription.setStatus(Subscription.Status.ACCEPTED);
        subscription.setPlan(PLAN_ID);
        when(subscriptionRepository.findById(SUBSCRIPTION_ID)).thenReturn(Optional.of(subscription));
        when(subscriptionRepository.update(any())).thenAnswer(returnsFirstArg());
        // The conditions carry the characters an EL string holds: braces, '#', single and double quotes.
        String entrypointConfiguration =
            "{\"callbackUrl\":\"https://example.com/hook\",\"retry\":{\"retryOption\":\"Retry On Fail\"," +
            "\"retryStrategy\":\"LINEAR\",\"maxAttempts\":5,\"initialDelaySeconds\":2," +
            "\"validityCondition\":\"{T(java.time.temporal.ChronoUnit).HOURS.between(T(java.time.ZonedDateTime).parse(#jsonPath(#message.content, '$.CreatedAt')), T(java.time.ZonedDateTime).now()) < 24}\"," +
            "\"retryCondition\":\"{#webhookResponse.status == 404 or #webhookResponse.headers['x-reason'][0] == \\\"redeploy\\\"}\"}}";
        UpdateSubscriptionConfigurationEntity update = new UpdateSubscriptionConfigurationEntity();
        update.setSubscriptionId(SUBSCRIPTION_ID);
        SubscriptionConfigurationEntity configuration = new SubscriptionConfigurationEntity();
        configuration.setEntrypointId("webhook");
        configuration.setEntrypointConfiguration(entrypointConfiguration);
        update.setConfiguration(configuration);

        SubscriptionEntity updated = subscriptionService.update(GraviteeContext.getExecutionContext(), update);

        ArgumentCaptor<Subscription> stored = ArgumentCaptor.forClass(Subscription.class);
        verify(subscriptionRepository).update(stored.capture());
        assertThat(objectMapper.readTree(stored.getValue().getConfiguration()).get("entrypointConfiguration")).isEqualTo(
            objectMapper.readTree(entrypointConfiguration)
        );
        assertThat(objectMapper.readTree(updated.getConfiguration().getEntrypointConfiguration())).isEqualTo(
            objectMapper.readTree(entrypointConfiguration)
        );
    }

    @Test
    public void shouldUpdateSubscriptionInFailure() throws TechnicalException {
        io.gravitee.rest.api.model.v4.plan.PlanEntity planV4 = new io.gravitee.rest.api.model.v4.plan.PlanEntity();
        planV4.setValidation(AUTO);
        planV4.setMode(PlanMode.PUSH);
        when(planSearchService.findById(eq(GraviteeContext.getExecutionContext()), eq(PLAN_ID))).thenReturn(planV4);

        Subscription subscription = new Subscription();
        subscription.setStatus(Subscription.Status.ACCEPTED);
        subscription.setPlan(PLAN_ID);
        when(subscriptionRepository.findById(SUBSCRIPTION_ID)).thenReturn(Optional.of(subscription));
        when(subscriptionRepository.update(any())).thenAnswer(returnsFirstArg());
        subscription.setConsumerStatus(Subscription.ConsumerStatus.FAILURE);

        UpdateSubscriptionConfigurationEntity updateSubscriptionConfigurationEntity = new UpdateSubscriptionConfigurationEntity();
        updateSubscriptionConfigurationEntity.setSubscriptionId(SUBSCRIPTION_ID);
        updateSubscriptionConfigurationEntity.setMetadata(Map.of("key", "value"));
        updateSubscriptionConfigurationEntity.setUpdateMetadata(true);
        SubscriptionConfigurationEntity subscriptionConfiguration = new SubscriptionConfigurationEntity();
        subscriptionConfiguration.setEntrypointId("entrypointId");
        subscriptionConfiguration.setEntrypointConfiguration("{\"key\":\"value\"}");
        updateSubscriptionConfigurationEntity.setConfiguration(subscriptionConfiguration);

        subscriptionService.update(GraviteeContext.getExecutionContext(), updateSubscriptionConfigurationEntity);

        // verify subscription has been updated without any status change
        verify(subscriptionRepository).update(
            argThat(
                sub ->
                    sub.getStatus() == ACCEPTED &&
                    Map.of("key", "value").equals(sub.getMetadata()) &&
                    "{\"entrypointId\":\"entrypointId\",\"channel\":null,\"entrypointConfiguration\":{\"key\":\"value\"}}".equals(
                        sub.getConfiguration()
                    ) &&
                    Subscription.ConsumerStatus.STARTED.equals(sub.getConsumerStatus())
            )
        );
    }

    @Test
    public void shouldDropIdentityKeysFromTheCallerMetadataOnCreateOnAFederatedPlan() throws Exception {
        planEntityV4.setDefinitionVersion(DefinitionVersion.FEDERATED);
        planEntityV4.setValidation(MANUAL);
        when(planSearchService.findById(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(planEntityV4);
        when(applicationService.findById(GraviteeContext.getExecutionContext(), APPLICATION_ID)).thenReturn(application);
        when(subscriptionRepository.create(any())).thenAnswer(returnsFirstArg());
        SecurityContextHolder.setContext(generateSecurityContext());
        var newSubscription = new NewSubscriptionEntity(PLAN_ID, APPLICATION_ID);
        newSubscription.setMetadata(callerMetadataWithIdentityKeys());

        subscriptionService.create(GraviteeContext.getExecutionContext(), newSubscription);

        ArgumentCaptor<Subscription> created = ArgumentCaptor.forClass(Subscription.class);
        verify(subscriptionRepository).create(created.capture());
        assertThat(created.getValue().getMetadata()).containsExactly(Map.entry("key", "value"));
    }

    @Test
    public void shouldRemoveAnAutoValidatedFederatedSubscriptionWhoseApprovalIsRefusedBeforeAnythingIsSent() throws Exception {
        var created = givenAnAutoValidatedPlanWhoseAcceptIsRefused(DefinitionVersion.FEDERATED, Subscription.Status.PENDING, Map.of());

        assertThatThrownBy(() ->
            subscriptionService.create(GraviteeContext.getExecutionContext(), new NewSubscriptionEntity(PLAN_ID, APPLICATION_ID))
        ).isInstanceOf(ValidationDomainException.class);

        verify(subscriptionRepository).delete(created.get().getId());
    }

    @Test
    public void shouldEndTheCnHoldOfAnAutoValidatedFederatedSubscriptionRemovedWhileHeld() throws Exception {
        var created = givenAnAutoValidatedPlanWhoseAcceptIsRefused(DefinitionVersion.FEDERATED, Subscription.Status.PENDING, Map.of());
        doThrow(new FederatedMtlsApprovalHeldException("HELD", "a broker is not confirmed", "subscription"))
            .when(acceptSubscriptionDomainService)
            .autoAccept(any(), any(), any(), any(), any(), any());

        assertThatThrownBy(() ->
            subscriptionService.create(GraviteeContext.getExecutionContext(), new NewSubscriptionEntity(PLAN_ID, APPLICATION_ID))
        ).isInstanceOf(FederatedMtlsApprovalHeldException.class);

        verify(subscriptionRepository).delete(created.get().getId());
        verify(federatedMtlsWithdrawalDomainService).endHold(argThat(subscription -> created.get().getId().equals(subscription.getId())));
    }

    @Test
    public void shouldNotEndACnHoldWhenTheApprovalIsRefused() throws Exception {
        givenAnAutoValidatedPlanWhoseAcceptIsRefused(DefinitionVersion.FEDERATED, Subscription.Status.PENDING, Map.of());

        assertThatThrownBy(() ->
            subscriptionService.create(GraviteeContext.getExecutionContext(), new NewSubscriptionEntity(PLAN_ID, APPLICATION_ID))
        ).isInstanceOf(ValidationDomainException.class);

        verify(federatedMtlsWithdrawalDomainService, never()).endHold(any());
    }

    @Test
    public void shouldKeepAnAutoValidatedFederatedSubscriptionWhoseSubscribeWasSent() throws Exception {
        givenAnAutoValidatedPlanWhoseAcceptIsRefused(
            DefinitionVersion.FEDERATED,
            Subscription.Status.PENDING,
            Map.of(FederatedSubscriptionMetadata.SUBSCRIBE_COMMAND_SENT_AT, "1")
        );

        assertThatThrownBy(() ->
            subscriptionService.create(GraviteeContext.getExecutionContext(), new NewSubscriptionEntity(PLAN_ID, APPLICATION_ID))
        ).isInstanceOf(ValidationDomainException.class);

        verify(subscriptionRepository, never()).delete(any());
    }

    @Test
    public void shouldKeepAnAutoValidatedFederatedSubscriptionAcceptedMeanwhile() throws Exception {
        givenAnAutoValidatedPlanWhoseAcceptIsRefused(DefinitionVersion.FEDERATED, Subscription.Status.ACCEPTED, Map.of());

        assertThatThrownBy(() ->
            subscriptionService.create(GraviteeContext.getExecutionContext(), new NewSubscriptionEntity(PLAN_ID, APPLICATION_ID))
        ).isInstanceOf(ValidationDomainException.class);

        verify(subscriptionRepository, never()).delete(any());
    }

    @Test
    public void shouldKeepAnAutoValidatedSubscriptionWhoseAcceptFailsOnAPlanThatIsNotFederated() throws Exception {
        givenAnAutoValidatedPlanWhoseAcceptIsRefused(DefinitionVersion.V4, Subscription.Status.PENDING, Map.of());

        assertThatThrownBy(() ->
            subscriptionService.create(GraviteeContext.getExecutionContext(), new NewSubscriptionEntity(PLAN_ID, APPLICATION_ID))
        ).isInstanceOf(ValidationDomainException.class);

        verify(subscriptionRepository, never()).delete(any());
    }

    private AtomicReference<Subscription> givenAnAutoValidatedPlanWhoseAcceptIsRefused(
        DefinitionVersion definitionVersion,
        Subscription.Status storedStatus,
        Map<String, String> storedMetadata
    ) throws Exception {
        planEntityV4.setDefinitionVersion(definitionVersion);
        planEntityV4.setValidation(AUTO);
        when(planSearchService.findById(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(planEntityV4);
        when(applicationService.findById(GraviteeContext.getExecutionContext(), APPLICATION_ID)).thenReturn(application);
        var created = new AtomicReference<Subscription>();
        when(subscriptionRepository.create(any())).thenAnswer(invocation -> {
            Subscription subscription = invocation.getArgument(0);
            created.set(subscription);
            return subscription;
        });
        when(subscriptionRepository.findById(any())).thenAnswer(invocation -> {
            var stored = new Subscription(created.get());
            stored.setStatus(storedStatus);
            stored.setMetadata(storedMetadata);
            return Optional.of(stored);
        });
        when(acceptSubscriptionDomainService.autoAccept(any(), any(), any(), any(), any(), any())).thenThrow(
            new ValidationDomainException("Approving the federated mTLS subscription is refused")
        );
        SecurityContextHolder.setContext(generateSecurityContext());
        return created;
    }

    @Test
    public void shouldStoreTheCallerMetadataAsIsOnCreateOnAPlanThatIsNotFederated() throws Exception {
        planEntity.setSecurity(PlanSecurityType.MTLS);
        application.setSettings(ApplicationSettings.builder().tls(TlsSettings.builder().clientCertificate("certificate").build()).build());
        when(planSearchService.findById(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(planEntity);
        when(applicationService.findById(GraviteeContext.getExecutionContext(), APPLICATION_ID)).thenReturn(application);
        when(apiTemplateService.findByIdForTemplates(GraviteeContext.getExecutionContext(), API_ID)).thenReturn(apiModelEntity);
        when(subscriptionRepository.create(any())).thenAnswer(returnsFirstArg());
        SecurityContextHolder.setContext(generateSecurityContext());
        var newSubscription = new NewSubscriptionEntity(PLAN_ID, APPLICATION_ID);
        newSubscription.setMetadata(callerMetadataWithIdentityKeys());

        subscriptionService.create(GraviteeContext.getExecutionContext(), newSubscription);

        ArgumentCaptor<Subscription> created = ArgumentCaptor.forClass(Subscription.class);
        verify(subscriptionRepository).create(created.capture());
        assertThat(created.getValue().getMetadata()).isEqualTo(callerMetadataWithIdentityKeys());
    }

    @Test
    public void shouldKeepTheStoredIdentityKeysOnUpdateOnAFederatedPlan() throws Exception {
        givenASubscriptionOnAManualPlan(DefinitionVersion.FEDERATED, Subscription.Status.PENDING, storedMetadataWithIdentityKeys());
        when(subscriptionRepository.update(any())).thenAnswer(returnsFirstArg());
        UpdateSubscriptionEntity update = new UpdateSubscriptionEntity();
        update.setId(SUBSCRIPTION_ID);
        update.setMetadata(callerMetadataWithIdentityKeys());

        subscriptionService.update(GraviteeContext.getExecutionContext(), update);

        ArgumentCaptor<Subscription> updated = ArgumentCaptor.forClass(Subscription.class);
        verify(subscriptionRepository).update(updated.capture());
        assertThat(updated.getValue().getMetadata()).isEqualTo(
            Map.of("key", "value", "registrationId", "registration-1", "identityConfirmed", "true")
        );
    }

    @Test
    public void shouldLetTheCallerChangeTheIdentityKeysOnUpdateOnAPlanThatIsNotFederated() throws Exception {
        Subscription subscription = buildTestSubscription(ACCEPTED);
        subscription.setMetadata(storedMetadataWithIdentityKeys());
        when(subscriptionRepository.findById(SUBSCRIPTION_ID)).thenReturn(Optional.of(subscription));
        when(subscriptionRepository.update(any())).thenAnswer(returnsFirstArg());
        when(planSearchService.findById(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(planEntity);
        UpdateSubscriptionEntity update = new UpdateSubscriptionEntity();
        update.setId(SUBSCRIPTION_ID);
        update.setMetadata(callerMetadataWithIdentityKeys());

        subscriptionService.update(GraviteeContext.getExecutionContext(), update);

        ArgumentCaptor<Subscription> updated = ArgumentCaptor.forClass(Subscription.class);
        verify(subscriptionRepository).update(updated.capture());
        assertThat(updated.getValue().getMetadata()).isEqualTo(callerMetadataWithIdentityKeys());
    }

    @Test
    public void shouldKeepTheStoredIdentityKeysOnAConfigurationUpdateOnAFederatedPlan() throws TechnicalException {
        givenASubscriptionOnAManualPlan(DefinitionVersion.FEDERATED, Subscription.Status.PENDING, storedMetadataWithIdentityKeys());
        when(subscriptionRepository.update(any())).thenAnswer(returnsFirstArg());
        UpdateSubscriptionConfigurationEntity update = new UpdateSubscriptionConfigurationEntity();
        update.setSubscriptionId(SUBSCRIPTION_ID);
        update.setMetadata(callerMetadataWithIdentityKeys());
        update.setUpdateMetadata(true);

        subscriptionService.update(GraviteeContext.getExecutionContext(), update);

        ArgumentCaptor<Subscription> updated = ArgumentCaptor.forClass(Subscription.class);
        verify(subscriptionRepository).update(updated.capture());
        assertThat(updated.getValue().getMetadata()).isEqualTo(
            Map.of("key", "value", "registrationId", "registration-1", "identityConfirmed", "true")
        );
    }

    @Test
    public void shouldLetTheCallerChangeTheIdentityKeysOnAConfigurationUpdateOnAPlanThatIsNotFederated() throws TechnicalException {
        io.gravitee.rest.api.model.v4.plan.PlanEntity planV4 = new io.gravitee.rest.api.model.v4.plan.PlanEntity();
        planV4.setValidation(AUTO);
        planV4.setMode(PlanMode.PUSH);
        when(planSearchService.findById(eq(GraviteeContext.getExecutionContext()), eq(PLAN_ID))).thenReturn(planV4);
        Subscription subscription = new Subscription();
        subscription.setStatus(Subscription.Status.ACCEPTED);
        subscription.setPlan(PLAN_ID);
        subscription.setMetadata(storedMetadataWithIdentityKeys());
        when(subscriptionRepository.findById(SUBSCRIPTION_ID)).thenReturn(Optional.of(subscription));
        when(subscriptionRepository.update(any())).thenAnswer(returnsFirstArg());
        UpdateSubscriptionConfigurationEntity update = new UpdateSubscriptionConfigurationEntity();
        update.setSubscriptionId(SUBSCRIPTION_ID);
        update.setMetadata(callerMetadataWithIdentityKeys());
        update.setUpdateMetadata(true);
        SubscriptionConfigurationEntity configuration = new SubscriptionConfigurationEntity();
        configuration.setEntrypointId("entrypointId");
        configuration.setEntrypointConfiguration("{\"key\":\"value\"}");
        update.setConfiguration(configuration);

        subscriptionService.update(GraviteeContext.getExecutionContext(), update);

        ArgumentCaptor<Subscription> updated = ArgumentCaptor.forClass(Subscription.class);
        verify(subscriptionRepository).update(updated.capture());
        assertThat(updated.getValue().getMetadata()).isEqualTo(callerMetadataWithIdentityKeys());
    }

    private static Map<String, String> callerMetadataWithIdentityKeys() {
        return Map.of(
            "key",
            "value",
            "registrationId",
            "registration-2",
            "accessRequestId",
            "access-request-2",
            "identityConfirmed",
            "false"
        );
    }

    private static Map<String, String> storedMetadataWithIdentityKeys() {
        return Map.of("registrationId", "registration-1", "identityConfirmed", "true", "replaced", "by the caller");
    }

    @Test
    public void shouldUpdateSubscriptionConfigurationOnPlanWithAutomaticValidation() throws TechnicalException {
        io.gravitee.rest.api.model.v4.plan.PlanEntity planV4 = new io.gravitee.rest.api.model.v4.plan.PlanEntity();
        planV4.setValidation(AUTO);
        planV4.setMode(PlanMode.PUSH);
        when(planSearchService.findById(eq(GraviteeContext.getExecutionContext()), eq(PLAN_ID))).thenReturn(planV4);

        Subscription subscription = new Subscription();
        subscription.setId(SUBSCRIPTION_ID);
        subscription.setStatus(Subscription.Status.ACCEPTED);
        subscription.setPlan(PLAN_ID);
        when(subscriptionRepository.findById(SUBSCRIPTION_ID)).thenReturn(Optional.of(subscription));
        when(subscriptionRepository.update(any())).thenAnswer(returnsFirstArg());

        UpdateSubscriptionConfigurationEntity updateSubscriptionConfigurationEntity = new UpdateSubscriptionConfigurationEntity();
        updateSubscriptionConfigurationEntity.setSubscriptionId(SUBSCRIPTION_ID);
        updateSubscriptionConfigurationEntity.setMetadata(Map.of("key", "value"));
        updateSubscriptionConfigurationEntity.setUpdateMetadata(true);
        SubscriptionConfigurationEntity subscriptionConfiguration = new SubscriptionConfigurationEntity();
        subscriptionConfiguration.setEntrypointId("entrypointId");
        subscriptionConfiguration.setEntrypointConfiguration("{\"key\":\"value\"}");
        updateSubscriptionConfigurationEntity.setConfiguration(subscriptionConfiguration);

        subscriptionService.update(GraviteeContext.getExecutionContext(), updateSubscriptionConfigurationEntity);

        // verify subscription has been updated without any status change
        verify(subscriptionRepository).update(
            argThat(
                sub ->
                    sub.getStatus() == ACCEPTED &&
                    Map.of("key", "value").equals(sub.getMetadata()) &&
                    "{\"entrypointId\":\"entrypointId\",\"channel\":null,\"entrypointConfiguration\":{\"key\":\"value\"}}".equals(
                        sub.getConfiguration()
                    )
            )
        );
    }

    @Test
    public void shouldUpdateSubscriptionConfigurationOnPlanWithManualValidation() throws TechnicalException {
        io.gravitee.rest.api.model.v4.plan.PlanEntity planV4 = new io.gravitee.rest.api.model.v4.plan.PlanEntity();
        planV4.setValidation(MANUAL);
        planV4.setMode(PlanMode.PUSH);
        when(planSearchService.findById(eq(GraviteeContext.getExecutionContext()), eq(PLAN_ID))).thenReturn(planV4);

        Subscription subscription = new Subscription();
        subscription.setStatus(Subscription.Status.ACCEPTED);
        subscription.setPlan(PLAN_ID);
        when(subscriptionRepository.findById(SUBSCRIPTION_ID)).thenReturn(Optional.of(subscription));
        when(subscriptionRepository.update(any())).thenAnswer(returnsFirstArg());

        UpdateSubscriptionConfigurationEntity updateSubscriptionConfigurationEntity = new UpdateSubscriptionConfigurationEntity();
        updateSubscriptionConfigurationEntity.setSubscriptionId(SUBSCRIPTION_ID);
        updateSubscriptionConfigurationEntity.setMetadata(Map.of("key", "value"));
        updateSubscriptionConfigurationEntity.setUpdateMetadata(true);
        SubscriptionConfigurationEntity subscriptionConfiguration = new SubscriptionConfigurationEntity();
        subscriptionConfiguration.setEntrypointId("entrypointId");
        subscriptionConfiguration.setEntrypointConfiguration("{\"key\":\"value\"}");
        updateSubscriptionConfigurationEntity.setConfiguration(subscriptionConfiguration);

        subscriptionService.update(GraviteeContext.getExecutionContext(), updateSubscriptionConfigurationEntity);

        // verify subscription has been updated with pending status
        verify(subscriptionRepository).update(
            argThat(
                sub ->
                    sub.getStatus() == PENDING &&
                    Map.of("key", "value").equals(sub.getMetadata()) &&
                    "{\"entrypointId\":\"entrypointId\",\"channel\":null,\"entrypointConfiguration\":{\"key\":\"value\"}}".equals(
                        sub.getConfiguration()
                    )
            )
        );
    }

    @Test
    public void shouldPreserveExistingMetadataWhenUpdatingConfigurationWithoutMetadata() throws TechnicalException {
        io.gravitee.rest.api.model.v4.plan.PlanEntity planV4 = new io.gravitee.rest.api.model.v4.plan.PlanEntity();
        planV4.setValidation(AUTO);
        planV4.setMode(PlanMode.PUSH);
        when(planSearchService.findById(eq(GraviteeContext.getExecutionContext()), eq(PLAN_ID))).thenReturn(planV4);

        Subscription subscription = new Subscription();
        subscription.setId(SUBSCRIPTION_ID);
        subscription.setStatus(Subscription.Status.ACCEPTED);
        subscription.setPlan(PLAN_ID);
        subscription.setMetadata(Map.of("formField", "filledAtCreation"));
        when(subscriptionRepository.findById(SUBSCRIPTION_ID)).thenReturn(Optional.of(subscription));
        when(subscriptionRepository.update(any())).thenAnswer(returnsFirstArg());

        // Portal config-only edit (e.g. webhook callback URL change): portal sets updateMetadata=false.
        UpdateSubscriptionConfigurationEntity updateSubscriptionConfigurationEntity = new UpdateSubscriptionConfigurationEntity();
        updateSubscriptionConfigurationEntity.setSubscriptionId(SUBSCRIPTION_ID);
        updateSubscriptionConfigurationEntity.setUpdateMetadata(false);
        updateSubscriptionConfigurationEntity.setSubscriptionFormMetadataValidationRequired(true);
        SubscriptionConfigurationEntity subscriptionConfiguration = new SubscriptionConfigurationEntity();
        subscriptionConfiguration.setEntrypointId("entrypointId");
        subscriptionConfiguration.setEntrypointConfiguration("{\"key\":\"value\"}");
        updateSubscriptionConfigurationEntity.setConfiguration(subscriptionConfiguration);

        subscriptionService.update(GraviteeContext.getExecutionContext(), updateSubscriptionConfigurationEntity);

        // the metadata captured at creation is validated, not an empty submission
        verify(subscriptionValidationService, times(1)).validateAndSanitize(
            any(),
            argThat((UpdateSubscriptionConfigurationEntity entity) -> Map.of("formField", "filledAtCreation").equals(entity.getMetadata()))
        );
        // and preserved on the stored subscription rather than overwritten with null
        verify(subscriptionRepository).update(argThat(sub -> Map.of("formField", "filledAtCreation").equals(sub.getMetadata())));
    }

    @Test
    public void shouldUseProvidedMetadataOverExistingOnConfigurationUpdate() throws TechnicalException {
        io.gravitee.rest.api.model.v4.plan.PlanEntity planV4 = new io.gravitee.rest.api.model.v4.plan.PlanEntity();
        planV4.setValidation(AUTO);
        planV4.setMode(PlanMode.PUSH);
        when(planSearchService.findById(eq(GraviteeContext.getExecutionContext()), eq(PLAN_ID))).thenReturn(planV4);

        Subscription subscription = new Subscription();
        subscription.setId(SUBSCRIPTION_ID);
        subscription.setStatus(Subscription.Status.ACCEPTED);
        subscription.setPlan(PLAN_ID);
        subscription.setMetadata(Map.of("formField", "filledAtCreation"));
        when(subscriptionRepository.findById(SUBSCRIPTION_ID)).thenReturn(Optional.of(subscription));
        when(subscriptionRepository.update(any())).thenAnswer(returnsFirstArg());

        // The payload carries new metadata: it must take precedence over the value captured at creation.
        UpdateSubscriptionConfigurationEntity updateSubscriptionConfigurationEntity = new UpdateSubscriptionConfigurationEntity();
        updateSubscriptionConfigurationEntity.setSubscriptionId(SUBSCRIPTION_ID);
        updateSubscriptionConfigurationEntity.setSubscriptionFormMetadataValidationRequired(true);
        updateSubscriptionConfigurationEntity.setMetadata(Map.of("formField", "updatedByUser"));
        updateSubscriptionConfigurationEntity.setUpdateMetadata(true);
        SubscriptionConfigurationEntity subscriptionConfiguration = new SubscriptionConfigurationEntity();
        subscriptionConfiguration.setEntrypointId("entrypointId");
        subscriptionConfiguration.setEntrypointConfiguration("{\"key\":\"value\"}");
        updateSubscriptionConfigurationEntity.setConfiguration(subscriptionConfiguration);

        subscriptionService.update(GraviteeContext.getExecutionContext(), updateSubscriptionConfigurationEntity);

        verify(subscriptionRepository).update(argThat(sub -> Map.of("formField", "updatedByUser").equals(sub.getMetadata())));
    }

    @ParameterizedTest
    @EnumSource(value = Subscription.Status.class, names = { "ACCEPTED", "PAUSED" })
    public void should_not_reset_federated_status_on_configuration_update(Subscription.Status status) throws TechnicalException {
        givenASubscriptionOnAManualPlan(DefinitionVersion.FEDERATED, status, Map.of("airport", "KABQ"));
        when(subscriptionRepository.update(any())).thenAnswer(returnsFirstArg());

        UpdateSubscriptionConfigurationEntity updateSubscriptionConfigurationEntity = new UpdateSubscriptionConfigurationEntity();
        updateSubscriptionConfigurationEntity.setSubscriptionId(SUBSCRIPTION_ID);
        updateSubscriptionConfigurationEntity.setMetadata(Map.of("airport", "KABQ"));
        updateSubscriptionConfigurationEntity.setUpdateMetadata(true);

        subscriptionService.update(GraviteeContext.getExecutionContext(), updateSubscriptionConfigurationEntity);

        verify(subscriptionRepository).update(
            argThat(sub -> sub.getStatus() == status && Map.of("airport", "KABQ").equals(sub.getMetadata()))
        );
        verifyNoInteractions(acceptSubscriptionDomainService);
    }

    @Test
    public void should_reset_rejected_federated_subscription_to_pending_on_configuration_update() throws TechnicalException {
        givenASubscriptionOnAManualPlan(DefinitionVersion.FEDERATED, Subscription.Status.REJECTED, Map.of("airport", "KABQ"));
        when(subscriptionRepository.update(any())).thenAnswer(returnsFirstArg());

        UpdateSubscriptionConfigurationEntity updateSubscriptionConfigurationEntity = new UpdateSubscriptionConfigurationEntity();
        updateSubscriptionConfigurationEntity.setSubscriptionId(SUBSCRIPTION_ID);
        updateSubscriptionConfigurationEntity.setUpdateMetadata(false);

        subscriptionService.update(GraviteeContext.getExecutionContext(), updateSubscriptionConfigurationEntity);

        verify(subscriptionRepository).update(argThat(sub -> sub.getStatus() == PENDING));
    }

    @Test
    public void should_reset_federated_agent_subscription_to_pending_on_configuration_update() throws TechnicalException {
        givenASubscriptionOnAManualPlan(DefinitionVersion.FEDERATED_AGENT, Subscription.Status.ACCEPTED, Map.of("airport", "KABQ"));
        when(subscriptionRepository.update(any())).thenAnswer(returnsFirstArg());

        UpdateSubscriptionConfigurationEntity updateSubscriptionConfigurationEntity = new UpdateSubscriptionConfigurationEntity();
        updateSubscriptionConfigurationEntity.setSubscriptionId(SUBSCRIPTION_ID);
        updateSubscriptionConfigurationEntity.setUpdateMetadata(false);

        subscriptionService.update(GraviteeContext.getExecutionContext(), updateSubscriptionConfigurationEntity);

        verify(subscriptionRepository).update(argThat(sub -> sub.getStatus() == PENDING));
    }

    @ParameterizedTest
    @EnumSource(value = Subscription.Status.class, names = { "ACCEPTED", "PAUSED" })
    public void should_refuse_a_metadata_change_on_an_accepted_federated_subscription(Subscription.Status status)
        throws TechnicalException {
        givenASubscriptionOnAManualPlan(DefinitionVersion.FEDERATED, status, Map.of("airport", "KABQ", "planId", "provider-plan"));

        UpdateSubscriptionConfigurationEntity updateSubscriptionConfigurationEntity = new UpdateSubscriptionConfigurationEntity();
        updateSubscriptionConfigurationEntity.setSubscriptionId(SUBSCRIPTION_ID);
        updateSubscriptionConfigurationEntity.setMetadata(Map.of("airport", "KABQ", "planId", "another-plan"));
        updateSubscriptionConfigurationEntity.setUpdateMetadata(true);

        assertThatThrownBy(() ->
            subscriptionService.update(GraviteeContext.getExecutionContext(), updateSubscriptionConfigurationEntity)
        ).isInstanceOf(SubscriptionMetadataNotUpdatableException.class);
        verify(subscriptionRepository, never()).update(any());
    }

    @ParameterizedTest
    @EnumSource(value = Subscription.Status.class, names = { "PENDING", "REJECTED" })
    public void should_store_the_merged_metadata_when_a_pending_federated_subscription_is_updated(Subscription.Status status)
        throws TechnicalException {
        givenASubscriptionOnAManualPlan(DefinitionVersion.FEDERATED, status, Map.of("airport", "KABQ", "planId", "provider-plan"));
        when(subscriptionRepository.update(any())).thenAnswer(returnsFirstArg());
        when(
            subscriptionValidationService.mergeFederatedMetadata(
                any(),
                eq(Map.of("airport", "KSFO")),
                eq(Map.of("airport", "KABQ", "planId", "provider-plan"))
            )
        ).thenReturn(Map.of("airport", "KSFO", "planId", "provider-plan"));

        UpdateSubscriptionConfigurationEntity updateSubscriptionConfigurationEntity = new UpdateSubscriptionConfigurationEntity();
        updateSubscriptionConfigurationEntity.setSubscriptionId(SUBSCRIPTION_ID);
        updateSubscriptionConfigurationEntity.setMetadata(Map.of("airport", "KSFO"));
        updateSubscriptionConfigurationEntity.setUpdateMetadata(true);

        subscriptionService.update(GraviteeContext.getExecutionContext(), updateSubscriptionConfigurationEntity);

        verify(subscriptionRepository).update(
            argThat(sub -> sub.getStatus() == PENDING && Map.of("airport", "KSFO", "planId", "provider-plan").equals(sub.getMetadata()))
        );
    }

    static Stream<Arguments> pendingOrRejectedStatusesWithoutMetadata() {
        return Stream.of(Subscription.Status.PENDING, Subscription.Status.REJECTED).flatMap(status ->
            Stream.of(Arguments.of(status, null), Arguments.of(status, Map.of()))
        );
    }

    @ParameterizedTest
    @MethodSource("pendingOrRejectedStatusesWithoutMetadata")
    public void should_keep_the_metadata_of_a_pending_or_rejected_federated_subscription_updated_without_metadata(
        Subscription.Status status,
        Map<String, String> metadata
    ) throws TechnicalException {
        givenASubscriptionOnAManualPlan(DefinitionVersion.FEDERATED, status, Map.of("airport", "KABQ", "planId", "provider-plan"));
        when(subscriptionRepository.update(any())).thenAnswer(returnsFirstArg());

        UpdateSubscriptionConfigurationEntity updateSubscriptionConfigurationEntity = new UpdateSubscriptionConfigurationEntity();
        updateSubscriptionConfigurationEntity.setSubscriptionId(SUBSCRIPTION_ID);
        updateSubscriptionConfigurationEntity.setMetadata(metadata);
        updateSubscriptionConfigurationEntity.setUpdateMetadata(true);

        subscriptionService.update(GraviteeContext.getExecutionContext(), updateSubscriptionConfigurationEntity);

        verify(subscriptionRepository).update(
            argThat(sub -> sub.getStatus() == PENDING && Map.of("airport", "KABQ", "planId", "provider-plan").equals(sub.getMetadata()))
        );
    }

    @Test
    public void should_refuse_to_clear_the_metadata_of_a_federated_subscription() throws TechnicalException {
        givenASubscriptionOnAManualPlan(DefinitionVersion.FEDERATED, Subscription.Status.ACCEPTED, Map.of("planId", "provider-plan"));

        UpdateSubscriptionConfigurationEntity updateSubscriptionConfigurationEntity = new UpdateSubscriptionConfigurationEntity();
        updateSubscriptionConfigurationEntity.setSubscriptionId(SUBSCRIPTION_ID);
        updateSubscriptionConfigurationEntity.setUpdateMetadata(true);

        assertThatThrownBy(() ->
            subscriptionService.update(GraviteeContext.getExecutionContext(), updateSubscriptionConfigurationEntity)
        ).isInstanceOf(SubscriptionMetadataNotUpdatableException.class);
        verify(subscriptionRepository, never()).update(any());
    }

    @Test
    public void should_store_the_metadata_of_a_federated_subscription_as_is_when_its_configuration_is_updated() throws TechnicalException {
        givenASubscriptionOnAManualPlan(DefinitionVersion.FEDERATED, Subscription.Status.ACCEPTED, Map.of("airport", "KABQ"));
        when(subscriptionRepository.update(any())).thenAnswer(returnsFirstArg());
        doAnswer(invocation -> {
            invocation.<UpdateSubscriptionConfigurationEntity>getArgument(1).setMetadata(Map.of("airport", "sanitized"));
            return null;
        })
            .when(subscriptionValidationService)
            .validateAndSanitize(any(GenericPlanEntity.class), any(UpdateSubscriptionConfigurationEntity.class));

        UpdateSubscriptionConfigurationEntity updateSubscriptionConfigurationEntity = new UpdateSubscriptionConfigurationEntity();
        updateSubscriptionConfigurationEntity.setSubscriptionId(SUBSCRIPTION_ID);
        updateSubscriptionConfigurationEntity.setUpdateMetadata(false);

        subscriptionService.update(GraviteeContext.getExecutionContext(), updateSubscriptionConfigurationEntity);

        verify(subscriptionRepository).update(argThat(sub -> Map.of("airport", "KABQ").equals(sub.getMetadata())));
    }

    @Test
    public void should_accept_an_empty_metadata_on_a_federated_subscription_without_metadata() throws TechnicalException {
        givenASubscriptionOnAManualPlan(DefinitionVersion.FEDERATED, Subscription.Status.ACCEPTED, null);
        when(subscriptionRepository.update(any())).thenAnswer(returnsFirstArg());

        UpdateSubscriptionConfigurationEntity updateSubscriptionConfigurationEntity = new UpdateSubscriptionConfigurationEntity();
        updateSubscriptionConfigurationEntity.setSubscriptionId(SUBSCRIPTION_ID);
        updateSubscriptionConfigurationEntity.setMetadata(Map.of());
        updateSubscriptionConfigurationEntity.setUpdateMetadata(true);

        subscriptionService.update(GraviteeContext.getExecutionContext(), updateSubscriptionConfigurationEntity);

        verify(subscriptionRepository).update(any());
    }

    private void givenASubscriptionOnAManualPlan(
        DefinitionVersion definitionVersion,
        Subscription.Status status,
        Map<String, String> metadata
    ) throws TechnicalException {
        io.gravitee.rest.api.model.v4.plan.PlanEntity plan = new io.gravitee.rest.api.model.v4.plan.PlanEntity();
        plan.setDefinitionVersion(definitionVersion);
        plan.setValidation(MANUAL);
        when(planSearchService.findById(eq(GraviteeContext.getExecutionContext()), eq(PLAN_ID))).thenReturn(plan);

        Subscription subscription = new Subscription();
        subscription.setId(SUBSCRIPTION_ID);
        subscription.setStatus(status);
        subscription.setPlan(PLAN_ID);
        subscription.setMetadata(metadata);
        when(subscriptionRepository.findById(SUBSCRIPTION_ID)).thenReturn(Optional.of(subscription));
        lenient()
            .when(subscriptionValidationService.mergeFederatedMetadata(any(), any(), any()))
            .thenAnswer(invocation -> invocation.getArgument(1));
    }

    @ParameterizedTest
    @EnumSource(value = Subscription.Status.class, names = { "ACCEPTED", "PAUSED" })
    public void should_not_reset_federated_status_on_update(Subscription.Status status) throws TechnicalException {
        givenASubscriptionOnAManualPlan(DefinitionVersion.FEDERATED, status, Map.of("airport", "KABQ"));
        when(subscriptionRepository.update(any())).thenAnswer(returnsFirstArg());

        UpdateSubscriptionEntity updateSubscriptionEntity = new UpdateSubscriptionEntity();
        updateSubscriptionEntity.setId(SUBSCRIPTION_ID);
        updateSubscriptionEntity.setMetadata(Map.of("airport", "KABQ"));

        subscriptionService.update(GraviteeContext.getExecutionContext(), updateSubscriptionEntity);

        verify(subscriptionRepository).update(
            argThat(sub -> sub.getStatus() == status && Map.of("airport", "KABQ").equals(sub.getMetadata()))
        );
        verifyNoInteractions(acceptSubscriptionDomainService);
    }

    @ParameterizedTest
    @EnumSource(value = Subscription.Status.class, names = { "PENDING", "ACCEPTED", "PAUSED" })
    public void should_store_the_merged_metadata_when_the_api_publisher_changes_it(Subscription.Status status) throws TechnicalException {
        givenASubscriptionOnAManualPlan(DefinitionVersion.FEDERATED, status, Map.of("airport", "KABQ", "planId", "provider-plan"));
        when(subscriptionRepository.update(any())).thenAnswer(returnsFirstArg());
        when(
            subscriptionValidationService.mergeFederatedMetadata(
                any(),
                eq(Map.of("airport", "KSFO")),
                eq(Map.of("airport", "KABQ", "planId", "provider-plan"))
            )
        ).thenReturn(Map.of("airport", "KSFO", "planId", "provider-plan"));

        UpdateSubscriptionEntity updateSubscriptionEntity = new UpdateSubscriptionEntity();
        updateSubscriptionEntity.setId(SUBSCRIPTION_ID);
        updateSubscriptionEntity.setMetadata(Map.of("airport", "KSFO"));

        subscriptionService.update(GraviteeContext.getExecutionContext(), updateSubscriptionEntity);

        verify(subscriptionRepository).update(
            argThat(sub -> sub.getStatus() == status && Map.of("airport", "KSFO", "planId", "provider-plan").equals(sub.getMetadata()))
        );
        verify(subscriptionValidationService).validateAndSanitize(
            any(),
            argThat((UpdateSubscriptionEntity update) -> update.getMetadata() == null),
            any()
        );
    }

    @Test
    public void should_keep_the_metadata_of_a_federated_subscription_when_the_api_publisher_sends_an_empty_map() throws TechnicalException {
        givenASubscriptionOnAManualPlan(DefinitionVersion.FEDERATED, PENDING, Map.of("airport", "KABQ"));
        when(subscriptionRepository.update(any())).thenAnswer(returnsFirstArg());

        UpdateSubscriptionEntity updateSubscriptionEntity = new UpdateSubscriptionEntity();
        updateSubscriptionEntity.setId(SUBSCRIPTION_ID);
        updateSubscriptionEntity.setMetadata(Map.of());

        subscriptionService.update(GraviteeContext.getExecutionContext(), updateSubscriptionEntity);

        verify(subscriptionRepository).update(argThat(sub -> Map.of("airport", "KABQ").equals(sub.getMetadata())));
        verify(subscriptionValidationService, never()).mergeFederatedMetadata(any(), any(), any());
    }

    @Test
    public void should_keep_the_metadata_of_a_federated_subscription_when_the_api_publisher_sends_none() throws TechnicalException {
        givenASubscriptionOnAManualPlan(DefinitionVersion.FEDERATED, PENDING, Map.of("airport", "KABQ"));
        when(subscriptionRepository.update(any())).thenAnswer(returnsFirstArg());

        UpdateSubscriptionEntity updateSubscriptionEntity = new UpdateSubscriptionEntity();
        updateSubscriptionEntity.setId(SUBSCRIPTION_ID);

        subscriptionService.update(GraviteeContext.getExecutionContext(), updateSubscriptionEntity);

        verify(subscriptionRepository).update(argThat(sub -> Map.of("airport", "KABQ").equals(sub.getMetadata())));
        verify(subscriptionValidationService).validateAndSanitize(
            any(),
            argThat((UpdateSubscriptionEntity update) -> update.getMetadata() == null),
            any()
        );
    }

    @Test
    public void should_let_the_api_publisher_change_the_metadata_of_a_subscription_to_another_api_type() throws TechnicalException {
        givenASubscriptionOnAManualPlan(DefinitionVersion.V4, Subscription.Status.ACCEPTED, Map.of("airport", "KABQ"));
        when(subscriptionRepository.update(any())).thenAnswer(returnsFirstArg());

        UpdateSubscriptionEntity updateSubscriptionEntity = new UpdateSubscriptionEntity();
        updateSubscriptionEntity.setId(SUBSCRIPTION_ID);
        updateSubscriptionEntity.setMetadata(Map.of("airport", "KSFO"));

        subscriptionService.update(GraviteeContext.getExecutionContext(), updateSubscriptionEntity);

        verify(subscriptionRepository).update(argThat(sub -> Map.of("airport", "KSFO").equals(sub.getMetadata())));
    }

    @Test
    public void shouldNotPauseByConsumerBecauseDoesNoExist() throws Exception {
        assertThrows(SubscriptionNotFoundException.class, () -> {
            // Stub
            when(subscriptionRepository.findById(SUBSCRIPTION_ID)).thenReturn(Optional.empty());

            subscriptionService.pauseConsumer(GraviteeContext.getExecutionContext(), SUBSCRIPTION_ID);
        });
    }

    @Test
    public void shouldNotPauseByConsumerBecauseApiDefinitionNotV4() throws Exception {
        assertThrows(SubscriptionConsumerStatusNotUpdatableException.class, () -> {
            Subscription subscription = buildTestSubscription(ACCEPTED);

            when(subscriptionRepository.findById(SUBSCRIPTION_ID)).thenReturn(Optional.of(subscription));
            when(planSearchService.findById(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(planEntity);
            when(applicationService.findById(GraviteeContext.getExecutionContext(), APPLICATION_ID)).thenReturn(application);
            when(apiSearchService.findGenericById(GraviteeContext.getExecutionContext(), API_ID, false, false, false)).thenReturn(v2Api());

            subscriptionService.pauseConsumer(GraviteeContext.getExecutionContext(), SUBSCRIPTION_ID);
        });
    }

    @Test
    public void shouldNotPauseByConsumerBecauseNoSubscriptionListener() throws Exception {
        assertThrows(SubscriptionConsumerStatusNotUpdatableException.class, () -> {
            Subscription subscription = buildTestSubscription(ACCEPTED);

            when(subscriptionRepository.findById(SUBSCRIPTION_ID)).thenReturn(Optional.of(subscription));
            when(planSearchService.findById(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(planEntity);
            when(applicationService.findById(GraviteeContext.getExecutionContext(), APPLICATION_ID)).thenReturn(application);
            when(apiSearchService.findGenericById(GraviteeContext.getExecutionContext(), API_ID, false, false, false)).thenReturn(v4Api());

            subscriptionService.pauseConsumer(GraviteeContext.getExecutionContext(), SUBSCRIPTION_ID);
        });
    }

    @Test
    public void shouldNotPauseByConsumerBecauseAlreadyPaused() throws Exception {
        assertThrows(SubscriptionNotPausableException.class, () -> {
            Subscription subscription = buildTestSubscription(ACCEPTED);
            subscription.setConsumerStatus(Subscription.ConsumerStatus.STOPPED);

            when(subscriptionRepository.findById(SUBSCRIPTION_ID)).thenReturn(Optional.of(subscription));
            when(planSearchService.findById(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(planEntity);
            when(applicationService.findById(GraviteeContext.getExecutionContext(), APPLICATION_ID)).thenReturn(application);
            when(apiSearchService.findGenericById(GraviteeContext.getExecutionContext(), API_ID, false, false, false)).thenReturn(
                v4Api(new SubscriptionListener())
            );

            subscriptionService.pauseConsumer(GraviteeContext.getExecutionContext(), SUBSCRIPTION_ID);
        });
    }

    @Test
    public void shouldPauseByConsumer() throws Exception {
        Subscription subscription = buildTestSubscription(ACCEPTED);
        subscription.setConsumerStatus(Subscription.ConsumerStatus.STARTED);

        when(subscriptionRepository.findById(SUBSCRIPTION_ID)).thenReturn(Optional.of(subscription));
        when(planSearchService.findById(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(planEntity);
        when(applicationService.findById(GraviteeContext.getExecutionContext(), APPLICATION_ID)).thenReturn(application);
        when(apiSearchService.findGenericById(GraviteeContext.getExecutionContext(), API_ID, false, false, false)).thenReturn(
            v4Api(new SubscriptionListener())
        );
        when(subscriptionRepository.update(subscription)).thenReturn(subscription);
        final ApiKeyEntity apiKey = buildTestApiKey(subscription.getId(), false, false);
        when(apiKeyService.findBySubscription(any(), any())).thenReturn(List.of(apiKey));

        subscriptionService.pauseConsumer(GraviteeContext.getExecutionContext(), SUBSCRIPTION_ID);

        verify(apiTemplateService, never()).findByIdForTemplates(any(), anyString());
        assertThat(subscription.getConsumerPausedAt()).isNotNull();
        assertThat(subscription.getConsumerStatus()).isEqualTo(Subscription.ConsumerStatus.STOPPED);
        verify(apiKeyService).update(GraviteeContext.getExecutionContext(), apiKey);
        verify(auditService).createApiAuditLog(
            eq(GraviteeContext.getExecutionContext()),
            argThat(auditLogData -> auditLogData.getEvent().equals(SUBSCRIPTION_PAUSED_BY_CONSUMER)),
            eq(API_ID)
        );
        verify(auditService).createApplicationAuditLog(
            eq(GraviteeContext.getExecutionContext()),
            argThat(auditLogData -> auditLogData.getEvent().equals(SUBSCRIPTION_PAUSED_BY_CONSUMER)),
            eq(APPLICATION_ID)
        );
    }

    @Test
    public void shouldPauseApiProductSubscriptionByConsumer() throws Exception {
        String apiProductId = "api-product-id";
        Subscription subscription = buildTestSubscription(
            SUBSCRIPTION_ID,
            apiProductId,
            ACCEPTED,
            PLAN_ID,
            APPLICATION_ID,
            SUBSCRIBER_ID,
            SubscriptionReferenceType.API_PRODUCT
        );
        subscription.setConsumerStatus(Subscription.ConsumerStatus.STARTED);
        planEntityV4.setReferenceId(apiProductId);
        planEntityV4.setReferenceType(GenericPlanEntity.ReferenceType.API_PRODUCT);

        when(subscriptionRepository.findById(SUBSCRIPTION_ID)).thenReturn(Optional.of(subscription));
        when(subscriptionRepository.update(subscription)).thenReturn(subscription);
        when(planSearchService.findById(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(planEntityV4);
        when(applicationService.findById(GraviteeContext.getExecutionContext(), APPLICATION_ID)).thenReturn(application);
        final ApiKeyEntity apiKey = buildTestApiKey(subscription.getId(), false, false);
        when(apiKeyService.findBySubscription(any(), any())).thenReturn(List.of(apiKey));

        subscriptionService.pauseConsumer(GraviteeContext.getExecutionContext(), SUBSCRIPTION_ID);

        assertThat(subscription.getConsumerStatus()).isEqualTo(Subscription.ConsumerStatus.STOPPED);
        assertThat(subscription.getConsumerPausedAt()).isNotNull();
        verify(apiKeyService).update(GraviteeContext.getExecutionContext(), apiKey);
        verify(auditService).createApiProductAuditLog(
            eq(GraviteeContext.getExecutionContext()),
            argThat(auditLogData -> auditLogData.getEvent().equals(SUBSCRIPTION_PAUSED_BY_CONSUMER)),
            eq(apiProductId)
        );
        verify(auditService).createApplicationAuditLog(
            eq(GraviteeContext.getExecutionContext()),
            argThat(auditLogData -> auditLogData.getEvent().equals(SUBSCRIPTION_PAUSED_BY_CONSUMER)),
            eq(APPLICATION_ID)
        );
        verify(apiTemplateService, never()).findByIdForTemplates(any(), anyString());
    }

    @Test
    public void shouldNotResumeByConsumerBecauseDoesNoExist() throws Exception {
        assertThrows(SubscriptionNotFoundException.class, () -> {
            // Stub
            when(subscriptionRepository.findById(SUBSCRIPTION_ID)).thenReturn(Optional.empty());

            subscriptionService.resumeConsumer(GraviteeContext.getExecutionContext(), SUBSCRIPTION_ID);
        });
    }

    @Test
    public void shouldNotResumeByConsumerBecauseApiDefinitionNotV4() throws Exception {
        assertThrows(SubscriptionConsumerStatusNotUpdatableException.class, () -> {
            Subscription subscription = buildTestSubscription(ACCEPTED);

            when(subscriptionRepository.findById(SUBSCRIPTION_ID)).thenReturn(Optional.of(subscription));
            when(planSearchService.findById(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(planEntity);
            when(apiSearchService.findGenericById(GraviteeContext.getExecutionContext(), API_ID, false, false, false)).thenReturn(v2Api());

            subscriptionService.resumeConsumer(GraviteeContext.getExecutionContext(), SUBSCRIPTION_ID);
        });
    }

    @Test
    public void shouldNotResumeByConsumerBecauseNoSubscriptionListener() throws Exception {
        assertThrows(SubscriptionConsumerStatusNotUpdatableException.class, () -> {
            Subscription subscription = buildTestSubscription(ACCEPTED);

            when(subscriptionRepository.findById(SUBSCRIPTION_ID)).thenReturn(Optional.of(subscription));
            when(planSearchService.findById(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(planEntity);
            when(apiSearchService.findGenericById(GraviteeContext.getExecutionContext(), API_ID, false, false, false)).thenReturn(v4Api());

            subscriptionService.resumeConsumer(GraviteeContext.getExecutionContext(), SUBSCRIPTION_ID);
        });
    }

    @Test
    public void shouldNotResumeByConsumerBecauseAlreadyActive() throws Exception {
        assertThrows(SubscriptionNotPausedException.class, () -> {
            Subscription subscription = buildTestSubscription(ACCEPTED);
            subscription.setConsumerStatus(Subscription.ConsumerStatus.STARTED);

            when(subscriptionRepository.findById(SUBSCRIPTION_ID)).thenReturn(Optional.of(subscription));
            when(planSearchService.findById(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(planEntity);
            when(apiSearchService.findGenericById(GraviteeContext.getExecutionContext(), API_ID, false, false, false)).thenReturn(
                v4Api(new SubscriptionListener())
            );

            subscriptionService.resumeConsumer(GraviteeContext.getExecutionContext(), SUBSCRIPTION_ID);
        });
    }

    @Test
    public void shouldResumeByConsumer() throws Exception {
        Subscription subscription = buildTestSubscription(ACCEPTED);
        subscription.setConsumerStatus(Subscription.ConsumerStatus.STOPPED);

        when(subscriptionRepository.findById(SUBSCRIPTION_ID)).thenReturn(Optional.of(subscription));
        when(planSearchService.findById(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(planEntity);
        when(apiSearchService.findGenericById(GraviteeContext.getExecutionContext(), API_ID, false, false, false)).thenReturn(
            v4Api(new SubscriptionListener())
        );
        when(subscriptionRepository.update(subscription)).thenReturn(subscription);
        final ApiKeyEntity apiKey = buildTestApiKey(subscription.getId(), false, false);
        when(apiKeyService.findBySubscription(any(), any())).thenReturn(List.of(apiKey));

        subscriptionService.resumeConsumer(GraviteeContext.getExecutionContext(), SUBSCRIPTION_ID);

        verify(apiTemplateService, never()).findByIdForTemplates(any(), anyString());
        assertThat(subscription.getConsumerPausedAt()).isNull();
        assertThat(subscription.getConsumerStatus()).isEqualTo(Subscription.ConsumerStatus.STARTED);
        verify(apiKeyService).update(GraviteeContext.getExecutionContext(), apiKey);
        verify(auditService).createApiAuditLog(
            eq(GraviteeContext.getExecutionContext()),
            argThat(auditLogData -> auditLogData.getEvent().equals(SUBSCRIPTION_RESUMED_BY_CONSUMER)),
            eq(API_ID)
        );
        verify(auditService).createApplicationAuditLog(
            eq(GraviteeContext.getExecutionContext()),
            argThat(auditLogData -> auditLogData.getEvent().equals(SUBSCRIPTION_RESUMED_BY_CONSUMER)),
            eq(APPLICATION_ID)
        );
    }

    @Test
    public void shouldResumeApiProductSubscriptionByConsumer() throws Exception {
        String apiProductId = "api-product-id";
        Subscription subscription = buildTestSubscription(
            SUBSCRIPTION_ID,
            apiProductId,
            ACCEPTED,
            PLAN_ID,
            APPLICATION_ID,
            SUBSCRIBER_ID,
            SubscriptionReferenceType.API_PRODUCT
        );
        subscription.setConsumerStatus(Subscription.ConsumerStatus.STOPPED);
        subscription.setConsumerPausedAt(new Date());
        planEntityV4.setReferenceId(apiProductId);
        planEntityV4.setReferenceType(GenericPlanEntity.ReferenceType.API_PRODUCT);

        when(subscriptionRepository.findById(SUBSCRIPTION_ID)).thenReturn(Optional.of(subscription));
        when(subscriptionRepository.update(subscription)).thenReturn(subscription);
        when(planSearchService.findById(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(planEntityV4);
        final ApiKeyEntity apiKey = buildTestApiKey(subscription.getId(), false, false);
        when(apiKeyService.findBySubscription(any(), any())).thenReturn(List.of(apiKey));

        subscriptionService.resumeConsumer(GraviteeContext.getExecutionContext(), SUBSCRIPTION_ID);

        assertThat(subscription.getConsumerStatus()).isEqualTo(Subscription.ConsumerStatus.STARTED);
        assertThat(subscription.getConsumerPausedAt()).isNull();
        verify(apiKeyService).update(GraviteeContext.getExecutionContext(), apiKey);
        verify(auditService).createApiProductAuditLog(
            eq(GraviteeContext.getExecutionContext()),
            argThat(auditLogData -> auditLogData.getEvent().equals(SUBSCRIPTION_RESUMED_BY_CONSUMER)),
            eq(apiProductId)
        );
        verify(auditService).createApplicationAuditLog(
            eq(GraviteeContext.getExecutionContext()),
            argThat(auditLogData -> auditLogData.getEvent().equals(SUBSCRIPTION_RESUMED_BY_CONSUMER)),
            eq(APPLICATION_ID)
        );
        verify(apiTemplateService, never()).findByIdForTemplates(any(), anyString());
    }

    @Test
    public void shouldResumeFailureByConsumer() throws Exception {
        Subscription subscription = buildTestSubscription(SUBSCRIPTION_ID, API_ID, ACCEPTED, PLAN_ID, APPLICATION_ID, SUBSCRIBER_ID);
        subscription.setConsumerStatus(Subscription.ConsumerStatus.FAILURE);

        when(subscriptionRepository.findById(SUBSCRIPTION_ID)).thenReturn(Optional.of(subscription));
        when(apiSearchService.findGenericById(GraviteeContext.getExecutionContext(), API_ID, false, false, false)).thenReturn(
            v4Api(new SubscriptionListener())
        );
        when(subscriptionRepository.update(subscription)).thenReturn(subscription);
        final ApiKeyEntity apiKey = buildTestApiKey(subscription.getId(), false, false);
        when(apiKeyService.findBySubscription(any(), any())).thenReturn(List.of(apiKey));

        subscriptionService.resumeFailed(GraviteeContext.getExecutionContext(), SUBSCRIPTION_ID);

        verify(apiTemplateService, never()).findByIdForTemplates(any(), anyString());
        assertThat(subscription.getConsumerPausedAt()).isNull();
        assertThat(subscription.getConsumerStatus()).isEqualTo(Subscription.ConsumerStatus.STARTED);
        verify(apiKeyService).update(GraviteeContext.getExecutionContext(), apiKey);
        verify(auditService).createApiAuditLog(
            eq(GraviteeContext.getExecutionContext()),
            argThat(auditLogData -> auditLogData.getEvent().equals(SUBSCRIPTION_RESUMED_BY_CONSUMER)),
            eq(API_ID)
        );
        verify(auditService).createApplicationAuditLog(
            eq(GraviteeContext.getExecutionContext()),
            argThat(auditLogData -> auditLogData.getEvent().equals(SUBSCRIPTION_RESUMED_BY_CONSUMER)),
            eq(APPLICATION_ID)
        );
    }

    @Test
    public void shouldNotResumeFailureByConsumerBecauseApiDefinitionNotV4() throws Exception {
        assertThrows(SubscriptionFailureCustomerStatusRequiredException.class, () -> {
            Subscription subscription = buildTestSubscription(ACCEPTED);
            when(subscriptionRepository.findById(SUBSCRIPTION_ID)).thenReturn(Optional.of(subscription));

            subscriptionService.resumeFailed(GraviteeContext.getExecutionContext(), SUBSCRIPTION_ID);
        });
    }

    @Test
    public void shouldNotResumeFailureByConsumerBecauseDoesNoExist() throws Exception {
        assertThrows(SubscriptionNotFoundException.class, () -> {
            // Stub
            when(subscriptionRepository.findById(SUBSCRIPTION_ID)).thenReturn(Optional.empty());

            subscriptionService.resumeFailed(GraviteeContext.getExecutionContext(), SUBSCRIPTION_ID);
        });
    }

    @Test
    public void should_not_pause_subscription_of_another_environment() throws Exception {
        Subscription subscription = buildTestSubscription(SUBSCRIPTION_ID, API_ID, ACCEPTED, PLAN_ID, APPLICATION_ID, SUBSCRIBER_ID);
        subscription.setEnvironmentId("another-environment");
        when(subscriptionRepository.findById(SUBSCRIPTION_ID)).thenReturn(Optional.of(subscription));

        assertThatThrownBy(() -> subscriptionService.pause(GraviteeContext.getExecutionContext(), SUBSCRIPTION_ID)).isInstanceOf(
            SubscriptionNotFoundException.class
        );
        verify(subscriptionRepository, never()).update(any());
    }

    @Test
    public void should_not_resume_subscription_of_another_environment() throws Exception {
        Subscription subscription = buildTestSubscription(SUBSCRIPTION_ID, API_ID, PAUSED, PLAN_ID, APPLICATION_ID, SUBSCRIBER_ID);
        subscription.setEnvironmentId("another-environment");
        when(subscriptionRepository.findById(SUBSCRIPTION_ID)).thenReturn(Optional.of(subscription));

        assertThatThrownBy(() -> subscriptionService.resume(GraviteeContext.getExecutionContext(), SUBSCRIPTION_ID)).isInstanceOf(
            SubscriptionNotFoundException.class
        );
        verify(subscriptionRepository, never()).update(any());
    }

    @Test
    public void should_not_resume_failed_subscription_of_another_environment() throws Exception {
        Subscription subscription = buildTestSubscription(SUBSCRIPTION_ID, API_ID, ACCEPTED, PLAN_ID, APPLICATION_ID, SUBSCRIBER_ID);
        subscription.setConsumerStatus(Subscription.ConsumerStatus.FAILURE);
        subscription.setEnvironmentId("another-environment");
        when(subscriptionRepository.findById(SUBSCRIPTION_ID)).thenReturn(Optional.of(subscription));

        assertThatThrownBy(() -> subscriptionService.resumeFailed(GraviteeContext.getExecutionContext(), SUBSCRIPTION_ID)).isInstanceOf(
            SubscriptionNotFoundException.class
        );
        verify(subscriptionRepository, never()).update(any());
    }

    @Test
    public void should_not_resume_failed_api_product_subscription_of_another_environment() throws Exception {
        Subscription subscription = buildTestSubscription(
            SUBSCRIPTION_ID,
            "api-product-id",
            ACCEPTED,
            PLAN_ID,
            APPLICATION_ID,
            SUBSCRIBER_ID,
            SubscriptionReferenceType.API_PRODUCT
        );
        subscription.setConsumerStatus(Subscription.ConsumerStatus.FAILURE);
        subscription.setEnvironmentId("another-environment");
        when(subscriptionRepository.findById(SUBSCRIPTION_ID)).thenReturn(Optional.of(subscription));

        assertThatThrownBy(() -> subscriptionService.resumeFailed(GraviteeContext.getExecutionContext(), SUBSCRIPTION_ID)).isInstanceOf(
            SubscriptionNotFoundException.class
        );
        verify(subscriptionRepository, never()).update(any());
    }

    @Test
    public void update_should_not_override_clientId_if_not_present() throws Exception {
        testUpdateSubscriptionDependingOnClientIdSituation(null, "client-id", null);
    }

    @Test
    public void update_should_not_override_clientId_if_new_clientId_is_null() throws Exception {
        testUpdateSubscriptionDependingOnClientIdSituation("client-id", null, "client-id");
    }

    @Test
    public void update_should_override_clientId_if_present_and_new_clientId_is_not_null() throws Exception {
        testUpdateSubscriptionDependingOnClientIdSituation("client-id", "new-client-id", "new-client-id");
    }

    @Test
    public void should_search_and_exclude_apis() throws Exception {
        SubscriptionQuery query = new SubscriptionQuery();
        query.setExcludedApis(List.of(API_ID));

        Subscription subscription = buildTestSubscription(ACCEPTED);

        when(subscriptionRepository.search(any())).thenReturn(List.of(subscription));

        Collection<SubscriptionEntity> result = subscriptionService.search(GraviteeContext.getExecutionContext(), query);

        assertThat(result).hasSize(1);

        verify(subscriptionRepository).search(argThat(criteria -> criteria.getExcludedApis().contains(API_ID)));
    }

    @Test
    public void should_search_with_referenceId_and_referenceType_in_criteria() throws Exception {
        SubscriptionQuery query = new SubscriptionQuery();
        query.setReferenceId("c45b8e66-4d2a-47ad-9b8e-664d2a97ad88");
        query.setReferenceType(GenericPlanEntity.ReferenceType.API_PRODUCT);

        Subscription subscription = buildTestSubscription(
            SUBSCRIPTION_ID,
            "c45b8e66-4d2a-47ad-9b8e-664d2a97ad88",
            ACCEPTED,
            PLAN_ID,
            APPLICATION_ID,
            SUBSCRIBER_ID,
            SubscriptionReferenceType.API_PRODUCT
        );
        when(subscriptionRepository.search(any())).thenReturn(List.of(subscription));

        Collection<SubscriptionEntity> result = subscriptionService.search(GraviteeContext.getExecutionContext(), query);

        assertThat(result).hasSize(1);
        verify(subscriptionRepository).search(
            argThat(
                criteria ->
                    criteria.getReferenceIds() != null &&
                    criteria.getReferenceIds().contains("c45b8e66-4d2a-47ad-9b8e-664d2a97ad88") &&
                    criteria.getReferenceType() == SubscriptionReferenceType.API_PRODUCT
            )
        );
    }

    @Test
    public void should_search_with_multiple_reference_types_and_typed_reference_ids() throws Exception {
        SubscriptionQuery query = SubscriptionQuery.builder()
            .referenceTypes(Set.of(GenericPlanEntity.ReferenceType.API, GenericPlanEntity.ReferenceType.API_PRODUCT))
            .apis(Set.of(API_ID))
            .apiProducts(Set.of("api-product-id"))
            .sortable(new SortableImpl("id", true))
            .build();
        when(subscriptionRepository.search(any(SubscriptionCriteria.class), any(Sortable.class))).thenReturn(List.of());

        subscriptionService.search(GraviteeContext.getExecutionContext(), query);

        verify(subscriptionRepository).search(
            argThat(
                criteria ->
                    criteria.getReferenceTypes().equals(Set.of(SubscriptionReferenceType.API, SubscriptionReferenceType.API_PRODUCT)) &&
                    criteria.getApis().equals(Set.of(API_ID)) &&
                    criteria.getApiProducts().equals(Set.of("api-product-id"))
            ),
            argThat(sortable -> sortable.field().equals("id") && sortable.order() == Order.ASC)
        );
    }

    @Test
    public void should_search_setApi_sets_referenceId_and_referenceType() throws Exception {
        SubscriptionQuery query = new SubscriptionQuery();
        query.setApi(API_ID);

        Subscription subscription = buildTestSubscription(ACCEPTED);
        when(subscriptionRepository.search(any())).thenReturn(List.of(subscription));

        subscriptionService.search(GraviteeContext.getExecutionContext(), query);

        assertThat(query.getReferenceId()).isEqualTo(API_ID);
        assertThat(query.getReferenceType()).isEqualTo(GenericPlanEntity.ReferenceType.API);
        verify(subscriptionRepository).search(
            argThat(
                criteria ->
                    criteria.getReferenceIds() != null &&
                    criteria.getReferenceIds().contains(API_ID) &&
                    criteria.getReferenceType() == SubscriptionReferenceType.API
            )
        );
    }

    @Test
    public void shouldBuildCorrectStringForCsvExport() {
        Date date = new Date();
        String formattedDate = dateFormatter.format(date);
        List<SubscriptionEntity> subscriptions = List.of(
            SubscriptionEntity.builder()
                .plan("plan")
                .application("application")
                .createdAt(date)
                .processedAt(date)
                .startingAt(date)
                .endingAt(date)
                .status(SubscriptionStatus.ACCEPTED)
                .build()
        );
        String expectedResult = String.format(
            """
            Plan;Application;Creation date;Process date;Start date;End date date;Status
            Example plan;Example application;%1$s;%1$s;%1$s;%1$s;ACCEPTED
            """,
            formattedDate
        );
        Map<String, Map<String, Object>> metadata = prepareMetadata();

        String result = subscriptionService.exportAsCsv(subscriptions, metadata);

        assertEquals(expectedResult, result);
    }

    @Test
    public void shouldBuildCorrectStringForCsvExportWhenEndingDateIsNull() {
        Date date = new Date();
        String formattedDate = dateFormatter.format(date);
        List<SubscriptionEntity> subscriptions = List.of(
            SubscriptionEntity.builder()
                .plan("plan")
                .application("application")
                .createdAt(date)
                .processedAt(date)
                .startingAt(date)
                .endingAt(null)
                .status(SubscriptionStatus.ACCEPTED)
                .build()
        );

        String expectedResult = String.format(
            """
            Plan;Application;Creation date;Process date;Start date;End date date;Status
            Example plan;Example application;%1$s;%1$s;%1$s;;ACCEPTED
            """,
            formattedDate
        );
        Map<String, Map<String, Object>> metadata = prepareMetadata();

        String result = subscriptionService.exportAsCsv(subscriptions, metadata);

        assertEquals(expectedResult, result);
    }

    @Test
    public void shouldNotifyError() throws TechnicalException {
        Subscription subscription = buildTestSubscription(ACCEPTED);
        subscription.setId(SUBSCRIPTION_ID);
        final long yesterday = Instant.now().minus(1, ChronoUnit.DAYS).toEpochMilli();
        final Date initialUpdateDate = new Date(yesterday);
        subscription.setUpdatedAt(initialUpdateDate);

        EnvironmentEntity environmentEntity = new EnvironmentEntity();
        environmentEntity.setId("DEFAULT");
        environmentEntity.setOrganizationId("DEFAULT");

        PlanEntity planEntity = new PlanEntity();
        planEntity.setId("A");
        planEntity.setStatus(PlanStatus.PUBLISHED);
        planEntity.setReferenceId(API_ID);
        planEntity.setReferenceType(GenericPlanEntity.ReferenceType.API);

        ApplicationEntity applicationEntity = mock(ApplicationEntity.class);

        PrimaryOwnerEntity primaryOwnerEntity = mock(PrimaryOwnerEntity.class);

        when(subscriptionRepository.findById(SUBSCRIPTION_ID)).thenReturn(Optional.of(subscription));
        when(subscriptionRepository.update(subscription)).thenReturn(subscription);
        when(environmentService.findById(any())).thenReturn(environmentEntity);
        when(planSearchService.findById(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(planEntity);
        when(applicationService.findById(any(), any())).thenReturn(applicationEntity);
        when(applicationEntity.getPrimaryOwner()).thenReturn(primaryOwnerEntity);

        final String failureCause = "💥 Endpoint not available";
        subscriptionService.notifyError(SUBSCRIPTION_ID, failureCause);

        verify(subscriptionRepository).findById(SUBSCRIPTION_ID);
        ArgumentCaptor<Subscription> subscriptionCaptor = ArgumentCaptor.forClass(Subscription.class);
        verify(subscriptionRepository).update(subscriptionCaptor.capture());

        final Subscription subscriptionCaptured = subscriptionCaptor.getValue();
        assertThat(subscriptionCaptured.getConsumerPausedAt()).isNull();
        assertThat(subscriptionCaptured.getFailureCause()).isEqualTo(failureCause);
        assertThat(subscriptionCaptured.getUpdatedAt()).isAfter(initialUpdateDate);
        verify(notifierService).trigger(
            eq(GraviteeContext.getExecutionContext()),
            eq(ApiHook.SUBSCRIPTION_FAILED),
            eq(NotificationReferenceType.API),
            eq(API_ID),
            anyMap()
        );
        verify(notifierService).trigger(
            eq(GraviteeContext.getExecutionContext()),
            eq(ApplicationHook.SUBSCRIPTION_FAILED),
            nullable(String.class),
            anyMap()
        );
    }

    @Test
    public void shouldNotNotifyErrorBecauseSubscriptionDoesNotExist() throws TechnicalException {
        Subscription subscription = buildTestSubscription(ACCEPTED);
        subscription.setId(SUBSCRIPTION_ID);
        final Date initialUpdateDate = new Date();
        subscription.setUpdatedAt(initialUpdateDate);

        when(subscriptionRepository.findById(SUBSCRIPTION_ID)).thenReturn(Optional.empty());

        Assertions.assertThatThrownBy(() -> subscriptionService.notifyError(SUBSCRIPTION_ID, "💥 Endpoint not available")).isInstanceOf(
            SubscriptionNotFoundException.class
        );

        verify(subscriptionRepository, never()).update(any());
    }

    @Test
    public void shouldNotNotifyErrorBecauseTechnicalException() throws TechnicalException {
        Subscription subscription = buildTestSubscription(ACCEPTED);
        subscription.setId(SUBSCRIPTION_ID);
        final Date initialUpdateDate = new Date();
        subscription.setUpdatedAt(initialUpdateDate);

        when(subscriptionRepository.findById(SUBSCRIPTION_ID)).thenReturn(Optional.of(subscription));
        final TechnicalException exceptionThrown = new TechnicalException("🛠 Technical exception");
        when(subscriptionRepository.update(subscription)).thenThrow(exceptionThrown);

        assertThatThrownBy(() -> subscriptionService.notifyError(SUBSCRIPTION_ID, "💥 Endpoint not available"))
            .isInstanceOf(TechnicalManagementException.class)
            .hasMessageStartingWith("An error occurs while trying to fail subscription ")
            .hasMessageEndingWith(SUBSCRIPTION_ID)
            .hasCause(exceptionThrown);
    }

    @Test
    public void should_clean_subscription_request_on_notifier_trigger() throws TechnicalException {
        when(planSearchService.findById(any(), any())).thenReturn(
            BasePlanEntity.builder()
                .status(io.gravitee.definition.model.v4.plan.PlanStatus.PUBLISHED)
                .referenceId(API_ID)
                .referenceType(GenericPlanEntity.ReferenceType.API)
                .environmentId(GraviteeContext.getExecutionContext().getEnvironmentId())
                .build()
        );
        when(applicationService.findById(any(), any())).thenReturn(
            ApplicationEntity.builder().environmentId(GraviteeContext.getExecutionContext().getEnvironmentId()).build()
        );
        // We return the same object passed to the method
        when(subscriptionRepository.create(any())).thenAnswer(i -> i.getArguments()[0]);
        when(apiTemplateService.findByIdForTemplates(any(), any())).thenReturn(apiModelEntity);
        when(apiModelEntity.getPrimaryOwner()).thenReturn(primaryOwnerEntity);
        SecurityContextHolder.setContext(generateSecurityContext());

        NewSubscriptionEntity newSubscriptionEntity = new NewSubscriptionEntity();
        newSubscriptionEntity.setPlan(PLAN_ID);
        newSubscriptionEntity.setRequest(
            """
            <p>Hello</p>

            <a href="dangerous-link.com">click me</a>
            """
        );
        SubscriptionEntity subscriptionEntity = subscriptionService.create(
            GraviteeContext.getExecutionContext(),
            newSubscriptionEntity,
            "customApiKey",
            "customId"
        );

        verify(notifierService, times(1)).trigger(
            any(),
            eq(ApiHook.SUBSCRIPTION_NEW),
            eq(NotificationReferenceType.API),
            anyString(),
            argThat(params -> ((SubscriptionEntity) params.get("subscription")).getRequest().equals("Hello click me"))
        );
        verify(notifierService, times(1)).trigger(
            any(),
            eq(ApplicationHook.SUBSCRIPTION_NEW),
            nullable(String.class),
            argThat(params -> ((SubscriptionEntity) params.get("subscription")).getRequest().equals("Hello click me"))
        );

        // The original request should not be changed
        assertThat(subscriptionEntity.getRequest()).isEqualTo(newSubscriptionEntity.getRequest());
    }

    @Test
    public void getReferenceDisplayInfo_returns_empty_when_referenceType_null() {
        assertThat(subscriptionService.getReferenceDisplayInfo(GraviteeContext.getExecutionContext(), null, "api-1")).isEmpty();
        verifyNoInteractions(apiSearchService, apiProductsRepository);
    }

    @Test
    public void getReferenceDisplayInfo_returns_empty_when_referenceId_null() {
        assertThat(subscriptionService.getReferenceDisplayInfo(GraviteeContext.getExecutionContext(), "API", null)).isEmpty();
        verifyNoInteractions(apiSearchService, apiProductsRepository);
    }

    @Test
    public void getReferenceDisplayInfo_returns_empty_for_unknown_reference_type() {
        assertThat(subscriptionService.getReferenceDisplayInfo(GraviteeContext.getExecutionContext(), "UNKNOWN", "id")).isEmpty();
        verifyNoInteractions(apiSearchService, apiProductsRepository);
    }

    @Test
    public void getReferenceDisplayInfo_returns_api_display_info_for_API_type() throws Exception {
        GenericApiEntity api = mock(GenericApiEntity.class);
        when(api.getId()).thenReturn(API_ID);
        when(api.getName()).thenReturn("My API");
        when(api.getApiVersion()).thenReturn("1.0");
        when(api.getDefinitionVersion()).thenReturn(DefinitionVersion.V4);
        when(api.getPrimaryOwner()).thenReturn(primaryOwnerEntity);
        when(primaryOwnerEntity.getId()).thenReturn(USER_ID);
        when(primaryOwnerEntity.getDisplayName()).thenReturn("Owner");
        when(
            apiSearchService.findGenericById(eq(GraviteeContext.getExecutionContext()), eq(API_ID), eq(false), eq(false), eq(false))
        ).thenReturn(api);

        Optional<ReferenceDisplayInfo> result = subscriptionService.getReferenceDisplayInfo(
            GraviteeContext.getExecutionContext(),
            "API",
            API_ID
        );

        assertThat(result).isPresent();
        assertThat(result.get().getId()).isEqualTo(API_ID);
        assertThat(result.get().getName()).isEqualTo("My API");
        assertThat(result.get().getVersion()).isEqualTo("1.0");
        assertThat(result.get().getOwnerId()).isEqualTo(USER_ID);
        assertThat(result.get().getOwnerDisplayName()).isEqualTo("Owner");
        verify(apiSearchService).findGenericById(GraviteeContext.getExecutionContext(), API_ID, false, false, false);
    }

    @Test
    public void getReferenceDisplayInfo_returns_api_product_display_info_for_API_PRODUCT_type() throws Exception {
        String productId = "product-1";
        ApiProduct apiProduct = new ApiProduct();
        apiProduct.setId(productId);
        apiProduct.setName("My Product");
        apiProduct.setVersion("2.0");
        when(apiProductsRepository.findById(productId)).thenReturn(Optional.of(apiProduct));
        when(
            membershipService.getPrimaryOwnerUserId(
                eq(GraviteeContext.getExecutionContext().getOrganizationId()),
                eq(io.gravitee.rest.api.model.MembershipReferenceType.API_PRODUCT),
                eq(productId)
            )
        ).thenReturn(USER_ID);
        when(userService.findById(eq(GraviteeContext.getExecutionContext()), eq(USER_ID))).thenReturn(
            io.gravitee.rest.api.model.UserEntity.builder().firstname("Product").lastname("Owner").build()
        );

        Optional<ReferenceDisplayInfo> result = subscriptionService.getReferenceDisplayInfo(
            GraviteeContext.getExecutionContext(),
            "API_PRODUCT",
            productId
        );

        assertThat(result).isPresent();
        assertThat(result.get().getId()).isEqualTo(productId);
        assertThat(result.get().getName()).isEqualTo("My Product");
        assertThat(result.get().getVersion()).isEqualTo("2.0");
        assertThat(result.get().getOwnerDisplayName()).isEqualTo("Product Owner");
        verify(apiProductsRepository).findById(productId);
    }

    @Test
    public void getReferenceDisplayInfo_returns_empty_when_API_lookup_throws() {
        when(
            apiSearchService.findGenericById(eq(GraviteeContext.getExecutionContext()), eq(API_ID), eq(false), eq(false), eq(false))
        ).thenThrow(new RuntimeException("API not found"));

        Optional<ReferenceDisplayInfo> result = subscriptionService.getReferenceDisplayInfo(
            GraviteeContext.getExecutionContext(),
            "API",
            API_ID
        );

        assertThat(result).isEmpty();
    }

    @Test
    public void getReferenceDisplayInfo_returns_empty_when_API_PRODUCT_not_found() throws Exception {
        when(apiProductsRepository.findById("missing")).thenReturn(Optional.empty());

        Optional<ReferenceDisplayInfo> result = subscriptionService.getReferenceDisplayInfo(
            GraviteeContext.getExecutionContext(),
            "API_PRODUCT",
            "missing"
        );

        assertThat(result).isEmpty();
    }

    @Test
    public void getReferenceDisplayInfo_returns_api_product_with_empty_display_name_when_user_lookup_fails() throws Exception {
        String productId = "product-1";
        ApiProduct apiProduct = new ApiProduct();
        apiProduct.setId(productId);
        apiProduct.setName("My Product");
        when(apiProductsRepository.findById(productId)).thenReturn(Optional.of(apiProduct));
        when(
            membershipService.getPrimaryOwnerUserId(
                eq(GraviteeContext.getExecutionContext().getOrganizationId()),
                eq(io.gravitee.rest.api.model.MembershipReferenceType.API_PRODUCT),
                eq(productId)
            )
        ).thenReturn(USER_ID);
        when(userService.findById(eq(GraviteeContext.getExecutionContext()), eq(USER_ID))).thenThrow(
            new RuntimeException("User not found")
        );

        Optional<ReferenceDisplayInfo> result = subscriptionService.getReferenceDisplayInfo(
            GraviteeContext.getExecutionContext(),
            "API_PRODUCT",
            productId
        );

        assertThat(result).isPresent();
        assertThat(result.get().getId()).isEqualTo(productId);
        assertThat(result.get().getName()).isEqualTo("My Product");
        assertThat(result.get().getOwnerId()).isEqualTo(USER_ID);
        assertThat(result.get().getOwnerDisplayName()).isEmpty();
    }

    @Test
    public void should_reject_with_plan_already_subscribed_a_subscription_the_repository_refuses_as_a_duplicate() throws Exception {
        // The check of the existing subscriptions finds none for both calls, as for two requests that read them before
        // either is stored: only the repository refuses the second one. Sequential calls on a mocked repository, they
        // reproduce what each request sees, not the race itself.
        planEntity.setValidation(PlanValidationType.MANUAL);
        when(planSearchService.findById(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(planEntity);
        when(applicationService.findById(GraviteeContext.getExecutionContext(), APPLICATION_ID)).thenReturn(application);
        when(apiTemplateService.findByIdForTemplates(GraviteeContext.getExecutionContext(), API_ID)).thenReturn(apiModelEntity);
        when(subscriptionRepository.search(any(SubscriptionCriteria.class))).thenReturn(List.of());
        when(subscriptionRepository.create(any()))
            .thenAnswer(returnsFirstArg())
            .thenThrow(new DuplicateKeyException("unique active subscription"));
        SecurityContextHolder.setContext(generateSecurityContext());

        var winner = subscriptionService.create(GraviteeContext.getExecutionContext(), new NewSubscriptionEntity(PLAN_ID, APPLICATION_ID));
        var loser = Assertions.catchThrowable(() ->
            subscriptionService.create(GraviteeContext.getExecutionContext(), new NewSubscriptionEntity(PLAN_ID, APPLICATION_ID))
        );

        assertThat(winner.getPlan()).isEqualTo(PLAN_ID);
        assertThat(loser).isInstanceOf(PlanAlreadySubscribedException.class);
        assertThat(((PlanAlreadySubscribedException) loser).getHttpStatusCode()).isEqualTo(400);
        assertThat(((PlanAlreadySubscribedException) loser).getTechnicalCode()).isEqualTo("plan.subscribed");
    }

    @Test
    public void should_reject_with_plan_already_subscribed_a_transfer_onto_a_plan_the_application_subscribed() throws Exception {
        final String targetPlan = "target-plan";
        final TransferSubscriptionEntity transferSubscription = new TransferSubscriptionEntity();
        transferSubscription.setId(SUBSCRIPTION_ID);
        transferSubscription.setPlan(targetPlan);
        Subscription toTransfer = buildTestSubscription(SUBSCRIPTION_ID, API_ID, ACCEPTED, PLAN_ID, APPLICATION_ID, SUBSCRIBER_ID);
        when(subscriptionRepository.findById(SUBSCRIPTION_ID)).thenReturn(Optional.of(toTransfer));
        when(subscriptionRepository.update(any())).thenThrow(new DuplicateKeyException("unique active subscription"));
        planEntity.setStatus(PlanStatus.PUBLISHED);
        planEntity.setSecurity(PlanSecurityType.API_KEY);
        when(planSearchService.findById(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(planEntity);
        PlanEntity target = new PlanEntity();
        target.setId(targetPlan);
        target.setApi(API_ID);
        target.setReferenceId(API_ID);
        target.setReferenceType(GenericPlanEntity.ReferenceType.API);
        target.setStatus(PlanStatus.PUBLISHED);
        target.setSecurity(PlanSecurityType.API_KEY);
        when(planSearchService.findById(GraviteeContext.getExecutionContext(), targetPlan)).thenReturn(target);

        assertThatThrownBy(() ->
            subscriptionService.transfer(GraviteeContext.getExecutionContext(), transferSubscription, USER_ID)
        ).isInstanceOfSatisfying(PlanAlreadySubscribedException.class, e ->
            assertThat(e.getParameters()).isEqualTo(Map.of("plan", targetPlan))
        );
        verify(apiKeyRepository, never()).update(any());
    }

    @Test
    public void should_reject_with_plan_already_subscribed_a_configuration_update_onto_a_channel_already_subscribed() throws Exception {
        io.gravitee.rest.api.model.v4.plan.PlanEntity pushPlan = new io.gravitee.rest.api.model.v4.plan.PlanEntity();
        pushPlan.setId(PLAN_ID);
        pushPlan.setValidation(AUTO);
        pushPlan.setMode(PlanMode.PUSH);
        when(planSearchService.findById(eq(GraviteeContext.getExecutionContext()), eq(PLAN_ID))).thenReturn(pushPlan);
        Subscription pushSubscription = buildTestSubscription(SUBSCRIPTION_ID, API_ID, ACCEPTED, PLAN_ID, APPLICATION_ID, SUBSCRIBER_ID);
        pushSubscription.setType(Subscription.Type.PUSH);
        when(subscriptionRepository.findById(SUBSCRIPTION_ID)).thenReturn(Optional.of(pushSubscription));
        when(subscriptionRepository.update(any())).thenThrow(new DuplicateKeyException("unique active subscription"));
        UpdateSubscriptionConfigurationEntity update = new UpdateSubscriptionConfigurationEntity();
        update.setSubscriptionId(SUBSCRIPTION_ID);
        SubscriptionConfigurationEntity configuration = new SubscriptionConfigurationEntity();
        configuration.setEntrypointId("webhook");
        configuration.setChannel("already-subscribed-channel");
        update.setConfiguration(configuration);

        assertThatThrownBy(() -> subscriptionService.update(GraviteeContext.getExecutionContext(), update)).isInstanceOf(
            PlanAlreadySubscribedException.class
        );
    }

    @Test
    public void should_reject_with_plan_already_subscribed_a_subscription_update_onto_a_channel_already_subscribed() throws Exception {
        Subscription pushSubscription = buildTestSubscription(SUBSCRIPTION_ID, API_ID, ACCEPTED, PLAN_ID, APPLICATION_ID, SUBSCRIBER_ID);
        pushSubscription.setType(Subscription.Type.PUSH);
        when(subscriptionRepository.findById(SUBSCRIPTION_ID)).thenReturn(Optional.of(pushSubscription));
        when(subscriptionRepository.update(any())).thenThrow(new DuplicateKeyException("unique active subscription"));
        when(planSearchService.findById(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(planEntity);
        UpdateSubscriptionEntity update = new UpdateSubscriptionEntity();
        update.setId(SUBSCRIPTION_ID);
        SubscriptionConfigurationEntity configuration = new SubscriptionConfigurationEntity();
        configuration.setEntrypointId("webhook");
        configuration.setChannel("already-subscribed-channel");
        update.setConfiguration(configuration);

        assertThatThrownBy(() -> subscriptionService.update(GraviteeContext.getExecutionContext(), update)).isInstanceOf(
            PlanAlreadySubscribedException.class
        );
    }

    @Test
    public void should_reject_with_plan_already_subscribed_the_restore_of_a_subscription_to_a_plan_subscribed_again() throws Exception {
        Subscription closed = buildTestSubscription(
            SUBSCRIPTION_ID,
            API_ID,
            Subscription.Status.CLOSED,
            PLAN_ID,
            APPLICATION_ID,
            SUBSCRIBER_ID
        );
        when(subscriptionRepository.findById(SUBSCRIPTION_ID)).thenReturn(Optional.of(closed));
        when(subscriptionRepository.update(any())).thenThrow(new DuplicateKeyException("unique active subscription"));

        assertThatThrownBy(() -> subscriptionService.restore(GraviteeContext.getExecutionContext(), SUBSCRIPTION_ID)).isInstanceOf(
            PlanAlreadySubscribedException.class
        );
    }

    @Test
    public void should_refuse_to_restore_a_closed_or_rejected_federated_mtls_subscription() throws Exception {
        for (var status : List.of(Subscription.Status.CLOSED, Subscription.Status.REJECTED)) {
            Subscription federatedMtls = buildTestSubscription(SUBSCRIPTION_ID, API_ID, status, PLAN_ID, APPLICATION_ID, SUBSCRIBER_ID);
            federatedMtls.setFederatedMtlsCommonName("consumer-alpha");
            when(subscriptionRepository.findById(SUBSCRIPTION_ID)).thenReturn(Optional.of(federatedMtls));

            assertThatThrownBy(() -> subscriptionService.restore(GraviteeContext.getExecutionContext(), SUBSCRIPTION_ID)).isInstanceOf(
                SubscriptionNotRestorableException.class
            );
        }
        verify(subscriptionRepository, never()).update(any());
        verifyNoInteractions(auditService);
    }

    @Test
    public void should_refuse_to_restore_a_federated_mtls_subscription_that_is_not_closed() throws Exception {
        Subscription federatedMtls = buildTestSubscription(
            SUBSCRIPTION_ID,
            API_ID,
            Subscription.Status.ACCEPTED,
            PLAN_ID,
            APPLICATION_ID,
            SUBSCRIBER_ID
        );
        federatedMtls.setFederatedMtlsCommonName("consumer-alpha");
        when(subscriptionRepository.findById(SUBSCRIPTION_ID)).thenReturn(Optional.of(federatedMtls));

        assertThatThrownBy(() -> subscriptionService.restore(GraviteeContext.getExecutionContext(), SUBSCRIPTION_ID)).isInstanceOf(
            SubscriptionNotClosedException.class
        );
    }

    @Test
    public void should_forget_the_provider_access_status_of_a_restored_subscription() throws Exception {
        givenAClosedSubscription();
        when(subscriptionRepository.update(any())).thenAnswer(invocation -> invocation.getArgument(0));

        subscriptionService.restore(GraviteeContext.getExecutionContext(), SUBSCRIPTION_ID);

        InOrder inOrder = inOrder(subscriptionRepository, federatedSubscriptionStatusCrudService);
        inOrder.verify(subscriptionRepository).update(any());
        inOrder.verify(federatedSubscriptionStatusCrudService).delete(SUBSCRIPTION_ID);
    }

    @Test
    public void should_refuse_to_restore_a_subscription_whose_access_was_read_live_after_the_provider_closed_it() throws Exception {
        givenAClosedSubscription();
        givenTheProviderAccessStatus(
            FederatedSubscriptionStatus.builder().subscriptionId(SUBSCRIPTION_ID).liveAccessOnClosedSince(new Date())
        );

        assertThatThrownBy(() -> subscriptionService.restore(GraviteeContext.getExecutionContext(), SUBSCRIPTION_ID))
            .isInstanceOf(SubscriptionNotRestorableException.class)
            .hasMessage(
                "Subscription [" +
                    SUBSCRIPTION_ID +
                    "] cannot be restored while its access may still be live in the provider: release the access and wait for its deletion."
            );
        verify(subscriptionRepository, never()).update(any());
        verify(federatedSubscriptionStatusCrudService, never()).delete(any());
        verifyNoInteractions(auditService);
    }

    @Test
    public void should_refuse_to_restore_a_subscription_whose_access_deletion_is_not_done() throws Exception {
        givenAClosedSubscription();
        for (var deletionState : List.of(
            FederatedSubscriptionStatus.DeletionState.PENDING,
            FederatedSubscriptionStatus.DeletionState.LISTED
        )) {
            givenTheProviderAccessStatus(
                FederatedSubscriptionStatus.builder().subscriptionId(SUBSCRIPTION_ID).releasedAt(new Date()).deletionState(deletionState)
            );

            assertThatThrownBy(() -> subscriptionService.restore(GraviteeContext.getExecutionContext(), SUBSCRIPTION_ID))
                .isInstanceOf(SubscriptionNotRestorableException.class)
                .hasMessage(
                    "Subscription [" +
                        SUBSCRIPTION_ID +
                        "] cannot be restored while its access may still be live in the provider: release the access and wait for its deletion."
                );
        }
        verify(subscriptionRepository, never()).update(any());
        verify(federatedSubscriptionStatusCrudService, never()).delete(any());
    }

    @Test
    public void should_restore_a_subscription_whose_access_deletion_is_done() throws Exception {
        givenAClosedSubscription();
        givenTheProviderAccessStatus(
            FederatedSubscriptionStatus.builder()
                .subscriptionId(SUBSCRIPTION_ID)
                .closedByProvider(FederatedSubscriptionStatus.Status.REVOKED)
                .releasedAt(new Date())
                .deletionState(FederatedSubscriptionStatus.DeletionState.DONE)
        );
        when(subscriptionRepository.update(any())).thenAnswer(invocation -> invocation.getArgument(0));

        var restored = subscriptionService.restore(GraviteeContext.getExecutionContext(), SUBSCRIPTION_ID);

        assertThat(restored.getStatus()).isEqualTo(SubscriptionStatus.PENDING);
        verify(federatedSubscriptionStatusCrudService).delete(SUBSCRIPTION_ID);
    }

    @Test
    public void should_restore_a_subscription_whose_access_the_provider_revoked_and_no_deletion_was_asked_for() throws Exception {
        givenAClosedSubscription();
        givenTheProviderAccessStatus(
            FederatedSubscriptionStatus.builder()
                .subscriptionId(SUBSCRIPTION_ID)
                .status(FederatedSubscriptionStatus.Status.REVOKED)
                .closedByProvider(FederatedSubscriptionStatus.Status.REVOKED)
        );
        when(subscriptionRepository.update(any())).thenAnswer(invocation -> invocation.getArgument(0));

        var restored = subscriptionService.restore(GraviteeContext.getExecutionContext(), SUBSCRIPTION_ID);

        assertThat(restored.getStatus()).isEqualTo(SubscriptionStatus.PENDING);
        verify(federatedSubscriptionStatusCrudService).delete(SUBSCRIPTION_ID);
    }

    @Test
    public void should_keep_reporting_a_technical_failure_to_create_a_subscription_as_an_unexpected_error() throws Exception {
        givenAnAutomaticApiKeyPlanTheApplicationCanSubscribe();
        var failure = new TechnicalException("database unavailable");
        when(subscriptionRepository.create(any())).thenThrow(failure);

        assertUnexpectedError(
            () -> subscriptionService.create(GraviteeContext.getExecutionContext(), new NewSubscriptionEntity(PLAN_ID, APPLICATION_ID)),
            failure
        );
    }

    @Test
    public void should_keep_reporting_a_technical_failure_to_transfer_a_subscription_as_an_unexpected_error() throws Exception {
        var transfer = givenATransferOfAnAcceptedSubscriptionTo("target-plan");
        var failure = new TechnicalException("database unavailable");
        when(subscriptionRepository.update(any())).thenThrow(failure);

        assertUnexpectedError(() -> subscriptionService.transfer(GraviteeContext.getExecutionContext(), transfer, USER_ID), failure);
    }

    @Test
    public void should_keep_reporting_a_technical_failure_to_update_a_subscription_configuration_as_an_unexpected_error() throws Exception {
        var update = givenAChannelChangeOfAnAcceptedPushSubscription();
        var failure = new TechnicalException("database unavailable");
        when(subscriptionRepository.update(any())).thenThrow(failure);

        assertUnexpectedError(() -> subscriptionService.update(GraviteeContext.getExecutionContext(), update), failure);
    }

    @Test
    public void should_keep_reporting_a_technical_failure_to_update_a_subscription_as_an_unexpected_error() throws Exception {
        var update = givenAnUpdateOfTheChannelOfAnAcceptedPushSubscription();
        var failure = new TechnicalException("database unavailable");
        when(subscriptionRepository.update(any())).thenThrow(failure);

        assertUnexpectedError(() -> subscriptionService.update(GraviteeContext.getExecutionContext(), update), failure);
    }

    @Test
    public void should_keep_reporting_a_technical_failure_to_restore_a_subscription_as_an_unexpected_error() throws Exception {
        givenAClosedSubscription();
        var failure = new TechnicalException("database unavailable");
        when(subscriptionRepository.update(any())).thenThrow(failure);

        assertUnexpectedError(() -> subscriptionService.restore(GraviteeContext.getExecutionContext(), SUBSCRIPTION_ID), failure);
    }

    @Test
    public void should_neither_audit_notify_nor_accept_a_subscription_the_repository_refuses_as_a_duplicate() throws Exception {
        givenAnAutomaticApiKeyPlanTheApplicationCanSubscribe();
        when(subscriptionRepository.create(any())).thenThrow(new DuplicateKeyException("unique active subscription"));

        assertThatThrownBy(() ->
            subscriptionService.create(GraviteeContext.getExecutionContext(), new NewSubscriptionEntity(PLAN_ID, APPLICATION_ID))
        ).isInstanceOf(PlanAlreadySubscribedException.class);

        // An automatic plan accepts the subscription right away, which generates its API key.
        verifyNoInteractions(auditService, notifierService, acceptSubscriptionDomainService, apiKeyService);
    }

    @Test
    public void should_neither_audit_notify_nor_move_the_keys_of_a_transfer_the_repository_refuses_as_a_duplicate() throws Exception {
        var transfer = givenATransferOfAnAcceptedSubscriptionTo("target-plan");
        when(subscriptionRepository.update(any())).thenThrow(new DuplicateKeyException("unique active subscription"));

        assertThatThrownBy(() -> subscriptionService.transfer(GraviteeContext.getExecutionContext(), transfer, USER_ID)).isInstanceOf(
            PlanAlreadySubscribedException.class
        );

        verifyNoInteractions(auditService, notifierService, apiKeyRepository);
    }

    @Test
    public void should_not_audit_a_configuration_update_the_repository_refuses_as_a_duplicate() throws Exception {
        var update = givenAChannelChangeOfAnAcceptedPushSubscription();
        when(subscriptionRepository.update(any())).thenThrow(new DuplicateKeyException("unique active subscription"));

        assertThatThrownBy(() -> subscriptionService.update(GraviteeContext.getExecutionContext(), update)).isInstanceOf(
            PlanAlreadySubscribedException.class
        );

        verifyNoInteractions(auditService);
    }

    @Test
    public void should_neither_audit_nor_update_the_keys_of_a_subscription_update_the_repository_refuses_as_a_duplicate() throws Exception {
        var update = givenAnUpdateOfTheChannelOfAnAcceptedPushSubscription();
        when(subscriptionRepository.update(any())).thenThrow(new DuplicateKeyException("unique active subscription"));

        assertThatThrownBy(() -> subscriptionService.update(GraviteeContext.getExecutionContext(), update)).isInstanceOf(
            PlanAlreadySubscribedException.class
        );

        verifyNoInteractions(auditService, apiKeyService);
    }

    @Test
    public void should_neither_audit_nor_resume_the_keys_of_a_restore_the_repository_refuses_as_a_duplicate() throws Exception {
        givenAClosedSubscription();
        when(subscriptionRepository.update(any())).thenThrow(new DuplicateKeyException("unique active subscription"));

        assertThatThrownBy(() -> subscriptionService.restore(GraviteeContext.getExecutionContext(), SUBSCRIPTION_ID)).isInstanceOf(
            PlanAlreadySubscribedException.class
        );

        verifyNoInteractions(auditService, apiKeyService);
        verify(federatedSubscriptionStatusCrudService, never()).delete(any());
    }

    @Test
    public void should_log_at_debug_level_the_duplicate_behind_a_plan_already_subscribed() throws Exception {
        givenAClosedSubscription();
        var duplicate = new DuplicateKeyException("unique active subscription");
        when(subscriptionRepository.update(any())).thenThrow(duplicate);
        var logger = (Logger) LoggerFactory.getLogger(SubscriptionServiceImpl.class);
        var level = logger.getLevel();
        var logs = new ListAppender<ILoggingEvent>();
        logs.start();
        logger.addAppender(logs);
        logger.setLevel(Level.DEBUG);
        try {
            assertThatThrownBy(() -> subscriptionService.restore(GraviteeContext.getExecutionContext(), SUBSCRIPTION_ID)).isInstanceOf(
                PlanAlreadySubscribedException.class
            );
        } finally {
            logger.detachAppender(logs);
            logger.setLevel(level);
        }

        assertThat(logs.list)
            .filteredOn(event -> event.getThrowableProxy() != null)
            .singleElement()
            .satisfies(event -> {
                assertThat(event.getLevel()).isEqualTo(Level.DEBUG);
                assertThat(event.getFormattedMessage()).contains(PLAN_ID);
                assertThat(event.getThrowableProxy().getClassName()).isEqualTo(DuplicateKeyException.class.getName());
                assertThat(event.getThrowableProxy().getMessage()).isEqualTo("unique active subscription");
            });
    }

    private void givenAnAutomaticApiKeyPlanTheApplicationCanSubscribe() {
        planEntity.setValidation(PlanValidationType.AUTO);
        planEntity.setSecurity(PlanSecurityType.API_KEY);
        when(planSearchService.findById(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(planEntity);
        when(applicationService.findById(GraviteeContext.getExecutionContext(), APPLICATION_ID)).thenReturn(application);
        SecurityContextHolder.setContext(generateSecurityContext());
    }

    private TransferSubscriptionEntity givenATransferOfAnAcceptedSubscriptionTo(String targetPlan) throws TechnicalException {
        when(subscriptionRepository.findById(SUBSCRIPTION_ID)).thenReturn(
            Optional.of(buildTestSubscription(SUBSCRIPTION_ID, API_ID, ACCEPTED, PLAN_ID, APPLICATION_ID, SUBSCRIBER_ID))
        );
        planEntity.setStatus(PlanStatus.PUBLISHED);
        planEntity.setSecurity(PlanSecurityType.API_KEY);
        when(planSearchService.findById(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(planEntity);
        PlanEntity target = new PlanEntity();
        target.setId(targetPlan);
        target.setApi(API_ID);
        target.setReferenceId(API_ID);
        target.setReferenceType(GenericPlanEntity.ReferenceType.API);
        target.setStatus(PlanStatus.PUBLISHED);
        target.setSecurity(PlanSecurityType.API_KEY);
        when(planSearchService.findById(GraviteeContext.getExecutionContext(), targetPlan)).thenReturn(target);

        TransferSubscriptionEntity transfer = new TransferSubscriptionEntity();
        transfer.setId(SUBSCRIPTION_ID);
        transfer.setPlan(targetPlan);
        return transfer;
    }

    private UpdateSubscriptionConfigurationEntity givenAChannelChangeOfAnAcceptedPushSubscription() throws TechnicalException {
        io.gravitee.rest.api.model.v4.plan.PlanEntity pushPlan = new io.gravitee.rest.api.model.v4.plan.PlanEntity();
        pushPlan.setId(PLAN_ID);
        pushPlan.setReferenceId(API_ID);
        pushPlan.setValidation(AUTO);
        pushPlan.setMode(PlanMode.PUSH);
        when(planSearchService.findById(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(pushPlan);
        givenAnAcceptedPushSubscription();

        UpdateSubscriptionConfigurationEntity update = new UpdateSubscriptionConfigurationEntity();
        update.setSubscriptionId(SUBSCRIPTION_ID);
        update.setConfiguration(aChannelConfiguration());
        return update;
    }

    private UpdateSubscriptionEntity givenAnUpdateOfTheChannelOfAnAcceptedPushSubscription() throws TechnicalException {
        when(planSearchService.findById(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(planEntity);
        givenAnAcceptedPushSubscription();

        UpdateSubscriptionEntity update = new UpdateSubscriptionEntity();
        update.setId(SUBSCRIPTION_ID);
        update.setConfiguration(aChannelConfiguration());
        return update;
    }

    private void givenAnAcceptedPushSubscription() throws TechnicalException {
        Subscription pushSubscription = buildTestSubscription(SUBSCRIPTION_ID, API_ID, ACCEPTED, PLAN_ID, APPLICATION_ID, SUBSCRIBER_ID);
        pushSubscription.setType(Subscription.Type.PUSH);
        when(subscriptionRepository.findById(SUBSCRIPTION_ID)).thenReturn(Optional.of(pushSubscription));
    }

    private static SubscriptionConfigurationEntity aChannelConfiguration() {
        SubscriptionConfigurationEntity configuration = new SubscriptionConfigurationEntity();
        configuration.setEntrypointId("webhook");
        configuration.setChannel("already-subscribed-channel");
        return configuration;
    }

    private void givenAClosedSubscription() throws TechnicalException {
        when(subscriptionRepository.findById(SUBSCRIPTION_ID)).thenReturn(
            Optional.of(buildTestSubscription(SUBSCRIPTION_ID, API_ID, Subscription.Status.CLOSED, PLAN_ID, APPLICATION_ID, SUBSCRIBER_ID))
        );
    }

    private void givenTheProviderAccessStatus(FederatedSubscriptionStatus.FederatedSubscriptionStatusBuilder status) {
        when(federatedSubscriptionStatusCrudService.findBySubscriptionId(SUBSCRIPTION_ID)).thenReturn(Optional.of(status.build()));
    }

    private static void assertUnexpectedError(ThrowingCallable call, TechnicalException failure) {
        assertThatThrownBy(call)
            .isInstanceOfSatisfying(TechnicalManagementException.class, e -> assertThat(e.getHttpStatusCode()).isEqualTo(500))
            .hasCause(failure);
    }

    private Map<String, Map<String, Object>> prepareMetadata() {
        return Map.of("plan", Map.of("name", "Example plan"), "application", Map.of("name", "Example application"));
    }

    private void testUpdateSubscriptionDependingOnClientIdSituation(String initialClientId, String updatedClientId, String expectedClientId)
        throws Exception {
        Subscription subscription = buildTestSubscription(ACCEPTED);
        subscription.setClientId(initialClientId);

        UpdateSubscriptionEntity updateSubscription = new UpdateSubscriptionEntity();
        updateSubscription.setId(subscription.getId());
        updateSubscription.setEndingAt(new Date());

        // Stub
        when(subscriptionRepository.findById(subscription.getId())).thenReturn(Optional.of(subscription));
        when(subscriptionRepository.update(any())).thenAnswer(returnsFirstArg());
        planEntity.setSecurity(PlanSecurityType.API_KEY);
        when(planSearchService.findById(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(planEntity);

        // Run
        subscriptionService.update(GraviteeContext.getExecutionContext(), updateSubscription, s -> {
            if (updatedClientId != null && s.getClientId() != null) {
                s.setClientId(updatedClientId);
            }
        });

        verify(subscriptionRepository, times(1)).update(argThat(sub -> Objects.equals(sub.getClientId(), expectedClientId)));
    }

    private ApiKeyEntity buildTestApiKey(String id, boolean revoked, boolean expired) {
        ApiKeyEntity apikey = buildTestApiKeyForSubscription(SUBSCRIPTION_ID);
        apikey.setId(id);
        apikey.setRevoked(revoked);
        apikey.setExpired(expired);
        return apikey;
    }

    private ApiKeyEntity buildTestApiKeyForSubscription(String subscriptionId) {
        ApiKeyEntity apikey = new ApiKeyEntity();
        SubscriptionEntity subscription = new SubscriptionEntity();
        subscription.setId(subscriptionId);
        apikey.setSubscriptions(Set.of(subscription));
        apikey.setApplication(application);
        return apikey;
    }

    private Subscription buildTestSubscription(Subscription.Status status) {
        return buildTestSubscription(SUBSCRIPTION_ID, null, status, PLAN_ID, APPLICATION_ID, SUBSCRIBER_ID);
    }

    private Subscription buildTestSubscription(String id, String api, Subscription.Status status) {
        return buildTestSubscription(id, api, status, null, null, null);
    }

    private Subscription buildTestSubscription(
        String id,
        String api,
        Subscription.Status status,
        String plan,
        String application,
        String subscribedBy
    ) {
        return buildTestSubscription(id, api, status, plan, application, subscribedBy, SubscriptionReferenceType.API);
    }

    private Subscription buildTestSubscription(
        String id,
        String referenceId,
        Subscription.Status status,
        String plan,
        String application,
        String subscribedBy,
        SubscriptionReferenceType referenceType
    ) {
        Subscription subscription = new Subscription();
        subscription.setId(id);
        subscription.setApi(referenceId);
        subscription.setStatus(status);
        subscription.setPlan(plan);
        subscription.setApplication(application);
        subscription.setSubscribedBy(subscribedBy);
        subscription.setReferenceId(referenceId);
        subscription.setReferenceType(referenceType);
        subscription.setEnvironmentId(GraviteeContext.getDefaultEnvironment());
        return subscription;
    }

    private static io.gravitee.rest.api.model.v4.api.ApiEntity v4Api(io.gravitee.definition.model.v4.listener.Listener... listeners) {
        return io.gravitee.rest.api.model.v4.api.ApiEntity.builder()
            .id(API_ID)
            .definitionVersion(DefinitionVersion.V4)
            .listeners(List.of(listeners))
            .build();
    }

    private static ApiEntity v2Api() {
        return ApiEntity.builder().id(API_ID).graviteeDefinitionVersion(DefinitionVersion.V2.getLabel()).build();
    }
}
