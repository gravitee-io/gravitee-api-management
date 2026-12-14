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
package io.gravitee.gamma.rest.core.live_session.use_case;

import static io.gravitee.gamma.rest.core.live_session.LiveSessionCallTraces.CALL_ID;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionCallTraces.CALL_START;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionCallTraces.GATEWAY_HOSTNAME;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionCallTraces.GATEWAY_ID;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionCallTraces.GATEWAY_SERVICE;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionCallTraces.TRACE_ID;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionCallTraces.aSpan;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionCallTraces.at;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionCallTraces.flowSpan;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionCallTraces.payloadLog;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionCallTraces.phaseSpan;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionCallTraces.policySpan;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionCallTraces.postEvent;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionCallTraces.preEvent;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionCallTraces.securitySpan;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionCallTraces.serverSpan;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionCallTraces.sessionResource;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.API_ID;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.ENVIRONMENT_ID;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.NOW;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.ORGANIZATION_ID;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.SECOND_SESSION_ID;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.SESSION_ID;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.TEN_MINUTES;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.assertj.core.api.SoftAssertions.assertSoftly;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import io.gravitee.gamma.rest.core.live_session.LiveSessionCallTraces;
import io.gravitee.gamma.rest.core.live_session.LiveSessionFixture;
import io.gravitee.gamma.rest.core.live_session.exception.LiveSessionCallNotFoundException;
import io.gravitee.gamma.rest.core.live_session.exception.LiveSessionNotFoundException;
import io.gravitee.gamma.rest.core.tracing.model.LiveSessionCallLocation;
import io.gravitee.gamma.rest.core.tracing.model.Span;
import io.gravitee.gamma.rest.core.tracing.model.SpanEvent;
import io.gravitee.gamma.rest.core.tracing.model.SpanKind;
import io.gravitee.gamma.rest.core.tracing.model.SpanStatus;
import io.gravitee.gamma.rest.core.tracing.model.TraceDetail;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/** The acceptance criteria of FOUND-539, on the spans and events as the gateway writes them. */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class GetLiveSessionCallUseCaseTest {

    private static final String OTHER_CALL_ID = "444f741d5866c4a4";
    /** The span the client opened before it sent its calls with a {@code traceparent}: the gateway never stores it. */
    private static final String CLIENT_SPAN_ID = "c11e47c11e47c11e";

    private final LiveSessionFixture fixture = new LiveSessionFixture();

    private GetLiveSessionCallUseCase.Output get(String sessionId, String callId) {
        return fixture.getLiveSessionCall.execute(new GetLiveSessionCallUseCase.Input(ORGANIZATION_ID, ENVIRONMENT_ID, sessionId, callId));
    }

    private GetLiveSessionCallUseCase.Output get(String callId) {
        return get(SESSION_ID, callId);
    }

    /** The resource of the tracer a gateway opens for the API, outside a session. */
    private static final Map<String, String> RESOURCE_OF_THE_API_OUTSIDE_A_SESSION = resourceWithout("gravitee.live_session.id");

    private static Map<String, String> resourceWithout(String key) {
        var resource = new LinkedHashMap<>(sessionResource());
        resource.remove(key);
        return resource;
    }

    private static Map<String, String> attributes(String... keysAndValues) {
        var attributes = new LinkedHashMap<String, String>();
        for (int i = 0; i < keysAndValues.length; i += 2) {
            attributes.put(keysAndValues[i], keysAndValues[i + 1]);
        }
        return attributes;
    }

    /** A call under the span of the client whose 1000 spans start in the millisecond of {@link LiveSessionCallTraces#CALL_START}. */
    private static List<Span> aCallOf1000SpansInItsFirstMillisecond(String serverSpanId) {
        return Stream.concat(
            Stream.of(serverSpan(serverSpanId).parent(CLIENT_SPAN_ID).duration(1_000_000L).build()),
            IntStream.range(1, 1000).mapToObj(i -> aSpan("%016x".formatted(i)).parent(serverSpanId).start(at(i)).build())
        ).toList();
    }

    @Nested
    class Call {

        @Test
        void should_return_the_spans_of_the_call_with_their_events_its_summary_read_on_its_server_span_and_its_gateway() {
            // Given
            fixture.givenASession(session -> session);
            var server = serverSpan(CALL_ID).duration(230_000_000L).status(SpanStatus.OK).build();
            var policy = policySpan("a000000000000001", CALL_ID, "REQUEST", "latency", "Wait a little", 10)
                .events(
                    preEvent("a000000000000001", 10, attributes("http.request.header.accept", "*/*")),
                    postEvent("a000000000000001", 20, attributes("http.request.header.accept", "*/*"))
                )
                .build();
            fixture.givenACallTrace(TRACE_ID, List.of(server, policy));

            // When
            var call = get(CALL_ID);

            // Then
            assertThat(call).isEqualTo(
                new GetLiveSessionCallUseCase.Output(
                    new TraceDetail(
                        TRACE_ID,
                        CALL_START,
                        230_000_000L,
                        GATEWAY_SERVICE,
                        "GET /pets",
                        SpanStatus.OK,
                        2,
                        List.of(server, policy)
                    ),
                    new LiveSessionCallLocation.Gateway(GATEWAY_ID, GATEWAY_HOSTNAME)
                )
            );
        }

        /** The client sent both calls with the same {@code traceparent}: each server span keeps the client span as parent. */
        @Test
        void should_return_only_the_spans_and_events_of_the_call_when_the_trace_holds_two_calls() {
            // Given
            fixture.givenASession(session -> session);
            var first = List.of(
                serverSpan(CALL_ID).parent(CLIENT_SPAN_ID).build(),
                policySpan("a000000000000001", CALL_ID, "REQUEST", "latency", "Wait a little", 10)
                    .events(preEvent("a000000000000001", 10, attributes("http.request.header.x-call", "first")))
                    .build()
            );
            var second = List.of(
                serverSpan(OTHER_CALL_ID).parent(CLIENT_SPAN_ID).start(at(5_000)).build(),
                policySpan("b000000000000001", OTHER_CALL_ID, "REQUEST", "latency", "Wait a little", 5_010)
                    .events(preEvent("b000000000000001", 5_010, attributes("http.request.header.x-call", "second")))
                    .build()
            );
            fixture.givenACallTrace(TRACE_ID, Stream.concat(first.stream(), second.stream()).toList());

            // When
            var call = get(CALL_ID).call();

            // Then
            assertSoftly(softly -> {
                softly.assertThat(call.spans()).as("spans").containsExactlyElementsOf(first);
                softly.assertThat(call.spanCount()).as("span count").isEqualTo(2);
                softly.assertThat(call.startTime()).as("start").isEqualTo(CALL_START);
                softly.assertThat(call.spans().getFirst().parentSpanId()).as("parent of the call").isEqualTo(CLIENT_SPAN_ID);
            });
        }

        @Test
        void should_leave_out_the_spans_a_traced_backend_recorded_in_the_trace_of_the_call() {
            // Given
            fixture.givenASession(session -> session);
            var gateway = List.of(
                serverSpan(CALL_ID).build(),
                aSpan("a000000000000001").parent(CALL_ID).name("endpoint-invoker").start(at(10)).build(),
                aSpan("a000000000000002").parent("a000000000000001").name("GET").kind(SpanKind.CLIENT).start(at(20)).build()
            );
            fixture.givenACallTrace(TRACE_ID, gateway);
            fixture.givenSpansRecordedBy(
                Map.of("service.name", "petstore"),
                TRACE_ID,
                List.of(
                    aSpan("f000000000000001")
                        .parent("a000000000000002")
                        .name("GET /pets")
                        .kind(SpanKind.SERVER)
                        .service("petstore")
                        .start(at(30))
                        .build(),
                    aSpan("f000000000000002").parent("f000000000000001").name("SELECT pets").service("petstore").start(at(40)).build()
                )
            );

            // When
            var call = get(CALL_ID).call();

            // Then
            assertThat(call.spans()).containsExactlyElementsOf(gateway);
        }

        /** The traces sort on whole milliseconds: the two response flows of the organization often start in the same one. */
        @Test
        void should_sort_the_spans_started_in_the_same_millisecond_by_their_precise_start() {
            // Given
            fixture.givenASession(session -> session);
            var server = serverSpan(CALL_ID).build();
            var phase = phaseSpan("a000000000000001", CALL_ID, "Response", 5_000).build();
            var firstFlow = flowSpan("a000000000000002", "a000000000000001", "RESPONSE", "organization-add-headers", 5_100).build();
            var secondFlow = flowSpan("a000000000000003", "a000000000000001", "RESPONSE", "organization-check-headers", 5_300).build();
            fixture.givenACallTrace(TRACE_ID, List.of(server, phase, secondFlow, firstFlow));

            // When
            var call = get(CALL_ID).call();

            // Then
            assertThat(call.spans()).containsExactly(server, phase, firstFlow, secondFlow);
        }

        @Test
        void should_answer_the_status_error_when_a_span_of_the_call_is_in_error() {
            // Given
            fixture.givenASession(session -> session);
            fixture.givenACallTrace(
                TRACE_ID,
                List.of(
                    serverSpan(CALL_ID).status(SpanStatus.OK).build(),
                    aSpan("a000000000000001").parent(CALL_ID).status(SpanStatus.ERROR).start(at(10)).build()
                )
            );

            // When
            var call = get(CALL_ID).call();

            // Then
            assertThat(call.status()).isEqualTo(SpanStatus.ERROR);
        }

        @Test
        void should_answer_the_status_of_the_server_span_when_only_another_call_of_the_trace_is_in_error() {
            // Given
            fixture.givenASession(session -> session);
            fixture.givenACallTrace(
                TRACE_ID,
                List.of(
                    serverSpan(CALL_ID).parent(CLIENT_SPAN_ID).status(SpanStatus.OK).build(),
                    serverSpan(OTHER_CALL_ID).parent(CLIENT_SPAN_ID).start(at(5_000)).status(SpanStatus.ERROR).build()
                )
            );

            // When
            var call = get(CALL_ID).call();

            // Then
            assertThat(call.status()).isEqualTo(SpanStatus.OK);
        }

        /** The gateway writes the environment and the API on the resource of the events, which the log search does not read. */
        @Test
        void should_return_the_events_whose_attributes_carry_neither_the_environment_nor_the_api() {
            // Given
            fixture.givenASession(session -> session);
            var pre = preEvent("a000000000000001", 10, attributes("http.request.header.accept", "*/*"));
            var post = postEvent(
                "a000000000000001",
                20,
                attributes("http.request.header.accept", "*/*", "http.request.header.x-pet", "cat")
            );
            fixture.givenACallTrace(
                TRACE_ID,
                List.of(
                    serverSpan(CALL_ID).build(),
                    policySpan("a000000000000001", CALL_ID, "REQUEST", "add-header", "Add the pet header", 10).events(pre, post).build()
                )
            );

            // When
            var call = get(CALL_ID).call();

            // Then
            assertSoftly(softly -> {
                softly.assertThat(call.spans().get(1).events()).as("events").containsExactly(pre, post);
                softly.assertThat(fixture.logs.lastAttributeFilters()).as("filters of the log search").isEmpty();
            });
        }

        /** The logs and the traces are two data streams, each with its own retention. */
        @Test
        void should_return_the_spans_without_events_once_the_logs_are_purged() {
            // Given
            fixture.givenASession(session -> session);
            var spans = List.of(
                serverSpan(CALL_ID).build(),
                policySpan("a000000000000001", CALL_ID, "REQUEST", "latency", "Wait a little", 10)
                    .events(preEvent("a000000000000001", 10, attributes("http.request.header.accept", "*/*")))
                    .build()
            );
            fixture.givenACallTrace(TRACE_ID, spans);
            fixture.logs.reset();

            // When
            var call = get(CALL_ID).call();

            // Then
            assertThat(call.spans()).containsExactlyElementsOf(spans.stream().map(LiveSessionCallTraces::withoutLogs).toList());
        }

        @Test
        void should_return_a_gateway_that_names_neither_its_instance_nor_its_host() {
            // Given
            fixture.givenASession(session -> session);
            var resource = new LinkedHashMap<>(sessionResource());
            resource.remove("service.instance.id");
            resource.remove("hostname");
            fixture.givenSpansRecordedBy(resource, TRACE_ID, List.of(serverSpan(CALL_ID).build()));

            // When
            var gateway = get(CALL_ID).gateway();

            // Then
            assertThat(gateway).isEqualTo(new LiveSessionCallLocation.Gateway(null, null));
        }

        /** The spans of the trace are read on the resource of the session, not only on the one of its API. */
        @Test
        void should_leave_out_a_span_under_the_call_recorded_outside_the_session() {
            // Given
            fixture.givenASession(session -> session);
            var call = List.of(serverSpan(CALL_ID).build());
            fixture.givenACallTrace(TRACE_ID, call);
            fixture.givenSpansRecordedBy(
                RESOURCE_OF_THE_API_OUTSIDE_A_SESSION,
                TRACE_ID,
                List.of(policySpan("a000000000000001", CALL_ID, "REQUEST", "latency", "Wait a little", 10).build())
            );

            // When
            var spans = get(CALL_ID).call().spans();

            // Then
            assertThat(spans).containsExactlyElementsOf(call);
        }

        /** Two documents of one span can name different parents: the walk under the call still ends. */
        @Test
        void should_return_each_span_once_when_two_spans_under_the_call_name_each_other_as_parent() {
            // Given
            fixture.givenASession(session -> session);
            var server = serverSpan(CALL_ID).build();
            var first = aSpan("a000000000000001").parent(CALL_ID).start(at(10)).build();
            var second = aSpan("a000000000000002").parent("a000000000000001").start(at(20)).build();
            var firstAgain = aSpan("a000000000000001").parent("a000000000000002").start(at(10)).build();
            fixture.givenACallTrace(TRACE_ID, List.of(server, first, second, firstAgain));

            // When
            var spans = assertTimeoutPreemptively(Duration.ofSeconds(5), () -> get(CALL_ID).call().spans());

            // Then
            assertThat(spans).containsExactly(server, first, second);
        }

        /** A client that propagates its {@code traceparent} puts every call in one trace: the spans are read in the call's window. */
        @Test
        void should_return_the_whole_call_past_the_first_1000_spans_of_a_trace_of_successive_calls() {
            // Given
            fixture.givenASession(session -> session);
            fixture.givenACallTrace(TRACE_ID, aCallOf1000SpansInItsFirstMillisecond(OTHER_CALL_ID));
            var call = List.of(
                serverSpan(CALL_ID).parent(CLIENT_SPAN_ID).start(at(5_000)).build(),
                policySpan("b000000000000001", CALL_ID, "REQUEST", "latency", "Wait a little", 5_010)
                    .events(preEvent("b000000000000001", 5_010, attributes("http.request.header.accept", "*/*")))
                    .build()
            );
            fixture.givenACallTrace(TRACE_ID, call);

            // When
            var spans = get(CALL_ID).call().spans();

            // Then
            assertThat(spans).containsExactlyElementsOf(call);
        }

        /** The logs are read from the start of the call, so the records of the calls before it do not fill the search. */
        @Test
        void should_return_the_events_of_the_call_when_an_earlier_call_of_its_trace_logged_5000_records() {
            // Given
            fixture.givenASession(session -> session);
            var earlierEvents = IntStream.range(0, 5000)
                .mapToObj(i -> new SpanEvent(OTHER_CALL_ID, "gravitee.policy.pre", CALL_START.plusNanos(i), Map.of()))
                .toArray(SpanEvent[]::new);
            fixture.givenACallTrace(
                TRACE_ID,
                List.of(serverSpan(OTHER_CALL_ID).parent(CLIENT_SPAN_ID).duration(1_000_000L).events(earlierEvents).build())
            );
            var call = List.of(
                serverSpan(CALL_ID).parent(CLIENT_SPAN_ID).start(at(5_000)).build(),
                policySpan("b000000000000001", CALL_ID, "REQUEST", "latency", "Wait a little", 5_010)
                    .events(
                        preEvent("b000000000000001", 5_010, attributes("http.request.header.accept", "*/*")),
                        postEvent("b000000000000001", 5_020, attributes("http.request.header.accept", "*/*"))
                    )
                    .build()
            );
            fixture.givenACallTrace(TRACE_ID, call);

            // When
            var spans = get(CALL_ID).call().spans();

            // Then
            assertThat(spans).containsExactlyElementsOf(call);
        }

        /** A record stamped in whole milliseconds, in the one the server span starts in, comes before the span's precise start. */
        @Test
        void should_return_a_payload_log_stamped_at_the_whole_millisecond_the_call_starts_in() {
            // Given
            fixture.givenASession(session -> session);
            var server = serverSpan(CALL_ID).start(at(456)).payloadLogs(payloadLog(CALL_ID, CALL_START, "{\"pet\":\"cat\"}")).build();
            fixture.givenACallTrace(TRACE_ID, List.of(server));

            // When
            var spans = get(CALL_ID).call().spans();

            // Then
            assertThat(spans).containsExactly(server);
        }

        /** The reporter can write a payload log once the response is sent: the logs are read with no end. */
        @Test
        void should_return_a_payload_log_written_after_the_response() {
            // Given
            fixture.givenASession(session -> session);
            var server = serverSpan(CALL_ID)
                .duration(230_000_000L)
                .payloadLogs(payloadLog(CALL_ID, CALL_START.plusMillis(1_000), "{\"pets\":[]}"))
                .build();
            fixture.givenACallTrace(TRACE_ID, List.of(server));

            // When
            var spans = get(CALL_ID).call().spans();

            // Then
            assertThat(spans).containsExactly(server);
        }

        @Test
        void should_read_the_whole_trace_and_all_its_logs_when_the_start_of_the_call_cannot_be_read() {
            // Given
            fixture.givenASession(session -> session);
            var call = List.of(
                serverSpan(CALL_ID).start(null).build(),
                policySpan("a000000000000001", CALL_ID, "REQUEST", "latency", "Wait a little", 10)
                    .events(preEvent("a000000000000001", 10, attributes("http.request.header.accept", "*/*")))
                    .build(),
                aSpan("a000000000000002").parent(CALL_ID).start(at(300_000_000)).build()
            );
            fixture.givenACallTrace(TRACE_ID, call);

            // When
            var spans = get(CALL_ID).call().spans();

            // Then
            assertThat(spans).containsExactlyInAnyOrderElementsOf(call);
        }
    }

    /** Every span, attribute and event the gateway wrote for the call comes back as it is. */
    @Nested
    class GatewaySteps {

        static Stream<Arguments> steps() {
            return Stream.of(
                Arguments.of("organization flows and their policies", organizationFlows()),
                Arguments.of("API flows and their policies", apiFlows()),
                Arguments.of("a plan flow and the security of the plans", planFlow()),
                Arguments.of("a shared policy group and the policies it runs", sharedPolicyGroup()),
                Arguments.of("a shared policy group skipped by its condition", skippedSharedPolicyGroup()),
                Arguments.of("bodies captured, rewritten and unchanged", capturedBodies()),
                Arguments.of("bodies truncated, binary and not captured", bodyMarkers()),
                Arguments.of("a session without bodies", headersOnly()),
                Arguments.of("policies whose condition is true and false", conditions()),
                Arguments.of("a policy that interrupts the call", interruption())
            );
        }

        @ParameterizedTest(name = "{0}")
        @MethodSource("steps")
        void should_return_every_span_attribute_and_event_of_the_call_unchanged(String steps, List<Span> spans) {
            // Given
            fixture.givenASession(session -> session);
            fixture.givenACallTrace(TRACE_ID, spans);

            // When
            var call = get(CALL_ID).call();

            // Then
            assertSoftly(softly -> {
                softly.assertThat(call.spans()).as("spans").containsExactlyElementsOf(spans);
                softly.assertThat(call.spanCount()).as("span count").isEqualTo(spans.size());
            });
        }

        private static List<Span> organizationFlows() {
            return List.of(
                serverSpan(CALL_ID).build(),
                phaseSpan("a000000000000001", CALL_ID, "Request", 10).build(),
                flowSpan("a000000000000002", "a000000000000001", "REQUEST", "organization-add-headers", 20).build(),
                policySpan("a000000000000003", "a000000000000002", "REQUEST", "add-header", "Add the organization header", 30)
                    .events(
                        preEvent(
                            "a000000000000003",
                            30,
                            attributes("http.request.header.accept", "*/*", "http.request.header.host", "localhost:8082")
                        ),
                        postEvent(
                            "a000000000000003",
                            40,
                            attributes(
                                "http.request.header.accept",
                                "*/*",
                                "http.request.header.host",
                                "localhost:8082",
                                "http.request.header.x-organization",
                                "acme"
                            )
                        )
                    )
                    .build(),
                phaseSpan("a000000000000004", CALL_ID, "Response", 500).build(),
                flowSpan("a000000000000005", "a000000000000004", "RESPONSE", "organization-add-headers", 510).build(),
                policySpan("a000000000000006", "a000000000000005", "RESPONSE", "add-header", "Add the organization header", 520)
                    .events(
                        preEvent("a000000000000006", 520, attributes("http.response.header.content-type", "application/json")),
                        postEvent(
                            "a000000000000006",
                            530,
                            attributes(
                                "http.response.header.content-type",
                                "application/json",
                                "http.response.header.x-organization",
                                "acme"
                            )
                        )
                    )
                    .build()
            );
        }

        private static List<Span> apiFlows() {
            return List.of(
                serverSpan(CALL_ID).build(),
                phaseSpan("a000000000000001", CALL_ID, "Request", 10).build(),
                flowSpan("a000000000000002", "a000000000000001", "REQUEST", "api-flow-1", 20).build(),
                policySpan("a000000000000003", "a000000000000002", "REQUEST", "latency", "Wait a little", 30)
                    .attribute("gravitee.policy.description", "Slows the call down")
                    .events(
                        preEvent("a000000000000003", 30, attributes("http.request.header.accept", "*/*")),
                        postEvent("a000000000000003", 40, attributes("http.request.header.accept", "*/*"))
                    )
                    .build(),
                aSpan("a000000000000004").parent(CALL_ID).name("endpoint-invoker").start(at(100)).build(),
                aSpan("a000000000000005").parent("a000000000000004").name("GET").kind(SpanKind.CLIENT).start(at(110)).build(),
                phaseSpan("a000000000000006", CALL_ID, "Response", 500).build(),
                flowSpan("a000000000000007", "a000000000000006", "RESPONSE", "api-flow-1", 510).build(),
                policySpan("a000000000000008", "a000000000000007", "RESPONSE", "latency", "Wait a little", 520)
                    .events(
                        preEvent("a000000000000008", 520, attributes("http.response.header.content-type", "application/json")),
                        postEvent("a000000000000008", 530, attributes("http.response.header.content-type", "application/json"))
                    )
                    .build()
            );
        }

        private static List<Span> planFlow() {
            return List.of(
                serverSpan(CALL_ID).build(),
                securitySpan("a000000000000001", CALL_ID, "keyless", 10).build(),
                phaseSpan("a000000000000002", CALL_ID, "Request", 20).build(),
                flowSpan("a000000000000003", "a000000000000002", "REQUEST", "plan-keyless-flow", 30).build(),
                policySpan("a000000000000004", "a000000000000003", "REQUEST", "transform-headers", "Tag the plan", 40)
                    .events(
                        preEvent("a000000000000004", 40, attributes("http.request.header.accept", "*/*")),
                        postEvent(
                            "a000000000000004",
                            50,
                            attributes("http.request.header.accept", "*/*", "http.request.header.x-plan", "keyless")
                        )
                    )
                    .build()
            );
        }

        private static List<Span> sharedPolicyGroup() {
            return List.of(
                serverSpan(CALL_ID).build(),
                phaseSpan("a000000000000001", CALL_ID, "Request", 10).build(),
                flowSpan("a000000000000002", "a000000000000001", "REQUEST", "api-flow-1", 20).build(),
                policySpan("a000000000000003", "a000000000000002", "REQUEST", "shared-policy-group-policy", "Run the security checks", 30)
                    .attribute("gravitee.shared_policy_group.id", "spg-step-identity")
                    .attribute("gravitee.shared_policy_group.name", "Security checks")
                    .attribute("gravitee.shared_policy_group.version", "3")
                    .events(
                        preEvent("a000000000000003", 30, attributes("http.request.header.accept", "*/*")),
                        postEvent(
                            "a000000000000003",
                            60,
                            attributes("http.request.header.accept", "*/*", "http.request.header.x-group", "checked")
                        )
                    )
                    .build(),
                policySpan("a000000000000004", "a000000000000003", "REQUEST", "transform-headers", "Add the group header", 40)
                    .events(
                        preEvent("a000000000000004", 40, attributes("http.request.header.accept", "*/*")),
                        postEvent(
                            "a000000000000004",
                            50,
                            attributes("http.request.header.accept", "*/*", "http.request.header.x-group", "checked")
                        )
                    )
                    .build()
            );
        }

        private static List<Span> skippedSharedPolicyGroup() {
            return List.of(
                serverSpan(CALL_ID).build(),
                phaseSpan("a000000000000001", CALL_ID, "Request", 10).build(),
                flowSpan("a000000000000002", "a000000000000001", "REQUEST", "api-flow-1", 20).build(),
                policySpan(
                    "a000000000000003",
                    "a000000000000002",
                    "REQUEST",
                    "shared-policy-group-policy",
                    "Run the security checks on demand",
                    30
                )
                    .attribute("gravitee.policy.trigger.executed", "false")
                    .attribute("gravitee.policy.trigger.condition", "{#request.headers['X-Check'] != null}")
                    .attribute("gravitee.shared_policy_group.id", "spg-step-identity")
                    .attribute("gravitee.shared_policy_group.name", "Security checks")
                    .attribute("gravitee.shared_policy_group.version", "3")
                    .build()
            );
        }

        private static List<Span> capturedBodies() {
            return List.of(
                serverSpan(CALL_ID).build(),
                phaseSpan("a000000000000001", CALL_ID, "Request", 10).build(),
                flowSpan("a000000000000002", "a000000000000001", "REQUEST", "organization-add-headers", 20).build(),
                policySpan("a000000000000003", "a000000000000002", "REQUEST", "add-header", "Add the organization header", 30)
                    .events(
                        preEvent(
                            "a000000000000003",
                            30,
                            attributes(
                                "http.request.header.content-type",
                                "application/json",
                                "http.request.body",
                                "{\"name\":\"original request\"}"
                            )
                        ),
                        postEvent(
                            "a000000000000003",
                            40,
                            attributes("http.request.header.content-type", "application/json", "http.body.unchanged", "true")
                        )
                    )
                    .build(),
                flowSpan("a000000000000004", "a000000000000001", "REQUEST", "api-flow-1", 50).build(),
                policySpan("a000000000000005", "a000000000000004", "REQUEST", "assign-content", "Rewrite the request", 60)
                    .events(
                        preEvent(
                            "a000000000000005",
                            60,
                            attributes("http.request.header.content-type", "application/json", "http.body.unchanged", "true")
                        ),
                        postEvent(
                            "a000000000000005",
                            70,
                            attributes("http.request.header.content-type", "application/json", "http.request.body", "rewritten request")
                        )
                    )
                    .build(),
                phaseSpan("a000000000000006", CALL_ID, "Response", 500).build(),
                flowSpan("a000000000000007", "a000000000000006", "RESPONSE", "api-flow-1", 510).build(),
                policySpan("a000000000000008", "a000000000000007", "RESPONSE", "assign-content", "Rewrite the response", 520)
                    .events(
                        preEvent(
                            "a000000000000008",
                            520,
                            attributes(
                                "http.response.header.content-type",
                                "application/json",
                                "http.response.body",
                                "{\"name\":\"response from backend\"}"
                            )
                        ),
                        postEvent(
                            "a000000000000008",
                            530,
                            attributes("http.response.header.content-type", "application/json", "http.response.body", "rewritten response")
                        )
                    )
                    .build()
            );
        }

        private static List<Span> bodyMarkers() {
            return List.of(
                serverSpan(CALL_ID).build(),
                phaseSpan("a000000000000001", CALL_ID, "Request", 10).build(),
                flowSpan("a000000000000002", "a000000000000001", "REQUEST", "api-flow-1", 20).build(),
                policySpan("a000000000000003", "a000000000000002", "REQUEST", "latency", "Wait a little", 30)
                    .events(
                        preEvent(
                            "a000000000000003",
                            30,
                            attributes(
                                "http.request.header.content-type",
                                "application/json",
                                "http.request.body",
                                "{\"name\":\"a large",
                                "http.body.truncated",
                                "true",
                                "http.request.body.size",
                                "2048"
                            )
                        ),
                        postEvent(
                            "a000000000000003",
                            40,
                            attributes("http.request.header.content-type", "application/json", "http.body.unchanged", "true")
                        )
                    )
                    .build(),
                policySpan("a000000000000004", "a000000000000002", "REQUEST", "add-header", "Tag the image", 50)
                    .events(
                        preEvent(
                            "a000000000000004",
                            50,
                            attributes("http.request.header.content-type", "image/png", "http.body.binary", "true")
                        ),
                        postEvent(
                            "a000000000000004",
                            60,
                            attributes("http.request.header.content-type", "image/png", "http.body.binary", "true")
                        )
                    )
                    .build(),
                policySpan("a000000000000005", "a000000000000002", "REQUEST", "transform-headers", "Tag the upload", 70)
                    .events(
                        preEvent(
                            "a000000000000005",
                            70,
                            attributes(
                                "http.request.header.content-type",
                                "application/json",
                                "http.body.size_declared",
                                "4096",
                                "http.body.not_captured",
                                "true"
                            )
                        ),
                        postEvent(
                            "a000000000000005",
                            80,
                            attributes(
                                "http.request.header.content-type",
                                "application/json",
                                "http.body.size_declared",
                                "4096",
                                "http.body.not_captured",
                                "true"
                            )
                        )
                    )
                    .build()
            );
        }

        private static List<Span> headersOnly() {
            return List.of(
                serverSpan(CALL_ID).build(),
                phaseSpan("a000000000000001", CALL_ID, "Request", 10).build(),
                flowSpan("a000000000000002", "a000000000000001", "REQUEST", "api-flow-1", 20).build(),
                policySpan("a000000000000003", "a000000000000002", "REQUEST", "assign-content", "Rewrite the request", 30)
                    .events(
                        preEvent("a000000000000003", 30, attributes("http.request.header.content-type", "application/json")),
                        postEvent("a000000000000003", 40, attributes("http.request.header.content-type", "application/json"))
                    )
                    .build()
            );
        }

        private static List<Span> conditions() {
            return List.of(
                serverSpan(CALL_ID).build(),
                phaseSpan("a000000000000001", CALL_ID, "Request", 10).build(),
                flowSpan("a000000000000002", "a000000000000001", "REQUEST", "api-flow-1", 20).build(),
                policySpan("a000000000000003", "a000000000000002", "REQUEST", "add-header", "Tag the debug calls", 30)
                    .attribute("gravitee.policy.trigger.condition", "{#request.headers['X-Debug'] != null}")
                    .events(
                        preEvent("a000000000000003", 30, attributes("http.request.header.x-debug", "on")),
                        postEvent(
                            "a000000000000003",
                            40,
                            attributes("http.request.header.x-debug", "on", "http.request.header.x-tagged", "debug")
                        )
                    )
                    .build(),
                policySpan("a000000000000004", "a000000000000002", "REQUEST", "latency", "Slow the mobile calls down", 50)
                    .attribute("gravitee.policy.trigger.condition", "{#request.headers['X-Mobile'] != null}")
                    .attribute("gravitee.policy.trigger.executed", "false")
                    .build()
            );
        }

        /** Nothing runs after the policy: no post event, no endpoint, no response flow. */
        private static List<Span> interruption() {
            return List.of(
                serverSpan(CALL_ID).attribute("http.status_code", "400").build(),
                phaseSpan("a000000000000001", CALL_ID, "Request", 10).build(),
                flowSpan("a000000000000002", "a000000000000001", "REQUEST", "api-flow-1", 20).build(),
                policySpan("a000000000000003", "a000000000000002", "REQUEST", "read-body-then-interrupt", "Reject the call", 30)
                    .status(SpanStatus.ERROR)
                    .attribute("gravitee.execution-failure.key", "CALL_REJECTED")
                    .attribute("gravitee.execution-failure.status-code", "400")
                    .attribute("gravitee.execution-failure.content-type", "application/json")
                    .events(preEvent("a000000000000003", 30, attributes("http.request.header.accept", "*/*")))
                    .build()
            );
        }
    }

    @Nested
    class NotFound {

        private void shouldNotFindTheCall(String callId) {
            var thrown = catchThrowable(() -> get(callId));

            assertThat(thrown)
                .isInstanceOf(LiveSessionCallNotFoundException.class)
                .hasMessage("Live session call '" + callId + "' not found");
        }

        @Test
        void should_not_find_the_call_of_an_unknown_session() {
            // When
            var thrown = catchThrowable(() -> get("unknown", CALL_ID));

            // Then
            assertThat(thrown).isInstanceOf(LiveSessionNotFoundException.class).hasMessage("Live session 'unknown' not found");
        }

        @Test
        void should_not_find_the_call_of_a_session_of_another_environment() {
            // Given
            fixture.givenASession(session -> session.environmentId("another-environment"));
            fixture.givenACallTrace(TRACE_ID, List.of(serverSpan(CALL_ID).build()));

            // When
            var thrown = catchThrowable(() -> get(CALL_ID));

            // Then
            assertThat(thrown).isInstanceOf(LiveSessionNotFoundException.class);
        }

        @Test
        void should_not_find_a_call_of_the_api_traced_outside_the_session() {
            // Given
            fixture.givenASession(session -> session);
            fixture.givenSpansRecordedBy(RESOURCE_OF_THE_API_OUTSIDE_A_SESSION, TRACE_ID, List.of(serverSpan(CALL_ID).build()));

            // Then
            shouldNotFindTheCall(CALL_ID);
        }

        @Test
        void should_not_find_a_call_of_another_session_or_of_another_api() {
            // Given
            fixture.givenASession(session -> session);
            fixture.givenSpansRecordedBy(sessionResource(SECOND_SESSION_ID, API_ID), TRACE_ID, List.of(serverSpan(CALL_ID).build()));
            fixture.givenSpansRecordedBy(sessionResource(SESSION_ID, "another-api"), TRACE_ID, List.of(serverSpan(OTHER_CALL_ID).build()));

            // Then
            shouldNotFindTheCall(CALL_ID);
            shouldNotFindTheCall(OTHER_CALL_ID);
        }

        @Test
        void should_not_find_a_span_of_the_call_that_is_not_its_server_span() {
            // Given
            fixture.givenASession(session -> session);
            fixture.givenACallTrace(
                TRACE_ID,
                List.of(
                    serverSpan(CALL_ID).build(),
                    policySpan("a000000000000001", CALL_ID, "REQUEST", "latency", "Wait a little", 10).build()
                )
            );

            // Then
            shouldNotFindTheCall("a000000000000001");
        }

        @Test
        void should_not_find_a_call_started_outside_the_session() {
            // Given
            fixture.givenASession(session -> session);
            fixture.givenACallTrace(
                TRACE_ID,
                List.of(
                    serverSpan(CALL_ID).start(NOW.minusMillis(1)).build(),
                    serverSpan(OTHER_CALL_ID).start(NOW.plusMillis(TEN_MINUTES + 1)).build()
                )
            );

            // Then
            shouldNotFindTheCall(CALL_ID);
            shouldNotFindTheCall(OTHER_CALL_ID);
        }

        /**
         * The search finds the call, and the read of its window stops at the first 1000 spans, all of a call of its trace
         * that overlaps it: the same answer as for a trace purged between the two.
         */
        @Test
        void should_not_find_a_call_whose_server_span_is_not_among_the_spans_read() {
            // Given
            fixture.givenASession(session -> session);
            fixture.givenACallTrace(TRACE_ID, aCallOf1000SpansInItsFirstMillisecond(OTHER_CALL_ID));
            fixture.givenACallTrace(TRACE_ID, List.of(serverSpan(CALL_ID).parent(CLIENT_SPAN_ID).start(at(500)).build()));

            // Then
            shouldNotFindTheCall(CALL_ID);
        }

        /** What the answer is after the trace retention purge, and with {@code repositories.otel-traces.type: none}. */
        @Test
        void should_not_find_a_call_once_the_traces_are_purged() {
            // Given
            fixture.givenASession(session -> session);

            // Then
            shouldNotFindTheCall(CALL_ID);
        }
    }
}
