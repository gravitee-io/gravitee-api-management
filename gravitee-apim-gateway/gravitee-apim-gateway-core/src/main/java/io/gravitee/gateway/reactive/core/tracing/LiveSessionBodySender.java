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
package io.gravitee.gateway.reactive.core.tracing;

import io.gravitee.node.api.opentelemetry.redaction.RedactionTimeoutException;
import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.api.logs.Severity;
import io.opentelemetry.api.trace.SpanContext;
import io.opentelemetry.api.trace.TraceFlags;
import io.opentelemetry.api.trace.TraceState;
import io.opentelemetry.sdk.common.CompletableResultCode;
import io.opentelemetry.sdk.common.InstrumentationScopeInfo;
import io.opentelemetry.sdk.logs.data.Body;
import io.opentelemetry.sdk.logs.data.LogRecordData;
import io.opentelemetry.sdk.logs.export.LogRecordExporter;
import io.opentelemetry.sdk.resources.Resource;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import lombok.CustomLog;
import org.jspecify.annotations.Nullable;

/**
 * Sends the bodies captured by all the live sessions of the gateway, each as one OpenTelemetry log linked to its span.
 * <p>
 * A single thread decodes, redacts and exports the bodies, as none of it can run on an event loop: a rule can take one
 * second, and the exporter writes its message on the calling thread. A body whose rules fail never leaves the gateway.
 * <p>
 * The bytes of a body go back to the {@link LiveSessionBodyBudget} once the collector has accepted or refused its log,
 * since the exporter holds the text until then. Two shares of the budget are taken once for all: one for the messages
 * being sent, which are copies, and one to tell that bodies were given up while the budget is full. Only the copies made
 * to decode and redact the one body being prepared are not counted.
 */
@CustomLog
public class LiveSessionBodySender {

    /** Far below the 20 MiB a collector takes over HTTP by default. */
    static final long MAX_SENDING_BYTES = 8L * 1024 * 1024;
    private static final long MAX_GIVEN_UP_LOGS_BYTES = 2L * 1024 * 1024;
    private static final int MAX_CONCURRENT_EXPORTS = 2;
    /** What a log takes besides its body, in memory as in a message. */
    static final int LOG_OVERHEAD = 1024;
    private static final int LOSS_REPORT_DELAY_SECONDS = 10;
    private static final String REDACTION_FAILED = "redaction_failed";
    private static final String REDACTION_TIMEOUT = "redaction_timeout";
    private static final InstrumentationScopeInfo SCOPE = InstrumentationScopeInfo.create("gravitee");

    private static final AttributeKey<String> BODY_ID = AttributeKey.stringKey("gravitee.live_session.body.id");
    private static final AttributeKey<String> BODY_SIDE = AttributeKey.stringKey("gravitee.live_session.body.side");
    private static final AttributeKey<Long> BODY_SIZE = AttributeKey.longKey("gravitee.live_session.body.size");
    private static final AttributeKey<String> BODY_NOT_CAPTURED_REASON = AttributeKey.stringKey(
        "gravitee.live_session.body.not_captured_reason"
    );
    private static final AttributeKey<Long> BODY_SIZE_DECLARED = AttributeKey.longKey("gravitee.live_session.body.size_declared");
    // Where the trace explorer looks for the scope of a log, as gravitee-reporter-otel writes it
    private static final AttributeKey<String> API_ID = AttributeKey.stringKey("gravitee.api.id");
    private static final AttributeKey<String> ENVIRONMENT_ID = AttributeKey.stringKey("gravitee.env.id");

    private final LogRecordExporter exporter;
    private final LiveSessionBodyBudget budget;
    private final LiveSessionBodyBudget givenUpLogs;
    private final long maxSendingBytes;
    private final long maxBodySize;
    private final ScheduledExecutorService executor = new ScheduledThreadPoolExecutor(1, task -> {
        var thread = new Thread(task, "gio-live-session-bodies");
        thread.setDaemon(true);
        return thread;
    });
    private volatile boolean stopped;

    // Only used by the thread of the sender
    private final Queue<PreparedLog> waiting = new ArrayDeque<>();
    private int exports;
    private long sendingBytes;

    private final AtomicLong lostForLackOfMemory = new AtomicLong();
    private final AtomicLong notTakenByTheCollector = new AtomicLong();
    private final AtomicBoolean lossReportPlanned = new AtomicBoolean();

