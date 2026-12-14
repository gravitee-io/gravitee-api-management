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

import static io.gravitee.gateway.reactive.core.tracing.LiveSessionBodyCaptureSettings.ATTR_INTERNAL_LIVE_SESSION_BODY_CAPTURE;

import com.google.common.hash.HashFunction;
import com.google.common.hash.Hashing;
import io.gravitee.common.http.HttpMethod;
import io.gravitee.gateway.api.buffer.Buffer;
import io.gravitee.gateway.api.http.HttpHeaderNames;
import io.gravitee.gateway.api.http.HttpHeaders;
import io.gravitee.gateway.reactive.api.ExecutionPhase;
import io.gravitee.gateway.reactive.api.context.http.HttpExecutionContext;
import io.gravitee.gateway.reactive.core.context.BufferedBodyReader;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.ByteBufUtil;
import io.reactivex.rxjava3.core.Completable;
import io.reactivex.rxjava3.core.Flowable;
import io.reactivex.rxjava3.core.Maybe;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.Charset;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.function.Consumer;
import lombok.CustomLog;
import org.jspecify.annotations.Nullable;

/**
 * Adds the request or response body to the verbose policy and endpoint events of a request captured by a live session.
 * <p>
 * It only buffers a body whose size is known and within the max size, never a binary one, and it never changes what
 * the rest of the execution sees: the buffer interceptors (e.g. the endpoint request log) stay in place, and an error
 * of the body flow is handed back to the next reader of the body, so the request fails as it would without a session.
 * <p>
 * It reserves the body it buffers and its text in the {@link LiveSessionBodyBudget} before allocating them, and records
 * them in the request, which gives them back through {@link #release(HttpExecutionContext)} when it ends. The short-lived
 * copies made to fingerprint and decode a body are not reserved.
 */
@CustomLog
public class LiveSessionBodyCapture {

    public static final String ATTR_HTTP_REQUEST_BODY = "http.request.body";
    public static final String ATTR_HTTP_RESPONSE_BODY = "http.response.body";
    public static final String ATTR_HTTP_REQUEST_BODY_SIZE = "http.request.body.size";
    public static final String ATTR_HTTP_RESPONSE_BODY_SIZE = "http.response.body.size";
    /**
     * The {@code Content-Length} of a body not captured: announced, never measured, as the body may stop short of it.
     */
    public static final String ATTR_HTTP_BODY_SIZE_DECLARED = "http.body.size_declared";
    public static final String ATTR_HTTP_BODY_TRUNCATED = "http.body.truncated";
    public static final String ATTR_HTTP_BODY_UNCHANGED = "http.body.unchanged";
    public static final String ATTR_HTTP_BODY_BINARY = "http.body.binary";
    public static final String ATTR_HTTP_BODY_NOT_CAPTURED = "http.body.not_captured";
    /**
     * Why a body was not captured: {@code budget}, {@code max_size}, {@code memory_pressure}, {@code size_unknown} or
     * {@code unsupported}.
     */
    public static final String ATTR_HTTP_BODY_NOT_CAPTURED_REASON = "http.body.not_captured_reason";
    /**
     * The bytes, as a {@link Long}, a request reserved in the {@link LiveSessionBodyBudget}, until it ends.
     */
    public static final String ATTR_INTERNAL_LIVE_SESSION_BODY_RESERVATION = "live-session.body.reservation";
    private static final Mark BINARY = new Mark(ATTR_HTTP_BODY_BINARY, null);
    private static final Mark NOT_CAPTURED_BUDGET = notCaptured("budget");
    private static final Mark NOT_CAPTURED_MAX_SIZE = notCaptured("max_size");
    private static final Mark NOT_CAPTURED_MEMORY_PRESSURE = notCaptured("memory_pressure");
    private static final Mark NOT_CAPTURED_SIZE_UNKNOWN = notCaptured("size_unknown");
    private static final Mark NOT_CAPTURED_UNSUPPORTED = notCaptured("unsupported");
    private static final String ATTR_INTERNAL_LAST_CAPTURED_BODY_PREFIX = "live-session.body.last-captured.";
    private static final String CHARSET_PARAMETER = "charset=";
    private static final String TRUE = "true";
    private static final String IDENTITY = "identity";

