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

import fixtures.core.model.ApiFixtures;
import fixtures.core.model.IntegrationFixture;
import fixtures.core.model.SubscriptionFixtures;
import inmemory.ApiQueryServiceInMemory;
import inmemory.FederatedSubscriptionStatusCrudServiceInMemory;
import inmemory.InMemoryAlternative;
import inmemory.SubscriptionCrudServiceInMemory;
import inmemory.SubscriptionQueryServiceInMemory;
import io.gravitee.apim.core.api.model.Api;
import io.gravitee.apim.core.federated_subscription_status.domain_service.WatchedAccessDomainService;
import io.gravitee.apim.core.federated_subscription_status.model.FederatedSubscriptionStatus;
import io.gravitee.apim.core.federated_subscription_status.model.FederatedSubscriptionStatus.Status;
import io.gravitee.apim.core.integration.model.IntegrationHealth;
import io.gravitee.apim.core.integration.model.IntegrationHealth.Stuck;
import io.gravitee.apim.core.subscription.model.FederatedSubscriptionMetadata;
import io.gravitee.apim.core.subscription.model.SubscriptionEntity;
import io.gravitee.apim.infra.domain_service.federated_subscription_status.FederatedAccessPropertiesImpl;
import io.gravitee.common.utils.TimeProvider;
import io.gravitee.rest.api.model.context.OriginContext;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class IntegrationHealthDomainServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-21T12:00:00Z");
    private static final String INTEGRATION_ID = IntegrationFixture.anApiIntegration().id();
    private static final String ENV_ID = IntegrationFixture.anApiIntegration().environmentId();
    private static final String API_ID = "api-1";

    private final ApiQueryServiceInMemory apiQueryService = new ApiQueryServiceInMemory();
    private final SubscriptionQueryServiceInMemory subscriptionQueryService = new SubscriptionQueryServiceInMemory();
    private final SubscriptionCrudServiceInMemory subscriptionCrudService = new SubscriptionCrudServiceInMemory();
    private final FederatedSubscriptionStatusCrudServiceInMemory statusCrudService = new FederatedSubscriptionStatusCrudServiceInMemory();
    private final IntegrationHealthDomainService service = new IntegrationHealthDomainService(
        new WatchedAccessDomainService(apiQueryService, subscriptionQueryService, subscriptionCrudService, statusCrudService),
        subscriptionQueryService,
        statusCrudService,
        new FederatedAccessPropertiesImpl(15, 5, 24, 10)
    );

    private final List<SubscriptionEntity> subscriptions = new ArrayList<>();
    private final List<FederatedSubscriptionStatus> statuses = new ArrayList<>();

    @BeforeEach
    void setUp() {
        TimeProvider.overrideClock(Clock.fixed(NOW, ZoneOffset.UTC));
        apiQueryService.initWith(List.of(federatedApi(API_ID, INTEGRATION_ID), federatedApi("api-2", "other-integration")));
    }

    @AfterEach
    void tearDown() {
        TimeProvider.overrideClock(Clock.systemDefaultZone());
        Stream.of(apiQueryService, subscriptionQueryService, subscriptionCrudService, statusCrudService).forEach(
            InMemoryAlternative::reset
        );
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

        var health = service.healthOf(IntegrationFixture.anApiIntegration());

        assertThat(health).isEqualTo(
            new IntegrationHealth(
                13,
                new Stuck(2, ago("PT3H")),
                new Stuck(2, NOW.minus(Duration.ofDays(30))),
                new Stuck(1, ago("PT25H")),
                new Stuck(1, ago("PT76M")),
                new Stuck(1, ago("PT2H")),
                new Stuck(1, ago("PT2H"))
            )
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

        var health = service.healthOf(IntegrationFixture.anApiIntegration());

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

        var health = service.healthOf(IntegrationFixture.anApiIntegration());

        assertThat(health.unknown().count()).isEqualTo(count);
    }

    @Test
    void should_not_count_an_access_never_read_without_an_acceptance_date() {
        subscriptions.add(subscription("never-read", SubscriptionEntity.Status.ACCEPTED, Map.of()).toBuilder().processedAt(null).build());
        givenSubscriptionsStored();

        var health = service.healthOf(IntegrationFixture.anApiIntegration());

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

        var health = service.healthOf(IntegrationFixture.anApiIntegration());

        assertThat(health).isEqualTo(new IntegrationHealth(0, Stuck.NONE, Stuck.NONE, Stuck.NONE, Stuck.NONE, Stuck.NONE, Stuck.NONE));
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

        var health = service.healthOf(IntegrationFixture.anApiIntegration());

        assertThat(health).isEqualTo(new IntegrationHealth(0, Stuck.NONE, Stuck.NONE, Stuck.NONE, Stuck.NONE, Stuck.NONE, Stuck.NONE));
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

        var health = service.healthOf(IntegrationFixture.anApiIntegration());

        assertThat(health).isEqualTo(new IntegrationHealth(0, Stuck.NONE, Stuck.NONE, Stuck.NONE, Stuck.NONE, Stuck.NONE, Stuck.NONE));
    }

    @Test
    void should_count_a_held_recreation_of_an_accepted_subscription() {
        givenRead("recreation-held", SubscriptionEntity.Status.ACCEPTED, Status.GRANTED, ago("PT3H"));
        subscriptions.set(0, subscriptions.get(0).toBuilder().metadata(held(ago("PT2H"))).build());
        givenSubscriptionsStored();

        var health = service.healthOf(IntegrationFixture.anApiIntegration());

        assertThat(health.heldApprovals()).isEqualTo(new Stuck(1, ago("PT2H")));
    }

    @Test
    void should_count_a_released_live_access_until_the_agent_deleted_it() {
        var released = liveOnClosed("released", ago("PT2H")).release(Date.from(ago("PT90M")));
        givenStatus("released", SubscriptionEntity.Status.CLOSED, released);
        givenSubscriptionsStored();

        assertThat(service.healthOf(IntegrationFixture.anApiIntegration()).liveAccessOnClosed()).isEqualTo(new Stuck(1, ago("PT2H")));

        statusCrudService.update(released.deletionAnswered(FederatedSubscriptionStatus.DeletionOutcome.DELETED, Date.from(NOW)));

        assertThat(service.healthOf(IntegrationFixture.anApiIntegration()).liveAccessOnClosed()).isEqualTo(Stuck.NONE);
    }

    @Test
    void should_not_count_a_live_access_on_closed_of_a_deleted_api_without_common_name_or_asked_as_a_registration() {
        statuses.add(liveOnClosed("deleted-api", ago("PT2H")).toBuilder().apiId("deleted").build());
        statuses.add(liveOnClosed("oauth", ago("PT2H")).toBuilder().commonName(null).build());
        statuses.add(
            liveOnClosed("registration", ago("PT2H")).deletionAsked(FederatedSubscriptionStatus.DeletionKind.REGISTRATION, Date.from(NOW))
        );
        givenSubscriptionsStored();

        var health = service.healthOf(IntegrationFixture.anApiIntegration());

        assertThat(health.liveAccessOnClosed()).isEqualTo(Stuck.NONE);
    }

    private void givenRead(String id, SubscriptionEntity.Status subscriptionStatus, Status status, Instant since) {
        givenStatus(id, subscriptionStatus, read(status, since));
    }

    private void givenStatus(String id, SubscriptionEntity.Status subscriptionStatus, FederatedSubscriptionStatus status) {
        givenSubscription(id, subscriptionStatus, Map.of());
        statuses.add(status.toBuilder().subscriptionId(id).build());
    }

    private void givenSubscription(String id, SubscriptionEntity.Status status, Map<String, String> metadata) {
        subscriptions.add(subscription(id, status, metadata));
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
