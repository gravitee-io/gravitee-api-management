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
package io.gravitee.integration.controller.command;

import io.gravitee.apim.core.federated_subscription_status.use_case.HandleStatusReportUseCase;
import io.gravitee.apim.core.federated_subscription_status.use_case.ListAccessDeletionsUseCase;
import io.gravitee.apim.core.federated_subscription_status.use_case.RetryHeldApprovalsUseCase;
import io.gravitee.apim.core.federated_subscription_status.use_case.SendWatchedListUseCase;
import io.gravitee.apim.core.integration.use_case.CheckIntegrationUseCase;
import io.gravitee.apim.core.integration.use_case.IngestFederatedApisUseCase;
import io.gravitee.apim.core.integration.use_case.RecordIntegrationAgentConnectionUseCase;
import io.gravitee.apim.core.subscription.use_case.CloseExpiredSubscriptionsUseCase;
import io.gravitee.apim.infra.integration.IntegrationAgentCapabilities;
import io.gravitee.exchange.api.command.Command;
import io.gravitee.exchange.api.command.CommandHandler;
import io.gravitee.exchange.api.command.Reply;
import io.gravitee.exchange.api.controller.ControllerCommandContext;
import io.gravitee.exchange.api.controller.ControllerCommandHandlersFactory;
import io.gravitee.integration.controller.command.hello.HelloCommandHandler;
import io.gravitee.integration.controller.command.ingest.IngestCommandHandler;
import io.gravitee.integration.controller.command.status.StatusReportCommandHandler;
import io.gravitee.integration.controller.command.status.WatchedListSender;
import io.reactivex.rxjava3.core.Scheduler;
import java.util.List;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
public class IntegrationControllerCommandHandlerFactory implements ControllerCommandHandlersFactory {

    private final CheckIntegrationUseCase checkIntegrationUseCase;
    private final IngestFederatedApisUseCase ingestFederatedApisUseCase;
    private final IntegrationAgentCapabilities agentCapabilities;
    private final RecordIntegrationAgentConnectionUseCase recordIntegrationAgentConnectionUseCase;
    private final HandleStatusReportUseCase handleStatusReportUseCase;
    private final SendWatchedListUseCase sendWatchedListUseCase;
    private final ListAccessDeletionsUseCase listAccessDeletionsUseCase;
    private final RetryHeldApprovalsUseCase retryHeldApprovalsUseCase;
    private final CloseExpiredSubscriptionsUseCase closeExpiredSubscriptionsUseCase;
    /** Runs the status work off the event loop: it reads and writes the database. */
    private final Scheduler scheduler;

    @Override
    public List<CommandHandler<? extends Command<?>, ? extends Reply<?>>> buildCommandHandlers(
        final ControllerCommandContext controllerCommandContext
    ) {
        var context = (IntegrationCommandContext) controllerCommandContext;
        var watchedListSender = new WatchedListSender(sendWatchedListUseCase, scheduler);
        return List.of(
            new HelloCommandHandler(
                checkIntegrationUseCase,
                agentCapabilities,
                recordIntegrationAgentConnectionUseCase,
                watchedListSender,
                context
            ),
            new IngestCommandHandler(ingestFederatedApisUseCase, context),
            new StatusReportCommandHandler(
                handleStatusReportUseCase,
                listAccessDeletionsUseCase,
                watchedListSender,
                retryHeldApprovalsUseCase,
                closeExpiredSubscriptionsUseCase,
                context,
                scheduler
            )
        );
    }
}
