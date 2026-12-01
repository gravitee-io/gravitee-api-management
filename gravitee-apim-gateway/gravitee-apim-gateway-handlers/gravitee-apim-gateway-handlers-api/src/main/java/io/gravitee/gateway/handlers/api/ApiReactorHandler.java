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

import io.gravitee.common.component.Lifecycle;
import io.gravitee.common.event.EventManager;
import io.gravitee.common.http.HttpStatusCode;
import io.gravitee.gateway.api.ExecutionContext;
import io.gravitee.gateway.api.Invoker;
import io.gravitee.gateway.api.Request;
import io.gravitee.gateway.api.buffer.Buffer;
import io.gravitee.gateway.api.handler.Handler;
import io.gravitee.gateway.api.http.HttpHeaders;
import io.gravitee.gateway.api.processor.ProcessorFailure;
import io.gravitee.gateway.api.proxy.ProxyResponse;
import io.gravitee.gateway.core.endpoint.lifecycle.GroupLifecycleManager;
import io.gravitee.gateway.core.invoker.EndpointInvoker;
import io.gravitee.gateway.core.invoker.V3InvokerAttributes;
import io.gravitee.gateway.core.processor.StreamableProcessor;
import io.gravitee.gateway.handlers.accesspoint.manager.AccessPointManager;
import io.gravitee.gateway.handlers.api.definition.Api;
import io.gravitee.gateway.handlers.api.processor.OnErrorProcessorChainFactory;
import io.gravitee.gateway.handlers.api.processor.RequestProcessorChainFactory;
import io.gravitee.gateway.handlers.api.processor.ResponseProcessorChainFactory;
import io.gravitee.gateway.opentelemetry.TracingContext;
import io.gravitee.gateway.policy.PolicyManager;
import io.gravitee.gateway.reactor.handler.AbstractReactorHandler;
import io.gravitee.gateway.reactor.handler.Acceptor;
import io.gravitee.gateway.reactor.handler.HttpAcceptorFactory;
import io.gravitee.gateway.reactor.handler.http.AccessPointHttpAcceptor;
import io.gravitee.gateway.resource.ResourceLifecycleManager;
import io.gravitee.node.api.Node;
import io.gravitee.node.api.configuration.Configuration;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

/**
 * @author David BRASSELY (david.brassely at graviteesource.com)
 * @author GraviteeSource Team
 */
public class ApiReactorHandler extends AbstractReactorHandler<Api> {

    public static final String API_VALIDATE_SUBSCRIPTION_PROPERTY = "api.validateSubscription";

    /**
     * Invoker is the connector to access the remote backend / endpoint.
     * If not override by a policy, default invoker is {@link EndpointInvoker}.
     */
    private Invoker invoker;

    private RequestProcessorChainFactory requestProcessorChain;

    private ResponseProcessorChainFactory responseProcessorChain;

    private OnErrorProcessorChainFactory errorProcessorChain;

    private ResourceLifecycleManager resourceLifecycleManager;

    private PolicyManager policyManager;

    private GroupLifecycleManager groupLifecycleManager;

    private Node node;

    private final AtomicInteger pendingRequests = new AtomicInteger(0);

    private List<Acceptor<?>> acceptors;

    private long pendingRequestsTimeout;
    private final Configuration configuration;
    private final AccessPointManager accessPointManager;
    private final EventManager eventManager;
    private final HttpAcceptorFactory httpAcceptorFactory;

    public ApiReactorHandler(
        Configuration configuration,
        final Api api,
        final AccessPointManager accessPointManager,
        final EventManager eventManager,
        final HttpAcceptorFactory httpAcceptorFactory,
        final TracingContext tracingContext
    ) {
        super(api, tracingContext);
        this.configuration = configuration;
        this.accessPointManager = accessPointManager;
        this.eventManager = eventManager;
        this.httpAcceptorFactory = httpAcceptorFactory;
    }

