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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.InstanceOfAssertFactories.LIST;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.gravitee.common.event.EventManager;
import io.gravitee.definition.model.DefinitionVersion;
import io.gravitee.definition.model.v4.ApiType;
import io.gravitee.definition.model.v4.analytics.Analytics;
import io.gravitee.definition.model.v4.analytics.tracing.MaskingType;
import io.gravitee.definition.model.v4.analytics.tracing.Tracing;
import io.gravitee.definition.model.v4.analytics.tracing.TracingMaskingStrategy;
import io.gravitee.definition.model.v4.analytics.tracing.TracingRedactionConfig;
import io.gravitee.definition.model.v4.analytics.tracing.TracingRedactionRule;
import io.gravitee.definition.model.v4.listener.http.HttpListener;
import io.gravitee.definition.model.v4.listener.subscription.SubscriptionListener;
import io.gravitee.definition.model.v4.listener.tcp.TcpListener;
import io.gravitee.el.TemplateVariableProvider;
import io.gravitee.el.TemplateVariableProviderFactory;
import io.gravitee.el.TemplateVariableScope;
import io.gravitee.gateway.core.component.ComponentProvider;
import io.gravitee.gateway.core.component.CompositeComponentProvider;
import io.gravitee.gateway.dictionary.DictionaryManager;
import io.gravitee.gateway.dictionary.EnvironmentDictionaryTemplateVariableProvider;
import io.gravitee.gateway.env.GatewayConfiguration;
import io.gravitee.gateway.env.RequestTimeoutConfiguration;
import io.gravitee.gateway.handlers.accesspoint.manager.AccessPointManager;
import io.gravitee.gateway.handlers.api.runtimeoverlay.DefaultRuntimeOverlayRegistry;
import io.gravitee.gateway.handlers.api.runtimeoverlay.RuntimeOverlayContributions;
import io.gravitee.gateway.platform.organization.manager.OrganizationManager;
import io.gravitee.gateway.policy.impl.PolicyLoader;
import io.gravitee.gateway.reactive.core.connection.ConnectionDrainManager;
import io.gravitee.gateway.reactive.core.connection.DefaultConnectionDrainManager;
import io.gravitee.gateway.reactive.core.v4.endpoint.EndpointManager;
import io.gravitee.gateway.reactive.handlers.api.ApiPolicyManager;
import io.gravitee.gateway.reactive.handlers.api.el.ApiTemplateVariableProvider;
import io.gravitee.gateway.reactive.platform.organization.policy.OrganizationPolicyChainFactoryManager;
import io.gravitee.gateway.reactive.policy.PolicyFactory;
import io.gravitee.gateway.reactive.policy.PolicyFactoryManager;
import io.gravitee.gateway.reactive.policy.PolicyManager;
import io.gravitee.gateway.reactive.policy.tracing.TracingPolicyHook;
import io.gravitee.gateway.reactor.ReactableApi;
import io.gravitee.gateway.reactor.handler.HttpAcceptorFactory;
import io.gravitee.gateway.reactor.handler.ReactorHandler;
import io.gravitee.gateway.reactor.handler.context.ApiTemplateVariableProviderFactory;
import io.gravitee.gateway.report.ReporterService;
import io.gravitee.gateway.report.guard.LogGuardService;
import io.gravitee.gateway.resource.internal.v4.DefaultResourceManager;
import io.gravitee.node.api.Node;
import io.gravitee.node.api.configuration.Configuration;
import io.gravitee.node.api.opentelemetry.Tracer;
import io.gravitee.node.api.opentelemetry.redaction.FullMaskingStrategy;
import io.gravitee.node.api.opentelemetry.redaction.RedactionConfig;
import io.gravitee.node.container.spring.SpringEnvironmentConfiguration;
import io.gravitee.node.opentelemetry.OpenTelemetryFactory;
import io.gravitee.node.opentelemetry.configuration.OpenTelemetryConfiguration;
import io.gravitee.plugin.apiservice.ApiServicePluginManager;
import io.gravitee.plugin.core.api.ConfigurablePluginManager;
import io.gravitee.plugin.endpoint.EndpointConnectorPluginManager;
import io.gravitee.plugin.entrypoint.EntrypointConnectorPluginManager;
import io.gravitee.plugin.policy.PolicyPlugin;
import io.gravitee.plugin.resource.ResourcePlugin;
import io.gravitee.resource.api.ResourceManager;
import java.time.Clock;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.ResolvableType;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * @author David BRASSELY (david.brassely at graviteesource.com)
 * @author GraviteeSource Team
 */
