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
import io.gravitee.gateway.reactive.core.tracing.LiveSessionBodyLog;
import io.gravitee.gateway.reactive.core.tracing.LiveSessionBodySender;
import io.gravitee.node.api.Node;
import io.gravitee.node.api.opentelemetry.Span;
import io.gravitee.node.api.opentelemetry.internal.InternalRequest;
import io.gravitee.node.opentelemetry.tracer.span.OpenTelemetrySpan;
import io.opentelemetry.api.trace.SpanContext;
import io.opentelemetry.api.trace.TraceFlags;
import io.opentelemetry.api.trace.TraceState;
import io.opentelemetry.context.Context;
import io.opentelemetry.sdk.common.CompletableResultCode;
import io.opentelemetry.sdk.logs.data.LogRecordData;
import io.opentelemetry.sdk.logs.export.LogRecordExporter;
import io.opentelemetry.sdk.resources.Resource;
import io.reactivex.rxjava3.core.Completable;
import io.reactivex.rxjava3.core.Flowable;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/**
 * A real execution context, with a request and a response relying on a real buffer flow, traced verbosely and captured
 * by a live session. Only the tracer, the exporter of the logs and the component provider of the logger are mocks.
 */
final class LiveSessionFixture {

    record RecordedEvent(String name, Map<String, Object> attributes) {}

    final TestRequest request = new TestRequest();
    final TestResponse response = new TestResponse();
    final DefaultExecutionContext ctx = new DefaultExecutionContext(request, response);
    final Tracer tracer = mock(Tracer.class);
    final List<RecordedEvent> events = new ArrayList<>();
    final Span span = new OpenTelemetrySpan<>(
        null,
        Context.root().with(
            io.opentelemetry.api.trace.Span.wrap(
                SpanContext.create("0af7651916cd43dd8448eb211c80319c", "b7ad6b7169203331", TraceFlags.getSampled(), TraceState.getDefault())
            )
        ),
        null,
        false,
        null
    ) {
        @Override
        public Span addEvent(final String name, final Map<String, Object> attributes) {
            events.add(new RecordedEvent(name, new LinkedHashMap<>(attributes)));
            return this;
        }
    };
    private final BlockingQueue<LogRecordData> logs = new LinkedBlockingQueue<>();

    LiveSessionFixture() {
        lenient().when(tracer.startSpanFrom(any(InternalRequest.class))).thenReturn(span);
        ComponentProvider componentProvider = mock(ComponentProvider.class);
        lenient().when(componentProvider.getComponent(Node.class)).thenReturn(mock(Node.class));
        ctx.tracer(tracer).componentProvider(componentProvider);
        ctx.putInternalAttribute(InternalContextAttributes.ATTR_INTERNAL_TRACING_ENABLED, true);
        ctx.putInternalAttribute(InternalContextAttributes.ATTR_INTERNAL_TRACING_VERBOSE_ENABLED, true);
    }

    /**
     * Without a logs endpoint: the events say so instead of carrying an id.
     */
    LiveSessionFixture withBodyCaptureWithoutLogsEndpoint() {
        return withBodyCapture(null);
    }

    LiveSessionFixture withBodyCapture() {
        var sender = new LiveSessionBodySender(exporter(), new LiveSessionBodyBudget(1024 * 1024), 1024);
        var origin = new LiveSessionBodyLog.Origin(Resource.empty(), (name, value) -> value, "api-1", "env-1");
        return withBodyCapture(new LiveSessionBodyCaptureSettings.Destination(sender, origin, false));
    }

    private LiveSessionFixture withBodyCapture(final LiveSessionBodyCaptureSettings.Destination destination) {
        ctx.putInternalAttribute(
            LiveSessionBodyCaptureSettings.ATTR_INTERNAL_LIVE_SESSION_BODY_CAPTURE,
            new LiveSessionBodyCaptureSettings(new LoggableContentType(), () -> false, destination)
        );
        return this;
    }

    /**
     * Waits for the next body sent.
     */
    String nextLog() throws InterruptedException {
        LogRecordData log = logs.poll(10, TimeUnit.SECONDS);
        return log == null ? null : log.getBody().asString();
    }

    private LogRecordExporter exporter() {
        LogRecordExporter exporter = mock(LogRecordExporter.class);
        lenient()
            .when(exporter.export(any()))
            .thenAnswer(invocation -> {
                logs.addAll(invocation.getArgument(0));
                return CompletableResultCode.ofSuccess();
            });
        return exporter;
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
