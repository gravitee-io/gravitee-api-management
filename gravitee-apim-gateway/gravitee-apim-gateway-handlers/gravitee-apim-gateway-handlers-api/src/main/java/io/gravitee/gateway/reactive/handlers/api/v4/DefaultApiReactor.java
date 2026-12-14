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

import static io.gravitee.gateway.handlers.api.ApiReactorHandlerFactory.REPORTERS_LOGGING_EXCLUDED_RESPONSE_TYPES_PROPERTY;
import static io.gravitee.gateway.handlers.api.ApiReactorHandlerFactory.REPORTERS_LOGGING_MAX_SIZE_PROPERTY;
import static io.gravitee.gateway.reactive.api.ExecutionPhase.REQUEST;
import static io.gravitee.gateway.reactive.api.ExecutionPhase.RESPONSE;
import static io.gravitee.gateway.reactive.api.context.ContextAttributes.*;
import static io.gravitee.gateway.reactive.api.context.InternalContextAttributes.ATTR_INTERNAL_INVOKER;
import static io.gravitee.gateway.reactive.api.context.InternalContextAttributes.ATTR_INTERNAL_INVOKER_SKIP;
import static io.gravitee.gateway.reactive.api.context.InternalContextAttributes.ATTR_INTERNAL_SERVER_ID;
import static io.gravitee.gateway.reactive.core.tracing.InvokerTracingHook.ATTR_INTERNAL_ENDPOINT_REQUEST_BODY;
import static io.gravitee.gateway.reactive.core.tracing.LiveSessionBodyCaptureSettings.ATTR_INTERNAL_LIVE_SESSION_BODY_CAPTURE;
import static io.gravitee.gateway.reactive.core.v4.entrypoint.DefaultEntrypointConnectorResolver.ATTR_INTERNAL_ENTRYPOINT_CONNECTOR_RESOLVER;
import static java.lang.Boolean.TRUE;

import io.gravitee.common.component.Lifecycle;
import io.gravitee.common.event.EventManager;
import io.gravitee.common.http.HttpStatusCode;
import io.gravitee.definition.model.v4.listener.Listener;
import io.gravitee.definition.model.v4.listener.ListenerType;
import io.gravitee.definition.model.v4.listener.http.HttpListener;
import io.gravitee.el.TemplateVariableProvider;
import io.gravitee.gateway.api.Invoker;
import io.gravitee.gateway.api.service.Subscription;
import io.gravitee.gateway.core.component.ComponentProvider;
import io.gravitee.gateway.env.RequestTimeoutConfiguration;
import io.gravitee.gateway.handlers.accesspoint.manager.AccessPointManager;
import io.gravitee.gateway.handlers.api.registry.ApiProductRegistry;
import io.gravitee.gateway.handlers.api.runtimeoverlay.RuntimeOverlayContribution;
import io.gravitee.gateway.handlers.api.runtimeoverlay.RuntimeOverlayContributions;
import io.gravitee.gateway.opentelemetry.TracingContext;
import io.gravitee.gateway.reactive.api.ComponentType;
import io.gravitee.gateway.reactive.api.ExecutionFailure;
import io.gravitee.gateway.reactive.api.ExecutionPhase;
import io.gravitee.gateway.reactive.api.apiservice.ApiService;
import io.gravitee.gateway.reactive.api.context.ContextAttributes;
import io.gravitee.gateway.reactive.api.context.DeploymentContext;
import io.gravitee.gateway.reactive.api.context.ExecutionContext;
import io.gravitee.gateway.reactive.api.context.HttpExecutionContext;
import io.gravitee.gateway.reactive.api.context.InternalContextAttributes;
import io.gravitee.gateway.reactive.api.context.base.BaseExecutionContext;
import io.gravitee.gateway.reactive.api.hook.ChainHook;
import io.gravitee.gateway.reactive.api.hook.InvokerHook;
import io.gravitee.gateway.reactive.api.invoker.HttpInvoker;
import io.gravitee.gateway.reactive.core.context.ComponentScope;
import io.gravitee.gateway.reactive.core.context.DefaultExecutionContext;
import io.gravitee.gateway.reactive.core.context.HttpExecutionContextInternal;
import io.gravitee.gateway.reactive.core.context.MutableExecutionContext;
import io.gravitee.gateway.reactive.core.context.diagnostic.UnexpectedErrorReporter;
import io.gravitee.gateway.reactive.core.context.interruption.InterruptionHelper;
import io.gravitee.gateway.reactive.core.failover.FailoverInvoker;
import io.gravitee.gateway.reactive.core.hook.HookHelper;
import io.gravitee.gateway.reactive.core.processor.ProcessorChain;
import io.gravitee.gateway.reactive.core.tracing.InvokerTracingHook;
import io.gravitee.gateway.reactive.core.tracing.LiveSessionBodyCapture;
import io.gravitee.gateway.reactive.core.tracing.TracingHook;
import io.gravitee.gateway.reactive.core.v4.analytics.AnalyticsContext;
import io.gravitee.gateway.reactive.core.v4.analytics.AnalyticsUtils;
import io.gravitee.gateway.reactive.core.v4.analytics.LoggingContext;
import io.gravitee.gateway.reactive.core.v4.endpoint.EndpointManager;
import io.gravitee.gateway.reactive.core.v4.entrypoint.DefaultEntrypointConnectorResolver;
import io.gravitee.gateway.reactive.core.v4.invoker.HttpEndpointInvoker;
import io.gravitee.gateway.reactive.handlers.api.adapter.invoker.InvokerAdapter;
import io.gravitee.gateway.reactive.handlers.api.v4.analytics.logging.LoggingHook;
import io.gravitee.gateway.reactive.handlers.api.v4.flow.FlowChain;
import io.gravitee.gateway.reactive.handlers.api.v4.flow.FlowChainFactory;
import io.gravitee.gateway.reactive.handlers.api.v4.processor.ApiProcessorChainFactory;
import io.gravitee.gateway.reactive.handlers.api.v4.product.ApiProductFlowChains;
import io.gravitee.gateway.reactive.handlers.api.v4.product.ApiProductRuntime;
import io.gravitee.gateway.reactive.handlers.api.v4.product.ApiProductRuntimeRegistry;
import io.gravitee.gateway.reactive.handlers.api.v4.security.HttpSecurityChain;
import io.gravitee.gateway.reactive.policy.PolicyManager;
import io.gravitee.gateway.reactive.policy.action.PolicyActionExecutor;
import io.gravitee.gateway.reactive.policy.action.PolicyActionType;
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
import io.gravitee.node.logging.LogEntryFactory;
import io.gravitee.plugin.apiservice.ApiServicePluginManager;
import io.gravitee.plugin.entrypoint.EntrypointConnectorPluginManager;
import io.gravitee.reporter.api.v4.metric.Metrics;
import io.netty.handler.codec.http.HttpResponseStatus;
import io.reactivex.rxjava3.core.Completable;
import io.reactivex.rxjava3.core.CompletableSource;
import io.reactivex.rxjava3.core.Flowable;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.CustomLog;
import lombok.Getter;

