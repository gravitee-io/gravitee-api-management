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
package io.gravitee.gateway.reactive.core.tracing;

import static io.gravitee.gateway.reactive.core.tracing.LiveSessionBodyCapture.ATTR_HTTP_BODY_BINARY;
import static io.gravitee.gateway.reactive.core.tracing.LiveSessionBodyCapture.ATTR_HTTP_BODY_NOT_CAPTURED;
import static io.gravitee.gateway.reactive.core.tracing.LiveSessionBodyCapture.ATTR_HTTP_BODY_NOT_CAPTURED_REASON;
import static io.gravitee.gateway.reactive.core.tracing.LiveSessionBodyCapture.ATTR_HTTP_BODY_SIZE_DECLARED;
import static io.gravitee.gateway.reactive.core.tracing.LiveSessionBodyCapture.ATTR_HTTP_BODY_UNCHANGED;
import static io.gravitee.gateway.reactive.core.tracing.LiveSessionBodyCapture.ATTR_HTTP_REQUEST_BODY;
import static io.gravitee.gateway.reactive.core.tracing.LiveSessionBodyCapture.ATTR_HTTP_RESPONSE_BODY;
import static io.gravitee.gateway.reactive.core.tracing.LiveSessionBodyCapture.ATTR_INTERNAL_LIVE_SESSION_BODY_RESERVATION;
import static io.gravitee.gateway.reactive.core.tracing.LiveSessionBodyCaptureSettings.ATTR_INTERNAL_LIVE_SESSION_BODY_CAPTURE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.gravitee.gateway.api.buffer.Buffer;
import io.gravitee.gateway.api.http.HttpHeaders;
import io.gravitee.gateway.core.logging.LoggableContentType;
import io.gravitee.gateway.reactive.api.ExecutionPhase;
import io.gravitee.gateway.reactive.core.context.AbstractRequest;
import io.gravitee.gateway.reactive.core.context.AbstractResponse;
import io.gravitee.gateway.reactive.core.context.BufferedBodyReader;
import io.gravitee.gateway.reactive.core.context.DefaultExecutionContext;
import io.gravitee.gateway.reactive.core.context.MutableRequest;
import io.reactivex.rxjava3.core.Flowable;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class LiveSessionBodyCaptureTest {

    private static final int MAX_SIZE = 10;
    private static final String JSON = "application/json";
    private static final String BODY = "0123456789";

    private final LiveSessionBodyCapture capture = new LiveSessionBodyCapture();

    @Nested
    class Budget {

        @Test
        void should_reserve_the_body_read_and_its_text_before_reading_it() {
            // Given
            var budget = new LiveSessionBodyBudget(100);
            var ctx = context(budget, false);
            request(ctx).withBody(JSON, BODY);

            // When
            Map<String, Object> event = capture(ctx, ExecutionPhase.REQUEST);

            // Then
            assertThat(event).containsEntry(ATTR_HTTP_REQUEST_BODY, BODY);
            assertThat(budget.reserved()).isEqualTo(20);
            assertThat((Long) ctx.getInternalAttribute(ATTR_INTERNAL_LIVE_SESSION_BODY_RESERVATION)).isEqualTo(20L);
        }

        @Test
        void should_not_read_a_body_that_does_not_fit_in_the_budget() {
            // Given
            var budget = new LiveSessionBodyBudget(19);
            var ctx = context(budget, false);
            request(ctx).withBody(JSON, BODY);

            // When
            Map<String, Object> event = capture(ctx, ExecutionPhase.REQUEST);

            // Then
            assertThat(event)
                .containsEntry(ATTR_HTTP_BODY_NOT_CAPTURED, "true")
                .containsEntry(ATTR_HTTP_BODY_NOT_CAPTURED_REASON, "budget")
                .containsEntry(ATTR_HTTP_BODY_SIZE_DECLARED, 10L)
                .doesNotContainKey(ATTR_HTTP_REQUEST_BODY);
            assertThat(budget.reserved()).isZero();
            assertThat((Object) ctx.getInternalAttribute(ATTR_INTERNAL_LIVE_SESSION_BODY_RESERVATION)).isNull();
            assertThat(BufferedBodyReader.forRequest(ctx.request()).cachedBody()).isNull();
            ctx.request().chunks().map(Buffer::toString).test().assertValues(BODY).assertComplete();
        }

        @Test
        void should_refuse_the_body_of_a_second_request_while_the_first_one_holds_the_budget() {
            // Given
            var budget = new LiveSessionBodyBudget(30);
            var first = context(budget, false);
            request(first).withBody(JSON, BODY);
            var second = context(budget, false);
            request(second).withBody(JSON, BODY);
            capture(first, ExecutionPhase.REQUEST);

            // When
            Map<String, Object> event = capture(second, ExecutionPhase.REQUEST);

            // Then
            assertThat(event).containsEntry(ATTR_HTTP_BODY_NOT_CAPTURED_REASON, "budget").doesNotContainKey(ATTR_HTTP_REQUEST_BODY);
            assertThat(budget.reserved()).isEqualTo(20);
        }

        @Test
        void should_capture_again_once_the_first_request_has_released_its_reservation() {
            // Given
            var budget = new LiveSessionBodyBudget(30);
            var first = context(budget, false);
            request(first).withBody(JSON, BODY);
            capture(first, ExecutionPhase.REQUEST);
            LiveSessionBodyCapture.release(first);
            var next = context(budget, false);
            request(next).withBody(JSON, BODY);

            // When
            Map<String, Object> event = capture(next, ExecutionPhase.REQUEST);

            // Then
            assertThat(event).containsEntry(ATTR_HTTP_REQUEST_BODY, BODY);
            assertThat(budget.reserved()).isEqualTo(20);
        }

        @Test
        void should_reserve_the_text_of_a_body_already_buffered() {
            // Given
            var budget = new LiveSessionBodyBudget(100);
            var ctx = context(budget, false);
            request(ctx).withBody(JSON, BODY);
            ctx.request().body().test().assertComplete();

            // When
            Map<String, Object> event = capture(ctx, ExecutionPhase.REQUEST);

            // Then
            assertThat(event).containsEntry(ATTR_HTTP_REQUEST_BODY, BODY);
            assertThat(budget.reserved()).isEqualTo(10);
        }

        @Test
        void should_reserve_no_more_than_the_max_size_for_the_text_of_a_larger_buffered_body() {
            // Given
            var budget = new LiveSessionBodyBudget(100);
            var ctx = context(budget, false);
            request(ctx).withBody(JSON, BODY + BODY);
            ctx.request().body().test().assertComplete();

            // When
            capture(ctx, ExecutionPhase.REQUEST);

            // Then
            assertThat(budget.reserved()).isEqualTo(MAX_SIZE);
        }

        @Test
        void should_reserve_nothing_for_an_unchanged_body() {
            // Given
            var budget = new LiveSessionBodyBudget(100);
            var ctx = context(budget, false);
            request(ctx).withBody(JSON, BODY);
            capture(ctx, ExecutionPhase.REQUEST);

            // When
            Map<String, Object> event = capture(ctx, ExecutionPhase.REQUEST);

            // Then
            assertThat(event).containsEntry(ATTR_HTTP_BODY_UNCHANGED, "true");
            assertThat(budget.reserved()).isEqualTo(20);
        }

        @Test
        void should_not_capture_the_text_of_a_buffered_body_that_does_not_fit_in_the_budget() {
            // Given
            var budget = new LiveSessionBodyBudget(9);
            var ctx = context(budget, false);
            request(ctx).withBody(JSON, BODY);
            ctx.request().body().test().assertComplete();

            // When
            Map<String, Object> event = capture(ctx, ExecutionPhase.REQUEST);

            // Then
            assertThat(event)
                .containsEntry(ATTR_HTTP_BODY_NOT_CAPTURED, "true")
                .containsEntry(ATTR_HTTP_BODY_NOT_CAPTURED_REASON, "budget")
                .containsEntry(ATTR_HTTP_BODY_SIZE_DECLARED, 10L)
                .doesNotContainKey(ATTR_HTTP_REQUEST_BODY);
            assertThat(budget.reserved()).isZero();
        }

        @Test
        void should_capture_the_body_in_full_after_a_text_refused_by_the_budget() {
            // Given
            var budget = new LiveSessionBodyBudget(10);
            var ctx = context(budget, false);
            request(ctx).withBody(JSON, BODY);
            ctx.request().body().test().assertComplete();
            budget.tryReserve(10);
            capture(ctx, ExecutionPhase.REQUEST);
            budget.release(10);

            // When
            Map<String, Object> event = capture(ctx, ExecutionPhase.REQUEST);

            // Then
            assertThat(event).containsEntry(ATTR_HTTP_REQUEST_BODY, BODY).doesNotContainKey(ATTR_HTTP_BODY_UNCHANGED);
        }

        @Test
        void should_add_each_reservation_of_a_request_to_its_ledger() {
            // Given
            var budget = new LiveSessionBodyBudget(100);
            var ctx = context(budget, false);
            request(ctx).withBody(JSON, BODY);
            response(ctx).withBody(JSON, "abcde");
            capture(ctx, ExecutionPhase.REQUEST);

            // When
            capture(ctx, ExecutionPhase.RESPONSE);

            // Then
            assertThat((Long) ctx.getInternalAttribute(ATTR_INTERNAL_LIVE_SESSION_BODY_RESERVATION)).isEqualTo(30L);
            assertThat(budget.reserved()).isEqualTo(30);
        }

        @Test
        void should_keep_the_reservation_of_a_read_that_fails_until_the_request_is_released() {
            // Given
            var budget = new LiveSessionBodyBudget(100);
            var ctx = context(budget, false);
            request(ctx).withBody(JSON, Flowable.error(new IllegalStateException("broken")), 10);

            // When
            capture(ctx, ExecutionPhase.REQUEST);

            // Then
            assertThat(budget.reserved()).isEqualTo(20);
            LiveSessionBodyCapture.release(ctx);
            assertThat(budget.reserved()).isZero();
        }
    }

    @Nested
    class Release {

        @Test
        void should_give_back_every_byte_reserved_by_the_request_and_remove_its_ledger() {
            // Given
            var budget = new LiveSessionBodyBudget(100);
            var ctx = context(budget, false);
            request(ctx).withBody(JSON, BODY);
            response(ctx).withBody(JSON, "abcde");
            capture(ctx, ExecutionPhase.REQUEST);
            capture(ctx, ExecutionPhase.RESPONSE);

            // When
            LiveSessionBodyCapture.release(ctx);

            // Then
            assertThat(budget.reserved()).isZero();
            assertThat((Object) ctx.getInternalAttribute(ATTR_INTERNAL_LIVE_SESSION_BODY_RESERVATION)).isNull();
        }

        @Test
        void should_release_only_once_when_called_twice() {
            // Given
            var budget = new LiveSessionBodyBudget(100);
            var ctx = context(budget, false);
            request(ctx).withBody(JSON, BODY);
            capture(ctx, ExecutionPhase.REQUEST);
            budget.tryReserve(30);

            // When
            LiveSessionBodyCapture.release(ctx);
            LiveSessionBodyCapture.release(ctx);

            // Then
            assertThat(budget.reserved()).isEqualTo(30);
        }

        @Test
        void should_do_nothing_for_a_request_that_reserved_nothing() {
            // Given
            var budget = new LiveSessionBodyBudget(100);
            budget.tryReserve(30);
            var ctx = context(budget, false);

            // When
            LiveSessionBodyCapture.release(ctx);

            // Then
            assertThat(budget.reserved()).isEqualTo(30);
        }

        @Test
        void should_reserve_nothing_for_a_request_outside_a_session_capturing_bodies() {
            // Given
            var ctx = new DefaultExecutionContext(new TestRequest(), new TestResponse());
            request(ctx).withBody(JSON, BODY);

            // When
            capture(ctx, ExecutionPhase.REQUEST);
            LiveSessionBodyCapture.release(ctx);

            // Then
            assertThat((Object) ctx.getInternalAttribute(ATTR_INTERNAL_LIVE_SESSION_BODY_RESERVATION)).isNull();
        }
    }

    @Nested
    class Reasons {

        @Test
        void should_give_the_max_size_reason_for_a_body_declared_larger_than_the_max_size() {
            // Given
            var budget = new LiveSessionBodyBudget(100);
            var ctx = context(budget, false);
            request(ctx).withBody(JSON, BODY + "!");

            // When
            Map<String, Object> event = capture(ctx, ExecutionPhase.REQUEST);

            // Then
            assertThat(event)
                .containsEntry(ATTR_HTTP_BODY_NOT_CAPTURED, "true")
                .containsEntry(ATTR_HTTP_BODY_NOT_CAPTURED_REASON, "max_size")
                .containsEntry(ATTR_HTTP_BODY_SIZE_DECLARED, 11L);
            assertThat(budget.reserved()).isZero();
        }

        @Test
        void should_give_the_memory_pressure_reason_while_the_guard_is_active() {
            // Given
            var budget = new LiveSessionBodyBudget(100);
            var ctx = context(budget, true);
            request(ctx).withBody(JSON, BODY);

            // When
            Map<String, Object> event = capture(ctx, ExecutionPhase.REQUEST);

            // Then
            assertThat(event)
                .containsEntry(ATTR_HTTP_BODY_NOT_CAPTURED, "true")
                .containsEntry(ATTR_HTTP_BODY_NOT_CAPTURED_REASON, "memory_pressure")
                .containsEntry(ATTR_HTTP_BODY_SIZE_DECLARED, 10L);
            assertThat(budget.reserved()).isZero();
        }

        @Test
        void should_give_the_memory_pressure_reason_for_a_buffered_body_while_the_guard_is_active() {
            // Given
            var budget = new LiveSessionBodyBudget(100);
            var ctx = context(budget, true);
            request(ctx).withBody(JSON, BODY);
            ctx.request().body().test().assertComplete();

            // When
            Map<String, Object> event = capture(ctx, ExecutionPhase.REQUEST);

            // Then
            assertThat(event)
                .containsEntry(ATTR_HTTP_BODY_NOT_CAPTURED, "true")
                .containsEntry(ATTR_HTTP_BODY_NOT_CAPTURED_REASON, "memory_pressure");
            assertThat(budget.reserved()).isZero();
        }

        @Test
        void should_give_the_size_unknown_reason_for_a_chunked_body_not_yet_buffered() {
            // Given
            var budget = new LiveSessionBodyBudget(100);
            var ctx = context(budget, false);
            request(ctx).withChunks(JSON, BODY);
            ctx.request().headers().set("Transfer-Encoding", "chunked");

            // When
            Map<String, Object> event = capture(ctx, ExecutionPhase.REQUEST);

            // Then
            assertThat(event)
                .containsEntry(ATTR_HTTP_BODY_NOT_CAPTURED, "true")
                .containsEntry(ATTR_HTTP_BODY_NOT_CAPTURED_REASON, "size_unknown")
                .doesNotContainKey(ATTR_HTTP_BODY_SIZE_DECLARED);
        }

        @Test
        void should_give_the_size_unknown_reason_for_an_unparsable_content_length() {
            // Given
            var budget = new LiveSessionBodyBudget(100);
            var ctx = context(budget, false);
            request(ctx).withChunks(JSON, BODY);
            ctx.request().headers().set("Content-Length", "ten");

            // When
            Map<String, Object> event = capture(ctx, ExecutionPhase.REQUEST);

            // Then
            assertThat(event).containsEntry(ATTR_HTTP_BODY_NOT_CAPTURED_REASON, "size_unknown");
        }

        @Test
        void should_give_the_unsupported_reason_without_a_buffered_body_reader() {
            // Given
            var budget = new LiveSessionBodyBudget(100);
            MutableRequest request = mock(MutableRequest.class);
            when(request.headers()).thenReturn(HttpHeaders.create());
            var ctx = new DefaultExecutionContext(request, new TestResponse());
            ctx.putInternalAttribute(ATTR_INTERNAL_LIVE_SESSION_BODY_CAPTURE, settings(budget, false));

            // When
            Map<String, Object> event = capture(ctx, ExecutionPhase.REQUEST);

            // Then
            assertThat(event)
                .containsEntry(ATTR_HTTP_BODY_NOT_CAPTURED, "true")
                .containsEntry(ATTR_HTTP_BODY_NOT_CAPTURED_REASON, "unsupported");
        }

        @Test
        void should_give_no_reason_for_a_binary_body() {
            // Given
            var budget = new LiveSessionBodyBudget(100);
            var ctx = context(budget, false);
            response(ctx).withBody("image/png", BODY);

            // When
            Map<String, Object> event = capture(ctx, ExecutionPhase.RESPONSE);

            // Then
            assertThat(event)
                .containsEntry(ATTR_HTTP_BODY_BINARY, "true")
                .doesNotContainKeys(ATTR_HTTP_BODY_NOT_CAPTURED, ATTR_HTTP_BODY_NOT_CAPTURED_REASON, ATTR_HTTP_RESPONSE_BODY);
            assertThat(budget.reserved()).isZero();
        }
    }

    private Map<String, Object> capture(final DefaultExecutionContext ctx, final ExecutionPhase executionPhase) {
        Map<String, Object> eventAttributes = new LinkedHashMap<>();
        capture.capture(ctx, executionPhase, eventAttributes).test().assertComplete();
        return eventAttributes;
    }

    private static DefaultExecutionContext context(final LiveSessionBodyBudget budget, final boolean guarded) {
        var ctx = new DefaultExecutionContext(new TestRequest(), new TestResponse());
        ctx.putInternalAttribute(ATTR_INTERNAL_LIVE_SESSION_BODY_CAPTURE, settings(budget, guarded));
        return ctx;
    }

    private static LiveSessionBodyCaptureSettings settings(final LiveSessionBodyBudget budget, final boolean guarded) {
        return new LiveSessionBodyCaptureSettings(MAX_SIZE, new LoggableContentType(), () -> guarded, budget);
    }

    private static TestRequest request(final DefaultExecutionContext ctx) {
        return (TestRequest) ctx.request();
    }

    private static TestResponse response(final DefaultExecutionContext ctx) {
        return (TestResponse) ctx.response();
    }

    static final class TestRequest extends AbstractRequest {

        TestRequest() {
            this.id = "request-id";
            this.headers = HttpHeaders.create();
        }

        TestRequest withBody(final String contentType, final String body) {
            return withBody(contentType, Flowable.just(Buffer.buffer(body)), body.length());
        }

        TestRequest withBody(final String contentType, final Flowable<Buffer> chunks, final long contentLength) {
            headers.set("Content-Type", contentType);
            headers.set("Content-Length", Long.toString(contentLength));
            chunks(chunks);
            return this;
        }

        TestRequest withChunks(final String contentType, final String body) {
            headers.set("Content-Type", contentType);
            chunks(Flowable.just(Buffer.buffer(body)));
            return this;
        }
    }

    static final class TestResponse extends AbstractResponse {

        TestResponse() {
            this.headers = HttpHeaders.create();
        }

        TestResponse withBody(final String contentType, final String body) {
            headers.set("Content-Type", contentType);
            headers.set("Content-Length", Integer.toString(body.length()));
            chunks(Flowable.just(Buffer.buffer(body)));
            return this;
        }
    }
}
