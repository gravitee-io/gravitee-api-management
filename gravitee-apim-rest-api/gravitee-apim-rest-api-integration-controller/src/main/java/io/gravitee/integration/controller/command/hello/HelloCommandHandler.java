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
package io.gravitee.integration.controller.command.hello;

import io.gravitee.apim.core.integration.use_case.CheckIntegrationUseCase;
import io.gravitee.apim.core.integration.use_case.RecordIntegrationAgentConnectionUseCase;
import io.gravitee.apim.infra.integration.IntegrationAgentCapabilities;
import io.gravitee.exchange.api.command.CommandHandler;
import io.gravitee.exchange.api.command.hello.HelloReply;
import io.gravitee.exchange.api.command.hello.HelloReplyPayload;
import io.gravitee.integration.api.command.IntegrationCommandType;
import io.gravitee.integration.api.command.hello.HelloCommand;
import io.gravitee.integration.controller.command.IntegrationCommandContext;
import io.gravitee.integration.controller.command.status.WatchedListSender;
import io.reactivex.rxjava3.core.Single;
import lombok.CustomLog;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
@CustomLog
public class HelloCommandHandler implements CommandHandler<HelloCommand, HelloReply> {

    private static final String RECORD_FAILURE_MESSAGE = "Unable to record the agent connection";

    private final CheckIntegrationUseCase checkIntegrationUseCase;
    private final IntegrationAgentCapabilities agentCapabilities;
    private final RecordIntegrationAgentConnectionUseCase recordIntegrationAgentConnectionUseCase;
    private final WatchedListSender watchedListSender;
    private final IntegrationCommandContext integrationCommandContext;

    @Override
    public String supportType() {
        return IntegrationCommandType.HELLO.name();
    }

    @Override
    public Single<HelloReply> handle(HelloCommand command) {
        return Single.fromCallable(() -> {
            var payload = command.getPayload();
            var result = checkIntegrationUseCase.execute(
                new CheckIntegrationUseCase.Input(
                    integrationCommandContext.getOrganizationId(),
                    integrationCommandContext.getUserId(),
                    payload.getTargetId(),
                    payload.getProvider()
                )
            );

            if (result.success()) {
                try {
                    recordIntegrationAgentConnectionUseCase.execute(
                        new RecordIntegrationAgentConnectionUseCase.Input(
                            payload.getTargetId(),
                            payload.getCapabilities(),
                            payload.getOrganization() != null ? payload.getOrganization().id() : null
                        )
                    );
                } catch (RuntimeException e) {
                    // Refused rather than connected: an organization read that is not recorded would never be checked.
                    log.error("Unable to record the agent connection for integration [{}]", payload.getTargetId(), e);
                    return new HelloReply(command.getId(), RECORD_FAILURE_MESSAGE);
                }
                integrationCommandContext.setIntegrationId(payload.getTargetId());
                agentCapabilities.register(payload.getTargetId(), payload.getCapabilities());
                // The agent starts no status sync before it has a list to read.
                watchedListSender.afterHello(payload.getTargetId());
                // A held integration still gets a successful reply: the agent must stay connected to resume it.
                return new HelloReply(command.getId(), HelloReplyPayload.builder().targetId(payload.getTargetId()).build());
            }

            return new HelloReply(command.getId(), result.message());
        })
            .doOnError(throwable ->
                log.error("Unable to process hello command payload for target [{}]", command.getPayload().getTargetId(), throwable)
            )
            .onErrorReturn(throwable -> new HelloReply(command.getId(), throwable.getMessage()));
    }
}
