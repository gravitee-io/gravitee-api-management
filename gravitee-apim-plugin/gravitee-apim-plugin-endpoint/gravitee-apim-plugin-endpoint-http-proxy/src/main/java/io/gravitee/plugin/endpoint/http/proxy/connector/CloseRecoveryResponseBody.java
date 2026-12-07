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
package io.gravitee.plugin.endpoint.http.proxy.connector;

import io.reactivex.rxjava3.core.Flowable;
import io.reactivex.rxjava3.internal.subscriptions.EmptySubscription;
import io.reactivex.rxjava3.internal.util.BackpressureHelper;
import io.vertx.core.Context;
import io.vertx.core.Vertx;
import io.vertx.core.buffer.Buffer;
import io.vertx.core.http.HttpClientResponse;
import io.vertx.core.http.HttpClosedException;
import io.vertx.core.http.HttpHeaders;
import java.io.IOException;
import java.util.Locale;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import java.util.function.Supplier;
import lombok.CustomLog;
import org.reactivestreams.Subscriber;
import org.reactivestreams.Subscription;

/**
 * Streams an endpoint response body like {@code HttpClientResponse.toFlowable()}, except when the endpoint closes the
 * connection before Vert.x has handed over the whole body. Vert.x reports that close while the body tail and its end
 * marker are still queued behind the downstream's back-pressure pause; {@code toFlowable()} drops its handlers on that
 * error and loses the tail. Once the connection is closed nothing more can arrive, so this body asks Vert.x for
 * everything it already decoded, keeps it in memory and serves it at the downstream's pace. It completes on the end
 * marker or once the announced Content-Length has been emitted. When neither came and Vert.x has handed over no new
 * chunk for a few event-loop turns, it asks the connection whether the end marker was received: Vert.x does not signal
 * it for a response closed while its body was queued. A response whose end marker never arrived, or whose state is
 * unknown, fails with the close. One whose end marker arrived completes once Vert.x has handed over as many body bytes
 * as the connection received, and fails if some are still missing after a grace period.
 * A reset (an {@link IOException}) of a response framed only by the connection close fails right away, because the HTTP
 * decoder synthesizes that response's end marker on any close, so the marker does not prove the body complete.
 */
@CustomLog
final class CloseRecoveryResponseBody extends Flowable<Buffer> {

    // Consecutive event-loop turns without a new chunk after which the body fails when the end marker is missing or
    // unknown, and otherwise waits until the bytes handed over match the connection's count.
    private static final int QUIET_TURNS_BEFORE_SETTLED = 2;

    // Vert.x can still hand over body bytes the connection received after those quiet turns. Beyond this wait they are
    // taken as lost, and the body fails instead of completing short.
    private static final long DEFAULT_MISSING_BYTES_GRACE_MILLIS = 5_000;

    private final HttpClientResponse endpointResponse;
    private final long announcedBodyLength;
    private final boolean closeDelimited;
    private final Supplier<Boolean> endMarkerReceivedOnConnection;
    private final LongSupplier bodyBytesReceivedOnConnection;
    private final long missingBytesGraceMillis;
    private final AtomicBoolean subscribed = new AtomicBoolean();
    private final BodySubscription bodySubscription;

    /**
     * @param endMarkerReceivedOnConnection whether the connection received the end marker of this response, or
     * {@code null} when that is unknown. Vert.x drops the end signal of a response closed while its body is queued, so
     * this is the only way to tell such a complete response from a truncated one.
     * @param bodyBytesReceivedOnConnection how many body bytes the connection received for this response, or a negative
     * number when that is unknown. Once the end marker is received, the body is complete only after Vert.x handed over
     * all of them: it can still hold some when the quiet turns end.
     */
    CloseRecoveryResponseBody(
        final io.vertx.rxjava3.core.http.HttpClientResponse endpointResponse,
        final long announcedBodyLength,
        final Supplier<Boolean> endMarkerReceivedOnConnection,
        final LongSupplier bodyBytesReceivedOnConnection
    ) {
        this(
            endpointResponse,
            announcedBodyLength,
            endMarkerReceivedOnConnection,
            bodyBytesReceivedOnConnection,
            DEFAULT_MISSING_BYTES_GRACE_MILLIS
        );
    }

