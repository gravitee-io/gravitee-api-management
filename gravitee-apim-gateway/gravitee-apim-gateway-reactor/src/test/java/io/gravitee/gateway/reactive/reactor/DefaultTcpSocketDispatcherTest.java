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
package io.gravitee.gateway.reactive.reactor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.gravitee.common.utils.UUID;
import io.gravitee.definition.model.v4.Api;
import io.gravitee.definition.model.v4.analytics.Analytics;
import io.gravitee.gateway.core.component.CustomComponentProvider;
import io.gravitee.gateway.env.GatewayConfiguration;
import io.gravitee.gateway.reactive.api.ExecutionPhase;
import io.gravitee.gateway.reactive.api.connector.Connector;
import io.gravitee.gateway.reactive.api.context.InternalContextAttributes;
import io.gravitee.gateway.reactive.core.context.DefaultExecutionContext;
import io.gravitee.gateway.reactive.core.context.MutableExecutionContext;
import io.gravitee.gateway.reactive.core.processor.ProcessorChain;
import io.gravitee.gateway.reactive.core.tls.TlsCaptureRegistry;
import io.gravitee.gateway.reactive.reactor.handler.DefaultTcpAcceptorResolver;
import io.gravitee.gateway.reactive.reactor.processor.TcpPlatformProcessorChainFactory;
import io.gravitee.gateway.reactor.ReactableApi;
import io.gravitee.gateway.reactor.handler.DefaultTcpAcceptor;
import io.gravitee.gateway.reactor.handler.ReactorHandlerRegistry;
import io.gravitee.gateway.reactor.handler.TcpAcceptor;
import io.gravitee.gateway.report.ReporterService;
import io.gravitee.node.api.Node;
import io.gravitee.node.vertx.ssl.TlsHandshakeInfo;
import io.gravitee.reporter.api.v4.metric.Metrics;
import io.reactivex.rxjava3.core.Completable;
import io.reactivex.rxjava3.core.Flowable;
import io.reactivex.rxjava3.subjects.CompletableSubject;
import io.vertx.core.net.SocketAddress;
import io.vertx.rxjava3.core.net.NetSocket;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import javax.net.ssl.SSLPeerUnverifiedException;
import javax.net.ssl.SSLSession;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * @author Benoit BORDIGONI (benoit.bordigoni at graviteesource.com)
 * @author GraviteeSource Team
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
@ExtendWith(MockitoExtension.class)
class DefaultTcpSocketDispatcherTest {

    DefaultTcpSocketDispatcher cut;

    @Mock
    ReactorHandlerRegistry handlerRegistry;

    @Mock
    NetSocket netSocket;

    @Mock
    ApiReactor<ReactableApi<Api>> reactorHandler;

    @BeforeEach
    void before() {
        DefaultTcpAcceptor acceptor = new DefaultTcpAcceptor(reactorHandler, "foo", null);
        when(handlerRegistry.getAcceptors(TcpAcceptor.class)).thenReturn(List.of(acceptor));
        DefaultTcpAcceptorResolver resolver = new DefaultTcpAcceptorResolver(handlerRegistry);
        cut = new DefaultTcpSocketDispatcher(resolver, new CustomComponentProvider(), new UUID(), true);
    }

    @Test
    void should_dispatch() {
        when(netSocket.indicatedServerName()).thenReturn("foo");
        when(netSocket.toFlowable()).thenReturn(Flowable.empty());
        when(reactorHandler.handle(any())).thenReturn(Completable.complete());
        cut.dispatch(netSocket, "server1").test().assertComplete().awaitDone(1, TimeUnit.SECONDS);
    }

    @Test
    void should_fail_dispatching_no_acceptor() {
        when(netSocket.indicatedServerName()).thenReturn("turlututu");
        cut
            .dispatch(netSocket, "server1")
            .doFinally(() -> verify(reactorHandler.handle(any(DefaultExecutionContext.class)), never()))
            .test()
            .assertError(err -> err.getMessage().contains("SNI: turlututu"))
            .awaitDone(100, TimeUnit.MILLISECONDS);
    }