/**
 * @author Guillaume LAMIRAND (guillaume.lamirand at graviteesource.com)
 * @author Jeoffrey HAEYAERT (jeoffrey.haeyaert at graviteesource.com)
 * @author GraviteeSource Team
 */
@CustomLog
public class DefaultApiReactor extends AbstractApiReactor {

    private static final Set<LogEntry<? extends HttpExecutionContextInternal>> DEFAULT_EXECUTION_CONTEXT_LOG_ENTRIES = Set.of(
        LogEntryFactory.cached("serverId", DefaultExecutionContext.class, context -> context.getInternalAttribute(ATTR_INTERNAL_SERVER_ID)),
        LogEntryFactory.refreshable("contextPath", DefaultExecutionContext.class, context -> context.getAttribute(ATTR_CONTEXT_PATH)),
        LogEntryFactory.refreshable("requestMethod", DefaultExecutionContext.class, context ->
            Objects.toString(context.getAttribute(ATTR_REQUEST_METHOD), null)
        )
    );

    public static final String API_VALIDATE_SUBSCRIPTION_PROPERTY = "api.validateSubscription";
    static final String API_PRODUCT_RUNTIME_STOPPED = "API_PRODUCT_RUNTIME_STOPPED";
    private static final String ATTR_INTERNAL_TRACING_REQUEST_SPAN = "analytics.tracing.request.span";
    private static final String ATTR_INTERNAL_TRACING_RESPONSE_SPAN = "analytics.tracing.response.span";
    private static final String EVENT_ENDPOINT_RESPONSE = "gravitee.endpoint.response";
    static final String ATTR_INTERNAL_RUNTIME_OVERLAY_CONTRIBUTIONS = "runtime-overlay.contributions";

    protected final List<ChainHook> processorChainHooks;
    private final LiveSessionBodyCapture bodyCapture = new LiveSessionBodyCapture();

    @Getter
    private final ComponentProvider componentProvider;

    @Getter
    private final List<TemplateVariableProvider> ctxTemplateVariableProviders;

    private final PolicyManager policyManager;
    private final ApiServicePluginManager apiServicePluginManager;
    private final EndpointManager endpointManager;
    protected final ReporterService reporterService;
    private final AccessPointManager accessPointManager;
    private final EventManager eventManager;
    private final HttpAcceptorFactory httpAcceptorFactory;
    private final ResourceLifecycleManager resourceLifecycleManager;
    protected final ProcessorChain beforeHandleProcessors;
    protected final ProcessorChain afterHandleProcessors;
    protected final ProcessorChain beforeSecurityChainProcessors;
    protected final ProcessorChain beforeApiExecutionProcessors;
    protected final ProcessorChain afterApiExecutionProcessors;
    protected final ProcessorChain onErrorProcessors;
    protected final io.gravitee.gateway.reactive.handlers.api.flow.FlowChain organizationFlowChain;
    protected final FlowChain apiPlanFlowChain;
    protected final FlowChain apiFlowChain;
    protected final FlowChain internalFlowChain;
    private final Node node;
    protected final String loggingExcludedResponseType;
    protected final String loggingMaxSize;
    private final DeploymentContext deploymentContext;
    protected volatile HttpSecurityChain httpSecurityChain;
    private Lifecycle.State lifecycleState;
    protected AnalyticsContext analyticsContext;
    private List<ApiService> services;
    private final boolean validateSubscriptionEnabled;
    protected List<Acceptor<?>> acceptors;
    protected final LogGuardService logGuardService;
    private final ApiProductRuntimeRegistry apiProductRuntimeRegistry;
    private RuntimeOverlayContributions runtimeOverlayContributions;
    private final PolicyActionExecutor endpointRequestActionExecutor;
    private final PolicyActionExecutor entrypointResponseActionExecutor;
    private final PolicyActionExecutor terminateActionExecutor;

    /**
     * Backward-compatible constructor for Message Reactor and other plugins that extend DefaultApiReactor.
     */
    public DefaultApiReactor(
        final Api api,
        final DeploymentContext deploymentContext,
        final ComponentProvider componentProvider,
        final List<TemplateVariableProvider> ctxTemplateVariableProviders,
        final PolicyManager policyManager,
        final EntrypointConnectorPluginManager entrypointConnectorPluginManager,
        final ApiServicePluginManager apiServicePluginManager,
        final EndpointManager endpointManager,
        final ResourceLifecycleManager resourceLifecycleManager,
        final ApiProcessorChainFactory apiProcessorChainFactory,
        final io.gravitee.gateway.reactive.handlers.api.flow.FlowChainFactory flowChainFactory,
        final FlowChainFactory v4FlowChainFactory,
        final Configuration configuration,
        final Node node,
        final RequestTimeoutConfiguration requestTimeoutConfiguration,
        final ReporterService reporterService,
        final AccessPointManager accessPointManager,
        final EventManager eventManager,
        final HttpAcceptorFactory httpAcceptorFactory,
        final TracingContext tracingContext,
        final LogGuardService logGuardService
    ) {
        this(
            api,
            deploymentContext,
            componentProvider,
            ctxTemplateVariableProviders,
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
            httpAcceptorFactory,
            tracingContext,
            logGuardService,
            null
        );
    }

