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
package io.gravitee.gateway.reactive.policy;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import io.gravitee.gateway.reactive.api.context.base.BaseExecutionContext;
import io.gravitee.gateway.reactive.api.context.http.HttpExecutionContext;
import io.gravitee.gateway.reactive.api.context.http.HttpPlainExecutionContext;
import io.gravitee.gateway.reactive.api.context.http.HttpRequest;
import io.gravitee.gateway.reactive.api.context.http.HttpResponse;
import io.gravitee.gateway.reactive.api.policy.Policy;
import io.gravitee.gateway.reactive.api.policy.http.HttpPolicy;
import io.gravitee.gateway.reactive.core.condition.ConditionFilter;
import io.gravitee.gateway.reactive.core.context.HttpExecutionContextInternal;
import io.gravitee.gateway.reactive.core.context.HttpRequestInternal;
import io.gravitee.gateway.reactive.core.context.HttpResponseInternal;
import io.gravitee.gateway.reactive.policy.tracing.SpanIdentityPolicy;
import io.reactivex.rxjava3.core.Completable;
import io.reactivex.rxjava3.core.CompletableObserver;
import io.reactivex.rxjava3.core.Maybe;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * @author Jeoffrey HAEYAERT (jeoffrey.haeyaert at graviteesource.com)
 * @author GraviteeSource Team
 */
@ExtendWith(MockitoExtension.class)
class HttpConditionalPolicyTest {

    protected static final String CONDITION = "{#context.attributes != null}";
    protected static final String POLICY_ID = "policyId";

    @Mock
    private Policy policy;

    @Mock
    private ConditionFilter<BaseExecutionContext, HttpConditionalPolicy> conditionFilter;

    @Mock(extraInterfaces = { HttpExecutionContextInternal.class })
    private HttpExecutionContext ctx;

    @Mock(extraInterfaces = HttpRequestInternal.class)
    private HttpRequest request;

    @Mock(extraInterfaces = HttpResponseInternal.class)
    private HttpResponse response;

    @Spy
    private Completable spyCompletable = Completable.complete();

    @BeforeEach
    void init() {
        lenient().when(policy.onRequest(ctx)).thenReturn(spyCompletable);
        lenient().when(policy.onMessageRequest(ctx)).thenReturn(spyCompletable);
        lenient().when(policy.onResponse(ctx)).thenReturn(spyCompletable);
        lenient().when(policy.onMessageResponse(ctx)).thenReturn(spyCompletable);

        lenient().when(ctx.request()).thenReturn(request);
        lenient().when(ctx.response()).thenReturn(response);
    }

    @ParameterizedTest
    @NullAndEmptySource
    void shouldNotExecuteConditionOnRequestWhenNoCondition(String condition) {
        final HttpConditionalPolicy cut = new HttpConditionalPolicy(policy, condition, conditionFilter);

        cut.onRequest(ctx).test().assertComplete();

        verify(policy).onRequest(ctx);
        verify(spyCompletable).subscribe(any(CompletableObserver.class));
        verifyNoMoreInteractions(policy);
        verifyNoInteractions(conditionFilter);
    }

    @ParameterizedTest
    @NullAndEmptySource
    void shouldNotExecuteConditionOnResponseWhenNoCondition(String condition) {
        final HttpConditionalPolicy cut = new HttpConditionalPolicy(policy, condition, conditionFilter);

        cut.onResponse(ctx).test().assertComplete();

        verify(policy).onResponse(ctx);
        verify(spyCompletable).subscribe(any(CompletableObserver.class));
        verifyNoMoreInteractions(policy);
        verifyNoInteractions(conditionFilter);
    }

    @ParameterizedTest
    @NullAndEmptySource
    void shouldDelegateToUnderlyingPolicyOnMessageRequestWhenNoCondition(String condition) {
        final HttpConditionalPolicy cut = new HttpConditionalPolicy(policy, condition, conditionFilter);

        cut.onMessageRequest(ctx).test().assertComplete();

        verify(policy).onMessageRequest(ctx);
        verify(spyCompletable).subscribe(any(CompletableObserver.class));
        verifyNoMoreInteractions(policy);
        verifyNoInteractions(conditionFilter);
    }

