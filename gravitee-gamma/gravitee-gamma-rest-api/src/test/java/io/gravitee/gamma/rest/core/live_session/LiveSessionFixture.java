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
package io.gravitee.gamma.rest.core.live_session;

import static io.gravitee.gamma.rest.core.live_session.LiveSessionCallTraces.sessionResource;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.API_ID;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.DEPLOYMENT_ID;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.ENVIRONMENT_ID;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.NOW;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.ORGANIZATION_ID;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.SESSION_ID;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.aCall;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.aCommand;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.aLiveSession;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.anAuditInfo;

import fixtures.core.model.ApiFixtures;
import inmemory.ApiCrudServiceInMemory;
import inmemory.AuditCrudServiceInMemory;
import inmemory.EventLatestQueryServiceInMemory;
import inmemory.UserCrudServiceInMemory;
import io.gravitee.apim.core.api.model.Api;
import io.gravitee.apim.core.audit.domain_service.AuditDomainService;
import io.gravitee.apim.core.event.model.Event;
import io.gravitee.apim.core.user.model.BaseUserEntity;
import io.gravitee.apim.infra.json.jackson.JacksonJsonDiffProcessor;
import io.gravitee.gamma.rest.core.live_session.domain_service.EndLiveSessionDomainService;
import io.gravitee.gamma.rest.core.live_session.domain_service.LiveSessionAuditDomainService;
import io.gravitee.gamma.rest.core.live_session.domain_service.LiveSessionLookupDomainService;
import io.gravitee.gamma.rest.core.live_session.domain_service.LiveSessionUsersDomainService;
import io.gravitee.gamma.rest.core.live_session.domain_service.ValidateLiveSessionDomainService;
import io.gravitee.gamma.rest.core.live_session.inmemory.InMemoryLiveSessionOverlayPort;
import io.gravitee.gamma.rest.core.live_session.inmemory.InMemoryLiveSessionRepository;
import io.gravitee.gamma.rest.core.live_session.inmemory.InMemoryLiveSessionSettingsPort;
import io.gravitee.gamma.rest.core.live_session.model.LiveSession;
import io.gravitee.gamma.rest.core.live_session.use_case.DeleteLiveSessionUseCase;
import io.gravitee.gamma.rest.core.live_session.use_case.FindLiveSessionUseCase;
import io.gravitee.gamma.rest.core.live_session.use_case.GetLiveSessionCallUseCase;
import io.gravitee.gamma.rest.core.live_session.use_case.GetLiveSessionUseCase;
import io.gravitee.gamma.rest.core.live_session.use_case.ListLiveSessionCallsUseCase;
import io.gravitee.gamma.rest.core.live_session.use_case.ListLiveSessionsUseCase;
import io.gravitee.gamma.rest.core.live_session.use_case.SearchLiveSessionsUseCase;
import io.gravitee.gamma.rest.core.live_session.use_case.StartLiveSessionUseCase;
import io.gravitee.gamma.rest.core.live_session.use_case.StopLiveSessionUseCase;
import io.gravitee.gamma.rest.core.live_session.use_case.UpdateLiveSessionUseCase;
import io.gravitee.gamma.rest.core.tracing.domain_service.AssembleTraceDetailDomainService;
import io.gravitee.gamma.rest.core.tracing.inmemory.InMemoryOtelLogPort;
import io.gravitee.gamma.rest.core.tracing.inmemory.InMemoryTracingPort;
import io.gravitee.gamma.rest.core.tracing.model.LiveSessionCall;
import io.gravitee.gamma.rest.core.tracing.model.Span;
import io.gravitee.rest.api.model.EventType;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.UnaryOperator;
import java.util.stream.IntStream;

/** The live session domain, wired to in-memory stores. */
public class LiveSessionFixture {

    public final ApiCrudServiceInMemory apis = new ApiCrudServiceInMemory();
    public final EventLatestQueryServiceInMemory latestEvents = new EventLatestQueryServiceInMemory();
    public final UserCrudServiceInMemory users = new UserCrudServiceInMemory() {
        @Override
        public Set<BaseUserEntity> findBaseUsersByIds(List<String> userIds) {
            userReads.add(userIds);
            if (usersFailure != null) {
                throw usersFailure;
            }
            return super.findBaseUsersByIds(userIds);
        }
    };
    public final AuditCrudServiceInMemory audits = new AuditCrudServiceInMemory();
    public final InMemoryLiveSessionRepository sessions = new InMemoryLiveSessionRepository();
    public final InMemoryLiveSessionOverlayPort overlay = new InMemoryLiveSessionOverlayPort();
    public final InMemoryLiveSessionSettingsPort settings = new InMemoryLiveSessionSettingsPort();
    public final InMemoryTracingPort tracing = new InMemoryTracingPort();
    public final InMemoryOtelLogPort logs = new InMemoryOtelLogPort();

