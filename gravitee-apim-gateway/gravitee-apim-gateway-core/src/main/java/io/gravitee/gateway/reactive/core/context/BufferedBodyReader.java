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
package io.gravitee.gateway.reactive.core.context;

import io.gravitee.gateway.api.buffer.Buffer;
import io.gravitee.gateway.reactive.api.context.http.HttpRequest;
import io.gravitee.gateway.reactive.api.context.http.HttpResponse;
import io.gravitee.gateway.reactive.core.BufferFlow;
import io.reactivex.rxjava3.core.FlowableTransformer;
import io.reactivex.rxjava3.core.Maybe;
import org.jspecify.annotations.Nullable;

/**
 * Reads the body of a request or a response for an observer, without changing what the rest of the execution sees:
 * it neither resets the buffered body nor triggers the buffer interceptors (e.g. the endpoint request log), which must
 * only fire when the body actually flows to its destination.
 * <p>
 * Lives in the {@code context} package to access the protected {@code lazyBufferFlow()} of {@link AbstractRequest} and
 * {@link AbstractResponse}.
 *
 * @see BufferFlow#bodyIgnoringInterceptors()
 */
public final class BufferedBodyReader {

    private final BufferFlow bufferFlow;

    private BufferedBodyReader(final BufferFlow bufferFlow) {
        this.bufferFlow = bufferFlow;
    }

    /**
     * @return a reader of the request body, or {@code null} when the request does not rely on a {@link BufferFlow}.
     */
    public static @Nullable BufferedBodyReader forRequest(final HttpRequest request) {
        return request instanceof AbstractRequest abstractRequest ? new BufferedBodyReader(abstractRequest.lazyBufferFlow()) : null;
    }

    /**
     * @return a reader of the response body, or {@code null} when the response does not rely on a {@link BufferFlow}.
     */
    public static @Nullable BufferedBodyReader forResponse(final HttpResponse response) {
        return response instanceof AbstractResponse abstractResponse ? new BufferedBodyReader(abstractResponse.lazyBufferFlow()) : null;
    }

    /**
     * @return {@code null} when the body is not buffered, {@link Maybe#empty()} when an empty body is buffered, the
     * buffered body otherwise. Never resets the buffered body.
     */
    public @Nullable Maybe<Buffer> cachedBody() {
        return bufferFlow.cachedBody();
    }

    public boolean hasChunks() {
        return bufferFlow.hasChunks();
    }

    /**
     * @see BufferFlow#version()
     */
    public int version() {
        return bufferFlow.version();
    }

    /**
     * @see BufferFlow#observeChunks(FlowableTransformer)
     */
    public void observeChunks(final FlowableTransformer<Buffer, Buffer> observer) {
        bufferFlow.observeChunks(observer);
    }

    /**
     * Buffers and caches the body without applying the buffer interceptors, which stay registered for the next access.
     */
    public Maybe<Buffer> bodyIgnoringInterceptors() {
        return bufferFlow.bodyIgnoringInterceptors();
    }
}
