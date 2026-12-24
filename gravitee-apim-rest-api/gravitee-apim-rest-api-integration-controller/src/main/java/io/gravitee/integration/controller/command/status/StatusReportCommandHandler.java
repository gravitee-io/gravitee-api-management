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

import io.gravitee.apim.core.audit.model.AuditActor;
import io.gravitee.apim.core.federated_subscription_status.domain_service.ClosedByProviderAccessDomainService;
import io.gravitee.apim.core.federated_subscription_status.model.FederatedSubscriptionStatus;
import io.gravitee.apim.core.federated_subscription_status.use_case.HandleStatusReportUseCase;
import io.gravitee.apim.core.federated_subscription_status.use_case.ListAccessDeletionsUseCase;
import io.gravitee.apim.core.federated_subscription_status.use_case.RetryHeldApprovalsUseCase;
import io.gravitee.apim.core.integration.model.IntegrationAgentState;
import io.gravitee.apim.core.integration.model.ProductPlanSetting;
import io.gravitee.apim.core.subscription.use_case.CloseExpiredSubscriptionsUseCase;
import io.gravitee.apim.infra.adapter.IntegrationAdapter;
import io.gravitee.exchange.api.command.CommandHandler;
import io.gravitee.integration.api.command.IntegrationCommandType;
import io.gravitee.integration.api.command.status.StatusReportCommand;
import io.gravitee.integration.api.command.status.StatusReportReply;
import io.gravitee.integration.api.model.BrokerStatus;
import io.gravitee.integration.api.model.Deletion;
import io.gravitee.integration.api.model.DeletionOutcome;
import io.gravitee.integration.api.model.WatchedItemStatus;
import io.gravitee.integration.controller.command.IntegrationCommandContext;
import io.reactivex.rxjava3.core.Scheduler;
import io.reactivex.rxjava3.core.Single;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import lombok.CustomLog;
import lombok.RequiredArgsConstructor;

/**
 * Applies the status reports of a connection's agent, off the event loop and within the agent's wait for the reply.
 */
@RequiredArgsConstructor
@CustomLog
public class StatusReportCommandHandler implements CommandHandler<StatusReportCommand, StatusReportReply> {

    /** Below the 30 seconds the agent waits for the reply. */
    static final long TIMEOUT_SECONDS = 25;
    static final String TIMED_OUT_MESSAGE = "Status report timed out";
    static final String FAILED_MESSAGE = "Status report failed";

    private final HandleStatusReportUseCase handleStatusReportUseCase;
    private final ListAccessDeletionsUseCase listAccessDeletionsUseCase;
    private final WatchedListSender watchedListSender;
    private final RetryHeldApprovalsUseCase retryHeldApprovalsUseCase;
    private final CloseExpiredSubscriptionsUseCase closeExpiredSubscriptionsUseCase;
    private final IntegrationCommandContext integrationCommandContext;
    private final Scheduler scheduler;

    @Override
    public String supportType() {
        return IntegrationCommandType.STATUS_REPORT.name();
    }

    @Override
    public Single<StatusReportReply> handle(StatusReportCommand command) {
        var integrationId = integrationCommandContext.getIntegrationId();
        return Single.fromCallable(() -> handleStatusReportUseCase.execute(toInput(integrationId, agentUser(), command.getPayload())))
            .flatMap(output ->
                // The sender completes on the connection's thread: the deletions are read back on the scheduler.
                (integrationId != null ? watchedListSender.onReport(integrationId, output.deletionsDue()) : Single.just(false)).observeOn(
                    scheduler
                ).map(listCurrent -> {
                    var reply = reply(command, integrationId, output, listCurrent);
                    retryAfter(integrationId, output);
                    return reply;
                })
            )
            .subscribeOn(scheduler)
            .timeout(TIMEOUT_SECONDS, TimeUnit.SECONDS, scheduler, Single.fromCallable(() -> timedOut(command, integrationId)))
            .onErrorReturn(error -> {
                log.error("Unable to apply the status report of integration [{}]", integrationId, error);
                return new StatusReportReply(command.getId(), FAILED_MESSAGE);
            });
    }

