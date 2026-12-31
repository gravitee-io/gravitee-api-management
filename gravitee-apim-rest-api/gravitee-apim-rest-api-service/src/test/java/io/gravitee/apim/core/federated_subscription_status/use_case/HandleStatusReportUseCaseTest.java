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
package io.gravitee.apim.core.federated_subscription_status.use_case;

import static io.gravitee.apim.core.subscription.model.FederatedSubscriptionMetadata.CLOSE_REQUESTED_AT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.entry;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import fixtures.ApplicationModelFixtures;
import fixtures.core.model.ApiFixtures;
import fixtures.core.model.IntegrationFixture;
import fixtures.core.model.PlanFixtures;
import fixtures.core.model.RoleFixtures;
import fixtures.core.model.SubscriptionFixtures;
import inmemory.ApiCrudServiceInMemory;
import inmemory.ApiKeyCrudServiceInMemory;
import inmemory.ApiKeyQueryServiceInMemory;
import inmemory.ApiQueryServiceInMemory;
import inmemory.ApplicationCrudServiceInMemory;
import inmemory.AuditCrudServiceInMemory;
import inmemory.FederatedSubscriptionStatusCrudServiceInMemory;
import inmemory.InMemoryAlternative;
import inmemory.IntegrationAgentInMemory;
import inmemory.IntegrationCrudServiceInMemory;
import inmemory.MembershipQueryServiceInMemory;
import inmemory.PlanCrudServiceInMemory;
import inmemory.RoleQueryServiceInMemory;
import inmemory.SubscriptionCrudServiceInMemory;
import inmemory.TriggerNotificationDomainServiceInMemory;
import inmemory.UserCrudServiceInMemory;
import io.gravitee.apim.core.api_key.domain_service.RevokeApiKeyDomainService;
import io.gravitee.apim.core.audit.domain_service.AuditDomainService;
import io.gravitee.apim.core.audit.model.AuditEntity;
import io.gravitee.apim.core.federated_subscription_status.domain_service.ClosedByProviderAccessDomainService;
import io.gravitee.apim.core.federated_subscription_status.domain_service.DeletionWarningDomainService;
import io.gravitee.apim.core.federated_subscription_status.domain_service.FederatedAccessProperties;
import io.gravitee.apim.core.federated_subscription_status.model.FederatedSubscriptionStatus;
import io.gravitee.apim.core.federated_subscription_status.use_case.HandleStatusReportUseCase.AgentUser;
import io.gravitee.apim.core.federated_subscription_status.use_case.HandleStatusReportUseCase.DeletionOutcome;
import io.gravitee.apim.core.federated_subscription_status.use_case.HandleStatusReportUseCase.Input;
import io.gravitee.apim.core.federated_subscription_status.use_case.HandleStatusReportUseCase.Item;
import io.gravitee.apim.core.federated_subscription_status.use_case.HandleStatusReportUseCase.Organization;
import io.gravitee.apim.core.federated_subscription_status.use_case.HandleStatusReportUseCase.ProviderState;
import io.gravitee.apim.core.integration.domain_service.CertificateOnlyAccessDomainService;
import io.gravitee.apim.core.integration.domain_service.CertificateOnlyAccessNotificationDomainService;
import io.gravitee.apim.core.integration.domain_service.SelfHostedDeclarationDropDomainService;
import io.gravitee.apim.core.integration.model.CertificateOnlyAccess;
import io.gravitee.apim.core.integration.model.Integration;
import io.gravitee.apim.core.integration.model.IntegrationAgentState;
import io.gravitee.apim.core.integration.model.IntegrationApi;
import io.gravitee.apim.core.integration.model.ProductPlanSetting;
import io.gravitee.apim.core.membership.model.Membership;
import io.gravitee.apim.core.membership.model.Role;
import io.gravitee.apim.core.notification.model.Recipient;
import io.gravitee.apim.core.notification.model.hook.ApiHookContext;
import io.gravitee.apim.core.notification.model.hook.CertificateOnlyAccessHeldApiHookContext;
import io.gravitee.apim.core.notification.model.hook.FederatedSubscriptionAccessIssueApiHookContext;
import io.gravitee.apim.core.notification.model.hook.portal.SelfHostedBrokerDroppedHookContext;
import io.gravitee.apim.core.subscription.domain_service.CloseSubscriptionDomainService;
import io.gravitee.apim.core.subscription.domain_service.RejectSubscriptionDomainService;
import io.gravitee.apim.core.subscription.model.DeletionWarning;
import io.gravitee.apim.core.subscription.model.FederatedSubscriptionMetadata;
import io.gravitee.apim.core.subscription.model.SubscriptionEntity;
import io.gravitee.apim.core.user.model.BaseUserEntity;
import io.gravitee.apim.infra.domain_service.federated_subscription_status.FederatedAccessPropertiesImpl;
import io.gravitee.apim.infra.json.jackson.JacksonJsonDiffProcessor;
import io.gravitee.common.utils.TimeProvider;
import io.gravitee.definition.model.v4.plan.PlanSecurity;
import io.gravitee.rest.api.model.context.OriginContext;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.LoggerFactory;

class HandleStatusReportUseCaseTest {

    private static final Instant NOW = Instant.parse("2026-12-14T10:00:00Z");
    private static final Instant EARLIER = Instant.parse("2026-12-14T09:00:00Z");
    private static final String INTEGRATION_ID = "integration-id";
    private static final String ENVIRONMENT_ID = "my-env";
    private static final String SUBSCRIPTION_ID = "subscription-1";
    private static final String REGISTRATION_ID = "registration-1";
    private static final String ACCESS_REQUEST_ID = "access-request-1";
    private static final Organization ORGANIZATION_1 = new Organization("org-1", null);
    private static final AgentUser AGENT_USER = new AgentUser("apim-organization", "agent-user");
    private static final IntegrationAgentState CONNECTED = new IntegrationAgentState(
        Set.of(IntegrationAgentState.IDENTITY, IntegrationAgentState.MTLS),
        true,
        "org-1",
        "org-1",
        null
    );
    private static final IntegrationAgentState.Broker BROKER = new IntegrationAgentState.Broker(
        "ms-1",
        "cs-1",
        "EXISTS",
        "ENABLED",
        "REACHABLE",
        null,
        null
    );

    private final IntegrationCrudServiceInMemory integrationCrudService = new IntegrationCrudServiceInMemory();
    private final SubscriptionCrudServiceInMemory subscriptionCrudService = new SubscriptionCrudServiceInMemory();
    private final ApiCrudServiceInMemory apiCrudService = new ApiCrudServiceInMemory();
    private final FederatedSubscriptionStatusCrudServiceInMemory statusCrudService = new FederatedSubscriptionStatusCrudServiceInMemory();
    private final AuditCrudServiceInMemory auditCrudService = new AuditCrudServiceInMemory();
    private final PlanCrudServiceInMemory planCrudService = new PlanCrudServiceInMemory();
    private final TriggerNotificationDomainServiceInMemory notificationService = new TriggerNotificationDomainServiceInMemory();
    private final IntegrationAgentInMemory integrationAgent = new IntegrationAgentInMemory();
    private final ApplicationCrudServiceInMemory applicationCrudService = new ApplicationCrudServiceInMemory();
    private final AuditDomainService auditDomainService = new AuditDomainService(
        auditCrudService,
        new UserCrudServiceInMemory(),
        new JacksonJsonDiffProcessor()
    );
    private final ClosedByProviderAccessDomainService closedByProviderAccessDomainService = new ClosedByProviderAccessDomainService(
        statusCrudService,
        auditDomainService
    );
    private final RoleQueryServiceInMemory roleQueryService = new RoleQueryServiceInMemory();
    private final MembershipQueryServiceInMemory membershipQueryService = new MembershipQueryServiceInMemory();
    private final UserCrudServiceInMemory userCrudService = new UserCrudServiceInMemory();
    private final SelfHostedDeclarationDropDomainService selfHostedDeclarationDropDomainService =
        new SelfHostedDeclarationDropDomainService(
            auditDomainService,
            notificationService,
            roleQueryService,
            membershipQueryService,
            userCrudService
        );
    private final HandleStatusReportUseCase useCase = useCaseWith(new FederatedAccessPropertiesImpl(15, 5, 24, 10));

    private HandleStatusReportUseCase useCaseWith(FederatedAccessProperties properties) {
        return new HandleStatusReportUseCase(
            integrationCrudService,
            subscriptionCrudService,
            apiCrudService,
            statusCrudService,
            closeSubscriptionDomainService(),
            notificationService,
            closedByProviderAccessDomainService,
            properties,
            certificateOnlyAccessNotification(),
            LeftoverFixtures.leftoverAccessDomainService(
                apiCrudService,
                subscriptionCrudService,
                planCrudService,
                statusCrudService,
                properties
            ),
            selfHostedDeclarationDropDomainService
        );
    }

    private CertificateOnlyAccessNotificationDomainService certificateOnlyAccessNotification() {
        return new CertificateOnlyAccessNotificationDomainService(
            new ApiQueryServiceInMemory(apiCrudService),
            new CertificateOnlyAccessDomainService(planCrudService, apiCrudService, integrationCrudService),
            notificationService
        );
    }

    private CloseSubscriptionDomainService closeSubscriptionDomainService() {
        var apiKeyCrudService = new ApiKeyCrudServiceInMemory();
        var closeSubscriptionDomainService = new CloseSubscriptionDomainService(
            subscriptionCrudService,
            applicationCrudService,
            auditDomainService,
            notificationService,
            mock(RejectSubscriptionDomainService.class),
            new RevokeApiKeyDomainService(
                apiKeyCrudService,
                new ApiKeyQueryServiceInMemory(apiKeyCrudService),
                subscriptionCrudService,
                auditDomainService,
                notificationService
            ),
            apiCrudService,
            integrationAgent
        );
        closeSubscriptionDomainService.setFederatedSubscriptionStatusCrudService(statusCrudService);
        return closeSubscriptionDomainService;
    }

    @BeforeEach
    void setUp() {
        TimeProvider.overrideClock(Clock.fixed(NOW, ZoneId.of("UTC")));
        givenIntegration(CONNECTED);
        apiCrudService.initWith(List.of(federatedApi("api-1", INTEGRATION_ID, ENVIRONMENT_ID)));
        subscriptionCrudService.initWith(new ArrayList<>(List.of(confirmed(SUBSCRIPTION_ID, "api-1", ACCESS_REQUEST_ID))));
        applicationCrudService.initWith(
            List.of(
                ApplicationModelFixtures.anApplicationEntity()
                    .toBuilder()
                    .id(SubscriptionFixtures.aSubscription().getApplicationId())
                    .build()
            )
        );
    }

    @AfterEach
    void tearDown() {
        TimeProvider.overrideClock(Clock.systemDefaultZone());
        Stream.of(
            planCrudService,
            integrationCrudService,
            subscriptionCrudService,
            apiCrudService,
            statusCrudService,
            auditCrudService,
            applicationCrudService,
            planCrudService
        ).forEach(InMemoryAlternative::reset);
        notificationService.reset();
    }

    @Nested
    class Items {

        @ParameterizedTest
        @CsvSource(
            {
                "LIVE,GRANTED,,",
                "APPROVED,APPROVED,,",
                "PENDING_APPROVAL,PENDING_APPROVAL,,",
                "ERROR,ERROR,ERROR,",
                "NOT_FOUND,NOT_FOUND,NOT_FOUND,",
                "REJECTED,REJECTED,,REJECTED",
                "REVOKED,REVOKED,,REVOKED",
            }
        )
        void should_store_the_status_read(
            ProviderState read,
            FederatedSubscriptionStatus.Status stored,
            FederatedSubscriptionStatus.Status notified,
            FederatedSubscriptionStatus.Status closedByProvider
        ) {
            var output = useCase.execute(report(item(SUBSCRIPTION_ID, read, "a message")));

            assertThat(output.refusal()).isNull();
            assertThat(statusCrudService.storage()).containsExactly(
                new FederatedSubscriptionStatus(
                    SUBSCRIPTION_ID,
                    INTEGRATION_ID,
                    ENVIRONMENT_ID,
                    "api-1",
                    "org-1",
                    null,
                    stored,
                    "a message",
                    Date.from(NOW),
                    Date.from(NOW),
                    null,
                    0,
                    notified,
                    closedByProvider,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    Date.from(NOW)
                )
            );
        }

        @ParameterizedTest
        @CsvSource({ "READ_FAILED", "UNKNOWN" })
        void should_keep_the_last_status_and_count_a_failed_read(ProviderState read) {
            givenStatus(stored(FederatedSubscriptionStatus.Status.GRANTED).toBuilder().consecutiveReadFailures(1).build());

            useCase.execute(report(item(SUBSCRIPTION_ID, read, "Status read failed (HTTP 500)")));

            var status = statusCrudService.storage().getFirst();
            assertThat(status.status()).isEqualTo(FederatedSubscriptionStatus.Status.GRANTED);
            assertThat(status.message()).isNull();
            assertThat(status.lastReadAt()).isEqualTo(Date.from(EARLIER));
            assertThat(status.unreadableSince()).isEqualTo(Date.from(NOW));
            assertThat(status.consecutiveReadFailures()).isEqualTo(2);
        }

        @Test
        void should_keep_when_the_reads_started_failing() {
            var since = Date.from(Instant.parse("2026-12-14T08:00:00Z"));
            givenStatus(
                stored(FederatedSubscriptionStatus.Status.GRANTED).toBuilder().unreadableSince(since).consecutiveReadFailures(2).build()
            );

            useCase.execute(report(item(SUBSCRIPTION_ID, ProviderState.READ_FAILED, null)));

            assertThat(statusCrudService.storage().getFirst().unreadableSince()).isEqualTo(since);
            assertThat(statusCrudService.storage().getFirst().consecutiveReadFailures()).isEqualTo(3);
            assertThat(statusCrudService.hasStatusSyncError(INTEGRATION_ID)).isTrue();
        }

        @Test
        void should_store_a_first_failed_read_without_status() {
            useCase.execute(report(item(SUBSCRIPTION_ID, ProviderState.READ_FAILED, null)));

            var status = statusCrudService.storage().getFirst();
            assertThat(status.status()).isNull();
            assertThat(status.lastReadAt()).isNull();
            assertThat(status.consecutiveReadFailures()).isOne();
        }

        @Test
        void should_end_the_read_failures_on_a_successful_read() {
            givenStatus(
                stored(FederatedSubscriptionStatus.Status.GRANTED)
                    .toBuilder()
                    .unreadableSince(Date.from(EARLIER))
                    .consecutiveReadFailures(3)
                    .build()
            );

            useCase.execute(report(item(SUBSCRIPTION_ID, ProviderState.LIVE, null)));

            var status = statusCrudService.storage().getFirst();
            assertThat(status.unreadableSince()).isNull();
            assertThat(status.consecutiveReadFailures()).isZero();
            assertThat(status.lastReadAt()).isEqualTo(Date.from(NOW));
            assertThat(statusCrudService.hasStatusSyncError(INTEGRATION_ID)).isFalse();
        }

        @Test
        void should_keep_since_when_the_status_is_unchanged_and_restart_it_on_a_change() {
            givenStatus(stored(FederatedSubscriptionStatus.Status.APPROVED));

            useCase.execute(report(item(SUBSCRIPTION_ID, ProviderState.APPROVED, null)));
            assertThat(statusCrudService.storage().getFirst().statusSince()).isEqualTo(Date.from(EARLIER));

            useCase.execute(report(item(SUBSCRIPTION_ID, ProviderState.LIVE, null)));
            assertThat(statusCrudService.storage().getFirst().statusSince()).isEqualTo(Date.from(NOW));
        }

