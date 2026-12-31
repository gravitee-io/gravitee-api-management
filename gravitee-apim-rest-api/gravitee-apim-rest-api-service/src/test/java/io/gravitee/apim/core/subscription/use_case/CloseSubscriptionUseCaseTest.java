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
package io.gravitee.apim.core.subscription.use_case;

import static fixtures.core.model.MembershipFixtures.anApplicationPrimaryOwnerUserMembership;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.assertj.core.api.ThrowableAssert.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import fixtures.ApplicationModelFixtures;
import fixtures.core.model.ApiFixtures;
import fixtures.core.model.ApiKeyFixtures;
import fixtures.core.model.AuditInfoFixtures;
import fixtures.core.model.PlanFixtures;
import fixtures.core.model.SubscriptionFixtures;
import inmemory.ApiCrudServiceInMemory;
import inmemory.ApiKeyCrudServiceInMemory;
import inmemory.ApiKeyQueryServiceInMemory;
import inmemory.ApplicationCrudServiceInMemory;
import inmemory.AuditCrudServiceInMemory;
import inmemory.FederatedSubscriptionStatusCrudServiceInMemory;
import inmemory.GroupQueryServiceInMemory;
import inmemory.InMemoryAlternative;
import inmemory.IntegrationAgentInMemory;
import inmemory.MembershipQueryServiceInMemory;
import inmemory.PlanCrudServiceInMemory;
import inmemory.RoleQueryServiceInMemory;
import inmemory.SubscriptionCrudServiceInMemory;
import inmemory.TriggerNotificationDomainServiceInMemory;
import inmemory.TriggerNotificationDomainServiceInMemory.ApplicationNotification;
import inmemory.UserCrudServiceInMemory;
import io.gravitee.apim.core.api.model.Api;
import io.gravitee.apim.core.api_key.domain_service.RevokeApiKeyDomainService;
import io.gravitee.apim.core.api_key.model.ApiKeyEntity;
import io.gravitee.apim.core.audit.domain_service.AuditDomainService;
import io.gravitee.apim.core.audit.model.AuditEntity;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.audit.model.event.SubscriptionAuditEvent;
import io.gravitee.apim.core.federated_subscription_status.domain_service.DeletionWarningDomainService;
import io.gravitee.apim.core.federated_subscription_status.model.FederatedSubscriptionStatus;
import io.gravitee.apim.core.integration.exception.IntegrationAgentRefusedException;
import io.gravitee.apim.core.integration.exception.IntegrationSubscriptionException;
import io.gravitee.apim.core.membership.domain_service.ApplicationPrimaryOwnerDomainService;
import io.gravitee.apim.core.notification.model.hook.SubscriptionClosedApiHookContext;
import io.gravitee.apim.core.notification.model.hook.SubscriptionClosedApiProductHookContext;
import io.gravitee.apim.core.notification.model.hook.SubscriptionClosedApplicationHookContext;
import io.gravitee.apim.core.plan.model.Plan;
import io.gravitee.apim.core.subscription.domain_service.CloseSubscriptionDomainService;
import io.gravitee.apim.core.subscription.domain_service.RejectSubscriptionDomainService;
import io.gravitee.apim.core.subscription.exception.FederatedCloseRefusedException;
import io.gravitee.apim.core.subscription.model.DeletionWarning;
import io.gravitee.apim.core.subscription.model.SubscriptionEntity;
import io.gravitee.apim.core.subscription.model.SubscriptionReferenceType;
import io.gravitee.apim.core.subscription.use_case.CloseSubscriptionUseCase.Input;
import io.gravitee.apim.core.user.model.BaseUserEntity;
import io.gravitee.apim.infra.json.jackson.JacksonJsonDiffProcessor;
import io.gravitee.common.utils.TimeProvider;
import io.gravitee.definition.model.v4.plan.PlanStatus;
import io.gravitee.rest.api.model.ApiKeyMode;
import io.gravitee.rest.api.model.BaseApplicationEntity;
import io.gravitee.rest.api.model.PrimaryOwnerEntity;
import io.gravitee.rest.api.service.common.UuidString;
import io.gravitee.rest.api.service.exceptions.SubscriptionNotFoundException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;

class CloseSubscriptionUseCaseTest {

    private static final String ORGANIZATION_ID = "organization-id";
    private static final String ENVIRONMENT_ID = "environment-id";
    private static final String USER_ID = "user-id";
    private static final AuditInfo AUDIT_INFO = AuditInfoFixtures.anAuditInfo(ORGANIZATION_ID, ENVIRONMENT_ID, USER_ID);
    private static final String SUBSCRIPTION_ID = "subscription-id";
    private static final String APPLICATION_ID = "application-id";
    private static final String PRODUCT_ID = "product-id";

    private final SubscriptionCrudServiceInMemory subscriptionCrudService = new SubscriptionCrudServiceInMemory();
    private final AuditCrudServiceInMemory auditCrudServiceInMemory = new AuditCrudServiceInMemory();
    private final TriggerNotificationDomainServiceInMemory triggerNotificationService = new TriggerNotificationDomainServiceInMemory();
    private final ApplicationCrudServiceInMemory applicationCrudService = new ApplicationCrudServiceInMemory();
    private final ApiCrudServiceInMemory apiCrudService = new ApiCrudServiceInMemory();
    private final ApiKeyCrudServiceInMemory apiKeyCrudService = new ApiKeyCrudServiceInMemory();
    private final PlanCrudServiceInMemory planCrudService = new PlanCrudServiceInMemory();
    private final IntegrationAgentInMemory integrationAgent = new IntegrationAgentInMemory();
    private final GroupQueryServiceInMemory groupQueryService = new GroupQueryServiceInMemory();
    private final MembershipQueryServiceInMemory membershipQueryService = new MembershipQueryServiceInMemory();
    private final RoleQueryServiceInMemory roleQueryService = new RoleQueryServiceInMemory();
    private CloseSubscriptionUseCase usecase;
    private CloseSubscriptionDomainService closeSubscriptionDomainService;
    private final DeletionWarningDomainService deletionWarningDomainService = mock(DeletionWarningDomainService.class);

