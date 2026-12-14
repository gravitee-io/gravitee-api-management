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
package io.gravitee.gateway.reactive.policy.tracing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import io.gravitee.gateway.api.http.HttpHeaders;
import io.gravitee.gateway.reactive.api.ExecutionFailure;
import io.gravitee.gateway.reactive.api.ExecutionPhase;
import io.gravitee.gateway.reactive.api.context.InternalContextAttributes;
import io.gravitee.gateway.reactive.api.context.http.HttpExecutionContext;
import io.gravitee.gateway.reactive.api.context.http.HttpRequest;
import io.gravitee.gateway.reactive.api.tracing.Tracer;
import io.gravitee.gateway.reactive.core.tracing.LiveSessionBodyCaptureSettings;
import io.gravitee.node.api.opentelemetry.Span;
import io.gravitee.node.api.opentelemetry.internal.InternalRequest;
import java.util.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class TracingPolicyHookTest {

    @Mock
    private HttpExecutionContext ctx;

    @Mock
    private Tracer tracer;

    @Mock
    private Span span;

    @Mock
    private HttpRequest request;

    @Mock
    private HttpHeaders httpHeaders;

    private TracingPolicyHook hook;

    @BeforeEach
    void setUp() {
        hook = new TracingPolicyHook();
        lenient().when(ctx.getInternalAttribute(InternalContextAttributes.ATTR_INTERNAL_TRACING_ENABLED)).thenReturn(null);
        lenient().when(ctx.getInternalAttribute(LiveSessionBodyCaptureSettings.ATTR_INTERNAL_LIVE_SESSION_BODY_CAPTURE)).thenReturn(null);
        lenient().when(ctx.getInternalAttribute(TracingPolicyHook.ATTR_CURRENT_POLICY_NAME)).thenReturn(null);
        lenient().when(ctx.getInternalAttribute(startsWith("tracing.shared-policy-group."))).thenReturn(null);
    }

    @Test
    void shouldHaveCorrectId() {
        assertThat(hook.id()).isEqualTo("hook-tracing-policy");
    }

    @Test
    void should_not_start_span_nor_end_it_when_request_is_not_traced() {
        when(ctx.getInternalAttribute(InternalContextAttributes.ATTR_INTERNAL_TRACING_ENABLED)).thenReturn(false);

        hook.pre("test-policy", ctx, ExecutionPhase.REQUEST).test().assertResult();
        hook.post("test-policy", ctx, ExecutionPhase.REQUEST).test().assertResult();

        verify(tracer, never()).startSpanFrom(any(InternalRequest.class));
        verify(tracer, never()).end(any(Span.class));
        verify(ctx, never()).putInternalAttribute(eq("tracing-span-test-policy"), any());
    }

    @Test
    void should_not_touch_the_span_on_post_when_request_is_not_traced() {
        when(ctx.getInternalAttribute(InternalContextAttributes.ATTR_INTERNAL_TRACING_ENABLED)).thenReturn(false);
        lenient().when(ctx.getInternalAttribute("tracing-span-test-policy")).thenReturn(span);

        hook.post("test-policy", ctx, ExecutionPhase.REQUEST).test().assertResult();

        verifyNoInteractions(span);
        verify(ctx, never()).getInternalAttribute("tracing-span-test-policy");
        verify(ctx, never()).removeInternalAttribute("tracing-span-test-policy");
    }

    @Test
    void should_start_span_when_request_is_traced() {
        when(ctx.getInternalAttribute(InternalContextAttributes.ATTR_INTERNAL_TRACING_ENABLED)).thenReturn(true);
        when(ctx.getTracer()).thenReturn(tracer);
        when(tracer.startSpanFrom(any(InternalRequest.class))).thenReturn(span);

        hook.pre("test-policy", ctx, ExecutionPhase.REQUEST).test().assertResult();

        verify(tracer).startSpanFrom(any(InternalRequest.class));
        verify(ctx).putInternalAttribute("tracing-span-test-policy", span);
    }

    @Test
    void shouldExecutePreHookWithoutVerbose() {
        String policyId = "test-policy";
        when(ctx.getTracer()).thenReturn(tracer);
        when(tracer.startSpanFrom(any(InternalRequest.class))).thenReturn(span);
        when(ctx.getInternalAttribute(InternalContextAttributes.ATTR_INTERNAL_TRACING_VERBOSE_ENABLED)).thenReturn(false);

        hook.pre(policyId, ctx, ExecutionPhase.REQUEST).test().assertResult();
        verify(tracer).startSpanFrom(any(InternalRequest.class));
        verify(span, never()).addEvent(anyString(), anyMap());
    }

    @Test
    void shouldExecutePreHookWithVerbose() {
        String policyId = "test-policy";
        Map<String, String> singleValueMap = Map.of("content-type", "application/json");

        when(ctx.getTracer()).thenReturn(tracer);
        when(tracer.startSpanFrom(any(InternalRequest.class))).thenReturn(span);
        when(ctx.getInternalAttribute("tracing-span-test-policy")).thenReturn(span);
        when(ctx.getInternalAttribute(InternalContextAttributes.ATTR_INTERNAL_TRACING_VERBOSE_ENABLED)).thenReturn(true);
        when(ctx.getInternalAttribute(TracingPolicyHook.ATTR_CURRENT_POLICY_DESCRIPTION)).thenReturn(null);
        when(ctx.request()).thenReturn(request);
        when(request.headers()).thenReturn(httpHeaders);
        when(httpHeaders.toSingleValueMap()).thenReturn(singleValueMap);
        when(ctx.getAttributeNames()).thenReturn(Set.of("api.id"));
        when(ctx.getAttribute("api.id")).thenReturn("test-api");

        hook.pre(policyId, ctx, ExecutionPhase.REQUEST).test().assertResult();
        verify(tracer).startSpanFrom(any(InternalRequest.class));
        verify(span).addEvent(eq("gravitee.policy.pre"), anyMap());
    }

    @Test
    void shouldExecutePostHookWithTriggerAttributes() {
        String policyId = "test-policy";
        String condition = "{#request.headers['x-test'] != null}";

        when(ctx.getInternalAttribute("tracing-span-test-policy")).thenReturn(span);
        when(ctx.getInternalAttribute("gravitee.policy.trigger.condition." + policyId)).thenReturn(condition);
        when(ctx.getInternalAttribute("gravitee.policy.trigger.executed." + policyId)).thenReturn(true);
        lenient().when(ctx.getInternalAttribute(InternalContextAttributes.ATTR_INTERNAL_TRACING_VERBOSE_ENABLED)).thenReturn(false);
        when(ctx.getTracer()).thenReturn(tracer);

        hook.post(policyId, ctx, ExecutionPhase.REQUEST).test().assertResult();
        verify(span).withAttribute("gravitee.policy.trigger.condition", condition);
        verify(span).withAttribute("gravitee.policy.trigger.executed", "true");
        verify(tracer).end(span);
    }

    @Test
    void shouldSetTriggerExecutedFalseWhenConditionDefinedButPolicyNotExecuted() {
        String policyId = "test-policy";
        String condition = "{1 == 2}";

        when(ctx.getInternalAttribute("tracing-span-test-policy")).thenReturn(span);
        when(ctx.getInternalAttribute("gravitee.policy.trigger.condition." + policyId)).thenReturn(condition);
        when(ctx.getInternalAttribute("gravitee.policy.trigger.executed." + policyId)).thenReturn(false);
        lenient().when(ctx.getInternalAttribute(InternalContextAttributes.ATTR_INTERNAL_TRACING_VERBOSE_ENABLED)).thenReturn(false);
        when(ctx.getTracer()).thenReturn(tracer);

        hook.post(policyId, ctx, ExecutionPhase.REQUEST).test().assertResult();
        verify(span).withAttribute("gravitee.policy.trigger.condition", condition);
        verify(span).withAttribute("gravitee.policy.trigger.executed", "false");
        verify(tracer).end(span);
    }

    @Test
    void shouldSetTriggerExecutedTrueWhenNoPolicyConditionDefined() {
        String policyId = "test-policy";

        when(ctx.getInternalAttribute("tracing-span-test-policy")).thenReturn(span);
        when(ctx.getInternalAttribute("gravitee.policy.trigger.condition." + policyId)).thenReturn(null);
        lenient().when(ctx.getInternalAttribute(InternalContextAttributes.ATTR_INTERNAL_TRACING_VERBOSE_ENABLED)).thenReturn(false);
        when(ctx.getTracer()).thenReturn(tracer);

        hook.post(policyId, ctx, ExecutionPhase.REQUEST).test().assertResult();
        verify(span).withAttribute("gravitee.policy.trigger.executed", "true");
        verify(span, never()).withAttribute(eq("gravitee.policy.trigger.condition"), anyString());
        verify(tracer).end(span);
    }

    @Test
    void shouldExecutePostHookWithVerbose() {
        String policyId = "test-policy";
        Map<String, String> headers = Map.of("header1", "value1", "header2", "value2");

        when(ctx.getInternalAttribute("tracing-span-test-policy")).thenReturn(span);
        lenient().when(ctx.getInternalAttribute(InternalContextAttributes.ATTR_INTERNAL_TRACING_VERBOSE_ENABLED)).thenReturn(true);
        lenient().when(ctx.getInternalAttribute("gravitee.policy.trigger.condition." + policyId)).thenReturn(null);
        when(ctx.request()).thenReturn(request);
        when(request.headers()).thenReturn(httpHeaders);
        when(httpHeaders.toSingleValueMap()).thenReturn(headers);
        when(ctx.getAttributeNames()).thenReturn(Set.of("api.id"));
        when(ctx.getAttribute("api.id")).thenReturn("test-api");
        when(ctx.getTracer()).thenReturn(tracer);

        hook.post(policyId, ctx, ExecutionPhase.REQUEST).test().assertResult();
        verify(span).addEvent(eq("gravitee.policy.post"), anyMap());
        verify(tracer).end(span);
    }

    @Test
    void shouldNotAddTriggerConditionWhenBlank() {
        String policyId = "test-policy";

        when(ctx.getInternalAttribute("tracing-span-test-policy")).thenReturn(span);
        when(ctx.getInternalAttribute("gravitee.policy.trigger.condition." + policyId)).thenReturn("");
        lenient().when(ctx.getInternalAttribute(InternalContextAttributes.ATTR_INTERNAL_TRACING_VERBOSE_ENABLED)).thenReturn(false);
        when(ctx.getTracer()).thenReturn(tracer);
        hook.post(policyId, ctx, ExecutionPhase.REQUEST).test().assertResult();
        verify(span, never()).withAttribute(eq("gravitee.policy.trigger.condition"), anyString());
        verify(span).withAttribute("gravitee.policy.trigger.executed", "true");
    }

    @Test
    void shouldAddDescriptionAttributeToSpanWhenVerboseEnabled() {
        String policyId = "test-policy";
        String description = "Transform request for legacy system";

        when(ctx.getTracer()).thenReturn(tracer);
        when(tracer.startSpanFrom(any(InternalRequest.class))).thenReturn(span);
        when(ctx.getInternalAttribute(InternalContextAttributes.ATTR_INTERNAL_TRACING_VERBOSE_ENABLED)).thenReturn(true);
        when(ctx.getInternalAttribute(TracingPolicyHook.ATTR_CURRENT_POLICY_DESCRIPTION)).thenReturn(description);

        hook.pre(policyId, ctx, ExecutionPhase.REQUEST).test().assertResult();

        verify(tracer).startSpanFrom(
            argThat(req -> req instanceof InternalRequest ir && description.equals(ir.attributes().get("gravitee.policy.description")))
        );
    }

    @Test
    void shouldNotAddDescriptionAttributeToSpanWhenVerboseDisabled() {
        String policyId = "test-policy";

        when(ctx.getTracer()).thenReturn(tracer);
        when(tracer.startSpanFrom(any(InternalRequest.class))).thenReturn(span);
        when(ctx.getInternalAttribute(InternalContextAttributes.ATTR_INTERNAL_TRACING_VERBOSE_ENABLED)).thenReturn(false);

        hook.pre(policyId, ctx, ExecutionPhase.REQUEST).test().assertResult();

        verify(tracer).startSpanFrom(
            argThat(req -> req instanceof InternalRequest ir && !ir.attributes().containsKey("gravitee.policy.description"))
        );
        verify(ctx, never()).getInternalAttribute(TracingPolicyHook.ATTR_CURRENT_POLICY_DESCRIPTION);
    }

    @ParameterizedTest(name = "verbose={0}")
    @ValueSource(booleans = { true, false })
    void should_add_the_step_name_to_the_span_whatever_the_verbose_mode(boolean verbose) {
        // Given
        when(ctx.getTracer()).thenReturn(tracer);
        when(tracer.startSpanFrom(any(InternalRequest.class))).thenReturn(span);
        when(ctx.getInternalAttribute(InternalContextAttributes.ATTR_INTERNAL_TRACING_VERBOSE_ENABLED)).thenReturn(verbose);
        when(ctx.getInternalAttribute(TracingPolicyHook.ATTR_CURRENT_POLICY_NAME)).thenReturn("Add headers");

        // When
        hook.pre("test-policy", ctx, ExecutionPhase.REQUEST).test().assertResult();

        // Then
        verify(tracer).startSpanFrom(
            argThat(req -> req instanceof InternalRequest ir && "Add headers".equals(ir.attributes().get("gravitee.policy.name")))
        );
    }

    @Test
    void should_add_the_identity_of_the_shared_policy_group_to_its_span_and_forget_it() {
        // Given
        String policyId = "shared-policy-group-policy";
        when(ctx.getTracer()).thenReturn(tracer);
        when(ctx.getInternalAttribute("tracing-span-" + policyId)).thenReturn(span);
        lenient().when(ctx.getInternalAttribute(InternalContextAttributes.ATTR_INTERNAL_TRACING_VERBOSE_ENABLED)).thenReturn(false);
        when(ctx.getInternalAttribute(TracingPolicyHook.ATTR_SHARED_POLICY_GROUP_ID_PREFIX + policyId)).thenReturn("spg-cross-id");
        when(ctx.getInternalAttribute(TracingPolicyHook.ATTR_SHARED_POLICY_GROUP_NAME_PREFIX + policyId)).thenReturn("Security checks");
        when(ctx.getInternalAttribute(TracingPolicyHook.ATTR_SHARED_POLICY_GROUP_VERSION_PREFIX + policyId)).thenReturn("3");
        lenient().when(ctx.getInternalAttribute(startsWith("gravitee.policy.trigger."))).thenReturn(null);

        // When
        hook.post(policyId, ctx, ExecutionPhase.REQUEST).test().assertResult();

        // Then
        verify(span).withAttribute("gravitee.shared_policy_group.id", "spg-cross-id");
        verify(span).withAttribute("gravitee.shared_policy_group.name", "Security checks");
        verify(span).withAttribute("gravitee.shared_policy_group.version", "3");
        verify(ctx).removeInternalAttribute(TracingPolicyHook.ATTR_SHARED_POLICY_GROUP_ID_PREFIX + policyId);
        verify(ctx).removeInternalAttribute(TracingPolicyHook.ATTR_SHARED_POLICY_GROUP_NAME_PREFIX + policyId);
        verify(ctx).removeInternalAttribute(TracingPolicyHook.ATTR_SHARED_POLICY_GROUP_VERSION_PREFIX + policyId);
        verify(tracer).end(span);
    }

    @Nested
    class When_the_shared_policy_group_does_not_complete {

        private static final String POLICY_ID = "shared-policy-group-policy";

        @BeforeEach
        void setUp() {
            lenient().when(ctx.getTracer()).thenReturn(tracer);
            lenient().when(ctx.getInternalAttribute("tracing-span-" + POLICY_ID)).thenReturn(span);
            lenient().when(span.withAttribute(anyString(), any())).thenReturn(span);
            when(ctx.getInternalAttribute(TracingPolicyHook.ATTR_SHARED_POLICY_GROUP_ID_PREFIX + POLICY_ID)).thenReturn("spg-cross-id");
            when(ctx.getInternalAttribute(TracingPolicyHook.ATTR_SHARED_POLICY_GROUP_NAME_PREFIX + POLICY_ID)).thenReturn(
                "Security checks"
            );
            when(ctx.getInternalAttribute(TracingPolicyHook.ATTR_SHARED_POLICY_GROUP_VERSION_PREFIX + POLICY_ID)).thenReturn("3");
        }

        @Test
        void should_add_the_identity_of_the_group_when_it_interrupts_with_a_failure() {
            // When
            hook.interruptWith(POLICY_ID, ctx, ExecutionPhase.REQUEST, new ExecutionFailure(401)).test().assertResult();

            // Then
            assertSharedPolicyGroupIdentityAddedAndForgotten();
            verify(tracer).endOnError(eq(span), nullable(String.class));
        }

        @Test
        void should_add_the_identity_of_the_group_when_it_interrupts() {
            // When
            hook.interrupt(POLICY_ID, ctx, ExecutionPhase.REQUEST).test().assertResult();

            // Then
            assertSharedPolicyGroupIdentityAddedAndForgotten();
            verify(tracer).end(span);
        }

        @Test
        void should_add_the_identity_of_the_group_when_it_fails() {
            // Given
            RuntimeException failure = new RuntimeException("boom");

            // When
            hook.error(POLICY_ID, ctx, ExecutionPhase.REQUEST, failure).test().assertResult();

            // Then
            assertSharedPolicyGroupIdentityAddedAndForgotten();
            verify(tracer).endOnError(span, failure);
        }

        @Test
        void should_add_the_identity_of_the_group_when_it_is_cancelled() {
            // When
            hook.cancel(POLICY_ID, ctx, ExecutionPhase.REQUEST);

            // Then
            assertSharedPolicyGroupIdentityAddedAndForgotten();
            verify(tracer).end(span);
        }

        private void assertSharedPolicyGroupIdentityAddedAndForgotten() {
            verify(span).withAttribute("gravitee.shared_policy_group.id", "spg-cross-id");
            verify(span).withAttribute("gravitee.shared_policy_group.name", "Security checks");
            verify(span).withAttribute("gravitee.shared_policy_group.version", "3");
            verify(ctx).removeInternalAttribute(TracingPolicyHook.ATTR_SHARED_POLICY_GROUP_ID_PREFIX + POLICY_ID);
            verify(ctx).removeInternalAttribute(TracingPolicyHook.ATTR_SHARED_POLICY_GROUP_NAME_PREFIX + POLICY_ID);
            verify(ctx).removeInternalAttribute(TracingPolicyHook.ATTR_SHARED_POLICY_GROUP_VERSION_PREFIX + POLICY_ID);
        }
    }

    @Test
    void should_add_only_the_id_of_a_shared_policy_group_without_name_nor_version() {
        // Given
        String policyId = "shared-policy-group-policy";
        when(ctx.getTracer()).thenReturn(tracer);
        when(ctx.getInternalAttribute("tracing-span-" + policyId)).thenReturn(span);
        lenient().when(ctx.getInternalAttribute(InternalContextAttributes.ATTR_INTERNAL_TRACING_VERBOSE_ENABLED)).thenReturn(false);
        when(ctx.getInternalAttribute(TracingPolicyHook.ATTR_SHARED_POLICY_GROUP_ID_PREFIX + policyId)).thenReturn("spg-cross-id");
        when(ctx.getInternalAttribute(TracingPolicyHook.ATTR_SHARED_POLICY_GROUP_NAME_PREFIX + policyId)).thenReturn(" ");
        lenient().when(ctx.getInternalAttribute(startsWith("gravitee.policy.trigger."))).thenReturn(null);

        // When
        hook.post(policyId, ctx, ExecutionPhase.REQUEST).test().assertResult();

        // Then
        verify(span).withAttribute("gravitee.shared_policy_group.id", "spg-cross-id");
        verify(span, never()).withAttribute(eq("gravitee.shared_policy_group.name"), anyString());
        verify(span, never()).withAttribute(eq("gravitee.shared_policy_group.version"), anyString());
    }

    @Test
    void should_not_add_a_shared_policy_group_identity_to_the_span_of_another_policy() {
        // Given
        when(ctx.getTracer()).thenReturn(tracer);
        when(ctx.getInternalAttribute("tracing-span-test-policy")).thenReturn(span);
        lenient().when(ctx.getInternalAttribute(InternalContextAttributes.ATTR_INTERNAL_TRACING_VERBOSE_ENABLED)).thenReturn(false);
        lenient()
            .when(ctx.getInternalAttribute(TracingPolicyHook.ATTR_SHARED_POLICY_GROUP_ID_PREFIX + "shared-policy-group-policy"))
            .thenReturn("spg-cross-id");
        lenient()
            .when(ctx.getInternalAttribute(TracingPolicyHook.ATTR_SHARED_POLICY_GROUP_NAME_PREFIX + "shared-policy-group-policy"))
            .thenReturn("Security checks");

        // When
        hook.post("test-policy", ctx, ExecutionPhase.REQUEST).test().assertResult();

        // Then
        verify(span, never()).withAttribute(eq("gravitee.shared_policy_group.id"), anyString());
        verify(span, never()).withAttribute(eq("gravitee.shared_policy_group.name"), anyString());
        verify(span, never()).withAttribute(eq("gravitee.shared_policy_group.version"), anyString());
    }

    @Test
    void should_not_add_a_step_name_to_the_span_when_the_step_has_none() {
        // Given
        when(ctx.getTracer()).thenReturn(tracer);
        when(tracer.startSpanFrom(any(InternalRequest.class))).thenReturn(span);
        when(ctx.getInternalAttribute(InternalContextAttributes.ATTR_INTERNAL_TRACING_VERBOSE_ENABLED)).thenReturn(false);
        when(ctx.getInternalAttribute(TracingPolicyHook.ATTR_CURRENT_POLICY_NAME)).thenReturn(" ");

        // When
        hook.pre("test-policy", ctx, ExecutionPhase.REQUEST).test().assertResult();

        // Then
        verify(tracer).startSpanFrom(
            argThat(req -> req instanceof InternalRequest ir && !ir.attributes().containsKey("gravitee.policy.name"))
        );
    }

    @Test
    void shouldCaptureAllHeaders() {
        Map<String, String> headers = new HashMap<>();
        headers.put("host", "localhost");
        headers.put("authorization", "Bearer secret-token-12345");
        headers.put("x-api-key", "secret-api-key-12345");
        headers.put("content-type", "application/json");

        Map<String, String> captured = hook.captureHeaders(headers);

        assertEquals("hook-tracing-policy", hook.id());
        assertEquals(4, captured.size());
        assertEquals("localhost", captured.get("host"));
        assertEquals("Bearer secret-token-12345", captured.get("authorization"));
        assertEquals("secret-api-key-12345", captured.get("x-api-key"));
        assertEquals("application/json", captured.get("content-type"));
    }

    @Test
    void shouldHandleNullOrEmptyHeaders() {
        Map<String, String> capturedFromNull = hook.captureHeaders(null);
        assertNotNull(capturedFromNull);
        assertTrue(capturedFromNull.isEmpty());

        Map<String, String> capturedFromEmpty = hook.captureHeaders(new HashMap<>());
        assertNotNull(capturedFromEmpty);
        assertTrue(capturedFromEmpty.isEmpty());
    }

    @Test
    void shouldSkipNullHeaderValues() {
        Map<String, String> headers = new HashMap<>();
        headers.put("valid-header", "value");
        headers.put("null-header", null);

        Map<String, String> captured = hook.captureHeaders(headers);

        assertEquals(1, captured.size());
        assertEquals("value", captured.get("valid-header"));
        assertFalse(captured.containsKey("null-header"));
    }

    @Test
    void shouldPreserveHeaderOrder() {
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("header-1", "value-1");
        headers.put("header-2", "value-2");
        headers.put("header-3", "value-3");

        Map<String, String> captured = hook.captureHeaders(headers);
        List<String> keys = new ArrayList<>(captured.keySet());

        assertEquals("header-1", keys.get(0));
        assertEquals("header-2", keys.get(1));
        assertEquals("header-3", keys.get(2));
    }

    @Test
    void shouldHandleDifferentTypeOfHeaders() {
        String longValue = "x".repeat(1000);
        Map<String, String> headers = Map.of(
            "Content-Type",
            "application/json",
            "special-header",
            "value with spaces & special @#$ chars",
            "long-header",
            longValue
        );

        Map<String, String> captured = hook.captureHeaders(headers);

        assertEquals("application/json", captured.get("Content-Type"));
        assertEquals("value with spaces & special @#$ chars", captured.get("special-header"));
        assertEquals(longValue, captured.get("long-header"));
    }

    @Test
    void shouldCaptureAllContextAttributes() {
        when(ctx.getAttributeNames()).thenReturn(Set.of("user.password", "api.id", "app.secret", "user.id"));
        when(ctx.getAttribute("user.password")).thenReturn("secret123");
        when(ctx.getAttribute("api.id")).thenReturn("abc-123");
        when(ctx.getAttribute("app.secret")).thenReturn("my-secret");
        when(ctx.getAttribute("user.id")).thenReturn("user123");

        Map<String, String> captured = hook.captureContextAttributes(ctx);

        assertEquals("hook-tracing-policy", hook.id());
        assertEquals(4, captured.size());
        assertEquals("secret123", captured.get("user.password"));
        assertEquals("abc-123", captured.get("api.id"));
        assertEquals("my-secret", captured.get("app.secret"));
        assertEquals("user123", captured.get("user.id"));
    }

    @Test
    void shouldHandleNullAttributeNames() {
        when(ctx.getAttributeNames()).thenReturn(null);

        Map<String, String> captured = hook.captureContextAttributes(ctx);

        assertNotNull(captured);
        assertTrue(captured.isEmpty());
    }

    @Test
    void shouldHandleEmptyAttributeNames() {
        when(ctx.getAttributeNames()).thenReturn(Collections.emptySet());

        Map<String, String> captured = hook.captureContextAttributes(ctx);

        assertNotNull(captured);
        assertTrue(captured.isEmpty());
    }

    @Test
    void shouldSkipNullAttributeValue() {
        when(ctx.getAttributeNames()).thenReturn(Set.of("null-attr", "valid-attr"));
        when(ctx.getAttribute("null-attr")).thenReturn(null);
        when(ctx.getAttribute("valid-attr")).thenReturn("value");

        Map<String, String> captured = hook.captureContextAttributes(ctx);

        assertEquals(1, captured.size());
        assertFalse(captured.containsKey("null-attr"));
        assertEquals("value", captured.get("valid-attr"));
    }

    @Test
    void shouldHandleDifferentTypeOfAttributes() {
        String longValue = "y".repeat(1000);
        when(ctx.getAttribute("obj-attr")).thenReturn(new Object());
        when(ctx.getAttributeNames()).thenReturn(Set.of("int-attr", "bool-attr", "obj-attr", "long-attr"));
        when(ctx.getAttribute("int-attr")).thenReturn(123);
        when(ctx.getAttribute("bool-attr")).thenReturn(true);
        when(ctx.getAttribute("obj-attr")).thenReturn(new Object());
        when(ctx.getAttribute("long-attr")).thenReturn(longValue);

        Map<String, String> captured = hook.captureContextAttributes(ctx);

        assertEquals("123", captured.get("int-attr"));
        assertEquals("true", captured.get("bool-attr"));
        assertNotNull(captured.get("obj-attr"));
        assertEquals(longValue, captured.get("long-attr"));
    }
}