        @Test
        void should_strip_control_characters_and_truncate_the_message() {
            useCase.execute(report(item(SUBSCRIPTION_ID, ProviderState.ERROR, "bad\n\tstate" + "x".repeat(600))));

            var message = statusCrudService.storage().getFirst().message();
            assertThat(message).startsWith("badstatex").hasSize(500);
        }

        @Test
        void should_apply_a_repeated_subscription_once() {
            useCase.execute(report(item(SUBSCRIPTION_ID, ProviderState.LIVE, null), item(SUBSCRIPTION_ID, ProviderState.REVOKED, null)));

            assertThat(statusCrudService.storage())
                .singleElement()
                .extracting(FederatedSubscriptionStatus::status)
                .isEqualTo(FederatedSubscriptionStatus.Status.GRANTED);
        }

        @Test
        void should_match_an_access_request_recorded_as_the_subscription_id() {
            subscriptionCrudService.initWith(new ArrayList<>(List.of(confirmed("subscription-2", "api-1", null))));

            useCase.execute(report(new Item("subscription-2", REGISTRATION_ID, "subscription-2", ProviderState.LIVE, null)));

            assertThat(statusCrudService.storage()).hasSize(1);
        }
    }

    @Nested
    class IgnoredItems {

        @Test
        void should_ignore_an_unknown_subscription() {
            useCase.execute(report(item("unknown", ProviderState.LIVE, null)));

            assertThat(statusCrudService.storage()).isEmpty();
        }

        @Test
        void should_ignore_a_subscription_of_another_integration() {
            apiCrudService.initWith(List.of(federatedApi("api-1", "other-integration", ENVIRONMENT_ID)));

            useCase.execute(report(item(SUBSCRIPTION_ID, ProviderState.LIVE, null)));

            assertThat(statusCrudService.storage()).isEmpty();
        }

        @Test
        void should_ignore_a_subscription_of_another_environment() {
            subscriptionCrudService.initWith(
                new ArrayList<>(
                    List.of(confirmed(SUBSCRIPTION_ID, "api-1", ACCESS_REQUEST_ID).toBuilder().environmentId("other-env").build())
                )
            );

            useCase.execute(report(item(SUBSCRIPTION_ID, ProviderState.LIVE, null)));

            assertThat(statusCrudService.storage()).isEmpty();
        }

        @Test
        void should_ignore_a_subscription_that_is_not_accepted_or_paused() {
            subscriptionCrudService.initWith(
                new ArrayList<>(
                    List.of(
                        confirmed(SUBSCRIPTION_ID, "api-1", ACCESS_REQUEST_ID).toBuilder().status(SubscriptionEntity.Status.CLOSED).build()
                    )
                )
            );

            useCase.execute(report(item(SUBSCRIPTION_ID, ProviderState.LIVE, null)));

            assertThat(statusCrudService.storage()).isEmpty();
        }

        @Test
        void should_warn_of_an_item_not_of_a_subscription_of_the_integration() {
            var logs = logsDuring(() ->
                useCase.execute(report(item("unknown", ProviderState.LIVE, null), item(SUBSCRIPTION_ID, ProviderState.LIVE, null)))
            );

            assertThat(statusCrudService.storage())
                .extracting(FederatedSubscriptionStatus::subscriptionId)
                .containsExactly(SUBSCRIPTION_ID);
            assertThat(warnings(logs)).containsExactly(
                "Status report of integration integration-id: 1 of 2 items refused, invalid, repeated or not of a subscription of this integration"
            );
        }

        @Test
        void should_only_log_at_debug_the_read_of_a_subscription_no_longer_watched() {
            subscriptionCrudService.initWith(
                new ArrayList<>(
                    List.of(
                        confirmed(SUBSCRIPTION_ID, "api-1", ACCESS_REQUEST_ID).toBuilder().status(SubscriptionEntity.Status.CLOSED).build()
                    )
                )
            );

            var logs = logsDuring(() -> useCase.execute(report(item(SUBSCRIPTION_ID, ProviderState.LIVE, null))));

            assertThat(warnings(logs)).isEmpty();
            assertThat(logs)
                .filteredOn(event -> event.getLevel() == Level.DEBUG)
                .extracting(ILoggingEvent::getFormattedMessage)
                .containsExactly(
                    "Status report of integration integration-id: read of subscription " +
                        SUBSCRIPTION_ID +
                        " ignored, its access is no longer watched"
                );
        }

        @Test
        void should_read_a_paused_subscription() {
            subscriptionCrudService.initWith(
                new ArrayList<>(
                    List.of(
                        confirmed(SUBSCRIPTION_ID, "api-1", ACCESS_REQUEST_ID).toBuilder().status(SubscriptionEntity.Status.PAUSED).build()
                    )
                )
            );

            useCase.execute(report(item(SUBSCRIPTION_ID, ProviderState.LIVE, null)));

            assertThat(statusCrudService.storage()).hasSize(1);
        }

        @Test
        void should_ignore_an_unconfirmed_identity() {
            var metadata = new HashMap<>(confirmed(SUBSCRIPTION_ID, "api-1", ACCESS_REQUEST_ID).getMetadata());
            metadata.remove("identityConfirmed");
            subscriptionCrudService.initWith(
                new ArrayList<>(List.of(confirmed(SUBSCRIPTION_ID, "api-1", ACCESS_REQUEST_ID).toBuilder().metadata(metadata).build()))
            );

            useCase.execute(report(item(SUBSCRIPTION_ID, ProviderState.LIVE, null)));

            assertThat(statusCrudService.storage()).isEmpty();
        }

        @ParameterizedTest
        @EnumSource(value = ProviderState.class, names = { "LIVE", "APPROVED", "PENDING_APPROVAL", "ERROR", "REJECTED", "REVOKED" })
        void should_confirm_an_unconfirmed_identity_with_the_registration_found(ProviderState read) {
            givenUnconfirmedIdentity(Map.of());

            useCase.execute(report(new Item(SUBSCRIPTION_ID, "registration-found", ACCESS_REQUEST_ID, read, null)));

            assertThat(subscriptionCrudService.get(SUBSCRIPTION_ID).getMetadata())
                .containsEntry("registrationId", "registration-found")
                .containsEntry("accessRequestId", ACCESS_REQUEST_ID)
                .containsEntry("identityConfirmed", "true");
            assertThat(statusCrudService.storage()).hasSize(1);
        }

        @ParameterizedTest
        @EnumSource(value = ProviderState.class, names = { "NOT_FOUND", "READ_FAILED" })
        void should_keep_an_identity_unconfirmed_until_its_access_is_found(ProviderState read) {
            givenUnconfirmedIdentity(Map.of());

            useCase.execute(report(item(SUBSCRIPTION_ID, read, null)));

            assertThat(subscriptionCrudService.get(SUBSCRIPTION_ID).getMetadata())
                .containsEntry("registrationId", REGISTRATION_ID)
                .containsEntry("identityConfirmed", "false");
            assertThat(subscriptionCrudService.get(SUBSCRIPTION_ID).getStatus()).isEqualTo(SubscriptionEntity.Status.ACCEPTED);
            assertThat(statusCrudService.storage()).hasSize(1);
        }

        @Test
        void should_ignore_another_access_request_of_an_unconfirmed_identity() {
            givenUnconfirmedIdentity(Map.of());

            useCase.execute(report(new Item(SUBSCRIPTION_ID, REGISTRATION_ID, "other-access-request", ProviderState.LIVE, null)));

            assertThat(statusCrudService.storage()).isEmpty();
        }

        @Test
        void should_not_complete_a_requested_close_on_an_unconfirmed_access_not_found() {
            givenUnconfirmedIdentity(Map.of("closeRequestedAt", String.valueOf(NOW.minus(Duration.ofDays(2)).toEpochMilli())));

            useCase.execute(report(item(SUBSCRIPTION_ID, ProviderState.NOT_FOUND, null)));

            assertThat(subscriptionCrudService.get(SUBSCRIPTION_ID).getStatus()).isEqualTo(SubscriptionEntity.Status.ACCEPTED);
            assertThat(statusCrudService.storage().getFirst().status()).isEqualTo(FederatedSubscriptionStatus.Status.NOT_FOUND);
        }

        @ParameterizedTest
        @CsvSource({ "REJECTED,REJECTED", "REVOKED,REVOKED" })
        void should_never_close_an_access_found_ended_at_its_first_read_after_the_upgrade(
            ProviderState read,
            FederatedSubscriptionStatus.Status stored
        ) {
            givenUnconfirmedIdentity(Map.of());

            useCase.execute(report(item(SUBSCRIPTION_ID, read, null)));
            useCase.execute(report(item(SUBSCRIPTION_ID, read, null)));

            assertThat(subscriptionCrudService.get(SUBSCRIPTION_ID).getStatus()).isEqualTo(SubscriptionEntity.Status.ACCEPTED);
            assertThat(subscriptionCrudService.get(SUBSCRIPTION_ID).getMetadata()).containsEntry("endedBeforeUpgrade", "true");
            assertThat(statusCrudService.storage())
                .singleElement()
                .satisfies(status -> {
                    assertThat(status.status()).isEqualTo(stored);
                    assertThat(status.closedByProvider()).isNull();
                });
        }

        @Test
        void should_still_never_close_it_once_its_upgrade_flag_is_dismissed() {
            givenUnconfirmedIdentity(Map.of());
            useCase.execute(report(item(SUBSCRIPTION_ID, ProviderState.REVOKED, null)));
            subscriptionCrudService.update(
                FederatedSubscriptionMetadata.with(
                    subscriptionCrudService.get(SUBSCRIPTION_ID),
                    Map.of("endedBeforeUpgradeDismissed", "true")
                )
            );

            useCase.execute(report(item(SUBSCRIPTION_ID, ProviderState.REVOKED, null)));

            assertThat(subscriptionCrudService.get(SUBSCRIPTION_ID).getStatus()).isEqualTo(SubscriptionEntity.Status.ACCEPTED);
            assertThat(subscriptionCrudService.get(SUBSCRIPTION_ID).getMetadata()).containsEntry("endedBeforeUpgradeDismissed", "true");
        }

        @Test
        void should_close_an_access_revoked_after_it_was_found_live() {
            givenUnconfirmedIdentity(Map.of());
            useCase.execute(report(item(SUBSCRIPTION_ID, ProviderState.LIVE, null)));

            useCase.execute(report(item(SUBSCRIPTION_ID, ProviderState.REVOKED, null)));

            assertThat(subscriptionCrudService.get(SUBSCRIPTION_ID).getStatus()).isEqualTo(SubscriptionEntity.Status.CLOSED);
        }

        private void givenUnconfirmedIdentity(Map<String, String> marks) {
            var subscription = confirmed(SUBSCRIPTION_ID, "api-1", ACCESS_REQUEST_ID);
            var metadata = new HashMap<>(subscription.getMetadata());
            metadata.put("identityConfirmed", "false");
            metadata.putAll(marks);
            subscriptionCrudService.initWith(new ArrayList<>(List.of(subscription.toBuilder().metadata(metadata).build())));
        }

        @Test
        void should_ignore_another_registration() {
            useCase.execute(report(new Item(SUBSCRIPTION_ID, "other-registration", ACCESS_REQUEST_ID, ProviderState.LIVE, null)));

            assertThat(statusCrudService.storage()).isEmpty();
        }

        @Test
        void should_ignore_another_access_request() {
            useCase.execute(report(new Item(SUBSCRIPTION_ID, REGISTRATION_ID, "other-access-request", ProviderState.LIVE, null)));

            assertThat(statusCrudService.storage()).isEmpty();
        }

        @Test
        void should_ignore_a_too_long_id_and_apply_the_rest() {
            var longId = "s".repeat(129);
            subscriptionCrudService.initWith(
                new ArrayList<>(
                    List.of(confirmed(longId, "api-1", ACCESS_REQUEST_ID), confirmed(SUBSCRIPTION_ID, "api-1", ACCESS_REQUEST_ID))
                )
            );

            useCase.execute(report(item(longId, ProviderState.LIVE, null), null, item(SUBSCRIPTION_ID, ProviderState.LIVE, null)));

            assertThat(statusCrudService.storage())
                .extracting(FederatedSubscriptionStatus::subscriptionId)
                .containsExactly(SUBSCRIPTION_ID);
        }

        @Test
        void should_accept_an_id_of_the_maximum_length() {
            var id = "s".repeat(128);
            subscriptionCrudService.initWith(new ArrayList<>(List.of(confirmed(id, "api-1", ACCESS_REQUEST_ID))));

            useCase.execute(report(item(id, ProviderState.LIVE, null)));

            assertThat(statusCrudService.storage()).hasSize(1);
        }
    }

    @Nested
    class Refusals {

        @Test
        void should_refuse_a_report_on_a_connection_without_integration() {
            var output = useCase.execute(
                new Input(null, ORGANIZATION_1, List.of(item(SUBSCRIPTION_ID, ProviderState.LIVE, null)), null, null, null, 0, AGENT_USER)
            );

            assertThat(output.refusal()).isEqualTo(HandleStatusReportUseCase.NO_INTEGRATION_MESSAGE);
            assertThat(statusCrudService.storage()).isEmpty();
        }

        @Test
        void should_refuse_a_report_for_an_unknown_integration() {
            integrationCrudService.reset();

            var output = useCase.execute(report(item(SUBSCRIPTION_ID, ProviderState.LIVE, null)));

            assertThat(output.refusal()).isEqualTo(HandleStatusReportUseCase.NO_INTEGRATION_MESSAGE);
        }

        @Test
        void should_refuse_too_many_items_and_apply_the_maximum() {
            var items = Collections.nCopies(100, item(SUBSCRIPTION_ID, ProviderState.LIVE, null));
            var tooMany = new ArrayList<>(items);
            tooMany.add(item(SUBSCRIPTION_ID, ProviderState.LIVE, null));

            assertThat(useCase.execute(report(tooMany)).refusal()).isEqualTo(HandleStatusReportUseCase.TOO_LARGE_MESSAGE);
            assertThat(statusCrudService.storage()).isEmpty();
            assertThat(useCase.execute(report(items)).refusal()).isNull();
        }

        @Test
        void should_refuse_too_many_brokers_even_on_one_product() {
            var productBrokers = new ArrayList<IntegrationAgentState.Broker>();
            for (int i = 0; i <= 10_000; i++) {
                productBrokers.add(new IntegrationAgentState.Broker("ms-" + i, null, null, null, null, null, null));
            }
            var brokers = Map.<String, List<IntegrationAgentState.Broker>>of("product-1", productBrokers);

            var output = useCase.execute(new Input(INTEGRATION_ID, ORGANIZATION_1, List.of(), brokers, null, null, 0, AGENT_USER));

            assertThat(output.refusal()).isEqualTo(HandleStatusReportUseCase.TOO_LARGE_MESSAGE);
            assertThat(agentState().brokers()).isNull();
        }

        @Test
        void should_refuse_too_many_brokers_across_products() {
            var brokers = new HashMap<String, List<IntegrationAgentState.Broker>>();
            for (int product = 0; product < 2; product++) {
                var productBrokers = new ArrayList<IntegrationAgentState.Broker>();
                for (int i = 0; i <= 5_000; i++) {
                    productBrokers.add(new IntegrationAgentState.Broker("ms-" + i, null, null, null, null, null, null));
                }
                brokers.put("product-" + product, productBrokers);
            }

            var output = useCase.execute(new Input(INTEGRATION_ID, ORGANIZATION_1, List.of(), brokers, null, null, 0, AGENT_USER));

            assertThat(output.refusal()).isEqualTo(HandleStatusReportUseCase.TOO_LARGE_MESSAGE);
            assertThat(agentState().brokers()).isNull();
        }

