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
package io.gravitee.gateway.reactive.core;

import io.gravitee.gateway.api.buffer.Buffer;
import io.gravitee.gateway.reactive.core.context.OnBuffersInterceptor;
import io.reactivex.rxjava3.core.Completable;
import io.reactivex.rxjava3.core.Flowable;
import io.reactivex.rxjava3.core.FlowableTransformer;
import io.reactivex.rxjava3.core.Maybe;
import io.reactivex.rxjava3.core.MaybeTransformer;
import io.reactivex.rxjava3.core.Single;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.jspecify.annotations.Nullable;

/**
 * @author Guillaume LAMIRAND (guillaume.lamirand at graviteesource.com)
 * @author GraviteeSource Team
 */
public class BufferFlow implements OnBuffersInterceptor {

    private List<FlowableTransformer<Buffer, Buffer>> bufferInterceptors;
    private List<Consumer<Buffer>> bodyChangeListeners;

    private final Supplier<Boolean> isStreaming;
    private Flowable<Buffer> chunks;
    private Maybe<Buffer> cachedBuffer;
    private int version;

    public BufferFlow(final Supplier<Boolean> isStreaming) {
        this.isStreaming = isStreaming;
    }

    public BufferFlow(final Flowable<Buffer> chunks, final Supplier<Boolean> isStreaming) {
        this.chunks = chunks;
        this.isStreaming = isStreaming;
    }

    public Maybe<Buffer> body() {
        if (Boolean.FALSE.equals(isStreaming.get())) {
            this.chunks = chunksFromCache(() -> chunksOrEmpty().compose(chunksToCache()));
            applyBuffersInterceptors();
            return chunks.firstElement();
        } else {
            return Maybe.empty();
        }
    }

    public Single<Buffer> bodyOrEmpty() {
        return body().switchIfEmpty(
            Single.fromCallable(() -> {
                final Buffer emptyBuffer = Buffer.buffer();
                cachedBuffer = Maybe.empty();
                return emptyBuffer;
            })
        );
    }

    public Maybe<Buffer> bodyIgnoringInterceptors() {
        if (Boolean.FALSE.equals(isStreaming.get())) {
            this.chunks = chunksFromCache(() -> chunksOrEmpty().compose(chunksToCache()));
            return chunks.firstElement();
        }
        return Maybe.empty();
    }

    /**
     * Gives the body already buffered, without consuming it nor resetting the cache.
     *
     * @return {@code null} when the body is not buffered, {@link Maybe#empty()} when an empty body is buffered, the
     * buffered body otherwise.
     */
    public @Nullable Maybe<Buffer> cachedBody() {
        return cachedBuffer;
    }

    public void body(Buffer buffer) {
        if (Boolean.FALSE.equals(isStreaming.get())) {
            version++;
            cachedBuffer = Maybe.just(buffer);
            this.chunks = cachedBuffer.toFlowable();
            applyBuffersInterceptors();
            notifyBodyChangeListeners(buffer);
        }
    }

    public Completable onBody(MaybeTransformer<Buffer, Buffer> onBody) {
        if (Boolean.FALSE.equals(isStreaming.get())) {
            version++;
            this.chunks = bodyFromCache(this::reduceBody).compose(onBody).compose(bodyToCache()).toFlowable();
            applyBuffersInterceptors();
            return this.chunks.ignoreElements();
        } else {
            return Completable.complete();
        }
    }

    public Flowable<Buffer> chunks() {
        chunks = chunksFromCache(this::chunksOrEmpty);
        applyBuffersInterceptors();
        return chunks;
    }

    public void chunks(final Flowable<Buffer> chunks) {
        version++;
        cachedBuffer = null;
        this.chunks = chunks;
        applyBuffersInterceptors();
    }

    public Completable onChunks(final FlowableTransformer<Buffer, Buffer> onChunks) {
        version++;
        this.chunks = this.chunksFromCache(this::chunks).compose(onChunks).compose(chunksToCache());
        applyBuffersInterceptors();

        return this.chunks.ignoreElements();
    }

    public boolean hasChunks() {
        return chunks != null;
    }

