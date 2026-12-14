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
package io.gravitee.apim.core.subscription.domain_service;

import static fixtures.core.model.MembershipFixtures.anApplicationPrimaryOwnerUserMembership;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.assertj.core.api.Assertions.tuple;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import fixtures.ApplicationModelFixtures;
import fixtures.core.model.AuditInfoFixtures;
import fixtures.core.model.IntegrationFixture;
import fixtures.core.model.PlanFixtures;
import fixtures.core.model.SubscriptionFixtures;
import inmemory.*;
import io.gravitee.apim.core.api.model.Api;
import io.gravitee.apim.core.api_key.domain_service.GenerateApiKeyDomainService;
import io.gravitee.apim.core.api_key.model.ApiKeyEntity;
import io.gravitee.apim.core.audit.domain_service.AuditDomainService;
import io.gravitee.apim.core.audit.model.AuditEntity;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.audit.model.event.SubscriptionAuditEvent;
import io.gravitee.apim.core.exception.ValidationDomainException;
import io.gravitee.apim.core.integration.exception.IntegrationAgentRefusedException;
import io.gravitee.apim.core.integration.exception.IntegrationSubscriptionException;
import io.gravitee.apim.core.integration.model.IntegrationAgentState;
import io.gravitee.apim.core.integration.model.IntegrationSubscription;
import io.gravitee.apim.core.membership.domain_service.ApplicationPrimaryOwnerDomainService;
import io.gravitee.apim.core.notification.model.Recipient;
import io.gravitee.apim.core.notification.model.hook.ApiHookContext;
import io.gravitee.apim.core.notification.model.hook.ApplicationHookContext;
import io.gravitee.apim.core.notification.model.hook.HookContextEntry;
import io.gravitee.apim.core.notification.model.hook.SubscriptionAcceptedApiHookContext;
import io.gravitee.apim.core.notification.model.hook.SubscriptionAcceptedApiProductHookContext;
import io.gravitee.apim.core.notification.model.hook.SubscriptionAcceptedApplicationHookContext;
import io.gravitee.apim.core.notification.model.hook.SubscriptionRejectedApiHookContext;
import io.gravitee.apim.core.notification.model.hook.SubscriptionRejectedApplicationHookContext;
import io.gravitee.apim.core.plan.model.Plan;
import io.gravitee.apim.core.subscription.exception.FederatedMtlsApprovalHeldException;
import io.gravitee.apim.core.subscription.model.FederatedSubscriptionMetadata;
import io.gravitee.apim.core.subscription.model.SubscriptionEntity;
import io.gravitee.apim.core.subscription.model.SubscriptionReferenceType;
import io.gravitee.apim.core.user.model.BaseUserEntity;
import io.gravitee.apim.infra.json.jackson.JacksonJsonDiffProcessor;
import io.gravitee.common.utils.TimeProvider;
import io.gravitee.definition.model.DefinitionVersion;
import io.gravitee.definition.model.federation.FederatedApi;
import io.gravitee.definition.model.federation.FederatedPlan;
import io.gravitee.definition.model.federation.SubscriptionParameter;
import io.gravitee.definition.model.v4.plan.PlanSecurity;
import io.gravitee.definition.model.v4.plan.PlanStatus;
import io.gravitee.rest.api.model.BaseApplicationEntity;
import io.gravitee.rest.api.model.PrimaryOwnerEntity;
import io.gravitee.rest.api.model.context.OriginContext;
import io.gravitee.rest.api.service.common.UuidString;
import io.gravitee.rest.api.service.exceptions.ApplicationPrimaryOwnerSuspendedException;
import io.reactivex.rxjava3.core.Single;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

class AcceptSubscriptionDomainServiceTest {

    private static final Instant INSTANT_NOW = Instant.parse("2023-10-22T10:15:30Z");
    private static final String ORGANIZATION_ID = "organization-id";
    private static final String ENVIRONMENT_ID = "environment-id";
    private static final String USER_ID = "user-id";

    private static final Plan PLAN_CLOSED = PlanFixtures.aPlanHttpV4()
        .toBuilder()
        .id("plan-closed")
        .build()
        .setPlanStatus(PlanStatus.CLOSED);
    private static final Plan PLAN_PUBLISHED = PlanFixtures.HttpV4.anApiKey()
        .toBuilder()
        .id("plan-published")
        .build()
        .setPlanStatus(PlanStatus.PUBLISHED);
    private static final Plan PUSH_PLAN = PlanFixtures.HttpV4.aPushPlan()
        .toBuilder()
        .id("plan-push")
        .build()
        .setPlanStatus(PlanStatus.PUBLISHED);

    private static final ZonedDateTime STARTING_AT = Instant.parse("2020-02-03T20:22:02.00Z").atZone(ZoneId.systemDefault());
    private static final ZonedDateTime ENDING_AT = Instant.parse("2024-02-01T20:22:02.00Z").atZone(ZoneId.systemDefault());
    private static final String REASON = "Subscription accepted";

    private static final String APPLICATION_ID = "application-id";
    private static final String API_PRODUCT_ID = "api-product-id";

    private static final AuditInfo AUDIT_INFO = AuditInfoFixtures.anAuditInfo(ORGANIZATION_ID, ENVIRONMENT_ID, USER_ID);

    SubscriptionCrudServiceInMemory subscriptionCrudService = new SubscriptionCrudServiceInMemory();

    AuditCrudServiceInMemory auditCrudServiceInMemory = new AuditCrudServiceInMemory();
    ApiCrudServiceInMemory apiCrudService = new ApiCrudServiceInMemory();
    PlanCrudServiceInMemory planCrudService = new PlanCrudServiceInMemory();
    TriggerNotificationDomainServiceInMemory triggerNotificationDomainService = new TriggerNotificationDomainServiceInMemory();
    UserCrudServiceInMemory userCrudService = new UserCrudServiceInMemory();
    ApiKeyCrudServiceInMemory apiKeyCrudService = new ApiKeyCrudServiceInMemory();
    ApplicationCrudServiceInMemory applicationCrudService = new ApplicationCrudServiceInMemory();
    IntegrationAgentInMemory integrationAgent = new IntegrationAgentInMemory();
    GroupQueryServiceInMemory groupQueryService = new GroupQueryServiceInMemory();
    MembershipQueryServiceInMemory membershipQueryService = new MembershipQueryServiceInMemory();
    RoleQueryServiceInMemory roleQueryService = new RoleQueryServiceInMemory();
    MetadataCrudServiceInMemory metadataCrudService = new MetadataCrudServiceInMemory();
    IntegrationCrudServiceInMemory integrationCrudService = new IntegrationCrudServiceInMemory();
    AcceptSubscriptionDomainService cut;

    @BeforeAll
    static void init() {
        UuidString.overrideGenerator(() -> "generated-id");
        TimeProvider.overrideClock(Clock.fixed(INSTANT_NOW, ZoneId.systemDefault()));
    }

    private final FakeFederatedMtlsApproval federatedMtlsApproval = new FakeFederatedMtlsApproval();
    private final List<SubscriptionEntity> watchedAfterSubscribe = new ArrayList<>();
    private final List<String> endedHolds = new ArrayList<>();
    private AuditDomainService auditDomainService;
    private GenerateApiKeyDomainService generateApiKeyDomainService;
    private ApplicationPrimaryOwnerDomainService applicationPrimaryOwnerDomainService;

    @BeforeEach
    void setUp() {
        auditDomainService = new AuditDomainService(auditCrudServiceInMemory, userCrudService, new JacksonJsonDiffProcessor());

        generateApiKeyDomainService = new GenerateApiKeyDomainService(
            apiKeyCrudService,
            new ApiKeyQueryServiceInMemory(apiKeyCrudService),
            applicationCrudService,
            auditDomainService,
            new ParametersQueryServiceInMemory()
        );

        applicationPrimaryOwnerDomainService = new ApplicationPrimaryOwnerDomainService(
            groupQueryService,
            membershipQueryService,
            roleQueryService,
            userCrudService
        );

        cut = new AcceptSubscriptionDomainService(
            subscriptionCrudService,
            auditDomainService,
            apiCrudService,
            applicationCrudService,
            planCrudService,
            generateApiKeyDomainService,
            integrationAgent,
            triggerNotificationDomainService,
            userCrudService,
            applicationPrimaryOwnerDomainService,
            metadataCrudService,
            integrationCrudService
        );
        cut.setFederatedMtlsApprovalDomainService(federatedMtlsApproval);
        cut.setFederatedSubscribeLeftoverWatch(watchedAfterSubscribe::add);
        cut.setFederatedMtlsWithdrawalDomainService(new FakeFederatedMtlsWithdrawal());

        planCrudService.initWith(List.of(PLAN_CLOSED, PLAN_PUBLISHED, PUSH_PLAN));

        membershipQueryService.initWith(List.of(anApplicationPrimaryOwnerUserMembership(APPLICATION_ID, USER_ID, ORGANIZATION_ID)));
        applicationCrudService.initWith(
            List.of(
                ApplicationModelFixtures.anApplicationEntity()
                    .toBuilder()
                    .id(APPLICATION_ID)
                    .primaryOwner(PrimaryOwnerEntity.builder().id(USER_ID).displayName("Jane").build())
                    .build()
            )
        );
        roleQueryService.resetSystemRoles(ORGANIZATION_ID);
        userCrudService.initWith(
            List.of(BaseUserEntity.builder().id(USER_ID).firstname("Jane").lastname("Doe").email("jane.doe@gravitee.io").build())
        );
    }

