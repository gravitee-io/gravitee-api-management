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

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.gravitee.apim.core.audit.model.AuditActor;
import io.gravitee.apim.core.federated_subscription_status.domain_service.ClosedByProviderAccessDomainService;
import io.gravitee.apim.core.federated_subscription_status.model.FederatedSubscriptionStatus;
import io.gravitee.apim.core.federated_subscription_status.use_case.HandleStatusReportUseCase;
import io.gravitee.apim.core.federated_subscription_status.use_case.ListAccessDeletionsUseCase;
import io.gravitee.apim.core.federated_subscription_status.use_case.RetryHeldApprovalsUseCase;
import io.gravitee.apim.core.integration.model.IntegrationAgentState;
import io.gravitee.apim.core.integration.model.IntegrationApi;
import io.gravitee.apim.core.integration.model.ProductPlanSetting;
import io.gravitee.apim.core.subscription.use_case.CloseExpiredSubscriptionsUseCase;
import io.gravitee.exchange.api.command.CommandStatus;
import io.gravitee.integration.api.command.status.StatusReportCommand;
import io.gravitee.integration.api.command.status.StatusReportReply;
import io.gravitee.integration.api.model.BrokerStatus;
import io.gravitee.integration.api.model.Deletion;
import io.gravitee.integration.api.model.DeletionOutcome;
import io.gravitee.integration.api.model.OrganizationRead;
import io.gravitee.integration.api.model.PlanSecurityType;
import io.gravitee.integration.api.model.WatchedItemStatus;
import io.gravitee.integration.controller.command.IntegrationCommandContext;
import io.reactivex.rxjava3.core.Single;
import io.reactivex.rxjava3.schedulers.Schedulers;
import io.reactivex.rxjava3.schedulers.TestScheduler;
import io.reactivex.rxjava3.subjects.SingleSubject;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class StatusReportCommandHandlerTest {

    private static final String INTEGRATION_ID = "integration-id";
    private static final HandleStatusReportUseCase.AgentUser AGENT_USER = new HandleStatusReportUseCase.AgentUser(
        "organization-id",
        "user-id"
    );

    private final HandleStatusReportUseCase useCase = mock(HandleStatusReportUseCase.class);
    private final WatchedListSender sender = mock(WatchedListSender.class);
    private final ListAccessDeletionsUseCase listUseCase = mock(ListAccessDeletionsUseCase.class);
    private final RetryHeldApprovalsUseCase retryUseCase = mock(RetryHeldApprovalsUseCase.class);
    private final CloseExpiredSubscriptionsUseCase closeExpiredUseCase = mock(CloseExpiredSubscriptionsUseCase.class);
    private final IntegrationCommandContext context = new IntegrationCommandContext(true, "organization-id", "user-id");

    @BeforeEach
    void setUp() {
        context.setIntegrationId(INTEGRATION_ID);
        when(sender.onReport(any(), anyBoolean())).thenReturn(Single.just(false));
    }

    @Test
    void should_map_the_report_and_reply_succeeded() {
        when(useCase.execute(any())).thenReturn(new HandleStatusReportUseCase.Output(null, false));
        var command = new StatusReportCommand(
            new StatusReportCommand.Payload(
                new OrganizationRead("org-1", null),
                List.of(
                    new WatchedItemStatus("s-1", "r-1", "a-1", WatchedItemStatus.ProviderState.LIVE, "ok"),
                    new WatchedItemStatus("s-2", "r-2", "a-2", null, null)
                ),
                List.of(
                    new BrokerStatus(
                        "product-1",
                        "ms-1",
                        "cs-1",
                        BrokerStatus.ServiceState.EXISTS,
                        BrokerStatus.BasicAuth.ENABLED,
                        BrokerStatus.ManagementPort.REACHABLE,
                        List.of("user"),
                        "vpn-1"
                    ),
                    new BrokerStatus(
                        "product-1",
                        "ms-2",
                        "cs-2",
                        BrokerStatus.ServiceState.EXISTS,
                        BrokerStatus.BasicAuth.DISABLED,
                        null,
                        List.of()
                    ),
                    new BrokerStatus("product-1", "ms-3", null, null, null, null, null)
                ),
                List.of(
                    new io.gravitee.integration.api.model.ProductPlanSetting(
                        "product-1",
                        List.of(PlanSecurityType.MTLS, PlanSecurityType.UNKNOWN),
                        io.gravitee.integration.api.model.ProductPlanSetting.Source.ATTRIBUTE
                    )
                ),
                List.of("dropped-1"),
                List.of()
            )
        );

        var reply = reply(command);

        assertThat(reply.getCommandStatus()).isEqualTo(CommandStatus.SUCCEEDED);
        assertThat(reply.getCommandId()).isEqualTo(command.getId());
        assertThat(reply.getPayload().deletions()).isEmpty();
        var captor = ArgumentCaptor.forClass(HandleStatusReportUseCase.Input.class);
        verify(useCase).execute(captor.capture());
        assertThat(captor.getValue()).isEqualTo(
            new HandleStatusReportUseCase.Input(
                INTEGRATION_ID,
                new HandleStatusReportUseCase.Organization("org-1", null),
                List.of(
                    new HandleStatusReportUseCase.Item("s-1", "r-1", "a-1", HandleStatusReportUseCase.ProviderState.LIVE, "ok"),
                    new HandleStatusReportUseCase.Item("s-2", "r-2", "a-2", HandleStatusReportUseCase.ProviderState.UNKNOWN, null)
                ),
                Map.of(
                    "product-1",
                    List.of(
                        new IntegrationAgentState.Broker("ms-1", "cs-1", "EXISTS", "ENABLED", "REACHABLE", null, "vpn-1"),
                        new IntegrationAgentState.Broker("ms-2", "cs-2", "EXISTS", "DISABLED", null, null, null),
                        new IntegrationAgentState.Broker("ms-3", null, null, null, null, null, null)
                    )
                ),
                Map.of("product-1", new ProductPlanSetting(List.of(IntegrationApi.PlanType.MTLS), ProductPlanSetting.Source.ATTRIBUTE)),
                List.of(),
                1,
                AGENT_USER
            )
        );
        verify(sender).onReport(INTEGRATION_ID, false);
    }

    @Test
    void should_apply_a_report_without_payload_as_an_empty_one() {
        when(useCase.execute(any())).thenReturn(new HandleStatusReportUseCase.Output(null, false));

        reply(new StatusReportCommand());

        verify(useCase).execute(new HandleStatusReportUseCase.Input(INTEGRATION_ID, null, null, null, null, null, 0, AGENT_USER));
    }

    @Test
    void should_keep_absent_lists_absent() {
        when(useCase.execute(any())).thenReturn(new HandleStatusReportUseCase.Output(null, false));

        reply(new StatusReportCommand(new StatusReportCommand.Payload(null, null, null, null, null, null)));

        verify(useCase).execute(new HandleStatusReportUseCase.Input(INTEGRATION_ID, null, null, null, null, null, 0, AGENT_USER));
    }

    @Test
    void should_reply_the_refusal_as_an_error_and_still_refresh_the_list() {
        when(useCase.execute(any())).thenReturn(new HandleStatusReportUseCase.Output("Status sync stopped: held", true));

        var reply = reply(emptyReport());

        assertThat(reply.getCommandStatus()).isEqualTo(CommandStatus.ERROR);
        assertThat(reply.getErrorDetails()).isEqualTo("Status sync stopped: held");
        verify(sender).onReport(INTEGRATION_ID, true);
        verify(listUseCase, never()).execute(any());
    }

    @Test
    void should_make_the_held_approvals_again_once_the_report_is_applied() {
        when(useCase.execute(any())).thenReturn(new HandleStatusReportUseCase.Output(null, false));

        reply(emptyReport());

        verify(retryUseCase).execute(new RetryHeldApprovalsUseCase.Input(INTEGRATION_ID, "organization-id"));
    }

    @Test
    void should_reply_without_waiting_for_the_held_approvals() {
        when(useCase.execute(any())).thenReturn(new HandleStatusReportUseCase.Output(null, false));
        var release = new CountDownLatch(1);
        doAnswer(invocation -> release.await(5, TimeUnit.SECONDS))
            .when(retryUseCase)
            .execute(any());
        var executor = Executors.newFixedThreadPool(2);
        try {
            handler(Schedulers.from(executor)).handle(emptyReport()).test().awaitDone(2, TimeUnit.SECONDS).assertValueCount(1);
        } finally {
            release.countDown();
            executor.shutdownNow();
        }
    }

    @Test
    void should_make_no_held_approval_again_when_the_report_is_refused() {
        when(useCase.execute(any())).thenReturn(new HandleStatusReportUseCase.Output("Status sync stopped: held", false));

        reply(emptyReport());

        verify(retryUseCase, never()).execute(any());
    }

    @Test
    void should_reply_succeeded_whatever_the_held_approvals_give() {
        when(useCase.execute(any())).thenReturn(new HandleStatusReportUseCase.Output(null, false));
        doThrow(new IllegalStateException("down")).when(retryUseCase).execute(any());

        var reply = reply(emptyReport());

        assertThat(reply.getCommandStatus()).isEqualTo(CommandStatus.SUCCEEDED);
        verify(retryUseCase).execute(any());
    }

    @Test
    void should_close_the_expired_subscriptions_again_once_the_report_is_applied() {
        when(useCase.execute(any())).thenReturn(new HandleStatusReportUseCase.Output(null, false));

        reply(emptyReport());

        verify(closeExpiredUseCase).execute(
            new CloseExpiredSubscriptionsUseCase.Input(AuditActor.builder().userId("system").build(), INTEGRATION_ID)
        );
    }

    @Test
    void should_reply_without_waiting_for_the_close_of_the_expired_subscriptions() {
        when(useCase.execute(any())).thenReturn(new HandleStatusReportUseCase.Output(null, false));
        var started = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        doAnswer(invocation -> {
            started.countDown();
            release.await(5, TimeUnit.SECONDS);
            return null;
        })
            .when(closeExpiredUseCase)
            .execute(any());
        var executor = Executors.newFixedThreadPool(3);
        try {
            handler(Schedulers.from(executor)).handle(emptyReport()).test().awaitDone(2, TimeUnit.SECONDS).assertValueCount(1);
            assertThat(started.await(2, TimeUnit.SECONDS)).isTrue();
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        } finally {
            release.countDown();
            executor.shutdownNow();
        }
    }

    @Test
    void should_close_no_expired_subscription_when_the_report_is_refused() {
        when(useCase.execute(any())).thenReturn(new HandleStatusReportUseCase.Output("Status sync stopped: held", false));

        reply(emptyReport());

        verify(closeExpiredUseCase, never()).execute(any());
    }

    @Test
    void should_retry_nothing_when_the_integration_is_not_known() {
        context.setIntegrationId(null);
        when(useCase.execute(any())).thenReturn(new HandleStatusReportUseCase.Output(null, false));

        reply(emptyReport());

        verify(retryUseCase, never()).execute(any());
        verify(closeExpiredUseCase, never()).execute(any());
    }

    @Test
    void should_close_the_expired_subscriptions_whatever_the_held_approvals_give() {
        when(useCase.execute(any())).thenReturn(new HandleStatusReportUseCase.Output(null, false));
        doThrow(new IllegalStateException("down")).when(retryUseCase).execute(any());

        reply(emptyReport());

        verify(closeExpiredUseCase).execute(any());
    }

    @Test
    void should_reply_succeeded_whatever_the_close_of_the_expired_subscriptions_gives() {
        when(useCase.execute(any())).thenReturn(new HandleStatusReportUseCase.Output(null, false));
        doThrow(new IllegalStateException("down")).when(closeExpiredUseCase).execute(any());

        var reply = reply(emptyReport());

        assertThat(reply.getCommandStatus()).isEqualTo(CommandStatus.SUCCEEDED);
        verify(closeExpiredUseCase).execute(any());
    }

    @Test
    void should_not_refresh_a_list_on_a_connection_without_integration() {
        context.setIntegrationId(null);
        when(useCase.execute(any())).thenReturn(new HandleStatusReportUseCase.Output("refused", false));

        reply(emptyReport());

        verify(sender, never()).onReport(any(), anyBoolean());
    }

    @Test
    void should_list_the_deletions_due_once_the_agent_holds_the_current_list() {
        when(useCase.execute(any())).thenReturn(new HandleStatusReportUseCase.Output(null, true));
        when(sender.onReport(INTEGRATION_ID, true)).thenReturn(Single.just(true));
        when(listUseCase.execute(new ListAccessDeletionsUseCase.Input(INTEGRATION_ID))).thenReturn(
            new ListAccessDeletionsUseCase.Output(
                List.of(
                    new ClosedByProviderAccessDomainService.Deletion("r-1", "a-1", "org-1", "s-1"),
                    new ClosedByProviderAccessDomainService.Deletion(
                        FederatedSubscriptionStatus.DeletionKind.REGISTRATION,
                        "gravitee-mtls-app-1",
                        null,
                        "org-1",
                        "s-2"
                    )
                )
            )
        );

        var reply = reply(emptyReport());

        assertThat(reply.getPayload().deletions()).containsExactly(
            new Deletion(Deletion.Kind.ACCESS_REQUEST, "r-1", "a-1", "org-1", "s-1"),
            new Deletion(Deletion.Kind.REGISTRATION, "gravitee-mtls-app-1", null, "org-1", "s-2")
        );
    }

    @Test
    void should_read_the_deletions_on_the_scheduler_and_not_on_the_thread_completing_the_list() {
        when(useCase.execute(any())).thenReturn(new HandleStatusReportUseCase.Output(null, true));
        var listSent = SingleSubject.<Boolean>create();
        when(sender.onReport(INTEGRATION_ID, true)).thenReturn(listSent);
        when(listUseCase.execute(new ListAccessDeletionsUseCase.Input(INTEGRATION_ID))).thenReturn(
            new ListAccessDeletionsUseCase.Output(List.of())
        );
        var scheduler = new TestScheduler();
        var observer = handler(scheduler).handle(emptyReport()).test();
        scheduler.triggerActions();

        listSent.onSuccess(true);
        verify(listUseCase, never()).execute(any());

        scheduler.triggerActions();
        verify(listUseCase).execute(new ListAccessDeletionsUseCase.Input(INTEGRATION_ID));
        observer.assertValueCount(1);
    }

    @Test
    void should_list_no_deletion_while_the_agent_may_not_hold_the_current_list() {
        when(useCase.execute(any())).thenReturn(new HandleStatusReportUseCase.Output(null, true));
        when(sender.onReport(INTEGRATION_ID, true)).thenReturn(Single.just(false));
        when(listUseCase.execute(new ListAccessDeletionsUseCase.Input(INTEGRATION_ID))).thenReturn(
            new ListAccessDeletionsUseCase.Output(List.of(new ClosedByProviderAccessDomainService.Deletion("r-1", "a-1", "org-1", "s-1")))
        );

        var reply = reply(emptyReport());

        assertThat(reply.getPayload().deletions()).isEmpty();
        verify(listUseCase, never()).execute(any());
    }

    @Test
    void should_list_no_deletion_when_none_is_due() {
        when(useCase.execute(any())).thenReturn(new HandleStatusReportUseCase.Output(null, false));
        when(sender.onReport(INTEGRATION_ID, false)).thenReturn(Single.just(true));

        reply(emptyReport());

        verify(listUseCase, never()).execute(any());
    }

    @Test
    void should_map_the_outcomes_of_deletions_of_a_known_kind() {
        when(useCase.execute(any())).thenReturn(new HandleStatusReportUseCase.Output(null, false));
        var listed = new Deletion(Deletion.Kind.ACCESS_REQUEST, "r-1", "a-1", "org-1", "s-1");

        reply(
            new StatusReportCommand(
                new StatusReportCommand.Payload(
                    null,
                    List.of(),
                    null,
                    null,
                    null,
                    Arrays.asList(
                        new DeletionOutcome(listed, DeletionOutcome.Result.DELETED, null),
                        new DeletionOutcome(listed, DeletionOutcome.Result.SKIPPED, "another organization"),
                        new DeletionOutcome(listed, DeletionOutcome.Result.FAILED, null),
                        new DeletionOutcome(listed, DeletionOutcome.Result.UNKNOWN, null),
                        new DeletionOutcome(new Deletion(Deletion.Kind.REGISTRATION, "r-1", null), DeletionOutcome.Result.DELETED, null),
                        new DeletionOutcome(new Deletion(Deletion.Kind.UNKNOWN, "r-1", null), DeletionOutcome.Result.DELETED, null),
                        new DeletionOutcome(new Deletion(null, "r-1", null), DeletionOutcome.Result.DELETED, null),
                        null
                    )
                )
            )
        );

        var captor = ArgumentCaptor.forClass(HandleStatusReportUseCase.Input.class);
        verify(useCase).execute(captor.capture());
        var deletion = new ClosedByProviderAccessDomainService.Deletion("r-1", "a-1", "org-1", "s-1");
        assertThat(captor.getValue().deletionOutcomes()).containsExactly(
            new HandleStatusReportUseCase.DeletionOutcome(deletion, FederatedSubscriptionStatus.DeletionOutcome.DELETED),
            new HandleStatusReportUseCase.DeletionOutcome(deletion, FederatedSubscriptionStatus.DeletionOutcome.SKIPPED),
            new HandleStatusReportUseCase.DeletionOutcome(deletion, FederatedSubscriptionStatus.DeletionOutcome.FAILED),
            new HandleStatusReportUseCase.DeletionOutcome(deletion, null),
            new HandleStatusReportUseCase.DeletionOutcome(
                new ClosedByProviderAccessDomainService.Deletion(
                    FederatedSubscriptionStatus.DeletionKind.REGISTRATION,
                    "r-1",
                    null,
                    null,
                    null
                ),
                FederatedSubscriptionStatus.DeletionOutcome.DELETED
            ),
            null,
            null,
            null
        );
    }

    @Test
    void should_reply_a_generic_error_when_the_report_cannot_be_applied() {
        when(useCase.execute(any())).thenThrow(new RuntimeException("connection refused by db-host:5432"));

        var reply = reply(emptyReport());

        assertThat(reply.getCommandStatus()).isEqualTo(CommandStatus.ERROR);
        assertThat(reply.getErrorDetails()).isEqualTo(StatusReportCommandHandler.FAILED_MESSAGE);
    }

    @Test
    void should_reply_timed_out_before_the_agent_stops_waiting() {
        when(useCase.execute(any())).thenReturn(new HandleStatusReportUseCase.Output(null, false));
        when(sender.onReport(any(), anyBoolean())).thenReturn(Single.never());
        var scheduler = new TestScheduler();

        var observer = handler(scheduler).handle(emptyReport()).test();
        scheduler.advanceTimeBy(24, TimeUnit.SECONDS);
        observer.assertNoValues();
        scheduler.advanceTimeBy(1, TimeUnit.SECONDS);

        observer.assertValue(
            reply ->
                reply.getCommandStatus() == CommandStatus.ERROR &&
                StatusReportCommandHandler.TIMED_OUT_MESSAGE.equals(reply.getErrorDetails())
        );
    }

    /** Runs the handler's scheduled work now, before any timeout is due. */
    private StatusReportReply reply(StatusReportCommand command) {
        var scheduler = new TestScheduler();
        var observer = handler(scheduler).handle(command).test();
        scheduler.triggerActions();
        return observer.values().getFirst();
    }

    private StatusReportCommandHandler handler(io.reactivex.rxjava3.core.Scheduler scheduler) {
        return new StatusReportCommandHandler(useCase, listUseCase, sender, retryUseCase, closeExpiredUseCase, context, scheduler);
    }

    private static StatusReportCommand emptyReport() {
        return new StatusReportCommand(new StatusReportCommand.Payload(null, List.of(), null, null, null, null));
    }
}
