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

import static io.gravitee.gateway.reactive.core.tracing.LiveSessionBodies.ATTR_INTERNAL_LIVE_SESSION_BODIES;
import static io.gravitee.gateway.reactive.core.tracing.LiveSessionBodyCaptureSettings.ATTR_INTERNAL_LIVE_SESSION_BODY_CAPTURE;

import io.gravitee.common.http.HttpMethod;
import io.gravitee.gateway.api.buffer.Buffer;
import io.gravitee.gateway.api.http.HttpHeaderNames;
import io.gravitee.gateway.api.http.HttpHeaders;
import io.gravitee.gateway.reactive.api.ExecutionPhase;
import io.gravitee.gateway.reactive.api.context.http.HttpExecutionContext;
import io.gravitee.gateway.reactive.core.context.BufferedBodyReader;
import io.gravitee.node.api.opentelemetry.Span;
import io.gravitee.node.opentelemetry.tracer.span.OpenTelemetrySpan;
import io.reactivex.rxjava3.core.Maybe;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import lombok.CustomLog;
import org.jspecify.annotations.Nullable;

/**
 * Adds the id of the request or response body to the verbose policy and endpoint events of a request captured by a live
 * session, and follows the body to send it in its own log, see {@link LiveSessionBodySender}.
 * <p>
 * It never waits for a body nor buffers it: it listens to the chunks while they flow to their reader, so a streamed body
 * stays streamed and the rest of the execution sees no difference. A body that did not change since the previous event
 * keeps its id, and is sent once.
 * <p>
 * What is known when the event is written stays on the event, without a log: a binary body, and the cases where no body is
 * followed.
 */
@CustomLog
public class LiveSessionBodyCapture {

    /** The names the redaction rules on the bodies are written for. */
    public static final String ATTR_HTTP_REQUEST_BODY = "http.request.body";
    public static final String ATTR_HTTP_RESPONSE_BODY = "http.response.body";
    public static final String ATTR_HTTP_REQUEST_BODY_ID = "http.request.body.id";
    public static final String ATTR_HTTP_RESPONSE_BODY_ID = "http.response.body.id";
    /**
     * The {@code Content-Length} of a body not captured: announced, never measured, as the body may stop short of it.
     */
    public static final String ATTR_HTTP_BODY_SIZE_DECLARED = "http.body.size_declared";
    public static final String ATTR_HTTP_BODY_BINARY = "http.body.binary";
    public static final String ATTR_HTTP_BODY_NOT_CAPTURED = "http.body.not_captured";
    /**
     * Why no body is followed: {@code memory_pressure}, {@code unsupported} or {@code no_logs_endpoint}. The log of a body
     * tells why a followed one was given up.
     */
    public static final String ATTR_HTTP_BODY_NOT_CAPTURED_REASON = "http.body.not_captured_reason";
    private static final String MEMORY_PRESSURE = "memory_pressure";
    private static final String UNSUPPORTED = "unsupported";
    private static final String NO_LOGS_ENDPOINT = "no_logs_endpoint";
    private static final String CHARSET_PARAMETER = "charset=";
    private static final String TRUE = "true";
    private static final String IDENTITY = "identity";

    /**
     * @param span the span of the event, which the log of a body seen for the first time is linked to
     */
    public void capture(
        final HttpExecutionContext ctx,
        final ExecutionPhase executionPhase,
        final Span span,
        final Map<String, Object> eventAttributes
    ) {
        Object captureAttribute = ctx.getInternalAttribute(ATTR_INTERNAL_LIVE_SESSION_BODY_CAPTURE);
        if (!(captureAttribute instanceof LiveSessionBodyCaptureSettings settings)) {
            return;
        }
        Side side = side(ctx, executionPhase);
        // The events of a span that is not sampled are never exported: its bodies would be logs nothing refers to
        if (side == null || !isSampled(span)) {
            return;
        }
        try {
            capture(ctx, side, settings, span, eventAttributes);
        } catch (RuntimeException e) {
            // Not the exception itself, as its message could hold a part of the body
            ctx
                .withLogger(log)
                .debug("Unable to capture the {} body for the live session: {}", side.side().label(), e.getClass().getName());
        }
    }

    private static boolean isSampled(final Span span) {
        return span instanceof OpenTelemetrySpan<?> openTelemetrySpan && openTelemetrySpan.span().getSpanContext().isSampled();
    }

    private static @Nullable Side side(final HttpExecutionContext ctx, final ExecutionPhase executionPhase) {
        if (executionPhase == ExecutionPhase.REQUEST && ctx.request() != null && ctx.request().headers() != null) {
            return new Side(
                LiveSessionBodyLog.Side.REQUEST,
                ATTR_HTTP_REQUEST_BODY_ID,
                ctx.request().headers(),
                BufferedBodyReader.forRequest(ctx.request())
            );
        }
        if (executionPhase == ExecutionPhase.RESPONSE && ctx.response() != null && ctx.response().headers() != null) {
            return new Side(
                LiveSessionBodyLog.Side.RESPONSE,
                ATTR_HTTP_RESPONSE_BODY_ID,
                ctx.response().headers(),
                BufferedBodyReader.forResponse(ctx.response())
            );
        }
        return null;
    }