    @AfterEach
    void tearDown() {
        Stream.of(
            apiCrudService,
            apiKeyCrudService,
            applicationCrudService,
            auditCrudServiceInMemory,
            integrationAgent,
            planCrudService,
            subscriptionCrudService,
            userCrudService
        ).forEach(InMemoryAlternative::reset);
        triggerNotificationDomainService.reset();
    }

    @AfterAll
    static void afterAll() {
        UuidString.reset();
        TimeProvider.overrideClock(Clock.systemDefaultZone());
    }

    @Test
    void should_throw_when_null_subscription() {
        assertThatThrownBy(() -> accept(null, PLAN_PUBLISHED))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessage("Subscription should not be null");
    }

    @Test
    void should_accept_subscription() {
        // Given
        SubscriptionEntity subscription = givenExistingSubscription(
            SubscriptionFixtures.aSubscription()
                .toBuilder()
                .subscribedBy("subscriber")
                .planId(PLAN_PUBLISHED.getId())
                .applicationId(APPLICATION_ID)
                .status(SubscriptionEntity.Status.PENDING)
                .build()
        );

        // When
        final SubscriptionEntity result = accept(subscription, PLAN_PUBLISHED);

        // Then
        SoftAssertions.assertSoftly(softly -> {
            softly.assertThat(result.getId()).isEqualTo("subscription-id");
            softly.assertThat(result.getStatus()).isEqualTo(SubscriptionEntity.Status.ACCEPTED);
        });

        assertThat(auditCrudServiceInMemory.storage())
            .usingRecursiveFieldByFieldElementComparatorIgnoringFields("createdAt", "patch")
            .contains(
                new AuditEntity(
                    "generated-id",
                    ORGANIZATION_ID,
                    ENVIRONMENT_ID,
                    AuditEntity.AuditReferenceType.API,
                    "api-id",
                    USER_ID,
                    Map.of("APPLICATION", "application-id"),
                    SubscriptionAuditEvent.SUBSCRIPTION_UPDATED.name(),
                    ZonedDateTime.now(),
                    ""
                ),
                new AuditEntity(
                    "generated-id",
                    ORGANIZATION_ID,
                    ENVIRONMENT_ID,
                    AuditEntity.AuditReferenceType.APPLICATION,
                    "application-id",
                    USER_ID,
                    Map.of("API", "api-id"),
                    SubscriptionAuditEvent.SUBSCRIPTION_UPDATED.name(),
                    ZonedDateTime.now(),
                    ""
                )
            );
    }

    @Test
    void should_accept_a_subscription_with_no_dates_reason_or_custom_key() {
        SubscriptionEntity subscription = givenExistingSubscription(
            SubscriptionFixtures.aSubscription()
                .toBuilder()
                .planId(PLAN_PUBLISHED.getId())
                .applicationId(APPLICATION_ID)
                .status(SubscriptionEntity.Status.PENDING)
                .build()
        );

        SubscriptionEntity result = cut.accept(subscription, PLAN_PUBLISHED, AUDIT_INFO);

        assertThat(result.getStatus()).isEqualTo(SubscriptionEntity.Status.ACCEPTED);
        assertThat(result.getReasonMessage()).isNull();
    }

    @Test
    void should_refuse_to_accept_a_subscription_of_an_application_whose_primary_owner_is_suspended() {
        givenApplicationPrimaryOwnerStatus("SUSPENDED");
        SubscriptionEntity subscription = givenExistingSubscription(
            SubscriptionFixtures.aSubscription()
                .toBuilder()
                .planId(PLAN_PUBLISHED.getId())
                .applicationId(APPLICATION_ID)
                .status(SubscriptionEntity.Status.PENDING)
                .build()
        );

        assertThatThrownBy(() -> accept(subscription, PLAN_PUBLISHED)).isInstanceOf(ApplicationPrimaryOwnerSuspendedException.class);
        assertThat(subscriptionCrudService.get(subscription.getId()).getStatus()).isEqualTo(SubscriptionEntity.Status.PENDING);
        assertThat(auditCrudServiceInMemory.storage()).isEmpty();
    }

    @Test
    void should_accept_the_subscription_again_once_the_primary_owner_is_reactivated() {
        givenApplicationPrimaryOwnerStatus("SUSPENDED");
        SubscriptionEntity subscription = givenExistingSubscription(
            SubscriptionFixtures.aSubscription()
                .toBuilder()
                .planId(PLAN_PUBLISHED.getId())
                .applicationId(APPLICATION_ID)
                .status(SubscriptionEntity.Status.PENDING)
                .build()
        );
        assertThatThrownBy(() -> accept(subscription, PLAN_PUBLISHED)).isInstanceOf(ApplicationPrimaryOwnerSuspendedException.class);

        givenApplicationPrimaryOwnerStatus("ACTIVE");

        assertThat(accept(subscription, PLAN_PUBLISHED).getStatus()).isEqualTo(SubscriptionEntity.Status.ACCEPTED);
    }

    @Test
    void should_preserve_metadata_when_accepting_subscription() {
        // Given
        var initialMetadata = Map.of("consumer_company", "Acme Corp", "consumer_department", "Engineering");
        SubscriptionEntity subscription = givenExistingSubscription(
            SubscriptionFixtures.aSubscription()
                .toBuilder()
                .subscribedBy("subscriber")
                .planId(PLAN_PUBLISHED.getId())
                .applicationId(APPLICATION_ID)
                .status(SubscriptionEntity.Status.PENDING)
                .metadata(initialMetadata)
                .build()
        );

        // When
        final SubscriptionEntity result = accept(subscription, PLAN_PUBLISHED);

        // Then
        SoftAssertions.assertSoftly(softly -> {
            softly.assertThat(result.getId()).isEqualTo("subscription-id");
            softly.assertThat(result.getStatus()).isEqualTo(SubscriptionEntity.Status.ACCEPTED);
            softly.assertThat(result.getMetadata()).isEqualTo(initialMetadata);
        });
    }

    @Test
    void should_generated_key_for_API_Key_plan() {
        // Given
        SubscriptionEntity subscription = givenExistingSubscription(
            SubscriptionFixtures.aSubscription()
                .toBuilder()
                .subscribedBy("subscriber")
                .planId(PLAN_PUBLISHED.getId())
                .applicationId(APPLICATION_ID)
                .status(SubscriptionEntity.Status.PENDING)
                .build()
        );

        // When
        accept(subscription, PLAN_PUBLISHED);

        // Then
        assertThat(apiKeyCrudService.storage()).containsOnly(
            ApiKeyEntity.builder()
                .id("generated-id")
                .applicationId(subscription.getApplicationId())
                .createdAt(INSTANT_NOW.atZone(ZoneId.systemDefault()))
                .updatedAt(INSTANT_NOW.atZone(ZoneId.systemDefault()))
                .key("generated-id")
                .subscriptions(List.of(subscription.getId()))
                .expireAt(ENDING_AT)
                .build()
        );
    }

    @Test
    void should_not_generated_key_for_not_API_Key_plan() {
        // Given
        SubscriptionEntity subscription = givenExistingSubscription(
            SubscriptionFixtures.aSubscription()
                .toBuilder()
                .subscribedBy("subscriber")
                .planId(PUSH_PLAN.getId())
                .applicationId(APPLICATION_ID)
                .status(SubscriptionEntity.Status.PENDING)
                .build()
        );

        // When
        accept(subscription, PUSH_PLAN);

        // Then
        assertThat(apiKeyCrudService.storage()).isEmpty();
    }

    @Test
    void should_trigger_notifications_for_API_and_Application_owners() {
        // Given
        SubscriptionEntity subscription = givenExistingSubscription(
            SubscriptionFixtures.aSubscription()
                .toBuilder()
                .subscribedBy("subscriber")
                .planId(PLAN_PUBLISHED.getId())
                .status(SubscriptionEntity.Status.PENDING)
                .build()
        );

        // When
        accept(subscription, PLAN_PUBLISHED);

        // Then
        assertThat(triggerNotificationDomainService.getHookNotifications()).containsExactly(
            new SubscriptionAcceptedApiHookContext("api-id", "application-id", "plan-published", "subscription-id", USER_ID)
        );

        assertThat(triggerNotificationDomainService.getApplicationNotifications()).containsExactly(
            new TriggerNotificationDomainServiceInMemory.ApplicationNotification(
                new SubscriptionAcceptedApplicationHookContext(
                    "application-id",
                    SubscriptionReferenceType.API,
                    "api-id",
                    "plan-published",
                    "subscription-id",
                    USER_ID
                )
            )
        );
    }

