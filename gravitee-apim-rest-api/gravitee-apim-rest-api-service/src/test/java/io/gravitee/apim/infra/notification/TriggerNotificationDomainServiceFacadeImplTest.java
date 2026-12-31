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
package io.gravitee.apim.infra.notification;

import static fixtures.core.model.MembershipFixtures.anApiPrimaryOwnerUserMembership;
import static fixtures.core.model.MembershipFixtures.anApplicationPrimaryOwnerUserMembership;
import static fixtures.repository.ApiFixtures.anApi;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;

import fixtures.repository.IntegrationFixture;
import inmemory.ApiMetadataQueryServiceInMemory;
import inmemory.AuditCrudServiceInMemory;
import inmemory.ClientCertificateCrudServiceInMemory;
import inmemory.ClientCertificateRequestCrudServiceInMemory;
import inmemory.GroupQueryServiceInMemory;
import inmemory.MembershipCrudServiceInMemory;
import inmemory.MembershipQueryServiceInMemory;
import inmemory.RoleQueryServiceInMemory;
import inmemory.UserCrudServiceInMemory;
import io.gravitee.apim.core.api.domain_service.ApiMetadataDecoderDomainService;
import io.gravitee.apim.core.api.model.ApiMetadata;
import io.gravitee.apim.core.audit.domain_service.AuditDomainService;
import io.gravitee.apim.core.membership.domain_service.ApiPrimaryOwnerDomainService;
import io.gravitee.apim.core.membership.domain_service.ApiProductPrimaryOwnerDomainService;
import io.gravitee.apim.core.membership.domain_service.ApplicationPrimaryOwnerDomainService;
import io.gravitee.apim.core.membership.model.PrimaryOwnerEntity;
import io.gravitee.apim.core.metadata.model.Metadata;
import io.gravitee.apim.core.notification.domain_service.TriggerNotificationDomainService;
import io.gravitee.apim.core.notification.model.ApiNotificationTemplateData;
import io.gravitee.apim.core.notification.model.ApplicationNotificationTemplateData;
import io.gravitee.apim.core.notification.model.IntegrationNotificationTemplateData;
import io.gravitee.apim.core.notification.model.PlanNotificationTemplateData;
import io.gravitee.apim.core.notification.model.PrimaryOwnerNotificationTemplateData;
import io.gravitee.apim.core.notification.model.Recipient;
import io.gravitee.apim.core.notification.model.SubscriptionNotificationTemplateData;
import io.gravitee.apim.core.notification.model.UserNotificationTemplateData;
import io.gravitee.apim.core.notification.model.hook.ApiHookContext;
import io.gravitee.apim.core.notification.model.hook.ApplicationHookContext;
import io.gravitee.apim.core.notification.model.hook.HookContextEntry;
import io.gravitee.apim.core.notification.model.hook.portal.PortalHookContext;
import io.gravitee.apim.core.notification.model.hook.portal.SelfHostedBrokerDroppedHookContext;
import io.gravitee.apim.core.user.model.BaseUserEntity;
import io.gravitee.apim.infra.json.jackson.JacksonJsonDiffProcessor;
import io.gravitee.apim.infra.notification.internal.TemplateDataFetcher;
import io.gravitee.apim.infra.template.FreemarkerTemplateProcessor;
import io.gravitee.definition.model.DefinitionVersion;
import io.gravitee.repository.management.api.ApiProductsRepository;
import io.gravitee.repository.management.api.ApiRepository;
import io.gravitee.repository.management.api.ApplicationRepository;
import io.gravitee.repository.management.api.IntegrationRepository;
import io.gravitee.repository.management.api.PlanRepository;
import io.gravitee.repository.management.api.SubscriptionRepository;
import io.gravitee.repository.management.model.Api;
import io.gravitee.repository.management.model.ApiKeyMode;
import io.gravitee.repository.management.model.ApiProduct;
import io.gravitee.repository.management.model.Application;
import io.gravitee.repository.management.model.ApplicationStatus;
import io.gravitee.repository.management.model.ApplicationType;
import io.gravitee.repository.management.model.Integration;
import io.gravitee.repository.management.model.Plan;
import io.gravitee.repository.management.model.Subscription;
import io.gravitee.rest.api.service.NotifierService;
import io.gravitee.rest.api.service.common.ExecutionContext;
import io.gravitee.rest.api.service.common.GraviteeContext;
import io.gravitee.rest.api.service.notification.ApiHook;
import io.gravitee.rest.api.service.notification.ApplicationHook;
import io.gravitee.rest.api.service.notification.PortalHook;
import java.sql.Date;
import java.time.Instant;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import lombok.SneakyThrows;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
public class TriggerNotificationDomainServiceFacadeImplTest {

    public static final String ORGANIZATION_ID = "DEFAULT";
    public static final String ENVIRONMENT_ID = "DEFAULT";
    public static final String USER_ID = "user-id";
    public static final String USER_ID_2 = "user-id-2";
    public static final String API_ID = "api-id";
    public static final String API_PRODUCT_ID = "api-product-id";
    public static final String APPLICATION_ID = "application-id";
    public static final String INTEGRATION_ID = "integration-id";

    @Mock
    NotifierService notifierService;

    @Mock
    ApiRepository apiRepository;

    @Mock
    ApiProductsRepository apiProductsRepository;

    @Mock
    ApplicationRepository applicationRepository;

    @Mock
    PlanRepository planRepository;

    @Mock
    SubscriptionRepository subscriptionRepository;

    @Mock
    IntegrationRepository integrationRepository;

    MembershipCrudServiceInMemory membershipCrudService = new MembershipCrudServiceInMemory();
    RoleQueryServiceInMemory roleQueryService = new RoleQueryServiceInMemory();
    UserCrudServiceInMemory userCrudService = new UserCrudServiceInMemory();

    ApiMetadataQueryServiceInMemory apiMetadataQueryService = new ApiMetadataQueryServiceInMemory();

    @Captor
    ArgumentCaptor<Map<String, Object>> paramsCaptor;

    TriggerNotificationDomainService service;

