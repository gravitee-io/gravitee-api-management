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
import io.gravitee.gamma.rest.core.live_session.use_case.ListLiveSessionCallsUseCase;
import java.util.List;

/** One page of the calls of a live session, with the positions of the pages around it. */
public record LiveSessionCallsResponseDto(List<LiveSessionCallDto> data, Pagination pagination) {
    /** The positions are always written, {@code null} when nothing lies beyond: a client tests them, never their presence. */
    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Pagination(long totalCount, String next, String prev) {}

    public static LiveSessionCallsResponseDto from(ListLiveSessionCallsUseCase.Output page) {
        return new LiveSessionCallsResponseDto(
            page.calls().stream().map(LiveSessionCallDto::from).toList(),
            new Pagination(page.totalCount(), page.next(), page.prev())
        );
    }
}