    @Test
    void should_trigger_api_product_hooks_and_audits_when_accepting_subscription_on_api_product() {
        SubscriptionEntity subscription = givenExistingSubscription(
            SubscriptionFixtures.aSubscription()
                .toBuilder()
                .referenceId(API_PRODUCT_ID)
                .referenceType(SubscriptionReferenceType.API_PRODUCT)
                .subscribedBy("subscriber")
                .planId(PLAN_PUBLISHED.getId())
                .applicationId(APPLICATION_ID)
                .status(SubscriptionEntity.Status.PENDING)
                .build()
        );

        accept(subscription, PLAN_PUBLISHED);

        assertThat(triggerNotificationDomainService.getHookNotifications()).containsExactly(
            new SubscriptionAcceptedApiProductHookContext(
                API_PRODUCT_ID,
                APPLICATION_ID,
                PLAN_PUBLISHED.getId(),
                "subscription-id",
                USER_ID
            )
        );
        assertThat(triggerNotificationDomainService.getApplicationNotifications()).containsExactly(
            new TriggerNotificationDomainServiceInMemory.ApplicationNotification(
                new SubscriptionAcceptedApplicationHookContext(
                    APPLICATION_ID,
                    SubscriptionReferenceType.API_PRODUCT,
                    API_PRODUCT_ID,
                    PLAN_PUBLISHED.getId(),
                    "subscription-id",
                    USER_ID
                )
            )
        );

        assertThat(auditCrudServiceInMemory.storage())
            .usingRecursiveFieldByFieldElementComparatorIgnoringFields("createdAt", "patch")
            .contains(
                new AuditEntity(
                    "generated-id",
                    ORGANIZATION_ID,
                    ENVIRONMENT_ID,
                    AuditEntity.AuditReferenceType.API_PRODUCT,
                    API_PRODUCT_ID,
                    USER_ID,
                    Map.of("APPLICATION", "application-id"),
                    SubscriptionAuditEvent.SUBSCRIPTION_UPDATED.name(),
                    ZonedDateTime.now(),
                    ""
                ),
                new AuditEntity(
                    "generated-id",
                    ORGANIZATION_ID,
                    ENVIRONMENT_ID,
                    AuditEntity.AuditReferenceType.APPLICATION,
                    "application-id",
                    USER_ID,
                    Map.of("API_PRODUCT", API_PRODUCT_ID),
                    SubscriptionAuditEvent.SUBSCRIPTION_UPDATED.name(),
                    ZonedDateTime.now(),
                    ""
                )
            );
    }

    @Test
    void should_accept_oauth2_api_product_subscription_without_generating_an_api_key() {
        Plan oauth2Plan = PLAN_PUBLISHED.toBuilder()
            .id("oauth2-plan")
            .planDefinitionHttpV4(
                PLAN_PUBLISHED.getPlanDefinitionHttpV4()
                    .toBuilder()
                    .id("oauth2-plan")
                    .security(PlanSecurity.builder().type("oauth2").build())
                    .build()
            )
            .build();
        SubscriptionEntity subscription = givenExistingSubscription(
            SubscriptionFixtures.aSubscription()
                .toBuilder()
                .referenceId(API_PRODUCT_ID)
                .referenceType(SubscriptionReferenceType.API_PRODUCT)
                .subscribedBy("subscriber")
                .planId(oauth2Plan.getId())
                .applicationId(APPLICATION_ID)
                .status(SubscriptionEntity.Status.PENDING)
                .build()
        );

        SubscriptionEntity accepted = accept(subscription, oauth2Plan);

        assertThat(accepted.getStatus()).isEqualTo(SubscriptionEntity.Status.ACCEPTED);
        assertThat(apiKeyCrudService.storage()).isEmpty();
        assertThat(triggerNotificationDomainService.getHookNotifications()).containsExactly(
            new SubscriptionAcceptedApiProductHookContext(API_PRODUCT_ID, APPLICATION_ID, oauth2Plan.getId(), "subscription-id", USER_ID)
        );
        assertThat(triggerNotificationDomainService.getApplicationNotifications()).containsExactly(
            new TriggerNotificationDomainServiceInMemory.ApplicationNotification(
                new SubscriptionAcceptedApplicationHookContext(
                    APPLICATION_ID,
                    SubscriptionReferenceType.API_PRODUCT,
                    API_PRODUCT_ID,
                    oauth2Plan.getId(),
                    "subscription-id",
                    USER_ID
                )
            )
        );
    }

    @Test
    void should_trigger_notifications_for_subscriber_when_it_has_email() {
        // Given
        SubscriptionEntity subscription = givenExistingSubscription(
            SubscriptionFixtures.aSubscription()
                .toBuilder()
                .subscribedBy("subscriber")
                .planId(PLAN_PUBLISHED.getId())
                .status(SubscriptionEntity.Status.PENDING)
                .build()
        );
        userCrudService.initWith(List.of(BaseUserEntity.builder().id("subscriber").email("subscriber@mail.fake").build()));

        // When
        accept(subscription, PLAN_PUBLISHED);

        // Then
        assertThat(triggerNotificationDomainService.getApplicationNotifications()).contains(
            new TriggerNotificationDomainServiceInMemory.ApplicationNotification(
                new Recipient("EMAIL", "subscriber@mail.fake"),
                new SubscriptionAcceptedApplicationHookContext(
                    "application-id",
                    SubscriptionReferenceType.API,
                    "api-id",
                    "plan-published",
                    "subscription-id",
                    USER_ID
                )
            )
        );
    }

    @Test
    void should_strip_the_subscriber_email_before_notifying_it() {
        SubscriptionEntity subscription = givenExistingSubscription(
            SubscriptionFixtures.aSubscription()
                .toBuilder()
                .subscribedBy("subscriber")
                .planId(PLAN_PUBLISHED.getId())
                .status(SubscriptionEntity.Status.PENDING)
                .build()
        );
        userCrudService.initWith(List.of(BaseUserEntity.builder().id("subscriber").email(" subscriber@mail.fake\t").build()));

        accept(subscription, PLAN_PUBLISHED);

        assertThat(triggerNotificationDomainService.getApplicationNotifications())
            .extracting(TriggerNotificationDomainServiceInMemory.ApplicationNotification::recipient)
            .containsOnlyOnce(Recipient.email("subscriber@mail.fake"));
    }

    @Test
    void should_not_notify_a_subscriber_whose_email_is_blank() {
        SubscriptionEntity subscription = givenExistingSubscription(
            SubscriptionFixtures.aSubscription()
                .toBuilder()
                .subscribedBy("subscriber")
                .planId(PLAN_PUBLISHED.getId())
                .status(SubscriptionEntity.Status.PENDING)
                .build()
        );
        userCrudService.initWith(List.of(BaseUserEntity.builder().id("subscriber").email("  ").build()));

        accept(subscription, PLAN_PUBLISHED);

        assertThat(triggerNotificationDomainService.getApplicationNotifications())
            .extracting(TriggerNotificationDomainServiceInMemory.ApplicationNotification::recipient)
            .noneMatch(recipient -> Recipient.EMAIL_TYPE.equals(recipient.type()));
    }

    @Nested
    class FederatedSubscription {

        @ParameterizedTest
        @ValueSource(strings = { "api-key", "oauth2" })
        void should_trigger_notifications_for_federated_subscriber_when_it_has_email(String securityType) {
            // Given
            Plan plan = PlanFixtures.HttpV4.anApiKey()
                .toBuilder()
                .definitionVersion(DefinitionVersion.FEDERATED)
                .id("plan-published")
                .federatedPlanDefinition(FederatedPlan.builder().security(PlanSecurity.builder().type(securityType).build()).build())
                .build()
                .setPlanStatus(PlanStatus.PUBLISHED);
            SubscriptionEntity subscription = givenExistingSubscription(
                SubscriptionFixtures.aSubscription()
                    .toBuilder()
                    .subscribedBy("subscriber")
                    .planId(plan.getId())
                    .status(SubscriptionEntity.Status.PENDING)
                    .build()
            );
            userCrudService.initWith(List.of(BaseUserEntity.builder().id("subscriber").email("subscriber@mail.fake").build()));
            apiCrudService.create(
                Api.builder().id(subscription.getApiId()).originContext(new OriginContext.Integration("integration-id")).build()
            );
            integrationCrudService.initWith(List.of(IntegrationFixture.anApiIntegration()));

            // When
            accept(subscription, plan);

            // Then
            assertThat(triggerNotificationDomainService.getApplicationNotifications()).contains(
                new TriggerNotificationDomainServiceInMemory.ApplicationNotification(
                    new Recipient("EMAIL", "subscriber@mail.fake"),
                    new SubscriptionAcceptedApplicationHookContext(
                        "application-id",
                        SubscriptionReferenceType.API,
                        subscription.getReferenceId(),
                        "plan-published",
                        "subscription-id",
                        USER_ID
                    )
                )
            );
        }

        @ParameterizedTest
        @ValueSource(strings = { "api-key", "oauth2" })
        void should_keep_subscription_form_metadata_along_with_integration_metadata_when_accepting(String securityType) {
            // Given
            Plan plan = PlanFixtures.HttpV4.anApiKey()
                .toBuilder()
                .definitionVersion(DefinitionVersion.FEDERATED)
                .id("plan-published")
                .federatedPlanDefinition(FederatedPlan.builder().security(PlanSecurity.builder().type(securityType).build()).build())
                .build()
                .setPlanStatus(PlanStatus.PUBLISHED);
            SubscriptionEntity subscription = givenExistingSubscription(
                SubscriptionFixtures.aSubscription()
                    .toBuilder()
                    .planId(plan.getId())
                    .status(SubscriptionEntity.Status.PENDING)
                    .metadata(Map.of("airport", "KABQ"))
                    .build()
            );
            apiCrudService.create(
                Api.builder().id(subscription.getApiId()).originContext(new OriginContext.Integration("integration-id")).build()
            );
            integrationCrudService.initWith(List.of(IntegrationFixture.anApiIntegration()));

            // When
            var result = accept(subscription, plan);

            // Then
            Map<String, String> expectedMetadata = Map.of("airport", "KABQ", "key", "value");
            SoftAssertions.assertSoftly(softly -> {
                softly.assertThat(result.getStatus()).isEqualTo(SubscriptionEntity.Status.ACCEPTED);
                softly.assertThat(result.getMetadata()).isEqualTo(expectedMetadata);
                softly.assertThat(subscriptionCrudService.get(subscription.getId()).getMetadata()).isEqualTo(expectedMetadata);
            });
        }

