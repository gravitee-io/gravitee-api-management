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

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.gravitee.apim.core.notification.model.*;
import io.gravitee.common.http.HttpMethod;
import io.gravitee.definition.model.DefinitionVersion;
import io.gravitee.repository.management.model.GenericNotificationConfig;
import io.gravitee.rest.api.model.*;
import io.gravitee.rest.api.model.v4.api.ApiEntity;
import io.gravitee.rest.api.model.v4.api.GenericApiModel;
import io.gravitee.rest.api.service.notification.ApiHook;
import io.gravitee.rest.api.service.notification.Hook;
import io.gravitee.rest.api.service.notifiers.WebNotifierService;
import io.gravitee.rest.api.service.notifiers.WebhookNotifierPolicy;
import io.gravitee.rest.api.service.notifiers.impl.WebhookNotifierServiceImpl;
import io.gravitee.rest.api.service.spring.ImportConfiguration;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
public class WebhookNotifierServiceImplTest {

    private static final String ORGANIZATION_ID = "DEFAULT";

    @Mock
    private WebNotifierService webNotifierService;

    @Mock
    private ImportConfiguration importConfiguration;

    @InjectMocks
    private WebhookNotifierServiceImpl webhookNotifierService;

    @BeforeEach
    void setUp() {
        useWebhookPolicy(new MockEnvironment().withProperty("notifiers.webhook.whitelist[0]", "http://example.com/webhook"));
        lenient().when(importConfiguration.isAllowImportFromPrivate()).thenReturn(true);
    }

    private void useWebhookPolicy(MockEnvironment environment) {
        ReflectionTestUtils.setField(webhookNotifierService, "webhookNotifierPolicy", new WebhookNotifierPolicy(environment));
    }

    @Test
    public void shouldCallWebNotifierServiceWithCreatedJsonFromParamsWithNotificationData() {
        Hook hook = ApiHook.SUBSCRIPTION_NEW;

        GenericNotificationConfig genericNotificationConfig = new GenericNotificationConfig();
        genericNotificationConfig.setId("123");
        genericNotificationConfig.setName("Default Webhook");
        genericNotificationConfig.setNotifier("default-webhook");
        genericNotificationConfig.setConfig("http://example.com/webhook");

        Map<String, Object> params = new HashMap<>();

        ApiNotificationTemplateData apiNotificationTemplateData = ApiNotificationTemplateData.builder()
            .id("apiNotifId")
            .name("apiNotifName")
            .apiVersion("apiNotifVersion")
            .build();
        params.put("api", apiNotificationTemplateData);

        ApplicationNotificationTemplateData applicationNotificationTemplateData = ApplicationNotificationTemplateData.builder()
            .id("appNotifTempDataId")
            .name("appNotifTempName")
            .build();
        params.put("application", applicationNotificationTemplateData);

        PrimaryOwnerNotificationTemplateData primaryOwnerNotificationTemplateData = PrimaryOwnerNotificationTemplateData.builder()
            .id("primaryId")
            .displayName("displayNamePrimary")
            .build();
        params.put("owner", primaryOwnerNotificationTemplateData);

        PlanNotificationTemplateData planNotificationTemplateData = PlanNotificationTemplateData.builder()
            .id("planNotifId")
            .name("planNotifName")
            .security("API_KEY")
            .build();
        params.put("plan", planNotificationTemplateData);

        SubscriptionNotificationTemplateData subscriptionNotificationTemplateData = SubscriptionNotificationTemplateData.builder()
            .id("subsNotifId")
            .reason("subsNotifReason")
            .status("PENDING")
            .build();
        params.put("subscription", subscriptionNotificationTemplateData);

        webhookNotifierService.trigger(ORGANIZATION_ID, hook, genericNotificationConfig, params);

        // toJson method should make JSON body from params
        String expectedBody =
            "{\"event\":\"SUBSCRIPTION_NEW\",\"scope\":\"API\",\"api\":{\"id\":\"apiNotifId\",\"name\":\"apiNotifName\",\"version\":\"apiNotifVersion\"}," +
            "\"application\":{\"id\":\"appNotifTempDataId\",\"name\":\"appNotifTempName\"}," +
            "\"owner\":{\"id\":\"primaryId\",\"username\":\"displayNamePrimary\"}," +
            "\"plan\":{\"id\":\"planNotifId\",\"name\":\"planNotifName\",\"security\":\"API_KEY\"}," +
            "\"subscription\":{\"id\":\"subsNotifId\",\"status\":\"PENDING\"}}";

        Map<String, String> expectedHeaders = new HashMap<>();
        expectedHeaders.put("X-Gravitee-Event", hook.name());
        expectedHeaders.put("X-Gravitee-Event-Scope", "API");

        verify(webNotifierService).request(
            ORGANIZATION_ID,
            HttpMethod.POST,
            "http://example.com/webhook",
            expectedHeaders,
            expectedBody,
            false
        );
    }

