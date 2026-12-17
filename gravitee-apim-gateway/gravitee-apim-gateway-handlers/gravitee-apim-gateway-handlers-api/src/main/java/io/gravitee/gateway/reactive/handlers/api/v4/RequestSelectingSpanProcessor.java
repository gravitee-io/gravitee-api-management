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

import io.gravitee.gateway.reactive.core.tracing.LiveSessionBodies;
import io.gravitee.gateway.reactive.core.tracing.LiveSessionBodyCaptureSettings.RequestSelection;
import io.opentelemetry.api.trace.SpanContext;
import io.opentelemetry.context.Context;
import io.opentelemetry.sdk.common.CompletableResultCode;
import io.opentelemetry.sdk.trace.ReadWriteSpan;
import io.opentelemetry.sdk.trace.ReadableSpan;
import io.opentelemetry.sdk.trace.SpanProcessor;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import lombok.CustomLog;

/**
 * Holds the spans of each request, from its local root span down, until that root ends, then forwards them, children
 * first, to the delegate when the root is kept, or drops them.
 *
 * <p>A local root is a span without parent or with a remote one. Requests are told apart by their local root, not by
 * their trace: concurrent requests carrying the same incoming {@code traceparent} share a trace id and are still decided
 * each on its own root.</p>
 *
 * <p>A span is tied to its request through its parent, even an ended one: a gateway timeout cancels the API flow, and the
 * organization response flow then starts under the span it ended. The request therefore keeps the ids of all its spans
 * until it is decided or dropped.</p>
 *
 * <p>At most {@code maxPendingSpans} spans are held, roots included: a request whose span would exceed it is dropped
 * whole, and a root starting while it is reached is never held, so nothing of its request is forwarded. Buffering
 * suspension drops alike a request starting while it is on, and a held request one of whose spans ends while it is on.</p>
 */
@CustomLog
final class RequestSelectingSpanProcessor implements SpanProcessor, RequestSelection {

    private final SpanProcessor delegate;
    private final Predicate<ReadableSpan> keepRequest;
    private final int maxPendingSpans;
    private final BooleanSupplier bufferingSuspended;
    private final Map<String, PendingRequest> requestsBySpanId = new ConcurrentHashMap<>();
    private final AtomicInteger pendingSpans = new AtomicInteger();

    RequestSelectingSpanProcessor(
        final SpanProcessor delegate,
        final Predicate<ReadableSpan> keepRequest,
        final int maxPendingSpans,
        final BooleanSupplier bufferingSuspended
    ) {
        this.delegate = delegate;
        this.keepRequest = keepRequest;
        this.maxPendingSpans = maxPendingSpans;
        this.bufferingSuspended = bufferingSuspended;
    }

    @Override
    public void onStart(final Context parentContext, final ReadWriteSpan span) {
        delegate.onStart(parentContext, span);
        var spanId = span.getSpanContext().getSpanId();
        if (isLocalRoot(span)) {
            admit(span, spanId);
            return;
        }
        var pending = requestsBySpanId.get(span.getParentSpanContext().getSpanId());
        if (pending != null) {
            pending.track(spanId);
        }
    }

    @Override
    public boolean isStartRequired() {
        return true;
    }

    @Override
    public void onEnd(final ReadableSpan span) {
        var pending = requestsBySpanId.get(span.getSpanContext().getSpanId());
        if (pending == null) {
            return;
        }
        if (isLocalRoot(span)) {
            decide(span, pending);
            return;
        }
        if (bufferingSuspended.getAsBoolean()) {
            if (release(pending, false) != null) {
                logDropped(pending.rootSpanId, span, "buffering suspended");
            }
            return;
        }
        if (!reservePendingSpan()) {
            if (release(pending, false) != null) {
                logDropped(pending.rootSpanId, span, "bound reached");
            }
            return;
        }
        if (!pending.add(span)) {
            pendingSpans.decrementAndGet();
        }
    }

    @Override
    public boolean isEndRequired() {
        return true;
    }

    @Override
    public CompletableResultCode forceFlush() {
        return delegate.forceFlush();
    }

    @Override
    public CompletableResultCode shutdown() {
        requestsBySpanId.values().forEach(pending -> release(pending, false));
        return delegate.shutdown();
    }

