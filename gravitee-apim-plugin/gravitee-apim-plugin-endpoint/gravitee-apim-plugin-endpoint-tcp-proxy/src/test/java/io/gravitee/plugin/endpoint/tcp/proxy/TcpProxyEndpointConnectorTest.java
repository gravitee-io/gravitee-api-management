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

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.gravitee.apim.common.lifecycle.LazyCloseable;
import io.gravitee.common.utils.UUID;
import io.gravitee.gateway.core.component.CustomComponentProvider;
import io.gravitee.gateway.reactive.api.context.DeploymentContext;
import io.gravitee.gateway.reactive.api.helper.PluginConfigurationHelper;
import io.gravitee.gateway.reactive.core.context.DefaultExecutionContext;
import io.gravitee.gateway.reactive.core.tls.TlsCapturePolicy;
import io.gravitee.gateway.reactive.tcp.VertxTcpRequest;
import io.gravitee.gateway.reactive.tcp.VertxTcpResponse;
import io.gravitee.node.api.Node;
import io.gravitee.node.api.configuration.Configuration;
import io.gravitee.reporter.api.v4.metric.Metrics;
import io.reactivex.rxjava3.core.Flowable;
import io.vertx.core.net.NetServerOptions;
import io.vertx.core.net.SelfSignedCertificate;
import io.vertx.rxjava3.core.Vertx;
import io.vertx.rxjava3.core.net.NetServer;
import io.vertx.rxjava3.core.net.NetSocket;
import java.lang.reflect.Field;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * @author Benoit BORDIGONI (benoit.bordigoni at graviteesource.com)
 * @author GraviteeSource Team
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
@ExtendWith({ MockitoExtension.class })
class TcpProxyEndpointConnectorTest {

    TcpProxyEndpointConnectorFactory factory;

    @Mock
    DeploymentContext deploymentContext;

    @Mock
    private NetSocket proxySocket;

    private NetServer server;
    private Vertx vertx;

    @BeforeEach
    void before() {
        this.vertx = Vertx.vertx();
        this.factory = new TcpProxyEndpointConnectorFactory(new PluginConfigurationHelper(null, new ObjectMapper()));
        this.server = vertx
            .createNetServer()
            .connectHandler(socket -> {
                socket.rxWrite("hello!").subscribe();
            })
            .rxListen()
            .blockingGet();
    }

    @Test
    void should_connect_to_backend() {
        TcpProxyEndpointConnector connector = factory.createConnector(
            deploymentContext,
            """
            {
                "target": {
                    "host": "localhost",
                    "port": %d
                }
            }
            """.formatted(server.actualPort()),
            null
        );

        when(proxySocket.toFlowable()).thenReturn(Flowable.empty());
        VertxTcpRequest request = new VertxTcpRequest(proxySocket, new UUID());
        VertxTcpResponse response = new VertxTcpResponse(request);
        DefaultExecutionContext context = createContext(vertx, request, response);

        connector.connect(context).test().awaitDone(10, TimeUnit.SECONDS).assertComplete();

        response
            .chunks()
            .test()
            .awaitCount(1)
            .assertValue(buffer -> {
                assertThat(buffer).hasToString("hello!");
                return true;
            });
    }

    @Test
    void should_close_its_tcp_client_when_stopped() throws Exception {
        TcpProxyEndpointConnector connector = factory.createConnector(
            deploymentContext,
            """
            {
                "target": {
                    "host": "localhost",
                    "port": %d
                }
            }
            """.formatted(server.actualPort()),
            null
        );
        when(proxySocket.toFlowable()).thenReturn(Flowable.empty());
        VertxTcpRequest request = new VertxTcpRequest(proxySocket, new UUID());
        DefaultExecutionContext context = createContext(vertx, request, new VertxTcpResponse(request));
        connector.connect(context).test().awaitDone(10, TimeUnit.SECONDS).assertComplete();
        assertThat(tcpClientOf(connector).isClosed()).isFalse();

        connector.stop();

        assertThat(tcpClientOf(connector).isClosed()).isTrue();
    }