    @BeforeEach
    void setUp() {
        var membershipQueryService = new MembershipQueryServiceInMemory(membershipCrudService);

        var apiPrimaryOwnerDomainService = new ApiPrimaryOwnerDomainService(
            new AuditDomainService(new AuditCrudServiceInMemory(), userCrudService, new JacksonJsonDiffProcessor()),
            new GroupQueryServiceInMemory(),
            membershipCrudService,
            membershipQueryService,
            roleQueryService,
            userCrudService
        );
        var apiProductPrimaryOwnerDomainService = new ApiProductPrimaryOwnerDomainService(
            new AuditDomainService(new AuditCrudServiceInMemory(), userCrudService, new JacksonJsonDiffProcessor()),
            new GroupQueryServiceInMemory(),
            membershipCrudService,
            membershipQueryService,
            roleQueryService,
            userCrudService
        );
        service = new TriggerNotificationDomainServiceFacadeImpl(
            notifierService,
            new TemplateDataFetcher(
                apiRepository,
                apiProductsRepository,
                applicationRepository,
                planRepository,
                subscriptionRepository,
                integrationRepository,
                apiPrimaryOwnerDomainService,
                apiProductPrimaryOwnerDomainService,
                new ApplicationPrimaryOwnerDomainService(
                    new GroupQueryServiceInMemory(),
                    membershipQueryService,
                    roleQueryService,
                    userCrudService
                ),
                new ApiMetadataDecoderDomainService(apiMetadataQueryService, new FreemarkerTemplateProcessor()),
                userCrudService,
                new ClientCertificateCrudServiceInMemory(),
                new ClientCertificateRequestCrudServiceInMemory()
            )
        );

        roleQueryService.resetSystemRoles(ORGANIZATION_ID);
        userCrudService.initWith(
            List.of(
                BaseUserEntity.builder().id(USER_ID).firstname("Jane").lastname("Doe").email("jane.doe@gravitee.io").build(),
                BaseUserEntity.builder().id(USER_ID_2).firstname("Jen").lastname("Doe").email("jen.doe@gravitee.io").build()
            )
        );
    }

    @AfterEach
    void tearDown() {
        GraviteeContext.cleanContext();
    }

    @Nested
    class TriggerApiNotification {

        @Test
        public void should_fetch_api_notification_data() {
            // Given
            givenExistingApi(anApi().withId(API_ID), PrimaryOwnerEntity.builder().id(USER_ID).build());

            // When
            final SimpleApiHookContextForTest apiHookContext = new SimpleApiHookContextForTest(API_ID);
            service.triggerApiNotification(ORGANIZATION_ID, ENVIRONMENT_ID, apiHookContext);

            // Then
            verify(notifierService).trigger(
                eq(new ExecutionContext(ORGANIZATION_ID, ENVIRONMENT_ID)),
                eq(ApiHook.SUBSCRIPTION_CLOSED),
                eq(API_ID),
                paramsCaptor.capture()
            );
            var params = paramsCaptor.getValue();
            assertThat(params).containsEntry(
                "api",
                ApiNotificationTemplateData.builder()
                    .id(API_ID)
                    .name("api-name")
                    .description("api-description")
                    .apiVersion("api-version")
                    .definitionVersion(DefinitionVersion.V4)
                    .createdAt(Date.from(Instant.parse("2020-02-01T20:22:02.00Z")))
                    .updatedAt(Date.from(Instant.parse("2020-02-02T20:22:02.00Z")))
                    .deployedAt(Date.from(Instant.parse("2020-02-03T20:22:02.00Z")))
                    .primaryOwner(
                        PrimaryOwnerNotificationTemplateData.builder()
                            .id(USER_ID)
                            .email("jane.doe@gravitee.io")
                            .displayName("Jane Doe")
                            .type("USER")
                            .build()
                    )
                    .metadata(Map.of())
                    .build()
            );
        }

        @Test
        public void should_fetch_api_notification_data_with_metadata() {
            // Given
            givenExistingApi(
                anApi().withId(API_ID),
                PrimaryOwnerEntity.builder().id(USER_ID).build(),
                List.of(
                    ApiMetadata.builder().apiId(API_ID).key("key1").value("value1").format(Metadata.MetadataFormat.STRING).build(),
                    ApiMetadata.builder().apiId(API_ID).key("null_key").value(null).format(Metadata.MetadataFormat.STRING).build(),
                    ApiMetadata.builder()
                        .apiId(API_ID)
                        .key("email-support")
                        .value("${(api.primaryOwner.email)!''}")
                        .format(Metadata.MetadataFormat.STRING)
                        .build()
                )
            );

            // When
            final SimpleApiHookContextForTest apiHookContext = new SimpleApiHookContextForTest(API_ID);
            service.triggerApiNotification(ORGANIZATION_ID, ENVIRONMENT_ID, apiHookContext);

            // Then
            verify(notifierService).trigger(
                eq(new ExecutionContext(ORGANIZATION_ID, ENVIRONMENT_ID)),
                eq(ApiHook.SUBSCRIPTION_CLOSED),
                eq(API_ID),
                paramsCaptor.capture()
            );
            var params = paramsCaptor.getValue();
            assertThat(params).containsEntry(
                "api",
                ApiNotificationTemplateData.builder()
                    .id(API_ID)
                    .name("api-name")
                    .description("api-description")
                    .apiVersion("api-version")
                    .definitionVersion(DefinitionVersion.V4)
                    .createdAt(Date.from(Instant.parse("2020-02-01T20:22:02.00Z")))
                    .updatedAt(Date.from(Instant.parse("2020-02-02T20:22:02.00Z")))
                    .deployedAt(Date.from(Instant.parse("2020-02-03T20:22:02.00Z")))
                    .primaryOwner(
                        PrimaryOwnerNotificationTemplateData.builder()
                            .id(USER_ID)
                            .email("jane.doe@gravitee.io")
                            .displayName("Jane Doe")
                            .type("USER")
                            .build()
                    )
                    .metadata(Map.of("key1", "value1", "email-support", "jane.doe@gravitee.io"))
                    .build()
            );
        }

