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
package io.gravitee.apim.gateway.integration.tests.http;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import io.gravitee.apim.gateway.integration.tests.fake.AddHeaderPolicy;
import io.gravitee.apim.gateway.tests.sdk.AbstractGatewayTest;
import io.gravitee.apim.gateway.tests.sdk.annotations.DeployApi;
import io.gravitee.apim.gateway.tests.sdk.annotations.DeployOrganization;
import io.gravitee.apim.gateway.tests.sdk.annotations.GatewayTest;
import io.gravitee.apim.gateway.tests.sdk.configuration.GatewayConfigurationBuilder;
import io.gravitee.apim.gateway.tests.sdk.parameters.GatewayDynamicConfig;
import io.gravitee.apim.gateway.tests.sdk.reporter.FakeReporter;
import io.gravitee.definition.model.Api;
import io.gravitee.definition.model.ExecutionMode;
import io.gravitee.reporter.api.http.Metrics;
import io.vertx.core.net.NetClient;
import io.vertx.core.net.NetSocket;
import io.vertx.rxjava3.core.Vertx;
import io.vertx.rxjava3.core.http.HttpClientResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * @author Yann TAVERNIER (yann.tavernier at graviteesource.com)
 * @author GraviteeSource Team
 */
class HttpRequestTimeoutV3IntegrationTest extends HttpRequestTimeoutV4EmulationIntegrationTest {

    @Nested
    @GatewayTest(v2ExecutionMode = ExecutionMode.V3)
    @DeployOrganization(
        organization = "/organizations/organization-add-header.json",
        apis = { "/apis/http/api.json", "/apis/http/api-latency.json" }
    )
    class OrganizationWithAddHeader extends HttpRequestTimeoutV4EmulationIntegrationTest.OrganizationWithAddHeader {

        /**
         * Assert that platform headers are not present in the response because in V3 mode,
         * if an exception is thrown during api flows, then platform response flow is not executed.
         */
        @Override
        protected void assertPlatformHeaders(HttpClientResponse response) {
            assertThat(response.headers().contains(AddHeaderPolicy.HEADER_NAME)).isFalse();
        }
    }

    @Nested
    @GatewayTest(v2ExecutionMode = ExecutionMode.V3)
    @DeployOrganization(organization = "/organizations/organization-add-header-and-latency.json", apis = { "/apis/http/api.json" })
    class OrganizationWithAddHeaderAndLatency extends HttpRequestTimeoutV4EmulationIntegrationTest.OrganizationWithAddHeaderAndLatency {}

    @Nested
    @GatewayTest(v2ExecutionMode = ExecutionMode.V3)
    @DeployApi("/apis/http/api.json")
    class StreamingResponseCutByRequestTimeout extends AbstractGatewayTest {

        private static final int STREAM_REQUEST_TIMEOUT = 1000;
        private static final long STREAM_DURATION_MS = 4000;

        private final StreamingBackend backend = new StreamingBackend();
        private final Map<String, List<Metrics>> reports = new ConcurrentHashMap<>();

        @BeforeEach
        void collectReports() {
            getBean(FakeReporter.class).setReportableHandler(reportable -> {
                if (reportable instanceof Metrics metrics) {
                    reports.computeIfAbsent(metrics.getRequestId(), id -> new CopyOnWriteArrayList<>()).add(metrics);
                }
            });
        }

        @Override
        protected void configureGateway(GatewayConfigurationBuilder gatewayConfigurationBuilder) {
            super.configureGateway(gatewayConfigurationBuilder);
            gatewayConfigurationBuilder.set("http.requestTimeout", STREAM_REQUEST_TIMEOUT);
        }

        @Override
        public void configureApi(Api api) {
            backend.target(api);
            registerATearDownHandler("streaming-backend", backend::close);
        }

        @Test
        @DisplayName("Should cancel the backend stream at the request timeout, on a reused client connection, and report each call once")
        void shouldCancelBackendStreamAtRequestTimeoutAndReportEachCallOnce(Vertx vertx, GatewayDynamicConfig.Config gatewayConfig)
            throws Exception {
            final NetClient client = vertx.getDelegate().createNetClient();
            final NetSocket socket = client
                .connect(gatewayConfig.httpPort(), "localhost")
                .toCompletionStage()
                .toCompletableFuture()
                .get(10, TimeUnit.SECONDS);
            final AtomicBoolean clientConnectionClosed = new AtomicBoolean();
            socket.handler(buffer -> {});
            socket.closeHandler(v -> clientConnectionClosed.set(true));

            try {
                // The client keeps its connection open: only the request timeout can end the backend stream early
                socket.write(streamRequest("first"));
                awaitClosedBeforeItsEnd("first");
                assertThat(clientConnectionClosed).isFalse();

                // The same client connection carries a second call
                socket.write(streamRequest("second"));
                awaitClosedBeforeItsEnd("second");

                // Past the natural end of both streams, nothing reports either call a second time
                await()
                    .pollDelay(Duration.ofMillis(STREAM_DURATION_MS))
                    .atMost(Duration.ofMillis(STREAM_DURATION_MS * 2))
                    .untilAsserted(() -> {
                        assertThat(reports).hasSize(2);
                        reports
                            .values()
                            .forEach(callReports -> {
                                assertThat(callReports).hasSize(1);
                                final Metrics metrics = callReports.get(0);
                                assertThat(metrics.getApiResponseTimeMs()).isBetween(0L, STREAM_DURATION_MS);
                                assertThat(metrics.getProxyLatencyMs()).isNotNegative();
                            });
                    });
            } finally {
                socket.close();
                client.close();
            }
        }

        private void awaitClosedBeforeItsEnd(String id) {
            await()
                .atMost(Duration.ofMillis(STREAM_DURATION_MS - STREAM_REQUEST_TIMEOUT))
                .until(() -> backend.stream(id) != null && backend.stream(id).closedBeforeEnd());
        }

        private String streamRequest(String id) {
            return "GET /test?id=" + id + "&durationMs=" + STREAM_DURATION_MS + " HTTP/1.1\r\nHost: localhost\r\n\r\n";
        }
    }
}