    /**
     * @param exporter owned by this sender, which shuts it down
     * @param maxSize the size, in bytes, above which a body is given up
     */
    public LiveSessionBodySender(final LogRecordExporter exporter, final LiveSessionBodyBudget budget, final int maxSize) {
        this.exporter = exporter;
        this.budget = budget;
        this.maxSendingBytes = Math.min(MAX_SENDING_BYTES, budget.limit() / 2);
        this.maxBodySize = Math.min(maxSize, maxSendingBytes - LOG_OVERHEAD);
        this.givenUpLogs = new LiveSessionBodyBudget(Math.min(MAX_GIVEN_UP_LOGS_BYTES, budget.limit() / 10));
        budget.tryReserve(maxSendingBytes + givenUpLogs.limit());
    }

    public LiveSessionBody newBody() {
        return new LiveSessionBody(budget, maxBodySize);
    }

    /**
     * Sends a body that has ended, or the reason why it was given up. Never blocks.
     */
    public void send(final LiveSessionBodyLog log, final LiveSessionBody body) {
        if (!body.close()) {
            return;
        }
        LiveSessionBodyBudget logBudget = budget.tryReserve(LOG_OVERHEAD) ? budget : givenUpLogs;
        if (logBudget == givenUpLogs && !givenUpLogs.tryReserve(LOG_OVERHEAD)) {
            body.release();
            countLosses(lostForLackOfMemory, 1);
            return;
        }
        Runnable release = () -> {
            body.release();
            logBudget.release(LOG_OVERHEAD);
        };
        execute(
            () -> {
                if (stopped) {
                    release.run();
                } else {
                    prepareOrLose(log, body, release);
                    exportWaiting();
                }
            },
            release
        );
    }

    /**
     * Drops what waits. The exports in progress fail, which gives their bytes back.
     */
    public void stop() {
        stopped = true;
        execute(
            () -> {
                waiting.forEach(prepared -> prepared.release().run());
                waiting.clear();
            },
            () -> {}
        );
        executor.shutdown();
        exporter.shutdown();
    }

    private void execute(final Runnable task, final Runnable onStopped) {
        try {
            executor.execute(task);
        } catch (RejectedExecutionException e) {
            onStopped.run();
        }
    }

    /**
     * The thread goes on after an error, which is most likely a lack of memory: the bytes of the body must go back.
     */
    private void prepareOrLose(final LiveSessionBodyLog log, final LiveSessionBody body, final Runnable release) {
        try {
            waiting.add(prepare(log, body, release));
        } catch (RuntimeException | Error e) {
            release.run();
            countLosses(lostForLackOfMemory, 1);
        }
    }

    private PreparedLog prepare(final LiveSessionBodyLog log, final LiveSessionBody body, final Runnable release) {
        String text = body.notCapturedReason() == null ? redactedText(log, body) : "";
        long wireBytes = utf8Length(text) + LOG_OVERHEAD;
        if (wireBytes > maxSendingBytes) {
            body.refuse(LiveSessionBody.MAX_SIZE);
        } else if (!body.resize(heapBytes(text))) {
            body.refuse(LiveSessionBody.BUDGET);
        }
        if (body.notCapturedReason() != null) {
            text = "";
            wireBytes = LOG_OVERHEAD;
        }
        return new PreparedLog(toRecord(log, body, text), wireBytes, release);
    }

    /**
     * Nothing is logged about a failure, as its cause can hold a part of the body: the log of the body tells the reason.
     */
    private static String redactedText(final LiveSessionBodyLog log, final LiveSessionBody body) {
        try {
            return log.origin().redactor().redact(log.side().redactionName(), body.takeText(log.charset()));
        } catch (RedactionTimeoutException e) {
            body.refuse(REDACTION_TIMEOUT);
        } catch (RuntimeException | StackOverflowError e) {
            body.refuse(REDACTION_FAILED);
        }
        return "";
    }