@ExtendWith(MockitoExtension.class)
class DefaultApiReactorFactoryTest {

    @Mock
    ConfigurableApplicationContext applicationContext;

    @Mock
    ConfigurableListableBeanFactory applicationContextListable;

    Configuration configuration = new SpringEnvironmentConfiguration(new StandardEnvironment());

    @Mock
    Node node;

    @Mock
    PolicyFactoryManager policyFactoryManager;

    @Mock
    PolicyFactory policyFactory;

    @Mock
    EntrypointConnectorPluginManager entrypointConnectorPluginManager;

    @Mock
    EndpointConnectorPluginManager endpointConnectorPluginManager;

    @Mock
    OrganizationPolicyChainFactoryManager organizationPolicyChainFactoryManager;

    @Mock
    OrganizationManager organizationManager;

    @Mock
    io.gravitee.gateway.reactive.handlers.api.flow.resolver.FlowResolverFactory flowResolverFactory;

    @Mock
    RequestTimeoutConfiguration requestTimeoutConfiguration;

    @Mock
    ReporterService reporterService;

    @Mock
    private AccessPointManager accessPointManager;

    @Mock
    private DictionaryManager dictionaryManager;

    @Mock
    private EventManager eventManager;

    private DefaultApiReactorFactory cut;

    @Mock
    private io.gravitee.definition.model.v4.Api definition;

    @Mock
    private ApiServicePluginManager apiServicePluginManager;

    @Mock
    OpenTelemetryConfiguration openTelemetryConfiguration;

    @Mock
    private OpenTelemetryFactory openTelemetryFactory;

    @Mock
    private GatewayConfiguration gatewayConfiguration;

    @Mock
    private LogGuardService logGuardService;

    private ConnectionDrainManager connectionDrainManager;

    @BeforeEach
    void init() {
        connectionDrainManager = new DefaultConnectionDrainManager();
        lenient().when(applicationContext.getBeanFactory()).thenReturn(applicationContextListable);
        lenient().when(policyFactoryManager.get(any())).thenReturn(policyFactory);
        cut = new DefaultApiReactorFactory(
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
            new HttpAcceptorFactory(false),
            openTelemetryConfiguration,
            openTelemetryFactory,
            List.of(),
            gatewayConfiguration,
            dictionaryManager,
            logGuardService,
            connectionDrainManager
        );
    }

    @Nested
    class CanCreate {

        @BeforeEach
        void setUp() {
            lenient().when(definition.getType()).thenReturn(ApiType.PROXY);
        }

        @Test
        void should_create_api_with_http_listener() {
            when(definition.getListeners()).thenReturn(Collections.singletonList(new HttpListener()));

            boolean create = cut.canCreate(anApi());
            assertTrue(create);
        }

        @Test
        void should_not_create_api_with_subscription_listener() {
            when(definition.getListeners()).thenReturn(Collections.singletonList(new SubscriptionListener()));

            boolean create = cut.canCreate(anApi());
            assertFalse(create);
        }

        @Test
        void should_not_create_api_with_definition_v2() {
            boolean create = cut.canCreate(anApiV2());
            assertFalse(create);
        }

        @Test
        void should_not_create_api_if_disabled() {
            ReactorHandler handler = cut.create(aDisabledApi());
            assertNull(handler);
        }

        @Test
        void should_not_create_api_with_no_listener() {
            when(definition.getListeners()).thenReturn(Collections.emptyList());

            boolean create = cut.canCreate(anApi());
            assertFalse(create);
        }

        @Test
        void should_not_create_api_with_no_http_or_subscription_listener() {
            when(definition.getListeners()).thenReturn(Collections.singletonList(new TcpListener()));

            boolean create = cut.canCreate(anApi());
            assertFalse(create);
        }
    }

    @Nested
    class Create {

        ComponentProvider globalComponentProvider;
        ConfigurablePluginManager<?> resourcePluginManager;
        ConfigurablePluginManager<?> policyPluginManager;
        List<TemplateVariableProvider> registeredApiTemplateVariableProvider;

