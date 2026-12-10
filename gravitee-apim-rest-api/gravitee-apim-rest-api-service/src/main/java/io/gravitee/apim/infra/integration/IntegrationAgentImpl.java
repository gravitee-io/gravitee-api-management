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

import static io.gravitee.apim.core.integration.model.IntegrationSubscription.apiKey;
import static io.gravitee.apim.core.integration.model.IntegrationSubscription.oAuth;

import io.gravitee.apim.core.exception.TechnicalDomainException;
import io.gravitee.apim.core.integration.exception.IntegrationDiscoveryException;
import io.gravitee.apim.core.integration.exception.IntegrationIngestionException;
import io.gravitee.apim.core.integration.exception.IntegrationSubscriptionException;
import io.gravitee.apim.core.integration.model.DiscoveredApis;
import io.gravitee.apim.core.integration.model.IngestStarted;
import io.gravitee.apim.core.integration.model.IntegrationApi;
import io.gravitee.apim.core.integration.model.IntegrationSubscription;
import io.gravitee.apim.core.integration.service_provider.IntegrationAgent;
import io.gravitee.apim.core.subscription.model.SubscriptionEntity;
import io.gravitee.apim.core.subscription_form.domain_service.SubscriptionFormResolutionDomainService;
import io.gravitee.apim.core.subscription_form.model.SubscriptionForm;
import io.gravitee.apim.infra.adapter.IntegrationAdapter;
import io.gravitee.definition.model.federation.FederatedApi;
import io.gravitee.definition.model.federation.SubscriptionParameter;
import io.gravitee.exchange.api.command.CommandStatus;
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
import io.gravitee.integration.api.model.Subscription;
import io.gravitee.integration.api.model.SubscriptionType;
import io.gravitee.rest.api.model.BaseApplicationEntity;
import io.reactivex.rxjava3.core.Completable;
import io.reactivex.rxjava3.core.Maybe;
import io.reactivex.rxjava3.core.Single;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import lombok.CustomLog;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

@Component
@CustomLog
public class IntegrationAgentImpl implements IntegrationAgent {

    private final Optional<ExchangeController> exchangeController;
    private final IntegrationAgentCapabilities agentCapabilities;
    private final SubscriptionFormResolutionDomainService subscriptionFormResolutionDomainService;

    public IntegrationAgentImpl(
        @Qualifier("integrationExchangeController") Optional<ExchangeController> exchangeController,
        IntegrationAgentCapabilities agentCapabilities,
        SubscriptionFormResolutionDomainService subscriptionFormResolutionDomainService
    ) {
        this.exchangeController = exchangeController;
        this.agentCapabilities = agentCapabilities;
        this.subscriptionFormResolutionDomainService = subscriptionFormResolutionDomainService;
    }

    @Override
    public Single<Status> getAgentStatusFor(String integrationId) {
        return Maybe.fromOptional(exchangeController)
            .flatMap(controller -> controller.channelsMetricsForTarget(integrationId).toList().toMaybe())
            .map(metrics -> metrics != null && metrics.stream().anyMatch(ChannelMetric::active) ? Status.CONNECTED : Status.DISCONNECTED)
            .switchIfEmpty(Single.just(Status.DISCONNECTED));
    }

    @Override
    public Single<IngestStarted> startIngest(String integrationId, String ingestJobId, List<String> apiIds) {
        var command = new StartIngestCommand(ingestJobId, apiIds);

        log.debug("Start ingestion for [integrationId={}]", integrationId);
        return sendStartIngestCommand(command, integrationId)
            .flatMap(reply ->
                reply.getCommandStatus() != CommandStatus.SUCCEEDED
                    ? Single.error(new IntegrationIngestionException(reply.getErrorDetails()))
                    : Single.just(new IngestStarted(ingestJobId, reply.getPayload().total()))
            )
            .doOnSuccess(started ->
                log.debug("APIs ingestion for [integrationId={}] has started [total={}]", integrationId, started.total())
            );
    }

