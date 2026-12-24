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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;

import fixtures.ApplicationModelFixtures;
import fixtures.core.model.AuditInfoFixtures;
import fixtures.core.model.IntegrationFixture;
import fixtures.core.model.PlanFixtures;
import fixtures.core.model.SubscriptionFixtures;
import inmemory.ApiCrudServiceInMemory;
import inmemory.ApplicationCrudServiceInMemory;
import inmemory.AuditCrudServiceInMemory;
import inmemory.FederatedSubscriptionStatusCrudServiceInMemory;
import inmemory.IntegrationAgentInMemory;
import inmemory.IntegrationCrudServiceInMemory;
import inmemory.MetadataCrudServiceInMemory;
import inmemory.PlanCrudServiceInMemory;
import inmemory.SubscriptionCrudServiceInMemory;
import inmemory.UserCrudServiceInMemory;
import io.gravitee.apim.core.api.model.Api;
import io.gravitee.apim.core.audit.domain_service.AuditDomainService;
import io.gravitee.apim.core.audit.model.AuditEntity;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.exception.ValidationDomainException;
import io.gravitee.apim.core.federated_subscription_status.domain_service.ClosedByProviderAccessDomainService;
import io.gravitee.apim.core.federated_subscription_status.exception.FederatedAccessRecreationInFlightException;
import io.gravitee.apim.core.federated_subscription_status.model.FederatedSubscriptionStatus;
import io.gravitee.apim.core.integration.domain_service.CertificateOnlyAccessDomainService;
import io.gravitee.apim.core.integration.exception.IntegrationAgentRefusedException;
import io.gravitee.apim.core.integration.model.IntegrationAgentState;
import io.gravitee.apim.core.integration.model.IntegrationSubscription;
import io.gravitee.apim.core.integration.service_provider.IntegrationAgent;
import io.gravitee.apim.core.metadata.model.Metadata;
import io.gravitee.apim.core.plan.model.Plan;
import io.gravitee.apim.core.subscription.exception.FederatedMtlsApprovalHeldException;
import io.gravitee.apim.core.subscription.model.FederatedSubscriptionMetadata;
import io.gravitee.apim.core.subscription.model.SubscriptionEntity;
import io.gravitee.apim.infra.json.jackson.JacksonJsonDiffProcessor;
import io.gravitee.common.utils.TimeProvider;
import io.gravitee.definition.model.DefinitionVersion;
import io.gravitee.definition.model.federation.FederatedApi;
import io.gravitee.definition.model.federation.FederatedPlan;
import io.gravitee.definition.model.federation.SubscriptionParameter;
import io.gravitee.definition.model.v4.plan.PlanSecurity;
import io.gravitee.rest.api.model.BaseApplicationEntity;
import io.gravitee.rest.api.model.context.OriginContext;
import io.gravitee.rest.api.service.exceptions.SubscriptionNotFoundException;
import io.reactivex.rxjava3.core.Single;
import java.time.Duration;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class RecreateFederatedAccessUseCaseTest {

    private static final String INTEGRATION_ID = "integration-id";
    private static final String SUBSCRIPTION_ID = "subscription-id";
    private static final String API_ID = "api-id";
    private static final String CN = "consumer_alpha";
    private static final AuditInfo AUDIT_INFO = AuditInfoFixtures.anAuditInfo("organization-id", "environment-id", "user-id");
    private static final IntegrationAgentState CONNECTED = IntegrationAgentState.initial().connected(
        Set.of(IntegrationAgentState.IDENTITY, IntegrationAgentState.MTLS),
        "solace-org"
    );
    private static final String PRODUCT_ID = "product-1";

    private final SubscriptionCrudServiceInMemory subscriptionCrudService = new SubscriptionCrudServiceInMemory();
    private final FederatedSubscriptionStatusCrudServiceInMemory statusCrudService = new FederatedSubscriptionStatusCrudServiceInMemory();
    private final ApiCrudServiceInMemory apiCrudService = new ApiCrudServiceInMemory();
    private final PlanCrudServiceInMemory planCrudService = new PlanCrudServiceInMemory();
    private final ApplicationCrudServiceInMemory applicationCrudService = new ApplicationCrudServiceInMemory();
    private final IntegrationCrudServiceInMemory integrationCrudService = new IntegrationCrudServiceInMemory();
    private final IntegrationAgentInMemory integrationAgent = new IntegrationAgentInMemory();
    private final AuditCrudServiceInMemory auditCrudService = new AuditCrudServiceInMemory();
    private final MetadataCrudServiceInMemory metadataCrudService = new MetadataCrudServiceInMemory();
    private RecreateFederatedAccessUseCase useCase;

    @BeforeEach
    void setUp() {
        useCase = useCaseWith(integrationAgent);
        metadataCrudService.initWith(
            List.of(
                Metadata.builder()
                    .key("solace_eventProduct")
                    .referenceType(Metadata.ReferenceType.API)
                    .referenceId(API_ID)
                    .value(PRODUCT_ID)
                    .build()
            )
        );
        apiCrudService.initWith(List.of(api("environment-id")));
        planCrudService.initWith(List.of(plan("mtls")));
        applicationCrudService.initWith(List.of(ApplicationModelFixtures.anApplicationEntity().toBuilder().id("application-id").build()));
        givenBasicAuth("DISABLED");
        integrationAgent.configureSubscriptionIdentityFor(
            INTEGRATION_ID,
            new IntegrationSubscription.Identity("registration-2", "access-request-2", "solace-org")
        );
        subscriptionCrudService.initWith(List.of(subscription(CN, "registration-1")));
        statusCrudService.initWith(List.of(status(FederatedSubscriptionStatus.Status.NOT_FOUND)));
    }

    @AfterEach
    void tearDown() {
        integrationAgent.reset();
        metadataCrudService.reset();
    }

    @Test
    void should_send_the_recorded_cn_again_and_record_the_new_identity() {
        var output = useCase.execute(input());

        assertThat(integrationAgent.sentSubscriptionParameters()).containsExactly(
            SubscriptionParameter.mtls(CN, plan("mtls").getFederatedPlanDefinition())
        );
        var stored = subscriptionCrudService.get(SUBSCRIPTION_ID);
        assertThat(output.subscription()).isEqualTo(stored);
        assertThat(stored.getStatus()).isEqualTo(SubscriptionEntity.Status.ACCEPTED);
        assertThat(stored.getMetadata())
            .containsEntry("registrationId", "registration-2")
            .containsEntry("accessRequestId", "access-request-2")
            .containsEntry("identityConfirmed", "true")
            .containsEntry("subscribeCommandSentAt", "1");
        assertThat(statusCrudService.findBySubscriptionId(SUBSCRIPTION_ID).orElseThrow()).satisfies(status -> {
            assertThat(status.status()).isNull();
            assertThat(status.notifiedStatus()).isNull();
            assertThat(status.unknown()).isTrue();
        });
        assertThat(auditCrudService.storage())
            .singleElement()
            .satisfies(audit -> {
                assertThat(audit.getEvent()).isEqualTo("SUBSCRIPTION_ACCESS_RECREATED");
                assertThat(audit.getPatch()).contains("access-request-2");
            });
    }

    @Test
    void should_keep_the_subscription_values_when_recording_the_new_identity() {
        var withValues = subscription(CN, "registration-1");
        var metadata = new HashMap<>(withValues.getMetadata());
        metadata.put("region", "EU");
        subscriptionCrudService.initWith(List.of(withValues.toBuilder().metadata(metadata).build()));

        useCase.execute(input());

        assertThat(subscriptionCrudService.get(SUBSCRIPTION_ID).getMetadata())
            .containsEntry("region", "EU")
            .containsEntry("registrationId", "registration-2");
    }

    @Test
    void should_drop_the_old_access_request_when_solace_returns_a_registration_without_one() {
        integrationAgent.configureSubscriptionIdentityFor(
            INTEGRATION_ID,
            new IntegrationSubscription.Identity("registration-2", null, "solace-org")
        );

        useCase.execute(input());

        assertThat(subscriptionCrudService.get(SUBSCRIPTION_ID).getMetadata())
            .containsEntry("registrationId", "registration-2")
            .doesNotContainKey("accessRequestId");
    }

    @Test
    void should_keep_the_marks_apim_wrote_when_solace_returns_others() {
        integrationAgent.configureSubscriptionMetadataFor(INTEGRATION_ID, Map.of("subscribeCommandSentAt", "999"));

        useCase.execute(input());

        assertThat(subscriptionCrudService.get(SUBSCRIPTION_ID).getMetadata()).containsEntry("subscribeCommandSentAt", "1");
    }

    @Test
    void should_keep_the_recorded_identity_when_solace_returns_none() {
        integrationAgent.configureSubscriptionIdentityFor(INTEGRATION_ID, null);

        useCase.execute(input());

        assertThat(subscriptionCrudService.get(SUBSCRIPTION_ID).getMetadata())
            .containsEntry("registrationId", "registration-1")
            .containsEntry("accessRequestId", "access-request-1")
            .containsEntry("identityConfirmed", "true");
    }

    @Test
    void should_refuse_a_second_recreation_until_the_access_is_read_again() {
        useCase.execute(input());

        assertThatThrownBy(() -> useCase.execute(input()))
            .isInstanceOf(ValidationDomainException.class)
            .hasMessage(RecreateFederatedAccessUseCase.NOT_RECREATABLE_MESSAGE);
        assertThat(integrationAgent.sentSubscriptionParameters()).hasSize(1);
    }

    @Test
    void should_send_the_recorded_client_id_of_an_oauth2_subscription() {
        givenPlan("oauth2");
        subscriptionCrudService.initWith(List.of(subscription(null, "client-id")));

        useCase.execute(input());

        assertThat(integrationAgent.sentSubscriptionParameters()).containsExactly(
            SubscriptionParameter.oAuth("client-id", plan("oauth2").getFederatedPlanDefinition())
        );
    }

    @Test
    void should_refuse_an_oauth2_subscription_whose_application_changed_its_client_id() {
        givenPlan("oauth2");
        subscriptionCrudService.initWith(List.of(subscription(null, "previous-client-id")));

        assertRefused(RecreateFederatedAccessUseCase.CLIENT_ID_CHANGED_MESSAGE);
    }

    @Test
    void should_refuse_an_api_key_subscription() {
        givenPlan("api-key");

        assertRefused("Only the access of an OAuth2 or mTLS subscription can be recreated");
    }

    @Test
    void should_refuse_a_second_recreation_while_the_first_waits_for_the_agent() {
        var second = new AtomicReference<Throwable>();
        useCase = useCaseWith(
            new IntegrationAgentInMemory() {
                @Override
                public Single<IntegrationSubscription> subscribe(
                    String integrationId,
                    FederatedApi api,
                    SubscriptionParameter parameter,
                    SubscriptionEntity subscription,
                    BaseApplicationEntity application,
                    Map<String, String> providerMetadata
                ) {
                    if (second.get() == null) {
                        second.set(new IllegalStateException("the second recreation was sent"));
                        second.set(catchThrowable(() -> useCase.execute(input())));
                    }
                    return super.subscribe(integrationId, api, parameter, subscription, application, providerMetadata);
                }
            }
        );

        useCase.execute(input());

        assertThat(second.get())
            .isInstanceOf(FederatedAccessRecreationInFlightException.class)
            .hasMessage(FederatedAccessRecreationInFlightException.MESSAGE);
        assertThat(subscriptionCrudService.get(SUBSCRIPTION_ID).getMetadata()).doesNotContainKey("recreateRequestedAt");
    }

    @Test
    void should_refuse_a_recreation_checked_before_another_one_was_sent() {
        useCase = useCaseWith(
            new IntegrationAgentInMemory() {
                @Override
                public Single<Status> getAgentStatusFor(String integrationId) {
                    givenRecreateRequested(Duration.ZERO);
                    return super.getAgentStatusFor(integrationId);
                }
            }
        );

        assertRefused(FederatedAccessRecreationInFlightException.MESSAGE);

        assertThat(subscriptionCrudService.get(SUBSCRIPTION_ID).getMetadata()).containsKey("recreateRequestedAt");
    }

    @Test
    void should_refuse_a_recreation_checked_before_another_one_ended() {
        var first = new AtomicReference<RecreateFederatedAccessUseCase.Output>();
        var agent = new IntegrationAgentInMemory() {
            @Override
            public Single<Status> getAgentStatusFor(String integrationId) {
                if (first.get() == null) {
                    first.set(new RecreateFederatedAccessUseCase.Output(null));
                    first.set(useCase.execute(input()));
                }
                return super.getAgentStatusFor(integrationId);
            }
        };
        useCase = useCaseWith(agent);

        var thrown = catchThrowable(() -> useCase.execute(input()));

        assertThat(thrown).isInstanceOf(ValidationDomainException.class).hasMessage(RecreateFederatedAccessUseCase.NOT_RECREATABLE_MESSAGE);
        assertThat(first.get().subscription()).isNotNull();
        assertThat(agent.sentSubscriptionParameters()).hasSize(1);
    }

    @Test
    void should_let_the_access_be_recreated_again_when_the_command_cannot_be_sent() {
        useCase = useCaseWith(
            new IntegrationAgentInMemory() {
                @Override
                public Single<IntegrationSubscription> subscribe(
                    String integrationId,
                    FederatedApi api,
                    SubscriptionParameter parameter,
                    SubscriptionEntity subscription,
                    BaseApplicationEntity application,
                    Map<String, String> providerMetadata
                ) {
                    throw new IllegalStateException("not sent");
                }
            }
        );

        assertRefused(RecreateFederatedAccessUseCase.FAILED_MESSAGE + "not sent");

        assertThat(subscriptionCrudService.get(SUBSCRIPTION_ID).getMetadata()).doesNotContainKey("recreateRequestedAt");
    }

    @Test
    void should_refuse_a_recreation_whose_mark_another_node_replaced() {
        useCase = useCaseWith(
            integrationAgent,
            new SubscriptionCrudServiceInMemory() {
                @Override
                public SubscriptionEntity update(SubscriptionEntity subscription) {
                    var updated = super.update(subscription);
                    return FederatedSubscriptionMetadata.has(subscription, "recreateRequestedAt")
                        ? super.update(FederatedSubscriptionMetadata.with(updated, Map.of("recreateRequestedAt", "1")))
                        : updated;
                }
            }
        );

        var thrown = catchThrowable(() -> useCase.execute(input()));

        assertThat(thrown).isInstanceOf(FederatedAccessRecreationInFlightException.class);
        assertThat(integrationAgent.sentSubscriptionParameters()).isEmpty();
    }

    @Test
    void should_refuse_before_holding_while_another_recreation_waits_for_the_agent() {
        givenBasicAuth("ENABLED");
        givenRecreateRequested(Duration.ofMinutes(4));

        assertRefused(FederatedAccessRecreationInFlightException.MESSAGE);

        assertThat(subscriptionCrudService.get(SUBSCRIPTION_ID).getMetadata()).doesNotContainKey("heldReason");
    }

    @Test
    void should_recreate_again_once_the_agent_can_no_longer_answer_the_first() {
        givenRecreateRequested(Duration.ofMinutes(6));

        useCase.execute(input());

        assertThat(integrationAgent.sentSubscriptionParameters()).hasSize(1);
        assertThat(subscriptionCrudService.get(SUBSCRIPTION_ID).getMetadata()).doesNotContainKey("recreateRequestedAt");
    }

    @Test
    void should_keep_everything_and_show_the_error_when_solace_fails() {
        integrationAgent.configureSubscriptionFailureFor(INTEGRATION_ID, new RuntimeException("quota\u0007 reached"));

        var thrown = catchThrowable(() -> useCase.execute(input()));

        assertThat(thrown)
            .isInstanceOf(ValidationDomainException.class)
            .hasMessage(RecreateFederatedAccessUseCase.FAILED_MESSAGE + "quota reached");
        assertThat(subscriptionCrudService.get(SUBSCRIPTION_ID)).isEqualTo(subscription(CN, "registration-1"));
        assertThat(statusCrudService.findBySubscriptionId(SUBSCRIPTION_ID).orElseThrow()).isEqualTo(
            status(FederatedSubscriptionStatus.Status.NOT_FOUND)
        );
        assertThat(auditCrudService.storage()).isEmpty();
    }

    @Test
    void should_not_find_a_subscription_of_another_api() {
        var thrown = catchThrowable(() ->
            useCase.execute(new RecreateFederatedAccessUseCase.Input("other-api", SUBSCRIPTION_ID, AUDIT_INFO))
        );

        assertThat(thrown).isInstanceOf(SubscriptionNotFoundException.class);
        assertThat(integrationAgent.sentSubscriptionParameters()).isEmpty();
    }

    @Test
    void should_not_find_a_subscription_of_an_api_in_another_environment() {
        apiCrudService.initWith(List.of(api("another-environment-id")));

        var thrown = catchThrowable(() -> useCase.execute(input()));

        assertThat(thrown).isInstanceOf(SubscriptionNotFoundException.class);
        assertThat(integrationAgent.sentSubscriptionParameters()).isEmpty();
        assertThat(auditCrudService.storage()).isEmpty();
    }

    @Test
    void should_refuse_a_subscription_being_closed() {
        var metadata = new HashMap<>(subscription(CN, "registration-1").getMetadata());
        metadata.put("closeRequestedAt", "1");
        subscriptionCrudService.initWith(List.of(subscription(CN, "registration-1").toBuilder().metadata(metadata).build()));

        assertRefused(RecreateFederatedAccessUseCase.CLOSE_REQUESTED_MESSAGE);
    }

    @Test
    void should_send_the_command_when_the_agent_status_cannot_be_read() {
        integrationAgent.configureUnansweredStatusFor(INTEGRATION_ID);

        useCase.execute(input());

        assertThat(integrationAgent.sentSubscriptionParameters()).hasSize(1);
    }

    @ParameterizedTest
    @EnumSource(value = FederatedSubscriptionStatus.Status.class, names = "NOT_FOUND", mode = EnumSource.Mode.EXCLUDE)
    void should_refuse_an_access_not_shown_not_found(FederatedSubscriptionStatus.Status shown) {
        statusCrudService.initWith(List.of(status(shown)));

        assertRefused(RecreateFederatedAccessUseCase.NOT_RECREATABLE_MESSAGE);
    }

    @Test
    void should_refuse_an_access_shown_unknown() {
        statusCrudService.initWith(
            List.of(status(FederatedSubscriptionStatus.Status.NOT_FOUND).toBuilder().unreadableSince(new Date()).build())
        );

        assertRefused(RecreateFederatedAccessUseCase.NOT_RECREATABLE_MESSAGE);
    }

    @Test
    void should_refuse_a_subscription_without_status() {
        statusCrudService.reset();

        assertRefused(RecreateFederatedAccessUseCase.NOT_RECREATABLE_MESSAGE);
    }

    @Test
    void should_refuse_a_paused_subscription() {
        subscriptionCrudService.initWith(
            List.of(subscription(CN, "registration-1").toBuilder().status(SubscriptionEntity.Status.PAUSED).build())
        );

        assertRefused(RecreateFederatedAccessUseCase.NOT_RECREATABLE_MESSAGE);
    }

    @Test
    void should_refuse_a_subscription_whose_identity_is_not_confirmed() {
        var metadata = new HashMap<>(subscription(CN, "registration-1").getMetadata());
        metadata.put("identityConfirmed", "false");
        subscriptionCrudService.initWith(List.of(subscription(CN, "registration-1").toBuilder().metadata(metadata).build()));

        assertRefused(RecreateFederatedAccessUseCase.NOT_RECREATABLE_MESSAGE);
    }

    @Test
    void should_refuse_an_mtls_subscription_without_cn() {
        subscriptionCrudService.initWith(List.of(subscription(null, "registration-1")));

        assertRefused(RecreateFederatedAccessUseCase.NOT_RECREATABLE_MESSAGE);
    }

    @Test
    void should_refuse_while_the_agent_is_offline() {
        integrationAgent.configureAgentFor(INTEGRATION_ID, IntegrationAgent.Status.DISCONNECTED);

        assertRefused(RecreateFederatedAccessUseCase.AGENT_NOT_CONNECTED_MESSAGE);
    }

    @Test
    void should_refuse_while_the_integration_is_held() {
        integrationCrudService.initWith(
            List.of(
                IntegrationFixture.anApiIntegration().withAgentState(
                    IntegrationAgentState.initial().connected(Set.of(IntegrationAgentState.IDENTITY, IntegrationAgentState.MTLS), null)
                )
            )
        );

        assertAgentRefused(IntegrationAgentState.ORGANIZATION_UNREADABLE_MESSAGE);
    }

    @Test
    void should_hold_an_mtls_recreate_while_a_broker_of_the_product_has_basic_auth_enabled() {
        givenBasicAuth("ENABLED");
        var reason =
            "certificate-only access is not confirmed: Certificate-only not enforced: basic authentication enabled on Message VPN ms-1";

        assertRefused(RecreateFederatedAccessUseCase.HELD_MESSAGE + reason + FederatedMtlsApprovalHeldException.RETRIED);
        assertThat(subscriptionCrudService.get(SUBSCRIPTION_ID).getMetadata())
            .containsEntry("heldReason", reason)
            .containsEntry("heldBy", "user-id")
            .containsKey("heldSince");
    }

    @Test
    void should_refuse_without_holding_while_the_agent_is_offline_on_a_held_product() {
        givenBasicAuth("ENABLED");
        integrationAgent.configureAgentFor(INTEGRATION_ID, IntegrationAgent.Status.DISCONNECTED);

        assertRefused(RecreateFederatedAccessUseCase.AGENT_NOT_CONNECTED_MESSAGE);
        assertThat(subscriptionCrudService.get(SUBSCRIPTION_ID).getMetadata()).doesNotContainKey("heldReason");
    }

    @Test
    void should_refuse_without_holding_an_mtls_subscription_without_cn_on_a_held_product() {
        givenBasicAuth("ENABLED");
        subscriptionCrudService.initWith(List.of(subscription(null, "registration-1")));

        assertRefused(RecreateFederatedAccessUseCase.NOT_RECREATABLE_MESSAGE);
        assertThat(subscriptionCrudService.get(SUBSCRIPTION_ID).getMetadata()).doesNotContainKey("heldReason");
    }

    @Test
    void should_end_the_hold_of_a_recreate_once_sent() {
        subscriptionCrudService.initWith(
            List.of(FederatedSubscriptionMetadata.held(subscription(CN, "registration-1"), "held", "user-id"))
        );

        useCase.execute(input());

        assertThat(subscriptionCrudService.get(SUBSCRIPTION_ID).getMetadata())
            .doesNotContainKeys("heldReason", "heldSince", "heldBy")
            .containsEntry("subscribeCommandSentAt", "1");
    }

    @Test
    void should_recreate_an_oauth2_access_whatever_the_brokers_of_the_product() {
        givenBasicAuth("ENABLED");
        givenPlan("oauth2");
        subscriptionCrudService.initWith(List.of(subscription(null, "client-id")));

        useCase.execute(input());

        assertThat(integrationAgent.sentSubscriptionParameters()).containsExactly(
            SubscriptionParameter.oAuth("client-id", plan("oauth2").getFederatedPlanDefinition())
        );
    }

    private void givenBasicAuth(String basicAuth) {
        var broker = new IntegrationAgentState.Broker("ms-1", "cloud-1", "EXISTS", basicAuth, "REACHABLE", null, null);
        integrationCrudService.reset();
        integrationCrudService.initWith(
            List.of(IntegrationFixture.anApiIntegration().withAgentState(CONNECTED.withBrokers(Map.of(PRODUCT_ID, List.of(broker)))))
        );
    }

    @Test
    void should_refuse_while_the_agent_is_downgraded() {
        givenPlan("oauth2");
        subscriptionCrudService.initWith(List.of(subscription(null, "client-id")));
        integrationCrudService.initWith(List.of(IntegrationFixture.anApiIntegration().withAgentState(CONNECTED.connected(Set.of(), null))));

        assertAgentRefused(IntegrationAgentState.AGENT_DOWNGRADED_MESSAGE);
    }

    @Test
    void should_refuse_an_mtls_subscription_while_the_agent_does_not_support_mtls() {
        integrationCrudService.initWith(
            List.of(
                IntegrationFixture.anApiIntegration().withAgentState(
                    IntegrationAgentState.initial().connected(Set.of(IntegrationAgentState.IDENTITY), "solace-org")
                )
            )
        );

        assertAgentRefused(IntegrationAgentState.MTLS_NOT_SUPPORTED_MESSAGE);
    }

    private RecreateFederatedAccessUseCase useCaseWith(IntegrationAgentInMemory agent) {
        return useCaseWith(agent, subscriptionCrudService);
    }

    private RecreateFederatedAccessUseCase useCaseWith(IntegrationAgentInMemory agent, SubscriptionCrudServiceInMemory subscriptions) {
        subscriptions.initWith(List.of(subscription(CN, "registration-1")));
        var auditDomainService = new AuditDomainService(auditCrudService, new UserCrudServiceInMemory(), new JacksonJsonDiffProcessor());
        return new RecreateFederatedAccessUseCase(
            subscriptions,
            statusCrudService,
            apiCrudService,
            planCrudService,
            applicationCrudService,
            metadataCrudService,
            integrationCrudService,
            agent,
            new ClosedByProviderAccessDomainService(statusCrudService, auditDomainService),
            new CertificateOnlyAccessDomainService(planCrudService, apiCrudService, integrationCrudService)
        );
    }

    private void givenRecreateRequested(Duration ago) {
        var requestedAt = String.valueOf(TimeProvider.instantNow().minus(ago).toEpochMilli());
        subscriptionCrudService.initWith(
            List.of(FederatedSubscriptionMetadata.with(subscription(CN, "registration-1"), Map.of("recreateRequestedAt", requestedAt)))
        );
    }

    private void assertRefused(String message) {
        var thrown = catchThrowable(() -> useCase.execute(input()));

        assertThat(thrown).isInstanceOf(ValidationDomainException.class).hasMessage(message);
        assertThat(integrationAgent.sentSubscriptionParameters()).isEmpty();
        assertThat(auditCrudService.storage()).isEmpty();
    }

    private void assertAgentRefused(String message) {
        var thrown = catchThrowable(() -> useCase.execute(input()));

        assertThat(thrown).isInstanceOf(IntegrationAgentRefusedException.class).hasMessageContaining(message);
        assertThat(integrationAgent.sentSubscriptionParameters()).isEmpty();
    }

    private void givenPlan(String securityType) {
        planCrudService.reset();
        planCrudService.initWith(List.of(plan(securityType)));
    }

    private static RecreateFederatedAccessUseCase.Input input() {
        return new RecreateFederatedAccessUseCase.Input(API_ID, SUBSCRIPTION_ID, AUDIT_INFO);
    }

    private static Plan plan(String securityType) {
        return PlanFixtures.HttpV4.anApiKey()
            .toBuilder()
            .id("plan-id")
            .apiId(API_ID)
            .referenceId(API_ID)
            .definitionVersion(DefinitionVersion.FEDERATED)
            .federatedPlanDefinition(
                FederatedPlan.builder().stableId(PRODUCT_ID).security(PlanSecurity.builder().type(securityType).build()).build()
            )
            .build();
    }

    private static Api api(String environmentId) {
        return Api.builder().id(API_ID).environmentId(environmentId).originContext(new OriginContext.Integration(INTEGRATION_ID)).build();
    }

    private static SubscriptionEntity subscription(String commonName, String registrationId) {
        return SubscriptionFixtures.aSubscription()
            .toBuilder()
            .id(SUBSCRIPTION_ID)
            .federatedMtlsCommonName(commonName)
            .metadata(
                Map.of(
                    "registrationId",
                    registrationId,
                    "accessRequestId",
                    "access-request-1",
                    "identityConfirmed",
                    "true",
                    "subscribeCommandSentAt",
                    "1"
                )
            )
            .build();
    }

    private static FederatedSubscriptionStatus status(FederatedSubscriptionStatus.Status shown) {
        return FederatedSubscriptionStatus.builder()
            .subscriptionId(SUBSCRIPTION_ID)
            .integrationId(INTEGRATION_ID)
            .organizationId("solace-org")
            .status(shown)
            .lastReadAt(new Date(1_000))
            .build();
    }
}
