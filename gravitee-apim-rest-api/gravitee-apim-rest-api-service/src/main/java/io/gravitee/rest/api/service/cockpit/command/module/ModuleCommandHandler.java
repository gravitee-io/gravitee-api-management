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
package io.gravitee.rest.api.service.cockpit.command.module;

import io.gravitee.exchange.api.command.Command;
import io.gravitee.exchange.api.command.CommandHandler;
import io.gravitee.exchange.api.command.Reply;
import io.gravitee.exchange.api.command.noreply.NoReply;
import io.reactivex.rxjava3.core.Single;
import java.util.Optional;
import lombok.CustomLog;
import org.springframework.beans.factory.ListableBeanFactory;

/**
 * Forwards a Cockpit command to the handler a Gamma module publishes for it. The connector reads its handlers once, when it
 * starts, and a module can load later, so the module handler is looked up when the command arrives.
 */
@CustomLog
public class ModuleCommandHandler implements CommandHandler<Command<?>, Reply<?>> {

    private final String type;
    private final ListableBeanFactory beanFactory;

    public ModuleCommandHandler(String type, ListableBeanFactory beanFactory) {
        this.type = type;
        this.beanFactory = beanFactory;
    }

    @Override
    public String supportType() {
        return type;
    }

    @Override
    public Single<Reply<?>> handle(Command<?> command) {
        return Single.defer(() ->
            moduleHandler()
                .map(moduleHandler -> moduleHandler.handle(command))
                .orElseGet(() -> Single.just(new NoReply(command.getId(), "No module handles command type '%s'".formatted(type))))
        ).onErrorReturn(error -> {
            log.error("Gamma module failed to handle Cockpit command [{}] of type [{}]", command.getId(), type, error);
            return new NoReply(command.getId(), "The module failed to handle command type '%s'".formatted(type));
        });
    }

    @SuppressWarnings("unchecked")
    private Optional<CommandHandler<Command<?>, Reply<?>>> moduleHandler() {
        return beanFactory
            .getBeansOfType(CommandHandler.class, false, false)
            .values()
            .stream()
            .filter(candidate -> !(candidate instanceof ModuleCommandHandler) && type.equals(candidate.supportType()))
            .map(candidate -> (CommandHandler<Command<?>, Reply<?>>) candidate)
            .findFirst();
    }
}