    @ParameterizedTest
    @NullAndEmptySource
    void shouldDelegateToUnderlyingPolicyOnMessageResponseWhenNoCondition(String condition) {
        final HttpConditionalPolicy cut = new HttpConditionalPolicy(policy, condition, conditionFilter);

        cut.onMessageResponse(ctx).test().assertComplete();

        verify(policy).onMessageResponse(ctx);
        verify(spyCompletable).subscribe(any(CompletableObserver.class));
        verifyNoMoreInteractions(policy);
        verifyNoInteractions(conditionFilter);
    }

    @Test
    void shouldExecuteConditionAndPolicyOnRequest() {
        final HttpConditionalPolicy cut = new HttpConditionalPolicy(policy, CONDITION, conditionFilter);

        when(conditionFilter.filter(ctx, cut)).thenReturn(Maybe.just(cut));
        when(policy.id()).thenReturn(POLICY_ID);

        cut.onRequest(ctx).test().assertComplete();

        verify(policy).onRequest(ctx);
        verify(spyCompletable).subscribe(any(CompletableObserver.class));
        verify(policy).id();
    }

    @Test
    void shouldNotExecutePolicyOnRequestWhenConditionIsNotMet() {
        final HttpConditionalPolicy cut = new HttpConditionalPolicy(policy, CONDITION, conditionFilter);

        when(conditionFilter.filter(ctx, cut)).thenReturn(Maybe.empty());
        when(policy.id()).thenReturn(POLICY_ID);

        cut.onRequest(ctx).test().assertComplete();

        verify(policy, never()).onRequest(ctx);
        verify(spyCompletable, never()).subscribe(any(CompletableObserver.class));
        verify(policy).id();
    }

    @Test
    void shouldExecuteConditionAndPolicyOnResponse() {
        final HttpConditionalPolicy cut = new HttpConditionalPolicy(policy, CONDITION, conditionFilter);

        when(conditionFilter.filter(ctx, cut)).thenReturn(Maybe.just(cut));
        when(policy.id()).thenReturn(POLICY_ID);

        cut.onResponse(ctx).test().assertComplete();

        verify(policy).onResponse(ctx);
        verify(spyCompletable).subscribe(any(CompletableObserver.class));
        verify(policy).id();
    }

    @Test
    void shouldNotExecutePolicyOnResponseWhenConditionIsNotMet() {
        final HttpConditionalPolicy cut = new HttpConditionalPolicy(policy, CONDITION, conditionFilter);

        when(conditionFilter.filter(ctx, cut)).thenReturn(Maybe.empty());
        when(policy.id()).thenReturn(POLICY_ID);

        cut.onResponse(ctx).test().assertComplete();

        verify(policy, never()).onResponse(ctx);
        verify(spyCompletable, never()).subscribe(any(CompletableObserver.class));
        verify(policy).id();
    }

    @Test
    void shouldGetOriginalPolicyId() {
        final HttpConditionalPolicy cut = new HttpConditionalPolicy(policy, null, conditionFilter);

        when(policy.id()).thenReturn(POLICY_ID);
        assertEquals(POLICY_ID, cut.id());
    }

    @Test
    void shouldGetCondition() {
        final HttpConditionalPolicy cut = new HttpConditionalPolicy(policy, CONDITION, conditionFilter);

        assertEquals(CONDITION, cut.getCondition());
    }

    @Test
    void shouldStoreTriggerConditionInContextOnRequest() {
        final HttpConditionalPolicy cut = new HttpConditionalPolicy(policy, CONDITION, conditionFilter);
        when(policy.id()).thenReturn(POLICY_ID);
        when(conditionFilter.filter(ctx, cut)).thenReturn(Maybe.just(cut));

        cut.onRequest(ctx).test().assertComplete();

        verify((HttpExecutionContextInternal) ctx).setInternalAttribute("gravitee.policy.trigger.condition." + POLICY_ID, CONDITION);
    }

