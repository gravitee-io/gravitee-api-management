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
package io.gravitee.rest.api.service.impl;

import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.gravitee.common.event.Event;
import io.gravitee.common.event.EventManager;
import io.gravitee.rest.api.model.command.CommandEntity;
import io.gravitee.rest.api.model.command.CommandTags;
import io.gravitee.rest.api.service.UserAccessGuard;
import io.gravitee.rest.api.service.event.CommandEvent;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class InvalidateUserAccessCommandListenerTest {

    @Mock
    private UserAccessGuard userAccessGuard;

    @Mock
    private EventManager eventManager;

    private InvalidateUserAccessCommandListener listener;

    @BeforeEach
    void setUp() {
        listener = new InvalidateUserAccessCommandListener(new ObjectMapper(), userAccessGuard, eventManager);
    }

    @Test
    void should_drop_the_user_from_this_node_cache() {
        listener.onEvent(event(CommandTags.USER_ACCESS_UPDATE, "{\"userId\":\"user-id\"}"));

        verify(userAccessGuard).invalidateLocally("user-id");
    }

    @Test
    void should_ignore_another_command() {
        listener.onEvent(event(CommandTags.PARAMETER_CACHE_UPDATE, "{\"userId\":\"user-id\"}"));

        verifyNoInteractions(userAccessGuard);
    }

    @Test
    void should_ignore_an_unreadable_command() {
        listener.onEvent(event(CommandTags.USER_ACCESS_UPDATE, "not json"));

        verifyNoInteractions(userAccessGuard);
    }

    @SuppressWarnings("unchecked")
    private static Event<CommandEvent, CommandEntity> event(CommandTags tag, String content) {
        CommandEntity command = mock(CommandEntity.class);
        when(command.getTags()).thenReturn(List.of(tag));
        lenient().when(command.getContent()).thenReturn(content);
        Event<CommandEvent, CommandEntity> event = mock(Event.class);
        when(event.type()).thenReturn(CommandEvent.TO_PROCESS);
        when(event.content()).thenReturn(command);
        return event;
    }
}