        @Test
        public void should_fetch_application_notification_data() {
            // Given
            givenExistingApi(anApi().withId(API_ID), PrimaryOwnerEntity.builder().id(USER_ID).build());
            givenExistingApplication(
                Application.builder()
                    .id(APPLICATION_ID)
                    .name("application-name")
                    .type(ApplicationType.SIMPLE)
                    .status(ApplicationStatus.ACTIVE)
                    .description("application-description")
                    .createdAt(Date.from(Instant.parse("2020-02-01T20:22:02.00Z")))
                    .updatedAt(Date.from(Instant.parse("2020-02-02T20:22:02.00Z")))
                    .apiKeyMode(ApiKeyMode.SHARED)
                    .build(),
                PrimaryOwnerEntity.builder().id(USER_ID_2).build()
            );

            // When
            final SimpleApiHookContextForTest apiHookContext = new SimpleApiHookContextForTest(
                API_ID,
                Map.of(HookContextEntry.APPLICATION_ID, APPLICATION_ID)
            );
            service.triggerApiNotification(ORGANIZATION_ID, ENVIRONMENT_ID, apiHookContext);

            // Then
            verify(notifierService).trigger(
                eq(new ExecutionContext(ORGANIZATION_ID, ENVIRONMENT_ID)),
                eq(ApiHook.SUBSCRIPTION_CLOSED),
                eq(API_ID),
                paramsCaptor.capture()
            );
            var params = paramsCaptor.getValue();
            assertThat(params).containsEntry(
                "application",
                ApplicationNotificationTemplateData.builder()
                    .id("application-id")
                    .name("application-name")
                    .type("SIMPLE")
                    .status("ACTIVE")
                    .description("application-description")
                    .createdAt(Date.from(Instant.parse("2020-02-01T20:22:02.00Z")))
                    .updatedAt(Date.from(Instant.parse("2020-02-02T20:22:02.00Z")))
                    .primaryOwner(
                        PrimaryOwnerNotificationTemplateData.builder()
                            .id(USER_ID_2)
                            .email("jen.doe@gravitee.io")
                            .displayName("Jen Doe")
                            .type("USER")
                            .build()
                    )
                    .apiKeyMode("SHARED")
                    .build()
            );
        }

        @Test
        public void should_fetch_plan_notification_data() {
            // Given
            givenExistingApi(anApi().withId(API_ID), PrimaryOwnerEntity.builder().id(USER_ID).build());

            givenExistingPlan(
                Plan.builder()
                    .id("plan-id")
                    .referenceId(API_ID)
                    .name("plan")
                    .description("plan-description")
                    .order(1)
                    .mode(Plan.PlanMode.STANDARD)
                    .security(Plan.PlanSecurityType.API_KEY)
                    .validation(Plan.PlanValidationType.MANUAL)
                    .commentMessage("my-comment-message")
                    .createdAt(Date.from(Instant.parse("2020-02-01T20:22:02.00Z")))
                    .updatedAt(Date.from(Instant.parse("2020-02-02T20:22:02.00Z")))
                    .publishedAt(Date.from(Instant.parse("2020-02-03T20:22:02.00Z")))
                    .closedAt(Date.from(Instant.parse("2020-02-04T20:22:02.00Z")))
                    .build()
            );
            // When
            final SimpleApiHookContextForTest apiHookContext = new SimpleApiHookContextForTest(
                API_ID,
                Map.of(HookContextEntry.PLAN_ID, "plan-id")
            );
            service.triggerApiNotification(ORGANIZATION_ID, ENVIRONMENT_ID, apiHookContext);

            // Then
            verify(notifierService).trigger(
                eq(new ExecutionContext(ORGANIZATION_ID, ENVIRONMENT_ID)),
                eq(ApiHook.SUBSCRIPTION_CLOSED),
                eq(API_ID),
                paramsCaptor.capture()
            );
            var params = paramsCaptor.getValue();
            assertThat(params).containsEntry(
                "plan",
                PlanNotificationTemplateData.builder()
                    .id("plan-id")
                    .name("plan")
                    .description("plan-description")
                    .order(1)
                    .createdAt(Date.from(Instant.parse("2020-02-01T20:22:02.00Z")))
                    .updatedAt(Date.from(Instant.parse("2020-02-02T20:22:02.00Z")))
                    .publishedAt(Date.from(Instant.parse("2020-02-03T20:22:02.00Z")))
                    .closedAt(Date.from(Instant.parse("2020-02-04T20:22:02.00Z")))
                    .security("API_KEY")
                    .validation("MANUAL")
                    .commentMessage("my-comment-message")
                    .build()
            );
        }

        @Test
        public void should_fetch_push_plan_notification_data() {
            // Given
            givenExistingApi(anApi().withId(API_ID), PrimaryOwnerEntity.builder().id(USER_ID).build());

            givenExistingPlan(
                Plan.builder()
                    .id("plan-id")
                    .referenceId(API_ID)
                    .name("plan")
                    .description("plan-description")
                    .order(1)
                    .mode(Plan.PlanMode.PUSH)
                    .validation(Plan.PlanValidationType.MANUAL)
                    .commentMessage("my-comment-message")
                    .createdAt(Date.from(Instant.parse("2020-02-01T20:22:02.00Z")))
                    .updatedAt(Date.from(Instant.parse("2020-02-02T20:22:02.00Z")))
                    .publishedAt(Date.from(Instant.parse("2020-02-03T20:22:02.00Z")))
                    .closedAt(Date.from(Instant.parse("2020-02-04T20:22:02.00Z")))
                    .build()
            );
            // When
            final SimpleApiHookContextForTest apiHookContext = new SimpleApiHookContextForTest(
                API_ID,
                Map.of(HookContextEntry.PLAN_ID, "plan-id")
            );
            service.triggerApiNotification(ORGANIZATION_ID, ENVIRONMENT_ID, apiHookContext);

            // Then
            verify(notifierService).trigger(
                eq(new ExecutionContext(ORGANIZATION_ID, ENVIRONMENT_ID)),
                eq(ApiHook.SUBSCRIPTION_CLOSED),
                eq(API_ID),
                paramsCaptor.capture()
            );
            var params = paramsCaptor.getValue();
            assertThat(params).containsEntry(
                "plan",
                PlanNotificationTemplateData.builder()
                    .id("plan-id")
                    .name("plan")
                    .description("plan-description")
                    .order(1)
                    .createdAt(Date.from(Instant.parse("2020-02-01T20:22:02.00Z")))
                    .updatedAt(Date.from(Instant.parse("2020-02-02T20:22:02.00Z")))
                    .publishedAt(Date.from(Instant.parse("2020-02-03T20:22:02.00Z")))
                    .closedAt(Date.from(Instant.parse("2020-02-04T20:22:02.00Z")))
                    .validation("MANUAL")
                    .commentMessage("my-comment-message")
                    .build()
            );
        }

