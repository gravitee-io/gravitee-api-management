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
package io.gravitee.gamma.rest.core.live_session.domain_service;

import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.API_ID;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.NOW;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.SESSION_ID;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.USER_ID;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.anAuditInfo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.assertj.core.api.SoftAssertions.assertSoftly;

import io.gravitee.apim.core.exception.TechnicalDomainException;
import io.gravitee.common.utils.TimeProvider;
import io.gravitee.gamma.rest.core.live_session.LiveSessionFixture;
import io.gravitee.gamma.rest.core.live_session.model.LiveSession;
import io.gravitee.rest.api.service.exceptions.TechnicalManagementException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class EndLiveSessionDomainServiceTest {

    private static final Instant END = NOW.plusSeconds(60);
    private static final String STARTER_ID = "starter-id";

    private final LiveSessionFixture fixture = new LiveSessionFixture();

    @BeforeEach
    void setUp() {
        TimeProvider.overrideClock(Clock.fixed(END, ZoneOffset.UTC));
    }

    @AfterAll
    static void tearDown() {
        TimeProvider.overrideClock(Clock.systemDefaultZone());
    }

    /** Started at {@code NOW} for ten minutes by another user than the actor who ends it. */
    private LiveSession givenARunningSession() {
        return fixture.givenASession(session -> session.createdBy(STARTER_ID));
    }

    private void end(LiveSession session) {
        fixture.endLiveSession.end(session, anAuditInfo());
    }

    @Test
    void should_withdraw_stop_and_audit_a_running_session_now_in_the_name_of_the_actor() {
        // Given
        var running = givenARunningSession();
        var stopped = running.toBuilder().stoppedAt(END).stoppedBy(USER_ID).build();

        // When
        end(running);

        // Then
        assertSoftly(softly -> {
            softly.assertThat(fixture.overlay.withdrawn()).as("withdrawn").containsExactly(stopped);
            softly.assertThat(fixture.sessions.sessions()).as("sessions").containsExactly(stopped);
            softly
                .assertThat(fixture.audits.storage())
                .as("audits")
                .singleElement()
                .satisfies(audit -> {
                    softly.assertThat(audit.getEvent()).isEqualTo("LIVE_SESSION_STOPPED");
                    softly.assertThat(audit.getReferenceId()).isEqualTo(API_ID);
                    softly.assertThat(audit.getUser()).isEqualTo(USER_ID);
                    softly.assertThat(audit.getProperties()).isEqualTo(Map.of("LIVE_SESSION", SESSION_ID));
                    softly.assertThat(audit.getCreatedAt()).isEqualTo(END.atZone(ZoneOffset.UTC));
                });
        });
    }

    /** Withdrawn first: a stop the store keeps while the gateways still trace would leave nothing to retry. */
    @Test
    void should_leave_the_session_running_and_audit_nothing_when_the_withdrawal_fails() {
        // Given
        var failure = new TechnicalManagementException("publication store unavailable");
        var running = givenARunningSession();
        fixture.overlay.failToWithdraw(failure);

        // When
        var thrown = catchThrowable(() -> end(running));

        // Then
        assertThat(thrown).isSameAs(failure);
        assertSoftly(softly -> {
            softly.assertThat(fixture.sessions.sessions()).as("sessions").containsExactly(running);
            softly.assertThat(fixture.audits.storage()).as("audits").isEmpty();
        });
    }

    /** The withdrawal comes before the stop, and the audit after it: a failed stop leaves a withdrawal and no audit. */
    @Test
    void should_withdraw_before_storing_the_stop_and_audit_only_once_it_is_stored() {
        // Given
        var failure = new TechnicalDomainException("session store unavailable");
        var running = givenARunningSession();
        fixture.sessions.failToStop(failure);

        // When
        var thrown = catchThrowable(() -> end(running));

        // Then
        assertThat(thrown).isSameAs(failure);
        assertSoftly(softly -> {
            softly.assertThat(fixture.overlay.withdrawn()).as("withdrawn").extracting(LiveSession::id).containsExactly(SESSION_ID);
            softly.assertThat(fixture.sessions.sessions()).as("sessions").containsExactly(running);
            softly.assertThat(fixture.audits.storage()).as("audits").isEmpty();
        });
    }

    /** Another request stores its stop between the read of the session and this write: that stop is kept, unaudited here. */
    @Test
    void should_audit_nothing_when_the_stop_was_not_stored() {
        // Given
        var running = givenARunningSession();
        fixture.sessions.stopMeanwhile(SESSION_ID, END.minusMillis(1), STARTER_ID);

        // When
        end(running);

        // Then
        assertSoftly(softly -> {
            softly
                .assertThat(fixture.sessions.sessions())
                .as("sessions")
                .containsExactly(running.toBuilder().stoppedAt(END.minusMillis(1)).stoppedBy(STARTER_ID).build());
            softly.assertThat(fixture.audits.storage()).as("audits").isEmpty();
        });
    }
}
