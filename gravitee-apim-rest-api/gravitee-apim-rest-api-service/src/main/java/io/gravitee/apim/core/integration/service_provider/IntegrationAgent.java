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
package io.gravitee.apim.core.integration.service_provider;

import io.gravitee.apim.core.integration.model.DiscoveredApis;
import io.gravitee.apim.core.integration.model.IngestStarted;
import io.gravitee.apim.core.integration.model.IntegrationSubscription;
import io.gravitee.apim.core.integration.model.WatchedEntry;
import io.gravitee.apim.core.subscription.model.SubscriptionEntity;
import io.gravitee.definition.model.federation.FederatedApi;
import io.gravitee.definition.model.federation.SubscriptionParameter;
import io.gravitee.rest.api.model.BaseApplicationEntity;
import io.reactivex.rxjava3.core.Completable;
import io.reactivex.rxjava3.core.Single;
import java.time.Duration;
import java.util.List;
import java.util.Map;

public interface IntegrationAgent {
    /** How long a read of the agent's status is waited for before a close: an unknown reading refuses nothing. */
    Duration STATUS_READ_TIMEOUT = Duration.ofSeconds(5);

    /**
     * Returns the status of the Agent for an integration
     * @param integrationId The integration id
     * @return {@link Status} the Agent's status of the integration
     */
    Single<Status> getAgentStatusFor(String integrationId);

    /**
     * Start a job of ingest
     * @param integrationId The integration id
     * @param ingestJobId The id of new job
     * @param apiIds list of apis ids to ingest, null or empty to all apis
     * @return number of apis that will be ingested
     */
    Single<IngestStarted> startIngest(String integrationId, String ingestJobId, List<String> apiIds);

    /**
     * Send Subscription command to Agent.
     * @param integrationId The Integration id.
     * @param api The Federated API to subscribe.
     * @param subscriptionParameter The Federated Plan to subscribe.
     * @param subscription The Subscription, whose subscription form values are sent to the Agent.
     * @param application The Application that subscribes to the API.
     * @return {String} The API Key created
     */
    Single<IntegrationSubscription> subscribe(
        String integrationId,
        FederatedApi api,
        SubscriptionParameter subscriptionParameter,
        SubscriptionEntity subscription,
        BaseApplicationEntity application,
        Map<String, String> providerMetadata
    );

    /**
     * Send Unsubscribe command
     *
     * @param integrationId The integartion id.
     * @param api           The Federated API.
     * @param subscription  The subscription to close.
     * @return {Completable}
     */
    Completable unsubscribe(String integrationId, FederatedApi api, SubscriptionEntity subscription);

    Single<DiscoveredApis> discoverApis(String integrationId);

    /**
     * Whether a close sent now goes to an agent that predates recorded identities: it closes by the current client id,
     * so it may miss an access request created under an earlier one.
     * @param integrationId The integration id
     * @return true when the integration's agent has never reported the identity capability
     */
    boolean closesWithOldAgent(String integrationId);

    /**
     * Replaces the list of accesses the agent reads at each status sync.
     */
    Single<WatchResult> watch(String integrationId, List<WatchedEntry> entries);

    enum WatchResult {
        DELIVERED,
        /**
         * The agent answered without a reply: it has no handler for the list (an agent older than the status sync) or failed
         * handling it. Not retried on this connection.
         */
        NOT_SUPPORTED,
        /** No agent took it (none connected, no reply in time): another attempt may deliver it. */
        FAILED,
    }

    enum Status {
        CONNECTED,
        DISCONNECTED,
    }
}
