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
import io.gravitee.apim.core.integration.crud_service.IntegrationCrudService;
import io.gravitee.apim.core.integration.exception.IntegrationAgentRefusedException;
import io.gravitee.apim.core.integration.exception.IntegrationDiscoveryException;
import io.gravitee.apim.core.integration.exception.IntegrationIngestionException;
import io.gravitee.apim.core.integration.exception.IntegrationSubscriptionException;
import io.gravitee.apim.core.integration.model.DiscoveredApis;
import io.gravitee.apim.core.integration.model.IngestStarted;
import io.gravitee.apim.core.integration.model.Integration;
import io.gravitee.apim.core.integration.model.IntegrationApi;
import io.gravitee.apim.core.integration.model.IntegrationSubscription;
import io.gravitee.apim.core.integration.model.WatchedEntry;
import io.gravitee.apim.core.integration.service_provider.IntegrationAgent;
import io.gravitee.apim.core.subscription.model.FederatedSubscriptionMetadata;
import io.gravitee.apim.core.subscription.model.SubscriptionEntity;
import io.gravitee.apim.infra.adapter.IntegrationAdapter;
import io.gravitee.common.utils.TimeProvider;
import io.gravitee.definition.model.federation.FederatedApi;
import io.gravitee.definition.model.federation.SubscriptionParameter;
import io.gravitee.exchange.api.channel.exception.ChannelNoReplyException;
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
import io.gravitee.integration.api.command.watch.WatchCommand;
import io.gravitee.integration.api.model.ProviderIdentity;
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
import java.util.concurrent.TimeUnit;
import lombok.CustomLog;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

@Component
@CustomLog
public class IntegrationAgentImpl implements IntegrationAgent {

    static final String SUBSCRIPTION_VALUES_NOT_SUPPORTED =
        "The federation agent of this API does not support subscription form values yet. Please contact the API administrator.";

    /** Providers whose agent restricts the access it grants with the subscription values. */
    private static final Set<String> PROVIDERS_RESTRICTING_ACCESS_WITH_VALUES = Set.of("solace");

    static final String AGENT_OFFLINE_MESSAGE = "the agent is not connected";

    private final Optional<ExchangeController> exchangeController;
    private final IntegrationAgentCapabilities agentCapabilities;
    private final IntegrationCrudService integrationCrudService;

    public IntegrationAgentImpl(
        @Qualifier("integrationExchangeController") Optional<ExchangeController> exchangeController,
        IntegrationAgentCapabilities agentCapabilities,
        IntegrationCrudService integrationCrudService
    ) {
        this.exchangeController = exchangeController;
        this.agentCapabilities = agentCapabilities;
        this.integrationCrudService = integrationCrudService;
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
        var send = Single.defer(() -> {
            var subscriptionValues = subscriptionValues(subscription);
            if (!subscriptionValues.isEmpty() && !agentCapabilities.supports(integrationId, HelloCommand.CAPABILITY_SUBSCRIPTION_VALUES)) {
                // An agent that does not know subscription values would subscribe without them: the values are only
                // information for the other providers, but restrict the access granted by some.
                if (restrictsAccessWithValues(integrationId)) {
                    return Single.error(new IntegrationSubscriptionException(SUBSCRIPTION_VALUES_NOT_SUPPORTED));
                }
                subscriptionValues = Map.of();
            }
            return sendSubscription(
                integrationId,
                api,
                subscriptionParameter,
                subscription,
                application,
                providerMetadata,
                subscriptionValues
            );
        });
        // An mTLS approval holds the CN until the agent answers: an offline agent is refused before anything is sent.
        return subscriptionParameter instanceof SubscriptionParameter.Mtls ? connected(integrationId).andThen(send) : send;
    }

