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

import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.Tracer;
import io.opentelemetry.context.Context;
import io.opentelemetry.sdk.common.CompletableResultCode;
import io.opentelemetry.sdk.trace.ReadWriteSpan;
import io.opentelemetry.sdk.trace.SdkTracerProvider;
import io.opentelemetry.sdk.trace.SpanProcessor;
import io.opentelemetry.sdk.trace.data.SpanData;
import io.opentelemetry.sdk.trace.export.BatchSpanProcessor;
import io.opentelemetry.sdk.trace.export.SpanExporter;
import java.util.Collection;
import java.util.concurrent.TimeUnit;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Level;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OperationsPerInvocation;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.TearDown;
import org.openjdk.jmh.annotations.Threads;
import org.openjdk.jmh.annotations.Warmup;
import org.openjdk.jmh.runner.Runner;
import org.openjdk.jmh.runner.RunnerException;
import org.openjdk.jmh.runner.options.Options;
import org.openjdk.jmh.runner.options.OptionsBuilder;

/**
 * Cost of the export processor of a live session tracer: the batch processor alone, as for a session without statuses,
 * or wrapped by the trace selection with every request kept or every request dropped. Three measures:
 * <ul>
 *     <li>{@code trace}: one whole request, its children then its root, created and ended through a tracer;</li>
 *     <li>{@code child_span}: the start and end of one child span of a pending request, per span, measured over 49 children
 *     whatever {@code spansPerTrace};</li>
 *     <li>{@code root_decision}: the end of a root whose children are pending, which forwards them when it is kept.</li>
 * </ul>
 * The last two call the processor directly, the request being opened and closed outside the measure. Their operations
 * are short, so the timestamps around each invocation weigh a few tens of nanoseconds on every pipeline alike.
 */
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@Warmup(iterations = 3, time = 1)
@Measurement(iterations = 5, time = 1)
@Fork(value = 1)
@State(Scope.Benchmark)
public class RequestSelectingSpanProcessorBenchmark {

    public static void main(String[] args) throws RunnerException {
        Options opt = new OptionsBuilder().include(RequestSelectingSpanProcessorBenchmark.class.getSimpleName()).forks(1).build();
        new Runner(opt).run();
    }

    @Param({ "10", "50" })
    private int spansPerTrace;

    @Param({ "batch", "selecting-kept", "selecting-dropped" })
    private String pipeline;

    private SdkTracerProvider provider;
    private Tracer tracer;
    private SpanProcessor exportProcessor;
    private SdkTracerProvider spanFactory;

    @Setup
    public void setup() {
        SpanProcessor batch = BatchSpanProcessor.builder(new NoopExporter()).build();
        exportProcessor = switch (pipeline) {
            case "batch" -> batch;
            case "selecting-kept" -> new RequestSelectingSpanProcessor(batch, root -> true, 10_000, () -> false);
            case "selecting-dropped" -> new RequestSelectingSpanProcessor(batch, root -> false, 10_000, () -> false);
            default -> throw new IllegalArgumentException("Unknown pipeline " + pipeline);
        };
        provider = SdkTracerProvider.builder().addSpanProcessor(exportProcessor).build();
        tracer = provider.get("benchmark");
        spanFactory = SdkTracerProvider.builder().build();
    }

    @TearDown
    public void tearDown() {
        provider.close();
        spanFactory.close();
    }

    private static final int CHILDREN_PER_INVOCATION = 49;

    @State(Scope.Thread)
    public abstract static class Request {

        ReadWriteSpan root;
        ReadWriteSpan[] children;

        @Setup(Level.Trial)
        public void create(final RequestSelectingSpanProcessorBenchmark benchmark) {
            var factory = benchmark.spanFactory.get("benchmark");
            root = (ReadWriteSpan) factory.spanBuilder("root").setNoParent().startSpan();
            var parent = Context.root().with(root);
            children = new ReadWriteSpan[childCount(benchmark)];
            for (int i = 0; i < children.length; i++) {
                children[i] = (ReadWriteSpan) factory.spanBuilder("child").setParent(parent).startSpan();
            }
        }

        abstract int childCount(RequestSelectingSpanProcessorBenchmark benchmark);
    }

    @State(Scope.Thread)
    public static class OpenRequest extends Request {

        @Override
        int childCount(final RequestSelectingSpanProcessorBenchmark benchmark) {
            return CHILDREN_PER_INVOCATION;
        }

        @Setup(Level.Invocation)
        public void open(final RequestSelectingSpanProcessorBenchmark benchmark) {
            benchmark.exportProcessor.onStart(Context.root(), root);
        }

        @TearDown(Level.Invocation)
        public void close(final RequestSelectingSpanProcessorBenchmark benchmark) {
            benchmark.exportProcessor.onEnd(root);
        }
    }

    @State(Scope.Thread)
    public static class PendingRequest extends Request {

        @Override
        int childCount(final RequestSelectingSpanProcessorBenchmark benchmark) {
            return benchmark.spansPerTrace - 1;
        }

        @Setup(Level.Invocation)
        public void fill(final RequestSelectingSpanProcessorBenchmark benchmark) {
            var processor = benchmark.exportProcessor;
            processor.onStart(Context.root(), root);
            for (var child : children) {
                processor.onStart(Context.root().with(root), child);
                processor.onEnd(child);
            }
        }
    }

    @Benchmark
    @Threads(1)
    public void trace_on_1_thread() {
        endTrace();
    }

    @Benchmark
    @Threads(4)
    public void trace_on_4_threads() {
        endTrace();
    }

    @Benchmark
    @Threads(1)
    @OperationsPerInvocation(CHILDREN_PER_INVOCATION)
    public void child_span_on_1_thread(final OpenRequest request) {
        endChildren(request);
    }

    @Benchmark
    @Threads(4)
    @OperationsPerInvocation(CHILDREN_PER_INVOCATION)
    public void child_span_on_4_threads(final OpenRequest request) {
        endChildren(request);
    }

    @Benchmark
    @Threads(1)
    public void root_decision_on_1_thread(final PendingRequest request) {
        exportProcessor.onEnd(request.root);
    }

    @Benchmark
    @Threads(4)
    public void root_decision_on_4_threads(final PendingRequest request) {
        exportProcessor.onEnd(request.root);
    }

    private void endTrace() {
        Span root = tracer.spanBuilder("root").setNoParent().startSpan();
        var parent = Context.root().with(root);
        for (int i = 1; i < spansPerTrace; i++) {
            tracer.spanBuilder("child").setParent(parent).startSpan().end();
        }
        root.end();
    }

    private void endChildren(final Request request) {
        var parent = Context.root().with(request.root);
        for (var child : request.children) {
            exportProcessor.onStart(parent, child);
            exportProcessor.onEnd(child);
        }
    }

    private static final class NoopExporter implements SpanExporter {

        @Override
        public CompletableResultCode export(final Collection<SpanData> spans) {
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
}
