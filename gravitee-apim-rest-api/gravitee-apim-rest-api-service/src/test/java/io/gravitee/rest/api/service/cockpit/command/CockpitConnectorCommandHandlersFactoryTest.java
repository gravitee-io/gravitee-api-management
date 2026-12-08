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
package io.gravitee.rest.api.service.cockpit.command;

import static org.assertj.core.api.Assertions.assertThat;

import io.gravitee.exchange.api.command.CommandHandler;
import io.gravitee.exchange.api.command.goodbye.GoodByeCommand;
import io.gravitee.exchange.api.command.goodbye.GoodByeReply;
import io.gravitee.rest.api.service.cockpit.command.module.ModuleCommandHandler;
import io.reactivex.rxjava3.core.Single;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;

class CockpitConnectorCommandHandlersFactoryTest {

    @Test
    void should_add_a_module_handler_for_each_command_type_a_gamma_module_handles() {
        CommandHandler<GoodByeCommand, GoodByeReply> coreHandler = new CommandHandler<>() {
            @Override
            public String supportType() {
                return GoodByeCommand.COMMAND_TYPE;
            }

            @Override
            public Single<GoodByeReply> handle(GoodByeCommand command) {
                return Single.never();
            }
        };
        var factory = new CockpitConnectorCommandHandlersFactory(
            List.of(coreHandler),
            List.of(),
            List.of(),
            new StaticListableBeanFactory()
        );

        var handlers = factory.buildCommandHandlers(null);

        assertThat(handlers).contains(coreHandler);
        assertThat(handlers)
            .filteredOn(ModuleCommandHandler.class::isInstance)
            .extracting(CommandHandler::supportType)
            .containsExactly("AI_HUB");
    }
}
