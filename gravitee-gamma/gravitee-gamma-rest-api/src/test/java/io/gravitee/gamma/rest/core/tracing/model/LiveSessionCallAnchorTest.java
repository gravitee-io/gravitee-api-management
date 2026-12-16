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
package io.gravitee.gamma.rest.core.tracing.model;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.gravitee.gamma.rest.core.tracing.model.LiveSessionCallAnchor.Direction;
import java.time.Instant;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class LiveSessionCallAnchorTest {

    private static final Instant STARTED_AT = Instant.parse("2026-12-10T10:02:03.417Z");
    private static final String CALL_ID = "f57242c2a1da3ae1";

    @Test
    void should_reject_a_newer_anchor_that_includes_its_call() {
        // When / Then
        assertThatThrownBy(() -> new LiveSessionCallAnchor(STARTED_AT, CALL_ID, Direction.NEWER, true))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("Only an OLDER anchor");
    }

    @Test
    void should_reject_a_missing_start_time() {
        // When / Then
        assertThatThrownBy(() -> new LiveSessionCallAnchor(null, CALL_ID, Direction.OLDER, false))
            .isInstanceOf(NullPointerException.class)
            .hasMessageContaining("start time");
    }

    @Test
    void should_reject_a_missing_call_id() {
        // When / Then
        assertThatThrownBy(() -> new LiveSessionCallAnchor(STARTED_AT, null, Direction.OLDER, false))
            .isInstanceOf(NullPointerException.class)
            .hasMessageContaining("call id");
    }

    @Test
    void should_reject_a_missing_direction() {
        // When / Then
        assertThatThrownBy(() -> new LiveSessionCallAnchor(STARTED_AT, CALL_ID, null, false))
            .isInstanceOf(NullPointerException.class)
            .hasMessageContaining("direction");
    }
}
