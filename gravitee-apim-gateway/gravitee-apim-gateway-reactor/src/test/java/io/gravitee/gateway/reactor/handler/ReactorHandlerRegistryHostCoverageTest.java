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
package io.gravitee.gateway.reactor.handler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import io.gravitee.common.event.EventManager;
import io.gravitee.gateway.reactive.reactor.v4.reactor.ReactorFactoryManager;
import io.gravitee.gateway.reactor.Reactable;
import io.gravitee.gateway.reactor.ReactableApi;
import io.gravitee.gateway.reactor.accesspoint.ReactableAccessPoint;
import io.gravitee.gateway.reactor.handler.http.AccessPointHttpAcceptor;
import io.gravitee.gateway.reactor.handler.impl.DefaultReactorHandlerRegistry;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.slf4j.LoggerFactory;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ReactorHandlerRegistryHostCoverageTest {

    @InjectMocks
    private DefaultReactorHandlerRegistry reactorHandlerRegistry;

    @Mock
    private ReactorFactoryManager reactorHandlerFactoryManager;


    private final Logger registryLogger = (Logger) LoggerFactory.getLogger(DefaultReactorHandlerRegistry.class);
    private final ListAppender<ILoggingEvent> appender = new ListAppender<>();

    @BeforeEach
    void attachAppender() {
        appender.start();
        registryLogger.addAppender(appender);
    }

    @AfterEach
    void detachAppender() {
        registryLogger.detachAppender(appender);
    }

    @Test
    void should_warn_once_when_a_host_scoped_acceptor_covers_a_hostless_acceptor_of_another_api() {
        deploy(api("victim"), createReactorHandler("/echo"));

        deploy(api("cover"), createReactorHandler("gw.example.com", "/"));

        assertThat(warnings())
            .singleElement()
            .satisfies(message -> assertThat(message).contains("cover", "victim"));
        assertThat(reactorHandlerRegistry.getAcceptors(HttpAcceptor.class))
            .extracting(HttpAcceptor::host, HttpAcceptor::path)
            .containsExactly(tuple("gw.example.com", "/"), tuple(null, "/echo/"));
    }

    @Test
    void should_warn_when_a_hostless_acceptor_is_registered_under_a_host_scoped_acceptor_of_another_api() {
        deploy(api("cover"), createReactorHandler("gw.example.com", "/"));

        deploy(api("victim"), createReactorHandler("/echo"));

        assertThat(warnings())
            .singleElement()
            .satisfies(message -> assertThat(message).contains("cover", "victim"));
    }

    @Test
    void should_not_warn_for_acceptors_of_the_same_api() {
        deploy(api("single"), createReactorHandler(new DefaultHttpAcceptor("gw.example.com", "/"), new DefaultHttpAcceptor("/echo")));

        assertThat(warnings()).isEmpty();
    }

    @Test
    void should_not_warn_for_disjoint_paths() {
        deploy(api("orders"), createReactorHandler("/orders"));

        deploy(api("payments"), createReactorHandler("gw.example.com", "/payments"));

        assertThat(warnings()).isEmpty();
    }

    @Test
    void should_list_every_covered_api_in_one_warning() {
        deploy(api("echo"), createReactorHandler("/echo"));
        deploy(api("orders"), createReactorHandler("/orders"));
        deploy(api("payments"), createReactorHandler("/payments"));

        deploy(api("cover"), createReactorHandler("gw.example.com", "/"));

        assertThat(warnings())
            .singleElement()
            .satisfies(message -> assertThat(message).contains("cover", "echo", "orders", "payments"));
    }

    @Test
    void should_not_repeat_the_warning_when_an_api_of_the_pair_is_redeployed() {
        var victim = api("victim");
        var cover = api("cover");
        deploy(victim, createReactorHandler("/echo"));
        deploy(cover, createReactorHandler("gw.example.com", "/"));

        var redeployed = createReactorHandler("gw.example.com", "/");
        when(reactorHandlerFactoryManager.create(cover)).thenReturn(List.of(redeployed));
        reactorHandlerRegistry.update(cover);
        var redeployedVictim = createReactorHandler("/echo");
        when(reactorHandlerFactoryManager.create(victim)).thenReturn(List.of(redeployedVictim));
        reactorHandlerRegistry.update(victim);

        assertThat(warnings()).hasSize(1);
    }

    @Test
    void should_not_warn_for_host_scoped_acceptors_on_different_hosts_sharing_a_prefix() {
        deploy(api("host-a"), createReactorHandler("a.example.com", "/"));

        deploy(api("host-b"), createReactorHandler("b.example.com", "/echo"));

        assertThat(warnings()).isEmpty();
    }

    @Test
    void should_warn_when_a_host_scoped_acceptor_covers_a_hostless_acceptor_served_on_its_access_point() {
        deploy(api("victim"), createReactorHandler(accessPointAcceptor("/echo", "gw.example.com")));

        deploy(api("cover"), createReactorHandler("gw.example.com", "/"));

        assertThat(warnings())
            .singleElement()
            .satisfies(message -> assertThat(message).contains("cover", "victim"));
    }

    @Test
    void should_warn_when_a_hostless_acceptor_is_served_on_the_host_of_a_host_scoped_acceptor_of_another_api() {
        deploy(api("cover"), createReactorHandler("gw.example.com", "/"));

        deploy(api("victim"), createReactorHandler(accessPointAcceptor("/echo", "other.example.com", "gw.example.com")));

        assertThat(warnings())
            .singleElement()
            .satisfies(message -> assertThat(message).contains("cover", "victim"));
    }

    @Test
    void should_not_warn_when_the_hostless_acceptor_is_served_on_other_access_points_only() {
        deploy(api("victim"), createReactorHandler(accessPointAcceptor("/echo", "gw.example.com")));

        deploy(api("cover"), createReactorHandler("partner.example.com", "/"));

        assertThat(warnings()).isEmpty();
    }

    private AccessPointHttpAcceptor accessPointAcceptor(String path, String... accessPointHosts) {
        var accessPoints = Arrays.stream(accessPointHosts)
            .map(host -> ReactableAccessPoint.builder().host(host).target(ReactableAccessPoint.Target.GATEWAY).build())
            .toList();
        return new AccessPointHttpAcceptor(
            mock(EventManager.class),
            new HttpAcceptorFactory(false),
            "environment-id",
            accessPoints,
            path,
            mock(ReactorHandler.class),
            null
        );
    }

    private void deploy(Reactable reactable, ReactorHandler handler) {
        when(reactorHandlerFactoryManager.create(reactable)).thenReturn(List.of(handler));
        reactorHandlerRegistry.create(reactable);
    }

    private ReactableApi<?> api(String id) {
        ReactableApi<?> api = mock(ReactableApi.class);
        when(api.getId()).thenReturn(id);
        return api;
    }

    private List<String> warnings() {
        return appender.list
            .stream()
            .filter(event -> event.getLevel() == Level.WARN)
            .map(ILoggingEvent::getFormattedMessage)
            .toList();
    }

    private ReactorHandler createReactorHandler(String contextPath) {
        return createReactorHandler(new DefaultHttpAcceptor(contextPath));
    }

    private ReactorHandler createReactorHandler(String virtualHost, String contextPath) {
        return createReactorHandler(new DefaultHttpAcceptor(virtualHost, contextPath));
    }

    private ReactorHandler createReactorHandler(Acceptor<?>... acceptors) {
        ReactorHandler handler = mock(ReactorHandler.class);
        Arrays.stream(acceptors)
            .filter(DefaultHttpAcceptor.class::isInstance)
            .forEach(acceptor -> ((DefaultHttpAcceptor) acceptor).reactor(handler));
        when(handler.acceptors()).thenReturn(List.of(acceptors));
        return handler;
    }
}
