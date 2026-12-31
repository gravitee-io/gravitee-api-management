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
import static io.gravitee.apim.core.subscription.model.SubscriptionEntity.Status.ACCEPTED;
import static io.gravitee.apim.core.subscription.model.SubscriptionEntity.Status.CLOSED;
import static io.gravitee.apim.core.subscription.model.SubscriptionEntity.Status.PAUSED;
import static io.gravitee.apim.core.subscription.model.SubscriptionEntity.Status.PENDING;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import fixtures.ApplicationModelFixtures;
import fixtures.core.model.ApiFixtures;
import fixtures.core.model.AuditInfoFixtures;
import fixtures.core.model.IntegrationFixture;
import fixtures.core.model.SubscriptionFixtures;
import inmemory.ApiCrudServiceInMemory;
import inmemory.ApiKeyCrudServiceInMemory;
import inmemory.ApiKeyQueryServiceInMemory;
import inmemory.ApplicationCrudServiceInMemory;
import inmemory.AuditCrudServiceInMemory;
import inmemory.FederatedSubscriptionStatusCrudServiceInMemory;
import inmemory.GroupQueryServiceInMemory;
import inmemory.IntegrationAgentInMemory;
import inmemory.IntegrationCrudServiceInMemory;
import inmemory.MembershipQueryServiceInMemory;
import inmemory.RoleQueryServiceInMemory;
import inmemory.SubscriptionCrudServiceInMemory;
import inmemory.TriggerNotificationDomainServiceInMemory;
import inmemory.UserCrudServiceInMemory;
import io.gravitee.apim.core.api.model.Api;
import io.gravitee.apim.core.api_key.domain_service.RevokeApiKeyDomainService;
import io.gravitee.apim.core.audit.domain_service.AuditDomainService;
import io.gravitee.apim.core.audit.model.AuditEntity;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.exception.ValidationDomainException;
import io.gravitee.apim.core.federated_subscription_status.domain_service.ClosedByProviderAccessDomainService;
import io.gravitee.apim.core.federated_subscription_status.domain_service.DeletionWarningDomainService;
import io.gravitee.apim.core.federated_subscription_status.model.FederatedSubscriptionStatus;
import io.gravitee.apim.core.integration.exception.IntegrationSubscriptionException;
import io.gravitee.apim.core.integration.model.IntegrationAgentState;
import io.gravitee.apim.core.integration.service_provider.IntegrationAgent;
import io.gravitee.apim.core.membership.domain_service.ApplicationPrimaryOwnerDomainService;
import io.gravitee.apim.core.subscription.exception.FederatedCloseRefusedException;
import io.gravitee.apim.core.subscription.model.DeletionWarning;
import io.gravitee.apim.core.subscription.model.FederatedAccessRequest;
import io.gravitee.apim.core.subscription.model.SubscriptionEntity;
import io.gravitee.apim.core.subscription.model.SubscriptionReferenceType;
import io.gravitee.apim.core.subscription.service_provider.FederatedSubscribeLeftoverWatch;
import io.gravitee.apim.core.user.model.BaseUserEntity;
import io.gravitee.apim.infra.json.jackson.JacksonJsonDiffProcessor;
import io.gravitee.definition.model.federation.FederatedApi;
import io.gravitee.rest.api.model.PrimaryOwnerEntity;
import io.gravitee.rest.api.service.common.UuidString;
import io.reactivex.rxjava3.core.Completable;
import io.reactivex.rxjava3.core.Single;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class FederatedSubscriptionsClosureDomainServiceTest {

    private static final String ORGANIZATION_ID = "organization-id";
    private static final String USER_ID = "user-id";
    private static final AuditInfo AUDIT_INFO = AuditInfoFixtures.anAuditInfo(ORGANIZATION_ID, "environment-id", USER_ID);
    private static final String APPLICATION_ID = "application-id";
    private static final String INTEGRATION_ID = "integration-id";
    private static final String PROXY_API_ID = "proxy-api";
    private static final String APPROVAL_IN_FLIGHT = "an approval sending its CN is in flight";

    private final SubscriptionCrudServiceInMemory subscriptionCrudService = new SubscriptionCrudServiceInMemory();
    private final Set<String> failingAuditEvents = new HashSet<>();
    private final AuditCrudServiceInMemory auditCrudService = new AuditCrudServiceInMemory() {
        @Override
        public void create(AuditEntity auditEntity) {
            if (failingAuditEvents.remove(auditEntity.getEvent())) {
                throw new IllegalStateException("audit store unavailable");
            }
            super.create(auditEntity);
        }
    };
    private final TriggerNotificationDomainServiceInMemory triggerNotificationService = new TriggerNotificationDomainServiceInMemory();
    private final ApplicationCrudServiceInMemory applicationCrudService = new ApplicationCrudServiceInMemory();
    private int apiReads;
    private final ApiCrudServiceInMemory apiCrudService = new ApiCrudServiceInMemory() {
        @Override
        public Optional<Api> findById(String id) {
            apiReads++;
            return super.findById(id);
        }
    };
    private final ApiKeyCrudServiceInMemory apiKeyCrudService = new ApiKeyCrudServiceInMemory();
    private Runnable onUnsubscribe = () -> {};
    private int agentStatusReads;
    private final IntegrationAgentInMemory integrationAgent = new IntegrationAgentInMemory() {
        @Override
        public Single<Status> getAgentStatusFor(String integrationId) {
            agentStatusReads++;
            return super.getAgentStatusFor(integrationId);
        }

        @Override
        public Completable unsubscribe(String integrationId, FederatedApi api, SubscriptionEntity subscription) {
            onUnsubscribe.run();
            return super.unsubscribe(integrationId, api, subscription);
        }
    };
    private final IntegrationCrudServiceInMemory integrationCrudService = new IntegrationCrudServiceInMemory();
    private final MembershipQueryServiceInMemory membershipQueryService = new MembershipQueryServiceInMemory();
    private final RoleQueryServiceInMemory roleQueryService = new RoleQueryServiceInMemory();
    private final List<SubscriptionEntity> watchEnded = new ArrayList<>();
    private final Set<String> failingWatchEnds = new HashSet<>();
    private final List<SubscriptionEntity> watchedClosedInGraviteeOnly = new ArrayList<>();
    private final List<String> notFoundInSolace = new ArrayList<>();
    private final Set<String> approvalsInFlight = new HashSet<>();
    private Api federatedApi;
    private FederatedSubscriptionsClosureDomainService service;
    private CloseSubscriptionDomainService closeSubscriptionDomainService;
    private ClosedByProviderAccessDomainService closedByProviderAccessDomainService;

    private final FederatedSubscriptionStatusCrudServiceInMemory statusCrudService = new FederatedSubscriptionStatusCrudServiceInMemory();

    @BeforeEach
    void setUp() {
        UuidString.overrideGenerator(() -> "audit-id");
        var userCrudService = new UserCrudServiceInMemory();
        var auditDomainService = new AuditDomainService(auditCrudService, userCrudService, new JacksonJsonDiffProcessor());
        var applicationPrimaryOwnerDomainService = new ApplicationPrimaryOwnerDomainService(
            new GroupQueryServiceInMemory(),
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
        rejectSubscriptionDomainService.setFederatedMtlsWithdrawalDomainService(
            new FederatedMtlsWithdrawalDomainService() {
                @Override
                public Optional<String> withdrawalRefusal(SubscriptionEntity pending) {
                    return approvalsInFlight.contains(pending.getId()) || approvalsInFlight.contains(pending.getFederatedMtlsCommonName())
                        ? Optional.of(APPROVAL_IN_FLIGHT)
                        : Optional.empty();
                }

                @Override
                public SubscriptionEntity afterWithdrawal(SubscriptionEntity rejected) {
                    return rejected;
                }

                @Override
                public void endHold(SubscriptionEntity subscription) {}
            }
        );
        closeSubscriptionDomainService = new CloseSubscriptionDomainService(
            subscriptionCrudService,
            applicationCrudService,
            auditDomainService,
            triggerNotificationService,
            rejectSubscriptionDomainService,
            new RevokeApiKeyDomainService(
                apiKeyCrudService,
                new ApiKeyQueryServiceInMemory(apiKeyCrudService),
                subscriptionCrudService,
                auditDomainService,
                triggerNotificationService
            ),
            apiCrudService,
            integrationAgent
        );
        closedByProviderAccessDomainService = new ClosedByProviderAccessDomainService(statusCrudService, auditDomainService);
        closeSubscriptionDomainService.setSolaceNotFoundQueryService(subscription -> notFoundInSolace.contains(subscription.getId()));
        service = new FederatedSubscriptionsClosureDomainService(
            subscriptionCrudService,
            apiCrudService,
            integrationCrudService,
            integrationAgent,
            closeSubscriptionDomainService,
            new FederatedSubscribeLeftoverWatch() {
                @Override
                public void watchRejectedAfterSubscribe(SubscriptionEntity rejected) {
                    // not observed by these tests
                }

                @Override
                public void watchClosedInGraviteeOnly(SubscriptionEntity closed) {
                    watchedClosedInGraviteeOnly.add(closed);
                }

                @Override
                public void endWatch(SubscriptionEntity leftover) {
                    if (failingWatchEnds.contains(leftover.getId())) {
                        throw new IllegalStateException("watch store unavailable");
                    }
                    watchEnded.add(leftover);
                }
            },
            closedByProviderAccessDomainService
        );

        membershipQueryService.initWith(List.of(anApplicationPrimaryOwnerUserMembership(APPLICATION_ID, USER_ID, ORGANIZATION_ID)));
        roleQueryService.resetSystemRoles(ORGANIZATION_ID);
        userCrudService.initWith(
            List.of(BaseUserEntity.builder().id(USER_ID).firstname("Jane").lastname("Doe").email("jane.doe@gravitee.io").build())
        );
        applicationCrudService.initWith(
            List.of(
                ApplicationModelFixtures.anApplicationEntity()
                    .toBuilder()
                    .id(APPLICATION_ID)
                    .primaryOwner(PrimaryOwnerEntity.builder().id(USER_ID).displayName("Jane").build())
                    .build()
            )
        );
        federatedApi = ApiFixtures.aFederatedApi();
        apiCrudService.initWith(List.of(federatedApi, ApiFixtures.aProxyApiV4().toBuilder().id(PROXY_API_ID).build()));
        integrationCrudService.initWith(
            List.of(
                IntegrationFixture.anApiIntegration().withAgentState(
                    IntegrationAgentState.initial().connected(Set.of(IntegrationAgentState.IDENTITY), ORGANIZATION_ID)
                )
            )
        );
    }

    @AfterEach
    void tearDown() {
        integrationAgent.reset();
        UuidString.reset();
    }

    @Test
    void should_refuse_as_a_whole_and_close_nothing_while_the_agent_is_offline() {
        givenSubscriptions(
            aSubscription("proxy-subscription", PROXY_API_ID, ACCEPTED),
            aSubscription("federated", federatedApi.getId(), ACCEPTED)
        );
        integrationAgent.configureAgentFor(INTEGRATION_ID, IntegrationAgent.Status.DISCONNECTED);

        var throwable = catchThrowable(() -> service.closeAll(List.of("proxy-subscription", "federated"), AUDIT_INFO));

        assertThat(throwable)
            .isInstanceOf(FederatedCloseRefusedException.class)
            .hasMessage(
                "The provider could not remove the access: the subscription is still active. Reason: the agent is not connected. " +
                    "Nothing was closed; subscriptions involved: [federated]"
            )
            .extracting("technicalCode")
            .isEqualTo("subscription.closeRefusedByProvider");
        assertThat(subscriptionCrudService.storage()).extracting(SubscriptionEntity::getStatus).containsOnly(ACCEPTED);
    }

    @Test
    void should_refuse_as_a_whole_while_the_integration_is_held() {
        givenSubscriptions(aSubscription("federated", federatedApi.getId(), PAUSED));
        integrationCrudService.initWith(
            List.of(
                IntegrationFixture.anApiIntegration().withAgentState(
                    IntegrationAgentState.initial().connected(Set.of(IntegrationAgentState.IDENTITY), null)
                )
            )
        );

        var throwable = catchThrowable(() -> service.closeAll(List.of("federated"), AUDIT_INFO));

        assertThat(throwable).isInstanceOf(ValidationDomainException.class).hasMessageContaining("Organization unreadable");
        assertThat(subscriptionCrudService.get("federated").getStatus()).isEqualTo(PAUSED);
    }

    @Test
    void should_refuse_as_a_whole_while_solace_reports_an_access_not_found() {
        givenSubscriptions(
            aSubscription("proxy-subscription", PROXY_API_ID, ACCEPTED),
            aSubscription("federated", federatedApi.getId(), ACCEPTED)
        );
        notFoundInSolace.add("federated");

        var throwable = catchThrowable(() -> service.closeAll(List.of("proxy-subscription", "federated"), AUDIT_INFO));

        assertThat(throwable).isInstanceOf(ValidationDomainException.class).hasMessageContaining("Solace reports this access as not found");
        assertThat(subscriptionCrudService.storage()).extracting(SubscriptionEntity::getStatus).containsOnly(ACCEPTED);
    }

    @Test
    void should_close_in_gravitee_only_an_access_reported_not_found() {
        givenSubscriptions(aSubscription("federated", federatedApi.getId(), ACCEPTED));
        notFoundInSolace.add("federated");

        service.closeAllOrInGraviteeOnly(List.of("federated"), true, AUDIT_INFO);

        assertThat(subscriptionCrudService.get("federated").getMetadata()).containsEntry("closedInGraviteeOnly", "true");
    }

    @Test
    void should_not_hold_back_a_pending_federated_subscription_while_the_agent_is_offline() {
        givenSubscriptions(aSubscription("federated", federatedApi.getId(), SubscriptionEntity.Status.PENDING));
        integrationAgent.configureAgentFor(INTEGRATION_ID, IntegrationAgent.Status.DISCONNECTED);

        service.closeAll(List.of("federated"), AUDIT_INFO);

        assertThat(subscriptionCrudService.get("federated").getStatus()).isEqualTo(SubscriptionEntity.Status.REJECTED);
    }

    @Test
    void should_refuse_as_a_whole_while_an_approval_of_a_pending_subscription_is_in_flight() {
        givenSubscriptions(
            aSubscription("federated", federatedApi.getId(), ACCEPTED),
            aSubscription("pending", federatedApi.getId(), PENDING)
        );
        approvalsInFlight.add("pending");

        var throwable = catchThrowable(() -> service.closeAll(List.of("federated", "pending"), AUDIT_INFO));

        assertThat(throwable)
            .isInstanceOf(ValidationDomainException.class)
            .hasMessage(
                "A pending subscription cannot be rejected. Reason: " +
                    APPROVAL_IN_FLIGHT +
                    ". Nothing was closed; subscriptions involved: [pending]"
            );
        assertThat(subscriptionCrudService.storage()).extracting(SubscriptionEntity::getStatus).containsExactly(ACCEPTED, PENDING);
    }

    @Test
    void should_close_an_accepted_subscription_sharing_the_cn_of_an_approval_in_flight() {
        givenSubscriptions(
            aSubscription("accepted", federatedApi.getId(), ACCEPTED).toBuilder().federatedMtlsCommonName("shared-cn").build()
        );
        integrationCrudService.initWith(
            List.of(
                IntegrationFixture.anApiIntegration().withAgentState(
                    IntegrationAgentState.initial().connected(
                        Set.of(IntegrationAgentState.IDENTITY, IntegrationAgentState.MTLS),
                        ORGANIZATION_ID
                    )
                )
            )
        );
        approvalsInFlight.add("shared-cn");

        service.closeAll(List.of("accepted"), AUDIT_INFO);

        assertThat(subscriptionCrudService.storage()).extracting(SubscriptionEntity::getStatus).containsExactly(CLOSED);
    }

    @Test
    void should_close_nothing_in_gravitee_only_while_an_approval_of_a_pending_subscription_is_in_flight() {
        givenSubscriptions(
            aSubscription("federated", federatedApi.getId(), ACCEPTED),
            aSubscription("pending", federatedApi.getId(), PENDING)
        );
        notFoundInSolace.add("federated");
        approvalsInFlight.add("pending");

        var throwable = catchThrowable(() -> service.closeAllOrInGraviteeOnly(List.of("federated", "pending"), true, AUDIT_INFO));

        assertThat(throwable)
            .isInstanceOf(ValidationDomainException.class)
            .hasMessage(
                "A pending subscription cannot be rejected. Reason: " +
                    APPROVAL_IN_FLIGHT +
                    ". Nothing was closed; subscriptions involved: [pending]"
            );
        assertThat(subscriptionCrudService.storage()).extracting(SubscriptionEntity::getStatus).containsExactly(ACCEPTED, PENDING);
        assertThat(watchedClosedInGraviteeOnly).isEmpty();
    }

    @Test
    void should_report_the_rest_when_an_approval_starts_while_closing() {
        givenSubscriptions(
            aSubscription("federated", federatedApi.getId(), ACCEPTED),
            aSubscription("pending", federatedApi.getId(), PENDING),
            aSubscription("federated-2", federatedApi.getId(), ACCEPTED)
        );
        onUnsubscribe = () -> approvalsInFlight.add("pending");

        var throwable = catchThrowable(() -> service.closeAll(List.of("federated", "pending", "federated-2"), AUDIT_INFO));

        assertThat(throwable)
            .isInstanceOf(ValidationDomainException.class)
            .isNotInstanceOf(FederatedCloseRefusedException.class)
            .hasMessage(
                "Withdrawing or rejecting the federated mTLS subscription is refused: " +
                    APPROVAL_IN_FLIGHT +
                    ". Not closed: [pending, federated-2]"
            );
        assertThat(((ValidationDomainException) throwable).getParameters()).containsEntry("subscriptions", "pending,federated-2");
        assertThat(subscriptionCrudService.get("federated").getStatus()).isEqualTo(CLOSED);
        assertThat(subscriptionCrudService.get("pending").getStatus()).isEqualTo(PENDING);
    }

    @Test
    void should_read_each_api_and_agent_status_once_per_call() {
        givenSubscriptions(
            aSubscription("federated", federatedApi.getId(), ACCEPTED),
            aSubscription("federated-2", federatedApi.getId(), PAUSED),
            aSubscription("federated-3", federatedApi.getId(), ACCEPTED)
        );
        integrationAgent.configureAgentFor(INTEGRATION_ID, IntegrationAgent.Status.DISCONNECTED);

        catchThrowable(() -> service.closeAll(List.of("federated", "federated-2", "federated-3"), AUDIT_INFO));

        assertThat(apiReads).isOne();
        assertThat(agentStatusReads).isOne();
    }

    @Test
    void should_read_each_agent_status_once_when_closing_in_gravitee_only_what_the_provider_cannot_confirm() {
        givenSubscriptions(
            aSubscription("federated", federatedApi.getId(), ACCEPTED),
            aSubscription("federated-2", federatedApi.getId(), PAUSED)
        );

        service.closeAllOrInGraviteeOnly(List.of("federated", "federated-2"), true, AUDIT_INFO);

        assertThat(subscriptionCrudService.storage()).extracting(SubscriptionEntity::getStatus).containsOnly(CLOSED);
        assertThat(agentStatusReads).isOne();
    }

    @Test
    void should_keep_the_closes_done_report_the_rest_and_resume_when_run_again() {
        givenSubscriptions(
            aSubscription("proxy-subscription", PROXY_API_ID, ACCEPTED),
            aSubscription("federated", federatedApi.getId(), ACCEPTED)
        );
        integrationAgent.configureUnsubscribeFailureFor(INTEGRATION_ID, new IntegrationSubscriptionException("Event Portal answered 500"));

        var throwable = catchThrowable(() -> service.closeAll(List.of("proxy-subscription", "federated"), AUDIT_INFO));

        assertThat(throwable)
            .isInstanceOf(FederatedCloseRefusedException.class)
            .hasMessage(
                "The provider could not remove the access: the subscription is still active. Reason: Event Portal answered 500. " +
                    "Not closed: [federated]"
            );
        assertThat(subscriptionCrudService.get("proxy-subscription").getStatus()).isEqualTo(CLOSED);
        assertThat(subscriptionCrudService.get("federated").getStatus()).isEqualTo(ACCEPTED);

        integrationAgent.configureUnsubscribeFailureFor(INTEGRATION_ID, null);
        service.closeAll(List.of("proxy-subscription", "federated"), AUDIT_INFO);

        assertThat(subscriptionCrudService.storage()).extracting(SubscriptionEntity::getStatus).containsOnly(CLOSED);
    }

    @Test
    void should_stop_at_the_first_close_that_fails_and_report_the_rest_unsent() {
        givenSubscriptions(
            aSubscription("proxy-subscription", PROXY_API_ID, ACCEPTED),
            aSubscription("federated", federatedApi.getId(), ACCEPTED),
            aSubscription("federated-2", federatedApi.getId(), ACCEPTED)
        );
        integrationAgent.configureUnsubscribeFailureFor(INTEGRATION_ID, new IntegrationSubscriptionException("Event Portal answered 500"));

        var throwable = catchThrowable(() -> service.closeAll(List.of("proxy-subscription", "federated", "federated-2"), AUDIT_INFO));

        assertThat(throwable).isInstanceOf(ValidationDomainException.class).hasMessageEndingWith("Not closed: [federated, federated-2]");
        assertThat(subscriptionCrudService.get("proxy-subscription").getStatus()).isEqualTo(CLOSED);
        assertThat(subscriptionCrudService.get("federated").getMetadata()).containsKey("closeRequestedAt");
        assertThat(subscriptionCrudService.get("federated-2").getMetadata()).doesNotContainKey("closeRequestedAt");
    }

    @Test
    void should_close_a_subscription_accepted_while_the_previous_one_was_closing() {
        givenSubscriptions(
            aSubscription("federated", federatedApi.getId(), ACCEPTED),
            aSubscription("federated-2", federatedApi.getId(), SubscriptionEntity.Status.PENDING)
        );
        onUnsubscribe = () ->
            subscriptionCrudService.update(subscriptionCrudService.get("federated-2").toBuilder().status(ACCEPTED).build());

        service.closeAll(List.of("federated", "federated-2"), AUDIT_INFO);

        assertThat(subscriptionCrudService.get("federated-2").getStatus()).isEqualTo(CLOSED);
    }

    @Test
    void should_not_close_again_a_subscription_closed_while_the_previous_one_was_closing() {
        givenSubscriptions(
            aSubscription("federated", federatedApi.getId(), ACCEPTED),
            aSubscription("federated-2", federatedApi.getId(), ACCEPTED)
        );
        onUnsubscribe = () -> {
            onUnsubscribe = () -> {};
            subscriptionCrudService.update(subscriptionCrudService.get("federated-2").toBuilder().status(CLOSED).build());
        };

        service.closeAll(List.of("federated", "federated-2"), AUDIT_INFO);

        assertThat(integrationAgent.closedSubscriptions(INTEGRATION_ID)).extracting(SubscriptionEntity::getId).containsExactly("federated");
    }

    @Test
    void should_not_hold_back_a_close_when_the_agent_status_is_not_read_in_time() {
        givenSubscriptions(aSubscription("federated", federatedApi.getId(), ACCEPTED));
        integrationAgent.configureUnansweredStatusFor(INTEGRATION_ID);

        assertTimeoutPreemptively(Duration.ofSeconds(15), () ->
            assertThatCode(() -> service.closeAll(List.of("federated"), AUDIT_INFO)).doesNotThrowAnyException()
        );

        assertThat(subscriptionCrudService.get("federated").getStatus()).isEqualTo(CLOSED);
    }

    @Test
    void should_close_nothing_in_gravitee_only_without_the_acknowledgement() {
        givenSubscriptions(
            aSubscription("proxy-subscription", PROXY_API_ID, ACCEPTED),
            aSubscription("federated", federatedApi.getId(), ACCEPTED)
        );
        integrationAgent.configureAgentFor(INTEGRATION_ID, IntegrationAgent.Status.DISCONNECTED);

        var throwable = catchThrowable(() ->
            service.closeAllOrInGraviteeOnly(List.of("proxy-subscription", "federated"), false, AUDIT_INFO)
        );

        assertThat(throwable)
            .isInstanceOf(ValidationDomainException.class)
            .hasMessage(
                "Access at the provider may remain: remove it there. Access requests: federated (search the provider for this subscription id)"
            )
            .extracting("technicalCode")
            .isEqualTo("subscription.acknowledgementRequired");
        assertThat(subscriptionCrudService.storage()).extracting(SubscriptionEntity::getStatus).containsOnly(ACCEPTED);
    }

    @Test
    void should_close_in_gravitee_only_what_the_provider_cannot_confirm_and_the_rest_as_confirmed_closes() {
        givenSubscriptions(
            aSubscription("proxy-subscription", PROXY_API_ID, ACCEPTED),
            aSubscription("federated", federatedApi.getId(), PAUSED)
        );
        integrationAgent.configureAgentFor(INTEGRATION_ID, IntegrationAgent.Status.DISCONNECTED);

        var warning = service.closeAllOrInGraviteeOnly(List.of("proxy-subscription", "federated"), true, AUDIT_INFO);

        assertThat(warning.accessRequestsToRemove()).extracting(FederatedAccessRequest::subscriptionId).containsExactly("federated");
        assertThat(subscriptionCrudService.storage()).extracting(SubscriptionEntity::getStatus).containsOnly(CLOSED);
        assertThat(subscriptionCrudService.get("federated").getMetadata()).containsEntry("closedInGraviteeOnly", "true");
        assertThat(subscriptionCrudService.get("proxy-subscription").getMetadata()).doesNotContainKey("closedInGraviteeOnly");
        assertThat(watchedClosedInGraviteeOnly).extracting(SubscriptionEntity::getId).containsExactly("federated");
    }

    @Test
    void should_refuse_deleting_leftovers_without_the_acknowledgement_and_list_their_access_requests() {
        givenSubscriptions(
            aSubscription(
                "closed-in-gravitee",
                federatedApi.getId(),
                CLOSED,
                Map.of(
                    "closedInGraviteeOnly",
                    "true",
                    "registrationId",
                    "registration-1",
                    "accessRequestId",
                    "access-request-1",
                    "identityConfirmed",
                    "true"
                )
            ),
            aSubscription(
                "rejected-after-subscribe",
                federatedApi.getId(),
                SubscriptionEntity.Status.REJECTED,
                Map.of("subscribeCommandSentAt", "1")
            ),
            aSubscription(
                "pending-after-subscribe",
                federatedApi.getId(),
                SubscriptionEntity.Status.PENDING,
                Map.of("subscribeCommandSentAt", "1")
            ),
            aSubscription("closed", federatedApi.getId(), CLOSED, Map.of()),
            aSubscription("rejected", federatedApi.getId(), SubscriptionEntity.Status.REJECTED, Map.of()),
            aSubscription("pending", federatedApi.getId(), SubscriptionEntity.Status.PENDING, Map.of()),
            aSubscription("accepted-after-subscribe", federatedApi.getId(), ACCEPTED, Map.of("subscribeCommandSentAt", "1"))
        );
        var all = List.of(
            "closed-in-gravitee",
            "rejected-after-subscribe",
            "pending-after-subscribe",
            "closed",
            "rejected",
            "pending",
            "accepted-after-subscribe"
        );

        var throwable = catchThrowable(() -> service.checkLeftoversAcknowledged(all, false));

        assertThat(throwable)
            .isInstanceOf(ValidationDomainException.class)
            .hasMessage(
                FederatedSubscriptionsClosureDomainService.LEFTOVERS_WARNING +
                    ". Access requests: closed-in-gravitee (registration registration-1, access request access-request-1), " +
                    "rejected-after-subscribe (search the provider for this subscription id), " +
                    "pending-after-subscribe (search the provider for this subscription id)"
            )
            .extracting("technicalCode")
            .isEqualTo("subscription.acknowledgementRequired");
        assertThatCode(() -> service.checkLeftoversAcknowledged(all, true)).doesNotThrowAnyException();
        assertThatCode(() ->
            service.checkLeftoversAcknowledged(List.of("closed", "rejected", "pending", "accepted-after-subscribe"), false)
        ).doesNotThrowAnyException();
    }

    @Test
    void should_list_a_close_made_with_an_old_agent_until_its_access_is_confirmed_gone() {
        givenSubscriptions(
            aSubscription("old-agent", federatedApi.getId(), CLOSED, Map.of("closedWithOldAgent", "true")),
            aSubscription("gone", federatedApi.getId(), CLOSED, Map.of("closedWithOldAgent", "true", "accessConfirmedGone", "true")),
            aSubscription(
                "gone-gravitee-only",
                federatedApi.getId(),
                CLOSED,
                Map.of("closedInGraviteeOnly", "true", "accessConfirmedGone", "true")
            )
        );

        assertThatThrownBy(() -> service.checkLeftoversAcknowledged(List.of("old-agent", "gone", "gone-gravitee-only"), false))
            .isInstanceOf(ValidationDomainException.class)
            .hasMessageContaining("closed with an old agent")
            .hasMessageEndingWith("Access requests: old-agent (search the provider for this subscription id)");
        assertThatCode(() -> service.checkLeftoversAcknowledged(List.of("gone", "gone-gravitee-only"), false)).doesNotThrowAnyException();
    }

    @Test
    void should_audit_the_acknowledged_leftovers_and_end_their_watch() {
        givenSubscriptions(
            aSubscription("closed-in-gravitee", federatedApi.getId(), CLOSED, Map.of("closedInGraviteeOnly", "true")),
            aSubscription("closed", federatedApi.getId(), CLOSED, Map.of())
        );

        service.endWatchedLeftovers(service.leftovers(List.of("closed-in-gravitee", "closed")), AUDIT_INFO);

        assertThat(watchEnded).extracting(SubscriptionEntity::getId).containsExactly("closed-in-gravitee");
        assertThat(auditCrudService.storage())
            .extracting(AuditEntity::getEvent)
            .containsOnly("SUBSCRIPTION_LEFTOVER_ACKNOWLEDGED")
            .hasSize(2);
    }

    @Test
    void should_end_the_watch_of_the_other_leftovers_when_one_fails() {
        givenSubscriptions(
            aSubscription("failing", federatedApi.getId(), CLOSED, Map.of("closedInGraviteeOnly", "true")),
            aSubscription("closed-in-gravitee", federatedApi.getId(), CLOSED, Map.of("closedInGraviteeOnly", "true"))
        );
        failingWatchEnds.add("failing");

        assertThatCode(() ->
            service.endWatchedLeftovers(service.leftovers(List.of("failing", "closed-in-gravitee")), AUDIT_INFO)
        ).doesNotThrowAnyException();

        assertThat(watchEnded).extracting(SubscriptionEntity::getId).containsExactly("closed-in-gravitee");
    }

    @Test
    void should_end_the_watch_of_the_other_leftovers_when_one_fails_to_be_audited() {
        givenSubscriptions(
            aSubscription("failing", federatedApi.getId(), CLOSED, Map.of("closedInGraviteeOnly", "true")),
            aSubscription("closed-in-gravitee", federatedApi.getId(), CLOSED, Map.of("closedInGraviteeOnly", "true"))
        );
        failingAuditEvents.add("SUBSCRIPTION_LEFTOVER_ACKNOWLEDGED");

        assertThatCode(() ->
            service.endWatchedLeftovers(service.leftovers(List.of("failing", "closed-in-gravitee")), AUDIT_INFO)
        ).doesNotThrowAnyException();

        assertThat(watchEnded).extracting(SubscriptionEntity::getId).containsExactly("closed-in-gravitee");
    }

    @Test
    void should_count_an_access_closed_by_the_provider_and_not_deleted_as_a_leftover() {
        givenSubscriptions(
            aSubscription("revoked", federatedApi.getId(), CLOSED, Map.of()),
            aSubscription("revoked-deleted", federatedApi.getId(), CLOSED, Map.of()),
            aSubscription("revoked-reopened", federatedApi.getId(), ACCEPTED, Map.of())
        );
        var now = new Date();
        statusCrudService.initWith(
            List.of(
                closedByProvider("revoked").build(),
                closedByProvider("revoked-deleted")
                    .build()
                    .release(now)
                    .deletionAnswered(FederatedSubscriptionStatus.DeletionOutcome.DELETED, now),
                closedByProvider("revoked-reopened").build()
            )
        );

        var throwable = catchThrowable(() ->
            service.checkLeftoversAcknowledged(List.of("revoked", "revoked-deleted", "revoked-reopened"), false)
        );

        assertThat(throwable).isInstanceOf(ValidationDomainException.class).hasMessageContaining("Access requests: revoked (");
        assertThat(throwable).hasMessageNotContaining("revoked-deleted").hasMessageNotContaining("revoked-reopened");
    }

    @Test
    void should_still_count_an_access_released_as_a_leftover_until_the_agent_deleted_it() {
        var revoked = aSubscription("revoked", federatedApi.getId(), CLOSED, Map.of());
        givenSubscriptions(revoked);
        statusCrudService.initWith(List.of(closedByProvider("revoked").build()));
        var subscriptionIds = List.of("revoked");

        assertThatThrownBy(() -> service.checkLeftoversAcknowledged(subscriptionIds, false))
            .isInstanceOf(ValidationDomainException.class)
            .hasMessageContaining("Access requests: revoked (");

        closedByProviderAccessDomainService.release(revoked, AUDIT_INFO);

        assertThatThrownBy(() -> service.checkLeftoversAcknowledged(subscriptionIds, false))
            .isInstanceOf(ValidationDomainException.class)
            .hasMessageContaining("Access requests: revoked (");
        service.endWatchedLeftovers(service.leftovers(subscriptionIds), AUDIT_INFO);
        assertThat(auditCrudService.storage())
            .extracting(AuditEntity::getEvent)
            .containsSubsequence("SUBSCRIPTION_ACCESS_RELEASED", "SUBSCRIPTION_LEFTOVER_ACKNOWLEDGED");

        var released = statusCrudService.findBySubscriptionId("revoked").orElseThrow();
        statusCrudService.update(released.deletionAnswered(FederatedSubscriptionStatus.DeletionOutcome.DELETED, new Date()));

        assertThatCode(() -> service.checkLeftoversAcknowledged(subscriptionIds, false)).doesNotThrowAnyException();
    }

    @Test
    void should_count_a_closed_subscription_as_a_leftover_until_the_agent_deleted_its_mtls_registration() {
        givenSubscriptions(aSubscription("closed", federatedApi.getId(), CLOSED, Map.of("registrationId", "registration-1")));
        var asked = FederatedSubscriptionStatus.builder()
            .subscriptionId("closed")
            .integrationId("integration-id")
            .build()
            .deletionAsked(FederatedSubscriptionStatus.DeletionKind.REGISTRATION, new Date());
        statusCrudService.initWith(List.of(asked));
        var subscriptionIds = List.of("closed");

        assertThatThrownBy(() -> service.checkLeftoversAcknowledged(subscriptionIds, false))
            .isInstanceOf(ValidationDomainException.class)
            .hasMessageContaining("Access requests: closed (");

        statusCrudService.update(asked.deletionAnswered(FederatedSubscriptionStatus.DeletionOutcome.DELETED, new Date()));

        assertThatCode(() -> service.checkLeftoversAcknowledged(subscriptionIds, false)).doesNotThrowAnyException();
    }

    @Test
    void should_release_the_accesses_closed_by_the_provider_only() {
        givenSubscriptions(
            aSubscription("revoked", federatedApi.getId(), CLOSED, Map.of("registrationId", "registration-1")),
            aSubscription("closed", federatedApi.getId(), CLOSED, Map.of())
        );
        statusCrudService.initWith(
            List.of(
                closedByProvider("revoked").organizationId("organization-1").commonName("revoked-common-name").build(),
                FederatedSubscriptionStatus.builder().subscriptionId("closed").integrationId("integration-id").build()
            )
        );

        // "unknown" has no status row and is not stored: it is not read.
        assertThatCode(() ->
            service.releaseClosedByProvider(List.of("revoked", "closed", "unknown"), AUDIT_INFO)
        ).doesNotThrowAnyException();

        assertThat(statusCrudService.findBySubscriptionId("revoked")).hasValueSatisfying(released -> {
            assertThat(released.releasedAt()).isNotNull();
            assertThat(released.deletionState()).isEqualTo(FederatedSubscriptionStatus.DeletionState.PENDING);
        });
        assertThat(statusCrudService.findBySubscriptionId("closed")).hasValueSatisfying(status -> assertThat(status.releasedAt()).isNull());
        assertThat(auditCrudService.storage()).extracting(AuditEntity::getEvent).containsExactly("SUBSCRIPTION_ACCESS_RELEASED");
        assertThat(auditCrudService.storage().get(0).getPatch())
            .contains("registration-1")
            .doesNotContain("deletionWarning")
            .doesNotContain("revoked-common-name");
    }

    @Test
    void should_answer_the_deletion_warnings_of_all_the_closes_merged() {
        givenSubscriptions(
            aSubscription("federated-1", federatedApi.getId(), ACCEPTED),
            aSubscription("federated-2", federatedApi.getId(), ACCEPTED)
        );
        givenDeletionWarnings(Map.of("federated-1", new DeletionWarning(List.of("vpn-b"), true), "federated-2", warningOn("vpn-a")));

        var warning = service.closeAll(List.of("federated-1", "federated-2"), AUDIT_INFO);

        assertThat(warning).isEqualTo(new DeletionWarning(List.of("vpn-a", "vpn-b"), true));
        assertThat(auditCrudService.storage())
            .filteredOn(audit -> audit.getEvent().equals("SUBSCRIPTION_CLOSED"))
            .extracting(AuditEntity::getPatch)
            // one API and one application audit per close
            .hasSize(4)
            .allSatisfy(patch -> assertThat(patch).contains("deletionWarning"));
    }

    @Test
    void should_answer_and_audit_the_deletion_warnings_of_the_releases_merged() {
        givenSubscriptions(
            aSubscription("revoked-1", federatedApi.getId(), CLOSED),
            aSubscription("revoked-2", federatedApi.getId(), CLOSED)
        );
        statusCrudService.initWith(
            List.of(closedByProvider("revoked-1").commonName("revoked-common-name").build(), closedByProvider("revoked-2").build())
        );
        givenDeletionWarnings(Map.of("revoked-1", warningOn("vpn-a"), "revoked-2", DeletionWarning.NOT_COMPUTED));

        var warning = service.releaseClosedByProvider(List.of("revoked-1", "revoked-2"), AUDIT_INFO);

        assertThat(warning.messageVpns()).containsExactly("vpn-a");
        assertThat(warning.computed()).isFalse();
        assertThat(auditCrudService.storage())
            .extracting(AuditEntity::getPatch)
            .hasSize(2)
            .allSatisfy(patch -> assertThat(patch).contains("deletionWarning").doesNotContain("revoked-common-name"));
    }

    private static DeletionWarning warningOn(String messageVpn) {
        return new DeletionWarning(List.of(messageVpn), true);
    }

    private void givenDeletionWarnings(Map<String, DeletionWarning> bySubscription) {
        DeletionWarningDomainService deletionWarnings = mock(DeletionWarningDomainService.class);
        when(deletionWarnings.of(any(SubscriptionEntity.class))).thenAnswer(call ->
            bySubscription.get(call.<SubscriptionEntity>getArgument(0).getId())
        );
        closeSubscriptionDomainService.setDeletionWarningDomainService(deletionWarnings);
        closedByProviderAccessDomainService.setDeletionWarningDomainService(deletionWarnings);
    }

    @Test
    void should_read_no_subscription_when_none_has_a_watched_access() {
        statusCrudService.initWith(List.of(closedByProvider("released").releasedAt(new Date()).build()));

        assertThatCode(() -> service.releaseClosedByProvider(List.of("released", "unknown"), AUDIT_INFO)).doesNotThrowAnyException();
        assertThat(auditCrudService.storage()).isEmpty();
    }

    private static FederatedSubscriptionStatus.FederatedSubscriptionStatusBuilder closedByProvider(String subscriptionId) {
        return FederatedSubscriptionStatus.builder()
            .subscriptionId(subscriptionId)
            .integrationId("integration-id")
            .status(FederatedSubscriptionStatus.Status.REVOKED)
            .closedByProvider(FederatedSubscriptionStatus.Status.REVOKED);
    }

    private void givenSubscriptions(SubscriptionEntity... subscriptions) {
        subscriptionCrudService.initWith(List.of(subscriptions));
    }

    private SubscriptionEntity aSubscription(String id, String apiId, SubscriptionEntity.Status status) {
        return aSubscription(id, apiId, status, Map.of());
    }

    private SubscriptionEntity aSubscription(String id, String apiId, SubscriptionEntity.Status status, Map<String, String> metadata) {
        return SubscriptionFixtures.aSubscription()
            .toBuilder()
            .id(id)
            .apiId(apiId)
            .referenceId(apiId)
            .referenceType(SubscriptionReferenceType.API)
            .applicationId(APPLICATION_ID)
            .status(status)
            .metadata(new HashMap<>(metadata))
            .build();
    }
}