    /** Off the reply's time-out: each call waits for the agent's answer to its own command. */
    private void retryAfter(String integrationId, HandleStatusReportUseCase.Output output) {
        if (integrationId == null || output.refusal() != null) {
            return;
        }
        var retry = new RetryHeldApprovalsUseCase.Input(integrationId, integrationCommandContext.getOrganizationId());
        inBackground(integrationId, "make the held federated mTLS approvals again", () -> retryHeldApprovalsUseCase.execute(retry));
        var close = new CloseExpiredSubscriptionsUseCase.Input(AuditActor.builder().userId("system").build(), integrationId);
        inBackground(integrationId, "close the expired subscriptions", () -> closeExpiredSubscriptionsUseCase.execute(close));
    }

    private void inBackground(String integrationId, String what, Runnable work) {
        scheduler.scheduleDirect(() -> {
            try {
                work.run();
            } catch (RuntimeException e) {
                log.warn("Failed to {} for integration [{}]", what, integrationId, e);
            }
        });
    }

    /** Deletions are listed only once the agent holds the watched list without them: it skips deleting an access it still watches. */
    private StatusReportReply reply(
        StatusReportCommand command,
        String integrationId,
        HandleStatusReportUseCase.Output output,
        boolean listCurrent
    ) {
        if (output.refusal() != null) {
            return new StatusReportReply(command.getId(), output.refusal());
        }
        var deletions = output.deletionsDue() && listCurrent
            ? listAccessDeletionsUseCase
                .execute(new ListAccessDeletionsUseCase.Input(integrationId))
                .deletions()
                .stream()
                .map(StatusReportCommandHandler::toDeletion)
                .toList()
            : List.<Deletion>of();
        return new StatusReportReply(command.getId(), new StatusReportReply.Payload(deletions));
    }

    private static Deletion toDeletion(ClosedByProviderAccessDomainService.Deletion deletion) {
        return new Deletion(
            deletion.kind() == FederatedSubscriptionStatus.DeletionKind.REGISTRATION
                ? Deletion.Kind.REGISTRATION
                : Deletion.Kind.ACCESS_REQUEST,
            deletion.registrationId(),
            deletion.accessRequestId(),
            deletion.organizationId(),
            deletion.subscriptionId()
        );
    }

    /** An outcome of a deletion of an unknown kind is ignored. */
    private static HandleStatusReportUseCase.DeletionOutcome toOutcome(DeletionOutcome outcome) {
        if (outcome == null || outcome.deletion() == null) {
            return null;
        }
        var kind = switch (outcome.deletion().kind() != null ? outcome.deletion().kind() : Deletion.Kind.UNKNOWN) {
            case ACCESS_REQUEST -> FederatedSubscriptionStatus.DeletionKind.ACCESS_REQUEST;
            case REGISTRATION -> FederatedSubscriptionStatus.DeletionKind.REGISTRATION;
            case UNKNOWN -> null;
        };
        if (kind == null) {
            return null;
        }
        var deletion = outcome.deletion();
        var result = switch (outcome.result() != null ? outcome.result() : DeletionOutcome.Result.UNKNOWN) {
            case DELETED -> FederatedSubscriptionStatus.DeletionOutcome.DELETED;
            case SKIPPED -> FederatedSubscriptionStatus.DeletionOutcome.SKIPPED;
            case FAILED -> FederatedSubscriptionStatus.DeletionOutcome.FAILED;
            case UNKNOWN -> null;
        };
        return new HandleStatusReportUseCase.DeletionOutcome(
            new ClosedByProviderAccessDomainService.Deletion(
                kind,
                deletion.registrationId(),
                deletion.accessRequestId(),
                deletion.organizationId(),
                deletion.subscriptionId()
            ),
            result
        );
    }

    private static StatusReportReply timedOut(StatusReportCommand command, String integrationId) {
        log.warn("Status report of integration [{}] not applied in {} seconds", integrationId, TIMEOUT_SECONDS);
        return new StatusReportReply(command.getId(), TIMED_OUT_MESSAGE);
    }

