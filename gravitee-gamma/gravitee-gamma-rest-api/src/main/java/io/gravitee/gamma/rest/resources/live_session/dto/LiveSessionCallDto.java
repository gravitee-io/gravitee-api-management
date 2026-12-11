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
package io.gravitee.gamma.rest.resources.live_session.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonInclude;
import io.gravitee.gamma.rest.core.tracing.model.LiveSessionCall;
import java.time.Instant;

/**
 * A call of a live session as a client reads it. {@code startedAt} needs {@code @JsonFormat}, as in {@link LiveSessionDto}.
 *
 * @param id the span id of the server span of the call
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record LiveSessionCallDto(
    String id,
    String traceId,
    String method,
    String path,
    Integer status,
    long durationMs,
    @JsonFormat(shape = JsonFormat.Shape.STRING) Instant startedAt
) {
    public static LiveSessionCallDto from(LiveSessionCall call) {
        return new LiveSessionCallDto(
            call.id(),
            call.traceId(),
            call.method(),
            call.path(),
            call.status(),
            call.durationMs(),
            call.startedAt()
        );
    }
}
