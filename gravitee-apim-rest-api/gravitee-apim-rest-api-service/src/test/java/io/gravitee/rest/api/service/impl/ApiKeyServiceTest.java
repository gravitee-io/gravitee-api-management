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

import static io.gravitee.repository.management.model.ApiKey.AuditEvent.APIKEY_EXPIRED;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.AdditionalAnswers.returnsFirstArg;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.anyString;
import static org.mockito.Mockito.argThat;
import static org.mockito.Mockito.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import io.gravitee.repository.exceptions.DuplicateKeyException;
import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.repository.management.api.ApiKeyRepository;
import io.gravitee.repository.management.api.ApiProductsRepository;
import io.gravitee.repository.management.model.ApiKey;
import io.gravitee.repository.management.model.ApiProduct;
import io.gravitee.repository.management.model.Audit;
import io.gravitee.repository.management.model.NotificationReferenceType;
import io.gravitee.repository.management.model.SubscriptionReferenceType;
import io.gravitee.rest.api.model.ApiKeyEntity;
import io.gravitee.rest.api.model.ApiKeyMode;
import io.gravitee.rest.api.model.ApiModel;
import io.gravitee.rest.api.model.ApplicationEntity;
import io.gravitee.rest.api.model.PlanEntity;
import io.gravitee.rest.api.model.PlanSecurityType;
import io.gravitee.rest.api.model.SubscriptionEntity;
import io.gravitee.rest.api.model.SubscriptionStatus;
import io.gravitee.rest.api.model.application.ApplicationSettings;
import io.gravitee.rest.api.model.application.OAuthClientSettings;
import io.gravitee.rest.api.model.parameters.Key;
import io.gravitee.rest.api.model.parameters.ParameterReferenceType;
import io.gravitee.rest.api.model.subscription.SubscriptionQuery;
import io.gravitee.rest.api.model.v4.plan.GenericPlanEntity;
import io.gravitee.rest.api.service.ApiKeyGenerator;
import io.gravitee.rest.api.service.ApiKeyService;
import io.gravitee.rest.api.service.ApiService;
import io.gravitee.rest.api.service.ApplicationService;
import io.gravitee.rest.api.service.AuditService;
import io.gravitee.rest.api.service.EmailService;
import io.gravitee.rest.api.service.NotifierService;
import io.gravitee.rest.api.service.ParameterService;
import io.gravitee.rest.api.service.SubscriptionService;
import io.gravitee.rest.api.service.common.GraviteeContext;
import io.gravitee.rest.api.service.exceptions.ApiKeyAlreadyActivatedException;
import io.gravitee.rest.api.service.exceptions.ApiKeyAlreadyExistingException;
import io.gravitee.rest.api.service.exceptions.ApiKeyCannotBeUsedException;
import io.gravitee.rest.api.service.exceptions.ApiKeyNotFoundException;
import io.gravitee.rest.api.service.exceptions.CustomApiKeyNotAllowedException;
import io.gravitee.rest.api.service.exceptions.InvalidApplicationApiKeyModeException;
import io.gravitee.rest.api.service.exceptions.InvalidDataException;
import io.gravitee.rest.api.service.exceptions.SubscriptionNotActiveException;
import io.gravitee.rest.api.service.exceptions.TechnicalManagementException;
import io.gravitee.rest.api.service.notification.ApiHook;
import io.gravitee.rest.api.service.notification.ApiProductHook;
import io.gravitee.rest.api.service.notification.NotificationParamsBuilder;
import io.gravitee.rest.api.service.v4.ApiTemplateService;
import io.gravitee.rest.api.service.v4.PlanSearchService;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

