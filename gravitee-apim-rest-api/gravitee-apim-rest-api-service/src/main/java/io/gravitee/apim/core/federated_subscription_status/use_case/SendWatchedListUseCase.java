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

import static io.gravitee.apim.core.integration.model.IntegrationAgentState.STATUS_SYNC_NOT_SUPPORTED_MESSAGE;
import static io.gravitee.apim.core.integration.model.IntegrationAgentState.WATCH_NOT_DELIVERED_MESSAGE;

import io.gravitee.apim.core.UseCase;
import io.gravitee.apim.core.federated_subscription_status.domain_service.WatchedAccessDomainService;
import io.gravitee.apim.core.integration.crud_service.IntegrationCrudService;
import io.gravitee.apim.core.integration.service_provider.IntegrationAgent;
import io.gravitee.apim.core.integration.service_provider.IntegrationAgent.WatchResult;
import io.reactivex.rxjava3.core.Single;
import lombok.CustomLog;
import lombok.RequiredArgsConstructor;

/**
 * Sends an integration's agent the accesses to read at each status sync, when they changed since the list last delivered on the
 * connection. Only an agent that reports its identity gets one: older agents cannot read it. The agent starts no status sync
 * without a list, so a list that cannot be delivered is shown on the integration.
 */
@UseCase
@RequiredArgsConstructor
@CustomLog
public class SendWatchedListUseCase {

    private final IntegrationCrudService integrationCrudService;
    private final WatchedAccessDomainService watchedAccessDomainService;
    private final IntegrationAgent integrationAgent;

    public Single<Output> execute(Input input) {
        return Single.defer(() -> {
            var integration = integrationCrudService.findApiIntegrationById(input.integrationId()).orElse(null);
            if (integration == null || !integration.agentStateOrInitial().reportsIdentity()) {
                return Single.just(new Output(null, input.deliveredHash()));
            }
            watchedAccessDomainService.recordIdentities(integration);
            var entries = watchedAccessDomainService.watchedList(integration);
            var hash = entries.hashCode();
            if (input.deliveredHash() != null && input.deliveredHash() == hash) {
                return Single.just(new Output(null, hash));
            }
            return integrationAgent
                .watch(input.integrationId(), entries)
                .map(result -> {
                    recordOutcome(input, result);
                    return new Output(result, result == WatchResult.DELIVERED ? Integer.valueOf(hash) : input.deliveredHash());
                });
        });
    }

    private void recordOutcome(Input input, WatchResult result) {
        String failure;
        if (result == WatchResult.DELIVERED) {
            failure = null;
        } else if (result == WatchResult.NOT_SUPPORTED) {
            failure = STATUS_SYNC_NOT_SUPPORTED_MESSAGE;
        } else if (input.lastAttempt()) {
            log.error("Watched list of integration {} not delivered to its agent: its status sync does not start", input.integrationId());
            failure = WATCH_NOT_DELIVERED_MESSAGE;
        } else {
            return;
        }
        integrationCrudService.updateAgentState(input.integrationId(), state -> state.withStatusSyncFailure(failure));
    }

    /**
     * @param deliveredHash the hash of the list last delivered on this connection, null when none was
     * @param lastAttempt whether a failure to deliver is final: no other attempt follows on this connection
     */
    public record Input(String integrationId, Integer deliveredHash, boolean lastAttempt) {}

    /**
     * @param result what became of the list sent, null when none was sent (unchanged, or an agent that cannot read one)
     * @param deliveredHash the hash of the list delivered on this connection, null when none was
     */
    public record Output(WatchResult result, Integer deliveredHash) {}
}