    @Test
    void shouldStoreTriggerConditionInContextOnResponse() {
        final HttpConditionalPolicy cut = new HttpConditionalPolicy(policy, CONDITION, conditionFilter);
        when(policy.id()).thenReturn(POLICY_ID);
        when(conditionFilter.filter(ctx, cut)).thenReturn(Maybe.just(cut));

        cut.onResponse(ctx).test().assertComplete();

        verify((HttpExecutionContextInternal) ctx).setInternalAttribute("gravitee.policy.trigger.condition." + POLICY_ID, CONDITION);
    }

    @Test
    void shouldStoreTriggerConditionInContextOnMessageRequest() {
        final HttpConditionalPolicy cut = new HttpConditionalPolicy(policy, CONDITION, conditionFilter);
        when(policy.id()).thenReturn(POLICY_ID);

        cut.onMessageRequest(ctx).test().assertComplete();

        verify((HttpExecutionContextInternal) ctx).setInternalAttribute("gravitee.policy.trigger.condition." + POLICY_ID, CONDITION);
    }

    @Test
    void shouldStoreTriggerConditionInContextOnMessageResponse() {
        final HttpConditionalPolicy cut = new HttpConditionalPolicy(policy, CONDITION, conditionFilter);
        when(policy.id()).thenReturn(POLICY_ID);

        cut.onMessageResponse(ctx).test().assertComplete();

        verify((HttpExecutionContextInternal) ctx).setInternalAttribute("gravitee.policy.trigger.condition." + POLICY_ID, CONDITION);
    }

    @Test
    void shouldNotStoreTriggerConditionWhenNoCondition() {
        final HttpConditionalPolicy cut = new HttpConditionalPolicy(policy, null, conditionFilter);
        lenient().when(policy.id()).thenReturn(POLICY_ID);

        cut.onRequest(ctx).test().assertComplete();

        verify((HttpExecutionContextInternal) ctx, never()).setInternalAttribute(
            eq("gravitee.policy.trigger.condition." + POLICY_ID),
            any()
        );
    }

    @Test
    void shouldStoreExecutedTrueWhenConditionMetOnRequest() {
        final HttpConditionalPolicy cut = new HttpConditionalPolicy(policy, CONDITION, conditionFilter);
        when(policy.id()).thenReturn(POLICY_ID);
        when(conditionFilter.filter(ctx, cut)).thenReturn(Maybe.just(cut));

        cut.onRequest(ctx).test().assertComplete();

        verify((HttpExecutionContextInternal) ctx).setInternalAttribute("gravitee.policy.trigger.executed." + POLICY_ID, true);
    }

    @Test
    void shouldStoreExecutedFalseWhenConditionNotMetOnRequest() {
        final HttpConditionalPolicy cut = new HttpConditionalPolicy(policy, CONDITION, conditionFilter);
        when(policy.id()).thenReturn(POLICY_ID);
        when(conditionFilter.filter(ctx, cut)).thenReturn(Maybe.empty());

        cut.onRequest(ctx).test().assertComplete();

        verify((HttpExecutionContextInternal) ctx).setInternalAttribute("gravitee.policy.trigger.executed." + POLICY_ID, false);
    }

    @Test
    void shouldStoreExecutedTrueWhenConditionMetOnResponse() {
        final HttpConditionalPolicy cut = new HttpConditionalPolicy(policy, CONDITION, conditionFilter);
        when(policy.id()).thenReturn(POLICY_ID);
        when(conditionFilter.filter(ctx, cut)).thenReturn(Maybe.just(cut));

        cut.onResponse(ctx).test().assertComplete();

        verify((HttpExecutionContextInternal) ctx).setInternalAttribute("gravitee.policy.trigger.executed." + POLICY_ID, true);
    }