        @Test
        public void should_fetch_subscription_notification_data() {
            // Given
            givenExistingApi(anApi().withId(API_ID), PrimaryOwnerEntity.builder().id(USER_ID).build());

            givenExistingSubscription(
                Subscription.builder()
                    .id("subscription-id")
                    .request("my-request")
                    .reason("my-reason")
                    .status(Subscription.Status.ACCEPTED)
                    .build()
            );
            // When
            final SimpleApiHookContextForTest apiHookContext = new SimpleApiHookContextForTest(
                API_ID,
                Map.of(HookContextEntry.SUBSCRIPTION_ID, "subscription-id")
            );
            service.triggerApiNotification(ORGANIZATION_ID, ENVIRONMENT_ID, apiHookContext);

            // Then
            verify(notifierService).trigger(
                eq(new ExecutionContext(ORGANIZATION_ID, ENVIRONMENT_ID)),
                eq(ApiHook.SUBSCRIPTION_CLOSED),
                eq(API_ID),
                paramsCaptor.capture()
            );
            var params = paramsCaptor.getValue();
            assertThat(params).containsEntry(
                "subscription",
                SubscriptionNotificationTemplateData.builder()
                    .id("subscription-id")
                    .request("my-request")
                    .reason("my-reason")
                    .status("ACCEPTED")
                    .build()
            );
        }

        @ParameterizedTest
        @EnumSource(value = ApiHook.class, names = { "SUBSCRIPTION_NEW", "SUBSCRIPTION_ACCEPTED", "SUBSCRIPTION_REJECTED" })
        public void should_fetch_owner_notification_data(ApiHook hook) {
            // Given
            givenExistingApi(anApi().withId(API_ID), PrimaryOwnerEntity.builder().id(USER_ID).build());

            // When
            final SimpleApiHookContextForTest apiHookContext = new SimpleApiHookContextForTest(
                API_ID,
                Map.of(HookContextEntry.OWNER, USER_ID),
                hook
            );

            service.triggerApiNotification(ORGANIZATION_ID, ENVIRONMENT_ID, apiHookContext);

            // Then
            verify(notifierService).trigger(
                eq(new ExecutionContext(ORGANIZATION_ID, ENVIRONMENT_ID)),
                eq(hook),
                eq(API_ID),
                paramsCaptor.capture()
            );

            assertThat(paramsCaptor.getValue()).containsEntry(
                "owner",
                PrimaryOwnerNotificationTemplateData.builder().id(USER_ID).displayName("Jane Doe").email("jane.doe@gravitee.io").build()
            );
        }

        @Test
        public void should_give_the_integration_error_to_the_api_notification() {
            givenExistingApi(anApi().withId(API_ID), PrimaryOwnerEntity.builder().id(USER_ID).build());

            service.triggerApiNotification(
                ORGANIZATION_ID,
                ENVIRONMENT_ID,
                new SimpleApiHookContextForTest(
                    API_ID,
                    Map.of(HookContextEntry.INTEGRATION_ERROR, "agent error"),
                    ApiHook.SUBSCRIPTION_REJECTED
                )
            );

            verify(notifierService).trigger(
                eq(new ExecutionContext(ORGANIZATION_ID, ENVIRONMENT_ID)),
                eq(ApiHook.SUBSCRIPTION_REJECTED),
                eq(API_ID),
                paramsCaptor.capture()
            );
            assertThat(paramsCaptor.getValue()).containsEntry("integrationError", "agent error");
        }

        @Test
        public void should_give_the_provider_access_issue_to_the_api_notification() {
            givenExistingApi(anApi().withId(API_ID), PrimaryOwnerEntity.builder().id(USER_ID).build());

            service.triggerApiNotification(
                ORGANIZATION_ID,
                ENVIRONMENT_ID,
                new SimpleApiHookContextForTest(
                    API_ID,
                    Map.of(
                        HookContextEntry.PROVIDER_ACCESS_STATUS,
                        "ERROR",
                        HookContextEntry.PROVIDER_ACCESS_MESSAGE,
                        "quota exceeded",
                        HookContextEntry.PROVIDER_REGISTRATION_ID,
                        "registration-1",
                        HookContextEntry.PROVIDER_ACCESS_REQUEST_ID,
                        "access-request-1"
                    ),
                    ApiHook.FEDERATED_SUBSCRIPTION_ACCESS_ISSUE
                )
            );

            verify(notifierService).trigger(
                eq(new ExecutionContext(ORGANIZATION_ID, ENVIRONMENT_ID)),
                eq(ApiHook.FEDERATED_SUBSCRIPTION_ACCESS_ISSUE),
                eq(API_ID),
                paramsCaptor.capture()
            );
            assertThat(paramsCaptor.getValue())
                .containsEntry("providerAccessStatus", "ERROR")
                .containsEntry("providerAccessMessage", "quota exceeded")
                .containsEntry("registrationId", "registration-1")
                .containsEntry("accessRequestId", "access-request-1");
        }

        @Test
        public void should_give_the_certificate_only_hold_reason_to_the_api_notification() {
            givenExistingApi(anApi().withId(API_ID), PrimaryOwnerEntity.builder().id(USER_ID).build());

            service.triggerApiNotification(
                ORGANIZATION_ID,
                ENVIRONMENT_ID,
                new SimpleApiHookContextForTest(
                    API_ID,
                    Map.of(
                        HookContextEntry.CERTIFICATE_ONLY_HOLD_REASON,
                        "certificate-only access is not confirmed",
                        HookContextEntry.CERTIFICATE_ONLY_HOLD_ISSUES,
                        "NOT_RESOLVED",
                        HookContextEntry.CLOSE_REFUSAL_REASON,
                        "the agent is not connected"
                    ),
                    ApiHook.FEDERATED_CERTIFICATE_ONLY_NOT_CONFIRMED
                )
            );

            verify(notifierService).trigger(
                eq(new ExecutionContext(ORGANIZATION_ID, ENVIRONMENT_ID)),
                eq(ApiHook.FEDERATED_CERTIFICATE_ONLY_NOT_CONFIRMED),
                eq(API_ID),
                paramsCaptor.capture()
            );
            assertThat(paramsCaptor.getValue())
                .containsEntry("certificateOnlyHoldReason", "certificate-only access is not confirmed")
                .containsEntry("certificateOnlyHoldIssues", "NOT_RESOLVED")
                .containsEntry("closeRefusalReason", "the agent is not connected");
        }