    /**
     * Kept for reactor plugins compiled against the per-API product plan policy manager. The product runtimes are looked
     * up from the component provider when API Product support is loaded; the factory is never called.
     *
     * @deprecated use the constructor taking the {@link ApiProductRuntimeRegistry}
     */
    @Deprecated(forRemoval = true)
    public DefaultApiReactor(
        final Api api,
        final DeploymentContext deploymentContext,
        final ComponentProvider componentProvider,
        final List<TemplateVariableProvider> ctxTemplateVariableProviders,
        final PolicyManager policyManager,
        final EntrypointConnectorPluginManager entrypointConnectorPluginManager,
        final ApiServicePluginManager apiServicePluginManager,
        final EndpointManager endpointManager,
        final ResourceLifecycleManager resourceLifecycleManager,
        final ApiProcessorChainFactory apiProcessorChainFactory,
        final io.gravitee.gateway.reactive.handlers.api.flow.FlowChainFactory flowChainFactory,
        final FlowChainFactory v4FlowChainFactory,
        final Configuration configuration,
        final Node node,
        final RequestTimeoutConfiguration requestTimeoutConfiguration,
        final ReporterService reporterService,
        final AccessPointManager accessPointManager,
        final EventManager eventManager,
        final HttpAcceptorFactory httpAcceptorFactory,
        final TracingContext tracingContext,
        final LogGuardService logGuardService,
        final ApiProductRegistry apiProductRegistry,
        final ApiProductPlanPolicyManagerFactory apiProductPlanPolicyManagerFactory
    ) {
        this(
            api,
            deploymentContext,
            componentProvider,
            ctxTemplateVariableProviders,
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
            httpAcceptorFactory,
            tracingContext,
            logGuardService,
            apiProductRegistry != null ? componentProvider.getComponent(ApiProductRuntimeRegistry.class) : null
        );
    }

    /**
     * @param apiProductRuntimeRegistry runs the product plans' security and flows; null when API Product support is not loaded
     */
    public DefaultApiReactor(
        final Api api,
        final DeploymentContext deploymentContext,
        final ComponentProvider componentProvider,
        final List<TemplateVariableProvider> ctxTemplateVariableProviders,
        final PolicyManager policyManager,
        final EntrypointConnectorPluginManager entrypointConnectorPluginManager,
        final ApiServicePluginManager apiServicePluginManager,
        final EndpointManager endpointManager,
        final ResourceLifecycleManager resourceLifecycleManager,
        final ApiProcessorChainFactory apiProcessorChainFactory,
        final io.gravitee.gateway.reactive.handlers.api.flow.FlowChainFactory flowChainFactory,
        final FlowChainFactory v4FlowChainFactory,
        final Configuration configuration,
        final Node node,
        final RequestTimeoutConfiguration requestTimeoutConfiguration,
        final ReporterService reporterService,
        final AccessPointManager accessPointManager,
        final EventManager eventManager,
        final HttpAcceptorFactory httpAcceptorFactory,
        final TracingContext tracingContext,
        final LogGuardService logGuardService,
        final ApiProductRuntimeRegistry apiProductRuntimeRegistry
    ) {
        super(
            configuration,
            api,
            new DefaultEntrypointConnectorResolver(api.getDefinition(), deploymentContext, entrypointConnectorPluginManager),
            requestTimeoutConfiguration,
            tracingContext
        );
        this.deploymentContext = deploymentContext;
        this.componentProvider = componentProvider;
        this.ctxTemplateVariableProviders = ctxTemplateVariableProviders;
        this.policyManager = policyManager;
        this.apiServicePluginManager = apiServicePluginManager;
        this.endpointManager = endpointManager;
        this.reporterService = reporterService;
        this.accessPointManager = accessPointManager;
        this.eventManager = eventManager;
        this.httpAcceptorFactory = httpAcceptorFactory;
        this.logGuardService = logGuardService;
        this.apiProductRuntimeRegistry = apiProductRuntimeRegistry;

        this.defaultInvoker = endpointInvoker(endpointManager);

        this.resourceLifecycleManager = resourceLifecycleManager;

        this.beforeHandleProcessors = apiProcessorChainFactory.beforeHandle(api);
        this.afterHandleProcessors = apiProcessorChainFactory.afterHandle(api);
        this.beforeSecurityChainProcessors = apiProcessorChainFactory.beforeSecurityChain(api);
        this.beforeApiExecutionProcessors = apiProcessorChainFactory.beforeApiExecution(api);
        this.afterApiExecutionProcessors = apiProcessorChainFactory.afterApiExecution(api);
        this.onErrorProcessors = apiProcessorChainFactory.onError(api);

        this.organizationFlowChain = flowChainFactory.createOrganizationFlow(api, tracingContext);
        this.apiPlanFlowChain = v4FlowChainFactory.createPlanFlow(api, tracingContext);
        this.apiFlowChain = v4FlowChainFactory.createApiFlow(api, tracingContext);
        this.internalFlowChain = v4FlowChainFactory.createInternalFlow(api, tracingContext);
        this.endpointRequestActionExecutor = new PolicyActionExecutor(PolicyActionType.ENDPOINT_REQUEST, tracingContext.isInstrumented());
        this.entrypointResponseActionExecutor = new PolicyActionExecutor(
            PolicyActionType.ENTRYPOINT_RESPONSE,
            tracingContext.isInstrumented()
        );
        this.terminateActionExecutor = new PolicyActionExecutor(PolicyActionType.TERMINATE, tracingContext.isInstrumented());

        this.node = node;
        this.lifecycleState = Lifecycle.State.INITIALIZED;
        this.validateSubscriptionEnabled = configuration.getProperty(API_VALIDATE_SUBSCRIPTION_PROPERTY, Boolean.class, true);
        this.loggingExcludedResponseType = configuration.getProperty(
            REPORTERS_LOGGING_EXCLUDED_RESPONSE_TYPES_PROPERTY,
            String.class,
            null
        );
        this.loggingMaxSize = configuration.getProperty(REPORTERS_LOGGING_MAX_SIZE_PROPERTY, String.class, null);

        this.processorChainHooks = new ArrayList<>();
    }

