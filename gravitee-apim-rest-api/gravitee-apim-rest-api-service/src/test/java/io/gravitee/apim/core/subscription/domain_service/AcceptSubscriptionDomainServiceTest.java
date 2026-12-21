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
import io.gravitee.apim.core.integration.exception.IntegrationAgentRefusedException;
import io.gravitee.apim.core.integration.exception.IntegrationSubscriptionException;
import io.gravitee.apim.core.integration.model.IntegrationAgentState;
import io.gravitee.apim.core.membership.domain_service.ApplicationPrimaryOwnerDomainService;
import io.gravitee.apim.core.notification.model.Recipient;
import io.gravitee.apim.core.notification.model.hook.SubscriptionAcceptedApiHookContext;
import io.gravitee.apim.core.notification.model.hook.SubscriptionAcceptedApiProductHookContext;
import io.gravitee.apim.core.notification.model.hook.SubscriptionAcceptedApplicationHookContext;
import io.gravitee.apim.core.notification.model.hook.SubscriptionRejectedApiHookContext;
import io.gravitee.apim.core.notification.model.hook.SubscriptionRejectedApplicationHookContext;
import io.gravitee.apim.core.plan.model.Plan;
import io.gravitee.apim.core.subscription.model.SubscriptionEntity;
import io.gravitee.apim.core.subscription.model.SubscriptionReferenceType;
import io.gravitee.apim.core.user.model.BaseUserEntity;
import io.gravitee.apim.infra.json.jackson.JacksonJsonDiffProcessor;
import io.gravitee.common.utils.TimeProvider;
import io.gravitee.definition.model.DefinitionVersion;
import io.gravitee.definition.model.federation.FederatedPlan;
import io.gravitee.definition.model.v4.plan.PlanSecurity;
import io.gravitee.definition.model.v4.plan.PlanStatus;
import io.gravitee.rest.api.model.PrimaryOwnerEntity;
import io.gravitee.rest.api.model.context.OriginContext;
import io.gravitee.rest.api.service.common.UuidString;
import io.gravitee.rest.api.service.exceptions.ApplicationPrimaryOwnerSuspendedException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;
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

    @BeforeEach
    void setUp() {
        var auditDomainService = new AuditDomainService(auditCrudServiceInMemory, userCrudService, new JacksonJsonDiffProcessor());

        var generateApiKeyDomainService = new GenerateApiKeyDomainService(
            apiKeyCrudService,
            new ApiKeyQueryServiceInMemory(apiKeyCrudService),
            applicationCrudService,
            auditDomainService,
            new ParametersQueryServiceInMemory()
        );

        ApplicationPrimaryOwnerDomainService applicationPrimaryOwnerDomainService = new ApplicationPrimaryOwnerDomainService(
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
            accept(subscription, plan);

            // Then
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
}
