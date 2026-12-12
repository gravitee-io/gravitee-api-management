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

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import io.gravitee.apim.core.notification.model.ApplicationNotificationTemplateData;
import io.gravitee.apim.core.notification.model.ClientCertificateNotificationData;
import io.gravitee.repository.management.api.NotificationTemplateRepository;
import io.gravitee.repository.management.model.GenericNotificationConfig;
import io.gravitee.rest.api.model.notification.NotificationTemplateEntity;
import io.gravitee.rest.api.service.NotifierService;
import io.gravitee.rest.api.service.common.ExecutionContext;
import io.gravitee.rest.api.service.common.GraviteeContext;
import io.gravitee.rest.api.service.notification.ApplicationHook;
import io.gravitee.rest.api.service.notification.HookScope;
import io.gravitee.rest.api.service.notification.NotificationParamsBuilder;
import io.gravitee.rest.api.service.notifiers.WebNotifierService;
import io.gravitee.rest.api.service.notifiers.WebhookNotifierPolicy;
import io.gravitee.rest.api.service.notifiers.impl.WebhookNotifierServiceImpl;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.util.ReflectionTestUtils;

class ApplicationCertificateNotificationTest {

    private static final String ORGANIZATION_ID = "ORG_ID";
    private static final String APPLICATION_ID = "app-1";
    private static final String CSR_PEM = "-----BEGIN CERTIFICATE REQUEST-----\nMIIB\n-----END CERTIFICATE REQUEST-----";
    private static final String CERTIFICATE_PEM = "-----BEGIN CERTIFICATE-----\nMIIB\n-----END CERTIFICATE-----";
    private static final Path TEMPLATES_DIRECTORY = Path.of(
        "../../gravitee-apim-distribution/gravitee-apim-distribution-standalone/gravitee-apim-distribution-standalone-rest-api/src/main/resources/templates"
    );

    private NotificationTemplateServiceImpl templates;

    @BeforeAll
    static void requireDefaultTemplatesDirectory() {
        assertThat(TEMPLATES_DIRECTORY).isDirectory();
    }

    @BeforeEach
    void setUp() throws Exception {
        GraviteeContext.setCurrentOrganization(ORGANIZATION_ID);
        templates = new NotificationTemplateServiceImpl();
        ReflectionTestUtils.setField(templates, "templatesPath", TEMPLATES_DIRECTORY.toString());
        ReflectionTestUtils.setField(templates, "notificationTemplateRepository", mock(NotificationTemplateRepository.class));
        templates.afterPropertiesSet();
    }

    @AfterEach
    void tearDown() {
        GraviteeContext.cleanContext();
    }

    @Test
    void should_render_the_csr_pem_in_the_email() {
        String body = templates.resolveTemplateWithParam(ORGANIZATION_ID, ApplicationHook.CSR_UPLOAD.getTemplate() + ".EMAIL", csrModel());

        assertThat(body).contains("-----BEGIN CERTIFICATE REQUEST-----").contains("App One");
    }

    @Test
    void should_render_the_uploaded_certificate_pem_in_the_email() {
        String body = templates.resolveTemplateWithParam(
            ORGANIZATION_ID,
            ApplicationHook.CERTIFICATE_UPLOADED.getTemplate() + ".EMAIL",
            certificateModel()
        );

        assertThat(body).contains("-----BEGIN CERTIFICATE-----").contains("App One");
    }

    @Test
    void should_render_the_expiry_date_without_the_pem() {
        String body = templates.resolveTemplateWithParam(
            ORGANIZATION_ID,
            ApplicationHook.CERTIFICATE_EXPIRY.getTemplate() + ".EMAIL",
            expiryModel()
        );

        assertThat(body).contains("2026-12-01").contains("client").doesNotContain("BEGIN CERTIFICATE");
    }

    @Test
    void should_load_email_and_portal_templates_for_each_certificate_hook() {
        for (ApplicationHook hook : new ApplicationHook[] {
            ApplicationHook.CSR_UPLOAD,
            ApplicationHook.CERTIFICATE_UPLOADED,
            ApplicationHook.CERTIFICATE_EXPIRY,
        }) {
            Set<NotificationTemplateEntity> loaded = templates.findByHookAndScope(
                ORGANIZATION_ID,
                hook.name(),
                HookScope.APPLICATION.name()
            );

            assertThat(loaded)
                .extracting(NotificationTemplateEntity::getType)
                .containsExactlyInAnyOrder(
                    io.gravitee.rest.api.model.notification.NotificationTemplateType.EMAIL,
                    io.gravitee.rest.api.model.notification.NotificationTemplateType.PORTAL
                );
        }
    }

