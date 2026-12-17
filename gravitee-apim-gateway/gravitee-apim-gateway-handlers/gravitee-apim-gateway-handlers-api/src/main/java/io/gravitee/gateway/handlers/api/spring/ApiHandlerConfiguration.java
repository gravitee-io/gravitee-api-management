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
package io.gravitee.gateway.handlers.api.spring;

import io.gravitee.common.event.EventManager;
import io.gravitee.common.http.GraviteeHttpHeader;
import io.gravitee.common.util.DataEncryptor;
import io.gravitee.gateway.core.classloader.DefaultClassLoader;
import io.gravitee.gateway.core.component.ComponentProvider;
import io.gravitee.gateway.core.component.spring.SpringComponentProvider;
import io.gravitee.gateway.core.condition.ExpressionLanguageStringConditionEvaluator;
import io.gravitee.gateway.dictionary.DictionaryManager;
import io.gravitee.gateway.env.GatewayConfiguration;
import io.gravitee.gateway.env.RequestTimeoutConfiguration;
import io.gravitee.gateway.flow.BestMatchFlowSelector;
import io.gravitee.gateway.handlers.accesspoint.manager.AccessPointManager;
import io.gravitee.gateway.handlers.api.ApiReactorHandlerFactory;
import io.gravitee.gateway.handlers.api.definition.Api;
import io.gravitee.gateway.handlers.api.manager.ApiManager;
import io.gravitee.gateway.handlers.api.manager.endpoint.ApiManagementEndpoint;
import io.gravitee.gateway.handlers.api.manager.endpoint.ApisManagementEndpoint;
import io.gravitee.gateway.handlers.api.manager.endpoint.NodeApisEndpointInitializer;
import io.gravitee.gateway.handlers.api.manager.impl.ApiManagerImpl;
import io.gravitee.gateway.handlers.api.registry.ApiProductRegistry;
import io.gravitee.gateway.handlers.api.services.ApiKeyCacheService;
import io.gravitee.gateway.handlers.api.services.SubscriptionCacheService;
import io.gravitee.gateway.platform.organization.manager.OrganizationManager;
import io.gravitee.gateway.policy.PolicyChainProviderLoader;
import io.gravitee.gateway.policy.PolicyPluginFactory;
import io.gravitee.gateway.policy.impl.PolicyFactoryCreatorImpl;
import io.gravitee.gateway.policy.impl.PolicyPluginFactoryImpl;
import io.gravitee.gateway.reactive.core.condition.CompositeConditionFilter;
import io.gravitee.gateway.reactive.core.condition.ExpressionLanguageConditionFilter;
import io.gravitee.gateway.reactive.core.connection.ConnectionDrainManager;
import io.gravitee.gateway.reactive.core.tracing.LiveSessionBodySender;
import io.gravitee.gateway.reactive.flow.condition.evaluation.HttpMethodConditionFilter;
import io.gravitee.gateway.reactive.flow.condition.evaluation.PathBasedConditionFilter;
import io.gravitee.gateway.reactive.handlers.api.processor.ApiProcessorChainFactory;
import io.gravitee.gateway.reactive.handlers.api.v4.DefaultApiReactorFactory;
import io.gravitee.gateway.reactive.handlers.api.v4.LiveSessionBodySenderFactory;
import io.gravitee.gateway.reactive.handlers.api.v4.TcpApiReactorFactory;
import io.gravitee.gateway.reactive.handlers.api.v4.TracingRuntimeOverlayContributor;
import io.gravitee.gateway.reactive.platform.organization.policy.OrganizationPolicyChainFactoryManager;
import io.gravitee.gateway.reactive.policy.HttpPolicyFactory;
import io.gravitee.gateway.reactive.policy.PolicyFactory;
import io.gravitee.gateway.reactive.policy.PolicyFactoryManager;
import io.gravitee.gateway.reactive.reactor.v4.reactor.ReactorFactory;
import io.gravitee.gateway.reactor.handler.HttpAcceptorFactory;
import io.gravitee.gateway.reactor.handler.context.ApiTemplateVariableProviderFactory;
import io.gravitee.gateway.report.ReporterService;
import io.gravitee.gateway.report.guard.LogGuardService;
import io.gravitee.gateway.security.core.SubscriptionTrustStoreLoaderManager;
import io.gravitee.node.api.Node;
import io.gravitee.node.api.license.LicenseManager;
import io.gravitee.node.api.opentelemetry.InstrumenterTracerFactory;
import io.gravitee.node.api.server.ServerManager;
import io.gravitee.node.opentelemetry.OpenTelemetryFactory;
import io.gravitee.node.opentelemetry.configuration.OpenTelemetryConfiguration;
import io.gravitee.plugin.apiservice.ApiServicePluginManager;
import io.gravitee.plugin.endpoint.EndpointConnectorPluginManager;
import io.gravitee.plugin.entrypoint.EntrypointConnectorPluginManager;
import java.util.List;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

/**
 * @author David BRASSELY (david.brassely at graviteesource.com)
 * @author GraviteeSource Team
 */
@Configuration
public class ApiHandlerConfiguration {

