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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class SessionCallSearchCriteriaTest {

    private static final SessionCallScope SCOPE = new SessionCallScope(
        "session-1",
        "api-1",
        "env-1",
        Instant.parse("2026-05-01T10:00:00Z"),
        Instant.parse("2026-05-01T10:10:00Z")
    );

    @Test
    void should_reject_a_limit_below_one() {
        // Given
        int limit = 0;

        // When / Then
        assertThatThrownBy(() -> new SessionCallSearchCriteria(SCOPE, null, limit))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("between 1 and 1000");
    }

    @Test
    void should_accept_a_limit_of_1() {
        // Given
        int limit = 1;

        // When
        SessionCallSearchCriteria criteria = new SessionCallSearchCriteria(SCOPE, null, limit);

        // Then
        assertThat(criteria.limit()).isEqualTo(1);
    }

    @Test
    void should_accept_a_limit_of_1000() {
        // Given
        int limit = 1000;

        // When
        SessionCallSearchCriteria criteria = new SessionCallSearchCriteria(SCOPE, null, limit);

        // Then
        assertThat(criteria.limit()).isEqualTo(1000);
    }

    @Test
    void should_reject_a_limit_above_1000() {
        // Given
        int limit = 1001;

        // When / Then
        assertThatThrownBy(() -> new SessionCallSearchCriteria(SCOPE, null, limit))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("between 1 and 1000");
    }
}
