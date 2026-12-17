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

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.gravitee.apim.core.federated_subscription_status.use_case.SendWatchedListUseCase;
import io.gravitee.apim.core.federated_subscription_status.use_case.SendWatchedListUseCase.Input;
import io.gravitee.apim.core.federated_subscription_status.use_case.SendWatchedListUseCase.Output;
import io.gravitee.apim.core.integration.service_provider.IntegrationAgent.WatchResult;
import io.reactivex.rxjava3.core.Single;
import io.reactivex.rxjava3.schedulers.TestScheduler;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

class WatchedListSenderTest {

    private static final String INTEGRATION_ID = "integration-id";

    private final SendWatchedListUseCase useCase = mock(SendWatchedListUseCase.class);
    private final TestScheduler scheduler = new TestScheduler();
    private final WatchedListSender sender = new WatchedListSender(useCase, scheduler);

    @Test
    void should_retry_with_backoff_until_the_last_attempt_and_then_stop() {
        when(useCase.execute(any())).thenReturn(Single.just(new Output(WatchResult.FAILED, null)));

        sender.afterHello(INTEGRATION_ID);
        scheduler.triggerActions();
        verify(useCase, times(1)).execute(any());

        scheduler.advanceTimeBy(1, TimeUnit.SECONDS);
        verify(useCase, times(1)).execute(any());
        scheduler.advanceTimeBy(1, TimeUnit.SECONDS);
        verify(useCase, times(2)).execute(any());

        scheduler.advanceTimeBy(5 + 10 + 20 + 40, TimeUnit.SECONDS);
        verify(useCase, times(6)).execute(any());
        verify(useCase, never()).execute(new Input(INTEGRATION_ID, null, true));

        scheduler.advanceTimeBy(60, TimeUnit.SECONDS);
        verify(useCase, times(7)).execute(any());
        verify(useCase).execute(new Input(INTEGRATION_ID, null, true));

        scheduler.advanceTimeBy(1, TimeUnit.HOURS);
        verify(useCase, times(7)).execute(any());
    }

    @Test
    void should_end_with_the_failed_last_attempt_without_an_error() {
        var failed = new Output(WatchResult.FAILED, null);
        when(useCase.execute(any())).thenReturn(Single.just(failed));

        var settled = sender.sendUntilSettled(INTEGRATION_ID).test();
        scheduler.advanceTimeBy(1, TimeUnit.HOURS);

        settled.assertNoErrors().assertValue(failed);
        verify(useCase, times(WatchedListSender.RETRY_DELAYS_SECONDS.size() + 1)).execute(any());
    }

    @Test
    void should_retry_after_an_error_of_the_attempt() {
        when(useCase.execute(any())).thenReturn(
            Single.error(new RuntimeException("database down")),
            Single.just(new Output(WatchResult.DELIVERED, 7))
        );

        sender.afterHello(INTEGRATION_ID);
        scheduler.advanceTimeBy(1, TimeUnit.HOURS);

        verify(useCase, times(2)).execute(any());
    }

    @Test
    void should_not_resend_within_the_interval_after_an_attempt_without_answer() {
        when(useCase.execute(any())).thenReturn(Single.never());

        sender.onReport(INTEGRATION_ID, false).test();
        scheduler.advanceTimeBy(30, TimeUnit.SECONDS);
        sender.onReport(INTEGRATION_ID, false).test();
        scheduler.advanceTimeBy(30, TimeUnit.SECONDS);
        sender.onReport(INTEGRATION_ID, false).test();

        verify(useCase, times(2)).execute(any());
    }

    @Test
    void should_stop_retrying_once_the_agent_answers_it_cannot_take_the_list() {
        when(useCase.execute(any())).thenReturn(Single.just(new Output(WatchResult.NOT_SUPPORTED, null)));

        sender.afterHello(INTEGRATION_ID);
        scheduler.advanceTimeBy(1, TimeUnit.HOURS);

        verify(useCase, times(1)).execute(any());
    }

    @Test
    void should_stop_retrying_once_delivered_and_send_the_hash_on_a_report_after_the_interval() {
        when(useCase.execute(any())).thenReturn(Single.just(new Output(WatchResult.DELIVERED, 7)));

        sender.afterHello(INTEGRATION_ID);
        scheduler.advanceTimeBy(59, TimeUnit.SECONDS);
        sender.onReport(INTEGRATION_ID, false).test().assertComplete();
        verify(useCase, times(1)).execute(any());

        scheduler.advanceTimeBy(1, TimeUnit.SECONDS);
        sender.onReport(INTEGRATION_ID, false).test().assertComplete();
        verify(useCase).execute(new Input(INTEGRATION_ID, 7, false));
    }

    @Test
    void should_recompute_on_the_first_report_of_a_connection_without_a_list() {
        when(useCase.execute(any())).thenReturn(Single.just(new Output(null, null)));

        sender.onReport(INTEGRATION_ID, false).test().assertComplete();

        verify(useCase).execute(new Input(INTEGRATION_ID, null, false));
    }

    @Test
    void should_recompute_within_the_interval_when_deletions_are_due_and_tell_the_list_is_current() {
        when(useCase.execute(any())).thenReturn(Single.just(new Output(WatchResult.DELIVERED, 7)), Single.just(new Output(null, 7)));

        sender.onReport(INTEGRATION_ID, false).test().assertValue(true);
        sender.onReport(INTEGRATION_ID, false).test().assertValue(false);
        sender.onReport(INTEGRATION_ID, true).test().assertValue(true);

        verify(useCase, times(2)).execute(any());
    }

    @Test
    void should_not_tell_the_list_is_current_when_the_agent_did_not_take_it() {
        when(useCase.execute(any())).thenReturn(
            Single.just(new Output(WatchResult.FAILED, null)),
            Single.just(new Output(WatchResult.NOT_SUPPORTED, null)),
            Single.just(new Output(null, null))
        );

        sender.onReport(INTEGRATION_ID, true).test().assertValue(false);
        sender.onReport(INTEGRATION_ID, true).test().assertValue(false);
        sender.onReport(INTEGRATION_ID, true).test().assertValue(false);
    }

    @Test
    void should_never_fail_a_report_and_wait_a_bounded_time() {
        when(useCase.execute(any())).thenReturn(Single.never());

        var observer = sender.onReport(INTEGRATION_ID, false).test();
        scheduler.advanceTimeBy(9, TimeUnit.SECONDS);
        observer.assertNotComplete();
        scheduler.advanceTimeBy(1, TimeUnit.SECONDS);
        observer.assertValue(false);

        when(useCase.execute(any())).thenReturn(Single.error(new RuntimeException("database down")));
        new WatchedListSender(useCase, scheduler).onReport(INTEGRATION_ID, true).test().assertValue(false);
        verify(useCase, times(2)).execute(any());
    }
}