    private Single<IntegrationSubscription> sendSubscription(
        String integrationId,
        FederatedApi api,
        SubscriptionParameter subscriptionParameter,
        SubscriptionEntity subscription,
        BaseApplicationEntity application,
        Map<String, String> providerMetadata,
        Map<String, String> subscriptionValues
    ) {
        Map<String, String> metadata = api.getServer() != null ? new HashMap<>(api.getServer()) : new HashMap<>();
        metadata.putAll(providerMetadata);
        SubscriptionType type;
        String clientCertificateCn = null;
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
        } else if (subscriptionParameter instanceof SubscriptionParameter.Mtls mtlsParams) {
            type = SubscriptionType.MTLS;
            metadata.put(Subscription.METADATA_PLAN_ID, mtlsParams.plan().getProviderId());
            clientCertificateCn = mtlsParams.commonName();
        } else {
            return Single.error(
                new IntegrationIngestionException("Unsupported subscription type: " + subscriptionParameter.plan().getSecurity().getType())
            );
        }
        var agentSubscription = Subscription.builder()
            .graviteeSubscriptionId(subscription.getId())
            .graviteeApplicationId(application.getId())
            .graviteeApplicationName(application.getName())
            .type(type)
            .metadata(metadata)
            .clientCertificateCn(clientCertificateCn)
            .build();
        var values = subscriptionValues.isEmpty() ? null : subscriptionValues;
        var command = new SubscribeCommand(new SubscribeCommand.Payload(api.getProviderId(), agentSubscription, null, null, null, values));
        if (type == SubscriptionType.MTLS) {
            // Lets the agent drop a subscribe that reaches it after APIM stopped waiting for the reply.
            command = new SubscribeCommand(
                new SubscribeCommand.Payload(
                    api.getProviderId(),
                    agentSubscription,
                    TimeProvider.instantNow().toEpochMilli(),
                    (long) command.getReplyTimeoutMs(),
                    null,
                    values
                )
            );
        }

