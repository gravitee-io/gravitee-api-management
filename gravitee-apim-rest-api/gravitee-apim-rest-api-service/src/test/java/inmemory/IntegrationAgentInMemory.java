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
package inmemory;

import io.gravitee.apim.core.integration.exception.IntegrationIngestionException;
import io.gravitee.apim.core.integration.model.DiscoveredApis;
import io.gravitee.apim.core.integration.model.IngestStarted;
import io.gravitee.apim.core.integration.model.IntegrationApi;
import io.gravitee.apim.core.integration.model.IntegrationSubscription;
import io.gravitee.apim.core.integration.model.WatchedEntry;
import io.gravitee.apim.core.integration.service_provider.IntegrationAgent;
import io.gravitee.apim.core.subscription.model.SubscriptionEntity;
import io.gravitee.definition.model.federation.FederatedApi;
import io.gravitee.definition.model.federation.SubscriptionParameter;
import io.gravitee.rest.api.model.BaseApplicationEntity;
import io.reactivex.rxjava3.core.Completable;
import io.reactivex.rxjava3.core.Flowable;
import io.reactivex.rxjava3.core.Single;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class IntegrationAgentInMemory implements IntegrationAgent, InMemoryAlternative<IntegrationApi> {

    List<IntegrationApi> storage = new ArrayList<>();
    Map<String, Long> apisNumberToIngest = new HashMap<>();
    Map<String, Status> statuses = new HashMap<>();
    Map<String, List<String>> subscriptions = new HashMap<>();
    Map<String, List<SubscriptionEntity>> closedSubscriptions = new HashMap<>();
    Map<String, List<SubscriptionEntity>> subscribedSubscriptions = new HashMap<>();
    Map<String, Throwable> subscriptionFailures = new HashMap<>();
    private final Map<String, IntegrationSubscription.Identity> subscriptionIdentities = new HashMap<>();
    private final List<SubscriptionParameter> sentSubscriptionParameters = new ArrayList<>();
    Set<String> integrationsWithOldAgent = new HashSet<>();
    Map<String, Throwable> unsubscribeFailures = new HashMap<>();
    private final Map<String, Map<String, String>> subscriptionMetadata = new HashMap<>();
    private final Set<String> unansweredStatuses = new HashSet<>();
    private final Set<String> repliesWithoutMetadata = new HashSet<>();

    @Override
    public Single<Status> getAgentStatusFor(String integrationId) {
        if (unansweredStatuses.contains(integrationId)) {
            return Single.never();
        }
        return Single.just(statuses.getOrDefault(integrationId, Status.CONNECTED));
    }

    @Override
    public Single<IngestStarted> startIngest(String integrationId, String ingestJobId, List<String> apiIds) {
        var total = apisNumberToIngest.get(integrationId);

        return total != null
            ? Single.just(new IngestStarted(ingestJobId, !apiIds.isEmpty() ? Math.min(apiIds.size(), total) : total))
            : Single.error(new RuntimeException("job fail to start"));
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
        var failure = subscriptionFailures.get(integrationId);
        if (failure != null) {
            return Single.error(failure);
        }
        sentSubscriptionParameters.add(subscriptionParameter);
        subscriptions.compute(integrationId, (integration, subscriptionIds) -> {
            if (subscriptionIds == null) {
                subscriptionIds = new ArrayList<>();
            }
            subscriptionIds.add(subscription.getId());
            return subscriptionIds;
        });
        subscribedSubscriptions.computeIfAbsent(integrationId, value -> new ArrayList<>()).add(subscription);
        IntegrationSubscription.Type type;
        if (subscriptionParameter instanceof SubscriptionParameter.ApiKey) {
            type = IntegrationSubscription.Type.API_KEY;
        } else if (subscriptionParameter instanceof SubscriptionParameter.OAuth) {
            type = IntegrationSubscription.Type.OAUTH2;
        } else if (subscriptionParameter instanceof SubscriptionParameter.Mtls) {
            type = IntegrationSubscription.Type.MTLS;
        } else {
            throw new IntegrationIngestionException("Unsupported subscription parameter: " + subscriptionParameter);
        }
        var metadata = new HashMap<>(Map.of("key", "value"));
        if (!providerMetadata.isEmpty()) {
            metadata.putAll(providerMetadata);
        }
        metadata.putAll(subscriptionMetadata.getOrDefault(integrationId, Map.of()));
        return Single.just(
            new IntegrationSubscription(
                integrationId,
                type,
                // The agent returns no API key for an mTLS subscription
                type == IntegrationSubscription.Type.MTLS
                    ? null
                    : String.join("-", type.name(), subscription.getId(), application.getId(), application.getName()),
                repliesWithoutMetadata.contains(integrationId) ? null : metadata,
                subscriptionIdentities.get(integrationId)
            )
        );
    }

    @Override
    public Completable unsubscribe(String integrationId, FederatedApi api, SubscriptionEntity subscription) {
        var failure = unsubscribeFailures.get(integrationId);
        if (failure != null) {
            return Completable.error(failure);
        }
        return Completable.fromRunnable(() -> {
            var subscriptions = closedSubscriptions.computeIfAbsent(integrationId, value -> new ArrayList<>());
            subscriptions.add(subscription);
        });
    }

    @Override
    public Single<DiscoveredApis> discoverApis(String integrationId) {
        return Flowable.fromIterable(storage)
            .filter(asset -> asset.integrationId().equals(integrationId))
            .toList()
            .map(discoveredApis -> new DiscoveredApis(discoveredApis, false));
    }

    @Override
    public boolean closesWithOldAgent(String integrationId) {
        return integrationsWithOldAgent.contains(integrationId);
    }

    @Override
    public void initWith(List<IntegrationApi> items) {
        this.storage.addAll(items);
    }

    private final Map<String, List<List<WatchedEntry>>> watchedLists = new HashMap<>();
    private final ArrayDeque<WatchResult> watchResults = new ArrayDeque<>();

    @Override
    public Single<WatchResult> watch(String integrationId, List<WatchedEntry> entries) {
        watchedLists.computeIfAbsent(integrationId, id -> new ArrayList<>()).add(List.copyOf(entries));
        return Single.just(watchResults.isEmpty() ? WatchResult.DELIVERED : watchResults.poll());
    }

    /** The results of the next watch calls, in order; once used up, every list is delivered. */
    public void watchResults(WatchResult... results) {
        watchResults.addAll(List.of(results));
    }

    /** Every list sent to the agent of the integration, oldest first. */
    public List<List<WatchedEntry>> watchedLists(String integrationId) {
        return watchedLists.getOrDefault(integrationId, List.of());
    }

    @Override
    public void reset() {
        this.watchedLists.clear();
        this.watchResults.clear();
        this.storage.clear();
        this.statuses.clear();
        this.subscriptionFailures.clear();
        this.subscribedSubscriptions.clear();
        this.subscriptionIdentities.clear();
        this.sentSubscriptionParameters.clear();
        this.integrationsWithOldAgent.clear();
        this.unsubscribeFailures.clear();
        this.subscriptionMetadata.clear();
        this.unansweredStatuses.clear();
        this.repliesWithoutMetadata.clear();
    }

    @Override
    public List<IntegrationApi> storage() {
        return Collections.unmodifiableList(storage);
    }

    public List<SubscriptionEntity> subscribedSubscriptions(String integrationId) {
        return subscribedSubscriptions.get(integrationId);
    }

    public List<SubscriptionEntity> closedSubscriptions(String integrationId) {
        return closedSubscriptions.get(integrationId);
    }

    public void configureAgentFor(String integrationId, Status status) {
        statuses.put(integrationId, status);
    }

    public void configureApisNumberToIngest(String integrationId, Long total) {
        apisNumberToIngest.put(integrationId, total);
    }

    public void configureUnsubscribeFailureFor(String integrationId, Throwable failure) {
        unsubscribeFailures.put(integrationId, failure);
    }

    public void configureOldAgentFor(String integrationId) {
        integrationsWithOldAgent.add(integrationId);
    }

    public List<SubscriptionParameter> sentSubscriptionParameters() {
        return List.copyOf(sentSubscriptionParameters);
    }

    public void configureSubscriptionIdentityFor(String integrationId, IntegrationSubscription.Identity identity) {
        subscriptionIdentities.put(integrationId, identity);
    }

    public void configureSubscriptionMetadataFor(String integrationId, Map<String, String> metadata) {
        subscriptionMetadata.put(integrationId, metadata);
    }

    public void configureReplyWithoutMetadataFor(String integrationId) {
        repliesWithoutMetadata.add(integrationId);
    }

    public void configureUnansweredStatusFor(String integrationId) {
        unansweredStatuses.add(integrationId);
    }

    public void configureSubscriptionFailureFor(String integrationId, Throwable failure) {
        subscriptionFailures.put(integrationId, failure);
    }
}
