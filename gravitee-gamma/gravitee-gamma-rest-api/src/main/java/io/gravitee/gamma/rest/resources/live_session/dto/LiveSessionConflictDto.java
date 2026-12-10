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

import com.fasterxml.jackson.annotation.JsonProperty;
import io.gravitee.gamma.rest.core.live_session.model.LiveSessionWithUsers;
import jakarta.ws.rs.core.Response;
import java.time.Instant;

/**
 * Body of the {@code 409} answered when the API already runs a session: the standard error shape, plus that session.
 */
public record LiveSessionConflictDto(String message, @JsonProperty("http_status") int httpStatus, LiveSessionDto session) {
    /** @param decidedAt the instant the session was found running at, which its status is answered at */
    public static LiveSessionConflictDto from(String message, LiveSessionWithUsers running, Instant decidedAt) {
        return new LiveSessionConflictDto(message, Response.Status.CONFLICT.getStatusCode(), LiveSessionDto.from(running, decidedAt));
    }
}