        @Test
        void should_refuse_too_many_plan_settings() {
            var settings = new HashMap<String, ProductPlanSetting>();
            for (int i = 0; i <= 10_000; i++) {
                settings.put("product-" + i, new ProductPlanSetting(List.of(), ProductPlanSetting.Source.BUILT_IN));
            }

            var output = useCase.execute(new Input(INTEGRATION_ID, ORGANIZATION_1, List.of(), null, settings, null, 0, AGENT_USER));

            assertThat(output.refusal()).isEqualTo(HandleStatusReportUseCase.TOO_LARGE_MESSAGE);
        }

        @Test
        void should_refuse_too_many_outcomes_or_dropped_ids() {
            assertThat(
                useCase.execute(new Input(INTEGRATION_ID, ORGANIZATION_1, List.of(), null, null, outcomes(1_001), 0, AGENT_USER)).refusal()
            ).isEqualTo(HandleStatusReportUseCase.TOO_LARGE_MESSAGE);
            assertThat(
                useCase.execute(new Input(INTEGRATION_ID, ORGANIZATION_1, List.of(), null, null, null, 1_001, AGENT_USER)).refusal()
            ).isEqualTo(HandleStatusReportUseCase.TOO_LARGE_MESSAGE);
            assertThat(
                useCase
                    .execute(new Input(INTEGRATION_ID, ORGANIZATION_1, List.of(), null, null, outcomes(1_000), 1_000, AGENT_USER))
                    .refusal()
            ).isNull();
        }

        @Test
        void should_refuse_and_record_nothing_but_the_organization_read_while_held() {
            var output = useCase.execute(
                new Input(
                    INTEGRATION_ID,
                    new Organization("org-2", null),
                    List.of(item(SUBSCRIPTION_ID, ProviderState.LIVE, null)),
                    Map.of("product-1", List.of(BROKER)),
                    Map.of("product-1", new ProductPlanSetting(List.of(IntegrationApi.PlanType.MTLS), ProductPlanSetting.Source.ATTRIBUTE)),
                    null,
                    0,
                    AGENT_USER
                )
            );

            assertThat(output.refusal()).isEqualTo("Status sync stopped: Organization mismatch: reconnect the agent to org-1");
            assertThat(agentState().lastOrganizationId()).isEqualTo("org-2");
            assertThat(agentState().brokers()).isNull();
            assertThat(agentState().productPlanSettings()).isNull();
            assertThat(statusCrudService.storage()).isEmpty();
        }

        @Test
        void should_hold_on_a_failed_organization_read() {
            var output = useCase.execute(
                new Input(INTEGRATION_ID, new Organization("org-1", "read failed"), List.of(), null, null, null, 0, AGENT_USER)
            );

            assertThat(output.refusal()).startsWith("Status sync stopped: Organization unreadable");
            assertThat(agentState().lastOrganizationId()).isNull();
        }

        @Test
        void should_report_a_refused_token_until_a_read_is_accepted() {
            var refused = useCase.execute(
                new Input(INTEGRATION_ID, new Organization(null, "token-refused"), List.of(), null, null, null, 0, AGENT_USER)
            );

            assertThat(refused.refusal()).startsWith("Status sync stopped: Organization unreadable");
            assertThat(agentState().lastOrganizationId()).isNull();
            assertThat(agentState().tokenRefused()).isTrue();

            useCase.execute(report(item(SUBSCRIPTION_ID, ProviderState.LIVE, null)));

            assertThat(agentState().tokenRefused()).isFalse();
        }

        @Test
        void should_not_report_a_refused_token_on_another_read_failure() {
            useCase.execute(new Input(INTEGRATION_ID, new Organization(null, "read failed"), List.of(), null, null, null, 0, AGENT_USER));

            assertThat(agentState().lastOrganizationId()).isNull();
            assertThat(agentState().tokenRefused()).isFalse();
        }

        @Test
        void should_resume_a_held_integration_on_a_matching_read() {
            givenIntegration(new IntegrationAgentState(CONNECTED.capabilities(), true, "org-1", null, null));

            var output = useCase.execute(report(item(SUBSCRIPTION_ID, ProviderState.LIVE, null)));

            assertThat(output.refusal()).isNull();
            assertThat(statusCrudService.storage()).hasSize(1);
        }

        @Test
        void should_refuse_a_downgraded_agent() {
            givenIntegration(new IntegrationAgentState(Set.of(), true, "org-1", "org-1", null));

            var output = useCase.execute(report(item(SUBSCRIPTION_ID, ProviderState.LIVE, null)));

            assertThat(output.refusal()).isEqualTo("Status sync stopped: Agent downgraded: upgrade the agent");
            assertThat(statusCrudService.storage()).isEmpty();
        }

        @Test
        void should_refuse_an_agent_that_never_reported_its_identity() {
            givenIntegration(new IntegrationAgentState(Set.of(), false, null, null, null));

            var output = useCase.execute(report(item(SUBSCRIPTION_ID, ProviderState.LIVE, null)));

            assertThat(output.refusal()).isEqualTo("Status sync stopped: not supported by this agent");
            assertThat(agentState().identityReported()).isFalse();
            assertThat(statusCrudService.storage()).isEmpty();
        }
    }

    @Nested
    class Consequences {

        @ParameterizedTest
        @CsvSource({ "REJECTED,Rejected in Solace", "REVOKED,Revoked in Solace" })
        void should_close_without_the_agent_an_access_the_provider_ended(ProviderState read, String reason) {
            givenCloseRequested(NOW.minusSeconds(10));

            useCase.execute(report(item(SUBSCRIPTION_ID, read, null)));

            var subscription = subscriptionCrudService.get(SUBSCRIPTION_ID);
            assertThat(subscription.getStatus()).isEqualTo(SubscriptionEntity.Status.CLOSED);
            assertThat(subscription.getReasonMessage()).isEqualTo(reason);
            assertThat(subscription.getMetadata()).doesNotContainKey(CLOSE_REQUESTED_AT);
            assertThat(integrationAgent.closedSubscriptions(INTEGRATION_ID)).isNull();
            assertThat(auditCrudService.storage()).extracting(AuditEntity::getEvent).containsOnly("SUBSCRIPTION_CLOSED_BY_PROVIDER");
            assertThat(auditCrudService.storage())
                .extracting(AuditEntity::getUser, AuditEntity::getOrganizationId, AuditEntity::getEnvironmentId)
                .containsOnly(tuple("agent-user", "apim-organization", ENVIRONMENT_ID));
            assertThat(accessIssues()).isEmpty();
        }

        @Test
        void should_close_a_paused_subscription_the_provider_revoked() {
            subscriptionCrudService.update(
                subscriptionCrudService.get(SUBSCRIPTION_ID).toBuilder().status(SubscriptionEntity.Status.PAUSED).build()
            );

            useCase.execute(report(item(SUBSCRIPTION_ID, ProviderState.REVOKED, null)));

            assertThat(subscriptionCrudService.get(SUBSCRIPTION_ID).getStatus()).isEqualTo(SubscriptionEntity.Status.CLOSED);
        }

        @Test
        void should_complete_a_close_requested_more_than_the_reply_bound_ago_when_the_access_is_gone() {
            givenCloseRequested(NOW.minusSeconds(61));

            useCase.execute(report(item(SUBSCRIPTION_ID, ProviderState.NOT_FOUND, null)));

            var subscription = subscriptionCrudService.get(SUBSCRIPTION_ID);
            assertThat(subscription.getStatus()).isEqualTo(SubscriptionEntity.Status.CLOSED);
            assertThat(subscription.getMetadata()).doesNotContainKey(CLOSE_REQUESTED_AT);
            assertThat(auditCrudService.storage()).extracting(AuditEntity::getEvent).containsOnly("SUBSCRIPTION_CLOSED");
            assertThat(accessIssues()).isEmpty();
        }

        @Test
        void should_complete_a_close_requested_long_ago_when_the_access_is_gone() {
            givenCloseRequested(NOW.minus(Duration.ofDays(2)));

            useCase.execute(report(item(SUBSCRIPTION_ID, ProviderState.NOT_FOUND, null)));

            assertThat(subscriptionCrudService.get(SUBSCRIPTION_ID).getStatus()).isEqualTo(SubscriptionEntity.Status.CLOSED);
        }

        @Test
        void should_leave_a_close_requested_within_the_reply_bound_to_its_own_reply() {
            givenCloseRequested(NOW.minusSeconds(60));

            useCase.execute(report(item(SUBSCRIPTION_ID, ProviderState.NOT_FOUND, null)));

            var subscription = subscriptionCrudService.get(SUBSCRIPTION_ID);
            assertThat(subscription.getStatus()).isEqualTo(SubscriptionEntity.Status.ACCEPTED);
            assertThat(subscription.getMetadata()).containsKey(CLOSE_REQUESTED_AT);
            assertThat(statusCrudService.findBySubscriptionId(SUBSCRIPTION_ID).orElseThrow().status()).isEqualTo(
                FederatedSubscriptionStatus.Status.NOT_FOUND
            );
            assertThat(accessIssues()).isEmpty();
            assertThat(auditCrudService.storage()).isEmpty();
        }

        @ParameterizedTest
        @CsvSource({ "LIVE", "ERROR" })
        void should_keep_a_close_request_and_notify_nobody_within_the_window(ProviderState read) {
            givenCloseRequested(NOW.minus(Duration.ofMinutes(5)));

            useCase.execute(report(item(SUBSCRIPTION_ID, read, null)));

            assertThat(subscriptionCrudService.get(SUBSCRIPTION_ID).getMetadata()).containsKey(CLOSE_REQUESTED_AT);
            var status = statusCrudService.findBySubscriptionId(SUBSCRIPTION_ID).orElseThrow();
            assertThat(status.status()).isNotNull();
            assertThat(status.notifiedStatus()).isNull();
            assertThat(accessIssues()).isEmpty();
        }

        @Test
        void should_end_a_close_request_older_than_the_window_when_the_access_is_still_there() {
            givenCloseRequested(NOW.minus(Duration.ofMinutes(5)).minusSeconds(1));

            useCase.execute(report(item(SUBSCRIPTION_ID, ProviderState.LIVE, null)));

            var subscription = subscriptionCrudService.get(SUBSCRIPTION_ID);
            assertThat(subscription.getStatus()).isEqualTo(SubscriptionEntity.Status.ACCEPTED);
            assertThat(subscription.getMetadata()).doesNotContainKey(CLOSE_REQUESTED_AT).containsKey("registrationId");
            assertThat(auditCrudService.storage()).isEmpty();
            assertThat(accessIssues()).isEmpty();
        }

        @Test
        void should_keep_a_close_request_within_a_configured_window() {
            givenCloseRequested(NOW.minus(Duration.ofMinutes(7)));

            useCaseWith(new FederatedAccessPropertiesImpl(1, 10, 24, 10)).execute(report(item(SUBSCRIPTION_ID, ProviderState.LIVE, null)));

            assertThat(subscriptionCrudService.get(SUBSCRIPTION_ID).getMetadata()).containsKey(CLOSE_REQUESTED_AT);
            assertThat(accessIssues()).isEmpty();
        }

        @Test
        void should_notify_an_error_read_after_the_window_ended_the_close_request() {
            givenCloseRequested(NOW.minus(Duration.ofMinutes(6)));

            useCase.execute(report(item(SUBSCRIPTION_ID, ProviderState.ERROR, null)));

            assertThat(subscriptionCrudService.get(SUBSCRIPTION_ID).getMetadata()).doesNotContainKey(CLOSE_REQUESTED_AT);
            assertThat(accessIssues()).hasSize(1);
        }

        @Test
        void should_count_an_unreadable_close_request_as_an_old_one() {
            givenCloseRequestValue("not-a-time");

            useCase.execute(report(item(SUBSCRIPTION_ID, ProviderState.LIVE, null)));

            assertThat(subscriptionCrudService.get(SUBSCRIPTION_ID).getMetadata()).doesNotContainKey(CLOSE_REQUESTED_AT);
        }

        @Test
        void should_keep_a_close_request_written_again_while_the_report_was_applied() {
            var renewed = String.valueOf(NOW.toEpochMilli());
            givenCloseRequested(NOW.minus(Duration.ofMinutes(10)));
            var rereadSubscriptions = new SubscriptionCrudServiceInMemory() {
                private int reads;

                @Override
                public SubscriptionEntity get(String id) {
                    var subscription = subscriptionCrudService.get(id);
                    if (++reads == 1) {
                        return subscription;
                    }
                    var metadata = new HashMap<>(subscription.getMetadata());
                    metadata.put(CLOSE_REQUESTED_AT, renewed);
                    return subscriptionCrudService.update(subscription.toBuilder().metadata(metadata).build());
                }

                @Override
                public SubscriptionEntity update(SubscriptionEntity subscription) {
                    return subscriptionCrudService.update(subscription);
                }
            };
            var reading = new HandleStatusReportUseCase(
                integrationCrudService,
                rereadSubscriptions,
                apiCrudService,
                statusCrudService,
                closeSubscriptionDomainService(),
                notificationService,
                closedByProviderAccessDomainService,
                new FederatedAccessPropertiesImpl(15, 5, 24, 10),
                certificateOnlyAccessNotification(),
                LeftoverFixtures.leftoverAccessDomainService(
                    apiCrudService,
                    subscriptionCrudService,
                    planCrudService,
                    statusCrudService,
                    new FederatedAccessPropertiesImpl(15, 5, 24, 10)
                ),
                selfHostedDeclarationDropDomainService
            );

            reading.execute(report(item(SUBSCRIPTION_ID, ProviderState.LIVE, null)));

            assertThat(subscriptionCrudService.get(SUBSCRIPTION_ID).getMetadata()).containsEntry(CLOSE_REQUESTED_AT, renewed);
        }

        @Test
        void should_notify_an_error_once_on_entry() {
            useCase.execute(report(item(SUBSCRIPTION_ID, ProviderState.ERROR, null)));
            useCase.execute(report(item(SUBSCRIPTION_ID, ProviderState.READ_FAILED, null)));
            useCase.execute(report(item(SUBSCRIPTION_ID, ProviderState.ERROR, null)));

            assertThat(accessIssues()).containsExactly(
                new FederatedSubscriptionAccessIssueApiHookContext(
                    "api-1",
                    SubscriptionFixtures.aSubscription().getApplicationId(),
                    SubscriptionFixtures.aSubscription().getPlanId(),
                    SUBSCRIPTION_ID,
                    "ERROR",
                    null,
                    REGISTRATION_ID,
                    ACCESS_REQUEST_ID
                )
            );
            assertThat(statusCrudService.findBySubscriptionId(SUBSCRIPTION_ID).orElseThrow().notifiedStatus()).isEqualTo(
                FederatedSubscriptionStatus.Status.ERROR
            );
        }

        @Test
        void should_notify_again_after_the_access_left_the_error() {
            useCase.execute(report(item(SUBSCRIPTION_ID, ProviderState.ERROR, "quota")));
            useCase.execute(report(item(SUBSCRIPTION_ID, ProviderState.LIVE, null)));
            useCase.execute(report(item(SUBSCRIPTION_ID, ProviderState.ERROR, "quota")));

            assertThat(accessIssues()).hasSize(2);
            assertThat(accessIssues().getFirst().getMessage()).isEqualTo("quota");
        }