    public Completable capture(
        final HttpExecutionContext ctx,
        final ExecutionPhase executionPhase,
        final Map<String, Object> eventAttributes
    ) {
        Object captureAttribute = ctx.getInternalAttribute(ATTR_INTERNAL_LIVE_SESSION_BODY_CAPTURE);
        if (!(captureAttribute instanceof LiveSessionBodyCaptureSettings settings)) {
            return Completable.complete();
        }
        Side side = side(ctx, executionPhase);
        if (side == null) {
            return Completable.complete();
        }
        return capture(ctx, side, settings, eventAttributes);
    }

    /**
     * Gives back to the budget every byte the request reserved. Safe to call more than once.
     */
    public static void release(final HttpExecutionContext ctx) {
        Long reservation = ctx.getInternalAttribute(ATTR_INTERNAL_LIVE_SESSION_BODY_RESERVATION);
        if (reservation == null) {
            return;
        }
        ctx.removeInternalAttribute(ATTR_INTERNAL_LIVE_SESSION_BODY_RESERVATION);
        if (ctx.getInternalAttribute(ATTR_INTERNAL_LIVE_SESSION_BODY_CAPTURE) instanceof LiveSessionBodyCaptureSettings settings) {
            settings.budget().release(reservation);
        }
    }

    private @Nullable Side side(final HttpExecutionContext ctx, final ExecutionPhase executionPhase) {
        if (executionPhase == ExecutionPhase.REQUEST && ctx.request() != null && ctx.request().headers() != null) {
            return new Side(
                true,
                ATTR_HTTP_REQUEST_BODY,
                ATTR_HTTP_REQUEST_BODY_SIZE,
                ATTR_INTERNAL_LAST_CAPTURED_BODY_PREFIX + executionPhase.name(),
                ctx.request().headers(),
                BufferedBodyReader.forRequest(ctx.request()),
                ctx.request()::chunks
            );
        }
        if (executionPhase == ExecutionPhase.RESPONSE && ctx.response() != null && ctx.response().headers() != null) {
            return new Side(
                false,
                ATTR_HTTP_RESPONSE_BODY,
                ATTR_HTTP_RESPONSE_BODY_SIZE,
                ATTR_INTERNAL_LAST_CAPTURED_BODY_PREFIX + executionPhase.name(),
                ctx.response().headers(),
                BufferedBodyReader.forResponse(ctx.response()),
                ctx.response()::chunks
            );
        }
        return null;
    }

    private Completable capture(
        final HttpExecutionContext ctx,
        final Side side,
        final LiveSessionBodyCaptureSettings settings,
        final Map<String, Object> eventAttributes
    ) {
        if (!side.request() && isResponseWithoutBody(ctx)) {
            return forget(ctx, side);
        }
        if (side.reader() == null) {
            return mark(ctx, side, NOT_CAPTURED_UNSUPPORTED, eventAttributes);
        }
        String contentType = side.headers().get(HttpHeaderNames.CONTENT_TYPE);
        boolean binary = !settings.loggableContentType().isContentTypeLoggable(contentType, ctx) || isEncoded(side.headers());
        // Like payload logging, no body is held while the node is short of memory.
        boolean guarded = settings.memoryPressureGuardActive().getAsBoolean();
        int maxSize = settings.maxSize();

        Maybe<Buffer> cachedBody = side.reader().cachedBody();
        if (cachedBody != null) {
            return read(ctx, side, cachedBody, contentType, cachedBodyMark(binary, guarded), settings, false, eventAttributes);
        }

        String contentLength = side.headers().get(HttpHeaderNames.CONTENT_LENGTH);
        if (contentLength == null && side.request() && !side.headers().contains(HttpHeaderNames.TRANSFER_ENCODING)) {
            return forget(ctx, side);
        }
        Long length = parseContentLength(contentLength);
        if (length != null && length == 0) {
            return forget(ctx, side);
        }
        if (binary) {
            return mark(ctx, side, BINARY, eventAttributes);
        }
        if (guarded) {
            return notCaptured(ctx, side, NOT_CAPTURED_MEMORY_PRESSURE, length, eventAttributes);
        }
        if (length == null) {
            return mark(ctx, side, NOT_CAPTURED_SIZE_UNKNOWN, eventAttributes);
        }
        if (length > maxSize) {
            return notCaptured(ctx, side, NOT_CAPTURED_MAX_SIZE, length, eventAttributes);
        }
        // One reservation for the body read and its text: a body read then refused its text would be held for nothing.
        if (!reserve(ctx, settings.budget(), length + Math.min(length, maxSize))) {
            return notCaptured(ctx, side, NOT_CAPTURED_BUDGET, length, eventAttributes);
        }
        return read(ctx, side, side.reader().bodyIgnoringInterceptors(), contentType, null, settings, true, eventAttributes);
    }