    @Test
    public void shouldCallWebNotifierServiceWithCreatedJsonFromParamsWithEntityData() {
        Hook hook = ApiHook.SUBSCRIPTION_NEW;

        GenericNotificationConfig genericNotificationConfig = new GenericNotificationConfig();
        genericNotificationConfig.setId("123");
        genericNotificationConfig.setName("Default Webhook");
        genericNotificationConfig.setNotifier("default-webhook");
        genericNotificationConfig.setConfig("http://example.com/webhook");

        Map<String, Object> params = new HashMap<>();

        ApiEntity apiEntity = new ApiEntity();
        apiEntity.setId("apiEntityId");
        apiEntity.setName("apiEntityName");
        apiEntity.setApiVersion("apiEntityVersion");
        params.put("api", apiEntity);

        ApplicationEntity applicationEntity = ApplicationEntity.builder().id("appId").name("appName").build();
        params.put("application", applicationEntity);

        PrimaryOwnerEntity primaryOwner = PrimaryOwnerEntity.builder().id("ownerId").displayName("displayName").build();
        params.put("owner", primaryOwner);

        PlanEntity plan = PlanEntity.builder().id("planId").name("planName").security(PlanSecurityType.API_KEY).build();
        params.put("plan", plan);

        SubscriptionEntity subscription = SubscriptionEntity.builder().id("subsId").status(SubscriptionStatus.ACCEPTED).build();
        params.put("subscription", subscription);

        webhookNotifierService.trigger(ORGANIZATION_ID, hook, genericNotificationConfig, params);

        // toJson method should make JSON body from params
        String expectedBody =
            "{\"event\":\"SUBSCRIPTION_NEW\",\"scope\":\"API\"," +
            "\"api\":{\"id\":\"apiEntityId\",\"name\":\"apiEntityName\",\"version\":\"apiEntityVersion\"}," +
            "\"application\":{\"id\":\"appId\",\"name\":\"appName\"}," +
            "\"owner\":{\"id\":\"ownerId\",\"username\":\"displayName\"}," +
            "\"plan\":{\"id\":\"planId\",\"name\":\"planName\",\"security\":\"API_KEY\"}," +
            "\"subscription\":{\"id\":\"subsId\",\"status\":\"ACCEPTED\"}}";

        Map<String, String> expectedHeaders = new HashMap<>();
        expectedHeaders.put("X-Gravitee-Event", hook.name());
        expectedHeaders.put("X-Gravitee-Event-Scope", "API");

        verify(webNotifierService).request(
            ORGANIZATION_ID,
            HttpMethod.POST,
            "http://example.com/webhook",
            expectedHeaders,
            expectedBody,
            false
        );
    }

