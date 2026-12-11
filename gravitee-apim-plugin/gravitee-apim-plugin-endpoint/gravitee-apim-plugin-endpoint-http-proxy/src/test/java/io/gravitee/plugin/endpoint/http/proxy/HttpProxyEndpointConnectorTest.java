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
package io.gravitee.plugin.endpoint.http.proxy;

import static io.gravitee.plugin.endpoint.http.proxy.HttpProxyEndpointConnector.CLIENT_ABORTED_DURING_REQUEST_ERROR;
import static io.gravitee.plugin.endpoint.http.proxy.HttpProxyEndpointConnector.CLIENT_ABORTED_DURING_REQUEST_MESSAGE;
import static io.gravitee.plugin.endpoint.http.proxy.HttpProxyEndpointConnector.CLIENT_ABORTED_DURING_RESPONSE_ERROR;
import static io.gravitee.plugin.endpoint.http.proxy.HttpProxyEndpointConnector.CLIENT_ABORTED_DURING_RESPONSE_MESSAGE;
import static io.gravitee.plugin.endpoint.http.proxy.HttpProxyEndpointConnector.GATEWAY_CLIENT_CONNECTION_ERROR;
import static io.gravitee.plugin.endpoint.http.proxy.HttpProxyEndpointConnector.REQUEST_TIMEOUT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.gravitee.common.http.HttpMethod;
import io.gravitee.common.http.HttpStatusCode;
import io.gravitee.common.util.LinkedMultiValueMap;
import io.gravitee.el.TemplateEngine;
import io.gravitee.gateway.api.http.HttpHeaders;
import io.gravitee.gateway.reactive.api.ApiType;
import io.gravitee.gateway.reactive.api.ConnectorMode;
import io.gravitee.gateway.reactive.api.ExecutionFailure;
import io.gravitee.gateway.reactive.api.context.DeploymentContext;
import io.gravitee.gateway.reactive.api.context.http.HttpExecutionContext;
import io.gravitee.gateway.reactive.api.context.http.HttpRequest;
import io.gravitee.gateway.reactive.api.context.http.HttpResponse;
import io.gravitee.gateway.reactive.api.tracing.Tracer;
import io.gravitee.gateway.reactive.core.context.interruption.InterruptionFailureException;
import io.gravitee.node.opentelemetry.tracer.noop.NoOpTracer;
import io.gravitee.plugin.endpoint.http.proxy.client.GrpcHttpClientFactory;
import io.gravitee.plugin.endpoint.http.proxy.client.HttpClientFactory;
import io.gravitee.plugin.endpoint.http.proxy.client.WebSocketClientFactory;
import io.gravitee.plugin.endpoint.http.proxy.configuration.HttpProxyEndpointConnectorConfiguration;
import io.gravitee.plugin.endpoint.http.proxy.configuration.HttpProxyEndpointConnectorSharedConfiguration;
import io.gravitee.plugin.endpoint.http.proxy.connector.HttpConnector;
import io.gravitee.plugin.endpoint.http.proxy.connector.ProxyConnector;
import io.gravitee.plugin.endpoint.http.proxy.failure.ConnectionFailureClassifier;
import io.gravitee.reporter.api.v4.metric.Diagnostic;
import io.gravitee.reporter.api.v4.metric.Metrics;
import io.netty.channel.ConnectTimeoutException;
import io.netty.handler.timeout.ReadTimeoutException;
import io.reactivex.rxjava3.core.Completable;
import io.reactivex.rxjava3.core.Flowable;
import io.reactivex.rxjava3.observers.TestObserver;
import io.vertx.core.Future;
import io.vertx.core.http.HttpClientRequest;
import io.vertx.core.http.HttpClosedException;
import io.vertx.core.http.RequestOptions;
import io.vertx.core.http.WebSocketConnectOptions;
import io.vertx.core.impl.NoStackTraceTimeoutException;
import io.vertx.rxjava3.core.http.HttpClient;
import io.vertx.rxjava3.core.http.WebSocketClient;
import java.io.IOException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.Logger;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * @author Jeoffrey HAEYAERT (jeoffrey.haeyaert at graviteesource.com)
 * @author GraviteeSource Team
 */