    private static @Nullable Mark cachedBodyMark(final boolean binary, final boolean guarded) {
        if (binary) {
            return BINARY;
        }
        return guarded ? NOT_CAPTURED_MEMORY_PRESSURE : null;
    }

    private static boolean reserve(final HttpExecutionContext ctx, final LiveSessionBodyBudget budget, final long bytes) {
        if (!budget.tryReserve(bytes)) {
            return false;
        }
        Long reservation = ctx.getInternalAttribute(ATTR_INTERNAL_LIVE_SESSION_BODY_RESERVATION);
        ctx.putInternalAttribute(ATTR_INTERNAL_LIVE_SESSION_BODY_RESERVATION, reservation == null ? bytes : reservation + bytes);
        return true;
    }

    private Completable read(
        final HttpExecutionContext ctx,
        final Side side,
        final Maybe<Buffer> body,
        final @Nullable String contentType,
        final @Nullable Mark mark,
        final LiveSessionBodyCaptureSettings settings,
        final boolean textReserved,
        final Map<String, Object> eventAttributes
    ) {
        return body
            .onErrorResumeNext(throwable -> {
                // A hook error is swallowed by the hook pipeline: the next reader of the body must get it instead.
                side.chunks().accept(Flowable.error(throwable));
                return Maybe.empty();
            })
            .doOnSuccess(buffer -> {
                if (buffer.length() == 0) {
                    forgetLastCapturedBody(ctx, side);
                } else if (mark != null) {
                    markNow(ctx, side, mark, eventAttributes);
                } else {
                    addBody(ctx, side, buffer, contentType, settings, textReserved, eventAttributes);
                }
            })
            .doOnComplete(() -> forgetLastCapturedBody(ctx, side))
            .ignoreElement();
    }

    private void addBody(
        final HttpExecutionContext ctx,
        final Side side,
        final Buffer buffer,
        final @Nullable String contentType,
        final LiveSessionBodyCaptureSettings settings,
        final boolean textReserved,
        final Map<String, Object> eventAttributes
    ) {
        try {
            int maxSize = settings.maxSize();
            ByteBuf bytes = buffer.getNativeBuffer();
            BodyFingerprint fingerprint = BodyFingerprint.of(bytes);
            if (fingerprint.equals(ctx.getInternalAttribute(side.lastCapturedBodyKey()))) {
                eventAttributes.put(ATTR_HTTP_BODY_UNCHANGED, TRUE);
                return;
            }
            if (!textReserved && !reserve(ctx, settings.budget(), Math.min(bytes.readableBytes(), maxSize))) {
                putDeclaredSize(parseContentLength(side.headers().get(HttpHeaderNames.CONTENT_LENGTH)), eventAttributes);
                markNow(ctx, side, NOT_CAPTURED_BUDGET, eventAttributes);
                return;
            }
            boolean cut = bytes.readableBytes() > maxSize;
            String decoded = decode(bytes, Math.min(bytes.readableBytes(), maxSize), charsetOf(contentType), cut);
            String text = decoded.substring(0, utf8PrefixLength(decoded, maxSize));
            boolean truncated = cut || text.length() < decoded.length();

            ctx.putInternalAttribute(side.lastCapturedBodyKey(), fingerprint);
            eventAttributes.put(side.bodyAttribute(), text);
            if (truncated) {
                eventAttributes.put(ATTR_HTTP_BODY_TRUNCATED, TRUE);
                eventAttributes.put(side.sizeAttribute(), (long) bytes.readableBytes());
            }
        } catch (RuntimeException e) {
            forgetLastCapturedBody(ctx, side);
            ctx.withLogger(log).debug("Unable to capture the {} for the live session", side.bodyAttribute(), e);
        }
    }

    private static Completable mark(
        final HttpExecutionContext ctx,
        final Side side,
        final Mark mark,
        final Map<String, Object> eventAttributes
    ) {
        markNow(ctx, side, mark, eventAttributes);
        return Completable.complete();
    }

