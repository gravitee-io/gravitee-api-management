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
package io.gravitee.gateway.reactive.handlers.api.v4;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.gravitee.gateway.api.buffer.Buffer;
import io.gravitee.gateway.api.http.HttpHeaders;
import io.gravitee.gateway.core.logging.LoggableContentType;
import io.gravitee.gateway.reactive.api.ExecutionPhase;
import io.gravitee.gateway.reactive.core.context.AbstractRequest;
import io.gravitee.gateway.reactive.core.context.DefaultExecutionContext;
import io.gravitee.gateway.reactive.core.tracing.LiveSessionBodyBudget;
import io.gravitee.gateway.reactive.core.tracing.LiveSessionBodyCapture;
import io.gravitee.gateway.reactive.core.tracing.LiveSessionBodyCaptureSettings;
import io.gravitee.gateway.reactive.core.tracing.LiveSessionBodyLog;
import io.gravitee.gateway.reactive.core.tracing.LiveSessionBodySender;
import io.gravitee.node.opentelemetry.tracer.span.OpenTelemetrySpan;
import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanContext;
import io.opentelemetry.api.trace.TraceFlags;
import io.opentelemetry.api.trace.TraceState;
import io.opentelemetry.api.trace.Tracer;
import io.opentelemetry.context.Context;
import io.opentelemetry.sdk.common.CompletableResultCode;
import io.opentelemetry.sdk.logs.data.LogRecordData;
import io.opentelemetry.sdk.logs.export.LogRecordExporter;
import io.opentelemetry.sdk.resources.Resource;
import io.opentelemetry.sdk.trace.ReadableSpan;
import io.opentelemetry.sdk.trace.SdkTracerProvider;
import io.opentelemetry.sdk.trace.data.SpanData;
import io.opentelemetry.sdk.trace.export.SimpleSpanProcessor;
import io.opentelemetry.sdk.trace.export.SpanExporter;
import io.reactivex.rxjava3.processors.UnicastProcessor;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class RequestSelectingSpanProcessorTest {

    private static final AttributeKey<Boolean> KEEP = AttributeKey.booleanKey("keep");
    private static final Predicate<ReadableSpan> KEEP_WHEN_MARKED = root -> Boolean.TRUE.equals(root.getAttribute(KEEP));

    private final RecordingExporter exporter = new RecordingExporter();
    private SdkTracerProvider provider;
    private Tracer tracer;

    @AfterEach
    void tearDown() {
        if (provider != null) {
            provider.close();
        }
    }

    @Nested
    class Decision {

        @Test
        void should_forward_the_children_then_the_root_of_a_kept_request() {
            // Given
            var processor = processor(KEEP_WHEN_MARKED, 100, () -> false);
            var root = startRoot("root");

            // When
            endChild(root, "child-1");
            endChild(root, "child-2");
            endRoot(root, true);

            // Then
            assertThat(exporter.names()).containsExactly("child-1", "child-2", "root");
        }

        @Test
        void should_forward_nothing_of_a_rejected_request() {
            // Given
            processor(KEEP_WHEN_MARKED, 100, () -> false);
            var root = startRoot("root");

            // When
            endChild(root, "child");
            endRoot(root, false);

            // Then
            assertThat(exporter.names()).isEmpty();
        }

        @Test
        void should_forward_nothing_of_a_request_whose_decision_fails() {
            // Given
            processor(
                root -> {
                    throw new IllegalStateException("decision failed");
                },
                100,
                () -> false
            );
            var root = startRoot("root");

            // When
            endChild(root, "child");
            endRoot(root, true);

            // Then
            assertThat(exporter.names()).isEmpty();
        }

        @Test
        void should_decide_on_a_root_whose_parent_is_remote() {
            // Given
            processor(KEEP_WHEN_MARKED, 100, () -> false);
            var root = startRootWithRemoteParent("root");

            // When
            endChild(root, "child");
            endRoot(root, true);

            // Then
            assertThat(exporter.names()).containsExactly("child", "root");
        }

        @Test
        void should_decide_each_request_on_its_own_root_when_they_share_a_remote_parent() {
            // Given
            processor(KEEP_WHEN_MARKED, 4, () -> false);
            var kept = startRootWithRemoteParent("kept-root");
            var rejected = startRootWithRemoteParent("rejected-root");

            // When
            endChild(kept, "kept-child");
            endChild(rejected, "rejected-child");
            endRoot(rejected, false);
            endRoot(kept, true);

            // Then
            assertThat(exporter.names()).containsExactly("kept-child", "kept-root");
        }

        @Test
        void should_release_every_slot_of_requests_sharing_a_remote_parent() {
            // Given
            processor(KEEP_WHEN_MARKED, 6, () -> false);
            var first = startRootWithRemoteParent("first-root");
            endChild(first, "first-child-1");
            endChild(first, "first-child-2");
            var second = startRootWithRemoteParent("second-root");
            endChild(second, "second-child");
            endRoot(first, false);
            endRoot(second, false);

            // When
            var admitted = startRoot("admitted-root");
            for (int i = 1; i <= 5; i++) {
                endChild(admitted, "admitted-child-" + i);
            }
            endRoot(admitted, true);

            // Then
            assertThat(exporter.names()).containsExactly(
                "admitted-child-1",
                "admitted-child-2",
                "admitted-child-3",
                "admitted-child-4",
                "admitted-child-5",
                "admitted-root"
            );
        }

        @Test
        void should_decide_each_request_on_its_own_root() {
            // Given
            processor(KEEP_WHEN_MARKED, 100, () -> false);
            var kept = startRoot("kept-root");
            var rejected = startRoot("rejected-root");

            // When
            endChild(rejected, "rejected-child");
            endChild(kept, "kept-child");
            endRoot(rejected, false);
            endRoot(kept, true);

            // Then
            assertThat(exporter.names()).containsExactly("kept-child", "kept-root");
        }

        @Test
        void should_forward_a_span_starting_under_an_ended_span_of_a_kept_request_with_its_own_children() {
            // Given
            processor(KEEP_WHEN_MARKED, 100, () -> false);
            var root = startRoot("root");
            var cutStep = startChild(root, "cut-step");
            cutStep.end();

            // When
            var lateFlow = startChild(cutStep, "late-flow");
            endChild(lateFlow, "late-step");
            lateFlow.end();
            endRoot(root, true);

            // Then
            assertThat(exporter.names()).containsExactly("cut-step", "late-step", "late-flow", "root");
        }

        @Test
        void should_not_forward_a_child_ending_after_its_kept_root() {
            // Given
            processor(KEEP_WHEN_MARKED, 100, () -> false);
            var root = startRoot("root");
            var lateChild = startChild(root, "late-child");

            // When
            endRoot(root, true);
            lateChild.end();

            // Then
            assertThat(exporter.names()).containsExactly("root");
        }
    }

    @Nested
    class Bound {

        @Test
        void should_count_the_root_in_the_bound() {
            // Given
            processor(KEEP_WHEN_MARKED, 3, () -> false);
            var root = startRoot("root");

            // When
            for (int i = 1; i <= 3; i++) {
                endChild(root, "child-" + i);
            }
            endRoot(root, true);

            // Then
            assertThat(exporter.names()).isEmpty();
        }

        @Test
        void should_drop_a_request_whose_children_exceed_the_bound() {
            // Given
            processor(KEEP_WHEN_MARKED, 3, () -> false);
            var root = startRoot("root");

            // When
            for (int i = 1; i <= 4; i++) {
                endChild(root, "child-" + i);
            }
            endRoot(root, true);

            // Then
            assertThat(exporter.names()).isEmpty();
        }

        @Test
        void should_refuse_a_request_starting_while_the_bound_is_reached_and_keep_the_pending_one() {
            // Given
            processor(KEEP_WHEN_MARKED, 3, () -> false);
            var pending = startRoot("pending-root");
            for (int i = 1; i <= 2; i++) {
                endChild(pending, "pending-child-" + i);
            }

            // When
            var refused = startRoot("refused-root");
            endChild(refused, "refused-child");
            endRoot(refused, true);
            endRoot(pending, true);

            // Then
            assertThat(exporter.names()).containsExactly("pending-child-1", "pending-child-2", "pending-root");
        }

        @Test
        void should_admit_a_request_again_once_a_dropped_one_released_its_spans() {
            // Given
            processor(KEEP_WHEN_MARKED, 3, () -> false);
            var dropped = startRoot("dropped-root");
            for (int i = 1; i <= 4; i++) {
                endChild(dropped, "dropped-child-" + i);
            }

            // When
            var admitted = startRoot("admitted-root");
            endChild(admitted, "admitted-child");
            endRoot(admitted, true);

            // Then
            assertThat(exporter.names()).containsExactly("admitted-child", "admitted-root");
        }

        @Test
        void should_admit_a_request_again_once_a_decided_one_released_its_spans() {
            // Given
            processor(KEEP_WHEN_MARKED, 3, () -> false);
            var decided = startRoot("decided-root");
            for (int i = 1; i <= 2; i++) {
                endChild(decided, "decided-child-" + i);
            }
            endRoot(decided, false);

            // When
            var admitted = startRoot("admitted-root");
            endChild(admitted, "admitted-child");
            endRoot(admitted, true);

            // Then
            assertThat(exporter.names()).containsExactly("admitted-child", "admitted-root");
        }

        @Test
        void should_let_go_of_the_held_spans_of_a_dropped_request_before_its_root_ends() {
            // Given
            processor(KEEP_WHEN_MARKED, 2, () -> false);
            var root = startRoot("root");
            var held = endHeldChild(root, "held-child");

            // When
            endChild(root, "overflowing-child");
            collectGarbageUntilCleared(List.of(held));

            // Then
            assertThat(held.get()).isNull();
        }
    }

    @Nested
    class Concurrency {

        private static final int REQUESTS = 2_000;
        private static final int CHILDREN = 5;
        private static final int REQUEST_THREADS = 8;
        private static final int MAX_PENDING_SPANS = REQUEST_THREADS * (CHILDREN + 1);

        @Test
        void should_export_whole_kept_requests_and_release_every_slot_when_spans_end_on_several_threads() throws Exception {
            // Given
            processor(KEEP_WHEN_MARKED, MAX_PENDING_SPANS, () -> false);
            var requestThreads = Executors.newFixedThreadPool(REQUEST_THREADS);
            var spanThreads = Executors.newFixedThreadPool(REQUEST_THREADS);

            // When
            try {
                var requests = new ArrayList<Future<?>>();
                for (int r = 0; r < REQUESTS; r++) {
                    var keep = r % 2 == 0;
                    requests.add(requestThreads.submit(() -> endRequestOnSeveralThreads(spanThreads, keep)));
                }
                for (var request : requests) {
                    request.get(10, TimeUnit.SECONDS);
                }
            } finally {
                requestThreads.shutdownNow();
                spanThreads.shutdownNow();
            }

            // Then
            var exportedByTrace = exporter.spans().stream().collect(Collectors.groupingBy(span -> span.getSpanContext().getTraceId()));
            assertThat(exportedByTrace).hasSize(REQUESTS / 2);
            assertThat(exportedByTrace.values()).allSatisfy(spans -> {
                assertThat(spans).hasSize(CHILDREN + 1);
                assertThat(spans.getLast().getName()).isEqualTo("root");
                assertThat(spans.getLast().getAttributes().get(KEEP)).isTrue();
            });
            exporter.clear();
            var admitted = startRoot("admitted-root");
            for (int i = 1; i < MAX_PENDING_SPANS; i++) {
                endChild(admitted, "admitted-child-" + i);
            }
            endRoot(admitted, true);
            assertThat(exporter.names()).hasSize(MAX_PENDING_SPANS);
        }

        private void endRequestOnSeveralThreads(final ExecutorService spanThreads, final boolean keep) {
            var root = startRoot("root");
            var children = new ArrayList<CompletableFuture<Void>>();
            for (int i = 0; i < CHILDREN; i++) {
                var child = startChild(root, "child");
                children.add(CompletableFuture.runAsync(child::end, spanThreads));
            }
            CompletableFuture.allOf(children.toArray(CompletableFuture[]::new)).join();
            endRoot(root, keep);
        }
    }

    @Nested
    class Suspension {

        @Test
        void should_drop_a_request_starting_while_buffering_is_suspended_even_once_it_resumed() {
            // Given
            var suspended = new AtomicBoolean(true);
            processor(KEEP_WHEN_MARKED, 100, suspended::get);
            var root = startRoot("root");

            // When
            suspended.set(false);
            endChild(root, "child");
            endRoot(root, true);

            // Then
            assertThat(exporter.names()).isEmpty();
        }

        @Test
        void should_drop_a_held_request_one_of_whose_spans_ends_while_buffering_is_suspended_and_release_its_slots() {
            // Given
            var suspended = new AtomicBoolean(false);
            processor(KEEP_WHEN_MARKED, 3, suspended::get);
            var dropped = startRoot("dropped-root");
            endChild(dropped, "dropped-child-1");

            // When
            suspended.set(true);
            endChild(dropped, "dropped-child-2");
            suspended.set(false);
            endRoot(dropped, true);
            var admitted = startRoot("admitted-root");
            endChild(admitted, "admitted-child-1");
            endChild(admitted, "admitted-child-2");
            endRoot(admitted, true);

            // Then
            assertThat(exporter.names()).containsExactly("admitted-child-1", "admitted-child-2", "admitted-root");
        }
    }

    @Nested
    class Release {

        @Test
        void should_forget_the_span_ids_of_a_decided_request_those_of_its_open_and_late_spans_included() {
            // Given
            processor(KEEP_WHEN_MARKED, 100, () -> false);
            var root = startRoot("root");
            var spanIds = startEndedLateAndOpenSpans(root);

            // When
            endRoot(root, false);

            // Then
            assertForgotten(spanIds);
        }

        @Test
        void should_forget_the_span_ids_of_a_request_dropped_by_the_bound_before_its_root_ends() {
            // Given
            processor(KEEP_WHEN_MARKED, 3, () -> false);
            var root = startRoot("root");
            var spanIds = startEndedLateAndOpenSpans(root);

            // When
            endChild(root, "overflowing-child");

            // Then
            assertForgotten(spanIds);
        }

        @Test
        void should_forget_the_span_ids_of_a_request_dropped_by_a_suspension_before_its_root_ends() {
            // Given
            var suspended = new AtomicBoolean(false);
            processor(KEEP_WHEN_MARKED, 100, suspended::get);
            var root = startRoot("root");
            var spanIds = startEndedLateAndOpenSpans(root);

            // When
            suspended.set(true);
            endChild(root, "child-ending-while-suspended");

            // Then
            assertForgotten(spanIds);
        }

        @Test
        void should_forget_the_span_ids_of_the_pending_requests_on_shutdown() {
            // Given
            var processor = processor(KEEP_WHEN_MARKED, 100, () -> false);
            var root = startRoot("root");
            var spanIds = startEndedLateAndOpenSpans(root);

            // When
            processor.shutdown().join(1, TimeUnit.SECONDS);

            // Then
            assertForgotten(spanIds);
        }

        @Test
        void should_forget_the_span_ids_of_requests_decided_while_their_late_spans_start_on_another_thread() throws Exception {
            // Given
            processor(KEEP_WHEN_MARKED, 100, () -> false);
            var spanIds = new ArrayList<WeakReference<String>>();
            var lateSpans = Executors.newSingleThreadExecutor();

            // When
            try {
                for (int i = 0; i < 2_000; i++) {
                    spanIds.addAll(startLateSpansWhileRootEnds(lateSpans));
                }
            } finally {
                lateSpans.shutdownNow();
                assertThat(lateSpans.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
            }

            // Then
            assertForgotten(spanIds);
        }

        private List<WeakReference<String>> startEndedLateAndOpenSpans(final Span root) {
            var ended = startChild(root, "ended");
            ended.end();
            var late = startChild(ended, "late");
            late.end();
            var open = startChild(root, "open");
            return List.of(spanId(ended), spanId(late), spanId(open));
        }

        /**
         * Spans keep starting until the root has ended, for one of them to start while its request is being released.
         */
        private List<WeakReference<String>> startLateSpansWhileRootEnds(final ExecutorService lateSpans) throws Exception {
            var root = startRoot("root");
            var ended = startChild(root, "ended");
            ended.end();
            var started = new CountDownLatch(100);
            var rootEnded = new AtomicBoolean();
            var late = lateSpans.submit(() -> {
                var spanIds = new ArrayList<WeakReference<String>>();
                while (!rootEnded.get()) {
                    spanIds.add(spanId(startChild(ended, "late")));
                    started.countDown();
                }
                return spanIds;
            });
            assertThat(started.await(10, TimeUnit.SECONDS)).isTrue();
            endRoot(root, false);
            rootEnded.set(true);
            return late.get(10, TimeUnit.SECONDS);
        }

        private WeakReference<String> spanId(final Span span) {
            return new WeakReference<>(span.getSpanContext().getSpanId());
        }

        private void assertForgotten(final List<WeakReference<String>> spanIds) {
            collectGarbageUntilCleared(spanIds);
            assertThat(spanIds).extracting(WeakReference::get).containsOnlyNulls();
        }
    }

    /**
     * The bodies of a request follow the decision taken for its spans, whichever way it is taken.
     */
    @Nested
    class Bodies {

        private final BlockingQueue<String> sent = new LinkedBlockingQueue<>();
        private final LiveSessionBodyBudget budget = new LiveSessionBodyBudget(1024 * 1024);
        private final LiveSessionBodySender sender = new LiveSessionBodySender(logExporter(), budget, 1024);
        private final long idle = budget.reserved();

        @AfterEach
        void tearDown() {
            sender.stop();
        }

        @Test
        void should_send_the_bodies_of_a_kept_request_one_ending_after_the_decision_included() throws Exception {
            // Given
            var processor = processor(KEEP_WHEN_MARKED, 100, () -> false);
            var root = startRoot("root");
            var request = new CapturedRequest(processor, startChild(root, "policy"));
            request.bodyEnds("request");
            var late = request.bodyStarts();

            // When
            endRoot(root, true);
            late.onNext(Buffer.buffer("late"));
            late.onComplete();

            // Then
            assertThat(sent.poll(10, TimeUnit.SECONDS)).isEqualTo("request");
            assertThat(sent.poll(10, TimeUnit.SECONDS)).isEqualTo("late");
        }

        @Test
        void should_drop_the_bodies_of_a_rejected_request_one_ending_after_the_decision_included() throws Exception {
            // Given
            var processor = processor(KEEP_WHEN_MARKED, 100, () -> false);
            var root = startRoot("root");
            var request = new CapturedRequest(processor, startChild(root, "policy"));
            request.bodyEnds("request");
            var late = request.bodyStarts();
            assertThat(budget.reserved()).isGreaterThan(idle);

            // When
            endRoot(root, false);
            late.onNext(Buffer.buffer("late"));
            late.onComplete();

            // Then
            assertNothingSent();
        }

        @Test
        void should_drop_the_bodies_of_a_request_whose_spans_exceed_the_bound() throws Exception {
            // Given
            var processor = processor(KEEP_WHEN_MARKED, 2, () -> false);
            var root = startRoot("root");
            new CapturedRequest(processor, startChild(root, "policy")).bodyEnds("request");

            // When
            endChild(root, "child");
            endChild(root, "overflowing-child");
            endRoot(root, true);

            // Then
            assertNothingSent();
        }

        @Test
        void should_drop_the_bodies_of_a_request_one_of_whose_spans_ends_while_buffering_is_suspended() throws Exception {
            // Given
            var suspended = new AtomicBoolean(false);
            var processor = processor(KEEP_WHEN_MARKED, 100, suspended::get);
            var root = startRoot("root");
            new CapturedRequest(processor, startChild(root, "policy")).bodyEnds("request");

            // When
            suspended.set(true);
            endChild(root, "child");
            suspended.set(false);
            endRoot(root, true);

            // Then
            assertNothingSent();
        }

        @Test
        void should_drop_the_bodies_of_a_request_refused_when_it_started() throws Exception {
            // Given
            var suspended = new AtomicBoolean(true);
            var processor = processor(KEEP_WHEN_MARKED, 100, suspended::get);
            var root = startRoot("root");
            suspended.set(false);

            // When
            new CapturedRequest(processor, startChild(root, "policy")).bodyEnds("request");
            endRoot(root, true);

            // Then
            assertNothingSent();
        }

        @Test
        void should_drop_the_bodies_waiting_on_shutdown() throws Exception {
            // Given
            var processor = processor(KEEP_WHEN_MARKED, 100, () -> false);
            var root = startRoot("root");
            new CapturedRequest(processor, startChild(root, "policy")).bodyEnds("request");

            // When
            processor.shutdown().join(1, TimeUnit.SECONDS);
            endRoot(root, true);

            // Then
            assertNothingSent();
        }

        /**
         * A body given to the sender, even one still queued, would hold bytes until it has been exported.
         */
        private void assertNothingSent() throws Exception {
            assertThat(budget.reserved()).isEqualTo(idle);
            assertThat(sent.poll(200, TimeUnit.MILLISECONDS)).isNull();
        }

        private LogRecordExporter logExporter() {
            var logExporter = mock(LogRecordExporter.class);
            when(logExporter.export(any())).thenAnswer(invocation -> {
                invocation.<Collection<LogRecordData>>getArgument(0).forEach(log -> sent.add(log.getBody().asString()));
                return CompletableResultCode.ofSuccess();
            });
            return logExporter;
        }

        /**
         * Captures bodies on a span of the request, as the hooks do.
         */
        private final class CapturedRequest extends AbstractRequest {

            private final DefaultExecutionContext ctx = new DefaultExecutionContext(this, null);
            private final Span span;

            private CapturedRequest(final RequestSelectingSpanProcessor processor, final Span span) {
                this.span = span;
                this.id = "request-id";
                this.headers = HttpHeaders.create().set("Transfer-Encoding", "chunked");
                ctx.putInternalAttribute(
                    LiveSessionBodyCaptureSettings.ATTR_INTERNAL_LIVE_SESSION_BODY_CAPTURE,
                    new LiveSessionBodyCaptureSettings(
                        new LoggableContentType(),
                        () -> false,
                        new LiveSessionBodyCaptureSettings.Destination(
                            sender,
                            new LiveSessionBodyLog.Origin(Resource.empty(), (name, value) -> value, "api-1", "env-1"),
                            processor
                        )
                    )
                );
            }

            private void bodyEnds(final String content) {
                var body = bodyStarts();
                body.onNext(Buffer.buffer(content));
                body.onComplete();
            }

            private UnicastProcessor<Buffer> bodyStarts() {
                UnicastProcessor<Buffer> body = UnicastProcessor.create();
                chunks(body);
                new LiveSessionBodyCapture().capture(
                    ctx,
                    ExecutionPhase.REQUEST,
                    new OpenTelemetrySpan<>(null, Context.root().with(span), null, false, null),
                    new HashMap<>()
                );
                chunks().test();
                return body;
            }
        }
    }

    @Nested
    class Lifecycle {

        @Test
        void should_keep_a_pending_request_across_a_force_flush() {
            // Given
            var processor = processor(KEEP_WHEN_MARKED, 100, () -> false);
            var root = startRoot("root");
            endChild(root, "child");

            // When
            processor.forceFlush().join(1, TimeUnit.SECONDS);
            endRoot(root, true);

            // Then
            assertThat(exporter.names()).containsExactly("child", "root");
        }

        @Test
        void should_drop_the_pending_requests_and_shut_the_delegate_down_on_shutdown() {
            // Given
            var processor = processor(KEEP_WHEN_MARKED, 100, () -> false);
            var root = startRoot("root");
            endChild(root, "child");

            // When
            processor.shutdown().join(1, TimeUnit.SECONDS);
            endRoot(root, true);

            // Then
            assertThat(exporter.names()).isEmpty();
            assertThat(exporter.isShutdown()).isTrue();
        }
    }

    private RequestSelectingSpanProcessor processor(
        final Predicate<ReadableSpan> keepRequest,
        final int maxPendingSpans,
        final BooleanSupplier bufferingSuspended
    ) {
        var processor = new RequestSelectingSpanProcessor(
            SimpleSpanProcessor.create(exporter),
            keepRequest,
            maxPendingSpans,
            bufferingSuspended
        );
        provider = SdkTracerProvider.builder().addSpanProcessor(processor).build();
        tracer = provider.get("test");
        return processor;
    }

    private Span startRoot(final String name) {
        return tracer.spanBuilder(name).setNoParent().startSpan();
    }

    private Span startRootWithRemoteParent(final String name) {
        var remoteParent = SpanContext.createFromRemoteParent(
            "0af7651916cd43dd8448eb211c80319c",
            "b7ad6b7169203331",
            TraceFlags.getSampled(),
            TraceState.getDefault()
        );
        return tracer.spanBuilder(name).setParent(Context.root().with(Span.wrap(remoteParent))).startSpan();
    }

    private Span startChild(final Span parent, final String name) {
        return tracer.spanBuilder(name).setParent(Context.root().with(parent)).startSpan();
    }

    private void endChild(final Span parent, final String name) {
        startChild(parent, name).end();
    }

    private WeakReference<Span> endHeldChild(final Span parent, final String name) {
        var child = startChild(parent, name);
        child.end();
        return new WeakReference<>(child);
    }

    private static void collectGarbageUntilCleared(final List<? extends WeakReference<?>> references) {
        for (int attempt = 0; attempt < 20 && references.stream().anyMatch(reference -> reference.get() != null); attempt++) {
            System.gc();
        }
    }

    private static void endRoot(final Span root, final boolean keep) {
        root.setAttribute(KEEP, keep);
        root.end();
    }

    private static final class RecordingExporter implements SpanExporter {

        private final List<SpanData> exported = new CopyOnWriteArrayList<>();
        private final AtomicBoolean shutdown = new AtomicBoolean();

        @Override
        public CompletableResultCode export(final Collection<SpanData> spans) {
            exported.addAll(spans);
            return CompletableResultCode.ofSuccess();
        }

        @Override
        public CompletableResultCode flush() {
            return CompletableResultCode.ofSuccess();
        }

        @Override
        public CompletableResultCode shutdown() {
            shutdown.set(true);
            return CompletableResultCode.ofSuccess();
        }

        List<SpanData> spans() {
            return List.copyOf(exported);
        }

        void clear() {
            exported.clear();
        }

        List<String> names() {
            return exported.stream().map(SpanData::getName).toList();
        }

        boolean isShutdown() {
            return shutdown.get();
        }
    }
}