        @Test
        void should_send_the_whole_subscription_with_its_form_values_to_the_agent() {
            Plan plan = givenAFederatedPlan();
            SubscriptionEntity subscription = givenAPendingFederatedSubscriptionWithFormValues(plan);

            accept(subscription, plan);

            assertThat(integrationAgent.subscribedSubscriptions("integration-id"))
                .extracting(SubscriptionEntity::getId, SubscriptionEntity::getMetadata)
                .containsExactly(tuple(subscription.getId(), Map.of("airport", "KABQ")));
        }

        @Test
        void should_reject_the_subscription_with_the_agent_reason_when_the_agent_cannot_take_subscription_values() {
            Plan plan = givenAFederatedPlan();
            SubscriptionEntity subscription = givenAPendingFederatedSubscriptionWithFormValues(plan);
            var reason =
                "The federation agent of this API does not support subscription form values yet. Please contact the API administrator.";
            integrationAgent.configureSubscriptionFailureFor("integration-id", new IntegrationSubscriptionException(reason));

            var result = accept(subscription, plan);

            SoftAssertions.assertSoftly(softly -> {
                softly.assertThat(result.getStatus()).isEqualTo(SubscriptionEntity.Status.REJECTED);
                softly.assertThat(result.getReasonMessage()).isEqualTo(reason);
                softly
                    .assertThat(subscriptionCrudService.get(subscription.getId()).getStatus())
                    .isEqualTo(SubscriptionEntity.Status.REJECTED);
            });
        }

        private Plan givenAFederatedPlan() {
            return PlanFixtures.HttpV4.anApiKey()
                .toBuilder()
                .definitionVersion(DefinitionVersion.FEDERATED)
                .id("plan-published")
                .federatedPlanDefinition(FederatedPlan.builder().security(PlanSecurity.builder().type("api-key").build()).build())
                .build()
                .setPlanStatus(PlanStatus.PUBLISHED);
        }

        private SubscriptionEntity givenAPendingFederatedSubscriptionWithFormValues(Plan plan) {
            SubscriptionEntity subscription = givenExistingSubscription(
                SubscriptionFixtures.aSubscription()
                    .toBuilder()
                    .planId(plan.getId())
                    .status(SubscriptionEntity.Status.PENDING)
                    .metadata(Map.of("airport", "KABQ"))
                    .build()
            );
            apiCrudService.create(
                Api.builder().id(subscription.getApiId()).originContext(new OriginContext.Integration("integration-id")).build()
            );
            integrationCrudService.initWith(List.of(IntegrationFixture.anApiIntegration()));
            return subscription;
        }

        @Test
        void should_store_the_identity_returned_by_the_agent_as_confirmed() {
            // Given
            Plan plan = PlanFixtures.HttpV4.anApiKey()
                .toBuilder()
                .definitionVersion(DefinitionVersion.FEDERATED)
                .id("plan-published")
                .federatedPlanDefinition(FederatedPlan.builder().security(PlanSecurity.builder().type("oauth2").build()).build())
                .build()
                .setPlanStatus(PlanStatus.PUBLISHED);
            SubscriptionEntity subscription = givenExistingSubscription(
                SubscriptionFixtures.aSubscription().toBuilder().planId(plan.getId()).status(SubscriptionEntity.Status.PENDING).build()
            );
            apiCrudService.create(
                Api.builder().id(subscription.getApiId()).originContext(new OriginContext.Integration("integration-id")).build()
            );
            integrationCrudService.initWith(List.of(IntegrationFixture.anApiIntegration()));
            integrationAgent.configureSubscriptionIdentityFor(
                "integration-id",
                new IntegrationSubscription.Identity("registration-id", "access-request-id", "organization-id")
            );

            // When
            accept(subscription, plan);

            // Then
            assertThat(subscriptionCrudService.get(subscription.getId())).satisfies(accepted -> {
                assertThat(accepted.getStatus()).isEqualTo(SubscriptionEntity.Status.ACCEPTED);
                assertThat(accepted.getMetadata()).containsExactlyInAnyOrderEntriesOf(
                    Map.of(
                        "metadata1",
                        "value1",
                        "key",
                        "value",
                        "registrationId",
                        "registration-id",
                        "accessRequestId",
                        "access-request-id",
                        "identityConfirmed",
                        "true"
                    )
                );
            });
        }

        @Test
        void should_not_take_the_marks_only_apim_writes_from_the_agent() {
            // Given
            Plan plan = PlanFixtures.HttpV4.anApiKey()
                .toBuilder()
                .definitionVersion(DefinitionVersion.FEDERATED)
                .id("plan-published")
                .federatedPlanDefinition(FederatedPlan.builder().security(PlanSecurity.builder().type("oauth2").build()).build())
                .build()
                .setPlanStatus(PlanStatus.PUBLISHED);
            SubscriptionEntity subscription = givenExistingSubscription(
                SubscriptionFixtures.aSubscription().toBuilder().planId(plan.getId()).status(SubscriptionEntity.Status.PENDING).build()
            );
            apiCrudService.create(
                Api.builder().id(subscription.getApiId()).originContext(new OriginContext.Integration("integration-id")).build()
            );
            integrationCrudService.initWith(List.of(IntegrationFixture.anApiIntegration()));
            integrationAgent.configureSubscriptionMetadataFor(
                "integration-id",
                Map.of("closeRequestedAt", "1", "closedInGraviteeOnly", "true", "subscribeCommandSentAt", "1")
            );

            // When
            accept(subscription, plan);

            // Then
            assertThat(subscriptionCrudService.get(subscription.getId())).satisfies(accepted -> {
                assertThat(accepted.getStatus()).isEqualTo(SubscriptionEntity.Status.ACCEPTED);
                assertThat(accepted.getMetadata()).containsExactlyInAnyOrderEntriesOf(Map.of("metadata1", "value1", "key", "value"));
            });
        }

        @Test
        void should_store_no_metadata_when_the_agent_replies_without_any() {
            // Given
            Plan plan = PlanFixtures.HttpV4.anApiKey()
                .toBuilder()
                .definitionVersion(DefinitionVersion.FEDERATED)
                .id("plan-published")
                .federatedPlanDefinition(FederatedPlan.builder().security(PlanSecurity.builder().type("oauth2").build()).build())
                .build()
                .setPlanStatus(PlanStatus.PUBLISHED);
            SubscriptionEntity subscription = givenExistingSubscription(
                SubscriptionFixtures.aSubscription()
                    .toBuilder()
                    .planId(plan.getId())
                    .status(SubscriptionEntity.Status.PENDING)
                    .metadata(null)
                    .build()
            );
            apiCrudService.create(
                Api.builder().id(subscription.getApiId()).originContext(new OriginContext.Integration("integration-id")).build()
            );
            integrationCrudService.initWith(List.of(IntegrationFixture.anApiIntegration()));
            integrationAgent.configureReplyWithoutMetadataFor("integration-id");

            // When
            accept(subscription, plan);

            // Then
            assertThat(subscriptionCrudService.get(subscription.getId())).satisfies(accepted -> {
                assertThat(accepted.getStatus()).isEqualTo(SubscriptionEntity.Status.ACCEPTED);
                assertThat(accepted.getMetadata()).isNull();
            });
        }

        @Test
        void should_trigger_rejection_notifications_for_subscriber_when_the_integration_fails() {
            // Given
            Plan plan = PlanFixtures.HttpV4.anApiKey()
                .toBuilder()
                .definitionVersion(DefinitionVersion.FEDERATED)
                .id("plan-published")
                .federatedPlanDefinition(FederatedPlan.builder().security(PlanSecurity.builder().type("api-key").build()).build())
                .build()
                .setPlanStatus(PlanStatus.PUBLISHED);
            SubscriptionEntity subscription = givenExistingSubscription(
                SubscriptionFixtures.aSubscription()
                    .toBuilder()
                    .subscribedBy("subscriber")
                    .planId(plan.getId())
                    .status(SubscriptionEntity.Status.PENDING)
                    .build()
            );
            userCrudService.initWith(List.of(BaseUserEntity.builder().id("subscriber").email("subscriber@mail.fake").build()));
            apiCrudService.create(
                Api.builder().id(subscription.getApiId()).originContext(new OriginContext.Integration("integration-id")).build()
            );
            integrationCrudService.initWith(List.of(IntegrationFixture.anApiIntegration()));
            integrationAgent.configureSubscriptionFailureFor("integration-id", new RuntimeException("agent is down"));

            // When
            var outcome = cut.acceptAndReport(subscription, plan, STARTING_AT, ENDING_AT, REASON, "", AUDIT_INFO);

            // Then
            // Plans other than mTLS keep the agent's text as the reason, and the answer adds nothing
            assertThat(subscriptionCrudService.get(subscription.getId()).getReasonMessage()).isEqualTo("agent is down");
            assertThat(outcome.integrationError()).isNull();
            assertThat(auditCrudServiceInMemory.storage())
                .isNotEmpty()
                .allSatisfy(audit -> assertThat(audit.getPatch()).doesNotContain("integrationError"));
            assertThat(triggerNotificationDomainService.getApplicationNotifications()).contains(
                new TriggerNotificationDomainServiceInMemory.ApplicationNotification(
                    new Recipient("EMAIL", "subscriber@mail.fake"),
                    new SubscriptionRejectedApplicationHookContext(
                        "application-id",
                        SubscriptionReferenceType.API,
                        subscription.getReferenceId(),
                        "plan-published",
                        "subscription-id",
                        USER_ID
                    )
                )
            );
            assertThat(triggerNotificationDomainService.getHookNotifications()).containsExactly(
                new SubscriptionRejectedApiHookContext(
                    subscription.getReferenceId(),
                    "application-id",
                    "plan-published",
                    "subscription-id",
                    USER_ID
                )
            );
        }
    }

