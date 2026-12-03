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

import io.gravitee.common.event.EventManager;
import io.gravitee.definition.model.DefinitionVersion;
import io.gravitee.definition.model.v4.ApiType;
import io.gravitee.definition.model.v4.listener.ListenerType;
import io.gravitee.el.TemplateVariableProvider;
import io.gravitee.gateway.core.classloader.DefaultClassLoader;
import io.gravitee.gateway.core.component.ComponentProvider;
import io.gravitee.gateway.core.component.CompositeComponentProvider;
import io.gravitee.gateway.core.component.CustomComponentProvider;
import io.gravitee.gateway.dictionary.DictionaryManager;
import io.gravitee.gateway.env.GatewayConfiguration;
import io.gravitee.gateway.env.RequestTimeoutConfiguration;
import io.gravitee.gateway.handlers.accesspoint.manager.AccessPointManager;
import io.gravitee.gateway.handlers.api.runtimeoverlay.RuntimeOverlayContributions;
import io.gravitee.gateway.opentelemetry.TracingContext;
import io.gravitee.gateway.platform.organization.manager.OrganizationManager;
import io.gravitee.gateway.policy.PolicyConfigurationFactory;
import io.gravitee.gateway.reactive.core.condition.CompositeConditionFilter;
import io.gravitee.gateway.reactive.core.connection.ConnectionDrainManager;
import io.gravitee.gateway.reactive.core.context.DefaultDeploymentContext;
import io.gravitee.gateway.reactive.core.v4.analytics.AnalyticsUtils;
import io.gravitee.gateway.reactive.core.v4.endpoint.DefaultEndpointManager;
import io.gravitee.gateway.reactive.core.v4.endpoint.EndpointManager;
import io.gravitee.gateway.reactive.handlers.api.ApiPolicyManager;
import io.gravitee.gateway.reactive.handlers.api.el.ContentTemplateVariableProvider;
import io.gravitee.gateway.reactive.handlers.api.flow.FlowChainFactory;
import io.gravitee.gateway.reactive.handlers.api.v4.flow.resolver.FlowResolverFactory;
import io.gravitee.gateway.reactive.handlers.api.v4.processor.ApiProcessorChainFactory;
import io.gravitee.gateway.reactive.handlers.api.v4.product.ApiProductRuntimeRegistry;
import io.gravitee.gateway.reactive.platform.organization.policy.OrganizationPolicyChainFactoryManager;
import io.gravitee.gateway.reactive.policy.PolicyFactoryManager;
import io.gravitee.gateway.reactive.policy.PolicyManager;
import io.gravitee.gateway.reactive.reactor.ApiReactor;
import io.gravitee.gateway.reactive.v4.flow.BestMatchFlowSelector;
import io.gravitee.gateway.reactive.v4.flow.selection.ConditionSelectorConditionFilter;
import io.gravitee.gateway.reactive.v4.flow.selection.HttpSelectorConditionFilter;
import io.gravitee.gateway.reactor.Reactable;
import io.gravitee.gateway.reactor.handler.HttpAcceptorFactory;
import io.gravitee.gateway.report.ReporterService;
import io.gravitee.gateway.report.guard.LogGuardService;
import io.gravitee.gateway.resource.ResourceLifecycleManager;
import io.gravitee.node.api.Node;
import io.gravitee.node.api.configuration.Configuration;
import io.gravitee.node.api.opentelemetry.InstrumenterTracerFactory;
import io.gravitee.node.api.opentelemetry.Tracer;
import io.gravitee.node.opentelemetry.OpenTelemetryFactory;
import io.gravitee.node.opentelemetry.configuration.OpenTelemetryConfiguration;
import io.gravitee.plugin.apiservice.ApiServicePluginManager;
import io.gravitee.plugin.core.api.ConfigurablePluginManager;
import io.gravitee.plugin.endpoint.EndpointConnectorPluginManager;
import io.gravitee.plugin.entrypoint.EntrypointConnectorPluginManager;
import io.gravitee.plugin.policy.PolicyClassLoaderFactory;
import io.gravitee.plugin.policy.PolicyPlugin;
import java.util.List;
import org.springframework.beans.BeansException;
import org.springframework.context.ApplicationContext;