    @Test
    void should_fail_dispatching_exception() {
        IllegalStateException unexpected = new IllegalStateException("unexpected");
        when(netSocket.indicatedServerName()).thenReturn("foo");
        when(netSocket.pause()).thenThrow(unexpected);
        cut
            .dispatch(netSocket, "server1")
            .doFinally(() -> verify(reactorHandler.handle(any(DefaultExecutionContext.class)), never()))
            .test()
            .assertError(unexpected)
            .awaitDone(100, TimeUnit.MILLISECONDS);
    }

    @Test
    void should_capture_inbound_tls_and_report_tcp_metrics() throws Exception {
        GatewayConfiguration gatewayConfiguration = mock(GatewayConfiguration.class);
        when(gatewayConfiguration.tenant()).thenReturn(Optional.empty());
        when(gatewayConfiguration.zone()).thenReturn(Optional.empty());
        ReporterService reporterService = mock(ReporterService.class);
        var processorChainFactory = new TcpPlatformProcessorChainFactory(
            gatewayConfiguration,
            reporterService,
            TlsCaptureRegistry.alwaysEnabled()
        );
        var componentProvider = new CustomComponentProvider();
        componentProvider.add(Node.class, mock(Node.class));
        cut = new DefaultTcpSocketDispatcher(
            new DefaultTcpAcceptorResolver(handlerRegistry),
            componentProvider,
            new UUID(),
            true,
            processorChainFactory
        );

        Api apiDef = new Api();
        apiDef.setAnalytics(new Analytics());
        @SuppressWarnings("unchecked")
        ReactableApi<Api> reactableApi = mock(ReactableApi.class);
        when(reactableApi.getDefinitionVersion()).thenReturn(apiDef.getDefinitionVersion());
        when(reactableApi.getDefinition()).thenReturn(apiDef);
        when(reactorHandler.api()).thenReturn(reactableApi);

        SSLSession sslSession = mock(SSLSession.class);
        when(sslSession.getProtocol()).thenReturn("TLSv1.3");
        when(sslSession.getCipherSuite()).thenReturn("TLS_AES_256_GCM_SHA384");
        when(sslSession.getPeerCertificates()).thenThrow(new SSLPeerUnverifiedException("no client cert"));
        when(sslSession.getValue(TlsHandshakeInfo.SESSION_KEY)).thenReturn(
            new TlsHandshakeInfo(List.of("X25519MLKEM768", "x25519"), List.of("X25519MLKEM768"), "X25519MLKEM768", false, "foo")
        );

        when(netSocket.indicatedServerName()).thenReturn("foo");
        when(netSocket.toFlowable()).thenReturn(Flowable.empty());
        when(netSocket.sslSession()).thenReturn(sslSession);
        when(netSocket.remoteAddress()).thenReturn(SocketAddress.inetSocketAddress(51234, "198.51.100.7"));
        when(netSocket.localAddress()).thenReturn(SocketAddress.inetSocketAddress(4080, "127.0.0.1"));

        Connector entrypoint = mock(Connector.class);
        when(entrypoint.id()).thenReturn("tcp-proxy");
        when(reactorHandler.handle(any())).thenAnswer(invocation -> {
            MutableExecutionContext ctx = invocation.getArgument(0);
            ctx.setInternalAttribute(InternalContextAttributes.ATTR_INTERNAL_ENTRYPOINT_CONNECTOR, entrypoint);
            return Completable.complete();
        });

        cut.dispatch(netSocket, "server1").test().awaitDone(1, TimeUnit.SECONDS).assertComplete();

        ArgumentCaptor<Metrics> captor = ArgumentCaptor.forClass(Metrics.class);
        verify(reporterService).report(captor.capture());
        Metrics reported = captor.getValue();
        assertThat(reported.getEntrypointId()).isEqualTo("tcp-proxy");
        assertThat(reported.getHost()).isEqualTo("foo");
        assertThat(reported.getRemoteAddress()).isEqualTo("198.51.100.7");
        assertThat(reported.keywordAdditionalMetrics())
            .containsEntry("keyword_tls_protocol", "TLSv1.3")
            .containsEntry("keyword_tls_cipher", "TLS_AES_256_GCM_SHA384")
            .containsEntry("keyword_tls_group", "X25519MLKEM768")
            .containsEntry("keyword_tls_pqc-readiness", "ready");
        assertThat(reported.boolAdditionalMetrics()).containsEntry("bool_tls_offered-pqc", true);
    }