    protected HttpInvoker endpointInvoker(EndpointManager endpointManager) {
        final HttpEndpointInvoker endpointInvoker = new HttpEndpointInvoker(endpointManager);
        if (api.getDefinition().failoverEnabled()) {
            return new FailoverInvoker(endpointInvoker, api.getDefinition().getFailover(), api.getId(), endpointManager);
        }
        return endpointInvoker;
    }

    @Override
    public Api api() {
        return api;
    }

    @Override
    public <R> Optional<R> resource(String name, Class<R> type) {
        return Optional.ofNullable(resourceLifecycleManager.getResource(name, type));
    }

    @Override
    public Completable handle(final MutableExecutionContext ctx) {
        ctx.componentProvider(componentProvider);
        if (ctxTemplateVariableProviders != null) {
            ctx.templateVariableProviders(new HashSet<>(ctxTemplateVariableProviders));
        }

        // Prepare attributes and metrics before handling the request.
        prepareExecutionContext(ctx);
        // Published here rather than in prepareExecutionContext so the resolver is only reachable once every attribute
        // its connectors match on (the context path) is in place; the reporter uses it to attribute refused requests.
        ctx.setInternalAttribute(ATTR_INTERNAL_ENTRYPOINT_CONNECTOR_RESOLVER, entrypointConnectorResolver);
        prepareMetrics(ctx);

        return handleRequest(ctx);
    }

    protected void prepareExecutionContext(MutableExecutionContext ctx) {
        prepareCommonAttributes(ctx);
        ctx.setAttribute(ATTR_CONTEXT_PATH, ctx.request().contextPath());
        ctx.setInternalAttribute(InternalContextAttributes.ATTR_INTERNAL_ANALYTICS_CONTEXT, analyticsContext);
        ctx.setInternalAttribute(InternalContextAttributes.ATTR_INTERNAL_TRACING_ENABLED, analyticsContext.isTracingEnabled());
        ctx.setInternalAttribute(InternalContextAttributes.ATTR_INTERNAL_TRACING_VERBOSE_ENABLED, tracingContext.isVerbose());
        ctx.setInternalAttribute(InternalContextAttributes.ATTR_INTERNAL_VALIDATE_SUBSCRIPTION, validateSubscriptionEnabled);
        ctx.logEntries(DEFAULT_EXECUTION_CONTEXT_LOG_ENTRIES);
        List<RuntimeOverlayContribution> contributions = ctx.getInternalAttribute(ATTR_INTERNAL_RUNTIME_OVERLAY_CONTRIBUTIONS);
        if (contributions != null) {
            contributions.forEach(contribution -> contribution.internalAttributes().forEach(ctx::setInternalAttribute));
        }
    }

    /**
     * Reads the active runtime overlays once per request: the contributions kept here are the ones
     * {@link #prepareExecutionContext(MutableExecutionContext)} applies, so an overlay ending in between cannot pair the
     * deployed tracer with the attributes of a session. A request an overlay leaves out gets nothing from it.
     */
    @Override
    public TracingContext tracingContext(final MutableExecutionContext ctx) {
        if (runtimeOverlayContributions == null) {
            return tracingContext;
        }
        var active = runtimeOverlayContributions.activeFor(api.getId());
        if (active.isEmpty()) {
            return tracingContext;
        }
        var contributions = active
            .stream()
            .filter(contribution -> contribution.appliesTo(ctx.request()))
            .toList();
        if (contributions.isEmpty()) {
            return tracingContext;
        }
        var traced = contributions
            .stream()
            .filter(contribution -> contribution.tracingContext() != null)
            .findFirst();
        // Two sessions held at once on the API must not mix: the attributes of the other one (its body capture) would
        // end up in the trace of the session whose tracer traces the request.
        var applied = contributions
            .stream()
            .filter(contribution -> contribution.tracingContext() == null || traced.get() == contribution)
            .toList();
        ctx.setInternalAttribute(ATTR_INTERNAL_RUNTIME_OVERLAY_CONTRIBUTIONS, applied);
        return traced.map(RuntimeOverlayContribution::tracingContext).orElse(tracingContext);
    }

    /**
     * Without it, requests ignore the runtime overlays and keep the deployed tracing context.
     */
    public void setRuntimeOverlayContributions(final RuntimeOverlayContributions runtimeOverlayContributions) {
        this.runtimeOverlayContributions = runtimeOverlayContributions;
    }

    private void prepareMetrics(HttpExecutionContext ctx) {
        final Metrics metrics = ctx.metrics();

        metrics.setApiId(api.getId());
        metrics.setApiName(api.getName());
        metrics.setApiType(api.getDefinition().getType().getLabel());
        metrics.setOrganizationId(api.getOrganizationId());
        metrics.setEnvironmentId(api.getEnvironmentId());
    }

    @Override
    ExecutionFailure noEntrypointFailure() {
        return new ExecutionFailure(HttpStatusCode.NOT_FOUND_404).message(NO_ENTRYPOINT_FAILURE_MESSAGE);
    }