/**
 * @author Azize Elamrani (azize dot elamrani at gmail dot com)
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class ApiKeyServiceTest {

    private static final String API_ID = "myAPI";
    private static final String APPLICATION_ID = "myApplication";
    private static final String PLAN_ID = "myPlan";
    private static final String API_KEY = "ef02ecd0-71bb-11e5-9d70-feff819cdc9f";
    private static final String SUBSCRIPTION_ID = "subscription-1";
    private static final String CUSTOM_API_KEY = "an-api-key";
    private static final String ENVIRONMENT_ID = "DEFAULT";

    @InjectMocks
    private ApiKeyService apiKeyService = new ApiKeyServiceImpl();

    @Mock
    private ApiKeyRepository apiKeyRepository;

    @Mock
    private SubscriptionService subscriptionService;

    @Mock
    private PlanSearchService planSearchService;

    @Mock
    private ApplicationService applicationService;

    @Mock
    private EmailService emailService;

    @Mock
    private ApiService apiService;

    @Mock
    private ApiTemplateService apiTemplateService;

    @Mock
    private ApiKeyGenerator apiKeyGenerator;

    @Mock
    private ApplicationEntity application;

    @Mock
    private ApiKey apiKey;

    @Mock
    private SubscriptionEntity subscription;

    @Mock
    private PlanEntity plan;

    @Mock
    private AuditService auditService;

    @Mock
    private NotifierService notifierService;

    @Mock
    private ApiProductsRepository apiProductsRepository;

    @Mock
    private ParameterService parameterService;

    @BeforeEach
    void findAnyApplication() {
        when(applicationService.findById(any(), any())).thenReturn(new ApplicationEntity());
    }

    @BeforeEach
    void resolvePreviousKeyExpiryToItsDefault() {
        lenient()
            .when(parameterService.find(any(), eq(Key.PLAN_SECURITY_APIKEY_RENEWAL_PREVIOUS_KEY_EXPIRY), any(ParameterReferenceType.class)))
            .thenReturn(Key.PLAN_SECURITY_APIKEY_RENEWAL_PREVIOUS_KEY_EXPIRY.defaultValue());
    }

    @Test
    public void shouldGenerate() throws TechnicalException {
        // Generated API Key
        when(apiKeyGenerator.generate()).thenReturn(API_KEY);

        // Prepare subscription
        when(subscription.getId()).thenReturn(SUBSCRIPTION_ID);
        when(subscription.getApplication()).thenReturn(APPLICATION_ID);
        when(subscription.getEndingAt()).thenReturn(Date.from(new Date().toInstant().plus(1, ChronoUnit.DAYS)));
        when(subscriptionService.findByIdIn(List.of(SUBSCRIPTION_ID))).thenReturn(Set.of(subscription));
        // Stub API Key creation
        when(apiKeyRepository.create(any())).thenAnswer(returnsFirstArg());

        when(applicationService.findById(eq(GraviteeContext.getExecutionContext()), eq(APPLICATION_ID))).thenReturn(application);
        // Run
        final ApiKeyEntity apiKey = apiKeyService.generate(GraviteeContext.getExecutionContext(), application, subscription, null);

        // Verify
        verify(apiKeyRepository, times(1)).create(any());
        assertEquals(API_KEY, apiKey.getKey());
        assertFalse(apiKey.isRevoked());
        assertEquals(subscription.getEndingAt(), apiKey.getExpireAt());
        assertEquals(subscription.getId(), apiKey.getSubscriptions().iterator().next().getId());

        ArgumentCaptor<AuditService.AuditLogData> argument = ArgumentCaptor.forClass(AuditService.AuditLogData.class);
        verify(auditService).createApiAuditLog(eq(GraviteeContext.getExecutionContext()), argument.capture(), any());
        Map<Audit.AuditProperties, String> properties = argument.getValue().getProperties();
        assertEquals(3, properties.size());
        assertTrue(properties.containsKey(Audit.AuditProperties.API));
        assertTrue(properties.containsKey(Audit.AuditProperties.API_KEY));
        assertTrue(properties.containsKey(Audit.AuditProperties.APPLICATION));

        // The audit identifies the key by its id: the key value is a credential and must not be recoverable
        // from an audit record.
        assertEquals(apiKey.getId(), properties.get(Audit.AuditProperties.API_KEY));
        assertFalse(properties.containsValue(API_KEY));
        assertNoCredentialInAudit(argument.getValue());
    }

    @Test
    public void shouldReuseInactiveCustomKeyInsteadOfCreatingDuplicate() throws TechnicalException {
        String customKey = "reusable-key";

        when(subscription.getId()).thenReturn(SUBSCRIPTION_ID);
        when(subscription.getApplication()).thenReturn(APPLICATION_ID);
        when(subscription.getApi()).thenReturn(API_ID);
        when(subscription.getEndingAt()).thenReturn(Date.from(new Date().toInstant().plus(1, ChronoUnit.DAYS)));
        when(subscriptionService.findByIdIn(any())).thenReturn(Set.of(subscription));
        when(applicationService.findById(eq(GraviteeContext.getExecutionContext()), eq(APPLICATION_ID))).thenReturn(application);

        // Reuse is enabled for the environment
        when(
            parameterService.findAsBoolean(
                eq(GraviteeContext.getExecutionContext()),
                eq(Key.PLAN_SECURITY_APIKEY_CUSTOM_REUSE_ALLOWED),
                eq(ParameterReferenceType.ENVIRONMENT)
            )
        ).thenReturn(true);

        // An inactive (revoked) key with the same value already exists for this API
        ApiKey existing = new ApiKey();
        existing.setId("existing-id");
        existing.setKey(customKey);
        existing.setApplication(APPLICATION_ID);
        existing.setSubscriptions(new ArrayList<>(List.of("old-subscription")));
        existing.setRevoked(true);
        when(apiKeyRepository.findByKeyAndReferenceIdAndReferenceType(customKey, API_ID, "API")).thenReturn(Optional.of(existing));
        when(apiKeyRepository.update(any())).thenAnswer(returnsFirstArg());

        // Run
        apiKeyService.generate(GraviteeContext.getExecutionContext(), application, subscription, customKey);

        // Verify: the existing record is reactivated (update), never a new (api, key) record (create)
        verify(apiKeyRepository, never()).create(any());
        ArgumentCaptor<ApiKey> captor = ArgumentCaptor.forClass(ApiKey.class);
        verify(apiKeyRepository).update(captor.capture());
        ApiKey reused = captor.getValue();
        assertEquals("existing-id", reused.getId());
        assertFalse(reused.isRevoked());
        assertNull(reused.getRevokedAt());
        // update does not write the links: the new subscription is linked atomically
        verify(apiKeyRepository).addSubscription("existing-id", SUBSCRIPTION_ID);
    }

    @Test
    public void shouldGenerateReusingSharedKey() throws TechnicalException {
        // Existing api key
        String sharedApiKeyValue = "shared-api-key-value";
        String sharedApiKeyId = "shared-api-key-id";
        String sharedSubscriptionId = "shared-subscription-id";

        ApiKey sharedKey = new ApiKey();
        sharedKey.setId(sharedApiKeyId);
        sharedKey.setKey(sharedApiKeyValue);
        sharedKey.setSubscriptions(List.of(sharedSubscriptionId));
        when(apiKeyRepository.findByApplication(APPLICATION_ID)).thenReturn(List.of(sharedKey));

        // Existing subscription
        SubscriptionEntity sharedSubscription = new SubscriptionEntity();
        sharedSubscription.setId(sharedSubscriptionId);
        when(subscriptionService.findByIdIn(List.of(sharedSubscriptionId))).thenReturn(Set.of(sharedSubscription));

        // Existing application
        ApplicationEntity application = new ApplicationEntity();
        application.setId(APPLICATION_ID);
        application.setApiKeyMode(ApiKeyMode.SHARED);

        // Subscription to add
        when(subscription.getId()).thenReturn(SUBSCRIPTION_ID);

        // Updated api key
        ApiKey updatedSharedKey = new ApiKey();
        updatedSharedKey.setId(sharedApiKeyId);
        updatedSharedKey.setKey(sharedApiKeyValue);
        updatedSharedKey.setSubscriptions(List.of(sharedSubscriptionId, SUBSCRIPTION_ID));
        when(apiKeyRepository.addSubscription(sharedApiKeyId, SUBSCRIPTION_ID)).thenReturn(Optional.of(updatedSharedKey));
        when(subscriptionService.findByIdIn(List.of(sharedSubscriptionId, SUBSCRIPTION_ID))).thenReturn(
            Set.of(sharedSubscription, subscription)
        );

        // Call
        ApiKeyEntity newKey = apiKeyService.generate(GraviteeContext.getExecutionContext(), application, subscription, null);

        // Verify
        assertEquals(sharedApiKeyValue, newKey.getKey());
        assertEquals(sharedApiKeyId, newKey.getId());
        assertEquals(Set.of(sharedSubscription, subscription), newKey.getSubscriptions());
    }

    @Test
    public void shouldGenerateWithCustomApiKey() throws TechnicalException {
        // Prepare subscription
        when(subscription.getId()).thenReturn(SUBSCRIPTION_ID);
        when(subscription.getEndingAt()).thenReturn(Date.from(new Date().toInstant().plus(1, ChronoUnit.DAYS)));
        when(subscription.getApplication()).thenReturn(APPLICATION_ID);
        when(subscriptionService.findByIdIn(List.of(SUBSCRIPTION_ID))).thenReturn(Set.of(subscription));
        // Stub API Key creation
        when(apiKeyRepository.create(any())).thenAnswer(returnsFirstArg());

        when(applicationService.findById(eq(GraviteeContext.getExecutionContext()), anyString())).thenReturn(application);

        // Run
        final ApiKeyEntity apiKey = apiKeyService.generate(
            GraviteeContext.getExecutionContext(),
            application,
            subscription,
            CUSTOM_API_KEY
        );

        // Verify
        verify(apiKeyRepository, times(1)).create(any());
        assertFalse(apiKey.isRevoked());
        assertEquals(subscription.getEndingAt(), apiKey.getExpireAt());
        assertEquals(subscription.getId(), apiKey.getSubscriptions().iterator().next().getId());

        ArgumentCaptor<AuditService.AuditLogData> argument = ArgumentCaptor.forClass(AuditService.AuditLogData.class);
        verify(auditService).createApiAuditLog(eq(GraviteeContext.getExecutionContext()), argument.capture(), any());
        Map<Audit.AuditProperties, String> properties = argument.getValue().getProperties();
        assertEquals(3, properties.size());
        assertTrue(properties.containsKey(Audit.AuditProperties.API));
        assertTrue(properties.containsKey(Audit.AuditProperties.API_KEY));
        assertTrue(properties.containsKey(Audit.AuditProperties.APPLICATION));
        assertNoCredentialInAudit(argument.getValue());

        verify(apiKeyGenerator, times(0)).generate();
        assertEquals(CUSTOM_API_KEY, apiKey.getKey());
    }

    @Test
    public void shouldNotGenerateBecauseTechnicalException() throws TechnicalException {
        assertThrows(TechnicalManagementException.class, () -> {
            when(apiKeyRepository.findByKeyAndEnvironmentId(any(), any())).thenThrow(TechnicalManagementException.class);
            apiKeyService.generate(GraviteeContext.getExecutionContext(), application, subscription, "a-custom-key");
        });
    }

    @Test
    public void shouldNotGenerateBecauseApiKeyAlreadyExistsForAnotherApp() throws TechnicalException {
        assertThrows(ApiKeyAlreadyExistingException.class, () -> {
            SubscriptionEntity subscription = new SubscriptionEntity();
            subscription.setId(SUBSCRIPTION_ID);
            subscription.setApi(API_ID);
            subscription.setApplication(APPLICATION_ID);

            SubscriptionEntity conflictingSubscription = new SubscriptionEntity();
            conflictingSubscription.setId("conflicting-subscription-id");
            conflictingSubscription.setApi(API_ID);
            conflictingSubscription.setApplication("other-app-id");

            ApplicationEntity conflictingApplication = new ApplicationEntity();
            conflictingApplication.setId("conflicting-application-id");

            ApiKey conflictingKey = new ApiKey();
            conflictingKey.setApplication(conflictingApplication.getId());
            conflictingKey.setSubscriptions(List.of(conflictingSubscription.getId()));

            ApplicationEntity application = new ApplicationEntity();
            application.setId(APPLICATION_ID);

            when(subscriptionService.findByIdIn(List.of(conflictingSubscription.getId()))).thenReturn(Set.of(conflictingSubscription));
            when(apiKeyRepository.findByKeyAndEnvironmentId("alreadyExistingApiKey", ENVIRONMENT_ID)).thenReturn(List.of(conflictingKey));
            when(applicationService.findById(eq(GraviteeContext.getExecutionContext()), anyString())).thenReturn(application);

            apiKeyService.generate(GraviteeContext.getExecutionContext(), application, subscription, "alreadyExistingApiKey");
        });
    }

    @Test
    public void shouldNotGenerateBecauseSubscriptionNotActive() {
        assertThrows(SubscriptionNotActiveException.class, () -> {
            SubscriptionEntity subscription = new SubscriptionEntity();
            subscription.setId(SUBSCRIPTION_ID);
            subscription.setApi(API_ID);
            subscription.setApplication(APPLICATION_ID);
            subscription.setStatus(SubscriptionStatus.CLOSED);
            apiKeyService.renew(GraviteeContext.getExecutionContext(), subscription, "apiKey");
        });
    }

    @Test
    public void shouldReactivateRevoked() throws Exception {
        apiKey = new ApiKey();
        apiKey.setKey("123-456-789");
        apiKey.setSubscriptions(List.of(SUBSCRIPTION_ID));
        apiKey.setCreatedAt(new Date());
        apiKey.setApplication(APPLICATION_ID);
        apiKey.setRevoked(true);
        final ApiModel api = new ApiModel();
        api.setId("123");

        SubscriptionEntity subscription = new SubscriptionEntity();
        subscription.setId(SUBSCRIPTION_ID);
        subscription.setApi(api.getId());
        subscription.setStatus(SubscriptionStatus.PAUSED);

        ApplicationEntity application = mock(ApplicationEntity.class);
        when(applicationService.findById(eq(GraviteeContext.getExecutionContext()), anyString())).thenReturn(application);

        ApiKeyEntity apiKeyEntity = mock(ApiKeyEntity.class);
        when(apiKeyEntity.getId()).thenReturn(API_KEY);
        when(apiKeyEntity.getApplication()).thenReturn(application);

        // Stub
        when(apiKeyRepository.findById(API_KEY)).thenReturn(Optional.of(apiKey));
        when(subscriptionService.findById(SUBSCRIPTION_ID)).thenReturn(subscription);
        when(subscriptionService.findByIdIn(apiKey.getSubscriptions())).thenReturn(Set.of(subscription));
        when(apiKeyRepository.update(any())).thenAnswer(i -> i.getArgument(0));

        // Run
        apiKeyService.reactivate(GraviteeContext.getExecutionContext(), apiKeyEntity);

        ArgumentCaptor<AuditService.AuditLogData> argument = ArgumentCaptor.forClass(AuditService.AuditLogData.class);
        verify(auditService).createApiAuditLog(eq(GraviteeContext.getExecutionContext()), argument.capture(), any());
        Map<Audit.AuditProperties, String> properties = argument.getValue().getProperties();
        assertEquals(3, properties.size());
        assertTrue(properties.containsKey(Audit.AuditProperties.API));
        assertTrue(properties.containsKey(Audit.AuditProperties.API_KEY));
        assertTrue(properties.containsKey(Audit.AuditProperties.APPLICATION));
        assertNoCredentialInAudit(argument.getValue());
    }

    @Test
    public void shouldReactivateExpired() throws Exception {
        apiKey = new ApiKey();
        apiKey.setKey("123-456-789");
        apiKey.setSubscriptions(List.of(SUBSCRIPTION_ID));
        apiKey.setCreatedAt(new Date());
        apiKey.setApplication(APPLICATION_ID);
        apiKey.setExpireAt(new Date(System.currentTimeMillis() - 10000));
        final ApiModel api = new ApiModel();
        api.setId("123");

        SubscriptionEntity subscription = new SubscriptionEntity();
        subscription.setId(SUBSCRIPTION_ID);
        subscription.setApi(api.getId());
        subscription.setStatus(SubscriptionStatus.PAUSED);
        when(subscriptionService.findById(SUBSCRIPTION_ID)).thenReturn(subscription);

        ApplicationEntity application = mock(ApplicationEntity.class);
        when(applicationService.findById(eq(GraviteeContext.getExecutionContext()), anyString())).thenReturn(application);

        ApiKeyEntity apiKeyEntity = mock(ApiKeyEntity.class);
        when(apiKeyEntity.getApplication()).thenReturn(application);
        when(apiKeyEntity.getId()).thenReturn("api-key-id");

        // Stub
        when(apiKeyRepository.findById("api-key-id")).thenReturn(Optional.of(apiKey));
        when(subscriptionService.findByIdIn(apiKey.getSubscriptions())).thenReturn(Set.of(subscription));
        when(apiKeyRepository.update(any())).thenAnswer(i -> i.getArgument(0));

        // Run
        apiKeyService.reactivate(GraviteeContext.getExecutionContext(), apiKeyEntity);

        ArgumentCaptor<AuditService.AuditLogData> argument = ArgumentCaptor.forClass(AuditService.AuditLogData.class);
        verify(auditService).createApiAuditLog(eq(GraviteeContext.getExecutionContext()), argument.capture(), any());
        Map<Audit.AuditProperties, String> properties = argument.getValue().getProperties();
        assertEquals(3, properties.size());
        assertTrue(properties.containsKey(Audit.AuditProperties.API));
        assertTrue(properties.containsKey(Audit.AuditProperties.API_KEY));
        assertTrue(properties.containsKey(Audit.AuditProperties.APPLICATION));
        assertNoCredentialInAudit(argument.getValue());
    }

    @Test
    public void shouldNotReactivateBecauseOfAlreadyActivated() throws Exception {
        assertThrows(ApiKeyAlreadyActivatedException.class, () -> {
            ApiKeyEntity apiKeyEntity = mock(ApiKeyEntity.class);
            when(apiKeyEntity.getId()).thenReturn(API_KEY);

            apiKey = new ApiKey();
            apiKey.setKey("123-456-789");
            apiKey.setSubscriptions(List.of(SUBSCRIPTION_ID));
            apiKey.setCreatedAt(new Date());
            apiKey.setApplication(APPLICATION_ID);

            // Stub
            when(apiKeyRepository.findById(API_KEY)).thenReturn(Optional.of(apiKey));

            // Run
            apiKeyService.reactivate(GraviteeContext.getExecutionContext(), apiKeyEntity);
        });
    }

    @Test
    public void shouldNotReactivateBecauseOfApiKeyNotFound() throws TechnicalException {
        assertThrows(ApiKeyNotFoundException.class, () -> {
            when(apiKeyRepository.findById(API_KEY)).thenReturn(Optional.empty());

            ApiKeyEntity apiKeyEntity = mock(ApiKeyEntity.class);
            when(apiKeyEntity.getId()).thenReturn(API_KEY);

            apiKeyService.reactivate(GraviteeContext.getExecutionContext(), apiKeyEntity);
        });
    }

    @Test
    public void shouldNotReactivateBecauseOfNotActiveSubscription() throws TechnicalException {
        assertThrows(SubscriptionNotActiveException.class, () -> {
            apiKey = new ApiKey();
            apiKey.setKey("123-456-789");
            apiKey.setSubscriptions(List.of(SUBSCRIPTION_ID));
            apiKey.setCreatedAt(new Date());
            apiKey.setApplication(APPLICATION_ID);
            apiKey.setExpireAt(new Date(System.currentTimeMillis() - 10000));

            SubscriptionEntity subscriptionEntity = new SubscriptionEntity();
            subscription.setId(SUBSCRIPTION_ID);
            subscription.setApi(API_ID);
            subscription.setStatus(SubscriptionStatus.CLOSED);

            ApplicationEntity application = mock(ApplicationEntity.class);

            ApiKeyEntity apiKeyEntity = mock(ApiKeyEntity.class);
            when(apiKeyEntity.getId()).thenReturn(API_KEY);
            when(apiKeyEntity.getApplication()).thenReturn(application);

            // Stub
            when(apiKeyRepository.findById(API_KEY)).thenReturn(Optional.of(apiKey));
            when(subscriptionService.findById(SUBSCRIPTION_ID)).thenReturn(subscriptionEntity);

            apiKeyService.reactivate(GraviteeContext.getExecutionContext(), apiKeyEntity);
        });
    }

    @Test
    public void shouldRenew() throws TechnicalException {
        ApiKey apiKey = new ApiKey();
        apiKey.setId(API_KEY);
        apiKey.setKey("123-456-789");
        apiKey.setCreatedAt(new Date());
        apiKey.setApplication(APPLICATION_ID);

        ApiModel api = new ApiModel();
        api.setId("123");

        SubscriptionEntity subscription = new SubscriptionEntity();
        subscription.setId(SUBSCRIPTION_ID);
        subscription.setEndingAt(Date.from(new Date().toInstant().plus(1, ChronoUnit.DAYS)));
        subscription.setPlan(PLAN_ID);
        subscription.setApplication(APPLICATION_ID);
        subscription.setApi(api.getId());
        subscription.setStatus(SubscriptionStatus.PAUSED);

        ApplicationEntity application = new ApplicationEntity();
        application.setId(APPLICATION_ID);
        application.setApiKeyMode(ApiKeyMode.UNSPECIFIED);

        List<String> subscriptionIds = List.of(SUBSCRIPTION_ID);
        Set<SubscriptionEntity> subscriptions = Set.of(subscription);
        apiKey.setSubscriptions(subscriptionIds);

        PlanEntity plan = new PlanEntity();
        plan.setSecurity(PlanSecurityType.API_KEY);

        // Stub
        when(apiKeyGenerator.generate()).thenReturn(API_KEY);
        when(subscriptionService.findById(subscription.getId())).thenReturn(subscription);
        when(subscriptionService.findByIdIn(argThat(subscriptionIds::containsAll))).thenReturn(subscriptions);
        when(apiKeyRepository.create(any())).thenAnswer(returnsFirstArg());
        when(apiKeyRepository.findBySubscription(SUBSCRIPTION_ID)).thenReturn(Collections.singleton(apiKey));
        when(applicationService.findById(eq(GraviteeContext.getExecutionContext()), eq(subscription.getApplication()))).thenReturn(
            application
        );
        when(planSearchService.findById(GraviteeContext.getExecutionContext(), subscription.getPlan())).thenReturn(plan);
        when(apiTemplateService.findByIdForTemplates(eq(GraviteeContext.getExecutionContext()), any())).thenReturn(api);

        // Run
        final ApiKeyEntity apiKeyEntity = apiKeyService.renew(GraviteeContext.getExecutionContext(), subscription);

        // Verify
        // A new API Key has been created
        verify(apiKeyRepository, times(1)).create(any());
        assertEquals(API_KEY, apiKeyEntity.getKey());

        ArgumentCaptor<AuditService.AuditLogData> argument = ArgumentCaptor.forClass(AuditService.AuditLogData.class);
        verify(auditService, times(2)).createApiAuditLog(eq(GraviteeContext.getExecutionContext()), argument.capture(), any());
        for (AuditService.AuditLogData auditLogData : argument.getAllValues()) {
            Map<Audit.AuditProperties, String> properties = auditLogData.getProperties();
            assertEquals(3, properties.size());
            assertTrue(properties.containsKey(Audit.AuditProperties.API));
            assertTrue(properties.containsKey(Audit.AuditProperties.API_KEY));
            assertTrue(properties.containsKey(Audit.AuditProperties.APPLICATION));
            assertNoCredentialInAudit(auditLogData);
        }

        // Old API Key has been revoked
        verify(apiKeyRepository, times(1)).update(apiKey);
        assertFalse(apiKey.isRevoked());
        assertNotNull(apiKey.getExpireAt());
    }

    @Test
    public void shouldRenewAndKeepSharedSubscriptions() throws TechnicalException {
        ApiKey apiKey = new ApiKey();
        apiKey.setId(API_KEY);
        apiKey.setKey("123-456-789");
        apiKey.setCreatedAt(new Date());
        apiKey.setApplication(APPLICATION_ID);

        ApiModel api = new ApiModel();
        api.setId("123");

        SubscriptionEntity subscription = new SubscriptionEntity();
        subscription.setId(SUBSCRIPTION_ID);

        String sharedSubscriptionId = "shared-subscription-id";
        SubscriptionEntity sharedSubscription = new SubscriptionEntity();
        sharedSubscription.setId(sharedSubscriptionId);

        subscription.setEndingAt(Date.from(new Date().toInstant().plus(1, ChronoUnit.DAYS)));
        subscription.setPlan(PLAN_ID);
        subscription.setApplication(APPLICATION_ID);
        subscription.setApi(api.getId());
        subscription.setStatus(SubscriptionStatus.PAUSED);

        ApplicationEntity application = new ApplicationEntity();
        application.setId(APPLICATION_ID);
        application.setApiKeyMode(ApiKeyMode.UNSPECIFIED);

        List<String> subscriptionIds = List.of(SUBSCRIPTION_ID, sharedSubscriptionId);
        Set<SubscriptionEntity> subscriptions = Set.of(subscription, sharedSubscription);
        apiKey.setSubscriptions(subscriptionIds);

        PlanEntity plan = new PlanEntity();
        plan.setSecurity(PlanSecurityType.API_KEY);

        when(apiKeyGenerator.generate()).thenReturn(API_KEY);
        when(subscriptionService.findById(subscription.getId())).thenReturn(subscription);
        when(subscriptionService.findByIdIn(argThat(subscriptionIds::containsAll))).thenReturn(subscriptions);
        when(apiKeyRepository.create(any())).thenAnswer(returnsFirstArg());
        when(apiKeyRepository.findBySubscription(SUBSCRIPTION_ID)).thenReturn(Set.of(apiKey));
        when(applicationService.findById(eq(GraviteeContext.getExecutionContext()), eq(subscription.getApplication()))).thenReturn(
            application
        );
        when(planSearchService.findById(GraviteeContext.getExecutionContext(), subscription.getPlan())).thenReturn(plan);
        when(apiTemplateService.findByIdForTemplates(eq(GraviteeContext.getExecutionContext()), any())).thenReturn(api);

        final ApiKeyEntity apiKeyEntity = apiKeyService.renew(GraviteeContext.getExecutionContext(), subscription);

        assertNotNull(apiKeyEntity.getSubscriptions());
        assertEquals(2, apiKeyEntity.getSubscriptions().size());
        assertEquals(apiKeyEntity.getSubscriptions(), subscriptions);
    }

    @Test
    public void shouldRenewWithoutRenewingExpiredKeys() throws TechnicalException {
        ApiKey apiKey = new ApiKey();
        apiKey.setId(API_KEY);
        apiKey.setKey("123-456-789");
        apiKey.setCreatedAt(new Date());
        apiKey.setApplication(APPLICATION_ID);
        apiKey.setExpireAt(Date.from(new Date().toInstant().minus(1, ChronoUnit.DAYS)));

        ApiModel api = new ApiModel();
        api.setId("123");

        SubscriptionEntity subscription = new SubscriptionEntity();
        subscription.setId(SUBSCRIPTION_ID);
        subscription.setEndingAt(Date.from(new Date().toInstant().plus(1, ChronoUnit.DAYS)));
        subscription.setPlan(PLAN_ID);
        subscription.setApplication(APPLICATION_ID);
        subscription.setApi(api.getId());
        subscription.setStatus(SubscriptionStatus.PAUSED);

        ApplicationEntity application = new ApplicationEntity();
        application.setId(APPLICATION_ID);
        application.setApiKeyMode(ApiKeyMode.EXCLUSIVE);

        List<String> subscriptionIds = List.of(SUBSCRIPTION_ID);
        Set<SubscriptionEntity> subscriptions = Set.of(subscription);
        apiKey.setSubscriptions(subscriptionIds);

        PlanEntity plan = new PlanEntity();
        plan.setSecurity(PlanSecurityType.API_KEY);

        // Stub
        when(apiKeyGenerator.generate()).thenReturn(API_KEY);
        when(subscriptionService.findByIdIn(argThat(subscriptionIds::containsAll))).thenReturn(subscriptions);
        when(apiKeyRepository.create(any())).thenAnswer(returnsFirstArg());
        when(apiKeyRepository.findBySubscription(SUBSCRIPTION_ID)).thenReturn(Collections.singleton(apiKey));
        when(applicationService.findById(eq(GraviteeContext.getExecutionContext()), eq(subscription.getApplication()))).thenReturn(
            application
        );
        when(planSearchService.findById(GraviteeContext.getExecutionContext(), subscription.getPlan())).thenReturn(plan);
        when(apiTemplateService.findByIdForTemplates(eq(GraviteeContext.getExecutionContext()), any())).thenReturn(api);

        // Run
        final ApiKeyEntity apiKeyEntity = apiKeyService.renew(GraviteeContext.getExecutionContext(), subscription);

        // Verify
        // A new API Key has been created
        verify(apiKeyRepository, times(1)).create(any());
        assertEquals(API_KEY, apiKeyEntity.getKey());

        // Old API Key has been revoked
        verify(apiKeyRepository, times(0)).update(apiKey);
        assertFalse(apiKey.isRevoked());
        assertNotNull(apiKey.getExpireAt());
    }

    @Test
    public void shouldNotRenewBecauseApiKeyAlreadyExistsForAnotherApp() throws TechnicalException {
        assertThrows(ApiKeyAlreadyExistingException.class, () -> {
            String conflictingApplicationId = "conflicting-application-id";

            SubscriptionEntity subscription = new SubscriptionEntity();
            subscription.setId(SUBSCRIPTION_ID);
            subscription.setApi(API_ID);
            subscription.setApplication(APPLICATION_ID);
            subscription.setPlan(PLAN_ID);
            subscription.setStatus(SubscriptionStatus.PAUSED);

            SubscriptionEntity conflictingSubscription = new SubscriptionEntity();
            conflictingSubscription.setId("conflicting-subscription-id");
            conflictingSubscription.setApi(API_ID);
            conflictingSubscription.setApplication(conflictingApplicationId);

            ApplicationEntity conflictingApplication = new ApplicationEntity();
            conflictingApplication.setId(conflictingApplicationId);

            ApiKey conflictingKey = new ApiKey();
            conflictingKey.setApplication(conflictingApplicationId);
            conflictingKey.setSubscriptions(List.of(conflictingSubscription.getId()));

            PlanEntity plan = new PlanEntity();
            plan.setSecurity(PlanSecurityType.API_KEY);

            when(applicationService.findById(any(), eq(conflictingApplicationId))).thenReturn(conflictingApplication);
            when(apiKeyRepository.findByKeyAndEnvironmentId("alreadyExistingApiKey", ENVIRONMENT_ID)).thenReturn(List.of(conflictingKey));
            when(planSearchService.findById(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(plan);

            apiKeyService.renew(GraviteeContext.getExecutionContext(), subscription, "alreadyExistingApiKey");
        });
    }

    @Test
    public void shouldDeleteTheApiKeysOfTheApplication() throws TechnicalException {
        when(apiKeyRepository.deleteByApplication(APPLICATION_ID)).thenReturn(List.of("key-1"));

        apiKeyService.deleteByApplication(APPLICATION_ID);

        verify(apiKeyRepository).deleteByApplication(APPLICATION_ID);
    }

    @Test
    public void shouldFailToDeleteTheApiKeysOfTheApplicationOnTechnicalError() throws TechnicalException {
        when(apiKeyRepository.deleteByApplication(APPLICATION_ID)).thenThrow(new TechnicalException("boom"));

        assertThrows(TechnicalManagementException.class, () -> apiKeyService.deleteByApplication(APPLICATION_ID));
    }

    @Test
    public void shouldNotRenewSubscriptionWithJwtPlan() {
        assertThrows(TechnicalManagementException.class, () -> {
            SubscriptionEntity subscriptionEntity = new SubscriptionEntity();
            subscriptionEntity.setPlan(PLAN_ID);
            subscriptionEntity.setStatus(SubscriptionStatus.PAUSED);

            PlanEntity plan = new PlanEntity();
            plan.setSecurity(PlanSecurityType.JWT);
            when(planSearchService.findById(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(plan);

            apiKeyService.renew(GraviteeContext.getExecutionContext(), subscriptionEntity, CUSTOM_API_KEY);
        });
    }

    @Test
    public void shouldNotRenewSubscriptionWithoutSecurity() {
        assertThrows(TechnicalManagementException.class, () -> {
            SubscriptionEntity subscriptionEntity = new SubscriptionEntity();
            subscriptionEntity.setPlan(PLAN_ID);
            subscriptionEntity.setStatus(SubscriptionStatus.PAUSED);

            when(planSearchService.findById(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(new PlanEntity());

            apiKeyService.renew(GraviteeContext.getExecutionContext(), subscriptionEntity, CUSTOM_API_KEY);
        });
    }

    @Test
    public void shouldRenewForCustomApiKeyAssociatedToClosedSubscription() throws TechnicalException {
        apiKey = new ApiKey();
        apiKey.setKey("123-456-789");
        apiKey.setSubscription(SUBSCRIPTION_ID);
        apiKey.setCreatedAt(new Date());
        apiKey.setPlan(PLAN_ID);
        apiKey.setApplication(APPLICATION_ID);
        apiKey.setExpireAt(Date.from(new Date().toInstant().minus(1, ChronoUnit.DAYS)));

        SubscriptionEntity subscription = new SubscriptionEntity();
        subscription.setPlan(PLAN_ID);
        subscription.setId(SUBSCRIPTION_ID);
        subscription.setStatus(SubscriptionStatus.PAUSED);
        subscription.setEndingAt(Date.from(new Date().toInstant().plus(1, ChronoUnit.DAYS)));
        subscription.setApplication(APPLICATION_ID);

        PlanEntity plan = new PlanEntity();
        plan.setSecurity(PlanSecurityType.API_KEY);
        plan.setApi(API_ID);
        when(planSearchService.findById(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(plan);

        when(apiKeyRepository.create(any())).thenAnswer(returnsFirstArg());
        when(apiKeyRepository.findBySubscription(SUBSCRIPTION_ID)).thenReturn(Collections.singleton(apiKey));
        when(applicationService.findById(GraviteeContext.getExecutionContext(), subscription.getApplication())).thenReturn(application);

        final ApiModel api = mock(ApiModel.class);

        SubscriptionEntity subscriptionEntity = new SubscriptionEntity();
        subscriptionEntity.setPlan(PLAN_ID);
        subscriptionEntity.setId(SUBSCRIPTION_ID);
        subscriptionEntity.setStatus(SubscriptionStatus.PAUSED);

        apiKeyService.renew(GraviteeContext.getExecutionContext(), subscriptionEntity, CUSTOM_API_KEY);

        verify(apiKeyRepository, times(1)).create(any());
    }

    @Test
    public void shouldNotUpdate() throws TechnicalException {
        assertThrows(ApiKeyNotFoundException.class, () -> {
            apiKeyService.update(GraviteeContext.getExecutionContext(), new ApiKeyEntity());
            fail("It should throws ApiKeyNotFoundException");
        });
    }

    @Test
    public void shouldUpdateNotExpired() throws TechnicalException {
        ApiKey existingApiKey = new ApiKey();
        when(apiKeyRepository.findById("api-key-id")).thenReturn(Optional.of(existingApiKey));

        ApiKeyEntity apiKeyEntity = new ApiKeyEntity();
        apiKeyEntity.setId("api-key-id");
        apiKeyEntity.setKey("ABC");
        apiKeyEntity.setSubscriptions(Set.of());
        apiKeyEntity.setRevoked(true);
        apiKeyEntity.setPaused(true);

        apiKeyService.update(GraviteeContext.getExecutionContext(), apiKeyEntity);

        verify(apiKeyRepository, times(1)).update(existingApiKey);
        //must be manage by the revoke method
        assertFalse(existingApiKey.isRevoked(), "isRevoked");
        assertTrue(existingApiKey.isPaused(), "isPaused");
    }

    @Test
    public void shouldUpdateExpired() throws TechnicalException {
        ApiKey existingApiKey = new ApiKey();
        existingApiKey.setApplication(APPLICATION_ID);
        // The audited value is built from the stored key rather than from the entity passed to update, so this
        // is the value that must not reach the record.
        existingApiKey.setKey("123-456-789");
        existingApiKey.setSubscriptions(List.of("subscription-id"));
        when(apiKeyRepository.findById("api-key-id")).thenReturn(Optional.of(existingApiKey));

        SubscriptionEntity subscription = new SubscriptionEntity();
        subscription.setId("subscription-id");

        ApiKeyEntity apiKeyEntity = new ApiKeyEntity();
        apiKeyEntity.setId("api-key-id");
        apiKeyEntity.setApplication(application);
        apiKeyEntity.setKey("ABC");
        apiKeyEntity.setPaused(true);
        apiKeyEntity.setSubscriptions(Set.of(subscription));
        apiKeyEntity.setApplication(application);
        apiKeyEntity.setExpireAt(new Date());

        when(subscriptionService.findById(any())).thenReturn(subscription);

        //notification mocks
        PlanEntity mockedPlan = mock(PlanEntity.class);
        when(applicationService.findById(eq(GraviteeContext.getExecutionContext()), anyString())).thenReturn(application);
        when(planSearchService.findById(eq(GraviteeContext.getExecutionContext()), any())).thenReturn(mockedPlan);
        when(apiTemplateService.findByIdForTemplates(eq(GraviteeContext.getExecutionContext()), any())).thenReturn(mock(ApiModel.class));
        when(subscriptionService.findByIdIn(any())).thenReturn(Set.of(subscription));
        apiKeyService.update(GraviteeContext.getExecutionContext(), apiKeyEntity);

        verify(apiKeyRepository, times(1)).update(existingApiKey);
        //must be manage by the revoke method
        assertFalse(existingApiKey.isRevoked(), "isRevoked");
        assertTrue(existingApiKey.isPaused(), "isPaused");
        verify(notifierService, times(1)).trigger(eq(GraviteeContext.getExecutionContext()), eq(ApiHook.APIKEY_EXPIRED), any(), any());
        ArgumentCaptor<AuditService.AuditLogData> argument = ArgumentCaptor.forClass(AuditService.AuditLogData.class);
        verify(auditService, times(1)).createApiAuditLog(eq(GraviteeContext.getExecutionContext()), argument.capture(), any());
        assertEquals(APIKEY_EXPIRED, argument.getValue().getEvent());
        assertNoCredentialInAudit(argument.getValue());
    }

    @Test
    public void shouldFindBySubscription() throws TechnicalException {
        String subscriptionId = "my-subscription";
        SubscriptionEntity subscriptionEntity = mock(SubscriptionEntity.class);
        when(subscriptionEntity.getId()).thenReturn(subscriptionId);
        when(subscriptionService.findById(subscriptionId)).thenReturn(subscriptionEntity);
        ApiKey firstKey = mock(ApiKey.class);
        when(firstKey.getCreatedAt()).thenReturn(new Date(Instant.now().toEpochMilli()));
        when(firstKey.getKey()).thenReturn("first");
        ApiKey secondkey = mock(ApiKey.class);
        when(secondkey.getKey()).thenReturn("second");
        when(secondkey.getCreatedAt()).thenReturn(new Date(Instant.now().minus(5, ChronoUnit.DAYS).toEpochMilli()));
        ApiKey lastKey = mock(ApiKey.class);
        when(lastKey.getKey()).thenReturn("last");
        when(lastKey.getCreatedAt()).thenReturn(new Date(Instant.now().minus(10, ChronoUnit.DAYS).toEpochMilli()));
        Set<ApiKey> keys = new HashSet<>(Arrays.asList(lastKey, firstKey, secondkey));
        when(apiKeyRepository.findBySubscription(subscriptionId)).thenReturn(keys);

        List<ApiKeyEntity> bySubscription = apiKeyService
            .findBySubscription(GraviteeContext.getExecutionContext(), subscriptionId)
            .stream()
            .collect(Collectors.toList());

        assertEquals(3, bySubscription.size());
        assertEquals("first", bySubscription.get(0).getKey());
        assertEquals("second", bySubscription.get(1).getKey());
        assertEquals("last", bySubscription.get(2).getKey());
    }

    @Test
    public void shouldRemoveExpirationDate() throws TechnicalException {
        ApiKey existingApiKey = new ApiKey();
        existingApiKey.setExpireAt(Date.from(Instant.now().plusSeconds(60)));
        when(apiKeyRepository.findById("api-key-id")).thenReturn(Optional.of(existingApiKey));

        ApiKeyEntity apiKeyEntity = new ApiKeyEntity();
        apiKeyEntity.setId("api-key-id");
        apiKeyEntity.setKey("ABC");
        apiKeyEntity.setSubscriptions(Set.of());
        apiKeyEntity.setRevoked(true);
        apiKeyEntity.setExpireAt(null);

        apiKeyService.update(GraviteeContext.getExecutionContext(), apiKeyEntity);

        verify(apiKeyRepository, times(1)).update(existingApiKey);
        verifyNoInteractions(notifierService);
    }

    @Test
    public void update_should_keep_the_stored_subscriptions_and_limit_the_expiry_with_them() throws TechnicalException {
        ApiKey storedApiKey = new ApiKey();
        storedApiKey.setId("api-key-id");
        storedApiKey.setApplication(APPLICATION_ID);
        storedApiKey.setSubscriptions(new ArrayList<>(List.of("stored-subscription")));
        when(apiKeyRepository.findById("api-key-id")).thenReturn(Optional.of(storedApiKey));
        when(apiKeyRepository.update(any())).thenAnswer(returnsFirstArg());

        Date storedSubscriptionEnd = Date.from(Instant.now().plus(1, ChronoUnit.DAYS));
        SubscriptionEntity storedSubscription = buildTestSubscription("stored-subscription");
        storedSubscription.setEndingAt(storedSubscriptionEnd);
        when(subscriptionService.findById("stored-subscription")).thenReturn(storedSubscription);
        when(subscriptionService.findByIdIn(List.of("stored-subscription"))).thenReturn(Set.of(storedSubscription));
        SubscriptionEntity otherSubscription = buildTestSubscription("other-subscription");
        lenient().when(subscriptionService.findById("other-subscription")).thenReturn(otherSubscription);

        // notification mocks
        when(applicationService.findById(eq(GraviteeContext.getExecutionContext()), eq(APPLICATION_ID))).thenReturn(application);
        when(planSearchService.findById(eq(GraviteeContext.getExecutionContext()), any())).thenReturn(mock(PlanEntity.class));
        when(apiTemplateService.findByIdForTemplates(eq(GraviteeContext.getExecutionContext()), any())).thenReturn(mock(ApiModel.class));

        // Links are only changed by addSubscription(s): the subscriptions of the given entity are ignored
        ApiKeyEntity apiKeyEntity = new ApiKeyEntity();
        apiKeyEntity.setId("api-key-id");
        apiKeyEntity.setApplication(application);
        apiKeyEntity.setSubscriptions(Set.of(otherSubscription));
        apiKeyEntity.setExpireAt(Date.from(Instant.now().plus(10, ChronoUnit.DAYS)));

        ApiKeyEntity updated = apiKeyService.update(GraviteeContext.getExecutionContext(), apiKeyEntity);

        ArgumentCaptor<ApiKey> written = ArgumentCaptor.forClass(ApiKey.class);
        verify(apiKeyRepository).update(written.capture());
        assertEquals(List.of("stored-subscription"), written.getValue().getSubscriptions());
        assertEquals(storedSubscriptionEnd, written.getValue().getExpireAt());
        assertEquals(Set.of(storedSubscription), updated.getSubscriptions());
    }

    @Test
    public void update_should_return_the_api_key_as_stored() throws TechnicalException {
        ApiKey storedApiKey = new ApiKey();
        storedApiKey.setId("api-key-id");
        storedApiKey.setApplication(APPLICATION_ID);
        storedApiKey.setSubscriptions(new ArrayList<>(List.of("stored-subscription")));
        when(apiKeyRepository.findById("api-key-id")).thenReturn(Optional.of(storedApiKey));
        lenient().when(subscriptionService.findById("stored-subscription")).thenReturn(buildTestSubscription("stored-subscription"));

        // Another request linked a subscription to the key since it was read
        ApiKey afterUpdate = new ApiKey(storedApiKey);
        afterUpdate.setSubscriptions(List.of("stored-subscription", "concurrent-subscription"));
        when(apiKeyRepository.update(any())).thenReturn(afterUpdate);
        Set<SubscriptionEntity> linkedSubscriptions = Set.of(
            buildTestSubscription("stored-subscription"),
            buildTestSubscription("concurrent-subscription")
        );
        when(subscriptionService.findByIdIn(List.of("stored-subscription", "concurrent-subscription"))).thenReturn(linkedSubscriptions);

        ApiKeyEntity apiKeyEntity = new ApiKeyEntity();
        apiKeyEntity.setId("api-key-id");
        apiKeyEntity.setApplication(application);
        apiKeyEntity.setSubscriptions(Set.of());

        ApiKeyEntity updated = apiKeyService.update(GraviteeContext.getExecutionContext(), apiKeyEntity);

        assertEquals(linkedSubscriptions, updated.getSubscriptions());
    }

    @Test
    public void update_should_return_the_api_key_as_changed_when_the_repository_returns_none() throws TechnicalException {
        ApiKey storedApiKey = new ApiKey();
        storedApiKey.setId("api-key-id");
        storedApiKey.setApplication(APPLICATION_ID);
        storedApiKey.setSubscriptions(new ArrayList<>(List.of("stored-subscription")));
        when(apiKeyRepository.findById("api-key-id")).thenReturn(Optional.of(storedApiKey));
        lenient().when(subscriptionService.findById("stored-subscription")).thenReturn(buildTestSubscription("stored-subscription"));
        Set<SubscriptionEntity> storedSubscriptions = Set.of(buildTestSubscription("stored-subscription"));
        when(subscriptionService.findByIdIn(List.of("stored-subscription"))).thenReturn(storedSubscriptions);
        // JDBC returns no key when it is deleted between its UPDATE and the read of the stored key
        when(apiKeyRepository.update(any())).thenReturn(null);

        ApiKeyEntity apiKeyEntity = new ApiKeyEntity();
        apiKeyEntity.setId("api-key-id");
        apiKeyEntity.setApplication(application);
        apiKeyEntity.setEnvironmentId("environment-of-the-request");
        apiKeyEntity.setSubscriptions(Set.of());

        ApiKeyEntity updated = apiKeyService.update(GraviteeContext.getExecutionContext(), apiKeyEntity);

        assertEquals("api-key-id", updated.getId());
        assertEquals("environment-of-the-request", updated.getEnvironmentId());
        assertNotNull(updated.getUpdatedAt());
        assertEquals(storedSubscriptions, updated.getSubscriptions());
    }

    @Test
    public void canCreate_should_return_true_cause_key_doesnt_exists_yet() throws Exception {
        String apiKeyToCreate = "apikey-i-want-to-create";
        String apiId = "my-api-id";
        String applicationId = "my-application-id";

        SubscriptionQuery subscriptionQuery = new SubscriptionQuery();
        subscriptionQuery.setApi(apiId);
        subscriptionQuery.setApplication(applicationId);

        when(apiKeyRepository.findByKeyAndEnvironmentId(apiKeyToCreate, ENVIRONMENT_ID)).thenReturn(Collections.emptyList());

        boolean canCreate = apiKeyService.canCreate(
            GraviteeContext.getExecutionContext(),
            apiKeyToCreate,
            apiId,
            io.gravitee.apim.core.subscription.model.SubscriptionReferenceType.API.name(),
            applicationId
        );

        assertTrue(canCreate);
    }

    @Test
    public void canCreate_should_return_true_cause_key_already_exists_for_same_application_on_other_api() throws Exception {
        String apiKeyToCreate = "apikey-i-want-to-create";
        String apiId = "my-api-id";
        String applicationId = "my-application-id";

        SubscriptionEntity subscriptionEntity = new SubscriptionEntity();
        subscriptionEntity.setId("subscription-1");
        subscriptionEntity.setApplication(applicationId);
        subscriptionEntity.setApi("another-api-1");

        ApplicationEntity application = new ApplicationEntity();
        application.setId(applicationId);

        ApiKey existingApiKey = new ApiKey();
        existingApiKey.setSubscriptions(List.of("subscription-1"));
        existingApiKey.setApplication(applicationId);
        existingApiKey.setKey(apiKeyToCreate);

        when(applicationService.findById(eq(GraviteeContext.getExecutionContext()), eq(applicationId))).thenReturn(application);
        when(subscriptionService.findByIdIn(List.of("subscription-1"))).thenReturn(Set.of(subscriptionEntity));
        when(apiKeyRepository.findByKeyAndEnvironmentId(apiKeyToCreate, ENVIRONMENT_ID)).thenReturn(List.of(existingApiKey));

        boolean canCreate = apiKeyService.canCreate(
            GraviteeContext.getExecutionContext(),
            apiKeyToCreate,
            apiId,
            io.gravitee.apim.core.subscription.model.SubscriptionReferenceType.API.name(),
            applicationId
        );

        assertTrue(canCreate);
    }

    @Test
    public void canCreate_should_return_false_cause_key_already_exists_for_same_application_on_same_api() throws Exception {
        String apiKeyToCreate = "apikey-i-want-to-create";
        String apiId = "my-api-id";
        String applicationId = "my-application-id";

        ApplicationEntity application = new ApplicationEntity();
        application.setId(applicationId);

        SubscriptionEntity subscriptionEntity = new SubscriptionEntity();
        subscriptionEntity.setId("subscription-1");
        subscriptionEntity.setApplication(applicationId);
        subscriptionEntity.setApi(apiId);

        List<String> subscriptionIds = List.of("subscription-1", "subscription-2");
        Set<SubscriptionEntity> subscriptions = Set.of(subscriptionEntity);

        ApiKey existingApiKey = new ApiKey();
        existingApiKey.setSubscriptions(subscriptionIds);
        existingApiKey.setApplication(applicationId);
        existingApiKey.setKey(apiKeyToCreate);

        when(apiKeyRepository.findByKeyAndEnvironmentId(apiKeyToCreate, ENVIRONMENT_ID)).thenReturn(List.of(existingApiKey));
        when(applicationService.findById(eq(GraviteeContext.getExecutionContext()), eq(applicationId))).thenReturn(application);
        when(subscriptionService.findByIdIn(argThat(subscriptionIds::containsAll))).thenReturn(subscriptions);

        boolean canCreate = apiKeyService.canCreate(
            GraviteeContext.getExecutionContext(),
            apiKeyToCreate,
            apiId,
            io.gravitee.apim.core.subscription.model.SubscriptionReferenceType.API.name(),
            applicationId
        );

        assertFalse(canCreate);
    }

    @Test
    public void canCreate_should_return_true_when_reuse_allowed_and_existing_key_is_revoked() throws Exception {
        String apiKeyToCreate = "apikey-i-want-to-reuse";
        String apiId = "my-api-id";
        String applicationId = "my-application-id";

        ApplicationEntity application = new ApplicationEntity();
        application.setId(applicationId);

        SubscriptionEntity subscriptionEntity = new SubscriptionEntity();
        subscriptionEntity.setId("subscription-1");
        subscriptionEntity.setApplication(applicationId);
        subscriptionEntity.setApi(apiId);

        ApiKey existingApiKey = new ApiKey();
        existingApiKey.setSubscriptions(List.of("subscription-1"));
        existingApiKey.setApplication(applicationId);
        existingApiKey.setKey(apiKeyToCreate);
        existingApiKey.setRevoked(true);

        when(apiKeyRepository.findByKeyAndEnvironmentId(apiKeyToCreate, ENVIRONMENT_ID)).thenReturn(List.of(existingApiKey));
        when(applicationService.findById(eq(GraviteeContext.getExecutionContext()), eq(applicationId))).thenReturn(application);
        when(subscriptionService.findByIdIn(List.of("subscription-1"))).thenReturn(Set.of(subscriptionEntity));
        when(
            parameterService.findAsBoolean(
                eq(GraviteeContext.getExecutionContext()),
                eq(Key.PLAN_SECURITY_APIKEY_CUSTOM_REUSE_ALLOWED),
                eq(ParameterReferenceType.ENVIRONMENT)
            )
        ).thenReturn(true);

        boolean canCreate = apiKeyService.canCreate(
            GraviteeContext.getExecutionContext(),
            apiKeyToCreate,
            apiId,
            io.gravitee.apim.core.subscription.model.SubscriptionReferenceType.API.name(),
            applicationId
        );

        assertTrue(canCreate);
    }

    @Test
    public void shouldRenew_without_triggering_notifier_for_api_product_subscription() throws TechnicalException {
        ApiKey apiKey = new ApiKey();
        apiKey.setId(API_KEY);
        apiKey.setKey("123-456-789");
        apiKey.setCreatedAt(new Date());
        apiKey.setApplication(APPLICATION_ID);
        apiKey.setSubscriptions(List.of(SUBSCRIPTION_ID));

        SubscriptionEntity subscription = new SubscriptionEntity();
        subscription.setId(SUBSCRIPTION_ID);
        subscription.setEndingAt(Date.from(new Date().toInstant().plus(1, ChronoUnit.DAYS)));
        subscription.setPlan(PLAN_ID);
        subscription.setApplication(APPLICATION_ID);
        subscription.setApi("api-123");
        subscription.setStatus(SubscriptionStatus.PAUSED);
        subscription.setReferenceType(SubscriptionReferenceType.API_PRODUCT.name());
        subscription.setReferenceId("product-1");

        ApplicationEntity application = new ApplicationEntity();
        application.setId(APPLICATION_ID);
        application.setApiKeyMode(ApiKeyMode.UNSPECIFIED);

        PlanEntity plan = new PlanEntity();
        plan.setSecurity(PlanSecurityType.API_KEY);

        when(apiKeyGenerator.generate()).thenReturn(API_KEY);
        when(subscriptionService.findById(subscription.getId())).thenReturn(subscription);
        when(subscriptionService.findByIdIn(List.of(SUBSCRIPTION_ID))).thenReturn(Set.of(subscription));
        when(apiKeyRepository.create(any())).thenAnswer(returnsFirstArg());
        when(apiKeyRepository.findBySubscription(SUBSCRIPTION_ID)).thenReturn(Collections.singleton(apiKey));
        when(applicationService.findById(eq(GraviteeContext.getExecutionContext()), eq(APPLICATION_ID))).thenReturn(application);
        when(planSearchService.findById(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(plan);

        apiKeyService.renew(GraviteeContext.getExecutionContext(), subscription);

        verify(apiKeyRepository, times(1)).create(any());
        verify(notifierService, never()).trigger(eq(GraviteeContext.getExecutionContext()), eq(ApiHook.APIKEY_RENEWED), any(), any());
    }

    @Test
    public void canCreate_should_return_false_when_key_exists_for_same_api_product() throws Exception {
        String apiKeyToCreate = "apikey-i-want-to-create";
        String apiProductId = "product-1";
        String applicationId = "my-application-id";

        ApplicationEntity application = new ApplicationEntity();
        application.setId(applicationId);

        SubscriptionEntity subscriptionEntity = new SubscriptionEntity();
        subscriptionEntity.setId("subscription-1");
        subscriptionEntity.setApplication(applicationId);
        subscriptionEntity.setReferenceId(apiProductId);
        subscriptionEntity.setReferenceType(SubscriptionReferenceType.API_PRODUCT.name());

        ApiKey existingApiKey = new ApiKey();
        existingApiKey.setSubscriptions(List.of("subscription-1"));
        existingApiKey.setApplication(applicationId);
        existingApiKey.setKey(apiKeyToCreate);

        when(apiKeyRepository.findByKeyAndEnvironmentId(apiKeyToCreate, ENVIRONMENT_ID)).thenReturn(List.of(existingApiKey));
        when(applicationService.findById(eq(GraviteeContext.getExecutionContext()), eq(applicationId))).thenReturn(application);
        when(subscriptionService.findByIdIn(List.of("subscription-1"))).thenReturn(Set.of(subscriptionEntity));

        boolean canCreate = apiKeyService.canCreate(
            GraviteeContext.getExecutionContext(),
            apiKeyToCreate,
            apiProductId,
            SubscriptionReferenceType.API_PRODUCT.name(),
            applicationId
        );

        assertFalse(canCreate);
    }

    @Test
    public void canCreate_should_return_false_cause_key_already_exists_for_another_application() throws Exception {
        String apiKeyToCreate = "apikey-i-want-to-create";
        String apiId = "api-id";
        String subscriptionId = "subscription";
        String applicationId = "application-id";
        String conflictingApplicationId = "another-app";
        List<String> subscriptionIds = List.of(subscriptionId);

        ApplicationEntity conflictingApplication = new ApplicationEntity();
        conflictingApplication.setId(conflictingApplicationId);

        SubscriptionEntity subscriptionEntity = new SubscriptionEntity();
        subscriptionEntity.setId(subscriptionId);
        subscriptionEntity.setApplication(conflictingApplicationId);
        subscriptionEntity.setApi(apiId);

        ApiKey existingApiKey = new ApiKey();
        existingApiKey.setSubscriptions(List.of(subscriptionId));
        existingApiKey.setApplication(conflictingApplicationId);
        existingApiKey.setKey(apiKeyToCreate);

        when(applicationService.findById(eq(GraviteeContext.getExecutionContext()), eq(conflictingApplicationId))).thenReturn(
            conflictingApplication
        );
        when(subscriptionService.findByIdIn(argThat(subscriptionIds::containsAll))).thenReturn(Set.of(subscriptionEntity));
        when(apiKeyRepository.findByKeyAndEnvironmentId(apiKeyToCreate, ENVIRONMENT_ID)).thenReturn(List.of(existingApiKey));

        boolean canCreate = apiKeyService.canCreate(
            GraviteeContext.getExecutionContext(),
            apiKeyToCreate,
            apiId,
            io.gravitee.apim.core.subscription.model.SubscriptionReferenceType.API.name(),
            applicationId
        );

        assertFalse(canCreate);
    }

    @Test
    public void canCreate_should_throw_TechnicalManagementException_cause_key_search_thrown_exception() throws Exception {
        assertThrows(TechnicalManagementException.class, () -> {
            String apiKeyToCreate = "apikey-i-want-to-create";
            String apiId = "my-api-id";
            String applicationId = "my-application-id";
            when(apiKeyRepository.findByKeyAndEnvironmentId(apiKeyToCreate, ENVIRONMENT_ID)).thenThrow(TechnicalManagementException.class);
            apiKeyService.canCreate(
                GraviteeContext.getExecutionContext(),
                apiKeyToCreate,
                apiId,
                io.gravitee.apim.core.subscription.model.SubscriptionReferenceType.API.name(),
                applicationId
            );
        });
    }

    @Test
    public void findByKey_should_throw_technicalManagementException_when_exception_thrown() throws TechnicalException {
        assertThrows(TechnicalManagementException.class, () -> {
            when(apiKeyRepository.findByKey("apiKey")).thenThrow(TechnicalException.class);

            apiKeyService.findByKey(GraviteeContext.getExecutionContext(), "apiKey");
        });
    }

    @Test
    public void findByKey_should_convert_to_entities_and_return_list() throws TechnicalException {
        ApiKey apiKey1 = new ApiKey();
        apiKey1.setId("api-key-1-id");
        ApiKey apiKey2 = new ApiKey();
        apiKey2.setId("api-key-2-id");
        when(apiKeyRepository.findByKey("apiKey")).thenReturn(List.of(apiKey1, apiKey2));

        List<ApiKeyEntity> apiKeyEntities = apiKeyService.findByKey(GraviteeContext.getExecutionContext(), "apiKey");

        assertEquals(2, apiKeyEntities.size());
        assertEquals("api-key-1-id", apiKeyEntities.get(0).getId());
        assertEquals("api-key-2-id", apiKeyEntities.get(1).getId());
    }

    @Test
    public void findById_should_throw_technicalManagementException_when_exception_thrown() throws TechnicalException {
        assertThrows(TechnicalManagementException.class, () -> {
            when(apiKeyRepository.findById("apiKey")).thenThrow(TechnicalException.class);

            apiKeyService.findById(GraviteeContext.getExecutionContext(), "apiKey");
        });
    }

    @Test
    public void findById_should_throw_ApiKeyNotFoundException_when_not_found() throws TechnicalException {
        assertThrows(ApiKeyNotFoundException.class, () -> {
            when(apiKeyRepository.findById("apiKey")).thenReturn(Optional.empty());

            apiKeyService.findById(GraviteeContext.getExecutionContext(), "apiKey");
        });
    }

    @Test
    public void findById_should_convert_to_entity_and_return() throws TechnicalException {
        ApiKey apiKey1 = new ApiKey();
        apiKey1.setId("api-key-1-id");
        when(apiKeyRepository.findById("apiKey")).thenReturn(Optional.of(apiKey1));

        ApiKeyEntity apiKeyEntity = apiKeyService.findById(GraviteeContext.getExecutionContext(), "apiKey");

        assertEquals("api-key-1-id", apiKeyEntity.getId());
    }

    @Test
    public void findByKeyAndApi_should_throw_technicalManagementException_when_exception_thrown() throws TechnicalException {
        assertThrows(TechnicalManagementException.class, () -> {
            when(apiKeyRepository.findByKeyAndApi("apiKey", "apiId")).thenThrow(TechnicalException.class);

            apiKeyService.findByKeyAndApi(GraviteeContext.getExecutionContext(), "apiKey", "apiId");
        });
    }

    @Test
    public void findByKeyAndApi_should_throw_apiKeyNotFoundException_when_not_found() throws TechnicalException {
        assertThrows(ApiKeyNotFoundException.class, () -> {
            when(apiKeyRepository.findByKeyAndApi("apiKey", "apiId")).thenReturn(Optional.empty());

            apiKeyService.findByKeyAndApi(GraviteeContext.getExecutionContext(), "apiKey", "apiId");
        });
    }

    @Test
    public void findByKeyAndApi_should_convert_found_api_to_entity_and_return_it() throws TechnicalException {
        ApiKey apiKey = new ApiKey();
        apiKey.setId("api-key-1-id");
        when(apiKeyRepository.findByKeyAndApi("apiKey", "apiId")).thenReturn(Optional.of(apiKey));

        ApiKeyEntity apiKeyEntity = apiKeyService.findByKeyAndApi(GraviteeContext.getExecutionContext(), "apiKey", "apiId");
        assertNotNull(apiKeyEntity);
        assertEquals("api-key-1-id", apiKeyEntity.getId());
    }

    @Test
    public void findByKeyAndApi_should_hash_key() throws TechnicalException {
        ApiKey apiKey = new ApiKey();
        apiKey.setId("api-key-1-id");
        apiKey.setKey("not-hashed");
        when(apiKeyRepository.findByKeyAndApi("apiKey", "apiId")).thenReturn(Optional.of(apiKey));

        ApiKeyEntity apiKeyEntity = apiKeyService.findByKeyAndApi(GraviteeContext.getExecutionContext(), "apiKey", "apiId");
        assertNotNull(apiKeyEntity);
        assertEquals("api-key-1-id", apiKeyEntity.getId());
        assertEquals("not-hashed", apiKeyEntity.getKey());
        assertEquals("803cd1142626848853291b8b5e894041", apiKeyEntity.getHash());
    }

    @Test
    public void renew_for_application_should_throw_exception_if_not_shared_apikey_mode() {
        assertThrows(InvalidApplicationApiKeyModeException.class, () -> {
            ApplicationEntity application = new ApplicationEntity();
            application.setApiKeyMode(ApiKeyMode.UNSPECIFIED);

            apiKeyService.renew(GraviteeContext.getExecutionContext(), application);
        });
    }

    @Test
    public void renew_for_application_should_expire_previous_keys() throws TechnicalException {
        ApplicationEntity application = new ApplicationEntity();
        application.setId("my-test-app");
        application.setApiKeyMode(ApiKeyMode.SHARED);

        ApiKey newApiKey = buildTestApiKey("apiKey-X");
        List<ApiKey> allApiKeys = List.of(buildTestApiKey("apiKey-2"), newApiKey, buildTestApiKey("apiKey-3"), buildTestApiKey("apiKey-4"));
        when(apiKeyRepository.findByApplication("my-test-app")).thenReturn(allApiKeys);
        when(apiKeyRepository.create(any())).thenReturn(newApiKey);

        apiKeyService.renew(GraviteeContext.getExecutionContext(), application);

        verify(apiKeyRepository, times(1)).create(argThat(apiKey -> ENVIRONMENT_ID.equals(apiKey.getEnvironmentId())));

        // 3 old keys have been expired, but not the new one
        verify(apiKeyRepository, times(1)).update(argThat(apiKey -> apiKey.getId().equals("apiKey-2") && apiKey.getExpireAt() != null));
        verify(apiKeyRepository, times(1)).update(argThat(apiKey -> apiKey.getId().equals("apiKey-3") && apiKey.getExpireAt() != null));
        verify(apiKeyRepository, times(1)).update(argThat(apiKey -> apiKey.getId().equals("apiKey-4") && apiKey.getExpireAt() != null));
        verify(apiKeyRepository, never()).update(argThat(apiKey -> apiKey.getId().equals("apiKey-X") && apiKey.getExpireAt() != null));
    }

    @Test
    public void renew_for_application_should_copy_previous_keys_subscriptions() throws TechnicalException {
        ApplicationEntity application = new ApplicationEntity();
        application.setId("my-test-app");
        application.setApiKeyMode(ApiKeyMode.SHARED);

        ApiKey newApiKey = buildTestApiKey("apiKey-X");
        ApiKey oldApiKey2 = buildTestApiKey("apiKey-2");
        ApiKey oldApiKey4 = buildTestApiKey("apiKey-4");
        List<ApiKey> allApiKeys = List.of(oldApiKey2, newApiKey, buildTestApiKey("apiKey-3"), oldApiKey4);
        when(apiKeyRepository.findByApplication("my-test-app")).thenReturn(allApiKeys);
        when(apiKeyRepository.create(any())).thenReturn(newApiKey);
        when(applicationService.findById(any(), any())).thenReturn(application);

        oldApiKey2.setSubscriptions(List.of("sub1", "sub2"));
        oldApiKey4.setSubscriptions(List.of("sub3"));

        apiKeyService.renew(GraviteeContext.getExecutionContext(), application);

        // the 3 subscriptions of the expired keys have been linked to the new key, atomically
        verify(apiKeyRepository, times(1)).addSubscriptions(
            eq("apiKey-X"),
            argThat(subscriptions -> subscriptions.containsAll(List.of("sub1", "sub2", "sub3")))
        );
        verify(apiKeyRepository, never()).update(argThat(apiKey -> apiKey.getId().equals("apiKey-X")));
    }

    @Test
    public void renew_for_application_with_blank_value_generates_a_random_key() throws TechnicalException {
        ApplicationEntity application = sharedApplication();
        when(apiKeyGenerator.generate()).thenReturn("random-key");
        when(apiKeyRepository.findByApplication(application.getId())).thenReturn(List.of());
        when(apiKeyRepository.create(any())).thenAnswer(returnsFirstArg());

        apiKeyService.renew(GraviteeContext.getExecutionContext(), application, "   ");

        verify(apiKeyRepository).create(argThat(apiKey -> "random-key".equals(apiKey.getKey())));
        verify(apiKeyRepository, never()).findByKeyAndEnvironmentId(anyString(), anyString());
    }

    @Test
    public void renew_for_application_rejects_a_custom_value_when_custom_keys_are_disabled() throws TechnicalException {
        ApplicationEntity application = sharedApplication();

        assertThrows(CustomApiKeyNotAllowedException.class, () ->
            apiKeyService.renew(GraviteeContext.getExecutionContext(), application, "custom-key-1")
        );
        verifyNoInteractions(apiKeyRepository);
    }

    @Test
    public void renew_for_application_rejects_a_custom_value_with_a_bad_format() throws TechnicalException {
        ApplicationEntity application = sharedApplication();
        allowCustomApiKeys();

        assertThrows(InvalidDataException.class, () -> apiKeyService.renew(GraviteeContext.getExecutionContext(), application, "short"));
        assertThrows(InvalidDataException.class, () ->
            apiKeyService.renew(GraviteeContext.getExecutionContext(), application, "bad#key!!")
        );
        verifyNoInteractions(apiKeyRepository);
    }

    @Test
    public void renew_for_application_with_a_new_value_creates_one_key_and_keeps_the_previous_for_two_hours() throws TechnicalException {
        ApplicationEntity application = sharedApplication();
        allowCustomApiKeys();
        ApiKey current = buildTestApiKey("current-key");
        current.setKey("current-key1");
        current.setApplication(application.getId());
        current.setSubscriptions(List.of("sub1"));
        when(apiKeyRepository.findByKeyAndEnvironmentId(eq("custom-key-1"), anyString())).thenReturn(List.of());
        when(apiKeyRepository.findByApplication(application.getId())).thenReturn(List.of(current));
        when(apiKeyRepository.create(any())).thenAnswer(returnsFirstArg());
        when(apiKeyRepository.update(any())).thenAnswer(returnsFirstArg());

        Date before = new Date();
        apiKeyService.renew(GraviteeContext.getExecutionContext(), application, "custom-key-1");

        verify(apiKeyRepository).create(argThat(apiKey -> "custom-key-1".equals(apiKey.getKey()) && apiKey.getExpireAt() == null));
        ArgumentCaptor<ApiKey> expired = ArgumentCaptor.forClass(ApiKey.class);
        verify(apiKeyRepository).update(expired.capture());
        assertEquals("current-key", expired.getValue().getId());
        assertNotNull(expired.getValue().getExpireAt());
        assertTrue(expired.getValue().getExpireAt().after(new Date(before.getTime() + 90 * 60 * 1000)));
    }

    @Test
    public void renew_for_application_restores_a_revoked_value_and_expires_the_current_key_in_two_hours() throws TechnicalException {
        ApplicationEntity application = sharedApplication();
        allowCustomApiKeys();
        ApiKey current = buildTestApiKey("current-key");
        current.setKey("current-key1");
        current.setApplication(application.getId());
        current.setSubscriptions(List.of("sub1", "sub2"));
        ApiKey revoked = buildTestApiKey("revoked-key");
        revoked.setKey("apigee-old-1");
        revoked.setApplication(application.getId());
        revoked.setRevoked(true);
        revoked.setRevokedAt(new Date());
        revoked.setCreatedAt(Date.from(Instant.parse("2020-01-01T00:00:00Z")));
        revoked.setSubscriptions(List.of("sub1"));
        when(apiKeyRepository.findByKeyAndEnvironmentId(eq("apigee-old-1"), anyString())).thenReturn(List.of(revoked));
        when(apiKeyRepository.findByApplication(application.getId())).thenReturn(List.of(current, revoked));
        when(apiKeyRepository.update(any())).thenAnswer(returnsFirstArg());

        Date before = new Date();
        apiKeyService.renew(GraviteeContext.getExecutionContext(), application, "apigee-old-1");

        verify(apiKeyRepository, never()).create(any());
        ArgumentCaptor<ApiKey> updated = ArgumentCaptor.forClass(ApiKey.class);
        verify(apiKeyRepository, times(2)).update(updated.capture());
        ApiKey restored = updated
            .getAllValues()
            .stream()
            .filter(apiKey -> "revoked-key".equals(apiKey.getId()))
            .findFirst()
            .orElseThrow();
        assertFalse(restored.isRevoked());
        assertNull(restored.getRevokedAt());
        assertNull(restored.getExpireAt());
        ApiKey expired = updated
            .getAllValues()
            .stream()
            .filter(apiKey -> "current-key".equals(apiKey.getId()))
            .findFirst()
            .orElseThrow();
        assertTrue(expired.getExpireAt().after(new Date(before.getTime() + 90 * 60 * 1000)));
        verify(apiKeyRepository).addSubscriptions(eq("revoked-key"), argThat(subscriptions -> subscriptions.contains("sub2")));
    }

    @Test
    public void renew_for_application_does_not_publish_a_revoked_duplicate_of_the_restored_value() throws TechnicalException {
        ApplicationEntity application = sharedApplication();
        allowCustomApiKeys();
        ApiKey current = buildTestApiKey("current-key");
        current.setKey("current-key1");
        current.setApplication(application.getId());
        current.setSubscriptions(List.of("sub1"));
        ApiKey restored = buildTestApiKey("restored-key");
        restored.setKey("apigee-old-1");
        restored.setApplication(application.getId());
        restored.setRevoked(true);
        restored.setUpdatedAt(new Date());
        restored.setSubscriptions(List.of("sub1"));
        ApiKey duplicate = buildTestApiKey("duplicate-key");
        duplicate.setKey("apigee-old-1");
        duplicate.setApplication(application.getId());
        duplicate.setRevoked(true);
        duplicate.setUpdatedAt(Date.from(Instant.parse("2020-01-01T00:00:00Z")));
        duplicate.setSubscriptions(List.of("old-sub"));
        when(apiKeyRepository.findByKeyAndEnvironmentId(eq("apigee-old-1"), anyString())).thenReturn(List.of(restored, duplicate));
        when(apiKeyRepository.findByApplication(application.getId())).thenReturn(List.of(current, restored, duplicate));
        when(apiKeyRepository.update(any())).thenAnswer(returnsFirstArg());

        apiKeyService.renew(GraviteeContext.getExecutionContext(), application, "apigee-old-1");

        verify(apiKeyRepository, never()).update(argThat(apiKey -> "duplicate-key".equals(apiKey.getId())));
        verify(apiKeyRepository, never()).create(any());
    }

    @Test
    public void renew_for_application_restores_the_previous_key_during_the_two_hour_window() throws TechnicalException {
        ApplicationEntity application = sharedApplication();
        allowCustomApiKeys();
        ApiKey current = buildTestApiKey("current-key");
        current.setKey("current-key1");
        current.setApplication(application.getId());
        current.setSubscriptions(List.of("sub1", "sub2"));
        ApiKey previous = buildTestApiKey("previous-key");
        previous.setKey("previous-key");
        previous.setApplication(application.getId());
        previous.setCreatedAt(Date.from(Instant.parse("2020-01-01T00:00:00Z")));
        previous.setExpireAt(Date.from(Instant.now().plus(30, ChronoUnit.MINUTES)));
        previous.setSubscriptions(List.of("sub1"));
        when(apiKeyRepository.findByKeyAndEnvironmentId(eq("previous-key"), anyString())).thenReturn(List.of(previous));
        when(apiKeyRepository.findByApplication(application.getId())).thenReturn(List.of(current, previous));
        when(apiKeyRepository.update(any())).thenAnswer(returnsFirstArg());

        apiKeyService.renew(GraviteeContext.getExecutionContext(), application, "previous-key");

        verify(apiKeyRepository, never()).create(any());
        ArgumentCaptor<ApiKey> updated = ArgumentCaptor.forClass(ApiKey.class);
        verify(apiKeyRepository, times(2)).update(updated.capture());
        ApiKey restored = updated
            .getAllValues()
            .stream()
            .filter(apiKey -> "previous-key".equals(apiKey.getId()))
            .findFirst()
            .orElseThrow();
        assertNull(restored.getExpireAt());
        assertFalse(restored.isRevoked());
        verify(apiKeyRepository).addSubscriptions(eq("previous-key"), argThat(subscriptions -> subscriptions.contains("sub2")));
    }

    @Test
    public void renew_for_application_rejects_the_current_value_and_a_value_owned_by_another_application() throws TechnicalException {
        ApplicationEntity application = sharedApplication();
        allowCustomApiKeys();
        ApiKey current = buildTestApiKey("current-key");
        current.setKey("current-key1");
        current.setApplication(application.getId());
        when(apiKeyRepository.findByKeyAndEnvironmentId(eq("current-key1"), anyString())).thenReturn(List.of(current));
        when(apiKeyRepository.findByApplication(application.getId())).thenReturn(List.of(current));

        ApiKeyCannotBeUsedException currentValue = assertThrows(ApiKeyCannotBeUsedException.class, () ->
            apiKeyService.renew(GraviteeContext.getExecutionContext(), application, "current-key1")
        );

        ApiKey other = buildTestApiKey("other-key");
        other.setKey("other-app-key");
        other.setApplication("other-application");
        other.setRevoked(true);
        when(apiKeyRepository.findByKeyAndEnvironmentId(eq("other-app-key"), anyString())).thenReturn(List.of(other));
        ApiKeyCannotBeUsedException otherApplication = assertThrows(ApiKeyCannotBeUsedException.class, () ->
            apiKeyService.renew(GraviteeContext.getExecutionContext(), application, "other-app-key")
        );

        assertEquals(currentValue.getMessage(), otherApplication.getMessage());
        assertEquals(currentValue.getTechnicalCode(), otherApplication.getTechnicalCode());
        verify(apiKeyRepository, never()).create(any());
        verify(apiKeyRepository, never()).update(any());
    }

    @Test
    public void generate_for_shared_application_with_only_revoked_keys_creates_a_new_key_and_leaves_the_revoked_row()
        throws TechnicalException {
        ApplicationEntity application = new ApplicationEntity();
        application.setId(APPLICATION_ID);
        application.setApiKeyMode(ApiKeyMode.SHARED);
        when(applicationService.findById(eq(GraviteeContext.getExecutionContext()), eq(APPLICATION_ID))).thenReturn(application);
        when(subscriptionService.findByIdIn(any())).thenReturn(Set.of());
        when(apiKeyGenerator.generate()).thenReturn("random-key");

        ApiKey revoked = buildTestApiKey("revoked-key");
        revoked.setKey("apigee-old-1");
        revoked.setRevoked(true);
        revoked.setApplication(APPLICATION_ID);
        revoked.setSubscriptions(List.of("old-sub"));
        when(apiKeyRepository.findByApplication(APPLICATION_ID)).thenReturn(List.of(revoked));
        when(apiKeyRepository.create(any())).thenAnswer(returnsFirstArg());

        SubscriptionEntity newSubscription = new SubscriptionEntity();
        newSubscription.setId("new-sub");
        newSubscription.setApplication(APPLICATION_ID);

        ApiKeyEntity created = apiKeyService.generate(GraviteeContext.getExecutionContext(), application, newSubscription, "apigee-old-1");

        assertEquals("random-key", created.getKey());
        assertEquals(replacementSharedKeyId(APPLICATION_ID, "revoked-key"), created.getId());
        assertNull(created.getExpireAt());
        verify(apiKeyRepository).create(
            argThat(
                apiKey ->
                    "random-key".equals(apiKey.getKey()) &&
                    apiKey.getExpireAt() == null &&
                    apiKey.getSubscriptions().containsAll(List.of("old-sub", "new-sub"))
            )
        );
        verify(apiKeyRepository, never()).update(any());
        verify(apiKeyRepository, never()).addSubscription(anyString(), anyString());
        assertTrue(revoked.isRevoked());
        assertEquals(List.of("old-sub"), revoked.getSubscriptions());
    }

    @Test
    public void generate_for_shared_application_reuses_the_key_when_another_request_created_it() throws TechnicalException {
        ApplicationEntity application = new ApplicationEntity();
        application.setId(APPLICATION_ID);
        application.setApiKeyMode(ApiKeyMode.SHARED);
        when(applicationService.findById(eq(GraviteeContext.getExecutionContext()), eq(APPLICATION_ID))).thenReturn(application);
        when(subscriptionService.findByIdIn(any())).thenReturn(Set.of());

        ApiKey revoked = buildTestApiKey("revoked-key");
        revoked.setKey("apigee-old-1");
        revoked.setRevoked(true);
        revoked.setApplication(APPLICATION_ID);
        revoked.setSubscriptions(List.of("old-sub"));
        when(apiKeyRepository.findByApplication(APPLICATION_ID)).thenReturn(List.of(revoked));
        String replacementId = replacementSharedKeyId(APPLICATION_ID, "revoked-key");
        when(apiKeyRepository.create(any())).thenThrow(new DuplicateKeyException("exists"));
        ApiKey createdByTheOtherRequest = buildTestApiKey(replacementId);
        createdByTheOtherRequest.setKey("other-node-key");
        createdByTheOtherRequest.setApplication(APPLICATION_ID);
        createdByTheOtherRequest.setSubscriptions(new ArrayList<>(List.of("old-sub", "other-sub")));
        when(apiKeyRepository.findById(replacementId)).thenReturn(Optional.of(createdByTheOtherRequest));
        when(apiKeyRepository.addSubscription(eq(replacementId), eq("new-sub"))).thenAnswer(invocation -> {
            createdByTheOtherRequest.getSubscriptions().add("new-sub");
            return Optional.of(createdByTheOtherRequest);
        });

        SubscriptionEntity newSubscription = new SubscriptionEntity();
        newSubscription.setId("new-sub");
        newSubscription.setApplication(APPLICATION_ID);

        ApiKeyEntity created = apiKeyService.generate(GraviteeContext.getExecutionContext(), application, newSubscription, "apigee-old-1");

        assertEquals(replacementId, created.getId());
        assertEquals("other-node-key", created.getKey());
        verify(apiKeyRepository).addSubscription(replacementId, "new-sub");
        verify(apiKeyRepository, never()).update(any());
        assertTrue(revoked.isRevoked());
        assertEquals(List.of("old-sub"), revoked.getSubscriptions());
    }

    @Test
    public void generate_for_shared_application_creates_a_new_key_when_the_matching_id_is_expired() throws TechnicalException {
        ApplicationEntity application = new ApplicationEntity();
        application.setId(APPLICATION_ID);
        application.setApiKeyMode(ApiKeyMode.SHARED);
        when(applicationService.findById(eq(GraviteeContext.getExecutionContext()), eq(APPLICATION_ID))).thenReturn(application);
        when(subscriptionService.findByIdIn(any())).thenReturn(Set.of());
        when(apiKeyGenerator.generate()).thenReturn("fresh-key");

        ApiKey revoked = buildTestApiKey("revoked-key");
        revoked.setKey("apigee-old-1");
        revoked.setRevoked(true);
        revoked.setRevokedAt(new Date(System.currentTimeMillis() - 3_600_000));
        revoked.setApplication(APPLICATION_ID);
        revoked.setSubscriptions(List.of("old-sub"));
        ApiKey expiredReplacement = buildTestApiKey(replacementSharedKeyId(APPLICATION_ID, "revoked-key"));
        expiredReplacement.setKey("expired-replacement");
        expiredReplacement.setApplication(APPLICATION_ID);
        expiredReplacement.setExpireAt(new Date(System.currentTimeMillis() - 60_000));
        expiredReplacement.setSubscriptions(List.of("old-sub"));
        when(apiKeyRepository.findByApplication(APPLICATION_ID)).thenReturn(List.of(revoked, expiredReplacement));
        when(apiKeyRepository.create(any())).thenAnswer(returnsFirstArg());

        SubscriptionEntity newSubscription = new SubscriptionEntity();
        newSubscription.setId("new-sub");
        newSubscription.setApplication(APPLICATION_ID);

        ApiKeyEntity created = apiKeyService.generate(GraviteeContext.getExecutionContext(), application, newSubscription, "apigee-old-1");

        assertNotEquals(expiredReplacement.getId(), created.getId());
        assertEquals("fresh-key", created.getKey());
        assertNull(created.getExpireAt());
        verify(apiKeyRepository, never()).addSubscription(anyString(), anyString());
        verify(apiKeyRepository, never()).update(any());
        assertEquals(List.of("old-sub"), expiredReplacement.getSubscriptions());
        assertTrue(revoked.isRevoked());
        assertEquals(List.of("old-sub"), revoked.getSubscriptions());
    }

    private static String replacementSharedKeyId(String applicationId, String anchorKeyId) {
        return UUID.nameUUIDFromBytes(
            ("shared-api-key-replacement:" + applicationId + ":" + anchorKeyId).getBytes(StandardCharsets.UTF_8)
        ).toString();
    }

    @Test
    public void should_not_duplicate_subscription_and_update_updatedAt_when_adding_existing_subscription() throws TechnicalException {
        ApiKey existingApiKey = new ApiKey();
        existingApiKey.setId("id-of-apikey-2");
        existingApiKey.setKey("dummy-key");

        Date originalUpdatedAt = new Date();
        existingApiKey.setUpdatedAt(originalUpdatedAt);
        existingApiKey.setSubscriptions(new ArrayList<>(Arrays.asList("subscription2", "subscriptionX")));

        ApiKey updatedApiKey = new ApiKey();
        updatedApiKey.setId("id-of-apikey-2");
        updatedApiKey.setKey("dummy-key");

        Date newUpdatedAt = new Date(originalUpdatedAt.getTime() + 1000);
        updatedApiKey.setUpdatedAt(newUpdatedAt);
        updatedApiKey.setSubscriptions(new ArrayList<>(Arrays.asList("subscription2", "subscriptionX")));

        when(apiKeyRepository.findById("id-of-apikey-2")).thenReturn(Optional.of(existingApiKey));
        when(apiKeyRepository.addSubscription("id-of-apikey-2", "subscription2")).thenReturn(Optional.of(updatedApiKey));

        Optional<ApiKey> apiKeyOpt = apiKeyRepository.findById("id-of-apikey-2");
        assertTrue(apiKeyOpt.isPresent(), "API key should exist");
        ApiKey apiKey = apiKeyOpt.get();
        List<String> initialSubscriptions = apiKey.getSubscriptions();
        assertEquals(2, initialSubscriptions.size(), "Initial subscriptions count should be 2");

        Optional<ApiKey> resultOpt = apiKeyRepository.addSubscription("id-of-apikey-2", "subscription2");
        assertTrue(resultOpt.isPresent(), "Updated API key should be returned");
        ApiKey resultApiKey = resultOpt.get();
        List<String> updatedSubscriptions = resultApiKey.getSubscriptions();

        long count = updatedSubscriptions
            .stream()
            .filter(s -> s.equals("subscription2"))
            .count();
        assertEquals(1, count, "Subscription 'subscription2' should appear only once");

        assertEquals(2, updatedSubscriptions.size(), "Subscription count should remain unchanged");

        assertTrue(resultApiKey.getUpdatedAt().after(existingApiKey.getUpdatedAt()), "updatedAt should be updated to a later time");
    }

    @Test
    public void shouldIncludeExpirationDateInNotificationParamsForApiProductSubscriptionWithFutureExpiry() throws TechnicalException {
        String apiProductId = "my-api-product";
        Date futureExpiry = Date.from(Instant.now().plus(1, ChronoUnit.DAYS));

        ApiKey existingApiKey = new ApiKey();
        existingApiKey.setApplication(APPLICATION_ID);
        existingApiKey.setSubscriptions(List.of(SUBSCRIPTION_ID));
        when(apiKeyRepository.findById("api-key-id")).thenReturn(Optional.of(existingApiKey));

        SubscriptionEntity apiProductSubscription = new SubscriptionEntity();
        apiProductSubscription.setId(SUBSCRIPTION_ID);
        apiProductSubscription.setPlan(PLAN_ID);
        apiProductSubscription.setReferenceType(SubscriptionReferenceType.API_PRODUCT.name());
        apiProductSubscription.setReferenceId(apiProductId);

        ApiKeyEntity apiKeyEntity = new ApiKeyEntity();
        apiKeyEntity.setId("api-key-id");
        apiKeyEntity.setKey("test-key");
        apiKeyEntity.setExpireAt(futureExpiry);
        apiKeyEntity.setApplication(application);
        apiKeyEntity.setSubscriptions(Set.of(apiProductSubscription));

        when(subscriptionService.findById(any())).thenReturn(apiProductSubscription);
        when(applicationService.findById(eq(GraviteeContext.getExecutionContext()), eq(APPLICATION_ID))).thenReturn(application);
        when(subscriptionService.findByIdIn(any())).thenReturn(Set.of(apiProductSubscription));

        GenericPlanEntity mockedPlan = mock(GenericPlanEntity.class);
        when(planSearchService.findById(eq(GraviteeContext.getExecutionContext()), any())).thenReturn(mockedPlan);

        ApiProduct apiProduct = new ApiProduct();
        apiProduct.setId(apiProductId);
        apiProduct.setName("My API Product");
        when(apiProductsRepository.findById(apiProductId)).thenReturn(Optional.of(apiProduct));

        apiKeyService.update(GraviteeContext.getExecutionContext(), apiKeyEntity);

        ArgumentCaptor<Map> paramsCaptor = ArgumentCaptor.forClass(Map.class);
        verify(notifierService).trigger(
            eq(GraviteeContext.getExecutionContext()),
            eq(ApiProductHook.APIKEY_EXPIRED),
            eq(apiProductId),
            paramsCaptor.capture()
        );
        assertTrue(
            paramsCaptor.getValue().containsKey(NotificationParamsBuilder.PARAM_EXPIRATION_DATE),
            "expirationDate must be present so template renders 'will expire on <date>'"
        );
        assertEquals(futureExpiry, paramsCaptor.getValue().get(NotificationParamsBuilder.PARAM_EXPIRATION_DATE));
    }

    /**
     * When an API key whose expiry is already in the past is updated, 'expirationDate' must NOT
     * be present in the notification params. The template should render "has expired" in that case.
     */
    @Test
    public void shouldNotIncludeExpirationDateInNotificationParamsForApiProductSubscriptionWhenKeyAlreadyExpired()
        throws TechnicalException {
        String apiProductId = "my-api-product";
        Date pastExpiry = Date.from(Instant.now().minus(1, ChronoUnit.HOURS));

        ApiKey existingApiKey = new ApiKey();
        existingApiKey.setApplication(APPLICATION_ID);
        existingApiKey.setSubscriptions(List.of(SUBSCRIPTION_ID));
        when(apiKeyRepository.findById("api-key-id")).thenReturn(Optional.of(existingApiKey));

        SubscriptionEntity apiProductSubscription = new SubscriptionEntity();
        apiProductSubscription.setId(SUBSCRIPTION_ID);
        apiProductSubscription.setPlan(PLAN_ID);
        apiProductSubscription.setReferenceType(SubscriptionReferenceType.API_PRODUCT.name());
        apiProductSubscription.setReferenceId(apiProductId);

        ApiKeyEntity apiKeyEntity = new ApiKeyEntity();
        apiKeyEntity.setId("api-key-id");
        apiKeyEntity.setKey("test-key");
        apiKeyEntity.setExpireAt(pastExpiry);
        apiKeyEntity.setApplication(application);
        apiKeyEntity.setSubscriptions(Set.of(apiProductSubscription));

        when(subscriptionService.findById(any())).thenReturn(apiProductSubscription);
        when(applicationService.findById(eq(GraviteeContext.getExecutionContext()), eq(APPLICATION_ID))).thenReturn(application);
        when(subscriptionService.findByIdIn(any())).thenReturn(Set.of(apiProductSubscription));

        GenericPlanEntity mockedPlan = mock(GenericPlanEntity.class);
        when(planSearchService.findById(eq(GraviteeContext.getExecutionContext()), any())).thenReturn(mockedPlan);

        ApiProduct apiProduct = new ApiProduct();
        apiProduct.setId(apiProductId);
        apiProduct.setName("My API Product");
        when(apiProductsRepository.findById(apiProductId)).thenReturn(Optional.of(apiProduct));

        apiKeyService.update(GraviteeContext.getExecutionContext(), apiKeyEntity);

        ArgumentCaptor<Map> paramsCaptor = ArgumentCaptor.forClass(Map.class);
        verify(notifierService).trigger(
            eq(GraviteeContext.getExecutionContext()),
            eq(ApiProductHook.APIKEY_EXPIRED),
            eq(apiProductId),
            paramsCaptor.capture()
        );
        assertFalse(
            paramsCaptor.getValue().containsKey(NotificationParamsBuilder.PARAM_EXPIRATION_DATE),
            "expirationDate must be absent so template renders 'has expired'"
        );
    }

    /**
     * When the API product referenced by the subscription cannot be found in the repository,
     * no notification should be sent.
     */
    @Test
    public void shouldNotTriggerNotificationForApiProductSubscriptionWhenApiProductNotFound() throws TechnicalException {
        String apiProductId = "non-existent-product";
        Date futureExpiry = Date.from(Instant.now().plus(1, ChronoUnit.DAYS));

        ApiKey existingApiKey = new ApiKey();
        existingApiKey.setApplication(APPLICATION_ID);
        existingApiKey.setSubscriptions(List.of(SUBSCRIPTION_ID));
        when(apiKeyRepository.findById("api-key-id")).thenReturn(Optional.of(existingApiKey));

        SubscriptionEntity apiProductSubscription = new SubscriptionEntity();
        apiProductSubscription.setId(SUBSCRIPTION_ID);
        apiProductSubscription.setPlan(PLAN_ID);
        apiProductSubscription.setReferenceType(SubscriptionReferenceType.API_PRODUCT.name());
        apiProductSubscription.setReferenceId(apiProductId);

        ApiKeyEntity apiKeyEntity = new ApiKeyEntity();
        apiKeyEntity.setId("api-key-id");
        apiKeyEntity.setKey("test-key");
        apiKeyEntity.setExpireAt(futureExpiry);
        apiKeyEntity.setApplication(application);
        apiKeyEntity.setSubscriptions(Set.of(apiProductSubscription));

        when(subscriptionService.findById(any())).thenReturn(apiProductSubscription);
        when(applicationService.findById(eq(GraviteeContext.getExecutionContext()), eq(APPLICATION_ID))).thenReturn(application);
        when(subscriptionService.findByIdIn(any())).thenReturn(Set.of(apiProductSubscription));

        GenericPlanEntity mockedPlan = mock(GenericPlanEntity.class);
        when(planSearchService.findById(eq(GraviteeContext.getExecutionContext()), any())).thenReturn(mockedPlan);

        when(apiProductsRepository.findById(apiProductId)).thenReturn(Optional.empty());

        apiKeyService.update(GraviteeContext.getExecutionContext(), apiKeyEntity);

        verify(notifierService, never()).trigger(
            eq(GraviteeContext.getExecutionContext()),
            eq(ApiProductHook.APIKEY_EXPIRED),
            eq(apiProductId),
            any()
        );
    }

    @Test
    public void should_return_the_application_of_an_api_key_with_its_client_id_only() throws TechnicalException {
        ApplicationEntity oauthApplication = new ApplicationEntity();
        oauthApplication.setSettings(
            ApplicationSettings.builder()
                .oauth(OAuthClientSettings.builder().clientId("my-client-id").clientSecret("my-secret").build())
                .build()
        );
        ApiKey storedApiKey = new ApiKey();
        storedApiKey.setApplication(APPLICATION_ID);
        when(apiKeyRepository.findById("api-key-id")).thenReturn(Optional.of(storedApiKey));
        when(applicationService.findById(GraviteeContext.getExecutionContext(), APPLICATION_ID)).thenReturn(oauthApplication);

        ApiKeyEntity found = apiKeyService.findById(GraviteeContext.getExecutionContext(), "api-key-id");

        assertEquals("my-client-id", found.getApplication().getSettings().getOauth().getClientId());
        assertNull(found.getApplication().getSettings().getOauth().getClientSecret());
    }

    /**
     * Neither the key value nor its MD5 hash may reach an audit record: the hash authenticates Native Kafka
     * clients, so it is a usable credential on its own.
     */
    private void assertNoCredentialInAudit(AuditService.AuditLogData auditLogData) {
        for (Object value : new Object[] { auditLogData.getOldValue(), auditLogData.getNewValue() }) {
            if (value instanceof ApiKeyEntity auditedApiKey) {
                assertNull(auditedApiKey.getKey());
                assertNull(auditedApiKey.getHash());
            }
        }
    }

    @Nested
    @DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
    class ConfiguredPreviousKeyExpiry {

        @Test
        void should_expire_previous_keys_two_hours_after_the_renewal_when_the_setting_is_left_at_its_default() throws TechnicalException {
            configurePreviousKeyExpiry("PT2H");
            ApiKey previous = subscriptionKey();
            SubscriptionEntity renewable = renewableSubscription(null);

            Instant before = renewalWindowStart();
            apiKeyService.renew(GraviteeContext.getExecutionContext(), renewable);
            Instant after = Instant.now();

            assertOverlapFromRenewal(previous.getExpireAt(), before, after, Duration.ofHours(2));
        }

        @Test
        void should_expire_previous_keys_after_the_configured_duration_on_subscription_renewal() throws TechnicalException {
            configurePreviousKeyExpiry("P14D");
            ApiKey previous = subscriptionKey();
            SubscriptionEntity renewable = renewableSubscription(null);

            Instant before = renewalWindowStart();
            apiKeyService.renew(GraviteeContext.getExecutionContext(), renewable);
            Instant after = Instant.now();

            assertOverlapFromRenewal(previous.getExpireAt(), before, after, Duration.ofDays(14));
        }

        @Test
        void should_still_cap_a_previous_key_that_is_not_shared_at_the_subscription_end() throws TechnicalException {
            configurePreviousKeyExpiry("P14D");
            Date subscriptionEnd = Date.from(Instant.now().plus(1, ChronoUnit.DAYS));
            ApiKey previous = subscriptionKey();
            SubscriptionEntity renewable = renewableSubscription(subscriptionEnd);

            apiKeyService.renew(GraviteeContext.getExecutionContext(), renewable);

            assertEquals(subscriptionEnd, previous.getExpireAt());
        }

        @Test
        void should_push_every_unexpired_previous_key_to_the_same_date_on_shared_application_renewal() throws TechnicalException {
            configurePreviousKeyExpiry("P14D");
            ApplicationEntity sharedApp = new ApplicationEntity();
            sharedApp.setId("my-test-app");
            sharedApp.setApiKeyMode(ApiKeyMode.SHARED);

            ApiKey newApiKey = buildTestApiKey("apiKey-X");
            ApiKey withoutExpiry = buildTestApiKey("apiKey-2");
            ApiKey fromAnEarlierRenewal = buildTestApiKey("apiKey-3");
            fromAnEarlierRenewal.setExpireAt(Date.from(Instant.now().plus(30, ChronoUnit.MINUTES)));
            ApiKey alreadyExpired = buildTestApiKey("apiKey-4");
            Date expiredAt = Date.from(Instant.now().minus(1, ChronoUnit.DAYS));
            alreadyExpired.setExpireAt(expiredAt);

            when(apiKeyRepository.findByApplication("my-test-app")).thenReturn(
                List.of(withoutExpiry, newApiKey, fromAnEarlierRenewal, alreadyExpired)
            );
            when(apiKeyRepository.create(any())).thenReturn(newApiKey);
            when(apiKeyRepository.update(any())).thenAnswer(returnsFirstArg());

            Instant before = renewalWindowStart();
            apiKeyService.renew(GraviteeContext.getExecutionContext(), sharedApp);
            Instant after = Instant.now();

            assertOverlapFromRenewal(withoutExpiry.getExpireAt(), before, after, Duration.ofDays(14));
            assertEquals(withoutExpiry.getExpireAt(), fromAnEarlierRenewal.getExpireAt(), "the whole set moves to one date");
            assertEquals(expiredAt, alreadyExpired.getExpireAt());
            assertNull(newApiKey.getExpireAt());
        }

        @Test
        void should_count_the_configured_duration_from_the_renewal_when_restoring_a_custom_value() throws TechnicalException {
            configurePreviousKeyExpiry("P14D");
            ApplicationEntity sharedApp = sharedApplication();
            allowCustomApiKeys();
            ApiKey current = buildTestApiKey("current-key");
            current.setKey("current-key1");
            current.setApplication(sharedApp.getId());
            current.setSubscriptions(List.of("sub1"));
            ApiKey restored = buildTestApiKey("previous-key");
            restored.setKey("previous-key");
            restored.setApplication(sharedApp.getId());
            restored.setCreatedAt(Date.from(Instant.parse("2020-01-01T00:00:00Z")));
            restored.setExpireAt(Date.from(Instant.now().plus(30, ChronoUnit.MINUTES)));
            restored.setSubscriptions(List.of("sub1"));
            when(apiKeyRepository.findByKeyAndEnvironmentId(eq("previous-key"), anyString())).thenReturn(List.of(restored));
            when(apiKeyRepository.findByApplication(sharedApp.getId())).thenReturn(List.of(current, restored));
            when(apiKeyRepository.update(any())).thenAnswer(returnsFirstArg());

            // The stored expiry is a Date, so the bounds are compared at its millisecond precision.
            Instant before = Instant.now().truncatedTo(ChronoUnit.MILLIS);
            apiKeyService.renew(GraviteeContext.getExecutionContext(), sharedApp, "previous-key");
            Instant after = Instant.now();

            // The restored row was created in 2020; counting from it would leave no overlap at all.
            Instant expiry = current.getExpireAt().toInstant();
            assertFalse(expiry.isBefore(before.plus(Duration.ofDays(14))));
            assertFalse(expiry.isAfter(after.plus(Duration.ofDays(14))));
        }

        @Test
        void should_count_the_configured_duration_from_the_renewal_when_reusing_an_old_key_row() throws TechnicalException {
            configurePreviousKeyExpiry("P14D");
            when(
                parameterService.findAsBoolean(
                    eq(GraviteeContext.getExecutionContext()),
                    eq(Key.PLAN_SECURITY_APIKEY_CUSTOM_REUSE_ALLOWED),
                    eq(ParameterReferenceType.ENVIRONMENT)
                )
            ).thenReturn(true);
            ApiKey previous = subscriptionKey();
            SubscriptionEntity renewable = renewableSubscription(null);
            renewable.setReferenceId(API_ID);
            renewable.setReferenceType("API");

            // The row carrying this custom value was created long ago; reactivating it does not move createdAt.
            ApiKey reusable = new ApiKey();
            reusable.setId("reused-row");
            reusable.setKey(CUSTOM_API_KEY);
            reusable.setApplication(APPLICATION_ID);
            reusable.setSubscriptions(new ArrayList<>(List.of("old-sub")));
            reusable.setCreatedAt(Date.from(Instant.now().minus(60, ChronoUnit.DAYS)));
            reusable.setRevoked(true);
            when(apiKeyRepository.findByKeyAndReferenceIdAndReferenceType(CUSTOM_API_KEY, API_ID, "API")).thenReturn(Optional.of(reusable));

            Instant before = renewalWindowStart();
            apiKeyService.renew(GraviteeContext.getExecutionContext(), renewable, CUSTOM_API_KEY);
            Instant after = Instant.now();

            assertOverlapFromRenewal(previous.getExpireAt(), before, after, Duration.ofDays(14));
        }

        @Test
        void should_not_touch_any_key_when_a_generated_shared_renewal_cannot_parse_the_configured_expiry() throws TechnicalException {
            configurePreviousKeyExpiry("banana");

            assertThrows(DateTimeParseException.class, () ->
                apiKeyService.renew(GraviteeContext.getExecutionContext(), sharedModeApplication())
            );

            assertNoKeyWritten();
        }

        @Test
        void should_not_touch_any_key_when_a_custom_value_restore_cannot_parse_the_configured_expiry() throws TechnicalException {
            configurePreviousKeyExpiry("banana");
            ApplicationEntity sharedApp = sharedModeApplication();
            allowCustomApiKeys();
            ApiKey restorable = buildTestApiKey("previous-row");
            restorable.setKey(CUSTOM_API_KEY);
            restorable.setApplication(sharedApp.getId());
            restorable.setSubscriptions(List.of(SUBSCRIPTION_ID));
            when(apiKeyRepository.findByKeyAndEnvironmentId(eq(CUSTOM_API_KEY), anyString())).thenReturn(List.of(restorable));

            assertThrows(DateTimeParseException.class, () ->
                apiKeyService.renew(GraviteeContext.getExecutionContext(), sharedApp, CUSTOM_API_KEY)
            );

            assertNoKeyWritten();
        }

        @Test
        void should_not_touch_any_key_when_a_subscription_renewal_cannot_parse_the_configured_expiry() throws TechnicalException {
            configurePreviousKeyExpiry("banana");
            SubscriptionEntity subscription = acceptedApiKeySubscription();

            assertThrows(DateTimeParseException.class, () -> apiKeyService.renew(GraviteeContext.getExecutionContext(), subscription));

            assertNoKeyWritten();
        }

        private ApplicationEntity sharedModeApplication() {
            ApplicationEntity sharedApp = new ApplicationEntity();
            sharedApp.setId("my-test-app");
            sharedApp.setApiKeyMode(ApiKeyMode.SHARED);
            return sharedApp;
        }

        private SubscriptionEntity acceptedApiKeySubscription() {
            SubscriptionEntity subscription = new SubscriptionEntity();
            subscription.setId(SUBSCRIPTION_ID);
            subscription.setPlan(PLAN_ID);
            subscription.setApplication(APPLICATION_ID);
            subscription.setApi(API_ID);
            subscription.setStatus(SubscriptionStatus.ACCEPTED);

            PlanEntity apiKeyPlan = new PlanEntity();
            apiKeyPlan.setSecurity(PlanSecurityType.API_KEY);
            when(planSearchService.findById(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(apiKeyPlan);
            return subscription;
        }

        /** The overlap is resolved before anything is written, so no half-renewed key is left behind. */
        private void assertNoKeyWritten() throws TechnicalException {
            verify(apiKeyRepository, never()).create(any());
            verify(apiKeyRepository, never()).update(any());
        }

        private void configurePreviousKeyExpiry(String isoDuration) {
            when(
                parameterService.find(
                    eq(GraviteeContext.getExecutionContext()),
                    eq(Key.PLAN_SECURITY_APIKEY_RENEWAL_PREVIOUS_KEY_EXPIRY),
                    eq(ParameterReferenceType.ENVIRONMENT)
                )
            ).thenReturn(isoDuration);
        }

        private ApiKey subscriptionKey() throws TechnicalException {
            ApiKey previous = new ApiKey();
            previous.setId("previous-key");
            previous.setKey("123-456-789");
            previous.setCreatedAt(new Date());
            previous.setApplication(APPLICATION_ID);
            previous.setSubscriptions(List.of(SUBSCRIPTION_ID));
            when(apiKeyRepository.findBySubscription(SUBSCRIPTION_ID)).thenReturn(Set.of(previous));
            return previous;
        }

        private SubscriptionEntity renewableSubscription(Date endingAt) throws TechnicalException {
            SubscriptionEntity renewable = new SubscriptionEntity();
            renewable.setId(SUBSCRIPTION_ID);
            renewable.setPlan(PLAN_ID);
            renewable.setApplication(APPLICATION_ID);
            renewable.setApi(API_ID);
            renewable.setStatus(SubscriptionStatus.ACCEPTED);
            renewable.setEndingAt(endingAt);

            ApiModel api = new ApiModel();
            api.setId(API_ID);
            PlanEntity apiKeyPlan = new PlanEntity();
            apiKeyPlan.setSecurity(PlanSecurityType.API_KEY);

            when(apiKeyGenerator.generate()).thenReturn(API_KEY);
            when(subscriptionService.findById(SUBSCRIPTION_ID)).thenReturn(renewable);
            when(subscriptionService.findByIdIn(any())).thenReturn(Set.of(renewable));
            when(planSearchService.findById(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(apiKeyPlan);
            when(apiTemplateService.findByIdForTemplates(eq(GraviteeContext.getExecutionContext()), any())).thenReturn(api);
            when(apiKeyRepository.create(any())).thenAnswer(returnsFirstArg());
            when(apiKeyRepository.update(any())).thenAnswer(returnsFirstArg());
            return renewable;
        }

        /** The overlap runs from the renewal, so the expiry is pinned to the window the call ran in. */
        private void assertOverlapFromRenewal(Date expireAt, Instant before, Instant after, Duration overlap) {
            assertNotNull(expireAt, "expected an expiry");
            Instant actual = expireAt.toInstant();
            assertFalse(actual.isBefore(before.plus(overlap)), "expiry " + actual + " is earlier than " + before.plus(overlap));
            assertFalse(actual.isAfter(after.plus(overlap)), "expiry " + actual + " is later than " + after.plus(overlap));
        }

        /** The stored expiry is a Date, so the lower bound is compared at its millisecond precision. */
        private Instant renewalWindowStart() {
            return Instant.now().truncatedTo(ChronoUnit.MILLIS);
        }
    }

    private ApplicationEntity sharedApplication() throws TechnicalException {
        ApplicationEntity application = new ApplicationEntity();
        application.setId("my-test-app");
        application.setApiKeyMode(ApiKeyMode.SHARED);
        when(applicationService.findById(eq(GraviteeContext.getExecutionContext()), eq(application.getId()))).thenReturn(application);
        when(subscriptionService.findByIdIn(any())).thenReturn(Set.of());
        when(apiKeyRepository.addSubscriptions(anyString(), any())).thenAnswer(invocation -> {
            ApiKey linked = new ApiKey();
            linked.setId(invocation.getArgument(0));
            linked.setSubscriptions(new ArrayList<>(invocation.getArgument(1)));
            linked.setUpdatedAt(new Date());
            return Optional.of(linked);
        });
        return application;
    }

    private void allowCustomApiKeys() {
        when(
            parameterService.findAsBoolean(
                eq(GraviteeContext.getExecutionContext()),
                eq(Key.PLAN_SECURITY_APIKEY_CUSTOM_ALLOWED),
                eq(ParameterReferenceType.ENVIRONMENT)
            )
        ).thenReturn(true);
    }

    private ApiKey buildTestApiKey(String id) {
        ApiKey newApiKey = new ApiKey();
        newApiKey.setId(id);
        newApiKey.setCreatedAt(new Date());
        return newApiKey;
    }

    private SubscriptionEntity buildTestSubscription(String id) {
        SubscriptionEntity subscriptionEntity = new SubscriptionEntity();
        subscriptionEntity.setId(id);
        return subscriptionEntity;
    }
}
