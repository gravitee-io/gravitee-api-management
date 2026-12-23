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
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import inmemory.ClientCertificateCrudServiceInMemory;
import inmemory.ClientCertificateRequestCrudServiceInMemory;
import io.gravitee.apim.core.application_certificate.model.CertificateSigningRequest;
import io.gravitee.apim.core.application_certificate.model.ClientCertificate;
import io.gravitee.apim.core.application_certificate.model.ClientCertificateRequest;
import io.gravitee.apim.core.application_certificate.model.ClientCertificateRequestStatus;
import io.gravitee.apim.core.notification.model.ApplicationNotificationTemplateData;
import io.gravitee.apim.core.notification.model.ClientCertificateNotificationData;
import io.gravitee.apim.core.notification.model.hook.CertificateExpiryApplicationHookContext;
import io.gravitee.apim.core.notification.model.hook.CertificateUploadedApplicationHookContext;
import io.gravitee.apim.core.notification.model.hook.CsrUploadedApplicationHookContext;
import io.gravitee.apim.infra.notification.TriggerNotificationDomainServiceFacadeImpl;
import io.gravitee.apim.infra.notification.internal.TemplateDataFetcher;
import io.gravitee.repository.management.api.ApiProductsRepository;
import io.gravitee.repository.management.api.ApiRepository;
import io.gravitee.repository.management.api.ApplicationRepository;
import io.gravitee.repository.management.api.IntegrationRepository;
import io.gravitee.repository.management.api.NotificationTemplateRepository;
import io.gravitee.repository.management.api.PlanRepository;
import io.gravitee.repository.management.api.SubscriptionRepository;
import io.gravitee.repository.management.model.GenericNotificationConfig;
import io.gravitee.rest.api.model.notification.NotificationTemplateEntity;
import io.gravitee.rest.api.model.notification.NotificationTemplateType;
import io.gravitee.rest.api.service.NotifierService;
import io.gravitee.rest.api.service.builder.EmailNotificationBuilder;
import io.gravitee.rest.api.service.common.ExecutionContext;
import io.gravitee.rest.api.service.common.GraviteeContext;
import io.gravitee.rest.api.service.notification.ApplicationHook;
import io.gravitee.rest.api.service.notification.HookScope;
import io.gravitee.rest.api.service.notification.NotificationParamsBuilder;
import io.gravitee.rest.api.service.notifiers.WebNotifierService;
import io.gravitee.rest.api.service.notifiers.WebhookNotifierPolicy;
import io.gravitee.rest.api.service.notifiers.impl.WebhookNotifierServiceImpl;
import io.gravitee.rest.api.service.spring.ImportConfiguration;
import java.io.StringReader;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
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
    private static final Date EXPIRES_AT = Date.from(LocalDate.of(2026, 12, 1).atTime(12, 0).toInstant(ZoneOffset.UTC));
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

        assertThat(body)
            .contains("A certificate signing request (CSR) has been uploaded for application")
            .contains("App One")
            .contains("Application id")
            .contains("app-1")
            .contains("-----BEGIN CERTIFICATE REQUEST-----");
        assertThat(EmailNotificationBuilder.EmailTemplate.fromHook(ApplicationHook.CSR_UPLOAD).getSubject()).isEqualTo(
            "CSR uploaded for application ${application.name}"
        );

        NotificationTemplateEntity portal = templates
            .findByHookAndScope(ORGANIZATION_ID, ApplicationHook.CSR_UPLOAD.name(), HookScope.APPLICATION.name())
            .stream()
            .filter(template -> template.getType() == NotificationTemplateType.PORTAL)
            .findFirst()
            .orElseThrow();
        assertThat(portal.getTitle()).isEqualTo("[${application.name}] CSR Uploaded");
        assertThat(portal.getContent()).isEqualTo("A CSR has been uploaded for application \"${application.name}\".\n");
        assertThat(portal.getContent()).doesNotContain("pem");
    }

    @Test
    void should_render_the_uploaded_certificate_pem_in_the_email() {
        String body = templates.resolveTemplateWithParam(
            ORGANIZATION_ID,
            ApplicationHook.CERTIFICATE_UPLOADED.getTemplate() + ".EMAIL",
            certificateModel()
        );

        assertThat(body).contains("-----BEGIN CERTIFICATE-----").contains("App One");

        NotificationTemplateEntity portal = templates
            .findByHookAndScope(ORGANIZATION_ID, ApplicationHook.CERTIFICATE_UPLOADED.name(), HookScope.APPLICATION.name())
            .stream()
            .filter(template -> template.getType() == NotificationTemplateType.PORTAL)
            .findFirst()
            .orElseThrow();
        assertThat(portal.getContent()).isEqualTo("A client certificate was added to \"${application.name}\".");
        assertThat(portal.getContent()).doesNotContain("pem");
    }

    @Test
    void should_render_the_expiry_date_without_the_pem() {
        String body = templates.resolveTemplateWithParam(
            ORGANIZATION_ID,
            ApplicationHook.CERTIFICATE_EXPIRY.getTemplate() + ".EMAIL",
            expiryModel()
        );

        assertThat(body).contains("2026-12-01").contains("App One").contains("client").doesNotContain("BEGIN CERTIFICATE");

        String subject = templates.resolveInlineTemplateWithParam(
            ORGANIZATION_ID,
            "expiry-subject",
            new StringReader(EmailNotificationBuilder.EmailTemplate.fromHook(ApplicationHook.CERTIFICATE_EXPIRY).getSubject()),
            expiryModel(),
            false
        );
        assertThat(subject).contains("2026-12-01");

        NotificationTemplateEntity portal = templates
            .findByHookAndScope(ORGANIZATION_ID, ApplicationHook.CERTIFICATE_EXPIRY.name(), HookScope.APPLICATION.name())
            .stream()
            .filter(template -> template.getType() == NotificationTemplateType.PORTAL)
            .findFirst()
            .orElseThrow();
        String portalMessage = templates.resolveInlineTemplateWithParam(
            ORGANIZATION_ID,
            "expiry-portal",
            new StringReader(portal.getContent()),
            expiryModel(),
            false
        );
        assertThat(portalMessage).contains("2026-12-01").doesNotContain("BEGIN CERTIFICATE");
    }

    @Test
    void should_escape_html_in_certificate_notification_fields() {
        String escaped = "&lt;b&gt;x&lt;/b&gt;";
        Map<String, Object> hostile = hostileModel();

        for (ApplicationHook hook : new ApplicationHook[] {
            ApplicationHook.CSR_UPLOAD,
            ApplicationHook.CERTIFICATE_UPLOADED,
            ApplicationHook.CERTIFICATE_EXPIRY,
        }) {
            String body = templates.resolveTemplateWithParam(ORGANIZATION_ID, hook.getTemplate() + ".EMAIL", hostile);
            assertThat(body).contains(escaped).doesNotContain("<b>x</b>");
        }
    }

    @Test
    void should_render_the_expiry_email_when_the_certificate_is_missing() {
        Map<String, Object> params = new HashMap<>();
        params.put(
            NotificationParamsBuilder.PARAM_APPLICATION,
            ApplicationNotificationTemplateData.builder().id(APPLICATION_ID).name("App One").build()
        );

        String body = templates.resolveTemplateWithParam(
            ORGANIZATION_ID,
            ApplicationHook.CERTIFICATE_EXPIRY.getTemplate() + ".EMAIL",
            params
        );

        assertThat(body).contains("App One").doesNotContain("BEGIN CERTIFICATE").isNotBlank();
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
                .containsExactlyInAnyOrder(NotificationTemplateType.EMAIL, NotificationTemplateType.PORTAL);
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
    void should_pass_the_pem_to_the_notifier() throws Exception {
        ClientCertificateRequestCrudServiceInMemory requests = new ClientCertificateRequestCrudServiceInMemory();
        requests.initWith(
            List.of(
                new ClientCertificateRequest(
                    "csr-1",
                    APPLICATION_ID,
                    "DEFAULT",
                    new CertificateSigningRequest(CSR_PEM),
                    ClientCertificateRequestStatus.PENDING,
                    "user",
                    EXPIRES_AT,
                    null
                )
            )
        );
        NotifierService notifierService = mock(NotifierService.class);
        TriggerNotificationDomainServiceFacadeImpl notifier = notifier(
            notifierService,
            new ClientCertificateCrudServiceInMemory(),
            requests
        );
        ExecutionContext executionContext = new ExecutionContext(ORGANIZATION_ID, "DEFAULT");

        notifier.triggerApplicationNotification(ORGANIZATION_ID, "DEFAULT", new CsrUploadedApplicationHookContext(APPLICATION_ID, "csr-1"));

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> params = ArgumentCaptor.forClass(Map.class);
        verify(notifierService).trigger(
            eq(executionContext),
            eq(ApplicationHook.CSR_UPLOAD),
            eq(APPLICATION_ID),
            params.capture(),
            eq(Collections.emptyList())
        );
        ClientCertificateNotificationData sent = (ClientCertificateNotificationData) params
            .getValue()
            .get(NotificationParamsBuilder.PARAM_CLIENT_CERTIFICATE);
        assertThat(sent.getPem()).isEqualTo(CSR_PEM);
    }

    @Test
    void should_pass_the_pem_when_triggering_certificate_uploaded() throws Exception {
        ClientCertificate stored = certificate(EXPIRES_AT, EXPIRES_AT);
        ClientCertificateCrudServiceInMemory certificates = new ClientCertificateCrudServiceInMemory();
        certificates.initWith(List.of(stored));
        NotifierService notifierService = mock(NotifierService.class);
        TriggerNotificationDomainServiceFacadeImpl notifier = notifier(
            notifierService,
            certificates,
            new ClientCertificateRequestCrudServiceInMemory()
        );

        notifier.triggerApplicationNotification(
            ORGANIZATION_ID,
            "DEFAULT",
            new CertificateUploadedApplicationHookContext(APPLICATION_ID, "cert-1")
        );

        ClientCertificateNotificationData sent = capturedCertificate(notifierService);
        assertThat(sent.getPem()).isEqualTo(CERTIFICATE_PEM);
        assertThat(sent.getName()).isEqualTo("client");
    }

    @Test
    void should_use_the_earlier_date_that_stops_the_certificate() throws Exception {
        Date endsAt = Date.from(LocalDate.of(2026, 6, 1).atTime(12, 0).toInstant(ZoneOffset.UTC));
        ClientCertificateCrudServiceInMemory certificates = new ClientCertificateCrudServiceInMemory();
        certificates.initWith(List.of(certificate(endsAt, EXPIRES_AT)));
        NotifierService notifierService = mock(NotifierService.class);
        TriggerNotificationDomainServiceFacadeImpl notifier = notifier(
            notifierService,
            certificates,
            new ClientCertificateRequestCrudServiceInMemory()
        );

        notifier.triggerApplicationNotification(
            ORGANIZATION_ID,
            "DEFAULT",
            new CertificateExpiryApplicationHookContext(APPLICATION_ID, "cert-1")
        );

        assertThat(capturedCertificate(notifierService).getExpiresAt()).isEqualTo(endsAt);
    }

    @Test
    void should_not_notify_when_the_certificate_request_has_no_csr() throws Exception {
        ClientCertificateRequestCrudServiceInMemory requests = new ClientCertificateRequestCrudServiceInMemory();
        requests.initWith(
            List.of(
                new ClientCertificateRequest(
                    "csr-1",
                    APPLICATION_ID,
                    "DEFAULT",
                    null,
                    ClientCertificateRequestStatus.PENDING,
                    "user",
                    EXPIRES_AT,
                    null
                )
            )
        );
        NotifierService notifierService = mock(NotifierService.class);
        TriggerNotificationDomainServiceFacadeImpl notifier = notifier(
            notifierService,
            new ClientCertificateCrudServiceInMemory(),
            requests
        );

        notifier.triggerApplicationNotification(ORGANIZATION_ID, "DEFAULT", new CsrUploadedApplicationHookContext(APPLICATION_ID, "csr-1"));

        verifyNoInteractions(notifierService);
    }

    @Test
    void should_not_notify_when_the_certificate_or_request_is_missing() throws Exception {
        NotifierService notifierService = mock(NotifierService.class);
        TriggerNotificationDomainServiceFacadeImpl notifier = notifier(
            notifierService,
            new ClientCertificateCrudServiceInMemory(),
            new ClientCertificateRequestCrudServiceInMemory()
        );

        notifier.triggerApplicationNotification(
            ORGANIZATION_ID,
            "DEFAULT",
            new CsrUploadedApplicationHookContext(APPLICATION_ID, "missing")
        );
        notifier.triggerApplicationNotification(
            ORGANIZATION_ID,
            "DEFAULT",
            new CertificateExpiryApplicationHookContext(APPLICATION_ID, "missing")
        );

        verifyNoInteractions(notifierService);
    }

    @Test
    void should_drop_the_pem_when_triggering_certificate_expiry() throws Exception {
        ClientCertificateCrudServiceInMemory certificates = new ClientCertificateCrudServiceInMemory();
        certificates.initWith(List.of(certificate(EXPIRES_AT, EXPIRES_AT)));
        NotifierService notifierService = mock(NotifierService.class);
        TriggerNotificationDomainServiceFacadeImpl notifier = notifier(
            notifierService,
            certificates,
            new ClientCertificateRequestCrudServiceInMemory()
        );
        ExecutionContext executionContext = new ExecutionContext(ORGANIZATION_ID, "DEFAULT");

        notifier.triggerApplicationNotification(
            ORGANIZATION_ID,
            "DEFAULT",
            new CertificateExpiryApplicationHookContext(APPLICATION_ID, "cert-1")
        );

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> params = ArgumentCaptor.forClass(Map.class);
        verify(notifierService).trigger(
            eq(executionContext),
            eq(ApplicationHook.CERTIFICATE_EXPIRY),
            eq(APPLICATION_ID),
            params.capture(),
            eq(Collections.emptyList())
        );
        ClientCertificateNotificationData sent = (ClientCertificateNotificationData) params
            .getValue()
            .get(NotificationParamsBuilder.PARAM_CLIENT_CERTIFICATE);
        assertThat(sent.getPem()).isNull();
        assertThat(sent.getName()).isEqualTo("client");
        assertThat(sent.getExpiresAt()).isEqualTo(EXPIRES_AT);
        assertThat(certificates.findById("cert-1").certificate()).isEqualTo(CERTIFICATE_PEM);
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
        ImportConfiguration importConfiguration = mock(ImportConfiguration.class);
        when(importConfiguration.isAllowImportFromPrivate()).thenReturn(true);
        ReflectionTestUtils.setField(webhook, "importConfiguration", importConfiguration);
        GenericNotificationConfig config = new GenericNotificationConfig();
        config.setId("notification-1");
        config.setConfig("http://example.com/webhook");
        webhook.trigger(ORGANIZATION_ID, hook, config, params);
        ArgumentCaptor<String> body = ArgumentCaptor.forClass(String.class);
        verify(webNotifierService).request(eq(ORGANIZATION_ID), any(), eq("http://example.com/webhook"), any(), body.capture(), eq(false));
        return body.getValue();
    }

    private static ClientCertificate certificate(Date endsAt, Date certificateExpiration) {
        return new ClientCertificate(
            "cert-1",
            null,
            APPLICATION_ID,
            "client",
            null,
            endsAt,
            null,
            null,
            CERTIFICATE_PEM,
            certificateExpiration,
            null,
            null,
            null,
            "DEFAULT",
            null
        );
    }

    @SuppressWarnings("unchecked")
    private static ClientCertificateNotificationData capturedCertificate(NotifierService notifierService) {
        ArgumentCaptor<Map<String, Object>> params = ArgumentCaptor.forClass(Map.class);
        verify(notifierService).trigger(
            any(),
            any(ApplicationHook.class),
            eq(APPLICATION_ID),
            params.capture(),
            eq(Collections.emptyList())
        );
        return (ClientCertificateNotificationData) params.getValue().get(NotificationParamsBuilder.PARAM_CLIENT_CERTIFICATE);
    }

    private static Map<String, Object> hostileModel() {
        Map<String, Object> params = new HashMap<>();
        params.put(
            NotificationParamsBuilder.PARAM_APPLICATION,
            ApplicationNotificationTemplateData.builder().id(APPLICATION_ID).name("<b>x</b>").build()
        );
        params.put(
            NotificationParamsBuilder.PARAM_CLIENT_CERTIFICATE,
            ClientCertificateNotificationData.builder().id("cert-1").name("<b>x</b>").pem("<b>x</b>").expiresAt(EXPIRES_AT).build()
        );
        return params;
    }

    private static Map<String, Object> csrModel() {
        return model(ClientCertificateNotificationData.builder().id("csr-1").name("client").pem(CSR_PEM).build());
    }

    private static Map<String, Object> certificateModel() {
        return model(ClientCertificateNotificationData.builder().id("cert-1").name("client").pem(CERTIFICATE_PEM).build());
    }

    private static Map<String, Object> expiryModel() {
        return model(ClientCertificateNotificationData.builder().id("cert-1").name("client").expiresAt(EXPIRES_AT).build());
    }

    private static TriggerNotificationDomainServiceFacadeImpl notifier(
        NotifierService notifierService,
        ClientCertificateCrudServiceInMemory certificates,
        ClientCertificateRequestCrudServiceInMemory requests
    ) throws Exception {
        ApplicationRepository applicationRepository = mock(ApplicationRepository.class);
        when(applicationRepository.findById(any())).thenReturn(Optional.empty());
        return new TriggerNotificationDomainServiceFacadeImpl(
            notifierService,
            new TemplateDataFetcher(
                mock(ApiRepository.class),
                mock(ApiProductsRepository.class),
                applicationRepository,
                mock(PlanRepository.class),
                mock(SubscriptionRepository.class),
                mock(IntegrationRepository.class),
                null,
                null,
                null,
                null,
                null,
                certificates,
                requests
            )
        );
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