    @Test
    void should_refuse_a_federated_approval_and_keep_the_subscription_pending_while_the_integration_is_held() {
        // Given
        Plan plan = PlanFixtures.HttpV4.anApiKey()
            .toBuilder()
            .definitionVersion(DefinitionVersion.FEDERATED)
            .id("plan-published")
            .federatedPlanDefinition(FederatedPlan.builder().security(PlanSecurity.builder().type("api-key").build()).build())
            .build()
            .setPlanStatus(PlanStatus.PUBLISHED);
        SubscriptionEntity subscription = givenExistingSubscription(
            SubscriptionFixtures.aSubscription().toBuilder().planId(plan.getId()).status(SubscriptionEntity.Status.PENDING).build()
        );
        apiCrudService.create(
            Api.builder().id(subscription.getApiId()).originContext(new OriginContext.Integration("integration-id")).build()
        );
        integrationCrudService.initWith(
            List.of(
                IntegrationFixture.anApiIntegration().withAgentState(
                    IntegrationAgentState.initial().connected(Set.of(IntegrationAgentState.IDENTITY), null)
                )
            )
        );

        // When
        var throwable = catchThrowable(() -> accept(subscription, plan));

        // Then
        assertThat(throwable)
            .isInstanceOf(IntegrationAgentRefusedException.class)
            .hasMessage("Organization unreadable: give the agent's token read access to the Solace Cloud organization");
        assertThat(subscriptionCrudService.get(subscription.getId()).getStatus()).isEqualTo(SubscriptionEntity.Status.PENDING);
        assertThat(triggerNotificationDomainService.getHookNotifications()).isEmpty();
    }

    @Nested
    class FederatedMtlsSubscription {

        private final Plan plan = PlanFixtures.HttpV4.anApiKey()
            .toBuilder()
            .definitionVersion(DefinitionVersion.FEDERATED)
            .id("plan-published")
            .federatedPlanDefinition(FederatedPlan.builder().security(PlanSecurity.builder().type("mtls").build()).build())
            .build()
            .setPlanStatus(PlanStatus.PUBLISHED);

        private SubscriptionEntity subscription;

        @BeforeEach
        void setUp() {
            subscription = givenExistingSubscription(
                SubscriptionFixtures.aSubscription()
                    .toBuilder()
                    .planId(plan.getId())
                    .status(SubscriptionEntity.Status.PENDING)
                    .federatedMtlsCommonName("consumer-alpha")
                    .build()
            );
            apiCrudService.create(
                Api.builder().id(subscription.getApiId()).originContext(new OriginContext.Integration("integration-id")).build()
            );
        }

        @Test
        void should_send_the_prepared_common_name_and_accept() {
            givenAgentCapabilities(Set.of(IntegrationAgentState.IDENTITY, IntegrationAgentState.MTLS));
            integrationAgent.configureSubscriptionIdentityFor(
                "integration-id",
                new IntegrationSubscription.Identity("gravitee-mtls-application-id", "subscription-id", "organization-id")
            );

            accept(subscription, plan);

            assertThat(federatedMtlsApproval.prepared).containsExactly(subscription.getId());
            assertThat(federatedMtlsApproval.finished).containsExactly("reservation-id sent");
            assertThat(integrationAgent.sentSubscriptionParameters()).containsExactly(
                SubscriptionParameter.mtls("prepared-cn", plan.getFederatedPlanDefinition())
            );
            assertThat(subscriptionCrudService.get(subscription.getId())).satisfies(accepted -> {
                assertThat(accepted.getStatus()).isEqualTo(SubscriptionEntity.Status.ACCEPTED);
                assertThat(accepted.getMetadata())
                    .containsEntry("registrationId", "gravitee-mtls-application-id")
                    .containsEntry("identityConfirmed", "true")
                    .doesNotContainKeys("subscribeCommandSentAt", "subscribeCommandOrganizationId");
            });
            assertThat(watchedAfterSubscribe).isEmpty();
            assertThat(auditCrudServiceInMemory.storage())
                .extracting(audit -> audit.getReferenceType().name() + ":" + audit.getEvent())
                .containsExactlyInAnyOrder("API:SUBSCRIPTION_UPDATED", "APPLICATION:SUBSCRIPTION_UPDATED");
        }

        @Test
        void should_reject_without_sending_when_the_agent_does_not_support_mtls() {
            givenAgentCapabilities(Set.of(IntegrationAgentState.IDENTITY));

            var result = accept(subscription, plan);

            assertThat(result.getStatus()).isEqualTo(SubscriptionEntity.Status.REJECTED);
            assertThat(result.getReasonMessage()).isEqualTo("the connected agent does not support mTLS: upgrade the agent");
            assertThat(subscriptionCrudService.get(subscription.getId()).getStatus()).isEqualTo(SubscriptionEntity.Status.REJECTED);
            assertThat(federatedMtlsApproval.prepared).isEmpty();
            assertThat(federatedMtlsApproval.finished).isEmpty();
            assertThat(integrationAgent.sentSubscriptionParameters()).isEmpty();
        }

        @Test
        void should_end_the_approval_in_flight_when_the_agent_fails() {
            givenAgentCapabilities(Set.of(IntegrationAgentState.IDENTITY, IntegrationAgentState.MTLS));
            integrationAgent.configureSubscriptionFailureFor("integration-id", new RuntimeException("agent is down"));

            var result = accept(subscription, plan);

            assertThat(result.getStatus()).isEqualTo(SubscriptionEntity.Status.REJECTED);
            assertThat(federatedMtlsApproval.finished).containsExactly("reservation-id sent");
        }

        @Test
        void should_end_the_approval_as_not_sent_and_leave_no_leftover_to_watch_when_the_agent_is_offline() {
            givenAgentCapabilities(Set.of(IntegrationAgentState.IDENTITY, IntegrationAgentState.MTLS));
            integrationAgent.configureSubscriptionFailureFor(
                "integration-id",
                new IntegrationAgentRefusedException("integration-id", "the agent is not connected")
            );

            var result = accept(subscription, plan);

            assertThat(result.getStatus()).isEqualTo(SubscriptionEntity.Status.REJECTED);
            assertThat(federatedMtlsApproval.finished).containsExactly("reservation-id not sent");
            assertThat(subscriptionCrudService.get(subscription.getId()).getMetadata()).doesNotContainKeys(
                "subscribeCommandSentAt",
                "subscribeCommandOrganizationId"
            );
            assertThat(watchedAfterSubscribe).isEmpty();
        }

        @Test
        void should_fail_without_rejecting_when_storing_fails_after_the_agent_accepted() {
            givenAgentCapabilities(Set.of(IntegrationAgentState.IDENTITY, IntegrationAgentState.MTLS));
            integrationAgent.configureSubscriptionIdentityFor(
                "integration-id",
                new IntegrationSubscription.Identity("gravitee-mtls-application-id", "subscription-id", "organization-id")
            );
            var storeFailingOnAccept = new SubscriptionCrudServiceInMemory() {
                @Override
                public SubscriptionEntity update(SubscriptionEntity subscriptionEntity) {
                    if (subscriptionEntity.getStatus() == SubscriptionEntity.Status.ACCEPTED) {
                        throw new IllegalStateException("storage unavailable");
                    }
                    return super.update(subscriptionEntity);
                }
            };
            storeFailingOnAccept.initWith(List.of(subscription));
            var service = serviceWith(storeFailingOnAccept, auditDomainService, triggerNotificationDomainService, integrationAgent);

            var throwable = catchThrowable(() ->
                service.acceptAndReport(subscription, plan, STARTING_AT, ENDING_AT, REASON, "", AUDIT_INFO)
            );

            assertThat(throwable).isInstanceOf(IllegalStateException.class).hasMessage("storage unavailable");
            assertThat(storeFailingOnAccept.get(subscription.getId())).satisfies(pending -> {
                assertThat(pending.getStatus()).isEqualTo(SubscriptionEntity.Status.PENDING);
                // What the subscribe created may be in the provider: a later withdrawal finds it through this record
                assertThat(pending.getMetadata())
                    .containsEntry("subscribeCommandOrganizationId", "organization-id")
                    .containsKey("subscribeCommandSentAt");
            });
            assertThat(auditCrudServiceInMemory.storage()).isEmpty();
            assertThat(triggerNotificationDomainService.getHookNotifications()).isEmpty();
            assertThat(triggerNotificationDomainService.getApplicationNotifications()).isEmpty();
            assertThat(federatedMtlsApproval.finished).containsExactly("reservation-id sent");
        }

