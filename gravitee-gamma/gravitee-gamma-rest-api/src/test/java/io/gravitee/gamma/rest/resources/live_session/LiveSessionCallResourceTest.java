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
package io.gravitee.gamma.rest.resources.live_session;

import static io.gravitee.common.http.HttpStatusCode.FORBIDDEN_403;
import static io.gravitee.common.http.HttpStatusCode.NOT_FOUND_404;
import static io.gravitee.common.http.HttpStatusCode.OK_200;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionCallTraces.CALL_ID;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionCallTraces.TRACE_ID;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionCallTraces.policySpan;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionCallTraces.preEvent;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionCallTraces.serverSpan;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionCallTraces.sessionResource;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.API_ID;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.SESSION_ID;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.SoftAssertions.assertSoftly;

import com.fasterxml.jackson.databind.JsonNode;
import io.gravitee.gamma.rest.core.tracing.model.SpanStatus;
import io.gravitee.rest.api.model.permissions.RolePermission;
import jakarta.ws.rs.client.WebTarget;
import jakarta.ws.rs.core.Response;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** The acceptance criteria of FOUND-539 on the endpoint; what the call holds is checked on the use case. */
class LiveSessionCallResourceTest extends AbstractLiveSessionResourceTest {

    private Response call(String sessionId, String callId, UnaryOperator<WebTarget> query) {
        return query.apply(rootTarget(sessionId).path("calls").path(callId)).request().get();
    }

    private Response call(String callId) {
        return call(SESSION_ID, callId, target -> target);
    }

    private static void shouldRefuse(Response response, int status, String message) {
        assertThat(response.getStatus()).isEqualTo(status);
        var body = response.readEntity(JsonNode.class);
        assertSoftly(softly -> {
            softly.assertThat(body.path("message").asText()).isEqualTo(message);
            softly.assertThat(body.path("http_status").asInt()).isEqualTo(status);
        });
    }

    private void givenACallWithAStep() {
        fixture.givenACallTrace(
            TRACE_ID,
            List.of(
                serverSpan(CALL_ID).duration(230_000_000L).status(SpanStatus.OK).build(),
                policySpan("a000000000000001", CALL_ID, "REQUEST", "latency", "Wait a little", 10)
                    .events(preEvent("a000000000000001", 10, Map.of("http.request.header.accept", "*/*")))
                    .build()
            )
        );
    }

    @Nested
    class Call {

        @Test
        void should_answer_200_with_the_spans_of_the_call_their_events_and_the_gateway_that_served_it() {
            // Given
            fixture.givenASession(session -> session);
            givenACallWithAStep();

            // When
            var response = call(CALL_ID);

            // Then
            assertThat(response.getStatus()).isEqualTo(OK_200);
            assertThat(response.readEntity(JsonNode.class)).hasToString(
                ("{'traceId':'538a538a538a538a538a538a538a538a','startTimeEpochMs':1796033731123,'durationNanos':230000000," +
                    "'rootServiceName':'gio-apim-gateway','rootOperationName':'GET /pets','status':'ok','spanCount':2,'spans':[" +
                    "{'traceId':'538a538a538a538a538a538a538a538a','spanId':'333f741d5866c4a4','operationName':'GET /pets'," +
                    "'serviceName':'gio-apim-gateway','startTimeEpochMs':1796033731123,'durationNanos':230000000,'status':'ok'," +
                    "'kind':'server','attributes':{'http.method':'GET','http.target':'/pets','http.status_code':'200'," +
                    "'gravitee.request.id':'c0ffee00-1234-4abc-9def-0123456789ab','gravitee.application.id':'1'}," +
                    "'events':[],'payloadLogs':[]}," +
                    "{'traceId':'538a538a538a538a538a538a538a538a','spanId':'a000000000000001','parentSpanId':'333f741d5866c4a4'," +
                    "'operationName':'REQUEST policy-latency','serviceName':'gio-apim-gateway','startTimeEpochMs':1796033731123," +
                    "'durationNanos':1000000,'status':'unset','kind':'internal','attributes':{'gravitee.execution.phase':'request'," +
                    "'gravitee.request.id':'c0ffee00-1234-4abc-9def-0123456789ab','gravitee.policy':'latency'," +
                    "'gravitee.policy.name':'Wait a little','gravitee.policy.trigger.executed':'true'}," +
                    "'events':[{'name':'gravitee.policy.pre','timestampEpochMs':1796033731123," +
                    "'attributes':{'http.request.header.accept':'*/*'}}],'payloadLogs':[]}]," +
                    "'gateway':{'id':'6e0d5c1a-9f4e-4b8e-a5f2-3c2d1b0a9e8f','hostname':'apim-gateway-7d9f8-x2k4q'}}").replace('\'', '"')
            );
        }

