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

import io.gravitee.gateway.reactive.api.ExecutionPhase;
import io.gravitee.gateway.reactive.api.context.InternalContextAttributes;
import io.gravitee.gateway.reactive.api.context.http.HttpExecutionContext;
import io.gravitee.gateway.reactive.api.hook.PolicyHook;
import io.gravitee.gateway.reactive.core.tracing.AbstractTracingHook;
import io.gravitee.node.api.opentelemetry.Span;
import io.reactivex.rxjava3.core.Completable;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * @author Guillaume LAMIRAND (guillaume.lamirand at graviteesource.com)
 * @author GraviteeSource Team
 */
public class TracingPolicyHook extends AbstractTracingHook implements PolicyHook {

    private static final String HOOK_ID = "hook-tracing-policy";

    public static final String SPAN_POLICY_ATTR = "gravitee.policy";
    public static final String SPAN_POLICY_NAME_ATTR = "gravitee.policy.name";
    public static final String SPAN_POLICY_DESCRIPTION_ATTR = "gravitee.policy.description";
    public static final String ATTR_CURRENT_POLICY_NAME = "tracing.policy.current-name";
    public static final String ATTR_CURRENT_POLICY_DESCRIPTION = "tracing.policy.current-description";
    private static final String ATTR_SPAN_POLICY_TRIGGER_EXECUTED = "gravitee.policy.trigger.executed";
    private static final String ATTR_SPAN_POLICY_TRIGGER_CONDITION = "gravitee.policy.trigger.condition";
    public static final String ATTR_POLICY_TRIGGER_CONDITION_PREFIX = "gravitee.policy.trigger.condition.";
    public static final String ATTR_POLICY_TRIGGER_EXECUTED_PREFIX = "gravitee.policy.trigger.executed.";
    /**
     * {@link LiveSessionBodyCaptureSettings}: adds the request or response body to the verbose policy events. Only a
     * live session that includes the bodies sets it.
     */
    public static final String ATTR_INTERNAL_LIVE_SESSION_BODY_CAPTURE = "live-session.body.capture";
    private static final String EVENT_POLICY_PRE = "gravitee.policy.pre";
    private static final String EVENT_POLICY_POST = "gravitee.policy.post";
    private static final String ATTR_HTTP_REQUEST_HEADER_PREFIX = "http.request.header.";
    private static final String ATTR_HTTP_RESPONSE_HEADER_PREFIX = "http.response.header.";

    private final LiveSessionBodyCapture bodyCapture = new LiveSessionBodyCapture();

    @Override
    public String id() {
        return HOOK_ID;
    }

    @Override
    public Completable pre(final String id, final HttpExecutionContext ctx, final ExecutionPhase executionPhase) {
        if (isNotTraced(ctx) || !isVerboseEnabled(ctx) || ctx.getTracer() == null) {
            return super.pre(id, ctx, executionPhase);
        }
        // The body is read before the span starts: waiting for a slow upload or download is not the policy's time.
        Map<String, Object> bodyAttributes = new LinkedHashMap<>();
        return Completable.defer(() -> bodyCapture.capture(ctx, executionPhase, bodyAttributes))
            .andThen(super.pre(id, ctx, executionPhase))
            .andThen(Completable.fromRunnable(() -> addPreEvent(id, ctx, executionPhase, bodyAttributes)));
    }

    @Override
    public Completable post(final String id, final HttpExecutionContext ctx, final ExecutionPhase executionPhase) {
        if (isNotTraced(ctx)) {
            return Completable.complete();
        }
        return Completable.defer(() -> {
            addTriggerAttributes(id, ctx);
            return isVerboseEnabled(ctx) ? addPostEvent(id, ctx, executionPhase) : Completable.complete();
        }).andThen(Completable.fromRunnable(() -> endSpan(id, ctx)));
    }

    protected void addTriggerAttributes(final String id, final HttpExecutionContext ctx) {
        Span span = getSpan(ctx, id);
        if (span != null) {
            String triggerCondition = ctx.getInternalAttribute(ATTR_POLICY_TRIGGER_CONDITION_PREFIX + id);
            if (triggerCondition != null && !triggerCondition.isBlank()) {
                span.withAttribute(ATTR_SPAN_POLICY_TRIGGER_CONDITION, triggerCondition);
            }
            Boolean executed = ctx.getInternalAttribute(ATTR_POLICY_TRIGGER_EXECUTED_PREFIX + id);
            span.withAttribute(ATTR_SPAN_POLICY_TRIGGER_EXECUTED, executed != null ? String.valueOf(executed) : "true");
        }
    }