    @Test
    public void shouldNotSendWebhookOutsideOfTheWhitelist() {
        GenericNotificationConfig genericNotificationConfig = new GenericNotificationConfig();
        genericNotificationConfig.setId("123");
        genericNotificationConfig.setNotifier("default-webhook");
        genericNotificationConfig.setConfig("https://forbidden.example.com/hooks/not-allowed");

        webhookNotifierService.trigger(ORGANIZATION_ID, ApiHook.API_STARTED, genericNotificationConfig, new HashMap<>());

        verify(webNotifierService, never()).request(anyString(), any(), anyString(), any(), anyString(), anyBoolean());
    }

    @ParameterizedTest
    @ValueSource(strings = { "http://127.0.0.1:18083/hooks", "https://invalid-url.not-exist.invalid/hooks" })
    public void shouldNotSendWebhookWhenTheDestinationIsNotAllowed(String url) {
        when(importConfiguration.isAllowImportFromPrivate()).thenReturn(false);
        useWebhookPolicy(new MockEnvironment());

        webhookNotifierService.trigger(ORGANIZATION_ID, ApiHook.API_STARTED, webhook(url), new HashMap<>());

        verify(webNotifierService, never()).request(anyString(), any(), anyString(), any(), anyString(), anyBoolean());
    }

    @Test
    public void shouldNotSendWebhookWhenTheConfigIsMissing() {
        when(importConfiguration.isAllowImportFromPrivate()).thenReturn(false);
        useWebhookPolicy(new MockEnvironment());

        webhookNotifierService.trigger(ORGANIZATION_ID, ApiHook.API_STARTED, webhook(null), new HashMap<>());

        verify(webNotifierService, never()).request(anyString(), any(), anyString(), any(), anyString(), anyBoolean());
    }

    @Test
    public void shouldSendWebhookToAPrivateDestinationWhenPrivateDestinationsAreAllowed() {
        when(importConfiguration.isAllowImportFromPrivate()).thenReturn(true);
        useWebhookPolicy(new MockEnvironment());

        webhookNotifierService.trigger(ORGANIZATION_ID, ApiHook.API_STARTED, webhook("http://127.0.0.1:18083/hooks"), new HashMap<>());

        verify(webNotifierService).request(anyString(), any(), anyString(), any(), anyString(), anyBoolean());
    }

    @Test
    public void shouldSendWebhookToAPrivateDestinationThatMatchesTheWhitelist() {
        when(importConfiguration.isAllowImportFromPrivate()).thenReturn(false);
        useWebhookPolicy(new MockEnvironment().withProperty("notifiers.webhook.whitelist[0]", "http://127.0.0.1:18083"));

        webhookNotifierService.trigger(ORGANIZATION_ID, ApiHook.API_STARTED, webhook("http://127.0.0.1:18083/hooks"), new HashMap<>());

        verify(webNotifierService).request(anyString(), any(), anyString(), any(), anyString(), anyBoolean());
    }

    private static GenericNotificationConfig webhook(String url) {
        GenericNotificationConfig genericNotificationConfig = new GenericNotificationConfig();
        genericNotificationConfig.setId("123");
        genericNotificationConfig.setNotifier("default-webhook");
        genericNotificationConfig.setConfig(url);
        return genericNotificationConfig;
    }

    @Nested
    class WithWebhookNotifiersDisabled {

        @BeforeEach
        void setUp() {
            useWebhookPolicy(new MockEnvironment().withProperty("notifiers.webhook.enabled", "false"));
        }

        @Test
        public void shouldNotSendWebhook() {
            GenericNotificationConfig genericNotificationConfig = new GenericNotificationConfig();
            genericNotificationConfig.setId("123");
            genericNotificationConfig.setNotifier("default-webhook");
            genericNotificationConfig.setConfig("http://example.com/webhook");

            webhookNotifierService.trigger(ORGANIZATION_ID, ApiHook.API_STARTED, genericNotificationConfig, new HashMap<>());

            verify(webNotifierService, never()).request(anyString(), any(), anyString(), any(), anyString(), anyBoolean());
        }
    }
}
