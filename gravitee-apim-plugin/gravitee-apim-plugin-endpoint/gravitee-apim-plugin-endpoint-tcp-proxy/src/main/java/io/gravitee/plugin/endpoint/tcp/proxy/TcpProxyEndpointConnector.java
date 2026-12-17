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
package io.gravitee.plugin.endpoint.tcp.proxy;

import io.gravitee.common.service.AbstractService;
import io.gravitee.gateway.api.buffer.Buffer;
import io.gravitee.gateway.reactive.api.ApiType;
import io.gravitee.gateway.reactive.api.ConnectorMode;
import io.gravitee.gateway.reactive.api.connector.Connector;
import io.gravitee.gateway.reactive.api.connector.endpoint.TcpEndpointConnector;
import io.gravitee.gateway.reactive.api.context.http.HttpBaseExecutionContext;
import io.gravitee.gateway.reactive.api.context.tcp.TcpExecutionContext;
import io.gravitee.gateway.reactive.core.tls.TlsMetrics;
import io.gravitee.gateway.reactive.tcp.VertxReadStreamUtil;
import io.gravitee.plugin.endpoint.tcp.proxy.client.TcpClientFactory;
import io.gravitee.plugin.endpoint.tcp.proxy.configuration.TcpProxyEndpointConnectorConfiguration;
import io.gravitee.plugin.endpoint.tcp.proxy.configuration.TcpProxyEndpointConnectorSharedConfiguration;
import io.reactivex.rxjava3.core.Completable;
import io.vertx.rxjava3.core.net.NetSocket;
import java.util.Set;
import javax.net.ssl.SSLSession;
import lombok.CustomLog;

/**
 * @author Benoit BORDIGONI (benoit.bordigoni at graviteesource.com)
 * @author GraviteeSource Team
 */
@CustomLog
public class TcpProxyEndpointConnector extends AbstractService<Connector> implements TcpEndpointConnector {

    private static final String ENDPOINT_ID = "tcp-proxy";
    static final Set<ConnectorMode> SUPPORTED_MODES = Set.of(ConnectorMode.SOCKET);
    private final TcpProxyEndpointConnectorConfiguration configuration;
    private final TcpProxyEndpointConnectorSharedConfiguration sharedConfiguration;
    private final TcpClientFactory tcpClientFactory;

    TcpProxyEndpointConnector(
        TcpProxyEndpointConnectorConfiguration configuration,
        TcpProxyEndpointConnectorSharedConfiguration sharedConfiguration
    ) {
        this.configuration = configuration;
        this.sharedConfiguration = sharedConfiguration;
        this.tcpClientFactory = new TcpClientFactory();
    }

    @Override
    public String id() {
        return ENDPOINT_ID;
    }

    @Override
    public ApiType supportedApi() {
        return ApiType.PROXY;
    }

    @Override
    public Set<ConnectorMode> supportedModes() {
        return SUPPORTED_MODES;
    }

    @Override
    public Completable connect(TcpExecutionContext ctx) {
        return tcpClientFactory
            .getOrBuildTcpClient(ctx, configuration, sharedConfiguration)
            .rxConnect(this.configuration.getTcpTarget().getPort(), this.configuration.getTcpTarget().getHost())
            .doOnSuccess(backendSocket -> {
                // pause as soon as possible before inspecting telemetry or wiring streams
                backendSocket.pause();
                recordEndpointMetrics(ctx, backendSocket);
                try {
                    // configure response as all will happen in end() method
                    ctx.response().chunks(backendSocket.toFlowable().map(Buffer::buffer));
                    // Read request chunks and write to backendSocket
                    ctx.request().pipeUpstream(VertxReadStreamUtil.toVertxRxReadStream(ctx.request().chunks()).rxPipeTo(backendSocket));
                } catch (RuntimeException e) {
                    backendSocket.rxClose().onErrorComplete().subscribe();
                    throw e;
                }
            })
            .ignoreElement();
    }

    private void recordEndpointMetrics(final TcpExecutionContext ctx, final NetSocket backendSocket) {
        try {
            if (!(ctx instanceof HttpBaseExecutionContext httpCtx) || httpCtx.metrics() == null) {
                return;
            }
            final var target = this.configuration.getTcpTarget();
            if (target != null && target.getHost() != null) {
                final String scheme = target.isSecured() ? "tcps" : "tcp";
                httpCtx.metrics().setEndpoint(scheme + "://" + target.getHost() + ":" + target.getPort());
            }
            if (backendSocket == null || !backendSocket.isSsl()) {
                return;
            }
            final SSLSession sslSession = backendSocket.sslSession();
            if (sslSession == null) {
                return;
            }
            final String fallbackHost = target != null && target.getHost() != null ? target.getHost() + ":" + target.getPort() : null;
            TlsMetrics.endpoint(httpCtx, sslSession, fallbackHost);
        } catch (RuntimeException e) {
            try {
                ctx.withLogger(log).warn("Failed to record TCP endpoint TLS telemetry", e);
            } catch (RuntimeException ignored) {
                // Telemetry logging must never abort a live backend connection.
            }
        }
    }

    @Override
    protected void doStop() {
        // [vertx-5.0-close-future-leak] The client is no longer tied to the context close future (see TcpClientFactory): close it with
        // the endpoint.
        tcpClientFactory.close();
    }

    TcpProxyEndpointConnectorConfiguration getConfiguration() {
        return configuration;
    }

    TcpProxyEndpointConnectorSharedConfiguration getSharedConfiguration() {
        return sharedConfiguration;
    }
}