/**
 * @author David BRASSELY (david.brassely at graviteesource.com)
 * @author GraviteeSource Team
 */
public class DefaultApiReactorFactory extends AbstractApiReactorFactory<Api> {

    protected final Node node;
    protected final EntrypointConnectorPluginManager entrypointConnectorPluginManager;
    protected final EndpointConnectorPluginManager endpointConnectorPluginManager;
    protected final ApiServicePluginManager apiServicePluginManager;
    protected final OrganizationPolicyChainFactoryManager organizationPolicyChainFactoryManager;
    protected final OrganizationManager organizationManager;
    protected final AccessPointManager accessPointManager;
    protected final EventManager eventManager;
    protected final OpenTelemetryConfiguration openTelemetryConfiguration;
    protected final OpenTelemetryFactory openTelemetryFactory;
    protected final List<InstrumenterTracerFactory> instrumenterTracerFactories;
    protected final ApiProcessorChainFactory apiProcessorChainFactory;
    protected final io.gravitee.gateway.reactive.handlers.api.flow.resolver.FlowResolverFactory flowResolverFactory;
    protected final FlowResolverFactory v4FlowResolverFactory;
    protected final RequestTimeoutConfiguration requestTimeoutConfiguration;
    protected final ReporterService reporterService;
    protected final GatewayConfiguration gatewayConfiguration;
    protected final HttpAcceptorFactory httpAcceptorFactory;
    protected final LogGuardService logGuardService;
    private final ConnectionDrainManager connectionDrainManager;
    private final ApiTracerCreator apiTracerCreator;

    public DefaultApiReactorFactory(
        final ApplicationContext applicationContext,
        final Configuration configuration,
        final Node node,
        final PolicyFactoryManager policyFactoryManager,
        final EntrypointConnectorPluginManager entrypointConnectorPluginManager,
        final EndpointConnectorPluginManager endpointConnectorPluginManager,
        final ApiServicePluginManager apiServicePluginManager,
        final OrganizationPolicyChainFactoryManager organizationPolicyChainFactoryManager,
        final OrganizationManager organizationManager,
        final io.gravitee.gateway.reactive.handlers.api.flow.resolver.FlowResolverFactory flowResolverFactory,
        final RequestTimeoutConfiguration requestTimeoutConfiguration,
        final ReporterService reporterService,
        final AccessPointManager accessPointManager,
        final EventManager eventManager,
        final HttpAcceptorFactory httpAcceptorFactory,
        final OpenTelemetryConfiguration openTelemetryConfiguration,
        final OpenTelemetryFactory openTelemetryFactory,
        final List<InstrumenterTracerFactory> instrumenterTracerFactories,
        final GatewayConfiguration gatewayConfiguration,
        final DictionaryManager dictionaryManager,
        final LogGuardService logGuardService,
        final ConnectionDrainManager connectionDrainManager
    ) {
        super(applicationContext, policyFactoryManager, configuration, dictionaryManager);
        this.node = node;
        this.entrypointConnectorPluginManager = entrypointConnectorPluginManager;
        this.endpointConnectorPluginManager = endpointConnectorPluginManager;
        this.apiServicePluginManager = apiServicePluginManager;
        this.organizationPolicyChainFactoryManager = organizationPolicyChainFactoryManager;
        this.organizationManager = organizationManager;
        this.accessPointManager = accessPointManager;
        this.eventManager = eventManager;
        this.httpAcceptorFactory = httpAcceptorFactory;
        this.openTelemetryConfiguration = openTelemetryConfiguration;
        this.gatewayConfiguration = gatewayConfiguration;
        this.apiProcessorChainFactory = new ApiProcessorChainFactory(configuration, node, reporterService);
        this.flowResolverFactory = flowResolverFactory;
        this.v4FlowResolverFactory = flowResolverFactory();
        this.requestTimeoutConfiguration = requestTimeoutConfiguration;
        this.reporterService = reporterService;
        this.openTelemetryFactory = openTelemetryFactory;
        this.instrumenterTracerFactories = instrumenterTracerFactories;
        this.logGuardService = logGuardService;
        this.connectionDrainManager = connectionDrainManager;
        this.apiTracerCreator = new ApiTracerCreator(node, openTelemetryFactory, instrumenterTracerFactories);
    }

