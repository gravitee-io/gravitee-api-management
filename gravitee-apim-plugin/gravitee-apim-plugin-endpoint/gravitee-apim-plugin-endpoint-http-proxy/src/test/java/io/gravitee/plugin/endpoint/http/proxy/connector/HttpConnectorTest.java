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
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.ok;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.serverError;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static io.gravitee.gateway.api.http.HttpHeaderNames.CONTENT_LENGTH;
import static io.gravitee.gateway.api.http.HttpHeaderNames.HOST;
import static io.gravitee.gateway.api.http.HttpHeaderNames.TRANSFER_ENCODING;
import static io.gravitee.gateway.reactive.api.context.ContextAttributes.ATTR_REQUEST_ENDPOINT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import com.github.tomakehurst.wiremock.http.Fault;
import com.github.tomakehurst.wiremock.matching.EqualToPattern;
import com.github.tomakehurst.wiremock.matching.RequestPatternBuilder;
import io.gravitee.common.http.HttpHeader;
import io.gravitee.common.http.HttpMethod;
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
import io.gravitee.reporter.api.v4.metric.Metrics;
import io.netty.handler.codec.http2.Http2Error;
import io.reactivex.rxjava3.core.Flowable;
import io.reactivex.rxjava3.core.FlowableTransformer;
import io.reactivex.rxjava3.core.Single;
import io.reactivex.rxjava3.observers.TestObserver;
import io.reactivex.rxjava3.subscribers.TestSubscriber;
import io.vertx.core.http.HttpVersion;
import io.vertx.core.http.impl.headers.HeadersMultiMap;
import io.vertx.core.impl.NoStackTraceTimeoutException;
import io.vertx.rxjava3.core.Vertx;
import io.vertx.rxjava3.core.http.HttpServer;
import io.vertx.rxjava3.core.http.HttpServerResponse;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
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
    private static final String ERROR_ENDPOINT = "/error";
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
        final WireMockConfiguration wireMockConfiguration = wireMockConfig().dynamicPort().dynamicHttpsPort();
        wiremock = new WireMockServer(wireMockConfiguration);
        wiremock.start();
        vertx = Vertx.vertx();
    }

    @AfterAll
    static void tearDown() {
        wiremock.stop();
        wiremock.shutdownServer();
        vertx.close().blockingAwait(TIMEOUT_SECONDS, TimeUnit.SECONDS);
    }

    @BeforeEach
    void init() {
        final WireMockConfiguration wireMockConfiguration = wireMockConfig().dynamicPort().dynamicHttpsPort();
        wiremock = new WireMockServer(wireMockConfiguration);
        wiremock.start();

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

        lenient().when(ctx.getComponent(Vertx.class)).thenReturn(vertx);
        lenient().when(ctx.getComponent(Configuration.class)).thenReturn(mock(Configuration.class));

        configuration = new HttpProxyEndpointConnectorConfiguration();
        configuration.setTarget("http://localhost:" + wiremock.port() + "/team");
        sharedConfiguration = new HttpProxyEndpointConnectorSharedConfiguration();
        cut = new HttpConnector(configuration, sharedConfiguration, new HttpClientFactory());
    }

    @AfterEach
    void cleanUp() {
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
    void should_propagate_request_vertx_http_header_without_temporary_copy() throws InterruptedException {
        requestHeaders = new VertxHttpHeaders(new HeadersMultiMap());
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
        responseHeaders = new VertxHttpHeaders(new HeadersMultiMap());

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

    private void assertNoTimeout(TestObserver<Void> obs) throws InterruptedException {
        assertThat(obs.await(TIMEOUT_SECONDS, TimeUnit.SECONDS)).as("Should complete before timeout").isTrue();
    }

    @Test
    void should_keep_the_query_values_of_a_timeout_out_of_the_broken_body_warning() {
        final var logger = ((LoggerContext) LoggerFactory.getILoggerFactory()).getLogger(HttpConnector.class);
        final ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            cut.logBrokenResponseBody(
                "http://backend:8080/team?api-key=secret",
                new NoStackTraceTimeoutException(
                    "The timeout period of 10000ms has been exceeded while executing GET /team?api-key=secret for server backend:8080"
                )
            );
        } finally {
            logger.detachAppender(appender);
        }

        assertThat(appender.list)
            .singleElement()
            .extracting(ILoggingEvent::getFormattedMessage)
            .asString()
            .contains("http://backend:8080/team?api-key=***")
            .contains("GET /team?api-key=***")
            .doesNotContain("secret");
    }

    @Test
    void should_mask_the_query_values_of_the_backend_uri_when_logging_a_broken_backend_body() throws InterruptedException {
        mockVertxResponse();
        when(request.method()).thenReturn(HttpMethod.GET);
        configuration.setTarget("http://localhost:" + wiremock.port() + "/team?api-key=secret");
        cut = new HttpConnector(configuration, sharedConfiguration, new HttpClientFactory());
        wiremock.stubFor(get(urlPathEqualTo("/team")).willReturn(aResponse().withStatus(200).withFault(Fault.MALFORMED_RESPONSE_CHUNK)));
        final var logger = ((LoggerContext) LoggerFactory.getILoggerFactory()).getLogger(HttpConnector.class);
        final ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            consumeResponseChunks();
        } finally {
            logger.detachAppender(appender);
        }

        assertThat(appender.list)
            .filteredOn(event -> event.getLevel() == Level.WARN)
            .singleElement()
            .extracting(ILoggingEvent::getFormattedMessage)
            .asString()
            .contains("http://localhost:" + wiremock.port() + "/team?api-key=***")
            .doesNotContain("secret");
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
        final AtomicReference<HttpVersion> backendRequestVersion = new AtomicReference<>();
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

            assertThat(backendRequestVersion.get()).isEqualTo(HttpVersion.HTTP_2);
            verify(nativeResponse).reset(Http2Error.INTERNAL_ERROR.code());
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