        @Test
        void should_notify_a_missing_access_with_the_subscription_id_as_access_request_when_none_is_recorded() {
            subscriptionCrudService.initWith(new ArrayList<>(List.of(confirmed(SUBSCRIPTION_ID, "api-1", null))));

            useCase.execute(report(new Item(SUBSCRIPTION_ID, REGISTRATION_ID, SUBSCRIPTION_ID, ProviderState.NOT_FOUND, null)));

            assertThat(accessIssues())
                .singleElement()
                .satisfies(issue -> {
                    assertThat(issue.getStatus()).isEqualTo("NOT_FOUND");
                    assertThat(issue.getAccessRequestId()).isEqualTo(SUBSCRIPTION_ID);
                });
            assertThat(subscriptionCrudService.get(SUBSCRIPTION_ID).getStatus()).isEqualTo(SubscriptionEntity.Status.ACCEPTED);
        }

        @ParameterizedTest
        @CsvSource({ "LIVE", "APPROVED", "PENDING_APPROVAL", "READ_FAILED" })
        void should_notify_nobody_of_a_status_that_needs_no_action(ProviderState read) {
            useCase.execute(report(item(SUBSCRIPTION_ID, read, null)));

            assertThat(accessIssues()).isEmpty();
        }

        @Test
        void should_store_the_recorded_organization_and_the_common_name_in_lower_case() {
            subscriptionCrudService.update(
                subscriptionCrudService.get(SUBSCRIPTION_ID).toBuilder().federatedMtlsCommonName("Consumer_Alpha").build()
            );

            useCase.execute(report(item(SUBSCRIPTION_ID, ProviderState.READ_FAILED, null)));

            var status = statusCrudService.findBySubscriptionId(SUBSCRIPTION_ID).orElseThrow();
            assertThat(status.organizationId()).isEqualTo("org-1");
            assertThat(status.commonName()).isEqualTo("consumer_alpha");
        }

        @Test
        void should_notify_an_error_again_at_the_next_read_when_the_notice_failed() {
            var failing = useCaseNotifyingWith(failingNotifications(1));

            failing.execute(report(item(SUBSCRIPTION_ID, ProviderState.ERROR, null)));

            var status = statusCrudService.findBySubscriptionId(SUBSCRIPTION_ID).orElseThrow();
            assertThat(status.status()).isEqualTo(FederatedSubscriptionStatus.Status.ERROR);
            assertThat(status.notifiedStatus()).isNull();

            failing.execute(report(item(SUBSCRIPTION_ID, ProviderState.ERROR, null)));

            assertThat(accessIssues()).hasSize(1);
            assertThat(statusCrudService.findBySubscriptionId(SUBSCRIPTION_ID).orElseThrow().notifiedStatus()).isEqualTo(
                FederatedSubscriptionStatus.Status.ERROR
            );
        }

        @Test
        void should_notify_an_access_left_after_a_close_again_at_the_next_read_when_the_notice_failed() {
            var failing = useCaseNotifyingWith(failingNotifications(1));
            subscriptionCrudService.update(
                subscriptionCrudService
                    .get(SUBSCRIPTION_ID)
                    .toBuilder()
                    .status(SubscriptionEntity.Status.CLOSED)
                    .metadata(Map.of("closedWithOldAgent", "true"))
                    .build()
            );
            var left = new Item(SUBSCRIPTION_ID, "found-registration", SUBSCRIPTION_ID, ProviderState.LIVE, null);

            failing.execute(report(left));
            assertThat(accessIssues()).isEmpty();

            failing.execute(report(left));
            failing.execute(report(left));

            assertThat(accessIssues()).hasSize(1);
            assertThat(auditCrudService.storage()).extracting(AuditEntity::getEvent).containsExactly("SUBSCRIPTION_LIVE_ACCESS_ON_CLOSED");
        }

        @Test
        void should_apply_the_other_items_when_one_cannot_be_applied() {
            subscriptionCrudService.initWith(
                new ArrayList<>(
                    List.of(confirmed(SUBSCRIPTION_ID, "api-1", ACCESS_REQUEST_ID), confirmed("subscription-2", "api-1", ACCESS_REQUEST_ID))
                )
            );

            var output = useCaseNotifyingWith(failingNotifications(Integer.MAX_VALUE)).execute(
                report(item(SUBSCRIPTION_ID, ProviderState.ERROR, null), item("subscription-2", ProviderState.LIVE, null))
            );

            assertThat(output).isNotNull();
            assertThat(statusCrudService.findBySubscriptionId("subscription-2").orElseThrow().status()).isEqualTo(
                FederatedSubscriptionStatus.Status.GRANTED
            );
        }

        private HandleStatusReportUseCase useCaseNotifyingWith(TriggerNotificationDomainServiceInMemory notifications) {
            return new HandleStatusReportUseCase(
                integrationCrudService,
                subscriptionCrudService,
                apiCrudService,
                statusCrudService,
                closeSubscriptionDomainService(),
                notifications,
                closedByProviderAccessDomainService,
                new FederatedAccessPropertiesImpl(15, 5, 24, 10),
                certificateOnlyAccessNotification(),
                LeftoverFixtures.leftoverAccessDomainService(
                    apiCrudService,
                    subscriptionCrudService,
                    planCrudService,
                    statusCrudService,
                    new FederatedAccessPropertiesImpl(15, 5, 24, 10)
                ),
                selfHostedDeclarationDropDomainService
            );
        }

        private TriggerNotificationDomainServiceInMemory failingNotifications(int failures) {
            return new TriggerNotificationDomainServiceInMemory() {
                private int calls;

                @Override
                public void triggerApiNotificationToPrimaryOwner(String organizationId, String environmentId, ApiHookContext context) {
                    if (++calls <= failures) {
                        throw new IllegalStateException("notification refused");
                    }
                    notificationService.triggerApiNotificationToPrimaryOwner(organizationId, environmentId, context);
                }
            };
        }

        private void givenCloseRequested(Instant at) {
            givenCloseRequestValue(String.valueOf(at.toEpochMilli()));
        }

        private void givenCloseRequestValue(String value) {
            var subscription = subscriptionCrudService.get(SUBSCRIPTION_ID);
            var metadata = new HashMap<>(subscription.getMetadata());
            metadata.put(CLOSE_REQUESTED_AT, value);
            subscriptionCrudService.update(subscription.toBuilder().metadata(metadata).build());
        }
    }

    @Nested
    class ClosedWithAccessLeft {

        @ParameterizedTest
        @CsvSource({ "LIVE,GRANTED", "APPROVED,APPROVED", "PENDING_APPROVAL,PENDING_APPROVAL", "ERROR,ERROR" })
        void should_flag_audit_and_notify_once_an_access_found_after_a_close_with_an_old_agent(
            ProviderState read,
            FederatedSubscriptionStatus.Status stored
        ) {
            givenClosed(Map.of("closedWithOldAgent", "true"));

            useCase.execute(report(found(read)));
            useCase.execute(report(found(read)));

            assertThat(statusCrudService.storage())
                .singleElement()
                .satisfies(status -> {
                    assertThat(status.status()).isEqualTo(stored);
                    assertThat(status.liveAccessOnClosedSince()).isEqualTo(Date.from(NOW));
                    assertThat(status.integrationId()).isEqualTo(INTEGRATION_ID);
                });
            assertThat(accessIssues()).hasSize(1);
            assertThat(auditCrudService.storage()).extracting(AuditEntity::getEvent).containsExactly("SUBSCRIPTION_LIVE_ACCESS_ON_CLOSED");
            assertThat(subscriptionCrudService.get(SUBSCRIPTION_ID).getStatus()).isEqualTo(SubscriptionEntity.Status.CLOSED);
        }

        @Test
        void should_notify_an_access_found_after_a_close_whatever_was_notified_before_it() {
            useCase.execute(report(item(SUBSCRIPTION_ID, ProviderState.ERROR, null)));
            givenClosed(Map.of("closedWithOldAgent", "true"));

            useCase.execute(report(found(ProviderState.LIVE)));

            assertThat(accessIssues()).hasSize(2);
        }

        @Test
        void should_store_the_last_state_of_an_access_already_flagged() {
            givenClosed(Map.of("closedWithOldAgent", "true"));
            useCase.execute(report(found(ProviderState.LIVE)));

            useCase.execute(report(found(ProviderState.PENDING_APPROVAL)));

            assertThat(statusCrudService.storage().getFirst().status()).isEqualTo(FederatedSubscriptionStatus.Status.PENDING_APPROVAL);
        }

        @Test
        void should_flag_an_access_found_after_a_close_in_gravitee_only() {
            var metadata = new HashMap<>(confirmed(SUBSCRIPTION_ID, "api-1", ACCESS_REQUEST_ID).getMetadata());
            metadata.put("closedInGraviteeOnly", "true");
            givenClosed(metadata);

            useCase.execute(report(item(SUBSCRIPTION_ID, ProviderState.LIVE, null)));

            assertThat(statusCrudService.storage().getFirst().liveAccessOnClosedSince()).isEqualTo(Date.from(NOW));
        }

        @ParameterizedTest
        @CsvSource({ "REJECTED", "REVOKED" })
        void should_clear_the_flag_and_keep_watching_an_access_ended_in_the_provider(ProviderState read) {
            givenClosed(Map.of("closedWithOldAgent", "true"));
            useCase.execute(report(found(ProviderState.LIVE)));

            useCase.execute(report(found(read)));

            assertThat(statusCrudService.storage().getFirst().liveAccessOnClosedSince()).isNull();
            assertThat(subscriptionCrudService.get(SUBSCRIPTION_ID).getMetadata()).doesNotContainKey("accessConfirmedGone");
        }

        @Test
        void should_end_the_watch_once_the_access_is_not_found() {
            givenClosed(Map.of("closedWithOldAgent", "true"));
            useCase.execute(report(found(ProviderState.LIVE)));

            useCase.execute(report(found(ProviderState.NOT_FOUND)));
            useCase.execute(report(found(ProviderState.LIVE)));

            assertThat(statusCrudService.storage().getFirst().liveAccessOnClosedSince()).isNull();
            assertThat(statusCrudService.storage().getFirst().status()).isEqualTo(FederatedSubscriptionStatus.Status.NOT_FOUND);
            assertThat(subscriptionCrudService.get(SUBSCRIPTION_ID).getMetadata()).containsExactlyInAnyOrderEntriesOf(
                Map.of("closedWithOldAgent", "true", "accessConfirmedGone", "true")
            );
            assertThat(accessIssues()).hasSize(1);
        }

        @Test
        void should_keep_the_flag_on_a_failed_read() {
            givenClosed(Map.of("closedWithOldAgent", "true"));
            useCase.execute(report(found(ProviderState.LIVE)));

            useCase.execute(report(found(ProviderState.READ_FAILED)));

            assertThat(statusCrudService.storage().getFirst().liveAccessOnClosedSince()).isEqualTo(Date.from(NOW));
            assertThat(statusCrudService.storage().getFirst().consecutiveReadFailures()).isEqualTo(1);
            assertThat(subscriptionCrudService.get(SUBSCRIPTION_ID).getMetadata()).doesNotContainKey("accessConfirmedGone");
        }

        @Test
        void should_ignore_another_access_request() {
            givenClosed(Map.of("closedWithOldAgent", "true"));

            useCase.execute(report(item(SUBSCRIPTION_ID, ProviderState.LIVE, null)));

            assertThat(statusCrudService.storage()).isEmpty();
        }

        @ParameterizedTest
        @ValueSource(strings = { "closedInGraviteeOnly", "closedWithOldAgent" })
        void should_ignore_a_late_read_once_the_watch_was_dismissed(String mark) {
            givenClosed(Map.of(mark, "true", "watchDismissed", "true"));

            useCase.execute(report(found(ProviderState.LIVE)));

            assertThat(statusCrudService.storage()).isEmpty();
            assertThat(accessIssues()).isEmpty();
            assertThat(auditCrudService.storage()).isEmpty();
        }

        private Item found(ProviderState state) {
            return new Item(SUBSCRIPTION_ID, "found-registration", SUBSCRIPTION_ID, state, null);
        }

        private void givenClosed(Map<String, String> metadata) {
            subscriptionCrudService.initWith(
                new ArrayList<>(
                    List.of(
                        confirmed(SUBSCRIPTION_ID, "api-1", ACCESS_REQUEST_ID)
                            .toBuilder()
                            .status(SubscriptionEntity.Status.CLOSED)
                            .metadata(metadata)
                            .build()
                    )
                )
            );
        }
    }

    @Nested
    class ClosedByProvider {

        @BeforeEach
        void setUp() {
            useCase.execute(report(item(SUBSCRIPTION_ID, ProviderState.REVOKED, null)));
            auditCrudService.reset();
        }

        @Test
        void should_keep_watching_a_subscription_the_provider_closed() {
            useCase.execute(report(item(SUBSCRIPTION_ID, ProviderState.REJECTED, "rejected again")));

            var status = statusCrudService.findBySubscriptionId(SUBSCRIPTION_ID).orElseThrow();
            assertThat(status.status()).isEqualTo(FederatedSubscriptionStatus.Status.REJECTED);
            assertThat(status.message()).isEqualTo("rejected again");
            assertThat(status.closedByProvider()).isEqualTo(FederatedSubscriptionStatus.Status.REVOKED);
            assertThat(accessIssues()).isEmpty();
        }

        @ParameterizedTest
        @CsvSource({ "LIVE", "APPROVED" })
        void should_flag_and_audit_once_an_access_live_again_on_a_closed_subscription(ProviderState read) {
            useCase.execute(report(item(SUBSCRIPTION_ID, read, null)));
            useCase.execute(report(item(SUBSCRIPTION_ID, ProviderState.LIVE, null)));

            assertThat(statusCrudService.findBySubscriptionId(SUBSCRIPTION_ID).orElseThrow().liveAccessOnClosedSince()).isEqualTo(
                Date.from(NOW)
            );
            assertThat(auditCrudService.storage())
                .extracting(AuditEntity::getEvent, AuditEntity::getUser)
                .containsExactly(tuple("SUBSCRIPTION_LIVE_ACCESS_ON_CLOSED", "agent-user"));
            assertThat(auditCrudService.storage().getFirst().getPatch()).contains(REGISTRATION_ID).contains(ACCESS_REQUEST_ID);
            assertThat(subscriptionCrudService.get(SUBSCRIPTION_ID).getStatus()).isEqualTo(SubscriptionEntity.Status.CLOSED);
            assertThat(accessIssues()).isEmpty();
        }

        @ParameterizedTest
        @CsvSource({ "REJECTED", "REVOKED" })
        void should_clear_the_live_flag_once_the_access_is_ended_again(ProviderState read) {
            useCase.execute(report(item(SUBSCRIPTION_ID, ProviderState.LIVE, null)));

            useCase.execute(report(item(SUBSCRIPTION_ID, read, null)));

            var status = statusCrudService.findBySubscriptionId(SUBSCRIPTION_ID).orElseThrow();
            assertThat(status.liveAccessOnClosedSince()).isNull();
            assertThat(status.deletionState()).isNull();
        }

        @ParameterizedTest
        @CsvSource({ "ERROR", "PENDING_APPROVAL" })
        void should_keep_the_live_flag_on_a_status_neither_live_nor_ended(ProviderState read) {
            useCase.execute(report(item(SUBSCRIPTION_ID, ProviderState.LIVE, null)));

            useCase.execute(report(item(SUBSCRIPTION_ID, read, null)));

            assertThat(statusCrudService.findBySubscriptionId(SUBSCRIPTION_ID).orElseThrow().liveAccessOnClosedSince()).isNotNull();
        }