        return sendSubscribeCommand(command, integrationId).flatMap(reply -> {
            if (reply.getCommandStatus() == CommandStatus.ERROR) {
                return Single.error(new IntegrationSubscriptionException(reply.getErrorDetails()));
            }
            var subscriptionResult = reply.getPayload().subscription();
            var identity = identity(subscriptionResult.identity());
            return switch (type) {
                case API_KEY -> Single.just(
                    apiKey(integrationId, subscriptionResult.apiKey(), subscriptionResult.metadata()).withIdentity(identity)
                );
                case OAUTH -> Single.just(oAuth(integrationId, subscriptionResult.metadata()).withIdentity(identity));
                case MTLS -> Single.just(
                    new IntegrationSubscription(
                        integrationId,
                        IntegrationSubscription.Type.MTLS,
                        null,
                        subscriptionResult.metadata(),
                        identity
                    )
                );
                default -> Single.error(new IntegrationSubscriptionException("Unsupported subscription type: " + type));
            };
        });
    }

    private static IntegrationSubscription.Identity identity(ProviderIdentity identity) {
        return identity == null
            ? null
            : new IntegrationSubscription.Identity(identity.registrationId(), identity.accessRequestId(), identity.organizationId());
    }

    @Override
    public Completable unsubscribe(String integrationId, FederatedApi api, SubscriptionEntity subscription) {
        var metadata = new HashMap<String, String>();
        if (api.getServer() != null) {
            metadata.putAll(api.getServer());
        }
        if (subscription.getClientId() != null) {
            metadata.put(Subscription.METADATA_CONSUMER_KEY, subscription.getClientId());
        }
        // let subscription metadata override previous metadata
        if (subscription.getMetadata() != null) {
            metadata.putAll(subscription.getMetadata());
        }
        metadata.keySet().removeAll(FederatedSubscriptionMetadata.MARK_KEYS);
        var payload = new UnsubscribeCommand.Payload(
            api.getProviderId(),
            Subscription.builder().graviteeSubscriptionId(subscription.getId()).metadata(metadata).build()
        );

        return Completable.fromRunnable(() ->
            integrationCrudService
                .findApiIntegrationById(integrationId)
                .ifPresent(integration -> {
                    if (subscription.getFederatedMtlsCommonName() != null) {
                        integration.checkFederatedMtlsCloseAllowed();
                    } else {
                        integration.checkFederatedCloseAllowed();
                    }
                })
        )
            .andThen(connected(integrationId))
            .andThen(Single.defer(() -> sendUnsubscribeCommand(new UnsubscribeCommand(payload), integrationId)))
            .flatMapCompletable(reply ->
                reply.getCommandStatus() == CommandStatus.ERROR
                    ? Completable.error(new IntegrationSubscriptionException(reply.getErrorDetails()))
                    : Completable.complete()
            );
    }

    @Override
    public boolean closesWithOldAgent(String integrationId) {
        return integrationCrudService
            .findApiIntegrationById(integrationId)
            .map(Integration.ApiIntegration::agentUpgradeRequired)
            .orElse(false);
    }

    /**
     * Until the provider accepts it, the metadata of a federated subscription holds the values entered in the subscription
     * form, possibly changed since by the API publisher or the application, and never a federation reserved key
     * (SubscriptionValidationService#mergeFederatedMetadata). They are sent as stored: filtering them on the current form
     * would drop values the admin removed from the form in the meantime, and the agent would subscribe with fewer filters,
     * or none.
     * A subscription restored after being closed also holds the keys the provider returned at its first acceptance. They
     * are only sent to an agent that declared the subscription values capability, which ignores the keys it does not use;
     * the Solace agent returns no key when it accepts a subscription.
     * The keys only APIM reads (the provider identity and the marks, such as the hold markers a held approval still carries
     * when it is retried), which an accepted subscription carries when its access is created again, are never sent.
     */
    private Map<String, String> subscriptionValues(SubscriptionEntity subscription) {
        if (subscription.getMetadata() == null) {
            return Map.of();
        }
        var values = new HashMap<String, String>();
        subscription
            .getMetadata()
            .forEach((key, value) -> {
                if (value != null && !FederatedSubscriptionMetadata.APIM_ONLY_KEYS.contains(key)) {
                    values.put(key, value);
                }
            });
        return values;
    }

    private boolean restrictsAccessWithValues(String integrationId) {
        return integrationCrudService
            .findApiIntegrationById(integrationId)
            .map(integration -> PROVIDERS_RESTRICTING_ACCESS_WITH_VALUES.contains(integration.provider()))
            .orElse(true);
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

    @Override
    public Single<WatchResult> watch(String integrationId, List<WatchedEntry> entries) {
        var command = new WatchCommand(
            new WatchCommand.Payload(
                entries
                    .stream()
                    .map(entry ->
                        new io.gravitee.integration.api.model.WatchedEntry(
                            entry.subscriptionId(),
                            entry.registrationId(),
                            entry.accessRequestId(),
                            entry.identityConfirmed(),
                            entry.closedInGraviteeOnly()
                        )
                    )
                    .toList()
            )
        );
        return exchangeController
            .map(controller ->
                controller
                    .sendCommand(command, integrationId)
                    .map(reply -> reply.getCommandStatus() == CommandStatus.SUCCEEDED ? WatchResult.DELIVERED : WatchResult.FAILED)
                    .onErrorReturn(IntegrationAgentImpl::watchFailure)
            )
            .orElse(Single.just(WatchResult.FAILED));
    }

    /**
     * An agent without a handler for the command answers that it has none: it will never take one on this connection. Any other
     * missing reply may pass, so the watch is sent again.
     */
    private static WatchResult watchFailure(Throwable error) {
        for (var cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof ChannelNoReplyException && cause.getMessage() != null && cause.getMessage().contains("No handler found")) {
                return WatchResult.NOT_SUPPORTED;
            }
        }
        return WatchResult.FAILED;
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

    private Completable connected(String integrationId) {
        // A status read that times out sends the command anyway: the command's own time-out decides.
        return Single.defer(() -> getAgentStatusFor(integrationId))
            .timeout(STATUS_READ_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS, Single.just(Status.CONNECTED))
            .flatMapCompletable(status ->
                status == Status.CONNECTED || exchangeController.isEmpty()
                    ? Completable.complete()
                    : Completable.error(new IntegrationAgentRefusedException(integrationId, AGENT_OFFLINE_MESSAGE))
            );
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
