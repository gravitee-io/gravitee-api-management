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
package io.gravitee.gateway.handlers.api;

import static io.gravitee.common.component.Lifecycle.State.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.*;

import io.gravitee.common.event.EventManager;
import io.gravitee.gateway.api.Connector;
import io.gravitee.gateway.api.ExecutionContext;
import io.gravitee.gateway.api.Invoker;
import io.gravitee.gateway.api.Request;
import io.gravitee.gateway.api.Response;
import io.gravitee.gateway.api.buffer.Buffer;
import io.gravitee.gateway.api.context.MutableExecutionContext;
import io.gravitee.gateway.api.endpoint.resolver.EndpointResolver;
import io.gravitee.gateway.api.endpoint.resolver.ProxyEndpoint;
import io.gravitee.gateway.api.handler.Handler;
import io.gravitee.gateway.api.http.HttpHeaders;
import io.gravitee.gateway.api.processor.ProcessorFailure;
import io.gravitee.gateway.api.proxy.ProxyConnection;
import io.gravitee.gateway.api.proxy.ProxyRequest;
import io.gravitee.gateway.api.proxy.ProxyResponse;
import io.gravitee.gateway.core.endpoint.lifecycle.GroupLifecycleManager;
import io.gravitee.gateway.core.failover.FailoverInvoker;
import io.gravitee.gateway.core.failover.FailoverOptions;
import io.gravitee.gateway.core.invoker.V3InvokerAttributes;
import io.gravitee.gateway.core.processor.StreamableProcessor;
import io.gravitee.gateway.core.processor.chain.DefaultStreamableProcessorChain;
import io.gravitee.gateway.core.processor.chain.StreamableProcessorChain;
import io.gravitee.gateway.handlers.accesspoint.manager.AccessPointManager;
import io.gravitee.gateway.handlers.api.definition.Api;
import io.gravitee.gateway.handlers.api.processor.OnErrorProcessorChainFactory;
import io.gravitee.gateway.handlers.api.processor.RequestProcessorChainFactory;
import io.gravitee.gateway.handlers.api.processor.ResponseProcessorChainFactory;
import io.gravitee.gateway.opentelemetry.TracingContext;
import io.gravitee.gateway.policy.DirectPolicyChain;
import io.gravitee.gateway.policy.NoOpPolicyChain;
import io.gravitee.gateway.policy.PolicyManager;
import io.gravitee.gateway.reactor.handler.HttpAcceptorFactory;
import io.gravitee.gateway.resource.ResourceLifecycleManager;
import io.gravitee.node.api.Node;
import io.gravitee.node.api.configuration.Configuration;
import io.gravitee.policy.api.PolicyResult;
import io.gravitee.reporter.api.http.Metrics;
import io.reactivex.rxjava3.core.Observable;
import io.reactivex.rxjava3.observers.TestObserver;
import io.reactivex.rxjava3.schedulers.Schedulers;
import io.vertx.core.Vertx;
import java.util.Date;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Function;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Answers;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.opentest4j.AssertionFailedError;