        @Test
        void should_end_the_watch_of_an_access_gone() {
            useCase.execute(report(item(SUBSCRIPTION_ID, ProviderState.LIVE, null)));

            useCase.execute(report(item(SUBSCRIPTION_ID, ProviderState.NOT_FOUND, null)));
            useCase.execute(report(item(SUBSCRIPTION_ID, ProviderState.LIVE, null)));

            var status = statusCrudService.findBySubscriptionId(SUBSCRIPTION_ID).orElseThrow();
            assertThat(status.status()).isEqualTo(FederatedSubscriptionStatus.Status.NOT_FOUND);
            assertThat(status.deletionState()).isEqualTo(FederatedSubscriptionStatus.DeletionState.DONE);
            assertThat(status.liveAccessOnClosedSince()).isNull();
            assertThat(accessIssues()).isEmpty();
        }

        @Test
        void should_count_a_failed_read_of_a_closed_subscription() {
            assertThatCode(() ->
                useCase.execute(report(item(SUBSCRIPTION_ID, ProviderState.READ_FAILED, null)))
            ).doesNotThrowAnyException();

            var status = statusCrudService.findBySubscriptionId(SUBSCRIPTION_ID).orElseThrow();
            assertThat(status.consecutiveReadFailures()).isEqualTo(1);
            assertThat(status.status()).isEqualTo(FederatedSubscriptionStatus.Status.REVOKED);
        }

        @Test
        void should_ignore_a_released_access() {
            statusCrudService.update(statusCrudService.findBySubscriptionId(SUBSCRIPTION_ID).orElseThrow().release(Date.from(NOW)));

            useCase.execute(report(item(SUBSCRIPTION_ID, ProviderState.LIVE, null)));

            assertThat(statusCrudService.findBySubscriptionId(SUBSCRIPTION_ID).orElseThrow().status()).isEqualTo(
                FederatedSubscriptionStatus.Status.REVOKED
            );
        }

        @Test
        void should_not_warn_of_the_read_of_an_access_released_since_the_agent_got_its_list() {
            statusCrudService.update(statusCrudService.findBySubscriptionId(SUBSCRIPTION_ID).orElseThrow().release(Date.from(NOW)));

            var logs = logsDuring(() -> useCase.execute(report(item(SUBSCRIPTION_ID, ProviderState.REVOKED, null))));

            assertThat(warnings(logs)).isEmpty();
        }

        @Test
        void should_ignore_a_closed_subscription_the_provider_did_not_close() {
            statusCrudService.update(
                statusCrudService.findBySubscriptionId(SUBSCRIPTION_ID).orElseThrow().toBuilder().closedByProvider(null).build()
            );

            useCase.execute(report(item(SUBSCRIPTION_ID, ProviderState.LIVE, null)));

            assertThat(statusCrudService.findBySubscriptionId(SUBSCRIPTION_ID).orElseThrow().status()).isEqualTo(
                FederatedSubscriptionStatus.Status.REVOKED
            );
        }

        @Test
        void should_ignore_a_closed_subscription_read_for_another_access() {
            useCase.execute(report(new Item(SUBSCRIPTION_ID, REGISTRATION_ID, "other-access-request", ProviderState.LIVE, null)));

            assertThat(statusCrudService.findBySubscriptionId(SUBSCRIPTION_ID).orElseThrow().liveAccessOnClosedSince()).isNull();
        }

        @Test
        void should_keep_a_release_made_while_the_report_was_applied() {
            var releasing = new FederatedSubscriptionStatusCrudServiceInMemory() {
                private int reads;

                @Override
                public Optional<FederatedSubscriptionStatus> findBySubscriptionId(String subscriptionId) {
                    var status = statusCrudService.findBySubscriptionId(subscriptionId);
                    if (++reads == 2) {
                        return Optional.of(statusCrudService.update(status.orElseThrow().release(Date.from(NOW))));
                    }
                    return status;
                }

                @Override
                public FederatedSubscriptionStatus update(FederatedSubscriptionStatus status) {
                    return statusCrudService.update(status);
                }
            };
            var reading = new HandleStatusReportUseCase(
                integrationCrudService,
                subscriptionCrudService,
                apiCrudService,
                releasing,
                closeSubscriptionDomainService(),
                notificationService,
                closedByProviderAccessDomainService,
                new FederatedAccessPropertiesImpl(15, 5, 24, 10),
                certificateOnlyAccessNotification(),
                LeftoverFixtures.leftoverAccessDomainService(
                    apiCrudService,
                    subscriptionCrudService,
                    planCrudService,
                    statusCrudService,
                    new FederatedAccessPropertiesImpl(15, 5, 24, 10)
                ),
                selfHostedDeclarationDropDomainService
            );

            reading.execute(report(item(SUBSCRIPTION_ID, ProviderState.LIVE, null)));

            var status = statusCrudService.findBySubscriptionId(SUBSCRIPTION_ID).orElseThrow();
            assertThat(status.releasedAt()).isEqualTo(Date.from(NOW));
            assertThat(status.liveAccessOnClosedSince()).isNull();
            assertThat(auditCrudService.storage()).isEmpty();
        }
    }

    @Nested
    class Deletions {

        private final ClosedByProviderAccessDomainService.Deletion listedDeletion = new ClosedByProviderAccessDomainService.Deletion(
            REGISTRATION_ID,
            ACCESS_REQUEST_ID,
            "org-1",
            SUBSCRIPTION_ID
        );

        @BeforeEach
        void setUp() {
            useCase.execute(report(item(SUBSCRIPTION_ID, ProviderState.REVOKED, null)));
            auditCrudService.reset();
        }

        @Test
        void should_tell_deletions_are_due_once_an_access_is_released_only() {
            assertThat(useCase.execute(report()).deletionsDue()).isFalse();

            release();

            assertThat(useCase.execute(report()).deletionsDue()).isTrue();
        }

        @Test
        void should_end_a_deletion_the_agent_did_and_audit_it() {
            givenListed(NOW.minusSeconds(10));

            var output = useCase.execute(
                reportOutcomes(new DeletionOutcome(listedDeletion, FederatedSubscriptionStatus.DeletionOutcome.DELETED))
            );

            var status = statusCrudService.findBySubscriptionId(SUBSCRIPTION_ID).orElseThrow();
            assertThat(status.deletionState()).isEqualTo(FederatedSubscriptionStatus.DeletionState.DONE);
            assertThat(status.deletionLastOutcome()).isEqualTo(FederatedSubscriptionStatus.DeletionOutcome.DELETED);
            assertThat(auditCrudService.storage()).extracting(AuditEntity::getEvent).containsExactly("SUBSCRIPTION_ACCESS_DELETED");
            assertThat(output.deletionsDue()).isFalse();
        }

        @ParameterizedTest
        @CsvSource({ "SKIPPED", "FAILED" })
        void should_keep_a_deletion_the_agent_did_not_do_until_it_is_due_again(FederatedSubscriptionStatus.DeletionOutcome outcome) {
            givenListed(NOW.minusSeconds(10));

            var output = useCase.execute(reportOutcomes(new DeletionOutcome(listedDeletion, outcome)));

            var status = statusCrudService.findBySubscriptionId(SUBSCRIPTION_ID).orElseThrow();
            assertThat(status.deletionState()).isEqualTo(FederatedSubscriptionStatus.DeletionState.LISTED);
            assertThat(status.deletionLastOutcome()).isEqualTo(outcome);
            assertThat(auditCrudService.storage()).isEmpty();
            assertThat(output.deletionsDue()).isFalse();
        }

        static Stream<ClosedByProviderAccessDomainService.Deletion> otherDeletions() {
            return Stream.of(
                new ClosedByProviderAccessDomainService.Deletion("other", ACCESS_REQUEST_ID, "org-1", SUBSCRIPTION_ID),
                new ClosedByProviderAccessDomainService.Deletion(REGISTRATION_ID, "other", "org-1", SUBSCRIPTION_ID),
                new ClosedByProviderAccessDomainService.Deletion(REGISTRATION_ID, ACCESS_REQUEST_ID, "org-2", SUBSCRIPTION_ID),
                new ClosedByProviderAccessDomainService.Deletion(REGISTRATION_ID, ACCESS_REQUEST_ID, "org-1", "unknown")
            );
        }

        @ParameterizedTest
        @MethodSource("otherDeletions")
        void should_ignore_an_outcome_for_another_deletion(ClosedByProviderAccessDomainService.Deletion other) {
            givenListed(NOW.minusSeconds(10));

            useCase.execute(reportOutcomes(new DeletionOutcome(other, FederatedSubscriptionStatus.DeletionOutcome.DELETED)));

            assertThat(statusCrudService.findBySubscriptionId(SUBSCRIPTION_ID).orElseThrow().deletionState()).isEqualTo(
                FederatedSubscriptionStatus.DeletionState.LISTED
            );
        }

        @Test
        void should_ignore_an_outcome_of_a_deletion_not_listed_or_of_unknown_result() {
            release();

            useCase.execute(reportOutcomes(new DeletionOutcome(listedDeletion, FederatedSubscriptionStatus.DeletionOutcome.DELETED)));
            assertThat(statusCrudService.findBySubscriptionId(SUBSCRIPTION_ID).orElseThrow().deletionState()).isEqualTo(
                FederatedSubscriptionStatus.DeletionState.PENDING
            );
            givenListed(NOW.minusSeconds(10));
            useCase.execute(reportOutcomes(new DeletionOutcome(listedDeletion, FederatedSubscriptionStatus.DeletionOutcome.SKIPPED)));
            useCase.execute(reportOutcomes(new DeletionOutcome(listedDeletion, null), new DeletionOutcome(null, null), null));

            var status = statusCrudService.findBySubscriptionId(SUBSCRIPTION_ID).orElseThrow();
            assertThat(status.deletionState()).isEqualTo(FederatedSubscriptionStatus.DeletionState.LISTED);
            assertThat(status.deletionLastOutcome()).isEqualTo(FederatedSubscriptionStatus.DeletionOutcome.SKIPPED);
        }

        @Test
        void should_ignore_an_outcome_for_a_deletion_of_another_integration() {
            givenListed(NOW.minusSeconds(10));
            statusCrudService.update(
                statusCrudService.findBySubscriptionId(SUBSCRIPTION_ID).orElseThrow().toBuilder().integrationId("other-integration").build()
            );

            useCase.execute(reportOutcomes(new DeletionOutcome(listedDeletion, FederatedSubscriptionStatus.DeletionOutcome.DELETED)));

            assertThat(statusCrudService.findBySubscriptionId(SUBSCRIPTION_ID).orElseThrow().deletionState()).isEqualTo(
                FederatedSubscriptionStatus.DeletionState.LISTED
            );
        }

        @Test
        void should_apply_no_outcome_while_held() {
            givenListed(NOW.minusSeconds(10));

            useCase.execute(
                new Input(
                    INTEGRATION_ID,
                    new Organization("org-2", null),
                    List.of(),
                    null,
                    null,
                    List.of(new DeletionOutcome(listedDeletion, FederatedSubscriptionStatus.DeletionOutcome.DELETED)),
                    0,
                    AGENT_USER
                )
            );

            assertThat(statusCrudService.findBySubscriptionId(SUBSCRIPTION_ID).orElseThrow().deletionState()).isEqualTo(
                FederatedSubscriptionStatus.DeletionState.LISTED
            );
        }

        private void release() {
            statusCrudService.update(statusCrudService.findBySubscriptionId(SUBSCRIPTION_ID).orElseThrow().release(Date.from(NOW)));
        }

        private void givenListed(Instant at) {
            release();
            statusCrudService.update(statusCrudService.findBySubscriptionId(SUBSCRIPTION_ID).orElseThrow().deletionListed(Date.from(at)));
        }

        private Input reportOutcomes(DeletionOutcome... outcomes) {
            return new Input(INTEGRATION_ID, ORGANIZATION_1, List.of(), null, null, Arrays.asList(outcomes), 0, AGENT_USER);
        }
    }

    @Nested
    class FailedApprovals {

        private static final String FAILED = "failed";
        private static final Instant RECENT = NOW.minus(Duration.ofMinutes(1));
        /** Longer ago than the subscribe reply bound plus the margin. */
        private static final Instant OLD = NOW.minus(Duration.ofMinutes(16));

        @BeforeEach
        void setUp() {
            planCrudService.initWith(List.of(LeftoverFixtures.mtlsPlan()));
        }

        @Test
        void should_ask_the_deletion_of_the_access_request_a_failed_approval_left() {
            givenFailedApproval(RECENT);

            var output = useCase.execute(report(failedItem(ProviderState.LIVE, FAILED)));

            var status = statusCrudService.findBySubscriptionId(FAILED).orElseThrow();
            assertThat(status.status()).isEqualTo(FederatedSubscriptionStatus.Status.GRANTED);
            assertThat(status.organizationId()).isEqualTo("org-sent");
            assertThat(status.deletionKind()).isEqualTo(FederatedSubscriptionStatus.DeletionKind.ACCESS_REQUEST);
            assertThat(status.deletionState()).isEqualTo(FederatedSubscriptionStatus.DeletionState.PENDING);
            assertThat(output.deletionsDue()).isTrue();
            assertThat(watched()).isTrue();
            assertThat(subscriptionCrudService.get(FAILED).getStatus()).isEqualTo(SubscriptionEntity.Status.REJECTED);
            assertThat(accessIssues()).isEmpty();
        }

        @Test
        void should_list_the_access_request_of_a_failed_approval_in_the_organization_of_its_put_back_subscribe_record() {
            // A retry refused by an offline agent puts back the record of the subscribe sent earlier to "org-sent", while the
            // integration records "org-1" now.
            givenFailedApproval(RECENT);

            useCase.execute(report(failedItem(ProviderState.LIVE, FAILED)));

            assertThat(listedDeletions()).containsExactly(
                new ClosedByProviderAccessDomainService.Deletion(LeftoverFixtures.MTLS_REGISTRATION_ID, FAILED, "org-sent", FAILED)
            );
        }

        @Test
        void should_ask_the_deletion_of_the_registration_once_the_access_request_is_gone() {
            givenFailedApproval(OLD);

            useCase.execute(report(failedItem(ProviderState.NOT_FOUND, FAILED)));

            var status = statusCrudService.findBySubscriptionId(FAILED).orElseThrow();
            assertThat(status.deletionKind()).isEqualTo(FederatedSubscriptionStatus.DeletionKind.REGISTRATION);
            assertThat(status.deletionState()).isEqualTo(FederatedSubscriptionStatus.DeletionState.PENDING);
            assertThat(watched()).isTrue();
        }

        @Test
        void should_not_ask_the_deletion_of_a_registration_an_active_mtls_subscription_may_use() {
            givenFailedApproval(RECENT);
            givenActiveMtlsSubscription();

            var output = useCase.execute(report(failedItem(ProviderState.NOT_FOUND, FAILED)));

            assertThat(statusCrudService.findBySubscriptionId(FAILED).orElseThrow().deletionKind()).isNull();
            assertThat(output.deletionsDue()).isFalse();
            assertThat(watched()).isTrue();
        }

        @Test
        void should_end_the_watch_once_the_subscribe_is_over_and_an_accepted_subscription_holds_the_registration() {
            givenFailedApproval(OLD);
            givenMtlsSubscription(
                LeftoverFixtures.mtlsSubscription(
                    "holder",
                    SubscriptionEntity.Status.ACCEPTED,
                    Map.of("registrationId", LeftoverFixtures.MTLS_REGISTRATION_ID, "identityConfirmed", "true")
                )
            );

            useCase.execute(report(failedItem(ProviderState.NOT_FOUND, FAILED)));

            assertThat(watched()).isFalse();
            assertThat(subscriptionCrudService.get(FAILED).getMetadata()).containsEntry(
                FederatedSubscriptionMetadata.SUBSCRIBE_COMMAND_ORGANIZATION_ID,
                "org-sent"
            );
            assertThat(statusCrudService.findBySubscriptionId(FAILED).orElseThrow().status()).isEqualTo(
                FederatedSubscriptionStatus.Status.NOT_FOUND
            );
        }