        @ParameterizedTest
        @EnumSource(FailureAfterAccept.class)
        void should_fail_without_rejecting_when_a_step_after_the_accepted_write_fails(FailureAfterAccept failurePoint) {
            givenAgentCapabilities(Set.of(IntegrationAgentState.IDENTITY, IntegrationAgentState.MTLS));
            integrationAgent.configureSubscriptionIdentityFor(
                "integration-id",
                new IntegrationSubscription.Identity("gravitee-mtls-application-id", "subscription-id", "organization-id")
            );
            var failure = new IllegalStateException("unavailable after the accepted write");
            var audits = new AuditCrudServiceInMemory() {
                private boolean failed;

                @Override
                public void create(AuditEntity auditEntity) {
                    if (!failed && failurePoint.auditReferenceType == auditEntity.getReferenceType()) {
                        failed = true;
                        throw failure;
                    }
                    super.create(auditEntity);
                }
            };
            var notifications = new TriggerNotificationDomainServiceInMemory() {
                private boolean failed;

                @Override
                public void triggerApiSubscriptionNotification(
                    String organizationId,
                    String environmentId,
                    String referenceId,
                    ApiHookContext context
                ) {
                    failOnce(FailureAfterAccept.API_NOTIFICATION);
                    super.triggerApiSubscriptionNotification(organizationId, environmentId, referenceId, context);
                }

                @Override
                public void triggerApplicationNotification(
                    String organizationId,
                    String environmentId,
                    ApplicationHookContext context,
                    List<Recipient> additionalRecipients
                ) {
                    failOnce(FailureAfterAccept.APPLICATION_NOTIFICATION);
                    super.triggerApplicationNotification(organizationId, environmentId, context, additionalRecipients);
                }

                private void failOnce(FailureAfterAccept point) {
                    if (!failed && failurePoint == point) {
                        failed = true;
                        throw failure;
                    }
                }
            };
            var service = serviceWith(
                subscriptionCrudService,
                new AuditDomainService(audits, userCrudService, new JacksonJsonDiffProcessor()),
                notifications,
                integrationAgent
            );

            var throwable = catchThrowable(() ->
                service.acceptAndReport(subscription, plan, STARTING_AT, ENDING_AT, REASON, "", AUDIT_INFO)
            );

            assertThat(throwable).isSameAs(failure);
            assertThat(subscriptionCrudService.get(subscription.getId())).satisfies(stored -> {
                assertThat(stored.getStatus()).isEqualTo(SubscriptionEntity.Status.ACCEPTED);
                assertThat(stored.getMetadata())
                    .containsEntry("registrationId", "gravitee-mtls-application-id")
                    .containsEntry("identityConfirmed", "true");
            });
            assertThat(audits.storage()).noneMatch(audit -> String.valueOf(audit.getPatch()).contains("REJECTED"));
            assertThat(notifications.getHookNotifications()).noneMatch(SubscriptionRejectedApiHookContext.class::isInstance);
            assertThat(notifications.getApplicationNotifications()).noneMatch(notification ->
                notification.context() instanceof SubscriptionRejectedApplicationHookContext
            );
            assertThat(federatedMtlsApproval.finished).containsExactly("reservation-id sent");
        }

        @Test
        void should_reject_with_a_short_reason_and_give_the_full_error_to_the_api_owner_only_when_the_agent_refuses() throws Exception {
            givenAgentCapabilities(Set.of(IntegrationAgentState.IDENTITY, IntegrationAgentState.MTLS));
            var refusal =
                "Registration [registration-1] already holds CN [consumer-beta]: a registration keeps its CN, nothing was changed in " +
                "Event Portal. This application can subscribe with another CN once its leftovers are removed in Event Portal. ";
            var agentError = refusal.repeat(10).substring(0, 1999) + ".";
            assertThat(agentError).hasSize(2000);
            integrationAgent.configureSubscriptionFailureFor("integration-id", new RuntimeException(agentError));

            var outcome = cut.acceptAndReport(subscription, plan, STARTING_AT, ENDING_AT, REASON, "", AUDIT_INFO);

            // The approval answer gets the agent's error as it came, nothing added
            assertThat(outcome.integrationError()).isEqualTo(agentError);
            assertThat(outcome.subscription().getStatus()).isEqualTo(SubscriptionEntity.Status.REJECTED);
            // Never stored: the subscription keeps the short reason only
            assertThat(subscriptionCrudService.get(subscription.getId())).satisfies(stored -> {
                assertThat(stored.getReasonMessage()).isEqualTo(AcceptSubscriptionDomainService.MTLS_REJECTION_REASON);
                assertThat(stored.getFailureCause()).isNull();
                assertThat(String.valueOf(stored.getMetadata())).doesNotContain("Registration [registration-1]");
            });
            // The API audit entry's patch carries it complete; the application one keeps the short reason only
            var apiPatch = auditPatch(AuditEntity.AuditReferenceType.API);
            assertThat(apiPatch)
                .filteredOn(op -> "/integrationError".equals(op.path("path").asText()))
                .singleElement()
                .satisfies(op -> assertThat(op.path("value").asText()).isEqualTo(agentError));
            // The rest of the patch is the subscription's own change, field by field
            assertThat(apiPatch)
                .filteredOn(op -> "/status".equals(op.path("path").asText()))
                .singleElement()
                .satisfies(op -> assertThat(op.path("value").asText()).isEqualTo("REJECTED"));
            var applicationPatch = auditPatch(AuditEntity.AuditReferenceType.APPLICATION);
            assertThat(applicationPatch.toString()).doesNotContain("integrationError").doesNotContain("[consumer-beta]");
            assertThat(applicationPatch.toString()).contains(AcceptSubscriptionDomainService.MTLS_REJECTION_REASON);
            // The API owner notification carries it, the application side never does
            assertThat(triggerNotificationDomainService.getHookNotifications())
                .singleElement()
                .isInstanceOf(SubscriptionRejectedApiHookContext.class)
                .satisfies(hook -> assertThat(hook.getProperties()).containsEntry(HookContextEntry.INTEGRATION_ERROR, agentError));
            assertThat(triggerNotificationDomainService.getApplicationNotifications())
                .isNotEmpty()
                .allSatisfy(notification -> {
                    assertThat(notification.context().getProperties()).doesNotContainKey(HookContextEntry.INTEGRATION_ERROR);
                    assertThat(notification.context().getProperties().values()).doesNotContain(agentError);
                });
        }

        @Test
        void should_record_on_the_pending_subscription_that_its_subscribe_is_sent_before_sending_it() {
            givenAgentCapabilities(Set.of(IntegrationAgentState.IDENTITY, IntegrationAgentState.MTLS));
            var storedAtSend = new ArrayList<SubscriptionEntity>();
            var agent = new IntegrationAgentInMemory() {
                @Override
                public Single<IntegrationSubscription> subscribe(
                    String integrationId,
                    FederatedApi api,
                    SubscriptionParameter subscriptionParameter,
                    SubscriptionEntity subscription,
                    BaseApplicationEntity application,
                    Map<String, String> providerMetadata
                ) {
                    storedAtSend.add(subscriptionCrudService.get(subscription.getId()));
                    return super.subscribe(integrationId, api, subscriptionParameter, subscription, application, providerMetadata);
                }
            };

            serviceWith(subscriptionCrudService, auditDomainService, triggerNotificationDomainService, agent).accept(
                subscription,
                plan,
                STARTING_AT,
                ENDING_AT,
                REASON,
                "",
                AUDIT_INFO
            );

            assertThat(storedAtSend)
                .singleElement()
                .satisfies(pending -> {
                    assertThat(pending.getStatus()).isEqualTo(SubscriptionEntity.Status.PENDING);
                    assertThat(pending.getMetadata())
                        .containsEntry("subscribeCommandSentAt", String.valueOf(INSTANT_NOW.toEpochMilli()))
                        .containsEntry("subscribeCommandOrganizationId", "organization-id");
                });
        }

        @Test
        void should_keep_the_record_of_the_sent_subscribe_on_a_rejection_by_the_agent_and_hand_it_to_the_watch() {
            givenAgentCapabilities(Set.of(IntegrationAgentState.IDENTITY, IntegrationAgentState.MTLS));
            integrationAgent.configureSubscriptionFailureFor("integration-id", new RuntimeException("agent is down"));

            accept(subscription, plan);

            var rejected = subscriptionCrudService.get(subscription.getId());
            assertThat(rejected.getStatus()).isEqualTo(SubscriptionEntity.Status.REJECTED);
            assertThat(rejected.getMetadata()).containsKeys("subscribeCommandSentAt", "subscribeCommandOrganizationId");
            assertThat(watchedAfterSubscribe).extracting(SubscriptionEntity::getId).containsExactly(subscription.getId());
        }