        @Test
        public void should_notify_the_api_and_its_primary_owner_on_the_portal_and_by_email() {
            givenExistingApi(anApi().withId(API_ID), PrimaryOwnerEntity.builder().id(USER_ID).build());

            service.triggerApiNotificationToPrimaryOwner(
                ORGANIZATION_ID,
                ENVIRONMENT_ID,
                new SimpleApiHookContextForTest(API_ID, Map.of(), ApiHook.FEDERATED_SUBSCRIPTION_ACCESS_ISSUE)
            );

            verify(notifierService).trigger(
                eq(new ExecutionContext(ORGANIZATION_ID, ENVIRONMENT_ID)),
                eq(ApiHook.FEDERATED_SUBSCRIPTION_ACCESS_ISSUE),
                eq(API_ID),
                paramsCaptor.capture(),
                eq(List.of(Recipient.email("jane.doe@gravitee.io"), Recipient.portalUser(USER_ID)))
            );
            assertThat(paramsCaptor.getValue()).containsKey("api");
        }

        @Test
        public void should_email_a_group_primary_owner_without_a_portal_notification() {
            var api = ApiNotificationTemplateData.builder()
                .primaryOwner(PrimaryOwnerNotificationTemplateData.builder().id("group-id").email("team@gravitee.io").type("GROUP").build())
                .build();

            assertThat(TriggerNotificationDomainServiceFacadeImpl.primaryOwnerRecipients(Map.of("api", api))).containsExactly(
                Recipient.email("team@gravitee.io")
            );
            assertThat(TriggerNotificationDomainServiceFacadeImpl.primaryOwnerRecipients(Map.of())).isEmpty();
        }

        @Test
        public void should_call_notifier_with_4_args_for_api_hook_context() {
            final SimpleApiHookContextForTest apiHookContext = new SimpleApiHookContextForTest(API_ID);
            givenExistingApi(anApi().withId(API_ID), PrimaryOwnerEntity.builder().id(USER_ID).build());

            service.triggerApiNotification(ORGANIZATION_ID, ENVIRONMENT_ID, apiHookContext);

            verify(notifierService).trigger(
                eq(new ExecutionContext(ORGANIZATION_ID, ENVIRONMENT_ID)),
                eq(ApiHook.SUBSCRIPTION_CLOSED),
                eq(API_ID),
                paramsCaptor.capture()
            );
        }

        static class SimpleApiHookContextForTest extends ApiHookContext {

            private final Map<HookContextEntry, String> properties;

            public SimpleApiHookContextForTest(String referenceId) {
                this(referenceId, new HashMap<>());
            }

            public SimpleApiHookContextForTest(String referenceId, Map<HookContextEntry, String> properties) {
                super(ApiHook.SUBSCRIPTION_CLOSED, referenceId);
                this.properties = properties;
            }

            public SimpleApiHookContextForTest(String referenceId, Map<HookContextEntry, String> properties, ApiHook hook) {
                super(hook, referenceId);
                this.properties = properties;
            }

            @Override
            protected Map<HookContextEntry, String> getChildProperties() {
                return properties;
            }
        }
    }

    @Nested
    class TriggerSubscriptionReferenceNotification {

        @Test
        public void should_call_notifier_with_4_args_for_api_subscription_notification() {
            givenExistingApi(anApi().withId(API_ID), PrimaryOwnerEntity.builder().id(USER_ID).build());
            var context = new TriggerApiNotification.SimpleApiHookContextForTest(API_ID);

            service.triggerApiSubscriptionNotification(ORGANIZATION_ID, ENVIRONMENT_ID, API_ID, context);

            verify(notifierService).trigger(
                eq(new ExecutionContext(ORGANIZATION_ID, ENVIRONMENT_ID)),
                eq(ApiHook.SUBSCRIPTION_CLOSED),
                eq(API_ID),
                any()
            );
        }
    }

    @Nested
    class TriggerApplicationNotification {

        @Test
        public void should_fetch_application_notification_data() {
            // Given
            givenExistingApplication(
                Application.builder()
                    .id(APPLICATION_ID)
                    .name("application-name")
                    .type(ApplicationType.SIMPLE)
                    .status(ApplicationStatus.ACTIVE)
                    .description("application-description")
                    .createdAt(Date.from(Instant.parse("2020-02-01T20:22:02.00Z")))
                    .updatedAt(Date.from(Instant.parse("2020-02-02T20:22:02.00Z")))
                    .apiKeyMode(ApiKeyMode.SHARED)
                    .build(),
                PrimaryOwnerEntity.builder().id(USER_ID_2).build()
            );

            // When
            final SimpleApplicationHookContextForTest applicationHookContext = new SimpleApplicationHookContextForTest(APPLICATION_ID);
            service.triggerApplicationNotification(ORGANIZATION_ID, ENVIRONMENT_ID, applicationHookContext);

            // Then
            verify(notifierService).trigger(
                eq(new ExecutionContext(ORGANIZATION_ID, ENVIRONMENT_ID)),
                eq(ApplicationHook.SUBSCRIPTION_CLOSED),
                eq(APPLICATION_ID),
                paramsCaptor.capture(),
                eq(Collections.emptyList())
            );
            var params = paramsCaptor.getValue();
            assertThat(params).containsEntry(
                "application",
                ApplicationNotificationTemplateData.builder()
                    .id("application-id")
                    .name("application-name")
                    .type("SIMPLE")
                    .status("ACTIVE")
                    .description("application-description")
                    .createdAt(Date.from(Instant.parse("2020-02-01T20:22:02.00Z")))
                    .updatedAt(Date.from(Instant.parse("2020-02-02T20:22:02.00Z")))
                    .primaryOwner(
                        PrimaryOwnerNotificationTemplateData.builder()
                            .id(USER_ID_2)
                            .email("jen.doe@gravitee.io")
                            .displayName("Jen Doe")
                            .type("USER")
                            .build()
                    )
                    .apiKeyMode("SHARED")
                    .build()
            );
        }