    @Override
    public Single<IntegrationSubscription> subscribe(
        String integrationId,
        FederatedApi api,
        SubscriptionParameter subscriptionParameter,
        SubscriptionEntity subscription,
        BaseApplicationEntity application,
        Map<String, String> providerMetadata
    ) {
        var subscriptionValues = subscriptionValues(subscription);
        // An agent that does not know subscription values would subscribe without them.
        if (!subscriptionValues.isEmpty() && !agentCapabilities.supports(integrationId, HelloCommand.CAPABILITY_SUBSCRIPTION_VALUES)) {
            return Single.error(
                new IntegrationSubscriptionException(
                    "The agent of this integration does not support subscription form values. Upgrade the agent to subscribe with these values."
                )
            );
        }
        Map<String, String> metadata = api.getServer() != null ? new HashMap<>(api.getServer()) : new HashMap<>();
        metadata.putAll(providerMetadata);
        SubscriptionType type;
        if (subscriptionParameter instanceof SubscriptionParameter.ApiKey apiKeyParams) {
            type = SubscriptionType.API_KEY;
            metadata.put(Subscription.METADATA_PLAN_ID, apiKeyParams.plan().getProviderId());
        } else if (subscriptionParameter instanceof SubscriptionParameter.OAuth oauthParams) {
            type = SubscriptionType.OAUTH;
            metadata.putAll(
                Map.of(
                    Subscription.METADATA_PLAN_ID,
                    oauthParams.plan().getProviderId(),
                    Subscription.METADATA_CONSUMER_KEY,
                    oauthParams.clientId()
                )
            );
        } else {
            return Single.error(
                new IntegrationIngestionException("Unsupported subscription type: " + subscriptionParameter.plan().getSecurity().getType())
            );
        }
        var payload = new SubscribeCommand.Payload(
            api.getProviderId(),
            Subscription.builder()
                .graviteeSubscriptionId(subscription.getId())
                .graviteeApplicationId(application.getId())
                .graviteeApplicationName(application.getName())
                .type(type)
                .metadata(metadata)
                .build(),
            null,
            null,
            null,
            subscriptionValues.isEmpty() ? null : subscriptionValues
        );

        return sendSubscribeCommand(new SubscribeCommand(payload), integrationId).flatMap(reply -> {
            if (reply.getCommandStatus() == CommandStatus.ERROR) {
                return Single.error(new IntegrationSubscriptionException(reply.getErrorDetails()));
            }
            var subscriptionResult = reply.getPayload().subscription();
            return switch (payload.subscription().type()) {
                case API_KEY -> Single.just(apiKey(integrationId, subscriptionResult.apiKey(), subscriptionResult.metadata()));
                case OAUTH -> Single.just(oAuth(integrationId, subscriptionResult.metadata()));
                default -> Single.error(
                    new IntegrationSubscriptionException("Unsupported subscription type: " + payload.subscription().type())
                );
            };
        });
    }

    @Override
    public Completable unsubscribe(String integrationId, FederatedApi api, SubscriptionEntity subscription) {
        var metadata = new HashMap<String, String>();
        if (subscription.getMetadata() != null) {
            metadata.putAll(subscription.getMetadata());
        }
        if (api.getServer() != null) {
            metadata.putAll(api.getServer());
        }
        if (subscription.getClientId() != null) {
            metadata.put(Subscription.METADATA_CONSUMER_KEY, subscription.getClientId());
        }
        var payload = new UnsubscribeCommand.Payload(
            api.getProviderId(),
            Subscription.builder().graviteeSubscriptionId(subscription.getId()).metadata(metadata).build()
        );

        return sendUnsubscribeCommand(new UnsubscribeCommand(payload), integrationId).flatMapCompletable(reply ->
            reply.getCommandStatus() == CommandStatus.ERROR
                ? Completable.error(new IntegrationSubscriptionException(reply.getErrorDetails()))
                : Completable.complete()
        );
    }