    protected Completable handleRequest(final MutableExecutionContext ctx) {
        // Setup all processors before handling the request (ex: logging).
        return new CompletableReactorChain(startPhaseTracing(ctx, REQUEST))
            .chainWith(executeProcessorChain(ctx, beforeHandleProcessors, REQUEST))
            // Execute organization flow chain.
            .chainWith(organizationFlowChain.execute(ctx, REQUEST))
            // Before Security Chain.
            .chainWith(executeProcessorChain(ctx, beforeSecurityChainProcessors, REQUEST))
            // Execute security chain.
            .chainWith(httpSecurityChain.execute(ctx))
            // Before flows processors.
            .chainWith(executeProcessorChain(ctx, beforeApiExecutionProcessors, REQUEST))
            .chainWith(Completable.fromRunnable(() -> pinApiProductRuntime(ctx)))
            // Resolve entrypoint and prepare request to be handled.
            .chainWith(handleEntrypointRequest(ctx))
            // Execute the internal flow before the publisher's flows, so they see what it did to the request.
            .chainWith(internalFlowChain.execute(ctx, REQUEST))
            // Execute all flows for request phases (product plan and product flows first, then API plan and API flows).
            .chainWith(executeProductFlowChains(ctx, REQUEST))
            .chainWith(apiPlanFlowChain.execute(ctx, REQUEST))
            .chainWith(apiFlowChain.execute(ctx, REQUEST))
            // Run the actions policies registered to be executed right before the endpoint is invoked.
            .chainWith(Completable.defer(() -> endpointRequestActionExecutor.executeAll(ctx, ctx.drainOnEndpointRequestActions())))
            .chainWith(upstream -> endRequestPhaseTracing(upstream, ctx))
            .chainWith(captureEndpointRequestBody(ctx))
            // Invoke the backend.
            .chainWith(invokeBackend(ctx))
            // Start RESPONSE traces
            .chainWith(startPhaseTracing(ctx, RESPONSE))
            .chainWith(captureEndpointResponseBody(ctx))
            // Execute all flows for response phases (product plan and product flows first, then API plan and API flows).
            .chainWith(executeProductFlowChains(ctx, RESPONSE))
            .chainWith(apiPlanFlowChain.execute(ctx, RESPONSE))
            .chainWith(apiFlowChain.execute(ctx, RESPONSE))
            // Execute the internal flow after the publisher's flows, so it sees the response they produced.
            .chainWith(internalFlowChain.execute(ctx, RESPONSE))
            // After flows processors.
            .chainWith(executeProcessorChain(ctx, afterApiExecutionProcessors, RESPONSE))
            .chainWithOnError(error -> processThrowable(ctx, error))
            .chainWith(upstream -> timeout(upstream, ctx))
            // Platform post flows must always be executed (whatever timeout or error).
            .chainWith(
                new CompletableReactorChain(organizationFlowChain.execute(ctx, RESPONSE)).chainWith(upstream -> timeout(upstream, ctx))
            )
            .chainWithOnError(error -> processOrganizationFlowError(ctx, error))
            // Run the actions policies registered to be executed right before the entrypoint sends the response, whichever
            // way the request went. One failing or interrupting turns into the response the client is given; an
            // unexpected error raised before them is left to handleUnexpectedError.
            .chainWith(
                Completable.defer(() ->
                    entrypointResponseActionExecutor.executeAll(ctx, ctx.drainOnEntrypointResponseActions())
                ).onErrorResumeNext(error -> processThrowable(ctx, error))
            )
            // Handle entrypoint response.
            .chainWith(handleEntrypointResponse(ctx))
            // Catch possible unexpected errors before executing after Handle Processors
            .chainWithOnError(t -> handleUnexpectedError(ctx, t))
            .chainWith(executeProcessorChain(ctx, afterHandleProcessors, RESPONSE))
            // Catch all possible unexpected errors
            .chainWithOnError(t -> handleUnexpectedError(ctx, t))
            // Finally, end the response.
            .chainWith(ctx.response().end(ctx))
            // The response has been written, so the request has ended whichever way it ended. A policy that took
            // something it must give back registered for this, because the response phase it would otherwise use
            // is skipped on an interruption. It has to run after the response rather than before it: a response
            // still being written has reported no usage yet, and a policy reconciling against that would settle
            // for nothing and leave the real figure unclaimed.
            .chainWith(new CompletableReactorChain(executeActionsOnTerminate(ctx)).chainWith(upstream -> timeout(upstream, ctx)))
            .doOnSubscribe(disposable -> pendingRequests.incrementAndGet())
            .doOnEvent(throwable -> endPhaseTracing(ctx, RESPONSE, throwable))
            .doOnDispose(() -> endPhaseTracing(ctx, RESPONSE, null))
            .doFinally(() -> {
                releaseApiProductRuntime(ctx);
                LiveSessionBodyCapture.release(ctx);
                pendingRequests.decrementAndGet();
            });
    }

    protected Completable startPhaseTracing(final MutableExecutionContext ctx, final ExecutionPhase executionPhase) {
        if (!isTraced(ctx)) {
            return Completable.complete();
        }
        return Completable.fromRunnable(() -> {
            String phaseSpanAttribute = getExecutionPhaseSpanAttribute(executionPhase);
            if (phaseSpanAttribute != null) {
                Span executionPhaseSpan = ctx
                    .getTracer()
                    .startSpanFrom(InternalRequest.builder().name(executionPhase == REQUEST ? "Request phase" : "Response phase").build());
                ctx.putInternalAttribute(phaseSpanAttribute, executionPhaseSpan);
            }
        }).onErrorComplete();
    }

    /**
     * Read before {@link #invokeBackend(MutableExecutionContext)} starts the endpoint timing, not in the invoker hooks:
     * waiting for the client to upload its body is not the endpoint's time.
     */
    protected Completable captureEndpointRequestBody(final MutableExecutionContext ctx) {
        return Completable.defer(() -> {
            // Checked here too, before any allocation: this step runs for every request, in a session or not.
            if (
                TRUE.equals(ctx.<Boolean>getInternalAttribute(ATTR_INTERNAL_INVOKER_SKIP)) ||
                ctx.getInternalAttribute(ATTR_INTERNAL_LIVE_SESSION_BODY_CAPTURE) == null
            ) {
                return Completable.complete();
            }
            Map<String, Object> bodyAttributes = new LinkedHashMap<>();
            return bodyCapture
                .capture(ctx, REQUEST, bodyAttributes)
                .andThen(
                    Completable.fromRunnable(() -> {
                        if (!bodyAttributes.isEmpty()) {
                            ctx.setInternalAttribute(ATTR_INTERNAL_ENDPOINT_REQUEST_BODY, bodyAttributes);
                        }
                    })
                );
        });
    }

    /**
     * Read once {@link #invokeBackend(MutableExecutionContext)} has completed, not in the invoker hooks: the endpoint time
     * to first byte is recorded when the invocation completes, and reading the whole body before would turn it into the
     * time to the last byte.
     */
    protected Completable captureEndpointResponseBody(final MutableExecutionContext ctx) {
        return Completable.defer(() -> {
            Span responsePhaseSpan = ctx.getInternalAttribute(ATTR_INTERNAL_TRACING_RESPONSE_SPAN);
            // The session is checked here too, before any allocation: regular API tracing also has a Response phase span.
            if (
                responsePhaseSpan == null ||
                TRUE.equals(ctx.<Boolean>getInternalAttribute(ATTR_INTERNAL_INVOKER_SKIP)) ||
                ctx.getInternalAttribute(ATTR_INTERNAL_LIVE_SESSION_BODY_CAPTURE) == null
            ) {
                return Completable.complete();
            }
            Map<String, Object> bodyAttributes = new LinkedHashMap<>();
            return bodyCapture
                .capture(ctx, RESPONSE, bodyAttributes)
                .andThen(
                    Completable.fromRunnable(() -> {
                        if (!bodyAttributes.isEmpty()) {
                            responsePhaseSpan.addEvent(EVENT_ENDPOINT_RESPONSE, bodyAttributes);
                        }
                    })
                );
        });
    }