    @Test
    void should_record_the_tls_key_exchange_of_the_backend_tcp_connection() throws Exception {
        SelfSignedCertificate cert = SelfSignedCertificate.create("localhost");
        NetServer tlsServer = vertx
            .createNetServer(new NetServerOptions().setSsl(true).setKeyCertOptions(cert.keyCertOptions()))
            .connectHandler(socket -> socket.rxWrite("hello-tls!").subscribe())
            .rxListen()
            .blockingGet();
        try {
            TcpProxyEndpointConnector connector = factory.createConnector(
                deploymentContext,
                """
                {
                    "target": {
                        "host": "localhost",
                        "port": %d,
                        "secured": true
                    }
                }
                """.formatted(tlsServer.actualPort()),
                """
                {
                    "ssl": {
                        "trustAll": true,
                        "hostnameVerifier": false
                    }
                }
                """
            );
            when(proxySocket.toFlowable()).thenReturn(Flowable.empty());
            VertxTcpRequest request = new VertxTcpRequest(proxySocket, new UUID());
            DefaultExecutionContext context = createContext(vertx, request, new VertxTcpResponse(request));
            Metrics metrics = Metrics.builder().enabled(true).build();
            context.metrics(metrics);
            context.setInternalAttribute(TlsCapturePolicy.CONTEXT_ATTRIBUTE, TlsCapturePolicy.ENABLED_DEFAULT);

            connector.connect(context).test().awaitDone(10, TimeUnit.SECONDS).assertComplete();

            assertThat(metrics.getEndpoint()).isEqualTo("tcps://localhost:" + tlsServer.actualPort());
            assertThat(metrics.keywordAdditionalMetrics())
                .containsKeys(
                    "keyword_tls_endpoint_protocol",
                    "keyword_tls_endpoint_cipher",
                    "keyword_tls_endpoint_pqc-readiness",
                    "keyword_tls_endpoint_group",
                    "keyword_tls_endpoint_cert-key-alg"
                )
                .containsEntry("keyword_tls_endpoint_host", "localhost:" + tlsServer.actualPort());
            connector.stop();
        } finally {
            tlsServer.close();
            cert.delete();
        }
    }

    @Test
    void should_respect_tls_capture_policy_and_skip_plain_tcp_tls_metrics() throws Exception {
        SelfSignedCertificate cert = SelfSignedCertificate.create("localhost");
        NetServer tlsServer = vertx
            .createNetServer(new NetServerOptions().setSsl(true).setKeyCertOptions(cert.keyCertOptions()))
            .connectHandler(socket -> socket.rxWrite("hello-tls!").subscribe())
            .rxListen()
            .blockingGet();
        try {
            TcpProxyEndpointConnector tlsConnector = factory.createConnector(
                deploymentContext,
                """
                {
                    "target": {
                        "host": "localhost",
                        "port": %d,
                        "secured": true
                    }
                }
                """.formatted(tlsServer.actualPort()),
                """
                {
                    "ssl": {
                        "trustAll": true,
                        "hostnameVerifier": false
                    }
                }
                """
            );
            when(proxySocket.toFlowable()).thenReturn(Flowable.empty());
            VertxTcpRequest request = new VertxTcpRequest(proxySocket, new UUID());
            DefaultExecutionContext disabledCtx = createContext(vertx, request, new VertxTcpResponse(request));
            Metrics disabledMetrics = Metrics.builder().enabled(true).build();
            disabledCtx.metrics(disabledMetrics);
            disabledCtx.setInternalAttribute(TlsCapturePolicy.CONTEXT_ATTRIBUTE, TlsCapturePolicy.DISABLED);

            tlsConnector.connect(disabledCtx).test().awaitDone(10, TimeUnit.SECONDS).assertComplete();

            assertThat(disabledMetrics.keywordAdditionalMetrics()).isNullOrEmpty();
            tlsConnector.stop();

            TcpProxyEndpointConnector plainConnector = factory.createConnector(
                deploymentContext,
                """
                {
                    "target": {
                        "host": "localhost",
                        "port": %d
                    }
                }
                """.formatted(server.actualPort()),
                null
            );
            DefaultExecutionContext plainCtx = createContext(vertx, request, new VertxTcpResponse(request));
            Metrics plainMetrics = Metrics.builder().enabled(true).build();
            plainCtx.metrics(plainMetrics);

            plainConnector.connect(plainCtx).test().awaitDone(10, TimeUnit.SECONDS).assertComplete();

            assertThat(plainMetrics.getEndpoint()).isEqualTo("tcp://localhost:" + server.actualPort());
            assertThat(plainMetrics.keywordAdditionalMetrics()).isNullOrEmpty();
            plainConnector.stop();
        } finally {
            tlsServer.close();
            cert.delete();
        }
    }

    @Test
    void should_clear_stale_endpoint_tls_metrics_on_plain_tcp_fallback_and_preserve_inbound() throws Exception {
        TcpProxyEndpointConnector plainConnector = factory.createConnector(
            deploymentContext,
            """
            {
                "target": {
                    "host": "localhost",
                    "port": %d
                }
            }
            """.formatted(server.actualPort()),
            null
        );
        try {
            when(proxySocket.toFlowable()).thenReturn(Flowable.empty());
            VertxTcpRequest request = new VertxTcpRequest(proxySocket, new UUID());
            DefaultExecutionContext context = createContext(vertx, request, new VertxTcpResponse(request));
            Metrics metrics = Metrics.builder().enabled(true).build();
            metrics.putAdditionalKeywordMetric("keyword_tls_protocol", "TLSv1.3");
            metrics.putAdditionalKeywordMetric("keyword_tls_endpoint_protocol", "TLSv1.3");
            metrics.putAdditionalKeywordMetric("keyword_tls_endpoint_group", "X25519MLKEM768");
            metrics.putAdditionalMetric("bool_tls_endpoint_offered-pqc", true);
            context.metrics(metrics);

            plainConnector.connect(context).test().awaitDone(10, TimeUnit.SECONDS).assertComplete();

            assertThat(metrics.getEndpoint()).isEqualTo("tcp://localhost:" + server.actualPort());
            assertThat(metrics.keywordAdditionalMetrics())
                .containsEntry("keyword_tls_protocol", "TLSv1.3")
                .doesNotContainKeys("keyword_tls_endpoint_protocol", "keyword_tls_endpoint_group");
            assertThat(metrics.boolAdditionalMetrics()).isNullOrEmpty();
        } finally {
            plainConnector.stop();
        }
    }