        @Test
        void should_drop_the_registration_deletion_asked_when_the_watch_ends_on_an_accepted_subscription_holding_the_registration() {
            givenFailedApproval(OLD);
            givenStatus(registrationDeletion(FederatedSubscriptionStatus.DeletionState.LISTED));
            givenAcceptedHolder();

            useCase.execute(report(failedItem(ProviderState.NOT_FOUND, FAILED)));

            assertThat(watched()).isFalse();
            var status = statusCrudService.findBySubscriptionId(FAILED).orElseThrow();
            assertThat(status.deletionKind()).isNull();
            assertThat(status.deletionState()).isNull();
            assertThat(status.deletionListedAt()).isNull();
            assertThat(statusCrudService.findDeletionsLeft(INTEGRATION_ID)).isEmpty();
        }

        @Test
        void should_drop_the_access_request_deletion_asked_when_the_watch_ends_on_an_access_request_read_not_found() {
            givenFailedApproval(OLD);
            givenStatus(failedStatus().deletionAsked(FederatedSubscriptionStatus.DeletionKind.ACCESS_REQUEST, Date.from(EARLIER)));
            givenAcceptedHolder();

            useCase.execute(report(failedItem(ProviderState.NOT_FOUND, FAILED)));

            assertThat(watched()).isFalse();
            assertThat(statusCrudService.findBySubscriptionId(FAILED).orElseThrow().deletionState()).isNull();
            assertThat(statusCrudService.findDeletionsLeft(INTEGRATION_ID)).isEmpty();
        }

        @Test
        void should_keep_watching_while_only_a_pending_subscription_uses_the_registration() {
            givenFailedApproval(OLD);
            givenMtlsSubscription(LeftoverFixtures.mtlsSubscription("pending", SubscriptionEntity.Status.PENDING, Map.of()));

            var output = useCase.execute(report(failedItem(ProviderState.NOT_FOUND, FAILED)));

            assertThat(watched()).isTrue();
            assertThat(statusCrudService.findBySubscriptionId(FAILED).orElseThrow().deletionKind()).isNull();
            assertThat(output.deletionsDue()).isFalse();
        }

        @Test
        void should_keep_watching_while_a_pending_subscription_uses_a_registration_a_closed_subscription_may_hold_an_access_on() {
            givenFailedApproval(OLD);
            givenMtlsSubscription(LeftoverFixtures.mtlsSubscription("pending", SubscriptionEntity.Status.PENDING, Map.of()));
            givenClosedSubscriptionInGraviteeOnly();

            var output = useCase.execute(report(failedItem(ProviderState.NOT_FOUND, FAILED)));

            assertThat(watched()).isTrue();
            assertThat(statusCrudService.findBySubscriptionId(FAILED).orElseThrow().deletionKind()).isNull();
            assertThat(output.deletionsDue()).isFalse();
        }

        @Test
        void should_not_tell_deletions_are_due_for_a_registration_deletion_a_pending_subscription_blocks() {
            givenMtlsSubscription(LeftoverFixtures.closedMtls("closed", EARLIER));
            givenMtlsSubscription(LeftoverFixtures.mtlsSubscription("pending", SubscriptionEntity.Status.PENDING, Map.of()));
            givenStatus(
                FederatedSubscriptionStatus.builder()
                    .subscriptionId("closed")
                    .integrationId(INTEGRATION_ID)
                    .environmentId(ENVIRONMENT_ID)
                    .apiId(LeftoverFixtures.API_ID)
                    .organizationId("org-1")
                    .status(FederatedSubscriptionStatus.Status.REVOKED)
                    .closedByProvider(FederatedSubscriptionStatus.Status.REVOKED)
                    .build()
                    .release(Date.from(EARLIER))
                    .deletionAsked(FederatedSubscriptionStatus.DeletionKind.REGISTRATION, Date.from(EARLIER))
            );

            assertThat(useCase.execute(report()).deletionsDue()).isFalse();
        }

        @Test
        void should_keep_watching_while_an_accepted_subscription_on_another_registration_is_active() {
            givenFailedApproval(OLD);
            givenMtlsSubscription(
                LeftoverFixtures.mtlsSubscription(
                    "elsewhere",
                    SubscriptionEntity.Status.ACCEPTED,
                    Map.of("registrationId", "gravitee-mtls-another-application", "identityConfirmed", "true")
                )
            );

            useCase.execute(report(failedItem(ProviderState.NOT_FOUND, FAILED)));

            assertThat(watched()).isTrue();
            assertThat(statusCrudService.findBySubscriptionId(FAILED).orElseThrow().deletionKind()).isNull();
        }

        @Test
        void should_ask_the_deletion_of_the_registration_when_only_a_gateway_mtls_subscription_of_the_application_is_active() {
            givenFailedApproval(OLD);
            givenMtlsSubscription(
                LeftoverFixtures.mtlsSubscription("gateway", SubscriptionEntity.Status.ACCEPTED, Map.of())
                    .toBuilder()
                    .federatedMtlsCommonName(null)
                    .build()
            );

            useCase.execute(report(failedItem(ProviderState.NOT_FOUND, FAILED)));

            assertThat(statusCrudService.findBySubscriptionId(FAILED).orElseThrow().deletionKind()).isEqualTo(
                FederatedSubscriptionStatus.DeletionKind.REGISTRATION
            );
        }

        @Test
        void should_not_ask_the_deletion_of_a_registration_a_closed_subscription_may_still_hold_an_access_on() {
            givenFailedApproval(RECENT);
            givenClosedSubscriptionInGraviteeOnly();

            var output = useCase.execute(report(failedItem(ProviderState.NOT_FOUND, FAILED)));

            assertThat(statusCrudService.findBySubscriptionId(FAILED).orElseThrow().deletionKind()).isNull();
            assertThat(output.deletionsDue()).isFalse();
            assertThat(watched()).isTrue();
        }

        @Test
        void should_end_the_watch_once_the_subscribe_is_over_and_a_closed_subscription_may_still_hold_an_access_on_the_registration() {
            givenFailedApproval(OLD);
            givenClosedSubscriptionInGraviteeOnly();

            useCase.execute(report(failedItem(ProviderState.NOT_FOUND, FAILED)));

            assertThat(statusCrudService.findBySubscriptionId(FAILED).orElseThrow().deletionKind()).isNull();
            assertThat(watched()).isFalse();
        }

        @Test
        void should_end_the_watch_once_the_registration_is_deleted_and_the_subscribe_is_over() {
            givenFailedApproval(OLD);
            givenStatus(registrationDeletion(FederatedSubscriptionStatus.DeletionState.DONE));

            useCase.execute(report(failedItem(ProviderState.NOT_FOUND, FAILED)));

            assertThat(watched()).isFalse();
        }

        @Test
        void should_not_warn_of_a_read_once_the_watch_ended() {
            givenFailedApproval(OLD);
            givenStatus(registrationDeletion(FederatedSubscriptionStatus.DeletionState.DONE));
            useCase.execute(report(failedItem(ProviderState.NOT_FOUND, FAILED)));

            var logs = logsDuring(() -> useCase.execute(report(failedItem(ProviderState.NOT_FOUND, FAILED))));

            assertThat(warnings(logs)).isEmpty();
        }

        @Test
        void should_keep_watching_while_the_registration_deletion_is_not_done() {
            givenFailedApproval(OLD);
            givenStatus(registrationDeletion(FederatedSubscriptionStatus.DeletionState.LISTED));

            useCase.execute(report(failedItem(ProviderState.NOT_FOUND, FAILED)));

            assertThat(watched()).isTrue();
            assertThat(statusCrudService.findBySubscriptionId(FAILED).orElseThrow().deletionState()).isEqualTo(
                FederatedSubscriptionStatus.DeletionState.LISTED
            );
        }

        @Test
        void should_end_the_watch_once_the_agent_skipped_the_registration_deletion_and_the_subscribe_is_over() {
            givenFailedApproval(OLD);
            givenStatus(
                registrationDeletion(FederatedSubscriptionStatus.DeletionState.LISTED).deletionAnswered(
                    FederatedSubscriptionStatus.DeletionOutcome.SKIPPED,
                    Date.from(EARLIER)
                )
            );

            useCase.execute(report(failedItem(ProviderState.NOT_FOUND, FAILED)));

            assertThat(watched()).isFalse();
        }

        @Test
        void should_keep_watching_while_the_agent_failed_the_registration_deletion() {
            givenFailedApproval(OLD);
            givenStatus(
                registrationDeletion(FederatedSubscriptionStatus.DeletionState.LISTED).deletionAnswered(
                    FederatedSubscriptionStatus.DeletionOutcome.FAILED,
                    Date.from(EARLIER)
                )
            );

            useCase.execute(report(failedItem(ProviderState.NOT_FOUND, FAILED)));

            assertThat(watched()).isTrue();
        }

        @Test
        void should_keep_watching_until_the_reply_bound_plus_the_margin_have_passed_even_when_nothing_is_left() {
            givenFailedApproval(NOW.minus(Duration.ofMinutes(14)));
            givenStatus(registrationDeletion(FederatedSubscriptionStatus.DeletionState.DONE));

            useCase.execute(report(failedItem(ProviderState.NOT_FOUND, FAILED)));

            assertThat(watched()).isTrue();
        }

        @Test
        void should_end_the_watch_after_the_configured_margin() {
            givenFailedApproval(NOW.minus(Duration.ofMinutes(7)));
            givenStatus(registrationDeletion(FederatedSubscriptionStatus.DeletionState.DONE));

            useCaseWith(new FederatedAccessPropertiesImpl(15, 5, 24, 1)).execute(report(failedItem(ProviderState.NOT_FOUND, FAILED)));

            assertThat(watched()).isFalse();
        }

        @Test
        void should_count_an_unreadable_subscribe_time_as_an_old_one() {
            givenMtlsSubscription(
                LeftoverFixtures.mtlsSubscription(
                    FAILED,
                    SubscriptionEntity.Status.REJECTED,
                    Map.of(FederatedSubscriptionMetadata.SUBSCRIBE_COMMAND_SENT_AT, "unreadable")
                )
            );
            givenStatus(registrationDeletion(FederatedSubscriptionStatus.DeletionState.DONE));

            useCase.execute(report(failedItem(ProviderState.NOT_FOUND, FAILED)));

            assertThat(watched()).isFalse();
        }

        @Test
        void should_record_the_integration_organization_when_the_subscribe_recorded_none() {
            givenMtlsSubscription(
                LeftoverFixtures.mtlsSubscription(
                    FAILED,
                    SubscriptionEntity.Status.REJECTED,
                    Map.of(FederatedSubscriptionMetadata.SUBSCRIBE_COMMAND_SENT_AT, String.valueOf(RECENT.toEpochMilli()))
                )
            );

            useCase.execute(report(failedItem(ProviderState.LIVE, FAILED)));

            assertThat(statusCrudService.findBySubscriptionId(FAILED).orElseThrow().organizationId()).isEqualTo("org-1");
        }

        @Test
        void should_keep_a_listed_deletion_of_the_access_request_still_read() {
            givenFailedApproval(RECENT);
            givenStatus(
                failedStatus()
                    .deletionAsked(FederatedSubscriptionStatus.DeletionKind.ACCESS_REQUEST, Date.from(EARLIER))
                    .deletionListed(Date.from(NOW.minusSeconds(30)))
            );

            useCase.execute(report(failedItem(ProviderState.LIVE, FAILED)));

            var status = statusCrudService.findBySubscriptionId(FAILED).orElseThrow();
            assertThat(status.deletionState()).isEqualTo(FederatedSubscriptionStatus.DeletionState.LISTED);
            assertThat(status.deletionListedAt()).isEqualTo(Date.from(NOW.minusSeconds(30)));
        }

        @Test
        void should_ask_again_the_deletion_of_an_access_request_read_after_it_was_deleted() {
            givenFailedApproval(OLD);
            givenStatus(
                failedStatus()
                    .deletionAsked(FederatedSubscriptionStatus.DeletionKind.ACCESS_REQUEST, Date.from(EARLIER))
                    .deletionAnswered(FederatedSubscriptionStatus.DeletionOutcome.DELETED, Date.from(EARLIER))
            );

            useCase.execute(report(failedItem(ProviderState.PENDING_APPROVAL, FAILED)));

            var status = statusCrudService.findBySubscriptionId(FAILED).orElseThrow();
            assertThat(status.deletionKind()).isEqualTo(FederatedSubscriptionStatus.DeletionKind.ACCESS_REQUEST);
            assertThat(status.deletionState()).isEqualTo(FederatedSubscriptionStatus.DeletionState.PENDING);
            assertThat(watched()).isTrue();
        }

        @Test
        void should_count_a_failed_read_and_keep_watching() {
            givenFailedApproval(OLD);

            useCase.execute(report(failedItem(ProviderState.READ_FAILED, FAILED)));

            assertThat(statusCrudService.findBySubscriptionId(FAILED).orElseThrow().consecutiveReadFailures()).isOne();
            assertThat(watched()).isTrue();
        }

        @Test
        void should_ignore_a_read_of_another_access_request() {
            givenFailedApproval(OLD);

            useCase.execute(report(failedItem(ProviderState.NOT_FOUND, "other")));

            assertThat(statusCrudService.findBySubscriptionId(FAILED)).isEmpty();
            assertThat(watched()).isTrue();
        }

        @Test
        void should_end_a_registration_deletion_the_agent_did_and_audit_it() {
            givenFailedApproval(RECENT);
            givenStatus(registrationDeletion(FederatedSubscriptionStatus.DeletionState.LISTED));

            useCase.execute(
                reportOutcomes(
                    new DeletionOutcome(
                        new ClosedByProviderAccessDomainService.Deletion(
                            FederatedSubscriptionStatus.DeletionKind.REGISTRATION,
                            LeftoverFixtures.MTLS_REGISTRATION_ID,
                            null,
                            "org-sent",
                            FAILED
                        ),
                        FederatedSubscriptionStatus.DeletionOutcome.DELETED
                    )
                )
            );

            assertThat(statusCrudService.findBySubscriptionId(FAILED).orElseThrow().deletionState()).isEqualTo(
                FederatedSubscriptionStatus.DeletionState.DONE
            );
            assertThat(auditCrudService.storage()).extracting(AuditEntity::getEvent).containsExactly("SUBSCRIPTION_ACCESS_DELETED");
        }

        @Test
        void should_apply_the_deletion_outcome_before_the_read_that_no_longer_finds_the_access_request() {
            givenFailedApproval(RECENT);
            givenStatus(
                failedStatus()
                    .deletionAsked(FederatedSubscriptionStatus.DeletionKind.ACCESS_REQUEST, Date.from(EARLIER))
                    .deletionListed(Date.from(EARLIER))
            );
            var deleted = new DeletionOutcome(
                new ClosedByProviderAccessDomainService.Deletion(LeftoverFixtures.MTLS_REGISTRATION_ID, FAILED, "org-sent", FAILED),
                FederatedSubscriptionStatus.DeletionOutcome.DELETED
            );

            useCase.execute(
                new Input(
                    INTEGRATION_ID,
                    ORGANIZATION_1,
                    List.of(failedItem(ProviderState.NOT_FOUND, FAILED)),
                    null,
                    null,
                    List.of(deleted),
                    0,
                    AGENT_USER
                )
            );

            assertThat(auditCrudService.storage()).extracting(AuditEntity::getEvent).containsExactly("SUBSCRIPTION_ACCESS_DELETED");
            var status = statusCrudService.findBySubscriptionId(FAILED).orElseThrow();
            assertThat(status.deletionKind()).isEqualTo(FederatedSubscriptionStatus.DeletionKind.REGISTRATION);
            assertThat(status.deletionState()).isEqualTo(FederatedSubscriptionStatus.DeletionState.PENDING);
        }