    /** Where {@link #givenACall} and {@link #givenCalls} seed the calls: a resource test reads them in the one of its URL. */
    public String callsOrganizationId = ORGANIZATION_ID;

    /** The ids of each read of the users. */
    public final List<List<String>> userReads = new ArrayList<>();

    private RuntimeException usersFailure;

    public final LiveSessionUsersDomainService liveSessionUsers = new LiveSessionUsersDomainService(users);
    public final LiveSessionLookupDomainService liveSessionLookup = new LiveSessionLookupDomainService(sessions);
    public final LiveSessionAuditDomainService liveSessionAudit = new LiveSessionAuditDomainService(
        new AuditDomainService(audits, users, new JacksonJsonDiffProcessor())
    );
    public final ValidateLiveSessionDomainService validateLiveSession = new ValidateLiveSessionDomainService(
        apis,
        latestEvents,
        sessions,
        settings,
        liveSessionUsers
    );
    public final StartLiveSessionUseCase startLiveSession = new StartLiveSessionUseCase(
        validateLiveSession,
        liveSessionUsers,
        sessions,
        overlay,
        liveSessionAudit
    );

    public final ListLiveSessionsUseCase listLiveSessions = new ListLiveSessionsUseCase(apis, sessions, liveSessionUsers);

    public final SearchLiveSessionsUseCase searchLiveSessions = new SearchLiveSessionsUseCase(apis, sessions, liveSessionUsers);

    public final GetLiveSessionUseCase getLiveSession = new GetLiveSessionUseCase(liveSessionLookup, liveSessionUsers);

    public final FindLiveSessionUseCase findLiveSession = new FindLiveSessionUseCase(liveSessionLookup);

    public final EndLiveSessionDomainService endLiveSession = new EndLiveSessionDomainService(sessions, overlay, liveSessionAudit);

    public final StopLiveSessionUseCase stopLiveSession = new StopLiveSessionUseCase(liveSessionLookup, endLiveSession);

    public final UpdateLiveSessionUseCase updateLiveSession = new UpdateLiveSessionUseCase(
        sessions,
        liveSessionLookup,
        validateLiveSession,
        liveSessionUsers,
        liveSessionAudit
    );

    public final DeleteLiveSessionUseCase deleteLiveSession = new DeleteLiveSessionUseCase(sessions, liveSessionLookup, liveSessionAudit);

    public final ListLiveSessionCallsUseCase listLiveSessionCalls = new ListLiveSessionCallsUseCase(liveSessionLookup, tracing);

    public final GetLiveSessionCallUseCase getLiveSessionCall = new GetLiveSessionCallUseCase(
        liveSessionLookup,
        tracing,
        logs,
        new AssembleTraceDetailDomainService()
    );

    public Api givenAnApi(Api api) {
        return apis.create(api.toBuilder().id(API_ID).environmentId(ENVIRONMENT_ID).build());
    }

    /** A started V4 HTTP proxy the gateways run. */
    public Api givenADeployedApi() {
        return givenADeployedApi(api -> api);
    }

    public Api givenADeployedApi(UnaryOperator<Api> customizer) {
        var api = givenAnApi(customizer.apply(ApiFixtures.aProxyApiV4()));
        givenADeployment(EventType.PUBLISH_API);
        return api;
    }

    /** Deployed like the others: only its environment is not the one of the session. */
    public Api givenADeployedApiOfAnotherEnvironment() {
        var api = apis.create(ApiFixtures.aProxyApiV4().toBuilder().id(API_ID).environmentId("another-environment").build());
        givenADeployment(EventType.PUBLISH_API);
        return api;
    }

    /** The row of the API in the latest events: its id is the one of the API, and the event it copies is a property. */
    public void givenADeployment(EventType type) {
        givenADeployment(type, Map.of(Event.EventProperties.API_ID, API_ID, Event.EventProperties.ID, DEPLOYMENT_ID));
    }

