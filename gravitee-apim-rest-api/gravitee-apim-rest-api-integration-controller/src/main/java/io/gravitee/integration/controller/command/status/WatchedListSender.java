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
package io.gravitee.integration.controller.command.status;

import io.gravitee.apim.core.federated_subscription_status.use_case.SendWatchedListUseCase;
import io.gravitee.apim.core.integration.service_provider.IntegrationAgent.WatchResult;
import io.reactivex.rxjava3.core.Scheduler;
import io.reactivex.rxjava3.core.Single;
import io.reactivex.rxjava3.disposables.Disposable;
import java.util.List;
import java.util.concurrent.TimeUnit;
import lombok.CustomLog;
import lombok.RequiredArgsConstructor;

/**
 * Keeps the agent of one connection supplied with the accesses to read at each status sync. One instance per connection: a
 * reconnection starts again from no list.
 */
@RequiredArgsConstructor
@CustomLog
public class WatchedListSender {

    /** Waits between the attempts after a connection, about two minutes in all. */
    static final List<Long> RETRY_DELAYS_SECONDS = List.of(2L, 5L, 10L, 20L, 40L, 60L);
    static final long REFRESH_INTERVAL_MS = 60_000;
    static final long REPORT_WAIT_SECONDS = 10;

    private final SendWatchedListUseCase sendWatchedListUseCase;
    private final Scheduler scheduler;

    private volatile Integer deliveredHash;
    private volatile Long computedAt;

    /** After a successful connection: sends the list until it is delivered, refused, or every attempt failed or errored. */
    public Disposable afterHello(String integrationId) {
        return sendUntilSettled(integrationId)
            .subscribeOn(scheduler)
            .subscribe(
                output -> {},
                error -> log.error("Unable to send the watched list to the agent of integration [{}]", integrationId, error)
            );
    }

    /**
     * On a status report: recomputes the list at most once per interval, or whenever deletions are about to be listed, and sends it
     * when it changed. Waits a bounded time for the agent's reply and never fails the report.
     *
     * @return whether the agent is known to hold the current list, so that what left it can be deleted
     */
    public Single<Boolean> onReport(String integrationId, boolean deletionsDue) {
        return Single.defer(() -> {
            var last = computedAt;
            if (!deletionsDue && last != null && scheduler.now(TimeUnit.MILLISECONDS) - last < REFRESH_INTERVAL_MS) {
                return Single.just(false);
            }
            return send(integrationId, false)
                .timeout(REPORT_WAIT_SECONDS, TimeUnit.SECONDS, scheduler)
                .map(output -> output.result() == WatchResult.DELIVERED || (output.result() == null && output.deliveredHash() != null))
                .onErrorReturn(error -> {
                    log.warn("Watched list of integration [{}] not refreshed: {}", integrationId, error.getMessage());
                    return false;
                });
        });
    }

    Single<SendWatchedListUseCase.Output> sendUntilSettled(String integrationId) {
        return Single.defer(() -> attempt(integrationId, 0));
    }

    private Single<SendWatchedListUseCase.Output> attempt(String integrationId, int retry) {
        var lastAttempt = retry >= RETRY_DELAYS_SECONDS.size();
        return send(integrationId, lastAttempt)
            .onErrorReturn(error -> {
                log.warn("Watched list of integration [{}] not sent: {}", integrationId, error.getMessage());
                return new SendWatchedListUseCase.Output(WatchResult.FAILED, deliveredHash);
            })
            .flatMap(output -> {
                if (output.result() != WatchResult.FAILED || lastAttempt) {
                    return Single.just(output);
                }
                return Single.timer(RETRY_DELAYS_SECONDS.get(retry), TimeUnit.SECONDS, scheduler).flatMap(tick ->
                    attempt(integrationId, retry + 1)
                );
            });
    }

    private Single<SendWatchedListUseCase.Output> send(String integrationId, boolean lastAttempt) {
        return sendWatchedListUseCase
            .execute(new SendWatchedListUseCase.Input(integrationId, deliveredHash, lastAttempt))
            .doOnSubscribe(subscription -> computedAt = scheduler.now(TimeUnit.MILLISECONDS))
            .doOnSuccess(output -> deliveredHash = output.deliveredHash());
    }
}