    @Test
    void should_put_the_csr_pem_in_the_webhook_json() {
        String body = webhookBody(ApplicationHook.CSR_UPLOAD, csrModel());

        assertThat(body).contains("\"event\":\"CSR_UPLOAD\"").contains(CSR_PEM.replace("\n", "\\n")).contains("\"id\":\"app-1\"");
    }

    @Test
    void should_omit_the_pem_from_the_expiry_webhook() {
        String body = webhookBody(ApplicationHook.CERTIFICATE_EXPIRY, expiryModel());

        assertThat(body).contains("\"expiresAt\":\"2026-12-01\"").doesNotContain("pem").doesNotContain("BEGIN CERTIFICATE");
    }

    @Test
    void should_leave_certificate_hooks_off_the_default_mail_subscription() {
        assertThat(ApplicationHook.CSR_UPLOAD.isIncludedInDefaultMailSubscription()).isFalse();
        assertThat(ApplicationHook.CERTIFICATE_UPLOADED.isIncludedInDefaultMailSubscription()).isFalse();
        assertThat(ApplicationHook.CERTIFICATE_EXPIRY.isIncludedInDefaultMailSubscription()).isFalse();
        assertThat(ApplicationHook.SUBSCRIPTION_NEW.isIncludedInDefaultMailSubscription()).isTrue();
    }

    @Test
    void should_pass_the_pem_to_the_notifier() {
        NotifierService notifierService = mock(NotifierService.class);
        ApplicationCertificateNotifier notifier = new ApplicationCertificateNotifier(notifierService);
        ExecutionContext executionContext = new ExecutionContext(ORGANIZATION_ID, "DEFAULT");

        notifier.trigger(
            executionContext,
            ApplicationHook.CSR_UPLOAD,
            APPLICATION_ID,
            ApplicationNotificationTemplateData.builder().id(APPLICATION_ID).name("App One").build(),
            ClientCertificateNotificationData.builder().id("csr-1").name("client").pem(CSR_PEM).build()
        );

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> params = ArgumentCaptor.forClass(Map.class);
        verify(notifierService).trigger(
            org.mockito.ArgumentMatchers.eq(executionContext),
            org.mockito.ArgumentMatchers.eq(ApplicationHook.CSR_UPLOAD),
            org.mockito.ArgumentMatchers.eq(APPLICATION_ID),
            params.capture()
        );
        ClientCertificateNotificationData sent = (ClientCertificateNotificationData) params
            .getValue()
            .get(NotificationParamsBuilder.PARAM_CLIENT_CERTIFICATE);
        assertThat(sent.getPem()).isEqualTo(CSR_PEM);
    }

    private String webhookBody(ApplicationHook hook, Map<String, Object> params) {
        WebhookNotifierServiceImpl webhook = new WebhookNotifierServiceImpl();
        WebNotifierService webNotifierService = mock(WebNotifierService.class);
        ReflectionTestUtils.setField(webhook, "webNotifierService", webNotifierService);
        ReflectionTestUtils.setField(
            webhook,
            "webhookNotifierPolicy",
            new WebhookNotifierPolicy(new MockEnvironment().withProperty("notifiers.webhook.whitelist[0]", "http://example.com/webhook"))
        );
        GenericNotificationConfig config = new GenericNotificationConfig();
        config.setId("notification-1");
        config.setConfig("http://example.com/webhook");
        webhook.trigger(ORGANIZATION_ID, hook, config, params);
        ArgumentCaptor<String> body = ArgumentCaptor.forClass(String.class);
        verify(webNotifierService).request(
            org.mockito.ArgumentMatchers.eq(ORGANIZATION_ID),
            org.mockito.ArgumentMatchers.any(),
            org.mockito.ArgumentMatchers.eq("http://example.com/webhook"),
            org.mockito.ArgumentMatchers.any(),
            body.capture(),
            org.mockito.ArgumentMatchers.eq(false)
        );
        return body.getValue();
    }

    private static Map<String, Object> csrModel() {
        return model(ClientCertificateNotificationData.builder().id("csr-1").name("client").pem(CSR_PEM).build());
    }

    private static Map<String, Object> certificateModel() {
        return model(ClientCertificateNotificationData.builder().id("cert-1").name("client").pem(CERTIFICATE_PEM).build());
    }

    private static Map<String, Object> expiryModel() {
        return model(ClientCertificateNotificationData.builder().id("cert-1").name("client").expiresAt("2026-12-01").build());
    }

    private static Map<String, Object> model(ClientCertificateNotificationData certificate) {
        Map<String, Object> params = new HashMap<>();
        params.put(
            NotificationParamsBuilder.PARAM_APPLICATION,
            ApplicationNotificationTemplateData.builder().id(APPLICATION_ID).name("App One").build()
        );
        params.put(NotificationParamsBuilder.PARAM_CLIENT_CERTIFICATE, certificate);
        return params;
    }
}