    /**
     * The bodies of a request follow the decision taken for its spans.
     */
    @Override
    public boolean await(final String spanId, final LiveSessionBodies bodies) {
        var pending = requestsBySpanId.get(spanId);
        return pending != null && pending.attach(bodies);
    }

    private void admit(final ReadableSpan root, final String spanId) {
        if (bufferingSuspended.getAsBoolean()) {
            logDropped(spanId, root, "buffering suspended");
        } else if (!reservePendingSpan()) {
            logDropped(spanId, root, "bound reached");
        } else {
            new PendingRequest(spanId, requestsBySpanId).track(spanId);
        }
    }

    private void decide(final ReadableSpan root, final PendingRequest pending) {
        boolean kept = keeps(root);
        var children = release(pending, kept);
        if (children != null && kept) {
            children.forEach(delegate::onEnd);
            delegate.onEnd(root);
        }
    }

    private boolean keeps(final ReadableSpan root) {
        try {
            return keepRequest.test(root);
        } catch (RuntimeException e) {
            log.debug(
                "Request [{}] of trace [{}] of a live session dropped: its selection failed",
                root.getSpanContext().getSpanId(),
                root.getSpanContext().getTraceId(),
                e
            );
            return false;
        }
    }

    private boolean reservePendingSpan() {
        int current;
        do {
            current = pendingSpans.get();
            if (current >= maxPendingSpans) {
                return false;
            }
        } while (!pendingSpans.compareAndSet(current, current + 1));
        return true;
    }

    /**
     * Gives back the slots of a request, its root included, forgets its span ids and gives its bodies the decision the first
     * time it is released; later calls, from its other spans or a shutdown, return {@code null}.
     */
    private List<ReadableSpan> release(final PendingRequest pending, final boolean kept) {
        var spans = pending.close();
        if (spans != null) {
            pendingSpans.addAndGet(-(spans.size() + 1));
            pending.decideBodies(kept);
        }
        return spans;
    }

    private static void logDropped(final String rootSpanId, final ReadableSpan span, final String reason) {
        log.debug("Request [{}] of trace [{}] of a live session dropped: {}", rootSpanId, span.getSpanContext().getTraceId(), reason);
    }

    private static boolean isLocalRoot(final ReadableSpan span) {
        SpanContext parent = span.getParentSpanContext();
        return !parent.isValid() || parent.isRemote();
    }

    /**
     * The spans of a request ended before its root. Closed once the request is decided or dropped: a span ending on
     * another thread at that moment is then refused rather than lost in a list nobody reads, and one starting is not
     * tracked, as nothing would remove its id afterwards.
     */
    private static final class PendingRequest {

        private final String rootSpanId;
        private final Map<String, PendingRequest> requestsBySpanId;
        private final List<String> spanIds = new ArrayList<>();
        private final List<ReadableSpan> spans = new ArrayList<>();
        private LiveSessionBodies bodies;
        private boolean closed;

        private PendingRequest(final String rootSpanId, final Map<String, PendingRequest> requestsBySpanId) {
            this.rootSpanId = rootSpanId;
            this.requestsBySpanId = requestsBySpanId;
        }

        synchronized void track(final String spanId) {
            if (closed) {
                return;
            }
            spanIds.add(spanId);
            requestsBySpanId.put(spanId, this);
        }

        synchronized boolean add(final ReadableSpan span) {
            if (closed) {
                return false;
            }
            spans.add(span);
            return true;
        }

        synchronized boolean attach(final LiveSessionBodies requestBodies) {
            if (closed) {
                return false;
            }
            bodies = requestBodies;
            return true;
        }

        /**
         * Only once closed: no bodies can be attached any more.
         */
        void decideBodies(final boolean kept) {
            if (bodies == null) {
                return;
            }
            if (kept) {
                bodies.keep();
            } else {
                bodies.drop();
            }
        }

        synchronized List<ReadableSpan> close() {
            if (closed) {
                return null;
            }
            closed = true;
            spanIds.forEach(requestsBySpanId::remove);
            spanIds.clear();
            var held = List.copyOf(spans);
            spans.clear();
            return held;
        }
    }
}