    protected CompletableSource endRequestPhaseTracing(final Completable upstream, final MutableExecutionContext ctx) {
        if (!isTraced(ctx)) {
            return upstream;
        }
        return upstream
            .doOnEvent(throwable -> endPhaseTracing(ctx, REQUEST, throwable))
            // A request timeout cancels the request phase, which then emits no event, and the request goes on without it.
            .doOnDispose(() -> endPhaseTracing(ctx, REQUEST, null));
    }

    protected void endPhaseTracing(final MutableExecutionContext ctx, final ExecutionPhase executionPhase, final Throwable throwable) {
        try {
            if (isTraced(ctx)) {
                String phaseSpanAttribute = getExecutionPhaseSpanAttribute(executionPhase);
                if (phaseSpanAttribute != null) {
                    Span executionPhaseSpan = ctx.getInternalAttribute(phaseSpanAttribute);
                    if (executionPhaseSpan != null) {
                        if (throwable == null) {
                            ctx.getTracer().end(executionPhaseSpan);
                        } else {
                            ctx.getTracer().endOnError(executionPhaseSpan, throwable);
                        }
                        ctx.removeInternalAttribute(phaseSpanAttribute);
                    }
                }
            }
        } catch (Exception e) {
            ctx.withLogger(log).warn("Unable to end {} tracing phase", executionPhase, e);
        }
    }

    /**
     * Absent means not traced here, whereas {@code AbstractTracingHook} treats it as traced for the V2 reactors:
     * {@link #prepareExecutionContext(MutableExecutionContext)} always sets it, so a subclass overriding it without
     * calling super gets no phase span.
     */
    private static boolean isTraced(final MutableExecutionContext ctx) {
        return Boolean.TRUE.equals(ctx.getInternalAttribute(InternalContextAttributes.ATTR_INTERNAL_TRACING_ENABLED));
    }

    private static String getExecutionPhaseSpanAttribute(final ExecutionPhase executionPhase) {
        switch (executionPhase) {
            case REQUEST -> {
                return ATTR_INTERNAL_TRACING_REQUEST_SPAN;
            }
            case RESPONSE -> {
                return ATTR_INTERNAL_TRACING_RESPONSE_SPAN;
            }
            default -> {
                return null;
            }
        }
    }

    protected Completable executeProcessorChain(
        final MutableExecutionContext ctx,
        final ProcessorChain processorChain,
        final ExecutionPhase phase
    ) {
        return HookHelper.hook(() -> processorChain.execute(ctx, phase), processorChain.getId(), processorChainHooks, ctx, phase);
    }

    protected Completable invokeBackend(final MutableExecutionContext ctx) {
        return invokeBackend0(ctx)
            .doOnSubscribe(disposable -> initEndpointRequestStart(ctx))
            .doFinally(() -> computeEndpointResponseTtfbMetric(ctx));
    }

    protected Completable invokeBackend0(final MutableExecutionContext ctx) {
        return Completable.defer(() -> {
            if (!TRUE.equals(ctx.<Boolean>getInternalAttribute(ATTR_INTERNAL_INVOKER_SKIP))) {
                return getInvoker(ctx)
                    .map(invoker -> {
                        ComponentScope.push(ctx, ComponentType.ENDPOINT, invoker.getId());
                        return HookHelper.hook(
                            () -> invoker.invoke(ctx),
                            invoker.getId(),
                            invokerHooks,
                            ctx,
                            endpointExecutionPhase()
                        ).doFinally(() -> ComponentScope.remove(ctx, ComponentType.ENDPOINT, invoker.getId()));
                    })
                    .orElse(Completable.complete());
            }
            return Completable.complete();
        });
    }

    @Override
    protected void prepareCommonAttributes(MutableExecutionContext ctx) {
        super.prepareCommonAttributes(ctx);
        ctx.setInternalAttribute(InternalContextAttributes.ATTR_INTERNAL_INVOKER, defaultInvoker);
    }

    protected Optional<HttpInvoker> getInvoker(final MutableExecutionContext ctx) {
        final Object invoker = ctx.getInternalAttribute(ATTR_INTERNAL_INVOKER);
        if (invoker instanceof HttpInvoker reactiveInvoker) {
            return Optional.of(reactiveInvoker);
        } else if (invoker instanceof io.gravitee.gateway.api.Invoker legacyInvoker) {
            return Optional.of(new InvokerAdapter(legacyInvoker));
        }
        return Optional.empty();
    }

    @Override
    Completable onTimeout(MutableExecutionContext ctx) {
        return Completable.defer(() -> {
            ComponentScope.push(ctx, ComponentType.SYSTEM, "request-timeout");
            return ctx
                .interruptWith(
                    new ExecutionFailure(HttpStatusCode.GATEWAY_TIMEOUT_504).key(REQUEST_TIMEOUT_KEY).message(REQUEST_TIMEOUT_MESSAGE)
                )
                .onErrorResumeNext(error -> executeProcessorChain(ctx, onErrorProcessors, RESPONSE))
                .doFinally(() -> ComponentScope.remove(ctx, ComponentType.SYSTEM, "request-timeout"));
        });
    }

