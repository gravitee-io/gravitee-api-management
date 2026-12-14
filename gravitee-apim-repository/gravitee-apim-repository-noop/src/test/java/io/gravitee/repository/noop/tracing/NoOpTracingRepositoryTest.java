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
package io.gravitee.repository.noop.tracing;

import static org.assertj.core.api.Assertions.assertThat;

import io.gravitee.repository.common.query.QueryContext;
import io.gravitee.repository.tracing.model.SessionCallScope;
import io.gravitee.repository.tracing.model.SessionCallSearchCriteria;
import io.gravitee.repository.tracing.model.Trace;
import io.gravitee.repository.tracing.model.TraceSearchCriteria;
import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.api.Test;

public class NoOpTracingRepositoryTest {

    private static final SessionCallScope SESSION_CALL_SCOPE = new SessionCallScope(
        "session-1",
        "api-1",
        "env-1",
        Instant.parse("2026-05-01T10:00:00Z"),
        Instant.parse("2026-05-01T10:10:00Z")
    );

    private final NoOpTracingRepository repository = new NoOpTracingRepository();

    @Test
    public void searchTraces_should_return_empty_page() {
        var page = repository
            .searchTraces(
                new QueryContext("org#1", "env#1"),
                new TraceSearchCriteria(Map.of(), 100, null, null, Map.of("gravitee.api.id", "api-1"))
            )
            .blockingGet();

        assertThat(page.getContent()).isEmpty();
        assertThat(page.getTotalElements()).isZero();
    }

    @Test
    public void getTrace_should_return_empty_maybe() {
        Trace trace = repository.getTrace(new QueryContext("org#1", "env#1"), "a1b2c3d4", Map.of("gravitee.api.id", "api-1")).blockingGet();

        assertThat(trace).isNull();
    }

    @Test
    public void getTrace_should_return_empty_maybe_for_a_window() {
        Trace trace = repository
            .getTrace(
                new QueryContext("org#1", "env#1"),
                "a1b2c3d4",
                Map.of("gravitee.api.id", "api-1"),
                Instant.parse("2026-05-01T10:01:00Z"),
                Instant.parse("2026-05-01T10:01:01Z")
            )
            .blockingGet();

        assertThat(trace).isNull();
    }

    @Test
    public void searchSessionCalls_should_return_empty_page() {
        var page = repository
            .searchSessionCalls(new QueryContext("org#1", "env#1"), new SessionCallSearchCriteria(SESSION_CALL_SCOPE, null, 100))
            .blockingGet();

        assertThat(page.calls()).isEmpty();
        assertThat(page.total()).isZero();
        assertThat(page.hasNewer()).isFalse();
    }

    @Test
    public void findSessionCall_should_return_empty_maybe() {
        var call = repository.findSessionCall(new QueryContext("org#1", "env#1"), SESSION_CALL_SCOPE, "c0ffee0000000001").blockingGet();

        assertThat(call).isNull();
    }
}