    @Override
    protected String spanName(final String id, final ExecutionPhase executionPhase) {
        StringBuilder spanNameBuilder = new StringBuilder();
        if (executionPhase != null) {
            spanNameBuilder.append(executionPhase.name()).append(" ");
        }
        if (!id.startsWith("policy-")) {
            spanNameBuilder.append("policy-");
        }
        spanNameBuilder.append(id);
        return spanNameBuilder.toString();
    }

    @Override
    protected Map<String, String> spanAttributes(final String id, final HttpExecutionContext ctx, final ExecutionPhase executionPhase) {
        Map<String, String> spanAttributes = super.spanAttributes(id, ctx, executionPhase);
        spanAttributes.put(SPAN_POLICY_ATTR, id);
        String name = ctx.getInternalAttribute(ATTR_CURRENT_POLICY_NAME);
        if (name != null && !name.isBlank()) {
            spanAttributes.put(SPAN_POLICY_NAME_ATTR, name);
        }
        if (isVerboseEnabled(ctx)) {
            String description = ctx.getInternalAttribute(ATTR_CURRENT_POLICY_DESCRIPTION);
            if (description != null && !description.isBlank()) {
                spanAttributes.put(SPAN_POLICY_DESCRIPTION_ATTR, description);
            }
        }
        return spanAttributes;
    }

    private boolean isVerboseEnabled(final HttpExecutionContext ctx) {
        Boolean verbose = ctx.getInternalAttribute(InternalContextAttributes.ATTR_INTERNAL_TRACING_VERBOSE_ENABLED);
        return verbose != null && verbose;
    }

    private void addPreEvent(
        final String id,
        final HttpExecutionContext ctx,
        final ExecutionPhase executionPhase,
        final Map<String, Object> bodyAttributes
    ) {
        Span span = getSpan(ctx, id);
        if (span != null) {
            Map<String, Object> eventAttributes = captureEventAttributes(ctx, executionPhase);
            eventAttributes.putAll(bodyAttributes);
            span.addEvent(EVENT_POLICY_PRE, eventAttributes);
        }
    }

    private Completable addPostEvent(final String id, final HttpExecutionContext ctx, final ExecutionPhase executionPhase) {
        Span span = getSpan(ctx, id);
        if (span == null) {
            return Completable.complete();
        }
        Map<String, Object> eventAttributes = captureEventAttributes(ctx, executionPhase);
        return bodyCapture
            .capture(ctx, executionPhase, eventAttributes)
            .andThen(Completable.fromRunnable(() -> span.addEvent(EVENT_POLICY_POST, eventAttributes)));
    }

    private Map<String, Object> captureEventAttributes(final HttpExecutionContext ctx, final ExecutionPhase executionPhase) {
        Map<String, Object> eventAttributes = new LinkedHashMap<>();

        if (executionPhase == ExecutionPhase.REQUEST && ctx.request() != null && ctx.request().headers() != null) {
            Map<String, String> headers = captureHeaders(ctx.request().headers().toSingleValueMap());
            headers.forEach((key, value) -> eventAttributes.put(ATTR_HTTP_REQUEST_HEADER_PREFIX + key, value));
        } else if (executionPhase == ExecutionPhase.RESPONSE && ctx.response() != null && ctx.response().headers() != null) {
            Map<String, String> headers = captureHeaders(ctx.response().headers().toSingleValueMap());
            headers.forEach((key, value) -> eventAttributes.put(ATTR_HTTP_RESPONSE_HEADER_PREFIX + key, value));
        }

        if (ctx.getAttributes() != null) {
            Map<String, String> attributes = captureContextAttributes(ctx);
            attributes.forEach(eventAttributes::put);
        }

        return eventAttributes;
    }

    Map<String, String> captureHeaders(final Map<String, String> headers) {
        Map<String, String> captured = new LinkedHashMap<>();
        if (headers == null) {
            return captured;
        }

        for (Map.Entry<String, String> entry : headers.entrySet()) {
            String name = entry.getKey();
            String value = entry.getValue();

            if (value != null) {
                captured.put(name, value);
            }
        }
        return captured;
    }

    Map<String, String> captureContextAttributes(final HttpExecutionContext ctx) {
        Map<String, String> captured = new LinkedHashMap<>();
        Set<String> attributeNames = ctx.getAttributeNames();
        if (attributeNames == null) {
            return captured;
        }

        for (String name : attributeNames) {
            Object value = ctx.getAttribute(name);
            if (value != null) {
                captured.put(name, String.valueOf(value));
            }
        }

        return captured;
    }
}
