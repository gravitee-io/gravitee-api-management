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
package io.gravitee.gateway.http.vertx.ws;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.gravitee.gateway.api.ws.WebSocket;
import io.netty.channel.Channel;
import io.netty.channel.ChannelFuture;
import io.netty.channel.ChannelFutureListener;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.embedded.EmbeddedChannel;
import io.vertx.core.Promise;
import io.vertx.core.http.HttpServerRequest;
import io.vertx.core.http.ServerWebSocket;
import io.vertx.core.http.impl.HttpServerConnection;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * @author GraviteeSource Team
 */
@ExtendWith(MockitoExtension.class)
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class VertxWebSocketTest {

    private final EmbeddedChannel channel = new EmbeddedChannel();
    private final Promise<ServerWebSocket> handshake = Promise.promise();

    @Mock
    private HttpServerRequest httpServerRequest;

    @Mock
    private HttpServerConnection connection;

    @Mock
    private ChannelHandlerContext channelHandlerContext;

    private VertxWebSocket cut;

    @BeforeEach
    void setUp() {
        when(httpServerRequest.toWebSocket()).thenReturn(handshake.future());
        when(httpServerRequest.connection()).thenReturn(connection);
        when(connection.channelHandlerContext()).thenReturn(channelHandlerContext);
        cut = new VertxWebSocket(httpServerRequest);
    }

    @Test
    void should_stay_upgraded_when_the_connection_closes_after_the_handshake() {
        when(channelHandlerContext.channel()).thenReturn(channel);
        final CompletableFuture<WebSocket> upgrade = cut.upgrade();
        assertThat(upgrade).isNotDone();

        handshake.complete(mock(ServerWebSocket.class));
        channel.close();

        assertThat(upgrade).isCompletedWithValue(cut);
        assertThat(cut.upgraded()).isTrue();
    }

    @Test
    void should_fail_the_upgrade_when_the_handshake_fails() {
        when(channelHandlerContext.channel()).thenReturn(channel);
        final CompletableFuture<WebSocket> upgrade = cut.upgrade();

        handshake.fail(new IllegalStateException("handshake"));

        assertThat(upgrade).isCompletedExceptionally().isNotCancelled();
        assertThat(cut.upgraded()).isFalse();
    }

    @Test
    void should_cancel_the_upgrade_when_the_connection_closes_before_the_handshake() {
        when(channelHandlerContext.channel()).thenReturn(channel);
        final CompletableFuture<WebSocket> upgrade = cut.upgrade();

        channel.close();

        assertThat(upgrade).isCancelled();
        assertThat(cut.upgraded()).isFalse();
    }

    @Test
    void should_stop_listening_to_the_connection_once_the_handshake_is_over() {
        final Channel mockedChannel = mock(Channel.class);
        final ChannelFuture closeFuture = mock(ChannelFuture.class);
        when(channelHandlerContext.channel()).thenReturn(mockedChannel);
        when(mockedChannel.closeFuture()).thenReturn(closeFuture);
        cut.upgrade();
        final ArgumentCaptor<ChannelFutureListener> listener = ArgumentCaptor.forClass(ChannelFutureListener.class);
        verify(closeFuture).addListener(listener.capture());

        handshake.fail(new IllegalStateException("handshake"));

        verify(closeFuture).removeListener(listener.getValue());
    }
}