    /**
     * Process the given throwable by checking the type of interruption and execute the right processor chain accordingly
     *
     * @param ctx the current context
     * @param throwable the source error
     * @return a {@link Completable} that will complete once processor chain has been fully executed or source error rethrown
     */
    protected Completable processThrowable(final MutableExecutionContext ctx, final Throwable throwable) {
        if (InterruptionHelper.isInterruption(throwable)) {
            // In case of any interruption without failure, execute api post processor chain and resume the execution
            return executeProcessorChain(ctx, afterApiExecutionProcessors, RESPONSE);
        } else if (InterruptionHelper.isInterruptionWithFailure(throwable)) {
            // In case of any interruption with execution failure, execute api error processor chain and resume the execution
            return executeProcessorChain(ctx, onErrorProcessors, RESPONSE);
        } else {
            // In case of any error exception, log original exception, execute api error processor chain and resume the execution
            ctx.withLogger(log).error("Unexpected error while handling request", throwable);
            return executeProcessorChain(ctx, onErrorProcessors, RESPONSE);
        }
    }

    protected Completable processOrganizationFlowError(final MutableExecutionContext ctx, final Throwable throwable) {
        if (InterruptionHelper.isInterruptionWithFailure(throwable)) {
            return executeProcessorChain(ctx, onErrorProcessors, RESPONSE);
        } else if (InterruptionHelper.isInterruption(throwable)) {
            return Completable.complete();
        }
        return Completable.error(throwable);
    }

    protected Completable handleUnexpectedError(final ExecutionContext ctx, final Throwable throwable) {
        return Completable.fromRunnable(() -> {
            // Reports the failure and answers it, so the status the reports name is the one actually sent.
            UnexpectedErrorReporter.recordAndAnswer(
                ctx,
                HttpResponseStatus.INTERNAL_SERVER_ERROR.code(),
                HttpResponseStatus.INTERNAL_SERVER_ERROR.reasonPhrase(),
                throwable,
                log
            );
            computeEndpointResponseTtfbMetric(ctx);
        });
    }

    private void initEndpointRequestStart(ExecutionContext ctx) {
        Metrics metrics = ctx.metrics();
        // Common origin every endpoint duration is derived from, here and in the connectors (see
        // computeEndpointResponseTtfbMetric). Monotonic: a wall clock cannot measure a duration.
        metrics.setEndpointRequestStartNs(System.nanoTime());
    }

    /**
     * Records the time to first byte of the endpoint response: this completes as soon as the response head has been
     * received, the body still being streamed afterwards.
     * <p>
     * The same value is used as the endpoint response time, so that a connector which does not report the end of the
     * response body keeps the historical behaviour. Connectors that do stream one — the HTTP proxy connector — overwrite
     * it once the last byte has been received.
     */
    private void computeEndpointResponseTtfbMetric(ExecutionContext ctx) {
        Metrics metrics = ctx.metrics();
        final long startNs = metrics.getEndpointRequestStartNs();
        // A ttfb already recorded means the backend was invoked once and completed; do not measure it twice (this is
        // also called from handleUnexpectedError).
        if (startNs > 0 && metrics.getEndpointResponseTtfbNs() < 0) {
            final long ttfbNs = System.nanoTime() - startNs;
            metrics.setEndpointResponseTtfbNs(ttfbNs);
            metrics.setEndpointResponseTimeNs(ttfbNs);
        }
    }

    @Override
    public List<Acceptor<?>> acceptors() {
        if (acceptors == null) {
            acceptors = new ArrayList<>();

            for (Listener listener : api.getDefinition().getListeners()) {
                if (listener.getType() == ListenerType.HTTP) {
                    acceptors.addAll(prepareHttpAcceptors(listener));
                }
            }
        }

        return acceptors;
    }

    protected List<HttpAcceptor> prepareHttpAcceptors(Listener listener) {
        return ((HttpListener) listener).getPaths()
            .stream()
            .map(path -> {
                if (path.getHost() != null) {
                    return httpAcceptorFactory.create(path.getHost(), path.getPath(), this, listener.getServers());
                } else {
                    return new AccessPointHttpAcceptor(
                        eventManager,
                        httpAcceptorFactory,
                        api.getEnvironmentId(),
                        accessPointManager.getByEnvironmentId(api.getEnvironmentId()),
                        path.getPath(),
                        this,
                        listener.getServers()
                    );
                }
            })
            .toList();
    }

    @Override
    public Lifecycle.State lifecycleState() {
        return lifecycleState;
    }

    @Override
    protected void doStart() throws Exception {
        log.debug("API reactor is now starting, preparing API context...");
        long startTime = System.currentTimeMillis(); // Get the start Time

        // Start resources before
        resourceLifecycleManager.start();
        policyManager.start();

        // Create httpSecurityChain once policy manager has been started.
        httpSecurityChain = createSecurityChain();

        tracingContext.start();
        analyticsContext = createAnalyticsContext();
        if (analyticsContext.isEnabled()) {
            if (analyticsContext.isLoggingEnabled()) {
                invokerHooks.add(new LoggingHook());
            }
        }
        if (tracingContext.isInstrumented()) {
            invokerHooks.add(new InvokerTracingHook("Invoker"));
        }
        addInvokerHooks(invokerHooks);

        endpointManager.start();

        services = apiServicePluginManager
            .getAllFactories()
            .stream()
            .map(apiServiceFactory -> apiServiceFactory.createService(deploymentContext))
            .filter(Objects::nonNull)
            .collect(Collectors.toList());

        Completable.concat(services.stream().map(ApiService::start).collect(Collectors.toList())).blockingAwait();

        lifecycleState = Lifecycle.State.STARTED;

        long endTime = System.currentTimeMillis(); // Get the end Time
        log.debug("API reactor started in {} ms", (endTime - startTime));

        dumpAcceptors();
    }

    private HttpSecurityChain createSecurityChain() {
        HttpSecurityChain chain = new HttpSecurityChain(
            api.getDefinition(),
            policyManager,
            ExecutionPhase.REQUEST,
            apiProductRuntimeRegistry,
            api.getEnvironmentId()
        );
        if (tracingContext != null && tracingContext.isInstrumented()) {
            chain.addHooks(List.of(new TracingHook("Security")));
        }
        return chain;
    }

    /**
     * Runs what policies registered for the end of the request. Each is given its turn whatever happened before
     * it, and one that fails is logged rather than replacing the failure the client is being told about — a
     * reconciliation going wrong must not become the answer.
     */
    protected Completable executeActionsOnTerminate(final MutableExecutionContext ctx) {
        return Completable.defer(() -> {
            var actions = ctx.drainOnTerminateActions();
            if (actions.isEmpty()) {
                return Completable.complete();
            }
            return Flowable.fromIterable(actions.entrySet()).concatMapCompletable(entry ->
                terminateActionExecutor
                    .execute(ctx, entry.getKey(), entry.getValue())
                    .doOnError(throwable ->
                        ctx.withLogger(log).warn("Action on terminate of policy {} failed", entry.getKey().id(), throwable)
                    )
                    .onErrorComplete()
            );
        });
    }