    @Test
    void should_fail_closed_when_tls_capture_policy_is_missing() throws Exception {
        SelfSignedCertificate cert = SelfSignedCertificate.create("localhost");
        NetServer tlsServer = vertx
            .createNetServer(new NetServerOptions().setSsl(true).setKeyCertOptions(cert.keyCertOptions()))
            .connectHandler(socket -> socket.rxWrite("hello-tls!").subscribe())
            .rxListen()
            .blockingGet();
        try {
            TcpProxyEndpointConnector connector = factory.createConnector(
                deploymentContext,
                """
                {
                    "target": {
                        "host": "localhost",
                        "port": %d,
                        "secured": true
                    }
                }
                """.formatted(tlsServer.actualPort()),
                """
                {
                    "ssl": {
                        "trustAll": true,
                        "hostnameVerifier": false
                    }
                }
                """
            );
            when(proxySocket.toFlowable()).thenReturn(Flowable.empty());
            VertxTcpRequest request = new VertxTcpRequest(proxySocket, new UUID());
            DefaultExecutionContext context = createContext(vertx, request, new VertxTcpResponse(request));
            Metrics metrics = Metrics.builder().enabled(true).build();
            context.metrics(metrics);

            connector.connect(context).test().awaitDone(10, TimeUnit.SECONDS).assertComplete();

            assertThat(metrics.getEndpoint()).isEqualTo("tcps://localhost:" + tlsServer.actualPort());
            assertThat(metrics.keywordAdditionalMetrics()).isNullOrEmpty();
            connector.stop();
        } finally {
            tlsServer.close();
            cert.delete();
        }
    }

    @Test
    void should_continue_proxying_when_endpoint_tls_telemetry_throws() throws Exception {
        SelfSignedCertificate cert = SelfSignedCertificate.create("localhost");
        NetServer tlsServer = vertx
            .createNetServer(new NetServerOptions().setSsl(true).setKeyCertOptions(cert.keyCertOptions()))
            .connectHandler(socket -> socket.rxWrite("hello-tls!").subscribe())
            .rxListen()
            .blockingGet();
        try {
            TcpProxyEndpointConnector connector = factory.createConnector(
                deploymentContext,
                """
                {
                    "target": {
                        "host": "localhost",
                        "port": %d,
                        "secured": true
                    }
                }
                """.formatted(tlsServer.actualPort()),
                """
                {
                    "ssl": {
                        "trustAll": true,
                        "hostnameVerifier": false
                    }
                }
                """
            );
            when(proxySocket.toFlowable()).thenReturn(Flowable.empty());
            VertxTcpRequest request = new VertxTcpRequest(proxySocket, new UUID());
            VertxTcpResponse response = new VertxTcpResponse(request);
            DefaultExecutionContext context = createContext(vertx, request, response);
            Metrics failingMetrics = mock(Metrics.class);
            doThrow(new RuntimeException("telemetry failure")).when(failingMetrics).putAdditionalKeywordMetric(anyString(), anyString());
            context.metrics(failingMetrics);
            context.setInternalAttribute(TlsCapturePolicy.CONTEXT_ATTRIBUTE, TlsCapturePolicy.ENABLED_DEFAULT);

            connector.connect(context).test().awaitDone(10, TimeUnit.SECONDS).assertComplete();

            response
                .chunks()
                .test()
                .awaitCount(1)
                .assertValue(buffer -> {
                    assertThat(buffer).hasToString("hello-tls!");
                    return true;
                });
            connector.stop();
        } finally {
            tlsServer.close();
            cert.delete();
        }
    }

    private static LazyCloseable<?> tcpClientOf(TcpProxyEndpointConnector connector) throws Exception {
        Field factoryField = TcpProxyEndpointConnector.class.getDeclaredField("tcpClientFactory");
        factoryField.setAccessible(true);
        Object tcpClientFactory = factoryField.get(connector);
        Field clientField = tcpClientFactory.getClass().getDeclaredField("tcpClient");
        clientField.setAccessible(true);
        return (LazyCloseable<?>) clientField.get(tcpClientFactory);
    }

    @AfterEach
    void after() {
        if (server != null) {
            server.close();
        }
    }

    private static DefaultExecutionContext createContext(Vertx vertx, VertxTcpRequest request, VertxTcpResponse response) {
        DefaultExecutionContext context = new DefaultExecutionContext(request, response);
        CustomComponentProvider componentProvider = new CustomComponentProvider();
        componentProvider.add(Vertx.class, vertx);
        componentProvider.add(Configuration.class, mock(Configuration.class));
        componentProvider.add(Node.class, mock(Node.class));
        context.componentProvider(componentProvider);
        return context;
    }
}