    private HandleStatusReportUseCase.AgentUser agentUser() {
        return new HandleStatusReportUseCase.AgentUser(
            integrationCommandContext.getOrganizationId(),
            integrationCommandContext.getUserId()
        );
    }

    static HandleStatusReportUseCase.Input toInput(
        String integrationId,
        HandleStatusReportUseCase.AgentUser agentUser,
        StatusReportCommand.Payload payload
    ) {
        if (payload == null) {
            return new HandleStatusReportUseCase.Input(integrationId, null, null, null, null, null, 0, agentUser);
        }
        var organization = payload.organization() != null
            ? new HandleStatusReportUseCase.Organization(payload.organization().id(), payload.organization().failure())
            : null;
        var items = payload.items() != null ? payload.items().stream().map(StatusReportCommandHandler::toItem).toList() : null;
        return new HandleStatusReportUseCase.Input(
            integrationId,
            organization,
            items,
            toBrokers(payload.brokers()),
            toSettings(payload.productPlanSettings()),
            payload.deletionOutcomes() != null
                ? payload.deletionOutcomes().stream().map(StatusReportCommandHandler::toOutcome).toList()
                : null,
            payload.droppedSubscriptionIds() != null ? payload.droppedSubscriptionIds().size() : 0,
            agentUser
        );
    }

    private static HandleStatusReportUseCase.Item toItem(WatchedItemStatus item) {
        if (item == null) {
            return null;
        }
        return new HandleStatusReportUseCase.Item(
            item.subscriptionId(),
            item.registrationId(),
            item.accessRequestId(),
            stateOf(item.providerState()),
            item.message()
        );
    }

    /** A state a newer agent reports and this APIM does not know is read as unknown, not as a failed report. */
    private static HandleStatusReportUseCase.ProviderState stateOf(Enum<?> state) {
        return Arrays.stream(HandleStatusReportUseCase.ProviderState.values())
            .filter(known -> state != null && known.name().equals(state.name()))
            .findFirst()
            .orElse(HandleStatusReportUseCase.ProviderState.UNKNOWN);
    }

    /** One broker per messaging service of a product; a service without cloud service id arrives with no state, kept as is. */
    private static Map<String, List<IntegrationAgentState.Broker>> toBrokers(List<BrokerStatus> brokers) {
        if (brokers == null) {
            return null;
        }
        var result = new HashMap<String, List<IntegrationAgentState.Broker>>();
        brokers
            .stream()
            .filter(Objects::nonNull)
            .forEach(broker ->
                result
                    .computeIfAbsent(broker.productId(), productId -> new ArrayList<>())
                    .add(
                        new IntegrationAgentState.Broker(
                            broker.messagingServiceId(),
                            broker.cloudServiceId(),
                            nameOf(broker.serviceState()),
                            nameOf(broker.basicAuth()),
                            nameOf(broker.managementPort()),
                            null,
                            broker.msgVpnName()
                        )
                    )
            );
        return result;
    }

    private static Map<String, ProductPlanSetting> toSettings(List<io.gravitee.integration.api.model.ProductPlanSetting> settings) {
        if (settings == null) {
            return null;
        }
        var result = new HashMap<String, ProductPlanSetting>();
        settings
            .stream()
            .filter(Objects::nonNull)
            .forEach(setting ->
                result.put(
                    setting.productId(),
                    new ProductPlanSetting(
                        setting.planTypes() != null
                            ? setting.planTypes().stream().map(IntegrationAdapter.INSTANCE::map).filter(Objects::nonNull).toList()
                            : List.of(),
                        sourceOf(setting.source())
                    )
                )
            );
        return result;
    }

    private static ProductPlanSetting.Source sourceOf(io.gravitee.integration.api.model.ProductPlanSetting.Source source) {
        return Arrays.stream(ProductPlanSetting.Source.values())
            .filter(known -> source != null && known.name().equals(source.name()))
            .findFirst()
            .orElse(ProductPlanSetting.Source.UNKNOWN);
    }

    private static String nameOf(Enum<?> value) {
        return value != null ? value.name() : null;
    }
}
