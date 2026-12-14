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
package io.gravitee.gateway.reactive.http.vertx;

import io.gravitee.common.http.HttpHeadersValues;
import io.gravitee.common.http.HttpVersion;
import io.gravitee.common.http.MediaType;
import io.gravitee.gateway.http.utils.RequestUtils;
import io.gravitee.gateway.http.vertx.VertxHttpHeaders;
import io.gravitee.gateway.reactive.api.ExecutionFailure;
import io.gravitee.gateway.reactive.api.context.http.HttpBaseExecutionContext;
import io.gravitee.gateway.reactive.api.message.Message;
import io.gravitee.gateway.reactive.core.context.AbstractResponse;
import io.gravitee.gateway.reactive.core.context.interruption.InterruptionFailureException;
import io.gravitee.gateway.reactive.http.vertx.VertxHttpServerRequest.UnconsumedBody;
import io.netty.handler.codec.http.HttpResponseStatus;
import io.netty.handler.codec.http2.Http2Error;
import io.reactivex.rxjava3.core.Completable;
import io.reactivex.rxjava3.core.Flowable;
import io.reactivex.rxjava3.subjects.CompletableSubject;
import io.vertx.core.buffer.Buffer;
import io.vertx.core.http.HttpHeaders;
import io.vertx.core.internal.buffer.BufferInternal;
import io.vertx.core.json.JsonObject;
import io.vertx.rxjava3.core.http.HttpServerResponse;
import java.io.IOException;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;
import lombok.CustomLog;
import org.reactivestreams.Subscription;

/**
 * @author Guillaume LAMIRAND (guillaume.lamirand at graviteesource.com)
 * @author GraviteeSource Team
 */
@CustomLog
public class VertxHttpServerResponse extends AbstractResponse {

    public static final String RESPONSE_BODY_FAILURE_KEY = "RESPONSE_BODY_FAILURE";
    private static final String HEAD_SENT_MESSAGE =
        "The response body failed after the response started: the client response was reset, the client got an incomplete response";
    private static final String HEAD_NOT_SENT_MESSAGE =
        "The response body failed before the response head was sent: the client received an error instead";

    protected final HttpServerResponse nativeResponse;
    private final VertxHttpServerRequest vertxHttpServerRequest;
    private Boolean isStreaming = null;
    // Set where the body fails, read where the send completes: the two may not run on the same thread.
    private volatile boolean bodyFailed;
    // Written and read only by the body flow, whose signals are serialized.
    private boolean bodyStarted;

    public VertxHttpServerResponse(final VertxHttpServerRequest vertxHttpServerRequest) {
        this.nativeResponse = vertxHttpServerRequest.nativeRequest.response();
        this.vertxHttpServerRequest = vertxHttpServerRequest;
        this.headers = new VertxHttpHeaders(nativeResponse.headers());
        this.trailers = new VertxHttpHeaders(nativeResponse.trailers());
    }

    public HttpServerResponse getNativeResponse() {
        return nativeResponse;
    }

    public boolean opened() {
        return !nativeResponse.closed() && !nativeResponse.ended();
    }

    @Override
    public int status() {
        return nativeResponse.getStatusCode();
    }

    @Override
    public String reason() {
        return nativeResponse.getStatusMessage();
    }

    @Override
    public VertxHttpServerResponse reason(String reason) {
        if (reason != null) {
            nativeResponse.setStatusMessage(reason);
        }
        return this;
    }

    @Override
    public VertxHttpServerResponse status(int statusCode) {
        nativeResponse.setStatusCode(statusCode);
        return this;
    }

    @Override
    public boolean ended() {
        return nativeResponse.ended();
    }

