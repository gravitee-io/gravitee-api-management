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
package io.gravitee.apim.integration.tests.tracing;

import static org.assertj.core.api.Assertions.assertThat;

import com.google.protobuf.InvalidProtocolBufferException;
import com.google.protobuf.UnknownFieldSet;
import io.vertx.core.Vertx;
import io.vertx.core.http.HttpServer;
import io.vertx.core.http.HttpServerOptions;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Collectors;

/**
 * Receives the spans and the log records of a gateway over OTLP/HTTP. The messages are read without the OTLP classes, by
 * the field numbers of opentelemetry-proto.
 */
final class OtlpHttpCollector {

    record SpanEvent(String name, Map<String, String> attributes) {}

    record Span(String traceId, String spanId, String name, List<SpanEvent> events) {}

    record LogRecord(String traceId, String spanId, String body, Map<String, String> attributes) {}

    private static final String BODY_ID = "gravitee.live_session.body.id";

    final List<Span> spans = new CopyOnWriteArrayList<>();
    final List<LogRecord> logs = new CopyOnWriteArrayList<>();
    private final Vertx vertx = Vertx.vertx();
    private HttpServer server;

    /** Does nothing when already started: a gateway can be configured more than once. */
    void start() {
        if (server != null) {
            return;
        }
        server = vertx
            .createHttpServer(new HttpServerOptions().setDecompressionSupported(true))
            .requestHandler(request ->
                request
                    .body()
                    .onSuccess(body -> {
                        read(request.path(), body.getBytes());
                        request.response().putHeader("Content-Type", "application/x-protobuf").end();
                    })
            )
            .listen(0)
            .toCompletionStage()
            .toCompletableFuture()
            .join();
    }

    void stop() {
        vertx.close();
    }

    int port() {
        return server.actualPort();
    }

    String logsEndpoint() {
        return "http://localhost:" + port() + "/v1/logs";
    }

    /**
     * The log of the body an event carries the id of.
     */
    LogRecord bodyLog(final String bodyId) {
        var bodyLogs = logs
            .stream()
            .filter(log -> bodyId != null && bodyId.equals(log.attributes().get(BODY_ID)))
            .toList();
        assertThat(bodyLogs).as("logs of the body %s", bodyId).hasSize(1);
        return bodyLogs.getFirst();
    }

    private void read(final String path, final byte[] message) {
        // resource_spans or resource_logs, then scope_spans or scope_logs, then spans or log_records
        for (UnknownFieldSet resource : messages(parse(message), 1)) {
            for (UnknownFieldSet scope : messages(resource, 2)) {
                for (UnknownFieldSet item : messages(scope, 2)) {
                    if (path.endsWith("/v1/logs")) {
                        logs.add(new LogRecord(id(item, 9), id(item, 10), value(messages(item, 5).get(0)), attributes(item, 6)));
                    } else {
                        var events = messages(item, 11)
                            .stream()
                            .map(event -> new SpanEvent(text(event, 2), attributes(event, 3)))
                            .toList();
                        spans.add(new Span(id(item, 1), id(item, 2), text(item, 5), events));
                    }
                }
            }
        }
    }

    private static UnknownFieldSet parse(final byte[] message) {
        try {
            return UnknownFieldSet.parseFrom(message);
        } catch (InvalidProtocolBufferException e) {
            throw new IllegalStateException(e);
        }
    }

    private static List<UnknownFieldSet> messages(final UnknownFieldSet message, final int field) {
        return message
            .getField(field)
            .getLengthDelimitedList()
            .stream()
            .map(bytes -> parse(bytes.toByteArray()))
            .toList();
    }

    private static String id(final UnknownFieldSet message, final int field) {
        var values = message.getField(field).getLengthDelimitedList();
        return values.isEmpty() ? "" : HexFormat.of().formatHex(values.get(0).toByteArray());
    }

    private static String text(final UnknownFieldSet message, final int field) {
        var values = message.getField(field).getLengthDelimitedList();
        return values.isEmpty() ? "" : values.get(0).toStringUtf8();
    }

    /** string_value, else int_value */
    private static String value(final UnknownFieldSet any) {
        return any.hasField(3) ? String.valueOf(any.getField(3).getVarintList().get(0)) : text(any, 1);
    }

    private static Map<String, String> attributes(final UnknownFieldSet message, final int field) {
        return messages(message, field)
            .stream()
            .collect(Collectors.toMap(attribute -> text(attribute, 1), attribute -> value(messages(attribute, 2).get(0))));
    }
}
