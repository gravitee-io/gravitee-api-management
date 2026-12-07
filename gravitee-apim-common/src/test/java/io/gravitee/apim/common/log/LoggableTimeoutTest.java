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
package io.gravitee.apim.common.log;

import static org.assertj.core.api.Assertions.assertThat;

import io.vertx.core.impl.NoStackTraceTimeoutException;
import java.io.IOException;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class LoggableTimeoutTest {

    @Test
    void should_mask_the_query_of_the_request_in_a_timeout_message_and_keep_the_type() {
        Throwable timeout = new NoStackTraceTimeoutException(
            "The timeout period of 10000ms has been exceeded while executing GET /late?api-key=secret for server h:443"
        );

        Throwable sanitized = LoggableTimeout.sanitize(timeout);

        assertThat(sanitized)
            .isInstanceOf(NoStackTraceTimeoutException.class)
            .hasMessage("The timeout period of 10000ms has been exceeded while executing GET /late?api-key=*** for server h:443");
    }

    @Test
    void should_return_a_timeout_without_query_as_is() {
        Throwable timeout = new NoStackTraceTimeoutException(
            "The timeout period of 10000ms has been exceeded while executing GET /late for server h:443"
        );

        assertThat(LoggableTimeout.sanitize(timeout)).isSameAs(timeout);
    }

    @Test
    void should_mask_a_timeout_nested_in_the_cause_chain_and_its_wrappers() {
        Throwable timeout = new NoStackTraceTimeoutException(
            "The timeout period of 10000ms has been exceeded while executing GET /late?api-key=secret for server h:443"
        );
        Throwable wrapper = new IllegalStateException("calling /late?api-key=secret failed", new RuntimeException(timeout));

        Throwable sanitized = LoggableTimeout.sanitize(wrapper);

        assertThat(sanitized)
            .isInstanceOf(LoggableTimeout.MaskedFailure.class)
            .hasMessage("java.lang.IllegalStateException: calling /late?api-key=*** failed");
        assertThat(sanitized.getStackTrace()).isEqualTo(wrapper.getStackTrace());
        assertThat(sanitized.getCause()).isInstanceOf(LoggableTimeout.MaskedFailure.class).hasMessageNotContaining("secret");
        assertThat(sanitized.getCause().getCause())
            .isInstanceOf(NoStackTraceTimeoutException.class)
            .hasMessage("The timeout period of 10000ms has been exceeded while executing GET /late?api-key=*** for server h:443");
    }

    @Test
    void should_return_a_chain_without_timeout_as_is() {
        Throwable failure = new IllegalStateException("calling /late?api-key=secret failed", new IOException("Connection reset by peer"));

        assertThat(LoggableTimeout.sanitize(failure)).isSameAs(failure);
    }

    @Test
    void should_stop_on_a_cause_cycle() {
        IllegalStateException first = new IllegalStateException("first");
        IllegalStateException second = new IllegalStateException("second", first);
        first.initCause(second);

        assertThat(LoggableTimeout.sanitize(second)).isSameAs(second);
    }

    @Test
    void should_return_other_failures_as_is() {
        Throwable failure = new IOException("Connection reset by peer");

        assertThat(LoggableTimeout.sanitize(failure)).isSameAs(failure);
    }
}