    @Override
    public Completable end(final HttpBaseExecutionContext ctx) {
        return Completable.defer(() -> {
            if (vertxHttpServerRequest.isWebSocketUpgraded()) {
                return chunks().ignoreElements();
            }

            if (!opened()) {
                return Completable.error(new IllegalStateException("The response is already ended"));
            }
            prepareHeaders();
            final UnconsumedBody unconsumedBody = vertxHttpServerRequest.unconsumedBody();
            if (unconsumedBody == UnconsumedBody.DISCARD_THEN_CLOSE) {
                // RFC 9112 §9.6: the client must not send another request on a connection about to be closed.
                headers.set(io.vertx.core.http.HttpHeaders.CONNECTION, HttpHeadersValues.CONNECTION_CLOSE);
            }

            final AtomicReference<Subscription> subscriptionRef = new AtomicReference<>();

            if (lazyBufferFlow().hasChunks()) {
                final CompletableSubject bodyReset = CompletableSubject.create();
                // A reset response is never ended by Vert.x, so the send never completes: end() completes on the reset.
                // Subscribed first, so that a body failing while the send subscribes still completes end() before the reset.
                return bodyReset
                    .ambWith(
                        nativeResponse.rxSend(
                            chunks()
                                .doOnSubscribe(subscriptionRef::set)
                                .map(buffer -> BufferInternal.buffer(buffer.getNativeBuffer()))
                                .cast(Buffer.class)
                                .doOnNext(buffer -> {
                                    bodyStarted = true;
                                    countResponseBytes(ctx, buffer);
                                })
                                .onErrorResumeNext(throwable -> onBodyFailure(ctx, throwable, bodyReset))
                        )
                    )
                    .onErrorResumeNext(throwable -> {
                        if (bodyFailed) {
                            // onBodyFailure already recorded the more precise diagnosis; a send failure now (the client
                            // leaving during the error response) adds nothing.
                            ctx.withLogger(log).debug("Response sending ended after its body failed: {}", throwable.getMessage());
                        } else if (throwable instanceof IOException && ClientCloseClassifier.isClientConnectionClose(throwable)) {
                            // The client closed the connection while the response was being streamed. The write
                            // failure surfaces here BEFORE the connection-level handlers run, and completing below
                            // makes the dispatch end normally — so the abort must be recorded on the metrics now with
                            // its actual reason (TCP reset, broken pipe), or the request would be reported as a clean
                            // success (APIM-12769).
                            ClientCloseClassifier.decorate(ctx, throwable);
                            ctx.withLogger(log).debug("Client has closed the connection: {}", throwable.getMessage());
                        } else {
                            ctx.withLogger(log).error("An error occurred while sending response chunks", throwable);
                        }
                        return Completable.complete();
                    })
                    .doOnComplete(() -> {
                        if (!bodyReset.hasComplete()) {
                            discardUnconsumedBody(ctx, unconsumedBody);
                        }
                    })
                    .doOnDispose(() -> {
                        if (!nativeResponse.ended()) {
                            // If the response is disposed before being ended, we need to cancel the
                            // subscription so cancellation is propagated to the endpoint connector.
                            subscriptionRef.get().cancel();
                        }
                    });
            }

            return nativeResponse.rxEnd().doOnComplete(() -> discardUnconsumedBody(ctx, unconsumedBody));
        });
    }

    /**
     * Handles a failure of the response body itself (not of its writing), before Vert.x sees it: Vert.x would end the
     * response, framing the truncated body as complete, and a reset is refused once the response is ended. When the
     * body has started, the client response is reset (HTTP/1.x: connection closed, HTTP/2: stream reset); otherwise
     * the client gets an error response instead of the status and headers prepared for the body. A client already gone
     * is recorded as a client abort.
     */
    private Flowable<Buffer> onBodyFailure(
        final HttpBaseExecutionContext ctx,
        final Throwable throwable,
        final CompletableSubject bodyReset
    ) {
        bodyFailed = true;
        final ExecutionFailure interruption = throwable instanceof InterruptionFailureException interruptionFailure
            ? interruptionFailure.getExecutionFailure()
            : null;

        if (nativeResponse.closed()) {
            // The client is gone, which is likely what broke a body it was itself feeding: a client abort.
            ClientCloseClassifier.decorate(ctx, throwable);
            ctx.withLogger(log).debug("Client has closed the connection while the response body failed: {}", throwable.getMessage());
            return Flowable.never();
        }

        // A chunk handed to Vert.x may still be queued while the head is not written yet: it must not go out under an error status.
        if (bodyStarted || nativeResponse.headWritten()) {
            ResponseFailureRecorder.record(
                ctx,
                Objects.requireNonNullElseGet(interruption, () -> bodyFailure(throwable, HEAD_SENT_MESSAGE))
            );
            ctx.withLogger(log).error("The response body failed after the response started, resetting the client response", throwable);
            // Before the reset: resetting an HTTP/2 stream disposes the exchange at once (response close handler), which
            // would skip what runs once the response is over, such as the policies' actions on terminate.
            bodyReset.onComplete();
            nativeResponse.reset(Http2Error.INTERNAL_ERROR.code());
            // Vert.x must not end a reset response: on HTTP/1.x its last chunk could still reach a slow client before the
            // close and frame the body as complete, and on Vert.x 5.0 ending a reset HTTP/2 stream throws.
            return Flowable.never();
        }

        final ExecutionFailure failure = Objects.requireNonNullElseGet(interruption, () -> bodyFailure(throwable, HEAD_NOT_SENT_MESSAGE));
        ResponseFailureRecorder.record(ctx, failure);
        final HttpResponseStatus httpStatus = HttpResponseStatus.valueOf(failure.statusCode());
        if (interruption != null) {
            ctx
                .withLogger(log)
                .debug("The response body was interrupted before the response head was sent, answering {}", httpStatus.code());
        } else {
            ctx
                .withLogger(log)
                .error("The response body failed before the response head was sent, answering {}", httpStatus.code(), throwable);
        }

        // Only the gateway's own message reaches the client, never the cause of an unexpected failure.
        final String message = interruption != null && interruption.message() != null ? interruption.message() : httpStatus.reasonPhrase();
        final Buffer payload = new JsonObject().put("message", message).put("http_status_code", httpStatus.code()).toBuffer();
        status(httpStatus.code());
        nativeResponse.setStatusMessage(httpStatus.reasonPhrase());
        headers.remove(HttpHeaders.CONTENT_ENCODING);
        headers.set(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON);
        // send() made the response chunked unless the body announced a length; keep whichever framing it chose.
        if (!headers.contains(HttpHeaders.TRANSFER_ENCODING)) {
            headers.set(HttpHeaders.CONTENT_LENGTH, Integer.toString(payload.length()));
        }
        countResponseBytes(ctx, payload);
        return Flowable.just(payload);
    }