    /**
     * Pins, for the whole request, the runtime of the product of the internal subscription, provided the product lists
     * this API: the one the security chain pinned for the product plan that accepted the request, when it is that
     * product's. The public {@code apiProduct} attribute is never read: a policy can rewrite it.
     */
    private void pinApiProductRuntime(final MutableExecutionContext ctx) {
        if (apiProductRuntimeRegistry == null) {
            return;
        }
        final Subscription subscription = ctx.getInternalAttribute(InternalContextAttributes.ATTR_INTERNAL_SUBSCRIPTION);
        final String apiProductId = subscription != null ? subscription.getApiProductId() : null;
        final ApiProductRuntime pinnedBySecurity = ctx.getInternalAttribute(ApiProductRuntime.ATTR_INTERNAL_API_PRODUCT_RUNTIME);
        if (pinnedBySecurity != null) {
            if (pinnedBySecurity.product().getId().equals(apiProductId)) {
                pinnedBySecurity.extractPathParameters(ctx);
                return;
            }
            releaseApiProductRuntime(ctx);
        }
        if (apiProductId == null) {
            return;
        }
        final ApiProductRuntime runtime = apiProductRuntimeRegistry.acquire(apiProductId, api.getEnvironmentId());
        if (runtime == null) {
            return;
        }
        if (!runtime.servesApi(api.getId())) {
            runtime.release();
            return;
        }
        ctx.setInternalAttribute(ApiProductRuntime.ATTR_INTERNAL_API_PRODUCT_RUNTIME, runtime);
        runtime.extractPathParameters(ctx);
    }

    private void releaseApiProductRuntime(final MutableExecutionContext ctx) {
        if (apiProductRuntimeRegistry == null) {
            return;
        }
        final ApiProductRuntime runtime = ctx.getInternalAttribute(ApiProductRuntime.ATTR_INTERNAL_API_PRODUCT_RUNTIME);
        if (runtime != null) {
            ctx.removeInternalAttribute(ApiProductRuntime.ATTR_INTERNAL_API_PRODUCT_RUNTIME);
            runtime.release();
        }
    }

    private Completable executeProductFlowChains(final MutableExecutionContext ctx, final ExecutionPhase phase) {
        if (apiProductRuntimeRegistry == null) {
            return Completable.complete();
        }
        return Completable.defer(() -> {
            final ApiProductRuntime runtime = ctx.getInternalAttribute(ApiProductRuntime.ATTR_INTERNAL_API_PRODUCT_RUNTIME);
            if (runtime == null) {
                return Completable.complete();
            }
            if (runtime.isStopped()) {
                return ctx.interruptWith(
                    new ExecutionFailure(HttpStatusCode.SERVICE_UNAVAILABLE_503)
                        .key(API_PRODUCT_RUNTIME_STOPPED)
                        .message(
                            "The API Product was redeployed or undeployed while the request was running, and the version serving it has stopped"
                        )
                );
            }
            final var chains = apiProductFlowChains(runtime);
            return ApiProductPlanResourceScope.withProductResourceManager(ctx, componentProvider, runtime.resourceManager(), scopedCtx ->
                chains.execute(scopedCtx, phase)
            );
        });
    }

    /** The chains this reactor runs for a request pinned to the given product runtime. */
    protected ApiProductFlowChains apiProductFlowChains(final ApiProductRuntime runtime) {
        return runtime.flowChains(tracingContext.isInstrumented());
    }

    protected void addInvokerHooks(List<InvokerHook> invokerHooks) {}

    protected AnalyticsContext createAnalyticsContext() {
        LoggingContext loggingContext = Optional.ofNullable(api.getDefinition().getAnalytics())
            .map(analytics -> {
                var context = new LoggingContext(analytics.getLogging());
                context.setOtelLogsEnabled(AnalyticsUtils.isOtelLogsEnabled(analytics));
                context.setMaxSizeLogMessage(loggingMaxSize);
                context.setExcludedResponseTypes(loggingExcludedResponseType);
                context.setLogGuardService(logGuardService);
                return context;
            })
            .orElse(null);
        return new AnalyticsContext(api.getDefinition().getAnalytics(), loggingContext, tracingContext);
    }

    @Override
    protected void doStop() throws Exception {
        this.lifecycleState = Lifecycle.State.STOPPING;

        try {
            Completable.concat(services.stream().map(ApiService::stop).collect(Collectors.toList())).blockingAwait();

            entrypointConnectorResolver.preStop();
            endpointManager.preStop();

            if (!node.lifecycleState().equals(Lifecycle.State.STARTED)) {
                log.debug("Current node is not started, API handler will be stopped immediately");
                // No grace period on this path: whatever is running is cut right away, so the count is read here,
                // before the teardown empties it.
                warnAboutRequestsCutShort(pendingRequests.get());
                stopNow();
            } else {
                log.debug("Current node is started, API handler will wait for pending requests before stopping");
                stopUntil().onErrorComplete().subscribe();
            }
        } catch (Exception e) {
            log.warn("An error occurred when trying to stop the api reactor {}", this);
        }
    }

    @Override
    void stopNow() throws Exception {
        log.debug("API reactor is now stopping, closing context for {} ...", this);

        entrypointConnectorResolver.stop();
        endpointManager.stop();
        policyManager.stop();
        resourceLifecycleManager.stop();
        tracingContext.stop();

        lifecycleState = Lifecycle.State.STOPPED;

        log.debug("API reactor is now stopped: {}", this);
    }

    @Override
    public String toString() {
        return "ApiReactor API id[" + api.getId() + "] name[" + api.getName() + "] version[" + api.getApiVersion() + ']';
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        DefaultApiReactor that = (DefaultApiReactor) o;
        return api.equals(that.api);
    }

    @Override
    public int hashCode() {
        return Objects.hash(api);
    }
}