    @Override
    protected void doHandle(final ExecutionContext context, Handler<ExecutionContext> endHandler) {
        final Request request = context.request();
        final Exchange exchange = new Exchange(endHandler);

        // Until a connection is handed over, the request timeout cancels what the invoker has in flight (failover attempts)
        request.timeoutHandler(result -> failAndCancel(context, exchange, TIMEOUT_PROCESSOR_FAILURE, () -> cancelPendingUpstream(context)));

        // Pause the request and resume it as soon as all the stream are plugged and we have processed the HEAD part
        // of the request. (see handleProxyInvocation method).
        request.pause();

        context.setAttribute(ExecutionContext.ATTR_CONTEXT_PATH, request.contextPath());
        context.setAttribute(ExecutionContext.ATTR_API, reactable.getId());
        context.setAttribute(ExecutionContext.ATTR_API_DEPLOYED_AT, reactable.getDeployedAt().getTime());
        context.setAttribute(ExecutionContext.ATTR_INVOKER, invoker);
        context.setAttribute(ExecutionContext.ATTR_ORGANIZATION, reactable.getOrganizationId());
        context.setAttribute(ExecutionContext.ATTR_ENVIRONMENT, reactable.getEnvironmentId());
        context.setAttribute(
            ExecutionContext.ATTR_VALIDATE_SUBSCRIPTION,
            this.configuration.getProperty(API_VALIDATE_SUBSCRIPTION_PROPERTY, Boolean.class, true)
        );

        // Prepare request metrics
        request.metrics().setApi(reactable.getId());
        request.metrics().setApiName(reactable.getName());
        request.metrics().setPath(request.pathInfo());
        request.metrics().setEnvironmentId(reactable.getEnvironmentId());
        request.metrics().setOrganizationId(reactable.getOrganizationId());

        // keep track of executing request to avoid 500 errors
        // when stop is called while running a policy chain
        pendingRequests.incrementAndGet();

        // It's time to process incoming client request
        handleClientRequest(context, exchange);
    }

    private void handleClientRequest(final ExecutionContext context, final Exchange exchange) {
        final StreamableProcessor<ExecutionContext, Buffer> chain = requestProcessorChain.create();

        chain
            .handler(ctx -> handleProxyInvocation(context, exchange, chain))
            .streamErrorHandler(failure -> failAndCancel(context, exchange, failure, () -> cancelPendingUpstream(context)))
            .errorHandler(failure -> handleError(context, exchange, failure))
            .exitHandler(result -> {
                context.request().resume();
                exchange.end(context);
            })
            .handle(context);
    }

    private void handleProxyInvocation(
        final ExecutionContext context,
        final Exchange exchange,
        final StreamableProcessor<ExecutionContext, Buffer> chain
    ) {
        // The exchange can be over before the request policies are done (request timeout): the backend must not be called
        if (exchange.isTerminated()) {
            return;
        }

        // Call an invoker to get a proxy connection (connection to an underlying backend, default to HTTP)
        Invoker upstreamInvoker = getInvoker(context);

        context.request().metrics().setApiResponseTimeMs(System.currentTimeMillis());

        upstreamInvoker.invoke(context, chain, connection -> {
            context.request().customFrameHandler(connection::writeCustomFrame);

            connection.responseHandler(proxyResponse -> handleProxyResponse(context, exchange, proxyResponse));

            // Lets the dispatcher cancel the upstream call when the client goes away before the exchange ends.
            context.setAttribute(
                V3InvokerAttributes.ATTR_INTERNAL_V3_CANCEL_UPSTREAM,
                (Runnable) () -> failAndCancel(context, exchange, CLIENT_CLOSED_PROCESSOR_FAILURE, connection::cancel)
            );

            // The request timeout ends the response to the client, the backend call must not outlive it.
            context.request().timeoutHandler(result -> failAndCancel(context, exchange, TIMEOUT_PROCESSOR_FAILURE, connection::cancel));

            // Override the stream error handler to be able to cancel connection to backend
            chain.streamErrorHandler(failure -> failAndCancel(context, exchange, failure, connection::cancel));

            // The exchange can be over before the connection is handed over (request timeout while connecting).
            if (exchange.isTerminated()) {
                connection.cancel();
            }
        });

        // Plug server request stream to request processor stream
        context.request().bodyHandler(chain::write);

        if (context.request().ended()) {
            // since Vert.x 3.6.0 it can happen that requests without body (e.g. a GET) are ended even while in paused-State
            // Setting the endHandler would then lead to an Exception
            // see also https://github.com/eclipse-vertx/vert.x/issues/2763
            // so we now check if the request already is ended before installing an endHandler
            chain.end();
        } else {
            context.request().endHandler(result -> chain.end());
        }
    }