    private static Completable notCaptured(
        final HttpExecutionContext ctx,
        final Side side,
        final Mark mark,
        final @Nullable Long declaredSize,
        final Map<String, Object> eventAttributes
    ) {
        putDeclaredSize(declaredSize, eventAttributes);
        return mark(ctx, side, mark, eventAttributes);
    }

    private static void putDeclaredSize(final @Nullable Long declaredSize, final Map<String, Object> eventAttributes) {
        if (declaredSize != null) {
            eventAttributes.put(ATTR_HTTP_BODY_SIZE_DECLARED, declaredSize);
        }
    }

    private static void markNow(
        final HttpExecutionContext ctx,
        final Side side,
        final Mark mark,
        final Map<String, Object> eventAttributes
    ) {
        eventAttributes.put(mark.attribute(), TRUE);
        if (mark.reason() != null) {
            eventAttributes.put(ATTR_HTTP_BODY_NOT_CAPTURED_REASON, mark.reason());
        }
        forgetLastCapturedBody(ctx, side);
    }

    private static Mark notCaptured(final String reason) {
        return new Mark(ATTR_HTTP_BODY_NOT_CAPTURED, reason);
    }

    private static Completable forget(final HttpExecutionContext ctx, final Side side) {
        forgetLastCapturedBody(ctx, side);
        return Completable.complete();
    }

    private static void forgetLastCapturedBody(final HttpExecutionContext ctx, final Side side) {
        ctx.removeInternalAttribute(side.lastCapturedBodyKey());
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

    /**
     * The max size bounds the exported text, which is UTF-8: a body decoded from another charset, or with replacement
     * characters, can take up to three times its size once encoded in UTF-8.
     */
    private static int utf8PrefixLength(final String text, final int maxBytes) {
        int bytes = 0;
        int index = 0;
        while (index < text.length()) {
            int codePoint = text.codePointAt(index);
            bytes += codePoint < 0x80 ? 1 : codePoint < 0x800 ? 2 : codePoint < 0x10000 ? 3 : 4;
            if (bytes > maxBytes) {
                return index;
            }
            index += Character.charCount(codePoint);
        }
        return index;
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

    /**
     * Decodes the first {@code length} bytes. When the body was cut, the bytes of a trailing character left incomplete
     * by the cut are dropped instead of being decoded as a replacement character.
     */
    private static String decode(final ByteBuf bytes, final int length, final Charset charset, final boolean truncated) {
        CharsetDecoder decoder = charset
            .newDecoder()
            .onMalformedInput(CodingErrorAction.REPLACE)
            .onUnmappableCharacter(CodingErrorAction.REPLACE);
        ByteBuffer input = bytes.nioBuffer(bytes.readerIndex(), length);
        CharBuffer output = CharBuffer.allocate((int) Math.ceil(length * (double) decoder.maxCharsPerByte()) + 1);
        decoder.decode(input, output, !truncated);
        if (!truncated) {
            decoder.flush(output);
        }
        return output.flip().toString();
    }

    /**
     * Identifies the content of a body without holding it: a policy may change the captured buffer in place, and a copy
     * would double the memory of every captured body in flight.
     * <p>
     * FarmHash fingerprint64 hashes 1 MB in about 50 µs, close to a byte comparison, while murmur3_128 and SHA-256
     * take 5 to 8 times longer; this runs on the event loop at every {@code pre} and {@code post} of a captured
     * request. Its 64 bits make an accidental collision negligible, unlike a 32-bit hash such as {@code hashCode} or
     * CRC32C. It is not cryptographic: a crafted collision would only show a changed body as unchanged in the session.
     */
    private record BodyFingerprint(int length, long hash) {
        private static final HashFunction HASH_FUNCTION = Hashing.farmHashFingerprint64();

        static BodyFingerprint of(final ByteBuf bytes) {
            int length = bytes.readableBytes();
            long hash = bytes.hasArray()
                ? HASH_FUNCTION.hashBytes(bytes.array(), bytes.arrayOffset() + bytes.readerIndex(), length).asLong()
                : HASH_FUNCTION.hashBytes(ByteBufUtil.getBytes(bytes)).asLong();
            return new BodyFingerprint(length, hash);
        }
    }

    private record Mark(String attribute, @Nullable String reason) {}

    private record Side(
        boolean request,
        String bodyAttribute,
        String sizeAttribute,
        String lastCapturedBodyKey,
        HttpHeaders headers,
        @Nullable BufferedBodyReader reader,
        Consumer<Flowable<Buffer>> chunks
    ) {}
}