@ExtendWith(MockitoExtension.class)
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class HttpProxyEndpointConnectorTest {

    @Mock
    private DeploymentContext deploymentCtx;

    @Mock
    private TemplateEngine templateEngine;

    @Mock
    private HttpExecutionContext ctx;

    @Mock
    private HttpRequest request;

    @Mock
    private HttpResponse response;

    @Mock
    private Metrics metrics;

    @Mock
    private ProxyConnector proxyConnector;

    @Captor
    private ArgumentCaptor<ExecutionFailure> failureCaptor;

    private HttpHeaders requestHeaders;
    private HttpHeaders responseHeaders;
    private HttpProxyEndpointConnectorConfiguration configuration;
    private HttpProxyEndpointConnectorSharedConfiguration sharedConfiguration;
    private HttpProxyEndpointConnector cut;

    @BeforeEach
    void init() {
        lenient().when(proxyConnector.connect(ctx)).thenReturn(Completable.complete());
        lenient().when(ctx.interruptWith(any(ExecutionFailure.class))).thenReturn(Completable.complete());

        lenient().when(deploymentCtx.getTemplateEngine()).thenReturn(templateEngine);

        lenient().when(ctx.request()).thenReturn(request);
        lenient().when(ctx.response()).thenReturn(response);
        lenient().when(ctx.metrics()).thenReturn(metrics);
        lenient().when(ctx.getTracer()).thenReturn(new Tracer(null, new NoOpTracer()));

        requestHeaders = HttpHeaders.create();
        // request.parameters() can't be null. See https://github.com/gravitee-io/gravitee-common/blob/master/src/main/java/io/gravitee/common/util/URIUtils.java#L74
        lenient().when(request.parameters()).thenReturn(new LinkedMultiValueMap<>());
        lenient().when(request.pathInfo()).thenReturn("");
        lenient().when(request.headers()).thenReturn(requestHeaders);
        lenient().when(request.chunks()).thenReturn(Flowable.empty());

        responseHeaders = HttpHeaders.create();
        lenient().when(response.headers()).thenReturn(responseHeaders);

        configuration = new HttpProxyEndpointConnectorConfiguration();
        sharedConfiguration = new HttpProxyEndpointConnectorSharedConfiguration();

        configuration.setTarget("http://localhost:8080/team");
        cut = new HttpProxyEndpointConnector(configuration, sharedConfiguration);
    }

    static Stream<Throwable> timeoutExceptionsProvider() {
        // Read/idle timeouts keep the legacy REQUEST_TIMEOUT umbrella. Connect timeout is asserted separately as it
        // is now reclassified into its own GATEWAY_CLIENT_CONNECT_TIMEOUT key.
        return Stream.of(new NoStackTraceTimeoutException("Vertx no stack trace timeout"), ReadTimeoutException.INSTANCE);
    }

    @Test
    void should_support_sync_api() {
        assertThat(cut.supportedApi()).isEqualTo(ApiType.PROXY);
    }

    @Test
    void should_support_request_response_modes() {
        assertThat(cut.supportedModes()).containsOnly(ConnectorMode.REQUEST_RESPONSE);
    }

    @Test
    void should_return_http_proxy_id() {
        assertThat(cut.id()).isEqualTo("http-proxy");
    }

    @Test
    void should_set_status_to_zero_when_connect_is_called() {
        Map<String, ProxyConnector> mockConnectors = new ConcurrentHashMap<>();
        mockConnectors.put("http", proxyConnector);
        ReflectionTestUtils.setField(cut, "connectors", mockConnectors);

        cut.connect(ctx).test().assertComplete();

        // Verify status is set to 0
        verify(response).status(0);
    }

    @Test
    void shouldReset_ConnectionAcquiredFlag_OnEachAttempt() {
        Map<String, ProxyConnector> mockConnectors = new ConcurrentHashMap<>();
        mockConnectors.put("http", proxyConnector);
        ReflectionTestUtils.setField(cut, "connectors", mockConnectors);
        when(proxyConnector.connect(ctx)).thenReturn(Completable.never());

        cut.connect(ctx).test();

        // FailoverInvoker re-subscribes this against the same context on retry; resetting per attempt prevents a stale
        // "connection acquired" flag from a prior attempt misclassifying a retry connect-timeout as a read-timeout.
        verify(ctx).removeInternalAttribute(HttpConnector.ATTR_INTERNAL_UPSTREAM_CONNECTION_ACQUIRED);
    }

    @ParameterizedTest
    @MethodSource("timeoutExceptionsProvider")
    void shouldHandle_TimeoutExceptions_After_Connection_As_ReadTimeout(Throwable timeoutException) {
        Map<String, ProxyConnector> mockConnectors = new ConcurrentHashMap<>();
        mockConnectors.put("http", proxyConnector);
        ReflectionTestUtils.setField(cut, "connectors", mockConnectors);

        // Connection was acquired before the timeout fired: it is a backend read timeout.
        when(ctx.getInternalAttribute(HttpConnector.ATTR_INTERNAL_UPSTREAM_CONNECTION_ACQUIRED)).thenReturn(Boolean.TRUE);
        when(proxyConnector.connect(ctx)).thenReturn(Completable.error(timeoutException));
        when(ctx.interruptWith(any(ExecutionFailure.class))).thenReturn(Completable.complete());

        TestObserver<Void> testObserver = cut.connect(ctx).test();

        verify(ctx).interruptWith(failureCaptor.capture());
        ExecutionFailure capturedFailure = failureCaptor.getValue();
        assertThat(capturedFailure.statusCode()).isEqualTo(HttpStatusCode.GATEWAY_TIMEOUT_504);
        assertThat(capturedFailure.key()).isEqualTo(ConnectionFailureClassifier.READ_TIMEOUT);
        assertThat(capturedFailure.parameters()).containsEntry(ConnectionFailureClassifier.PARENT_ERROR_KEY_PARAMETER, REQUEST_TIMEOUT);

        testObserver.assertComplete();
        testObserver.assertNoErrors();
    }

    @Test
    void shouldHandle_Timeout_Before_Connection_As_ConnectTimeout() {
        Map<String, ProxyConnector> mockConnectors = new ConcurrentHashMap<>();
        mockConnectors.put("http", proxyConnector);
        ReflectionTestUtils.setField(cut, "connectors", mockConnectors);

        // No connection was acquired (flag absent): the same request-level timeout is a connection timeout, not a
        // backend read timeout — decided structurally, not from the timeout message.
        when(proxyConnector.connect(ctx)).thenReturn(Completable.error(new NoStackTraceTimeoutException("timeout")));
        when(ctx.interruptWith(any(ExecutionFailure.class))).thenReturn(Completable.complete());

        cut.connect(ctx).test().assertComplete();

        verify(ctx).interruptWith(failureCaptor.capture());
        ExecutionFailure capturedFailure = failureCaptor.getValue();
        assertThat(capturedFailure.statusCode()).isEqualTo(HttpStatusCode.GATEWAY_TIMEOUT_504);
        assertThat(capturedFailure.key()).isEqualTo(ConnectionFailureClassifier.CONNECT_TIMEOUT);
        assertThat(capturedFailure.parameters()).containsEntry(ConnectionFailureClassifier.PARENT_ERROR_KEY_PARAMETER, REQUEST_TIMEOUT);
    }

    @Test
    void shouldHandle_ConnectTimeout_With_DedicatedKey_And_RequestTimeoutParent() {
        Map<String, ProxyConnector> mockConnectors = new ConcurrentHashMap<>();
        mockConnectors.put("http", proxyConnector);
        ReflectionTestUtils.setField(cut, "connectors", mockConnectors);

        when(proxyConnector.connect(ctx)).thenReturn(Completable.error(new ConnectTimeoutException("Netty connect timeout")));
        when(ctx.interruptWith(any(ExecutionFailure.class))).thenReturn(Completable.complete());

        cut.connect(ctx).test().assertComplete();

        verify(ctx).interruptWith(failureCaptor.capture());
        ExecutionFailure capturedFailure = failureCaptor.getValue();
        assertThat(capturedFailure.statusCode()).isEqualTo(HttpStatusCode.GATEWAY_TIMEOUT_504);
        assertThat(capturedFailure.key()).isEqualTo(ConnectionFailureClassifier.CONNECT_TIMEOUT);
        assertThat(capturedFailure.parameters()).containsEntry(ConnectionFailureClassifier.PARENT_ERROR_KEY_PARAMETER, REQUEST_TIMEOUT);
    }

    @Test
    void shouldHandle_ConnectionRefused_With_DedicatedKey_And_UmbrellaParent() {
        Map<String, ProxyConnector> mockConnectors = new ConcurrentHashMap<>();
        mockConnectors.put("http", proxyConnector);
        ReflectionTestUtils.setField(cut, "connectors", mockConnectors);

        when(proxyConnector.connect(ctx)).thenReturn(Completable.error(new java.net.ConnectException("Connection refused")));
        when(ctx.interruptWith(any(ExecutionFailure.class))).thenReturn(Completable.complete());

        cut.connect(ctx).test().assertComplete();

        verify(ctx).interruptWith(failureCaptor.capture());
        ExecutionFailure capturedFailure = failureCaptor.getValue();
        assertThat(capturedFailure.statusCode()).isEqualTo(HttpStatusCode.BAD_GATEWAY_502);
        assertThat(capturedFailure.key()).isEqualTo(ConnectionFailureClassifier.CONNECTION_REFUSED);
        assertThat(capturedFailure.parameters()).containsEntry(
            ConnectionFailureClassifier.PARENT_ERROR_KEY_PARAMETER,
            GATEWAY_CLIENT_CONNECTION_ERROR
        );
    }

    @Test
    void shouldUse_HandleException_In_ErrorResumeNext() {
        Map<String, ProxyConnector> mockConnectors = new ConcurrentHashMap<>();
        mockConnectors.put("http", proxyConnector);
        ReflectionTestUtils.setField(cut, "connectors", mockConnectors);

        Throwable timeoutException = new NoStackTraceTimeoutException("timeout");
        when(ctx.getInternalAttribute(HttpConnector.ATTR_INTERNAL_UPSTREAM_CONNECTION_ACQUIRED)).thenReturn(Boolean.TRUE);
        when(proxyConnector.connect(ctx)).thenReturn(Completable.error(timeoutException));
        when(ctx.interruptWith(any(ExecutionFailure.class))).thenReturn(Completable.complete());
        TestObserver<Void> testObserver = cut.connect(ctx).test();

        testObserver.assertComplete();
        verify(ctx).interruptWith(failureCaptor.capture());
        assertThat(failureCaptor.getValue().statusCode()).isEqualTo(HttpStatusCode.GATEWAY_TIMEOUT_504);
        assertThat(failureCaptor.getValue().key()).isEqualTo(ConnectionFailureClassifier.READ_TIMEOUT);
    }

    @Test
    void shouldHandle_IOException_And_Interrupt_With_BadGatewayKey() {
        Map<String, ProxyConnector> mockConnectors = new ConcurrentHashMap<>();
        mockConnectors.put("http", proxyConnector);
        ReflectionTestUtils.setField(cut, "connectors", mockConnectors);

        Throwable badGatewayException = new IOException("Bad Gateway");
        when(proxyConnector.connect(ctx)).thenReturn(Completable.error(badGatewayException));
        when(ctx.interruptWith(any(ExecutionFailure.class))).thenReturn(Completable.complete());
        TestObserver<Void> testObserver = cut.connect(ctx).test();

        verify(ctx).interruptWith(failureCaptor.capture());
        ExecutionFailure capturedFailure = failureCaptor.getValue();
        assertThat(capturedFailure.statusCode()).isEqualTo(HttpStatusCode.BAD_GATEWAY_502);
        assertThat(capturedFailure.key()).isEqualTo(GATEWAY_CLIENT_CONNECTION_ERROR);

        testObserver.assertComplete();
        testObserver.assertNoErrors();
    }

    @Test
    void shouldClassify_clientAbortDuringResponse_whenRequestFullyReceived() {
        givenConnectorNeverCompletes();
        when(response.status()).thenReturn(0);
        when(request.ended()).thenReturn(true);

        // subscribe then dispose => connect() doOnDispose -> handleClientAbort
        cut.connect(ctx).test(true);

        verify(response).status(499);
        verify(metrics).setErrorKey(CLIENT_ABORTED_DURING_RESPONSE_ERROR);
        verify(metrics).setErrorMessage(CLIENT_ABORTED_DURING_RESPONSE_MESSAGE);
    }

    @Test
    void shouldClassify_clientAbortDuringRequest_whenRequestNotFullyReceived() {
        givenConnectorNeverCompletes();
        when(response.status()).thenReturn(0);
        when(request.ended()).thenReturn(false);

        cut.connect(ctx).test(true);

        verify(response).status(499);
        verify(metrics).setErrorKey(CLIENT_ABORTED_DURING_REQUEST_ERROR);
        verify(metrics).setErrorMessage(CLIENT_ABORTED_DURING_REQUEST_MESSAGE);
    }

    @Test
    void shouldNotClassify_clientAbort_whenBackendResponseAlreadyStarted() {
        givenConnectorNeverCompletes();
        when(response.status()).thenReturn(200);

        cut.connect(ctx).test(true);

        verify(response, never()).status(499);
        verify(metrics, never()).setErrorKey(any());
    }

    @Test
    void shouldNotOverwrite_clientAbort_whenErrorKeyAlreadySet() {
        givenConnectorNeverCompletes();
        when(response.status()).thenReturn(0);
        when(metrics.getErrorKey()).thenReturn("CLIENT_ABORTED_TCP_RESET"); // set earlier by the gateway HTTP layer

        cut.connect(ctx).test(true);

        verify(response).status(499);
        verify(metrics, never()).setErrorKey(CLIENT_ABORTED_DURING_RESPONSE_ERROR);
        verify(metrics, never()).setErrorKey(CLIENT_ABORTED_DURING_REQUEST_ERROR);
    }

    @Test
    void shouldNotOverwrite_clientAbort_whenFailureAlreadySet() {
        givenConnectorNeverCompletes();
        when(response.status()).thenReturn(0);
        when(metrics.getFailure()).thenReturn(new Diagnostic("GATEWAY_OAUTH2_ACCESS_DENIED", "denied", "SECURITY", "oauth2"));

        cut.connect(ctx).test(true);

        verify(response).status(499);
        verify(metrics, never()).setErrorKey(any());
    }

    private void givenConnectorNeverCompletes() {
        Map<String, ProxyConnector> mockConnectors = new ConcurrentHashMap<>();
        mockConnectors.put("http", proxyConnector);
        ReflectionTestUtils.setField(cut, "connectors", mockConnectors);
        when(proxyConnector.connect(ctx)).thenReturn(Completable.never());
    }

    @Test
    void shouldPropagate_InterruptionFailureException() {
        Map<String, ProxyConnector> mockConnectors = new ConcurrentHashMap<>();
        mockConnectors.put("http", proxyConnector);
        ReflectionTestUtils.setField(cut, "connectors", mockConnectors);

        InterruptionFailureException interruptionFailureException = new InterruptionFailureException(new ExecutionFailure());
        when(proxyConnector.connect(ctx)).thenReturn(Completable.error(interruptionFailureException));

        cut.connect(ctx).test();

        verify(ctx, never()).interruptWith(any(ExecutionFailure.class));
    }

    @Test
    void should_rewrite_server_null_in_timeout_error_message() {
        Map<String, ProxyConnector> mockConnectors = new ConcurrentHashMap<>();
        mockConnectors.put("http", proxyConnector);
        ReflectionTestUtils.setField(cut, "connectors", mockConnectors);

        NoStackTraceTimeoutException timeoutException = new NoStackTraceTimeoutException(
            "The timeout period of 10000ms has been exceeded while executing GET /late for server null"
        );
        when(ctx.getInternalAttribute(HttpConnector.ATTR_INTERNAL_UPSTREAM_CONNECTION_ACQUIRED)).thenReturn(Boolean.TRUE);
        when(proxyConnector.connect(ctx)).thenReturn(Completable.error(timeoutException));
        when(ctx.interruptWith(any(ExecutionFailure.class))).thenReturn(Completable.complete());
        when(metrics.getEndpoint()).thenReturn("https://test34.free.beeceptor.com/late");

        TestObserver<Void> testObserver = cut.connect(ctx).test();

        verify(ctx).interruptWith(failureCaptor.capture());
        ExecutionFailure capturedFailure = failureCaptor.getValue();
        assertThat(capturedFailure.statusCode()).isEqualTo(HttpStatusCode.GATEWAY_TIMEOUT_504);
        assertThat(capturedFailure.key()).isEqualTo(ConnectionFailureClassifier.READ_TIMEOUT);
        assertThat(capturedFailure.cause().getMessage()).isEqualTo(
            "The timeout period of 10000ms has been exceeded while executing GET /late for endpoint https://test34.free.beeceptor.com/late"
        );

        testObserver.assertComplete();
        testObserver.assertNoErrors();
    }

    @Test
    void should_mask_the_query_values_in_timeout_error_message() {
        Map<String, ProxyConnector> mockConnectors = new ConcurrentHashMap<>();
        mockConnectors.put("http", proxyConnector);
        ReflectionTestUtils.setField(cut, "connectors", mockConnectors);

        NoStackTraceTimeoutException timeoutException = new NoStackTraceTimeoutException(
            "The timeout period of 10000ms has been exceeded while executing GET /late?api-key=secret for server null"
        );
        when(ctx.getInternalAttribute(HttpConnector.ATTR_INTERNAL_UPSTREAM_CONNECTION_ACQUIRED)).thenReturn(Boolean.TRUE);
        when(proxyConnector.connect(ctx)).thenReturn(Completable.error(timeoutException));
        when(ctx.interruptWith(any(ExecutionFailure.class))).thenReturn(Completable.complete());
        when(metrics.getEndpoint()).thenReturn("https://backend.example.com/late?api-key=secret");

        cut.connect(ctx).test().assertComplete();

        verify(ctx).interruptWith(failureCaptor.capture());
        ExecutionFailure capturedFailure = failureCaptor.getValue();
        assertThat(capturedFailure.statusCode()).isEqualTo(HttpStatusCode.GATEWAY_TIMEOUT_504);
        assertThat(capturedFailure.key()).isEqualTo(ConnectionFailureClassifier.READ_TIMEOUT);
        assertThat(capturedFailure.cause())
            .isInstanceOf(NoStackTraceTimeoutException.class)
            .hasMessage(
                "The timeout period of 10000ms has been exceeded while executing GET /late?api-key=*** for endpoint https://backend.example.com/late?api-key=***"
            );
    }

    @Nested
    class ConnectTest {

        private HttpClientFactory spyHttpClientFactory;
        private GrpcHttpClientFactory spyGrpcHttpClientFactory;
        private WebSocketClientFactory spyWebSocketClientFactory;

        @Mock
        private HttpClient mockHttpClient;

        @Mock
        private io.vertx.core.http.HttpClient mockDelegateHttpClient;

        @Mock
        private WebSocketClient mockWebSocketClient;

        @BeforeEach
        public void init() {
            when(request.method()).thenReturn(HttpMethod.GET);
            injectSpyIntoEndpointConnector(cut);
        }

        private void injectSpyIntoEndpointConnector(HttpProxyEndpointConnector cut) {
            spyHttpClientFactory = spy((HttpClientFactory) ReflectionTestUtils.getField(cut, "httpClientFactory"));
            lenient().doReturn(mockHttpClient).when(spyHttpClientFactory).getOrBuildHttpClient(any(), any(), any());
            lenient().when(mockHttpClient.getDelegate()).thenReturn(mockDelegateHttpClient);
            ReflectionTestUtils.setField(cut, "httpClientFactory", spyHttpClientFactory);
            spyGrpcHttpClientFactory = spy((GrpcHttpClientFactory) ReflectionTestUtils.getField(cut, "grpcHttpClientFactory"));
            lenient().doReturn(mockHttpClient).when(spyGrpcHttpClientFactory).getOrBuildHttpClient(any(), any(), any());
            ReflectionTestUtils.setField(cut, "grpcHttpClientFactory", spyGrpcHttpClientFactory);
            spyWebSocketClientFactory = spy((WebSocketClientFactory) ReflectionTestUtils.getField(cut, "webSocketClientFactory"));
            lenient().doReturn(mockWebSocketClient).when(spyWebSocketClientFactory).getOrBuildWebSocketClient(any(), any(), any());
            ReflectionTestUtils.setField(cut, "webSocketClientFactory", spyWebSocketClientFactory);
        }

        @Test
        void should_use_grpc_client_factory_with_grpc() {
            // we nee to create a dedicated endpoint here as the evaluation of the configuration target
            // to detect if the URL start by grpc is done once in the constructor
            configuration.setTarget("grpc://target");
            var cut = new HttpProxyEndpointConnector(configuration, sharedConfiguration);
            injectSpyIntoEndpointConnector(cut);

            // We don't want to test the request itself just that the correct factory is used
            when(mockDelegateHttpClient.request(any(RequestOptions.class))).thenReturn(Future.failedFuture(new IllegalStateException()));
            cut.connect(ctx).onErrorComplete(IllegalStateException.class::isInstance).test().assertComplete();

            ArgumentCaptor<HttpProxyEndpointConnectorSharedConfiguration> sharedConfigurationCaptor = ArgumentCaptor.forClass(
                HttpProxyEndpointConnectorSharedConfiguration.class
            );
            verify(spyGrpcHttpClientFactory).getOrBuildHttpClient(any(), any(), sharedConfigurationCaptor.capture());
            verify(spyHttpClientFactory, never()).getOrBuildHttpClient(any(), any(), any());

            HttpProxyEndpointConnectorSharedConfiguration config = sharedConfigurationCaptor.getValue();

            // Check HTTP/2 default values.
            assertThat(config.getHttpOptions().getHttp2MultiplexingLimit()).isEqualTo(-1);
            assertThat(config.getHttpOptions().getHttp2ConnectionWindowSize()).isEqualTo(-1);
            assertThat(config.getHttpOptions().getHttp2StreamWindowSize()).isEqualTo(-1);
            assertThat(config.getHttpOptions().getHttp2MaxFrameSize()).isEqualTo(16384);
        }

        @Test
        void should_use_grpc_client_factory_with_grpc_and_customize_http2_settings() {
            // we nee to create a dedicated endpoint here as the evaluation of the configuration target
            // to detect if the URL start by grpc is done once in the constructor
            configuration.setTarget("grpc://target");
            sharedConfiguration.getHttpOptions().setHttp2MultiplexingLimit(13);
            sharedConfiguration.getHttpOptions().setHttp2ConnectionWindowSize(128000);
            sharedConfiguration.getHttpOptions().setHttp2StreamWindowSize(72000);
            sharedConfiguration.getHttpOptions().setHttp2MaxFrameSize(32000);

            var cut = new HttpProxyEndpointConnector(configuration, sharedConfiguration);
            injectSpyIntoEndpointConnector(cut);

            // We don't want to test the request itself just that the correct factory is used
            when(mockDelegateHttpClient.request(any(RequestOptions.class))).thenReturn(Future.failedFuture(new IllegalStateException()));
            cut.connect(ctx).onErrorComplete(IllegalStateException.class::isInstance).test().assertComplete();

            ArgumentCaptor<HttpProxyEndpointConnectorSharedConfiguration> sharedConfigurationCaptor = ArgumentCaptor.forClass(
                HttpProxyEndpointConnectorSharedConfiguration.class
            );
            verify(spyGrpcHttpClientFactory).getOrBuildHttpClient(any(), any(), sharedConfigurationCaptor.capture());
            verify(spyHttpClientFactory, never()).getOrBuildHttpClient(any(), any(), any());

            HttpProxyEndpointConnectorSharedConfiguration config = sharedConfigurationCaptor.getValue();

            // Check HTTP/2 values have been taken into account when creating the client.
            assertThat(config.getHttpOptions().getHttp2MultiplexingLimit()).isEqualTo(13);
            assertThat(config.getHttpOptions().getHttp2ConnectionWindowSize()).isEqualTo(128000);
            assertThat(config.getHttpOptions().getHttp2StreamWindowSize()).isEqualTo(72000);
            assertThat(config.getHttpOptions().getHttp2MaxFrameSize()).isEqualTo(32000);
        }

        @Test
        void should_use_websocket_client_factory_with_ws() {
            // We don't want to test the request itself just that the correct factory is used
            when(mockWebSocketClient.rxConnect(any(WebSocketConnectOptions.class))).thenThrow(new IllegalStateException());
            when(request.isWebSocket()).thenReturn(true);

            // connect will throw an exception
            cut
                .connect(ctx)
                .onErrorComplete(throwable -> throwable instanceof IllegalStateException)
                .test()
                .assertComplete();
            verify(spyWebSocketClientFactory).getOrBuildWebSocketClient(any(), any(), any());
            verify(spyHttpClientFactory, never()).getOrBuildHttpClient(any(), any(), any());
            verify(spyGrpcHttpClientFactory, never()).getOrBuildHttpClient(any(), any(), any());
            verify(request).isWebSocket();
        }

        @Test
        void should_use_http_client_factory() {
            // We don't want to test the request itself just that the correct factory is used
            when(mockDelegateHttpClient.request(any(RequestOptions.class))).thenReturn(Future.failedFuture(new IllegalStateException()));
            cut
                .connect(ctx)
                .onErrorComplete(throwable -> throwable instanceof IllegalStateException)
                .test()
                .assertComplete();
            verify(spyHttpClientFactory).getOrBuildHttpClient(any(), any(), any());
            verify(spyGrpcHttpClientFactory, never()).getOrBuildHttpClient(any(), any(), any());
            verify(spyWebSocketClientFactory, never()).getOrBuildWebSocketClient(any(), any(), any());
        }

        @Test
        void should_report_a_connect_timeout_when_the_retried_attempt_times_out_before_acquiring_a_connection() {
            givenContextStoringInternalAttributes();
            when(ctx.withLogger(any())).thenReturn(mock(Logger.class));

            final HttpClientRequest pooledUpstreamRequest = mock(HttpClientRequest.class);
            when(pooledUpstreamRequest.send()).thenReturn(Future.failedFuture(new HttpClosedException("Connection was closed")));
            // First attempt takes a pooled connection the peer then closes without answering, which is what makes the
            // connector retry; the retried attempt never gets a connection of its own before the timeout fires.
            when(mockDelegateHttpClient.request(any(RequestOptions.class)))
                .thenReturn(Future.succeededFuture(pooledUpstreamRequest))
                .thenReturn(
                    Future.failedFuture(
                        new NoStackTraceTimeoutException("The timeout period of 10000ms has been exceeded while executing GET /team")
                    )
                );

            cut.connect(ctx).test().assertComplete();

            verify(ctx).interruptWith(failureCaptor.capture());
            final ExecutionFailure capturedFailure = failureCaptor.getValue();
            assertThat(capturedFailure.statusCode()).isEqualTo(HttpStatusCode.GATEWAY_TIMEOUT_504);
            assertThat(capturedFailure.key()).isEqualTo(ConnectionFailureClassifier.CONNECT_TIMEOUT);
            assertThat(capturedFailure.parameters()).containsEntry(ConnectionFailureClassifier.PARENT_ERROR_KEY_PARAMETER, REQUEST_TIMEOUT);
        }

        private void givenContextStoringInternalAttributes() {
            final Map<String, Object> internalAttributes = new ConcurrentHashMap<>();
            when(ctx.getInternalAttribute(anyString())).thenAnswer(invocation -> internalAttributes.get(invocation.getArgument(0)));
            doAnswer(invocation -> {
                internalAttributes.put(invocation.getArgument(0), invocation.getArgument(1));
                return null;
            })
                .when(ctx)
                .setInternalAttribute(anyString(), any());
            doAnswer(invocation -> {
                internalAttributes.remove(invocation.getArgument(0));
                return null;
            })
                .when(ctx)
                .removeInternalAttribute(anyString());
        }
    }
}