    private static void cancelPendingUpstream(ExecutionContext context) {
        if (context.getAttribute(V3InvokerAttributes.ATTR_INTERNAL_V3_CANCEL_UPSTREAM) instanceof Runnable cancel) {
            cancel.run();
        }
    }

    protected Invoker getInvoker(ExecutionContext context) {
        return (Invoker) context.getAttribute(ExecutionContext.ATTR_INVOKER);
    }

    private void handleProxyResponse(final ExecutionContext context, final Exchange exchange, final ProxyResponse proxyResponse) {
        if (exchange.isTerminated()) {
            return;
        }
        if (context.response().ended()) {
            // The response was ended outside of this exchange: release the backend call and end the exchange anyway, so that
            // it is reported and released
            if (proxyResponse != null && proxyResponse.connected()) {
                proxyResponse.cancel();
            }
            stopApiResponseTime(context);
            exchange.end(context);
        } else if (proxyResponse == null || !proxyResponse.connected()) {
            context.response().status((proxyResponse == null) ? HttpStatusCode.SERVICE_UNAVAILABLE_503 : proxyResponse.status());
            stopApiResponseTime(context);
            if (proxyResponse instanceof ProcessorFailure) {
                handleError(context, exchange, (ProcessorFailure) proxyResponse);
            } else {
                exchange.end(context);
            }
        } else {
            handleClientResponse(context, exchange, proxyResponse);
        }
    }

    private void handleClientResponse(final ExecutionContext context, final Exchange exchange, final ProxyResponse proxyResponse) {
        // Set the status
        context.response().status(proxyResponse.status());
        context.response().reason(proxyResponse.reason());

        // Copy HTTP headers
        proxyResponse.headers().forEach(entry -> context.response().headers().add(entry.getKey(), entry.getValue()));

        final StreamableProcessor<ExecutionContext, Buffer> chain = responseProcessorChain.create();

        // For HTTP/2, plug custom frame handler from upstream response to server response
        proxyResponse.customFrameHandler(frame -> context.response().writeCustomFrame(frame));

        chain
            .errorHandler(failure -> failAndCancel(context, exchange, failure, proxyResponse::cancel))
            .streamErrorHandler(failure -> failAndCancel(context, exchange, failure, proxyResponse::cancel))
            .exitHandler(result -> exchange.end(context))
            .handler(stream -> {
                chain.bodyHandler(chunk -> context.response().write(chunk)).endHandler(result -> exchange.end(context));

                proxyResponse
                    .bodyHandler(buffer -> {
                        // A chunk that arrives after the exchange is over (before the cancellation took effect) is dropped
                        if (exchange.isTerminated()) {
                            return;
                        }
                        chain.write(buffer);

                        if (context.response().writeQueueFull()) {
                            proxyResponse.pause();
                            context.response().drainHandler(aVoid -> proxyResponse.resume());
                        }
                    })
                    .endHandler(result -> {
                        // A backend that ends after the exchange (request timeout, client gone) must not end it a second time
                        if (exchange.isTerminated()) {
                            return;
                        }

                        // Write trailers
                        final HttpHeaders trailers = proxyResponse.trailers();
                        if (trailers != null && !trailers.isEmpty()) {
                            trailers.forEach((entry -> context.response().trailers().add(entry.getKey(), entry.getValue())));
                        }

                        stopApiResponseTime(context);

                        chain.end();
                    });

                // Resume response read
                proxyResponse.resume();
            })
            .handle(context);
    }

