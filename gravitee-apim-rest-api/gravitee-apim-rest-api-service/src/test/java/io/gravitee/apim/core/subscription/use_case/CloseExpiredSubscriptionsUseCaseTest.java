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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import fixtures.core.model.ApiFixtures;
import fixtures.core.model.PlanFixtures;
import fixtures.core.model.SubscriptionFixtures;
import inmemory.ApiCrudServiceInMemory;
import inmemory.ApiKeyCrudServiceInMemory;
import inmemory.ApiKeyQueryServiceInMemory;
import inmemory.ApiProductCrudServiceInMemory;
import inmemory.ApplicationCrudServiceInMemory;
import inmemory.AuditCrudServiceInMemory;
import inmemory.EnvironmentCrudServiceInMemory;
import inmemory.GroupQueryServiceInMemory;
import inmemory.InMemoryAlternative;
import inmemory.IntegrationAgentInMemory;
import inmemory.MembershipCrudServiceInMemory;
import inmemory.MembershipQueryServiceInMemory;
import inmemory.PlanCrudServiceInMemory;
import inmemory.RoleQueryServiceInMemory;
import inmemory.SubscriptionCrudServiceInMemory;
import inmemory.SubscriptionQueryServiceInMemory;
import inmemory.TriggerNotificationDomainServiceInMemory;
import inmemory.UserCrudServiceInMemory;
import io.gravitee.apim.core.api.model.Api;
import io.gravitee.apim.core.api_key.domain_service.RevokeApiKeyDomainService;
import io.gravitee.apim.core.api_product.model.ApiProduct;
import io.gravitee.apim.core.audit.domain_service.AuditDomainService;
import io.gravitee.apim.core.audit.model.AuditActor;
import io.gravitee.apim.core.audit.model.AuditEntity;
import io.gravitee.apim.core.audit.model.AuditEntity.AuditReferenceType;
import io.gravitee.apim.core.environment.model.Environment;
import io.gravitee.apim.core.federated_subscription_status.domain_service.DeletionWarningDomainService;
import io.gravitee.apim.core.federated_subscription_status.domain_service.FederatedOwnersNoticeDomainService;
import io.gravitee.apim.core.integration.exception.IntegrationAgentRefusedException;
import io.gravitee.apim.core.membership.domain_service.ApiPrimaryOwnerDomainService;
import io.gravitee.apim.core.membership.domain_service.ApplicationPrimaryOwnerDomainService;
import io.gravitee.apim.core.membership.model.PrimaryOwnerEntity;
import io.gravitee.apim.core.membership.query_service.MembershipQueryService;
import io.gravitee.apim.core.notification.domain_service.TriggerNotificationDomainService;
import io.gravitee.apim.core.notification.model.Recipient;
import io.gravitee.apim.core.notification.model.hook.FederatedExpiryCloseRefusedApiHookContext;
import io.gravitee.apim.core.notification.model.hook.FederatedExpiryCloseRefusedApplicationHookContext;
import io.gravitee.apim.core.plan.model.Plan;
import io.gravitee.apim.core.subscription.domain_service.CloseSubscriptionDomainService;
import io.gravitee.apim.core.subscription.domain_service.RejectSubscriptionDomainService;
import io.gravitee.apim.core.subscription.exception.FederatedCloseRefusedException;
import io.gravitee.apim.core.subscription.model.DeletionWarning;
import io.gravitee.apim.core.subscription.model.FederatedSubscriptionMetadata;
import io.gravitee.apim.core.subscription.model.SubscriptionEntity;
import io.gravitee.apim.core.subscription.model.SubscriptionReferenceType;
import io.gravitee.apim.infra.json.jackson.JacksonJsonDiffProcessor;
import io.gravitee.common.utils.TimeProvider;
import io.gravitee.rest.api.model.BaseApplicationEntity;
import io.gravitee.rest.api.service.common.UuidString;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class CloseExpiredSubscriptionsUseCaseTest {

    private static final String USER_ID = "user-id";
    private static final AuditActor AUDIT_ACTOR = AuditActor.builder().userId(USER_ID).build();

    private final ApiCrudServiceInMemory apiCrudService = new ApiCrudServiceInMemory();
    private final ApiProductCrudServiceInMemory apiProductCrudService = new ApiProductCrudServiceInMemory();
    private final EnvironmentCrudServiceInMemory environmentCrudService = new EnvironmentCrudServiceInMemory();
    private final SubscriptionCrudServiceInMemory subscriptionCrudService = new SubscriptionCrudServiceInMemory();
    private final SubscriptionQueryServiceInMemory subscriptionQueryService = new SubscriptionQueryServiceInMemory(subscriptionCrudService);
    private final AuditCrudServiceInMemory auditCrudServiceInMemory = new AuditCrudServiceInMemory();
    private final ApplicationCrudServiceInMemory applicationCrudService = new ApplicationCrudServiceInMemory();
    private final PlanCrudServiceInMemory planCrudService = new PlanCrudServiceInMemory();
    private final GroupQueryServiceInMemory groupQueryService = new GroupQueryServiceInMemory();
    private final MembershipCrudServiceInMemory membershipCrudService = new MembershipCrudServiceInMemory();
    private final MembershipQueryService membershipQueryService = new MembershipQueryServiceInMemory(membershipCrudService);
    private final RoleQueryServiceInMemory roleQueryService = new RoleQueryServiceInMemory();

    private final IntegrationAgentInMemory integrationAgent = new IntegrationAgentInMemory();

    private final TriggerNotificationDomainServiceInMemory notifications = new TriggerNotificationDomainServiceInMemory();
    private final ApplicationPrimaryOwnerDomainService applicationOwners = mock(ApplicationPrimaryOwnerDomainService.class);
    private final ApiPrimaryOwnerDomainService apiOwners = mock(ApiPrimaryOwnerDomainService.class);
    private final FederatedOwnersNoticeDomainService ownersNotice = new FederatedOwnersNoticeDomainService(
        notifications,
        apiOwners,
        applicationOwners
    );

    private CloseSubscriptionDomainService closeSubscriptionDomainService;
    private CloseExpiredSubscriptionsUseCase usecase;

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
            notifications,
            userCrudService,
            applicationPrimaryOwnerDomainService
        );

        var apiKeyCrudService = new ApiKeyCrudServiceInMemory();
        var revokeApiKeyDomainService = new RevokeApiKeyDomainService(
            apiKeyCrudService,
            new ApiKeyQueryServiceInMemory(apiKeyCrudService),
            subscriptionCrudService,
            auditDomainService,
            notifications
        );

        closeSubscriptionDomainService = new CloseSubscriptionDomainService(
            subscriptionCrudService,
            applicationCrudService,
            auditDomainService,
            notifications,
            rejectSubscriptionDomainService,
            revokeApiKeyDomainService,
            apiCrudService,
            integrationAgent
        );
        usecase = new CloseExpiredSubscriptionsUseCase(
            subscriptionQueryService,
            subscriptionCrudService,
            environmentCrudService,
            apiCrudService,
            apiProductCrudService,
            closeSubscriptionDomainService,
            ownersNotice
        );

        givenExistingEnvironments(
            List.of(
                Environment.builder().id("env1").organizationId("org1").build(),
                Environment.builder().id("env2").organizationId("org2").build()
            )
        );
        givenExistingApis(
            List.of(Api.builder().id("api1").environmentId("env1").build(), Api.builder().id("api2").environmentId("env2").build())
        );
        givenExistingPlans(
            List.of(
                PlanFixtures.HttpV4.anApiKey().toBuilder().id("plan1").apiId("api1").referenceId("api1").build(),
                PlanFixtures.HttpV4.anApiKey().toBuilder().id("plan2").apiId("api2").referenceId("api2").build(),
                PlanFixtures.HttpV4.anApiKey()
                    .toBuilder()
                    .id("plan-product1")
                    .referenceId("product1")
                    .referenceType(io.gravitee.rest.api.model.v4.plan.GenericPlanEntity.ReferenceType.API_PRODUCT)
                    .build()
            )
        );
        givenExistingApplication(
            List.of(BaseApplicationEntity.builder().id("app1").build(), BaseApplicationEntity.builder().id("app2").build())
        );
        givenExistingApiProducts(List.of(ApiProduct.builder().id("product1").environmentId("env1").build()));
    }

    @AfterEach
    void tearDown() {
        Stream.of(
            apiCrudService,
            apiProductCrudService,
            environmentCrudService,
            subscriptionCrudService,
            auditCrudServiceInMemory,
            applicationCrudService,
            planCrudService
        ).forEach(InMemoryAlternative::reset);
        TimeProvider.overrideClock(Clock.systemDefaultZone());
    }

    @AfterAll
    static void afterAll() {
        UuidString.reset();
    }

    @Test
    void should_close_expired_subscriptions() {
        // Given
        var now = Instant.now();
        givenExistingSubscriptions(
            List.of(
                SubscriptionFixtures.aSubscription()
                    .toBuilder()
                    .id("s1")
                    .apiId("api1")
                    .referenceId("api1")
                    .referenceType(SubscriptionReferenceType.API)
                    .planId("plan1")
                    .applicationId("app1")
                    .status(SubscriptionEntity.Status.ACCEPTED)
                    .endingAt(now.minusSeconds(30).atZone(ZoneId.systemDefault()))
                    .build(),
                SubscriptionFixtures.aSubscription()
                    .toBuilder()
                    .id("s2")
                    .apiId("api2")
                    .referenceId("api2")
                    .referenceType(SubscriptionReferenceType.API)
                    .planId("plan2")
                    .applicationId("app2")
                    .status(SubscriptionEntity.Status.ACCEPTED)
                    .endingAt(now.minusSeconds(30).atZone(ZoneId.systemDefault()))
                    .build()
            )
        );

        // When
        var result = usecase.execute(new CloseExpiredSubscriptionsUseCase.Input(AUDIT_ACTOR));

        // Then
        assertThat(result.closedSubscriptions())
            .hasSize(2)
            .extracting(SubscriptionEntity::getStatus)
            .containsExactly(SubscriptionEntity.Status.CLOSED, SubscriptionEntity.Status.CLOSED);
    }

    @Test
    void should_audit_the_message_vpns_of_the_deletion_warning_of_an_expired_federated_subscription() {
        var deletionWarnings = mock(DeletionWarningDomainService.class);
        when(deletionWarnings.of(any(SubscriptionEntity.class))).thenReturn(new DeletionWarning(List.of("vpn-a"), true));
        closeSubscriptionDomainService.setDeletionWarningDomainService(deletionWarnings);
        givenExistingApis(List.of(ApiFixtures.aFederatedApi().toBuilder().id("federated-api").environmentId("env1").build()));
        givenExistingSubscriptions(
            List.of(
                SubscriptionFixtures.aSubscription()
                    .toBuilder()
                    .id("s1")
                    .apiId("federated-api")
                    .referenceId("federated-api")
                    .referenceType(SubscriptionReferenceType.API)
                    .planId("plan1")
                    .applicationId("app1")
                    .status(SubscriptionEntity.Status.ACCEPTED)
                    .endingAt(Instant.now().minusSeconds(30).atZone(ZoneId.systemDefault()))
                    .build()
            )
        );

        usecase.execute(new CloseExpiredSubscriptionsUseCase.Input(AUDIT_ACTOR));

        assertThat(auditCrudServiceInMemory.storage())
            .extracting(AuditEntity::getEvent)
            .containsExactly("SUBSCRIPTION_CLOSED", "SUBSCRIPTION_CLOSED");
        assertThat(auditCrudServiceInMemory.storage()).allSatisfy(audit ->
            assertThat(audit.getPatch()).contains("/deletionWarning").contains("vpn-a")
        );
    }

    @Test
    void should_create_audit_using_right_context() {
        // Given
        var now = Instant.now();
        givenExistingSubscriptions(
            List.of(
                SubscriptionFixtures.aSubscription()
                    .toBuilder()
                    .id("s1")
                    .apiId("api1")
                    .referenceId("api1")
                    .referenceType(SubscriptionReferenceType.API)
                    .planId("plan1")
                    .applicationId("app1")
                    .status(SubscriptionEntity.Status.ACCEPTED)
                    .endingAt(now.minusSeconds(30).atZone(ZoneId.systemDefault()))
                    .build(),
                SubscriptionFixtures.aSubscription()
                    .toBuilder()
                    .id("s2")
                    .apiId("api2")
                    .referenceId("api2")
                    .referenceType(SubscriptionReferenceType.API)
                    .planId("plan2")
                    .applicationId("app2")
                    .status(SubscriptionEntity.Status.ACCEPTED)
                    .endingAt(now.minusSeconds(30).atZone(ZoneId.systemDefault()))
                    .build()
            )
        );

        // When
        usecase.execute(new CloseExpiredSubscriptionsUseCase.Input(AUDIT_ACTOR));

        // Then
        assertThat(auditCrudServiceInMemory.storage())
            .hasSize(4)
            .extracting(
                AuditEntity::getOrganizationId,
                AuditEntity::getEnvironmentId,
                AuditEntity::getReferenceType,
                AuditEntity::getReferenceId,
                AuditEntity::getEvent,
                AuditEntity::getUser
            )
            .contains(
                tuple("org1", "env1", AuditReferenceType.API, "api1", "SUBSCRIPTION_CLOSED", USER_ID),
                tuple("org1", "env1", AuditReferenceType.APPLICATION, "app1", "SUBSCRIPTION_CLOSED", USER_ID),
                tuple("org2", "env2", AuditReferenceType.API, "api2", "SUBSCRIPTION_CLOSED", USER_ID),
                tuple("org2", "env2", AuditReferenceType.APPLICATION, "app2", "SUBSCRIPTION_CLOSED", USER_ID)
            );
    }

    @Test
    void should_close_expired_api_product_subscription() {
        var now = Instant.now();
        givenExistingSubscriptions(
            List.of(
                SubscriptionFixtures.aSubscription()
                    .toBuilder()
                    .id("s1")
                    .referenceId("product1")
                    .referenceType(SubscriptionReferenceType.API_PRODUCT)
                    .planId("plan-product1")
                    .applicationId("app1")
                    .status(SubscriptionEntity.Status.ACCEPTED)
                    .endingAt(now.minusSeconds(30).atZone(ZoneId.systemDefault()))
                    .build()
            )
        );

        var result = usecase.execute(new CloseExpiredSubscriptionsUseCase.Input(AUDIT_ACTOR));

        assertThat(result.closedSubscriptions())
            .hasSize(1)
            .extracting(SubscriptionEntity::getStatus)
            .containsExactly(SubscriptionEntity.Status.CLOSED);
    }

    @Test
    void should_close_legacy_subscription_with_apiId_only() {
        // Legacy subscriptions may have apiId set but referenceId/referenceType null
        var now = Instant.now();
        givenExistingSubscriptions(
            List.of(
                SubscriptionFixtures.aSubscription()
                    .toBuilder()
                    .id("s-legacy")
                    .apiId("api1")
                    .referenceId(null)
                    .referenceType(null)
                    .planId("plan1")
                    .applicationId("app1")
                    .status(SubscriptionEntity.Status.ACCEPTED)
                    .endingAt(now.minusSeconds(30).atZone(ZoneId.systemDefault()))
                    .build()
            )
        );

        var result = usecase.execute(new CloseExpiredSubscriptionsUseCase.Input(AUDIT_ACTOR));

        assertThat(result.closedSubscriptions())
            .hasSize(1)
            .extracting(SubscriptionEntity::getStatus)
            .containsExactly(SubscriptionEntity.Status.CLOSED);
    }

    @Test
    void should_do_nothing_when_no_subscription_to_close() {
        // Given
        var now = Instant.now();
        givenExistingSubscriptions(
            List.of(
                SubscriptionFixtures.aSubscription()
                    .toBuilder()
                    .id("s1")
                    .apiId("api1")
                    .referenceId("api1")
                    .referenceType(SubscriptionReferenceType.API)
                    .planId("plan1")
                    .applicationId("app1")
                    .status(SubscriptionEntity.Status.ACCEPTED)
                    .endingAt(now.plusSeconds(30).atZone(ZoneId.systemDefault()))
                    .build(),
                SubscriptionFixtures.aSubscription()
                    .toBuilder()
                    .id("s2")
                    .apiId("api2")
                    .referenceId("api2")
                    .referenceType(SubscriptionReferenceType.API)
                    .planId("plan2")
                    .applicationId("app2")
                    .status(SubscriptionEntity.Status.ACCEPTED)
                    .endingAt(now.plusSeconds(30).atZone(ZoneId.systemDefault()))
                    .build()
            )
        );

        // When
        var result = usecase.execute(new CloseExpiredSubscriptionsUseCase.Input(AUDIT_ACTOR));

        // Then
        assertThat(result.closedSubscriptions()).isEmpty();
        assertThat(auditCrudServiceInMemory.storage()).isEmpty();
    }

    @Test
    void should_close_the_next_expired_subscriptions_when_the_close_of_one_is_refused() {
        givenAnExpiredFederatedSubscriptionAnd(expired("s2", "api1"));
        givenTheAgentIsStopped();

        var result = usecase.execute(new CloseExpiredSubscriptionsUseCase.Input(AUDIT_ACTOR));

        assertThat(result.closedSubscriptions()).extracting(SubscriptionEntity::getId).containsExactly("s2");
        assertThat(subscriptionCrudService.get("s2").getStatus()).isEqualTo(SubscriptionEntity.Status.CLOSED);
    }

    @Test
    void should_close_the_next_expired_subscriptions_when_the_environment_of_one_is_unknown() {
        givenExistingSubscriptions(List.of(expired("s1", "unknown-api"), expired("s2", "api1")));

        var result = usecase.execute(new CloseExpiredSubscriptionsUseCase.Input(AUDIT_ACTOR));

        assertThat(result.closedSubscriptions()).extracting(SubscriptionEntity::getId).containsExactly("s2");
        assertThat(subscriptionCrudService.get("s1").getStatus()).isEqualTo(SubscriptionEntity.Status.ACCEPTED);
        assertThat(subscriptionCrudService.get("s1").getMetadata()).doesNotContainKeys(
            FederatedSubscriptionMetadata.EXPIRED_CLOSE_REFUSED_SINCE,
            FederatedSubscriptionMetadata.EXPIRED_CLOSE_REFUSAL
        );
    }

    @Test
    void should_keep_an_expired_subscription_accepted_with_the_reason_of_the_refusal() {
        givenAnExpiredFederatedSubscriptionAnd();
        givenTheAgentIsStopped();
        var now = Instant.now();
        TimeProvider.overrideClock(Clock.fixed(now, ZoneOffset.UTC));

        usecase.execute(new CloseExpiredSubscriptionsUseCase.Input(AUDIT_ACTOR));

        var kept = subscriptionCrudService.get("s1");
        assertThat(kept.getStatus()).isEqualTo(SubscriptionEntity.Status.ACCEPTED);
        assertThat(kept.getMetadata())
            .containsEntry(FederatedSubscriptionMetadata.EXPIRED_CLOSE_REFUSED_SINCE, String.valueOf(now.toEpochMilli()))
            .containsEntry(FederatedSubscriptionMetadata.EXPIRED_CLOSE_REFUSAL, "The agent is not connected");
    }

    @Test
    void should_keep_the_time_of_the_first_refusal_and_the_reason_of_the_last_one() {
        givenAnExpiredFederatedSubscriptionAnd();
        givenTheAgentIsStopped();
        var first = Instant.now();
        TimeProvider.overrideClock(Clock.fixed(first, ZoneOffset.UTC));
        usecase.execute(new CloseExpiredSubscriptionsUseCase.Input(AUDIT_ACTOR));

        TimeProvider.overrideClock(Clock.fixed(first.plusSeconds(3600), ZoneOffset.UTC));
        integrationAgent.configureUnsubscribeFailureFor(
            "integration-id",
            new IntegrationAgentRefusedException("integration-id", "The integration is held")
        );
        usecase.execute(new CloseExpiredSubscriptionsUseCase.Input(AUDIT_ACTOR));

        assertThat(subscriptionCrudService.get("s1").getMetadata())
            .containsEntry(FederatedSubscriptionMetadata.EXPIRED_CLOSE_REFUSED_SINCE, String.valueOf(first.toEpochMilli()))
            .containsEntry(FederatedSubscriptionMetadata.EXPIRED_CLOSE_REFUSAL, "The integration is held");
    }

    @Test
    void should_restart_the_time_of_the_first_refusal_when_the_end_date_was_moved_and_passed_again() {
        givenAnExpiredFederatedSubscriptionAnd();
        givenTheAgentIsStopped();
        TimeProvider.overrideClock(Clock.fixed(Instant.now().minusSeconds(3600), ZoneOffset.UTC));
        usecase.execute(new CloseExpiredSubscriptionsUseCase.Input(AUDIT_ACTOR));

        var second = Instant.now();
        TimeProvider.overrideClock(Clock.fixed(second, ZoneOffset.UTC));
        usecase.execute(new CloseExpiredSubscriptionsUseCase.Input(AUDIT_ACTOR));

        assertThat(subscriptionCrudService.get("s1").getMetadata()).containsEntry(
            FederatedSubscriptionMetadata.EXPIRED_CLOSE_REFUSED_SINCE,
            String.valueOf(second.toEpochMilli())
        );
    }

    @Test
    void should_audit_the_message_vpns_of_the_deletion_warning_at_each_refused_attempt() {
        var deletionWarnings = mock(DeletionWarningDomainService.class);
        when(deletionWarnings.of(any(SubscriptionEntity.class))).thenReturn(new DeletionWarning(List.of("vpn-a"), true));
        closeSubscriptionDomainService.setDeletionWarningDomainService(deletionWarnings);
        givenAnExpiredFederatedSubscriptionAnd();
        givenTheAgentIsStopped();

        usecase.execute(new CloseExpiredSubscriptionsUseCase.Input(AUDIT_ACTOR));
        usecase.execute(new CloseExpiredSubscriptionsUseCase.Input(AUDIT_ACTOR));

        var refusals = auditCrudServiceInMemory
            .storage()
            .stream()
            .filter(audit -> audit.getEvent().equals("SUBSCRIPTION_CLOSE_REFUSED"))
            .toList();
        assertThat(refusals)
            .isNotEmpty()
            .allSatisfy(audit -> assertThat(audit.getPatch()).contains("/deletionWarning").contains("vpn-a"));
        assertThat(refusals)
            .filteredOn(audit -> audit.getReferenceType() == AuditReferenceType.API)
            .hasSize(2);
    }

    @Test
    void should_audit_no_deletion_warning_when_a_refused_close_has_none() {
        givenAnExpiredFederatedSubscriptionAnd();
        givenTheAgentIsStopped();

        usecase.execute(new CloseExpiredSubscriptionsUseCase.Input(AUDIT_ACTOR));

        assertThat(auditCrudServiceInMemory.storage())
            .isNotEmpty()
            .allSatisfy(audit -> assertThat(audit.getPatch()).contains("/closeRefusal").doesNotContain("deletionWarning"));
    }

    @Test
    void should_close_and_clear_the_refusal_once_the_agent_is_back() {
        givenAnExpiredFederatedSubscriptionAnd();
        givenTheAgentIsStopped();
        usecase.execute(new CloseExpiredSubscriptionsUseCase.Input(AUDIT_ACTOR));

        integrationAgent.configureUnsubscribeFailureFor("integration-id", null);
        var result = usecase.execute(new CloseExpiredSubscriptionsUseCase.Input(AUDIT_ACTOR, "integration-id"));

        assertThat(result.closedSubscriptions()).extracting(SubscriptionEntity::getId).containsExactly("s1");
        var closed = subscriptionCrudService.get("s1");
        assertThat(closed.getStatus()).isEqualTo(SubscriptionEntity.Status.CLOSED);
        assertThat(closed.getMetadata()).doesNotContainKeys(
            FederatedSubscriptionMetadata.EXPIRED_CLOSE_REFUSED_SINCE,
            FederatedSubscriptionMetadata.EXPIRED_CLOSE_REFUSAL
        );
    }

    @Test
    void should_close_only_the_expired_subscriptions_of_the_given_integration() {
        givenAnExpiredFederatedSubscriptionAnd(expired("s2", "api1"), expired("s3", "unknown-api"));

        var other = usecase.execute(new CloseExpiredSubscriptionsUseCase.Input(AUDIT_ACTOR, "other-integration"));
        assertThat(other.closedSubscriptions()).isEmpty();
        assertThat(subscriptionCrudService.get("s2").getStatus()).isEqualTo(SubscriptionEntity.Status.ACCEPTED);

        var result = usecase.execute(new CloseExpiredSubscriptionsUseCase.Input(AUDIT_ACTOR, "integration-id"));
        assertThat(result.closedSubscriptions()).extracting(SubscriptionEntity::getId).containsExactly("s1");
    }

    @Test
    void should_keep_an_expired_subscription_not_found_in_solace_and_audit_it_once() {
        givenAnExpiredFederatedSubscriptionAnd();
        closeSubscriptionDomainService.setSolaceNotFoundQueryService(subscription -> true);
        usecase.execute(new CloseExpiredSubscriptionsUseCase.Input(AUDIT_ACTOR));
        var audits = auditCrudServiceInMemory.storage().size();

        usecase.execute(new CloseExpiredSubscriptionsUseCase.Input(AUDIT_ACTOR));

        assertThat(audits).isPositive();
        assertThat(auditCrudServiceInMemory.storage()).hasSize(audits);
        var kept = subscriptionCrudService.get("s1");
        assertThat(kept.getStatus()).isEqualTo(SubscriptionEntity.Status.ACCEPTED);
        assertThat(kept.getMetadata()).containsKeys(
            FederatedSubscriptionMetadata.EXPIRED_CLOSE_REFUSED_SINCE,
            FederatedSubscriptionMetadata.EXPIRED_CLOSE_REFUSAL
        );
    }

    @Test
    void should_not_mark_a_subscription_closed_by_someone_else_during_the_refused_attempt() {
        givenAnExpiredFederatedSubscriptionAnd();
        givenTheAgentIsStopped();
        var closing = mock(CloseSubscriptionDomainService.class);
        when(closing.notFoundRefusal(any())).thenReturn(Optional.empty());
        when(closing.closeSubscription(any(String.class), any())).thenAnswer(call -> {
            subscriptionCrudService.update(subscriptionCrudService.get("s1").toBuilder().status(SubscriptionEntity.Status.CLOSED).build());
            throw new FederatedCloseRefusedException("s1", "The agent is not connected");
        });

        newUseCase(closing).execute(new CloseExpiredSubscriptionsUseCase.Input(AUDIT_ACTOR));

        assertThat(subscriptionCrudService.get("s1").getStatus()).isEqualTo(SubscriptionEntity.Status.CLOSED);
        assertThat(
            FederatedSubscriptionMetadata.has(subscriptionCrudService.get("s1"), FederatedSubscriptionMetadata.EXPIRED_CLOSE_REFUSAL)
        ).isFalse();
        assertThat(notifications.getPrimaryOwnerNotifications()).isEmpty();
    }

    @Test
    void should_not_start_a_second_close_of_a_subscription_while_one_is_running() {
        givenAnExpiredFederatedSubscriptionAnd();
        var closing = mock(CloseSubscriptionDomainService.class);
        when(closing.notFoundRefusal(any())).thenReturn(Optional.empty());
        var useCase = newUseCase(closing);
        var overlapping = new ArrayList<SubscriptionEntity>();
        when(closing.closeSubscription(any(String.class), any())).thenAnswer(call -> {
            if (overlapping.isEmpty()) {
                overlapping.add(subscriptionCrudService.get("s1"));
                overlapping.addAll(
                    useCase.execute(new CloseExpiredSubscriptionsUseCase.Input(AUDIT_ACTOR, "integration-id")).closedSubscriptions()
                );
            }
            return subscriptionCrudService.get("s1");
        });

        useCase.execute(new CloseExpiredSubscriptionsUseCase.Input(AUDIT_ACTOR));

        assertThat(overlapping).hasSize(1);
        verify(closing, times(1)).closeSubscription(any(String.class), any());
    }

    @Test
    void should_tell_both_owners_once_that_the_close_is_refused() {
        givenAnExpiredFederatedSubscriptionAnd();
        givenTheAgentIsStopped();
        when(apiOwners.getApiPrimaryOwner("org1", "federated-api")).thenReturn(
            new PrimaryOwnerEntity("api-owner-id", "api-owner@example.com", "API owner", PrimaryOwnerEntity.Type.USER)
        );
        when(applicationOwners.getApplicationPrimaryOwner("org1", "app1")).thenReturn(
            new PrimaryOwnerEntity("owner-id", "owner@example.com", "Owner", PrimaryOwnerEntity.Type.USER)
        );

        usecase.execute(new CloseExpiredSubscriptionsUseCase.Input(AUDIT_ACTOR));
        usecase.execute(new CloseExpiredSubscriptionsUseCase.Input(AUDIT_ACTOR));

        var reason = subscriptionCrudService.get("s1").getMetadata().get(FederatedSubscriptionMetadata.EXPIRED_CLOSE_REFUSAL);
        assertThat(reason).contains("The agent is not connected");
        assertThat(notifications.getPrimaryOwnerNotifications()).containsExactly(
            new FederatedExpiryCloseRefusedApiHookContext("federated-api", "app1", "plan1", "s1", reason)
        );
        var applicationNotice = new FederatedExpiryCloseRefusedApplicationHookContext(
            "app1",
            "federated-api",
            "plan1",
            "s1",
            "the API provider did not confirm the close"
        );
        assertThat(notifications.getApplicationNotifications()).containsExactly(
            new TriggerNotificationDomainServiceInMemory.ApplicationNotification(applicationNotice),
            new TriggerNotificationDomainServiceInMemory.ApplicationNotification(Recipient.email("owner@example.com"), applicationNotice),
            new TriggerNotificationDomainServiceInMemory.ApplicationNotification(Recipient.portalUser("owner-id"), applicationNotice)
        );
    }

    @Test
    void should_tell_the_owners_again_when_a_later_end_date_passes() {
        givenAnExpiredFederatedSubscriptionAnd();
        givenTheAgentIsStopped();
        TimeProvider.overrideClock(Clock.fixed(Instant.now().minusSeconds(3600), ZoneOffset.UTC));
        usecase.execute(new CloseExpiredSubscriptionsUseCase.Input(AUDIT_ACTOR));
        TimeProvider.overrideClock(Clock.systemUTC());

        usecase.execute(new CloseExpiredSubscriptionsUseCase.Input(AUDIT_ACTOR));

        assertThat(notifications.getPrimaryOwnerNotifications()).hasSize(2);
    }

    @Test
    void should_replace_the_refusal_when_the_access_is_reported_not_found_after_another_reason() {
        givenAnExpiredFederatedSubscriptionAnd();
        givenTheAgentIsStopped();
        usecase.execute(new CloseExpiredSubscriptionsUseCase.Input(AUDIT_ACTOR));
        var agentStopped = subscriptionCrudService.get("s1").getMetadata().get(FederatedSubscriptionMetadata.EXPIRED_CLOSE_REFUSAL);
        closeSubscriptionDomainService.setSolaceNotFoundQueryService(subscription -> true);

        usecase.execute(new CloseExpiredSubscriptionsUseCase.Input(AUDIT_ACTOR));

        assertThat(subscriptionCrudService.get("s1").getMetadata().get(FederatedSubscriptionMetadata.EXPIRED_CLOSE_REFUSAL))
            .contains("not found")
            .isNotEqualTo(agentStopped);
    }

    @Test
    void should_record_a_new_refusal_of_a_missing_access_when_a_later_end_date_passes() {
        givenAnExpiredFederatedSubscriptionAnd();
        closeSubscriptionDomainService.setSolaceNotFoundQueryService(subscription -> true);
        TimeProvider.overrideClock(Clock.fixed(Instant.now().minusSeconds(3600), ZoneOffset.UTC));
        usecase.execute(new CloseExpiredSubscriptionsUseCase.Input(AUDIT_ACTOR));

        var second = Instant.now();
        TimeProvider.overrideClock(Clock.fixed(second, ZoneOffset.UTC));
        usecase.execute(new CloseExpiredSubscriptionsUseCase.Input(AUDIT_ACTOR));

        assertThat(subscriptionCrudService.get("s1").getMetadata()).containsEntry(
            FederatedSubscriptionMetadata.EXPIRED_CLOSE_REFUSED_SINCE,
            String.valueOf(second.toEpochMilli())
        );
    }

    @Test
    void should_send_the_notices_in_the_environment_of_the_api() {
        var trigger = mock(TriggerNotificationDomainService.class);
        when(applicationOwners.getApplicationPrimaryOwner(any(), any())).thenReturn(
            PrimaryOwnerEntity.builder().id("owner").email("owner@example.com").type(PrimaryOwnerEntity.Type.USER).build()
        );
        when(apiOwners.getApiPrimaryOwner(any(), any())).thenReturn(
            PrimaryOwnerEntity.builder().id("api-owner").email("api-owner@example.com").type(PrimaryOwnerEntity.Type.USER).build()
        );
        var notice = new FederatedExpiryCloseRefusedApplicationHookContext("app1", "federated-api", "plan1", "s1", "reason");
        var apiNotice = new FederatedExpiryCloseRefusedApiHookContext("federated-api", "app1", "plan1", "s1", "reason");

        new FederatedOwnersNoticeDomainService(trigger, apiOwners, applicationOwners).tell(
            "org1",
            ApiFixtures.aFederatedApi().toBuilder().id("federated-api").environmentId("env1").build(),
            apiNotice,
            notice
        );

        verify(trigger).triggerApiNotificationToPrimaryOwner("org1", "env1", apiNotice);
        verify(trigger).triggerApplicationNotification(
            "org1",
            "env1",
            notice,
            List.of(Recipient.email("owner@example.com"), Recipient.portalUser("owner"))
        );
    }

    @Test
    void should_send_the_portal_notice_to_an_application_owner_with_a_null_email() {
        when(applicationOwners.getApplicationPrimaryOwner(any(), any())).thenReturn(
            PrimaryOwnerEntity.builder().id("owner").type(PrimaryOwnerEntity.Type.USER).build()
        );

        tellOwners();

        assertThat(notifications.getApplicationNotifications())
            .extracting(TriggerNotificationDomainServiceInMemory.ApplicationNotification::recipient)
            .contains(Recipient.portalUser("owner"));
    }

    @Test
    void should_not_fail_when_the_application_owner_cannot_be_read() {
        when(applicationOwners.getApplicationPrimaryOwner(any(), any())).thenThrow(new IllegalStateException("unreadable"));

        tellOwners();

        assertThat(notifications.getPrimaryOwnerNotifications()).hasSize(1);
        assertThat(notifications.getApplicationNotifications()).isEmpty();
    }

    private void tellOwners() {
        ownersNotice.tell(
            "org1",
            ApiFixtures.aFederatedApi().toBuilder().id("federated-api").environmentId("env1").build(),
            new FederatedExpiryCloseRefusedApiHookContext("federated-api", "app1", "plan1", "s1", "reason"),
            new FederatedExpiryCloseRefusedApplicationHookContext("app1", "federated-api", "plan1", "s1", "reason")
        );
    }

    private void givenTheAgentIsStopped() {
        integrationAgent.configureUnsubscribeFailureFor(
            "integration-id",
            new IntegrationAgentRefusedException("integration-id", "The agent is not connected")
        );
    }

    private void givenAnExpiredFederatedSubscriptionAnd(SubscriptionEntity... others) {
        givenExistingApis(
            List.of(
                ApiFixtures.aFederatedApi().toBuilder().id("federated-api").environmentId("env1").build(),
                Api.builder().id("api1").environmentId("env1").build()
            )
        );
        givenExistingSubscriptions(Stream.concat(Stream.of(expired("s1", "federated-api")), Stream.of(others)).toList());
    }

    private static SubscriptionEntity expired(String id, String apiId) {
        return SubscriptionFixtures.aSubscription()
            .toBuilder()
            .id(id)
            .apiId(apiId)
            .referenceId(apiId)
            .referenceType(SubscriptionReferenceType.API)
            .planId("plan1")
            .applicationId("app1")
            .metadata(Map.of())
            .status(SubscriptionEntity.Status.ACCEPTED)
            .endingAt(Instant.now().minusSeconds(30).atZone(ZoneId.systemDefault()))
            .build();
    }

    private CloseExpiredSubscriptionsUseCase newUseCase(CloseSubscriptionDomainService closing) {
        return new CloseExpiredSubscriptionsUseCase(
            subscriptionQueryService,
            subscriptionCrudService,
            environmentCrudService,
            apiCrudService,
            apiProductCrudService,
            closing,
            ownersNotice
        );
    }

    private void givenExistingEnvironments(List<Environment> environments) {
        environmentCrudService.initWith(environments);
    }

    private void givenExistingApis(List<Api> apis) {
        apiCrudService.initWith(apis);
    }

    private void givenExistingPlans(List<Plan> plans) {
        planCrudService.initWith(plans);
    }

    private void givenExistingApplication(List<BaseApplicationEntity> applications) {
        applicationCrudService.initWith(applications);
    }

    private void givenExistingApiProducts(List<ApiProduct> apiProducts) {
        apiProductCrudService.initWith(apiProducts);
    }

    private void givenExistingSubscriptions(List<SubscriptionEntity> subscriptions) {
        subscriptionCrudService.initWith(subscriptions);
    }
}