    // FIXME: this constructor is here to keep compatibility with Message Reactor plugin. it will be deleted when Message Reactor has been updated
    public DefaultApiReactorFactory(
        final ApplicationContext applicationContext,
        final Configuration configuration,
        final Node node,
        final PolicyFactoryManager policyFactoryManager,
        final EntrypointConnectorPluginManager entrypointConnectorPluginManager,
        final EndpointConnectorPluginManager endpointConnectorPluginManager,
        final ApiServicePluginManager apiServicePluginManager,
        final OrganizationPolicyChainFactoryManager organizationPolicyChainFactoryManager,
        final OrganizationManager organizationManager,
        final io.gravitee.gateway.reactive.handlers.api.flow.resolver.FlowResolverFactory flowResolverFactory,
        final RequestTimeoutConfiguration requestTimeoutConfiguration,
        final ReporterService reporterService,
        final AccessPointManager accessPointManager,
        final EventManager eventManager,
        final HttpAcceptorFactory httpAcceptorFactory,
        final OpenTelemetryConfiguration openTelemetryConfiguration,
        final OpenTelemetryFactory openTelemetryFactory,
        final List<InstrumenterTracerFactory> instrumenterTracerFactories,
        final GatewayConfiguration gatewayConfiguration,
        final DictionaryManager dictionaryManager,
        final LogGuardService logGuardService
    ) {
        this(
            applicationContext,
            configuration,
            node,
            policyFactoryManager,
            entrypointConnectorPluginManager,
            endpointConnectorPluginManager,
            apiServicePluginManager,
            organizationPolicyChainFactoryManager,
            organizationManager,
            flowResolverFactory,
            requestTimeoutConfiguration,
            reporterService,
            accessPointManager,
            eventManager,
            httpAcceptorFactory,
            openTelemetryConfiguration,
            openTelemetryFactory,
            instrumenterTracerFactories,
            gatewayConfiguration,
            dictionaryManager,
            logGuardService,
            null
        );
    }

    /**
     * The condition selector filter is given apart from the selection filters: outside of BEST_MATCH mode, the flow
     * condition is then not evaluated while resolving the flows but by the FlowChain, right before the flow runs.
     * A subclass overriding this method with the two-argument constructor keeps the historical behaviour, where
     * conditions are evaluated upfront.
     */
    @SuppressWarnings("java:S1845")
    protected FlowResolverFactory flowResolverFactory() {
        return new FlowResolverFactory(
            new CompositeConditionFilter(new HttpSelectorConditionFilter()),
            new ConditionSelectorConditionFilter(),
            new BestMatchFlowSelector()
        );
    }

    @Override
    public boolean support(final Class<? extends Reactable> clazz) {
        return Api.class.isAssignableFrom(clazz);
    }

    @Override
    public boolean canCreate(Api api) {
        return api.getDefinitionVersion() == DefinitionVersion.V4 && isHttpProxy(api);
    }

    static boolean isHttpProxy(final Api api) {
        var definition = api.getDefinition();
        return (
            definition != null &&
            definition.getType() == ApiType.PROXY &&
            definition.getListeners() != null &&
            definition
                .getListeners()
                .stream()
                .anyMatch(listener -> listener.getType() == ListenerType.HTTP)
        );
    }