        @BeforeEach
        void setUp() {
            globalComponentProvider = registerGlobalComponentProvider();
            resourcePluginManager = registerResourcePluginManager();
            policyPluginManager = registerPolicyPluginManager();
            registeredApiTemplateVariableProvider = registerApiTemplateVariableProvider(List.of(mock(TemplateVariableProvider.class)));
        }

        @Test
        void should_create_api_reactor_with_default_configuration() {
            var api = anApi();
            var reactor = cut.create(api);

            assertThat(reactor).extracting("node").isSameAs(node);
            assertThat(reactor).extracting("tracingContext").extracting("enabled", "verbose").containsOnly(false, false);
            assertThat(reactor).extracting("pendingRequestsTimeout").isEqualTo(10_000L);
            assertThat(reactor).extracting("loggingExcludedResponseType").isNull();
            assertThat(reactor).extracting("loggingMaxSize").isNull();
        }

        @Test
        void should_give_the_runtime_overlay_contributions_to_the_api_reactor() {
            var registry = new DefaultRuntimeOverlayRegistry(Clock.systemUTC(), List.of(), apiId -> null);
            lenient().when(applicationContext.getBean(RuntimeOverlayContributions.class)).thenReturn(registry);

            var reactor = cut.create(anApi());

            assertThat(reactor).extracting("runtimeOverlayContributions").isSameAs(registry);
        }

        @Test
        void should_create_api_reactor_with_a_ComponentProvider_initialized() {
            var api = anApi();
            var reactor = cut.create(api);

            assertThat(reactor).isInstanceOf(DefaultApiReactor.class);
            var componentProvider = ((DefaultApiReactor) reactor).getComponentProvider();

            assertThat(componentProvider)
                .isInstanceOf(CompositeComponentProvider.class)
                .extracting("componentProviders")
                .asInstanceOf(LIST)
                .contains(globalComponentProvider);

            assertThat(componentProvider.getComponent(Api.class)).isSameAs(api);
            assertThat(componentProvider.getComponent(ReactableApi.class)).isSameAs(api);
            assertThat(componentProvider.getComponent(io.gravitee.definition.model.v4.Api.class)).isSameAs(definition);
            assertThat(componentProvider.getComponent(ResourceManager.class)).isNotNull();
            assertThat(componentProvider.getComponent(EndpointManager.class)).isNotNull();
        }

        @Test
        void should_create_api_reactor_with_ResourceManager() {
            var api = anApi();
            var reactor = cut.create(api);

            assertThat(reactor)
                .extracting("resourceLifecycleManager")
                .isInstanceOf(DefaultResourceManager.class)
                .extracting("resourcePluginManager")
                .isSameAs(resourcePluginManager);
        }

        @Test
        void should_create_api_reactor_with_PolicyManager() {
            var api = anApi();
            var reactor = cut.create(api);

            assertThat(reactor)
                .extracting("policyManager")
                .isInstanceOf(ApiPolicyManager.class)
                .extracting("policyLoader")
                .isInstanceOf(PolicyLoader.class)
                .extracting("policyPluginManager")
                .isSameAs(policyPluginManager);
        }

        @Test
        void should_create_api_reactor_with_TemplateVariableProviders() {
            when(dictionaryManager.createTemplateVariableProvider(any())).thenReturn(
                mock(EnvironmentDictionaryTemplateVariableProvider.class)
            );
            var api = anApi();
            var reactor = cut.create(api);

            assertThat(reactor).isInstanceOf(DefaultApiReactor.class);
            var templateVariableProviders = ((DefaultApiReactor) reactor).getCtxTemplateVariableProviders();

            assertThat(templateVariableProviders)
                .hasSize(3 + registeredApiTemplateVariableProvider.size())
                .satisfies(list -> {
                    assertThat(
                        list
                            .stream()
                            .filter(p -> p instanceof ApiTemplateVariableProvider)
                            .findFirst()
                    ).isPresent();
                    assertThat(
                        list
                            .stream()
                            .filter(p -> p instanceof EnvironmentDictionaryTemplateVariableProvider)
                            .findFirst()
                    ).isPresent();
                    assertThat(
                        list
                            .stream()
                            .filter(p -> registeredApiTemplateVariableProvider.contains(p))
                            .findFirst()
                    ).isPresent();
                    assertThat(
                        list
                            .stream()
                            .filter(p -> p instanceof EndpointManager)
                            .findFirst()
                    ).isPresent();
                });
        }

