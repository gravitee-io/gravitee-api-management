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
package io.gravitee.gamma.rest.core.tracing.model;

import java.time.Instant;
import lombok.Builder;

/**
 * One call a live session captured, read on the server span of the call.
 *
 * @param id the span id of the server span: several calls can share one trace
 * @param path as the gateway recorded it, query string included; null when the gateway could not read the request target
 * @param status null when the server span carries none
 * @param startedAt at the precision the tracing backend sorts on, so that an anchor built from it matches the call exactly
 */
@Builder(toBuilder = true)
public record LiveSessionCall(String id, String traceId, String method, String path, Integer status, long durationMs, Instant startedAt) {}
