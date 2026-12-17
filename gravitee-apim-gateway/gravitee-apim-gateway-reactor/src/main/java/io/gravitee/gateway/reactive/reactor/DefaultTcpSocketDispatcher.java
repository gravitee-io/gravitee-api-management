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

import static io.gravitee.gateway.reactive.api.context.InternalContextAttributes.ATTR_INTERNAL_LISTENER_TYPE;
import static io.gravitee.gateway.reactive.api.context.InternalContextAttributes.ATTR_INTERNAL_SERVER_ID;

import io.gravitee.common.http.IdGenerator;
import io.gravitee.gateway.core.component.ComponentProvider;
import io.gravitee.gateway.reactive.api.ExecutionPhase;
import io.gravitee.gateway.reactive.api.ListenerType;
import io.gravitee.gateway.reactive.api.context.ContextAttributes;
import io.gravitee.gateway.reactive.api.context.InternalContextAttributes;
import io.gravitee.gateway.reactive.core.context.DefaultExecutionContext;
import io.gravitee.gateway.reactive.reactor.handler.TcpAcceptorResolver;
import io.gravitee.gateway.reactive.reactor.processor.TcpPlatformProcessorChainFactory;
import io.gravitee.gateway.reactive.tcp.VertxTcpRequest;
import io.gravitee.gateway.reactive.tcp.VertxTcpResponse;
import io.gravitee.gateway.reactor.handler.TcpAcceptor;
import io.reactivex.rxjava3.core.Completable;
import io.vertx.rxjava3.core.net.NetSocket;
import java.util.concurrent.atomic.AtomicBoolean;
import lombok.CustomLog;

/**
 * @author Benoit BORDIGONI (benoit.bordigoni at graviteesource.com)
 * @author GraviteeSource Team
 */
@CustomLog
public class DefaultTcpSocketDispatcher implements TcpSocketDispatcher {

    private final TcpAcceptorResolver tcpAcceptorResolver;
    private final ComponentProvider componentProvider;
    private final IdGenerator idGenerator;
    private final boolean warningsEnabled;
    private final TcpPlatformProcessorChainFactory tcpPlatformProcessorChainFactory;

    public DefaultTcpSocketDispatcher(
        TcpAcceptorResolver tcpAcceptorResolver,
        ComponentProvider componentProvider,
        IdGenerator idGenerator,
        boolean warningsEnabled
    ) {
        this(tcpAcceptorResolver, componentProvider, idGenerator, warningsEnabled, null);
    }

    public DefaultTcpSocketDispatcher(
        TcpAcceptorResolver tcpAcceptorResolver,
        ComponentProvider componentProvider,
        IdGenerator idGenerator,
        boolean warningsEnabled,
        TcpPlatformProcessorChainFactory tcpPlatformProcessorChainFactory
    ) {
        this.tcpAcceptorResolver = tcpAcceptorResolver;
        this.componentProvider = componentProvider;
        this.idGenerator = idGenerator;
        this.warningsEnabled = warningsEnabled;
        this.tcpPlatformProcessorChainFactory = tcpPlatformProcessorChainFactory;
    }

    @Override
    public Completable dispatch(NetSocket proxySocket, String serverId) {
        String sni = proxySocket.indicatedServerName();

        try {
            TcpAcceptor acceptor = tcpAcceptorResolver.resolve(sni, serverId);
            if (acceptor == null) {
                log.info("No reactor found for SNI {} and serverId {}", sni, serverId);
                return Completable.error(new IllegalStateException("No TCP acceptor found for SNI: %s".formatted(sni)));
            }

            log.debug("TCP request matched acceptor for SNI [{}] on serverId [{}]", sni, serverId);
            if (acceptor.reactor() instanceof ApiReactor<?> tcpReactor) {
                // pause the socket as soon as possible
                proxySocket.pause();

                // create context and req/res
                VertxTcpRequest tcpRequest = new VertxTcpRequest(proxySocket, idGenerator);
                var ctx = new DefaultExecutionContext(tcpRequest, new VertxTcpResponse(tcpRequest));
                ctx.setWarningsEnabled(warningsEnabled);
                ctx.componentProvider(componentProvider);
                ctx.setInternalAttribute(InternalContextAttributes.ATTR_INTERNAL_REACTABLE_API, tcpReactor.api());
                ctx.setInternalAttribute(ATTR_INTERNAL_LISTENER_TYPE, ListenerType.TCP);
                ctx.setInternalAttribute(ATTR_INTERNAL_SERVER_ID, serverId);
                ctx.setAttribute(ContextAttributes.ATTR_SNI, sni);
                if (tcpPlatformProcessorChainFactory == null) {
                    return tcpReactor.handle(ctx);
                }
                return tcpPlatformProcessorChainFactory
                    .preProcessorChain()
                    .execute(ctx, ExecutionPhase.REQUEST)
                    .andThen(Completable.defer(() -> handleWithPostProcessors(ctx, tcpReactor)));
            }

            return Completable.error(new IllegalArgumentException("Could not dispatch TCP socket, internal error"));
        } catch (Exception e) {
            return Completable.error(e);
        }
    }

    private Completable handleWithPostProcessors(DefaultExecutionContext ctx, ApiReactor<?> tcpReactor) {
        final AtomicBoolean postProcessed = new AtomicBoolean(false);
        final Completable postProcess = Completable.defer(() -> runPostProcessorsOnce(ctx, postProcessed));

        return Completable.defer(() -> tcpReactor.handle(ctx))
            .andThen(postProcess)
            .onErrorResumeNext(error -> postProcess.andThen(Completable.error(error)))
            .doFinally(() -> {
                if (postProcessed.compareAndSet(false, true)) {
                    executePostProcessors(ctx).subscribe();
                }
            });
    }

    private Completable runPostProcessorsOnce(DefaultExecutionContext ctx, AtomicBoolean postProcessed) {
        if (!postProcessed.compareAndSet(false, true)) {
            return Completable.complete();
        }
        return executePostProcessors(ctx);
    }

    private Completable executePostProcessors(DefaultExecutionContext ctx) {
        return tcpPlatformProcessorChainFactory
            .postProcessorChain()
            .execute(ctx, ExecutionPhase.RESPONSE)
            .doOnError(error -> log.warn("Unexpected error while executing TCP post-processor chain", error))
            .onErrorComplete();
    }
}