        @Test
        public void should_fetch_api_notification_data() {
            // Given
            givenExistingApplication(
                Application.builder()
                    .id(APPLICATION_ID)
                    .name("application-name")
                    .description("application-description")
                    .type(ApplicationType.SIMPLE)
                    .status(ApplicationStatus.ACTIVE)
                    .createdAt(Date.from(Instant.parse("2020-02-01T20:22:02.00Z")))
                    .updatedAt(Date.from(Instant.parse("2020-02-02T20:22:02.00Z")))
                    .apiKeyMode(ApiKeyMode.SHARED)
                    .build(),
                PrimaryOwnerEntity.builder().id(USER_ID_2).build()
            );
            givenExistingApi(anApi().withId(API_ID), PrimaryOwnerEntity.builder().id(USER_ID).build());

            // When
            final SimpleApplicationHookContextForTest applicationHookContext = new SimpleApplicationHookContextForTest(
                APPLICATION_ID,
                Map.of(HookContextEntry.API_ID, API_ID)
            );
            service.triggerApplicationNotification(ORGANIZATION_ID, ENVIRONMENT_ID, applicationHookContext);

            // Then
            verify(notifierService).trigger(
                eq(new ExecutionContext(ORGANIZATION_ID, ENVIRONMENT_ID)),
                eq(ApplicationHook.SUBSCRIPTION_CLOSED),
                eq(APPLICATION_ID),
                paramsCaptor.capture(),
                eq(Collections.emptyList())
            );
            var params = paramsCaptor.getValue();
            assertThat(params).containsEntry(
                "api",
                ApiNotificationTemplateData.builder()
                    .id(API_ID)
                    .name("api-name")
                    .description("api-description")
                    .apiVersion("api-version")
                    .definitionVersion(DefinitionVersion.V4)
                    .createdAt(Date.from(Instant.parse("2020-02-01T20:22:02.00Z")))
                    .updatedAt(Date.from(Instant.parse("2020-02-02T20:22:02.00Z")))
                    .deployedAt(Date.from(Instant.parse("2020-02-03T20:22:02.00Z")))
                    .primaryOwner(
                        PrimaryOwnerNotificationTemplateData.builder()
                            .id(USER_ID)
                            .email("jane.doe@gravitee.io")
                            .displayName("Jane Doe")
                            .type("USER")
                            .build()
                    )
                    .metadata(Map.of())
                    .build()
            );
        }

        @Test
        public void should_fetch_api_notification_data_with_metadata() {
            // Given
            givenExistingApi(
                anApi().withId(API_ID),
                PrimaryOwnerEntity.builder().id(USER_ID).build(),
                List.of(
                    ApiMetadata.builder().apiId(API_ID).key("key1").value("value1").format(Metadata.MetadataFormat.STRING).build(),
                    ApiMetadata.builder().apiId(API_ID).key("null_key").value(null).format(Metadata.MetadataFormat.STRING).build(),
                    ApiMetadata.builder()
                        .apiId(API_ID)
                        .key("email-support")
                        .value("${(api.primaryOwner.email)!''}")
                        .format(Metadata.MetadataFormat.STRING)
                        .build()
                )
            );

            // When
            final SimpleApplicationHookContextForTest applicationHookContext = new SimpleApplicationHookContextForTest(
                APPLICATION_ID,
                Map.of(HookContextEntry.API_ID, API_ID)
            );
            service.triggerApplicationNotification(ORGANIZATION_ID, ENVIRONMENT_ID, applicationHookContext);

            // Then
            verify(notifierService).trigger(
                eq(new ExecutionContext(ORGANIZATION_ID, ENVIRONMENT_ID)),
                eq(ApplicationHook.SUBSCRIPTION_CLOSED),
                eq(APPLICATION_ID),
                paramsCaptor.capture(),
                eq(Collections.emptyList())
            );
            var params = paramsCaptor.getValue();
            assertThat(params).containsEntry(
                "api",
                ApiNotificationTemplateData.builder()
                    .id(API_ID)
                    .name("api-name")
                    .description("api-description")
                    .apiVersion("api-version")
                    .definitionVersion(DefinitionVersion.V4)
                    .createdAt(Date.from(Instant.parse("2020-02-01T20:22:02.00Z")))
                    .updatedAt(Date.from(Instant.parse("2020-02-02T20:22:02.00Z")))
                    .deployedAt(Date.from(Instant.parse("2020-02-03T20:22:02.00Z")))
                    .primaryOwner(
                        PrimaryOwnerNotificationTemplateData.builder()
                            .id(USER_ID)
                            .email("jane.doe@gravitee.io")
                            .displayName("Jane Doe")
                            .type("USER")
                            .build()
                    )
                    .metadata(Map.of("key1", "value1", "email-support", "jane.doe@gravitee.io"))
                    .build()
            );
        }

        @Test
        public void should_fetch_plan_notification_data() {
            // Given
            givenExistingApi(anApi().withId(API_ID), PrimaryOwnerEntity.builder().id(USER_ID).build());

            givenExistingPlan(
                Plan.builder()
                    .id("plan-id")
                    .referenceId(API_ID)
                    .name("plan")
                    .description("plan-description")
                    .order(1)
                    .mode(Plan.PlanMode.STANDARD)
                    .security(Plan.PlanSecurityType.API_KEY)
                    .validation(Plan.PlanValidationType.MANUAL)
                    .createdAt(Date.from(Instant.parse("2020-02-01T20:22:02.00Z")))
                    .updatedAt(Date.from(Instant.parse("2020-02-02T20:22:02.00Z")))
                    .publishedAt(Date.from(Instant.parse("2020-02-03T20:22:02.00Z")))
                    .closedAt(Date.from(Instant.parse("2020-02-04T20:22:02.00Z")))
                    .commentMessage("my-comment-message")
                    .build()
            );
            // When
            final SimpleApplicationHookContextForTest applicationHookContext = new SimpleApplicationHookContextForTest(
                APPLICATION_ID,
                Map.of(HookContextEntry.PLAN_ID, "plan-id")
            );
            service.triggerApplicationNotification(ORGANIZATION_ID, ENVIRONMENT_ID, applicationHookContext);

            // Then
            verify(notifierService).trigger(
                eq(new ExecutionContext(ORGANIZATION_ID, ENVIRONMENT_ID)),
                eq(ApplicationHook.SUBSCRIPTION_CLOSED),
                eq(APPLICATION_ID),
                paramsCaptor.capture(),
                eq(Collections.emptyList())
            );
            var params = paramsCaptor.getValue();
            assertThat(params).containsEntry(
                "plan",
                PlanNotificationTemplateData.builder()
                    .id("plan-id")
                    .name("plan")
                    .description("plan-description")
                    .order(1)
                    .createdAt(Date.from(Instant.parse("2020-02-01T20:22:02.00Z")))
                    .updatedAt(Date.from(Instant.parse("2020-02-02T20:22:02.00Z")))
                    .publishedAt(Date.from(Instant.parse("2020-02-03T20:22:02.00Z")))
                    .closedAt(Date.from(Instant.parse("2020-02-04T20:22:02.00Z")))
                    .security("API_KEY")
                    .validation("MANUAL")
                    .commentMessage("my-comment-message")
                    .build()
            );
        }