    private static LogRecordData toRecord(final LiveSessionBodyLog log, final LiveSessionBody body, final String text) {
        String notCapturedReason = body.notCapturedReason();
        // A null value is left out
        var attributes = Attributes.builder()
            .put(BODY_ID, log.id())
            .put(BODY_SIDE, log.side().label())
            .put(BODY_SIZE, Long.valueOf(body.size()))
            .put(BODY_NOT_CAPTURED_REASON, notCapturedReason)
            .put(BODY_SIZE_DECLARED, notCapturedReason == null ? null : log.declaredSize())
            .put(API_ID, log.origin().apiId())
            .put(ENVIRONMENT_ID, log.origin().environmentId())
            .build();
        return new BodyRecord(
            log.origin().resource(),
            TimeUnit.MILLISECONDS.toNanos(System.currentTimeMillis()),
            SpanContext.create(log.traceId(), log.spanId(), TraceFlags.getSampled(), TraceState.getDefault()),
            Body.string(text),
            attributes
        );
    }

    private void exportWaiting() {
        while (exports < MAX_CONCURRENT_EXPORTS && fits(0)) {
            List<PreparedLog> message = new ArrayList<>();
            long messageBytes = 0;
            do {
                PreparedLog next = waiting.poll();
                message.add(next);
                messageBytes += next.wireBytes();
            } while (fits(messageBytes) && messageBytes + waiting.peek().wireBytes() <= maxSendingBytes / MAX_CONCURRENT_EXPORTS);
            export(message, messageBytes);
        }
    }

    private boolean fits(final long messageBytes) {
        return !waiting.isEmpty() && sendingBytes + messageBytes + waiting.peek().wireBytes() <= maxSendingBytes;
    }

    private void export(final List<PreparedLog> message, final long messageBytes) {
        exports++;
        sendingBytes += messageBytes;
        CompletableResultCode result = exportOrFail(message);
        result.whenComplete(() -> {
            message.forEach(prepared -> prepared.release().run());
            if (!result.isSuccess() && !stopped) {
                countLosses(notTakenByTheCollector, message.size());
            }
            execute(
                () -> {
                    exports--;
                    sendingBytes -= messageBytes;
                    exportWaiting();
                },
                () -> {}
            );
        });
    }

    /**
     * The exporter writes its message on this thread, which can run out of memory: the place of the message must go back.
     */
    private CompletableResultCode exportOrFail(final List<PreparedLog> message) {
        try {
            return exporter.export(message.stream().map(PreparedLog::data).toList());
        } catch (RuntimeException | Error e) {
            return CompletableResultCode.ofFailure();
        }
    }

    private void countLosses(final AtomicLong losses, final int count) {
        losses.addAndGet(count);
        if (lossReportPlanned.compareAndSet(false, true)) {
            try {
                executor.schedule(this::reportLosses, LOSS_REPORT_DELAY_SECONDS, TimeUnit.SECONDS);
            } catch (RejectedExecutionException e) {
                // Stopped meanwhile: nobody needs the report any more
            }
        }
    }

    private void reportLosses() {
        lossReportPlanned.set(false);
        log.warn(
            "Live session bodies lost without a log in the last {} seconds: {} for lack of memory, {} not taken by the collector",
            LOSS_REPORT_DELAY_SECONDS,
            lostForLackOfMemory.getAndSet(0),
            notTakenByTheCollector.getAndSet(0)
        );
    }

    /**
     * The JVM holds a text on one byte per character, or on two as soon as one of them is outside Latin-1.
     */
    private static long heapBytes(final String text) {
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) > 0xFF) {
                return text.length() * 2L;
            }
        }
        return text.length();
    }

    private static long utf8Length(final String text) {
        long bytes = 0;
        for (int i = 0; i < text.length(); i++) {
            char character = text.charAt(i);
            // A surrogate pair takes four bytes, two for each half
            bytes += character < 0x80 ? 1 : character < 0x800 || Character.isSurrogate(character) ? 2 : 3;
        }
        return bytes;
    }

    private record PreparedLog(LogRecordData data, long wireBytes, Runnable release) {}

    private record BodyRecord(
        Resource getResource,
        long getTimestampEpochNanos,
        SpanContext getSpanContext,
        Body getBody,
        Attributes getAttributes
    ) implements LogRecordData {
        @Override
        public InstrumentationScopeInfo getInstrumentationScopeInfo() {
            return SCOPE;
        }

        @Override
        public long getObservedTimestampEpochNanos() {
            return getTimestampEpochNanos;
        }

        @Override
        public Severity getSeverity() {
            return Severity.INFO;
        }

        @Override
        public @Nullable String getSeverityText() {
            return Severity.INFO.name();
        }

        @Override
        public int getTotalAttributeCount() {
            return getAttributes.size();
        }
    }
}
