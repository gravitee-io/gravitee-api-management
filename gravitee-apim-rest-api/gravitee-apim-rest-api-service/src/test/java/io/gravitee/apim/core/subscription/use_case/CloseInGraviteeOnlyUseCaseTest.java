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
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.catchThrowable;

import fixtures.ApplicationModelFixtures;
import fixtures.core.model.ApiFixtures;
import fixtures.core.model.ApiKeyFixtures;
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
import io.gravitee.apim.core.api_key.model.ApiKeyEntity;
import io.gravitee.apim.core.audit.domain_service.AuditDomainService;
import io.gravitee.apim.core.audit.model.AuditEntity;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.exception.ValidationDomainException;
import io.gravitee.apim.core.federated_subscription_status.domain_service.ClosedByProviderAccessDomainService;
import io.gravitee.apim.core.federated_subscription_status.model.FederatedSubscriptionStatus;
import io.gravitee.apim.core.integration.model.IntegrationAgentState;
import io.gravitee.apim.core.integration.service_provider.IntegrationAgent;
import io.gravitee.apim.core.membership.domain_service.ApplicationPrimaryOwnerDomainService;
import io.gravitee.apim.core.subscription.domain_service.CloseSubscriptionDomainService;
import io.gravitee.apim.core.subscription.domain_service.FederatedSubscriptionsClosureDomainService;
import io.gravitee.apim.core.subscription.domain_service.RejectSubscriptionDomainService;
import io.gravitee.apim.core.subscription.model.FederatedAccessRequest;
import io.gravitee.apim.core.subscription.model.SubscriptionEntity;
import io.gravitee.apim.core.subscription.model.SubscriptionReferenceType;
import io.gravitee.apim.core.subscription.service_provider.FederatedSubscribeLeftoverWatch;
import io.gravitee.apim.core.user.model.BaseUserEntity;
import io.gravitee.apim.infra.json.jackson.JacksonJsonDiffProcessor;
import io.gravitee.rest.api.model.PrimaryOwnerEntity;
import io.gravitee.rest.api.service.common.UuidString;
import io.gravitee.rest.api.service.exceptions.SubscriptionNotFoundException;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class CloseInGraviteeOnlyUseCaseTest {

    private static final String ORGANIZATION_ID = "organization-id";
    private static final String USER_ID = "user-id";
    private static final AuditInfo AUDIT_INFO = AuditInfoFixtures.anAuditInfo(ORGANIZATION_ID, "environment-id", USER_ID);
    private static final String SUBSCRIPTION_ID = "subscription-id";
    private static final String APPLICATION_ID = "application-id";
    private static final String INTEGRATION_ID = "integration-id";

    private final SubscriptionCrudServiceInMemory subscriptionCrudService = new SubscriptionCrudServiceInMemory();
    private final AuditCrudServiceInMemory auditCrudService = new AuditCrudServiceInMemory();
    private final TriggerNotificationDomainServiceInMemory triggerNotificationService = new TriggerNotificationDomainServiceInMemory();
    private final ApplicationCrudServiceInMemory applicationCrudService = new ApplicationCrudServiceInMemory();
    private final ApiCrudServiceInMemory apiCrudService = new ApiCrudServiceInMemory();
    private final ApiKeyCrudServiceInMemory apiKeyCrudService = new ApiKeyCrudServiceInMemory();
    private final IntegrationAgentInMemory integrationAgent = new IntegrationAgentInMemory();
    private final IntegrationCrudServiceInMemory integrationCrudService = new IntegrationCrudServiceInMemory();
    private final MembershipQueryServiceInMemory membershipQueryService = new MembershipQueryServiceInMemory();
    private final RoleQueryServiceInMemory roleQueryService = new RoleQueryServiceInMemory();
    private final List<SubscriptionEntity> watched = new ArrayList<>();
    private final Set<String> notFoundInSolace = new HashSet<>();
    private Api api;
    private CloseInGraviteeOnlyUseCase usecase;

    private boolean failStatusUpdates;
    private final FederatedSubscriptionStatusCrudServiceInMemory statusCrudService = new FederatedSubscriptionStatusCrudServiceInMemory() {
        @Override
        public FederatedSubscriptionStatus update(FederatedSubscriptionStatus status) {
            if (failStatusUpdates) {
                throw new IllegalStateException("status store unavailable");
            }
            return super.update(status);
        }
    };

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
        var closeSubscriptionDomainService = new CloseSubscriptionDomainService(
            subscriptionCrudService,
            applicationCrudService,
            auditDomainService,
            triggerNotificationService,
            new RejectSubscriptionDomainService(
                subscriptionCrudService,
                auditDomainService,
                new TriggerNotificationDomainServiceInMemory(),
                userCrudService,
                applicationPrimaryOwnerDomainService
            ),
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
        closeSubscriptionDomainService.setFederatedSubscriptionStatusCrudService(statusCrudService);
        var watch = new FederatedSubscribeLeftoverWatch() {
            @Override
            public void watchRejectedAfterSubscribe(SubscriptionEntity rejected) {
                // not observed by these tests
            }

            @Override
            public void watchClosedInGraviteeOnly(SubscriptionEntity closed) {
                watched.add(closed);
            }
        };
        usecase = new CloseInGraviteeOnlyUseCase(
            subscriptionCrudService,
            apiCrudService,
            new FederatedSubscriptionsClosureDomainService(
                subscriptionCrudService,
                apiCrudService,
                integrationCrudService,
                integrationAgent,
                closeSubscriptionDomainService,
                watch,
                new ClosedByProviderAccessDomainService(statusCrudService, auditDomainService)
            ),
            subscription -> notFoundInSolace.contains(subscription.getId()),
            closeSubscriptionDomainService,
            watch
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
        api = ApiFixtures.aFederatedApi();
        apiCrudService.initWith(List.of(api));
        givenIntegrationAgentState(IntegrationAgentState.initial().connected(Set.of(IntegrationAgentState.IDENTITY), ORGANIZATION_ID));
        subscriptionCrudService.initWith(List.of(anAcceptedSubscription()));
    }

    @AfterEach
    void tearDown() {
        integrationAgent.reset();
        UuidString.reset();
    }

    @Test
    void should_not_find_a_subscription_of_an_api_in_another_environment() {
        apiCrudService.initWith(List.of(api.toBuilder().environmentId("another-environment-id").build()));

        var thrown = catchThrowable(() ->
            usecase.execute(new CloseInGraviteeOnlyUseCase.Input(api.getId(), SUBSCRIPTION_ID, true, AUDIT_INFO))
        );

        assertThat(thrown).isInstanceOf(SubscriptionNotFoundException.class);
        assertThat(subscriptionCrudService.get(SUBSCRIPTION_ID).getStatus()).isEqualTo(SubscriptionEntity.Status.ACCEPTED);
        assertThat(auditCrudService.storage()).isEmpty();
    }

    @Test
    void should_refuse_while_the_provider_can_confirm_the_close() {
        var throwable = catchThrowable(() -> usecase.execute(input(true)));

        assertThat(throwable).isInstanceOf(ValidationDomainException.class).hasMessage(CloseInGraviteeOnlyUseCase.CONFIRMED_CLOSE_POSSIBLE);
        assertThat(subscriptionCrudService.get(SUBSCRIPTION_ID).getStatus()).isEqualTo(SubscriptionEntity.Status.ACCEPTED);
        assertThat(auditCrudService.storage()).isEmpty();
    }

    @Test
    void should_change_nothing_and_answer_the_warning_and_the_access_requests_without_the_acknowledgement() {
        integrationAgent.configureAgentFor(INTEGRATION_ID, IntegrationAgent.Status.DISCONNECTED);

        var output = usecase.execute(input(false));

        assertThat(output.closed()).isFalse();
        assertThat(output.warning()).isEqualTo(CloseInGraviteeOnlyUseCase.WARNING);
        assertThat(output.accessRequests()).containsExactly(
            new FederatedAccessRequest(SUBSCRIPTION_ID, "registration-1", "access-request-1", true)
        );
        assertThat(subscriptionCrudService.get(SUBSCRIPTION_ID).getStatus()).isEqualTo(SubscriptionEntity.Status.ACCEPTED);
        assertThat(auditCrudService.storage()).isEmpty();
        assertThat(watched).isEmpty();
    }

    @Test
    void should_stop_counting_the_failed_reads_of_a_subscription_closed_in_gravitee_only() {
        integrationAgent.configureAgentFor(INTEGRATION_ID, IntegrationAgent.Status.DISCONNECTED);
        subscriptionCrudService.initWith(List.of(anAcceptedSubscription()));
        statusCrudService.initWith(
            List.of(
                FederatedSubscriptionStatus.builder()
                    .subscriptionId(SUBSCRIPTION_ID)
                    .integrationId(INTEGRATION_ID)
                    .status(FederatedSubscriptionStatus.Status.GRANTED)
                    .commonName("consumer_alpha")
                    .unreadableSince(new Date())
                    .consecutiveReadFailures(FederatedSubscriptionStatus.READ_FAILURES_FOR_SYNC_ERROR)
                    .build()
            )
        );
        assertThat(statusCrudService.hasStatusSyncError(INTEGRATION_ID)).isTrue();

        usecase.execute(input(true));

        assertThat(statusCrudService.hasStatusSyncError(INTEGRATION_ID)).isFalse();
        var status = statusCrudService.findBySubscriptionId(SUBSCRIPTION_ID).orElseThrow();
        assertThat(status.unknown()).isTrue();
        assertThat(status.status()).isEqualTo(FederatedSubscriptionStatus.Status.GRANTED);
        assertThat(auditCrudService.storage()).extracting(AuditEntity::getEvent).contains("SUBSCRIPTION_CLOSED_IN_GRAVITEE_ONLY");
        assertThat(status.commonName()).isEqualTo("consumer_alpha");
    }

    @Test
    void should_audit_the_close_in_gravitee_only_even_when_the_status_cannot_be_written() {
        integrationAgent.configureAgentFor(INTEGRATION_ID, IntegrationAgent.Status.DISCONNECTED);
        subscriptionCrudService.initWith(List.of(anAcceptedSubscription()));
        statusCrudService.initWith(
            List.of(
                FederatedSubscriptionStatus.builder()
                    .subscriptionId(SUBSCRIPTION_ID)
                    .integrationId(INTEGRATION_ID)
                    .status(FederatedSubscriptionStatus.Status.GRANTED)
                    .build()
            )
        );
        failStatusUpdates = true;

        var thrown = catchThrowable(() -> usecase.execute(input(true)));

        assertThat(thrown).hasMessage("status store unavailable");
        assertThat(subscriptionCrudService.get(SUBSCRIPTION_ID).getStatus()).isEqualTo(SubscriptionEntity.Status.CLOSED);
        assertThat(auditCrudService.storage()).extracting(AuditEntity::getEvent).contains("SUBSCRIPTION_CLOSED_IN_GRAVITEE_ONLY");
    }

    @Test
    void should_close_label_audit_and_watch_with_the_acknowledgement_while_the_agent_is_offline() {
        integrationAgent.configureAgentFor(INTEGRATION_ID, IntegrationAgent.Status.DISCONNECTED);
        var requested = new HashMap<>(anAcceptedSubscription().getMetadata());
        requested.put("closeRequestedAt", "1");
        subscriptionCrudService.initWith(List.of(anAcceptedSubscription().toBuilder().metadata(requested).build()));
        apiKeyCrudService.initWith(
            List.of(
                ApiKeyFixtures.anApiKey()
                    .toBuilder()
                    .id("api-key-id")
                    .applicationId(APPLICATION_ID)
                    .subscriptions(List.of(SUBSCRIPTION_ID))
                    .revoked(false)
                    .expireAt(ZonedDateTime.now().plusDays(1))
                    .build()
            )
        );

        var output = usecase.execute(input(true));

        assertThat(output.closed()).isTrue();
        var stored = subscriptionCrudService.get(SUBSCRIPTION_ID);
        assertThat(stored.getStatus()).isEqualTo(SubscriptionEntity.Status.CLOSED);
        assertThat(stored.getMetadata()).containsEntry("closedInGraviteeOnly", "true").doesNotContainKey("closeRequestedAt");
        assertThat(integrationAgent.closedSubscriptions(INTEGRATION_ID)).isNull();
        assertThat(watched).extracting(SubscriptionEntity::getId).containsExactly(SUBSCRIPTION_ID);
        assertThat(auditCrudService.storage())
            .filteredOn(audit -> "SUBSCRIPTION_CLOSED_IN_GRAVITEE_ONLY".equals(audit.getEvent()))
            .extracting(AuditEntity::getPatch)
            .hasSize(2)
            .allSatisfy(patch -> assertThat(patch).contains("/acknowledged").contains("access-request-1").contains("registration-1"));
        assertThat(triggerNotificationService.getApplicationNotifications()).hasSize(1);
        assertThat(apiKeyCrudService.storage()).allMatch(ApiKeyEntity::isRevoked);
    }

    @Test
    void should_allow_it_while_the_integration_is_held() {
        givenIntegrationAgentState(IntegrationAgentState.initial().connected(Set.of(IntegrationAgentState.IDENTITY), null));

        var output = usecase.execute(input(true));

        assertThat(output.closed()).isTrue();
    }

    @Test
    void should_allow_it_for_an_mtls_subscription_while_the_agent_lacks_mtls() {
        subscriptionCrudService.initWith(List.of(anAcceptedSubscription().toBuilder().federatedMtlsCommonName("consumer-alpha").build()));

        var output = usecase.execute(input(true));

        assertThat(output.closed()).isTrue();
    }

    @Test
    void should_allow_it_with_the_not_found_warning_when_the_provider_has_no_such_access() {
        notFoundInSolace.add(SUBSCRIPTION_ID);

        var outputs = new ArrayList<CloseInGraviteeOnlyUseCase.Output>();
        assertThatCode(() -> outputs.add(usecase.execute(input(false)))).doesNotThrowAnyException();

        assertThat(outputs)
            .singleElement()
            .satisfies(output -> {
                assertThat(output.warning()).isEqualTo(CloseInGraviteeOnlyUseCase.NOT_FOUND_WARNING);
                assertThat(output.closed()).isFalse();
            });
    }

    @Test
    void should_not_find_a_subscription_of_another_api() {
        var throwable = catchThrowable(() ->
            usecase.execute(new CloseInGraviteeOnlyUseCase.Input("another-api", SUBSCRIPTION_ID, true, AUDIT_INFO))
        );

        assertThat(throwable).isInstanceOf(SubscriptionNotFoundException.class);
    }

    @Test
    void should_refuse_a_subscription_that_is_not_accepted_or_paused() {
        integrationAgent.configureAgentFor(INTEGRATION_ID, IntegrationAgent.Status.DISCONNECTED);
        subscriptionCrudService.initWith(List.of(anAcceptedSubscription().toBuilder().status(SubscriptionEntity.Status.PENDING).build()));

        var throwable = catchThrowable(() -> usecase.execute(input(true)));

        assertThat(throwable).isInstanceOf(ValidationDomainException.class).hasMessageEndingWith("not accepted or paused");
    }

    @Test
    void should_refuse_a_subscription_of_an_api_that_is_not_federated() {
        integrationAgent.configureAgentFor(INTEGRATION_ID, IntegrationAgent.Status.DISCONNECTED);
        apiCrudService.initWith(List.of(ApiFixtures.aProxyApiV4().toBuilder().id(api.getId()).build()));

        var throwable = catchThrowable(() -> usecase.execute(input(true)));

        assertThat(throwable).isInstanceOf(ValidationDomainException.class).hasMessageEndingWith("the API is not federated");
    }

    private CloseInGraviteeOnlyUseCase.Input input(boolean acknowledged) {
        return new CloseInGraviteeOnlyUseCase.Input(api.getId(), SUBSCRIPTION_ID, acknowledged, AUDIT_INFO);
    }

    private SubscriptionEntity anAcceptedSubscription() {
        var metadata = new HashMap<String, String>();
        metadata.put("registrationId", "registration-1");
        metadata.put("accessRequestId", "access-request-1");
        metadata.put("identityConfirmed", "true");
        return SubscriptionFixtures.aSubscription()
            .toBuilder()
            .id(SUBSCRIPTION_ID)
            .referenceId(api.getId())
            .referenceType(SubscriptionReferenceType.API)
            .applicationId(APPLICATION_ID)
            .status(SubscriptionEntity.Status.ACCEPTED)
            .metadata(metadata)
            .build();
    }

    private void givenIntegrationAgentState(IntegrationAgentState state) {
        integrationCrudService.initWith(List.of(IntegrationFixture.anApiIntegration().withAgentState(state)));
    }
}
