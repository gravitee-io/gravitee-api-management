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
package io.gravitee.gateway.reactive.handlers.api.v4;

import static io.gravitee.common.component.Lifecycle.State.STOPPED;
import static io.gravitee.common.http.HttpStatusCode.GATEWAY_TIMEOUT_504;
import static io.gravitee.gateway.reactive.api.ExecutionPhase.RESPONSE;
import static io.gravitee.gateway.reactive.api.context.InternalContextAttributes.ATTR_INTERNAL_INVOKER;
import static io.gravitee.gateway.reactive.api.context.InternalContextAttributes.ATTR_INTERNAL_INVOKER_SKIP;
import static io.gravitee.gateway.reactive.api.context.InternalContextAttributes.ATTR_INTERNAL_VALIDATE_SUBSCRIPTION;
import static io.gravitee.gateway.reactive.core.tracing.InvokerTracingHook.ATTR_INTERNAL_ENDPOINT_REQUEST_BODY;
import static io.gravitee.gateway.reactive.core.tracing.LiveSessionBodyCapture.ATTR_HTTP_BODY_UNCHANGED;
import static io.gravitee.gateway.reactive.core.tracing.LiveSessionBodyCapture.ATTR_HTTP_REQUEST_BODY;
import static io.gravitee.gateway.reactive.core.tracing.LiveSessionBodyCapture.ATTR_HTTP_RESPONSE_BODY;
import static io.gravitee.gateway.reactive.core.tracing.LiveSessionBodyCapture.ATTR_INTERNAL_LIVE_SESSION_BODY_RESERVATION;
import static io.gravitee.gateway.reactive.core.tracing.LiveSessionBodyCaptureSettings.ATTR_INTERNAL_LIVE_SESSION_BODY_CAPTURE;
import static io.gravitee.gateway.reactive.core.v4.entrypoint.DefaultEntrypointConnectorResolver.ATTR_INTERNAL_ENTRYPOINT_CONNECTOR_RESOLVER;
import static io.gravitee.gateway.reactive.handlers.api.v4.DefaultApiReactor.PENDING_REQUESTS_TIMEOUT_PROPERTY;
import static io.gravitee.gateway.reactive.handlers.api.v4.DefaultApiReactor.REQUEST_TIMEOUT_KEY;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.fail;
import static org.junit.jupiter.params.provider.Arguments.arguments;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import appender.MemoryAppender;
import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.gravitee.common.component.Lifecycle;
import io.gravitee.common.event.EventManager;
import io.gravitee.common.http.HttpMethod;
import io.gravitee.definition.model.v4.analytics.Analytics;
import io.gravitee.definition.model.v4.listener.http.HttpListener;
import io.gravitee.definition.model.v4.listener.http.Path;
import io.gravitee.definition.model.v4.listener.subscription.SubscriptionListener;
import io.gravitee.gateway.api.buffer.Buffer;
import io.gravitee.gateway.api.genericevent.GenericEvent;
import io.gravitee.gateway.api.handler.Handler;
import io.gravitee.gateway.api.http.HttpHeaders;
import io.gravitee.gateway.api.proxy.ProxyConnection;
import io.gravitee.gateway.api.runtimeoverlay.RuntimeOverlay;
import io.gravitee.gateway.api.runtimeoverlay.RuntimeOverlayKind;
import io.gravitee.gateway.api.service.Subscription;
import io.gravitee.gateway.api.stream.ReadWriteStream;
import io.gravitee.gateway.core.component.CompositeComponentProvider;
import io.gravitee.gateway.core.logging.LoggableContentType;
import io.gravitee.gateway.env.RequestTimeoutConfiguration;
import io.gravitee.gateway.handlers.accesspoint.manager.AccessPointManager;
import io.gravitee.gateway.handlers.api.ReactableApiProduct;
import io.gravitee.gateway.handlers.api.event.ApiProductEventType;
import io.gravitee.gateway.handlers.api.registry.ApiProductRegistry;
import io.gravitee.gateway.handlers.api.runtimeoverlay.DefaultRuntimeOverlayRegistry;
import io.gravitee.gateway.handlers.api.runtimeoverlay.RuntimeOverlayContribution;
import io.gravitee.gateway.handlers.api.runtimeoverlay.RuntimeOverlayContributor;
import io.gravitee.gateway.handlers.api.runtimeoverlay.RuntimeOverlayEventSubscriber;
import io.gravitee.gateway.handlers.api.runtimeoverlay.RuntimeOverlayKinds;
import io.gravitee.gateway.opentelemetry.TracingContext;
import io.gravitee.gateway.reactive.api.ApiType;
import io.gravitee.gateway.reactive.api.ExecutionFailure;
import io.gravitee.gateway.reactive.api.ExecutionPhase;
import io.gravitee.gateway.reactive.api.apiservice.ApiService;
import io.gravitee.gateway.reactive.api.apiservice.ApiServiceFactory;
import io.gravitee.gateway.reactive.api.connector.entrypoint.BaseEntrypointConnector;
import io.gravitee.gateway.reactive.api.context.ContextAttributes;
import io.gravitee.gateway.reactive.api.context.InternalContextAttributes;
import io.gravitee.gateway.reactive.api.context.http.HttpBaseRequest;
import io.gravitee.gateway.reactive.api.context.http.HttpExecutionContext;
import io.gravitee.gateway.reactive.api.invoker.HttpInvoker;
import io.gravitee.gateway.reactive.api.policy.base.BasePolicy;
import io.gravitee.gateway.reactive.api.tracing.Tracer;
import io.gravitee.gateway.reactive.core.context.AbstractRequest;
import io.gravitee.gateway.reactive.core.context.AbstractResponse;
import io.gravitee.gateway.reactive.core.context.DefaultDeploymentContext;
import io.gravitee.gateway.reactive.core.context.DefaultExecutionContext;
import io.gravitee.gateway.reactive.core.context.MutableExecutionContext;
import io.gravitee.gateway.reactive.core.context.MutableRequest;
import io.gravitee.gateway.reactive.core.context.MutableResponse;
import io.gravitee.gateway.reactive.core.context.interruption.InterruptionException;
import io.gravitee.gateway.reactive.core.context.interruption.InterruptionFailureException;
import io.gravitee.gateway.reactive.core.processor.ProcessorChain;
import io.gravitee.gateway.reactive.core.tracing.InvokerTracingHook;
import io.gravitee.gateway.reactive.core.tracing.LiveSessionBodyBudget;
import io.gravitee.gateway.reactive.core.tracing.LiveSessionBodyCapture;
import io.gravitee.gateway.reactive.core.tracing.LiveSessionBodyCaptureSettings;
import io.gravitee.gateway.reactive.core.tracing.TracingHook;
import io.gravitee.gateway.reactive.core.v4.endpoint.EndpointManager;
import io.gravitee.gateway.reactive.core.v4.entrypoint.DefaultEntrypointConnectorResolver;
import io.gravitee.gateway.reactive.core.v4.invoker.HttpEndpointInvoker;
import io.gravitee.gateway.reactive.handlers.api.adapter.invoker.ConnectionHandlerAdapter;
import io.gravitee.gateway.reactive.handlers.api.v4.flow.FlowChain;
import io.gravitee.gateway.reactive.handlers.api.v4.flow.FlowChainFactory;
import io.gravitee.gateway.reactive.handlers.api.v4.processor.ApiProcessorChainFactory;
import io.gravitee.gateway.reactive.handlers.api.v4.product.ApiProductFlowChains;
import io.gravitee.gateway.reactive.handlers.api.v4.product.ApiProductRuntime;
import io.gravitee.gateway.reactive.handlers.api.v4.product.ApiProductRuntimeRegistry;
import io.gravitee.gateway.reactive.handlers.api.v4.security.HttpSecurityChain;
import io.gravitee.gateway.reactive.policy.PolicyManager;
import io.gravitee.gateway.reactive.policy.tracing.TracingPolicyActionHook;
import io.gravitee.gateway.reactor.accesspoint.ReactableAccessPoint;
import io.gravitee.gateway.reactor.handler.Acceptor;
import io.gravitee.gateway.reactor.handler.HttpAcceptor;
import io.gravitee.gateway.reactor.handler.HttpAcceptorFactory;
import io.gravitee.gateway.reactor.handler.http.AccessPointHttpAcceptor;
import io.gravitee.gateway.report.ReporterService;
import io.gravitee.gateway.report.guard.LogGuardService;
import io.gravitee.gateway.resource.ResourceLifecycleManager;
import io.gravitee.node.api.Node;
import io.gravitee.node.api.configuration.Configuration;
import io.gravitee.node.api.opentelemetry.Span;
import io.gravitee.node.api.opentelemetry.internal.InternalRequest;
import io.gravitee.node.logging.LogEntry;
import io.gravitee.node.opentelemetry.tracer.noop.NoOpTracer;
import io.gravitee.plugin.apiservice.ApiServicePluginManager;
import io.gravitee.plugin.entrypoint.EntrypointConnectorPluginManager;
import io.gravitee.reporter.api.v4.metric.Metrics;
import io.gravitee.resource.api.Resource;
import io.gravitee.runtime.overlay.definition.tracing.TracingPayload;
import io.netty.handler.codec.http.HttpResponseStatus;
import io.reactivex.rxjava3.core.Completable;
import io.reactivex.rxjava3.core.CompletableEmitter;
import io.reactivex.rxjava3.core.CompletableObserver;
import io.reactivex.rxjava3.core.Flowable;
import io.reactivex.rxjava3.observers.TestObserver;
import io.reactivex.rxjava3.plugins.RxJavaPlugins;
import io.reactivex.rxjava3.schedulers.TestScheduler;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Stream;
import org.assertj.core.groups.Tuple;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.platform.commons.function.Try;
import org.junit.platform.commons.util.ReflectionUtils;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.LoggerFactory;
import org.slf4j.helpers.NOPLogger;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class DefaultApiReactorTest {

    public static final String CONTEXT_PATH = "context-path";
    public static final String API_ID = "api-id";
    public static final String ORGANIZATION_ID = "organization-id";
    public static final String ENVIRONMENT_ID = "environment-id";

    @Spy
    Completable spyRequestPlatformFlowChain = Completable.complete();

    @Spy
    Completable spyResponsePlatformFlowChain = Completable.complete();

    @Spy
    Completable spyRequestPlanFlowChain = Completable.complete();

    @Spy
    Completable spyResponsePlanFlowChain = Completable.complete();

    @Spy
    Completable spyRequestApiFlowChain = Completable.complete();

    @Spy
    Completable spyResponseApiFlowChain = Completable.complete();

    @Spy
    Completable spyRequestInternalFlowChain = Completable.complete();

    @Spy
    Completable spyResponseInternalFlowChain = Completable.complete();

    @Spy
    Completable spyEntrypointRequest = Completable.complete();

    @Spy
    Completable spyEntrypointResponse = Completable.complete();

    @Spy
    Completable spyBeforeHandleProcessors = Completable.complete();

    @Spy
    Completable spyAfterHandleProcessors = Completable.complete();

    @Spy
    Completable spyBeforeSecurityChainProcessors = Completable.complete();

    @Spy
    Completable spyBeforeApiExecutionProcessors = Completable.complete();

    @Spy
    Completable spyAfterApiExecutionProcessors = Completable.complete();

    @Spy
    Completable spyOnErrorProcessors = Completable.complete();

    @Spy
    Completable spyInvokerChain = Completable.complete();

    @Spy
    Completable spyInterruptionFailureException = Completable.error(new InterruptionFailureException(mock(ExecutionFailure.class)));

    @Spy
    Completable spyInterruptionException = Completable.error(new InterruptionException());

    @Spy
    Completable spySecurityChain = Completable.complete();

    @Spy
    Completable spyResponseEnd = Completable.complete();

    @Spy
    ResourceLifecycleManager resourceLifecycleManager;

    @Mock
    Configuration configuration;

    @Mock
    Node node;

    @Mock
    private Api api;

    @Mock
    private io.gravitee.definition.model.v4.Api apiDefinition;

    @Mock
    private CompositeComponentProvider apiComponentProvider;

    @Mock
    private PolicyManager policyManager;

    @Mock
    private DefaultEntrypointConnectorResolver entrypointConnectorResolver;

    @Mock
    private EntrypointConnectorPluginManager entrypointConnectorPluginManager;

    @Mock
    private ApiServicePluginManager apiServicePluginManager;

    @Mock
    private ApiServiceFactory apiServiceFactory;

    @Mock
    private ApiService apiService;

    @Mock
    private EndpointManager endpointManager;

    @Mock
    private HttpEndpointInvoker defaultInvoker;

    @Mock
    private io.gravitee.gateway.reactive.handlers.api.flow.FlowChainFactory flowChainFactory;

    @Mock
    private FlowChainFactory v4FlowChainFactory;

    @Mock
    private ApiProcessorChainFactory apiProcessorChainFactory;

    @Mock
    private ProcessorChain beforeHandleProcessors;

    @Mock
    private ProcessorChain afterHandleProcessors;

    @Mock
    private ProcessorChain beforeSecurityChainProcessors;

    @Mock
    private ProcessorChain beforeApiExecutionProcessors;

    @Mock
    private ProcessorChain afterApiExecutionProcessors;

    @Mock
    private ProcessorChain onErrorProcessors;

    @Mock
    private MutableExecutionContext ctx;

    @Mock
    private MutableRequest request;

    @Mock
    private MutableResponse response;

    @Mock
    private BaseEntrypointConnector entrypointConnector;

    @Mock
    private io.gravitee.gateway.reactive.handlers.api.flow.FlowChain platformFlowChain;

    @Mock
    private io.gravitee.gateway.reactive.handlers.api.v4.flow.FlowChain apiPlanFlowChain;

    @Mock
    private io.gravitee.gateway.reactive.handlers.api.v4.flow.FlowChain apiFlowChain;

    @Mock
    private io.gravitee.gateway.reactive.handlers.api.v4.flow.FlowChain internalFlowChain;

    @Mock
    private HttpSecurityChain securityChain;

    @Mock
    private RequestTimeoutConfiguration requestTimeoutConfiguration;

    @Mock
    private ReporterService reporterService;

    @Mock
    private AccessPointManager accessPointManager;

    @Mock
    private EventManager eventManager;

    private TestScheduler testScheduler;

    private DefaultApiReactor cut;
    private TracingContext tracingContext = TracingContext.noop();

    @Mock
    private LogGuardService logGuardService;

    @BeforeEach
    public void init() throws Exception {
        lenient().when(ctx.withLogger(any())).thenReturn(NOPLogger.NOP_LOGGER);
        lenient().when(ctx.request()).thenReturn(request);
        lenient().when(ctx.response()).thenReturn(response);
        lenient().when(ctx.getInternalAttribute(ATTR_INTERNAL_INVOKER)).thenReturn(defaultInvoker);
        lenient().when(ctx.getInternalAttribute(ATTR_INTERNAL_INVOKER_SKIP)).thenReturn(false);
        lenient().when(ctx.getInternalAttribute(DefaultApiReactor.ATTR_INTERNAL_RUNTIME_OVERLAY_CONTRIBUTIONS)).thenReturn(null);
        lenient().when(ctx.getInternalAttribute(InternalContextAttributes.ATTR_INTERNAL_TRACING_ENABLED)).thenReturn(null);

        lenient().when(request.contextPath()).thenReturn("/contextPath");
        lenient().when(request.timestamp()).thenReturn(System.currentTimeMillis());
        lenient().when(response.end(any())).thenReturn(Completable.complete());
        lenient().when(ctx.metrics()).thenReturn(mock(Metrics.class));
        lenient().when(ctx.response()).thenReturn(response);
        lenient().when(ctx.componentProvider(any())).thenReturn(ctx);
        lenient().when(ctx.templateVariableProviders(any())).thenReturn(ctx);
        lenient().when(ctx.interruptWith(any())).thenReturn(spyInterruptionFailureException);
        lenient().when(ctx.interrupt()).thenReturn(spyInterruptionException);

        lenient().when(request.contextPath()).thenReturn(CONTEXT_PATH);
        lenient().when(api.getDefinition()).thenReturn(apiDefinition);
        lenient().when(api.getId()).thenReturn(API_ID);
        lenient().when(api.getDeployedAt()).thenReturn(new Date());
        lenient().when(api.getOrganizationId()).thenReturn(ORGANIZATION_ID);
        lenient().when(api.getEnvironmentId()).thenReturn(ENVIRONMENT_ID);
        lenient().when(apiDefinition.getType()).thenReturn(io.gravitee.definition.model.v4.ApiType.PROXY);
        lenient().when(apiDefinition.getAnalytics()).thenReturn(new Analytics());
        lenient().when(apiProcessorChainFactory.beforeHandle(api)).thenReturn(beforeHandleProcessors);
        lenient().when(apiProcessorChainFactory.afterHandle(api)).thenReturn(afterHandleProcessors);
        lenient().when(apiProcessorChainFactory.beforeSecurityChain(api)).thenReturn(beforeSecurityChainProcessors);
        lenient().when(apiProcessorChainFactory.beforeApiExecution(api)).thenReturn(beforeApiExecutionProcessors);
        lenient().when(apiProcessorChainFactory.afterApiExecution(api)).thenReturn(afterApiExecutionProcessors);
        lenient().when(apiProcessorChainFactory.onError(api)).thenReturn(onErrorProcessors);

        lenient().when(flowChainFactory.createOrganizationFlow(api, tracingContext)).thenReturn(platformFlowChain);
        lenient().when(platformFlowChain.execute(ctx, ExecutionPhase.REQUEST)).thenReturn(spyRequestPlatformFlowChain);
        lenient().when(platformFlowChain.execute(ctx, ExecutionPhase.RESPONSE)).thenReturn(spyResponsePlatformFlowChain);
        lenient().when(securityChain.execute(any())).thenReturn(spySecurityChain);
        lenient().when(v4FlowChainFactory.createPlanFlow(api, tracingContext)).thenReturn(apiPlanFlowChain);
        lenient().when(apiPlanFlowChain.execute(ctx, ExecutionPhase.REQUEST)).thenReturn(spyRequestPlanFlowChain);
        lenient().when(apiPlanFlowChain.execute(ctx, ExecutionPhase.RESPONSE)).thenReturn(spyResponsePlanFlowChain);
        lenient().when(v4FlowChainFactory.createApiFlow(api, tracingContext)).thenReturn(apiFlowChain);
        lenient().when(apiFlowChain.execute(ctx, ExecutionPhase.REQUEST)).thenReturn(spyRequestApiFlowChain);
        lenient().when(apiFlowChain.execute(ctx, ExecutionPhase.RESPONSE)).thenReturn(spyResponseApiFlowChain);
        lenient().when(v4FlowChainFactory.createInternalFlow(api, tracingContext)).thenReturn(internalFlowChain);
        lenient().when(internalFlowChain.execute(ctx, ExecutionPhase.REQUEST)).thenReturn(spyRequestInternalFlowChain);
        lenient().when(internalFlowChain.execute(ctx, ExecutionPhase.RESPONSE)).thenReturn(spyResponseInternalFlowChain);

        lenient().when(beforeHandleProcessors.execute(ctx, ExecutionPhase.REQUEST)).thenReturn(spyBeforeHandleProcessors);
        lenient().when(afterHandleProcessors.execute(ctx, RESPONSE)).thenReturn(spyAfterHandleProcessors);
        lenient().when(beforeSecurityChainProcessors.execute(ctx, ExecutionPhase.REQUEST)).thenReturn(spyBeforeSecurityChainProcessors);
        lenient().when(beforeApiExecutionProcessors.execute(ctx, ExecutionPhase.REQUEST)).thenReturn(spyBeforeApiExecutionProcessors);
        lenient().when(afterApiExecutionProcessors.execute(ctx, ExecutionPhase.RESPONSE)).thenReturn(spyAfterApiExecutionProcessors);
        lenient().when(onErrorProcessors.execute(ctx, ExecutionPhase.RESPONSE)).thenReturn(spyOnErrorProcessors);

        lenient().when(beforeHandleProcessors.getId()).thenReturn("mockBeforeHandleProcessors");
        lenient().when(afterHandleProcessors.getId()).thenReturn("mockBeforeHandleProcessors");
        lenient().when(beforeApiExecutionProcessors.getId()).thenReturn("mockBeforeApiFlowsProcessors");
        lenient().when(afterApiExecutionProcessors.getId()).thenReturn("mockAfterApiFlowsProcessors");
        lenient().when(onErrorProcessors.getId()).thenReturn("mockOnErrorProcessors");

        lenient().when(defaultInvoker.invoke(any(HttpExecutionContext.class))).thenReturn(spyInvokerChain);
        lenient().when(ctx.getInternalAttribute(InternalContextAttributes.ATTR_INTERNAL_INVOKER)).thenReturn(defaultInvoker);
        lenient().when(entrypointConnector.handleRequest(ctx)).thenReturn(spyEntrypointRequest);
        lenient().when(entrypointConnector.handleResponse(ctx)).thenReturn(spyEntrypointResponse);

        lenient().when(response.end(any())).thenReturn(spyResponseEnd);
        lenient().when(entrypointConnectorResolver.resolve(ctx)).thenReturn(entrypointConnector);
        lenient()
            .when(ctx.getInternalAttribute(InternalContextAttributes.ATTR_INTERNAL_ENTRYPOINT_CONNECTOR))
            .thenReturn(entrypointConnector);
        lenient().when(entrypointConnector.supportedApi()).thenReturn(ApiType.PROXY);

        when(configuration.getProperty(PENDING_REQUESTS_TIMEOUT_PROPERTY, Long.class, 10_000L)).thenReturn(10_000L);
        when(configuration.getProperty(ATTR_INTERNAL_VALIDATE_SUBSCRIPTION, Boolean.class, true)).thenReturn(true);

        lenient().when(requestTimeoutConfiguration.getRequestTimeout()).thenReturn(0L);
        lenient().when(requestTimeoutConfiguration.getRequestTimeoutGraceDelay()).thenReturn(10000L);

        when(apiServicePluginManager.getAllFactories()).thenReturn(List.of(apiServiceFactory));
        when(apiServiceFactory.createService(any())).thenReturn(apiService);
        when(apiService.start()).thenReturn(Completable.complete());
        lenient().when(apiService.stop()).thenReturn(Completable.complete());

        cut = buildApiReactor();

        // make sure that Services that inherit from Lifecycle have been started after the ApiReactor start call
        verify(resourceLifecycleManager).start();
        verify(policyManager).start();
        verify(endpointManager).start();
        verify(apiService).start();

        testScheduler = new TestScheduler();
        RxJavaPlugins.setComputationSchedulerHandler(s -> testScheduler);
    }

    private DefaultApiReactor buildApiReactor() {
        return buildApiReactor(null);
    }

    private DefaultApiReactor buildApiReactor(ApiProductRuntimeRegistry apiProductRuntimeRegistry) {
        DefaultApiReactor defaultApiReactor = null;
        try {
            defaultApiReactor = new DefaultApiReactor(
                api,
                new DefaultDeploymentContext(),
                apiComponentProvider,
                new ArrayList<>(),
                policyManager,
                entrypointConnectorPluginManager,
                apiServicePluginManager,
                endpointManager,
                resourceLifecycleManager,
                apiProcessorChainFactory,
                flowChainFactory,
                v4FlowChainFactory,
                configuration,
                node,
                requestTimeoutConfiguration,
                reporterService,
                accessPointManager,
                eventManager,
                new HttpAcceptorFactory(false),
                tracingContext,
                logGuardService,
                apiProductRuntimeRegistry
            );
            ReflectionTestUtils.setField(defaultApiReactor, "entrypointConnectorResolver", entrypointConnectorResolver);
            ReflectionTestUtils.setField(defaultApiReactor, "defaultInvoker", defaultInvoker);
            defaultApiReactor.doStart();
            ReflectionTestUtils.setField(defaultApiReactor, "httpSecurityChain", securityChain);
        } catch (Exception e) {
            fail(e);
        }
        return defaultApiReactor;
    }

    @Test
    void shouldPrepareContextAttributes() {
        cut.handle(ctx).test().assertComplete();

        verify(ctx).setAttribute(ContextAttributes.ATTR_CONTEXT_PATH, CONTEXT_PATH);
        verify(ctx).setAttribute(ContextAttributes.ATTR_API, API_ID);
        verify(ctx).setAttribute(ContextAttributes.ATTR_ORGANIZATION, ORGANIZATION_ID);
        verify(ctx).setAttribute(ContextAttributes.ATTR_ENVIRONMENT, ENVIRONMENT_ID);
    }

    @Test
    void shouldPublishEntrypointResolverWithContextAttributes() {
        cut.handle(ctx).test().assertComplete();

        InOrder inOrder = inOrder(ctx);
        inOrder.verify(ctx).setAttribute(ContextAttributes.ATTR_CONTEXT_PATH, CONTEXT_PATH);
        inOrder.verify(ctx).setInternalAttribute(ATTR_INTERNAL_ENTRYPOINT_CONNECTOR_RESOLVER, entrypointConnectorResolver);
    }

    @Test
    void shouldPublishEntrypointResolverWithoutResolvingWhenSecurityChainRefusesTheRequest() {
        // The reporter attributes the refused request through the published resolver; the reactor itself still
        // resolves the entrypoint only after the security chain, so 401 keeps precedence over 404.
        when(securityChain.execute(ctx)).thenReturn(spyInterruptionFailureException);

        cut.handle(ctx).test().assertComplete();

        verify(ctx).setInternalAttribute(ATTR_INTERNAL_ENTRYPOINT_CONNECTOR_RESOLVER, entrypointConnectorResolver);
        verify(entrypointConnectorResolver, never()).resolve(any());
    }

    private static LogEntry<?> requestMethodLogEntry;

    @BeforeAll
    @SuppressWarnings("unchecked")
    static void extractRequestMethodLogEntry() {
        Set<LogEntry<?>> logEntries = (Set<LogEntry<?>>) ReflectionTestUtils.getField(
            DefaultApiReactor.class,
            "DEFAULT_EXECUTION_CONTEXT_LOG_ENTRIES"
        );
        requestMethodLogEntry = logEntries
            .stream()
            .filter(entry -> "requestMethod".equals(entry.getKey()))
            .findFirst()
            .orElseThrow();
    }

    static Stream<Arguments> requestMethodAttributeShapes() {
        return Stream.of(
            arguments(HttpMethod.POST, "POST"),
            arguments(io.vertx.core.http.HttpMethod.PUT, "PUT"),
            arguments("GET", "GET"),
            arguments(null, null)
        );
    }

    @ParameterizedTest
    @MethodSource("requestMethodAttributeShapes")
    void shouldRenderRequestMethodMdcEntryAsString(Object attributeValue, String expectedMdcValue) {
        DefaultExecutionContext context = new DefaultExecutionContext(null, null);
        context.setAttribute(ContextAttributes.ATTR_REQUEST_METHOD, attributeValue);
        assertThat(requestMethodLogEntry.resolve(context)).isEqualTo(expectedMdcValue);
    }

    @Test
    void shouldInterruptWith404FailureWhenNoEntrypoint() {
        when(entrypointConnectorResolver.resolve(ctx)).thenReturn(null);

        cut.handle(ctx).test().assertComplete();

        final ArgumentCaptor<ExecutionFailure> failureArgumentCaptor = ArgumentCaptor.forClass(ExecutionFailure.class);
        verify(ctx, atLeastOnce()).interruptWith(failureArgumentCaptor.capture());

        // 404 isn't directly set on the response status as it is more a job for the error processor chain.
        // The only way to assert here is to check the context has been interrupted with a failure.
        final ExecutionFailure executionFailure = failureArgumentCaptor.getValue();
        assertThat(executionFailure.statusCode()).isEqualTo(404);
        assertThat(executionFailure.message()).isEqualTo("No entrypoint matches the incoming request");

        verify(spyResponseEnd).subscribe(any(CompletableObserver.class));
    }

    @Test
    void shouldExecuteRequestAndResponsePhasesOnlyWhenUsingSyncEntrypoint() {
        when(entrypointConnectorResolver.resolve(ctx)).thenReturn(entrypointConnector);
        lenient().when(apiDefinition.getType()).thenReturn(io.gravitee.definition.model.v4.ApiType.PROXY);

        cut = buildApiReactor();
        cut.handle(ctx).test().assertComplete();

        // Verify flow chain has been executed in the right order
        InOrder inOrder = getInOrder();

        inOrder.verify(spyBeforeHandleProcessors).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyRequestPlatformFlowChain).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyBeforeSecurityChainProcessors).subscribe(any(CompletableObserver.class));
        inOrder.verify(spySecurityChain).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyBeforeApiExecutionProcessors).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyEntrypointRequest).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyRequestInternalFlowChain).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyRequestPlanFlowChain).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyRequestApiFlowChain).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyInvokerChain).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyResponsePlanFlowChain).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyResponseApiFlowChain).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyResponseInternalFlowChain).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyAfterApiExecutionProcessors).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyResponsePlatformFlowChain).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyEntrypointResponse).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyAfterHandleProcessors).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyResponseEnd).subscribe(any(CompletableObserver.class));
    }

    @Test
    void shouldSkipInvoker() {
        when(entrypointConnectorResolver.resolve(ctx)).thenReturn(entrypointConnector);
        lenient().when(apiDefinition.getType()).thenReturn(io.gravitee.definition.model.v4.ApiType.PROXY);

        when(ctx.getInternalAttribute(ATTR_INTERNAL_INVOKER_SKIP)).thenReturn(true);

        cut = buildApiReactor();
        cut.handle(ctx).test().assertComplete();

        // Verify flow chain has been executed in the right order
        InOrder inOrder = getInOrder();

        inOrder.verify(spyBeforeHandleProcessors).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyRequestPlatformFlowChain).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyBeforeSecurityChainProcessors).subscribe(any(CompletableObserver.class));
        inOrder.verify(spySecurityChain).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyBeforeApiExecutionProcessors).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyEntrypointRequest).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyRequestPlanFlowChain).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyRequestApiFlowChain).subscribe(any(CompletableObserver.class));

        // Invoker most not be invoked.
        inOrder.verify(spyInvokerChain, never()).subscribe(any(CompletableObserver.class));

        inOrder.verify(spyResponsePlanFlowChain).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyResponseApiFlowChain).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyAfterApiExecutionProcessors).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyResponsePlatformFlowChain).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyEntrypointResponse).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyAfterHandleProcessors).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyResponseEnd).subscribe(any(CompletableObserver.class));
    }

    @Test
    void shouldSkipApiResponseAndExecuteErrorChainWhenExceptionOccurs() {
        spyInvokerChain = spy(Completable.error(new Exception("Mock exception")));
        when(defaultInvoker.invoke(any(HttpExecutionContext.class))).thenReturn(spyInvokerChain);

        cut.handle(ctx).test().assertComplete();

        // Verify flow chain has been executed in the right order
        InOrder inOrder = getInOrder();
        inOrder.verify(spyBeforeHandleProcessors).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyRequestPlatformFlowChain).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyBeforeSecurityChainProcessors).subscribe(any(CompletableObserver.class));
        inOrder.verify(spySecurityChain).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyBeforeApiExecutionProcessors).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyEntrypointRequest).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyRequestPlanFlowChain).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyRequestApiFlowChain).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyInvokerChain).subscribe(any(CompletableObserver.class));

        // Response phases at api level must NOT be invoked if an unexpected error occurred during invocation.
        inOrder.verify(spyResponsePlanFlowChain, never()).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyResponseApiFlowChain, never()).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyAfterApiExecutionProcessors, never()).subscribe(any(CompletableObserver.class));

        // But the rest of the response chains must be called (error chain, platform).
        inOrder.verify(spyOnErrorProcessors).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyResponsePlatformFlowChain).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyEntrypointResponse).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyAfterHandleProcessors).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyResponseEnd).subscribe(any(CompletableObserver.class));
    }

    /**
     * A policy that reserves something registers for the end of the request, because the response phase it would
     * otherwise use is skipped when a request is interrupted — leaving a reservation charged for a call that
     * reached no backend (AIAM-1054).
     */
    @Test
    void shouldExecuteActionsOnTerminateWhenInvocationIsInterrupted() {
        AtomicBoolean ran = new AtomicBoolean(false);
        Function<HttpExecutionContext, Completable> action = c -> Completable.fromRunnable(() -> ran.set(true));
        when(ctx.drainOnTerminateActions()).thenReturn(Map.of(mock(BasePolicy.class), action));
        spyInvokerChain = spy(Completable.error(new InterruptionFailureException(new ExecutionFailure(400))));
        when(defaultInvoker.invoke(any(HttpExecutionContext.class))).thenReturn(spyInvokerChain);

        cut.handle(ctx).test().assertComplete();

        assertThat(ran.get()).isTrue();
    }

    /**
     * It has to run after the response, not before it. A response still being written has reported no usage yet,
     * so a policy reconciling against that would settle for nothing and leave the real figure unclaimed — for a
     * streamed response that would mean never charging it at all.
     */
    @Test
    void shouldExecuteActionsOnTerminateOnlyOnceTheResponseHasBeenWritten() {
        AtomicBoolean responseWritten = new AtomicBoolean(false);
        AtomicBoolean ranBeforeResponse = new AtomicBoolean(false);
        spyResponseEnd = spy(Completable.fromRunnable(() -> responseWritten.set(true)));
        when(response.end(any())).thenReturn(spyResponseEnd);
        Function<HttpExecutionContext, Completable> action = c ->
            Completable.fromRunnable(() -> {
                if (!responseWritten.get()) {
                    ranBeforeResponse.set(true);
                }
            });
        when(ctx.drainOnTerminateActions()).thenReturn(Map.of(mock(BasePolicy.class), action));

        cut.handle(ctx).test().assertComplete();

        assertThat(ranBeforeResponse.get()).isFalse();
        assertThat(responseWritten.get()).isTrue();
    }

    /** A reconciliation going wrong must not become the answer the client is given. */
    @Test
    void shouldStillCompleteWhenAnActionOnTerminateFails() {
        BasePolicy policy = mock(BasePolicy.class);
        when(policy.id()).thenReturn("a-policy");
        Function<HttpExecutionContext, Completable> failing = c -> Completable.error(new RuntimeException("cleanup failed"));
        when(ctx.drainOnTerminateActions()).thenReturn(Map.of(policy, failing));

        cut.handle(ctx).test().assertComplete();
    }

    @Test
    void shouldSkipApiResponseAndExecuteErrorChainWhenInterruptionFailureExceptionOccurs() {
        spyInvokerChain = spy(Completable.error(new InterruptionFailureException(new ExecutionFailure(500))));
        when(defaultInvoker.invoke(any(HttpExecutionContext.class))).thenReturn(spyInvokerChain);

        cut.handle(ctx).test().assertComplete();

        // Verify flow chain has been executed in the right order
        InOrder inOrder = getInOrder();
        inOrder.verify(spyBeforeHandleProcessors).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyRequestPlatformFlowChain).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyBeforeSecurityChainProcessors).subscribe(any(CompletableObserver.class));
        inOrder.verify(spySecurityChain).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyBeforeApiExecutionProcessors).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyEntrypointRequest).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyRequestPlanFlowChain).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyRequestApiFlowChain).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyInvokerChain).subscribe(any(CompletableObserver.class));

        // Response phases at api level must NOT be invoked if an unexpected error occurred during invocation.
        inOrder.verify(spyResponsePlanFlowChain, never()).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyResponseApiFlowChain, never()).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyAfterApiExecutionProcessors, never()).subscribe(any(CompletableObserver.class));

        // But the rest of the response chains must be called (error chain, platform).
        inOrder.verify(spyOnErrorProcessors).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyResponsePlatformFlowChain).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyEntrypointResponse).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyAfterHandleProcessors).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyResponseEnd).subscribe(any(CompletableObserver.class));
    }

    @Test
    void shouldSkipApiResponseAndExecutePostProcessorChainWhenNormalInterruptionOccurs() {
        spyInvokerChain = spy(Completable.error(new InterruptionException()));
        when(defaultInvoker.invoke(any(HttpExecutionContext.class))).thenReturn(spyInvokerChain);

        cut.handle(ctx).test().assertComplete();

        // Verify flow chain has been executed in the right order
        InOrder inOrder = getInOrder();
        inOrder.verify(spyBeforeHandleProcessors).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyRequestPlatformFlowChain).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyBeforeSecurityChainProcessors).subscribe(any(CompletableObserver.class));
        inOrder.verify(spySecurityChain).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyBeforeApiExecutionProcessors).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyEntrypointRequest).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyRequestPlanFlowChain).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyRequestApiFlowChain).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyInvokerChain).subscribe(any(CompletableObserver.class));

        // Response phases at api level must NOT be invoked if an unexpected error occurred during invocation.
        inOrder.verify(spyResponsePlanFlowChain, never()).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyResponseApiFlowChain, never()).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyOnErrorProcessors, never()).subscribe(any(CompletableObserver.class));

        // But the rest of the response chains must be called (post processor chain, platform).
        inOrder.verify(spyAfterApiExecutionProcessors).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyResponsePlatformFlowChain).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyEntrypointResponse).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyAfterHandleProcessors).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyResponseEnd).subscribe(any(CompletableObserver.class));
    }

    @Test
    void shouldHandleUnexpectedError() {
        spyResponsePlatformFlowChain = spy(Completable.error(new Exception("Unexpected mock exception")));
        when(platformFlowChain.execute(ctx, RESPONSE)).thenReturn(spyResponsePlatformFlowChain);
        cut.handle(ctx).test().assertComplete();

        // Verify flow chain has been executed in the right order
        InOrder inOrder = getInOrder();
        inOrder.verify(spyBeforeHandleProcessors).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyRequestPlatformFlowChain).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyBeforeSecurityChainProcessors).subscribe(any(CompletableObserver.class));
        inOrder.verify(spySecurityChain).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyBeforeApiExecutionProcessors).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyEntrypointRequest).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyRequestPlanFlowChain).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyRequestApiFlowChain).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyInvokerChain).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyResponsePlanFlowChain).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyResponseApiFlowChain).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyAfterApiExecutionProcessors).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyResponsePlatformFlowChain).subscribe(any(CompletableObserver.class));

        // In case of error we do not expect entrypoint.handleResponse to be called
        inOrder.verify(spyEntrypointResponse, never()).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyAfterHandleProcessors).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyResponseEnd).subscribe(any(CompletableObserver.class));

        verify(response).status(HttpResponseStatus.INTERNAL_SERVER_ERROR.code());
        verify(response).reason(HttpResponseStatus.INTERNAL_SERVER_ERROR.reasonPhrase());
    }

    @Test
    void shouldHandleUnexpectedErrorDuringEntrypointResponseHandling() {
        spyEntrypointResponse = spy(Completable.error(new Exception("Unexpected mock exception")));
        when(entrypointConnector.handleResponse(ctx)).thenReturn(spyEntrypointResponse);
        cut.handle(ctx).test().assertComplete();

        // Verify flow chain has been executed in the right order
        InOrder inOrder = getInOrder();
        inOrder.verify(spyBeforeHandleProcessors).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyRequestPlatformFlowChain).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyBeforeSecurityChainProcessors).subscribe(any(CompletableObserver.class));
        inOrder.verify(spySecurityChain).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyBeforeApiExecutionProcessors).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyEntrypointRequest).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyRequestPlanFlowChain).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyRequestApiFlowChain).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyInvokerChain).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyResponsePlanFlowChain).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyResponseApiFlowChain).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyAfterApiExecutionProcessors).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyResponsePlatformFlowChain).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyEntrypointResponse).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyAfterHandleProcessors).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyResponseEnd).subscribe(any(CompletableObserver.class));

        verify(response).status(HttpResponseStatus.INTERNAL_SERVER_ERROR.code());
        verify(response).reason(HttpResponseStatus.INTERNAL_SERVER_ERROR.reasonPhrase());
    }

    @Test
    void shouldTimeoutDuringApiFlow() {
        when(requestTimeoutConfiguration.getRequestTimeout()).thenReturn(10000L, 0L);
        spyInvokerChain = spy(Completable.complete().delay(20000, TimeUnit.MILLISECONDS));
        when(defaultInvoker.invoke((HttpExecutionContext) ctx)).thenReturn(spyInvokerChain);

        final TestObserver<Void> obs = cut.handle(ctx).subscribeOn(testScheduler).test();

        obs.assertNotComplete();

        testScheduler.advanceTimeBy(10000, TimeUnit.MILLISECONDS);
        testScheduler.triggerActions();
        obs.assertComplete();

        // Verify flow chain has been executed in the right order
        InOrder inOrder = getInOrder();
        inOrder.verify(spyBeforeHandleProcessors).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyRequestPlatformFlowChain).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyBeforeSecurityChainProcessors).subscribe(any(CompletableObserver.class));
        inOrder.verify(spySecurityChain).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyBeforeApiExecutionProcessors).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyEntrypointRequest).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyRequestPlanFlowChain).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyRequestApiFlowChain).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyInvokerChain).subscribe(any(CompletableObserver.class));

        // The next steps must not be executed because of timeout.
        inOrder.verify(spyResponsePlanFlowChain, never()).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyResponseApiFlowChain, never()).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyAfterApiExecutionProcessors, never()).subscribe(any(CompletableObserver.class));

        inOrder.verify(spyOnErrorProcessors).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyResponsePlatformFlowChain).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyEntrypointResponse).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyAfterHandleProcessors).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyResponseEnd).subscribe(any(CompletableObserver.class));

        final ArgumentCaptor<ExecutionFailure> failureArgumentCaptor = ArgumentCaptor.forClass(ExecutionFailure.class);
        verify(ctx, atLeastOnce()).interruptWith(failureArgumentCaptor.capture());

        // 504 isn't directly set on the response status as it is more a job for the error processor chain.
        // The only way to assert here is to check the context has been interrupted with a failure.
        final ExecutionFailure executionFailure = failureArgumentCaptor.getValue();
        assertThat(executionFailure.statusCode()).isEqualTo(GATEWAY_TIMEOUT_504);
        assertThat(executionFailure.key()).isEqualTo(REQUEST_TIMEOUT_KEY);

        verify(spyResponseEnd).subscribe(any(CompletableObserver.class));
    }

    @Test
    void shouldTimeoutDuringPlatformResponseFlow() {
        // Simulate a grace delay for platform flow (a bit tricky due to use of System.currentTimeMillis).
        when(requestTimeoutConfiguration.getRequestTimeout()).thenReturn(0L, 1000L);
        when(requestTimeoutConfiguration.getRequestTimeoutGraceDelay()).thenReturn(1000L);
        spyInvokerChain = spy(Completable.complete().delay(9000, TimeUnit.MILLISECONDS));
        spyResponsePlatformFlowChain = spy(Completable.complete().delay(3000, TimeUnit.MILLISECONDS));
        when(defaultInvoker.invoke((HttpExecutionContext) ctx)).thenReturn(spyInvokerChain);
        when(platformFlowChain.execute(ctx, RESPONSE)).thenReturn(spyResponsePlatformFlowChain);

        final TestObserver<Void> obs = cut.handle(ctx).subscribeOn(testScheduler).test();
        obs.assertNotComplete();

        testScheduler.advanceTimeBy(9000, TimeUnit.MILLISECONDS);
        testScheduler.triggerActions();

        // Should not have completed after 9s because there is no request timeout.
        obs.assertNotComplete();

        // Should have complete after grace delay.
        testScheduler.advanceTimeBy(1000, TimeUnit.MILLISECONDS);
        testScheduler.triggerActions();
        obs.assertComplete();

        // Verify flow chain has been executed in the right order
        InOrder inOrder = getInOrder();
        inOrder.verify(spyBeforeHandleProcessors).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyRequestPlatformFlowChain).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyBeforeSecurityChainProcessors).subscribe(any(CompletableObserver.class));
        inOrder.verify(spySecurityChain).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyBeforeApiExecutionProcessors).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyEntrypointRequest).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyRequestPlanFlowChain).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyRequestApiFlowChain).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyInvokerChain).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyResponsePlanFlowChain).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyResponseApiFlowChain).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyAfterApiExecutionProcessors).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyResponsePlatformFlowChain).subscribe(any(CompletableObserver.class));

        // Error flow must have been executed.
        inOrder.verify(spyOnErrorProcessors).subscribe(any(CompletableObserver.class));

        inOrder.verify(spyEntrypointResponse).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyAfterHandleProcessors).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyResponseEnd).subscribe(any(CompletableObserver.class));

        final ArgumentCaptor<ExecutionFailure> failureArgumentCaptor = ArgumentCaptor.forClass(ExecutionFailure.class);
        verify(ctx, atLeastOnce()).interruptWith(failureArgumentCaptor.capture());

        // 504 isn't directly set on the response status as it is more a job for the error processor chain.
        // The only way to assert here is to check the context has been interrupted with a failure.
        final ExecutionFailure executionFailure = failureArgumentCaptor.getValue();
        assertThat(executionFailure.statusCode()).isEqualTo(GATEWAY_TIMEOUT_504);
        assertThat(executionFailure.key()).isEqualTo(REQUEST_TIMEOUT_KEY);

        verify(spyResponseEnd).subscribe(any(CompletableObserver.class));
    }

    @Test
    void shouldEndProperlyWhenTimeoutDuringEntrypointHandleResponse() {
        // Note: due to clash with scheduler time vs System.currentTimeMillis when calculation remaining time for timeout,
        // this trick to force set a timeout on entrypoint handle response.
        when(requestTimeoutConfiguration.getRequestTimeout()).thenReturn(0L, 0L, 10000L);
        when(requestTimeoutConfiguration.getRequestTimeoutGraceDelay()).thenReturn(10000L);
        spyEntrypointResponse = spy(Completable.complete().delay(10000, TimeUnit.MILLISECONDS));

        when(entrypointConnector.handleResponse(ctx)).thenReturn(spyEntrypointResponse);

        final TestObserver<Void> obs = cut.handle(ctx).subscribeOn(testScheduler).test();
        obs.assertNotComplete();

        testScheduler.advanceTimeBy(9000, TimeUnit.MILLISECONDS);
        testScheduler.triggerActions();

        // Should not have completed after 9s because timeout is set to 10s.
        obs.assertNotComplete();

        testScheduler.advanceTimeBy(1001, TimeUnit.MILLISECONDS);
        testScheduler.triggerActions();
        obs.assertComplete();

        // Verify flow chain has been executed in the right order
        InOrder inOrder = getInOrder();
        inOrder.verify(spyBeforeHandleProcessors).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyBeforeSecurityChainProcessors).subscribe(any(CompletableObserver.class));
        inOrder.verify(spySecurityChain).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyBeforeApiExecutionProcessors).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyEntrypointRequest).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyRequestPlanFlowChain).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyRequestApiFlowChain).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyInvokerChain).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyResponsePlanFlowChain).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyResponseApiFlowChain).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyAfterApiExecutionProcessors).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyResponsePlatformFlowChain).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyEntrypointResponse).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyAfterHandleProcessors).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyResponseEnd).subscribe(any(CompletableObserver.class));

        inOrder.verify(spyOnErrorProcessors, never()).subscribe(any(CompletableObserver.class));

        final ArgumentCaptor<ExecutionFailure> failureArgumentCaptor = ArgumentCaptor.forClass(ExecutionFailure.class);
        verify(ctx, atLeastOnce()).interruptWith(failureArgumentCaptor.capture());

        // 504 isn't directly set on the response status as it is more a job for the error processor chain.
        // The only way to assert here is to check the context has been interrupted with a failure.
        final ExecutionFailure executionFailure = failureArgumentCaptor.getAllValues().get(0);
        assertThat(executionFailure.statusCode()).isEqualTo(GATEWAY_TIMEOUT_504);
        assertThat(executionFailure.key()).isEqualTo(REQUEST_TIMEOUT_KEY);

        verify(spyResponseEnd).subscribe(any(CompletableObserver.class));
    }

    @Test
    void shouldHandleRequestWithLegacyInvoker() {
        lenient().when(apiDefinition.getType()).thenReturn(io.gravitee.definition.model.v4.ApiType.PROXY);

        io.gravitee.gateway.core.invoker.EndpointInvoker endpointInvoker = mock(io.gravitee.gateway.core.invoker.EndpointInvoker.class);
        lenient().when(ctx.getInternalAttribute(InternalContextAttributes.ATTR_INTERNAL_INVOKER)).thenReturn(endpointInvoker);

        final ArgumentCaptor<Handler<ProxyConnection>> handlerArgumentCaptor = ArgumentCaptor.forClass(Handler.class);
        doAnswer(invocation -> {
            ConnectionHandlerAdapter connectionHandlerAdapter = invocation.getArgument(2);
            final Try<Object> nextEmitter = ReflectionUtils.tryToReadFieldValue(
                ConnectionHandlerAdapter.class,
                "nextEmitter",
                connectionHandlerAdapter
            );
            ((CompletableEmitter) nextEmitter.get()).onComplete();
            return null;
        })
            .when(endpointInvoker)
            .invoke(any(io.gravitee.gateway.api.ExecutionContext.class), any(ReadWriteStream.class), any(Handler.class));
        cut.handle(ctx).test().assertComplete();

        // Verify flow chain has been executed in the right order
        InOrder inOrder = getInOrder();
        inOrder.verify(spyBeforeHandleProcessors).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyRequestPlatformFlowChain).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyBeforeSecurityChainProcessors).subscribe(any(CompletableObserver.class));
        inOrder.verify(spySecurityChain).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyBeforeApiExecutionProcessors).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyEntrypointRequest).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyRequestPlanFlowChain).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyRequestApiFlowChain).subscribe(any(CompletableObserver.class));

        // Original invoker must NOT have been called because it has been replace with a v3 invoker.
        inOrder.verify(spyInvokerChain, never()).subscribe(any(CompletableObserver.class));

        inOrder.verify(spyResponsePlanFlowChain).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyResponseApiFlowChain).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyAfterApiExecutionProcessors).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyResponsePlatformFlowChain).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyEntrypointResponse).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyAfterHandleProcessors).subscribe(any(CompletableObserver.class));
        inOrder.verify(spyResponseEnd).subscribe(any(CompletableObserver.class));

        verify(endpointInvoker).invoke(any(), any(), handlerArgumentCaptor.capture());
        assertThat(handlerArgumentCaptor.getValue()).isInstanceOf(ConnectionHandlerAdapter.class);
    }

    @Test
    void shouldReturnHttpAcceptors() {
        HttpListener httpListener = new HttpListener();
        Path path = new Path("host", "path");
        httpListener.setPaths(List.of(path));
        httpListener.setEntrypoints(new ArrayList<>());
        SubscriptionListener subscriptionListener = new SubscriptionListener();
        subscriptionListener.setEntrypoints(new ArrayList<>());
        when(apiDefinition.getListeners()).thenReturn(List.of(httpListener, subscriptionListener));

        cut = buildApiReactor();
        List<Acceptor<?>> acceptors = cut.acceptors();
        assertThat(acceptors).hasSize(1);
        Acceptor<?> acceptor1 = acceptors.get(0);
        assertThat(acceptor1).isInstanceOf(HttpAcceptor.class);
        HttpAcceptor httpAcceptor = (HttpAcceptor) acceptor1;
        assertThat(httpAcceptor.path()).isEqualTo("path/");
        assertThat(httpAcceptor.host()).isEqualTo(path.getHost());
    }

    @Test
    void shouldReturnAccessPointHttpAcceptors() {
        HttpListener httpListener = new HttpListener();
        Path path = new Path(null, "path");
        httpListener.setPaths(List.of(path));
        httpListener.setEntrypoints(new ArrayList<>());
        SubscriptionListener subscriptionListener = new SubscriptionListener();
        subscriptionListener.setEntrypoints(new ArrayList<>());
        when(apiDefinition.getListeners()).thenReturn(List.of(httpListener, subscriptionListener));
        when(accessPointManager.getByEnvironmentId(ENVIRONMENT_ID)).thenReturn(
            List.of(
                ReactableAccessPoint.builder()
                    .environmentId(ENVIRONMENT_ID)
                    .host("host1")
                    .target(ReactableAccessPoint.Target.GATEWAY)
                    .build(),
                ReactableAccessPoint.builder()
                    .environmentId(ENVIRONMENT_ID)
                    .host("host2")
                    .target(ReactableAccessPoint.Target.GATEWAY)
                    .build()
            )
        );

        cut = buildApiReactor();
        List<Acceptor<?>> acceptors = cut.acceptors();
        assertThat(acceptors).hasSize(1);
        Acceptor<?> acceptor1 = acceptors.get(0);
        assertThat(acceptor1).isInstanceOf(AccessPointHttpAcceptor.class);
        AccessPointHttpAcceptor accessPointHttpAcceptor = (AccessPointHttpAcceptor) acceptor1;
        assertThat(accessPointHttpAcceptor.path()).isEqualTo("path/");
        assertThat(accessPointHttpAcceptor.host()).isEqualTo("host1");
        assertThat(accessPointHttpAcceptor.innerHttpsAcceptors())
            .extracting(HttpAcceptor::host, HttpAcceptor::path)
            .containsOnly(Tuple.tuple("host1", "path/"), Tuple.tuple("host2", "path/"));
    }

    @Test
    void should_not_listen_to_api_product_events() {
        verify(eventManager, never()).subscribeForEvents(any(), eq(ApiProductEventType.class));
    }

    @Test
    void shouldWaitForPendingRequestBeforeStopping() throws Exception {
        RxJavaPlugins.setIoSchedulerHandler(scheduler -> testScheduler);
        when(node.lifecycleState()).thenReturn(Lifecycle.State.STARTED);
        final AtomicLong pendingRequests = new AtomicLong(1);
        ReflectionTestUtils.setField(cut, "pendingRequests", pendingRequests);

        cut.doStop();

        // Pre-stop should have been called
        verify(entrypointConnectorResolver).preStop();
        verify(endpointManager).preStop();

        testScheduler.advanceTimeBy(2500L, TimeUnit.MILLISECONDS);
        testScheduler.triggerActions();

        // Not called yet as there is still a pending request and timeout has not expired.
        verify(entrypointConnectorResolver, times(0)).stop();
        verify(endpointManager, times(0)).stop();
        verify(resourceLifecycleManager, times(0)).stop();
        verify(policyManager, times(0)).stop();

        // Ends the pending request.
        pendingRequests.decrementAndGet();
        testScheduler.advanceTimeBy(100L, TimeUnit.MILLISECONDS);
        testScheduler.triggerActions();

        verify(entrypointConnectorResolver).stop();
        verify(endpointManager).stop();
        verify(resourceLifecycleManager).stop();
        verify(policyManager).stop();
        verify(apiService).stop();
        RxJavaPlugins.reset();
    }

    @Test
    void should_warn_about_the_requests_it_cuts_short_when_it_stops() throws Exception {
        final MemoryAppender memoryAppender = new MemoryAppender();
        final Logger logger = (Logger) LoggerFactory.getLogger(AbstractApiReactor.class);
        memoryAppender.setContext((LoggerContext) LoggerFactory.getILoggerFactory());
        logger.setLevel(Level.WARN);
        logger.addAppender(memoryAppender);
        memoryAppender.start();

        RxJavaPlugins.setIoSchedulerHandler(scheduler -> testScheduler);
        when(node.lifecycleState()).thenReturn(Lifecycle.State.STARTED);
        ReflectionTestUtils.setField(cut, "pendingRequests", new AtomicLong(3));

        cut.doStop();
        testScheduler.advanceTimeBy(10_000L, TimeUnit.MILLISECONDS);
        testScheduler.triggerActions();

        // Stopping closes the endpoints and policies from under those 3 requests: they end as errors, and without
        // this line nothing in the logs ties the resulting spike to the redeploy that caused it.
        assertThat(memoryAppender.getLoggedEvents()).hasSize(1);
        assertThat(memoryAppender.getLoggedEvents().get(0).getFormattedMessage())
            .contains("3 request(s) are still being handled")
            .contains("api.pending_requests_timeout");

        logger.detachAppender(memoryAppender);
        RxJavaPlugins.reset();
    }

    @Test
    void should_still_report_the_cut_requests_when_the_counter_empties_during_teardown() throws Exception {
        final MemoryAppender memoryAppender = new MemoryAppender();
        final Logger logger = (Logger) LoggerFactory.getLogger(AbstractApiReactor.class);
        memoryAppender.setContext((LoggerContext) LoggerFactory.getILoggerFactory());
        logger.setLevel(Level.WARN);
        logger.addAppender(memoryAppender);
        memoryAppender.start();

        RxJavaPlugins.setIoSchedulerHandler(scheduler -> testScheduler);
        when(node.lifecycleState()).thenReturn(Lifecycle.State.STARTED);
        final AtomicLong pendingRequests = new AtomicLong(2);
        ReflectionTestUtils.setField(cut, "pendingRequests", pendingRequests);
        // The counter empties while the teardown runs. Pins the invariant the reporting depends on: what is reported
        // is what the wait loop observed, not what the counter happens to hold once the teardown is under way. On a
        // live gateway the counter was already back to zero by then, and nothing was reported at all even though
        // requests were demonstrably being cut short.
        doAnswer(invocation -> {
            pendingRequests.set(0);
            return null;
        })
            .when(endpointManager)
            .stop();

        cut.doStop();
        testScheduler.advanceTimeBy(10_000L, TimeUnit.MILLISECONDS);
        testScheduler.triggerActions();

        verify(endpointManager).stop();
        assertThat(memoryAppender.getLoggedEvents()).hasSize(1);
        assertThat(memoryAppender.getLoggedEvents().get(0).getFormattedMessage()).contains("2 request(s) are still being handled");

        logger.detachAppender(memoryAppender);
        RxJavaPlugins.reset();
    }

    @Test
    void should_not_warn_when_it_stops_with_no_request_left() throws Exception {
        final MemoryAppender memoryAppender = new MemoryAppender();
        final Logger logger = (Logger) LoggerFactory.getLogger(AbstractApiReactor.class);
        memoryAppender.setContext((LoggerContext) LoggerFactory.getILoggerFactory());
        logger.setLevel(Level.WARN);
        logger.addAppender(memoryAppender);
        memoryAppender.start();

        RxJavaPlugins.setIoSchedulerHandler(scheduler -> testScheduler);
        when(node.lifecycleState()).thenReturn(Lifecycle.State.STARTED);

        cut.doStop();
        testScheduler.advanceTimeBy(10_000L, TimeUnit.MILLISECONDS);
        testScheduler.triggerActions();

        // A clean shutdown is the common case: warning there would train operators to ignore the line.
        assertThat(memoryAppender.getLoggedEvents()).isEmpty();

        logger.detachAppender(memoryAppender);
        RxJavaPlugins.reset();
    }

    @Test
    void shouldWaitForPendingRequestAndForceStopAfter10sWhenRequestDoesNotFinish() throws Exception {
        RxJavaPlugins.setIoSchedulerHandler(scheduler -> testScheduler);
        when(node.lifecycleState()).thenReturn(Lifecycle.State.STARTED);
        final AtomicLong pendingRequests = new AtomicLong(1);
        ReflectionTestUtils.setField(cut, "pendingRequests", pendingRequests);
        cut.doStop();

        // Pre-stop should have been called
        verify(entrypointConnectorResolver).preStop();
        verify(endpointManager).preStop();

        for (int i = 0; i < 99; i++) {
            testScheduler.advanceTimeBy(100L, TimeUnit.MILLISECONDS);
            testScheduler.triggerActions();

            // Not called yet as there is still a pending request and timeout has not expired.
            verify(entrypointConnectorResolver, times(0)).stop();
            verify(endpointManager, times(0)).stop();
            verify(resourceLifecycleManager, times(0)).stop();
            verify(policyManager, times(0)).stop();
        }

        testScheduler.advanceTimeBy(100L, TimeUnit.MILLISECONDS);
        testScheduler.triggerActions();

        verify(entrypointConnectorResolver).stop();
        verify(endpointManager).stop();
        verify(resourceLifecycleManager).stop();
        verify(policyManager).stop();
        verify(apiService).stop();

        assertEquals(STOPPED, cut.lifecycleState());
        RxJavaPlugins.reset();
    }

    @Test
    void shouldNotWaitForPendingRequestWhenNodeIsShutdown() throws Exception {
        when(node.lifecycleState()).thenReturn(STOPPED);
        final AtomicLong pendingRequests = new AtomicLong(1);
        ReflectionTestUtils.setField(cut, "pendingRequests", pendingRequests);
        cut.doStop();

        verify(entrypointConnectorResolver).preStop();
        verify(entrypointConnectorResolver).stop();
        verify(endpointManager).preStop();
        verify(endpointManager).stop();
        verify(resourceLifecycleManager).stop();
        verify(policyManager).stop();
        verify(apiService).stop();
    }

    @Test
    void shouldIgnoreErrorAndContinueWhenErrorOccurredDuringStop() throws Exception {
        when(node.lifecycleState()).thenReturn(STOPPED);
        when(entrypointConnectorResolver.stop()).thenThrow(new RuntimeException("Mock exception"));
        cut.stop();

        verify(entrypointConnectorResolver).preStop();
        verify(entrypointConnectorResolver).stop();
        verify(endpointManager).preStop();
        verify(endpointManager, never()).stop();
        verify(resourceLifecycleManager, never()).stop();
        verify(policyManager, never()).stop();
        verify(apiService).stop();
    }

    @Test
    void shouldExecuteErrorChainWhenOrganizationResponseFlowThrowsInterruptionFailureException() {
        // Simulate the organization response flow chain throwing an InterruptionFailureException
        // (e.g., Groovy policy at ORG level setting State.FAILURE)
        ExecutionFailure executionFailure = new ExecutionFailure(500).key("INTERNAL_SYSTEM_ERROR").message("Custom error from org policy");
        spyResponsePlatformFlowChain = spy(Completable.error(new InterruptionFailureException(executionFailure)));
        when(platformFlowChain.execute(ctx, ExecutionPhase.RESPONSE)).thenReturn(spyResponsePlatformFlowChain);

        cut.handle(ctx).test().assertComplete();

        // The onErrorProcessors should be invoked to properly handle the failure
        verify(spyOnErrorProcessors, times(1)).subscribe(any(CompletableObserver.class));

        // The response should NOT be set to a generic 500 by handleUnexpectedError
        verify(response, never()).status(HttpResponseStatus.INTERNAL_SERVER_ERROR.code());
        verify(response, never()).reason(HttpResponseStatus.INTERNAL_SERVER_ERROR.reasonPhrase());
    }

    @Test
    void shouldCompleteNormallyWhenOrganizationResponseFlowThrowsInterruptionException() {
        spyResponsePlatformFlowChain = spy(Completable.error(new InterruptionException()));
        when(platformFlowChain.execute(ctx, ExecutionPhase.RESPONSE)).thenReturn(spyResponsePlatformFlowChain);

        cut.handle(ctx).test().assertComplete();

        // Plain interruption from org flow should NOT trigger error processors or generic 500
        verify(spyOnErrorProcessors, never()).subscribe(any(CompletableObserver.class));
        verify(response, never()).status(HttpResponseStatus.INTERNAL_SERVER_ERROR.code());
    }

    @Test
    void shouldFallbackToUnexpectedErrorWhenOrganizationResponseFlowThrowsRuntimeException() {
        spyResponsePlatformFlowChain = spy(Completable.error(new RuntimeException("Unexpected org flow error")));
        when(platformFlowChain.execute(ctx, ExecutionPhase.RESPONSE)).thenReturn(spyResponsePlatformFlowChain);

        cut.handle(ctx).test().assertComplete();

        // Unexpected errors should fall through to handleUnexpectedError
        verify(response).status(HttpResponseStatus.INTERNAL_SERVER_ERROR.code());
        verify(response).reason(HttpResponseStatus.INTERNAL_SERVER_ERROR.reasonPhrase());
    }

    @Test
    void shouldAlwaysExecuteAfterHandleProcessorsWhenOrganizationResponseFlowFails() {
        ExecutionFailure executionFailure = new ExecutionFailure(502).key("CUSTOM_ERROR");
        spyResponsePlatformFlowChain = spy(Completable.error(new InterruptionFailureException(executionFailure)));
        when(platformFlowChain.execute(ctx, ExecutionPhase.RESPONSE)).thenReturn(spyResponsePlatformFlowChain);

        cut.handle(ctx).test().assertComplete();

        // afterHandleProcessors must always execute (metrics, logging, etc.) even after org flow errors
        verify(spyAfterHandleProcessors).subscribe(any(CompletableObserver.class));
    }

    @Test
    void should_record_endpoint_response_ttfb_and_fall_back_to_it_for_the_endpoint_response_time() {
        final Metrics metrics = Metrics.builder().build();
        when(ctx.metrics()).thenReturn(metrics);

        cut.handle(ctx).test().assertComplete();

        // Common origin the connectors derive the end of the response body from.
        assertThat(metrics.getEndpointRequestStartNs()).isPositive();
        assertThat(metrics.getEndpointResponseTtfbNs()).isNotNegative();
        // The invoker here reports nothing beyond the response head, as a non-streaming connector would: the endpoint
        // response time then stays the time to first byte, which is the historical behaviour.
        assertThat(metrics.getEndpointResponseTimeNs()).isEqualTo(metrics.getEndpointResponseTtfbNs());
        // Milliseconds are derived from the nanoseconds, rounded to the nearest, so both always agree.
        assertThat(metrics.getEndpointResponseTtfbMs()).isEqualTo(Math.round(metrics.getEndpointResponseTtfbNs() / 1e6));
        assertThat(metrics.getEndpointResponseTimeMs()).isEqualTo(metrics.getEndpointResponseTtfbMs());
    }

    @Test
    void should_not_measure_the_endpoint_response_ttfb_twice() {
        final Metrics metrics = Metrics.builder().build();
        when(ctx.metrics()).thenReturn(metrics);

        cut.handle(ctx).test().assertComplete();
        final long ttfbNs = metrics.getEndpointResponseTtfbNs();

        // handleUnexpectedError computes it again on its own path; a second pass must not restart the measure.
        cut.handleUnexpectedError(ctx, new Exception("Mock exception")).test().assertComplete();

        assertThat(metrics.getEndpointResponseTtfbNs()).isEqualTo(ttfbNs);
    }

    private InOrder getInOrder() {
        return inOrder(
            spyRequestPlatformFlowChain,
            spyBeforeSecurityChainProcessors,
            spySecurityChain,
            spyBeforeHandleProcessors,
            spyAfterHandleProcessors,
            spyBeforeApiExecutionProcessors,
            spyEntrypointRequest,
            spyRequestInternalFlowChain,
            spyRequestPlanFlowChain,
            spyRequestApiFlowChain,
            spyInvokerChain,
            spyResponsePlanFlowChain,
            spyResponseApiFlowChain,
            spyResponseInternalFlowChain,
            spyResponsePlatformFlowChain,
            spyAfterApiExecutionProcessors,
            spyOnErrorProcessors,
            spyEntrypointResponse,
            spyResponseEnd
        );
    }

    @Nested
    class ApiProductRuntimePinning {

        private static final String PRODUCT_ID = "product-id";

        private final ApiProductRuntimeRegistry apiProductRuntimeRegistry = mock(ApiProductRuntimeRegistry.class);
        private final ApiProductRuntime runtime = mock(ApiProductRuntime.class);
        private final FlowChain productPlanFlowChain = mock(FlowChain.class);
        private final FlowChain productFlowChain = mock(FlowChain.class);
        private final AtomicReference<Object> pinned = new AtomicReference<>();

        @BeforeEach
        void stubPinnedRuntimeAttribute() {
            lenient()
                .doAnswer(invocation -> {
                    pinned.set(invocation.getArgument(1));
                    return null;
                })
                .when(ctx)
                .setInternalAttribute(eq(ApiProductRuntime.ATTR_INTERNAL_API_PRODUCT_RUNTIME), any());
            lenient()
                .when(ctx.getInternalAttribute(ApiProductRuntime.ATTR_INTERNAL_API_PRODUCT_RUNTIME))
                .thenAnswer(invocation -> pinned.get());
            lenient()
                .doAnswer(invocation -> {
                    pinned.set(null);
                    return null;
                })
                .when(ctx)
                .removeInternalAttribute(ApiProductRuntime.ATTR_INTERNAL_API_PRODUCT_RUNTIME);
            lenient().when(runtime.flowChains(false)).thenReturn(new ApiProductFlowChains(productPlanFlowChain, productFlowChain));
            lenient().when(runtime.resourceManager()).thenReturn(mock(ResourceLifecycleManager.class));
            lenient().when(productPlanFlowChain.execute(any(), any())).thenReturn(Completable.complete());
            lenient().when(productFlowChain.execute(any(), any())).thenReturn(Completable.complete());
        }

        @Test
        void should_run_the_product_plan_then_the_product_flows_of_the_pinned_runtime_in_both_phases_and_release_it_once() {
            givenInternalSubscriptionOfProduct(PRODUCT_ID);
            when(apiProductRuntimeRegistry.acquire(PRODUCT_ID, ENVIRONMENT_ID)).thenReturn(runtime);
            when(runtime.servesApi(API_ID)).thenReturn(true);
            cut = buildApiReactor(apiProductRuntimeRegistry);

            cut.handle(ctx).test().assertComplete();

            InOrder inOrder = inOrder(runtime, productPlanFlowChain, productFlowChain);
            inOrder.verify(runtime).extractPathParameters(ctx);
            inOrder.verify(productPlanFlowChain).execute(any(), eq(ExecutionPhase.REQUEST));
            inOrder.verify(productFlowChain).execute(any(), eq(ExecutionPhase.REQUEST));
            inOrder.verify(productPlanFlowChain).execute(any(), eq(RESPONSE));
            inOrder.verify(productFlowChain).execute(any(), eq(RESPONSE));
            inOrder.verify(runtime).release();
            verify(apiProductRuntimeRegistry, times(1)).acquire(PRODUCT_ID, ENVIRONMENT_ID);
        }

        @Test
        void should_run_the_traced_product_flow_chains_when_the_tracing_context_is_instrumented() {
            givenInternalSubscriptionOfProduct(PRODUCT_ID);
            when(apiProductRuntimeRegistry.acquire(PRODUCT_ID, ENVIRONMENT_ID)).thenReturn(runtime);
            when(runtime.servesApi(API_ID)).thenReturn(true);
            when(runtime.flowChains(true)).thenReturn(new ApiProductFlowChains(productPlanFlowChain, productFlowChain));
            tracingContext = TracingContext.instrumented();
            when(flowChainFactory.createOrganizationFlow(api, tracingContext)).thenReturn(platformFlowChain);
            when(v4FlowChainFactory.createPlanFlow(api, tracingContext)).thenReturn(apiPlanFlowChain);
            when(v4FlowChainFactory.createApiFlow(api, tracingContext)).thenReturn(apiFlowChain);
            when(v4FlowChainFactory.createInternalFlow(api, tracingContext)).thenReturn(internalFlowChain);
            cut = buildApiReactor(apiProductRuntimeRegistry);

            cut.handle(ctx).test().assertComplete();

            verify(runtime, atLeastOnce()).flowChains(true);
            verify(runtime, never()).flowChains(false);
        }

        @Test
        void should_release_the_runtime_once_when_its_product_plan_flows_fail() {
            givenInternalSubscriptionOfProduct(PRODUCT_ID);
            when(apiProductRuntimeRegistry.acquire(PRODUCT_ID, ENVIRONMENT_ID)).thenReturn(runtime);
            when(runtime.servesApi(API_ID)).thenReturn(true);
            when(productPlanFlowChain.execute(any(), eq(ExecutionPhase.REQUEST))).thenReturn(
                Completable.error(new IllegalStateException("policy failed"))
            );
            cut = buildApiReactor(apiProductRuntimeRegistry);

            cut.handle(ctx).test().assertComplete();

            verify(runtime, times(1)).release();
        }

        @Test
        void should_run_no_product_plan_flow_and_release_the_runtime_of_a_product_not_listing_this_api() {
            givenInternalSubscriptionOfProduct(PRODUCT_ID);
            when(apiProductRuntimeRegistry.acquire(PRODUCT_ID, ENVIRONMENT_ID)).thenReturn(runtime);
            when(runtime.servesApi(API_ID)).thenReturn(false);
            cut = buildApiReactor(apiProductRuntimeRegistry);

            cut.handle(ctx).test().assertComplete();

            verify(runtime, times(1)).release();
            verify(runtime, never()).flowChains(anyBoolean());
            verify(runtime, never()).extractPathParameters(any());
            verify(ctx, never()).setInternalAttribute(eq(ApiProductRuntime.ATTR_INTERNAL_API_PRODUCT_RUNTIME), any());
        }

        @Test
        void should_keep_the_runtime_the_security_chain_pinned_for_the_product_of_the_subscription() {
            givenInternalSubscriptionOfProduct(PRODUCT_ID);
            ReactableApiProduct product = ReactableApiProduct.builder().id(PRODUCT_ID).build();
            when(runtime.product()).thenReturn(product);
            when(securityChain.execute(any())).thenReturn(Completable.fromRunnable(() -> pinned.set(runtime)));
            cut = buildApiReactor(apiProductRuntimeRegistry);

            cut.handle(ctx).test().assertComplete();

            verify(apiProductRuntimeRegistry, never()).acquire(any(), any());
            verify(runtime).extractPathParameters(ctx);
            verify(productPlanFlowChain).execute(any(), eq(ExecutionPhase.REQUEST));
            verify(runtime, times(1)).release();
        }

        @Test
        void should_fail_the_request_instead_of_running_the_plan_flows_of_a_runtime_stopped_at_the_drain_timeout() {
            givenInternalSubscriptionOfProduct(PRODUCT_ID);
            when(apiProductRuntimeRegistry.acquire(PRODUCT_ID, ENVIRONMENT_ID)).thenReturn(runtime);
            when(runtime.servesApi(API_ID)).thenReturn(true);
            when(runtime.isStopped()).thenReturn(true);
            cut = buildApiReactor(apiProductRuntimeRegistry);

            cut.handle(ctx).test().assertComplete();

            verify(productPlanFlowChain, never()).execute(any(), any());
            verify(productFlowChain, never()).execute(any(), any());
            ArgumentCaptor<ExecutionFailure> failure = ArgumentCaptor.forClass(ExecutionFailure.class);
            verify(ctx, atLeastOnce()).interruptWith(failure.capture());
            assertThat(failure.getAllValues()).anySatisfy(executionFailure -> {
                assertThat(executionFailure.statusCode()).isEqualTo(503);
                assertThat(executionFailure.key()).isEqualTo("API_PRODUCT_RUNTIME_STOPPED");
            });
            verify(runtime, times(1)).release();
        }

        @Test
        void should_look_up_no_runtime_when_the_internal_subscription_has_no_product() {
            givenInternalSubscriptionOfProduct(null);
            cut = buildApiReactor(apiProductRuntimeRegistry);

            cut.handle(ctx).test().assertComplete();

            verify(apiProductRuntimeRegistry, never()).acquire(any(), any());
        }

        @Test
        void should_never_ask_for_product_chains_on_a_direct_call_on_the_api_own_plan() {
            givenInternalSubscriptionOfProduct(null);
            DefaultApiReactor reactor = spy(buildApiReactor(apiProductRuntimeRegistry));

            reactor.handle(ctx).test().assertComplete();

            verify(reactor, never()).apiProductFlowChains(any());
        }

        @Test
        void should_ask_for_the_product_chains_of_the_pinned_runtime_in_both_phases() {
            givenInternalSubscriptionOfProduct(PRODUCT_ID);
            when(apiProductRuntimeRegistry.acquire(PRODUCT_ID, ENVIRONMENT_ID)).thenReturn(runtime);
            when(runtime.servesApi(API_ID)).thenReturn(true);
            DefaultApiReactor reactor = spy(buildApiReactor(apiProductRuntimeRegistry));

            reactor.handle(ctx).test().assertComplete();

            verify(reactor, times(2)).apiProductFlowChains(runtime);
        }

        @Test
        void should_run_product_plans_for_a_reactor_plugin_built_with_the_registry_and_policy_manager_factory() throws Exception {
            givenInternalSubscriptionOfProduct(PRODUCT_ID);
            when(apiProductRuntimeRegistry.acquire(PRODUCT_ID, ENVIRONMENT_ID)).thenReturn(runtime);
            when(runtime.servesApi(API_ID)).thenReturn(true);
            when(apiComponentProvider.getComponent(ApiProductRuntimeRegistry.class)).thenReturn(apiProductRuntimeRegistry);
            ApiProductPlanPolicyManagerFactory unusedFactory = mock(ApiProductPlanPolicyManagerFactory.class);
            cut = new DefaultApiReactor(
                api,
                new DefaultDeploymentContext(),
                apiComponentProvider,
                new ArrayList<>(),
                policyManager,
                entrypointConnectorPluginManager,
                apiServicePluginManager,
                endpointManager,
                resourceLifecycleManager,
                apiProcessorChainFactory,
                flowChainFactory,
                v4FlowChainFactory,
                configuration,
                node,
                requestTimeoutConfiguration,
                reporterService,
                accessPointManager,
                eventManager,
                new HttpAcceptorFactory(false),
                tracingContext,
                logGuardService,
                mock(ApiProductRegistry.class),
                unusedFactory
            );
            ReflectionTestUtils.setField(cut, "entrypointConnectorResolver", entrypointConnectorResolver);
            ReflectionTestUtils.setField(cut, "defaultInvoker", defaultInvoker);
            cut.doStart();
            ReflectionTestUtils.setField(cut, "httpSecurityChain", securityChain);

            cut.handle(ctx).test().assertComplete();

            verify(productPlanFlowChain).execute(any(), eq(ExecutionPhase.REQUEST));
            verify(runtime, times(1)).release();
            verifyNoInteractions(unusedFactory);
        }

        private void givenInternalSubscriptionOfProduct(String apiProductId) {
            Subscription subscription = new Subscription();
            subscription.setApiProductId(apiProductId);
            lenient().when(ctx.getInternalAttribute(InternalContextAttributes.ATTR_INTERNAL_SUBSCRIPTION)).thenReturn(subscription);
        }
    }

    /**
     * The bytes a request reserved to capture its bodies for a live session go back to the gateway budget whichever way
     * the request ends.
     */
    @Nested
    class LiveSessionBodyBudgetRelease {

        private static final long RESERVED = 30;

        private final LiveSessionBodyBudget budget = new LiveSessionBodyBudget(100);
        private final AtomicReference<Long> reservation = new AtomicReference<>();

        @BeforeEach
        void givenARequestHoldingAReservation() {
            budget.tryReserve(RESERVED);
            reservation.set(RESERVED);
            lenient()
                .when(ctx.getInternalAttribute(ATTR_INTERNAL_LIVE_SESSION_BODY_CAPTURE))
                .thenReturn(new LiveSessionBodyCaptureSettings(1024, new LoggableContentType(), () -> false, budget));
            lenient()
                .when(ctx.getInternalAttribute(ATTR_INTERNAL_LIVE_SESSION_BODY_RESERVATION))
                .thenAnswer(invocation -> reservation.get());
            lenient()
                .doAnswer(invocation -> {
                    reservation.set(null);
                    return null;
                })
                .when(ctx)
                .removeInternalAttribute(ATTR_INTERNAL_LIVE_SESSION_BODY_RESERVATION);
        }

        @Test
        void should_give_back_the_reservation_when_the_request_completes() {
            // When
            cut.handle(ctx).test().assertComplete();

            // Then
            assertThat(budget.reserved()).isZero();
            assertThat(reservation.get()).isNull();
        }

        @Test
        void should_give_back_the_reservation_when_the_request_fails() {
            // Given
            when(apiFlowChain.execute(ctx, ExecutionPhase.REQUEST)).thenReturn(
                Completable.error(new IllegalStateException("policy failed"))
            );

            // When
            cut.handle(ctx).test().assertComplete();

            // Then
            assertThat(budget.reserved()).isZero();
        }

        @Test
        void should_give_back_the_reservation_when_the_client_aborts_the_request() {
            // Given
            when(apiFlowChain.execute(ctx, ExecutionPhase.REQUEST)).thenReturn(Completable.never());
            TestObserver<Void> obs = cut.handle(ctx).test();
            assertThat(budget.reserved()).isEqualTo(RESERVED);

            // When
            obs.dispose();

            // Then
            assertThat(budget.reserved()).isZero();
        }
    }

    @Nested
    class Resources {

        @Test
        void should_return_the_started_resource_of_the_given_name_and_type() {
            Resource resource = mock(Resource.class);
            when(resourceLifecycleManager.getResource("oauth2-resource", Resource.class)).thenReturn(resource);

            assertThat(cut.resource("oauth2-resource", Resource.class)).contains(resource);
        }

        @Test
        void should_return_empty_when_the_api_declares_no_such_resource() {
            when(resourceLifecycleManager.getResource("unknown", Resource.class)).thenReturn(null);

            assertThat(cut.resource("unknown", Resource.class)).isEmpty();
        }
    }

    @Nested
    class RuntimeOverlays {

        private final TracingContext sessionTracingContext = new TracingContext(new NoOpTracer(), true, true);
        private TracingContext contributedTracingContext = sessionTracingContext;
        private final DefaultRuntimeOverlayRegistry registry = spy(
            new DefaultRuntimeOverlayRegistry(Clock.systemUTC(), List.of(new SessionContributor()), apiId -> api)
        );
        private DefaultExecutionContext requestContext;

        @BeforeEach
        void setUp() {
            requestContext = new DefaultExecutionContext(request, response);
        }

        @Test
        void should_keep_the_deployed_tracing_context_without_overlay_with_a_single_registry_read() {
            // Given
            cut.setRuntimeOverlayContributions(registry);

            // When
            var requestTracingContext = cut.tracingContext(requestContext);
            cut.prepareExecutionContext(requestContext);

            // Then
            assertThat(requestTracingContext).isSameAs(tracingContext);
            assertThat(
                requestContext.<Boolean>getInternalAttribute(InternalContextAttributes.ATTR_INTERNAL_TRACING_VERBOSE_ENABLED)
            ).isFalse();
            verify(registry, times(1)).activeFor(API_ID);
        }

        @Test
        void should_use_the_tracing_context_of_an_active_session() {
            // Given
            cut.setRuntimeOverlayContributions(registry);
            startSession();

            // When
            var requestTracingContext = cut.tracingContext(requestContext);

            // Then
            assertThat(requestTracingContext).isSameAs(sessionTracingContext);
        }

        @Test
        void should_let_the_attributes_of_an_active_session_override_the_deployed_ones() {
            // Given
            cut.setRuntimeOverlayContributions(registry);
            startSession();

            // When
            cut.tracingContext(requestContext);
            cut.prepareExecutionContext(requestContext);

            // Then
            assertThat(
                requestContext.<Boolean>getInternalAttribute(InternalContextAttributes.ATTR_INTERNAL_TRACING_VERBOSE_ENABLED)
            ).isTrue();
            verify(registry, times(1)).activeFor(API_ID);
        }

        @Test
        void should_apply_only_the_attributes_of_the_session_whose_tracer_traces_the_request() {
            // Given
            var otherSessionTracingContext = new TracingContext(new NoOpTracer(), true, true);
            var kindWithoutTracer = new RuntimeOverlayContribution(null, Map.of("other.kind", "applied"));
            cut.setRuntimeOverlayContributions(apiId ->
                List.of(
                    new RuntimeOverlayContribution(sessionTracingContext, Map.of("session", "first")),
                    new RuntimeOverlayContribution(otherSessionTracingContext, Map.of("session", "second", "bodies", "captured")),
                    kindWithoutTracer
                )
            );

            // When
            var requestTracingContext = cut.tracingContext(requestContext);
            cut.prepareExecutionContext(requestContext);

            // Then
            assertThat(requestTracingContext).isSameAs(sessionTracingContext);
            assertThat(requestContext.<String>getInternalAttribute("session")).isEqualTo("first");
            assertThat(requestContext.<String>getInternalAttribute("bodies")).isNull();
            assertThat(requestContext.<String>getInternalAttribute("other.kind")).isEqualTo("applied");
        }

        @Test
        void should_use_the_tracing_context_and_the_attributes_of_a_session_whose_filter_selects_the_request() {
            // Given
            when(request.uri()).thenReturn("/orders/42");
            cut.setRuntimeOverlayContributions(apiId ->
                List.of(new RuntimeOverlayContribution(sessionTracingContext, Map.of("session", "orders"), ordersOnly()))
            );

            // When
            var requestTracingContext = cut.tracingContext(requestContext);
            cut.prepareExecutionContext(requestContext);

            // Then
            assertThat(requestTracingContext).isSameAs(sessionTracingContext);
            assertThat(requestContext.<String>getInternalAttribute("session")).isEqualTo("orders");
        }

        @Test
        void should_keep_the_deployed_tracing_context_and_no_session_attribute_for_a_request_the_session_leaves_out() {
            // Given
            when(request.uri()).thenReturn("/customers");
            cut.setRuntimeOverlayContributions(apiId ->
                List.of(
                    new RuntimeOverlayContribution(
                        sessionTracingContext,
                        Map.of(InternalContextAttributes.ATTR_INTERNAL_TRACING_VERBOSE_ENABLED, true, "session", "orders"),
                        ordersOnly()
                    )
                )
            );

            // When
            var requestTracingContext = cut.tracingContext(requestContext);
            cut.prepareExecutionContext(requestContext);

            // Then
            assertThat(requestTracingContext).isSameAs(tracingContext);
            assertThat(requestContext.<String>getInternalAttribute("session")).isNull();
            assertThat(
                requestContext.<Boolean>getInternalAttribute(InternalContextAttributes.ATTR_INTERNAL_TRACING_VERBOSE_ENABLED)
            ).isFalse();
        }

        @Test
        void should_trace_a_request_with_the_session_that_selects_it_when_an_earlier_one_leaves_it_out() {
            // Given
            when(request.uri()).thenReturn("/customers");
            var customersTracingContext = new TracingContext(new NoOpTracer(), true, true);
            cut.setRuntimeOverlayContributions(apiId ->
                List.of(
                    new RuntimeOverlayContribution(sessionTracingContext, Map.of("session", "orders"), ordersOnly()),
                    new RuntimeOverlayContribution(customersTracingContext, Map.of("session", "customers"), r ->
                        r.uri().contains("/customers")
                    )
                )
            );

            // When
            var requestTracingContext = cut.tracingContext(requestContext);
            cut.prepareExecutionContext(requestContext);

            // Then
            assertThat(requestTracingContext).isSameAs(customersTracingContext);
            assertThat(requestContext.<String>getInternalAttribute("session")).isEqualTo("customers");
        }

        private Predicate<HttpBaseRequest> ordersOnly() {
            return r -> r.uri().contains("/orders");
        }

        @Test
        void should_keep_the_deployed_tracing_context_when_the_session_contributes_none() {
            // Given
            contributedTracingContext = null;
            cut.setRuntimeOverlayContributions(registry);
            startSession();

            // When
            var requestTracingContext = cut.tracingContext(requestContext);
            cut.prepareExecutionContext(requestContext);

            // Then
            assertThat(requestTracingContext).isSameAs(tracingContext);
            assertThat(
                requestContext.<Boolean>getInternalAttribute(InternalContextAttributes.ATTR_INTERNAL_TRACING_VERBOSE_ENABLED)
            ).isTrue();
        }

        @Test
        void should_keep_the_deployed_tracing_context_without_reading_a_registry_never_set() {
            // Given
            startSession();

            // When
            var requestTracingContext = cut.tracingContext(requestContext);
            cut.prepareExecutionContext(requestContext);

            // Then
            assertThat(requestTracingContext).isSameAs(tracingContext);
            assertThat(
                requestContext.<Boolean>getInternalAttribute(InternalContextAttributes.ATTR_INTERNAL_TRACING_VERBOSE_ENABLED)
            ).isFalse();
            verify(registry, never()).activeFor(any());
        }

        @Test
        void should_not_trace_the_request_of_an_instrumented_api_without_session() {
            // Given
            tracingContext = TracingContext.instrumented();
            cut = buildApiReactor();
            cut.setRuntimeOverlayContributions(registry);

            // When
            cut.tracingContext(requestContext);
            cut.prepareExecutionContext(requestContext);

            // Then
            assertThat(requestContext.<Boolean>getInternalAttribute(InternalContextAttributes.ATTR_INTERNAL_TRACING_ENABLED)).isFalse();
        }

        @Test
        void should_trace_the_request_of_an_instrumented_api_during_a_session() {
            // Given
            tracingContext = TracingContext.instrumented();
            cut = buildApiReactor();
            cut.setRuntimeOverlayContributions(registry);
            startSession();

            // When
            cut.tracingContext(requestContext);
            cut.prepareExecutionContext(requestContext);

            // Then
            assertThat(requestContext.<Boolean>getInternalAttribute(InternalContextAttributes.ATTR_INTERNAL_TRACING_ENABLED)).isTrue();
        }

        @Test
        void should_not_call_the_invoker_tracing_hook_of_an_instrumented_api_without_session() {
            // Given
            tracingContext = TracingContext.instrumented();
            cut = buildApiReactor();
            cut.setRuntimeOverlayContributions(registry);
            var invokerTracingHook = givenASpiedInvokerTracingHook();

            // When
            invokeBackend();

            // Then
            verify(invokerTracingHook, never()).pre(any(), any(), any());
            verify(invokerTracingHook, never()).post(any(), any(), any());
        }

        @Test
        void should_call_the_invoker_tracing_hook_of_an_instrumented_api_during_a_session() {
            // Given
            tracingContext = TracingContext.instrumented();
            cut = buildApiReactor();
            cut.setRuntimeOverlayContributions(registry);
            startSession();
            var invokerTracingHook = givenASpiedInvokerTracingHook();

            // When
            invokeBackend();

            // Then
            verify(invokerTracingHook).pre(any(), any(), any());
            verify(invokerTracingHook).post(any(), any(), any());
        }

        private InvokerTracingHook givenASpiedInvokerTracingHook() {
            assertThat(cut.invokerHooks).hasExactlyElementsOfTypes(InvokerTracingHook.class);
            var invokerTracingHook = spy((InvokerTracingHook) cut.invokerHooks.getFirst());
            cut.invokerHooks.set(0, invokerTracingHook);
            return invokerTracingHook;
        }

        private void invokeBackend() {
            var invoker = mock(HttpInvoker.class);
            when(invoker.invoke(any())).thenReturn(Completable.complete());
            cut.tracingContext(requestContext);
            cut.prepareExecutionContext(requestContext);
            requestContext.setInternalAttribute(InternalContextAttributes.ATTR_INTERNAL_INVOKER, invoker);
            cut.invokeBackend0(requestContext).test().assertComplete();
        }

        private void startSession() {
            new RuntimeOverlayEventSubscriber(registry, new ObjectMapper()).onUpsert(
                new GenericEvent(
                    TracingPayload.KIND,
                    "session-1",
                    ENVIRONMENT_ID,
                    ORGANIZATION_ID,
                    Instant.now().plus(Duration.ofHours(1)),
                    Instant.now(),
                    "{\"apiId\":\"" + API_ID + "\"}"
                )
            );
        }

        private class SessionContributor implements RuntimeOverlayContributor<TracingPayload, Api> {

            @Override
            public RuntimeOverlayKind<TracingPayload> kind() {
                return RuntimeOverlayKinds.TRACING;
            }

            @Override
            public Class<Api> apiType() {
                return Api.class;
            }

            @Override
            public Optional<RuntimeOverlayContribution> contribute(RuntimeOverlay<TracingPayload> overlay, Api api) {
                return Optional.of(
                    new RuntimeOverlayContribution(
                        contributedTracingContext,
                        Map.of(
                            InternalContextAttributes.ATTR_INTERNAL_TRACING_ENABLED,
                            true,
                            InternalContextAttributes.ATTR_INTERNAL_TRACING_VERBOSE_ENABLED,
                            true
                        )
                    )
                );
            }

            @Override
            public void release(RuntimeOverlayContribution contribution) {}
        }
    }

    @Nested
    class TracingWiring {

        @Test
        void should_wire_the_tracing_hooks_when_the_tracing_context_is_instrumented_even_with_analytics_disabled() {
            // Given
            var analytics = new Analytics();
            analytics.setEnabled(false);
            when(apiDefinition.getAnalytics()).thenReturn(analytics);
            tracingContext = TracingContext.instrumented();

            // When
            var reactor = buildApiReactor();

            // Then
            assertThat(reactor.invokerHooks).hasExactlyElementsOfTypes(InvokerTracingHook.class);
            assertThat(securityHooks(reactor)).hasExactlyElementsOfTypes(TracingHook.class);
            assertThat(actionHooks(reactor)).allSatisfy(hooks ->
                assertThat(hooks).hasExactlyElementsOfTypes(TracingPolicyActionHook.class)
            );
        }

        @Test
        void should_not_wire_the_tracing_hooks_when_the_tracing_context_is_noop() {
            // Given
            tracingContext = TracingContext.noop();

            // When
            var reactor = buildApiReactor();

            // Then
            assertThat(reactor.invokerHooks).isEmpty();
            assertThat(securityHooks(reactor)).isNullOrEmpty();
            assertThat(actionHooks(reactor)).allSatisfy(hooks -> assertThat(hooks).isNullOrEmpty());
        }

        @Test
        void should_wire_the_tracing_hooks_when_the_api_is_traced_with_analytics_enabled() {
            // Given
            tracingContext = new TracingContext(new NoOpTracer(), true, false);

            // When
            var reactor = buildApiReactor();

            // Then
            assertThat(reactor.invokerHooks).hasExactlyElementsOfTypes(InvokerTracingHook.class);
            assertThat(securityHooks(reactor)).hasExactlyElementsOfTypes(TracingHook.class);
            assertThat(actionHooks(reactor)).allSatisfy(hooks ->
                assertThat(hooks).hasExactlyElementsOfTypes(TracingPolicyActionHook.class)
            );
        }

        private List<?> securityHooks(final DefaultApiReactor reactor) {
            HttpSecurityChain securityChain = ReflectionTestUtils.invokeMethod(reactor, "createSecurityChain");
            return (List<?>) ReflectionTestUtils.getField(securityChain, "securityPlanHooks");
        }

        private List<List<?>> actionHooks(final DefaultApiReactor reactor) {
            return List.of("endpointRequestActionExecutor", "entrypointResponseActionExecutor", "terminateActionExecutor")
                .stream()
                .<List<?>>map(field -> (List<?>) ReflectionTestUtils.getField(ReflectionTestUtils.getField(reactor, field), "hooks"))
                .toList();
        }
    }

    @Nested
    class PhaseTracing {

        private final NoOpTracer openTelemetryTracer = spy(new NoOpTracer());
        private DefaultExecutionContext requestContext;

        @BeforeEach
        void setUp() {
            requestContext = new DefaultExecutionContext(request, response);
            requestContext.tracer(new Tracer(null, openTelemetryTracer));
        }

        @Test
        void should_create_and_end_the_phase_span_when_the_request_is_traced() {
            // Given
            requestContext.setInternalAttribute(InternalContextAttributes.ATTR_INTERNAL_TRACING_ENABLED, true);

            // When
            cut.startPhaseTracing(requestContext, ExecutionPhase.REQUEST).test().assertComplete();
            cut.endPhaseTracing(requestContext, ExecutionPhase.REQUEST, null);

            // Then
            verify(openTelemetryTracer).startSpanFrom(any(), any());
            verify(openTelemetryTracer).end(any(), any());
        }

        @Test
        void should_skip_the_phase_span_when_the_request_is_not_traced() {
            // Given
            requestContext.setInternalAttribute(InternalContextAttributes.ATTR_INTERNAL_TRACING_ENABLED, false);

            // When
            cut.startPhaseTracing(requestContext, ExecutionPhase.REQUEST).test().assertComplete();
            cut.endPhaseTracing(requestContext, ExecutionPhase.REQUEST, null);

            // Then
            verifyNoInteractions(openTelemetryTracer);
        }

        @Test
        void should_end_the_request_phase_span_when_a_timeout_cancels_the_request_phase() {
            // Given
            requestContext.setInternalAttribute(InternalContextAttributes.ATTR_INTERNAL_TRACING_ENABLED, true);
            cut.startPhaseTracing(requestContext, ExecutionPhase.REQUEST).test().assertComplete();
            var requestPhase = Completable.wrap(cut.endRequestPhaseTracing(Completable.never(), requestContext));

            // When
            requestPhase.test().dispose();

            // Then
            verify(openTelemetryTracer).end(any(), any());
        }

        @Test
        void should_end_the_request_phase_span_when_the_whole_request_is_cancelled_during_the_request_phase() {
            // Given
            traceHandledRequest();
            when(apiFlowChain.execute(ctx, ExecutionPhase.REQUEST)).thenReturn(Completable.never());
            var request = cut.handle(ctx).test();
            verify(openTelemetryTracer, never()).end(any(), any());

            // When
            request.dispose();

            // Then
            verify(openTelemetryTracer).end(any(), any());
        }

        @Test
        void should_end_the_response_phase_span_when_the_whole_request_is_cancelled_during_the_response_phase() {
            // Given
            traceHandledRequest();
            when(apiFlowChain.execute(ctx, ExecutionPhase.RESPONSE)).thenReturn(Completable.never());
            var request = cut.handle(ctx).test();
            verify(openTelemetryTracer, times(2)).startSpanFrom(any(), any());
            verify(openTelemetryTracer).end(any(), any());

            // When
            request.dispose();

            // Then
            verify(openTelemetryTracer, times(2)).end(any(), any());
        }

        private void traceHandledRequest() {
            when(ctx.getTracer()).thenReturn(requestContext.getTracer());
            var tracingAttributes = new HashMap<String, Object>(Map.of(InternalContextAttributes.ATTR_INTERNAL_TRACING_ENABLED, true));
            when(ctx.getInternalAttribute(startsWith("analytics.tracing."))).thenAnswer(invocation ->
                tracingAttributes.get(invocation.<String>getArgument(0))
            );
            doAnswer(invocation -> tracingAttributes.put(invocation.getArgument(0), invocation.getArgument(1)))
                .when(ctx)
                .putInternalAttribute(startsWith("analytics.tracing."), any());
            doAnswer(invocation -> tracingAttributes.remove(invocation.<String>getArgument(0)))
                .when(ctx)
                .removeInternalAttribute(startsWith("analytics.tracing."));
        }
    }

    /**
     * A live session that includes the bodies captures the request body sent to the backend before the backend is
     * invoked, for the invoker span to show it: an API whose flows run no policy still shows it.
     */
    @Nested
    class EndpointRequestBody {

        private static final String REQUEST_BODY = "{\"a\":1}";

        private final TestRequest sentRequest = new TestRequest();
        private DefaultExecutionContext requestContext;

        @BeforeEach
        void setUp() {
            requestContext = new DefaultExecutionContext(sentRequest, null);
            requestContext.setInternalAttribute(
                ATTR_INTERNAL_LIVE_SESSION_BODY_CAPTURE,
                new LiveSessionBodyCaptureSettings(
                    1024,
                    new LoggableContentType(),
                    () -> false,
                    new LiveSessionBodyBudget(Long.MAX_VALUE / 2)
                )
            );
            sentRequest.withBody("application/json", REQUEST_BODY);
        }

        @Test
        void should_keep_the_request_body_sent_to_the_backend_for_the_invoker_span() {
            // When
            capture();

            // Then
            assertThat(requestContext.<Map<String, Object>>getInternalAttribute(ATTR_INTERNAL_ENDPOINT_REQUEST_BODY)).containsEntry(
                ATTR_HTTP_REQUEST_BODY,
                REQUEST_BODY
            );
        }

        @Test
        void should_keep_nothing_outside_a_session_that_includes_the_bodies() {
            // Given
            requestContext.removeInternalAttribute(ATTR_INTERNAL_LIVE_SESSION_BODY_CAPTURE);

            // When
            capture();

            // Then
            assertThat(requestContext.<Map<String, Object>>getInternalAttribute(ATTR_INTERNAL_ENDPOINT_REQUEST_BODY)).isNull();
        }

        @Test
        void should_keep_nothing_for_a_request_without_body() {
            // Given
            sentRequest.withBody("application/json", "");

            // When
            capture();

            // Then
            assertThat(requestContext.<Map<String, Object>>getInternalAttribute(ATTR_INTERNAL_ENDPOINT_REQUEST_BODY)).isNull();
        }

        @Test
        void should_keep_nothing_when_the_invoker_is_skipped() {
            // Given
            requestContext.setInternalAttribute(ATTR_INTERNAL_INVOKER_SKIP, true);

            // When
            capture();

            // Then
            assertThat(requestContext.<Map<String, Object>>getInternalAttribute(ATTR_INTERNAL_ENDPOINT_REQUEST_BODY)).isNull();
        }

        @Test
        void should_mark_the_body_unchanged_when_the_last_request_policy_captured_the_same_body() {
            // Given
            new LiveSessionBodyCapture().capture(requestContext, ExecutionPhase.REQUEST, new LinkedHashMap<>()).test().assertComplete();

            // When
            capture();

            // Then
            assertThat(requestContext.<Map<String, Object>>getInternalAttribute(ATTR_INTERNAL_ENDPOINT_REQUEST_BODY))
                .containsEntry(ATTR_HTTP_BODY_UNCHANGED, "true")
                .doesNotContainKey(ATTR_HTTP_REQUEST_BODY);
        }

        @Test
        void should_read_the_request_body_before_the_endpoint_timing_starts() {
            // Given
            final Metrics metrics = Metrics.builder().build();
            when(ctx.metrics()).thenReturn(metrics);
            final long unset = metrics.getEndpointRequestStartNs();
            final DefaultApiReactor reactor = spy(cut);
            // The client uploads its body for a second.
            doReturn(Completable.timer(1, TimeUnit.SECONDS)).when(reactor).captureEndpointRequestBody(ctx);

            // When
            final var observer = reactor.handle(ctx).test();

            // Then
            assertThat(metrics.getEndpointRequestStartNs()).isEqualTo(unset);
            testScheduler.advanceTimeBy(1, TimeUnit.SECONDS);
            observer.assertComplete();
            assertThat(metrics.getEndpointRequestStartNs()).isPositive();
        }

        private void capture() {
            cut.captureEndpointRequestBody(requestContext).test().assertComplete();
        }
    }

    /**
     * A live session that includes the bodies captures the response body received from the backend on the
     * {@code Response phase} span, before the first response flow: an API whose flows run no policy still shows it.
     */
    @Nested
    class EndpointResponseBody {

        private static final String EVENT_ENDPOINT_RESPONSE = "gravitee.endpoint.response";
        private static final String BACKEND_RESPONSE = "{\"b\":2}";

        private final Tracer tracer = mock(Tracer.class);
        private final Span responsePhaseSpan = mock(Span.class);
        private final List<Map<String, Object>> endpointResponseEvents = new ArrayList<>();
        private final TestResponse backendResponse = new TestResponse();
        private DefaultExecutionContext requestContext;

        @BeforeEach
        void setUp() {
            when(tracer.startSpanFrom(any(InternalRequest.class))).thenReturn(responsePhaseSpan);
            lenient()
                .when(responsePhaseSpan.addEvent(anyString(), anyMap()))
                .thenAnswer(invocation -> {
                    if (EVENT_ENDPOINT_RESPONSE.equals(invocation.getArgument(0))) {
                        endpointResponseEvents.add(new LinkedHashMap<>(invocation.getArgument(1)));
                    }
                    return responsePhaseSpan;
                });
            requestContext = new DefaultExecutionContext(request, backendResponse);
            requestContext.tracer(tracer);
            requestContext.setInternalAttribute(InternalContextAttributes.ATTR_INTERNAL_TRACING_ENABLED, true);
            requestContext.setInternalAttribute(
                ATTR_INTERNAL_LIVE_SESSION_BODY_CAPTURE,
                new LiveSessionBodyCaptureSettings(
                    16,
                    new LoggableContentType(),
                    () -> false,
                    new LiveSessionBodyBudget(Long.MAX_VALUE / 2)
                )
            );
            backendResponse.withBody("application/json", BACKEND_RESPONSE);
        }

        @Test
        void should_add_the_response_body_received_from_the_backend_to_the_response_phase_span() {
            // When
            startResponsePhaseAndCapture();

            // Then
            assertThat(endpointResponseEvents)
                .singleElement()
                .satisfies(attributes -> assertThat(attributes).containsEntry(ATTR_HTTP_RESPONSE_BODY, BACKEND_RESPONSE));
        }

        @Test
        void should_add_no_event_when_the_invoker_was_skipped() {
            // Given
            requestContext.setInternalAttribute(ATTR_INTERNAL_INVOKER_SKIP, true);

            // When
            startResponsePhaseAndCapture();

            // Then
            assertThat(endpointResponseEvents).isEmpty();
        }

        @Test
        void should_add_no_event_outside_a_session_that_includes_the_bodies() {
            // Given
            requestContext.removeInternalAttribute(ATTR_INTERNAL_LIVE_SESSION_BODY_CAPTURE);

            // When
            startResponsePhaseAndCapture();

            // Then
            assertThat(endpointResponseEvents).isEmpty();
        }

        @Test
        void should_add_no_event_for_a_response_without_body() {
            // Given
            backendResponse.withBody("application/json", "");

            // When
            startResponsePhaseAndCapture();

            // Then
            assertThat(endpointResponseEvents).isEmpty();
        }

        @Test
        void should_not_capture_the_response_body_when_the_backend_invocation_fails() {
            // Given
            spyInvokerChain = spy(Completable.error(new Exception("Mock exception")));
            when(defaultInvoker.invoke(any(HttpExecutionContext.class))).thenReturn(spyInvokerChain);
            final AtomicBoolean captured = new AtomicBoolean();
            final DefaultApiReactor reactor = spy(cut);
            doReturn(Completable.fromRunnable(() -> captured.set(true))).when(reactor).captureEndpointResponseBody(ctx);

            // When
            reactor.handle(ctx).test().assertComplete();

            // Then
            assertThat(captured).isFalse();
        }

        @Test
        void should_not_wait_for_the_response_body_to_record_the_endpoint_ttfb() {
            // Given
            final Metrics metrics = Metrics.builder().build();
            when(ctx.metrics()).thenReturn(metrics);
            final DefaultApiReactor reactor = spy(cut);
            // The backend body arrives a second after the response head.
            doReturn(Completable.timer(1, TimeUnit.SECONDS)).when(reactor).captureEndpointResponseBody(ctx);

            // When
            final var observer = reactor.handle(ctx).test();

            // Then
            final long ttfbNs = metrics.getEndpointResponseTtfbNs();
            assertThat(ttfbNs).isNotNegative();
            testScheduler.advanceTimeBy(1, TimeUnit.SECONDS);
            observer.assertComplete();
            assertThat(metrics.getEndpointResponseTtfbNs()).isEqualTo(ttfbNs);
        }

        private void startResponsePhaseAndCapture() {
            cut
                .startPhaseTracing(requestContext, RESPONSE)
                .andThen(cut.captureEndpointResponseBody(requestContext))
                .test()
                .assertComplete();
        }
    }

    private static final class TestRequest extends AbstractRequest {

        TestRequest() {
            this.id = "request-id";
            this.headers = HttpHeaders.create();
        }

        void withBody(final String contentType, final String body) {
            headers.set("Content-Type", contentType);
            headers.set("Content-Length", Integer.toString(body.length()));
            chunks(body.isEmpty() ? Flowable.empty() : Flowable.just(Buffer.buffer(body)));
        }
    }

    private static final class TestResponse extends AbstractResponse {

        TestResponse() {
            this.headers = HttpHeaders.create();
        }

        void withBody(final String contentType, final String body) {
            headers.set("Content-Type", contentType);
            headers.set("Content-Length", Integer.toString(body.length()));
            chunks(Flowable.just(Buffer.buffer(body)));
        }
    }
}