        @Test
        void should_create_api_reactor_with_an_instrumented_tracing_context_when_an_untraced_http_proxy_api_can_be_traced() {
            // Given
            givenDefinition(ApiType.PROXY, false);
            when(openTelemetryConfiguration.isTracesEnabled()).thenReturn(true);

            // When
            var reactor = cut.create(anApi());

            // Then
            assertThat(reactor)
                .extracting("tracingContext")
                .extracting("instrumented", "enabled", "verbose")
                .containsExactly(true, false, false);
            verify(openTelemetryFactory, never()).createTracer(
                any(),
                any(),
                any(),
                any(),
                any(),
                anyMap(),
                any(RedactionConfig.class),
                any()
            );
        }

        @Test
        void should_create_api_reactor_with_an_enabled_tracing_context_when_the_api_is_traced() {
            // Given
            givenDefinition(ApiType.PROXY, true);
            when(openTelemetryConfiguration.isTracesEnabled()).thenReturn(true);
            when(
                openTelemetryFactory.createTracer(any(), any(), any(), any(), any(), anyMap(), any(RedactionConfig.class), any())
            ).thenReturn(mock(Tracer.class));

            // When
            var reactor = cut.create(anApi());

            // Then
            assertThat(reactor).extracting("tracingContext").extracting("instrumented", "enabled").containsExactly(true, true);
        }

        @Test
        void should_create_api_reactor_with_an_enabled_tracing_context_when_a_subclass_traces_the_api() {
            // Given
            givenDefinition(ApiType.PROXY, false);
            when(openTelemetryConfiguration.isTracesEnabled()).thenReturn(true);
            when(
                openTelemetryFactory.createTracer(any(), any(), any(), any(), any(), anyMap(), any(RedactionConfig.class), any())
            ).thenReturn(mock(Tracer.class));
            var factory = new DefaultApiReactorFactory(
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
                new HttpAcceptorFactory(false),
                openTelemetryConfiguration,
                openTelemetryFactory,
                List.of(),
                gatewayConfiguration,
                dictionaryManager,
                logGuardService,
                connectionDrainManager
            ) {
                @Override
                protected boolean isApiTracingEnabled(final Api api) {
                    return true;
                }
            };

            // When
            var reactor = factory.create(anApi());

            // Then
            assertThat(reactor).extracting("tracingContext").extracting("instrumented", "enabled").containsExactly(true, true);
        }

        @Test
        void should_create_api_reactor_with_a_noop_tracing_context_when_gateway_traces_are_off() {
            // Given
            givenDefinition(ApiType.PROXY, false);
            when(openTelemetryConfiguration.isTracesEnabled()).thenReturn(false);

            // When
            var reactor = cut.create(anApi());

            // Then
            assertThat(reactor).extracting("tracingContext").extracting("instrumented", "enabled").containsExactly(false, false);
            verify(openTelemetryFactory, never()).createTracer(
                any(),
                any(),
                any(),
                any(),
                any(),
                anyMap(),
                any(RedactionConfig.class),
                any()
            );
        }

        private List<TemplateVariableProvider> registerApiTemplateVariableProvider(List<TemplateVariableProvider> providers) {
            TemplateVariableProviderFactory apiTemplateVariableProviderFactory = mock(ApiTemplateVariableProviderFactory.class);
            when(apiTemplateVariableProviderFactory.getTemplateVariableProviders()).thenReturn(providers);
            when(apiTemplateVariableProviderFactory.getTemplateVariableScope()).thenReturn(TemplateVariableScope.API);
            String[] providersName = { "apiTemplateVariableProviderFactory" };
            lenient().when(applicationContext.getBeanNamesForType(TemplateVariableProviderFactory.class)).thenReturn(providersName);
            lenient().when(applicationContext.getBean("apiTemplateVariableProviderFactory")).thenReturn(apiTemplateVariableProviderFactory);
            return providers;
        }

        private ComponentProvider registerGlobalComponentProvider() {
            lenient().when(applicationContext.getBean(ComponentProvider.class)).thenReturn(globalComponentProvider);
            return globalComponentProvider;
        }

