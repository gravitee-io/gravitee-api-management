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
package io.gravitee.gamma.rest.infra.config;

import static io.gravitee.gamma.rest.core.live_session.LiveSessionCallTraces.CALL_ID;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionCallTraces.TRACE_ID;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionCallTraces.serverSpan;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionCallTraces.sessionResource;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.API_ID;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.DEPLOYMENT_ID;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.ENVIRONMENT_ID;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.ORGANIZATION_ID;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.SESSION_ID;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.TEN_MINUTES;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.USER_ID;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.aCall;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.aCommand;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.aCommandFiltering;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.anAuditInfo;
import static io.gravitee.gamma.rest.core.live_session.model.LiveSession.Filters.MAX_PATHS;
import static io.gravitee.gamma.rest.core.live_session.model.LiveSession.Filters.MAX_PATH_LENGTH;
import static io.gravitee.gamma.rest.core.live_session.model.LiveSession.Filters.MAX_STATUS;
import static io.gravitee.gamma.rest.core.live_session.model.LiveSession.Filters.MIN_STATUS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.SoftAssertions.assertSoftly;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import fixtures.core.model.ApiFixtures;
import inmemory.ApiCrudServiceInMemory;
import inmemory.AuditCrudServiceInMemory;
import inmemory.EventCrudInMemory;
import inmemory.EventLatestCrudInMemory;
import inmemory.EventLatestQueryServiceInMemory;
import inmemory.ParametersQueryServiceInMemory;
import inmemory.UserCrudServiceInMemory;
import io.gravitee.apim.core.api.crud_service.ApiCrudService;
import io.gravitee.apim.core.api.service_provider.ApiLifecycleNotifier;
import io.gravitee.apim.core.audit.domain_service.AuditDomainService;
import io.gravitee.apim.core.event.model.Event;
import io.gravitee.apim.core.event.query_service.EventLatestQueryService;
import io.gravitee.apim.core.generic_event.domain_service.GenericEventPublicationDomainService;
import io.gravitee.apim.core.generic_event.domain_service.GenericEventWriterDomainService;
import io.gravitee.apim.core.generic_event.model.GenericEvent;
import io.gravitee.apim.core.json.JsonSerializer;
import io.gravitee.apim.core.parameters.query_service.ParametersQueryService;
import io.gravitee.apim.core.user.crud_service.UserCrudService;
import io.gravitee.apim.infra.adapter.GraviteeJacksonMapper;
import io.gravitee.apim.infra.api.CompositeApiLifecycleListener;
import io.gravitee.apim.infra.json.jackson.JacksonJsonDiffProcessor;
import io.gravitee.apim.infra.json.jackson.JacksonJsonSerializer;
import io.gravitee.common.http.HttpMethod;
import io.gravitee.gamma.rest.core.live_session.model.UpdateLiveSessionCommand;
import io.gravitee.gamma.rest.core.live_session.use_case.DeleteLiveSessionUseCase;
import io.gravitee.gamma.rest.core.live_session.use_case.FindLiveSessionUseCase;
import io.gravitee.gamma.rest.core.live_session.use_case.GetLiveSessionCallUseCase;
import io.gravitee.gamma.rest.core.live_session.use_case.GetLiveSessionUseCase;
import io.gravitee.gamma.rest.core.live_session.use_case.ListLiveSessionCallsUseCase;
import io.gravitee.gamma.rest.core.live_session.use_case.ListLiveSessionsUseCase;
import io.gravitee.gamma.rest.core.live_session.use_case.StartLiveSessionUseCase;
import io.gravitee.gamma.rest.core.live_session.use_case.StopLiveSessionUseCase;
import io.gravitee.gamma.rest.core.live_session.use_case.UpdateLiveSessionUseCase;
import io.gravitee.gamma.rest.core.tracing.domain_service.AssembleTraceDetailDomainService;
import io.gravitee.gamma.rest.core.tracing.inmemory.InMemoryOtelLogPort;
import io.gravitee.gamma.rest.core.tracing.inmemory.InMemoryTracingPort;
import io.gravitee.gamma.rest.core.tracing.port.service_provider.OtelLogPort;
import io.gravitee.gamma.rest.core.tracing.port.service_provider.TracingPort;
import io.gravitee.gamma.rest.infra.adapter.inmemory.InMemoryLiveSessionSpi;
import io.gravitee.repository.management.api.LiveSessionRepository;
import io.gravitee.repository.management.model.LiveSession;
import io.gravitee.repository.management.model.Parameter;
import io.gravitee.rest.api.model.EventType;
import io.gravitee.rest.api.model.parameters.Key;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.Date;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.IntStream;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class GammaLiveSessionsConfigurationTest {

    private final EventLatestCrudInMemory latestEvents = new EventLatestCrudInMemory();
    private final UserCrudServiceInMemory users = new UserCrudServiceInMemory();
    private final InMemoryLiveSessionSpi spi = new InMemoryLiveSessionSpi();
    private final InMemoryTracingPort tracing = new InMemoryTracingPort();
    private final InMemoryOtelLogPort logs = new InMemoryOtelLogPort();

    /** The whole start on the beans of the module: the stored row, and the event the gateways read. */
    @Test
    void should_start_a_session_from_the_apim_parent_context() throws Exception {
        try (var parent = parentContext(); var gamma = new AnnotationConfigApplicationContext()) {
            // Given
            parent.registerBean(LiveSessionRepository.class, () -> spi);
            parent.refresh();
            gamma.setParent(parent);
            gamma.register(GammaLiveSessionsConfiguration.class);
            gamma.refresh();

            // When
            var started = gamma
                .getBean(StartLiveSessionUseCase.class)
                .execute(new StartLiveSessionUseCase.Input(anAuditInfo(), aCommand()))
                .session()
                .session();

            // Then
            assertThat(spi.findAll()).containsExactly(
                LiveSession.builder()
                    .id(SESSION_ID)
                    .environmentId(ENVIRONMENT_ID)
                    .apiId(API_ID)
                    .name("Slow checkout")
                    .createdBy(USER_ID)
                    .createdAt(Date.from(started.createdAt()))
                    .duration(TEN_MINUTES)
                    .endsAt(Date.from(started.createdAt().plusMillis(TEN_MINUTES)))
                    .includeBodies(true)
                    .deploymentId(DEPLOYMENT_ID)
                    .filters(LiveSession.Filters.builder().methods(Set.of()).paths(Set.of()).statuses(Set.of()).build())
                    .build()
            );
            assertThat(latestEvents.storage())
                .singleElement()
                .satisfies(event ->
                    assertSoftly(softly -> {
                        softly.assertThat(event.getType()).isEqualTo(EventType.PUBLISH_GENERIC_EVENT);
                        softly
                            .assertThat(event.getId())
                            .isEqualTo(GenericEvent.latestEventId(ENVIRONMENT_ID, "runtime-overlay.tracing", SESSION_ID));
                        softly.assertThat(event.getExpiresAt().toInstant()).isEqualTo(started.createdAt().plusMillis(TEN_MINUTES));
                        softly
                            .assertThat(payloadOf(event))
                            .hasToString(
                                "{\"apiId\":\"" + API_ID + "\",\"includeBodies\":true,\"methods\":[],\"paths\":[],\"statuses\":[]}"
                            );
                    })
                );
        }
    }

    /** The overlay inside the envelope of the generic event. */
    private static JsonNode payloadOf(Event event) {
        try {
            return GraviteeJacksonMapper.getInstance().readTree(event.getPayload()).get("payload");
        } catch (JsonProcessingException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * The largest filters a session holds: the most paths, each of the longest length, in characters of 3 bytes each in UTF-8,
     * the most a character of a path costs, with every method and every status. Built on the bounds of the validation, so that
     * a bound raised past what the 256 KB of a generic event holds breaks this test.
     */
    @Test
    void should_publish_the_largest_filters_a_session_holds() throws Exception {
        try (var context = parentContext()) {
            // Given
            context.register(GammaLiveSessionsConfiguration.class);
            context.refresh();
            context.getBeanFactory().registerSingleton("liveSessionRepository", spi);
            var methods = Arrays.stream(HttpMethod.values()).map(HttpMethod::name).toList();
            var paths = IntStream.range(0, MAX_PATHS)
                .mapToObj(i -> String.valueOf((char) ('日' + i)).repeat(MAX_PATH_LENGTH))
                .toList();
            var statuses = IntStream.rangeClosed(MIN_STATUS, MAX_STATUS).boxed().toList();

            // When
            context
                .getBean(StartLiveSessionUseCase.class)
                .execute(new StartLiveSessionUseCase.Input(anAuditInfo(), aCommandFiltering(methods, paths, statuses)));

            // Then
            var mapper = GraviteeJacksonMapper.getInstance();
            assertThat(latestEvents.storage())
                .singleElement()
                .satisfies(event -> {
                    var payload = payloadOf(event);
                    assertSoftly(softly -> {
                        softly.assertThat(event.getType()).isEqualTo(EventType.PUBLISH_GENERIC_EVENT);
                        softly.assertThat(payload.get("includeBodies").asBoolean()).isTrue();
                        softly.assertThat(payload.get("methods")).isEqualTo(mapper.valueToTree(methods.stream().sorted().toList()));
                        softly.assertThat(payload.get("paths")).isEqualTo(mapper.valueToTree(paths));
                        softly.assertThat(payload.get("statuses")).isEqualTo(mapper.valueToTree(statuses));
                        softly
                            .assertThat(payload.toString().getBytes(StandardCharsets.UTF_8).length)
                            .as("bytes of the payload")
                            .isBetween(MAX_PATHS * MAX_PATH_LENGTH * 3, 256 * 1024);
                    });
                });
        }
    }

    /** What the repository plugin handler does: the SPI appears once the context that uses it is up. */
    @Test
    void should_start_before_the_repository_plugin_registers_its_bean() throws Exception {
        try (var context = parentContext()) {
            // Given
            context.register(GammaLiveSessionsConfiguration.class);
            context.refresh();
            context.getBeanFactory().registerSingleton("liveSessionRepository", spi);

            // When
            context.getBean(StartLiveSessionUseCase.class).execute(new StartLiveSessionUseCase.Input(anAuditInfo(), aCommand()));

            // Then
            assertThat(spi.findAll()).extracting(LiveSession::getId).containsExactly(SESSION_ID);
        }
    }

    @Test
    void should_list_the_sessions_of_an_api_from_the_apim_parent_context() throws Exception {
        try (var context = parentContext()) {
            // Given
            context.register(GammaLiveSessionsConfiguration.class);
            context.refresh();
            context.getBeanFactory().registerSingleton("liveSessionRepository", spi);
            spi.create(LiveSession.builder().id(SESSION_ID).apiId(API_ID).createdAt(new Date()).createdBy(USER_ID).build());

            // When
            var page = context
                .getBean(ListLiveSessionsUseCase.class)
                .execute(new ListLiveSessionsUseCase.Input(ENVIRONMENT_ID, API_ID, 1, 10))
                .page();

            // Then
            assertThat(page.getContent())
                .extracting(listed -> listed.session().id())
                .containsExactly(SESSION_ID);
        }
    }

    @Test
    void should_read_a_session_from_the_apim_parent_context() throws Exception {
        try (var context = parentContext()) {
            // Given
            context.register(GammaLiveSessionsConfiguration.class);
            context.refresh();
            context.getBeanFactory().registerSingleton("liveSessionRepository", spi);
            spi.create(
                LiveSession.builder()
                    .id(SESSION_ID)
                    .environmentId(ENVIRONMENT_ID)
                    .apiId(API_ID)
                    .createdAt(new Date())
                    .createdBy(USER_ID)
                    .build()
            );

            // When
            var read = context.getBean(GetLiveSessionUseCase.class).execute(new GetLiveSessionUseCase.Input(ENVIRONMENT_ID, SESSION_ID));

            // Then
            assertThat(read.session().session().id()).isEqualTo(SESSION_ID);
        }
    }

    /** The whole stop on the beans of the module: the stored row, and the event the gateways read. */
    @Test
    void should_stop_a_session_from_the_apim_parent_context() throws Exception {
        try (var context = parentContext()) {
            // Given
            context.register(GammaLiveSessionsConfiguration.class);
            context.refresh();
            context.getBeanFactory().registerSingleton("liveSessionRepository", spi);
            context.getBean(StartLiveSessionUseCase.class).execute(new StartLiveSessionUseCase.Input(anAuditInfo(), aCommand()));

            // When
            context.getBean(StopLiveSessionUseCase.class).execute(new StopLiveSessionUseCase.Input(anAuditInfo(), SESSION_ID));

            // Then
            assertThat(spi.findById(SESSION_ID)).get().extracting(LiveSession::getStoppedBy).isEqualTo(USER_ID);
            assertThat(latestEvents.storage()).singleElement().extracting(Event::getType).isEqualTo(EventType.UNPUBLISH_GENERIC_EVENT);
        }
    }

    /** The whole rename on the beans of the module: the stored row, and no event for the gateways, which never read the name. */
    @Test
    void should_rename_a_session_from_the_apim_parent_context() throws Exception {
        try (var context = parentContext()) {
            // Given
            context.register(GammaLiveSessionsConfiguration.class);
            context.refresh();
            context.getBeanFactory().registerSingleton("liveSessionRepository", spi);
            context.getBean(StartLiveSessionUseCase.class).execute(new StartLiveSessionUseCase.Input(anAuditInfo(), aCommand()));
            var startEvent = latestEvents.storage().getFirst();

            // When
            var output = context
                .getBean(UpdateLiveSessionUseCase.class)
                .execute(new UpdateLiveSessionUseCase.Input(anAuditInfo(), SESSION_ID, new UpdateLiveSessionCommand("Bug du header")));

            // Then
            assertThat(output.session().session().name()).isEqualTo("Bug du header");
            assertThat(spi.findById(SESSION_ID)).get().extracting(LiveSession::getName).isEqualTo("Bug du header");
            assertThat(latestEvents.storage()).containsExactly(startEvent);
        }
    }

    @Test
    void should_find_a_session_from_the_apim_parent_context() throws Exception {
        try (var context = parentContext()) {
            // Given
            context.register(GammaLiveSessionsConfiguration.class);
            context.refresh();
            context.getBeanFactory().registerSingleton("liveSessionRepository", spi);
            spi.create(
                LiveSession.builder()
                    .id(SESSION_ID)
                    .environmentId(ENVIRONMENT_ID)
                    .apiId(API_ID)
                    .createdAt(new Date())
                    .createdBy(USER_ID)
                    .build()
            );

            // When
            var found = context.getBean(FindLiveSessionUseCase.class).execute(new FindLiveSessionUseCase.Input(ENVIRONMENT_ID, SESSION_ID));

            // Then
            assertThat(found.session().apiId()).isEqualTo(API_ID);
        }
    }

    /** The tracing port comes from {@code GammaTracingConfiguration}, which the rest-api context imports too. */
    @Test
    void should_list_the_calls_of_a_session_from_the_apim_parent_context() throws Exception {
        try (var context = parentContext()) {
            // Given
            context.register(GammaLiveSessionsConfiguration.class);
            context.refresh();
            context.getBeanFactory().registerSingleton("liveSessionRepository", spi);
            context.getBean(StartLiveSessionUseCase.class).execute(new StartLiveSessionUseCase.Input(anAuditInfo(), aCommand()));
            var startedAt = spi.findById(SESSION_ID).orElseThrow().getCreatedAt().toInstant();
            var call = aCall(1).startedAt(startedAt).build();
            tracing.givenLiveSessionCall(ORGANIZATION_ID, ENVIRONMENT_ID, SESSION_ID, API_ID, call);

            // When
            var page = context
                .getBean(ListLiveSessionCallsUseCase.class)
                .execute(new ListLiveSessionCallsUseCase.Input(ORGANIZATION_ID, ENVIRONMENT_ID, SESSION_ID, null, null, 100));

            // Then
            assertThat(page.calls()).containsExactly(call);
        }
    }

    /** The tracing and log ports, and the domain service that assembles the call, come from {@code GammaTracingConfiguration}. */
    @Test
    void should_get_a_call_of_a_session_from_the_apim_parent_context() throws Exception {
        try (var context = parentContext()) {
            // Given
            context.register(GammaLiveSessionsConfiguration.class);
            context.refresh();
            context.getBeanFactory().registerSingleton("liveSessionRepository", spi);
            context.getBean(StartLiveSessionUseCase.class).execute(new StartLiveSessionUseCase.Input(anAuditInfo(), aCommand()));
            var startedAt = spi.findById(SESSION_ID).orElseThrow().getCreatedAt().toInstant();
            var server = serverSpan(CALL_ID).start(startedAt).build();
            tracing.givenSpans(ORGANIZATION_ID, ENVIRONMENT_ID, TRACE_ID, sessionResource(), List.of(server));

            // When
            var call = context
                .getBean(GetLiveSessionCallUseCase.class)
                .execute(new GetLiveSessionCallUseCase.Input(ORGANIZATION_ID, ENVIRONMENT_ID, SESSION_ID, CALL_ID));

            // Then
            assertThat(call.call().spans()).containsExactly(server);
        }
    }

    /** The whole delete on the beans of the module: the stored row is gone, and the event the gateways read is left as it is. */
    @Test
    void should_delete_a_session_from_the_apim_parent_context() throws Exception {
        try (var context = parentContext()) {
            // Given
            context.register(GammaLiveSessionsConfiguration.class);
            context.refresh();
            context.getBeanFactory().registerSingleton("liveSessionRepository", spi);
            context.getBean(StartLiveSessionUseCase.class).execute(new StartLiveSessionUseCase.Input(anAuditInfo(), aCommand()));
            context.getBean(StopLiveSessionUseCase.class).execute(new StopLiveSessionUseCase.Input(anAuditInfo(), SESSION_ID));
            var stopEvent = latestEvents.storage().getFirst();

            // When
            context.getBean(DeleteLiveSessionUseCase.class).execute(new DeleteLiveSessionUseCase.Input(anAuditInfo(), SESSION_ID));

            // Then
            assertThat(spi.findById(SESSION_ID)).isEmpty();
            assertThat(latestEvents.storage()).containsExactly(stopEvent);
        }
    }

    /**
     * How the deletion of an API reaches the live sessions: the services of the rest-api tell the composite, which finds
     * the bean of this configuration among its listeners, the repository plugin registering its SPI after the refresh.
     */
    @Test
    void should_end_and_delete_the_sessions_of_an_api_the_rest_api_deletes() throws Exception {
        try (var context = parentContext()) {
            // Given
            context.register(CompositeApiLifecycleListener.class, GammaLiveSessionsConfiguration.class);
            context.refresh();
            context.getBeanFactory().registerSingleton("liveSessionRepository", spi);
            context.getBean(StartLiveSessionUseCase.class).execute(new StartLiveSessionUseCase.Input(anAuditInfo(), aCommand()));

            // When
            context.getBean(ApiLifecycleNotifier.class).onApiDeleted(API_ID, anAuditInfo());

            // Then
            assertThat(spi.findAll()).isEmpty();
            assertThat(latestEvents.storage()).singleElement().extracting(Event::getType).isEqualTo(EventType.UNPUBLISH_GENERIC_EVENT);
        }
    }

    /** How the stop of an API reaches the live sessions: the same way as its deletion, the sessions staying stored. */
    @Test
    void should_end_the_running_session_of_an_api_the_rest_api_stops() throws Exception {
        try (var context = parentContext()) {
            // Given
            context.register(CompositeApiLifecycleListener.class, GammaLiveSessionsConfiguration.class);
            context.refresh();
            context.getBeanFactory().registerSingleton("liveSessionRepository", spi);
            context.getBean(StartLiveSessionUseCase.class).execute(new StartLiveSessionUseCase.Input(anAuditInfo(), aCommand()));

            // When
            context.getBean(ApiLifecycleNotifier.class).onApiStopped(API_ID, anAuditInfo());

            // Then
            assertThat(spi.findAll()).singleElement().extracting(LiveSession::getStoppedBy).isEqualTo(USER_ID);
            assertThat(latestEvents.storage()).singleElement().extracting(Event::getType).isEqualTo(EventType.UNPUBLISH_GENERIC_EVENT);
        }
    }

    private AnnotationConfigApplicationContext parentContext() {
        var mapper = GraviteeJacksonMapper.getInstance();
        var writer = new GenericEventWriterDomainService(new EventCrudInMemory(), latestEvents, mapper);
        var context = new AnnotationConfigApplicationContext();
        context.registerBean(GenericEventPublicationDomainService.class, () -> new GenericEventPublicationDomainService(writer, mapper));
        context.registerBean(JsonSerializer.class, () -> new JacksonJsonSerializer());
        context.registerBean(ParametersQueryService.class, GammaLiveSessionsConfigurationTest::parameters);
        context.registerBean(ApiCrudService.class, GammaLiveSessionsConfigurationTest::apis);
        context.registerBean(EventLatestQueryService.class, GammaLiveSessionsConfigurationTest::deployments);
        context.registerBean(UserCrudService.class, () -> users);
        context.registerBean(TracingPort.class, () -> tracing);
        context.registerBean(OtelLogPort.class, () -> logs);
        context.registerBean(AssembleTraceDetailDomainService.class);
        context.registerBean(AuditDomainService.class, () ->
            new AuditDomainService(new AuditCrudServiceInMemory(), users, new JacksonJsonDiffProcessor())
        );
        return context;
    }

    private static ParametersQueryServiceInMemory parameters() {
        var parameters = new ParametersQueryServiceInMemory();
        parameters.define(Parameter.builder().key(Key.LIVE_SESSIONS_MAX_DURATION.key()).value("3600000").build());
        return parameters;
    }

    private static ApiCrudServiceInMemory apis() {
        var apis = new ApiCrudServiceInMemory();
        apis.create(ApiFixtures.aProxyApiV4().toBuilder().id(API_ID).environmentId(ENVIRONMENT_ID).build());
        return apis;
    }

    private static EventLatestQueryServiceInMemory deployments() {
        var now = Instant.now().atZone(ZoneOffset.UTC);
        var properties = Map.of(Event.EventProperties.API_ID, API_ID, Event.EventProperties.ID, DEPLOYMENT_ID);
        var deployments = new EventLatestQueryServiceInMemory();
        deployments.initWith(
            List.of(
                Event.builder()
                    .id(API_ID)
                    .type(EventType.PUBLISH_API)
                    .properties(new EnumMap<>(properties))
                    .createdAt(now)
                    .updatedAt(now)
                    .build()
            )
        );
        return deployments;
    }
}
