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
package io.gravitee.apim.integration.tests.http;

import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.ok;
import static org.assertj.core.api.Assertions.assertThat;

import io.gravitee.apim.gateway.tests.sdk.AbstractGatewayTest;
import io.gravitee.apim.gateway.tests.sdk.annotations.DeployApi;
import io.gravitee.apim.gateway.tests.sdk.annotations.GatewayTest;
import io.gravitee.apim.gateway.tests.sdk.configuration.GatewayConfigurationBuilder;
import io.gravitee.apim.gateway.tests.sdk.connector.EndpointBuilder;
import io.gravitee.apim.gateway.tests.sdk.connector.EntrypointBuilder;
import io.gravitee.apim.gateway.tests.sdk.parameters.GatewayDynamicConfig;
import io.gravitee.apim.gateway.tests.sdk.policy.PolicyBuilder;
import io.gravitee.plugin.endpoint.EndpointConnectorPlugin;
import io.gravitee.plugin.endpoint.http.proxy.HttpProxyEndpointConnectorFactory;
import io.gravitee.plugin.entrypoint.EntrypointConnectorPlugin;
import io.gravitee.plugin.entrypoint.http.proxy.HttpProxyEntrypointConnectorFactory;
import io.gravitee.plugin.policy.PolicyPlugin;
import io.gravitee.policy.transformheaders.TransformHeadersPolicy;
import io.gravitee.policy.transformheaders.configuration.TransformHeadersPolicyConfiguration;
import io.vertx.core.http.HttpClientOptions;
import io.vertx.core.http.HttpVersion;
import io.vertx.core.http.PoolOptions;
import io.vertx.core.http.RequestOptions;
import io.vertx.rxjava3.core.http.HttpClient;
import io.vertx.rxjava3.core.http.HttpClientRequest;
import io.vertx.rxjava3.core.http.HttpClientResponse;
import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class ProxyProtocolRemoteAddressV4IntegrationTest {

    private static final String API = "/apis/v4/http/proxyprotocol/api-remote-address.json";
    private static final String CLIENT_IP = "203.0.113.7";
    private static final String GATEWAY_IP = "10.10.10.10";

    @Nested
    @GatewayTest
    @DeployApi(API)
    class WithMetrics extends ProxyProtocolTest {

        @Override
        protected void configureGateway(GatewayConfigurationBuilder config) {
            super.configureGateway(config);
            config.set("services.metrics.enabled", true);
        }

        @Test
        void should_return_client_ip(GatewayDynamicConfig.HttpConfig gateway) throws Exception {
            assertClientIp(gateway, new HttpClientOptions());
        }
    }

    @Nested
    @GatewayTest
    @DeployApi(API)
    class WithMetricsOverTls extends ProxyProtocolTest {

        @Override
        protected void configureGateway(GatewayConfigurationBuilder config) {
            super.configureGateway(config);
            config.set("services.metrics.enabled", true);
            config.httpSecured(true).httpAlpn(true).httpSslKeystoreType("self-signed");
        }

        @Test
        void should_return_client_ip_over_http1(GatewayDynamicConfig.HttpConfig gateway) throws Exception {
            assertClientIp(gateway, tlsOptions(HttpVersion.HTTP_1_1));
        }

        @Test
        void should_return_client_ip_over_http2(GatewayDynamicConfig.HttpConfig gateway) throws Exception {
            assertClientIp(gateway, tlsOptions(HttpVersion.HTTP_2));
        }

        private HttpClientOptions tlsOptions(HttpVersion version) {
            return new HttpClientOptions().setProtocolVersion(version).setSsl(true).setUseAlpn(true).setTrustAll(true).setVerifyHost(false);
        }
    }

    @Nested
    @GatewayTest
    @DeployApi(API)
    class WithoutMetrics extends ProxyProtocolTest {

        @Override
        protected void configureGateway(GatewayConfigurationBuilder config) {
            super.configureGateway(config);
            config.set("services.metrics.enabled", false);
        }

        @Test
        void should_return_client_ip(GatewayDynamicConfig.HttpConfig gateway) throws Exception {
            assertClientIp(gateway, new HttpClientOptions());
        }
    }

    @Nested
    @GatewayTest
    @DeployApi(API)
    class WithMetricsWithoutHttpServerDomain extends ProxyProtocolTest {

        @Override
        protected void configureGateway(GatewayConfigurationBuilder config) {
            super.configureGateway(config);
            config.set("services.metrics.enabled", true);
            config.set("services.metrics.domains[0]", "HTTP_CLIENT");
            config.set("services.metrics.domains[1]", "NET_CLIENT");
        }

        @Test
        void should_return_client_ip(GatewayDynamicConfig.HttpConfig gateway) throws Exception {
            assertClientIp(gateway, new HttpClientOptions());
        }
    }

    abstract static class ProxyProtocolTest extends AbstractGatewayTest {

        @Override
        protected void configureGateway(GatewayConfigurationBuilder config) {
            super.configureGateway(config);
            config.set("http.haproxy.proxyProtocol", true);
        }

        @Override
        public void configureEntrypoints(Map<String, EntrypointConnectorPlugin<?, ?>> entrypoints) {
            entrypoints.putIfAbsent("http-proxy", EntrypointBuilder.build("http-proxy", HttpProxyEntrypointConnectorFactory.class));
        }

        @Override
        public void configureEndpoints(Map<String, EndpointConnectorPlugin<?, ?>> endpoints) {
            endpoints.putIfAbsent("http-proxy", EndpointBuilder.build("http-proxy", HttpProxyEndpointConnectorFactory.class));
        }

        @Override
        public void configurePolicies(Map<String, PolicyPlugin> policies) {
            policies.putIfAbsent(
                "transform-headers",
                PolicyBuilder.build("transform-headers", TransformHeadersPolicy.class, TransformHeadersPolicyConfiguration.class)
            );
        }

        @BeforeEach
        void stubBackend() {
            wiremock.stubFor(get("/endpoint").willReturn(ok("ok")));
        }

        void assertClientIp(GatewayDynamicConfig.HttpConfig gateway, HttpClientOptions options) throws Exception {
            final HttpClient httpClient = vertx.createHttpClient(options, new PoolOptions());
            try (FakeLoadBalancer loadBalancer = new FakeLoadBalancer(gateway.httpPort(), v2Header(CLIENT_IP, GATEWAY_IP))) {
                final HttpClientResponse response = httpClient
                    .rxRequest(new RequestOptions().setHost("localhost").setPort(loadBalancer.port()).setURI("/test"))
                    .flatMap(HttpClientRequest::rxSend)
                    .timeout(30, TimeUnit.SECONDS)
                    .blockingGet();

                assertThat(response.version()).isEqualTo(options.getProtocolVersion());
                assertThat(response.statusCode()).isEqualTo(200);
                assertThat(response.getHeader("X-Remote-Address")).isEqualTo(CLIENT_IP);
                assertThat(response.getHeader("X-Local-Address")).isEqualTo(GATEWAY_IP);
            } finally {
                httpClient.close().blockingAwait();
            }
        }

        static byte[] v2Header(String sourceIp, String destinationIp) throws IOException {
            final byte[] signature = { 0x0D, 0x0A, 0x0D, 0x0A, 0x00, 0x0D, 0x0A, 0x51, 0x55, 0x49, 0x54, 0x0A };
            final byte versionAndProxyCommand = 0x21;
            final byte tcpOverIpv4 = 0x11;
            final short addressesLength = 12;
            return ByteBuffer.allocate(signature.length + 4 + addressesLength)
                .put(signature)
                .put(versionAndProxyCommand)
                .put(tcpOverIpv4)
                .putShort(addressesLength)
                .put(InetAddress.getByName(sourceIp).getAddress())
                .put(InetAddress.getByName(destinationIp).getAddress())
                .putShort((short) 51234)
                .putShort((short) 8082)
                .array();
        }
    }

    /**
     * Sends the PROXY header to the Gateway, then relays bytes both ways, so a TLS or HTTP/2 client can go through it.
     */
    static final class FakeLoadBalancer implements AutoCloseable {

        private final ServerSocket server;
        private final ExecutorService executor = Executors.newCachedThreadPool();

        FakeLoadBalancer(int gatewayPort, byte[] proxyHeader) throws IOException {
            server = new ServerSocket(0, 50, InetAddress.getLoopbackAddress());
            executor.submit(() -> {
                while (!server.isClosed()) {
                    final Socket client = server.accept();
                    final Socket gateway = new Socket("127.0.0.1", gatewayPort);
                    gateway.getOutputStream().write(proxyHeader);
                    relay(client, gateway);
                    relay(gateway, client);
                }
                return null;
            });
        }

        int port() {
            return server.getLocalPort();
        }

        private void relay(Socket from, Socket to) {
            executor.submit(() -> {
                try (from; to) {
                    from.getInputStream().transferTo(to.getOutputStream());
                }
                return null;
            });
        }

        @Override
        public void close() throws IOException {
            server.close();
            executor.shutdownNow();
        }
    }
}
