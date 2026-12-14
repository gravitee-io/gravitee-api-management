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
package io.gravitee.apim.infra.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import fixtures.core.model.IntegrationFixture;
import fixtures.definition.ApiDefinitionFixtures;
import fixtures.definition.PlanFixtures;
import inmemory.IntegrationCrudServiceInMemory;
import io.gravitee.apim.core.exception.TechnicalDomainException;
import io.gravitee.apim.core.integration.crud_service.IntegrationCrudService;
import io.gravitee.apim.core.integration.exception.IntegrationAgentRefusedException;
import io.gravitee.apim.core.integration.exception.IntegrationDiscoveryException;
import io.gravitee.apim.core.integration.exception.IntegrationIngestionException;
import io.gravitee.apim.core.integration.exception.IntegrationSubscriptionException;
import io.gravitee.apim.core.integration.model.DiscoveredApis;
import io.gravitee.apim.core.integration.model.IngestStarted;
import io.gravitee.apim.core.integration.model.Integration;
import io.gravitee.apim.core.integration.model.IntegrationAgentState;
import io.gravitee.apim.core.integration.model.IntegrationApi;
import io.gravitee.apim.core.integration.model.IntegrationSubscription;
import io.gravitee.apim.core.integration.model.WatchedEntry;
import io.gravitee.apim.core.integration.service_provider.IntegrationAgent;
import io.gravitee.apim.core.subscription.model.FederatedSubscriptionMetadata;
import io.gravitee.apim.core.subscription.model.SubscriptionEntity;
import io.gravitee.common.utils.TimeProvider;
import io.gravitee.definition.model.federation.SubscriptionParameter;
import io.gravitee.definition.model.v4.plan.PlanSecurity;
import io.gravitee.exchange.api.channel.exception.ChannelNoReplyException;
import io.gravitee.exchange.api.command.Command;
import io.gravitee.exchange.api.controller.ExchangeController;
import io.gravitee.exchange.api.controller.metrics.ChannelMetric;
import io.gravitee.integration.api.command.discover.DiscoverCommand;
import io.gravitee.integration.api.command.discover.DiscoverReply;
import io.gravitee.integration.api.command.hello.HelloCommand;
import io.gravitee.integration.api.command.ingest.StartIngestCommand;
import io.gravitee.integration.api.command.ingest.StartIngestReply;
import io.gravitee.integration.api.command.subscribe.SubscribeCommand;
import io.gravitee.integration.api.command.subscribe.SubscribeReply;
import io.gravitee.integration.api.command.unsubscribe.UnsubscribeCommand;
import io.gravitee.integration.api.command.unsubscribe.UnsubscribeReply;
import io.gravitee.integration.api.command.watch.WatchCommand;
import io.gravitee.integration.api.command.watch.WatchReply;
import io.gravitee.integration.api.model.*;
import io.gravitee.node.api.cache.CacheConfiguration;
import io.gravitee.node.api.cache.CacheManager;
import io.gravitee.node.plugin.cache.common.InMemoryCache;
import io.gravitee.rest.api.model.BaseApplicationEntity;
import io.reactivex.rxjava3.core.Completable;
import io.reactivex.rxjava3.core.Flowable;
import io.reactivex.rxjava3.core.Single;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class IntegrationAgentImplTest {

    private static final String INTEGRATION_ID = "integration-id";
    private static final String JOB_ID = "job-id";
    private static final String API_ID = "gravitee-api-id";

    @Mock
    ExchangeController controller;

    IntegrationAgentCapabilities agentCapabilities;
    IntegrationCrudServiceInMemory integrationCrudService = new IntegrationCrudServiceInMemory();

    IntegrationAgentImpl agent;

    @AfterEach
    void resetClock() {
        TimeProvider.overrideClock(Clock.systemDefaultZone());
    }

    @BeforeEach
    void setUp() {
        var cacheManager = mock(CacheManager.class);
        lenient()
            .when(cacheManager.getOrCreateCache(eq(IntegrationAgentCapabilities.CACHE_NAME), any(CacheConfiguration.class)))
            .thenReturn(new InMemoryCache<>(IntegrationAgentCapabilities.CACHE_NAME, CacheConfiguration.builder().build()));
        agentCapabilities = new IntegrationAgentCapabilities(cacheManager);
        agent = agentWith(Optional.of(controller));
    }

    private IntegrationAgentImpl agentWith(Optional<ExchangeController> exchangeController) {
        return new IntegrationAgentImpl(exchangeController, agentCapabilities, integrationCrudService);
    }

    private void givenIntegrationOfProvider(String provider) {
        var integration = IntegrationFixture.anApiIntegration();
        integrationCrudService.initWith(
            List.of(
                new Integration.ApiIntegration(
                    INTEGRATION_ID,
                    integration.name(),
                    integration.description(),
                    provider,
                    integration.environmentId(),
                    integration.createdAt(),
                    integration.updatedAt(),
                    integration.groups()
                )
            )
        );
    }

    @Nested
    class GetAgentStatus {

        @Test
        void should_return_connected_when_an_active_channel_exist() {
            when(controller.channelsMetricsForTarget(INTEGRATION_ID)).thenReturn(
                Flowable.just(ChannelMetric.builder().id("c1").targetId(INTEGRATION_ID).active(true).primary(true).build())
            );

            agent.getAgentStatusFor(INTEGRATION_ID).test().awaitDone(10, TimeUnit.SECONDS).assertValue(IntegrationAgent.Status.CONNECTED);
        }

        @Test
        void should_return_disconnected_when_no_active_channel_exist() {
            when(controller.channelsMetricsForTarget(INTEGRATION_ID)).thenReturn(
                Flowable.just(
                    ChannelMetric.builder().id("c1").targetId(INTEGRATION_ID).active(false).primary(false).build(),
                    ChannelMetric.builder().id("c2").targetId(INTEGRATION_ID).active(false).primary(false).build()
                )
            );

            agent
                .getAgentStatusFor(INTEGRATION_ID)
                .test()
                .awaitDone(10, TimeUnit.SECONDS)
                .assertValue(IntegrationAgent.Status.DISCONNECTED);
        }

        @Test
        void should_return_disconnected_when_no_channel_metrics_exist() {
            when(controller.channelsMetricsForTarget(INTEGRATION_ID)).thenReturn(Flowable.empty());

            agent
                .getAgentStatusFor(INTEGRATION_ID)
                .test()
                .awaitDone(10, TimeUnit.SECONDS)
                .assertValue(IntegrationAgent.Status.DISCONNECTED);
        }
    }

    @Nested
    class StartIngest {

        @BeforeEach
        void setUp() {
            lenient().when(controller.sendCommand(any(), any())).thenReturn(Single.just(new StartIngestReply("command-id", JOB_ID, 10L)));
        }

        @Test
        void should_send_command_to_fetch_all_assets() {
            agent.startIngest(INTEGRATION_ID, JOB_ID, List.of()).test().awaitDone(10, TimeUnit.SECONDS);

            var captor = ArgumentCaptor.forClass(Command.class);
            Mockito.verify(controller).sendCommand(captor.capture(), eq(INTEGRATION_ID));

            assertThat(captor.getValue())
                .isInstanceOf(StartIngestCommand.class)
                .extracting(Command::getPayload)
                .isEqualTo(new StartIngestCommand.Payload(JOB_ID, List.of()));
        }

        @Test
        void should_send_command_to_fetch_some_assets() {
            agent.startIngest(INTEGRATION_ID, JOB_ID, List.of("1", "2", "3")).test().awaitDone(10, TimeUnit.SECONDS);

            var captor = ArgumentCaptor.forClass(Command.class);
            Mockito.verify(controller).sendCommand(captor.capture(), eq(INTEGRATION_ID));

            assertThat(captor.getValue())
                .isInstanceOf(StartIngestCommand.class)
                .extracting(Command::getPayload)
                .isEqualTo(new StartIngestCommand.Payload(JOB_ID, List.of("1", "2", "3")));
        }

        @Test
        void should_return_ingest_started() {
            agent
                .startIngest(INTEGRATION_ID, JOB_ID, List.of())
                .test()
                .awaitDone(10, TimeUnit.SECONDS)
                .assertValue(result -> {
                    assertThat(result).isEqualTo(new IngestStarted(JOB_ID, 10L));
                    return true;
                });
        }

        @Test
        void should_throw_when_command_fails() {
            when(controller.sendCommand(any(), any())).thenReturn(Single.just(new StartIngestReply("command-id", "Fail to start ingest")));

            agent
                .startIngest(INTEGRATION_ID, JOB_ID, List.of())
                .test()
                .awaitDone(10, TimeUnit.SECONDS)
                .assertError(error -> {
                    assertThat(error).isInstanceOf(IntegrationIngestionException.class).hasMessage("Fail to start ingest");
                    return true;
                });
        }

        @Test
        void should_throw_when_no_controller() {
            agent = agentWith(Optional.empty());
            agent
                .startIngest(INTEGRATION_ID, JOB_ID, List.of())
                .test()
                .awaitDone(10, TimeUnit.SECONDS)
                .assertError(error -> {
                    assertThat(error).isInstanceOf(TechnicalDomainException.class).hasMessage("Federation feature not enabled");
                    return true;
                });
        }
    }

    @Nested
    class Subscribe {

        static final String SUBSCRIPTION_ID = "subscription-id";
        static final SubscriptionEntity SUBSCRIPTION = SubscriptionEntity.builder().id(SUBSCRIPTION_ID).build();
        static final String APPLICATION_ID = "application-id";
        static final String APPLICATION_NAME = "application-name";
        static final BaseApplicationEntity APPLICATION = BaseApplicationEntity.builder().id(APPLICATION_ID).name(APPLICATION_NAME).build();

        @Captor
        ArgumentCaptor<SubscribeCommand> subscribeCommandCaptor;

        @BeforeEach
        void setUp() {
            lenient()
                .when(controller.channelsMetricsForTarget(INTEGRATION_ID))
                .thenReturn(Flowable.just(ChannelMetric.builder().id("c1").targetId(INTEGRATION_ID).active(true).primary(true).build()));
            lenient()
                .when(controller.sendCommand(subscribeCommandCaptor.capture(), any()))
                .thenReturn(
                    Single.just(
                        new SubscribeReply(
                            "command-id",
                            SubscriptionResult.builder().apiKey("my-api-key").metadata(Map.of("key", "value")).build()
                        )
                    )
                );
        }

        @Test
        void should_send_command_to_subscribe_for_apikey() {
            var subscriptionParameter = new SubscriptionParameter.ApiKey(
                PlanFixtures.aFederatedPlan().toBuilder().providerId("plan-provider-id").build()
            );
            agent
                .subscribe(
                    INTEGRATION_ID,
                    ApiDefinitionFixtures.aFederatedApi().toBuilder().id("gravitee-api-id").providerId("api-provider-id").build(),
                    subscriptionParameter,
                    SUBSCRIPTION,
                    APPLICATION,
                    Map.of()
                )
                .test()
                .awaitDone(10, TimeUnit.SECONDS);

            var captor = ArgumentCaptor.forClass(Command.class);
            Mockito.verify(controller).sendCommand(captor.capture(), eq(INTEGRATION_ID));
            assertThat(captor.getValue())
                .isInstanceOf(SubscribeCommand.class)
                .extracting(Command::getPayload)
                .isEqualTo(
                    new SubscribeCommand.Payload(
                        "api-provider-id",
                        new Subscription(
                            SUBSCRIPTION_ID,
                            APPLICATION_ID,
                            APPLICATION_NAME,
                            SubscriptionType.API_KEY,
                            Map.of(Subscription.METADATA_PLAN_ID, "plan-provider-id")
                        )
                    )
                );
        }

        @Test
        void should_send_command_to_subscribe_for_oauth() {
            String oAuthClientId = "client-id";
            String planProviderId = "plan-provider-id";
            var subscriptionParameter = new SubscriptionParameter.OAuth(
                oAuthClientId,
                PlanFixtures.aFederatedPlan()
                    .toBuilder()
                    .security(PlanSecurity.builder().type("oauth2").build())
                    .providerId(planProviderId)
                    .build()
            );
            agent
                .subscribe(
                    INTEGRATION_ID,
                    ApiDefinitionFixtures.aFederatedApi()
                        .toBuilder()
                        .id("gravitee-api-id")
                        .providerId("api-provider-id")
                        .server(Map.of("k1", "v1"))
                        .build(),
                    subscriptionParameter,
                    SUBSCRIPTION,
                    APPLICATION,
                    Map.of()
                )
                .test()
                .awaitDone(10, TimeUnit.SECONDS);

            assertThat(subscribeCommandCaptor.getValue())
                .isInstanceOf(SubscribeCommand.class)
                .extracting(Command::getPayload)
                .isEqualTo(
                    new SubscribeCommand.Payload(
                        "api-provider-id",
                        new Subscription(
                            SUBSCRIPTION_ID,
                            APPLICATION_ID,
                            APPLICATION_NAME,
                            SubscriptionType.OAUTH,
                            Map.of(
                                Subscription.METADATA_PLAN_ID,
                                planProviderId,
                                Subscription.METADATA_CONSUMER_KEY,
                                oAuthClientId,
                                "k1",
                                "v1"
                            )
                        )
                    )
                );
        }

        @Test
        void should_send_command_to_subscribe_for_mtls_with_the_common_name_and_its_timing() {
            TimeProvider.overrideClock(Clock.fixed(Instant.parse("2026-12-13T12:00:00Z"), ZoneOffset.UTC));
            var subscriptionParameter = new SubscriptionParameter.Mtls(
                "consumer-alpha",
                PlanFixtures.aFederatedPlan()
                    .toBuilder()
                    .security(PlanSecurity.builder().type("mtls").build())
                    .providerId("plan-provider-id")
                    .build()
            );
            agent
                .subscribe(
                    INTEGRATION_ID,
                    ApiDefinitionFixtures.aFederatedApi().toBuilder().providerId("api-provider-id").server(Map.of()).build(),
                    subscriptionParameter,
                    SUBSCRIPTION,
                    APPLICATION,
                    Map.of()
                )
                .test()
                .awaitDone(10, TimeUnit.SECONDS);

            assertThat(subscribeCommandCaptor.getValue())
                .extracting(Command::getPayload)
                .isEqualTo(
                    new SubscribeCommand.Payload(
                        "api-provider-id",
                        new Subscription(
                            SUBSCRIPTION_ID,
                            APPLICATION_ID,
                            APPLICATION_NAME,
                            SubscriptionType.MTLS,
                            Map.of(Subscription.METADATA_PLAN_ID, "plan-provider-id"),
                            "consumer-alpha"
                        ),
                        Instant.parse("2026-12-13T12:00:00Z").toEpochMilli(),
                        (long) subscribeCommandCaptor.getValue().getReplyTimeoutMs(),
                        null
                    )
                );
            assertThat(subscribeCommandCaptor.getValue().getReplyTimeoutMs()).isEqualTo(Command.COMMAND_REPLY_TIMEOUT_MS);
        }

        @Test
        void should_refuse_an_mtls_subscribe_without_sending_while_the_agent_is_not_connected() {
            when(controller.channelsMetricsForTarget(INTEGRATION_ID)).thenReturn(Flowable.empty());

            subscribe(mtlsParameter())
                .test()
                .awaitDone(10, TimeUnit.SECONDS)
                .assertError(error -> {
                    assertThat(error).isInstanceOf(IntegrationAgentRefusedException.class).hasMessage("the agent is not connected");
                    return true;
                });
            Mockito.verify(controller, Mockito.never()).sendCommand(any(), any());
        }

        @Test
        void should_send_a_subscribe_of_another_plan_type_without_reading_the_agent_status() {
            subscribe(new SubscriptionParameter.ApiKey(PlanFixtures.aFederatedPlan().toBuilder().providerId("plan-provider-id").build()))
                .test()
                .awaitDone(10, TimeUnit.SECONDS)
                .assertComplete();
            Mockito.verify(controller, Mockito.never()).channelsMetricsForTarget(any());
            Mockito.verify(controller).sendCommand(any(), any());
        }

        private SubscriptionParameter.Mtls mtlsParameter() {
            return new SubscriptionParameter.Mtls(
                "consumer-alpha",
                PlanFixtures.aFederatedPlan()
                    .toBuilder()
                    .security(PlanSecurity.builder().type("mtls").build())
                    .providerId("plan-provider-id")
                    .build()
            );
        }

        private Single<IntegrationSubscription> subscribe(SubscriptionParameter subscriptionParameter) {
            return agent.subscribe(
                INTEGRATION_ID,
                ApiDefinitionFixtures.aFederatedApi().toBuilder().providerId("api-provider-id").server(Map.of()).build(),
                subscriptionParameter,
                SUBSCRIPTION,
                APPLICATION,
                Map.of()
            );
        }

        @Test
        void should_return_the_identity_of_an_mtls_subscription() {
            givenReply(
                SubscriptionResult.builder()
                    .metadata(Map.of())
                    .identity(new ProviderIdentity("registration-id", "access-request-id", "organization-id"))
                    .build()
            );

            var result = agent
                .subscribe(
                    INTEGRATION_ID,
                    ApiDefinitionFixtures.aFederatedApi(),
                    new SubscriptionParameter.Mtls(
                        "consumer-alpha",
                        PlanFixtures.aFederatedPlan().toBuilder().security(PlanSecurity.builder().type("mtls").build()).build()
                    ),
                    SUBSCRIPTION,
                    APPLICATION,
                    Map.of()
                )
                .test()
                .awaitDone(10, TimeUnit.SECONDS)
                .values();

            assertThat(result).containsExactly(
                new IntegrationSubscription(
                    INTEGRATION_ID,
                    IntegrationSubscription.Type.MTLS,
                    null,
                    Map.of(),
                    new IntegrationSubscription.Identity("registration-id", "access-request-id", "organization-id")
                )
            );
        }

        @Test
        void should_return_the_identity_of_an_oauth_subscription() {
            givenReply(
                SubscriptionResult.builder()
                    .metadata(Map.of("key", "value"))
                    .identity(new ProviderIdentity("client-id", "subscription-id", "organization-id"))
                    .build()
            );

            var result = agent
                .subscribe(
                    INTEGRATION_ID,
                    ApiDefinitionFixtures.aFederatedApi(),
                    new SubscriptionParameter.OAuth(
                        "client-id",
                        PlanFixtures.aFederatedPlan().toBuilder().security(PlanSecurity.builder().type("oauth2").build()).build()
                    ),
                    SUBSCRIPTION,
                    APPLICATION,
                    Map.of()
                )
                .test()
                .awaitDone(10, TimeUnit.SECONDS)
                .values();

            assertThat(result)
                .singleElement()
                .extracting(IntegrationSubscription::identity)
                .isEqualTo(new IntegrationSubscription.Identity("client-id", "subscription-id", "organization-id"));
        }

        @Test
        void should_record_the_identity_under_the_keys_the_contract_reads_on_a_close() {
            assertThat(
                List.of(
                    IntegrationSubscription.METADATA_REGISTRATION_ID,
                    IntegrationSubscription.METADATA_ACCESS_REQUEST_ID,
                    IntegrationSubscription.METADATA_IDENTITY_CONFIRMED
                )
            ).containsExactly(
                Subscription.METADATA_REGISTRATION_ID,
                Subscription.METADATA_ACCESS_REQUEST_ID,
                Subscription.METADATA_IDENTITY_CONFIRMED
            );
        }

        private void givenReply(SubscriptionResult result) {
            when(controller.sendCommand(subscribeCommandCaptor.capture(), any())).thenReturn(
                Single.just(new SubscribeReply("command-id", result))
            );
        }

        @Test
        void should_return_the_API_Key() {
            var result = agent
                .subscribe(
                    INTEGRATION_ID,
                    ApiDefinitionFixtures.aFederatedApi(),
                    PlanFixtures.subscriptionParameter(),
                    SUBSCRIPTION,
                    APPLICATION,
                    Map.of()
                )
                .test()
                .awaitDone(10, TimeUnit.SECONDS)
                .values();

            assertThat(result)
                .hasSize(1)
                .containsExactly(
                    new IntegrationSubscription(INTEGRATION_ID, IntegrationSubscription.Type.API_KEY, "my-api-key", Map.of("key", "value"))
                );
        }

        @Test
        void should_send_server_map() {
            var result = agent
                .subscribe(
                    INTEGRATION_ID,
                    ApiDefinitionFixtures.aFederatedApi().toBuilder().server(Map.of("k1", "v1")).build(),
                    PlanFixtures.subscriptionParameter(),
                    SUBSCRIPTION,
                    APPLICATION,
                    Map.of()
                )
                .test()
                .awaitDone(10, TimeUnit.SECONDS)
                .values();

            assertThat(subscribeCommandCaptor.getValue().getPayload().subscription().metadata()).containsEntry("k1", "v1");
            assertThat(result)
                .hasSize(1)
                .containsExactly(
                    new IntegrationSubscription(INTEGRATION_ID, IntegrationSubscription.Type.API_KEY, "my-api-key", Map.of("key", "value"))
                );
        }

        @Test
        void should_send_providers_metadata() {
            var result = agent
                .subscribe(
                    INTEGRATION_ID,
                    ApiDefinitionFixtures.aFederatedApi().toBuilder().server(Map.of()).build(),
                    PlanFixtures.subscriptionParameter(),
                    SUBSCRIPTION,
                    APPLICATION,
                    Map.of("provider-metadata-key", "provider-metadata-value")
                )
                .test()
                .awaitDone(10, TimeUnit.SECONDS)
                .values();

            assertThat(subscribeCommandCaptor.getValue().getPayload().subscription().metadata()).containsExactlyInAnyOrderEntriesOf(
                Map.of("planId", "provider-id", "provider-metadata-key", "provider-metadata-value")
            );
            assertThat(result)
                .hasSize(1)
                .containsExactly(
                    new IntegrationSubscription(INTEGRATION_ID, IntegrationSubscription.Type.API_KEY, "my-api-key", Map.of("key", "value"))
                );
        }

        @Test
        void should_send_the_stored_subscription_values_apart_from_metadata() {
            agentCapabilities.register(INTEGRATION_ID, Set.of(HelloCommand.CAPABILITY_SUBSCRIPTION_VALUES));

            agent
                .subscribe(
                    INTEGRATION_ID,
                    ApiDefinitionFixtures.aFederatedApi().toBuilder().id(API_ID).server(Map.of("k1", "v1")).build(),
                    PlanFixtures.subscriptionParameter(),
                    subscriptionWithMetadata(Map.of("airport", "KABQ,KJFK", "region", "EU")),
                    APPLICATION,
                    Map.of()
                )
                .test()
                .awaitDone(10, TimeUnit.SECONDS)
                .assertComplete();

            var payload = subscribeCommandCaptor.getValue().getPayload();
            assertThat(payload.subscriptionValues()).containsExactlyInAnyOrderEntriesOf(Map.of("airport", "KABQ,KJFK", "region", "EU"));
            assertThat(payload.subscription().metadata()).containsExactlyInAnyOrderEntriesOf(
                Map.of(Subscription.METADATA_PLAN_ID, "provider-id", "k1", "v1")
            );
        }

        @Test
        void should_keep_apim_keys_in_metadata_when_a_value_has_the_same_name() {
            agentCapabilities.register(INTEGRATION_ID, Set.of(HelloCommand.CAPABILITY_SUBSCRIPTION_VALUES));

            agent
                .subscribe(
                    INTEGRATION_ID,
                    ApiDefinitionFixtures.aFederatedApi().toBuilder().id(API_ID).build(),
                    PlanFixtures.subscriptionParameter(),
                    subscriptionWithMetadata(
                        Map.of(
                            "airport",
                            "KABQ",
                            Subscription.METADATA_PLAN_ID,
                            "other-plan",
                            Subscription.METADATA_CONSUMER_KEY,
                            "other-key"
                        )
                    ),
                    APPLICATION,
                    Map.of()
                )
                .test()
                .awaitDone(10, TimeUnit.SECONDS)
                .assertComplete();

            var payload = subscribeCommandCaptor.getValue().getPayload();
            assertThat(payload.subscriptionValues()).containsExactlyInAnyOrderEntriesOf(
                Map.of("airport", "KABQ", Subscription.METADATA_PLAN_ID, "other-plan", Subscription.METADATA_CONSUMER_KEY, "other-key")
            );
            assertThat(payload.subscription().metadata()).containsExactlyEntriesOf(Map.of(Subscription.METADATA_PLAN_ID, "provider-id"));
        }

        @Test
        void should_skip_null_values() {
            agentCapabilities.register(INTEGRATION_ID, Set.of(HelloCommand.CAPABILITY_SUBSCRIPTION_VALUES));
            var metadata = new HashMap<String, String>();
            metadata.put("airport", "KABQ");
            metadata.put("region", null);

            agent
                .subscribe(
                    INTEGRATION_ID,
                    ApiDefinitionFixtures.aFederatedApi().toBuilder().id(API_ID).build(),
                    PlanFixtures.subscriptionParameter(),
                    subscriptionWithMetadata(metadata),
                    APPLICATION,
                    Map.of()
                )
                .test()
                .awaitDone(10, TimeUnit.SECONDS)
                .assertComplete();

            assertThat(subscribeCommandCaptor.getValue().getPayload().subscriptionValues()).containsExactlyEntriesOf(
                Map.of("airport", "KABQ")
            );
        }

        @Test
        void should_not_send_the_keys_only_apim_reads() {
            agentCapabilities.register(INTEGRATION_ID, Set.of(HelloCommand.CAPABILITY_SUBSCRIPTION_VALUES));

            agent
                .subscribe(
                    INTEGRATION_ID,
                    ApiDefinitionFixtures.aFederatedApi().toBuilder().id(API_ID).build(),
                    PlanFixtures.subscriptionParameter(),
                    subscriptionWithMetadata(acceptedMetadata(Map.of("region", "EU"))),
                    APPLICATION,
                    Map.of()
                )
                .test()
                .awaitDone(10, TimeUnit.SECONDS)
                .assertComplete();

            assertThat(subscribeCommandCaptor.getValue().getPayload().subscriptionValues()).containsExactlyEntriesOf(
                Map.of("region", "EU")
            );
        }

        @Test
        void should_subscribe_when_only_keys_apim_reads_are_stored_and_the_agent_does_not_support_values() {
            givenIntegrationOfProvider("solace");
            agentCapabilities.register(INTEGRATION_ID, Set.of(HelloCommand.CAPABILITY_MTLS));

            agent
                .subscribe(
                    INTEGRATION_ID,
                    ApiDefinitionFixtures.aFederatedApi().toBuilder().id(API_ID).build(),
                    PlanFixtures.subscriptionParameter(),
                    subscriptionWithMetadata(acceptedMetadata(Map.of())),
                    APPLICATION,
                    Map.of()
                )
                .test()
                .awaitDone(10, TimeUnit.SECONDS)
                .assertComplete();

            assertThat(subscribeCommandCaptor.getValue().getPayload().subscriptionValues()).isNull();
        }

        private static Map<String, String> acceptedMetadata(Map<String, String> values) {
            var metadata = new HashMap<>(values);
            metadata.put(IntegrationSubscription.METADATA_REGISTRATION_ID, "registration-id");
            metadata.put(IntegrationSubscription.METADATA_ACCESS_REQUEST_ID, "access-request-id");
            metadata.put(IntegrationSubscription.METADATA_IDENTITY_CONFIRMED, "true");
            metadata.put(FederatedSubscriptionMetadata.SUBSCRIBE_COMMAND_SENT_AT, "2026-12-01T10:00:00Z");
            return metadata;
        }

        @Test
        void should_not_send_subscription_values_when_the_subscription_has_none() {
            agent
                .subscribe(
                    INTEGRATION_ID,
                    ApiDefinitionFixtures.aFederatedApi().toBuilder().id(API_ID).build(),
                    PlanFixtures.subscriptionParameter(),
                    SUBSCRIPTION,
                    APPLICATION,
                    Map.of()
                )
                .test()
                .awaitDone(10, TimeUnit.SECONDS)
                .assertComplete();

            assertThat(subscribeCommandCaptor.getValue().getPayload().subscriptionValues()).isNull();
        }

        @Test
        void should_reject_subscription_values_when_the_agent_does_not_support_them_and_they_restrict_the_access() {
            givenIntegrationOfProvider("solace");
            agentCapabilities.register(INTEGRATION_ID, Set.of(HelloCommand.CAPABILITY_MTLS));

            agent
                .subscribe(
                    INTEGRATION_ID,
                    ApiDefinitionFixtures.aFederatedApi().toBuilder().id(API_ID).build(),
                    PlanFixtures.subscriptionParameter(),
                    subscriptionWithMetadata(Map.of("airport", "KABQ")),
                    APPLICATION,
                    Map.of()
                )
                .test()
                .awaitDone(10, TimeUnit.SECONDS)
                .assertError(error -> {
                    assertThat(error)
                        .isInstanceOf(IntegrationSubscriptionException.class)
                        .hasMessage(IntegrationAgentImpl.SUBSCRIPTION_VALUES_NOT_SUPPORTED);
                    return true;
                });

            verify(controller, never()).sendCommand(any(), any());
        }

        @Test
        void should_not_send_apim_only_metadata_as_subscription_values() {
            givenIntegrationOfProvider("solace");
            agentCapabilities.register(INTEGRATION_ID, Set.of(HelloCommand.CAPABILITY_MTLS));

            agent
                .subscribe(
                    INTEGRATION_ID,
                    ApiDefinitionFixtures.aFederatedApi().toBuilder().id(API_ID).build(),
                    PlanFixtures.subscriptionParameter(),
                    subscriptionWithMetadata(
                        Map.of(
                            FederatedSubscriptionMetadata.HELD_REASON,
                            "basic authentication enabled",
                            FederatedSubscriptionMetadata.HELD_SINCE,
                            "2026-12-17T10:00:00Z",
                            FederatedSubscriptionMetadata.SUBSCRIBE_COMMAND_SENT_AT,
                            "1000",
                            IntegrationSubscription.METADATA_REGISTRATION_ID,
                            "registration-1"
                        )
                    ),
                    APPLICATION,
                    Map.of()
                )
                .test()
                .awaitDone(10, TimeUnit.SECONDS)
                .assertComplete();

            assertThat(subscribeCommandCaptor.getValue().getPayload().subscriptionValues()).isNull();
        }

        @Test
        void should_reject_subscription_values_when_the_agent_never_declared_its_capabilities_and_they_restrict_the_access() {
            givenIntegrationOfProvider("solace");

            agent
                .subscribe(
                    INTEGRATION_ID,
                    ApiDefinitionFixtures.aFederatedApi().toBuilder().id(API_ID).build(),
                    PlanFixtures.subscriptionParameter(),
                    subscriptionWithMetadata(Map.of("airport", "KABQ")),
                    APPLICATION,
                    Map.of()
                )
                .test()
                .awaitDone(10, TimeUnit.SECONDS)
                .assertError(IntegrationSubscriptionException.class);

            verify(controller, never()).sendCommand(any(), any());
        }

        @Test
        void should_subscribe_without_the_values_when_the_agent_does_not_support_them_and_they_are_only_information() {
            givenIntegrationOfProvider("aws-api-gateway");
            agentCapabilities.register(INTEGRATION_ID, Set.of(HelloCommand.CAPABILITY_MTLS));

            agent
                .subscribe(
                    INTEGRATION_ID,
                    ApiDefinitionFixtures.aFederatedApi().toBuilder().id(API_ID).build(),
                    PlanFixtures.subscriptionParameter(),
                    subscriptionWithMetadata(Map.of("airport", "KABQ")),
                    APPLICATION,
                    Map.of()
                )
                .test()
                .awaitDone(10, TimeUnit.SECONDS)
                .assertComplete();

            var payload = subscribeCommandCaptor.getValue().getPayload();
            assertThat(payload.subscriptionValues()).isNull();
            assertThat(payload.subscription().metadata()).doesNotContainKey("airport");
        }

        @Test
        void should_return_an_error_rather_than_throw_when_the_integration_lookup_fails() {
            var failingIntegrations = mock(IntegrationCrudService.class);
            when(failingIntegrations.findApiIntegrationById(INTEGRATION_ID)).thenThrow(new IllegalStateException("repository down"));
            agent = new IntegrationAgentImpl(Optional.of(controller), agentCapabilities, failingIntegrations);

            var subscribe = agent.subscribe(
                INTEGRATION_ID,
                ApiDefinitionFixtures.aFederatedApi().toBuilder().id(API_ID).build(),
                PlanFixtures.subscriptionParameter(),
                subscriptionWithMetadata(Map.of("airport", "KABQ")),
                APPLICATION,
                Map.of()
            );

            subscribe.test().awaitDone(10, TimeUnit.SECONDS).assertError(IllegalStateException.class);
            verify(controller, never()).sendCommand(any(), any());
        }

        @Test
        void should_reject_subscription_values_when_the_agent_does_not_support_them_and_the_integration_is_unknown() {
            agent
                .subscribe(
                    INTEGRATION_ID,
                    ApiDefinitionFixtures.aFederatedApi().toBuilder().id(API_ID).build(),
                    PlanFixtures.subscriptionParameter(),
                    subscriptionWithMetadata(Map.of("airport", "KABQ")),
                    APPLICATION,
                    Map.of()
                )
                .test()
                .awaitDone(10, TimeUnit.SECONDS)
                .assertError(IntegrationSubscriptionException.class);

            verify(controller, never()).sendCommand(any(), any());
        }

        @Test
        void should_throw_when_command_fails() {
            when(controller.sendCommand(any(), any())).thenReturn(Single.just(new SubscribeReply("command-id", "Fail to subscribe")));

            agent
                .subscribe(
                    INTEGRATION_ID,
                    ApiDefinitionFixtures.aFederatedApi(),
                    PlanFixtures.subscriptionParameter(),
                    SUBSCRIPTION,
                    APPLICATION,
                    Map.of()
                )
                .test()
                .awaitDone(10, TimeUnit.SECONDS)
                .assertError(error -> {
                    assertThat(error).isInstanceOf(IntegrationSubscriptionException.class).hasMessage("Fail to subscribe");
                    return true;
                });
        }

        @Test
        void should_throw_when_no_controller() {
            agent = agentWith(Optional.empty());
            agent
                .subscribe(
                    INTEGRATION_ID,
                    ApiDefinitionFixtures.aFederatedApi(),
                    PlanFixtures.subscriptionParameter(),
                    SUBSCRIPTION,
                    APPLICATION,
                    Map.of()
                )
                .test()
                .awaitDone(10, TimeUnit.SECONDS)
                .assertError(error -> {
                    assertThat(error).isInstanceOf(TechnicalDomainException.class).hasMessage("Federation feature not enabled");
                    return true;
                });
        }
    }

    private static SubscriptionEntity subscriptionWithMetadata(Map<String, String> metadata) {
        return SubscriptionEntity.builder().id("subscription-id").metadata(metadata).build();
    }

    @Nested
    class Unsubscribe {

        @BeforeEach
        void setUp() {
            lenient().when(controller.sendCommand(any(), any())).thenReturn(Single.just(new UnsubscribeReply("command-id")));
            lenient()
                .when(controller.channelsMetricsForTarget(INTEGRATION_ID))
                .thenReturn(Flowable.just(ChannelMetric.builder().id("c1").targetId(INTEGRATION_ID).active(true).primary(true).build()));
        }

        @Test
        void should_refuse_without_sending_while_the_agent_is_not_connected() {
            when(controller.channelsMetricsForTarget(INTEGRATION_ID)).thenReturn(Flowable.empty());

            unsubscribe()
                .test()
                .awaitDone(10, TimeUnit.SECONDS)
                .assertError(error -> {
                    assertThat(error).isInstanceOf(IntegrationAgentRefusedException.class).hasMessage("the agent is not connected");
                    return true;
                });
            Mockito.verify(controller, Mockito.never()).sendCommand(any(), any());
        }

        @Test
        void should_send_the_close_when_the_agent_status_is_not_read_in_time() {
            when(controller.channelsMetricsForTarget(INTEGRATION_ID)).thenReturn(Flowable.never());

            unsubscribe().test().awaitDone(10, TimeUnit.SECONDS).assertComplete();
            Mockito.verify(controller).sendCommand(any(UnsubscribeCommand.class), eq(INTEGRATION_ID));
        }

        @Test
        void should_report_an_error_when_the_close_command_gets_no_reply() {
            when(controller.sendCommand(any(), any())).thenReturn(Single.error(new RuntimeException("No reply received in time")));

            unsubscribe()
                .test()
                .awaitDone(10, TimeUnit.SECONDS)
                .assertError(error -> {
                    assertThat(error).isInstanceOf(IntegrationSubscriptionException.class).hasMessage("No reply received in time");
                    return true;
                });
        }

        @Test
        void should_send_command_to_unsubscribe() {
            agent
                .unsubscribe(
                    INTEGRATION_ID,
                    ApiDefinitionFixtures.aFederatedApi().toBuilder().id("gravitee-api-id").providerId("api-provider-id").build(),
                    SubscriptionEntity.builder().id("subscription-id").metadata(Map.of("aws-api-key-id", "apikey-123")).build()
                )
                .test()
                .awaitDone(10, TimeUnit.SECONDS)
                .assertComplete();

            var captor = ArgumentCaptor.forClass(Command.class);
            Mockito.verify(controller).sendCommand(captor.capture(), eq(INTEGRATION_ID));
            assertThat(captor.getValue())
                .isInstanceOf(UnsubscribeCommand.class)
                .extracting(Command::getPayload)
                .isEqualTo(
                    new UnsubscribeCommand.Payload(
                        "api-provider-id",
                        new Subscription("subscription-id", null, null, null, Map.of("aws-api-key-id", "apikey-123"))
                    )
                );
        }

        @Test
        void should_revoke_the_consumer_key_the_provider_stored_rather_than_the_current_client_id() {
            agent
                .unsubscribe(
                    INTEGRATION_ID,
                    ApiDefinitionFixtures.aFederatedApi().toBuilder().id("gravitee-api-id").providerId("api-provider-id").build(),
                    SubscriptionEntity.builder()
                        .id("subscription-id")
                        .clientId("new-client-id")
                        .metadata(Map.of(Subscription.METADATA_CONSUMER_KEY, "granted-client-id"))
                        .build()
                )
                .test()
                .awaitDone(10, TimeUnit.SECONDS)
                .assertComplete();

            var captor = ArgumentCaptor.forClass(Command.class);
            Mockito.verify(controller).sendCommand(captor.capture(), eq(INTEGRATION_ID));
            assertThat(((UnsubscribeCommand) captor.getValue()).getPayload().subscription().metadata()).containsEntry(
                Subscription.METADATA_CONSUMER_KEY,
                "granted-client-id"
            );
        }

        @Test
        void should_send_the_identity_but_not_the_marks_only_apim_writes() {
            agent
                .unsubscribe(
                    INTEGRATION_ID,
                    ApiDefinitionFixtures.aFederatedApi().toBuilder().id("gravitee-api-id").providerId("api-provider-id").build(),
                    SubscriptionEntity.builder()
                        .id("subscription-id")
                        .metadata(
                            Map.of(
                                "registrationId",
                                "registration-id",
                                "closeRequestedAt",
                                "1",
                                "subscribeCommandSentAt",
                                "1",
                                "subscribeCommandOrganizationId",
                                "org-1",
                                "closedInGraviteeOnly",
                                "true",
                                "closedWithOldAgent",
                                "true",
                                "closedWithOldAgentClientId",
                                "client-id"
                            )
                        )
                        .build()
                )
                .test()
                .awaitDone(10, TimeUnit.SECONDS)
                .assertComplete();

            var captor = ArgumentCaptor.forClass(Command.class);
            Mockito.verify(controller).sendCommand(captor.capture(), eq(INTEGRATION_ID));
            assertThat(captor.getValue())
                .extracting(Command::getPayload)
                .isEqualTo(
                    new UnsubscribeCommand.Payload(
                        "api-provider-id",
                        new Subscription("subscription-id", null, null, null, Map.of("registrationId", "registration-id"))
                    )
                );
        }

        @Test
        void should_refuse_without_sending_while_the_integration_is_held() {
            givenSolaceIntegration(
                IntegrationAgentState.initial().connected(Set.of("identity"), "org-1").connected(Set.of("identity"), "org-2")
            );

            unsubscribe()
                .test()
                .awaitDone(10, TimeUnit.SECONDS)
                .assertError(error -> {
                    assertThat(error)
                        .isInstanceOf(IntegrationAgentRefusedException.class)
                        .hasMessage("Organization mismatch: reconnect the agent to org-1");
                    return true;
                });
            Mockito.verify(controller, Mockito.never()).sendCommand(any(), any());
        }

        @Test
        void should_refuse_without_sending_when_the_agent_was_downgraded() {
            givenSolaceIntegration(IntegrationAgentState.initial().connected(Set.of("identity"), "org-1").connected(null, null));

            unsubscribe()
                .test()
                .awaitDone(10, TimeUnit.SECONDS)
                .assertError(error -> {
                    assertThat(error)
                        .isInstanceOf(IntegrationAgentRefusedException.class)
                        .hasMessage("Agent downgraded: upgrade the agent");
                    return true;
                });
            Mockito.verify(controller, Mockito.never()).sendCommand(any(), any());
        }

        @Test
        void should_refuse_an_mtls_close_without_sending_when_the_agent_lacks_the_mtls_capability() {
            givenSolaceIntegration(IntegrationAgentState.initial().connected(Set.of("identity"), "org-1"));

            mtlsUnsubscribe()
                .test()
                .awaitDone(10, TimeUnit.SECONDS)
                .assertError(error -> {
                    assertThat(error)
                        .isInstanceOf(IntegrationAgentRefusedException.class)
                        .hasMessage(IntegrationAgentState.MTLS_NOT_SUPPORTED_MESSAGE);
                    return true;
                });
            Mockito.verify(controller, Mockito.never()).sendCommand(any(), any());
        }

        @Test
        void should_send_an_mtls_close_when_the_agent_has_the_mtls_capability() {
            givenSolaceIntegration(IntegrationAgentState.initial().connected(Set.of("identity", "mtls"), "org-1"));

            mtlsUnsubscribe().test().awaitDone(10, TimeUnit.SECONDS).assertComplete();

            Mockito.verify(controller).sendCommand(any(UnsubscribeCommand.class), eq(INTEGRATION_ID));
        }

        @Test
        void should_refuse_an_mtls_close_without_sending_while_an_mtls_capable_integration_is_held() {
            givenSolaceIntegration(
                IntegrationAgentState.initial()
                    .connected(Set.of("identity", "mtls"), "org-1")
                    .connected(Set.of("identity", "mtls"), "org-2")
            );

            mtlsUnsubscribe()
                .test()
                .awaitDone(10, TimeUnit.SECONDS)
                .assertError(error -> {
                    assertThat(error)
                        .isInstanceOf(IntegrationAgentRefusedException.class)
                        .hasMessage("Organization mismatch: reconnect the agent to org-1");
                    return true;
                });
            Mockito.verify(controller, Mockito.never()).sendCommand(any(), any());
        }

        @Test
        void should_send_a_close_of_another_plan_type_when_the_agent_lacks_the_mtls_capability() {
            givenSolaceIntegration(IntegrationAgentState.initial().connected(Set.of("identity"), "org-1"));

            unsubscribe().test().awaitDone(10, TimeUnit.SECONDS).assertComplete();

            Mockito.verify(controller).sendCommand(any(UnsubscribeCommand.class), eq(INTEGRATION_ID));
        }

        private Completable mtlsUnsubscribe() {
            return agent.unsubscribe(
                INTEGRATION_ID,
                ApiDefinitionFixtures.aFederatedApi().toBuilder().id("gravitee-api-id").providerId("api-provider-id").build(),
                SubscriptionEntity.builder().id("subscription-id").federatedMtlsCommonName("consumer-alpha").build()
            );
        }

        @Test
        void should_send_the_command_with_an_old_agent() {
            givenSolaceIntegration(IntegrationAgentState.initial().connected(null, null));

            unsubscribe().test().awaitDone(10, TimeUnit.SECONDS).assertComplete();
            Mockito.verify(controller).sendCommand(any(), eq(INTEGRATION_ID));
        }

        private Completable unsubscribe() {
            return agent.unsubscribe(
                INTEGRATION_ID,
                ApiDefinitionFixtures.aFederatedApi().toBuilder().id("gravitee-api-id").providerId("api-provider-id").build(),
                SubscriptionEntity.builder().id("subscription-id").build()
            );
        }

        @Test
        void should_throw_when_command_fails() {
            when(controller.sendCommand(any(), any())).thenReturn(Single.just(new UnsubscribeReply("command-id", "Fail to unsubscribe")));

            agent
                .unsubscribe(
                    INTEGRATION_ID,
                    ApiDefinitionFixtures.aFederatedApi().toBuilder().id("gravitee-api-id").providerId("api-provider-id").build(),
                    SubscriptionEntity.builder().id("subscription-id").metadata(Map.of("aws-api-key-id", "apikey-123")).build()
                )
                .test()
                .awaitDone(10, TimeUnit.SECONDS)
                .assertError(error -> {
                    assertThat(error).isInstanceOf(IntegrationSubscriptionException.class).hasMessage("Fail to unsubscribe");
                    return true;
                });
        }

        @Test
        void should_throw_when_metadata_is_null() {
            agent
                .unsubscribe(
                    INTEGRATION_ID,
                    ApiDefinitionFixtures.aFederatedApi().toBuilder().id("gravitee-api-id").providerId("api-provider-id").build(),
                    SubscriptionEntity.builder().id("subscription-id").build()
                )
                .test()
                .awaitDone(10, TimeUnit.SECONDS)
                .assertComplete();

            var captor = ArgumentCaptor.forClass(Command.class);
            Mockito.verify(controller).sendCommand(captor.capture(), eq(INTEGRATION_ID));
            assertThat(captor.getValue())
                .isInstanceOf(UnsubscribeCommand.class)
                .extracting(Command::getPayload)
                .isEqualTo(
                    new UnsubscribeCommand.Payload("api-provider-id", new Subscription("subscription-id", null, null, null, Map.of()))
                );
        }

        @Test
        void should_throw_when_no_controller() {
            agent = agentWith(Optional.empty());
            agent
                .unsubscribe(
                    INTEGRATION_ID,
                    ApiDefinitionFixtures.aFederatedApi().toBuilder().id("gravitee-api-id").providerId("api-provider-id").build(),
                    SubscriptionEntity.builder().id("subscription-id").build()
                )
                .test()
                .awaitDone(10, TimeUnit.SECONDS)
                .assertError(error -> {
                    assertThat(error).isInstanceOf(TechnicalDomainException.class).hasMessage("Federation feature not enabled");
                    return true;
                });
        }
    }

    private static io.gravitee.integration.api.model.Api buildApi(int index) {
        return io.gravitee.integration.api.model.Api.builder()
            .uniqueId("asset-uid-" + index)
            .id("asset-" + index)
            .name("asset-name-" + index)
            .version("asset-version-" + index)
            .description("asset-description-" + index)
            .connectionDetails(Map.of("url", "https://example.com/" + index))
            .plans(
                List.of(
                    Plan.builder()
                        .id("plan-id-" + index)
                        .name("Gold " + index)
                        .description("Gold description " + index)
                        .planSecurityType(PlanSecurityType.API_KEY)
                        .characteristics(List.of())
                        .build()
                )
            )
            .pages(List.of(new Page(PageType.SWAGGER, "swaggerDoc", "MyPage.yml")))
            .build();
    }

    @Nested
    class ClosesWithOldAgent {

        @Test
        void should_be_true_for_a_solace_agent_that_never_reported_identity() {
            givenSolaceIntegration(IntegrationAgentState.initial().connected(null, null));

            assertThat(agent.closesWithOldAgent(INTEGRATION_ID)).isTrue();
        }

        @Test
        void should_be_false_once_the_agent_reported_identity() {
            givenSolaceIntegration(IntegrationAgentState.initial().connected(Set.of("identity"), "org-1"));

            assertThat(agent.closesWithOldAgent(INTEGRATION_ID)).isFalse();
        }

        @Test
        void should_be_false_for_another_provider() {
            integrationCrudService.initWith(List.of(IntegrationFixture.anApiIntegration().withId(INTEGRATION_ID)));

            assertThat(agent.closesWithOldAgent(INTEGRATION_ID)).isFalse();
        }
    }

    private void givenSolaceIntegration(IntegrationAgentState state) {
        var base = IntegrationFixture.anApiIntegration();
        integrationCrudService.initWith(
            List.of(
                new Integration.ApiIntegration(
                    INTEGRATION_ID,
                    base.name(),
                    base.description(),
                    "solace",
                    base.environmentId(),
                    base.createdAt(),
                    base.updatedAt(),
                    base.groups(),
                    state
                )
            )
        );
    }

    @Nested
    class Discover {

        @BeforeEach
        void setUp() {
            lenient()
                .when(controller.sendCommand(any(), any()))
                .thenReturn(Single.just(new DiscoverReply("command-id", Stream.of(buildApi(1), buildApi(2)).toList())));
        }

        @Test
        void should_send_command_to_discover() {
            agent.discoverApis(INTEGRATION_ID).test().awaitDone(10, TimeUnit.SECONDS);

            var captor = ArgumentCaptor.forClass(Command.class);
            Mockito.verify(controller).sendCommand(captor.capture(), eq(INTEGRATION_ID));
            assertThat(captor.getValue())
                .isInstanceOf(DiscoverCommand.class)
                .extracting(Command::getPayload)
                .isEqualTo(new DiscoverCommand.Payload());
        }

        @Test
        void should_discover_apis() {
            var result = agent.discoverApis(INTEGRATION_ID).test().awaitDone(10, TimeUnit.SECONDS).values();

            assertThat(result).containsExactly(
                new DiscoveredApis(
                    List.of(
                        new IntegrationApi(
                            INTEGRATION_ID,
                            "asset-uid-1",
                            "asset-1",
                            "asset-name-1",
                            "asset-description-1",
                            "asset-version-1",
                            Map.of("url", "https://example.com/1"),
                            List.of(
                                new IntegrationApi.Plan(
                                    "plan-id-1",
                                    "Gold 1",
                                    "Gold description 1",
                                    IntegrationApi.PlanType.API_KEY,
                                    List.of()
                                )
                            ),
                            List.of(new IntegrationApi.Page(IntegrationApi.PageType.SWAGGER, "swaggerDoc", "MyPage.yml")),
                            null
                        ),
                        new IntegrationApi(
                            INTEGRATION_ID,
                            "asset-uid-2",
                            "asset-2",
                            "asset-name-2",
                            "asset-description-2",
                            "asset-version-2",
                            Map.of("url", "https://example.com/2"),
                            List.of(
                                new IntegrationApi.Plan(
                                    "plan-id-2",
                                    "Gold 2",
                                    "Gold description 2",
                                    IntegrationApi.PlanType.API_KEY,
                                    List.of()
                                )
                            ),
                            List.of(new IntegrationApi.Page(IntegrationApi.PageType.SWAGGER, "swaggerDoc", "MyPage.yml")),
                            null
                        )
                    ),
                    false
                )
            );
        }

        @Test
        void should_discover_apis_that_are_partially_discovered() {
            when(controller.sendCommand(any(), any())).thenReturn(Single.just(new DiscoverReply("command-id", List.of(buildApi(1)), true)));

            var result = agent.discoverApis(INTEGRATION_ID).test().awaitDone(10, TimeUnit.SECONDS).values();

            assertThat(result).containsExactly(
                new DiscoveredApis(
                    List.of(
                        new IntegrationApi(
                            INTEGRATION_ID,
                            "asset-uid-1",
                            "asset-1",
                            "asset-name-1",
                            "asset-description-1",
                            "asset-version-1",
                            Map.of("url", "https://example.com/1"),
                            List.of(
                                new IntegrationApi.Plan(
                                    "plan-id-1",
                                    "Gold 1",
                                    "Gold description 1",
                                    IntegrationApi.PlanType.API_KEY,
                                    List.of()
                                )
                            ),
                            List.of(new IntegrationApi.Page(IntegrationApi.PageType.SWAGGER, "swaggerDoc", "MyPage.yml")),
                            null
                        )
                    ),
                    true
                )
            );
        }

        @Test
        void should_return_empty_when_nothing_discovered() {
            when(controller.sendCommand(any(), any())).thenReturn(Single.just(new DiscoverReply("command-id", List.of())));

            var result = agent.discoverApis(INTEGRATION_ID).test().awaitDone(10, TimeUnit.SECONDS).values();

            assertThat(result).containsExactly(new DiscoveredApis(List.of(), false));
        }

        @Test
        void should_throw_exception_when_command_fails() {
            when(controller.sendCommand(any(), any())).thenReturn(Single.just(new DiscoverReply("command-id", "Fail to discover")));

            agent
                .discoverApis(INTEGRATION_ID)
                .test()
                .awaitDone(10, TimeUnit.SECONDS)
                .assertError(error -> {
                    assertThat(error).isInstanceOf(IntegrationDiscoveryException.class).hasMessage("Fail to discover");
                    return true;
                });
        }
    }

    @Test
    void should_throw_when_no_controller() {
        agent = agentWith(Optional.empty());
        agent
            .discoverApis(INTEGRATION_ID)
            .test()
            .awaitDone(10, TimeUnit.SECONDS)
            .assertError(error -> {
                assertThat(error).isInstanceOf(TechnicalDomainException.class).hasMessage("Federation feature not enabled");
                return true;
            });
    }

    @Nested
    class Watch {

        private static final WatchedEntry ENTRY = new WatchedEntry("subscription-1", "registration-1", "access-request-1", true, false);

        @Test
        void should_send_the_entries_and_report_a_delivered_list() {
            when(controller.sendCommand(any(), any())).thenReturn(Single.just(new WatchReply("command-id", new WatchReply.Payload())));

            agent
                .watch(INTEGRATION_ID, List.of(ENTRY))
                .test()
                .awaitDone(10, TimeUnit.SECONDS)
                .assertValue(IntegrationAgent.WatchResult.DELIVERED);

            var captor = ArgumentCaptor.forClass(WatchCommand.class);
            verify(controller).sendCommand(captor.capture(), eq(INTEGRATION_ID));
            assertThat(captor.getValue().getPayload().entries()).containsExactly(
                new io.gravitee.integration.api.model.WatchedEntry("subscription-1", "registration-1", "access-request-1", true, false)
            );
        }

        @Test
        void should_report_a_list_the_agent_cannot_take_as_not_supported() {
            when(controller.sendCommand(any(), any())).thenReturn(
                Single.error(new RuntimeException(new ChannelNoReplyException("No handler found for command type 'WATCH'. Ignoring")))
            );

            agent
                .watch(INTEGRATION_ID, List.of(ENTRY))
                .test()
                .awaitDone(10, TimeUnit.SECONDS)
                .assertValue(IntegrationAgent.WatchResult.NOT_SUPPORTED);
        }

        @Test
        void should_report_a_list_left_without_reply_by_a_handler_as_failed_so_that_it_is_retried() {
            when(controller.sendCommand(any(), any())).thenReturn(Single.error(new ChannelNoReplyException("reply lost")));

            agent
                .watch(INTEGRATION_ID, List.of(ENTRY))
                .test()
                .awaitDone(10, TimeUnit.SECONDS)
                .assertValue(IntegrationAgent.WatchResult.FAILED);
        }

        @Test
        void should_report_a_channel_not_registered_yet_as_failed_so_that_it_is_retried() {
            when(controller.sendCommand(any(), any())).thenReturn(Single.error(new RuntimeException("No channel available for target")));

            agent
                .watch(INTEGRATION_ID, List.of(ENTRY))
                .test()
                .awaitDone(10, TimeUnit.SECONDS)
                .assertValue(IntegrationAgent.WatchResult.FAILED);
        }

        @Test
        void should_report_an_error_reply_as_failed() {
            when(controller.sendCommand(any(), any())).thenReturn(Single.just(new WatchReply("command-id", "provider error")));

            agent
                .watch(INTEGRATION_ID, List.of(ENTRY))
                .test()
                .awaitDone(10, TimeUnit.SECONDS)
                .assertValue(IntegrationAgent.WatchResult.FAILED);
        }

        @Test
        void should_report_failed_without_federation() {
            new IntegrationAgentImpl(Optional.empty(), agentCapabilities, integrationCrudService)
                .watch(INTEGRATION_ID, List.of(ENTRY))
                .test()
                .awaitDone(10, TimeUnit.SECONDS)
                .assertValue(IntegrationAgent.WatchResult.FAILED);
        }
    }
}