    @BeforeEach
    void setUp() {
        UuidString.overrideGenerator(() -> "audit-id");

        var userCrudService = new UserCrudServiceInMemory();
        var auditDomainService = new AuditDomainService(auditCrudServiceInMemory, userCrudService, new JacksonJsonDiffProcessor());

        var applicationPrimaryOwnerDomainService = new ApplicationPrimaryOwnerDomainService(
            groupQueryService,
            membershipQueryService,
            roleQueryService,
            userCrudService
        );

        var rejectSubscriptionDomainService = new RejectSubscriptionDomainService(
            subscriptionCrudService,
            auditDomainService,
            new TriggerNotificationDomainServiceInMemory(),
            userCrudService,
            applicationPrimaryOwnerDomainService
        );
        var revokeApiKeyDomainService = new RevokeApiKeyDomainService(
            apiKeyCrudService,
            new ApiKeyQueryServiceInMemory(apiKeyCrudService),
            subscriptionCrudService,
            auditDomainService,
            triggerNotificationService
        );

        closeSubscriptionDomainService = new CloseSubscriptionDomainService(
            subscriptionCrudService,
            applicationCrudService,
            auditDomainService,
            triggerNotificationService,
            rejectSubscriptionDomainService,
            revokeApiKeyDomainService,
            apiCrudService,
            integrationAgent
        );
        closeSubscriptionDomainService.setDeletionWarningDomainService(deletionWarningDomainService);
        when(deletionWarningDomainService.of(any(SubscriptionEntity.class))).thenReturn(DeletionWarning.NONE);
        usecase = new CloseSubscriptionUseCase(subscriptionCrudService, closeSubscriptionDomainService);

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
            subscriptionCrudService,
            auditCrudServiceInMemory,
            applicationCrudService,
            apiKeyCrudService,
            planCrudService
        ).forEach(InMemoryAlternative::reset);
        triggerNotificationService.reset();
        TimeProvider.overrideClock(Clock.systemDefaultZone());
    }

    @AfterAll
    static void afterAll() {
        UuidString.reset();
    }

    @Test
    void should_throw_when_closing_subscription_not_matching_api() {
        // Given no subscription
        var subscription = givenExistingSubscription(SubscriptionFixtures.aSubscription());

        // When
        Throwable throwable = catchThrowable(() ->
            usecase.execute(
                Input.builder()
                    .subscriptionId(subscription.getId())
                    .referenceId("another-api")
                    .referenceType(SubscriptionReferenceType.API)
                    .auditInfo(AUDIT_INFO)
                    .build()
            )
        );

        // Then
        assertThat(throwable).isInstanceOf(SubscriptionNotFoundException.class).hasMessageContaining(subscription.getId());
    }

    @Test
    void should_throw_when_closing_subscription_not_matching_application() {
        // Given no subscription
        var subscription = givenExistingSubscription(SubscriptionFixtures.aSubscription());

        // When
        Throwable throwable = catchThrowable(() ->
            usecase.execute(
                Input.builder().subscriptionId(subscription.getId()).applicationId("another-application").auditInfo(AUDIT_INFO).build()
            )
        );

        // Then
        assertThat(throwable).isInstanceOf(SubscriptionNotFoundException.class).hasMessageContaining(subscription.getId());
    }

    @Test
    void should_throw_when_close_unknown_subscription() {
        // Given no subscription

        // When
        Throwable throwable = catchThrowable(() -> usecase.execute(new Input("unknown", AUDIT_INFO)));

        // Then
        assertThat(throwable).isInstanceOf(SubscriptionNotFoundException.class).hasMessageContaining("unknown");
    }

    @ParameterizedTest
    @EnumSource(value = SubscriptionEntity.Status.class, names = { "CLOSED", "REJECTED" })
    void should_do_nothing_if_subscription_already_closed(SubscriptionEntity.Status status) {
        // Given
        var api = givenExistingApi(ApiFixtures.aProxyApiV4());
        var subscription = givenExistingSubscription(
            SubscriptionFixtures.aSubscription()
                .toBuilder()
                .id(SUBSCRIPTION_ID)
                .referenceId(api.getId())
                .referenceType(SubscriptionReferenceType.API)
                .status(status)
                .build()
        );

        // When
        var result = usecase.execute(new Input(subscription.getId(), AUDIT_INFO));

        // Then
        assertThat(result.subscription()).isSameAs(subscription).extracting(SubscriptionEntity::getStatus).isEqualTo(status);
    }

    @Test
    void should_reject_pending_subscription() {
        // Given
        var api = givenExistingApi(ApiFixtures.aProxyApiV4());
        var plan = givenExistingPlan(PlanFixtures.aPlanHttpV4().toBuilder().id("plan-id").build().setPlanStatus(PlanStatus.PUBLISHED));
        givenExistingSubscription(
            SubscriptionFixtures.aSubscription()
                .toBuilder()
                .id(SUBSCRIPTION_ID)
                .referenceId(api.getId())
                .referenceType(SubscriptionReferenceType.API)
                .planId(plan.getId())
                .status(SubscriptionEntity.Status.PENDING)
                .build()
        );

        // When
        var result = usecase.execute(new Input(SUBSCRIPTION_ID, AUDIT_INFO));

        // Then
        assertThat(result.subscription())
            .extracting(SubscriptionEntity::getId, SubscriptionEntity::getStatus)
            .containsExactly(SUBSCRIPTION_ID, SubscriptionEntity.Status.REJECTED);
    }

    @ParameterizedTest
    @EnumSource(value = SubscriptionEntity.Status.class, names = { "ACCEPTED", "PAUSED" })
    void should_close_accepted_or_paused_subscription(SubscriptionEntity.Status status) {
        // Given
        var api = givenExistingApi(ApiFixtures.aProxyApiV4());
        var application = givenExistingApplication(BaseApplicationEntity.builder().id(APPLICATION_ID).build());
        givenExistingSubscription(
            SubscriptionFixtures.aSubscription()
                .toBuilder()
                .id(SUBSCRIPTION_ID)
                .referenceId(api.getId())
                .referenceType(SubscriptionReferenceType.API)
                .applicationId(application.getId())
                .status(status)
                .build()
        );

        // When
        var result = usecase.execute(new Input(SUBSCRIPTION_ID, AUDIT_INFO));

        // Then
        assertThat(result.subscription())
            .extracting(SubscriptionEntity::getId, SubscriptionEntity::getStatus)
            .containsExactly(SUBSCRIPTION_ID, SubscriptionEntity.Status.CLOSED);
    }

    @ParameterizedTest
    @EnumSource(value = SubscriptionEntity.Status.class, names = { "ACCEPTED", "PAUSED" })
    void should_close_api_product_subscription_with_product_side_effects(SubscriptionEntity.Status status) {
        // Given
        var apiProductId = "api-product-id";
        var application = givenExistingApplication(
            BaseApplicationEntity.builder().id(APPLICATION_ID).apiKeyMode(ApiKeyMode.EXCLUSIVE).build()
        );
        var subscription = givenExistingSubscription(
            SubscriptionFixtures.aSubscription()
                .toBuilder()
                .id(SUBSCRIPTION_ID)
                .referenceId(apiProductId)
                .referenceType(SubscriptionReferenceType.API_PRODUCT)
                .applicationId(application.getId())
                .planId("plan-id")
                .status(status)
                .build()
        );
        givenExistingApiKeysForSubscription(
            List.of(
                ApiKeyFixtures.anApiKey()
                    .toBuilder()
                    .id("api-key-id")
                    .key("api-key")
                    .applicationId(application.getId())
                    .subscriptions(List.of(subscription.getId()))
                    .revoked(false)
                    .expireAt(Instant.now().plus(1, ChronoUnit.DAYS).atZone(ZoneId.systemDefault()))
                    .build()
            )
        );

        // When
        var result = usecase.execute(new Input(SUBSCRIPTION_ID, AUDIT_INFO));

        // Then
        assertThat(result.subscription().getStatus()).isEqualTo(SubscriptionEntity.Status.CLOSED);
        assertThat(apiKeyCrudService.storage()).allMatch(ApiKeyEntity::isRevoked);
        assertThat(triggerNotificationService.getHookNotifications()).containsExactly(
            new SubscriptionClosedApiProductHookContext(apiProductId, APPLICATION_ID, "plan-id", SUBSCRIPTION_ID)
        );
        assertThat(triggerNotificationService.getApplicationNotifications()).containsExactly(
            new ApplicationNotification(
                new SubscriptionClosedApplicationHookContext(
                    APPLICATION_ID,
                    SubscriptionReferenceType.API_PRODUCT,
                    apiProductId,
                    "plan-id",
                    SUBSCRIPTION_ID
                )
            )
        );
        assertThat(auditCrudServiceInMemory.storage())
            .extracting(AuditEntity::getReferenceType)
            .contains(AuditEntity.AuditReferenceType.API_PRODUCT, AuditEntity.AuditReferenceType.APPLICATION);
        assertThat(apiCrudService.storage()).isEmpty();
    }

    @ParameterizedTest
    @EnumSource(value = SubscriptionEntity.Status.class, names = { "ACCEPTED", "PAUSED" })
    void should_trigger_api_and_application_notification(SubscriptionEntity.Status status) {
        // Given
        var api = givenExistingApi(ApiFixtures.aProxyApiV4());
        var application = givenExistingApplication(BaseApplicationEntity.builder().id(APPLICATION_ID).build());
        givenExistingSubscription(
            SubscriptionFixtures.aSubscription()
                .toBuilder()
                .id(SUBSCRIPTION_ID)
                .applicationId(application.getId())
                .referenceId(api.getId())
                .referenceType(SubscriptionReferenceType.API)
                .planId("plan-id")
                .status(status)
                .build()
        );

        // When
        usecase.execute(new Input(SUBSCRIPTION_ID, AUDIT_INFO));

        // Then
        assertThat(triggerNotificationService.getHookNotifications()).containsExactly(
            new SubscriptionClosedApiHookContext(api.getId(), APPLICATION_ID, "plan-id", SUBSCRIPTION_ID)
        );
        assertThat(triggerNotificationService.getApplicationNotifications()).containsExactly(
            new ApplicationNotification(
                new SubscriptionClosedApplicationHookContext(
                    APPLICATION_ID,
                    SubscriptionReferenceType.API,
                    api.getId(),
                    "plan-id",
                    SUBSCRIPTION_ID
                )
            )
        );
    }

    @Test
    void should_trigger_api_product_notification_with_subscription_id() {
        // Given
        var application = givenExistingApplication(BaseApplicationEntity.builder().id(APPLICATION_ID).build());
        givenExistingSubscription(
            SubscriptionFixtures.aSubscription()
                .toBuilder()
                .id(SUBSCRIPTION_ID)
                .applicationId(application.getId())
                .referenceId(PRODUCT_ID)
                .referenceType(SubscriptionReferenceType.API_PRODUCT)
                .planId("plan-id")
                .status(SubscriptionEntity.Status.ACCEPTED)
                .build()
        );

        // When
        usecase.execute(new Input(SUBSCRIPTION_ID, AUDIT_INFO));

        // Then
        assertThat(triggerNotificationService.getHookNotifications()).containsExactly(
            new SubscriptionClosedApiProductHookContext(PRODUCT_ID, APPLICATION_ID, "plan-id", SUBSCRIPTION_ID)
        );
        assertThat(triggerNotificationService.getApplicationNotifications()).containsExactly(
            new ApplicationNotification(
                new SubscriptionClosedApplicationHookContext(
                    APPLICATION_ID,
                    SubscriptionReferenceType.API_PRODUCT,
                    PRODUCT_ID,
                    "plan-id",
                    SUBSCRIPTION_ID
                )
            )
        );
    }

    @ParameterizedTest
    @EnumSource(value = SubscriptionEntity.Status.class, names = { "ACCEPTED", "PAUSED" })
    void should_create_audit_for_api_and_application(SubscriptionEntity.Status status) {
        // Given
        var api = givenExistingApi(ApiFixtures.aProxyApiV4());
        var application = givenExistingApplication(BaseApplicationEntity.builder().id(APPLICATION_ID).build());
        givenExistingSubscription(
            SubscriptionFixtures.aSubscription()
                .toBuilder()
                .id(SUBSCRIPTION_ID)
                .referenceId(api.getId())
                .referenceType(SubscriptionReferenceType.API)
                .applicationId(application.getId())
                .status(status)
                .build()
        );

        // When
        usecase.execute(new Input(SUBSCRIPTION_ID, AUDIT_INFO));

        // Then
        assertThat(auditCrudServiceInMemory.storage())
            .usingRecursiveFieldByFieldElementComparatorIgnoringFields("createdAt", "patch")
            .containsExactly(
                new AuditEntity(
                    "audit-id",
                    ORGANIZATION_ID,
                    ENVIRONMENT_ID,
                    AuditEntity.AuditReferenceType.API,
                    api.getId(),
                    USER_ID,
                    Map.of("APPLICATION", APPLICATION_ID),
                    SubscriptionAuditEvent.SUBSCRIPTION_CLOSED.name(),
                    ZonedDateTime.now(),
                    ""
                ),
                new AuditEntity(
                    "audit-id",
                    ORGANIZATION_ID,
                    ENVIRONMENT_ID,
                    AuditEntity.AuditReferenceType.APPLICATION,
                    APPLICATION_ID,
                    USER_ID,
                    Map.of("API", api.getId()),
                    SubscriptionAuditEvent.SUBSCRIPTION_CLOSED.name(),
                    ZonedDateTime.now(),
                    ""
                )
            );
    }

    @ParameterizedTest
    @EnumSource(value = SubscriptionEntity.Status.class, names = { "ACCEPTED", "PAUSED" })
    void should_not_revoke_keys_for_application_in_shared_api_key_mode(SubscriptionEntity.Status status) {
        // Given
        var api = givenExistingApi(ApiFixtures.aProxyApiV4());
        var application = givenExistingApplication(
            BaseApplicationEntity.builder().id(APPLICATION_ID).apiKeyMode(ApiKeyMode.SHARED).build()
        );
        var subscription = givenExistingSubscription(
            SubscriptionFixtures.aSubscription()
                .toBuilder()
                .id(SUBSCRIPTION_ID)
                .referenceId(api.getId())
                .referenceType(SubscriptionReferenceType.API)
                .applicationId(application.getId())
                .status(status)
                .build()
        );
        givenExistingApiKeysForSubscription(
            List.of(
                ApiKeyFixtures.anApiKey()
                    .toBuilder()
                    .id("api-key-id")
                    .key("api-key")
                    .applicationId(application.getId())
                    .subscriptions(List.of(subscription.getId()))
                    .revoked(false)
                    .expireAt(Instant.now().plus(1, ChronoUnit.DAYS).atZone(ZoneId.systemDefault()))
                    .build()
            )
        );

        // When
        usecase.execute(new Input(SUBSCRIPTION_ID, AUDIT_INFO));

        // Then
        var revokedKeys = apiKeyCrudService.storage().stream().filter(ApiKeyEntity::isRevoked).toList();
        assertThat(revokedKeys).isEmpty();
    }

    @ParameterizedTest
    @EnumSource(value = SubscriptionEntity.Status.class, names = { "ACCEPTED", "PAUSED" })
    void should_close_federated_subscription(SubscriptionEntity.Status status) {
        // Given
        var api = givenExistingApi(ApiFixtures.aFederatedApi());
        var application = givenExistingApplication(
            BaseApplicationEntity.builder().id(APPLICATION_ID).apiKeyMode(ApiKeyMode.EXCLUSIVE).build()
        );
        var subscription = givenExistingSubscription(
            SubscriptionFixtures.aSubscription()
                .toBuilder()
                .id(SUBSCRIPTION_ID)
                .referenceId(api.getId())
                .referenceType(SubscriptionReferenceType.API)
                .applicationId(application.getId())
                .status(status)
                .metadata(Map.of("api-key-provider-id", "value"))
                .build()
        );
        givenExistingApiKeysForSubscription(
            List.of(
                ApiKeyFixtures.anApiKey()
                    .toBuilder()
                    .id("api-key-id")
                    .key("api-key")
                    .applicationId(application.getId())
                    .subscriptions(List.of(subscription.getId()))
                    .revoked(false)
                    .expireAt(Instant.now().plus(1, ChronoUnit.DAYS).atZone(ZoneId.systemDefault()))
                    .build()
            )
        );

        // When
        usecase.execute(new Input(SUBSCRIPTION_ID, AUDIT_INFO));

        // Then
        assertThat(integrationAgent.closedSubscriptions("integration-id"))
            .extracting(SubscriptionEntity::getId)
            .containsExactly(SUBSCRIPTION_ID);
        assertThat(subscriptionCrudService.get(subscription.getId()).getStatus()).isEqualTo(SubscriptionEntity.Status.CLOSED);
    }

    @Test
    void should_answer_and_audit_the_message_vpns_of_the_deletion_warning_of_a_federated_close() {
        givenAcceptedFederatedSubscription();
        var warning = new DeletionWarning(List.of("vpn-a"), true);
        when(deletionWarningDomainService.of(any(SubscriptionEntity.class))).thenReturn(warning);

        var output = usecase.execute(new Input(SUBSCRIPTION_ID, AUDIT_INFO));

        assertThat(output.deletionWarning()).isEqualTo(warning);
        assertThat(output.subscription().getStatus()).isEqualTo(SubscriptionEntity.Status.CLOSED);
        assertThat(auditCrudServiceInMemory.storage())
            .extracting(AuditEntity::getEvent)
            .containsExactly("SUBSCRIPTION_CLOSED", "SUBSCRIPTION_CLOSED");
        assertThat(auditCrudServiceInMemory.storage()).allSatisfy(audit ->
            assertThat(audit.getPatch()).contains("/deletionWarning").contains("vpn-a").contains("CLOSED")
        );
    }

    @Test
    void should_audit_no_deletion_warning_when_the_federated_close_warns_on_nothing() {
        givenAcceptedFederatedSubscription();

        var output = usecase.execute(new Input(SUBSCRIPTION_ID, AUDIT_INFO));

        assertThat(output.deletionWarning()).isEqualTo(DeletionWarning.NONE);
        assertThat(auditCrudServiceInMemory.storage()).allSatisfy(audit -> assertThat(audit.getPatch()).doesNotContain("deletionWarning"));
    }

    @Test
    void should_not_compute_a_deletion_warning_for_a_close_without_an_integration() {
        var api = givenExistingApi(ApiFixtures.aProxyApiV4());
        var application = givenExistingApplication(
            BaseApplicationEntity.builder().id(APPLICATION_ID).apiKeyMode(ApiKeyMode.EXCLUSIVE).build()
        );
        givenExistingSubscription(
            SubscriptionFixtures.aSubscription()
                .toBuilder()
                .id(SUBSCRIPTION_ID)
                .referenceId(api.getId())
                .referenceType(SubscriptionReferenceType.API)
                .applicationId(application.getId())
                .status(SubscriptionEntity.Status.ACCEPTED)
                .build()
        );

        var output = usecase.execute(new Input(SUBSCRIPTION_ID, AUDIT_INFO));

        assertThat(output.deletionWarning()).isEqualTo(DeletionWarning.NONE);
        verifyNoInteractions(deletionWarningDomainService);
    }

    @Test
    void should_label_a_federated_subscription_closed_with_an_old_agent() {
        var subscription = givenAcceptedFederatedSubscription();
        integrationAgent.configureOldAgentFor("integration-id");

        usecase.execute(new Input(SUBSCRIPTION_ID, AUDIT_INFO));

        var closed = subscriptionCrudService.get(subscription.getId());
        assertThat(closed.getStatus()).isEqualTo(SubscriptionEntity.Status.CLOSED);
        assertThat(closed.getMetadata())
            .containsEntry("api-key-provider-id", "value")
            .containsEntry("closedWithOldAgent", "true")
            .containsEntry("closedWithOldAgentClientId", "client-id");
    }

    @Test
    void should_not_label_a_federated_subscription_closed_with_an_agent_reporting_identity() {
        var subscription = givenAcceptedFederatedSubscription();

        usecase.execute(new Input(SUBSCRIPTION_ID, AUDIT_INFO));

        assertThat(subscriptionCrudService.get(subscription.getId()).getMetadata()).doesNotContainKey("closedWithOldAgent");
    }

    @Test
    void should_record_the_close_request_before_sending_the_close_and_remove_it_once_closed() {
        givenAcceptedFederatedSubscription();

        usecase.execute(new Input(SUBSCRIPTION_ID, AUDIT_INFO));

        assertThat(integrationAgent.closedSubscriptions("integration-id"))
            .singleElement()
            .satisfies(sent ->
                assertThat(sent.getMetadata()).containsKey("closeRequestedAt").containsEntry("api-key-provider-id", "value")
            );
        var closed = subscriptionCrudService.get(SUBSCRIPTION_ID);
        assertThat(closed.getStatus()).isEqualTo(SubscriptionEntity.Status.CLOSED);
        assertThat(closed.getMetadata()).doesNotContainKey("closeRequestedAt").containsEntry("api-key-provider-id", "value");
    }

    static Stream<RuntimeException> refusalsBeforeSending() {
        return Stream.of(
            new IntegrationAgentRefusedException("integration-id", "Organization unreadable"),
            new IntegrationAgentRefusedException("integration-id", "the agent is not connected")
        );
    }

    @ParameterizedTest
    @MethodSource("refusalsBeforeSending")
    void should_refuse_the_close_with_the_reason_and_clear_the_close_request_when_nothing_was_sent(RuntimeException refusal) {
        givenAcceptedFederatedSubscription();
        integrationAgent.configureUnsubscribeFailureFor("integration-id", refusal);

        var throwable = catchThrowable(() -> usecase.execute(new Input(SUBSCRIPTION_ID, AUDIT_INFO)));

        assertThat(throwable)
            .isInstanceOf(FederatedCloseRefusedException.class)
            .hasMessage("The provider could not remove the access: the subscription is still active. Reason: " + refusal.getMessage())
            .extracting("technicalCode")
            .isEqualTo("subscription.closeRefusedByProvider");
        var stored = subscriptionCrudService.get(SUBSCRIPTION_ID);
        assertThat(stored.getStatus()).isEqualTo(SubscriptionEntity.Status.ACCEPTED);
        assertThat(stored.getMetadata()).doesNotContainKey("closeRequestedAt");
        assertThat(triggerNotificationService.getApplicationNotifications()).isEmpty();
    }

    static Stream<RuntimeException> failuresAfterSending() {
        return Stream.of(
            new IntegrationSubscriptionException("Access request ar-1 could not be deleted: Event Portal answered 500"),
            new IntegrationSubscriptionException("No reply received in time"),
            new IllegalStateException("No reply received in time")
        );
    }

    @ParameterizedTest
    @MethodSource("failuresAfterSending")
    void should_refuse_the_close_and_keep_the_close_request_when_the_agent_answers_an_error_or_not_at_all(RuntimeException failure) {
        givenAcceptedFederatedSubscription();
        integrationAgent.configureUnsubscribeFailureFor("integration-id", failure);

        var throwable = catchThrowable(() -> usecase.execute(new Input(SUBSCRIPTION_ID, AUDIT_INFO)));

        assertThat(throwable)
            .isInstanceOf(FederatedCloseRefusedException.class)
            .hasMessage("The provider could not remove the access: the subscription is still active. Reason: " + failure.getMessage());
        var stored = subscriptionCrudService.get(SUBSCRIPTION_ID);
        assertThat(stored.getStatus()).isEqualTo(SubscriptionEntity.Status.ACCEPTED);
        assertThat(stored.getMetadata()).containsKey("closeRequestedAt");
    }

    @Test
    void should_keep_the_close_request_of_a_sent_attempt_when_a_retry_is_refused_before_sending() {
        givenAcceptedFederatedSubscription();
        TimeProvider.overrideClock(Clock.fixed(Instant.ofEpochMilli(1000), ZoneOffset.UTC));
        integrationAgent.configureUnsubscribeFailureFor(
            "integration-id",
            new IntegrationSubscriptionException("No reply received in time")
        );
        catchThrowable(() -> usecase.execute(new Input(SUBSCRIPTION_ID, AUDIT_INFO)));
        TimeProvider.overrideClock(Clock.fixed(Instant.ofEpochMilli(2000), ZoneOffset.UTC));
        integrationAgent.configureUnsubscribeFailureFor(
            "integration-id",
            new IntegrationAgentRefusedException("integration-id", "the agent is not connected")
        );

        var throwable = catchThrowable(() -> usecase.execute(new Input(SUBSCRIPTION_ID, AUDIT_INFO)));

        assertThat(throwable).isInstanceOf(FederatedCloseRefusedException.class).hasMessageEndingWith("the agent is not connected");
        assertThat(subscriptionCrudService.get(SUBSCRIPTION_ID).getMetadata()).containsEntry("closeRequestedAt", "1000");
    }

    @Test
    void should_return_and_audit_the_agent_reason_on_one_line_and_cut_at_500_characters() {
        givenAcceptedFederatedSubscription();
        var longTail = "x".repeat(600);
        integrationAgent.configureUnsubscribeFailureFor(
            "integration-id",
            new IntegrationSubscriptionException("first line\nsecond\u0007line " + longTail)
        );

        var throwable = catchThrowable(() -> usecase.execute(new Input(SUBSCRIPTION_ID, AUDIT_INFO)));

        var expectedReason = ("first line second line " + longTail).substring(0, 500);
        assertThat(throwable)
            .isInstanceOf(FederatedCloseRefusedException.class)
            .hasMessage("The provider could not remove the access: the subscription is still active. Reason: " + expectedReason);
        assertThat(auditCrudServiceInMemory.storage())
            .isNotEmpty()
            .allSatisfy(audit -> assertThat(audit.getPatch()).contains(expectedReason).doesNotContain(expectedReason + "x"));
    }

    @Test
    void should_refuse_the_close_of_an_access_reported_not_found_without_recording_it_or_calling_the_agent() {
        givenAcceptedFederatedSubscription();
        closeSubscriptionDomainService.setSolaceNotFoundQueryService(subscription -> SUBSCRIPTION_ID.equals(subscription.getId()));

        var throwable = catchThrowable(() -> usecase.execute(new Input(SUBSCRIPTION_ID, AUDIT_INFO)));

        assertThat(throwable)
            .isInstanceOf(FederatedCloseRefusedException.class)
            .hasMessage(
                "The provider could not remove the access: the subscription is still active. Reason: Solace reports this access as not " +
                    "found: recreate it in Solace, or close the subscription in Gravitee only"
            );
        var stored = subscriptionCrudService.get(SUBSCRIPTION_ID);
        assertThat(stored.getStatus()).isEqualTo(SubscriptionEntity.Status.ACCEPTED);
        assertThat(stored.getMetadata()).doesNotContainKey("closeRequestedAt");
        assertThat(integrationAgent.closedSubscriptions("integration-id")).isNull();
        assertThat(auditCrudServiceInMemory.storage()).extracting(AuditEntity::getEvent).contains("SUBSCRIPTION_CLOSE_REFUSED");
    }

    @Test
    void should_audit_a_refused_close_on_the_api_and_the_application_with_the_reason() {
        var subscription = givenAcceptedFederatedSubscription();
        integrationAgent.configureUnsubscribeFailureFor("integration-id", new IntegrationAgentRefusedException("integration-id", "held"));

        catchThrowable(() -> usecase.execute(new Input(SUBSCRIPTION_ID, AUDIT_INFO)));

        assertThat(auditCrudServiceInMemory.storage())
            .extracting(AuditEntity::getReferenceType, AuditEntity::getEvent)
            .containsExactly(
                tuple(AuditEntity.AuditReferenceType.API, "SUBSCRIPTION_CLOSE_REFUSED"),
                tuple(AuditEntity.AuditReferenceType.APPLICATION, "SUBSCRIPTION_CLOSE_REFUSED")
            );
        assertThat(auditCrudServiceInMemory.storage()).allSatisfy(audit ->
            assertThat(audit.getPatch()).contains("/closeRefusal").contains("held").doesNotContain("CLOSED")
        );
        assertThat(subscriptionCrudService.get(subscription.getId()).getStatus()).isEqualTo(SubscriptionEntity.Status.ACCEPTED);
    }

    @Test
    void should_complete_a_requested_close_without_calling_the_agent() {
        givenAcceptedFederatedSubscription();
        integrationAgent.configureUnsubscribeFailureFor(
            "integration-id",
            new IntegrationSubscriptionException("No reply received in time")
        );
        catchThrowable(() -> usecase.execute(new Input(SUBSCRIPTION_ID, AUDIT_INFO)));

        var completed = closeSubscriptionDomainService.completeRequestedClose(SUBSCRIPTION_ID, AUDIT_INFO);

        assertThat(completed.getStatus()).isEqualTo(SubscriptionEntity.Status.CLOSED);
        assertThat(completed.getMetadata()).doesNotContainKey("closeRequestedAt");
        assertThat(subscriptionCrudService.get(SUBSCRIPTION_ID).getStatus()).isEqualTo(SubscriptionEntity.Status.CLOSED);
        assertThat(integrationAgent.closedSubscriptions("integration-id")).isNull();
        assertThat(auditCrudServiceInMemory.storage()).extracting(AuditEntity::getEvent).contains("SUBSCRIPTION_CLOSED");
    }

    @Test
    void should_complete_a_requested_close_of_a_paused_subscription() {
        var subscription = givenAcceptedFederatedSubscription();
        subscriptionCrudService.update(
            subscription.toBuilder().status(SubscriptionEntity.Status.PAUSED).metadata(Map.of("closeRequestedAt", "1")).build()
        );

        var completed = closeSubscriptionDomainService.completeRequestedClose(SUBSCRIPTION_ID, AUDIT_INFO);

        assertThat(completed.getStatus()).isEqualTo(SubscriptionEntity.Status.CLOSED);
        assertThat(integrationAgent.closedSubscriptions("integration-id")).isNull();
    }

    @Test
    void should_close_by_provider_without_the_agent_and_drop_the_close_request() {
        var subscription = givenAcceptedFederatedSubscription();
        subscriptionCrudService.update(subscription.toBuilder().metadata(Map.of("closeRequestedAt", "1", "registrationId", "r-1")).build());

        var closed = closeSubscriptionDomainService.closeByProvider(SUBSCRIPTION_ID, "Revoked in Solace", AUDIT_INFO);

        assertThat(closed.getStatus()).isEqualTo(SubscriptionEntity.Status.CLOSED);
        assertThat(closed.getReasonMessage()).isEqualTo("Revoked in Solace");
        assertThat(closed.getMetadata()).containsOnlyKeys("registrationId");
        assertThat(subscriptionCrudService.get(SUBSCRIPTION_ID).getStatus()).isEqualTo(SubscriptionEntity.Status.CLOSED);
        assertThat(integrationAgent.closedSubscriptions("integration-id")).isNull();
        assertThat(auditCrudServiceInMemory.storage()).extracting(AuditEntity::getEvent).containsOnly("SUBSCRIPTION_CLOSED_BY_PROVIDER");
        assertThat(triggerNotificationService.getApplicationNotifications()).hasSize(1);
    }

    @Test
    void should_close_by_provider_a_paused_subscription() {
        var subscription = givenAcceptedFederatedSubscription();
        subscriptionCrudService.update(subscription.toBuilder().status(SubscriptionEntity.Status.PAUSED).build());

        var closed = closeSubscriptionDomainService.closeByProvider(SUBSCRIPTION_ID, "Rejected in Solace", AUDIT_INFO);

        assertThat(closed.getStatus()).isEqualTo(SubscriptionEntity.Status.CLOSED);
    }

    @Test
    void should_not_close_by_provider_a_subscription_no_longer_accepted() {
        var subscription = givenAcceptedFederatedSubscription();
        subscriptionCrudService.update(subscription.close());

        var result = closeSubscriptionDomainService.closeByProvider(SUBSCRIPTION_ID, "Revoked in Solace", AUDIT_INFO);

        assertThat(result.getReasonMessage()).isNull();
        assertThat(auditCrudServiceInMemory.storage()).isEmpty();
        assertThat(triggerNotificationService.getApplicationNotifications()).isEmpty();
    }

    @Nested
    class ProviderStatusRow {

        private final FederatedSubscriptionStatusCrudServiceInMemory statusCrudService =
            new FederatedSubscriptionStatusCrudServiceInMemory();

        @BeforeEach
        void setUp() {
            closeSubscriptionDomainService.setFederatedSubscriptionStatusCrudService(statusCrudService);
            statusCrudService.initWith(
                List.of(
                    FederatedSubscriptionStatus.builder()
                        .subscriptionId(SUBSCRIPTION_ID)
                        .integrationId("integration-id")
                        .status(FederatedSubscriptionStatus.Status.GRANTED)
                        .build()
                )
            );
        }

        @Test
        void should_drop_the_provider_status_once_the_agent_confirmed_the_close() {
            givenAcceptedFederatedSubscription();

            usecase.execute(new Input(SUBSCRIPTION_ID, AUDIT_INFO));

            assertThat(statusCrudService.storage()).isEmpty();
        }

        @Test
        void should_keep_the_provider_status_when_the_agent_did_not_confirm_the_close() {
            givenAcceptedFederatedSubscription();
            integrationAgent.configureUnsubscribeFailureFor(
                "integration-id",
                new IntegrationSubscriptionException("No reply received in time")
            );

            catchThrowable(() -> usecase.execute(new Input(SUBSCRIPTION_ID, AUDIT_INFO)));

            assertThat(statusCrudService.storage()).hasSize(1);
        }

        @Test
        void should_drop_the_provider_status_when_a_requested_close_is_completed() {
            var subscription = givenAcceptedFederatedSubscription();
            subscriptionCrudService.update(subscription.toBuilder().metadata(Map.of("closeRequestedAt", "1")).build());

            closeSubscriptionDomainService.completeRequestedClose(SUBSCRIPTION_ID, AUDIT_INFO);

            assertThat(statusCrudService.storage()).isEmpty();
        }

        @Test
        void should_keep_the_provider_status_of_a_subscription_the_provider_closed() {
            givenAcceptedFederatedSubscription();

            closeSubscriptionDomainService.closeByProvider(SUBSCRIPTION_ID, "Revoked in Solace", AUDIT_INFO);

            assertThat(statusCrudService.storage()).hasSize(1);
        }
    }

    @Test
    void should_refuse_the_close_with_a_placeholder_reason_when_the_failure_has_no_message() {
        givenAcceptedFederatedSubscription();
        integrationAgent.configureUnsubscribeFailureFor("integration-id", new IntegrationSubscriptionException(" "));

        var throwable = catchThrowable(() -> usecase.execute(new Input(SUBSCRIPTION_ID, AUDIT_INFO)));

        assertThat(throwable).isInstanceOf(FederatedCloseRefusedException.class).hasMessageEndingWith("Reason: no reason given");
    }

    @Test
    void should_not_complete_a_requested_close_of_a_subscription_no_longer_accepted() {
        var subscription = givenAcceptedFederatedSubscription();
        subscriptionCrudService.update(
            subscription.close().toBuilder().metadata(Map.of("closeRequestedAt", "1", "api-key-provider-id", "value")).build()
        );

        var result = closeSubscriptionDomainService.completeRequestedClose(SUBSCRIPTION_ID, AUDIT_INFO);

        assertThat(result.getMetadata()).containsKey("closeRequestedAt");
        assertThat(auditCrudServiceInMemory.storage()).isEmpty();
        assertThat(triggerNotificationService.getApplicationNotifications()).isEmpty();
    }

    @Test
    void should_not_complete_a_close_that_was_not_requested() {
        givenAcceptedFederatedSubscription();

        var result = closeSubscriptionDomainService.completeRequestedClose(SUBSCRIPTION_ID, AUDIT_INFO);

        assertThat(result.getStatus()).isEqualTo(SubscriptionEntity.Status.ACCEPTED);
        assertThat(subscriptionCrudService.get(SUBSCRIPTION_ID).getStatus()).isEqualTo(SubscriptionEntity.Status.ACCEPTED);
        assertThat(auditCrudServiceInMemory.storage()).isEmpty();
    }

    private SubscriptionEntity givenAcceptedFederatedSubscription() {
        var api = givenExistingApi(ApiFixtures.aFederatedApi());
        var application = givenExistingApplication(
            BaseApplicationEntity.builder().id(APPLICATION_ID).apiKeyMode(ApiKeyMode.EXCLUSIVE).build()
        );
        return givenExistingSubscription(
            SubscriptionFixtures.aSubscription()
                .toBuilder()
                .id(SUBSCRIPTION_ID)
                .referenceId(api.getId())
                .referenceType(SubscriptionReferenceType.API)
                .applicationId(application.getId())
                .clientId("client-id")
                .status(SubscriptionEntity.Status.ACCEPTED)
                .metadata(Map.of("api-key-provider-id", "value"))
                .build()
        );
    }

    private Api givenExistingApi(Api api) {
        apiCrudService.initWith(List.of(api));
        return api;
    }

    private void givenExistingApiKeysForSubscription(List<ApiKeyEntity> apiKeys) {
        apiKeyCrudService.initWith(apiKeys);
    }

    private BaseApplicationEntity givenExistingApplication(BaseApplicationEntity application) {
        applicationCrudService.initWith(List.of(application));
        return application;
    }

    private SubscriptionEntity givenExistingSubscription(SubscriptionEntity subscription) {
        subscriptionCrudService.initWith(List.of(subscription));
        return subscription;
    }

    private Plan givenExistingPlan(Plan plan) {
        planCrudService.initWith(List.of(plan));
        return plan;
    }
}
