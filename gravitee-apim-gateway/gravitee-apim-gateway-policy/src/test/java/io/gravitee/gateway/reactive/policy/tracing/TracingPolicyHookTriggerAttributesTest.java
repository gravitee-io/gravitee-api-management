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

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.gravitee.gateway.reactive.api.ExecutionPhase;
import io.gravitee.gateway.reactive.api.context.base.BaseExecutionContext;
import io.gravitee.gateway.reactive.api.context.http.HttpPlainExecutionContext;
import io.gravitee.gateway.reactive.api.policy.http.HttpPolicy;
import io.gravitee.gateway.reactive.api.tracing.Tracer;
import io.gravitee.gateway.reactive.core.condition.ConditionFilter;
import io.gravitee.gateway.reactive.core.context.DefaultExecutionContext;
import io.gravitee.gateway.reactive.core.hook.HookHelper;
import io.gravitee.gateway.reactive.policy.HttpConditionalPolicy;
import io.gravitee.node.api.opentelemetry.Span;
import io.gravitee.node.api.opentelemetry.internal.InternalRequest;
import io.reactivex.rxjava3.core.Completable;
import io.reactivex.rxjava3.core.Maybe;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class TracingPolicyHookTriggerAttributesTest {

    private static final String CONDITION = "{#request.headers['x-skip'] == null}";
    private static final ConditionFilter<BaseExecutionContext, HttpConditionalPolicy> SKIPPING_FILTER = (ctx, policy) -> Maybe.empty();
    private static final ConditionFilter<BaseExecutionContext, HttpConditionalPolicy> PASSING_FILTER = (ctx, policy) -> Maybe.just(policy);

    private final TracingPolicyHook hook = new TracingPolicyHook();
    private final Tracer tracer = mock(Tracer.class);
    private final Span firstSpan = mock(Span.class);
    private final Span secondSpan = mock(Span.class);
    private DefaultExecutionContext ctx;

    @BeforeEach
    void setUp() {
        ctx = new DefaultExecutionContext(null, null).tracer(tracer);
        when(tracer.startSpanFrom(any(InternalRequest.class))).thenReturn(firstSpan, secondSpan);
    }

    @ParameterizedTest
    @ValueSource(strings = { "rate-limit", "shared-policy-group-policy" })
    void should_not_report_the_condition_of_a_previous_skipped_instance_on_an_instance_without_condition(final String policyId) {
        // Given
        HttpPolicy skippedConditionedInstance = new HttpConditionalPolicy(policy(policyId), CONDITION, SKIPPING_FILTER);
        HttpPolicy instanceWithoutCondition = policy(policyId);

        // When
        runPolicy(policyId, skippedConditionedInstance);
        runPolicy(policyId, instanceWithoutCondition);

        // Then
        verify(firstSpan).withAttribute("gravitee.policy.trigger.condition", CONDITION);
        verify(firstSpan).withAttribute("gravitee.policy.trigger.executed", "false");
        verify(secondSpan, never()).withAttribute(eq("gravitee.policy.trigger.condition"), anyString());
        verify(secondSpan).withAttribute("gravitee.policy.trigger.executed", "true");
    }

    @Test
    void should_report_its_own_condition_on_an_executed_instance_following_a_skipped_one() {
        // Given
        String executedCondition = "{#request.headers['x-run'] != null}";
        HttpPolicy skippedInstance = new HttpConditionalPolicy(policy("rate-limit"), CONDITION, SKIPPING_FILTER);
        HttpPolicy executedInstance = new HttpConditionalPolicy(policy("rate-limit"), executedCondition, PASSING_FILTER);

        // When
        runPolicy("rate-limit", skippedInstance);
        runPolicy("rate-limit", executedInstance);

        // Then
        verify(secondSpan).withAttribute("gravitee.policy.trigger.condition", executedCondition);
        verify(secondSpan).withAttribute("gravitee.policy.trigger.executed", "true");
    }

    @Test
    void should_not_report_the_condition_of_a_previous_instance_that_failed_before_its_post_on_an_instance_without_condition() {
        // Given
        HttpPolicy failingConditionedInstance = new HttpConditionalPolicy(failingPolicy("rate-limit"), CONDITION, PASSING_FILTER);
        HttpPolicy instanceWithoutCondition = policy("rate-limit");

        // When
        HookHelper.hook(() -> failingConditionedInstance.onRequest(ctx), "rate-limit", List.of(hook), ctx, ExecutionPhase.REQUEST)
            .test()
            .assertError(IllegalStateException.class);
        runPolicy("rate-limit", instanceWithoutCondition);

        // Then
        verify(secondSpan, never()).withAttribute(eq("gravitee.policy.trigger.condition"), anyString());
        verify(secondSpan).withAttribute("gravitee.policy.trigger.executed", "true");
    }

    private void runPolicy(final String id, final HttpPolicy policy) {
        hook
            .pre(id, ctx, ExecutionPhase.REQUEST)
            .andThen(Completable.defer(() -> policy.onRequest(ctx)))
            .andThen(Completable.defer(() -> hook.post(id, ctx, ExecutionPhase.REQUEST)))
            .test()
            .assertComplete();
    }

    private static HttpPolicy policy(final String id) {
        return () -> id;
    }

    private static HttpPolicy failingPolicy(final String id) {
        return new HttpPolicy() {
            @Override
            public String id() {
                return id;
            }

            @Override
            public Completable onRequest(final HttpPlainExecutionContext ctx) {
                return Completable.error(new IllegalStateException("policy failure"));
            }
        };
    }
}
