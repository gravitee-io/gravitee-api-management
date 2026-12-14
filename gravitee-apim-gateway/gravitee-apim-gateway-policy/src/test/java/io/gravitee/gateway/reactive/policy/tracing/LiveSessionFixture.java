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
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;

import io.gravitee.gateway.api.buffer.Buffer;
import io.gravitee.gateway.api.http.HttpHeaders;
import io.gravitee.gateway.core.component.ComponentProvider;
import io.gravitee.gateway.core.logging.LoggableContentType;
import io.gravitee.gateway.reactive.api.ExecutionPhase;
import io.gravitee.gateway.reactive.api.context.InternalContextAttributes;
import io.gravitee.gateway.reactive.api.tracing.Tracer;
import io.gravitee.gateway.reactive.core.context.AbstractRequest;
import io.gravitee.gateway.reactive.core.context.AbstractResponse;
import io.gravitee.gateway.reactive.core.context.DefaultExecutionContext;
import io.gravitee.gateway.reactive.core.tracing.LiveSessionBodyBudget;
import io.gravitee.gateway.reactive.core.tracing.LiveSessionBodyCaptureSettings;
import io.gravitee.node.api.Node;
import io.gravitee.node.api.opentelemetry.Span;
import io.gravitee.node.api.opentelemetry.internal.InternalRequest;
import io.reactivex.rxjava3.core.Completable;
import io.reactivex.rxjava3.core.Flowable;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * A real execution context, with a request and a response relying on a real buffer flow, traced verbosely and captured
 * by a live session. Only the tracer and its span, to record the events, and the component provider of the logger are
 * mocks.
 */
final class LiveSessionFixture {

    record RecordedEvent(String name, Map<String, Object> attributes) {}

    final TestRequest request = new TestRequest();
    final TestResponse response = new TestResponse();
    final DefaultExecutionContext ctx = new DefaultExecutionContext(request, response);
    final Tracer tracer = mock(Tracer.class);
    final Span span = mock(Span.class);
    final List<RecordedEvent> events = new ArrayList<>();

    LiveSessionFixture() {
        lenient().when(tracer.startSpanFrom(any(InternalRequest.class))).thenReturn(span);
        lenient()
            .when(span.addEvent(anyString(), anyMap()))
            .thenAnswer(invocation -> {
                events.add(new RecordedEvent(invocation.getArgument(0), new LinkedHashMap<>(invocation.getArgument(1))));
                return span;
            });
        ComponentProvider componentProvider = mock(ComponentProvider.class);
        lenient().when(componentProvider.getComponent(Node.class)).thenReturn(mock(Node.class));
        ctx.tracer(tracer).componentProvider(componentProvider);
        ctx.putInternalAttribute(InternalContextAttributes.ATTR_INTERNAL_TRACING_ENABLED, true);
        ctx.putInternalAttribute(InternalContextAttributes.ATTR_INTERNAL_TRACING_VERBOSE_ENABLED, true);
    }

    LiveSessionFixture withBodyCapture(final int maxSize) {
        return withBodyCapture(new LiveSessionBodyCaptureSettings(maxSize, new LoggableContentType(), () -> false, unlimitedBudget()));
    }

    /**
     * A budget no test body reaches.
     */
    static LiveSessionBodyBudget unlimitedBudget() {
        return new LiveSessionBodyBudget(Long.MAX_VALUE / 2);
    }

    LiveSessionFixture withBodyCapture(final LiveSessionBodyCaptureSettings settings) {
        ctx.putInternalAttribute(LiveSessionBodyCaptureSettings.ATTR_INTERNAL_LIVE_SESSION_BODY_CAPTURE, settings);
        return this;
    }

    /**
     * Runs the hook around a policy the way the hook pipeline does: {@code pre}, the policy, then {@code post}.
     */
    void runPolicy(final TracingPolicyHook hook, final String id, final ExecutionPhase executionPhase, final Supplier<Completable> policy) {
        hook
            .pre(id, ctx, executionPhase)
            .andThen(Completable.defer(policy::get))
            .andThen(Completable.defer(() -> hook.post(id, ctx, executionPhase)))
            .test()
            .assertComplete();
    }

    void runPolicy(final TracingPolicyHook hook, final String id, final ExecutionPhase executionPhase) {
        runPolicy(hook, id, executionPhase, Completable::complete);
    }

    RecordedEvent event(final int index) {
        return events.get(index);
    }

    static Flowable<Buffer> chunks(final String... chunks) {
        return Flowable.fromArray(chunks).map(Buffer::buffer);
    }

    static final class TestRequest extends AbstractRequest {

        TestRequest() {
            this.id = "request-id";
            this.headers = HttpHeaders.create();
        }

        TestRequest withBody(final String contentType, final Flowable<Buffer> chunks, final long contentLength) {
            withChunks(contentType, chunks);
            headers.set("Content-Length", Long.toString(contentLength));
            return this;
        }

        TestRequest withChunks(final String contentType, final Flowable<Buffer> chunks) {
            if (contentType != null) {
                headers.set("Content-Type", contentType);
            }
            chunks(chunks);
            return this;
        }
    }

    static final class TestResponse extends AbstractResponse {

        TestResponse() {
            this.headers = HttpHeaders.create();
        }

        TestResponse withBody(final String contentType, final Flowable<Buffer> chunks, final long contentLength) {
            withChunks(contentType, chunks);
            headers.set("Content-Length", Long.toString(contentLength));
            return this;
        }

        TestResponse withChunks(final String contentType, final Flowable<Buffer> chunks) {
            if (contentType != null) {
                headers.set("Content-Type", contentType);
            }
            chunks(chunks);
            return this;
        }
    }
}