    @Override
    protected void addExtraComponents(
        CustomComponentProvider customComponentProvider,
        Api reactableApi,
        DefaultDeploymentContext deploymentContext
    ) {
        customComponentProvider.add(Api.class, reactableApi);
        customComponentProvider.add(io.gravitee.definition.model.v4.Api.class, reactableApi.getDefinition());

        final DefaultEndpointManager endpointManager = new DefaultEndpointManager(
            reactableApi.getDefinition(),
            endpointConnectorPluginManager,
            deploymentContext,
            gatewayConfiguration
        );

        customComponentProvider.add(EndpointManager.class, endpointManager);
    }

    @Override
    protected PolicyManager getPolicyManager(
        DefaultClassLoader classLoader,
        Api reactableApi,
        PolicyFactoryManager factoryManager,
        PolicyConfigurationFactory policyConfigurationFactory,
        ConfigurablePluginManager<PolicyPlugin<?>> ppm,
        PolicyClassLoaderFactory policyClassLoaderFactory,
        ComponentProvider componentProvider
    ) {
        return new ApiPolicyManager(
            classLoader,
            reactableApi,
            factoryManager,
            policyConfigurationFactory,
            ppm,
            policyClassLoaderFactory,
            componentProvider
        );
    }

    @Override
    protected ApiReactor<Api> buildApiReactor(
        Api api,
        CompositeComponentProvider componentProvider,
        PolicyManager policyManager,
        DefaultDeploymentContext deploymentContext,
        ResourceLifecycleManager resourceLifecycleManager
    ) {
        final io.gravitee.gateway.reactive.v4.policy.HttpPolicyChainFactory v4PolicyChainFactory = policyChainFactory(api, policyManager);

        // Organization flows only: V4 plan/api flows go through the v4 FlowChainFactory below, so
        // no per-API HttpPolicyChainFactory (and its policy-chain cache) is created here.
        final FlowChainFactory flowChainFactory = new FlowChainFactory(
            organizationPolicyChainFactoryManager,
            organizationManager,
            flowResolverFactory
        );

        final io.gravitee.gateway.reactive.handlers.api.v4.flow.FlowChainFactory v4FlowChainFactory =
            new io.gravitee.gateway.reactive.handlers.api.v4.flow.FlowChainFactory(v4PolicyChainFactory, v4FlowResolverFactory);

        DefaultEndpointManager endpointManager = (DefaultEndpointManager) componentProvider.getComponent(EndpointManager.class);

        final List<TemplateVariableProvider> ctxTemplateVariableProviders = ctxTemplateVariableProviders(api);
        ctxTemplateVariableProviders.add(endpointManager);

        return buildApiReactor(
            api,
            deploymentContext,
            componentProvider,
            ctxTemplateVariableProviders,
            policyManager,
            endpointManager,
            resourceLifecycleManager,
            flowChainFactory,
            v4FlowChainFactory,
            logGuardService
        );
    }

    // FIXME: this buildApiReactor is here to keep compatibility with Message Reactor plugin. it will be deleted when Message Reactor has been updated
    protected ApiReactor<Api> buildApiReactor(
        Api api,
        DefaultDeploymentContext deploymentContext,
        CompositeComponentProvider componentProvider,
        List<TemplateVariableProvider> ctxTemplateVariableProviders,
        PolicyManager policyManager,
        DefaultEndpointManager endpointManager,
        ResourceLifecycleManager resourceLifecycleManager,
        FlowChainFactory flowChainFactory,
        io.gravitee.gateway.reactive.handlers.api.v4.flow.FlowChainFactory v4FlowChainFactory,
        LogGuardService logGuardService
    ) {
        return buildApiReactor(
            api,
            deploymentContext,
            componentProvider,
            ctxTemplateVariableProviders,
            policyManager,
            endpointManager,
            resourceLifecycleManager,
            flowChainFactory,
            v4FlowChainFactory,
            logGuardService,
            connectionDrainManager
        );
    }

