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
package io.gravitee.gateway.opentelemetry;

import static org.assertj.core.api.Assertions.assertThat;

import io.gravitee.node.opentelemetry.tracer.noop.NoOpTracer;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class TracingContextTest {

    @Test
    void should_not_be_instrumented_when_noop() {
        // Given / When
        TracingContext context = TracingContext.noop();

        // Then
        assertThat(context.isInstrumented()).isFalse();
        assertThat(context.isEnabled()).isFalse();
    }

    @Test
    void should_be_instrumented_without_exporting_when_instrumented() {
        // Given / When
        TracingContext context = TracingContext.instrumented();

        // Then
        assertThat(context.isInstrumented()).isTrue();
        assertThat(context.isEnabled()).isFalse();
        assertThat(context.isVerbose()).isFalse();
        assertThat(context.opentelemetryTracer()).isInstanceOf(NoOpTracer.class);
    }

    @Test
    void should_be_instrumented_when_enabled() {
        // Given / When
        TracingContext context = new TracingContext(new NoOpTracer(), true, false);

        // Then
        assertThat(context.isInstrumented()).isTrue();
        assertThat(context.isEnabled()).isTrue();
    }

    @Test
    void should_not_be_instrumented_when_disabled() {
        // Given / When
        TracingContext context = new TracingContext(new NoOpTracer(), false, true);

        // Then
        assertThat(context.isInstrumented()).isFalse();
        assertThat(context.isEnabled()).isFalse();
    }
}