        private ConfigurablePluginManager<?> registerResourcePluginManager() {
            lenient()
                .when(
                    applicationContextListable.getBeanNamesForType(
                        ResolvableType.forClassWithGenerics(ConfigurablePluginManager.class, ResourcePlugin.class)
                    )
                )
                .thenReturn(new String[] { "resourcePluginManager" });
            lenient().when(applicationContext.getBean("resourcePluginManager")).thenReturn(resourcePluginManager);
            return resourcePluginManager;
        }

        private ConfigurablePluginManager<?> registerPolicyPluginManager() {
            lenient()
                .when(
                    applicationContextListable.getBeanNamesForType(
                        ResolvableType.forClassWithGenerics(ConfigurablePluginManager.class, PolicyPlugin.class)
                    )
                )
                .thenReturn(new String[] { "policyPluginManager" });
            lenient().when(applicationContext.getBean("policyPluginManager")).thenReturn(policyPluginManager);
            return policyPluginManager;
        }
    }

    @Nested
    class CreateTracingContext {

        @Test
        void should_pass_redaction_config_to_createTracer() {
            var strategy = new TracingMaskingStrategy();
            strategy.setType(MaskingType.FULL);
            strategy.setReplacement("[HIDDEN]");
            var rule = new TracingRedactionRule();
            rule.setAttributeNamePattern("enduser.id");
            rule.setMaskingStrategy(strategy);
            var redaction = new TracingRedactionConfig();
            redaction.setRules(List.of(rule));
            var tracing = new Tracing();
            tracing.setEnabled(true);
            tracing.setRedaction(redaction);
            var analytics = new Analytics();
            analytics.setEnabled(true);
            analytics.setTracing(tracing);
            var def = new io.gravitee.definition.model.v4.Api();
            def.setAnalytics(analytics);

            Api api = mock(Api.class);
            when(api.getDefinition()).thenReturn(def);
            when(api.getId()).thenReturn("api-id");
            when(api.getName()).thenReturn("api-name");
            when(api.getOrganizationId()).thenReturn("org-id");
            when(api.getEnvironmentId()).thenReturn("env-id");
            when(openTelemetryConfiguration.isTracesEnabled()).thenReturn(true);
            when(
                openTelemetryFactory.createTracer(any(), any(), any(), any(), any(), anyMap(), any(RedactionConfig.class), any())
            ).thenReturn(mock(Tracer.class));

            cut.createTracingContext(api, "test-namespace");

            ArgumentCaptor<RedactionConfig> captor = ArgumentCaptor.forClass(RedactionConfig.class);
            verify(openTelemetryFactory).createTracer(any(), any(), any(), any(), any(), anyMap(), captor.capture(), any());
            assertThat(captor.getValue().rules()).hasSize(1);
            assertThat(captor.getValue().rules().get(0).attributeNamePattern()).isEqualTo("enduser.id");
            assertThat(captor.getValue().rules().get(0).maskingStrategy()).isInstanceOf(FullMaskingStrategy.class);
        }

        @Test
        @SuppressWarnings("unchecked")
        void should_pass_gateway_node_identity_and_api_resource_attributes_to_createTracer() {
            // Tracer service identity is the gateway node (not the API), namespace is "gravitee", and
            // per-API identity rides as OTel resource attributes the consumer can filter on. apiType
            // arg propagates verbatim into gravitee.api.type — V4 default reactor calls with API_V4.
            var tracing = new Tracing();
            tracing.setEnabled(true);
            var analytics = new Analytics();
            analytics.setEnabled(true);
            analytics.setTracing(tracing);
            var def = new io.gravitee.definition.model.v4.Api();
            def.setAnalytics(analytics);

            Api api = mock(Api.class);
            when(api.getDefinition()).thenReturn(def);
            when(api.getId()).thenReturn("api-id");
            when(api.getName()).thenReturn("api-name");
            when(api.getOrganizationId()).thenReturn("org-id");
            when(api.getEnvironmentId()).thenReturn("env-id");
            when(openTelemetryConfiguration.isTracesEnabled()).thenReturn(true);
            when(node.id()).thenReturn("node-id");
            when(node.application()).thenReturn("apim-gateway");
            when(
                openTelemetryFactory.createTracer(any(), any(), any(), any(), any(), anyMap(), any(RedactionConfig.class), any())
            ).thenReturn(mock(Tracer.class));

            cut.createTracingContext(api, "API_V4");

            ArgumentCaptor<Map<String, String>> mapCaptor = ArgumentCaptor.forClass(Map.class);
            verify(openTelemetryFactory).createTracer(
                eq("node-id"),
                eq("apim-gateway"),
                eq("gravitee"),
                any(),
                anyList(),
                mapCaptor.capture(),
                any(RedactionConfig.class),
                any()
            );
            assertThat(mapCaptor.getValue())
                .containsEntry("gravitee.module", "apim")
                .containsEntry("gravitee.api.id", "api-id")
                .containsEntry("gravitee.api.name", "api-name")
                .containsEntry("gravitee.api.type", "API_V4")
                .containsEntry("gravitee.org.id", "org-id")
                .containsEntry("gravitee.env.id", "env-id")
                .doesNotContainKey(TracingRuntimeOverlayContributor.LIVE_SESSION_ID_ATTRIBUTE);
        }
    }