        @Test
        void should_answer_a_gateway_that_names_neither_its_instance_nor_its_host_without_them() {
            // Given
            fixture.givenASession(session -> session);
            var resource = new LinkedHashMap<>(sessionResource());
            resource.remove("service.instance.id");
            resource.remove("hostname");
            fixture.givenSpansRecordedBy(resource, TRACE_ID, List.of(serverSpan(CALL_ID).build()));

            // When
            var response = call(CALL_ID);

            // Then
            assertThat(response.getStatus()).isEqualTo(OK_200);
            assertThat(response.readEntity(JsonNode.class).get("gateway")).hasToString("{}");
        }
    }

    @Nested
    class Refusal {

        @Test
        void should_answer_404_for_an_unknown_session() {
            // When
            var response = call("unknown", CALL_ID, target -> target);

            // Then
            shouldRefuse(response, NOT_FOUND_404, "Live session 'unknown' not found");
        }

        /** The caller holds every permission, as an organization admin does. */
        @Test
        void should_answer_404_for_a_session_of_another_environment() {
            // Given
            fixture.givenASession(session -> session.environmentId("another-environment"));
            givenACallWithAStep();

            // When
            var response = call(CALL_ID);

            // Then
            shouldRefuse(response, NOT_FOUND_404, "Live session 'session-id' not found");
        }

        @Test
        void should_answer_404_for_a_span_that_is_not_the_server_span_of_a_call_of_the_session() {
            // Given
            fixture.givenASession(session -> session);
            givenACallWithAStep();

            // When
            var response = call("a000000000000001");

            // Then
            shouldRefuse(response, NOT_FOUND_404, "Live session call 'a000000000000001' not found");
        }

        /** What the response is after the trace retention purge, and with {@code repositories.otel-traces.type: none}. */
        @Test
        void should_answer_404_once_the_traces_are_purged() {
            // Given
            fixture.givenASession(session -> session);

            // When
            var response = call(CALL_ID);

            // Then
            shouldRefuse(response, NOT_FOUND_404, "Live session call '333f741d5866c4a4' not found");
        }
    }

    @Nested
    class Access {

        private void givenTheCallerMayOnlyReadTheSessionsOf(String apiId) {
            givenOnlyReadPermission(RolePermission.API_LIVE_SESSION, apiId);
        }

        /** Nothing else is granted, {@code API_LOG[READ]} included. */
        @Test
        void should_answer_200_with_the_read_permission_on_the_live_sessions_of_the_api_only() {
            // Given
            fixture.givenASession(session -> session);
            givenACallWithAStep();
            givenTheCallerMayOnlyReadTheSessionsOf(API_ID);

            // When
            var response = call(CALL_ID);

            // Then
            assertThat(response.getStatus()).isEqualTo(OK_200);
        }

        @Test
        void should_answer_403_with_the_read_permission_on_the_live_sessions_of_another_api_only() {
            // Given
            fixture.givenASession(session -> session);
            givenACallWithAStep();
            givenTheCallerMayOnlyReadTheSessionsOf("another-api");

            // When
            var response = call(CALL_ID);

            // Then
            assertThat(response.getStatus()).isEqualTo(FORBIDDEN_403);
        }

        @Test
        void should_answer_403_with_the_log_permission_on_the_api_only() {
            // Given
            fixture.givenASession(session -> session);
            givenACallWithAStep();
            givenOnlyReadPermission(RolePermission.API_LOG, API_ID);

            // When
            var response = call(CALL_ID);

            // Then
            assertThat(response.getStatus()).isEqualTo(FORBIDDEN_403);
        }

        /** {@code @Permissions} would check the API of the query, and let it stand for the one of the session. */
        @ParameterizedTest
        @ValueSource(strings = { "api", "apiId" })
        void should_not_let_the_api_of_the_query_stand_for_the_one_of_the_session(String parameter) {
            // Given
            fixture.givenASession(session -> session);
            givenACallWithAStep();
            givenTheCallerMayOnlyReadTheSessionsOf("allowed-api");

            // When
            var response = call(SESSION_ID, CALL_ID, target -> target.queryParam(parameter, "allowed-api"));

            // Then
            assertThat(response.getStatus()).isEqualTo(FORBIDDEN_403);
        }

        @Test
        void should_answer_404_for_an_unknown_session_before_looking_at_the_permission() {
            // Given
            givenTheCallerMayOnlyReadTheSessionsOf("another-api");

            // When
            var response = call("unknown", CALL_ID, target -> target);

            // Then
            assertThat(response.getStatus()).isEqualTo(NOT_FOUND_404);
        }

        @Test
        void should_answer_403_before_looking_for_the_call() {
            // Given
            fixture.givenASession(session -> session);
            givenTheCallerMayOnlyReadTheSessionsOf("another-api");

            // When
            var response = call("not-a-call");

            // Then
            assertThat(response.getStatus()).isEqualTo(FORBIDDEN_403);
        }
    }
}
