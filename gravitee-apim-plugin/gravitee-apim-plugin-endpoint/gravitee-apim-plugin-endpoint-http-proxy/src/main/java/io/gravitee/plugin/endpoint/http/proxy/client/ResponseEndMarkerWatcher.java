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
package io.gravitee.plugin.endpoint.http.proxy.client;

import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.handler.codec.http.HttpContent;
import io.netty.handler.codec.http.HttpResponse;
import io.netty.handler.codec.http.LastHttpContent;
import io.netty.util.AttributeKey;
import io.vertx.core.net.impl.ConnectionBase;
import io.vertx.rxjava3.core.http.HttpConnection;
import java.util.concurrent.atomic.AtomicLong;
import lombok.CustomLog;

/**
 * Records, on the Netty pipeline of an HTTP/1.x client connection, whether the last response head it received was
 * followed by its end marker (the terminal chunk of a chunked body, or the last byte of a fixed-length one).
 * <p>
 * Vert.x 5 does not signal the end of a response whose connection closes while its body is still queued behind a
 * paused reader, even when every byte, terminal chunk included, was received. Without this record a complete chunked
 * body cannot be told apart from one cut off mid-stream. It relies on Vert.x internals ({@link ConnectionBase}), so
 * {@code ResponseEndMarkerWatcherTest} pins what it observes.
 */
@CustomLog
public final class ResponseEndMarkerWatcher extends ChannelInboundHandlerAdapter {

    private static final String HANDLER_NAME = "gravitee-response-end-marker-watcher";

    // The pipeline is torn down when the connection closes, which is exactly when the record is needed.
    private static final AttributeKey<ResponseEndMarkerWatcher> WATCHER = AttributeKey.valueOf(HANDLER_NAME);

    private final AtomicLong responseHeadsReceived = new AtomicLong();
    private final AtomicLong endMarkersReceived = new AtomicLong();
    private final AtomicLong bodyBytesReceivedOfLastResponse = new AtomicLong();

    private ResponseEndMarkerWatcher() {}

    /**
     * To be called on the connection of a request before the request is sent, so that no response can arrive ahead of
     * it. Watching a connection twice is harmless. Never throws: a connection that cannot be watched is simply reported
     * as unknown by {@link #lastResponseFullyReceived}.
     */
    public static void watch(final HttpConnection connection) {
        try {
            if (connection != null && connection.getDelegate() instanceof ConnectionBase base) {
                final ChannelHandlerContext context = base.channelHandlerContext();
                if (context.channel().attr(WATCHER).get() == null) {
                    final ResponseEndMarkerWatcher watcher = new ResponseEndMarkerWatcher();
                    context.pipeline().addBefore(context.name(), HANDLER_NAME, watcher);
                    context.channel().attr(WATCHER).set(watcher);
                }
            }
        } catch (RuntimeException e) {
            log.warn("Can't watch the responses of an endpoint connection, truncated bodies will be reported conservatively", e);
        }
    }

    /**
     * @return whether the last response head received on the connection was followed by its end marker, or
     * {@code null} when the connection is not watched or has received no HTTP/1.x response head.
     */
    public static Boolean lastResponseFullyReceived(final HttpConnection connection) {
        try {
            if (connection.getDelegate() instanceof ConnectionBase base) {
                final ChannelHandlerContext context = base.channelHandlerContext();
                if (
                    context.channel().attr(WATCHER).get() instanceof ResponseEndMarkerWatcher watcher &&
                    watcher.responseHeadsReceived.get() > 0
                ) {
                    return watcher.endMarkersReceived.get() >= watcher.responseHeadsReceived.get();
                }
            }
        } catch (RuntimeException e) {
            log.warn("Can't read the responses watched on an endpoint connection, truncated bodies will be reported conservatively", e);
        }
        return null;
    }

    /**
     * @return how many body bytes the connection received for the last response head it received, or {@code -1} when
     * the connection is not watched or has received no HTTP/1.x response head. It tells how much of the body Vert.x
     * still has to hand over once the end marker was received.
     */
    public static long lastResponseBodyBytesReceived(final HttpConnection connection) {
        try {
            if (connection.getDelegate() instanceof ConnectionBase base) {
                final ChannelHandlerContext context = base.channelHandlerContext();
                if (
                    context.channel().attr(WATCHER).get() instanceof ResponseEndMarkerWatcher watcher &&
                    watcher.responseHeadsReceived.get() > 0
                ) {
                    return watcher.bodyBytesReceivedOfLastResponse.get();
                }
            }
        } catch (RuntimeException e) {
            log.warn("Can't read the responses watched on an endpoint connection, truncated bodies will be reported conservatively", e);
        }
        return -1;
    }

    @Override
    public void channelRead(final ChannelHandlerContext context, final Object message) throws Exception {
        if (message instanceof HttpResponse) {
            responseHeadsReceived.incrementAndGet();
            bodyBytesReceivedOfLastResponse.set(0);
        }
        if (message instanceof HttpContent content) {
            bodyBytesReceivedOfLastResponse.addAndGet(content.content().readableBytes());
        }
        if (message instanceof LastHttpContent last && last.decoderResult().isSuccess()) {
            endMarkersReceived.incrementAndGet();
        }
        context.fireChannelRead(message);
    }
}