    protected ApiReactor<Api> buildApiReactor(
        Api api,
        DefaultDeploymentContext deploymentContext,
        CompositeComponentProvider componentProvider,
        List<TemplateVariableProvider> ctxTemplateVariableProviders,
        PolicyManager policyManager,
        DefaultEndpointManager endpointManager,
        ResourceLifecycleManager resourceLifecycleManager,
        FlowChainFactory flowChainFactory,
        io.gravitee.gateway.reactive.handlers.api.v4.flow.FlowChainFactory v4FlowChainFactory,
        LogGuardService logGuardService,
        ConnectionDrainManager connectionDrainManager
    ) {
        ApiProductRuntimeRegistry apiProductRuntimeRegistry = null;
        try {
            apiProductRuntimeRegistry = applicationContext.getBean(ApiProductRuntimeRegistry.class);
        } catch (BeansException e) {
            // API Product support may not be loaded
        }

        DefaultApiReactor reactor = new DefaultApiReactor(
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
            isInstrumentedWithoutTracing(api) ? TracingContext.instrumented() : createTracingContext(api, ApiTracerCreator.V4_API_TYPE),
            logGuardService,
            apiProductRuntimeRegistry
        );
        reactor.setRuntimeOverlayContributions(runtimeOverlayContributions());
        return reactor;
    }

    private RuntimeOverlayContributions runtimeOverlayContributions() {
        try {
            return applicationContext.getBean(RuntimeOverlayContributions.class);
        } catch (BeansException e) {
            // Runtime overlays may not be loaded: requests then keep the deployed tracing context
            return null;
        }
    }

    protected TracingContext createTracingContext(final Api api, final String apiType) {
        return createTracingContext(api, apiType, ApiTracerCreator.APIM_MODULE);
    }

    /**
     * Module-aware variant for subclasses that reactor on top of this factory and emit telemetry under
     * a different {@code gravitee.module} value (e.g. {@code aim} for the LLM proxy reactor). Kept
     * separate from the 2-arg overload so existing call sites stay untouched while subclasses opt into
     * the override without having to duplicate the tracer / redaction wiring (the redaction mapper is
     * package-private and shouldn't be reached out to from subclasses in other modules).
     */
    protected TracingContext createTracingContext(final Api api, final String apiType, final String module) {
        boolean tracingEnabled = isApiTracingEnabled(api);
        if (tracingEnabled) {
            Tracer tracer = apiTracerCreator.create(api, apiType, module, TracingRedactionMapper.toRedactionConfig(api));
            return new TracingContext(tracer, true, isApiTracingVerboseEnabled(api));
        }
        return TracingContext.noop();
    }

    protected boolean isApiTracingEnabled(final Api api) {
        return AnalyticsUtils.isTracingEnabled(
            openTelemetryConfiguration,
            api.getDefinition() != null ? api.getDefinition().getAnalytics() : null
        );
    }

    /**
     * An API deployed without tracing gets its tracing hooks wired anyway when a live session can trace it.
     */
    private boolean isInstrumentedWithoutTracing(final Api api) {
        return ApiTracerCreator.supportsLiveSessions(api, openTelemetryConfiguration) && !isApiTracingEnabled(api);
    }

    protected boolean isApiTracingVerboseEnabled(final Api api) {
        return AnalyticsUtils.isTracingVerbose(
            openTelemetryConfiguration,
            api.getDefinition() != null ? api.getDefinition().getAnalytics() : null
        );
    }

    protected io.gravitee.gateway.reactive.v4.policy.HttpPolicyChainFactory policyChainFactory(Api api, PolicyManager policyManager) {
        return new io.gravitee.gateway.reactive.v4.policy.HttpPolicyChainFactory(
            api.getId(),
            policyManager,
            isApiTracingEnabled(api) || ApiTracerCreator.supportsLiveSessions(api, openTelemetryConfiguration)
        );
    }

    private List<TemplateVariableProvider> ctxTemplateVariableProviders(Api api) {
        final List<TemplateVariableProvider> requestTemplateVariableProviders = commonTemplateVariableProviders(api);
        if (api.getDefinition().getType() == ApiType.PROXY) {
            requestTemplateVariableProviders.add(new ContentTemplateVariableProvider());
        }

        return requestTemplateVariableProviders;
    }
}