        @Test
        void should_keep_watching_while_a_pending_subscription_carries_the_registration() {
            givenFailedApproval(OLD);
            givenMtlsSubscription(
                LeftoverFixtures.mtlsSubscription(
                    "pending",
                    SubscriptionEntity.Status.PENDING,
                    Map.of("registrationId", LeftoverFixtures.MTLS_REGISTRATION_ID, "identityConfirmed", "true")
                )
            );

            useCase.execute(report(failedItem(ProviderState.NOT_FOUND, FAILED)));

            assertThat(watched()).isTrue();
            assertThat(statusCrudService.findBySubscriptionId(FAILED).orElseThrow().deletionKind()).isNull();
        }

        @Test
        void should_ask_the_deletion_of_the_registration_when_the_access_request_deletion_was_not_listed_yet() {
            givenFailedApproval(RECENT);
            givenStatus(failedStatus().deletionAsked(FederatedSubscriptionStatus.DeletionKind.ACCESS_REQUEST, Date.from(EARLIER)));

            useCase.execute(report(failedItem(ProviderState.NOT_FOUND, FAILED)));

            assertThat(statusCrudService.findBySubscriptionId(FAILED).orElseThrow().deletionKind()).isEqualTo(
                FederatedSubscriptionStatus.DeletionKind.REGISTRATION
            );
        }

        @Test
        void should_audit_the_deleted_access_request_when_its_outcome_comes_after_the_read_that_no_longer_finds_it() {
            givenFailedApproval(RECENT);
            givenStatus(
                failedStatus()
                    .deletionAsked(FederatedSubscriptionStatus.DeletionKind.ACCESS_REQUEST, Date.from(EARLIER))
                    .deletionListed(Date.from(EARLIER))
            );

            useCase.execute(report(failedItem(ProviderState.NOT_FOUND, FAILED)));
            useCase.execute(
                reportOutcomes(
                    new DeletionOutcome(
                        new ClosedByProviderAccessDomainService.Deletion(LeftoverFixtures.MTLS_REGISTRATION_ID, FAILED, "org-sent", FAILED),
                        FederatedSubscriptionStatus.DeletionOutcome.DELETED
                    )
                )
            );
            useCase.execute(report(failedItem(ProviderState.NOT_FOUND, FAILED)));

            assertThat(auditCrudService.storage()).extracting(AuditEntity::getEvent).containsExactly("SUBSCRIPTION_ACCESS_DELETED");
            var status = statusCrudService.findBySubscriptionId(FAILED).orElseThrow();
            assertThat(status.deletionKind()).isEqualTo(FederatedSubscriptionStatus.DeletionKind.REGISTRATION);
            assertThat(status.deletionState()).isEqualTo(FederatedSubscriptionStatus.DeletionState.PENDING);
        }

        @Test
        void should_audit_the_message_vpns_of_the_deletion_warning_of_a_failed_approval_access_request_deleted() {
            givenFailedApproval(RECENT);
            givenStatus(
                failedStatus()
                    .deletionAsked(FederatedSubscriptionStatus.DeletionKind.ACCESS_REQUEST, Date.from(EARLIER))
                    .deletionListed(Date.from(EARLIER))
            );
            givenDeletionWarningOn("vpn-a");

            useCase.execute(
                reportOutcomes(
                    new DeletionOutcome(
                        new ClosedByProviderAccessDomainService.Deletion(LeftoverFixtures.MTLS_REGISTRATION_ID, FAILED, "org-sent", FAILED),
                        FederatedSubscriptionStatus.DeletionOutcome.DELETED
                    )
                )
            );

            assertThat(auditCrudService.storage())
                .singleElement()
                .satisfies(audit -> assertThat(audit.getPatch()).contains("/deletionWarning").contains("vpn-a").contains(FAILED));
        }

        @Test
        void should_audit_the_message_vpns_of_the_deletion_warning_of_a_registration_deleted() {
            givenFailedApproval(RECENT);
            givenStatus(registrationDeletion(FederatedSubscriptionStatus.DeletionState.LISTED));
            givenDeletionWarningOn("vpn-a");

            useCase.execute(
                reportOutcomes(
                    new DeletionOutcome(
                        new ClosedByProviderAccessDomainService.Deletion(
                            FederatedSubscriptionStatus.DeletionKind.REGISTRATION,
                            LeftoverFixtures.MTLS_REGISTRATION_ID,
                            null,
                            "org-sent",
                            FAILED
                        ),
                        FederatedSubscriptionStatus.DeletionOutcome.DELETED
                    )
                )
            );

            assertThat(auditCrudService.storage())
                .singleElement()
                .satisfies(audit -> assertThat(audit.getPatch()).contains("/deletionWarning").contains("vpn-a").contains("REGISTRATION"));
        }

        @Test
        void should_audit_no_deletion_warning_when_the_deletion_warns_on_nothing() {
            givenFailedApproval(RECENT);
            givenStatus(registrationDeletion(FederatedSubscriptionStatus.DeletionState.LISTED));
            var deletionWarnings = mock(DeletionWarningDomainService.class);
            when(deletionWarnings.of(any(SubscriptionEntity.class))).thenReturn(DeletionWarning.NONE);
            closedByProviderAccessDomainService.setDeletionWarningDomainService(deletionWarnings);

            useCase.execute(
                reportOutcomes(
                    new DeletionOutcome(
                        new ClosedByProviderAccessDomainService.Deletion(
                            FederatedSubscriptionStatus.DeletionKind.REGISTRATION,
                            LeftoverFixtures.MTLS_REGISTRATION_ID,
                            null,
                            "org-sent",
                            FAILED
                        ),
                        FederatedSubscriptionStatus.DeletionOutcome.DELETED
                    )
                )
            );

            assertThat(auditCrudService.storage())
                .singleElement()
                .satisfies(audit -> assertThat(audit.getPatch()).doesNotContain("deletionWarning").contains("REGISTRATION"));
        }

        private void givenDeletionWarningOn(String messageVpn) {
            var deletionWarnings = mock(DeletionWarningDomainService.class);
            when(deletionWarnings.of(any(SubscriptionEntity.class))).thenReturn(new DeletionWarning(List.of(messageVpn), true));
            closedByProviderAccessDomainService.setDeletionWarningDomainService(deletionWarnings);
        }

        private void givenFailedApproval(Instant sentAt) {
            var subscriptions = new ArrayList<>(subscriptionCrudService.storage());
            subscriptions.add(LeftoverFixtures.failedApproval(FAILED, sentAt));
            subscriptionCrudService.initWith(subscriptions);
        }

        private void givenActiveMtlsSubscription() {
            givenMtlsSubscription(LeftoverFixtures.mtlsSubscription("active", SubscriptionEntity.Status.ACCEPTED, Map.of()));
        }

        private void givenClosedSubscriptionInGraviteeOnly() {
            var closed = LeftoverFixtures.closedMtls("closed", EARLIER);
            var metadata = new HashMap<>(closed.getMetadata());
            metadata.put(FederatedSubscriptionMetadata.CLOSED_IN_GRAVITEE_ONLY, "true");
            givenMtlsSubscription(closed.toBuilder().metadata(metadata).build());
        }

        private void givenMtlsSubscription(SubscriptionEntity subscription) {
            var subscriptions = new ArrayList<>(subscriptionCrudService.storage());
            subscriptions.add(subscription);
            subscriptionCrudService.initWith(subscriptions);
        }

        private boolean watched() {
            return FederatedSubscriptionMetadata.has(
                subscriptionCrudService.get(FAILED),
                FederatedSubscriptionMetadata.SUBSCRIBE_COMMAND_SENT_AT
            );
        }

        private List<ClosedByProviderAccessDomainService.Deletion> listedDeletions() {
            var leftovers = LeftoverFixtures.leftoverAccessDomainService(
                apiCrudService,
                subscriptionCrudService,
                planCrudService,
                statusCrudService,
                new FederatedAccessPropertiesImpl(15, 5, 24, 10)
            );
            return new ListAccessDeletionsUseCase(statusCrudService, subscriptionCrudService, integrationCrudService, leftovers)
                .execute(new ListAccessDeletionsUseCase.Input(INTEGRATION_ID))
                .deletions();
        }

        private Item failedItem(ProviderState state, String accessRequestId) {
            return new Item(FAILED, LeftoverFixtures.MTLS_REGISTRATION_ID, accessRequestId, state, null);
        }

        private void givenAcceptedHolder() {
            givenMtlsSubscription(
                LeftoverFixtures.mtlsSubscription(
                    "holder",
                    SubscriptionEntity.Status.ACCEPTED,
                    Map.of("registrationId", LeftoverFixtures.MTLS_REGISTRATION_ID, "identityConfirmed", "true")
                )
            );
        }

        private FederatedSubscriptionStatus failedStatus() {
            return FederatedSubscriptionStatus.builder()
                .subscriptionId(FAILED)
                .integrationId(INTEGRATION_ID)
                .environmentId(ENVIRONMENT_ID)
                .apiId("api-1")
                .organizationId("org-sent")
                .status(FederatedSubscriptionStatus.Status.NOT_FOUND)
                .build();
        }

        private FederatedSubscriptionStatus registrationDeletion(FederatedSubscriptionStatus.DeletionState state) {
            return failedStatus()
                .deletionAsked(FederatedSubscriptionStatus.DeletionKind.REGISTRATION, Date.from(EARLIER))
                .toBuilder()
                .deletionState(state)
                .build();
        }

        private Input reportOutcomes(DeletionOutcome... outcomes) {
            return new Input(INTEGRATION_ID, ORGANIZATION_1, List.of(), null, null, Arrays.asList(outcomes), 0, AGENT_USER);
        }
    }

    @Nested
    class Scale {

        private static final int WATCHED = 3_000;
        private static final Duration SYNC_INTERVAL = Duration.ofMinutes(5);
        /** One read and report round trip: a full pass over the watched items fits one interval. */
        private static final Duration PER_ITEM = Duration.ofMillis(100);

        /**
         * A fake agent that reads like the status sync: never reported first, then least recently reported, one item per report.
         * Solace revokes the access read last in the first sync, the worst case: it is closed before two intervals pass.
         */
        @Test
        void should_close_a_revoked_access_within_two_sync_intervals_among_3000_watched() {
            var subscriptions = new ArrayList<SubscriptionEntity>();
            for (int i = 0; i < WATCHED; i++) {
                subscriptions.add(confirmed("subscription-%04d".formatted(i), "api-1", "access-request-%04d".formatted(i)));
            }
            subscriptionCrudService.initWith(subscriptions);
            var lastReported = new HashMap<String, Instant>();
            var clock = new AtomicReference<>(NOW);
            String revoked = null;
            Instant revokedAt = null;
            Instant closedAt = null;

            for (int sync = 0; sync < 3 && closedAt == null; sync++) {
                clock.set(NOW.plus(SYNC_INTERVAL.multipliedBy(sync)));
                var order = subscriptions
                    .stream()
                    .map(SubscriptionEntity::getId)
                    .sorted(
                        Comparator.comparing((String id) -> lastReported.getOrDefault(id, Instant.MIN)).thenComparing(
                            Comparator.naturalOrder()
                        )
                    )
                    .toList();
                for (var id : order) {
                    clock.set(clock.get().plus(PER_ITEM));
                    TimeProvider.overrideClock(Clock.fixed(clock.get(), ZoneId.of("UTC")));
                    var read = id.equals(revoked) ? ProviderState.REVOKED : ProviderState.LIVE;
                    useCase.execute(report(new Item(id, REGISTRATION_ID, "access-request-" + id.substring(13), read, null)));
                    lastReported.put(id, clock.get());
                    if (id.equals(revoked) && subscriptionCrudService.get(id).getStatus() == SubscriptionEntity.Status.CLOSED) {
                        closedAt = clock.get();
                        break;
                    }
                }
                if (sync == 0) {
                    revoked = order.getLast();
                    revokedAt = clock.get();
                }
            }

            assertThat(closedAt).isNotNull();
            assertThat(Duration.between(revokedAt, closedAt)).isLessThanOrEqualTo(SYNC_INTERVAL);
            assertThat(subscriptionCrudService.get(revoked).getReasonMessage()).isEqualTo("Revoked in Solace");
        }
    }

    @Nested
    class SelfHostedDeclarations {

        private static final IntegrationAgentState.SelfHostedDeclaration DECLARED = new IntegrationAgentState.SelfHostedDeclaration(
            "ms-1",
            "admin-1",
            EARLIER,
            "accepted",
            null
        );
        private static final IntegrationAgentState.Broker UNRESOLVED = new IntegrationAgentState.Broker(
            "ms-1",
            null,
            null,
            null,
            null,
            null,
            null
        );

        @BeforeEach
        void setUp() {
            roleQueryService.resetSystemRoles(AGENT_USER.organizationId());
            membershipQueryService.initWith(
                List.of(
                    Membership.builder()
                        .id("membership-1")
                        .memberId("admin-1")
                        .memberType(Membership.Type.USER)
                        .referenceType(Membership.ReferenceType.ENVIRONMENT)
                        .referenceId(ENVIRONMENT_ID)
                        .roleId(RoleFixtures.anEnvironmentAdminRole(AGENT_USER.organizationId()).getId())
                        .build()
                )
            );
            userCrudService.initWith(List.of(BaseUserEntity.builder().id("admin-1").email("admin-1@gio.test").build()));
        }

        @AfterEach
        void tearDown() {
            Stream.of(roleQueryService, membershipQueryService, userCrudService).forEach(InMemoryAlternative::reset);
        }

        @Test
        void should_drop_a_declaration_once_its_broker_resolves_audit_it_and_notify_the_environment_admins() {
            givenIntegration(CONNECTED.withSelfHostedDeclaration(DECLARED));

            useCase.execute(brokersReport(BROKER));

            assertThat(agentState().selfHostedDeclarations()).containsExactly(
                new IntegrationAgentState.SelfHostedDeclaration("ms-1", "admin-1", EARLIER, "accepted", NOW)
            );
            assertThat(auditCrudService.storage()).extracting(AuditEntity::getEvent).containsExactly("SELF_HOSTED_BROKER_DROPPED");
            assertThat(notificationService.getPortalRecipients()).containsExactly(
                new TriggerNotificationDomainServiceInMemory.PortalNotification(
                    Recipient.portalUser("admin-1"),
                    new SelfHostedBrokerDroppedHookContext(INTEGRATION_ID, "ms-1")
                ),
                new TriggerNotificationDomainServiceInMemory.PortalNotification(
                    Recipient.email("admin-1@gio.test"),
                    new SelfHostedBrokerDroppedHookContext(INTEGRATION_ID, "ms-1")
                )
            );
        }

        @Test
        void should_keep_a_declaration_while_its_broker_does_not_resolve() {
            givenIntegration(CONNECTED.withSelfHostedDeclaration(DECLARED));

            useCase.execute(brokersReport(UNRESOLVED));

            assertThat(agentState().selfHostedDeclarations()).containsExactly(DECLARED);
            assertThat(auditCrudService.storage()).isEmpty();
            assertThat(notificationService.getPortalNotifications()).isEmpty();
        }

        @Test
        void should_not_drop_a_dropped_declaration_again() {
            var dropped = new IntegrationAgentState.SelfHostedDeclaration("ms-1", "admin-1", EARLIER, "accepted", EARLIER);
            givenIntegration(CONNECTED.withSelfHostedDeclaration(dropped));

            useCase.execute(brokersReport(BROKER));

            assertThat(agentState().selfHostedDeclarations()).containsExactly(dropped);
            assertThat(auditCrudService.storage()).isEmpty();
            assertThat(notificationService.getPortalNotifications()).isEmpty();
        }