    @Autowired
    private ApplicationContext applicationContext;

    @Autowired
    private Node node;

    @Autowired
    private io.gravitee.node.api.configuration.Configuration configuration;

    @Bean
    public ApiManager apiManager(
        EventManager eventManager,
        GatewayConfiguration gatewayConfiguration,
        LicenseManager licenseManager,
        DataEncryptor dataEncryptor,
        @Autowired(required = false) ApiProductRegistry apiProductRegistry
    ) {
        return new ApiManagerImpl(eventManager, gatewayConfiguration, licenseManager, dataEncryptor, apiProductRegistry);
    }

    @Bean
    public DefaultClassLoader classLoader() {
        return new DefaultClassLoader(this.getClass().getClassLoader());
    }

    @Bean
    public ApisManagementEndpoint apisManagementEndpoint() {
        return new ApisManagementEndpoint();
    }

    @Bean
    public ApiManagementEndpoint apiManagementEndpoint() {
        return new ApiManagementEndpoint();
    }

    @Bean
    public NodeApisEndpointInitializer nodeApisEndpointInitializer() {
        return new NodeApisEndpointInitializer();
    }

    @Bean
    public PolicyPluginFactory policyPluginFactory() {
        return new PolicyPluginFactoryImpl();
    }

    @Bean
    public io.gravitee.gateway.policy.PolicyFactoryCreator v3PolicyFactoryCreator(
        final PolicyPluginFactory policyPluginFactory,
        final OpenTelemetryConfiguration openTelemetryConfiguration
    ) {
        return new PolicyFactoryCreatorImpl(
            policyPluginFactory,
            new ExpressionLanguageStringConditionEvaluator(),
            openTelemetryConfiguration.isTracesEnabled()
        );
    }

    @Bean
    public PolicyFactory policyFactory(
        final PolicyPluginFactory policyPluginFactory,
        final RequestTimeoutConfiguration requestTimeoutConfiguration
    ) {
        return new HttpPolicyFactory(
            configuration,
            policyPluginFactory,
            new ExpressionLanguageConditionFilter<>(),
            requestTimeoutConfiguration.getPolicyTimeoutMs()
        );
    }

    @Bean
    public ComponentProvider componentProvider() {
        return new SpringComponentProvider(applicationContext);
    }

    @Bean
    public DataEncryptor apiPropertiesEncryptor(Environment environment) {
        return new DataEncryptor(environment, "api.properties.encryption.secret", "vvLJ4Q8Khvv9tm2tIPdkGEdmgKUruAL6");
    }

    @Bean
    public ApiTemplateVariableProviderFactory apiTemplateVariableProviderFactory() {
        return new ApiTemplateVariableProviderFactory(applicationContext);
    }

    @Bean
    public ApiProcessorChainFactory apiProcessorChainFactory() {
        return new ApiProcessorChainFactory(configuration, node);
    }

    @Bean
    public io.gravitee.gateway.reactive.handlers.api.flow.resolver.FlowResolverFactory flowResolverFactory() {
        return new io.gravitee.gateway.reactive.handlers.api.flow.resolver.FlowResolverFactory(
            new CompositeConditionFilter(
                new HttpMethodConditionFilter(),
                new PathBasedConditionFilter(),
                new ExpressionLanguageConditionFilter<>()
            ),
            new BestMatchFlowSelector()
        );
    }

    @Bean
    public ReactorFactory<Api> apiReactorFactory(
        io.gravitee.gateway.policy.PolicyFactoryCreator v3PolicyFactoryCreator,
        PolicyFactoryManager policyFactoryManager,
        OrganizationPolicyChainFactoryManager organizationPolicyChainFactoryManager,
        OrganizationManager organizationManager,
        PolicyChainProviderLoader policyChainProviderLoader,
        ApiProcessorChainFactory apiProcessorChainFactory,
        io.gravitee.gateway.reactive.handlers.api.flow.resolver.FlowResolverFactory flowResolverFactory,
        RequestTimeoutConfiguration requestTimeoutConfiguration,
        AccessPointManager accessPointManager,
        EventManager eventManager,
        HttpAcceptorFactory httpAcceptorFactory,
        OpenTelemetryConfiguration openTelemetryConfiguration,
        OpenTelemetryFactory openTelemetryFactory,
        @Autowired(required = false) List<InstrumenterTracerFactory> instrumenterTracerFactories,
        DictionaryManager dictionaryManager,
        LogGuardService logGuardService
    ) {
        return new ApiReactorHandlerFactory(
            applicationContext,
            configuration,
            node,
            v3PolicyFactoryCreator,
            policyFactoryManager,
            organizationPolicyChainFactoryManager,
            organizationManager,
            policyChainProviderLoader,
            apiProcessorChainFactory,
            flowResolverFactory,
            requestTimeoutConfiguration,
            accessPointManager,
            eventManager,
            httpAcceptorFactory,
            openTelemetryConfiguration,
            openTelemetryFactory,
            instrumenterTracerFactories,
            dictionaryManager,
            logGuardService
        );
    }

    @Bean
    public ApiKeyCacheService apiKeyService(ApiProductRegistry apiProductRegistry) {
        return new ApiKeyCacheService(apiProductRegistry);
    }