    /**
     * Fails the exchange before cancelling the upstream call, so that what the connector does once cancelled (like ending
     * the backend response) finds the exchange over and is ignored.
     */
    private void failAndCancel(ExecutionContext context, final Exchange exchange, ProcessorFailure failure, Runnable cancel) {
        try {
            handleError(context, exchange, failure);
        } finally {
            cancel.run();
        }
    }

    private void handleError(ExecutionContext context, final Exchange exchange, ProcessorFailure failure) {
        // The first failure ends the exchange, a later one (e.g. the backend reset by the cancellation) is ignored
        if (!exchange.fail()) {
            return;
        }
        stopApiResponseTime(context);
        context.setAttribute(ExecutionContext.ATTR_PREFIX + "failure", failure);

        // Ensure we are consuming everything from the inbound queue
        if (!context.request().ended()) {
            context.request().bodyHandler(chunk -> {});
            context.request().endHandler(result -> {});
            context.request().resume();
        }

        try {
            errorProcessorChain
                .create()
                .handler(ctx -> exchange.endFailed(context))
                .errorHandler(errorChainFailure -> exchange.endFailed(context))
                .handle(context);
        } catch (RuntimeException e) {
            // The error flow cannot end the exchange: end it here so that it is still reported and released
            exchange.endFailed(context);
            throw e;
        }
    }

    /**
     * The API response time holds the start timestamp of the upstream call until the call ends: turn it into a duration once.
     */
    private static void stopApiResponseTime(ExecutionContext context) {
        final long apiResponseTime = context.request().metrics().getApiResponseTimeMs();
        if (apiResponseTime > Integer.MAX_VALUE) {
            context.request().metrics().setApiResponseTimeMs(System.currentTimeMillis() - apiResponseTime);
        }
    }

    /**
     * Ends a v3 exchange once. Callbacks that come after the end, like a backend that ends its response after a request
     * timeout or a client abort, must neither report the call again nor release the pending request twice.
     */
    private final class Exchange {

        private final Handler<ExecutionContext> endHandler;
        private final AtomicBoolean failed = new AtomicBoolean();
        private final AtomicBoolean ended = new AtomicBoolean();

        private Exchange(final Handler<ExecutionContext> endHandler) {
            this.endHandler = endHandler;
        }

        /**
         * @return <code>true</code> for the first failure of a running exchange, which then owns its end.
         */
        private boolean fail() {
            return !ended.get() && failed.compareAndSet(false, true);
        }

        private boolean isTerminated() {
            return failed.get() || ended.get();
        }

        /**
         * Ends an exchange that no failure owns. A failed exchange ends when its error flow is done.
         */
        private void end(final ExecutionContext context) {
            if (!failed.get()) {
                doEnd(context);
            }
        }

        private void endFailed(final ExecutionContext context) {
            doEnd(context);
        }

        private void doEnd(final ExecutionContext context) {
            if (ended.compareAndSet(false, true)) {
                try {
                    endHandler.handle(context);
                } finally {
                    pendingRequests.decrementAndGet();
                }
            }
        }
    }

    @Override
    protected void doStart() throws Exception {
        logger.debug("API handler is now starting, preparing API context...");
        long startTime = System.currentTimeMillis(); // Get the start Time
        super.doStart();

        // Start resources before
        resourceLifecycleManager.start();
        policyManager.start();
        groupLifecycleManager.start();

        dumpVirtualHosts();

        long endTime = System.currentTimeMillis(); // Get the end Time
        logger.debug("API handler started in {} ms", (endTime - startTime));
    }

    @Override
    protected void doStop() throws Exception {
        super.doStop();
        if (!node.lifecycleState().equals(Lifecycle.State.STARTED)) {
            logger.debug("Current node is not started, API handler will be stopped immediately");
            stopNow();
        } else {
            logger.debug("Current node is started, API handler will wait for pending requests before stopping");
            long timeout = System.currentTimeMillis() + pendingRequestsTimeout;
            stopUntil(timeout);
        }
    }

    int pendingRequests() {
        return pendingRequests.get();
    }

    private void stopUntil(long timeout) throws Exception {
        while (pendingRequests.get() > 0 && System.currentTimeMillis() <= timeout) {
            TimeUnit.MILLISECONDS.sleep(100);
        }
        stopNow();
    }

