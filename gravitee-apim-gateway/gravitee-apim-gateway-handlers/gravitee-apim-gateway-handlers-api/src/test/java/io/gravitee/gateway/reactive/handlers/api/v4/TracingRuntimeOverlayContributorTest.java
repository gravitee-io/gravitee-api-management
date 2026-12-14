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
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.gravitee.common.http.HttpMethod;
import io.gravitee.definition.model.v4.ApiType;
import io.gravitee.definition.model.v4.analytics.Analytics;
import io.gravitee.definition.model.v4.analytics.tracing.MaskingType;
import io.gravitee.definition.model.v4.analytics.tracing.Tracing;
import io.gravitee.definition.model.v4.analytics.tracing.TracingMaskingStrategy;
import io.gravitee.definition.model.v4.analytics.tracing.TracingRedactionConfig;
import io.gravitee.definition.model.v4.analytics.tracing.TracingRedactionRule;
import io.gravitee.definition.model.v4.listener.http.HttpListener;
import io.gravitee.gateway.api.runtimeoverlay.RuntimeOverlay;
import io.gravitee.gateway.handlers.api.runtimeoverlay.RuntimeOverlayContribution;
import io.gravitee.gateway.reactive.api.context.InternalContextAttributes;
import io.gravitee.gateway.reactive.api.context.http.HttpBaseRequest;
import io.gravitee.gateway.reactive.core.tracing.LiveSessionBodyCaptureSettings;
import io.gravitee.node.api.Node;
import io.gravitee.node.api.opentelemetry.Tracer;
import io.gravitee.node.api.opentelemetry.redaction.RedactionConfig;
import io.gravitee.node.api.opentelemetry.redaction.RedactionRule;
import io.gravitee.node.opentelemetry.OpenTelemetryFactory;
import io.gravitee.node.opentelemetry.configuration.OpenTelemetryConfiguration;
import io.gravitee.node.opentelemetry.exporter.redact.RedactSpanExporter;
import io.gravitee.runtime.overlay.definition.tracing.TracingPayload;
import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.sdk.common.CompletableResultCode;
import io.opentelemetry.sdk.trace.SdkTracerProvider;
import io.opentelemetry.sdk.trace.SpanProcessor;
import io.opentelemetry.sdk.trace.data.EventData;
import io.opentelemetry.sdk.trace.data.SpanData;
import io.opentelemetry.sdk.trace.export.SimpleSpanProcessor;
import io.opentelemetry.sdk.trace.export.SpanExporter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class TracingRuntimeOverlayContributorTest {

    private static final RuntimeOverlay<TracingPayload> SESSION = new RuntimeOverlay<>("session-1", new TracingPayload("api-1"));
    private static final RuntimeOverlay<TracingPayload> SESSION_WITH_BODIES = new RuntimeOverlay<>(
        "session-1",
        new TracingPayload("api-1", true, null, null, null)
    );
    private static final AttributeKey<String> REQUEST_BODY = AttributeKey.stringKey("http.request.body");
    private static final AttributeKey<String> RESPONSE_BODY = AttributeKey.stringKey("http.response.body");
    private static final AttributeKey<Boolean> BODY_TRUNCATED = AttributeKey.booleanKey("http.body.truncated");
    private static final AttributeKey<Long> RESPONSE_STATUS = AttributeKey.longKey("http.response.status_code");
    private static final AttributeKey<Long> OLD_RESPONSE_STATUS = AttributeKey.longKey("http.status_code");

    private final OpenTelemetryFactory openTelemetryFactory = mock(OpenTelemetryFactory.class);
    private final OpenTelemetryConfiguration openTelemetryConfiguration = mock(OpenTelemetryConfiguration.class);
    private final Tracer tracer = mock(Tracer.class);
    private TracingRuntimeOverlayContributor cut;

    @BeforeEach
    void setUp() {
        when(openTelemetryConfiguration.isTracesEnabled()).thenReturn(true);
        when(openTelemetryFactory.createTracer(any(), any(), any(), any(), any(), anyMap(), any(RedactionConfig.class), any())).thenReturn(
            tracer
        );
        cut = new TracingRuntimeOverlayContributor(
            mock(Node.class),
            openTelemetryFactory,
            List.of(),
            openTelemetryConfiguration,
            "X-My-Key",
            "my-key-param",
            null,
            null,
            null,
            () -> false
        );
    }

    @Nested
    class BodyCapture {

        @ParameterizedTest
        @CsvSource({ "512KB, 524288", "2, 2097152", "0, 0" })
        void should_contribute_the_body_capture_with_the_configured_max_size(final String maxSize, final int expectedBytes) {
            // Given
            var contributor = contributor(maxSize);

            // When
            var contribution = contributor.contribute(SESSION_WITH_BODIES, api(true)).orElseThrow();

            // Then
            assertThat(bodyCaptureSettings(contribution).maxSize()).isEqualTo(expectedBytes);
        }

        @ParameterizedTest
        @NullSource
        @ValueSource(strings = { "-1", "not-a-size", "3000MB", "4GB" })
        void should_contribute_a_1_mb_max_size_when_the_configured_one_is_absent_unlimited_or_unusable(final String maxSize) {
            // Given
            var contributor = contributor(maxSize);

            // When
            var contribution = contributor.contribute(SESSION_WITH_BODIES, api(true)).orElseThrow();

            // Then
            assertThat(bodyCaptureSettings(contribution).maxSize()).isEqualTo(1_048_576);
        }

        @Test
        void should_contribute_the_body_capture_with_the_payload_logging_excluded_content_types() {
            // Given
            var contributor = contributor(null, "application/xml", () -> false);

            // When
            var contribution = contributor.contribute(SESSION_WITH_BODIES, api(true)).orElseThrow();

            // Then
            assertThat(bodyCaptureSettings(contribution).loggableContentType().getExcludedResponseTypes()).isEqualTo("application/xml");
        }

        @Test
        void should_contribute_the_body_capture_with_the_memory_pressure_guard() {
            // Given
            var guardActive = new AtomicBoolean();
            var contributor = contributor(null, null, guardActive::get);
            var settings = bodyCaptureSettings(contributor.contribute(SESSION_WITH_BODIES, api(true)).orElseThrow());

            // When
            guardActive.set(true);

            // Then
            assertThat(settings.memoryPressureGuardActive().getAsBoolean()).isTrue();
        }

        @Test
        void should_contribute_a_budget_of_25_megabytes_by_default() {
            // Given
            var contributor = contributor(null);

            // When
            var contribution = contributor.contribute(SESSION_WITH_BODIES, api(true)).orElseThrow();

            // Then
            assertThat(bodyCaptureSettings(contribution).budget().limit()).isEqualTo(25L * 1_048_576);
        }

        @Test
        void should_contribute_a_budget_of_the_configured_size() {
            // Given
            var contributor = contributor("1KB", "5MB");

            // When
            var contribution = contributor.contribute(SESSION_WITH_BODIES, api(true)).orElseThrow();

            // Then
            assertThat(bodyCaptureSettings(contribution).budget().limit()).isEqualTo(5L * 1_048_576);
        }

        @Test
        void should_share_one_budget_between_all_the_sessions() {
            // Given
            var contributor = contributor(null);

            // When
            var first = contributor.contribute(SESSION_WITH_BODIES, api(true)).orElseThrow();
            var second = contributor.contribute(SESSION_WITH_BODIES, api(true)).orElseThrow();

            // Then
            assertThat(bodyCaptureSettings(second).budget()).isSameAs(bodyCaptureSettings(first).budget());
        }

        @ParameterizedTest
        @ValueSource(strings = { "0", "-5MB", "ten", "10%" })
        void should_contribute_the_default_budget_when_the_configured_one_is_invalid(final String maxMemory) {
            // Given
            var contributor = contributor(null, maxMemory);

            // When
            var contribution = contributor.contribute(SESSION_WITH_BODIES, api(true)).orElseThrow();

            // Then
            assertThat(bodyCaptureSettings(contribution).budget().limit()).isEqualTo(25L * 1_048_576);
        }

        @Test
        void should_mask_the_bodies_of_the_policy_events_with_an_api_rule() {
            // Given
            cut.contribute(SESSION, api(true, fullRule("http.request.body", null), fullRule("http.response.body", null)));

            // When
            var events = exportEventsThrough(
                redactionConfig(),
                Attributes.of(REQUEST_BODY, "{\"password\":\"my-secret\"}", BODY_TRUNCATED, true),
                Attributes.of(RESPONSE_BODY, "{\"access_token\":\"my-token\"}")
            );

            // Then
            assertThat(events.get(0).get(REQUEST_BODY)).isEqualTo("[REDACTED]");
            assertThat(events.get(0).get(BODY_TRUNCATED)).isTrue();
            assertThat(events.get(1).get(RESPONSE_BODY)).isEqualTo("[REDACTED]");
        }

        @Test
        void should_mask_only_the_bodies_matching_the_value_pattern_of_an_api_rule() {
            // Given
            cut.contribute(SESSION, api(true, fullRule("http.request.body", "\"password\"")));

            // When
            var events = exportEventsThrough(
                redactionConfig(),
                Attributes.of(REQUEST_BODY, "{\"password\":\"my-secret\"}"),
                Attributes.of(REQUEST_BODY, "{\"name\":\"my-name\"}")
            );

            // Then
            assertThat(events.get(0).get(REQUEST_BODY)).isEqualTo("[REDACTED]");
            assertThat(events.get(1).get(REQUEST_BODY)).isEqualTo("{\"name\":\"my-name\"}");
        }

        @Test
        void should_export_the_bodies_in_clear_without_a_rule() {
            // Given
            cut.contribute(SESSION, api(true));

            // When
            var events = exportEventsThrough(redactionConfig(), Attributes.of(REQUEST_BODY, "{\"password\":\"my-secret\"}"));

            // Then
            assertThat(events.getFirst().get(REQUEST_BODY)).isEqualTo("{\"password\":\"my-secret\"}");
        }

        @Test
        void should_contribute_no_body_capture_for_a_session_without_bodies() {
            // When
            var contribution = cut.contribute(SESSION, api(true)).orElseThrow();

            // Then
            assertThat(contribution.internalAttributes()).doesNotContainKey(
                LiveSessionBodyCaptureSettings.ATTR_INTERNAL_LIVE_SESSION_BODY_CAPTURE
            );
        }

        private TracingRuntimeOverlayContributor contributor(final String reportersLoggingMaxSize) {
            return contributor(reportersLoggingMaxSize, null, () -> false);
        }

        private TracingRuntimeOverlayContributor contributor(final String reportersLoggingMaxSize, final String maxMemory) {
            return contributor(reportersLoggingMaxSize, null, maxMemory, () -> false);
        }

        private TracingRuntimeOverlayContributor contributor(
            final String reportersLoggingMaxSize,
            final String reportersLoggingExcludedResponseTypes,
            final BooleanSupplier memoryPressureGuardActive
        ) {
            return contributor(reportersLoggingMaxSize, reportersLoggingExcludedResponseTypes, null, memoryPressureGuardActive);
        }

        private TracingRuntimeOverlayContributor contributor(
            final String reportersLoggingMaxSize,
            final String reportersLoggingExcludedResponseTypes,
            final String maxMemory,
            final BooleanSupplier memoryPressureGuardActive
        ) {
            return new TracingRuntimeOverlayContributor(
                mock(Node.class),
                openTelemetryFactory,
                List.of(),
                openTelemetryConfiguration,
                "X-My-Key",
                "my-key-param",
                reportersLoggingMaxSize,
                reportersLoggingExcludedResponseTypes,
                maxMemory,
                memoryPressureGuardActive
            );
        }

        private static LiveSessionBodyCaptureSettings bodyCaptureSettings(final RuntimeOverlayContribution contribution) {
            return (LiveSessionBodyCaptureSettings) contribution
                .internalAttributes()
                .get(LiveSessionBodyCaptureSettings.ATTR_INTERNAL_LIVE_SESSION_BODY_CAPTURE);
        }
    }

    @Test
    void should_create_the_session_tracer_with_the_resource_attributes_of_a_v4_apim_tracer() {
        // When
        cut.contribute(SESSION, api(true));

        // Then
        assertThat(resourceAttributes())
            .containsEntry("gravitee.module", "apim")
            .containsEntry("gravitee.api.type", "API_V4")
            .containsEntry("gravitee.api.id", "api-1");
    }

    @Test
    void should_create_the_session_tracer_with_the_session_id_as_a_resource_attribute() {
        // When
        cut.contribute(SESSION, api(true));

        // Then
        assertThat(resourceAttributes()).containsEntry("gravitee.live_session.id", "session-1");
    }

    @Test
    void should_create_the_session_tracer_with_the_session_rules_before_the_api_rules() {
        // Given
        var api = api(true, partialRule("enduser.id"));

        // When
        cut.contribute(SESSION, api);

        // Then
        assertThat(redactionConfig().rules())
            .extracting(RedactionRule::attributeNamePattern)
            .containsExactly(
                "http.request.header.authorization",
                "http.request.header.proxy-authorization",
                "http.request.header.cookie",
                "http.request.header.X-Gravitee-Api-Key",
                "http.request.header.X-My-Key",
                "http.response.header.set-cookie",
                "jwt.token",
                "oauth.token",
                "oauth.access_token",
                "gravitee.attribute.api-key",
                "http.target",
                "gravitee.attribute.request.original-url",
                "http.url",
                "url.query",
                "url.full",
                "enduser.id"
            );
    }

    @Test
    void should_fully_mask_the_credential_headers_despite_a_broad_partial_api_rule() {
        // Given
        var api = api(true, partialRule("http.request.header.*"));
        cut.contribute(SESSION, api);

        // When
        var exported = exportThrough(
            redactionConfig(),
            Attributes.of(
                AttributeKey.stringKey("http.request.header.Authorization"),
                "Bearer my-secret-token",
                AttributeKey.stringKey("http.request.header.Accept"),
                "application/json"
            )
        );

        // Then
        assertThat(exported.get(AttributeKey.stringKey("http.request.header.Authorization"))).isEqualTo("[REDACTED]");
        assertThat(exported.get(AttributeKey.stringKey("http.request.header.Accept"))).isEqualTo("ap************on");
    }

    @Test
    void should_fully_mask_the_credentials_the_policies_copy_into_context_attributes() {
        // Given
        cut.contribute(SESSION, api(true));

        // When
        var exported = exportThrough(
            redactionConfig(),
            Attributes.of(
                AttributeKey.stringKey("jwt.token"),
                "my-jwt",
                AttributeKey.stringKey("oauth.token"),
                "my-oauth-token",
                AttributeKey.stringKey("oauth.access_token"),
                "my-access-token",
                AttributeKey.stringKey("gravitee.attribute.api-key"),
                "my-api-key"
            )
        );

        // Then
        assertThat(exported.get(AttributeKey.stringKey("jwt.token"))).isEqualTo("[REDACTED]");
        assertThat(exported.get(AttributeKey.stringKey("oauth.token"))).isEqualTo("[REDACTED]");
        assertThat(exported.get(AttributeKey.stringKey("oauth.access_token"))).isEqualTo("[REDACTED]");
        assertThat(exported.get(AttributeKey.stringKey("gravitee.attribute.api-key"))).isEqualTo("[REDACTED]");
    }

    @Test
    void should_mask_only_the_api_key_query_parameter_value_in_the_url_attributes() {
        // Given
        cut.contribute(SESSION, api(true));

        // When
        var exported = exportThrough(
            redactionConfig(),
            Attributes.of(
                AttributeKey.stringKey("http.target"),
                "/test?foo=bar&my-key-param=my-api-key&baz=qux",
                AttributeKey.stringKey("gravitee.attribute.request.original-url"),
                "http://localhost:8082/test?My-Key-Param=my-api-key#top",
                AttributeKey.stringKey("http.url"),
                "http://backend:8080/endpoint?my-key-param=my-api-key"
            )
        );

        // Then
        assertThat(exported.get(AttributeKey.stringKey("http.target"))).isEqualTo("/test?foo=bar&my-key-param=[REDACTED]&baz=qux");
        assertThat(exported.get(AttributeKey.stringKey("gravitee.attribute.request.original-url"))).isEqualTo(
            "http://localhost:8082/test?My-Key-Param=[REDACTED]#top"
        );
        assertThat(exported.get(AttributeKey.stringKey("http.url"))).isEqualTo("http://backend:8080/endpoint?my-key-param=[REDACTED]");
    }

    @Test
    void should_mask_the_api_key_query_parameter_in_the_stable_semantic_convention_url_attributes() {
        // Given
        cut.contribute(SESSION, api(true));

        // When
        var exported = exportThrough(
            redactionConfig(),
            Attributes.of(
                AttributeKey.stringKey("url.query"),
                "my-key-param=my-api-key&foo=bar",
                AttributeKey.stringKey("url.full"),
                "http://backend:8080/endpoint?foo=bar&my-key-param=my-api-key"
            )
        );

        // Then
        assertThat(exported.get(AttributeKey.stringKey("url.query"))).isEqualTo("my-key-param=[REDACTED]&foo=bar");
        assertThat(exported.get(AttributeKey.stringKey("url.full"))).isEqualTo(
            "http://backend:8080/endpoint?foo=bar&my-key-param=[REDACTED]"
        );
    }

    @Test
    void should_mask_every_occurrence_of_the_api_key_query_parameter_in_a_url_attribute() {
        // Given
        cut.contribute(SESSION, api(true));

        // When
        var exported = exportThrough(
            redactionConfig(),
            Attributes.of(AttributeKey.stringKey("http.target"), "/test?my-key-param=first-key&foo=bar&my-key-param=second-key")
        );

        // Then
        assertThat(exported.get(AttributeKey.stringKey("http.target"))).isEqualTo(
            "/test?my-key-param=[REDACTED]&foo=bar&my-key-param=[REDACTED]"
        );
    }

    @Test
    void should_mask_both_the_api_key_and_a_query_parameter_masked_by_an_api_rule_in_a_url_attribute() {
        // Given
        cut.contribute(SESSION, api(true, fullRule("http.target", "[?&]token=(?<redact>[^&#]+)")));

        // When
        var exported = exportThrough(
            redactionConfig(),
            Attributes.of(AttributeKey.stringKey("http.target"), "/test?my-key-param=my-api-key&token=my-token&foo=bar")
        );

        // Then
        assertThat(exported.get(AttributeKey.stringKey("http.target"))).isEqualTo("/test?my-key-param=[REDACTED]&token=[REDACTED]&foo=bar");
    }

    @Test
    void should_mask_the_api_key_query_parameter_after_a_semicolon_separator() {
        // Given
        cut.contribute(SESSION, api(true));

        // When
        var exported = exportThrough(
            redactionConfig(),
            Attributes.of(AttributeKey.stringKey("http.target"), "/test?a=1;my-key-param=my-api-key;b=2")
        );

        // Then
        assertThat(exported.get(AttributeKey.stringKey("http.target"))).isEqualTo("/test?a=1;my-key-param=[REDACTED];b=2");
    }

    @Test
    void should_mask_the_api_key_query_parameter_whose_name_starts_with_equal_signs_the_gateway_skips() {
        // Given
        cut.contribute(SESSION, api(true));

        // When
        var exported = exportThrough(
            redactionConfig(),
            Attributes.of(
                AttributeKey.stringKey("http.target"),
                "/test?=my-key-param=first-key",
                AttributeKey.stringKey("gravitee.attribute.request.original-url"),
                "http://localhost:8082/test?foo=bar&==my-key-param=second-key"
            )
        );

        // Then
        assertThat(exported.get(AttributeKey.stringKey("http.target"))).isEqualTo("/test?=my-key-param=[REDACTED]");
        assertThat(exported.get(AttributeKey.stringKey("gravitee.attribute.request.original-url"))).isEqualTo(
            "http://localhost:8082/test?foo=bar&==my-key-param=[REDACTED]"
        );
    }

    @Test
    void should_keep_in_clear_a_url_attribute_without_the_api_key_query_parameter() {
        // Given
        cut.contribute(SESSION, api(true));

        // When
        var exported = exportThrough(
            redactionConfig(),
            Attributes.of(AttributeKey.stringKey("http.target"), "/test?foo=bar&other-my-key-param=value")
        );

        // Then
        assertThat(exported.get(AttributeKey.stringKey("http.target"))).isEqualTo("/test?foo=bar&other-my-key-param=value");
    }

    @Test
    void should_stop_the_created_tracer_when_it_fails_to_start() throws Exception {
        // Given
        doThrow(new IllegalStateException("instrumenter failed")).when(tracer).start();

        // When
        var thrown = catchThrowable(() -> cut.contribute(SESSION, api(true)));

        // Then
        assertThat(thrown).isInstanceOf(IllegalStateException.class).hasMessageContaining("session-1");
        verify(tracer).stop();
    }

    @Test
    void should_contribute_a_started_verbose_tracing_context_and_the_verbose_attribute() throws Exception {
        // When
        var contribution = cut.contribute(SESSION, api(true)).orElseThrow();

        // Then
        assertThat(contribution.tracingContext().isEnabled()).isTrue();
        assertThat(contribution.tracingContext().isVerbose()).isTrue();
        assertThat(contribution.tracingContext().opentelemetryTracer()).isSameAs(tracer);
        assertThat(contribution.tracingContext().lifecycleState().name()).isEqualTo("STARTED");
        assertThat(contribution.internalAttributes())
            .containsEntry(InternalContextAttributes.ATTR_INTERNAL_TRACING_ENABLED, true)
            .containsEntry(InternalContextAttributes.ATTR_INTERNAL_TRACING_VERBOSE_ENABLED, true);
        verify(tracer).start();
    }

    @Test
    void should_stop_the_tracing_context_on_release() throws Exception {
        // Given
        var contribution = cut.contribute(SESSION, api(true)).orElseThrow();

        // When
        cut.release(contribution);

        // Then
        verify(tracer).stop();
    }

    @Test
    void should_contribute_a_verbose_tracing_context_and_the_tracing_attributes_for_an_api_deployed_without_tracing() {
        // When
        var contribution = cut.contribute(SESSION, api(false)).orElseThrow();

        // Then
        assertThat(contribution.tracingContext().isEnabled()).isTrue();
        assertThat(contribution.tracingContext().isVerbose()).isTrue();
        assertThat(contribution.internalAttributes())
            .containsEntry(InternalContextAttributes.ATTR_INTERNAL_TRACING_ENABLED, true)
            .containsEntry(InternalContextAttributes.ATTR_INTERNAL_TRACING_VERBOSE_ENABLED, true);
    }

    @Test
    void should_contribute_nothing_when_gateway_traces_are_off() {
        // Given
        when(openTelemetryConfiguration.isTracesEnabled()).thenReturn(false);

        // When
        var contribution = cut.contribute(SESSION, api(false));

        // Then
        assertThat(contribution).isEmpty();
        verify(openTelemetryFactory, never()).createTracer(any(), any(), any(), any(), any(), anyMap(), any(RedactionConfig.class), any());
    }

    @Test
    void should_contribute_nothing_for_an_api_other_than_an_http_proxy() {
        // Given
        var api = api(true);
        api.getDefinition().setType(ApiType.LLM_PROXY);

        // When
        var contribution = cut.contribute(SESSION, api);

        // Then
        assertThat(contribution).isEmpty();
        verify(openTelemetryFactory, never()).createTracer(any(), any(), any(), any(), any(), anyMap(), any(RedactionConfig.class), any());
    }

    @Nested
    class RequestFilter {

        @ParameterizedTest
        @CsvSource({ "GET, /orders/42, true", "POST, /orders/42, false", "GET, /customers, false" })
        void should_contribute_to_the_requests_matching_the_filters_of_the_session(
            final HttpMethod method,
            final String uri,
            final boolean expected
        ) {
            // Given
            var session = new RuntimeOverlay<>("session-1", new TracingPayload("api-1", false, Set.of("GET"), Set.of("/orders"), Set.of()));

            // When
            var contribution = cut.contribute(session, api(true)).orElseThrow();

            // Then
            assertThat(contribution.appliesTo(request(method, uri))).isEqualTo(expected);
        }

        @Test
        void should_contribute_to_every_request_of_a_session_without_filters() {
            // When
            var contribution = cut.contribute(SESSION, api(true)).orElseThrow();

            // Then
            assertThat(contribution.appliesTo(request(HttpMethod.DELETE, "/anything"))).isTrue();
        }

        @Test
        void should_create_no_tracer_for_a_session_filtered_on_a_method_the_contract_does_not_name() {
            // Given
            var session = new RuntimeOverlay<>("session-1", new TracingPayload("api-1", false, Set.of("PROPFIND"), Set.of(), Set.of()));

            // When
            var thrown = catchThrowable(() -> cut.contribute(session, api(true)));

            // Then
            assertThat(thrown).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("PROPFIND");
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

        private HttpBaseRequest request(final HttpMethod method, final String uri) {
            var request = mock(HttpBaseRequest.class);
            when(request.method()).thenReturn(method);
            when(request.uri()).thenReturn(uri);
            return request;
        }
    }

    @Nested
    class StatusFilter {

        private static final RuntimeOverlay<TracingPayload> SESSION_ON_500 = new RuntimeOverlay<>(
            "session-1",
            new TracingPayload("api-1", false, Set.of(), Set.of(), Set.of(500))
        );

        @Test
        void should_export_only_the_requests_whose_response_status_is_one_of_the_statuses() {
            // Given
            cut.contribute(SESSION_ON_500, api(true));

            // When
            var exported = exportRootsThrough(exportProcessorDecorator(), RESPONSE_STATUS, Map.of("kept", 500L, "dropped", 200L));

            // Then
            assertThat(exported).containsExactly("kept");
        }

        @Test
        void should_read_the_status_under_its_old_semantic_convention_key() {
            // Given
            cut.contribute(SESSION_ON_500, api(true));

            // When
            var exported = exportRootsThrough(exportProcessorDecorator(), OLD_RESPONSE_STATUS, Map.of("kept", 500L, "dropped", 200L));

            // Then
            assertThat(exported).containsExactly("kept");
        }

        @Test
        void should_not_export_a_request_without_response_status_when_the_statuses_restrict() {
            // Given
            cut.contribute(SESSION_ON_500, api(true));

            // When
            var exported = exportRootsThrough(exportProcessorDecorator(), RESPONSE_STATUS, Map.of("no-status", -1L));

            // Then
            assertThat(exported).isEmpty();
        }

        @Test
        void should_keep_the_export_processor_of_a_session_without_statuses() {
            // Given
            cut.contribute(SESSION, api(true));
            var exportProcessor = SimpleSpanProcessor.create(new RecordingExporter(new ArrayList<>()));

            // When
            var registered = exportProcessorDecorator().apply(exportProcessor);

            // Then
            assertThat(registered).isSameAs(exportProcessor);
        }

        @Test
        void should_not_export_a_request_starting_while_the_memory_pressure_guard_is_active() {
            // Given
            var contributor = new TracingRuntimeOverlayContributor(
                mock(Node.class),
                openTelemetryFactory,
                List.of(),
                openTelemetryConfiguration,
                "X-My-Key",
                "my-key-param",
                null,
                null,
                null,
                () -> true
            );
            contributor.contribute(SESSION_ON_500, api(true));

            // When
            var exported = exportRootsThrough(exportProcessorDecorator(), RESPONSE_STATUS, Map.of("kept", 500L));

            // Then
            assertThat(exported).isEmpty();
        }

        @SuppressWarnings("unchecked")
        private UnaryOperator<SpanProcessor> exportProcessorDecorator() {
            ArgumentCaptor<UnaryOperator<SpanProcessor>> captor = ArgumentCaptor.forClass(UnaryOperator.class);
            verify(openTelemetryFactory).createTracer(
                any(),
                any(),
                any(),
                any(),
                any(),
                anyMap(),
                any(RedactionConfig.class),
                captor.capture()
            );
            return captor.getValue();
        }

        /**
         * Ends one root span per entry, carrying the status when it is not negative, and returns the names of the exported spans.
         */
        private static List<String> exportRootsThrough(
            final UnaryOperator<SpanProcessor> decorator,
            final AttributeKey<Long> statusKey,
            final Map<String, Long> statusesByRoot
        ) {
            var exported = new ArrayList<SpanData>();
            try (
                var provider = SdkTracerProvider.builder()
                    .addSpanProcessor(decorator.apply(SimpleSpanProcessor.create(new RecordingExporter(exported))))
                    .build()
            ) {
                statusesByRoot.forEach((name, status) -> {
                    var root = provider.get("test").spanBuilder(name).setNoParent().startSpan();
                    if (status >= 0) {
                        root.setAttribute(statusKey, status);
                    }
                    root.end();
                });
            }
            return exported.stream().map(SpanData::getName).toList();
        }
    }

    @SuppressWarnings("unchecked")
    private Map<String, String> resourceAttributes() {
        ArgumentCaptor<Map<String, String>> captor = ArgumentCaptor.forClass(Map.class);
        verify(openTelemetryFactory).createTracer(any(), any(), any(), any(), any(), captor.capture(), any(RedactionConfig.class), any());
        return captor.getValue();
    }

    private RedactionConfig redactionConfig() {
        var captor = ArgumentCaptor.forClass(RedactionConfig.class);
        verify(openTelemetryFactory).createTracer(any(), any(), any(), any(), any(), anyMap(), captor.capture(), any());
        return captor.getValue();
    }

    private static Attributes exportThrough(RedactionConfig config, Attributes attributes) {
        return export(config, span -> span.setAllAttributes(attributes)).getAttributes();
    }

    private static List<Attributes> exportEventsThrough(RedactionConfig config, Attributes... eventAttributes) {
        return export(config, span -> {
            for (Attributes attributes : eventAttributes) {
                span.addEvent("gravitee.policy.pre", attributes);
            }
        })
            .getEvents()
            .stream()
            .map(EventData::getAttributes)
            .toList();
    }

    private static SpanData export(RedactionConfig config, Consumer<Span> recorder) {
        var exported = new ArrayList<SpanData>();
        var collector = new RecordingExporter(exported);
        try (
            var provider = SdkTracerProvider.builder()
                .addSpanProcessor(SimpleSpanProcessor.create(new RedactSpanExporter(collector, config)))
                .build()
        ) {
            var span = provider.get("test").spanBuilder("policy").startSpan();
            recorder.accept(span);
            span.end();
        }
        return exported.getFirst();
    }

    private record RecordingExporter(List<SpanData> exported) implements SpanExporter {
        @Override
        public CompletableResultCode export(final Collection<SpanData> spans) {
            exported.addAll(spans);
            return CompletableResultCode.ofSuccess();
        }

        @Override
        public CompletableResultCode flush() {
            return CompletableResultCode.ofSuccess();
        }

        @Override
        public CompletableResultCode shutdown() {
            return CompletableResultCode.ofSuccess();
        }
    }

    private static TracingRedactionRule fullRule(String pattern, String valuePattern) {
        var strategy = new TracingMaskingStrategy();
        strategy.setType(MaskingType.FULL);
        var rule = new TracingRedactionRule();
        rule.setAttributeNamePattern(pattern);
        rule.setValuePattern(valuePattern);
        rule.setMaskingStrategy(strategy);
        return rule;
    }

    private static TracingRedactionRule partialRule(String pattern) {
        var strategy = new TracingMaskingStrategy();
        strategy.setType(MaskingType.PARTIAL);
        strategy.setPrefixLength(2);
        strategy.setSuffixLength(2);
        var rule = new TracingRedactionRule();
        rule.setAttributeNamePattern(pattern);
        rule.setMaskingStrategy(strategy);
        return rule;
    }

    private static Api api(boolean tracingEnabled, TracingRedactionRule... rules) {
        var tracing = new Tracing();
        tracing.setEnabled(tracingEnabled);
        if (rules.length > 0) {
            var redaction = new TracingRedactionConfig();
            redaction.setRules(List.of(rules));
            tracing.setRedaction(redaction);
        }
        var analytics = new Analytics();
        analytics.setEnabled(true);
        analytics.setTracing(tracing);
        var definition = new io.gravitee.definition.model.v4.Api();
        definition.setId("api-1");
        definition.setName("API 1");
        definition.setAnalytics(analytics);
        definition.setType(ApiType.PROXY);
        var listener = new HttpListener();
        listener.setEntrypoints(List.of());
        definition.setListeners(List.of(listener));
        return new Api(definition);
    }
}