    @Bean
    public SubscriptionTrustStoreLoaderManager subscriptionTrustStoreLoaderManager(ServerManager serverManager) {
        return new SubscriptionTrustStoreLoaderManager(serverManager);
    }

    @Bean
    public SubscriptionCacheService subscriptionService(
        ApiKeyCacheService apiKeyService,
        SubscriptionTrustStoreLoaderManager subscriptionTrustStoreLoaderManager,
        ApiManager apiManager,
        ApiProductRegistry apiProductRegistry
    ) {
        return new SubscriptionCacheService(apiKeyService, subscriptionTrustStoreLoaderManager, apiManager, apiProductRegistry);
    }

    @Bean
    public io.gravitee.gateway.reactive.handlers.api.v4.processor.ApiProcessorChainFactory v4ApiProcessorChainFactory(
        final ReporterService reporterService
    ) {
        return new io.gravitee.gateway.reactive.handlers.api.v4.processor.ApiProcessorChainFactory(configuration, node, reporterService);
    }

    @Bean
    public PolicyFactoryManager policyFactoryManager(Set<PolicyFactory> policyFactories) {
        return new PolicyFactoryManager(policyFactories);
    }

    @Bean
    public ReactorFactory<io.gravitee.gateway.reactive.handlers.api.v4.Api> defaultApiReactorFactory(
        PolicyFactoryManager policyFactoryManager,
        EntrypointConnectorPluginManager entrypointConnectorPluginManager,
        EndpointConnectorPluginManager endpointConnectorPluginManager,
        ApiServicePluginManager apiServicePluginManager,
        OrganizationPolicyChainFactoryManager organizationPolicyChainFactoryManager,
        OrganizationManager organizationManager,
        io.gravitee.gateway.reactive.handlers.api.flow.resolver.FlowResolverFactory flowResolverFactory,
        RequestTimeoutConfiguration requestTimeoutConfiguration,
        ReporterService reporterService,
        AccessPointManager accessPointManager,
        EventManager eventManager,
        HttpAcceptorFactory httpAcceptorFactory,
        OpenTelemetryConfiguration openTelemetryConfiguration,
        OpenTelemetryFactory openTelemetryFactory,
        @Autowired(required = false) List<InstrumenterTracerFactory> instrumenterTracerFactories,
        GatewayConfiguration gatewayConfiguration,
        DictionaryManager dictionaryManager,
        LogGuardService logGuardService,
        ConnectionDrainManager connectionDrainManager
    ) {
        return new DefaultApiReactorFactory(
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
            connectionDrainManager
        );
    }

    /**
     * {@code null} when the gateway has no logs endpoint.
     */
    @Bean(destroyMethod = "stop")
    public @Nullable LiveSessionBodySender liveSessionBodySender(
        Environment environment,
        OpenTelemetryConfiguration openTelemetryConfiguration,
        OpenTelemetryFactory openTelemetryFactory
    ) {
        return LiveSessionBodySenderFactory.create(environment, openTelemetryConfiguration, openTelemetryFactory);
    }

    @Bean
    public TracingRuntimeOverlayContributor tracingRuntimeOverlayContributor(
        OpenTelemetryConfiguration openTelemetryConfiguration,
        OpenTelemetryFactory openTelemetryFactory,
        @Autowired(required = false) List<InstrumenterTracerFactory> instrumenterTracerFactories,
        Environment environment,
        LogGuardService logGuardService,
        @Nullable LiveSessionBodySender liveSessionBodySender
    ) {
        return new TracingRuntimeOverlayContributor(
            node,
            openTelemetryFactory,
            instrumenterTracerFactories,
            openTelemetryConfiguration,
            environment.getProperty("policy.api-key.header", GraviteeHttpHeader.X_GRAVITEE_API_KEY),
            environment.getProperty("policy.api-key.param", "api-key"),
            environment.getProperty(ApiReactorHandlerFactory.REPORTERS_LOGGING_EXCLUDED_RESPONSE_TYPES_PROPERTY),
            liveSessionBodySender,
            logGuardService::isLogGuardActive
        );
    }

    @Bean
    ReactorFactory<io.gravitee.gateway.reactive.handlers.api.v4.Api> tcpApiReactorFactory(
        EntrypointConnectorPluginManager entrypointConnectorPluginManager,
        EndpointConnectorPluginManager endpointConnectorPluginManager,
        RequestTimeoutConfiguration requestTimeoutConfiguration,
        OpenTelemetryConfiguration openTelemetryConfiguration,
        OpenTelemetryFactory openTelemetryFactory,
        @Autowired(required = false) List<InstrumenterTracerFactory> instrumenterTracerFactories,
        GatewayConfiguration gatewayConfiguration
    ) {
        return new TcpApiReactorFactory(
            configuration,
            node,
            entrypointConnectorPluginManager,
            endpointConnectorPluginManager,
            requestTimeoutConfiguration,
            openTelemetryConfiguration,
            openTelemetryFactory,
            instrumenterTracerFactories,
            gatewayConfiguration
        );
    }
}