    private static void countResponseBytes(final HttpBaseExecutionContext ctx, final Buffer buffer) {
        ctx.metrics().setResponseContentLength(ctx.metrics().getResponseContentLength() + buffer.length());
    }

    private static ExecutionFailure bodyFailure(final Throwable throwable, final String message) {
        return new ExecutionFailure(HttpResponseStatus.INTERNAL_SERVER_ERROR.code())
            .key(RESPONSE_BODY_FAILURE_KEY)
            .message(message)
            .cause(throwable);
    }

    @Override
    public void messages(final Flowable<Message> messages) {
        super.messages(messages);

        // If message flow is set up, make sure any access to chunk buffers will not be
        // possible anymore and returns empty.
        chunks(Flowable.empty());
    }

    protected void prepareHeaders() {
        if (!nativeResponse.headWritten()) {
            if (HttpVersion.HTTP_2 == vertxHttpServerRequest.version()) {
                if (
                    headers.contains(io.vertx.core.http.HttpHeaders.CONNECTION) &&
                    headers.getAll(io.vertx.core.http.HttpHeaders.CONNECTION).contains(HttpHeadersValues.CONNECTION_GO_AWAY)
                ) {
                    // 'Connection: goAway' is a special header indicating the native connection
                    // should be shutdown because of the node itself will shutdown.
                    vertxHttpServerRequest.nativeRequest.connection().shutdown();
                }

                // As per https://tools.ietf.org/html/rfc7540#section-8.1.2.2
                // connection-specific header fields must be removed from response headers
                headers
                    .remove(io.vertx.core.http.HttpHeaders.CONNECTION)
                    .remove(io.vertx.core.http.HttpHeaders.KEEP_ALIVE)
                    .remove(io.vertx.core.http.HttpHeaders.TRANSFER_ENCODING);
            }

            if (headers.contains(HttpHeaders.CONTENT_LENGTH)) {
                headers.remove(HttpHeaders.TRANSFER_ENCODING);
            }
        }
    }

    private void discardUnconsumedBody(final HttpBaseExecutionContext ctx, final UnconsumedBody unconsumedBody) {
        if (unconsumedBody != UnconsumedBody.NONE) {
            ctx.withLogger(log).debug("Response sent before the request body was read, discarding it ({})", unconsumedBody);
            vertxHttpServerRequest.discardUnconsumedBody(unconsumedBody == UnconsumedBody.DISCARD_THEN_CLOSE);
        }
    }

    @Override
    public boolean isStreaming() {
        if (isStreaming == null) {
            isStreaming = RequestUtils.isStreaming(this.vertxHttpServerRequest, this);
        }
        return isStreaming;
    }
}
