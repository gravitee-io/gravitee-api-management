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
import io.gravitee.apim.core.user.model.BaseUserEntity;
import io.gravitee.gamma.rest.core.live_session.model.LiveSession;
import io.gravitee.gamma.rest.core.live_session.model.LiveSessionStatus;
import io.gravitee.gamma.rest.core.live_session.model.LiveSessionWithUsers;
import java.time.Instant;
import java.util.List;

/**
 * A live session as a client reads it.
 *
 * <p>The timestamps need {@code @JsonFormat}: the inherited rest-api mapper enables {@code WRITE_DATES_AS_TIMESTAMPS},
 * which would otherwise write them as epoch numbers.
 *
 * @param duration in milliseconds
 * @param status at the instant the answer is built, never stored
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record LiveSessionDto(
    String id,
    String apiId,
    String name,
    User createdBy,
    @JsonFormat(shape = JsonFormat.Shape.STRING) Instant createdAt,
    long duration,
    boolean includeBodies,
    String deploymentId,
    Filters filters,
    @JsonFormat(shape = JsonFormat.Shape.STRING) Instant stoppedAt,
    User stoppedBy,
    LiveSessionStatus status
) {
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record User(String id, String displayName) {
        static User from(BaseUserEntity user) {
            return user == null ? null : new User(user.getId(), user.displayName());
        }
    }

    /** Always the three lists, each sorted, an empty one restricting nothing. */
    public record Filters(List<String> methods, List<String> paths, List<Integer> statuses) {
        static Filters from(LiveSession.Filters filters) {
            return new Filters(List.copyOf(filters.methods()), List.copyOf(filters.paths()), List.copyOf(filters.statuses()));
        }
    }

    /** @param now from {@link LiveSession#now()}, the instant the status is read at */
    public static LiveSessionDto from(LiveSessionWithUsers source, Instant now) {
        var session = source.session();
        return new LiveSessionDto(
            session.id(),
            session.apiId(),
            session.name(),
            User.from(source.createdBy()),
            session.createdAt(),
            session.duration(),
            session.includeBodies(),
            session.deploymentId(),
            Filters.from(session.filters()),
            session.stoppedAt(),
            User.from(source.stoppedBy()),
            session.statusAt(now)
        );
    }
}
