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
package io.gravitee.repository.tracing.model;

import java.time.Instant;

/**
 * A call captured by a live session, read on its server span: one call per span of kind {@code SERVER}, so the calls
 * sharing a trace (a client sending the same {@code traceparent} twice) stay distinct.
 *
 * @param spanId the span id of the server span, which identifies the call
 * @param traceId the trace holding the call
 * @param method the HTTP method, always set on a gateway server span
 * @param path the request target, query string included, {@code null} when the span carries none
 * @param status the HTTP status code, {@code null} when the span carries none (a connection closed before a response)
 * @param durationMs the duration of the call, in whole milliseconds
 * @param startedAt the start time of the call, at the resolution the backend sorts calls on
 *
 * @author GraviteeSource Team
 */
public record SessionCall(String spanId, String traceId, String method, String path, Integer status, long durationMs, Instant startedAt) {}