/**
 * @author GraviteeSource Team
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class ApiReactorHandlerTest {

    @Mock
    private GroupLifecycleManager groupLifecycleManager;

    @Mock
    private PolicyManager policyManager;

    @Mock
    private ResourceLifecycleManager resourceLifecycleManager;

    @Mock
    private MutableExecutionContext executionContext;

    @Mock(answer = Answers.RETURNS_DEEP_STUBS)
    private RequestProcessorChainFactory requestProcessorChainFactory;

    @Mock(answer = Answers.RETURNS_DEEP_STUBS)
    private OnErrorProcessorChainFactory errorProcessorChainFactory;

    @Mock
    private Configuration configuration;

    @Mock
    private AccessPointManager accessPointManager;

    @Mock
    private EventManager eventManager;

    @Mock
    Node node;

    @Mock
    Api api;

    @Mock
    Request request;

    @Mock
    Response response;

    @Mock(answer = Answers.RETURNS_DEEP_STUBS)
    private ResponseProcessorChainFactory responseProcessorChainFactory;

    @BeforeEach
    public void setUp() {
        when(node.lifecycleState()).thenReturn(STARTED);
        when(request.metrics()).thenReturn(Metrics.on(0).build());
        when(executionContext.request()).thenReturn(request);
        when(api.getDeployedAt()).thenReturn(new Date());
    }

    @Test
    public void stopShouldWaitWithPendingRequest() throws Exception {
        final long pendingRequestsTimeout = 10000L;

        ApiReactorHandler handler = createHandler(pendingRequestsTimeout);

        // handle one request that will not terminate
        handler.doHandle(executionContext, ctx -> {});

        TestObserver<Boolean> stopObserver = stopAndObserve(handler);
        assertFalse(stopObserver.await(1, TimeUnit.SECONDS));

        verify(policyManager, never()).stop();
        verify(resourceLifecycleManager, never()).stop();
        verify(groupLifecycleManager, never()).stop();
    }

    @Test
    public void stopShouldNotWaitWithNoPendingRequest() throws Exception {
        final long pendingRequestsTimeout = 15000L;

        ApiReactorHandler handler = createHandler(pendingRequestsTimeout);

        TestObserver<Boolean> stopObserver = stopAndObserve(handler);
        assertTrue(stopObserver.await(1, TimeUnit.SECONDS));

        verify(policyManager, times(1)).stop();
        verify(resourceLifecycleManager, times(1)).stop();
        verify(groupLifecycleManager, times(1)).stop();
    }

    @Test
    public void stopShouldNotWaitForFailedRequests() throws Exception {
        final long pendingRequestsTimeout = 5000L;

        // make any handled request fail
        DirectPolicyChain failingPolicyChain = new DirectPolicyChain(PolicyResult.failure("error"), executionContext);
        when(requestProcessorChainFactory.create()).thenReturn(new DefaultStreamableProcessorChain<>(List.of(failingPolicyChain)));

        NoOpPolicyChain noOpPolicyChain = new NoOpPolicyChain(executionContext);
        when(errorProcessorChainFactory.create()).thenReturn(new DefaultStreamableProcessorChain<>(List.of(noOpPolicyChain)));

        ApiReactorHandler handler = createHandler(pendingRequestsTimeout);

        // handle one request
        handler.doHandle(executionContext, ctx -> {});

        verify(errorProcessorChainFactory, times(1)).create();
        verify(requestProcessorChainFactory, times(1)).create();

        TestObserver<Boolean> stopObserver = stopAndObserve(handler);
        assertTrue(stopObserver.await(1, TimeUnit.SECONDS));

        verify(policyManager, times(1)).stop();
        verify(resourceLifecycleManager, times(1)).stop();
        verify(groupLifecycleManager, times(1)).stop();
    }

    @Test
    public void shouldPublishCancelUpstreamThatCancelsConnectionAndEndsExchange() throws Exception {
        when(requestProcessorChainFactory.create()).thenReturn(
            new DefaultStreamableProcessorChain<>(List.of(new NoOpPolicyChain(executionContext)))
        );
        when(errorProcessorChainFactory.create()).thenReturn(
            new DefaultStreamableProcessorChain<>(List.of(new NoOpPolicyChain(executionContext)))
        );
        final ProxyConnection upstreamConnection = mock(ProxyConnection.class);
        final Invoker invoker = (ctx, stream, connectionHandler) -> connectionHandler.handle(upstreamConnection);
        when(executionContext.getAttribute(ExecutionContext.ATTR_INVOKER)).thenReturn(invoker);

        ApiReactorHandler handler = createHandler(5000L);
        final AtomicBoolean exchangeEnded = new AtomicBoolean();

        handler.doHandle(executionContext, ctx -> exchangeEnded.set(true));

        final ArgumentCaptor<Object> cancelUpstream = ArgumentCaptor.forClass(Object.class);
        verify(executionContext).setAttribute(eq(V3InvokerAttributes.ATTR_INTERNAL_V3_CANCEL_UPSTREAM), cancelUpstream.capture());
        assertTrue(cancelUpstream.getValue() instanceof Runnable);
        verify(upstreamConnection, never()).cancel();
        assertFalse(exchangeEnded.get());

        ((Runnable) cancelUpstream.getValue()).run();

        verify(upstreamConnection).cancel();
        assertTrue(exchangeEnded.get());
        // The exchange no longer counts as pending, so undeploying does not wait for the pending requests timeout.
        assertTrue(stopAndObserve(handler).await(1, TimeUnit.SECONDS));
    }

    @Test
    public void shouldCancelUpstreamAndEndExchangeOnceWhenRequestTimesOutWhileStreaming() throws Exception {
        final Upstream upstream = givenUpstream();
        final ApiReactorHandler handler = createHandler(5000L);
        final AtomicInteger exchangeEnds = new AtomicInteger();

        handler.doHandle(executionContext, ctx -> exchangeEnds.incrementAndGet());
        upstream.respond();

        lastTimeoutHandler().handle(1L);

        verify(upstream.connection).cancel();
        assertEquals(1, exchangeEnds.get());
        assertEquals("REQUEST_TIMEOUT", lastFailure().key());
        final long apiResponseTime = assertApiResponseTimeIsDuration();

        // The backend ends its stream after the cut, then the client goes away
        upstream.end();
        cancelUpstream().run();

        assertEquals(1, exchangeEnds.get());
        verify(errorProcessorChainFactory, times(1)).create();
        assertEquals("REQUEST_TIMEOUT", lastFailure().key());
        assertEquals(apiResponseTime, request.metrics().getApiResponseTimeMs());
        verify(response, never()).trailers();
        assertNoPendingRequest(handler);
    }

    @Test
    public void shouldCancelUpstreamHandedOverAfterRequestTimeout() throws Exception {
        final Upstream upstream = givenUpstream();
        final AtomicReference<Handler<ProxyConnection>> connectionHandler = new AtomicReference<>();
        when(executionContext.getAttribute(ExecutionContext.ATTR_INVOKER)).thenReturn(
            (Invoker) (ctx, stream, handler) -> connectionHandler.set(handler)
        );
        final ApiReactorHandler handler = createHandler(5000L);
        final AtomicInteger exchangeEnds = new AtomicInteger();

        handler.doHandle(executionContext, ctx -> exchangeEnds.incrementAndGet());
        lastTimeoutHandler().handle(1L);

        assertEquals(1, exchangeEnds.get());
        verify(upstream.connection, never()).cancel();

        connectionHandler.get().handle(upstream.connection);
        verify(upstream.connection).cancel();

        upstream.respond();
        verify(upstream.proxyResponse, never()).resume();
        assertEquals(1, exchangeEnds.get());
        assertNoPendingRequest(handler);
    }

    @Test
    public void shouldEndExchangeOnceWhenBackendEndsAfterClientAbort() throws Exception {
        final Upstream upstream = givenUpstream();
        final ApiReactorHandler handler = createHandler(5000L);
        final AtomicInteger exchangeEnds = new AtomicInteger();

        handler.doHandle(executionContext, ctx -> exchangeEnds.incrementAndGet());
        upstream.respond();

        cancelUpstream().run();

        verify(upstream.connection).cancel();
        assertEquals(1, exchangeEnds.get());
        assertEquals("CLIENT_CLOSED_REQUEST", lastFailure().key());
        final long apiResponseTime = assertApiResponseTimeIsDuration();

        upstream.end();

        assertEquals(1, exchangeEnds.get());
        assertEquals(apiResponseTime, request.metrics().getApiResponseTimeMs());
        assertNoPendingRequest(handler);
    }

    @Test
    public void shouldEndStreamedExchangeOnceWithApiResponseTimeAsDuration() throws Exception {
        final Upstream upstream = givenUpstream();
        final ApiReactorHandler handler = createHandler(5000L);
        final AtomicInteger exchangeEnds = new AtomicInteger();

        handler.doHandle(executionContext, ctx -> exchangeEnds.incrementAndGet());
        upstream.respond();
        upstream.end();

        assertEquals(1, exchangeEnds.get());
        final long apiResponseTime = assertApiResponseTimeIsDuration();

        // Nothing that comes after the end fails the exchange again
        cancelUpstream().run();
        lastTimeoutHandler().handle(1L);

        assertEquals(1, exchangeEnds.get());
        verify(errorProcessorChainFactory, never()).create();
        assertEquals(apiResponseTime, request.metrics().getApiResponseTimeMs());
        assertNoPendingRequest(handler);
    }

    @Test
    public void shouldIgnoreLaterFailureWhileRequestTimeoutResponseIsWritten() throws Exception {
        final Upstream upstream = givenUpstream();
        final StreamableProcessorChain<ExecutionContext, Buffer, StreamableProcessor<ExecutionContext, Buffer>> errorChain = mockChain();
        when(errorProcessorChainFactory.create()).thenReturn(errorChain);
        final ApiReactorHandler handler = createHandler(5000L);
        final AtomicInteger exchangeEnds = new AtomicInteger();

        handler.doHandle(executionContext, ctx -> exchangeEnds.incrementAndGet());
        upstream.respond();
        lastTimeoutHandler().handle(1L);

        // The client goes away and the backend ends its stream before the timeout response is written
        cancelUpstream().run();
        upstream.end();

        verify(errorProcessorChainFactory, times(1)).create();
        assertEquals("REQUEST_TIMEOUT", lastFailure().key());
        assertEquals(0, exchangeEnds.get());
        verify(response, never()).trailers();

        lastHandler(errorChain).handle(null);
        assertEquals(1, exchangeEnds.get());
    }

    @Test
    public void shouldEndExchangeOnceWhenRequestChainExitsWhileRequestTimeoutResponseIsWritten() throws Exception {
        givenUpstream();
        final StreamableProcessorChain<ExecutionContext, Buffer, StreamableProcessor<ExecutionContext, Buffer>> requestChain = mockChain();
        when(requestProcessorChainFactory.create()).thenReturn(requestChain);
        final StreamableProcessorChain<ExecutionContext, Buffer, StreamableProcessor<ExecutionContext, Buffer>> errorChain = mockChain();
        when(errorProcessorChainFactory.create()).thenReturn(errorChain);
        final ApiReactorHandler handler = createHandler(5000L);
        final AtomicInteger exchangeEnds = new AtomicInteger();

        handler.doHandle(executionContext, ctx -> exchangeEnds.incrementAndGet());
        // The timeout fires while a request policy is still running, then that policy exits
        lastTimeoutHandler().handle(1L);
        final ArgumentCaptor<Handler<Void>> exitHandler = ArgumentCaptor.forClass(Handler.class);
        verify(requestChain).exitHandler(exitHandler.capture());
        exitHandler.getValue().handle(null);

        // The failure owns the end: the call is reported once its error flow is done
        assertEquals(0, exchangeEnds.get());
        lastHandler(errorChain).handle(null);
        assertEquals(1, exchangeEnds.get());
        assertNoPendingRequest(handler);
    }

    @Test
    public void shouldReportApiResponseTimeAsDurationWhenUpstreamConnectionFails() throws Exception {
        final Upstream upstream = givenUpstream();
        final ProxyResponse connectionFailure = mock(ProxyResponse.class, withSettings().extraInterfaces(ProcessorFailure.class));
        when(connectionFailure.connected()).thenReturn(false);
        when(connectionFailure.status()).thenReturn(502);
        final ApiReactorHandler handler = createHandler(5000L);
        final AtomicInteger exchangeEnds = new AtomicInteger();

        handler.doHandle(executionContext, ctx -> exchangeEnds.incrementAndGet());
        upstream.respond(connectionFailure);

        assertEquals(1, exchangeEnds.get());
        assertApiResponseTimeIsDuration();
    }

    @Test
    public void shouldEndClientAbortedExchangeOnceWhenCancellationEndsBackendStream() throws Exception {
        final Upstream upstream = givenUpstream();
        final ApiReactorHandler handler = createHandler(5000L);
        final AtomicInteger exchangeEnds = new AtomicInteger();

        handler.doHandle(executionContext, ctx -> exchangeEnds.incrementAndGet());
        upstream.respond();
        upstream.endStreamOnCancel();

        cancelUpstream().run();

        assertEquals(1, exchangeEnds.get());
        assertEquals("CLIENT_CLOSED_REQUEST", lastFailure().key());
        verify(response, never()).trailers();
    }

    @Test
    public void shouldEndExchangeOnceWithStreamFailureWhenCancellationEndsBackendStream() throws Exception {
        final Upstream upstream = givenUpstream();
        final StreamableProcessorChain<ExecutionContext, Buffer, StreamableProcessor<ExecutionContext, Buffer>> requestChain = mockChain();
        when(requestProcessorChainFactory.create()).thenReturn(requestChain);
        final ProcessorFailure streamFailure = mock(ProcessorFailure.class);
        when(streamFailure.key()).thenReturn("STREAM_FAILURE");
        final ApiReactorHandler handler = createHandler(5000L);
        final AtomicInteger exchangeEnds = new AtomicInteger();

        handler.doHandle(executionContext, ctx -> exchangeEnds.incrementAndGet());
        lastHandler(requestChain).handle(executionContext);
        upstream.respond();
        upstream.endStreamOnCancel();

        lastStreamErrorHandler(requestChain).handle(streamFailure);

        verify(upstream.connection).cancel();
        assertEquals(1, exchangeEnds.get());
        assertEquals("STREAM_FAILURE", lastFailure().key());
        verify(response, never()).trailers();
    }

    @Test
    public void shouldIgnoreBackendEndReportedAgainAfterExchangeEnded() throws Exception {
        final Upstream upstream = givenUpstream();
        final ApiReactorHandler handler = createHandler(5000L);
        final AtomicInteger exchangeEnds = new AtomicInteger();

        handler.doHandle(executionContext, ctx -> exchangeEnds.incrementAndGet());
        upstream.respond();
        upstream.end();
        // The connector reports the end a second time (a connection error after the last chunk)
        upstream.end();

        assertEquals(1, exchangeEnds.get());
        verify(response, times(1)).trailers();
        assertNoPendingRequest(handler);
    }

    @Test
    public void shouldReportApiResponseTimeAsDurationWhenUpstreamIsUnavailable() throws Exception {
        final Upstream upstream = givenUpstream();
        final ProxyResponse unavailable = mock(ProxyResponse.class);
        when(unavailable.connected()).thenReturn(false);
        when(unavailable.status()).thenReturn(503);
        final ApiReactorHandler handler = createHandler(5000L);
        final AtomicInteger exchangeEnds = new AtomicInteger();

        handler.doHandle(executionContext, ctx -> exchangeEnds.incrementAndGet());
        upstream.respond(unavailable);

        assertEquals(1, exchangeEnds.get());
        verify(errorProcessorChainFactory, never()).create();
        assertApiResponseTimeIsDuration();
    }

    @Test
    public void shouldEndExchangeWhenResponseWasEndedBeforeUpstreamResponse() throws Exception {
        final Upstream upstream = givenUpstream();
        final ApiReactorHandler handler = createHandler(5000L);
        final AtomicInteger exchangeEnds = new AtomicInteger();

        handler.doHandle(executionContext, ctx -> exchangeEnds.incrementAndGet());
        when(response.ended()).thenReturn(true);
        upstream.respond();

        assertEquals(1, exchangeEnds.get());
        verify(upstream.proxyResponse).cancel();
        assertApiResponseTimeIsDuration();
        verify(upstream.proxyResponse, never()).resume();
        assertNoPendingRequest(handler);
    }

    @Test
    public void shouldEndTimedOutExchangeOnceWhenCancellationEndsBackendStream() throws Exception {
        final Upstream upstream = givenUpstream();
        final ApiReactorHandler handler = createHandler(5000L);
        final AtomicInteger exchangeEnds = new AtomicInteger();

        handler.doHandle(executionContext, ctx -> exchangeEnds.incrementAndGet());
        upstream.respond();
        upstream.endStreamOnCancel();

        lastTimeoutHandler().handle(1L);

        verify(upstream.connection).cancel();
        assertEquals(1, exchangeEnds.get());
        assertEquals("REQUEST_TIMEOUT", lastFailure().key());
        verify(response, never()).trailers();
        assertNoPendingRequest(handler);
    }

    @Test
    public void shouldEndExchangeOnceWithResponseFailureWhenCancellationEndsBackendResponse() throws Exception {
        assertResponseFailureEndsExchangeOnceWhenCancellationEndsBackendResponse(ApiReactorHandlerTest::lastErrorHandler);
    }

    @Test
    public void shouldEndExchangeOnceWithResponseStreamFailureWhenCancellationEndsBackendResponse() throws Exception {
        assertResponseFailureEndsExchangeOnceWhenCancellationEndsBackendResponse(ApiReactorHandlerTest::lastStreamErrorHandler);
    }

    @Test
    public void shouldIgnoreBackendChunkAfterRequestTimeout() throws Exception {
        final Upstream upstream = givenUpstream();
        final ApiReactorHandler handler = createHandler(5000L);

        handler.doHandle(executionContext, ctx -> {});
        upstream.respond();
        lastTimeoutHandler().handle(1L);

        upstream.write(Buffer.buffer("late"));

        verify(response, never()).write(any());
        assertNoPendingRequest(handler);
    }

    @Test
    public void shouldCancelUpstreamAndEndExchangeWhenRequestTimeoutErrorFlowThrows() throws Exception {
        final Upstream upstream = givenUpstream();
        final ApiReactorHandler handler = createHandler(5000L);
        final AtomicInteger exchangeEnds = new AtomicInteger();

        handler.doHandle(executionContext, ctx -> exchangeEnds.incrementAndGet());
        upstream.respond();
        doThrow(new IllegalStateException("error flow failure")).when(errorProcessorChainFactory).create();
        final Handler<Long> timeoutHandler = lastTimeoutHandler();

        assertThrows(IllegalStateException.class, () -> timeoutHandler.handle(1L));
        verify(upstream.connection).cancel();
        assertEquals(1, exchangeEnds.get());
        assertNoPendingRequest(handler);
    }

    @Test
    public void shouldEndTimedOutExchangeOnceWhenErrorFlowFails() throws Exception {
        final Upstream upstream = givenUpstream();
        final StreamableProcessorChain<ExecutionContext, Buffer, StreamableProcessor<ExecutionContext, Buffer>> errorChain = mockChain();
        when(errorProcessorChainFactory.create()).thenReturn(errorChain);
        final ProcessorFailure errorFlowFailure = mock(ProcessorFailure.class);
        final ApiReactorHandler handler = createHandler(5000L);
        final AtomicInteger exchangeEnds = new AtomicInteger();

        handler.doHandle(executionContext, ctx -> exchangeEnds.incrementAndGet());
        upstream.respond();
        lastTimeoutHandler().handle(1L);
        assertEquals(0, exchangeEnds.get());

        lastErrorHandler(errorChain).handle(errorFlowFailure);

        assertEquals(1, exchangeEnds.get());
        assertNoPendingRequest(handler);
    }

    @Test
    public void shouldEndExchangeWithoutUpstreamResponseWhenResponseWasEndedBefore() throws Exception {
        final Upstream upstream = givenUpstream();
        final ApiReactorHandler handler = createHandler(5000L);
        final AtomicInteger exchangeEnds = new AtomicInteger();

        handler.doHandle(executionContext, ctx -> exchangeEnds.incrementAndGet());
        when(response.ended()).thenReturn(true);
        upstream.respond(null);

        assertEquals(1, exchangeEnds.get());
        assertNoPendingRequest(handler);
    }

    @Test
    public void shouldNotInvokeUpstreamWhenRequestTimesOutDuringRequestPolicies() throws Exception {
        givenUpstream();
        final StreamableProcessorChain<ExecutionContext, Buffer, StreamableProcessor<ExecutionContext, Buffer>> requestChain = mockChain();
        when(requestProcessorChainFactory.create()).thenReturn(requestChain);
        final AtomicBoolean upstreamInvoked = new AtomicBoolean();
        lenient()
            .when(executionContext.getAttribute(ExecutionContext.ATTR_INVOKER))
            .thenReturn((Invoker) (ctx, stream, connectionHandler) -> upstreamInvoked.set(true));
        final ApiReactorHandler handler = createHandler(5000L);
        final AtomicInteger exchangeEnds = new AtomicInteger();

        handler.doHandle(executionContext, ctx -> exchangeEnds.incrementAndGet());
        // The timeout fires while a request policy is still running, then the request policies are done
        lastTimeoutHandler().handle(1L);
        lastHandler(requestChain).handle(executionContext);

        assertFalse(upstreamInvoked.get());
        assertEquals(1, exchangeEnds.get());
        assertEquals("REQUEST_TIMEOUT", lastFailure().key());
        assertNoPendingRequest(handler);
    }

    @Test
    public void shouldNotCancelUnconnectedUpstreamResponseWhenResponseWasEndedBefore() throws Exception {
        final Upstream upstream = givenUpstream();
        final ProxyResponse unavailable = mock(ProxyResponse.class);
        final ApiReactorHandler handler = createHandler(5000L);
        final AtomicInteger exchangeEnds = new AtomicInteger();

        handler.doHandle(executionContext, ctx -> exchangeEnds.incrementAndGet());
        when(response.ended()).thenReturn(true);
        upstream.respond(unavailable);

        assertEquals(1, exchangeEnds.get());
        verify(unavailable, never()).cancel();
        assertNoPendingRequest(handler);
    }

    @Test
    public void shouldCancelFailoverAttemptInFlightAndStopRetryingWhenRequestTimesOut() throws Exception {
        assertFailoverAttemptCancelledOnFailure(requestChain -> lastTimeoutHandler().handle(1L), "REQUEST_TIMEOUT");
    }

    @Test
    public void shouldCancelFailoverAttemptInFlightAndStopRetryingOnRequestStreamFailure() throws Exception {
        final ProcessorFailure streamFailure = mock(ProcessorFailure.class);
        when(streamFailure.key()).thenReturn("REQUEST_STREAM_FAILURE");
        assertFailoverAttemptCancelledOnFailure(
            requestChain -> lastStreamErrorHandler(requestChain).handle(streamFailure),
            "REQUEST_STREAM_FAILURE"
        );
    }

    /**
     * Drives a real failover invoker whose backend accepts the connection but never answers, then fails the exchange.
     */
    private void assertFailoverAttemptCancelledOnFailure(
        Consumer<StreamableProcessor<ExecutionContext, Buffer>> fail,
        String expectedFailureKey
    ) throws Exception {
        givenUpstream();
        final StreamableProcessorChain<ExecutionContext, Buffer, StreamableProcessor<ExecutionContext, Buffer>> requestChain = mockChain();
        when(requestProcessorChainFactory.create()).thenReturn(requestChain);
        final Connector connector = mock(Connector.class);
        final ProxyConnection upstreamConnection = mock(ProxyConnection.class);
        doAnswer(i -> {
            i.<Handler<ProxyConnection>>getArgument(2).handle(upstreamConnection);
            return null;
        })
            .when(connector)
            .request(any(), any(), any());
        final ProxyEndpoint proxyEndpoint = mock(ProxyEndpoint.class);
        when(proxyEndpoint.available()).thenReturn(true);
        when(proxyEndpoint.createProxyRequest(any(Request.class), any(Function.class))).thenReturn(mock(ProxyRequest.class));
        when(proxyEndpoint.connector()).thenReturn(connector);
        final EndpointResolver endpointResolver = mock(EndpointResolver.class);
        when(endpointResolver.resolve(any())).thenReturn(proxyEndpoint);
        final AtomicReference<Object> cancelUpstream = new AtomicReference<>();
        doAnswer(i -> {
            cancelUpstream.set(i.getArgument(1));
            return null;
        })
            .when(executionContext)
            .setAttribute(eq(V3InvokerAttributes.ATTR_INTERNAL_V3_CANCEL_UPSTREAM), any());
        when(executionContext.getAttribute(V3InvokerAttributes.ATTR_INTERNAL_V3_CANCEL_UPSTREAM)).thenAnswer(i -> cancelUpstream.get());

        final Vertx vertx = Vertx.vertx();
        final Queue<Throwable> unhandledErrors = new ConcurrentLinkedQueue<>();
        vertx.exceptionHandler(unhandledErrors::add);
        try {
            final FailoverInvoker failoverInvoker = new FailoverInvoker(
                vertx,
                endpointResolver,
                new FailoverOptions().setMaxAttempts(2).setRetryTimeout(200L)
            );
            when(executionContext.getAttribute(ExecutionContext.ATTR_INVOKER)).thenReturn(failoverInvoker);
            final ApiReactorHandler handler = createHandler(5000L);
            final AtomicInteger exchangeEnds = new AtomicInteger();

            handler.doHandle(executionContext, ctx -> exchangeEnds.incrementAndGet());
            lastHandler(requestChain).handle(executionContext);
            // The attempt is in flight once the failover listens to its connection
            verify(upstreamConnection, timeout(5000)).responseHandler(any());

            fail.accept(requestChain);

            verify(upstreamConnection).cancel();
            // The failover completes once it gives up, and hands its bad gateway connection over
            verify(request, timeout(5000)).customFrameHandler(any());
            verify(connector, times(1)).request(any(), any(), any());
            assertEquals(1, exchangeEnds.get());
            assertEquals(expectedFailureKey, lastFailure().key());
            assertNoPendingRequest(handler);
            assertTrue(unhandledErrors.isEmpty());
        } finally {
            vertx.close();
        }
    }

    private void assertResponseFailureEndsExchangeOnceWhenCancellationEndsBackendResponse(
        Function<StreamableProcessor<ExecutionContext, Buffer>, Handler<ProcessorFailure>> failureHandlerOf
    ) throws Exception {
        final Upstream upstream = givenUpstream();
        final StreamableProcessorChain<ExecutionContext, Buffer, StreamableProcessor<ExecutionContext, Buffer>> responseChain = mockChain();
        when(responseProcessorChainFactory.create()).thenReturn(responseChain);
        final ProcessorFailure responseFailure = mock(ProcessorFailure.class);
        when(responseFailure.key()).thenReturn("RESPONSE_FAILURE");
        final ApiReactorHandler handler = createHandler(5000L);
        final AtomicInteger exchangeEnds = new AtomicInteger();

        handler.doHandle(executionContext, ctx -> exchangeEnds.incrementAndGet());
        upstream.respond();
        lastHandler(responseChain).handle(executionContext);
        // The response chain ends the exchange when its stream ends, and the cancellation ends the backend response
        final ArgumentCaptor<Handler<Void>> responseChainEndHandler = ArgumentCaptor.forClass(Handler.class);
        verify(responseChain).endHandler(responseChainEndHandler.capture());
        // Only reached when the cancellation ends the backend response of a running exchange
        lenient()
            .doAnswer(i -> {
                responseChainEndHandler.getValue().handle(null);
                return null;
            })
            .when(responseChain)
            .end();
        doAnswer(i -> {
            upstream.end();
            return null;
        })
            .when(upstream.proxyResponse)
            .cancel();

        failureHandlerOf.apply(responseChain).handle(responseFailure);

        verify(upstream.proxyResponse).cancel();
        assertEquals(1, exchangeEnds.get());
        assertEquals("RESPONSE_FAILURE", lastFailure().key());
        verify(response, never()).trailers();
        assertNoPendingRequest(handler);
    }

    private Upstream givenUpstream() {
        when(requestProcessorChainFactory.create()).thenAnswer(i -> noOpChain());
        lenient()
            .when(errorProcessorChainFactory.create())
            .thenAnswer(i -> noOpChain());
        lenient()
            .when(responseProcessorChainFactory.create())
            .thenAnswer(i -> noOpChain());
        when(executionContext.response()).thenReturn(response);
        lenient().when(response.headers()).thenReturn(HttpHeaders.create());
        lenient().when(response.trailers()).thenReturn(HttpHeaders.create());

        final Upstream upstream = new Upstream();
        lenient()
            .when(executionContext.getAttribute(ExecutionContext.ATTR_INVOKER))
            .thenReturn((Invoker) (ctx, stream, connectionHandler) -> connectionHandler.handle(upstream.connection));
        return upstream;
    }

    @SuppressWarnings("unchecked")
    private static StreamableProcessorChain<ExecutionContext, Buffer, StreamableProcessor<ExecutionContext, Buffer>> mockChain() {
        return mock(StreamableProcessorChain.class, Answers.RETURNS_SELF);
    }

    private DefaultStreamableProcessorChain<?, ?, ?> noOpChain() {
        return new DefaultStreamableProcessorChain<>(List.of(new NoOpPolicyChain(executionContext)));
    }

    private Handler<Long> lastTimeoutHandler() {
        final ArgumentCaptor<Handler<Long>> timeoutHandler = ArgumentCaptor.forClass(Handler.class);
        verify(request, atLeastOnce()).timeoutHandler(timeoutHandler.capture());
        return timeoutHandler.getValue();
    }

    private static Handler<ExecutionContext> lastHandler(StreamableProcessor<ExecutionContext, Buffer> chain) {
        final ArgumentCaptor<Handler<ExecutionContext>> handler = ArgumentCaptor.forClass(Handler.class);
        verify(chain).handler(handler.capture());
        return handler.getValue();
    }

    private static Handler<ProcessorFailure> lastErrorHandler(StreamableProcessor<ExecutionContext, Buffer> chain) {
        final ArgumentCaptor<Handler<ProcessorFailure>> handler = ArgumentCaptor.forClass(Handler.class);
        verify(chain).errorHandler(handler.capture());
        return handler.getValue();
    }

    private static Handler<ProcessorFailure> lastStreamErrorHandler(StreamableProcessor<ExecutionContext, Buffer> chain) {
        final ArgumentCaptor<Handler<ProcessorFailure>> handler = ArgumentCaptor.forClass(Handler.class);
        verify(chain, atLeastOnce()).streamErrorHandler(handler.capture());
        return handler.getValue();
    }

    private Runnable cancelUpstream() {
        final ArgumentCaptor<Object> cancelUpstream = ArgumentCaptor.forClass(Object.class);
        verify(executionContext).setAttribute(eq(V3InvokerAttributes.ATTR_INTERNAL_V3_CANCEL_UPSTREAM), cancelUpstream.capture());
        return (Runnable) cancelUpstream.getValue();
    }

    private ProcessorFailure lastFailure() {
        final ArgumentCaptor<Object> failure = ArgumentCaptor.forClass(Object.class);
        verify(executionContext, atLeastOnce()).setAttribute(eq(ExecutionContext.ATTR_PREFIX + "failure"), failure.capture());
        return (ProcessorFailure) failure.getValue();
    }

    /**
     * Fails when an exchange was not released, or was released twice.
     */
    private static void assertNoPendingRequest(ApiReactorHandler handler) {
        assertEquals(0, handler.pendingRequests());
    }

    private long assertApiResponseTimeIsDuration() {
        final long apiResponseTime = request.metrics().getApiResponseTimeMs();
        assertTrue(apiResponseTime >= 0 && apiResponseTime < 5000);
        return apiResponseTime;
    }

    private static class Upstream {

        private final ProxyConnection connection = mock(ProxyConnection.class);
        private final ProxyResponse proxyResponse = mock(ProxyResponse.class, Answers.RETURNS_SELF);

        private Upstream() {
            lenient().when(proxyResponse.connected()).thenReturn(true);
            lenient().when(proxyResponse.status()).thenReturn(200);
            lenient().when(proxyResponse.headers()).thenReturn(HttpHeaders.create());
            final HttpHeaders trailers = HttpHeaders.create();
            trailers.add("X-Trailer", "value");
            lenient().when(proxyResponse.trailers()).thenReturn(trailers);
        }

        private void respond() {
            respond(proxyResponse);
        }

        private void respond(ProxyResponse response) {
            final ArgumentCaptor<Handler<ProxyResponse>> responseHandler = ArgumentCaptor.forClass(Handler.class);
            verify(connection).responseHandler(responseHandler.capture());
            responseHandler.getValue().handle(response);
        }

        /**
         * Like the HTTP connector, whose request reset ends the backend response it was streaming.
         */
        private void endStreamOnCancel() {
            doAnswer(i -> {
                end();
                return connection;
            })
                .when(connection)
                .cancel();
        }

        private void write(Buffer chunk) {
            final ArgumentCaptor<Handler<Buffer>> bodyHandler = ArgumentCaptor.forClass(Handler.class);
            verify(proxyResponse).bodyHandler(bodyHandler.capture());
            bodyHandler.getValue().handle(chunk);
        }

        private void end() {
            final ArgumentCaptor<Handler<Void>> endHandler = ArgumentCaptor.forClass(Handler.class);
            verify(proxyResponse).endHandler(endHandler.capture());
            endHandler.getValue().handle(null);
        }
    }

    private ApiReactorHandler createHandler(long pendingRequestsTimeout) {
        ApiReactorHandler apiReactorHandler = new ApiReactorHandler(
            configuration,
            api,
            accessPointManager,
            eventManager,
            new HttpAcceptorFactory(false),
            TracingContext.noop()
        );
        apiReactorHandler.setNode(node);
        apiReactorHandler.setPendingRequestsTimeout(pendingRequestsTimeout);
        apiReactorHandler.setGroupLifecycleManager(groupLifecycleManager);
        apiReactorHandler.setResourceLifecycleManager(resourceLifecycleManager);
        apiReactorHandler.setPolicyManager(policyManager);
        apiReactorHandler.setRequestProcessorChain(requestProcessorChainFactory);
        apiReactorHandler.setErrorProcessorChain(errorProcessorChainFactory);
        apiReactorHandler.setResponseProcessorChain(responseProcessorChainFactory);
        return apiReactorHandler;
    }

    private static TestObserver<Boolean> stopAndObserve(ApiReactorHandler handler) {
        return Observable.fromCallable(() -> doStop(handler))
            .subscribeOn(Schedulers.io())
            .test();
    }

    private static boolean doStop(ApiReactorHandler handler) {
        try {
            handler.doStop();
            return true;
        } catch (Exception e) {
            throw new AssertionFailedError(e.getMessage());
        }
    }
}