    @Test
    void shouldStoreExecutedFalseWhenConditionNotMetOnResponse() {
        final HttpConditionalPolicy cut = new HttpConditionalPolicy(policy, CONDITION, conditionFilter);
        when(policy.id()).thenReturn(POLICY_ID);
        when(conditionFilter.filter(ctx, cut)).thenReturn(Maybe.empty());

        cut.onResponse(ctx).test().assertComplete();

        verify((HttpExecutionContextInternal) ctx).setInternalAttribute("gravitee.policy.trigger.executed." + POLICY_ID, false);
    }

    @Test
    void shouldStoreExecutedFalseWhenConditionDefinedOnMessageRequest() {
        final HttpConditionalPolicy cut = new HttpConditionalPolicy(policy, CONDITION, conditionFilter);
        when(policy.id()).thenReturn(POLICY_ID);

        cut.onMessageRequest(ctx).test().assertComplete();

        verify((HttpExecutionContextInternal) ctx).setInternalAttribute("gravitee.policy.trigger.executed." + POLICY_ID, false);
        verify(policy, never()).onMessageRequest(ctx);
    }

    @Test
    void shouldStoreExecutedFalseWhenConditionDefinedOnMessageResponse() {
        final HttpConditionalPolicy cut = new HttpConditionalPolicy(policy, CONDITION, conditionFilter);
        when(policy.id()).thenReturn(POLICY_ID);

        cut.onMessageResponse(ctx).test().assertComplete();

        verify((HttpExecutionContextInternal) ctx).setInternalAttribute("gravitee.policy.trigger.executed." + POLICY_ID, false);
        verify(policy, never()).onMessageResponse(ctx);
    }

    @Nested
    @DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
    class When_the_policy_has_a_span_identity {

        private final IdentifiedPolicy identifiedPolicy = new IdentifiedPolicy();

        @Test
        void should_expose_the_span_identity_when_the_condition_skips_the_request() {
            // Given
            final HttpConditionalPolicy cut = new HttpConditionalPolicy(identifiedPolicy, CONDITION, conditionFilter);
            when(conditionFilter.filter(ctx, cut)).thenReturn(Maybe.empty());

            // When
            cut.onRequest(ctx).test().assertComplete();

            // Then
            assertThat(identifiedPolicy.exposedContexts).containsExactly(ctx);
            assertThat(identifiedPolicy.executions).isZero();
        }

        @Test
        void should_expose_the_span_identity_when_the_condition_skips_the_response() {
            // Given
            final HttpConditionalPolicy cut = new HttpConditionalPolicy(identifiedPolicy, CONDITION, conditionFilter);
            when(conditionFilter.filter(ctx, cut)).thenReturn(Maybe.empty());

            // When
            cut.onResponse(ctx).test().assertComplete();

            // Then
            assertThat(identifiedPolicy.exposedContexts).containsExactly(ctx);
            assertThat(identifiedPolicy.executions).isZero();
        }

        @Test
        void should_leave_the_span_identity_to_the_policy_when_the_condition_is_met() {
            // Given
            final HttpConditionalPolicy cut = new HttpConditionalPolicy(identifiedPolicy, CONDITION, conditionFilter);
            when(conditionFilter.filter(ctx, cut)).thenReturn(Maybe.just(cut));

            // When
            cut.onRequest(ctx).test().assertComplete();

            // Then
            assertThat(identifiedPolicy.exposedContexts).isEmpty();
            assertThat(identifiedPolicy.executions).isEqualTo(1);
        }
    }

    private static class IdentifiedPolicy implements HttpPolicy, SpanIdentityPolicy {

        private final List<BaseExecutionContext> exposedContexts = new ArrayList<>();
        private int executions;

        @Override
        public String id() {
            return POLICY_ID;
        }

        @Override
        public Completable onRequest(HttpPlainExecutionContext ctx) {
            return Completable.fromAction(() -> executions++);
        }

        @Override
        public Completable onResponse(HttpPlainExecutionContext ctx) {
            return Completable.fromAction(() -> executions++);
        }

        @Override
        public void exposeSpanIdentity(BaseExecutionContext ctx) {
            exposedContexts.add(ctx);
        }
    }
}
