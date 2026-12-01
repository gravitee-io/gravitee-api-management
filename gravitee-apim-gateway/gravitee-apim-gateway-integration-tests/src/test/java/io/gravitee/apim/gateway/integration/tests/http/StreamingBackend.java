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
package io.gravitee.apim.gateway.integration.tests.http;

import io.gravitee.definition.model.Api;
import io.vertx.core.Vertx;
import io.vertx.core.http.HttpServer;
import io.vertx.core.http.HttpServerRequest;
import io.vertx.core.http.HttpServerResponse;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * A backend that streams a chunk every {@link #CHUNK_INTERVAL_MS} for the duration asked by the `durationMs` query
 * parameter, and records, for each `id` query parameter, whether the stream ran to its end or its connection was closed before.
 */
final class StreamingBackend {

    static final long CHUNK_INTERVAL_MS = 100;
    private static final String START_FAILURE = "Unable to start the streaming backend";

    private final Vertx vertx = Vertx.vertx();
    private final Map<String, Stream> streams = new ConcurrentHashMap<>();
    private HttpServer server;

    static final class Stream {

        private volatile boolean completed;
        private volatile boolean closedBeforeEnd;

        boolean completed() {
            return completed;
        }

        boolean closedBeforeEnd() {
            return closedBeforeEnd;
        }
    }

    /**
     * Starts the backend on a random port, if not started yet, and makes every endpoint of the API target it.
     */
    void target(Api api) {
        if (server == null) {
            server = start();
        }
        final String target = "http://localhost:" + server.actualPort() + "/stream";
        api
            .getProxy()
            .getGroups()
            .forEach(group -> group.getEndpoints().forEach(endpoint -> endpoint.setTarget(target)));
    }

    private HttpServer start() {
        try {
            return vertx
                .createHttpServer()
                .requestHandler(this::stream)
                .listen(0)
                .toCompletionStage()
                .toCompletableFuture()
                .get(10, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(START_FAILURE, e);
        } catch (ExecutionException | TimeoutException e) {
            throw new IllegalStateException(START_FAILURE, e);
        }
    }

    Stream stream(String id) {
        return streams.get(id);
    }

    void close() {
        vertx.close();
    }

    private void stream(HttpServerRequest request) {
        final Stream stream = new Stream();
        streams.put(request.getParam("id"), stream);
        final long end = System.currentTimeMillis() + Long.parseLong(request.getParam("durationMs"));
        final HttpServerResponse response = request.response().setChunked(true).putHeader("Content-Type", "text/plain");
        response.closeHandler(v -> {
            if (!stream.completed) {
                stream.closedBeforeEnd = true;
            }
        });
        vertx.setPeriodic(CHUNK_INTERVAL_MS, timerId -> {
            if (stream.closedBeforeEnd || response.closed()) {
                vertx.cancelTimer(timerId);
            } else if (System.currentTimeMillis() >= end) {
                vertx.cancelTimer(timerId);
                stream.completed = true;
                response.end("end\n");
            } else {
                response.write("data\n");
            }
        });
    }
}