    /**
     * The values the consumer entered in the subscription form of the API: the other keys of the subscription metadata
     * are written by the server or the provider.
     */
    private Map<String, String> subscriptionValues(SubscriptionEntity subscription) {
        if (subscription.getMetadata() == null || subscription.getMetadata().isEmpty()) {
            return Map.of();
        }
        Set<String> formFieldKeys = subscriptionFormResolutionDomainService
            .resolveForApi(subscription.getEnvironmentId(), subscription.getApiId())
            .map(SubscriptionForm::getValidationConstraints)
            .map(constraints -> constraints.byFieldKey().keySet())
            .orElse(Set.of());
        var values = new HashMap<String, String>();
        subscription
            .getMetadata()
            .forEach((key, value) -> {
                if (value != null && formFieldKeys.contains(key)) {
                    values.put(key, value);
                }
            });
        return values;
    }

    @Override
    public Single<DiscoveredApis> discoverApis(String integrationId) {
        var command = new DiscoverCommand();

        log.debug("Discover all assets for [integrationId={}]", integrationId);
        return sendDiscoverCommand(command, integrationId).flatMap(discoverReply -> {
            if (discoverReply.getCommandStatus() == CommandStatus.ERROR) {
                return Single.error(new IntegrationDiscoveryException(discoverReply.getErrorDetails()));
            }
            boolean isPartialDiscovery = discoverReply.getPayload().isPartialDiscovery();

            List<IntegrationApi> integrationApis = discoverReply
                .getPayload()
                .apis()
                .stream()
                .map(api -> IntegrationAdapter.INSTANCE.map(api, integrationId))
                .toList();

            log.debug(
                "Discovered APIs for [integrationId={}] total: [{}], partial discovery: [{}]",
                integrationId,
                integrationApis.size(),
                isPartialDiscovery
            );
            return Single.just(new DiscoveredApis(integrationApis, isPartialDiscovery));
        });
    }

    private Single<StartIngestReply> sendStartIngestCommand(StartIngestCommand startIngestCommand, String integrationId) {
        return exchangeController
            .map(controller ->
                controller
                    .sendCommand(startIngestCommand, integrationId)
                    .cast(StartIngestReply.class)
                    .onErrorReturn(throwable -> new StartIngestReply(startIngestCommand.getId(), throwable.getMessage()))
            )
            .orElse(Single.error(new TechnicalDomainException("Federation feature not enabled")));
    }

    private Single<SubscribeReply> sendSubscribeCommand(SubscribeCommand subscribeCommand, String integrationId) {
        return exchangeController
            .map(controller ->
                controller
                    .sendCommand(subscribeCommand, integrationId)
                    .cast(SubscribeReply.class)
                    .onErrorReturn(throwable -> new SubscribeReply(subscribeCommand.getId(), throwable.getMessage()))
            )
            .orElse(Single.error(new TechnicalDomainException("Federation feature not enabled")));
    }

    private Single<UnsubscribeReply> sendUnsubscribeCommand(UnsubscribeCommand command, String integrationId) {
        return exchangeController
            .map(controller ->
                controller
                    .sendCommand(command, integrationId)
                    .cast(UnsubscribeReply.class)
                    .onErrorReturn(throwable -> new UnsubscribeReply(command.getId(), throwable.getMessage()))
            )
            .orElse(Single.error(new TechnicalDomainException("Federation feature not enabled")));
    }

    private Single<DiscoverReply> sendDiscoverCommand(DiscoverCommand command, String integrationId) {
        return exchangeController
            .map(controller ->
                controller
                    .sendCommand(command, integrationId)
                    .cast(DiscoverReply.class)
                    .onErrorReturn(throwable -> new DiscoverReply(command.getId(), throwable.getMessage()))
            )
            .orElse(Single.error(new TechnicalDomainException("Federation feature not enabled")));
    }
}
