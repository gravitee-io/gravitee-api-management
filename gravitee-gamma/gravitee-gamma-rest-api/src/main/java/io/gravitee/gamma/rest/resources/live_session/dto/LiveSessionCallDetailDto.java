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

import com.fasterxml.jackson.annotation.JsonInclude;
import io.gravitee.gamma.rest.core.live_session.use_case.GetLiveSessionCallUseCase;
import io.gravitee.gamma.rest.resources.tracing.dto.SpanDto;
import io.gravitee.gamma.rest.resources.tracing.dto.TraceDetailDto;
import java.util.List;

/**
 * One call a live session captured: the fields of the detail of a trace, read on the spans of the call, in the format of
 * the trace explorer, and the gateway that served it.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record LiveSessionCallDetailDto(
    String traceId,
    long startTimeEpochMs,
    long durationNanos,
    String rootServiceName,
    String rootOperationName,
    String status,
    int spanCount,
    List<SpanDto> spans,
    Gateway gateway
) {
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Gateway(String id, String hostname) {}

    public static LiveSessionCallDetailDto from(GetLiveSessionCallUseCase.Output output) {
        var call = TraceDetailDto.from(output.call());
        var gateway = output.gateway();
        return new LiveSessionCallDetailDto(
            call.traceId(),
            call.startTimeEpochMs(),
            call.durationNanos(),
            call.rootServiceName(),
            call.rootOperationName(),
            call.status(),
            call.spanCount(),
            call.spans(),
            new Gateway(gateway.id(), gateway.hostname())
        );
    }
}
