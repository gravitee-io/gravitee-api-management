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

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.gravitee.gateway.policy.PolicyInitializationException;
import io.gravitee.gateway.reactive.api.ExecutionFailure;
import io.gravitee.gateway.reactive.api.ExecutionPhase;
import io.gravitee.gateway.reactive.api.context.http.HttpMessageExecutionContext;
import io.gravitee.gateway.reactive.api.context.http.HttpMessageRequest;
import io.gravitee.gateway.reactive.api.context.http.HttpMessageResponse;
import io.gravitee.gateway.reactive.api.message.Message;
import io.gravitee.gateway.reactive.core.context.DefaultExecutionContext;
import io.gravitee.gateway.reactive.core.context.interruption.InterruptionFailureException;
import io.reactivex.rxjava3.core.Completable;
import io.reactivex.rxjava3.core.Maybe;
import io.reactivex.rxjava3.observers.BaseTestConsumer;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.stubbing.Answer;

/**
 * @author GraviteeSource Team
 */
@ExtendWith(MockitoExtension.class)
class InitializationFailedPolicyTest {

    private static final PolicyInitializationException CAUSE = new PolicyInitializationException(
        "broken",
        new IllegalStateException("Mock context failure")
    );

    private final DefaultExecutionContext ctx = TestExecutionContexts.httpExecutionContext();

    private final InitializationFailedPolicy cut = new InitializationFailedPolicy("broken", CAUSE);

    @Test
    void should_reject_the_request() {
        assertInitializationFailure(cut.onRequest(ctx).test());
    }

    @Test
    void should_reject_the_response() {
        assertInitializationFailure(cut.onResponse(ctx).test());
    }

    @ParameterizedTest
    @EnumSource(value = ExecutionPhase.class, names = { "MESSAGE_REQUEST", "MESSAGE_RESPONSE" })
    void should_reject_every_message(ExecutionPhase phase) {
        HttpMessageExecutionContext messageCtx = mock(HttpMessageExecutionContext.class);
        AtomicReference<Function<Message, Maybe<Message>>> onMessage = new AtomicReference<>();
        Answer<Completable> captureOnMessage = invocation -> {
            onMessage.set(invocation.getArgument(0));
            return Completable.complete();
        };
        when(messageCtx.interruptMessageWith(any())).thenAnswer(invocation ->
            Maybe.error(new InterruptionFailureException(invocation.getArgument(0)))
        );

        final Completable phaseExecution;
        if (phase == ExecutionPhase.MESSAGE_REQUEST) {
            HttpMessageRequest messageRequest = mock(HttpMessageRequest.class);
            when(messageCtx.request()).thenReturn(messageRequest);
            when(messageRequest.onMessage(any())).thenAnswer(captureOnMessage);
            phaseExecution = cut.onMessageRequest(messageCtx);
        } else {
            HttpMessageResponse messageResponse = mock(HttpMessageResponse.class);
            when(messageCtx.response()).thenReturn(messageResponse);
            when(messageResponse.onMessage(any())).thenAnswer(captureOnMessage);
            phaseExecution = cut.onMessageResponse(messageCtx);
        }

        phaseExecution.test().assertComplete();
        assertInitializationFailure(onMessage.get().apply(mock(Message.class)).test());
    }

    private static void assertInitializationFailure(BaseTestConsumer<?, ?> observer) {
        observer.assertError(
            error ->
                error instanceof InterruptionFailureException interruption && isInitializationFailure(interruption.getExecutionFailure())
        );
    }

    private static boolean isInitializationFailure(ExecutionFailure failure) {
        return (
            failure.statusCode() == 500 &&
            "POLICY_INITIALIZATION_FAILED".equals(failure.key()) &&
            "Internal Server Error".equals(failure.message()) &&
            failure.cause() == CAUSE
        );
    }
}
