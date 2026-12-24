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
package io.gravitee.apim.core.integration.domain_service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import fixtures.core.model.ApiFixtures;
import fixtures.core.model.IntegrationFixture;
import fixtures.core.model.PlanFixtures;
import fixtures.core.model.SubscriptionFixtures;
import inmemory.ApiQueryServiceInMemory;
import inmemory.ApplicationCrudServiceInMemory;
import inmemory.CnReservationCrudServiceInMemory;
import inmemory.FederatedSubscriptionStatusCrudServiceInMemory;
import inmemory.InMemoryAlternative;
import inmemory.PlanCrudServiceInMemory;
import inmemory.SubscriptionCrudServiceInMemory;
import inmemory.SubscriptionQueryServiceInMemory;
import io.gravitee.apim.core.api.model.Api;
import io.gravitee.apim.core.cn_reservation.model.CnReservation;
import io.gravitee.apim.core.federated_subscription_status.domain_service.LeftoverAccessDomainService;
import io.gravitee.apim.core.federated_subscription_status.domain_service.WatchedAccessDomainService;
import io.gravitee.apim.core.federated_subscription_status.model.FederatedSubscriptionStatus;
import io.gravitee.apim.core.federated_subscription_status.model.FederatedSubscriptionStatus.DeletionKind;
import io.gravitee.apim.core.federated_subscription_status.model.FederatedSubscriptionStatus.DeletionOutcome;
import io.gravitee.apim.core.federated_subscription_status.model.FederatedSubscriptionStatus.DeletionState;
import io.gravitee.apim.core.federated_subscription_status.model.FederatedSubscriptionStatus.Status;
import io.gravitee.apim.core.integration.model.Integration;
import io.gravitee.apim.core.integration.model.IntegrationAgentState;
import io.gravitee.apim.core.integration.model.IntegrationHealth;
import io.gravitee.apim.core.integration.model.IntegrationHealth.AccessLeftToRemove;
import io.gravitee.apim.core.integration.model.IntegrationHealth.AccessToRemoveByHand;
import io.gravitee.apim.core.integration.model.IntegrationHealth.PlanNotFound;
import io.gravitee.apim.core.integration.model.IntegrationHealth.ReservedCn;
import io.gravitee.apim.core.integration.model.IntegrationHealth.Stuck;
import io.gravitee.apim.core.integration.model.IntegrationHealth.UnavailableFact;
import io.gravitee.apim.core.integration.model.IntegrationSubscription;
import io.gravitee.apim.core.integration.model.MtlsRegistrationPrefix;
import io.gravitee.apim.core.plan.model.Plan;
import io.gravitee.apim.core.subscription.model.FederatedSubscriptionMetadata;
import io.gravitee.apim.core.subscription.model.SubscriptionEntity;
import io.gravitee.apim.infra.domain_service.federated_subscription_status.FederatedAccessPropertiesImpl;
import io.gravitee.common.utils.TimeProvider;
import io.gravitee.definition.model.federation.FederatedPlan;
import io.gravitee.definition.model.v4.plan.PlanSecurity;
import io.gravitee.rest.api.model.BaseApplicationEntity;
import io.gravitee.rest.api.model.context.OriginContext;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class IntegrationHealthDomainServiceTest {

    private static final String MTLS_PLAN_ID = "mtls-plan";

    private static final Instant NOW = Instant.parse("2026-12-21T12:00:00Z");
    private static final String INTEGRATION_ID = IntegrationFixture.anApiIntegration().id();
    private static final String ENV_ID = IntegrationFixture.anApiIntegration().environmentId();
    private static final String API_ID = "api-1";
    private static final IntegrationHealth NOTHING = new IntegrationHealth(
        0,
        Stuck.NONE,
        Stuck.NONE,
        Stuck.NONE,
        Stuck.NONE,
        Stuck.NONE,
        Stuck.NONE,
        Stuck.NONE,
        null,
        null,
        null,
        List.of(),
        List.of(),
        List.of(),
        List.of(),
        0,
        Stuck.NONE,
        List.of()
    );

    private final ApiQueryServiceInMemory apiQueryService = new ApiQueryServiceInMemory();
    private final SubscriptionQueryServiceInMemory subscriptionQueryService = new SubscriptionQueryServiceInMemory();
    private final SubscriptionCrudServiceInMemory subscriptionCrudService = new SubscriptionCrudServiceInMemory();
    private final FederatedSubscriptionStatusCrudServiceInMemory statusCrudService = new FederatedSubscriptionStatusCrudServiceInMemory();
    private final PlanCrudServiceInMemory planCrudService = new PlanCrudServiceInMemory();
    private final CnReservationCrudServiceInMemory cnReservationCrudService = spy(new CnReservationCrudServiceInMemory());
    private final ApplicationCrudServiceInMemory applicationCrudService = new ApplicationCrudServiceInMemory();
    private final WatchedAccessDomainService watchedAccessDomainService = new WatchedAccessDomainService(
        apiQueryService,
        subscriptionQueryService,
        subscriptionCrudService,
        statusCrudService
    );
    private final FederatedAccessPropertiesImpl properties = new FederatedAccessPropertiesImpl(15, 5, 24, 10);
    private final LeftoverAccessDomainService leftoverAccessDomainService = new LeftoverAccessDomainService(
        subscriptionQueryService,
        subscriptionCrudService,
        statusCrudService,
        properties,
        watchedAccessDomainService
    );
    private final IntegrationHealthDomainService service = new IntegrationHealthDomainService(
        watchedAccessDomainService,
        subscriptionQueryService,
        statusCrudService,
        properties,
        planCrudService,
        cnReservationCrudService,
        applicationCrudService,
        leftoverAccessDomainService
    );

    private final List<SubscriptionEntity> subscriptions = new ArrayList<>();
    private final List<FederatedSubscriptionStatus> statuses = new ArrayList<>();

    @BeforeEach
    void setUp() {
        TimeProvider.overrideClock(Clock.fixed(NOW, ZoneOffset.UTC));
        apiQueryService.initWith(List.of(federatedApi(API_ID, INTEGRATION_ID), federatedApi("api-2", "other-integration")));
        subscriptionQueryService.setPlanCrudService(planCrudService);
    }

    @AfterEach
    void tearDown() {
        TimeProvider.overrideClock(Clock.systemDefaultZone());
        Stream.of(
            apiQueryService,
            subscriptionQueryService,
            subscriptionCrudService,
            statusCrudService,
            planCrudService,
            cnReservationCrudService,
            applicationCrudService
        ).forEach(InMemoryAlternative::reset);
    }

    @Test
    void should_count_each_stuck_state_with_the_oldest_one() {
        givenRead("error-old", SubscriptionEntity.Status.ACCEPTED, Status.ERROR, ago("PT3H"));
        givenRead("error", SubscriptionEntity.Status.PAUSED, Status.ERROR, ago("PT61M"));
        givenRead("error-recent", SubscriptionEntity.Status.ACCEPTED, Status.ERROR, ago("PT59M"));
        givenStatus(
            "unreadable",
            SubscriptionEntity.Status.ACCEPTED,
            read(Status.ERROR, ago("PT5H")).toBuilder().unreadableSince(Date.from(ago("PT2H"))).build()
        );
        givenSubscription("never-read", SubscriptionEntity.Status.ACCEPTED, Map.of());
        givenRead("not-found-old", SubscriptionEntity.Status.ACCEPTED, Status.NOT_FOUND, ago("PT25H"));
        givenRead("not-found", SubscriptionEntity.Status.ACCEPTED, Status.NOT_FOUND, ago("PT23H"));
        givenRead("approved-overdue", SubscriptionEntity.Status.ACCEPTED, Status.APPROVED, ago("PT76M"));
        givenRead("approved", SubscriptionEntity.Status.ACCEPTED, Status.APPROVED, ago("PT74M"));
        givenRead("granted", SubscriptionEntity.Status.ACCEPTED, Status.GRANTED, ago("PT48H"));
        givenSubscription("held-old", SubscriptionEntity.Status.PENDING, held(ago("PT2H")));
        givenSubscription("held", SubscriptionEntity.Status.PENDING, held(ago("PT59M")));
        givenSubscription("pending", SubscriptionEntity.Status.PENDING, Map.of());
        givenStatus("live-on-closed", SubscriptionEntity.Status.CLOSED, liveOnClosed("live-on-closed", ago("PT2H")));
        givenStatus("live-on-closed-recent", SubscriptionEntity.Status.CLOSED, liveOnClosed("live-on-closed-recent", ago("PT59M")));
        givenRead("closed", SubscriptionEntity.Status.CLOSED, Status.ERROR, ago("PT48H"));
        givenSubscriptionsStored();

        var health = healthOf(IntegrationFixture.anApiIntegration());

        assertThat(health).isEqualTo(
            new IntegrationHealth(
                13,
                new Stuck(2, ago("PT3H")),
                new Stuck(2, NOW.minus(Duration.ofDays(30))),
                new Stuck(1, ago("PT25H")),
                new Stuck(1, ago("PT76M")),
                new Stuck(1, ago("PT2H")),
                new Stuck(1, ago("PT2H")),
                Stuck.NONE,
                NOW,
                null,
                null,
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                0,
                Stuck.NONE,
                List.of()
            )
        );
    }

    @Test
    void should_count_the_expired_subscriptions_whose_close_was_refused_more_than_one_hour_ago() {
        givenExpired("old", SubscriptionEntity.Status.ACCEPTED, ago("PT72H"), ago("PT3H"));
        givenExpired("refused", SubscriptionEntity.Status.ACCEPTED, ago("PT72H"), ago("PT61M"));
        givenExpired("recent", SubscriptionEntity.Status.ACCEPTED, ago("PT72H"), ago("PT59M"));
        givenExpired("paused", SubscriptionEntity.Status.PAUSED, ago("PT72H"), ago("PT4H"));
        givenExpired("end-date-moved", SubscriptionEntity.Status.ACCEPTED, NOW.plus(Duration.ofDays(1)), ago("PT4H"));
        givenExpired("end-date-removed", SubscriptionEntity.Status.ACCEPTED, null, ago("PT4H"));
        givenSubscription("never-refused", SubscriptionEntity.Status.ACCEPTED, Map.of());
        givenSubscriptionsStored();

        var health = healthOf(IntegrationFixture.anApiIntegration());

        assertThat(health.expiredStillLive()).isEqualTo(new Stuck(2, ago("PT3H")));
    }

    private void givenExpired(String id, SubscriptionEntity.Status status, Instant endingAt, Instant refusedSince) {
        subscriptions.add(
            subscription(id, status, Map.of("expiredCloseRefusedSince", String.valueOf(refusedSince.toEpochMilli())))
                .toBuilder()
                .endingAt(endingAt != null ? endingAt.atZone(ZoneOffset.UTC) : null)
                .build()
        );
    }

    @Test
    void should_show_unknown_since_the_failed_read_when_a_status_was_read_before() {
        givenStatus(
            "unreadable",
            SubscriptionEntity.Status.ACCEPTED,
            read(Status.GRANTED, ago("PT5H")).toBuilder().unreadableSince(Date.from(ago("PT2H"))).build()
        );
        givenSubscriptionsStored();

        var health = healthOf(IntegrationFixture.anApiIntegration());

        assertThat(health.unknown()).isEqualTo(new Stuck(1, ago("PT2H")));
    }

    @ParameterizedTest
    @CsvSource({ "PT61M, 1", "PT59M, 0" })
    void should_count_an_access_never_read_as_unknown_one_hour_after_its_acceptance(String acceptedAgo, int count) {
        subscriptions.add(
            subscription("never-read", SubscriptionEntity.Status.ACCEPTED, Map.of())
                .toBuilder()
                .processedAt(ago(acceptedAgo).atZone(ZoneOffset.UTC))
                .build()
        );
        statuses.add(FederatedSubscriptionStatus.builder().subscriptionId("never-read").integrationId(INTEGRATION_ID).build());
        givenSubscriptionsStored();

        var health = healthOf(IntegrationFixture.anApiIntegration());

        assertThat(health.unknown().count()).isEqualTo(count);
    }

    @Test
    void should_not_count_an_access_never_read_without_an_acceptance_date() {
        subscriptions.add(subscription("never-read", SubscriptionEntity.Status.ACCEPTED, Map.of()).toBuilder().processedAt(null).build());
        givenSubscriptionsStored();

        var health = healthOf(IntegrationFixture.anApiIntegration());

        assertThat(health.federatedMtlsSubscriptions()).isEqualTo(1);
        assertThat(health.unknown()).isEqualTo(Stuck.NONE);
    }

    @Test
    void should_not_count_subscriptions_without_a_federated_mtls_common_name() {
        subscriptions.add(
            subscription("oauth", SubscriptionEntity.Status.ACCEPTED, Map.of()).toBuilder().federatedMtlsCommonName(null).build()
        );
        statuses.add(read(Status.ERROR, ago("PT3H")).toBuilder().subscriptionId("oauth").build());
        givenSubscriptionsStored();

        var health = healthOf(IntegrationFixture.anApiIntegration());

        assertThat(health).isEqualTo(
            new IntegrationHealth(
                0,
                Stuck.NONE,
                Stuck.NONE,
                Stuck.NONE,
                Stuck.NONE,
                Stuck.NONE,
                Stuck.NONE,
                Stuck.NONE,
                NOW,
                null,
                null,
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                0,
                Stuck.NONE,
                List.of()
            )
        );
    }

    @Test
    void should_not_count_subscriptions_of_another_integration_or_of_a_deleted_api() {
        subscriptions.add(
            subscription("other", SubscriptionEntity.Status.ACCEPTED, Map.of()).toBuilder().apiId("api-2").referenceId("api-2").build()
        );
        statuses.add(read(Status.ERROR, ago("PT3H")).toBuilder().subscriptionId("other").build());
        subscriptions.add(
            subscription("deleted-api", SubscriptionEntity.Status.ACCEPTED, Map.of())
                .toBuilder()
                .apiId("deleted")
                .referenceId("deleted")
                .build()
        );
        statuses.add(read(Status.ERROR, ago("PT3H")).toBuilder().subscriptionId("deleted-api").build());
        givenSubscriptionsStored();

        var health = healthOf(IntegrationFixture.anApiIntegration());

        assertThat(health).isEqualTo(NOTHING);
    }

    @Test
    void should_show_the_oldest_successful_read_of_the_accepted_subscriptions() {
        givenStatus("accepted", SubscriptionEntity.Status.ACCEPTED, readAt(ago("PT2H")));
        givenStatus("pending", SubscriptionEntity.Status.PENDING, readAt(ago("PT3H")));
        givenSubscriptionsStored();

        var health = healthOf(IntegrationFixture.anApiIntegration());

        assertThat(health.oldestSuccessfulRead()).isEqualTo(ago("PT2H"));
    }

    @Test
    void should_show_the_oldest_successful_read_and_since_when_the_status_sync_fails() {
        givenStatus("read-late", SubscriptionEntity.Status.ACCEPTED, readAt(ago("PT30M")));
        givenStatus("read-early", SubscriptionEntity.Status.PAUSED, readAt(ago("PT2H")));
        givenStatus(
            "failing",
            SubscriptionEntity.Status.ACCEPTED,
            readAt(ago("PT3H")).toBuilder().unreadableSince(Date.from(ago("PT150M"))).consecutiveReadFailures(3).build()
        );
        givenStatus(
            "failed-twice",
            SubscriptionEntity.Status.ACCEPTED,
            readAt(ago("PT90M")).toBuilder().unreadableSince(Date.from(ago("PT5H"))).consecutiveReadFailures(2).build()
        );
        givenStatus("closed", SubscriptionEntity.Status.CLOSED, readAt(ago("PT9H")));
        givenStatus("pending", SubscriptionEntity.Status.PENDING, readAt(ago("PT8H")));
        givenSubscription("never-read", SubscriptionEntity.Status.ACCEPTED, Map.of());
        givenStatus("oauth", SubscriptionEntity.Status.PAUSED, readAt(ago("PT4H")));
        withoutCn("oauth");
        givenSubscriptionsStored();

        var health = healthOf(withAgentState(running().withStatusSyncFailure("failure").streaksFrom(running(), ago("PT1H"))));

        assertThat(health.oldestSuccessfulRead()).isEqualTo(ago("PT4H"));
        assertThat(health.heldSince()).isNull();
        assertThat(health.couldNotSyncSince()).isEqualTo(ago("PT150M"));
    }

    @Test
    void should_show_since_when_the_agent_could_not_sync_when_no_read_keeps_failing() {
        givenStatus(
            "failing",
            SubscriptionEntity.Status.ACCEPTED,
            readAt(ago("PT3H")).toBuilder().unreadableSince(Date.from(ago("PT1H"))).consecutiveReadFailures(3).build()
        );
        givenSubscriptionsStored();

        var health = healthOf(withAgentState(running().withStatusSyncFailure("failure").streaksFrom(running(), ago("PT2H"))));

        assertThat(health.couldNotSyncSince()).isEqualTo(ago("PT2H"));
    }

    @Test
    void should_show_no_successful_read_while_the_integration_is_held() {
        givenStatus("read", SubscriptionEntity.Status.ACCEPTED, readAt(ago("PT30M")));
        givenSubscriptionsStored();

        var health = healthOf(withAgentState(running().organizationRead(null).streaksFrom(running(), ago("PT3H"))));

        assertThat(health.oldestSuccessfulRead()).isNull();
        assertThat(health.heldSince()).isEqualTo(ago("PT3H"));
    }

    @Test
    void should_list_the_plans_not_found_with_their_open_subscriptions() {
        givenSubscription("accepted", SubscriptionEntity.Status.ACCEPTED, Map.of());
        givenSubscription("closed", SubscriptionEntity.Status.CLOSED, Map.of());
        subscriptions.add(
            subscription("pending-oauth", SubscriptionEntity.Status.PENDING, Map.of()).toBuilder().federatedMtlsCommonName(null).build()
        );
        subscriptions.add(subscription("on-found-plan", SubscriptionEntity.Status.ACCEPTED, Map.of()).toBuilder().planId("found").build());
        subscriptions.add(subscription("on-other-plan", SubscriptionEntity.Status.ACCEPTED, Map.of()).toBuilder().planId("gone").build());
        givenSubscriptionsStored();
        planCrudService.initWith(List.of(plan("not-found", ago("P2D")), plan("found", null), plan("gone", ago("P1D"))));

        var health = healthOf(IntegrationFixture.anApiIntegration());

        assertThat(health.plansNotFound()).containsExactly(
            new PlanNotFound(API_ID, "gone", "plan gone", ago("P1D"), List.of("on-other-plan")),
            new PlanNotFound(API_ID, "not-found", "plan not-found", ago("P2D"), List.of("accepted", "pending-oauth"))
        );
    }

    @Test
    void should_list_the_accesses_and_registrations_left_to_remove() {
        givenStatus("pending", SubscriptionEntity.Status.CLOSED, deletion(DeletionKind.ACCESS_REQUEST, DeletionState.PENDING, null, null));
        givenStatus(
            "listed",
            SubscriptionEntity.Status.REJECTED,
            deletion(DeletionKind.REGISTRATION, DeletionState.LISTED, DeletionOutcome.FAILED, ago("PT2H"))
        );
        givenStatus("done", SubscriptionEntity.Status.CLOSED, deletion(DeletionKind.REGISTRATION, DeletionState.DONE, null, ago("PT3H")));
        givenStatus("none", SubscriptionEntity.Status.CLOSED, readAt(ago("PT3H")));
        givenStatus("oauth", SubscriptionEntity.Status.CLOSED, deletion(DeletionKind.ACCESS_REQUEST, DeletionState.PENDING, null, null));
        withoutCn("oauth");
        statuses.add(deletion(DeletionKind.REGISTRATION, DeletionState.PENDING, null, null).toBuilder().subscriptionId("orphan").build());
        statuses.add(
            deletion(DeletionKind.REGISTRATION, DeletionState.PENDING, null, null)
                .toBuilder()
                .subscriptionId("other-integration")
                .integrationId("other-integration")
                .build()
        );
        givenSubscriptionsStored();

        var health = healthOf(IntegrationFixture.anApiIntegration());

        assertThat(health.accessesLeftToRemove()).containsExactly(
            new AccessLeftToRemove("listed", DeletionKind.REGISTRATION, DeletionState.LISTED, DeletionOutcome.FAILED, ago("PT2H")),
            new AccessLeftToRemove("oauth", DeletionKind.ACCESS_REQUEST, DeletionState.PENDING, null, null),
            new AccessLeftToRemove("orphan", DeletionKind.REGISTRATION, DeletionState.PENDING, null, null),
            new AccessLeftToRemove("pending", DeletionKind.ACCESS_REQUEST, DeletionState.PENDING, null, null)
        );
    }

    @Test
    void should_leave_out_the_registrations_a_pending_accepted_or_paused_subscription_uses() {
        planCrudService.initWith(List.of(mtlsPlan()));
        givenRegistrationDeletion("in-use", "app-in-use");
        subscriptions.add(onApplication(subscription("pending", SubscriptionEntity.Status.PENDING, Map.of()), "app-in-use"));
        givenRegistrationDeletion("held", "app-held");
        subscriptions.add(onApplication(subscription("accepted", SubscriptionEntity.Status.ACCEPTED, confirmedOn("app-held")), "app-held"));
        givenRegistrationDeletion("free", "app-free");
        givenSubscriptionsStored();

        var health = healthOf(IntegrationFixture.anApiIntegration());

        assertThat(health.accessesLeftToRemove()).extracting(AccessLeftToRemove::subscriptionId).containsExactly("free");
    }

    @Test
    void should_leave_out_the_registrations_a_closed_subscription_may_still_hold_an_access_on() {
        givenRegistrationDeletion("kept", "app-kept");
        var closeRequested = new HashMap<>(confirmedOn("app-kept"));
        closeRequested.put(FederatedSubscriptionMetadata.CLOSE_REQUESTED_AT, String.valueOf(NOW.toEpochMilli()));
        subscriptions.add(onApplication(subscription("closing", SubscriptionEntity.Status.CLOSED, closeRequested), "app-kept"));
        givenRegistrationDeletion("free", "app-free");
        subscriptions.add(onApplication(subscription("closed", SubscriptionEntity.Status.CLOSED, confirmedOn("app-free")), "app-free"));
        givenSubscriptionsStored();

        var health = healthOf(IntegrationFixture.anApiIntegration());

        assertThat(health.accessesLeftToRemove()).extracting(AccessLeftToRemove::subscriptionId).containsExactly("free");
    }

    @Test
    void should_list_the_cns_reserved_in_the_recorded_organization_and_name_only_the_holders_the_caller_can_read() {
        cnReservationCrudService.initWith(
            List.of(reservation("cn-b", "org-1", "app-b"), reservation("cn-a", "org-1", "app-a"), reservation("cn-c", "org-2", "app-b"))
        );
        applicationCrudService.initWith(
            List.of(
                BaseApplicationEntity.builder().id("app-a").name("App A").environmentId(ENV_ID).build(),
                BaseApplicationEntity.builder().id("app-b").name("App B").environmentId(ENV_ID).build()
            )
        );

        var health = service.healthOf(withAgentState(running()), "app-b"::equals);

        assertThat(health.reservedCns()).containsExactly(new ReservedCn("cn-a", null, null), new ReservedCn("cn-b", "app-b", "App B"));
    }

    @Test
    void should_only_count_the_cns_reserved_from_another_environment() {
        cnReservationCrudService.initWith(
            List.of(
                reservation("cn-a", "org-1", "app-a"),
                reservation("cn-x", "org-1", "app-x").toBuilder().environmentId("other-env").build(),
                reservation("cn-y", "org-1", "app-y").toBuilder().environmentId("other-env").build()
            )
        );
        applicationCrudService.initWith(
            List.of(
                BaseApplicationEntity.builder().id("app-a").name("App A").environmentId(ENV_ID).build(),
                BaseApplicationEntity.builder().id("app-x").name("App X").environmentId("other-env").build()
            )
        );
        var asked = new ArrayList<String>();

        var health = service.healthOf(withAgentState(running()), asked::add);

        assertThat(health.reservedCns()).containsExactly(new ReservedCn("cn-a", "app-a", "App A"));
        assertThat(health.reservedElsewhere()).isEqualTo(2);
        assertThat(asked).containsExactly("app-a");
    }

    @Test
    void should_read_the_plans_by_chunks_of_500() {
        planCrudService.initWith(
            IntStream.range(0, 501)
                .mapToObj(i -> plan("plan-" + i, ago("P1D")))
                .toList()
        );
        var plans = spy(planCrudService);
        var chunked = new IntegrationHealthDomainService(
            new WatchedAccessDomainService(apiQueryService, subscriptionQueryService, subscriptionCrudService, statusCrudService),
            subscriptionQueryService,
            statusCrudService,
            new FederatedAccessPropertiesImpl(15, 5, 24, 10),
            plans,
            cnReservationCrudService,
            applicationCrudService,
            leftoverAccessDomainService
        );
        IntStream.range(0, 501).forEach(i ->
            subscriptions.add(
                subscription("sub-" + i, SubscriptionEntity.Status.ACCEPTED, Map.of()).toBuilder().planId("plan-" + i).build()
            )
        );
        givenSubscriptionsStored();

        var health = chunked.healthOf(IntegrationFixture.anApiIntegration(), id -> false);

        assertThat(health.plansNotFound()).hasSize(501);
        verify(plans, times(2)).findByIds(anyList());
    }

    @Test
    void should_list_no_reserved_cn_before_an_organization_is_recorded() {
        cnReservationCrudService.initWith(List.of(reservation("cn-a", "org-1", "app-a")));

        var health = service.healthOf(IntegrationFixture.anApiIntegration(), id -> true);

        assertThat(health.reservedCns()).isEmpty();
        verify(cnReservationCrudService, never()).findByOrganizationId(any());
    }

    @Test
    void should_count_the_watched_access_requests_whose_last_read_failed() {
        givenWatched("unread", SubscriptionEntity.Status.ACCEPTED, unreadSince(ago("PT5M")));
        givenWatched("unread-oauth", SubscriptionEntity.Status.PAUSED, unreadSince(ago("PT10M")));
        withoutCn("unread-oauth");
        givenWatched("unread-recent", SubscriptionEntity.Status.ACCEPTED, unreadSince(ago("PT1M")));
        givenWatched("read", SubscriptionEntity.Status.ACCEPTED, readAt(ago("PT5M")));
        givenStatus("not-watched", SubscriptionEntity.Status.ACCEPTED, unreadSince(ago("PT3H")));
        givenSubscriptionsStored();

        var health = healthOf(withAgentState(running()));

        assertThat(health.unreadAccessRequests()).isEqualTo(new Stuck(3, ago("PT10M")));
    }

    @Test
    void should_count_the_unread_access_request_of_a_subscription_the_provider_closed() {
        subscriptions.add(subscription("closed", SubscriptionEntity.Status.CLOSED, confirmedOn("app-closed")));
        statuses.add(liveOnClosed("closed", ago("PT2H")).toBuilder().unreadableSince(Date.from(ago("PT20M"))).build());
        givenSubscriptionsStored();
        subscriptionCrudService.initWith(subscriptions);

        var health = healthOf(withAgentState(running()));

        assertThat(health.unreadAccessRequests()).isEqualTo(new Stuck(1, ago("PT20M")));
    }

    @Test
    void should_count_no_unread_access_request_while_the_integration_is_held() {
        givenWatched("unread", SubscriptionEntity.Status.ACCEPTED, unreadSince(ago("PT5M")));
        givenSubscriptionsStored();

        var health = healthOf(withAgentState(running().organizationRead(null)));

        assertThat(health.unreadAccessRequests()).isEqualTo(Stuck.NONE);
    }

    @Test
    void should_say_which_facts_could_not_be_read_and_give_the_others() {
        givenRead("error", SubscriptionEntity.Status.ACCEPTED, Status.ERROR, ago("PT2H"));
        givenSubscriptionsStored();
        doThrow(new IllegalStateException("no database")).when(cnReservationCrudService).findByOrganizationId(any());
        var plans = spy(planCrudService);
        doThrow(new IllegalStateException("no database")).when(plans).findByIds(anyList());
        var watched = spy(watchedAccessDomainService);
        doThrow(new IllegalStateException("no database")).when(watched).watchedList(any());
        var leftover = mock(LeftoverAccessDomainService.class);
        when(leftover.deletionsLeft(any())).thenThrow(new IllegalStateException("no database"));
        var failing = new IntegrationHealthDomainService(
            watched,
            subscriptionQueryService,
            statusCrudService,
            properties,
            plans,
            cnReservationCrudService,
            applicationCrudService,
            leftover
        );

        var health = failing.healthOf(withAgentState(running()), id -> true);

        assertThat(health.unavailableFacts()).containsExactlyInAnyOrder(UnavailableFact.values());
        assertThat(health.plansNotFound()).isNull();
        assertThat(health.accessesLeftToRemove()).isNull();
        assertThat(health.reservedCns()).isNull();
        assertThat(health.reservedElsewhere()).isNull();
        assertThat(health.unreadAccessRequests()).isNull();
        assertThat(health.error()).isEqualTo(new Stuck(1, ago("PT2H")));
    }

    @Test
    void should_leave_out_the_reserved_cns_when_their_holders_cannot_be_read() {
        cnReservationCrudService.initWith(
            List.of(
                reservation("cn-a", "org-1", "app-a"),
                reservation("cn-x", "org-1", "app-x").toBuilder().environmentId("other-env").build()
            )
        );

        var health = service.healthOf(withAgentState(running()), id -> {
            throw new IllegalStateException("no database");
        });

        assertThat(health.unavailableFacts()).containsExactly(UnavailableFact.RESERVED_CNS);
        assertThat(health.reservedCns()).isNull();
        assertThat(health.reservedElsewhere()).isNull();
    }

    private IntegrationHealth healthOf(Integration.ApiIntegration integration) {
        return service.healthOf(integration, id -> false);
    }

    private static IntegrationAgentState running() {
        return IntegrationAgentState.initial().connected(Set.of(IntegrationAgentState.IDENTITY, IntegrationAgentState.MTLS), "org-1");
    }

    private static Integration.ApiIntegration withAgentState(IntegrationAgentState state) {
        return IntegrationFixture.anApiIntegration().withAgentState(state);
    }

    private static FederatedSubscriptionStatus readAt(Instant lastReadAt) {
        return read(Status.GRANTED, ago("P2D")).toBuilder().lastReadAt(Date.from(lastReadAt)).build();
    }

    private static FederatedSubscriptionStatus deletion(DeletionKind kind, DeletionState state, DeletionOutcome outcome, Instant listedAt) {
        return FederatedSubscriptionStatus.builder()
            .integrationId(INTEGRATION_ID)
            .deletionKind(kind)
            .deletionState(state)
            .deletionLastOutcome(outcome)
            .deletionListedAt(listedAt != null ? Date.from(listedAt) : null)
            .build();
    }

    private static Plan plan(String id, Instant notFoundSince) {
        return PlanFixtures.aPlanHttpV4()
            .toBuilder()
            .id(id)
            .name("plan " + id)
            .referenceId(API_ID)
            .federatedPlanDefinition(
                FederatedPlan.builder().id(id).notFoundSince(notFoundSince != null ? Date.from(notFoundSince) : null).build()
            )
            .build();
    }

    private static CnReservation reservation(String commonName, String organizationId, String applicationId) {
        return CnReservation.builder()
            .id(commonName)
            .organizationId(organizationId)
            .commonName(commonName)
            .applicationId(applicationId)
            .environmentId(ENV_ID)
            .build();
    }

    @Test
    void should_not_count_subscriptions_of_an_api_of_the_same_integration_in_another_environment() {
        apiQueryService.initWith(List.of(federatedApi("api-other-env", INTEGRATION_ID).toBuilder().environmentId("other-env").build()));
        subscriptions.add(
            subscription("other-env", SubscriptionEntity.Status.ACCEPTED, Map.of())
                .toBuilder()
                .apiId("api-other-env")
                .referenceId("api-other-env")
                .build()
        );
        statuses.add(read(Status.ERROR, ago("PT3H")).toBuilder().subscriptionId("other-env").build());
        givenSubscriptionsStored();

        var health = healthOf(IntegrationFixture.anApiIntegration());

        assertThat(health.federatedMtlsSubscriptions()).isZero();
        assertThat(health.error()).isEqualTo(Stuck.NONE);
    }

    @Test
    void should_count_a_held_recreation_of_an_accepted_subscription() {
        givenRead("recreation-held", SubscriptionEntity.Status.ACCEPTED, Status.GRANTED, ago("PT3H"));
        subscriptions.set(0, subscriptions.get(0).toBuilder().metadata(held(ago("PT2H"))).build());
        givenSubscriptionsStored();

        var health = healthOf(IntegrationFixture.anApiIntegration());

        assertThat(health.heldApprovals()).isEqualTo(new Stuck(1, ago("PT2H")));
    }

    @Test
    void should_count_a_released_live_access_until_the_agent_deleted_it() {
        var released = liveOnClosed("released", ago("PT2H")).release(Date.from(ago("PT90M")));
        givenStatus("released", SubscriptionEntity.Status.CLOSED, released);
        givenSubscriptionsStored();

        assertThat(healthOf(IntegrationFixture.anApiIntegration()).liveAccessOnClosed()).isEqualTo(new Stuck(1, ago("PT2H")));

        statusCrudService.update(released.deletionAnswered(FederatedSubscriptionStatus.DeletionOutcome.DELETED, Date.from(NOW)));

        assertThat(healthOf(IntegrationFixture.anApiIntegration()).liveAccessOnClosed()).isEqualTo(Stuck.NONE);
    }

    @Test
    void should_not_count_a_live_access_on_closed_of_a_deleted_api_without_common_name_or_asked_as_a_registration() {
        statuses.add(liveOnClosed("deleted-api", ago("PT2H")).toBuilder().apiId("deleted").build());
        statuses.add(liveOnClosed("oauth", ago("PT2H")).toBuilder().commonName(null).build());
        statuses.add(
            liveOnClosed("registration", ago("PT2H")).deletionAsked(FederatedSubscriptionStatus.DeletionKind.REGISTRATION, Date.from(NOW))
        );
        givenSubscriptionsStored();

        var health = healthOf(IntegrationFixture.anApiIntegration());

        assertThat(health.liveAccessOnClosed()).isEqualTo(Stuck.NONE);
    }

    @Test
    void should_count_a_live_access_left_by_an_unconfirmed_close_until_confirmed_gone() {
        givenLeft("old-agent", Map.of("closedWithOldAgent", "true"));
        withoutCn("old-agent");
        givenLeft("gravitee-only", Map.of("closedInGraviteeOnly", "true"));
        givenLeft("gone", Map.of("closedInGraviteeOnly", "true", "accessConfirmedGone", "true"));
        givenSubscriptionsStored();

        var health = healthOf(IntegrationFixture.anApiIntegration());

        assertThat(health.liveAccessOnClosed()).isEqualTo(new Stuck(2, ago("PT2H")));
    }

    @Test
    void should_list_the_accesses_only_a_person_can_remove_with_their_last_state() {
        givenLeft("old-agent", Map.of("closedWithOldAgent", "true"));
        withoutCn("old-agent");
        givenLeft(
            "gravitee-only",
            Map.of("closedInGraviteeOnly", "true", "registrationId", "reg", "accessRequestId", "request", "identityConfirmed", "true")
        );
        givenSubscription("never-read", SubscriptionEntity.Status.CLOSED, Map.of("closedInGraviteeOnly", "true"));
        givenLeft("gone", Map.of("closedInGraviteeOnly", "true", "accessConfirmedGone", "true"));
        givenLeft("closed", Map.of());
        for (var ended : List.of(Status.REJECTED, Status.REVOKED)) {
            givenStatus(ended.name(), SubscriptionEntity.Status.CLOSED, read(ended, ago("PT2H")));
            withMetadata(ended.name(), Map.of("closedWithOldAgent", "true"));
        }
        givenSubscriptionsStored();

        var health = healthOf(IntegrationFixture.anApiIntegration());

        assertThat(health.accessesToRemoveByHand()).containsExactly(
            new AccessToRemoveByHand("gravitee-only", "request", Status.GRANTED, NOW, true),
            new AccessToRemoveByHand("never-read", "never-read", null, null, false),
            new AccessToRemoveByHand("old-agent", "old-agent", Status.GRANTED, NOW, false)
        );
    }

    @Test
    void should_neither_list_nor_count_an_access_whose_watch_was_dismissed() {
        givenLeft("dismissed", Map.of("closedInGraviteeOnly", "true", "watchDismissed", "true"));
        givenLeft("watched", Map.of("closedInGraviteeOnly", "true"));
        givenSubscriptionsStored();

        var health = healthOf(IntegrationFixture.anApiIntegration());

        assertThat(health.accessesToRemoveByHand()).extracting(AccessToRemoveByHand::subscriptionId).containsExactly("watched");
        assertThat(health.liveAccessOnClosed()).isEqualTo(new Stuck(1, ago("PT2H")));
    }

    private void withMetadata(String id, Map<String, String> metadata) {
        subscriptions.replaceAll(subscription ->
            subscription.getId().equals(id) ? subscription.toBuilder().metadata(metadata).build() : subscription
        );
    }

    private void givenLeft(String id, Map<String, String> metadata) {
        givenSubscription(id, SubscriptionEntity.Status.CLOSED, metadata);
        statuses.add(
            read(Status.GRANTED, ago("PT2H")).toBuilder().subscriptionId(id).liveAccessOnClosedSince(Date.from(ago("PT2H"))).build()
        );
    }

    private void givenRead(String id, SubscriptionEntity.Status subscriptionStatus, Status status, Instant since) {
        givenStatus(id, subscriptionStatus, read(status, since));
    }

    private void givenStatus(String id, SubscriptionEntity.Status subscriptionStatus, FederatedSubscriptionStatus status) {
        givenSubscription(id, subscriptionStatus, Map.of());
        statuses.add(status.toBuilder().subscriptionId(id).build());
    }

    /** Its access was confirmed by the provider, so the agent reads it. */
    private void givenWatched(String id, SubscriptionEntity.Status subscriptionStatus, FederatedSubscriptionStatus status) {
        givenSubscription(id, subscriptionStatus, confirmedOn("app-" + id));
        statuses.add(status.toBuilder().subscriptionId(id).build());
    }

    private static FederatedSubscriptionStatus unreadSince(Instant since) {
        return readAt(ago("PT6H")).toBuilder().unreadableSince(Date.from(since)).build();
    }

    private void givenSubscription(String id, SubscriptionEntity.Status status, Map<String, String> metadata) {
        subscriptions.add(subscription(id, status, metadata));
    }

    private void withoutCn(String id) {
        subscriptions.replaceAll(subscription ->
            subscription.getId().equals(id) ? subscription.toBuilder().federatedMtlsCommonName(null).build() : subscription
        );
    }

    private void givenRegistrationDeletion(String id, String applicationId) {
        subscriptions.add(onApplication(subscription(id, SubscriptionEntity.Status.REJECTED, Map.of()), applicationId));
        statuses.add(deletion(DeletionKind.REGISTRATION, DeletionState.PENDING, null, null).toBuilder().subscriptionId(id).build());
    }

    private static SubscriptionEntity onApplication(SubscriptionEntity subscription, String applicationId) {
        return subscription.toBuilder().applicationId(applicationId).planId(MTLS_PLAN_ID).build();
    }

    /** The metadata of a subscription the provider confirmed on the mTLS registration of its application. */
    private static Map<String, String> confirmedOn(String applicationId) {
        return Map.of(
            IntegrationSubscription.METADATA_IDENTITY_CONFIRMED,
            "true",
            IntegrationSubscription.METADATA_REGISTRATION_ID,
            MtlsRegistrationPrefix.registrationIdOf(applicationId)
        );
    }

    private static Plan mtlsPlan() {
        var definition = fixtures.definition.PlanFixtures.aFederatedPlan()
            .toBuilder()
            .id(MTLS_PLAN_ID)
            .security(PlanSecurity.builder().type("MTLS").build())
            .build();
        return PlanFixtures.aFederatedPlan().toBuilder().id(MTLS_PLAN_ID).federatedPlanDefinition(definition).build();
    }

    private void givenSubscriptionsStored() {
        subscriptionQueryService.initWith(subscriptions);
        statusCrudService.initWith(statuses);
    }

    private static SubscriptionEntity subscription(String id, SubscriptionEntity.Status status, Map<String, String> metadata) {
        return SubscriptionFixtures.aSubscription()
            .toBuilder()
            .id(id)
            .apiId(API_ID)
            .referenceId(API_ID)
            .environmentId(ENV_ID)
            .status(status)
            .planId("not-found")
            .federatedMtlsCommonName("cn-" + id)
            .processedAt(NOW.minus(Duration.ofDays(30)).atZone(ZoneOffset.UTC))
            .metadata(metadata)
            .build();
    }

    private static FederatedSubscriptionStatus read(Status status, Instant since) {
        return FederatedSubscriptionStatus.builder()
            .integrationId(INTEGRATION_ID)
            .status(status)
            .statusSince(Date.from(since))
            .lastReadAt(Date.from(NOW))
            .build();
    }

    private static FederatedSubscriptionStatus liveOnClosed(String id, Instant since) {
        return read(Status.GRANTED, ago("PT3H"))
            .toBuilder()
            .subscriptionId(id)
            .apiId(API_ID)
            .commonName("cn-" + id)
            .closedByProvider(Status.REVOKED)
            .liveAccessOnClosedSince(Date.from(since))
            .build();
    }

    private static Map<String, String> held(Instant since) {
        return Map.of(
            FederatedSubscriptionMetadata.HELD_REASON,
            "Certificate-only access is not confirmed",
            FederatedSubscriptionMetadata.HELD_SINCE,
            String.valueOf(since.toEpochMilli())
        );
    }

    private static Instant ago(String duration) {
        return NOW.minus(Duration.parse(duration));
    }

    private static Api federatedApi(String id, String integrationId) {
        return ApiFixtures.aFederatedApi()
            .toBuilder()
            .id(id)
            .environmentId(ENV_ID)
            .originContext(new OriginContext.Integration(integrationId))
            .build();
    }
}
