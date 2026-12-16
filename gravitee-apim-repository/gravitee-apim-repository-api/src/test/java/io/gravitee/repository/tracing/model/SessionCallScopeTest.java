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
package io.gravitee.repository.tracing.model;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class SessionCallScopeTest {

    private static final String SESSION_ID = "session-1";
    private static final String API_ID = "api-1";
    private static final String ENVIRONMENT_ID = "env-1";
    private static final Instant FROM = Instant.parse("2026-05-01T10:00:00Z");
    private static final Instant TO = Instant.parse("2026-05-01T10:10:00Z");

    @Test
    void should_reject_a_missing_session_id() {
        // When / Then
        assertThatThrownBy(() -> new SessionCallScope(null, API_ID, ENVIRONMENT_ID, FROM, TO))
            .isInstanceOf(NullPointerException.class)
            .hasMessageContaining("session id");
    }

    @Test
    void should_reject_a_missing_api_id() {
        // When / Then
        assertThatThrownBy(() -> new SessionCallScope(SESSION_ID, null, ENVIRONMENT_ID, FROM, TO))
            .isInstanceOf(NullPointerException.class)
            .hasMessageContaining("API id");
    }

    @Test
    void should_reject_a_missing_environment_id() {
        // When / Then
        assertThatThrownBy(() -> new SessionCallScope(SESSION_ID, API_ID, null, FROM, TO))
            .isInstanceOf(NullPointerException.class)
            .hasMessageContaining("environment id");
    }

    @Test
    void should_reject_a_missing_start() {
        // When / Then
        assertThatThrownBy(() -> new SessionCallScope(SESSION_ID, API_ID, ENVIRONMENT_ID, null, TO))
            .isInstanceOf(NullPointerException.class)
            .hasMessageContaining("start");
    }

    @Test
    void should_reject_a_missing_end() {
        // When / Then
        assertThatThrownBy(() -> new SessionCallScope(SESSION_ID, API_ID, ENVIRONMENT_ID, FROM, null))
            .isInstanceOf(NullPointerException.class)
            .hasMessageContaining("end");
    }
}