        @Test
        public void should_fetch_push_plan_notification_data() {
            // Given
            givenExistingApi(anApi().withId(API_ID), PrimaryOwnerEntity.builder().id(USER_ID).build());

            givenExistingPlan(
                Plan.builder()
                    .id("plan-id")
                    .referenceId(API_ID)
                    .name("plan")
                    .description("plan-description")
                    .order(1)
                    .mode(Plan.PlanMode.PUSH)
                    .validation(Plan.PlanValidationType.MANUAL)
                    .createdAt(Date.from(Instant.parse("2020-02-01T20:22:02.00Z")))
                    .updatedAt(Date.from(Instant.parse("2020-02-02T20:22:02.00Z")))
                    .publishedAt(Date.from(Instant.parse("2020-02-03T20:22:02.00Z")))
                    .closedAt(Date.from(Instant.parse("2020-02-04T20:22:02.00Z")))
                    .commentMessage("my-comment-message")
                    .build()
            );
            // When
            final SimpleApplicationHookContextForTest applicationHookContext = new SimpleApplicationHookContextForTest(
                APPLICATION_ID,
                Map.of(HookContextEntry.PLAN_ID, "plan-id")
            );
            service.triggerApplicationNotification(ORGANIZATION_ID, ENVIRONMENT_ID, applicationHookContext);

            // Then
            verify(notifierService).trigger(
                eq(new ExecutionContext(ORGANIZATION_ID, ENVIRONMENT_ID)),
                eq(ApplicationHook.SUBSCRIPTION_CLOSED),
                eq(APPLICATION_ID),
                paramsCaptor.capture(),
                eq(Collections.emptyList())
            );
            var params = paramsCaptor.getValue();
            assertThat(params).containsEntry(
                "plan",
                PlanNotificationTemplateData.builder()
                    .id("plan-id")
                    .name("plan")
                    .description("plan-description")
                    .order(1)
                    .createdAt(Date.from(Instant.parse("2020-02-01T20:22:02.00Z")))
                    .updatedAt(Date.from(Instant.parse("2020-02-02T20:22:02.00Z")))
                    .publishedAt(Date.from(Instant.parse("2020-02-03T20:22:02.00Z")))
                    .closedAt(Date.from(Instant.parse("2020-02-04T20:22:02.00Z")))
                    .validation("MANUAL")
                    .commentMessage("my-comment-message")
                    .build()
            );
        }

        @Test
        public void should_fetch_subscription_notification_data() {
            // Given
            givenExistingApi(anApi().withId(API_ID), PrimaryOwnerEntity.builder().id(USER_ID).build());

            givenExistingSubscription(
                Subscription.builder()
                    .id("subscription-id")
                    .request("my-request")
                    .reason("my-reason")
                    .status(Subscription.Status.ACCEPTED)
                    .build()
            );
            // When
            var hook = new SimpleApplicationHookContextForTest(APPLICATION_ID, Map.of(HookContextEntry.SUBSCRIPTION_ID, "subscription-id"));
            service.triggerApplicationNotification(ORGANIZATION_ID, ENVIRONMENT_ID, hook);

            // Then
            verify(notifierService).trigger(
                eq(new ExecutionContext(ORGANIZATION_ID, ENVIRONMENT_ID)),
                eq(ApplicationHook.SUBSCRIPTION_CLOSED),
                eq(APPLICATION_ID),
                paramsCaptor.capture(),
                eq(Collections.emptyList())
            );
            var params = paramsCaptor.getValue();
            assertThat(params).containsEntry(
                "subscription",
                SubscriptionNotificationTemplateData.builder()
                    .id("subscription-id")
                    .request("my-request")
                    .reason("my-reason")
                    .status("ACCEPTED")
                    .build()
            );
        }

        @Test
        public void should_send_notification_to_additional_recipient() {
            // Given
            givenExistingApplication(
                Application.builder()
                    .id(APPLICATION_ID)
                    .name("application-name")
                    .type(ApplicationType.SIMPLE)
                    .status(ApplicationStatus.ACTIVE)
                    .description("application-description")
                    .createdAt(Date.from(Instant.parse("2020-02-01T20:22:02.00Z")))
                    .updatedAt(Date.from(Instant.parse("2020-02-02T20:22:02.00Z")))
                    .apiKeyMode(ApiKeyMode.SHARED)
                    .build(),
                PrimaryOwnerEntity.builder().id(USER_ID_2).build()
            );

            // When
            final SimpleApplicationHookContextForTest applicationHookContext = new SimpleApplicationHookContextForTest(APPLICATION_ID);
            List<Recipient> additionalRecipients = List.of(new Recipient("EMAIL", "user@gravitee.io"));
            service.triggerApplicationNotification(ORGANIZATION_ID, ENVIRONMENT_ID, applicationHookContext, additionalRecipients);

            // Then
            verify(notifierService).trigger(
                eq(new ExecutionContext(ORGANIZATION_ID, ENVIRONMENT_ID)),
                eq(ApplicationHook.SUBSCRIPTION_CLOSED),
                eq(APPLICATION_ID),
                paramsCaptor.capture(),
                same(additionalRecipients)
            );
            var params = paramsCaptor.getValue();
            assertThat(params).containsEntry(
                "application",
                ApplicationNotificationTemplateData.builder()
                    .id("application-id")
                    .name("application-name")
                    .type("SIMPLE")
                    .status("ACTIVE")
                    .description("application-description")
                    .createdAt(Date.from(Instant.parse("2020-02-01T20:22:02.00Z")))
                    .updatedAt(Date.from(Instant.parse("2020-02-02T20:22:02.00Z")))
                    .primaryOwner(
                        PrimaryOwnerNotificationTemplateData.builder()
                            .id(USER_ID_2)
                            .email("jen.doe@gravitee.io")
                            .displayName("Jen Doe")
                            .type("USER")
                            .build()
                    )
                    .apiKeyMode("SHARED")
                    .build()
            );
        }

        static class SimpleApplicationHookContextForTest extends ApplicationHookContext {