    private static void capture(
        final HttpExecutionContext ctx,
        final Side side,
        final LiveSessionBodyCaptureSettings settings,
        final Span span,
        final Map<String, Object> eventAttributes
    ) {
        LiveSessionBodies bodies = ctx.getInternalAttribute(ATTR_INTERNAL_LIVE_SESSION_BODIES);
        if (side.side() == LiveSessionBodyLog.Side.RESPONSE && isResponseWithoutBody(ctx)) {
            forget(bodies, side);
            return;
        }
        BufferedBodyReader reader = side.reader();
        Long declaredSize = parseContentLength(side.headers().get(HttpHeaderNames.CONTENT_LENGTH));
        if (reader == null) {
            notCaptured(UNSUPPORTED, declaredSize, eventAttributes);
            return;
        }
        String sameBodyId = bodies == null ? null : bodies.idOf(side.side(), reader.version());
        if (sameBodyId != null) {
            eventAttributes.put(side.idAttribute(), sameBodyId);
            return;
        }
        Maybe<Buffer> cachedBody = reader.cachedBody();
        Buffer content = cachedBody == null ? null : cachedBody.blockingGet();
        if (cachedBody == null ? hasNoBody(side, declaredSize) : content == null || content.length() == 0) {
            forget(bodies, side);
            return;
        }
        String contentType = side.headers().get(HttpHeaderNames.CONTENT_TYPE);
        LiveSessionBodyCaptureSettings.Destination destination = settings.destination();
        if (!settings.loggableContentType().isContentTypeLoggable(contentType, ctx) || isEncoded(side.headers())) {
            forget(bodies, side);
            eventAttributes.put(ATTR_HTTP_BODY_BINARY, TRUE);
        } else if (destination == null) {
            notCaptured(NO_LOGS_ENDPOINT, declaredSize, eventAttributes);
        } else if (settings.memoryPressureGuardActive().getAsBoolean()) {
            // Like payload logging, no body is held while the node is short of memory.
            forget(bodies, side);
            notCaptured(MEMORY_PRESSURE, declaredSize, eventAttributes);
        } else {
            if (bodies == null) {
                bodies = newBodies(destination, span);
                ctx.putInternalAttribute(ATTR_INTERNAL_LIVE_SESSION_BODIES, bodies);
            }
            String id = content == null ? null : bodies.idOf(side.side(), reader.version(), content);
            if (id == null) {
                id = ctx.request().id() + "." + side.side().label() + "." + reader.version();
                var log = new LiveSessionBodyLog(
                    destination.origin(),
                    id,
                    side.side(),
                    span.traceId(),
                    span.spanId(),
                    charsetOf(contentType),
                    declaredSize
                );
                if (content == null) {
                    reader.observeChunks(bodies.follow(log, reader.version()));
                } else {
                    bodies.take(log, reader.version(), content);
                }
            }
            eventAttributes.put(side.idAttribute(), id);
        }
    }

    private static LiveSessionBodies newBodies(final LiveSessionBodyCaptureSettings.Destination destination, final Span span) {
        var selection = destination.selection();
        var bodies = new LiveSessionBodies(destination.sender(), selection != null, destination.sessionEnded()::get);
        if (selection != null && !selection.await(span.spanId(), bodies)) {
            bodies.drop();
        }
        return bodies;
    }

    private static void forget(final @Nullable LiveSessionBodies bodies, final Side side) {
        if (bodies != null) {
            bodies.forget(side.side());
        }
    }

    private static void notCaptured(final String reason, final @Nullable Long declaredSize, final Map<String, Object> eventAttributes) {
        eventAttributes.put(ATTR_HTTP_BODY_NOT_CAPTURED, TRUE);
        eventAttributes.put(ATTR_HTTP_BODY_NOT_CAPTURED_REASON, reason);
        if (declaredSize != null) {
            eventAttributes.put(ATTR_HTTP_BODY_SIZE_DECLARED, declaredSize);
        }
    }

    private static boolean hasNoBody(final Side side, final @Nullable Long declaredSize) {
        if (!side.reader().hasChunks() || (declaredSize != null && declaredSize == 0)) {
            return true;
        }
        return (
            side.side() == LiveSessionBodyLog.Side.REQUEST &&
            !side.headers().contains(HttpHeaderNames.CONTENT_LENGTH) &&
            !side.headers().contains(HttpHeaderNames.TRANSFER_ENCODING)
        );
    }

    /**
     * These responses never carry a body (RFC 9110, section 6.4.1), with or without {@code Content-Length}.
     */
    private static boolean isResponseWithoutBody(final HttpExecutionContext ctx) {
        int status = ctx.response().status();
        return (
            (status >= 100 && status < 200) ||
            status == 204 ||
            status == 304 ||
            (ctx.request() != null && ctx.request().method() == HttpMethod.HEAD)
        );
    }

    /**
     * A body still compressed by the client or the backend can only be decoded into garbage.
     */
    private static boolean isEncoded(final HttpHeaders headers) {
        String contentEncoding = headers.get(HttpHeaderNames.CONTENT_ENCODING);
        return contentEncoding != null && !contentEncoding.isBlank() && !IDENTITY.equalsIgnoreCase(contentEncoding.trim());
    }

    private static @Nullable Long parseContentLength(final @Nullable String contentLength) {
        if (contentLength == null) {
            return null;
        }
        try {
            long length = Long.parseLong(contentLength.trim());
            return length < 0 ? null : length;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static Charset charsetOf(final @Nullable String contentType) {
        if (contentType != null) {
            for (String parameter : contentType.split(";")) {
                String trimmed = parameter.trim();
                if (trimmed.regionMatches(true, 0, CHARSET_PARAMETER, 0, CHARSET_PARAMETER.length())) {
                    String name = trimmed.substring(CHARSET_PARAMETER.length()).trim().replace("\"", "");
                    try {
                        return Charset.forName(name);
                    } catch (IllegalArgumentException e) {
                        // The charset comes from the client or the backend (e.g. MySQL's utf8mb4): read the body as UTF-8.
                        return StandardCharsets.UTF_8;
                    }
                }
            }
        }
        return StandardCharsets.UTF_8;
    }

    private record Side(LiveSessionBodyLog.Side side, String idAttribute, HttpHeaders headers, @Nullable BufferedBodyReader reader) {}
}