    CloseRecoveryResponseBody(
        final io.vertx.rxjava3.core.http.HttpClientResponse endpointResponse,
        final long announcedBodyLength,
        final Supplier<Boolean> endMarkerReceivedOnConnection,
        final LongSupplier bodyBytesReceivedOnConnection,
        final long missingBytesGraceMillis
    ) {
        this.endpointResponse = endpointResponse.getDelegate();
        this.announcedBodyLength = announcedBodyLength;
        this.closeDelimited = announcedBodyLength < 0 && !declaresChunkedTransferEncoding(this.endpointResponse);
        this.endMarkerReceivedOnConnection = endMarkerReceivedOnConnection;
        this.bodyBytesReceivedOnConnection = bodyBytesReceivedOnConnection;
        this.missingBytesGraceMillis = missingBytesGraceMillis;
        this.bodySubscription = new BodySubscription();
        bodySubscription.listenToEndpointResponse();
    }

    @Override
    protected void subscribeActual(final Subscriber<? super Buffer> subscriber) {
        if (!subscribed.compareAndSet(false, true)) {
            EmptySubscription.error(new IllegalStateException("This processor allows only a single Subscriber"), subscriber);
            return;
        }
        bodySubscription.attachTo(subscriber);
    }

    private static boolean declaresChunkedTransferEncoding(final HttpClientResponse response) {
        final String transferEncoding = response.getHeader(HttpHeaders.TRANSFER_ENCODING);
        return transferEncoding != null && transferEncoding.toLowerCase(Locale.ROOT).contains(HttpHeaders.CHUNKED.toString());
    }

    private final class BodySubscription implements Subscription {

        private volatile Subscriber<? super Buffer> subscriber;
        private volatile boolean subscriberReady;
        private final AtomicReference<Consumer<Subscriber<? super Buffer>>> pendingTerminalSignal = new AtomicReference<>();
        private final AtomicLong outstandingDemand = new AtomicLong();
        private final AtomicBoolean terminated = new AtomicBoolean();
        private final Queue<Buffer> receivedAfterClose = new ConcurrentLinkedQueue<>();
        private final AtomicInteger drainsInProgress = new AtomicInteger();
        private final AtomicLong chunksReceivedAfterClose = new AtomicLong();
        private final AtomicLong emittedBytes = new AtomicLong();
        private final AtomicLong bytesReceivedFromUpstream = new AtomicLong();
        private final AtomicBoolean missingBytesTimerArmed = new AtomicBoolean();
        private volatile boolean upstreamClosed;
        private volatile boolean upstreamQuietTurnsElapsed;
        private volatile boolean endReached;
        private final AtomicReference<Throwable> closeCause = new AtomicReference<>();
        private volatile Context closeContext;

        private void listenToEndpointResponse() {
            endpointResponse.pause();
            endpointResponse.endHandler(v -> onUpstreamEnd());
            endpointResponse.exceptionHandler(this::onUpstreamFailure);
            endpointResponse.handler(this::onUpstreamChunk);
        }

        private void attachTo(final Subscriber<? super Buffer> subscriber) {
            this.subscriber = subscriber;
            subscriber.onSubscribe(this);
            subscriberReady = true;
            deliverPendingTerminalSignal();
        }

        @Override
        public void request(final long n) {
            if (terminated.get()) {
                return;
            }
            BackpressureHelper.add(outstandingDemand, n);
            if (upstreamClosed) {
                drainOnCloseContext();
            } else {
                endpointResponse.fetch(n);
            }
        }

        @Override
        public void cancel() {
            if (terminated.compareAndSet(false, true)) {
                receivedAfterClose.clear();
                release();
            }
        }

        // Never emit from inside request(): Vert.x's Flowable-to-ReadStream adapter, which streams a response body to the
        // client, requests from a state where it ignores onNext and strands what is emitted there. fetch() already
        // hands over on the event loop, so this keeps the closed connection on the same schedule.
        private void drainOnCloseContext() {
            closeContext.runOnContext(v -> drain());
        }

        private void onUpstreamChunk(final Buffer chunk) {
            if (terminated.get()) {
                return;
            }
            bytesReceivedFromUpstream.addAndGet(chunk.length());
            if (upstreamClosed) {
                chunksReceivedAfterClose.incrementAndGet();
                receivedAfterClose.add(chunk);
                drain();
            } else {
                emit(chunk);
            }
        }

        private void onUpstreamEnd() {
            if (upstreamClosed) {
                endReached = true;
                drain();
            } else {
                complete();
            }
        }

        private void onUpstreamFailure(final Throwable throwable) {
            if (terminated.get()) {
                return;
            }
            final Context context = Vertx.currentContext();
            if (!isRecoverableClose(throwable) || context == null) {
                fail(throwable);
                return;
            }
            if (isAnnouncedBodyFullyEmitted()) {
                complete();
                return;
            }
            closeCause.set(throwable);
            closeContext = context;
            upstreamClosed = true;
            endpointResponse.resume();
            awaitHandOver(context, chunksReceivedAfterClose.get(), 0);
        }