        @Test
        void should_still_audit_the_drop_and_apply_the_report_when_the_admins_cannot_be_read() {
            givenIntegration(CONNECTED.withSelfHostedDeclaration(DECLARED));
            var failingRoles = new RoleQueryServiceInMemory() {
                @Override
                public Optional<Role> findByScopeAndName(Role.Scope scope, String name, String organizationId) {
                    throw new IllegalStateException("roles unavailable");
                }
            };
            var properties = new FederatedAccessPropertiesImpl(15, 5, 24, 10);
            var reading = new HandleStatusReportUseCase(
                integrationCrudService,
                subscriptionCrudService,
                apiCrudService,
                statusCrudService,
                closeSubscriptionDomainService(),
                notificationService,
                closedByProviderAccessDomainService,
                properties,
                certificateOnlyAccessNotification(),
                LeftoverFixtures.leftoverAccessDomainService(
                    apiCrudService,
                    subscriptionCrudService,
                    planCrudService,
                    statusCrudService,
                    properties
                ),
                new SelfHostedDeclarationDropDomainService(
                    auditDomainService,
                    notificationService,
                    failingRoles,
                    membershipQueryService,
                    userCrudService
                )
            );

            var output = reading.execute(
                new Input(
                    INTEGRATION_ID,
                    ORGANIZATION_1,
                    List.of(item(SUBSCRIPTION_ID, ProviderState.LIVE, null)),
                    Map.of("product-1", List.of(BROKER)),
                    null,
                    null,
                    0,
                    AGENT_USER
                )
            );

            assertThat(output.refusal()).isNull();
            assertThat(agentState().selfHostedDeclaration("ms-1")).hasValueSatisfying(declaration ->
                assertThat(declaration.droppedAt()).isEqualTo(NOW)
            );
            assertThat(auditCrudService.storage()).extracting(AuditEntity::getEvent).contains("SELF_HOSTED_BROKER_DROPPED");
            assertThat(statusCrudService.storage())
                .extracting(FederatedSubscriptionStatus::subscriptionId)
                .containsExactly(SUBSCRIPTION_ID);
            assertThat(notificationService.getPortalRecipients()).isEmpty();
        }

        private static Input brokersReport(IntegrationAgentState.Broker broker) {
            return new Input(INTEGRATION_ID, ORGANIZATION_1, List.of(), Map.of("product-1", List.of(broker)), null, null, 0, AGENT_USER);
        }
    }

    @Nested
    class AgentState {

        @Test
        void should_notify_the_api_owners_when_a_product_enters_a_held_state() {
            var definition = fixtures.definition.PlanFixtures.aFederatedPlan()
                .toBuilder()
                .stableId("product-1")
                .security(PlanSecurity.builder().type("mtls").build())
                .build();
            planCrudService.initWith(
                List.of(
                    PlanFixtures.aFederatedPlan()
                        .toBuilder()
                        .apiId("api-1")
                        .referenceId("api-1")
                        .federatedPlanDefinition(definition)
                        .build()
                )
            );
            var enabled = new IntegrationAgentState.Broker("ms-1", "cs-1", "EXISTS", "ENABLED", "REACHABLE", null, null);
            var report = new Input(
                INTEGRATION_ID,
                ORGANIZATION_1,
                List.of(),
                Map.of("product-1", List.of(enabled)),
                null,
                null,
                0,
                AGENT_USER
            );

            useCase.execute(report);
            useCase.execute(report);

            assertThat(notificationService.getPrimaryOwnerNotifications())
                .hasSize(1)
                .first()
                .isInstanceOf(CertificateOnlyAccessHeldApiHookContext.class)
                .extracting(ApiHookContext::getReferenceId)
                .isEqualTo("api-1");
        }

        @Test
        void should_record_brokers_and_plan_settings() {
            var setting = new ProductPlanSetting(List.of(IntegrationApi.PlanType.MTLS), ProductPlanSetting.Source.ATTRIBUTE);

            useCase.execute(
                new Input(
                    INTEGRATION_ID,
                    ORGANIZATION_1,
                    List.of(),
                    Map.of("product-1", List.of(BROKER)),
                    Map.of("product-1", setting),
                    null,
                    0,
                    AGENT_USER
                )
            );

            assertThat(agentState().brokers()).containsOnlyKeys("product-1");
            assertThat(agentState().productPlanSettings()).containsEntry("product-1", setting);
            assertThat(agentState().recordedOrganizationId()).isEqualTo("org-1");
            assertThat(agentState().capabilities()).isEqualTo(CONNECTED.capabilities());
        }

        @Test
        void should_store_a_broker_with_a_too_long_id_unresolved_and_skip_a_product_or_setting_with_one() {
            var tooLong = "p".repeat(129);
            var setting = new ProductPlanSetting(List.of(IntegrationApi.PlanType.MTLS), ProductPlanSetting.Source.ATTRIBUTE);
            var valid = new IntegrationAgentState.Broker("m".repeat(128), null, "EXISTS", null, null, null, null);
            var brokers = Map.of(
                tooLong,
                List.of(BROKER),
                "product-1",
                List.of(new IntegrationAgentState.Broker(tooLong, "cs-1", "EXISTS", null, null, null, null)),
                "product-2",
                List.of(new IntegrationAgentState.Broker("ms-2", tooLong, "EXISTS", null, null, null, null)),
                "product-3",
                List.of(valid, new IntegrationAgentState.Broker("ms-3", tooLong, "EXISTS", null, null, null, null))
            );

            useCase.execute(
                new Input(
                    INTEGRATION_ID,
                    ORGANIZATION_1,
                    List.of(),
                    brokers,
                    Map.of(tooLong, setting, "product-1", setting),
                    null,
                    0,
                    AGENT_USER
                )
            );

            // An unresolved broker starts its certificate-only issue at this report
            var unresolved = new IntegrationAgentState.Broker(null, null, null, null, null, NOW, null);
            assertThat(agentState().brokers()).containsOnly(
                entry("product-1", List.of(unresolved)),
                entry("product-2", List.of(unresolved)),
                entry(
                    "product-3",
                    List.of(new IntegrationAgentState.Broker("m".repeat(128), null, "EXISTS", null, null, NOW, null), unresolved)
                )
            );
            assertThat(agentState().productPlanSettings()).containsOnlyKeys("product-1");
        }

        @ParameterizedTest
        @ValueSource(strings = { "vpn-\u0007a", "vpn-a\nnext line", "vpn-\u202Ea", "vpn-a\u2028b", "vpn-a\u2029b" })
        void should_store_a_message_vpn_name_with_control_characters_blank_and_keep_the_broker(String msgVpnName) {
            useCase.execute(new Input(INTEGRATION_ID, ORGANIZATION_1, List.of(), brokerNamed(msgVpnName), null, null, 0, AGENT_USER));

            assertThat(agentState().brokersOf("product-1"))
                .extracting(IntegrationAgentState.Broker::messagingServiceId, IntegrationAgentState.Broker::msgVpnName)
                .containsExactly(tuple("ms-1", ""));
        }

        @ParameterizedTest
        @ValueSource(strings = { "ms-\u0007a", "ms-a\nnext line", "ms-\u202Ea", "ms-a\u2028b", "ms-a\u2029b" })
        void should_store_a_broker_with_control_characters_in_a_service_id_unresolved(String serviceId) {
            var brokers = Map.of(
                "product-1",
                List.of(new IntegrationAgentState.Broker(serviceId, "cs-1", "EXISTS", null, null, null, null)),
                "product-2",
                List.of(new IntegrationAgentState.Broker("ms-2", serviceId, "EXISTS", null, null, null, null))
            );

            useCase.execute(new Input(INTEGRATION_ID, ORGANIZATION_1, List.of(), brokers, null, null, 0, AGENT_USER));

            var unresolved = new IntegrationAgentState.Broker(null, null, null, null, null, NOW, null);
            assertThat(agentState().brokers()).containsOnly(
                entry("product-1", List.of(unresolved)),
                entry("product-2", List.of(unresolved))
            );
        }

        @Test
        void should_hold_a_confirmed_product_that_lost_a_broker_to_validation() {
            var tooLong = "m".repeat(129);
            var confirmed = new IntegrationAgentState.Broker("ms-1", "cs-1", "EXISTS", "DISABLED", null, null, null);
            var brokers = Map.of(
                "product-1",
                List.of(confirmed, new IntegrationAgentState.Broker(tooLong, "cs-2", "EXISTS", "DISABLED", null, null, null))
            );

            useCase.execute(new Input(INTEGRATION_ID, ORGANIZATION_1, List.of(), brokers, null, null, 0, AGENT_USER));

            assertThat(CertificateOnlyAccess.of("product-1", agentState().brokersOf("product-1")).confirmed()).isFalse();
        }

        @Test
        void should_hold_a_product_reported_with_a_null_broker_list() {
            var brokers = new HashMap<String, List<IntegrationAgentState.Broker>>();
            brokers.put("product-1", null);

            useCase.execute(new Input(INTEGRATION_ID, ORGANIZATION_1, List.of(), brokers, null, null, 0, AGENT_USER));

            assertThat(agentState().brokers()).containsOnly(entry("product-1", List.of()));
        }

        @Test
        void should_store_a_rejected_message_vpn_name_blank_instead_of_keeping_the_last_one() {
            useCase.execute(new Input(INTEGRATION_ID, ORGANIZATION_1, List.of(), brokerNamed("vpn-a"), null, null, 0, AGENT_USER));
            useCase.execute(new Input(INTEGRATION_ID, ORGANIZATION_1, List.of(), brokerNamed("vpn-\u0007b"), null, null, 0, AGENT_USER));

            assertThat(agentState().brokersOf("product-1")).extracting(IntegrationAgentState.Broker::msgVpnName).containsExactly("");
        }

        @Test
        void should_store_a_too_long_message_vpn_name_blank_and_keep_the_broker() {
            useCase.execute(new Input(INTEGRATION_ID, ORGANIZATION_1, List.of(), brokerNamed("v".repeat(129)), null, null, 0, AGENT_USER));

            assertThat(agentState().brokersOf("product-1"))
                .extracting(IntegrationAgentState.Broker::messagingServiceId, IntegrationAgentState.Broker::msgVpnName)
                .containsExactly(tuple("ms-1", ""));
        }

        @Test
        void should_keep_the_basic_authentication_read_of_a_broker_whose_message_vpn_name_is_rejected() {
            var readAt = Instant.parse("2026-12-23T10:00:00Z");
            var tooLong = "v".repeat(129);
            var broker = new IntegrationAgentState.Broker("ms-1", "cs-1", "EXISTS", "ENABLED", null, null, tooLong, "BROKER", readAt);

            useCase.execute(
                new Input(INTEGRATION_ID, ORGANIZATION_1, List.of(), Map.of("product-1", List.of(broker)), null, null, 0, AGENT_USER)
            );

            assertThat(agentState().brokersOf("product-1"))
                .extracting(IntegrationAgentState.Broker::basicAuthSource, IntegrationAgentState.Broker::basicAuthReadAt)
                .containsExactly(tuple("BROKER", readAt));
        }

        @Test
        void should_store_a_valid_message_vpn_name() {
            var longest = "v".repeat(128);

            useCase.execute(new Input(INTEGRATION_ID, ORGANIZATION_1, List.of(), brokerNamed(longest), null, null, 0, AGENT_USER));

            assertThat(agentState().brokersOf("product-1")).extracting(IntegrationAgentState.Broker::msgVpnName).containsExactly(longest);
        }

        private static Map<String, List<IntegrationAgentState.Broker>> brokerNamed(String msgVpnName) {
            return Map.of(
                "product-1",
                List.of(new IntegrationAgentState.Broker("ms-1", "cs-1", "EXISTS", "ENABLED", null, null, msgVpnName))
            );
        }

        @Test
        void should_keep_the_organization_when_the_report_carries_no_read() {
            useCase.execute(new Input(INTEGRATION_ID, null, List.of(), null, null, null, 0, AGENT_USER));

            assertThat(agentState()).isEqualTo(CONNECTED);
        }
    }

    private void givenIntegration(IntegrationAgentState state) {
        integrationCrudService.initWith(List.of(IntegrationFixture.anApiIntegration().withAgentState(state)));
    }

    private void givenStatus(FederatedSubscriptionStatus status) {
        statusCrudService.initWith(List.of(status));
    }

    private IntegrationAgentState agentState() {
        return integrationCrudService.findApiIntegrationById(INTEGRATION_ID).orElseThrow().agentState();
    }

    private static FederatedSubscriptionStatus stored(FederatedSubscriptionStatus.Status status) {
        return new FederatedSubscriptionStatus(
            SUBSCRIPTION_ID,
            INTEGRATION_ID,
            ENVIRONMENT_ID,
            "api-1",
            "org-1",
            null,
            status,
            null,
            Date.from(EARLIER),
            Date.from(EARLIER),
            null,
            0,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            Date.from(EARLIER)
        );
    }

    private List<FederatedSubscriptionAccessIssueApiHookContext> accessIssues() {
        return notificationService
            .getPrimaryOwnerNotifications()
            .stream()
            .filter(FederatedSubscriptionAccessIssueApiHookContext.class::isInstance)
            .map(FederatedSubscriptionAccessIssueApiHookContext.class::cast)
            .toList();
    }

    private static List<ILoggingEvent> logsDuring(Runnable action) {
        var appender = new ListAppender<ILoggingEvent>();
        appender.start();
        var logger = (Logger) LoggerFactory.getLogger(HandleStatusReportUseCase.class);
        var level = logger.getLevel();
        logger.setLevel(Level.DEBUG);
        logger.addAppender(appender);
        try {
            action.run();
        } finally {
            logger.detachAppender(appender);
            logger.setLevel(level);
        }
        return appender.list;
    }

    private static List<String> warnings(List<ILoggingEvent> logs) {
        return logs
            .stream()
            .filter(event -> event.getLevel() == Level.WARN)
            .map(ILoggingEvent::getFormattedMessage)
            .toList();
    }

    private static Input report(Item... items) {
        return report(Arrays.asList(items));
    }

    private static Input report(List<Item> items) {
        return new Input(INTEGRATION_ID, ORGANIZATION_1, items, null, null, null, 0, AGENT_USER);
    }

    private static List<DeletionOutcome> outcomes(int count) {
        return Collections.nCopies(count, new DeletionOutcome(null, null));
    }

    private static Item item(String subscriptionId, ProviderState state, String message) {
        return new Item(subscriptionId, REGISTRATION_ID, ACCESS_REQUEST_ID, state, message);
    }

    static io.gravitee.apim.core.api.model.Api federatedApi(String id, String integrationId, String environmentId) {
        return ApiFixtures.aFederatedApi()
            .toBuilder()
            .id(id)
            .environmentId(environmentId)
            .originContext(new OriginContext.Integration(integrationId))
            .build();
    }

    static SubscriptionEntity confirmed(String id, String apiId, String accessRequestId) {
        var metadata = new HashMap<String, String>();
        metadata.put("registrationId", REGISTRATION_ID);
        metadata.put("identityConfirmed", "true");
        if (accessRequestId != null) {
            metadata.put("accessRequestId", accessRequestId);
        }
        return SubscriptionFixtures.aSubscription()
            .toBuilder()
            .id(id)
            .apiId(apiId)
            .referenceId(apiId)
            .environmentId(ENVIRONMENT_ID)
            .metadata(metadata)
            .build();
    }
}
