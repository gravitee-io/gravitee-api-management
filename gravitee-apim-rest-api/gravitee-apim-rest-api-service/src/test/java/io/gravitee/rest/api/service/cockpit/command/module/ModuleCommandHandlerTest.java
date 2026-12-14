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

import static org.assertj.core.api.Assertions.assertThat;

import io.gravitee.cockpit.api.command.v1.CockpitCommandType;
import io.gravitee.cockpit.api.command.v1.aihub.AiHubCommand;
import io.gravitee.cockpit.api.command.v1.aihub.AiHubCommandPayload;
import io.gravitee.cockpit.api.command.v1.aihub.AiHubReply;
import io.gravitee.exchange.api.command.Command;
import io.gravitee.exchange.api.command.CommandHandler;
import io.gravitee.exchange.api.command.CommandStatus;
import io.gravitee.exchange.api.command.Reply;
import io.reactivex.rxjava3.core.Single;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.BeanCreationException;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.beans.factory.support.BeanDefinitionBuilder;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.beans.factory.support.StaticListableBeanFactory;

class ModuleCommandHandlerTest {

    private final StaticListableBeanFactory beanFactory = new StaticListableBeanFactory();
    private final ModuleCommandHandler handler = new ModuleCommandHandler(CockpitCommandType.AI_HUB.name(), beanFactory);

    @Test
    void should_hand_the_command_to_the_module_handler_registered_after_startup() {
        beanFactory.addBean("aihub.aiHubCommandHandler", new SucceedingAiHubHandler());

        var reply = handler.handle(anAiHubCommand()).blockingGet();

        assertThat(reply).isInstanceOf(AiHubReply.class);
        assertThat(reply.getCommandStatus()).isEqualTo(CommandStatus.SUCCEEDED);
    }

    @Test
    void should_answer_an_error_when_no_module_handles_the_command_type() {
        var command = anAiHubCommand();

        var reply = handler.handle(command).blockingGet();

        assertThat(reply.getCommandStatus()).isEqualTo(CommandStatus.ERROR);
        assertThat(reply.getCommandId()).isEqualTo(command.getId());
        assertThat(reply.getErrorDetails()).contains("AI_HUB");
    }

    @Test
    void should_not_hand_the_command_to_itself() {
        beanFactory.addBean("cockpitAiHubCommandHandler", handler);

        var reply = handler.handle(anAiHubCommand()).blockingGet();

        assertThat(reply.getCommandStatus()).isEqualTo(CommandStatus.ERROR);
    }

    @Test
    void should_not_create_a_prototype_handler_to_find_the_module_handler() {
        var factory = new DefaultListableBeanFactory();
        factory.registerBeanDefinition(
            "prototypeHandler",
            BeanDefinitionBuilder.genericBeanDefinition(CountingHandler.class).setScope(BeanDefinition.SCOPE_PROTOTYPE).getBeanDefinition()
        );
        factory.registerSingleton("aihub.aiHubCommandHandler", new SucceedingAiHubHandler());
        CountingHandler.created.set(0);

        var reply = new ModuleCommandHandler(CockpitCommandType.AI_HUB.name(), factory).handle(anAiHubCommand()).blockingGet();

        assertThat(reply.getCommandStatus()).isEqualTo(CommandStatus.SUCCEEDED);
        assertThat(CountingHandler.created).hasValue(0);
    }

    @Test
    void should_answer_an_error_when_the_module_handler_lookup_fails() {
        var failingFactory = new StaticListableBeanFactory() {
            @Override
            public <T> Map<String, T> getBeansOfType(Class<T> type, boolean includeNonSingletons, boolean allowEagerInit) {
                throw new BeanCreationException("aihub.aiHubCommandHandler", "context closing");
            }
        };
        var command = anAiHubCommand();

        var reply = new ModuleCommandHandler(CockpitCommandType.AI_HUB.name(), failingFactory).handle(command).blockingGet();

        assertThat(reply.getCommandStatus()).isEqualTo(CommandStatus.ERROR);
        assertThat(reply.getCommandId()).isEqualTo(command.getId());
    }

    @Test
    void should_answer_an_error_when_the_module_handler_throws() {
        beanFactory.addBean(
            "aihub.aiHubCommandHandler",
            new FailingAiHubHandler(() -> {
                throw new IllegalStateException("boom");
            })
        );
        var command = anAiHubCommand();

        var reply = handler.handle(command).blockingGet();

        assertThat(reply.getCommandStatus()).isEqualTo(CommandStatus.ERROR);
        assertThat(reply.getCommandId()).isEqualTo(command.getId());
    }

    @Test
    void should_answer_an_error_when_the_module_handler_emits_an_error() {
        beanFactory.addBean("aihub.aiHubCommandHandler", new FailingAiHubHandler(() -> Single.error(new IllegalStateException("boom"))));
        var command = anAiHubCommand();

        var reply = handler.handle(command).blockingGet();

        assertThat(reply.getCommandStatus()).isEqualTo(CommandStatus.ERROR);
        assertThat(reply.getCommandId()).isEqualTo(command.getId());
    }

    private static AiHubCommand anAiHubCommand() {
        return new AiHubCommand(AiHubCommandPayload.builder().organizationId("org").environmentId("env").userId("user").build());
    }

    public static class CountingHandler extends SucceedingAiHubHandler {

        static final AtomicInteger created = new AtomicInteger();

        public CountingHandler() {
            created.incrementAndGet();
        }
    }

    record FailingAiHubHandler(Supplier<Single<Reply<?>>> failure) implements CommandHandler<Command<?>, Reply<?>> {
        @Override
        public String supportType() {
            return CockpitCommandType.AI_HUB.name();
        }

        @Override
        public Single<Reply<?>> handle(Command<?> command) {
            return failure.get();
        }
    }

    static class SucceedingAiHubHandler implements CommandHandler<Command<?>, Reply<?>> {

        @Override
        public String supportType() {
            return CockpitCommandType.AI_HUB.name();
        }

        @Override
        public Single<Reply<?>> handle(Command<?> command) {
            return Single.just(new AiHubReply(command.getId(), CommandStatus.SUCCEEDED));
        }
    }
}