        @Test
        void should_put_back_the_record_of_an_earlier_sent_subscribe_and_watch_it_when_a_retry_is_refused_by_an_offline_agent() {
            givenAgentCapabilities(Set.of(IntegrationAgentState.IDENTITY, IntegrationAgentState.MTLS));
            integrationAgent.configureSubscriptionIdentityFor(
                "integration-id",
                new IntegrationSubscription.Identity("gravitee-mtls-application-id", "subscription-id", "organization-id")
            );
            var storeFailingOnAccept = new SubscriptionCrudServiceInMemory() {
                @Override
                public SubscriptionEntity update(SubscriptionEntity subscriptionEntity) {
                    if (subscriptionEntity.getStatus() == SubscriptionEntity.Status.ACCEPTED) {
                        throw new IllegalStateException("storage unavailable");
                    }
                    return super.update(subscriptionEntity);
                }
            };
            storeFailingOnAccept.initWith(List.of(subscription));
            var service = serviceWith(storeFailingOnAccept, auditDomainService, triggerNotificationDomainService, integrationAgent);
            service.setFederatedSubscribeLeftoverWatch(watchedAfterSubscribe::add);
            // The agent created the access, but storing the acceptance failed: the subscription stays pending
            assertThat(
                catchThrowable(() -> service.acceptAndReport(subscription, plan, STARTING_AT, ENDING_AT, REASON, "", AUDIT_INFO))
            ).isInstanceOf(IllegalStateException.class);

            integrationAgent.configureSubscriptionFailureFor(
                "integration-id",
                new IntegrationAgentRefusedException("integration-id", "the agent is not connected")
            );
            federatedMtlsApproval.organizationId = "other-organization-id";
            TimeProvider.overrideClock(Clock.fixed(INSTANT_NOW.plusSeconds(3600), ZoneId.systemDefault()));
            try {
                service.acceptAndReport(
                    storeFailingOnAccept.get(subscription.getId()),
                    plan,
                    STARTING_AT,
                    ENDING_AT,
                    REASON,
                    "",
                    AUDIT_INFO
                );
            } finally {
                TimeProvider.overrideClock(Clock.fixed(INSTANT_NOW, ZoneId.systemDefault()));
            }

            var rejected = storeFailingOnAccept.get(subscription.getId());
            assertThat(rejected.getStatus()).isEqualTo(SubscriptionEntity.Status.REJECTED);
            assertThat(rejected.getMetadata())
                .containsEntry("subscribeCommandSentAt", String.valueOf(INSTANT_NOW.toEpochMilli()))
                .containsEntry("subscribeCommandOrganizationId", "organization-id");
            assertThat(watchedAfterSubscribe).containsExactly(rejected);
            assertThat(federatedMtlsApproval.finished).containsExactly("reservation-id sent", "reservation-id not sent");
        }

        @Test
        void should_watch_the_record_of_an_earlier_sent_subscribe_when_the_agent_no_longer_supports_mtls() {
            givenAgentCapabilities(Set.of(IntegrationAgentState.IDENTITY));
            var sentEarlier = givenExistingSubscription(
                subscription
                    .toBuilder()
                    .metadata(Map.of("subscribeCommandSentAt", "1000", "subscribeCommandOrganizationId", "organization-id"))
                    .build()
            );

            accept(sentEarlier, plan);

            var rejected = subscriptionCrudService.get(subscription.getId());
            assertThat(rejected.getStatus()).isEqualTo(SubscriptionEntity.Status.REJECTED);
            assertThat(rejected.getMetadata())
                .containsEntry("subscribeCommandSentAt", "1000")
                .containsEntry("subscribeCommandOrganizationId", "organization-id");
            assertThat(watchedAfterSubscribe).containsExactly(rejected);
        }

        @Test
        void should_send_nothing_when_the_subscription_was_withdrawn_before_the_approval_recorded_its_send() {
            givenAgentCapabilities(Set.of(IntegrationAgentState.IDENTITY, IntegrationAgentState.MTLS));
            subscriptionCrudService.update(subscription.rejectBy("consumer", "withdrawn"));

            var throwable = catchThrowable(() -> accept(subscription, plan));

            assertThat(throwable)
                .isInstanceOf(ValidationDomainException.class)
                .hasMessage("Approving the federated mTLS subscription is refused: it was withdrawn or rejected meanwhile");
            assertThat(integrationAgent.sentSubscriptionParameters()).isEmpty();
            assertThat(federatedMtlsApproval.finished).containsExactly("reservation-id not sent");
            assertThat(subscriptionCrudService.get(subscription.getId()).getMetadata()).doesNotContainKey("subscribeCommandSentAt");
        }

        @Test
        void should_send_nothing_when_the_subscription_is_withdrawn_while_the_approval_records_its_send() {
            givenAgentCapabilities(Set.of(IntegrationAgentState.IDENTITY, IntegrationAgentState.MTLS));
            var withdrawnRightAfterTheRecord = new SubscriptionCrudServiceInMemory() {
                @Override
                public SubscriptionEntity update(SubscriptionEntity subscriptionEntity) {
                    var updated = super.update(subscriptionEntity);
                    if (subscriptionEntity.isPending() && subscriptionEntity.getMetadata().containsKey("subscribeCommandSentAt")) {
                        super.update(updated.rejectBy("consumer", "withdrawn"));
                    }
                    return updated;
                }
            };
            withdrawnRightAfterTheRecord.initWith(List.of(subscription));

            var throwable = catchThrowable(() ->
                serviceWith(withdrawnRightAfterTheRecord, auditDomainService, triggerNotificationDomainService, integrationAgent).accept(
                    subscription,
                    plan,
                    STARTING_AT,
                    ENDING_AT,
                    REASON,
                    "",
                    AUDIT_INFO
                )
            );

            assertThat(throwable)
                .isInstanceOf(ValidationDomainException.class)
                .hasMessageEndingWith("it was withdrawn or rejected meanwhile");
            assertThat(integrationAgent.sentSubscriptionParameters()).isEmpty();
            assertThat(federatedMtlsApproval.finished).containsExactly("reservation-id not sent");
        }

        @Test
        void should_send_nothing_when_another_approval_records_its_send_on_the_same_subscription_meanwhile() {
            givenAgentCapabilities(Set.of(IntegrationAgentState.IDENTITY, IntegrationAgentState.MTLS));
            federatedMtlsApproval.reservationHeldBefore = true;
            var approvedTwice = new SubscriptionCrudServiceInMemory() {
                @Override
                public SubscriptionEntity update(SubscriptionEntity subscriptionEntity) {
                    var updated = super.update(subscriptionEntity);
                    var sentAt = subscriptionEntity.getMetadata() == null
                        ? null
                        : subscriptionEntity.getMetadata().get("subscribeCommandSentAt");
                    if (subscriptionEntity.isPending() && sentAt != null && !sentAt.equals("1")) {
                        var other = new HashMap<>(updated.getMetadata());
                        other.put("subscribeCommandSentAt", "1");
                        super.update(updated.toBuilder().metadata(other).build());
                    }
                    return updated;
                }
            };
            approvedTwice.initWith(List.of(subscription));

            var throwable = catchThrowable(() ->
                serviceWith(approvedTwice, auditDomainService, triggerNotificationDomainService, integrationAgent).accept(
                    subscription,
                    plan,
                    STARTING_AT,
                    ENDING_AT,
                    REASON,
                    "",
                    AUDIT_INFO
                )
            );

            assertThat(throwable)
                .isInstanceOf(ValidationDomainException.class)
                .hasMessageEndingWith("it was withdrawn or rejected meanwhile");
            assertThat(integrationAgent.sentSubscriptionParameters()).isEmpty();
            // Still pending: its hold has not ended
            assertThat(approvedTwice.get(subscription.getId()).isPending()).isTrue();
            assertThat(endedHolds).isEmpty();
        }

        @Test
        void should_end_the_hold_whose_reservation_it_took_when_an_offline_agent_refuses() {
            givenAgentCapabilities(Set.of(IntegrationAgentState.IDENTITY, IntegrationAgentState.MTLS));
            integrationAgent.configureSubscriptionFailureFor(
                "integration-id",
                new IntegrationAgentRefusedException("integration-id", "the agent is not connected")
            );
            federatedMtlsApproval.reservationHeldBefore = true;

            accept(subscription, plan);

            assertThat(federatedMtlsApproval.finished).containsExactly("reservation-id not sent");
            assertThat(endedHolds).containsExactly(subscription.getId() + " REJECTED");
        }

        @Test
        void should_end_no_hold_when_the_approval_that_sent_nothing_created_its_reservation() {
            givenAgentCapabilities(Set.of(IntegrationAgentState.IDENTITY, IntegrationAgentState.MTLS));
            integrationAgent.configureSubscriptionFailureFor(
                "integration-id",
                new IntegrationAgentRefusedException("integration-id", "the agent is not connected")
            );

            accept(subscription, plan);

            assertThat(endedHolds).isEmpty();
        }

        @Test
        void should_end_no_hold_once_the_approval_that_took_its_reservation_sent_it() {
            givenAgentCapabilities(Set.of(IntegrationAgentState.IDENTITY, IntegrationAgentState.MTLS));
            federatedMtlsApproval.reservationHeldBefore = true;

            accept(subscription, plan);

            assertThat(federatedMtlsApproval.finished).containsExactly("reservation-id sent");
            assertThat(endedHolds).isEmpty();
        }

