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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.common.base.Ticker;
import io.gravitee.node.api.Node;
import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.repository.management.api.CommandRepository;
import io.gravitee.repository.management.api.UserRepository;
import io.gravitee.repository.management.model.Command;
import io.gravitee.repository.management.model.User;
import io.gravitee.repository.management.model.UserStatus;
import io.gravitee.rest.api.model.InvalidateUserAccessCommandEntity;
import io.gravitee.rest.api.model.command.CommandTags;
import io.gravitee.rest.api.service.exceptions.UserNotActiveException;
import io.gravitee.rest.api.service.exceptions.UserSessionRevokedException;
import java.util.Date;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@ExtendWith(MockitoExtension.class)
class UserAccessGuardImplTest {

    private static final String USER_ID = "user-id";
    private static final Date CUT_OFF = new Date(1_700_000_000_000L);

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Mock
    private UserRepository userRepository;

    @Mock
    private CommandRepository commandRepository;

    @Mock
    private Node node;

    private final AtomicLong nanos = new AtomicLong();
    private final Ticker ticker = new Ticker() {
        @Override
        public long read() {
            return nanos.get();
        }
    };

    private UserAccessGuardImpl guard;

    @BeforeEach
    void setUp() {
        lenient().when(node.id()).thenReturn("node-id");
        guard = new UserAccessGuardImpl(userRepository, commandRepository, node, objectMapper, ticker);
    }

    @Test
    void should_let_an_active_user_act() throws Exception {
        givenUser(UserStatus.ACTIVE, null);

        assertThatCode(() -> guard.assertCanAct(USER_ID)).doesNotThrowAnyException();
        assertThatCode(() -> guard.assertSessionIsValid(USER_ID, new Date())).doesNotThrowAnyException();
    }

    @Test
    void should_let_a_pending_user_act() throws Exception {
        givenUser(UserStatus.PENDING, null);

        assertThatCode(() -> guard.assertCanAct(USER_ID)).doesNotThrowAnyException();
    }

    @ParameterizedTest
    @EnumSource(value = UserStatus.class, names = { "SUSPENDED", "ARCHIVED", "REJECTED" })
    void should_refuse_a_user_who_may_not_act(UserStatus status) throws Exception {
        givenUser(status, null);

        assertThatThrownBy(() -> guard.assertCanAct(USER_ID)).isInstanceOf(UserNotActiveException.class);
        assertThatThrownBy(() -> guard.assertSessionIsValid(USER_ID, new Date())).isInstanceOf(UserNotActiveException.class);
    }