            private final Map<HookContextEntry, String> properties;

            public SimpleApplicationHookContextForTest(String applicationId) {
                this(applicationId, new HashMap<>());
            }

            public SimpleApplicationHookContextForTest(String applicationId, Map<HookContextEntry, String> properties) {
                super(ApplicationHook.SUBSCRIPTION_CLOSED, applicationId);
                this.properties = properties;
            }

            @Override
            protected Map<HookContextEntry, String> getChildProperties() {
                return properties;
            }
        }
    }

    @Nested
    class TriggerPortalNotification {

        @Test
        public void should_fetch_portal_notification_data() {
            // Given
            var integration = givenExistingIntegration(IntegrationFixture.anIntegration().withId(INTEGRATION_ID));

            // When
            var portalHookContext = new SimplePortalHookContextForTest(Map.of(HookContextEntry.INTEGRATION_ID, INTEGRATION_ID));
            service.triggerPortalNotification(ORGANIZATION_ID, ENVIRONMENT_ID, portalHookContext);

            // Then
            verify(notifierService).trigger(
                eq(new ExecutionContext(ORGANIZATION_ID, ENVIRONMENT_ID)),
                eq(PortalHook.FEDERATED_APIS_INGESTION_COMPLETE),
                paramsCaptor.capture()
            );
            var params = paramsCaptor.getValue();
            assertThat(params).containsEntry(
                "integration",
                IntegrationNotificationTemplateData.builder()
                    .id(INTEGRATION_ID)
                    .name(integration.getName())
                    .provider(integration.getProvider())
                    .build()
            );
        }

        @Test
        public void should_fetch_user_notification_data() {
            // When
            var portalHookContext = new SimplePortalHookContextForTest(Map.of(HookContextEntry.USER_ID, USER_ID));
            service.triggerPortalNotification(ORGANIZATION_ID, ENVIRONMENT_ID, portalHookContext);

            // Then
            verify(notifierService).trigger(
                eq(new ExecutionContext(ORGANIZATION_ID, ENVIRONMENT_ID)),
                eq(PortalHook.FEDERATED_APIS_INGESTION_COMPLETE),
                paramsCaptor.capture()
            );
            assertThat(paramsCaptor.getValue()).containsEntry(
                "user",
                UserNotificationTemplateData.builder()
                    .id(USER_ID)
                    .firstname("Jane")
                    .lastname("Doe")
                    .displayName("Jane Doe")
                    .email("jane.doe@gravitee.io")
                    .build()
            );
        }

        @Test
        public void should_send_a_self_hosted_drop_to_the_given_recipients_with_the_messaging_service() {
            givenExistingIntegration(IntegrationFixture.anIntegration().withId(INTEGRATION_ID));
            var recipients = List.of(Recipient.portalUser("admin-id"), Recipient.email("admin@gio.test"));

            service.triggerPortalNotification(
                ORGANIZATION_ID,
                ENVIRONMENT_ID,
                new SelfHostedBrokerDroppedHookContext(INTEGRATION_ID, "ms-onprem"),
                recipients
            );

            verify(notifierService).trigger(
                eq(new ExecutionContext(ORGANIZATION_ID, ENVIRONMENT_ID)),
                eq(PortalHook.SELF_HOSTED_BROKER_DROPPED),
                paramsCaptor.capture(),
                eq(recipients)
            );
            assertThat(paramsCaptor.getValue()).containsEntry("messagingServiceId", "ms-onprem").containsKey("integration");
        }

        static class SimplePortalHookContextForTest extends PortalHookContext {

            private final Map<HookContextEntry, String> properties;

            public SimplePortalHookContextForTest(Map<HookContextEntry, String> properties) {
                super(PortalHook.FEDERATED_APIS_INGESTION_COMPLETE);
                this.properties = properties;
            }

            @Override
            protected Map<HookContextEntry, String> getChildProperties() {
                return properties;
            }
        }
    }

    @SneakyThrows
    private void givenExistingApi(Api api, PrimaryOwnerEntity primaryOwnerEntity) {
        givenExistingApi(api, primaryOwnerEntity, List.of());
    }

    @SneakyThrows
    private void givenExistingApi(Api api, PrimaryOwnerEntity primaryOwnerEntity, List<ApiMetadata> metadata) {
        lenient().when(apiRepository.findById(any())).thenReturn(Optional.empty());
        lenient().when(apiRepository.findById(api.getId())).thenReturn(Optional.of(api));

        membershipCrudService.initWith(List.of(anApiPrimaryOwnerUserMembership(API_ID, primaryOwnerEntity.id(), ORGANIZATION_ID)));

        apiMetadataQueryService.initWithApiMetadata(metadata);
    }

    @SneakyThrows
    private void givenExistingApplication(Application application, PrimaryOwnerEntity primaryOwnerEntity) {
        lenient().when(applicationRepository.findById(any())).thenReturn(Optional.empty());
        lenient().when(applicationRepository.findById(eq(application.getId()))).thenReturn(Optional.of(application));

        membershipCrudService.initWith(
            List.of(anApplicationPrimaryOwnerUserMembership(APPLICATION_ID, primaryOwnerEntity.id(), ORGANIZATION_ID))
        );
    }

    @SneakyThrows
    private void givenExistingPlan(Plan plan) {
        lenient().when(planRepository.findById(any())).thenReturn(Optional.empty());
        lenient().when(planRepository.findById(eq(plan.getId()))).thenReturn(Optional.of(plan));
    }

    @SneakyThrows
    private void givenExistingSubscription(Subscription subscription) {
        lenient().when(subscriptionRepository.findById(any())).thenReturn(Optional.empty());
        lenient().when(subscriptionRepository.findById(eq(subscription.getId()))).thenReturn(Optional.of(subscription));
    }

    @SneakyThrows
    private void givenExistingApiProduct(ApiProduct apiProduct) {
        lenient().when(apiProductsRepository.findById(any())).thenReturn(Optional.empty());
        lenient().when(apiProductsRepository.findById(eq(apiProduct.getId()))).thenReturn(Optional.of(apiProduct));
    }

    @SneakyThrows
    private Integration givenExistingIntegration(Integration integration) {
        lenient().when(integrationRepository.findByIntegrationId(any())).thenReturn(Optional.empty());
        lenient().when(integrationRepository.findByIntegrationId(eq(integration.getId()))).thenReturn(Optional.of(integration));

        return integration;
    }
}