        @Test
        void should_refuse_the_approval_when_no_federated_mtls_approval_is_wired() {
            givenAgentCapabilities(Set.of(IntegrationAgentState.IDENTITY, IntegrationAgentState.MTLS));
            var withoutApprovals = new AcceptSubscriptionDomainService(
                subscriptionCrudService,
                auditDomainService,
                apiCrudService,
                applicationCrudService,
                planCrudService,
                generateApiKeyDomainService,
                integrationAgent,
                triggerNotificationDomainService,
                userCrudService,
                applicationPrimaryOwnerDomainService,
                metadataCrudService,
                integrationCrudService
            );

            var throwable = catchThrowable(() ->
                withoutApprovals.accept(subscription, plan, STARTING_AT, ENDING_AT, REASON, "", AUDIT_INFO)
            );

            assertThat(throwable).isInstanceOf(IllegalArgumentException.class).hasMessage("Only OAuth and API KEY plans are supported");
            assertThat(integrationAgent.sentSubscriptionParameters()).isEmpty();
        }

        @Test
        void should_keep_the_subscription_pending_and_send_nothing_when_the_approval_is_held() {
            givenAgentCapabilities(Set.of(IntegrationAgentState.IDENTITY, IntegrationAgentState.MTLS));
            federatedMtlsApproval.failure = new ValidationDomainException("held by a rule");

            var throwable = catchThrowable(() -> accept(subscription, plan));

            assertThat(throwable).isSameAs(federatedMtlsApproval.failure);
            assertThat(subscriptionCrudService.get(subscription.getId()).getStatus()).isEqualTo(SubscriptionEntity.Status.PENDING);
            assertThat(integrationAgent.sentSubscriptionParameters()).isEmpty();
            assertThat(triggerNotificationDomainService.getHookNotifications()).isEmpty();
        }

        @Test
        void should_record_why_the_approval_is_held_and_send_nothing() {
            givenAgentCapabilities(Set.of(IntegrationAgentState.IDENTITY, IntegrationAgentState.MTLS));
            federatedMtlsApproval.failure = new FederatedMtlsApprovalHeldException("held: ", "held", subscription.getId());

            var throwable = catchThrowable(() -> accept(subscription, plan));

            assertThat(throwable).isSameAs(federatedMtlsApproval.failure);
            assertThat(subscriptionCrudService.get(subscription.getId())).satisfies(held -> {
                assertThat(held.getStatus()).isEqualTo(SubscriptionEntity.Status.PENDING);
                assertThat(held.getMetadata())
                    .containsEntry("heldReason", "held")
                    .containsEntry("heldSince", String.valueOf(INSTANT_NOW.toEpochMilli()))
                    .containsEntry("heldBy", USER_ID)
                    .doesNotContainKeys("subscribeCommandSentAt", "subscribeCommandOrganizationId");
            });
            assertThat(integrationAgent.sentSubscriptionParameters()).isEmpty();
        }

        @Test
        void should_end_the_hold_once_the_approval_is_sent() {
            givenAgentCapabilities(Set.of(IntegrationAgentState.IDENTITY, IntegrationAgentState.MTLS));
            integrationAgent.configureSubscriptionIdentityFor(
                "integration-id",
                new IntegrationSubscription.Identity("gravitee-mtls-application-id", "subscription-id", "organization-id")
            );
            var held = subscription
                .toBuilder()
                .metadata(Map.of("heldReason", "held", "heldSince", "1", "heldBy", USER_ID, "heldNoticeSentAt", "2"))
                .build();
            // The accept is not stored, so the pending subscription shows what was written when the command was sent
            var storeFailingOnAccept = new SubscriptionCrudServiceInMemory() {
                @Override
                public SubscriptionEntity update(SubscriptionEntity subscriptionEntity) {
                    if (subscriptionEntity.getStatus() == SubscriptionEntity.Status.ACCEPTED) {
                        throw new IllegalStateException("storage unavailable");
                    }
                    return super.update(subscriptionEntity);
                }
            };
            storeFailingOnAccept.initWith(List.of(held));
            var service = serviceWith(storeFailingOnAccept, auditDomainService, triggerNotificationDomainService, integrationAgent);

            catchThrowable(() -> service.acceptAndReport(held, plan, STARTING_AT, ENDING_AT, REASON, "", AUDIT_INFO));

            assertThat(storeFailingOnAccept.get(subscription.getId()).getMetadata())
                .containsKey("subscribeCommandSentAt")
                .doesNotContainKeys("heldReason", "heldSince", "heldBy", "heldNoticeSentAt");
        }

        @Test
        void should_not_hold_an_approval_rejected_while_it_was_checked() {
            givenAgentCapabilities(Set.of(IntegrationAgentState.IDENTITY, IntegrationAgentState.MTLS));
            givenExistingSubscription(subscription);
            federatedMtlsApproval.failure = new FederatedMtlsApprovalHeldException("held: ", "held", subscription.getId());
            federatedMtlsApproval.meanwhile = () ->
                subscriptionCrudService.update(subscription.toBuilder().status(SubscriptionEntity.Status.REJECTED).build());

            catchThrowable(() -> accept(subscription, plan));

            assertThat(FederatedSubscriptionMetadata.has(subscriptionCrudService.get(subscription.getId()), "heldReason")).isFalse();
        }

        private AcceptSubscriptionDomainService serviceWith(
            SubscriptionCrudServiceInMemory subscriptions,
            AuditDomainService audits,
            TriggerNotificationDomainServiceInMemory notifications,
            IntegrationAgentInMemory agent
        ) {
            var service = new AcceptSubscriptionDomainService(
                subscriptions,
                audits,
                apiCrudService,
                applicationCrudService,
                planCrudService,
                generateApiKeyDomainService,
                agent,
                notifications,
                userCrudService,
                applicationPrimaryOwnerDomainService,
                metadataCrudService,
                integrationCrudService
            );
            service.setFederatedMtlsApprovalDomainService(federatedMtlsApproval);
            service.setFederatedMtlsWithdrawalDomainService(new FakeFederatedMtlsWithdrawal());
            return service;
        }

        private void givenAgentCapabilities(Set<String> capabilities) {
            integrationCrudService.initWith(
                List.of(
                    IntegrationFixture.anApiIntegration().withAgentState(
                        IntegrationAgentState.initial().connected(capabilities, "organization-id")
                    )
                )
            );
        }
    }

    enum FailureAfterAccept {
        API_AUDIT(AuditEntity.AuditReferenceType.API),
        APPLICATION_AUDIT(AuditEntity.AuditReferenceType.APPLICATION),
        API_NOTIFICATION(null),
        APPLICATION_NOTIFICATION(null);

        private final AuditEntity.AuditReferenceType auditReferenceType;

        FailureAfterAccept(AuditEntity.AuditReferenceType auditReferenceType) {
            this.auditReferenceType = auditReferenceType;
        }
    }

    private static class FakeFederatedMtlsApproval implements FederatedMtlsApprovalDomainService {

        private final List<String> prepared = new ArrayList<>();
        private final List<String> finished = new ArrayList<>();
        private RuntimeException failure;
        private String organizationId = "organization-id";
        private Runnable meanwhile = () -> {};
        private boolean reservationHeldBefore;

        @Override
        public Approval prepare(SubscriptionEntity subscription, Plan plan, AuditInfo auditInfo) {
            meanwhile.run();
            if (failure != null) {
                throw failure;
            }
            prepared.add(subscription.getId());
            return new Approval(
                organizationId,
                "prepared-cn",
                "reservation-id",
                new Date(0),
                !reservationHeldBefore,
                new Date(0),
                reservationHeldBefore
            );
        }

        @Override
        public void finish(Approval approval, boolean sent) {
            finished.add(approval.reservationId() + (sent ? " sent" : " not sent"));
        }
    }

    private class FakeFederatedMtlsWithdrawal implements FederatedMtlsWithdrawalDomainService {

        @Override
        public Optional<String> withdrawalRefusal(SubscriptionEntity pending) {
            return Optional.empty();
        }

        @Override
        public SubscriptionEntity afterWithdrawal(SubscriptionEntity rejected) {
            return rejected;
        }

        @Override
        public void endHold(SubscriptionEntity subscription) {
            endedHolds.add(subscription.getId() + " " + subscription.getStatus());
        }
    }

    private SubscriptionEntity givenExistingSubscription(SubscriptionEntity subscription) {
        subscriptionCrudService.initWith(List.of(subscription));
        return subscription;
    }

    private SubscriptionEntity accept(SubscriptionEntity subscription, Plan plan) {
        return cut.accept(subscription, plan, STARTING_AT, ENDING_AT, REASON, "", AUDIT_INFO);
    }

    private void givenApplicationPrimaryOwnerStatus(String status) {
        userCrudService.reset();
        userCrudService.initWith(
            List.of(
                BaseUserEntity.builder().id(USER_ID).firstname("Jane").lastname("Doe").email("jane.doe@gravitee.io").status(status).build()
            )
        );
    }

    private JsonNode auditPatch(AuditEntity.AuditReferenceType referenceType) throws Exception {
        var audit = auditCrudServiceInMemory
            .storage()
            .stream()
            .filter(a -> a.getReferenceType() == referenceType)
            .reduce((first, second) -> {
                throw new AssertionError("more than one " + referenceType + " audit entry");
            })
            .orElseThrow();
        return new ObjectMapper().readTree(audit.getPatch());
    }
}