    @Test
    void should_refuse_an_unknown_user() throws Exception {
        when(userRepository.findById(USER_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> guard.assertCanAct(USER_ID)).isInstanceOf(UserNotActiveException.class);
    }

    @Test
    void should_refuse_a_session_issued_before_the_cut_off() throws Exception {
        givenUser(UserStatus.ACTIVE, CUT_OFF);

        assertThatThrownBy(() -> guard.assertSessionIsValid(USER_ID, new Date(CUT_OFF.getTime() - 60_000))).isInstanceOf(
            UserSessionRevokedException.class
        );
    }

    @Test
    void should_refuse_a_session_issued_in_the_second_of_the_cut_off() throws Exception {
        givenUser(UserStatus.ACTIVE, new Date(CUT_OFF.getTime() + 500));

        // a JWT carries its issue time in seconds
        assertThatThrownBy(() -> guard.assertSessionIsValid(USER_ID, CUT_OFF)).isInstanceOf(UserSessionRevokedException.class);
    }

    @Test
    void should_refuse_a_session_without_issue_time_when_there_is_a_cut_off() throws Exception {
        givenUser(UserStatus.ACTIVE, CUT_OFF);

        assertThatThrownBy(() -> guard.assertSessionIsValid(USER_ID, null)).isInstanceOf(UserSessionRevokedException.class);
    }

    @Test
    void should_accept_a_session_issued_after_the_cut_off() throws Exception {
        givenUser(UserStatus.ACTIVE, CUT_OFF);

        assertThatCode(() -> guard.assertSessionIsValid(USER_ID, new Date(CUT_OFF.getTime() + 1_000))).doesNotThrowAnyException();
    }

    @Test
    void should_not_apply_the_cut_off_to_a_personal_access_token() throws Exception {
        givenUser(UserStatus.ACTIVE, CUT_OFF);

        assertThatCode(() -> guard.assertCanAct(USER_ID)).doesNotThrowAnyException();
    }

    @Test
    void should_read_the_user_once_while_it_is_cached() throws Exception {
        givenUser(UserStatus.ACTIVE, null);

        guard.assertCanAct(USER_ID);
        guard.assertSessionIsValid(USER_ID, new Date());

        verify(userRepository, times(1)).findById(USER_ID);
    }

    @Test
    void should_read_the_user_again_once_invalidated() throws Exception {
        givenUser(UserStatus.ACTIVE, null);
        guard.assertCanAct(USER_ID);

        givenUser(UserStatus.SUSPENDED, CUT_OFF);
        guard.invalidateLocally(USER_ID);

        assertThatThrownBy(() -> guard.assertCanAct(USER_ID)).isInstanceOf(UserNotActiveException.class);
    }

    @Test
    void should_read_the_user_again_once_its_entry_expires() throws Exception {
        givenUser(UserStatus.ACTIVE, null);
        guard.assertCanAct(USER_ID);

        givenUser(UserStatus.SUSPENDED, CUT_OFF);
        nanos.addAndGet(TimeUnit.SECONDS.toNanos(29));
        assertThatCode(() -> guard.assertCanAct(USER_ID)).doesNotThrowAnyException();

        nanos.addAndGet(TimeUnit.SECONDS.toNanos(1));
        assertThatThrownBy(() -> guard.assertCanAct(USER_ID)).isInstanceOf(UserNotActiveException.class);
    }

    @Test
    void should_not_keep_a_read_that_an_invalidation_overtook() throws Exception {
        var active = user(UserStatus.ACTIVE, null);
        var suspended = user(UserStatus.SUSPENDED, CUT_OFF);
        when(userRepository.findById(USER_ID))
            .thenAnswer(invocation -> {
                // The suspension lands while this read is in flight.
                guard.invalidateLocally(USER_ID);
                return Optional.of(active);
            })
            .thenReturn(Optional.of(suspended));

        guard.assertCanAct(USER_ID);

        assertThatThrownBy(() -> guard.assertCanAct(USER_ID)).isInstanceOf(UserNotActiveException.class);
    }

    @Test
    void should_drop_the_user_again_once_the_transaction_of_the_change_completes() throws Exception {
        TransactionSynchronizationManager.initSynchronization();
        try {
            givenUser(UserStatus.ACTIVE, null);
            guard.invalidate("DEFAULT", USER_ID);
            // Read before the change is committed: the old state is cached.
            guard.assertCanAct(USER_ID);

            givenUser(UserStatus.SUSPENDED, CUT_OFF);
            TransactionSynchronizationManager.getSynchronizations().forEach(synchronization ->
                synchronization.afterCompletion(TransactionSynchronization.STATUS_COMMITTED)
            );

            assertThatThrownBy(() -> guard.assertCanAct(USER_ID)).isInstanceOf(UserNotActiveException.class);
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    void should_tell_the_other_nodes_to_drop_the_user_on_invalidate() throws Exception {
        givenUser(UserStatus.ACTIVE, null);
        guard.assertCanAct(USER_ID);
        givenUser(UserStatus.SUSPENDED, CUT_OFF);

        guard.invalidate("DEFAULT", USER_ID);

        assertThatThrownBy(() -> guard.assertCanAct(USER_ID)).isInstanceOf(UserNotActiveException.class);
        var captor = ArgumentCaptor.forClass(Command.class);
        verify(commandRepository).create(captor.capture());
        var command = captor.getValue();
        assertThat(command.getOrganizationId()).isEqualTo("DEFAULT");
        assertThat(command.getFrom()).isEqualTo("node-id");
        assertThat(command.getTo()).isEqualTo("MANAGEMENT_APIS");
        assertThat(command.getTags()).isEqualTo(List.of(CommandTags.USER_ACCESS_UPDATE.name()));
        assertThat(command.getExpiredAt()).isAfter(new Date());
        assertThat(objectMapper.readValue(command.getContent(), InvalidateUserAccessCommandEntity.class).getUserId()).isEqualTo(USER_ID);
    }

    @Test
    void should_drop_the_user_here_even_when_the_other_nodes_cannot_be_told() throws Exception {
        givenUser(UserStatus.ACTIVE, null);
        guard.assertCanAct(USER_ID);
        givenUser(UserStatus.SUSPENDED, CUT_OFF);
        when(commandRepository.create(any())).thenThrow(new TechnicalException("commands unavailable"));

        assertThatCode(() -> guard.invalidate("DEFAULT", USER_ID)).doesNotThrowAnyException();

        assertThatThrownBy(() -> guard.assertCanAct(USER_ID)).isInstanceOf(UserNotActiveException.class);
    }

    private void givenUser(UserStatus status, Date sessionsValidAfter) throws Exception {
        when(userRepository.findById(USER_ID)).thenReturn(Optional.of(user(status, sessionsValidAfter)));
    }

    private static User user(UserStatus status, Date sessionsValidAfter) {
        var user = new User();
        user.setId(USER_ID);
        user.setStatus(status);
        user.setSessionsValidAfter(sessionsValidAfter);
        return user;
    }
}