    @Nested
    class PolicyChainFactory {

        @Test
        void should_add_the_tracing_policy_hook_when_an_untraced_http_proxy_api_can_be_traced() {
            // Given
            givenDefinition(ApiType.PROXY, false);
            when(openTelemetryConfiguration.isTracesEnabled()).thenReturn(true);

            // When / Then
            assertThat(policyHooks()).hasExactlyElementsOfTypes(TracingPolicyHook.class);
        }

        @Test
        void should_add_the_tracing_policy_hook_when_the_api_is_traced() {
            // Given
            givenDefinition(ApiType.PROXY, true);
            when(openTelemetryConfiguration.isTracesEnabled()).thenReturn(true);

            // When / Then
            assertThat(policyHooks()).hasExactlyElementsOfTypes(TracingPolicyHook.class);
        }

        @Test
        void should_not_add_the_tracing_policy_hook_when_gateway_traces_are_off() {
            // Given
            givenDefinition(ApiType.PROXY, false);
            when(openTelemetryConfiguration.isTracesEnabled()).thenReturn(false);

            // When / Then
            assertThat(policyHooks()).isEmpty();
        }

        @Test
        void should_not_add_the_tracing_policy_hook_when_an_untraced_api_is_not_an_http_proxy() {
            // Given
            givenDefinition(ApiType.LLM_PROXY, false);
            when(openTelemetryConfiguration.isTracesEnabled()).thenReturn(true);

            // When / Then
            assertThat(policyHooks()).isEmpty();
        }

        private List<?> policyHooks() {
            var policyChainFactory = cut.policyChainFactory(anApi(), mock(PolicyManager.class));
            return (List<?>) ReflectionTestUtils.getField(policyChainFactory, "policyHooks");
        }
    }

    private void givenDefinition(final ApiType type, final boolean traced) {
        var tracing = new Tracing();
        tracing.setEnabled(traced);
        var analytics = new Analytics();
        analytics.setEnabled(true);
        analytics.setTracing(tracing);
        lenient().when(definition.getType()).thenReturn(type);
        var listener = new HttpListener();
        listener.setEntrypoints(List.of());
        lenient().when(definition.getListeners()).thenReturn(List.of(listener));
        lenient().when(definition.getAnalytics()).thenReturn(analytics);
    }

    private Api anApi() {
        Api api = mock(Api.class);
        lenient().when(api.enabled()).thenReturn(true);
        lenient().when(api.getDefinitionVersion()).thenReturn(DefinitionVersion.V4);
        lenient().when(api.getDefinition()).thenReturn(definition);
        return api;
    }

    private Api aDisabledApi() {
        Api api = mock(Api.class);
        lenient().when(api.enabled()).thenReturn(false);
        lenient().when(api.getDefinitionVersion()).thenReturn(DefinitionVersion.V4);
        lenient().when(api.getDefinition()).thenReturn(definition);
        return api;
    }

    private Api anApiV2() {
        Api api = mock(Api.class);
        lenient().when(api.enabled()).thenReturn(true);
        lenient().when(api.getDefinitionVersion()).thenReturn(DefinitionVersion.V2);
        lenient().when(api.getDefinition()).thenReturn(definition);
        return api;
    }
}