    /**
     * Identifies the body between two changes. It changes with every call that may change the body, even one that gives
     * back the same content, and never when the body is only read.
     */
    public int version() {
        return version;
    }

    /**
     * Lets an observer see the current chunks when they flow to their next reader, without reading nor buffering them. The
     * buffer interceptors stay registered for the next access.
     * <p>
     * Only for a body that is not buffered yet, see {@link #cachedBody()}: the next reader takes a buffered one from the
     * cache, so the observer would see nothing.
     */
    public void observeChunks(final FlowableTransformer<Buffer, Buffer> observer) {
        if (chunks != null) {
            chunks = chunks.compose(observer);
        }
    }

    public void registerBodyChangeListener(Consumer<Buffer> listener) {
        if (bodyChangeListeners == null) {
            bodyChangeListeners = new ArrayList<>();
        }
        bodyChangeListeners.add(listener);
    }

    @Override
    public void registerBuffersInterceptor(FlowableTransformer<Buffer, Buffer> buffersInterceptor) {
        if (this.bufferInterceptors == null) {
            this.bufferInterceptors = new ArrayList<>();
        }
        this.bufferInterceptors.add(buffersInterceptor);
    }

    private Flowable<Buffer> chunksOrEmpty() {
        if (this.chunks == null) {
            return Flowable.empty();
        }

        return chunks;
    }

    private Maybe<Buffer> reduceBody() {
        return chunksOrEmpty().reduce(Buffer::appendBuffer);
    }

    private MaybeTransformer<Buffer, Buffer> bodyToCache() {
        return upstream ->
            upstream
                .doOnComplete(() -> cachedBuffer = Maybe.empty())
                .doOnError(t -> {
                    if (t.getMessage() != null) {
                        cachedBuffer = Maybe.just(Buffer.buffer(t.getMessage()));
                    } else {
                        cachedBuffer = Maybe.just(Buffer.buffer());
                    }
                })
                .doOnSuccess(buffer -> {
                    cachedBuffer = Maybe.just(buffer);
                    notifyBodyChangeListeners(buffer);
                });
    }

    /**
     * Tries to return the current body from the cached buffer if it has already been evaluated to avoid multiple subscriptions to the source observable.
     * Multiple subscriptions can occur during the request / response execution (EL expression accessing the body, track body for logging, track body for debug mode, ...).
     *
     * If no cache body exists yet, the <code>orElse</code> supplier will be used to retrieve the alternative body observable to use.
     *
     * @param orElse the {@link Supplier} with the body to return in case there is no cached body yet.
     * @return the current body.
     */
    private Maybe<Buffer> bodyFromCache(Supplier<Maybe<Buffer>> orElse) {
        Maybe<Buffer> body;

        if (cachedBuffer != null) {
            body = cachedBuffer;
            cachedBuffer = null;
        } else {
            body = orElse.get();
        }

        return body;
    }

    private Flowable<Buffer> chunksFromCache(Supplier<Flowable<Buffer>> orElse) {
        Flowable<Buffer> chunks;

        if (cachedBuffer != null) {
            chunks = cachedBuffer.toFlowable();
            cachedBuffer = null;
        } else {
            chunks = orElse.get();
        }

        return chunks;
    }

    private FlowableTransformer<Buffer, Buffer> chunksToCache() {
        return upstream -> upstream.reduce(Buffer::appendBuffer).compose(bodyToCache()).toFlowable();
    }

    private void notifyBodyChangeListeners(Buffer buffer) {
        if (bodyChangeListeners != null) {
            bodyChangeListeners.forEach(l -> l.accept(buffer));
        }
    }

    private void applyBuffersInterceptors() {
        if (chunks == null) {
            return;
        }

        if (bufferInterceptors != null) {
            for (FlowableTransformer<Buffer, Buffer> bufferInterceptor : bufferInterceptors) {
                this.chunks = this.chunks.compose(bufferInterceptor);
            }

            // Make sure to apply the interceptors once.
            bufferInterceptors.clear();
        } else {
            this.chunks = this.chunks.compose(c -> c);
        }
    }
}