    @Test
    void should_fail_closed_when_tcp_platform_processor_chain_factory_has_null_registry() throws Exception {
        GatewayConfiguration gatewayConfiguration = mock(GatewayConfiguration.class);
        when(gatewayConfiguration.tenant()).thenReturn(Optional.empty());
        when(gatewayConfiguration.zone()).thenReturn(Optional.empty());
        ReporterService reporterService = mock(ReporterService.class);
        var processorChainFactory = new TcpPlatformProcessorChainFactory(gatewayConfiguration, reporterService, null);
        assertThat(processorChainFactory.preProcessorChain()).isSameAs(processorChainFactory.preProcessorChain());
        assertThat(processorChainFactory.postProcessorChain()).isSameAs(processorChainFactory.postProcessorChain());

        var componentProvider = new CustomComponentProvider();
        componentProvider.add(Node.class, mock(Node.class));
        cut = new DefaultTcpSocketDispatcher(
            new DefaultTcpAcceptorResolver(handlerRegistry),
            componentProvider,
            new UUID(),
            true,
            processorChainFactory
        );

        Api apiDef = new Api();
        apiDef.setAnalytics(new Analytics());
        @SuppressWarnings("unchecked")
        ReactableApi<Api> reactableApi = mock(ReactableApi.class);
        when(reactableApi.getDefinitionVersion()).thenReturn(apiDef.getDefinitionVersion());
        when(reactableApi.getDefinition()).thenReturn(apiDef);
        when(reactorHandler.api()).thenReturn(reactableApi);

        SSLSession sslSession = mock(SSLSession.class);
        when(netSocket.indicatedServerName()).thenReturn("foo");
        when(netSocket.toFlowable()).thenReturn(Flowable.empty());
        when(netSocket.sslSession()).thenReturn(sslSession);
        when(netSocket.remoteAddress()).thenReturn(SocketAddress.inetSocketAddress(51234, "198.51.100.7"));
        when(netSocket.localAddress()).thenReturn(SocketAddress.inetSocketAddress(4080, "127.0.0.1"));
        when(reactorHandler.handle(any())).thenReturn(Completable.complete());

        cut.dispatch(netSocket, "server1").test().awaitDone(1, TimeUnit.SECONDS).assertComplete();

        ArgumentCaptor<Metrics> captor = ArgumentCaptor.forClass(Metrics.class);
        verify(reporterService).report(captor.capture());
        assertThat(captor.getValue().keywordAdditionalMetrics()).isNullOrEmpty();
        assertThat(captor.getValue().boolAdditionalMetrics()).isNullOrEmpty();
    }

    @Test
    void should_await_post_processor_chain_on_completion() {
        TcpPlatformProcessorChainFactory factory = mock(TcpPlatformProcessorChainFactory.class);
        ProcessorChain preChain = mock(ProcessorChain.class);
        ProcessorChain postChain = mock(ProcessorChain.class);
        CompletableSubject postCompletion = CompletableSubject.create();
        when(factory.preProcessorChain()).thenReturn(preChain);
        when(factory.postProcessorChain()).thenReturn(postChain);
        when(preChain.execute(any(), any())).thenReturn(Completable.complete());
        when(postChain.execute(any(), any())).thenReturn(postCompletion);
        when(netSocket.indicatedServerName()).thenReturn("foo");
        when(netSocket.toFlowable()).thenReturn(Flowable.empty());
        when(reactorHandler.handle(any())).thenReturn(Completable.complete());

        cut = new DefaultTcpSocketDispatcher(
            new DefaultTcpAcceptorResolver(handlerRegistry),
            new CustomComponentProvider(),
            new UUID(),
            true,
            factory
        );

        var observer = cut.dispatch(netSocket, "server1").test();
        observer.assertNotComplete();
        verify(postChain, times(1)).execute(any(), eq(ExecutionPhase.RESPONSE));

        postCompletion.onComplete();
        observer.assertComplete();
        verify(postChain, times(1)).execute(any(), eq(ExecutionPhase.RESPONSE));
    }

