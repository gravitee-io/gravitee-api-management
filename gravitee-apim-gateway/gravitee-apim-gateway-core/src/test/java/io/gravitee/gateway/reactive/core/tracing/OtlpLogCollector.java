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

import com.google.protobuf.InvalidProtocolBufferException;
import com.google.protobuf.UnknownFieldSet;
import io.vertx.core.Vertx;
import io.vertx.core.http.HttpServer;
import io.vertx.core.http.HttpServerRequest;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

/**
 * A collector that receives logs over OTLP/HTTP and answers each message only when told to. The messages are read without
 * the OTLP classes, by the field numbers of opentelemetry-proto.
 */
final class OtlpLogCollector {

    record Log(String traceId, String spanId, String body, Map<String, String> attributes, Map<String, String> resource) {
        String attribute(final String name) {
            return attributes.get(name);
        }
    }

    record Message(List<Log> logs, int size, HttpServerRequest request) {
        void answer(final int status) {
            request.response().setStatusCode(status).putHeader("Content-Type", "application/x-protobuf").end();
        }
    }

    private final List<Message> messages = new CopyOnWriteArrayList<>();
    private final Vertx vertx = Vertx.vertx();
    private HttpServer server;
    private volatile int status;

    /** Answers the messages received so far and the next ones. */
    void answerAll(final int answer) {
        status = answer;
        messages
            .stream()
            .filter(message -> !message.request().response().ended())
            .forEach(message -> message.answer(answer));
    }

    List<Message> messages() {
        return messages;
    }

    List<Log> logs() {
        return messages
            .stream()
            .flatMap(message -> message.logs().stream())
            .toList();
    }

    String endpoint() {
        return "http://localhost:" + server.actualPort() + "/v1/logs";
    }

    void start() throws Exception {
        server = vertx
            .createHttpServer()
            .requestHandler(request ->
                request
                    .body()
                    .onSuccess(body -> {
                        var message = new Message(read(body.getBytes()), body.length(), request);
                        messages.add(message);
                        if (status != 0) {
                            message.answer(status);
                        }
                    })
            )
            .listen(0)
            .toCompletionStage()
            .toCompletableFuture()
            .get(10, TimeUnit.SECONDS);
    }

    void stop() {
        vertx.close().toCompletionStage().toCompletableFuture().join();
    }

    private static List<Log> read(final byte[] message) {
        return children(parse(message), 1)
            .stream()
            .flatMap(resourceLogs -> {
                var resource = attributes(children(resourceLogs, 1).get(0), 1);
                return children(resourceLogs, 2)
                    .stream()
                    .flatMap(scopeLogs -> children(scopeLogs, 2).stream())
                    .map(log -> new Log(id(log, 9), id(log, 10), value(children(log, 5).get(0)), attributes(log, 6), resource));
            })
            .toList();
    }

    private static UnknownFieldSet parse(final byte[] message) {
        try {
            return UnknownFieldSet.parseFrom(message);
        } catch (InvalidProtocolBufferException e) {
            throw new IllegalStateException(e);
        }
    }

    private static List<UnknownFieldSet> children(final UnknownFieldSet message, final int field) {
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

    /** {@code string_value}, else {@code int_value}. */
    private static String value(final UnknownFieldSet any) {
        return any.hasField(3) ? String.valueOf(any.getField(3).getVarintList().get(0)) : text(any, 1);
    }

    private static Map<String, String> attributes(final UnknownFieldSet message, final int field) {
        return children(message, field)
            .stream()
            .collect(Collectors.toMap(attribute -> text(attribute, 1), attribute -> value(children(attribute, 2).get(0))));
    }
}
