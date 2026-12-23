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
package io.gravitee.plugin.endpoint.http.proxy.connector;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.any;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.ok;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.put;
import static com.github.tomakehurst.wiremock.client.WireMock.putRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.request;
import static com.github.tomakehurst.wiremock.client.WireMock.requestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.serverError;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static io.gravitee.gateway.api.http.HttpHeaderNames.CONTENT_LENGTH;
import static io.gravitee.gateway.api.http.HttpHeaderNames.HOST;
import static io.gravitee.gateway.api.http.HttpHeaderNames.TRANSFER_ENCODING;
import static io.gravitee.gateway.reactive.api.context.ContextAttributes.ATTR_REQUEST_ENDPOINT;
import static io.vertx.core.http.HttpHeaders.headers;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.longThat;
import static org.mockito.Mockito.after;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import com.github.tomakehurst.wiremock.http.Fault;
import com.github.tomakehurst.wiremock.matching.EqualToPattern;
import com.github.tomakehurst.wiremock.matching.RequestPatternBuilder;
import com.github.tomakehurst.wiremock.stubbing.Scenario;
import com.github.tomakehurst.wiremock.verification.LoggedRequest;
import io.gravitee.common.http.HttpHeader;
import io.gravitee.common.http.HttpMethod;
import io.gravitee.common.http.HttpStatusCode;
import io.gravitee.common.http.HttpVersion;
import io.gravitee.common.util.LinkedMultiValueMap;
import io.gravitee.el.TemplateEngine;
import io.gravitee.gateway.api.buffer.Buffer;
import io.gravitee.gateway.api.http.HttpHeaders;
import io.gravitee.gateway.http.vertx.VertxHttpHeaders;
import io.gravitee.gateway.reactive.api.ExecutionFailure;
import io.gravitee.gateway.reactive.api.context.DeploymentContext;
import io.gravitee.gateway.reactive.api.context.InternalContextAttributes;
import io.gravitee.gateway.reactive.api.context.http.HttpExecutionContext;
import io.gravitee.gateway.reactive.api.context.http.HttpRequest;
import io.gravitee.gateway.reactive.api.context.http.HttpResponse;
import io.gravitee.gateway.reactive.api.tracing.Tracer;
import io.gravitee.gateway.reactive.http.vertx.VertxHttpServerResponse;
import io.gravitee.node.api.configuration.Configuration;
import io.gravitee.node.api.opentelemetry.Span;
import io.gravitee.node.opentelemetry.tracer.noop.NoOpTracer;
import io.gravitee.plugin.configurations.http.ProtocolVersion;
import io.gravitee.plugin.endpoint.http.proxy.client.HttpClientFactory;
import io.gravitee.plugin.endpoint.http.proxy.configuration.HttpProxyEndpointConnectorConfiguration;
import io.gravitee.plugin.endpoint.http.proxy.configuration.HttpProxyEndpointConnectorSharedConfiguration;
import io.gravitee.plugin.endpoint.http.proxy.failure.ConnectionFailureClassifier;
import io.gravitee.reporter.api.v4.metric.Metrics;
import io.netty.handler.codec.http2.Http2Error;
import io.reactivex.rxjava3.core.Completable;
import io.reactivex.rxjava3.core.Flowable;
import io.reactivex.rxjava3.core.FlowableTransformer;
import io.reactivex.rxjava3.core.Single;
import io.reactivex.rxjava3.observers.TestObserver;
import io.reactivex.rxjava3.subscribers.TestSubscriber;
import io.vertx.core.Context;
import io.vertx.core.http.HttpClosedException;
import io.vertx.core.http.HttpConnection;
import io.vertx.core.impl.NoStackTraceTimeoutException;
import io.vertx.core.internal.VertxInternal;
import io.vertx.core.net.NetServerOptions;
import io.vertx.core.net.NetSocket;
import io.vertx.core.net.impl.ConnectionBase;
import io.vertx.rxjava3.core.Vertx;
import io.vertx.rxjava3.core.http.HttpClientRequest;
import io.vertx.rxjava3.core.http.HttpServer;
import io.vertx.rxjava3.core.http.HttpServerResponse;
import io.vertx.rxjava3.core.net.NetServer;
import io.vertx.rxjava3.impl.ReadStreamSubscriber;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.channels.ClosedChannelException;
import java.time.Instant;
import java.util.Arrays;
import java.util.ConcurrentModificationException;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.quality.Strictness;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * @author Guillaume LAMIRAND (guillaume.lamirand at graviteesource.com)
 * @author GraviteeSource Team
 */