        private boolean isRecoverableClose(final Throwable throwable) {
            final boolean isHttpClosed = throwable instanceof HttpClosedException;
            final boolean isRecoverableIOException = throwable instanceof IOException && !closeDelimited;
            return isHttpClosed || isRecoverableIOException;
        }

        // Event-loop turns instead of a clock: the chunks Vert.x still holds are handed over by tasks queued ahead of ours.
        private void awaitHandOver(final Context context, final long chunksSeen, final int quietTurns) {
            context.runOnContext(v -> {
                if (terminated.get()) {
                    return;
                }
                final long chunksNow = chunksReceivedAfterClose.get();
                final int quietTurnsNow = chunksNow == chunksSeen ? quietTurns + 1 : 0;
                if (quietTurnsNow >= QUIET_TURNS_BEFORE_SETTLED) {
                    upstreamQuietTurnsElapsed = true;
                    drain();
                } else {
                    awaitHandOver(context, chunksNow, quietTurnsNow);
                }
            });
        }

        private void drain() {
            if (drainsInProgress.getAndIncrement() != 0) {
                return;
            }
            int missed = 1;
            do {
                emitReceivedAfterClose();
                missed = drainsInProgress.addAndGet(-missed);
            } while (missed != 0);
        }

        private void emitReceivedAfterClose() {
            while (!terminated.get() && outstandingDemand.get() > 0) {
                final Buffer chunk = receivedAfterClose.poll();
                if (chunk == null) {
                    break;
                }
                emit(chunk);
                if (isAnnouncedBodyFullyEmitted()) {
                    complete();
                    return;
                }
            }
            if (terminated.get() || !receivedAfterClose.isEmpty()) {
                return;
            }
            completeOrFailOnceUpstreamQuietTurnsElapsed();
        }

        private void completeOrFailOnceUpstreamQuietTurnsElapsed() {
            if (endReached) {
                complete();
            } else if (upstreamQuietTurnsElapsed) {
                if (!Boolean.TRUE.equals(endMarkerReceivedOnConnection.get())) {
                    fail(closeCause.get());
                } else if (isEveryBodyByteOfTheConnectionHandedOver()) {
                    complete();
                } else {
                    failIfTheMissingBytesStayMissing();
                }
            }
        }

        private boolean isEveryBodyByteOfTheConnectionHandedOver() {
            final long bytesOnConnection = bodyBytesReceivedOnConnection.getAsLong();
            return bytesOnConnection < 0 || bytesReceivedFromUpstream.get() >= bytesOnConnection;
        }

        private void failIfTheMissingBytesStayMissing() {
            if (missingBytesTimerArmed.compareAndSet(false, true)) {
                closeContext
                    .owner()
                    .setTimer(missingBytesGraceMillis, timerId ->
                        closeContext.runOnContext(v -> {
                            if (!terminated.get() && !isEveryBodyByteOfTheConnectionHandedOver()) {
                                fail(closeCause.get());
                            }
                        })
                    );
            }
        }

        private void emit(final Buffer chunk) {
            BackpressureHelper.produced(outstandingDemand, 1);
            emittedBytes.addAndGet(chunk.length());
            subscriber.onNext(chunk);
        }

        private boolean isAnnouncedBodyFullyEmitted() {
            return announcedBodyLength >= 0 && emittedBytes.get() >= announcedBodyLength;
        }

        private void complete() {
            if (terminated.compareAndSet(false, true)) {
                release();
                signalTerminal(Subscriber::onComplete);
            }
        }

        private void fail(final Throwable throwable) {
            if (terminated.compareAndSet(false, true)) {
                release();
                signalTerminal(s -> s.onError(throwable));
            }
        }

        private void signalTerminal(final Consumer<Subscriber<? super Buffer>> signal) {
            pendingTerminalSignal.set(signal);
            deliverPendingTerminalSignal();
        }

        private void deliverPendingTerminalSignal() {
            if (!subscriberReady) {
                return;
            }
            final Consumer<Subscriber<? super Buffer>> signal = pendingTerminalSignal.getAndSet(null);
            if (signal != null) {
                signal.accept(subscriber);
            }
        }

        private void release() {
            detachHandlers();
            try {
                endpointResponse.resume();
            } catch (IllegalStateException e) {
                log.debug("Can't resume the endpoint response stream once released", e);
            }
        }

        private void detachHandlers() {
            try {
                endpointResponse.exceptionHandler(null);
                endpointResponse.endHandler(null);
                endpointResponse.handler(null);
            } catch (IllegalStateException e) {
                log.debug("Can't detach the handlers of the endpoint response stream", e);
            }
        }
    }
}
