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
package io.gravitee.apim.infra.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.assertj.core.api.SoftAssertions.assertSoftly;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import fakes.spring.MutableObjectProvider;
import io.gravitee.apim.core.api.service_provider.ApiLifecycleListener;
import io.gravitee.apim.core.api.service_provider.ApiLifecycleNotifier;
import io.gravitee.apim.core.audit.model.AuditActor;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.infra.spring.CoreServiceSpringConfiguration;
import io.gravitee.apim.infra.spring.InfraServiceSpringConfiguration;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class CompositeApiLifecycleListenerTest {

    private static final String API_ID = "api-1";
    private static final AuditInfo AUDIT_INFO = AuditInfo.builder()
        .organizationId("organization-1")
        .environmentId("environment-1")
        .actor(AuditActor.builder().userId("user-1").build())
        .build();

    /** The listeners one test called, per test, so the class carries no execution-order constraint. */
    private final Called called = new Called();

    static final class Called {

        private final List<String> listeners = new ArrayList<>();

        private void record(String listener) {
            listeners.add(listener);
        }

        List<String> listeners() {
            return listeners;
        }
    }

    /** A listener that records its name in the test's own list, after checking what it is told. */
    private record Recording(String name, Called called) implements ApiLifecycleListener {
        @Override
        public void onApiStopped(String apiId, AuditInfo auditInfo) {
            record(apiId, auditInfo);
        }

        @Override
        public void onApiDeleted(String apiId, AuditInfo auditInfo) {
            record(apiId, auditInfo);
        }

        private void record(String apiId, AuditInfo auditInfo) {
            assertThat(apiId).as("API handed to a listener").isEqualTo(API_ID);
            assertThat(auditInfo).as("audit info handed to a listener").isSameAs(AUDIT_INFO);
            called.record(name);
        }
    }

    private record Failing(RuntimeException failure) implements ApiLifecycleListener {
        @Override
        public void onApiStopped(String apiId, AuditInfo auditInfo) {
            throw failure;
        }

        @Override
        public void onApiDeleted(String apiId, AuditInfo auditInfo) {
            throw failure;
        }
    }

    /** Declared in the reverse of their {@link Order}, so calling them in declaration order fails the order test. */
    @Configuration
    static class ListenersConfig {

        @Bean
        @Order(2)
        ApiLifecycleListener liveSessionsListener(Called called) {
            return new Recording("live-sessions", called);
        }

        @Bean
        @Order(1)
        ApiLifecycleListener recordsListener(Called called) {
            return new Recording("records", called);
        }
    }

    private AnnotationConfigApplicationContext contextHoldingTheListeners() {
        var context = new AnnotationConfigApplicationContext();
        context.registerBean(Called.class, () -> called);
        context.register(CompositeApiLifecycleListener.class, ListenersConfig.class);
        context.refresh();
        return context;
    }

    @Test
    void should_be_the_notifier_an_injection_point_of_the_port_receives_and_no_listener_itself() {
        // Given
        try (var context = contextHoldingTheListeners()) {
            // When
            var notifier = context.getBean(ApiLifecycleNotifier.class);
            var listeners = context.getBeansOfType(ApiLifecycleListener.class).values();

            // Then
            assertSoftly(softly -> {
                softly.assertThat(notifier).isInstanceOf(CompositeApiLifecycleListener.class);
                softly
                    .assertThat(listeners)
                    .as("the listeners, which the notifier is not, so it never calls itself")
                    .noneMatch(CompositeApiLifecycleListener.class::isInstance);
            });
        }
    }

    /**
     * The services of the rest-api inject the notifier: the scans the rest-api runs register the composite, and nothing
     * else, as the only candidate. Bean definitions only, as instantiating the core and the infra would ask for every
     * repository and every plugin of the installation.
     */
    @Test
    void should_be_the_only_notifier_of_the_rest_api_wiring() {
        // Given
        try (var context = theRestApiWiring()) {
            // When
            List<Class<?>> candidates = Stream.of(context.getBeanFactory().getBeanNamesForType(ApiLifecycleNotifier.class, true, false))
                .<Class<?>>map(name -> context.getBeanFactory().getType(name, false))
                .toList();

            // Then
            assertThat(candidates).containsExactly(CompositeApiLifecycleListener.class);
        }
    }

    private static AnnotationConfigApplicationContext theRestApiWiring() {
        var context = new AnnotationConfigApplicationContext();
        context.register(CoreServiceSpringConfiguration.class, InfraServiceSpringConfiguration.class);
        context.addBeanFactoryPostProcessor(factory ->
            Stream.of(factory.getBeanDefinitionNames()).forEach(name -> factory.getBeanDefinition(name).setLazyInit(true))
        );
        context.refresh();
        return context;
    }

    @Test
    void should_tell_every_listener_the_context_holds_of_a_deletion_in_order() {
        // Given
        try (var context = contextHoldingTheListeners()) {
            var notifier = context.getBean(ApiLifecycleNotifier.class);

            // When
            notifier.onApiDeleted(API_ID, AUDIT_INFO);

            // Then
            assertThat(called.listeners()).containsExactly("records", "live-sessions");
        }
    }

    /** A Gamma module registers its beans after the refresh of the context: the composite still finds them. */
    @Test
    void should_tell_a_listener_the_context_gained_after_a_first_deletion() {
        // Given
        try (var context = contextHoldingTheListeners()) {
            var notifier = context.getBean(ApiLifecycleNotifier.class);
            notifier.onApiDeleted(API_ID, AUDIT_INFO);
            context.getBeanFactory().registerSingleton("lateListener", new Recording("late", called));

            // When
            notifier.onApiDeleted(API_ID, AUDIT_INFO);

            // Then
            assertThat(called.listeners()).containsExactly("records", "live-sessions", "records", "live-sessions", "late");
        }
    }

    @Test
    void should_do_nothing_without_a_listener() {
        // Given
        var composite = new CompositeApiLifecycleListener(new MutableObjectProvider<>());

        // When / Then
        assertThatCode(() -> composite.onApiDeleted(API_ID, AUDIT_INFO)).doesNotThrowAnyException();
    }

    @Test
    void should_tell_every_listener_the_context_holds_of_a_stop_in_order() {
        // Given
        try (var context = contextHoldingTheListeners()) {
            var notifier = context.getBean(ApiLifecycleNotifier.class);

            // When
            notifier.onApiStopped(API_ID, AUDIT_INFO);

            // Then
            assertThat(called.listeners()).containsExactly("records", "live-sessions");
        }
    }

    @Test
    void should_do_nothing_of_a_stop_without_a_listener() {
        // Given
        var composite = new CompositeApiLifecycleListener(new MutableObjectProvider<>());

        // When / Then
        assertThatCode(() -> composite.onApiStopped(API_ID, AUDIT_INFO)).doesNotThrowAnyException();
    }

    @Test
    void should_leave_a_stop_to_the_listeners_that_handle_one() {
        // Given
        var listeners = new MutableObjectProvider<ApiLifecycleListener>();
        var composite = new CompositeApiLifecycleListener(listeners);
        ApiLifecycleListener deletionsOnly = (apiId, auditInfo) -> called.record("deletions-only");
        listeners.add(deletionsOnly).add(new Recording("live-sessions", called));

        // When
        composite.onApiStopped(API_ID, AUDIT_INFO);

        // Then
        assertThat(called.listeners()).containsExactly("live-sessions");
    }

    @Test
    void should_tell_the_listeners_after_one_that_fails_on_a_stop_and_not_raise_its_failure() {
        // Given
        var listeners = new MutableObjectProvider<ApiLifecycleListener>();
        var composite = new CompositeApiLifecycleListener(listeners);
        listeners
            .add(new Recording("records", called))
            .add(new Failing(new IllegalStateException("The live session of API 'api-1' could not be stopped")))
            .add(new Recording("live-sessions", called));

        // When
        var throwable = catchThrowable(() -> composite.onApiStopped(API_ID, AUDIT_INFO));

        // Then
        assertSoftly(softly -> {
            softly.assertThat(throwable).as("failure raised").isNull();
            softly.assertThat(called.listeners()).as("listeners told").containsExactly("records", "live-sessions");
        });
    }

    @Test
    void should_log_the_failure_of_a_listener_on_a_stop_with_the_api() {
        // Given
        var failure = new IllegalStateException("The live session of API 'api-1' could not be stopped");
        var composite = new CompositeApiLifecycleListener(new MutableObjectProvider<ApiLifecycleListener>().add(new Failing(failure)));

        // When
        var logs = logsOf(() -> composite.onApiStopped(API_ID, AUDIT_INFO));

        // Then
        assertThat(logs)
            .singleElement()
            .satisfies(event -> {
                assertThat(event.getLevel()).isEqualTo(Level.WARN);
                assertThat(event.getFormattedMessage()).contains(API_ID, Failing.class.getName());
                assertThat(event.getThrowableProxy().getMessage()).isEqualTo(failure.getMessage());
            });
    }

    /** A listener bean that cannot be created fails the resolution of the listeners, which must not fail the stop. */
    @Test
    void should_log_and_not_raise_the_failure_to_resolve_the_listeners_of_a_stop() {
        // Given
        try (var context = new AnnotationConfigApplicationContext()) {
            context.register(CompositeApiLifecycleListener.class);
            context.registerBean(
                "unconfiguredListener",
                ApiLifecycleListener.class,
                () -> {
                    throw new IllegalStateException("The live sessions repository is not configured");
                },
                definition -> definition.setLazyInit(true)
            );
            context.refresh();
            var notifier = context.getBean(ApiLifecycleNotifier.class);
            var logs = new ArrayList<ILoggingEvent>();

            // When
            var throwable = catchThrowable(() -> logs.addAll(logsOf(() -> notifier.onApiStopped(API_ID, AUDIT_INFO))));

            // Then
            assertThat(throwable).as("failure raised").isNull();
            assertThat(logs)
                .singleElement()
                .satisfies(event -> {
                    assertThat(event.getLevel()).isEqualTo(Level.WARN);
                    assertThat(event.getFormattedMessage()).contains(API_ID);
                    assertThat(event.getThrowableProxy()).as("cause").isNotNull();
                });
        }
    }

    private static List<ILoggingEvent> logsOf(Runnable action) {
        var logger = (Logger) LoggerFactory.getLogger(CompositeApiLifecycleListener.class);
        var appender = new ListAppender<ILoggingEvent>();
        appender.start();
        logger.addAppender(appender);
        try {
            action.run();
        } finally {
            logger.detachAppender(appender);
        }
        return appender.list;
    }

    @Test
    void should_raise_the_failure_of_a_listener_and_tell_none_of_the_listeners_after_it() {
        // Given
        var failure = new IllegalStateException("The live sessions of API 'api-1' could not be deleted");
        var listeners = new MutableObjectProvider<ApiLifecycleListener>();
        var composite = new CompositeApiLifecycleListener(listeners);
        listeners.add(new Recording("records", called)).add(new Failing(failure)).add(new Recording("live-sessions", called));

        // When
        var throwable = catchThrowable(() -> composite.onApiDeleted(API_ID, AUDIT_INFO));

        // Then
        assertSoftly(softly -> {
            softly.assertThat(throwable).as("failure raised").isSameAs(failure);
            softly.assertThat(called.listeners()).as("listeners told").containsExactly("records");
        });
    }
}