    private void stopNow() throws Exception {
        logger.debug("API handler is now stopping, closing context for {} ...", this);
        policyManager.stop();
        resourceLifecycleManager.stop();
        groupLifecycleManager.stop();
        super.doStop();
        logger.debug("API handler is now stopped: {}", this);
    }

    @Override
    public String toString() {
        return "Handler API id[" + reactable.getId() + "] name[" + reactable.getName() + "] version[" + reactable.getApiVersion() + ']';
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        ApiReactorHandler that = (ApiReactorHandler) o;
        return reactable.equals(that.reactable);
    }

    public void setInvoker(Invoker invoker) {
        this.invoker = invoker;
    }

    public void setRequestProcessorChain(RequestProcessorChainFactory requestProcessorChain) {
        this.requestProcessorChain = requestProcessorChain;
    }

    public void setResponseProcessorChain(ResponseProcessorChainFactory responseProcessorChain) {
        this.responseProcessorChain = responseProcessorChain;
    }

    public void setErrorProcessorChain(OnErrorProcessorChainFactory errorProcessorChain) {
        this.errorProcessorChain = errorProcessorChain;
    }

    public void setResourceLifecycleManager(ResourceLifecycleManager resourceLifecycleManager) {
        this.resourceLifecycleManager = resourceLifecycleManager;
    }

    public void setPolicyManager(PolicyManager policyManager) {
        this.policyManager = policyManager;
    }

    public void setGroupLifecycleManager(GroupLifecycleManager groupLifecycleManager) {
        this.groupLifecycleManager = groupLifecycleManager;
    }

    public void setNode(Node node) {
        this.node = node;
    }

    public void setPendingRequestsTimeout(long pendingRequestsTimeout) {
        this.pendingRequestsTimeout = pendingRequestsTimeout;
    }

    @Override
    public int hashCode() {
        return Objects.hash(reactable);
    }

    private static final ProcessorFailure CLIENT_CLOSED_PROCESSOR_FAILURE = new ProcessorFailure() {
        private static final String CLIENT_CLOSED_REQUEST = "CLIENT_CLOSED_REQUEST";

        @Override
        public int statusCode() {
            return 499;
        }

        @Override
        public String message() {
            return "Client closed request";
        }

        @Override
        public String key() {
            return CLIENT_CLOSED_REQUEST;
        }

        @Override
        public Map<String, Object> parameters() {
            return null;
        }

        @Override
        public String contentType() {
            return null;
        }
    };

    private static final ProcessorFailure TIMEOUT_PROCESSOR_FAILURE = new ProcessorFailure() {
        private static final String REQUEST_TIMEOUT = "REQUEST_TIMEOUT";

        @Override
        public int statusCode() {
            return HttpStatusCode.GATEWAY_TIMEOUT_504;
        }

        @Override
        public String message() {
            return "Request timeout";
        }

        @Override
        public String key() {
            return REQUEST_TIMEOUT;
        }

        @Override
        public Map<String, Object> parameters() {
            return null;
        }

        @Override
        public String contentType() {
            return null;
        }
    };

    @Override
    public List<Acceptor<?>> acceptors() {
        if (acceptors == null) {
            acceptors = reactable
                .getDefinition()
                .getProxy()
                .getVirtualHosts()
                .stream()
                .map(virtualHost -> {
                    if (virtualHost.getHost() != null) {
                        return httpAcceptorFactory.create(
                            virtualHost.getHost(),
                            virtualHost.getPath(),
                            this,
                            reactable.getDefinition().getProxy().getServers()
                        );
                    } else {
                        return new AccessPointHttpAcceptor(
                            eventManager,
                            httpAcceptorFactory,
                            reactable.getEnvironmentId(),
                            accessPointManager.getByEnvironmentId(reactable.getEnvironmentId()),
                            virtualHost.getPath(),
                            this,
                            reactable.getDefinition().getProxy().getServers()
                        );
                    }
                })
                .collect(Collectors.toList());
        }

        return acceptors;
    }
}