@ExtendWith(MockitoExtension.class)
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class HttpConnectorTest {

    protected static final String REQUEST_BODY = "Post body content";
    protected static final String REQUEST_BODY_CHUNK1 = "Post ";
    protected static final String REQUEST_BODY_CHUNK2 = "body chunk ";
    protected static final String REQUEST_BODY_CHUNK3 = "content";

    protected static final int REQUEST_BODY_LENGTH = REQUEST_BODY.getBytes().length;
    protected static final String BACKEND_RESPONSE_BODY = "response from backend";
    public static final int TIMEOUT_SECONDS = 60;
    /** Time already spent on the endpoint when the connector takes over, so a measured duration is provably ≥ it. */
    private static final long BACKEND_ELAPSED_NS = TimeUnit.MILLISECONDS.toNanos(100);
    private static final String ERROR_ENDPOINT = "/error";
    /** Target URI as the connector resolved it, only ever reported in the technical log. */
    private static final String UPSTREAM_TARGET = "http://backend:8080/team";
    /** Silence unknown: keeps the message free of any timing claim, for the cases that do not test the timing. */
    private static final long NO_SILENCE_MEASURED = -1;
    /** No Content-Length on the response: the body is framed by the stream, so its expected size is unknown. */
    private static final long NO_CONTENT_LENGTH_ANNOUNCED = -1;
    private static final long NO_BYTES_COUNTED = 0;
    /**
     * Path of the stubs that answer late. Their serve outlives the test that started it and re-enters the request
     * journal after the class-level reset, so it is kept off the path every other test counts requests on.
     */
    private static final String SLOW_ENDPOINT = "/slow";
    private static final int BACKEND_FIXED_DELAY_MS = 2_000;
    private static final long READ_TIMEOUT_MS = 500;
    private static final long NO_FURTHER_REQUEST_WINDOW_MS = 1_000;
    private static final long REQUEST_JOURNAL_POLL_INTERVAL_MS = 10;
    /** Port nothing listens on, to exercise a connection that cannot be acquired. */
    private static final int UNBOUND_PORT = 1;
    /**
     * How long to let doFinally's action land. Draining the chunks returns as soon as the subscriber sees the terminal
     * signal, which doFinally propagates before running its own action — so the measure is set just after, on a
     * schedule the test does not control.
     */
    private static final long VERIFY_TIMEOUT_MS = 5_000;
    private static final String POOLED_CONNECTION_SCENARIO = "pooled keep-alive connection";
    private static final String PEER_CLOSED_THE_POOLED_CONNECTION = "peer closed the pooled connection";
    private static final String PEER_ACCEPTS_A_FRESH_CONNECTION = "peer accepts a fresh connection";
    // A few chunks more than the client response queue holds: the end of the body is still waiting in the paused
    // connection when the close is read. A much larger body leaves its end in the socket buffers instead, where the
    // close is only read after the whole body went through, and the test passes without the fix.
    private static final int CLOSE_AFTER_BODY_SIZE = 147_456;
    private static final int CLOSE_AFTER_BODY_ATTEMPTS = 10;
    private static final int EVENT_LOOP_LOAD_BURST = 5_000;
    private static final long SLOW_CLIENT_DELAY_PER_CHUNK_MS = 5;
    private static final int BACKPRESSURE_CHUNK_SIZE = 8_192;
    // Well above the loopback socket buffers of both peers even when autotuned, so a paused reader leaves the backend
    // stuck on a full write queue long before the whole body is written.
    private static final int BACKPRESSURE_BODY_SIZE = 32 * 1_048_576;
    private static final long NO_FURTHER_CHUNK_WINDOW_MS = 500;
    private static final long CLIENT_STREAM_BODY_TIMEOUT_SECONDS = 10;
    private static final int HTTP2_BODY_SIZE = 1_048_576;
    private static final long HTTP2_BODY_TIMEOUT_SECONDS = 5;
    private static WireMockServer wiremock;
    private static Vertx vertx;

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
    private Tracer tracer;

    private HttpHeaders requestHeaders;
    private HttpHeaders responseHeaders;
    private HttpProxyEndpointConnectorConfiguration configuration;
    private HttpProxyEndpointConnectorSharedConfiguration sharedConfiguration;
    private HttpConnector cut;
    private final TestSubscriber<Buffer> responseChunks = new TestSubscriber<>();

    @BeforeAll
    static void setup() {
        wiremock = new WireMockServer(wireMockConfig().dynamicPort().dynamicHttpsPort());
        wiremock.start();
        vertx = Vertx.vertx();
    }

    @AfterAll
    static void tearDown() {
        wiremock.stop();
        vertx.close().blockingAwait(TIMEOUT_SECONDS, TimeUnit.SECONDS);
    }

    @BeforeEach
    void init() {
        lenient().when(deploymentCtx.getTemplateEngine()).thenReturn(templateEngine);

        lenient().when(ctx.request()).thenReturn(request);
        lenient().when(ctx.response()).thenReturn(response);
        lenient().when(ctx.metrics()).thenReturn(metrics);
        lenient().when(ctx.getTracer()).thenReturn(new Tracer(null, new NoOpTracer()));
        // withLogger is a default method on the context interface returning the delegate it is given; Mockito stubs
        // default methods to null, which would NPE any logging path under test.
        lenient()
            .when(ctx.withLogger(any(Logger.class)))
            .thenAnswer(invocation -> invocation.getArgument(0));

        requestHeaders = HttpHeaders.create();
        // request.parameters() can't be null. See https://github.com/gravitee-io/gravitee-common/blob/master/src/main/java/io/gravitee/common/util/URIUtils.java#L74
        lenient().when(request.parameters()).thenReturn(new LinkedMultiValueMap<>());
        lenient().when(request.pathInfo()).thenReturn("");
        lenient().when(request.headers()).thenReturn(requestHeaders);
        lenient().when(request.chunks()).thenReturn(Flowable.empty());

        responseHeaders = HttpHeaders.create();
        lenient().when(response.headers()).thenReturn(responseHeaders);

        lenient().when(ctx.getComponent(Vertx.class)).thenReturn(vertx);
        lenient().when(ctx.getComponent(Configuration.class)).thenReturn(mock(Configuration.class));

        configuration = new HttpProxyEndpointConnectorConfiguration();
        configuration.setTarget("http://localhost:" + wiremock.port() + "/team");
        sharedConfiguration = new HttpProxyEndpointConnectorSharedConfiguration();
        cut = new HttpConnector(configuration, sharedConfiguration, new HttpClientFactory());
    }

    @AfterEach
    void cleanUp() {
        // One server for the whole class, reset between tests: it was init() replacing the static field on every test
        // that leaked servers, not the class-level server itself. Resetting clears both the stubs and the request
        // journal, which is all the isolation these tests need, and saves 31 server lifecycles per run.
        wiremock.resetAll();
    }

    @Test
    void should_execute_get_request() throws InterruptedException {
        when(request.method()).thenReturn(HttpMethod.GET);

        wiremock.stubFor(get("/team").willReturn(ok(BACKEND_RESPONSE_BODY)));

        final TestObserver<Void> obs = cut.connect(ctx).test();

        assertNoTimeout(obs);
        obs.assertComplete();

        wiremock.verify(1, getRequestedFor(urlPathEqualTo("/team")));
        // Once the upstream connection/stream is acquired, the flag is set so a later timeout is classified as a read
        // timeout rather than a connect timeout (APIM-12769). A refactor dropping the doOnSuccess must fail here.
        verify(ctx).setInternalAttribute(HttpConnector.ATTR_INTERNAL_UPSTREAM_CONNECTION_ACQUIRED, Boolean.TRUE);
    }

    @Test
    void should_record_backend_connection_reset_on_metrics_when_response_stream_fails() {
        when(metrics.getErrorKey()).thenReturn(null);

        cut.recordBackendResponseStreamFailure(
            ctx,
            UPSTREAM_TARGET,
            NO_SILENCE_MEASURED,
            NO_BYTES_COUNTED,
            NO_CONTENT_LENGTH_ANNOUNCED,
            new IOException("Connection reset by peer")
        );

        // A reset is a genuine backend fault, so it keeps its own key: only a clean close mid-body is re-keyed.
        verify(metrics).setErrorKey("GATEWAY_CLIENT_CONNECTION_RESET");
        verify(metrics).setErrorMessage("The backend ended the response body before it was complete (Connection reset by peer)");
        // Status was already committed before streaming, so it must not be touched.
        verify(response, never()).status(anyInt());
        verify(ctx, never()).warnWith(any());
    }

    @Test
    void should_not_overwrite_an_already_recorded_error_on_response_stream_failure() {
        when(metrics.getErrorKey()).thenReturn("CLIENT_ABORTED_DURING_RESPONSE_ERROR");

        cut.recordBackendResponseStreamFailure(
            ctx,
            UPSTREAM_TARGET,
            NO_SILENCE_MEASURED,
            NO_BYTES_COUNTED,
            NO_CONTENT_LENGTH_ANNOUNCED,
            new IOException("Connection reset by peer")
        );

        verify(metrics, never()).setErrorKey(anyString());
        verify(metrics, never()).setErrorMessage(anyString());
        verify(ctx, never()).warnWith(any());
        // Preserving the recorded key must not make the upstream failure disappear from the logs: it is the only
        // trace left of a body that was cut short.
        verify(ctx).withLogger(any(Logger.class));
    }

    @Test
    void should_keep_the_query_values_out_of_the_stream_failure_log_line() {
        when(metrics.getErrorKey()).thenReturn(null);
        final var logger = ((LoggerContext) LoggerFactory.getILoggerFactory()).getLogger(HttpConnector.class);
        final ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            cut.recordBackendResponseStreamFailure(
                ctx,
                "http://backend:8080/team?api-key=secret",
                NO_SILENCE_MEASURED,
                NO_BYTES_COUNTED,
                NO_CONTENT_LENGTH_ANNOUNCED,
                new IOException("Connection reset by peer")
            );
        } finally {
            logger.detachAppender(appender);
        }

        assertThat(appender.list)
            .singleElement()
            .satisfies(event -> {
                assertThat(event.getLevel()).isEqualTo(Level.WARN);
                assertThat(event.getFormattedMessage()).contains("target=http://backend:8080/team?api-key=***").doesNotContain("secret");
            });
    }

    @Test
    void should_keep_the_query_values_of_a_timeout_out_of_the_stream_failure_log_line_and_diagnostic() {
        when(metrics.getErrorKey()).thenReturn(null);
        final var logger = ((LoggerContext) LoggerFactory.getILoggerFactory()).getLogger(HttpConnector.class);
        final ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            cut.recordBackendResponseStreamFailure(
                ctx,
                "http://backend:8080/team?api-key=secret",
                NO_SILENCE_MEASURED,
                NO_BYTES_COUNTED,
                NO_CONTENT_LENGTH_ANNOUNCED,
                new NoStackTraceTimeoutException(
                    "The timeout period of 10000ms has been exceeded while executing GET /team?api-key=secret for server backend:8080"
                )
            );
        } finally {
            logger.detachAppender(appender);
        }

        assertThat(appender.list)
            .singleElement()
            .satisfies(event -> {
                assertThat(event.getFormattedMessage()).contains("GET /team?api-key=***").doesNotContain("secret");
                assertThat(event.getThrowableProxy().getClassName()).isEqualTo(NoStackTraceTimeoutException.class.getName());
                assertThat(event.getThrowableProxy().getMessage()).contains("GET /team?api-key=***").doesNotContain("secret");
            });
        verify(metrics).setErrorKey(ConnectionFailureClassifier.READ_TIMEOUT);
        verify(metrics).setErrorMessage(argThat(message -> message.contains("/team?api-key=***") && !message.contains("secret")));
    }

    @Test
    void should_report_a_stream_cut_short_under_its_own_key_rather_than_as_a_connection_failure() {
        when(metrics.getErrorKey()).thenReturn(null);

        cut.recordBackendResponseStreamFailure(
            ctx,
            UPSTREAM_TARGET,
            NO_SILENCE_MEASURED,
            NO_BYTES_COUNTED,
            NO_CONTENT_LENGTH_ANNOUNCED,
            new HttpClosedException("Connection was closed")
        );

        // The caller already received status and headers, so this is a truncated response, not a failed request:
        // reporting it as GATEWAY_CLIENT_CONNECTION_CLOSED is what makes streaming APIs look like they are failing.
        verify(metrics).setErrorKey("GATEWAY_CLIENT_STREAM_ENDED_EARLY");
        verify(response, never()).status(anyInt());
    }

    @Test
    void should_report_a_stream_cut_short_through_metrics_only_and_not_as_a_second_diagnostic() {
        when(metrics.getErrorKey()).thenReturn(null);

        cut.recordBackendResponseStreamFailure(
            ctx,
            UPSTREAM_TARGET,
            NO_SILENCE_MEASURED,
            NO_BYTES_COUNTED,
            NO_CONTENT_LENGTH_ANNOUNCED,
            new HttpClosedException("Connection was closed")
        );

        // The reporter already turns errorKey/errorMessage into the Diagnostic carried by the metrics, attributed to
        // the ENDPOINT component. Raising an ExecutionWarn on top would emit a duplicate for the very same event —
        // and one attributed to "Unknown component", the endpoint scope being closed by the time the body streams.
        verify(ctx, never()).warnWith(any());
    }

    @Test
    void should_blame_the_gateway_idle_timeout_when_the_upstream_silence_matches_it() {
        when(metrics.getErrorKey()).thenReturn(null);
        // Vert.x applies idleTimeout truncated to the second, so 12_200 ms actually fires at 12_000 ms.
        sharedConfiguration.getHttpOptions().setIdleTimeout(12_200);
        sharedConfiguration.getHttpOptions().setReadTimeout(24_000);

        cut.recordBackendResponseStreamFailure(
            ctx,
            UPSTREAM_TARGET,
            12_000,
            NO_BYTES_COUNTED,
            NO_CONTENT_LENGTH_ANNOUNCED,
            new HttpClosedException("Connection was closed")
        );

        assertThat(errorMessageRecorded())
            .contains("having received nothing from it for the last 12000 ms")
            .contains("This matches the endpoint idleTimeout (12200 ms, applied as 12000 ms)")
            .contains("the gateway itself likely closed this connection")
            // readTimeout longer than idleTimeout can never fire — the misconfiguration behind the whole symptom.
            .contains("readTimeout (24000 ms) is not shorter than idleTimeout");
    }

    @Test
    void should_blame_the_idle_timeout_on_the_silence_even_when_the_exchange_lasted_much_longer() {
        when(metrics.getErrorKey()).thenReturn(null);
        sharedConfiguration.getHttpOptions().setIdleTimeout(12_200);
        sharedConfiguration.getHttpOptions().setReadTimeout(24_000);
        // A stream that trickled for ten minutes before going quiet: the idle timer restarts on every byte, so only
        // the trailing silence can be compared to it. Matching on the total elapsed time would never fire here.
        when(metrics.timestamp()).thenReturn(Instant.now().minusMillis(600_000));

        cut.recordBackendResponseStreamFailure(
            ctx,
            UPSTREAM_TARGET,
            12_000,
            NO_BYTES_COUNTED,
            NO_CONTENT_LENGTH_ANNOUNCED,
            new HttpClosedException("Connection was closed")
        );

        assertThat(errorMessageRecorded()).contains("This matches the endpoint idleTimeout (12200 ms, applied as 12000 ms)");
    }

    @Test
    void should_not_blame_the_idle_timeout_when_the_silence_is_far_from_it() {
        when(metrics.getErrorKey()).thenReturn(null);
        sharedConfiguration.getHttpOptions().setIdleTimeout(12_200);
        sharedConfiguration.getHttpOptions().setReadTimeout(24_000);

        cut.recordBackendResponseStreamFailure(
            ctx,
            UPSTREAM_TARGET,
            3_000,
            NO_BYTES_COUNTED,
            NO_CONTENT_LENGTH_ANNOUNCED,
            new HttpClosedException("Connection was closed")
        );

        // Scattered durations point at the backend: claiming a timeout match here would send operators the wrong way.
        assertThat(errorMessageRecorded()).doesNotContain("idleTimeout").contains("having received nothing from it for the last 3000 ms");
    }

    @Test
    void should_not_suggest_lowering_read_timeout_when_it_is_already_below_the_idle_timeout() {
        when(metrics.getErrorKey()).thenReturn(null);
        sharedConfiguration.getHttpOptions().setIdleTimeout(12_200);
        sharedConfiguration.getHttpOptions().setReadTimeout(8_000);

        cut.recordBackendResponseStreamFailure(
            ctx,
            UPSTREAM_TARGET,
            12_000,
            NO_BYTES_COUNTED,
            NO_CONTENT_LENGTH_ANNOUNCED,
            new HttpClosedException("Connection was closed")
        );

        assertThat(errorMessageRecorded()).contains("This matches the endpoint idleTimeout").doesNotContain("readTimeout");
    }

    @Test
    void should_not_report_a_failure_when_the_backend_delivered_every_announced_byte() {
        // No stubbing of getErrorKey: the early return fires before the metrics are ever consulted.

        // The backend wrote all 2048 bytes it announced, then closed abruptly instead of cleanly. The caller holds a
        // complete response, so raising an error here would flag an exchange that lost nothing.
        cut.recordBackendResponseStreamFailure(
            ctx,
            UPSTREAM_TARGET,
            NO_SILENCE_MEASURED,
            2_048,
            2_048,
            new HttpClosedException("Connection was closed")
        );

        verify(metrics, never()).setErrorKey(anyString());
        verify(metrics, never()).setErrorMessage(anyString());
        verify(ctx, never()).warnWith(any());
        verify(response, never()).status(anyInt());
    }

    @Test
    void should_not_report_a_failure_when_more_bytes_arrived_than_announced() {
        // Same as above: nothing is read from the metrics on this path.

        // A body longer than advertised is a backend framing bug, but nothing was lost on the way to the caller.
        cut.recordBackendResponseStreamFailure(
            ctx,
            UPSTREAM_TARGET,
            NO_SILENCE_MEASURED,
            4_096,
            2_048,
            new HttpClosedException("Connection was closed")
        );

        verify(metrics, never()).setErrorKey(anyString());
    }

    @Test
    void should_name_the_missing_bytes_when_the_body_was_actually_truncated() {
        when(metrics.getErrorKey()).thenReturn(null);

        cut.recordBackendResponseStreamFailure(
            ctx,
            UPSTREAM_TARGET,
            NO_SILENCE_MEASURED,
            1_500,
            4_000,
            new HttpClosedException("Connection was closed")
        );

        verify(metrics).setErrorKey("GATEWAY_CLIENT_STREAM_ENDED_EARLY");
        // The shortfall makes the data loss measurable instead of merely asserted.
        assertThat(errorMessageRecorded()).contains("1500 of the 4000 announced bytes were received, so 2500 are missing");
    }

    @Test
    void should_still_report_a_truncation_when_the_backend_announced_no_content_length() {
        when(metrics.getErrorKey()).thenReturn(null);

        // A chunked response carries no Content-Length, so nothing can be compared. It loses nothing by it: the
        // stream only breaks because the terminal chunk never came, which is the truncation itself.
        cut.recordBackendResponseStreamFailure(
            ctx,
            UPSTREAM_TARGET,
            NO_SILENCE_MEASURED,
            1_500,
            NO_CONTENT_LENGTH_ANNOUNCED,
            new HttpClosedException("Connection was closed")
        );

        verify(metrics).setErrorKey("GATEWAY_CLIENT_STREAM_ENDED_EARLY");
        assertThat(errorMessageRecorded()).doesNotContain("announced bytes");
    }

    @Test
    void should_describe_the_failure_by_type_when_the_cause_carries_no_message() {
        when(metrics.getErrorKey()).thenReturn(null);

        cut.recordBackendResponseStreamFailure(
            ctx,
            UPSTREAM_TARGET,
            NO_SILENCE_MEASURED,
            NO_BYTES_COUNTED,
            NO_CONTENT_LENGTH_ANNOUNCED,
            new ClosedChannelException()
        );

        assertThat(errorMessageRecorded()).isEqualTo("The backend ended the response body before it was complete (ClosedChannelException)");
    }

    private String errorMessageRecorded() {
        final ArgumentCaptor<String> message = ArgumentCaptor.forClass(String.class);
        verify(metrics).setErrorMessage(message.capture());
        return message.getValue();
    }

    @Test
    void should_execute_get_request_with_merged_query_parameters() throws InterruptedException {
        final LinkedMultiValueMap<String, String> parameters = new LinkedMultiValueMap<>();
        parameters.add("foo", "otherBar");
        parameters.add("other", "otherValue");

        when(request.method()).thenReturn(HttpMethod.GET);
        when(request.parameters()).thenReturn(parameters);

        configuration.setTarget("http://localhost:" + wiremock.port() + "/team?foo=bar");
        cut = new HttpConnector(configuration, sharedConfiguration, new HttpClientFactory());

        wiremock.stubFor(get(urlPathEqualTo("/team")).willReturn(ok(BACKEND_RESPONSE_BODY)));

        final TestObserver<Void> obs = cut.connect(ctx).test();

        assertNoTimeout(obs);
        obs.assertComplete();

        wiremock.verify(
            1,
            getRequestedFor(urlPathEqualTo("/team"))
                .withQueryParam("foo", equalTo("bar"))
                .withQueryParam("foo", equalTo("otherBar"))
                .withQueryParam("other", equalTo("otherValue"))
                .withHost(equalTo("localhost"))
        );
    }

    @Test
    void should_execute_get_request_when_endpoint_attribute_overriden_with_absolute_url() throws InterruptedException {
        when(request.method()).thenReturn(HttpMethod.GET);
        when(ctx.getAttribute(ATTR_REQUEST_ENDPOINT)).thenReturn("http://127.0.0.1:" + wiremock.port());

        wiremock.stubFor(get("/").willReturn(ok(BACKEND_RESPONSE_BODY)));

        final TestObserver<Void> obs = cut.connect(ctx).test();

        assertNoTimeout(obs);
        obs.assertComplete();

        wiremock.verify(1, getRequestedFor(urlPathEqualTo("/")).withHost(equalTo("127.0.0.1")));
    }

    @Test
    void should_execute_get_request_when_endpoint_attribute_overriden_with_absolute_url_and_query_parameters() throws InterruptedException {
        final LinkedMultiValueMap<String, String> parameters = new LinkedMultiValueMap<>();
        parameters.add("foo", "otherBar");
        parameters.add("other", "otherValue");

        when(request.method()).thenReturn(HttpMethod.GET);
        when(request.parameters()).thenReturn(parameters);
        when(ctx.getAttribute(ATTR_REQUEST_ENDPOINT)).thenReturn("http://127.0.0.1:" + wiremock.port() + "/?foo=bar");

        wiremock.stubFor(get(urlPathEqualTo("/")).willReturn(ok(BACKEND_RESPONSE_BODY)));

        final TestObserver<Void> obs = cut.connect(ctx).test();

        assertNoTimeout(obs);
        obs.assertComplete();

        wiremock.verify(
            1,
            getRequestedFor(urlPathEqualTo("/"))
                .withQueryParam("foo", equalTo("bar"))
                .withQueryParam("foo", equalTo("otherBar"))
                .withQueryParam("other", equalTo("otherValue"))
                .withHost(equalTo("127.0.0.1"))
        );
    }

    @Test
    void should_execute_get_request_when_attribute_overriden_with_absolute_url_and_path() throws InterruptedException {
        when(request.method()).thenReturn(HttpMethod.GET);
        when(ctx.getAttribute(ATTR_REQUEST_ENDPOINT)).thenReturn("http://127.0.0.1:" + wiremock.port() + "/team/subPath");

        wiremock.stubFor(get(urlPathEqualTo("/team/subPath")).willReturn(ok(BACKEND_RESPONSE_BODY)));

        final TestObserver<Void> obs = cut.connect(ctx).test();

        assertNoTimeout(obs);
        obs.assertComplete();

        wiremock.verify(1, getRequestedFor(urlPathEqualTo("/team/subPath")).withHost(equalTo("127.0.0.1")));
    }

    @Test
    void should_execute_get_request_when_attribute_overriden_with_absolute_url_and_path_and_query_parameters() throws InterruptedException {
        final LinkedMultiValueMap<String, String> parameters = new LinkedMultiValueMap<>();
        parameters.add("foo", "otherBar");
        parameters.add("other", "otherValue");

        when(request.method()).thenReturn(HttpMethod.GET);
        when(request.parameters()).thenReturn(parameters);
        when(ctx.getAttribute(ATTR_REQUEST_ENDPOINT)).thenReturn("http://127.0.0.1:" + wiremock.port() + "/team/subPath?foo=bar");

        wiremock.stubFor(get(urlPathEqualTo("/team/subPath")).willReturn(ok(BACKEND_RESPONSE_BODY)));

        final TestObserver<Void> obs = cut.connect(ctx).test();

        assertNoTimeout(obs);
        obs.assertComplete();

        wiremock.verify(
            1,
            getRequestedFor(urlPathEqualTo("/team/subPath"))
                .withQueryParam("foo", equalTo("bar"))
                .withQueryParam("foo", equalTo("otherBar"))
                .withQueryParam("other", equalTo("otherValue"))
                .withHost(equalTo("127.0.0.1"))
        );
    }

    @Test
    void should_execute_get_request_when_attribute_overriden_with_relative_url_and_path_and_query_parameters() throws InterruptedException {
        final LinkedMultiValueMap<String, String> parameters = new LinkedMultiValueMap<>();
        parameters.add("foo", "otherBar");
        parameters.add("other", "otherValue");

        when(request.method()).thenReturn(HttpMethod.GET);
        when(request.parameters()).thenReturn(parameters);
        when(ctx.getAttribute(ATTR_REQUEST_ENDPOINT)).thenReturn("/subPath?foo=bar");

        wiremock.stubFor(get(urlPathEqualTo("/team/subPath")).willReturn(ok(BACKEND_RESPONSE_BODY)));

        final TestObserver<Void> obs = cut.connect(ctx).test();

        assertNoTimeout(obs);
        obs.assertComplete();

        wiremock.verify(
            1,
            getRequestedFor(urlPathEqualTo("/team/subPath"))
                .withQueryParam("foo", equalTo("bar"))
                .withQueryParam("foo", equalTo("otherBar"))
                .withQueryParam("other", equalTo("otherValue"))
                .withHost(equalTo("localhost")) // -> use the host defined by the configuration 'target'.
        );
    }

    @Test
    void should_execute_post_request() throws InterruptedException {
        when(request.method()).thenReturn(HttpMethod.POST);
        when(request.headers()).thenReturn(HttpHeaders.create().add(TRANSFER_ENCODING, "chunked"));
        when(request.chunks()).thenReturn(
            Flowable.just(Buffer.buffer(REQUEST_BODY_CHUNK1), Buffer.buffer(REQUEST_BODY_CHUNK2), Buffer.buffer(REQUEST_BODY_CHUNK3))
        );

        wiremock.stubFor(post(urlPathEqualTo("/team")).willReturn(ok(BACKEND_RESPONSE_BODY)));

        final TestObserver<Void> obs = cut.connect(ctx).test();
        assertNoTimeout(obs);
        obs.assertComplete();
        wiremock.verify(
            1,
            postRequestedFor(urlPathEqualTo("/team"))
                .withHeader(TRANSFER_ENCODING, new EqualToPattern("chunked"))
                .withRequestBody(new EqualToPattern(REQUEST_BODY_CHUNK1 + REQUEST_BODY_CHUNK2 + REQUEST_BODY_CHUNK3))
        );
    }

    @Test
    void should_execute_post_request_chunked() throws InterruptedException {
        when(request.method()).thenReturn(HttpMethod.POST);
        when(request.headers()).thenReturn(HttpHeaders.create().add(TRANSFER_ENCODING, "chunked"));
        when(request.chunks()).thenReturn(Flowable.just(Buffer.buffer(REQUEST_BODY)));

        wiremock.stubFor(post("/team").withRequestBody(new EqualToPattern(REQUEST_BODY)).willReturn(ok(BACKEND_RESPONSE_BODY)));

        final TestObserver<Void> obs = cut.connect(ctx).test();
        assertNoTimeout(obs);
        obs.assertComplete();

        wiremock.verify(
            1,
            postRequestedFor(urlPathEqualTo("/team"))
                .withHeader(TRANSFER_ENCODING, new EqualToPattern("chunked"))
                .withRequestBody(new EqualToPattern(REQUEST_BODY.trim()))
        );
    }

    @Test
    void should_execute_post_request_when_only_the_http2_version_announces_the_body() throws InterruptedException {
        // Given an HTTP/2 POST request that streams a body via Data frames, with no Content-Length or
        // Transfer-Encoding header set — leaving the headers unset is what makes the protocol alone drive
        // the decision to forward the body.
        when(request.method()).thenReturn(HttpMethod.POST);
        when(request.version()).thenReturn(HttpVersion.HTTP_2);
        when(request.chunks()).thenReturn(
            Flowable.just(Buffer.buffer(REQUEST_BODY_CHUNK1), Buffer.buffer(REQUEST_BODY_CHUNK2), Buffer.buffer(REQUEST_BODY_CHUNK3))
        );

        wiremock.stubFor(post(urlPathEqualTo("/team")).willReturn(ok(BACKEND_RESPONSE_BODY)));

        // When the connector executes the request.
        final TestObserver<Void> obs = cut.connect(ctx).test();

        // Then it completes successfully...
        assertNoTimeout(obs);
        obs.assertComplete();
        verify(response).status(HttpStatusCode.OK_200);

        // ...and the streamed body reached the backend intact.
        final List<LoggedRequest> attempts = wiremock.findAll(postRequestedFor(urlPathEqualTo("/team")));
        assertThat(attempts).hasSize(1);
        assertThat(attempts.get(0).getBodyAsString()).isEqualTo(REQUEST_BODY_CHUNK1 + REQUEST_BODY_CHUNK2 + REQUEST_BODY_CHUNK3);
    }

    @Test
    void should_drop_transfer_encoding_when_content_length_also_present() throws InterruptedException {
        // A policy set a fresh Content-Length on a chunked request. The backend must receive
        // Content-Length only, never both (RFC 9112 §6.1).
        when(request.method()).thenReturn(HttpMethod.POST);
        when(request.headers()).thenReturn(
            HttpHeaders.create().add(TRANSFER_ENCODING, "chunked").add(CONTENT_LENGTH, Integer.toString(REQUEST_BODY_LENGTH))
        );
        when(request.bodyOrEmpty()).thenReturn(Single.just(Buffer.buffer(REQUEST_BODY)));

        wiremock.stubFor(post("/team").withRequestBody(new EqualToPattern(REQUEST_BODY)).willReturn(ok(BACKEND_RESPONSE_BODY)));

        final TestObserver<Void> obs = cut.connect(ctx).test();
        assertNoTimeout(obs);
        obs.assertComplete();

        wiremock.verify(
            1,
            postRequestedFor(urlPathEqualTo("/team"))
                .withoutHeader(TRANSFER_ENCODING)
                .withHeader(CONTENT_LENGTH, new EqualToPattern(Integer.toString(REQUEST_BODY_LENGTH)))
                .withRequestBody(new EqualToPattern(REQUEST_BODY))
        );
    }

    @Test
    void should_propagate_request_headers_and_remove_hop_headers() throws InterruptedException {
        when(request.method()).thenReturn(HttpMethod.GET);

        requestHeaders.add("X-Custom", List.of("value1", "value2"));
        HttpConnector.HOP_HEADERS.forEach(header -> requestHeaders.add(header.toString(), "should be removed"));

        wiremock.stubFor(get("/team").willReturn(ok(BACKEND_RESPONSE_BODY)));

        final TestObserver<Void> obs = cut.connect(ctx).test();
        assertNoTimeout(obs);
        obs.assertComplete();

        RequestPatternBuilder requestPatternBuilder = getRequestedFor(urlPathEqualTo("/team"))
            .withHeader("X-Custom", new EqualToPattern("value1"))
            .withHeader("X-Custom", new EqualToPattern("value2"));

        for (CharSequence header : HttpConnector.HOP_HEADERS) {
            requestPatternBuilder = requestPatternBuilder.withoutHeader(header.toString());
        }

        wiremock.verify(1, requestPatternBuilder);
    }

    @Test
    void should_add_or_replace_request_headers_with_configuration() throws InterruptedException {
        when(request.method()).thenReturn(HttpMethod.GET);
        sharedConfiguration.setHeaders(List.of(new HttpHeader("X-To-Be-Overriden", "Override"), new HttpHeader("X-To-Be-Added", "Added")));

        requestHeaders.add("X-Custom", "value1");
        requestHeaders.add("X-To-Be-Overriden", List.of("toOverrideValue1", "toOverrideValue2"));

        wiremock.stubFor(get("/team").willReturn(ok(BACKEND_RESPONSE_BODY)));

        final TestObserver<Void> obs = cut.connect(ctx).test();
        assertNoTimeout(obs);
        obs.assertComplete();

        RequestPatternBuilder requestPatternBuilder = getRequestedFor(urlPathEqualTo("/team"))
            .withHeader("X-Custom", new EqualToPattern("value1"))
            .withHeader("X-To-Be-Overriden", new EqualToPattern("Override"))
            .withHeader("X-To-Be-Added", new EqualToPattern("Added"));

        for (CharSequence header : HttpConnector.HOP_HEADERS) {
            requestPatternBuilder = requestPatternBuilder.withoutHeader(header.toString());
        }

        wiremock.verify(1, requestPatternBuilder);
    }

    @Test
    void should_override_host_with_request_host_header() throws InterruptedException {
        when(request.method()).thenReturn(HttpMethod.GET);
        when(request.originalHost()).thenReturn("localhost:8082");

        // Simulated a policy that force the host header to use when calling the backend endpoint.
        when(request.host()).thenReturn("api.gravitee.io");
        requestHeaders.add("X-Custom", "value1");

        wiremock.stubFor(get("/team").willReturn(ok(BACKEND_RESPONSE_BODY)));

        final TestObserver<Void> obs = cut.connect(ctx).test();
        assertNoTimeout(obs);
        obs.assertComplete();

        RequestPatternBuilder requestPatternBuilder = getRequestedFor(urlPathEqualTo("/team"))
            .withHeader(HOST, new EqualToPattern("api.gravitee.io"))
            .withHeader("X-Custom", new EqualToPattern("value1"));

        for (CharSequence header : HttpConnector.HOP_HEADERS) {
            requestPatternBuilder = requestPatternBuilder.withoutHeader(header.toString());
        }

        wiremock.verify(1, requestPatternBuilder);
    }

    @Test
    void should_not_override_request_host_header_when_same_as_request_original_host() throws InterruptedException {
        when(request.method()).thenReturn(HttpMethod.GET);
        when(request.originalHost()).thenReturn("api.gravitee.io");
        when(request.host()).thenReturn("api.gravitee.io");

        requestHeaders.add("X-Custom", "value1");

        wiremock.stubFor(get("/team").willReturn(ok(BACKEND_RESPONSE_BODY)));

        final TestObserver<Void> obs = cut.connect(ctx).test();
        assertNoTimeout(obs);
        obs.assertComplete();

        RequestPatternBuilder requestPatternBuilder = getRequestedFor(urlPathEqualTo("/team"))
            .withHeader(HOST, new EqualToPattern("localhost:" + wiremock.port()))
            .withHeader("X-Custom", new EqualToPattern("value1"));

        for (CharSequence header : HttpConnector.HOP_HEADERS) {
            requestPatternBuilder = requestPatternBuilder.withoutHeader(header.toString());
        }

        wiremock.verify(1, requestPatternBuilder);
    }

    @Test
    void should_override_host_header_with_PropagateClientHost_option_and_originalHost_equal_to_host() throws InterruptedException {
        when(request.method()).thenReturn(HttpMethod.GET);
        when(request.originalHost()).thenReturn("api.gravitee.io");
        when(request.host()).thenReturn("api.gravitee.io");

        sharedConfiguration.getHttpOptions().setPropagateClientHost(true);

        wiremock.stubFor(get("/team").willReturn(ok(BACKEND_RESPONSE_BODY)));

        final TestObserver<Void> obs = cut.connect(ctx).test();
        assertNoTimeout(obs);
        obs.assertComplete();

        RequestPatternBuilder requestPatternBuilder = getRequestedFor(urlPathEqualTo("/team")).withHeader(
            HOST,
            new EqualToPattern("api.gravitee.io")
        );

        wiremock.verify(1, requestPatternBuilder);
    }

    @Test
    void should_override_host_header_with_PropagateClientHost_option_and_host_different_from_originalHost() throws InterruptedException {
        when(request.method()).thenReturn(HttpMethod.GET);
        when(request.originalHost()).thenReturn("api.gravitee.io");
        when(request.host()).thenReturn("new.host.com");

        sharedConfiguration.getHttpOptions().setPropagateClientHost(true);

        wiremock.stubFor(get("/team").willReturn(ok(BACKEND_RESPONSE_BODY)));

        final TestObserver<Void> obs = cut.connect(ctx).test();
        assertNoTimeout(obs);
        obs.assertComplete();

        RequestPatternBuilder requestPatternBuilder = getRequestedFor(urlPathEqualTo("/team")).withHeader(
            HOST,
            new EqualToPattern("new.host.com")
        );

        wiremock.verify(1, requestPatternBuilder);
    }

    @Test
    void should_not_override_host_header_with_PropagateClientHost_option_and_null_host() throws InterruptedException {
        when(request.method()).thenReturn(HttpMethod.GET);
        when(request.originalHost()).thenReturn("api.gravitee.io");
        when(request.host()).thenReturn(null);

        sharedConfiguration.getHttpOptions().setPropagateClientHost(true);

        wiremock.stubFor(get("/team").willReturn(ok(BACKEND_RESPONSE_BODY)));

        final TestObserver<Void> obs = cut.connect(ctx).test();
        assertNoTimeout(obs);
        obs.assertComplete();

        RequestPatternBuilder requestPatternBuilder = getRequestedFor(urlPathEqualTo("/team")).withHeader(
            HOST,
            new EqualToPattern("localhost:" + wiremock.port())
        );

        wiremock.verify(1, requestPatternBuilder);
    }

    @Test
    void should_connect_to_hc_absolute_target_not_to_endpoint_default_host_when_custom_host_header_is_configured()
        throws InterruptedException {
        // Regression: setServer() must use options.getHost() (actual HC target) not defaultHost (endpoint config).
        // Using defaultHost when the two differ causes the TCP connection to go to the wrong server.
        configuration.setTarget("http://endpoint-host.invalid/");
        sharedConfiguration.setHeaders(List.of(new HttpHeader("Host", "custom-backend.example.com")));
        cut = new HttpConnector(configuration, sharedConfiguration, new HttpClientFactory());

        when(request.method()).thenReturn(HttpMethod.GET);
        when(ctx.getAttribute(ATTR_REQUEST_ENDPOINT)).thenReturn("http://127.0.0.1:" + wiremock.port() + "/health");

        wiremock.stubFor(get("/health").willReturn(ok(BACKEND_RESPONSE_BODY)));

        final TestObserver<Void> obs = cut.connect(ctx).test();

        assertNoTimeout(obs);
        obs.assertComplete();

        wiremock.verify(1, getRequestedFor(urlPathEqualTo("/health")).withHeader(HOST, equalTo("custom-backend.example.com")));
    }

    @Test
    void should_propagate_request_vertx_http_header_without_temporary_copy() throws InterruptedException {
        requestHeaders = new VertxHttpHeaders(headers());
        when(request.headers()).thenReturn(requestHeaders);
        when(request.method()).thenReturn(HttpMethod.GET);

        requestHeaders.add("X-Custom", List.of("value1", "value2"));
        HttpConnector.HOP_HEADERS.forEach(header -> requestHeaders.add(header.toString(), "should be removed"));

        wiremock.stubFor(get("/team").willReturn(ok(BACKEND_RESPONSE_BODY)));

        final TestObserver<Void> obs = cut.connect(ctx).test();
        assertNoTimeout(obs);
        obs.assertComplete();

        RequestPatternBuilder requestPatternBuilder = getRequestedFor(urlPathEqualTo("/team"))
            .withHeader("X-Custom", new EqualToPattern("value1"))
            .withHeader("X-Custom", new EqualToPattern("value2"));

        for (CharSequence header : HttpConnector.HOP_HEADERS) {
            requestPatternBuilder = requestPatternBuilder.withoutHeader(header.toString());
        }

        wiremock.verify(1, requestPatternBuilder);
    }

    @Test
    void should_propagate_response_headers() throws InterruptedException {
        when(request.method()).thenReturn(HttpMethod.GET);

        wiremock.stubFor(
            get("/team").willReturn(
                ok(BACKEND_RESPONSE_BODY).withHeader("X-Response-Header", "Value1", "Value2").withHeader("X-Other", "OtherValue")
            )
        );

        final TestObserver<Void> obs = cut.connect(ctx).test();

        assertNoTimeout(obs);
        obs.assertComplete();

        assertEquals(List.of("Value1", "Value2"), responseHeaders.getAll("X-Response-Header"));
        assertEquals(List.of("OtherValue"), responseHeaders.getAll("X-Other"));
        wiremock.verify(1, getRequestedFor(urlPathEqualTo("/team")));
    }

    @Test
    void should_propagate_response_headers_when_vertx_response_header() throws InterruptedException {
        responseHeaders = new VertxHttpHeaders(headers());

        when(response.headers()).thenReturn(responseHeaders);
        when(request.method()).thenReturn(HttpMethod.GET);

        wiremock.stubFor(
            get("/team").willReturn(
                ok(BACKEND_RESPONSE_BODY).withHeader("X-Response-Header", "Value1", "Value2").withHeader("X-Other", "OtherValue")
            )
        );

        final TestObserver<Void> obs = cut.connect(ctx).test();

        assertNoTimeout(obs);
        obs.assertComplete();

        assertEquals(List.of("Value1", "Value2"), responseHeaders.getAll("X-Response-Header"));
        assertEquals(List.of("OtherValue"), responseHeaders.getAll("X-Other"));
        wiremock.verify(1, getRequestedFor(urlPathEqualTo("/team")));
    }

    @Test
    void should_throw_illegal_argument_exception_with_null_target() {
        configuration.setTarget(null);

        assertThrows(IllegalArgumentException.class, () ->
            cut = new HttpConnector(configuration, sharedConfiguration, new HttpClientFactory())
        );
    }

    @Test
    void should_execute_request_with_query_parameters() throws InterruptedException {
        final LinkedMultiValueMap<String, String> parameters = new LinkedMultiValueMap<>();
        parameters.add("foo1", "bar1");
        parameters.add("foo2", "bar2");

        when(request.method()).thenReturn(HttpMethod.GET);
        when(request.parameters()).thenReturn(parameters);

        wiremock.stubFor(get("/team").willReturn(ok(BACKEND_RESPONSE_BODY)));

        final TestObserver<Void> obs = cut.connect(ctx).test();
        assertNoTimeout(obs);
        obs.assertComplete();

        wiremock.verify(
            1,
            getRequestedFor(urlPathEqualTo("/team"))
                .withQueryParam("foo1", new EqualToPattern("bar1"))
                .withQueryParam("foo2", new EqualToPattern("bar2"))
        );
    }

    @Test
    void should_executeRequestWithQueryParametersMergedWithTargetQueryParams() throws InterruptedException {
        var parameters = new LinkedMultiValueMap<String, String>();
        parameters.add("foo1", "bar1");
        parameters.add("foo2", "bar2");
        parameters.add("foo3", null);

        when(request.method()).thenReturn(HttpMethod.GET);
        when(request.parameters()).thenReturn(parameters);

        configuration.setTarget("http://localhost:" + wiremock.port() + "/team?param1=value1&param2=value2");
        cut = new HttpConnector(configuration, sharedConfiguration, new HttpClientFactory());

        wiremock.stubFor(get(urlPathEqualTo("/team")).willReturn(ok(BACKEND_RESPONSE_BODY)));

        final TestObserver<Void> obs = cut.connect(ctx).test();
        assertNoTimeout(obs);
        obs.assertComplete();

        wiremock.verify(
            1,
            getRequestedFor(urlPathEqualTo("/team"))
                .withQueryParam("foo1", new EqualToPattern("bar1"))
                .withQueryParam("foo2", new EqualToPattern("bar2"))
                .withQueryParam("param1", new EqualToPattern("value1"))
                .withQueryParam("param2", new EqualToPattern("value2"))
                .withQueryParam("foo3", new EqualToPattern(""))
        );
    }

    @Test
    void should_error_when_exception_is_thrown() {
        configuration.setTarget("http://localhost:" + wiremock.port() + "/team");

        cut = new HttpConnector(configuration, sharedConfiguration, new HttpClientFactory());

        final TestObserver<Void> obs = cut.connect(ctx).test();
        obs.assertError(NullPointerException.class);
    }

    @Test
    void shouldHandleServerError() throws InterruptedException {
        lenient().when(request.method()).thenReturn(HttpMethod.GET);
        // Configure endpoint that returns server error
        configuration.setTarget("http://localhost:" + wiremock.port() + ERROR_ENDPOINT);
        cut = new HttpConnector(configuration, sharedConfiguration, new HttpClientFactory());

        wiremock.stubFor(get(ERROR_ENDPOINT).willReturn(serverError()));

        final TestObserver<Void> obs = cut.connect(ctx).test();

        assertNoTimeout(obs);
        obs.assertComplete();
        verify(tracer, never()).endOnError(any(Span.class), any(Throwable.class));
        verify(ctx, never()).setInternalAttribute(
            eq(InternalContextAttributes.ATTR_INTERNAL_EXECUTION_FAILURE),
            any(ExecutionFailure.class)
        );
        wiremock.verify(1, getRequestedFor(urlPathEqualTo("/error")));
    }

    @Test
    void should_record_endpoint_connect_time_when_upstream_connection_is_acquired() throws InterruptedException {
        when(request.method()).thenReturn(HttpMethod.GET);

        wiremock.stubFor(get("/team").willReturn(ok(BACKEND_RESPONSE_BODY)));

        final TestObserver<Void> obs = cut.connect(ctx).test();

        assertNoTimeout(obs);
        obs.assertComplete();

        // Without it, a wait on a saturated pool is indistinguishable from a slow backend.
        verify(metrics).setEndpointConnectTimeNs(longThat(connectTimeNs -> connectTimeNs >= 0));
    }

    @Test
    void should_nest_the_connect_time_inside_the_endpoint_response_time() throws InterruptedException {
        when(request.method()).thenReturn(HttpMethod.GET);
        when(metrics.getEndpointRequestStartNs()).thenReturn(System.nanoTime());

        wiremock.stubFor(get("/team").willReturn(ok(BACKEND_RESPONSE_BODY)));

        final TestObserver<Void> obs = cut.connect(ctx).test();
        assertNoTimeout(obs);
        obs.assertComplete();
        drainChunks(response);

        final ArgumentCaptor<Long> connectTimeNs = ArgumentCaptor.forClass(Long.class);
        final ArgumentCaptor<Long> responseTimeNs = ArgumentCaptor.forClass(Long.class);
        verify(metrics, timeout(VERIFY_TIMEOUT_MS)).setEndpointConnectTimeNs(connectTimeNs.capture());
        verify(metrics, timeout(VERIFY_TIMEOUT_MS)).setEndpointResponseTimeNs(responseTimeNs.capture());

        // The durations are nested, not additive: acquiring the connection is part of the response time, which is what
        // lets the gateway latency subtract a pool wait instead of being charged with it.
        assertThat(connectTimeNs.getValue()).isLessThanOrEqualTo(responseTimeNs.getValue());
    }

    @Test
    void should_not_record_a_connect_time_when_no_connection_can_be_acquired() throws InterruptedException {
        when(request.method()).thenReturn(HttpMethod.GET);
        // Nothing listens on that port: the acquisition fails, so there is no connection to report a duration for.
        configuration.setTarget("http://localhost:" + UNBOUND_PORT + "/team");
        cut = new HttpConnector(configuration, sharedConfiguration, new HttpClientFactory());

        final TestObserver<Void> obs = cut.connect(ctx).test();

        assertThat(obs.await(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isTrue();
        verify(metrics, never()).setEndpointConnectTimeNs(anyLong());
    }

    @Test
    void should_record_endpoint_response_time_when_the_response_body_is_cancelled_mid_stream() throws InterruptedException {
        when(request.method()).thenReturn(HttpMethod.GET);
        when(metrics.getEndpointRequestStartNs()).thenReturn(System.nanoTime() - BACKEND_ELAPSED_NS);

        wiremock.stubFor(get("/team").willReturn(ok(BACKEND_RESPONSE_BODY)));

        final TestObserver<Void> obs = cut.connect(ctx).test();
        assertNoTimeout(obs);
        obs.assertComplete();

        // A client that walks away mid-response: the doFinally has to measure what was spent, not leave the value at
        // the time to first byte. Moving the hook to doOnComplete would leave this unnoticed.
        final ArgumentCaptor<Flowable<Buffer>> chunksCaptor = ArgumentCaptor.forClass(Flowable.class);
        verify(response).chunks(chunksCaptor.capture());
        chunksCaptor.getValue().test(1).cancel();

        verify(metrics, timeout(VERIFY_TIMEOUT_MS)).setEndpointResponseTimeNs(
            longThat(responseTimeNs -> responseTimeNs >= BACKEND_ELAPSED_NS)
        );
    }

    @Test
    void should_record_endpoint_response_time_once_the_response_body_has_been_fully_received() throws InterruptedException {
        when(request.method()).thenReturn(HttpMethod.GET);
        when(metrics.getEndpointRequestStartNs()).thenReturn(System.nanoTime() - BACKEND_ELAPSED_NS);

        wiremock.stubFor(get("/team").willReturn(ok(BACKEND_RESPONSE_BODY)));

        final TestObserver<Void> obs = cut.connect(ctx).test();

        assertNoTimeout(obs);
        obs.assertComplete();

        // Connecting only gets the response head: the body is still to be streamed, so nothing is measured yet.
        verify(metrics, never()).setEndpointResponseTimeNs(anyLong());

        drainChunks(response);

        // The whole response is now proxied, body included, which is what the endpoint response time stands for.
        verify(metrics, timeout(VERIFY_TIMEOUT_MS)).setEndpointResponseTimeNs(
            longThat(responseTimeNs -> responseTimeNs >= BACKEND_ELAPSED_NS)
        );
    }

    @Test
    void should_leave_endpoint_response_time_untouched_when_the_endpoint_request_start_is_unknown() throws InterruptedException {
        when(request.method()).thenReturn(HttpMethod.GET);
        when(metrics.getEndpointRequestStartNs()).thenReturn(-1L);

        wiremock.stubFor(get("/team").willReturn(ok(BACKEND_RESPONSE_BODY)));

        final TestObserver<Void> obs = cut.connect(ctx).test();

        assertNoTimeout(obs);
        obs.assertComplete();

        drainChunks(response);

        // No common origin to derive a duration from: the reactor's time to first byte has to stand as-is.
        verify(metrics, after(VERIFY_TIMEOUT_MS).never()).setEndpointResponseTimeNs(anyLong());
    }

    @ParameterizedTest
    @EnumSource(value = Fault.class, names = { "EMPTY_RESPONSE", "CONNECTION_RESET_BY_PEER" })
    void should_retry_on_a_fresh_connection_when_the_pooled_connection_was_closed_or_reset_by_the_peer(final Fault fault)
        throws InterruptedException {
        when(request.method()).thenReturn(HttpMethod.GET);

        wiremock.stubFor(
            get("/team")
                .inScenario(POOLED_CONNECTION_SCENARIO)
                .whenScenarioStateIs(Scenario.STARTED)
                .willReturn(ok(BACKEND_RESPONSE_BODY))
                .willSetStateTo(PEER_CLOSED_THE_POOLED_CONNECTION)
        );
        wiremock.stubFor(
            get("/team")
                .inScenario(POOLED_CONNECTION_SCENARIO)
                .whenScenarioStateIs(PEER_CLOSED_THE_POOLED_CONNECTION)
                .willReturn(aResponse().withFault(fault))
                .willSetStateTo(PEER_ACCEPTS_A_FRESH_CONNECTION)
        );
        wiremock.stubFor(
            get("/team")
                .inScenario(POOLED_CONNECTION_SCENARIO)
                .whenScenarioStateIs(PEER_ACCEPTS_A_FRESH_CONNECTION)
                .willReturn(ok(BACKEND_RESPONSE_BODY))
        );

        primePooledConnection();

        final TestObserver<Void> obs = cut.connect(ctx).test();

        assertNoTimeout(obs);
        obs.assertComplete();
        verify(response).status(HttpStatusCode.OK_200);
        assertThat(drainChunks(response).values().stream().map(Buffer::toString).collect(Collectors.joining())).isEqualTo(
            BACKEND_RESPONSE_BODY
        );
        wiremock.verify(3, getRequestedFor(urlPathEqualTo("/team")));
    }

    @Test
    void should_keep_the_query_values_out_of_the_pooled_connection_retry_warning() throws InterruptedException {
        when(request.method()).thenReturn(HttpMethod.GET);
        configuration.setTarget("http://localhost:" + wiremock.port() + "/team?api-key=secret");
        cut = new HttpConnector(configuration, sharedConfiguration, new HttpClientFactory());

        wiremock.stubFor(
            get(urlPathEqualTo("/team"))
                .inScenario(POOLED_CONNECTION_SCENARIO)
                .whenScenarioStateIs(Scenario.STARTED)
                .willReturn(ok(BACKEND_RESPONSE_BODY))
                .willSetStateTo(PEER_CLOSED_THE_POOLED_CONNECTION)
        );
        wiremock.stubFor(
            get(urlPathEqualTo("/team"))
                .inScenario(POOLED_CONNECTION_SCENARIO)
                .whenScenarioStateIs(PEER_CLOSED_THE_POOLED_CONNECTION)
                .willReturn(aResponse().withFault(Fault.CONNECTION_RESET_BY_PEER))
                .willSetStateTo(PEER_ACCEPTS_A_FRESH_CONNECTION)
        );
        wiremock.stubFor(
            get(urlPathEqualTo("/team"))
                .inScenario(POOLED_CONNECTION_SCENARIO)
                .whenScenarioStateIs(PEER_ACCEPTS_A_FRESH_CONNECTION)
                .willReturn(ok(BACKEND_RESPONSE_BODY))
        );

        primePooledConnection();

        final var logger = ((LoggerContext) LoggerFactory.getILoggerFactory()).getLogger(HttpConnector.class);
        final ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            final TestObserver<Void> obs = cut.connect(ctx).test();
            assertNoTimeout(obs);
            obs.assertComplete();
        } finally {
            logger.detachAppender(appender);
        }

        assertThat(appender.list)
            .filteredOn(event -> event.getFormattedMessage().startsWith("Pooled connection to ["))
            .singleElement()
            .extracting(ILoggingEvent::getFormattedMessage)
            .asString()
            .contains("/team?api-key=***")
            .doesNotContain("secret");
    }

    @ParameterizedTest
    @EnumSource(value = HttpMethod.class, names = { "GET", "HEAD", "OPTIONS", "PUT", "DELETE" })
    void should_retry_a_body_less_idempotent_request_with_the_exact_same_request(final HttpMethod method) throws InterruptedException {
        when(request.method()).thenReturn(method);
        final AtomicInteger chunksSubscriptions = new AtomicInteger();
        when(request.chunks()).thenReturn(Flowable.<Buffer>empty().doOnSubscribe(subscription -> chunksSubscriptions.incrementAndGet()));
        // Identifies the failed attempt and its retry in the request journal below; the priming request never carries it.
        final String traceId = "3f1c9e2a";
        requestHeaders.set("X-Test-Trace-Id", traceId);

        // The priming request always uses GET (see primePooledConnection), so this transitional stub matches any
        // method to consume it and drive the scenario into the peer-closed state before the request under test begins.
        wiremock.stubFor(
            any(urlPathEqualTo("/team"))
                .inScenario(POOLED_CONNECTION_SCENARIO)
                .whenScenarioStateIs(Scenario.STARTED)
                .willReturn(ok())
                .willSetStateTo(PEER_CLOSED_THE_POOLED_CONNECTION)
        );
        wiremock.stubFor(
            request(method.name(), urlPathEqualTo("/team"))
                .inScenario(POOLED_CONNECTION_SCENARIO)
                .whenScenarioStateIs(PEER_CLOSED_THE_POOLED_CONNECTION)
                .willReturn(aResponse().withFault(Fault.EMPTY_RESPONSE))
                .willSetStateTo(PEER_ACCEPTS_A_FRESH_CONNECTION)
        );
        wiremock.stubFor(
            request(method.name(), urlPathEqualTo("/team"))
                .inScenario(POOLED_CONNECTION_SCENARIO)
                .whenScenarioStateIs(PEER_ACCEPTS_A_FRESH_CONNECTION)
                .willReturn(ok())
        );

        primePooledConnection();

        final TestObserver<Void> obs = cut.connect(ctx).test();

        assertNoTimeout(obs);
        obs.assertComplete();
        verify(response).status(HttpStatusCode.OK_200);

        // The priming request always uses GET (see above), so it never carries this header: filtering on it isolates
        // exactly the failed attempt and its retry, proving the retry happened for each idempotent method — the retry
        // is now gated on the method's idempotence, so nothing else here would catch a regression narrowing it to GET.
        final List<LoggedRequest> retriableAttempts = wiremock
            .findAll(requestedFor(method.name(), urlPathEqualTo("/team")))
            .stream()
            .filter(loggedRequest -> loggedRequest.containsHeader("X-Test-Trace-Id"))
            .collect(Collectors.toList());
        // One for the failed attempt, one for its retry: the options built for the first attempt are reused as-is,
        // not rebuilt, so proving both carry this request-specific header rules out a silent divergence between them.
        assertThat(retriableAttempts).hasSize(2);
        final LoggedRequest failedAttempt = retriableAttempts.get(0);
        final LoggedRequest retriedAttempt = retriableAttempts.get(1);
        assertThat(retriedAttempt.getMethod()).isEqualTo(failedAttempt.getMethod());
        assertThat(retriedAttempt.getUrl()).isEqualTo(failedAttempt.getUrl());
        assertThat(failedAttempt.getHeader("X-Test-Trace-Id")).isEqualTo(traceId);
        assertThat(retriedAttempt.getHeader("X-Test-Trace-Id")).isEqualTo(traceId);
        assertThat(chunksSubscriptions.get())
            .as("Client body should be consumed exactly once across the retry, neither lost nor read again")
            .isEqualTo(1);
    }

    @Test
    void should_retry_a_body_less_idempotent_put_request_with_content_length_zero() throws InterruptedException {
        // Given a body-less, idempotent PUT declaring Content-Length: 0 — what virtually every real client sends
        // on a body-less PUT or DELETE, and as safe to re-send as a request with no body header at all — whose
        // pooled connection will be closed by the peer before it answers.
        when(request.method()).thenReturn(HttpMethod.PUT);
        requestHeaders.set(CONTENT_LENGTH, "0");
        // Identifies the failed attempt and its retry in the request journal below; the priming request never carries it.
        final String traceId = "9a2e5f74";
        requestHeaders.set("X-Test-Trace-Id", traceId);

        // The priming request always uses GET (see primePooledConnection), so this transitional stub matches any
        // method to consume it and drive the scenario into the peer-closed state before the request under test begins.
        wiremock.stubFor(
            any(urlPathEqualTo("/team"))
                .inScenario(POOLED_CONNECTION_SCENARIO)
                .whenScenarioStateIs(Scenario.STARTED)
                .willReturn(ok())
                .willSetStateTo(PEER_CLOSED_THE_POOLED_CONNECTION)
        );
        wiremock.stubFor(
            request(HttpMethod.PUT.name(), urlPathEqualTo("/team"))
                .inScenario(POOLED_CONNECTION_SCENARIO)
                .whenScenarioStateIs(PEER_CLOSED_THE_POOLED_CONNECTION)
                .willReturn(aResponse().withFault(Fault.EMPTY_RESPONSE))
                .willSetStateTo(PEER_ACCEPTS_A_FRESH_CONNECTION)
        );
        wiremock.stubFor(
            request(HttpMethod.PUT.name(), urlPathEqualTo("/team"))
                .inScenario(POOLED_CONNECTION_SCENARIO)
                .whenScenarioStateIs(PEER_ACCEPTS_A_FRESH_CONNECTION)
                .willReturn(ok())
        );

        primePooledConnection();

        // When the connector executes the request.
        final TestObserver<Void> obs = cut.connect(ctx).test();

        // Then it completes successfully by retrying once on a fresh connection...
        assertNoTimeout(obs);
        obs.assertComplete();
        verify(response).status(HttpStatusCode.OK_200);

        // ...and both the failed attempt and the retry carried the same method, URL, and headers.
        final List<LoggedRequest> retriableAttempts = wiremock
            .findAll(requestedFor(HttpMethod.PUT.name(), urlPathEqualTo("/team")))
            .stream()
            .filter(loggedRequest -> loggedRequest.containsHeader("X-Test-Trace-Id"))
            .collect(Collectors.toList());
        assertThat(retriableAttempts).hasSize(2);
        assertThat(retriableAttempts).allSatisfy(attempt -> {
            assertThat(attempt.getMethod().getName()).isEqualTo(HttpMethod.PUT.name());
            assertThat(attempt.getUrl()).isEqualTo("/team");
            assertThat(attempt.getHeader("X-Test-Trace-Id")).isEqualTo(traceId);
            assertThat(attempt.getHeader(CONTENT_LENGTH)).isEqualTo("0");
        });
    }

    @Test
    void should_read_the_client_request_body_once_for_a_body_less_put_declaring_content_length_zero() throws InterruptedException {
        // Given a PUT declaring Content-Length: 0, whose client body stream is instrumented to count
        // subscriptions — the gateway's chunks are a single Vert.x request stream that throws "Request has
        // already been read" on a second subscription, so counting them here is what a plain Flowable.empty()
        // stub would silently tolerate.
        when(request.method()).thenReturn(HttpMethod.PUT);
        requestHeaders.set(CONTENT_LENGTH, "0");
        final AtomicInteger chunksSubscriptions = new AtomicInteger();
        when(request.chunks()).thenReturn(Flowable.<Buffer>empty().doOnSubscribe(subscription -> chunksSubscriptions.incrementAndGet()));

        wiremock.stubFor(put("/team").willReturn(ok(BACKEND_RESPONSE_BODY)));

        // When the connector executes the request.
        final TestObserver<Void> obs = cut.connect(ctx).test();

        // Then it completes successfully with the backend's response...
        assertNoTimeout(obs);
        obs.assertComplete();
        verify(response).status(HttpStatusCode.OK_200);
        assertThat(drainChunks(response).values().stream().map(Buffer::toString).collect(Collectors.joining())).isEqualTo(
            BACKEND_RESPONSE_BODY
        );

        // ...the backend received an empty body...
        final List<LoggedRequest> attempts = wiremock.findAll(putRequestedFor(urlPathEqualTo("/team")));
        assertThat(attempts).hasSize(1);
        assertThat(attempts.get(0).getHeader(CONTENT_LENGTH)).isEqualTo("0");
        assertThat(attempts.get(0).getBodyAsString()).isEmpty();
        // ...and the client's body stream was drained exactly once, never sent.
        assertThat(chunksSubscriptions.get())
            .as("Client body should be read exactly once: a declared length of zero bytes is drained, never sent")
            .isEqualTo(1);
    }

    private record NonResendableRequest(
        String description,
        HttpMethod method,
        String contentLengthHeader,
        boolean chunkedTransferEncoding,
        List<String> bodyChunks,
        String expectedRequestBody,
        String expectedContentLengthHeader
    ) {
        @Override
        public String toString() {
            return description;
        }
    }

    private static Stream<NonResendableRequest> nonResendableRequests() {
        final String chunkedBody = REQUEST_BODY_CHUNK1 + REQUEST_BODY_CHUNK2 + REQUEST_BODY_CHUNK3;
        return Stream.of(
            // PUT is idempotent, so a declared length of exactly as many bytes as are streamed is the only thing
            // keeping this request off the retry path: those bytes reached the backend, which may already have
            // acted on them.
            new NonResendableRequest(
                "PUT declaring a non-zero Content-Length",
                HttpMethod.PUT,
                Integer.toString(REQUEST_BODY_LENGTH),
                false,
                List.of(REQUEST_BODY),
                REQUEST_BODY,
                Integer.toString(REQUEST_BODY_LENGTH)
            ),
            new NonResendableRequest("body-less POST", HttpMethod.POST, null, false, List.of(), null, null),
            // A declared body of exactly zero bytes reaches the backend as no body at all, so the method's
            // non-idempotence is the only thing left keeping this request off the retry path.
            new NonResendableRequest("POST declaring an empty body", HttpMethod.POST, "0", false, List.of(), null, "0"),
            // PUT is idempotent, so the method no longer excludes the resend on its own: a body announced with
            // Transfer-Encoding is what has to keep this failure off the retry path.
            new NonResendableRequest(
                "idempotent PUT whose chunked body was streamed",
                HttpMethod.PUT,
                null,
                true,
                List.of(REQUEST_BODY_CHUNK1, REQUEST_BODY_CHUNK2, REQUEST_BODY_CHUNK3),
                chunkedBody,
                null
            ),
            // The peer takes the whole body, then ends the connection without answering: the bytes of a
            // non-idempotent request have already reached the backend, so this failure is not the pre-write
            // pool-reuse race and must never be answered by sending the request a second time.
            new NonResendableRequest(
                "POST whose chunked body was streamed",
                HttpMethod.POST,
                null,
                true,
                List.of(REQUEST_BODY_CHUNK1, REQUEST_BODY_CHUNK2, REQUEST_BODY_CHUNK3),
                chunkedBody,
                null
            )
        );
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("nonResendableRequests")
    void should_not_resend_a_request_when_the_pooled_connection_was_closed_by_the_peer(final NonResendableRequest testCase)
        throws InterruptedException {
        // Given a request whose body — declared, streamed, or its method's non-idempotence — makes it unsafe to
        // resend, and whose pooled connection will be closed by the peer before it answers.
        when(request.method()).thenReturn(testCase.method());
        if (testCase.chunkedTransferEncoding()) {
            when(request.headers()).thenReturn(HttpHeaders.create().add(TRANSFER_ENCODING, "chunked"));
        } else if (testCase.contentLengthHeader() != null) {
            requestHeaders.set(CONTENT_LENGTH, testCase.contentLengthHeader());
        }
        if (!testCase.bodyChunks().isEmpty()) {
            when(request.chunks()).thenReturn(Flowable.fromIterable(testCase.bodyChunks()).map(Buffer::buffer));
        }

        wiremock.stubFor(get("/team").willReturn(ok(BACKEND_RESPONSE_BODY)));
        wiremock.stubFor(
            request(testCase.method().name(), urlPathEqualTo("/team")).willReturn(aResponse().withFault(Fault.EMPTY_RESPONSE))
        );

        primePooledConnection();

        // When the connector executes the request.
        final AtomicReference<Throwable> connectFailure = new AtomicReference<>();
        final TestObserver<Void> obs = cut.connect(ctx).doOnError(connectFailure::set).test();

        // Then it fails as a client-connection-closed error, never as a resend...
        assertNoTimeout(obs);
        obs.assertNotComplete();
        assertThat(ConnectionFailureClassifier.classify(connectFailure.get()).key()).isEqualTo("GATEWAY_CLIENT_CONNECTION_CLOSED");

        // ...and the backend received exactly one attempt.
        final RequestPatternBuilder pattern = requestedFor(testCase.method().name(), urlPathEqualTo("/team"));
        if (testCase.expectedRequestBody() != null) {
            pattern.withRequestBody(new EqualToPattern(testCase.expectedRequestBody()));
        }
        final List<LoggedRequest> attempts = wiremock.findAll(pattern);
        assertThat(attempts).hasSize(1);
        if (testCase.expectedContentLengthHeader() != null) {
            assertThat(attempts.get(0).getHeader(CONTENT_LENGTH)).isEqualTo(testCase.expectedContentLengthHeader());
        }
    }

    @Test
    void should_not_resend_an_http2_request_when_the_pooled_connection_was_closed_by_the_peer() throws InterruptedException {
        when(request.method()).thenReturn(HttpMethod.GET);
        // An HTTP/2 request signals its body with Data frames rather than with Content-Length or Transfer-Encoding, so
        // the gateway streams a body it cannot replay even though no body header says so — leaving the headers unset
        // is what makes the protocol alone drive the exclusion here.
        when(request.version()).thenReturn(HttpVersion.HTTP_2);
        // Identifies the single attempt in the request journal below; the priming request never carries it.
        requestHeaders.set("X-Test-Trace-Id", "7b4d0c15");

        wiremock.stubFor(
            get("/team")
                .inScenario(POOLED_CONNECTION_SCENARIO)
                .whenScenarioStateIs(Scenario.STARTED)
                .willReturn(ok())
                .willSetStateTo(PEER_CLOSED_THE_POOLED_CONNECTION)
        );
        // No follow-up success stub: a resend would hit this same fault and be recorded, so the journal count below is
        // what proves the request was never sent twice.
        wiremock.stubFor(
            get("/team")
                .inScenario(POOLED_CONNECTION_SCENARIO)
                .whenScenarioStateIs(PEER_CLOSED_THE_POOLED_CONNECTION)
                .willReturn(aResponse().withFault(Fault.EMPTY_RESPONSE))
        );

        primePooledConnection();

        final AtomicReference<Throwable> connectFailure = new AtomicReference<>();
        final TestObserver<Void> obs = cut.connect(ctx).doOnError(connectFailure::set).test();

        assertNoTimeout(obs);
        obs.assertNotComplete();
        assertThat(ConnectionFailureClassifier.classify(connectFailure.get()).key()).isEqualTo("GATEWAY_CLIENT_CONNECTION_CLOSED");

        final List<LoggedRequest> attempts = wiremock
            .findAll(getRequestedFor(urlPathEqualTo("/team")))
            .stream()
            .filter(loggedRequest -> loggedRequest.containsHeader("X-Test-Trace-Id"))
            .collect(Collectors.toList());
        assertThat(attempts).hasSize(1);
    }

    @Test
    void should_not_retry_a_second_time_when_the_retried_connection_is_also_closed_by_the_peer() throws InterruptedException {
        when(request.method()).thenReturn(HttpMethod.GET);

        // Every attempt hits the same fault, so the retried one fails the same way the first did instead of being
        // answered by a scripted success — which is what makes the second failure reach the attempt cap.
        wiremock.stubFor(get("/team").willReturn(aResponse().withFault(Fault.EMPTY_RESPONSE)));

        final AtomicReference<Throwable> connectFailure = new AtomicReference<>();
        final TestObserver<Void> obs = cut.connect(ctx).doOnError(connectFailure::set).test();

        assertNoTimeout(obs);
        obs.assertNotComplete();
        assertThat(ConnectionFailureClassifier.classify(connectFailure.get()).key()).isEqualTo("GATEWAY_CLIENT_CONNECTION_CLOSED");
        // The failure surfaces to the client after a single retry: one original attempt and one retry, never a third.
        wiremock.verify(2, getRequestedFor(urlPathEqualTo("/team")));
    }

    @Test
    void should_not_retry_a_body_less_request_when_the_failure_is_not_a_closed_or_reset_connection() throws InterruptedException {
        when(request.method()).thenReturn(HttpMethod.GET);
        sharedConfiguration.getHttpOptions().setReadTimeout(READ_TIMEOUT_MS);
        configuration.setTarget("http://localhost:" + wiremock.port() + SLOW_ENDPOINT);
        cut = new HttpConnector(configuration, sharedConfiguration, new HttpClientFactory());

        // Answers well past the read timeout above, so the exchange fails on a timeout rather than on a connection the
        // peer closed or reset.
        wiremock.stubFor(get(SLOW_ENDPOINT).willReturn(ok(BACKEND_RESPONSE_BODY).withFixedDelay(BACKEND_FIXED_DELAY_MS)));

        final AtomicReference<Throwable> connectFailure = new AtomicReference<>();
        final TestObserver<Void> obs = cut.connect(ctx).doOnError(connectFailure::set).test();

        assertNoTimeout(obs);
        obs.assertNotComplete();
        assertThat(ConnectionFailureClassifier.classify(connectFailure.get()).key()).isEqualTo("GATEWAY_CLIENT_READ_TIMEOUT");
        // A retry would have been sent before the failure reached the client, so the journal is final here.
        wiremock.verify(1, getRequestedFor(urlPathEqualTo(SLOW_ENDPOINT)));
    }

    @Test
    void should_not_retry_when_the_in_flight_request_is_reset_by_our_own_cancellation() throws InterruptedException {
        final Span span = mock(Span.class);
        when(ctx.getTracer()).thenReturn(tracer);
        when(tracer.startSpanFrom(any())).thenReturn(span);
        when(request.method()).thenReturn(HttpMethod.GET);
        configuration.setTarget("http://localhost:" + wiremock.port() + SLOW_ENDPOINT);
        cut = new HttpConnector(configuration, sharedConfiguration, new HttpClientFactory());

        wiremock.stubFor(get(SLOW_ENDPOINT).willReturn(ok(BACKEND_RESPONSE_BODY).withFixedDelay(BACKEND_FIXED_DELAY_MS)));

        final TestObserver<Void> obs = cut.connect(ctx).test();

        final RequestPatternBuilder slowRequests = getRequestedFor(urlPathEqualTo(SLOW_ENDPOINT));
        awaitRequestReceived(slowRequests);
        // The disposal below has to race a live upstream call: on an already resolved exchange it resets nothing and
        // the rest of this test would pass vacuously.
        obs.assertNotComplete();

        obs.dispose();

        // Resetting the in-flight stream ourselves classifies exactly like a peer-initiated close, so only the flag
        // doOnDispose sets keeps the retry predicate from sending the request a second time.
        assertRequestCountStaysAt(slowRequests, 1);
        verify(tracer).endOnError(span, "Upstream request cancelled");
        verify(tracer, never()).endOnError(eq(span), any(Throwable.class));
        verify(tracer, never()).endWithResponse(eq(span), any());
    }

    @Test
    void should_not_reuse_the_connection_when_the_request_head_could_not_be_written() throws InterruptedException {
        when(request.method()).thenReturn(HttpMethod.GET);
        wiremock.stubFor(get("/team").willReturn(ok(BACKEND_RESPONSE_BODY)));
        cut = connectorWhoseFirstRequestHeadCannotBeWritten(new UnwritableHeaderValue());

        final AtomicReference<Throwable> firstFailure = new AtomicReference<>();
        final TestObserver<Void> first = connectFromWorkerContext(cut.connect(ctx).doOnError(firstFailure::set));
        assertNoTimeout(first);
        first.assertNotComplete();
        assertThat(ConnectionFailureClassifier.classify(firstFailure.get()).key()).isEqualTo("GATEWAY_CLIENT_READ_TIMEOUT");

        final TestObserver<Void> second = cut.connect(ctx).test();
        assertNoTimeout(second);

        second.assertComplete();
        wiremock.verify(1, getRequestedFor(urlPathEqualTo("/team")));
    }

    @Test
    void should_report_the_failure_of_an_unwritable_request_head_on_the_context_of_the_caller() throws InterruptedException {
        when(request.method()).thenReturn(HttpMethod.GET);
        wiremock.stubFor(get("/team").willReturn(ok(BACKEND_RESPONSE_BODY)));
        cut = connectorWhoseFirstRequestHeadCannotBeWritten(new UnwritableHeaderValue());

        // The connection is closed on its own event loop before the failure is reported; the report must then go back
        // to the caller instead of the rest of the chain running on that event loop.
        final AtomicReference<Boolean> reportedOnAnEventLoop = new AtomicReference<>();
        final TestObserver<Void> first = connectFromWorkerContext(
            cut.connect(ctx).doOnError(failure -> reportedOnAnEventLoop.set(Context.isOnEventLoopThread()))
        );

        assertNoTimeout(first);
        first.assertNotComplete();
        assertThat(reportedOnAnEventLoop.get()).as("Failure should be reported on the worker context of the caller").isFalse();
    }

    @Test
    void should_expose_the_upstream_connection_as_a_vertx_connection_base() throws InterruptedException {
        when(request.method()).thenReturn(HttpMethod.GET);
        wiremock.stubFor(get("/team").willReturn(ok(BACKEND_RESPONSE_BODY)));
        final AtomicReference<HttpConnection> upstreamConnection = new AtomicReference<>();
        cut = new HttpConnector(configuration, sharedConfiguration, new HttpClientFactory()) {
            @Override
            protected HttpClientRequest customizeHttpClientRequest(final HttpClientRequest httpClientRequest) {
                upstreamConnection.set(httpClientRequest.getDelegate().connection());
                return httpClientRequest;
            }
        };

        final TestObserver<Void> obs = cut.connect(ctx).test();

        assertNoTimeout(obs);
        obs.assertComplete();
        // Evicting a failed connection casts it to this Vert.x implementation type; fail here, not silently there, if a
        // Vert.x upgrade stops it from being one.
        assertThat(upstreamConnection.get()).isInstanceOf(ConnectionBase.class);
    }

    @Test
    void should_not_reuse_the_connection_when_the_request_is_disposed_after_its_head_could_not_be_written() throws InterruptedException {
        when(request.method()).thenReturn(HttpMethod.GET);
        wiremock.stubFor(get("/team").willReturn(ok(BACKEND_RESPONSE_BODY)));
        final UnwritableHeaderValue unwritableHeaderValue = new UnwritableHeaderValue();
        cut = connectorWhoseFirstRequestHeadCannotBeWritten(unwritableHeaderValue);

        final TestObserver<Void> first = connectFromWorkerContext(cut.connect(ctx));
        assertThat(unwritableHeaderValue.awaitWriteAttempt()).as("Head write should have been attempted").isTrue();
        first.dispose();

        final TestObserver<Void> second = cut.connect(ctx).test();
        assertNoTimeout(second);

        second.assertComplete();
        wiremock.verify(1, getRequestedFor(urlPathEqualTo("/team")));
    }

    @Test
    void should_send_the_next_queued_request_when_a_request_queued_for_the_pooled_connection_is_aborted() throws InterruptedException {
        sharedConfiguration.getHttpOptions().setKeepAlive(true);
        sharedConfiguration.getHttpOptions().setMaxConcurrentConnections(1);
        configuration.setTarget("http://localhost:" + wiremock.port() + SLOW_ENDPOINT);
        cut = new HttpConnector(configuration, sharedConfiguration, new HttpClientFactory());

        wiremock.stubFor(get(SLOW_ENDPOINT).willReturn(ok(BACKEND_RESPONSE_BODY).withFixedDelay(BACKEND_FIXED_DELAY_MS)));
        wiremock.stubFor(post(urlPathEqualTo(SLOW_ENDPOINT)).willReturn(ok(BACKEND_RESPONSE_BODY)));

        final HttpResponse holderResponse = mock(HttpResponse.class, withSettings().strictness(Strictness.LENIENT));
        final HttpResponse abortedResponse = mock(HttpResponse.class, withSettings().strictness(Strictness.LENIENT));
        final HttpResponse postResponse = mock(HttpResponse.class, withSettings().strictness(Strictness.LENIENT));
        final HttpExecutionContext holderCtx = exchangeContext(HttpMethod.GET, holderResponse);
        final HttpExecutionContext abortedCtx = exchangeContext(HttpMethod.GET, abortedResponse);
        final HttpExecutionContext postCtx = exchangeContext(HttpMethod.POST, postResponse);
        // A single event loop makes the pool grant the released connection to the next waiter inline, which is the
        // ordering that lets a close issued after the release hit a connection another request already holds.
        final Context eventLoop = ((VertxInternal) vertx.getDelegate()).createEventLoopContext();

        final TestObserver<Void> holder = connectOn(eventLoop, cut.connect(holderCtx));
        awaitRequestReceived(getRequestedFor(urlPathEqualTo(SLOW_ENDPOINT)));

        final TestObserver<Void> aborted = connectOn(eventLoop, cut.connect(abortedCtx));
        eventLoop.runOnContext(v -> aborted.dispose());
        final TestObserver<Void> postObs = connectOn(eventLoop, cut.connect(postCtx));

        assertNoTimeout(holder);
        holder.assertComplete();
        drainChunks(holderResponse);

        assertNoTimeout(postObs);
        postObs.assertComplete();
        verify(postResponse).status(HttpStatusCode.OK_200);
        wiremock.verify(1, postRequestedFor(urlPathEqualTo(SLOW_ENDPOINT)));
        wiremock.verify(1, getRequestedFor(urlPathEqualTo(SLOW_ENDPOINT)));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("closeAfterWriteBackends")
    void should_deliver_the_complete_body_when_the_backend_closes_the_connection_right_after_writing_it(
        final CloseAfterWriteFraming framing
    ) throws InterruptedException, ExecutionException, TimeoutException {
        final byte[] backendBody = patternedBody();
        final CloseAfterWriteBackend backend = framing.start().apply(backendBody);
        try {
            sharedConfiguration.getHttpOptions().setKeepAlive(false);
            configuration.setTarget("http://localhost:" + backend.port() + "/team");
            cut = new HttpConnector(configuration, sharedConfiguration, new HttpClientFactory());

            for (int attempt = 0; attempt < CLOSE_AFTER_BODY_ATTEMPTS; attempt++) {
                final HttpResponse slowClientResponse = mock(HttpResponse.class, withSettings().strictness(Strictness.LENIENT));
                final AtomicReference<Future<byte[]>> receivedBody = readChunksSlowlyOnceAssigned(slowClientResponse);
                final TestObserver<Void> obs = cut.connect(exchangeContext(HttpMethod.GET, slowClientResponse)).test();
                assertNoTimeout(obs);
                obs.assertComplete();

                assertThat(receivedBody.get().get(TIMEOUT_SECONDS, TimeUnit.SECONDS))
                    .as("Body received on attempt %d", attempt)
                    .isEqualTo(backendBody);
            }
        } finally {
            backend.close().run();
        }
    }

    private record CloseAfterWriteBackend(int port, Runnable close, Runnable reset) {
        CloseAfterWriteBackend(final int port, final Runnable close) {
            this(port, close, () -> {});
        }
    }

    private record CloseAfterWriteFraming(String name, Function<byte[], CloseAfterWriteBackend> start) {
        @Override
        public String toString() {
            return name;
        }
    }

    private static Stream<CloseAfterWriteFraming> closeAfterWriteBackends() {
        return Stream.concat(
            framedCloseAfterWriteBackends(),
            Stream.of(new CloseAfterWriteFraming("close-delimited", HttpConnectorTest::startCloseDelimitedBackendClosingAfterWrite))
        );
    }

    private static Stream<CloseAfterWriteFraming> framedCloseAfterWriteBackends() {
        return Stream.of(
            new CloseAfterWriteFraming("content-length", HttpConnectorTest::startContentLengthBackendClosingAfterWrite),
            new CloseAfterWriteFraming("chunked", HttpConnectorTest::startChunkedBackendClosingAfterWrite)
        );
    }

    private static CloseAfterWriteBackend startCloseDelimitedBackendClosingAfterWrite(final byte[] backendBody) {
        final NetServer backend = vertx
            .createNetServer()
            .connectHandler(socket -> {
                final AtomicBoolean answered = new AtomicBoolean();
                socket.handler(requestBytes -> {
                    if (answered.compareAndSet(false, true)) {
                        final NetSocket rawSocket = socket.getDelegate();
                        rawSocket.write("HTTP/1.1 200 OK\r\nConnection: close\r\n\r\n");
                        rawSocket.write(io.vertx.core.buffer.Buffer.buffer(backendBody)).onComplete(written -> rawSocket.close());
                    }
                });
            })
            .rxListen(0)
            .blockingGet();
        return new CloseAfterWriteBackend(backend.actualPort(), () -> backend.rxClose().blockingAwait(TIMEOUT_SECONDS, TimeUnit.SECONDS));
    }

    private static CloseAfterWriteBackend startCloseDelimitedBackendResettingOnDemand(final byte[] backendBody) {
        final AtomicReference<NetSocket> answeredSocket = new AtomicReference<>();
        final NetServer backend = vertx
            .createNetServer(new NetServerOptions().setSoLinger(0))
            .connectHandler(socket -> {
                final AtomicBoolean answered = new AtomicBoolean();
                socket.handler(requestBytes -> {
                    if (answered.compareAndSet(false, true)) {
                        final NetSocket rawSocket = socket.getDelegate();
                        answeredSocket.set(rawSocket);
                        rawSocket.write("HTTP/1.1 200 OK\r\nConnection: close\r\n\r\n");
                        rawSocket.write(io.vertx.core.buffer.Buffer.buffer(backendBody));
                    }
                });
            })
            .rxListen(0)
            .blockingGet();
        return new CloseAfterWriteBackend(
            backend.actualPort(),
            () -> backend.rxClose().blockingAwait(TIMEOUT_SECONDS, TimeUnit.SECONDS),
            () -> answeredSocket.get().close()
        );
    }

    @Test
    void should_abort_the_client_response_when_the_backend_resets_a_close_delimited_response() throws InterruptedException {
        final CloseAfterWriteBackend backend = startCloseDelimitedBackendResettingOnDemand(patternedBody());
        try {
            sharedConfiguration.getHttpOptions().setKeepAlive(false);
            configuration.setTarget("http://localhost:" + backend.port() + "/team");
            cut = new HttpConnector(configuration, sharedConfiguration, new HttpClientFactory());
            when(request.method()).thenReturn(HttpMethod.GET);
            final CountDownLatch firstChunkDelivered = new CountDownLatch(1);
            final HttpServerResponse nativeResponse = mockVertxResponse(chunks ->
                chunks
                    .concatMap(chunk -> Flowable.just(chunk).delay(SLOW_CLIENT_DELAY_PER_CHUNK_MS, TimeUnit.MILLISECONDS), 1)
                    .doOnNext(chunk -> firstChunkDelivered.countDown())
            );

            final TestObserver<Void> obs = cut.connect(ctx).test();
            assertNoTimeout(obs);
            obs.assertComplete();
            assertThat(firstChunkDelivered.await(TIMEOUT_SECONDS, TimeUnit.SECONDS))
                .as("First chunk should be delivered before the reset")
                .isTrue();
            backend.reset().run();
            responseChunks.await(TIMEOUT_SECONDS, TimeUnit.SECONDS);
            responseChunks.assertComplete();

            verify(nativeResponse).reset(Http2Error.INTERNAL_ERROR.code());
        } finally {
            backend.close().run();
        }
    }

    private static CloseAfterWriteBackend startContentLengthBackendClosingAfterWrite(final byte[] backendBody) {
        final HttpServer backend = vertx
            .createHttpServer()
            .requestHandler(serverRequest ->
                serverRequest
                    .response()
                    .putHeader(CONTENT_LENGTH, String.valueOf(backendBody.length))
                    .end(io.vertx.core.buffer.Buffer.buffer(backendBody))
                    .subscribe(() -> serverRequest.connection().close().subscribe(), error -> {})
            )
            .rxListen(0)
            .blockingGet();
        return new CloseAfterWriteBackend(backend.actualPort(), () -> backend.rxClose().blockingAwait(TIMEOUT_SECONDS, TimeUnit.SECONDS));
    }

    private static CloseAfterWriteBackend startChunkedBackendClosingAfterWrite(final byte[] backendBody) {
        final NetServer backend = vertx
            .createNetServer()
            .connectHandler(socket -> {
                final AtomicBoolean answered = new AtomicBoolean();
                socket.handler(requestBytes -> {
                    if (answered.compareAndSet(false, true)) {
                        final NetSocket rawSocket = socket.getDelegate();
                        rawSocket.write("HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\nConnection: close\r\n\r\n");
                        rawSocket.write(Integer.toHexString(backendBody.length) + "\r\n");
                        rawSocket.write(io.vertx.core.buffer.Buffer.buffer(backendBody));
                        rawSocket.write("\r\n0\r\n\r\n").onComplete(written -> rawSocket.close());
                    }
                });
            })
            .rxListen(0)
            .blockingGet();
        return new CloseAfterWriteBackend(backend.actualPort(), () -> backend.rxClose().blockingAwait(TIMEOUT_SECONDS, TimeUnit.SECONDS));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("framedCloseAfterWriteBackends")
    void should_deliver_the_complete_body_when_the_backend_closes_the_connection_while_the_response_event_loop_is_busy(
        final CloseAfterWriteFraming framing
    ) throws InterruptedException, ExecutionException, TimeoutException {
        final byte[] backendBody = patternedBody();
        final CloseAfterWriteBackend backend = framing.start().apply(backendBody);
        try {
            sharedConfiguration.getHttpOptions().setKeepAlive(false);
            configuration.setTarget("http://localhost:" + backend.port() + "/team");
            cut = new HttpConnector(configuration, sharedConfiguration, new HttpClientFactory());

            for (int attempt = 0; attempt < CLOSE_AFTER_BODY_ATTEMPTS; attempt++) {
                final AtomicBoolean loadActive = new AtomicBoolean(true);
                final AtomicLong loadTasksRun = new AtomicLong();
                final HttpResponse slowClientResponse = mock(HttpResponse.class, withSettings().strictness(Strictness.LENIENT));
                final AtomicReference<Future<byte[]>> receivedBody = readChunksSlowlyWhileLoadingEventLoop(
                    slowClientResponse,
                    loadActive,
                    loadTasksRun
                );
                try {
                    final TestObserver<Void> obs = cut.connect(exchangeContext(HttpMethod.GET, slowClientResponse)).test();
                    assertNoTimeout(obs);
                    obs.assertComplete();

                    assertThat(receivedBody.get().get(TIMEOUT_SECONDS, TimeUnit.SECONDS))
                        .as("Body received on attempt %d", attempt)
                        .isEqualTo(backendBody);
                    assertThat(loadTasksRun.get()).as("Event loop load on attempt %d", attempt).isPositive();
                } finally {
                    loadActive.set(false);
                }
            }
        } finally {
            backend.close().run();
        }
    }

    @Test
    void should_deliver_the_complete_body_to_a_client_stream_that_asks_for_it_after_the_backend_closed_the_connection() throws Exception {
        final byte[] backendBody = patternedBody();
        final HttpServer backend = vertx
            .createHttpServer()
            .requestHandler(serverRequest ->
                serverRequest
                    .response()
                    .putHeader(CONTENT_LENGTH, String.valueOf(CLOSE_AFTER_BODY_SIZE))
                    .end(io.vertx.core.buffer.Buffer.buffer(backendBody))
                    .subscribe(() -> serverRequest.connection().close().subscribe(), error -> {})
            )
            .rxListen(0)
            .blockingGet();
        try {
            when(request.method()).thenReturn(HttpMethod.GET);
            sharedConfiguration.getHttpOptions().setKeepAlive(false);
            configuration.setTarget("http://localhost:" + backend.actualPort() + "/team");
            final AtomicReference<HttpConnection> upstreamConnection = new AtomicReference<>();
            final CountDownLatch upstreamConnectionClosed = new CountDownLatch(1);
            cut = new HttpConnector(configuration, sharedConfiguration, new HttpClientFactory()) {
                @Override
                protected HttpClientRequest customizeHttpClientRequest(final HttpClientRequest httpClientRequest) {
                    final HttpConnection connection = httpClientRequest.getDelegate().connection();
                    upstreamConnection.set(connection);
                    connection.closeHandler(v -> upstreamConnectionClosed.countDown());
                    return httpClientRequest;
                }
            };
            final AtomicReference<Context> deliveryContext = new AtomicReference<>();
            final ReadStreamSubscriber<Buffer, Buffer> clientStream = subscribeClientStreamWithoutRequesting(response, deliveryContext);

            final TestObserver<Void> obs = cut.connect(ctx).test();
            assertNoTimeout(obs);
            obs.assertComplete();

            assertThat(
                bodyDeliveredOnceBackendClosed(clientStream, upstreamConnectionClosed, upstreamConnection.get(), deliveryContext.get())
            ).isEqualTo(backendBody);
        } finally {
            backend.rxClose().blockingAwait(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        }
    }

    @Test
    void should_copy_the_backend_trailers_once_a_chunked_body_without_content_length_is_complete() throws InterruptedException {
        final HttpServer backend = vertx
            .createHttpServer()
            .requestHandler(serverRequest -> {
                final io.vertx.core.http.HttpServerResponse backendResponse = serverRequest.response().getDelegate();
                backendResponse.setChunked(true).putTrailer("X-Checksum", "abc123");
                backendResponse.write("first ");
                backendResponse.end("second");
            })
            .rxListen(0)
            .blockingGet();
        try {
            when(request.method()).thenReturn(HttpMethod.GET);
            final HttpHeaders trailers = HttpHeaders.create();
            when(response.trailers()).thenReturn(trailers);
            configuration.setTarget("http://localhost:" + backend.actualPort() + "/team");
            cut = new HttpConnector(configuration, sharedConfiguration, new HttpClientFactory());

            final TestObserver<Void> obs = cut.connect(ctx).test();
            assertNoTimeout(obs);
            obs.assertComplete();

            assertThat(bodyOf(drainChunks(response))).isEqualTo("first second");
            assertThat(trailers.getAll("X-Checksum")).containsExactly("abc123");
            verify(metrics, never()).setErrorKey(anyString());
        } finally {
            backend.rxClose().blockingAwait(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void should_emit_no_more_chunks_than_requested_and_deliver_the_rest_of_the_body_on_further_demand() throws InterruptedException {
        final AtomicLong bytesWritten = new AtomicLong();
        final AtomicBoolean backendWaitingForDrain = new AtomicBoolean();
        final HttpServer backend = vertx
            .createHttpServer()
            .requestHandler(serverRequest -> {
                final io.vertx.core.http.HttpServerResponse backendResponse = serverRequest.response().getDelegate();
                backendResponse.setChunked(true);
                writeUntilQueueFullOrBodyEnd(backendResponse, bytesWritten, backendWaitingForDrain);
            })
            .rxListen(0)
            .blockingGet();
        try {
            when(request.method()).thenReturn(HttpMethod.GET);
            configuration.setTarget("http://localhost:" + backend.actualPort() + "/team");
            cut = new HttpConnector(configuration, sharedConfiguration, new HttpClientFactory());

            final TestObserver<Void> obs = cut.connect(ctx).test();
            assertNoTimeout(obs);
            obs.assertComplete();
            final ArgumentCaptor<Flowable<Buffer>> chunksCaptor = ArgumentCaptor.forClass(Flowable.class);
            verify(response).chunks(chunksCaptor.capture());

            final TestSubscriber<Buffer> subscriber = chunksCaptor.getValue().test(1);
            subscriber.awaitCount(1);
            final AtomicLong bytesWrittenAtPreviousPoll = new AtomicLong(-1);
            await()
                .atMost(TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .until(() -> {
                    final long currentBytesWritten = bytesWritten.get();
                    final boolean unchangedSincePreviousPoll =
                        bytesWrittenAtPreviousPoll.getAndSet(currentBytesWritten) == currentBytesWritten;
                    return backendWaitingForDrain.get() && unchangedSincePreviousPoll;
                });
            final long bytesWrittenWhilePaused = bytesWritten.get();
            await()
                .during(NO_FURTHER_CHUNK_WINDOW_MS, TimeUnit.MILLISECONDS)
                .atMost(2 * NO_FURTHER_CHUNK_WINDOW_MS, TimeUnit.MILLISECONDS)
                .untilAsserted(() -> {
                    subscriber.assertValueCount(1).assertNotComplete();
                    assertThat(backendWaitingForDrain).as("Backend drain handler should not fire while the downstream is paused").isTrue();
                    assertThat(bytesWritten).hasValue(bytesWrittenWhilePaused);
                });
            assertThat(bytesWrittenWhilePaused).isLessThan(BACKPRESSURE_BODY_SIZE);

            subscriber.requestMore(Long.MAX_VALUE);

            subscriber.awaitDone(TIMEOUT_SECONDS, TimeUnit.SECONDS).assertComplete().assertNoErrors();
            final byte[] received = bytesOf(subscriber);
            assertThat(bytesWritten).hasValue(BACKPRESSURE_BODY_SIZE);
            assertThat(received.length).isEqualTo(BACKPRESSURE_BODY_SIZE);
            assertThat(Arrays.mismatch(received, patternedBytes(0, BACKPRESSURE_BODY_SIZE)))
                .as("Offset of the first delivered byte differing from what the backend wrote")
                .isEqualTo(-1);
        } finally {
            backend.rxClose().blockingAwait(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        }
    }

    private static void writeUntilQueueFullOrBodyEnd(
        final io.vertx.core.http.HttpServerResponse backendResponse,
        final AtomicLong bytesWritten,
        final AtomicBoolean waitingForDrain
    ) {
        waitingForDrain.set(false);
        while (!backendResponse.writeQueueFull() && bytesWritten.get() < BACKPRESSURE_BODY_SIZE) {
            backendResponse.write(io.vertx.core.buffer.Buffer.buffer(patternedBytes(bytesWritten.get(), BACKPRESSURE_CHUNK_SIZE)));
            bytesWritten.addAndGet(BACKPRESSURE_CHUNK_SIZE);
        }
        if (bytesWritten.get() >= BACKPRESSURE_BODY_SIZE) {
            backendResponse.end();
            return;
        }
        backendResponse.drainHandler(v -> writeUntilQueueFullOrBodyEnd(backendResponse, bytesWritten, waitingForDrain));
        waitingForDrain.set(true);
    }

    @Test
    @SuppressWarnings("unchecked")
    void should_reset_the_upstream_connection_without_recording_an_error_when_the_body_is_cancelled_mid_stream()
        throws InterruptedException {
        final CountDownLatch backendConnectionClosed = new CountDownLatch(1);
        final HttpServer backend = vertx
            .createHttpServer()
            .requestHandler(serverRequest -> {
                serverRequest
                    .connection()
                    .getDelegate()
                    .closeHandler(v -> backendConnectionClosed.countDown());
                // The body never ends, so only a reset from the gateway can close this connection.
                serverRequest.response().getDelegate().setChunked(true).write("first chunk");
            })
            .rxListen(0)
            .blockingGet();
        try {
            when(request.method()).thenReturn(HttpMethod.GET);
            configuration.setTarget("http://localhost:" + backend.actualPort() + "/team");
            cut = new HttpConnector(configuration, sharedConfiguration, new HttpClientFactory());

            final TestObserver<Void> obs = cut.connect(ctx).test();
            assertNoTimeout(obs);
            obs.assertComplete();
            final ArgumentCaptor<Flowable<Buffer>> chunksCaptor = ArgumentCaptor.forClass(Flowable.class);
            verify(response).chunks(chunksCaptor.capture());

            final TestSubscriber<Buffer> subscriber = chunksCaptor.getValue().test(1);
            subscriber.awaitCount(1);
            subscriber.cancel();

            assertThat(backendConnectionClosed.await(TIMEOUT_SECONDS, TimeUnit.SECONDS))
                .as("Backend connection should be closed by the reset")
                .isTrue();
            assertThat(bodyOf(subscriber)).isEqualTo("first chunk");
            verify(metrics, never()).setErrorKey(anyString());
            verify(metrics, never()).setErrorMessage(anyString());
        } finally {
            backend.rxClose().blockingAwait(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        }
    }

    private static void awaitTaskRunOn(final Context context) throws InterruptedException {
        final CountDownLatch taskRun = new CountDownLatch(1);
        context.runOnContext(v -> taskRun.countDown());
        assertThat(taskRun.await(TIMEOUT_SECONDS, TimeUnit.SECONDS)).as("Task should run on the context").isTrue();
    }

    @Test
    @SuppressWarnings("unchecked")
    void should_deliver_the_complete_body_of_an_http2_response() throws InterruptedException {
        final HttpServer backend = vertx
            .createHttpServer()
            .requestHandler(serverRequest ->
                serverRequest
                    .response()
                    .putHeader(CONTENT_LENGTH, String.valueOf(HTTP2_BODY_SIZE))
                    .end("x".repeat(HTTP2_BODY_SIZE))
                    .subscribe(() -> {}, error -> {})
            )
            .rxListen(0)
            .blockingGet();
        try {
            final TestSubscriber<Buffer> subscriber = connectOverHttp2(backend).test();

            subscriber.awaitDone(HTTP2_BODY_TIMEOUT_SECONDS, TimeUnit.SECONDS).assertComplete();
            assertThat(bodyOf(subscriber)).hasSize(HTTP2_BODY_SIZE);
            verify(metrics, never()).setErrorKey(anyString());
        } finally {
            backend.rxClose().blockingAwait(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        }
    }

    private Flowable<Buffer> connectOverHttp2(final HttpServer backend) throws InterruptedException {
        when(request.method()).thenReturn(HttpMethod.GET);
        sharedConfiguration.getHttpOptions().setVersion(ProtocolVersion.HTTP_2);
        sharedConfiguration.getHttpOptions().setClearTextUpgrade(false);
        configuration.setTarget("http://localhost:" + backend.actualPort() + "/team");
        cut = new HttpConnector(configuration, sharedConfiguration, new HttpClientFactory());

        final TestObserver<Void> obs = cut.connect(ctx).test();
        assertNoTimeout(obs);
        obs.assertComplete();
        final ArgumentCaptor<Flowable<Buffer>> chunksCaptor = ArgumentCaptor.forClass(Flowable.class);
        verify(response).chunks(chunksCaptor.capture());
        return chunksCaptor.getValue();
    }

    private static String bodyOf(final TestSubscriber<Buffer> subscriber) {
        return subscriber.values().stream().map(Buffer::toString).collect(Collectors.joining());
    }

    private static ReadStreamSubscriber<Buffer, Buffer> subscribeClientStreamWithoutRequesting(
        final HttpResponse target,
        final AtomicReference<Context> deliveryContext
    ) {
        final ReadStreamSubscriber<Buffer, Buffer> clientStream = new ReadStreamSubscriber<>(Function.identity(), subscriber -> {});
        doAnswer(invocation -> {
            final Flowable<Buffer> chunks = invocation.getArgument(0);
            deliveryContext.set(io.vertx.core.Vertx.currentContext());
            chunks.subscribe(clientStream);
            return null;
        })
            .when(target)
            .chunks(any());
        return clientStream;
    }

    private static byte[] bodyDeliveredOnceBackendClosed(
        final ReadStreamSubscriber<Buffer, Buffer> clientStream,
        final CountDownLatch upstreamConnectionClosed,
        final HttpConnection upstreamConnection,
        final Context deliveryContext
    ) throws Exception {
        final ByteArrayOutputStream received = new ByteArrayOutputStream();
        final CompletableFuture<byte[]> body = new CompletableFuture<>();
        assertThat(upstreamConnectionClosed.await(TIMEOUT_SECONDS, TimeUnit.SECONDS))
            .as("Gateway should have read the backend close before the client stream asks for the body")
            .isTrue();
        // Vert.x runs the connection close handler before it queues the close of the response on the stream
        // context, so the response has seen the close once a task has run on both contexts.
        awaitTaskRunOn(((ConnectionBase) upstreamConnection).context());
        awaitTaskRunOn(deliveryContext);
        // handler() requests from the calling thread. From another thread, the event loop can emit every chunk before
        // handler() returns, and the subscriber then never hands the chunks it queued meanwhile to the handler.
        deliveryContext.runOnContext(v -> {
            clientStream.endHandler(end -> body.complete(received.toByteArray()));
            clientStream.exceptionHandler(body::completeExceptionally);
            clientStream.handler(chunk -> received.writeBytes(chunk.getBytes()));
        });
        return body.get(CLIENT_STREAM_BODY_TIMEOUT_SECONDS, TimeUnit.SECONDS);
    }

    private static byte[] bytesOf(final TestSubscriber<Buffer> subscriber) {
        final ByteArrayOutputStream received = new ByteArrayOutputStream();
        subscriber.values().forEach(chunk -> received.writeBytes(chunk.getBytes()));
        return received.toByteArray();
    }

    private static byte[] patternedBytes(final long offset, final int length) {
        final byte[] bytes = new byte[length];
        for (int i = 0; i < length; i++) {
            bytes[i] = (byte) ('a' + ((offset + i) % 26));
        }
        return bytes;
    }

    private static byte[] patternedBody() {
        return patternedBytes(0, CLOSE_AFTER_BODY_SIZE);
    }

    private AtomicReference<Future<byte[]>> readChunksSlowlyOnceAssigned(final HttpResponse target) {
        final AtomicReference<Future<byte[]>> receivedBody = new AtomicReference<>();
        doAnswer(invocation -> {
            receivedBody.set(readSlowly(invocation.getArgument(0)));
            return null;
        })
            .when(target)
            .chunks(any());
        return receivedBody;
    }

    private AtomicReference<Future<byte[]>> readChunksSlowlyWhileLoadingEventLoop(
        final HttpResponse target,
        final AtomicBoolean loadActive,
        final AtomicLong loadTasksRun
    ) {
        final AtomicReference<Future<byte[]>> receivedBody = new AtomicReference<>();
        doAnswer(invocation -> {
            final Context endpointResponseContext = io.vertx.core.Vertx.currentContext();
            assertThat(endpointResponseContext).as("Context the endpoint response is delivered on").isNotNull();
            loadEventLoop(endpointResponseContext, loadActive, loadTasksRun);
            receivedBody.set(readSlowly(invocation.getArgument(0)));
            return null;
        })
            .when(target)
            .chunks(any());
        return receivedBody;
    }

    private static void loadEventLoop(final Context context, final AtomicBoolean loadActive, final AtomicLong loadTasksRun) {
        context.runOnContext(v -> {
            for (int task = 0; task < EVENT_LOOP_LOAD_BURST; task++) {
                context.runOnContext(burstTask -> loadTasksRun.incrementAndGet());
            }
            if (loadActive.get()) {
                loadEventLoop(context, loadActive, loadTasksRun);
            }
        });
    }

    private static Future<byte[]> readSlowly(final Flowable<Buffer> chunks) {
        return chunks
            .concatMap(chunk -> Flowable.just(chunk).delay(SLOW_CLIENT_DELAY_PER_CHUNK_MS, TimeUnit.MILLISECONDS), 1)
            .collect(ByteArrayOutputStream::new, (received, chunk) -> received.writeBytes(chunk.getBytes()))
            .map(ByteArrayOutputStream::toByteArray)
            .toFuture();
    }

    private HttpExecutionContext exchangeContext(final HttpMethod method, final HttpResponse response) {
        final HttpExecutionContext exchangeCtx = mock(HttpExecutionContext.class, withSettings().strictness(Strictness.LENIENT));
        final HttpRequest exchangeRequest = mock(HttpRequest.class, withSettings().strictness(Strictness.LENIENT));

        when(exchangeCtx.request()).thenReturn(exchangeRequest);
        when(exchangeCtx.response()).thenReturn(response);
        when(exchangeCtx.metrics()).thenReturn(mock(Metrics.class));
        when(exchangeCtx.getTracer()).thenReturn(new Tracer(null, new NoOpTracer()));
        when(exchangeCtx.getComponent(Vertx.class)).thenReturn(vertx);
        when(exchangeCtx.getComponent(Configuration.class)).thenReturn(mock(Configuration.class));
        when(exchangeCtx.withLogger(any(Logger.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(exchangeRequest.method()).thenReturn(method);
        when(exchangeRequest.parameters()).thenReturn(new LinkedMultiValueMap<>());
        when(exchangeRequest.pathInfo()).thenReturn("");
        when(exchangeRequest.headers()).thenReturn(HttpHeaders.create());
        when(exchangeRequest.chunks()).thenReturn(Flowable.empty());
        when(response.headers()).thenReturn(HttpHeaders.create());
        return exchangeCtx;
    }

    private TestObserver<Void> connectOn(final Context context, final Completable connect) {
        final TestObserver<Void> observer = new TestObserver<>();
        context.runOnContext(v -> connect.subscribe(observer));
        return observer;
    }

    private HttpConnector connectorWhoseFirstRequestHeadCannotBeWritten(final UnwritableHeaderValue unwritableHeaderValue) {
        sharedConfiguration.getHttpOptions().setKeepAlive(true);
        sharedConfiguration.getHttpOptions().setMaxConcurrentConnections(1);
        sharedConfiguration.getHttpOptions().setReadTimeout(READ_TIMEOUT_MS);
        final AtomicBoolean firstRequest = new AtomicBoolean(true);
        return new HttpConnector(configuration, sharedConfiguration, new HttpClientFactory()) {
            @Override
            protected HttpClientRequest customizeHttpClientRequest(final HttpClientRequest httpClientRequest) {
                if (firstRequest.getAndSet(false)) {
                    httpClientRequest.getDelegate().headers().add("X-Unwritable", unwritableHeaderValue);
                }
                return httpClientRequest;
            }
        };
    }

    /**
     * Subscribes from a worker context so the request head is handed to the connection's event loop as a queued task,
     * as it is when the gateway serves a request from another event loop. Written from the connection's own event
     * loop, the head would be written inline and fail the caller at once instead of leaving the request waiting.
     */
    private TestObserver<Void> connectFromWorkerContext(final Completable connect) {
        final TestObserver<Void> observer = new TestObserver<>();
        ((VertxInternal) vertx.getDelegate()).createWorkerContext().runOnContext(v -> connect.subscribe(observer));
        return observer;
    }

    private void awaitRequestReceived(final RequestPatternBuilder pattern) {
        await()
            .atMost(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .pollInterval(REQUEST_JOURNAL_POLL_INTERVAL_MS, TimeUnit.MILLISECONDS)
            .untilAsserted(() ->
                assertThat(wiremock.findAll(pattern)).as("Backend should have received the request before timeout").isNotEmpty()
            );
    }

    private void assertRequestCountStaysAt(final RequestPatternBuilder pattern, final int expectedCount) {
        await()
            .during(NO_FURTHER_REQUEST_WINDOW_MS, TimeUnit.MILLISECONDS)
            .atMost(2 * NO_FURTHER_REQUEST_WINDOW_MS, TimeUnit.MILLISECONDS)
            .pollInterval(REQUEST_JOURNAL_POLL_INTERVAL_MS, TimeUnit.MILLISECONDS)
            .untilAsserted(() -> assertThat(wiremock.findAll(pattern)).hasSize(expectedCount));
    }

    /**
     * Runs a first request through the connector so its client leaves an idle keep-alive connection in the pool, which
     * is the connection the request under test then reuses. Uses its own mocks so the class-level ones stay dedicated
     * to the request under test.
     */
    private void primePooledConnection() throws InterruptedException {
        final HttpExecutionContext primingCtx = mock(HttpExecutionContext.class);
        final HttpRequest primingRequest = mock(HttpRequest.class);
        final HttpResponse primingResponse = mock(HttpResponse.class);

        when(primingCtx.request()).thenReturn(primingRequest);
        when(primingCtx.response()).thenReturn(primingResponse);
        when(primingCtx.metrics()).thenReturn(mock(Metrics.class));
        when(primingCtx.getTracer()).thenReturn(new Tracer(null, new NoOpTracer()));
        when(primingCtx.getComponent(Vertx.class)).thenReturn(vertx);
        when(primingCtx.getComponent(Configuration.class)).thenReturn(mock(Configuration.class));
        when(primingRequest.method()).thenReturn(HttpMethod.GET);
        when(primingRequest.parameters()).thenReturn(new LinkedMultiValueMap<>());
        when(primingRequest.pathInfo()).thenReturn("");
        when(primingRequest.headers()).thenReturn(HttpHeaders.create());
        when(primingRequest.chunks()).thenReturn(Flowable.empty());
        when(primingResponse.headers()).thenReturn(HttpHeaders.create());

        final TestObserver<Void> obs = cut.connect(primingCtx).test();

        assertNoTimeout(obs);
        obs.assertComplete();
        drainChunks(primingResponse);
    }

    /**
     * Drains the response body the connector handed over to the given gateway response. Connecting only resolves the
     * response head, so anything measured at the end of the body needs the chunks to be subscribed to.
     */
    @SuppressWarnings("unchecked")
    private TestSubscriber<Buffer> drainChunks(final HttpResponse target) {
        final ArgumentCaptor<Flowable<Buffer>> chunksCaptor = ArgumentCaptor.forClass(Flowable.class);
        verify(target).chunks(chunksCaptor.capture());

        return chunksCaptor.getValue().test().awaitDone(TIMEOUT_SECONDS, TimeUnit.SECONDS).assertComplete();
    }

    private void assertNoTimeout(TestObserver<Void> obs) throws InterruptedException {
        assertThat(obs.await(TIMEOUT_SECONDS, TimeUnit.SECONDS)).as("Should complete before timeout").isTrue();
    }

    /**
     * Passes Vert.x's header validation, then throws when the connection writes the request head, from inside the
     * task queued on its event loop: the same place a concurrent header write surfaces as a
     * ConcurrentModificationException.
     */
    private static final class UnwritableHeaderValue implements CharSequence {

        private final CountDownLatch writeAttempted = new CountDownLatch(1);

        boolean awaitWriteAttempt() throws InterruptedException {
            return writeAttempted.await(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        }

        @Override
        public int length() {
            return 1;
        }

        @Override
        public char charAt(final int index) {
            return 'x';
        }

        @Override
        public CharSequence subSequence(final int start, final int end) {
            return this;
        }

        @Override
        public String toString() {
            writeAttempted.countDown();
            throw new ConcurrentModificationException();
        }
    }

    @Test
    void should_abort_client_response_when_backend_body_breaks_after_headers() throws InterruptedException {
        final HttpServerResponse nativeResponse = mockVertxResponse();
        when(request.method()).thenReturn(HttpMethod.GET);
        wiremock.stubFor(get("/team").willReturn(aResponse().withStatus(200).withFault(Fault.MALFORMED_RESPONSE_CHUNK)));

        consumeResponseChunks();

        verify(nativeResponse).reset(Http2Error.INTERNAL_ERROR.code());
    }

    @Test
    void should_not_abort_client_response_when_backend_body_completes() throws InterruptedException {
        final HttpServerResponse nativeResponse = mockVertxResponse();
        when(request.method()).thenReturn(HttpMethod.GET);
        wiremock.stubFor(get("/team").willReturn(ok(BACKEND_RESPONSE_BODY)));

        consumeResponseChunks();

        verify(nativeResponse, never()).reset(anyLong());
    }

    @Test
    void should_abort_client_response_when_backend_resets_its_http2_stream_mid_body() throws InterruptedException {
        final AtomicReference<io.vertx.core.http.HttpVersion> backendRequestVersion = new AtomicReference<>();
        final HttpServer backend = vertx
            .createHttpServer()
            .requestHandler(backendRequest -> {
                backendRequestVersion.set(backendRequest.version());
                final HttpServerResponse backendResponse = backendRequest.response();
                backendResponse.setChunked(true);
                backendResponse.write(BACKEND_RESPONSE_BODY).subscribe(() -> backendResponse.reset(Http2Error.CANCEL.code()));
            })
            .rxListen(0)
            .blockingGet();
        try {
            configuration.setTarget("http://localhost:" + backend.actualPort() + "/team");
            sharedConfiguration.getHttpOptions().setVersion(ProtocolVersion.HTTP_2);
            cut = new HttpConnector(configuration, sharedConfiguration, new HttpClientFactory());
            final HttpServerResponse nativeResponse = mockVertxResponse();
            when(request.method()).thenReturn(HttpMethod.GET);

            consumeResponseChunks();

            assertThat(backendRequestVersion.get()).isEqualTo(io.vertx.core.http.HttpVersion.HTTP_2);
            verify(nativeResponse).reset(Http2Error.INTERNAL_ERROR.code());
        } finally {
            backend.rxClose().blockingAwait(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        }
    }

    @Test
    void should_not_abort_client_response_when_backend_resets_its_http2_stream_after_the_full_body() throws InterruptedException {
        final AtomicReference<io.vertx.core.http.HttpVersion> backendRequestVersion = new AtomicReference<>();
        final HttpServer backend = vertx
            .createHttpServer()
            .requestHandler(backendRequest -> {
                backendRequestVersion.set(backendRequest.version());
                final HttpServerResponse backendResponse = backendRequest.response();
                backendResponse.putHeader(CONTENT_LENGTH, String.valueOf(BACKEND_RESPONSE_BODY.length()));
                backendResponse.write(BACKEND_RESPONSE_BODY).subscribe(() -> backendResponse.reset(Http2Error.CANCEL.code()));
            })
            .rxListen(0)
            .blockingGet();
        try {
            configuration.setTarget("http://localhost:" + backend.actualPort() + "/team");
            sharedConfiguration.getHttpOptions().setVersion(ProtocolVersion.HTTP_2);
            cut = new HttpConnector(configuration, sharedConfiguration, new HttpClientFactory());
            final HttpServerResponse nativeResponse = mockVertxResponse();
            when(request.method()).thenReturn(HttpMethod.GET);

            consumeResponseChunks();

            assertThat(backendRequestVersion.get()).isEqualTo(io.vertx.core.http.HttpVersion.HTTP_2);
            verify(nativeResponse, never()).reset(anyLong());
        } finally {
            backend.rxClose().blockingAwait(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        }
    }

    @Test
    void should_not_abort_client_response_when_client_cancels_mid_body() throws InterruptedException {
        final HttpServerResponse nativeResponse = mockVertxResponse(chunks -> chunks.take(1));
        when(request.method()).thenReturn(HttpMethod.GET);
        wiremock.stubFor(get("/team").willReturn(ok(BACKEND_RESPONSE_BODY.repeat(50)).withChunkedDribbleDelay(50, 5000)));

        consumeResponseChunks();

        verify(nativeResponse, never()).reset(anyLong());
    }

    private HttpServerResponse mockVertxResponse() {
        return mockVertxResponse(chunks -> chunks);
    }

    /**
     * Subscribes to the response chunks as soon as the connector sets them, as the server response does: the upstream
     * body is read from the moment the response head arrives. The consumer runs on the thread that emits the chunks, so
     * a cancel it makes happens on the event loop, as a client cancel does.
     */
    private HttpServerResponse mockVertxResponse(final FlowableTransformer<Buffer, Buffer> consumer) {
        final VertxHttpServerResponse vertxResponse = mock(VertxHttpServerResponse.class);
        final HttpServerResponse nativeResponse = mock(HttpServerResponse.class);
        when(ctx.response()).thenReturn(vertxResponse);
        when(vertxResponse.headers()).thenReturn(responseHeaders);
        lenient().when(vertxResponse.trailers()).thenReturn(HttpHeaders.create());
        lenient().when(vertxResponse.getNativeResponse()).thenReturn(nativeResponse);
        doAnswer(invocation -> {
            invocation.<Flowable<Buffer>>getArgument(0).compose(consumer).subscribe(responseChunks);
            return null;
        })
            .when(vertxResponse)
            .chunks(any());
        return nativeResponse;
    }

    private void consumeResponseChunks() throws InterruptedException {
        final TestObserver<Void> obs = cut.connect(ctx).test();
        assertNoTimeout(obs);
        obs.assertComplete();
        responseChunks.await(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        responseChunks.assertComplete();
    }
}