    public void givenADeployment(EventType type, Map<Event.EventProperties, String> properties) {
        latestEvents.initWith(
            List.of(
                Event.builder()
                    .id(API_ID)
                    .type(type)
                    .environments(Set.of(ENVIRONMENT_ID))
                    .properties(new EnumMap<>(properties))
                    .createdAt(NOW.atZone(ZoneOffset.UTC))
                    .updatedAt(NOW.atZone(ZoneOffset.UTC))
                    .build()
            )
        );
    }

    /** A session the use case starts, at the current time. */
    public LiveSession givenAStartedSession() {
        return startLiveSession.execute(new StartLiveSessionUseCase.Input(anAuditInfo(), aCommand())).session().session();
    }

    public LiveSession givenASession(UnaryOperator<LiveSession.LiveSessionBuilder> customizer) {
        return sessions.create(customizer.apply(aLiveSession()).build());
    }

    public void givenAUser(String id, String firstname, String lastname) {
        users.initWith(
            List.of(BaseUserEntity.builder().id(id).organizationId(ORGANIZATION_ID).firstname(firstname).lastname(lastname).build())
        );
    }

    /** Sessions of the API, the last one the newest, each created by a user of its own. */
    public void givenSessions(int count) {
        IntStream.rangeClosed(1, count).forEach(i ->
            givenASession(session -> session.id("session-" + i).createdAt(NOW.plusSeconds(i)).createdBy("user-" + i))
        );
    }

    /** Deleted the way the Management API does it: the row stays, archived. */
    public void givenADeletedUser(String id, String firstname, String lastname) {
        users.initWith(
            List.of(
                BaseUserEntity.builder()
                    .id(id)
                    .organizationId(ORGANIZATION_ID)
                    .firstname(firstname)
                    .lastname(lastname)
                    .status("ARCHIVED")
                    .build()
            )
        );
    }

    /** A call {@link LiveSessionFixtures#SESSION_ID} captured on {@link LiveSessionFixtures#API_ID}. */
    public LiveSessionCall givenACall(LiveSessionCall call) {
        return givenACallOf(SESSION_ID, API_ID, call);
    }

    public LiveSessionCall givenACallOf(String sessionId, String apiId, LiveSessionCall call) {
        return givenACallOf(callsOrganizationId, ENVIRONMENT_ID, sessionId, apiId, call);
    }

    public LiveSessionCall givenACallOf(String organizationId, String environmentId, String sessionId, String apiId, LiveSessionCall call) {
        tracing.givenLiveSessionCall(organizationId, environmentId, sessionId, apiId, call);
        return call;
    }

    /**
     * The calls numbered 1 to {@code count}, from {@link LiveSessionFixtures#aCall(int)}.
     *
     * @return newest first, the order of the list
     */
    public List<LiveSessionCall> givenCalls(int count) {
        return IntStream.rangeClosed(1, count)
            .mapToObj(number -> givenACall(aCall(number).build()))
            .sorted(Comparator.comparing(LiveSessionCall::startedAt).reversed())
            .toList();
    }

    /**
     * The spans of a call {@link LiveSessionFixtures#SESSION_ID} captured on {@link LiveSessionFixtures#API_ID}, recorded by
     * the tracer of the session, each with the events the gateway logged on it.
     */
    public void givenACallTrace(String traceId, List<Span> spans) {
        givenSpansRecordedBy(sessionResource(), traceId, spans);
    }

    /** The spans go to the traces, their events and payload logs to the logs, as the OTel collector splits them. */
    public void givenSpansRecordedBy(Map<String, String> resource, String traceId, List<Span> spans) {
        tracing.givenSpans(
            callsOrganizationId,
            ENVIRONMENT_ID,
            traceId,
            resource,
            spans.stream().map(LiveSessionCallTraces::withoutLogs).toList()
        );
        logs.givenEvents(
            traceId,
            spans
                .stream()
                .flatMap(span -> span.events().stream())
                .toList()
        );
        logs.givenPayloadLogs(
            traceId,
            spans
                .stream()
                .flatMap(span -> span.payloadLogs().stream())
                .toList()
        );
    }

    public void failToReadTheUsers(RuntimeException failure) {
        usersFailure = failure;
    }

    public void givenAMaxDuration(long maxDuration) {
        settings.givenMaxDuration(maxDuration);
    }

    public void reset() {
        apis.reset();
        latestEvents.reset();
        users.reset();
        userReads.clear();
        usersFailure = null;
        audits.reset();
        sessions.reset();
        overlay.reset();
        settings.reset();
        tracing.reset();
        logs.reset();
        callsOrganizationId = ORGANIZATION_ID;
    }
}