    @Test
    void should_await_post_processor_chain_and_propagate_error_when_reactor_fails() {
        TcpPlatformProcessorChainFactory factory = mock(TcpPlatformProcessorChainFactory.class);
        ProcessorChain preChain = mock(ProcessorChain.class);
        ProcessorChain postChain = mock(ProcessorChain.class);
        CompletableSubject postCompletion = CompletableSubject.create();
        RuntimeException reactorFailure = new RuntimeException("backend reset");
        when(factory.preProcessorChain()).thenReturn(preChain);
        when(factory.postProcessorChain()).thenReturn(postChain);
        when(preChain.execute(any(), any())).thenReturn(Completable.complete());
        when(postChain.execute(any(), any())).thenReturn(postCompletion);
        when(netSocket.indicatedServerName()).thenReturn("foo");
        when(netSocket.toFlowable()).thenReturn(Flowable.empty());
        when(reactorHandler.handle(any())).thenReturn(Completable.error(reactorFailure));

        cut = new DefaultTcpSocketDispatcher(
            new DefaultTcpAcceptorResolver(handlerRegistry),
            new CustomComponentProvider(),
            new UUID(),
            true,
            factory
        );

        var observer = cut.dispatch(netSocket, "server1").test();
        observer.assertNotComplete().assertNoErrors();
        verify(postChain, times(1)).execute(any(), eq(ExecutionPhase.RESPONSE));

        postCompletion.onComplete();
        observer.assertError(reactorFailure);
        verify(postChain, times(1)).execute(any(), eq(ExecutionPhase.RESPONSE));
    }

    @Test
    void should_report_once_when_tcp_dispatch_is_cancelled() {
        TcpPlatformProcessorChainFactory factory = mock(TcpPlatformProcessorChainFactory.class);
        ProcessorChain preChain = mock(ProcessorChain.class);
        ProcessorChain postChain = mock(ProcessorChain.class);
        CompletableSubject inFlight = CompletableSubject.create();
        when(factory.preProcessorChain()).thenReturn(preChain);
        when(factory.postProcessorChain()).thenReturn(postChain);
        when(preChain.execute(any(), any())).thenReturn(Completable.complete());
        when(postChain.execute(any(), any())).thenReturn(Completable.complete());
        when(netSocket.indicatedServerName()).thenReturn("foo");
        when(netSocket.toFlowable()).thenReturn(Flowable.empty());
        when(reactorHandler.handle(any())).thenReturn(inFlight);

        cut = new DefaultTcpSocketDispatcher(
            new DefaultTcpAcceptorResolver(handlerRegistry),
            new CustomComponentProvider(),
            new UUID(),
            true,
            factory
        );

        var observer = cut.dispatch(netSocket, "server1").test();
        verify(postChain, never()).execute(any(), eq(ExecutionPhase.RESPONSE));

        observer.dispose();

        assertThat(inFlight.hasObservers()).isFalse();
        verify(postChain, times(1)).execute(any(), eq(ExecutionPhase.RESPONSE));
    }

    @Test
    void should_skip_post_processor_chain_when_pre_processor_chain_fails() {
        TcpPlatformProcessorChainFactory factory = mock(TcpPlatformProcessorChainFactory.class);
        ProcessorChain preChain = mock(ProcessorChain.class);
        RuntimeException preFailure = new RuntimeException("pre failed");
        when(factory.preProcessorChain()).thenReturn(preChain);
        when(preChain.execute(any(), any())).thenReturn(Completable.error(preFailure));
        when(netSocket.indicatedServerName()).thenReturn("foo");
        when(netSocket.toFlowable()).thenReturn(Flowable.empty());

        cut = new DefaultTcpSocketDispatcher(
            new DefaultTcpAcceptorResolver(handlerRegistry),
            new CustomComponentProvider(),
            new UUID(),
            true,
            factory
        );

        cut.dispatch(netSocket, "server1").test().assertError(preFailure);

        verify(reactorHandler, never()).handle(any());
        verify(factory, never()).postProcessorChain();
    }
}
