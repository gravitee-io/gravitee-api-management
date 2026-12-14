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
package io.gravitee.repository.management.api.search;

import java.util.Date;
import java.util.Set;
import lombok.Builder;
import lombok.Data;

/**
 * The sessions of the API of {@code apiId} stored under the environment of {@code environmentId}, both required. Every
 * other filter left null or empty matches every session of that API; the filters set combine with AND.
 */
@Data
@Builder
public class LiveSessionCriteria {

    private String apiId;

    private String environmentId;

    /** A session matches when it has any of these statuses at {@code now}. */
    private Set<Status> statuses;

    /**
     * The instant the statuses are decided at, required as soon as a status is asked. The caller gives it: the repository
     * never reads the clock.
     */
    private Date now;

    /** Matched exactly. */
    private String createdBy;

    /** Matched exactly. */
    private String stoppedBy;

    /** Matched as literal text anywhere in the name, ignoring case. */
    private String query;

    /** Decided on each session at {@code now}, never stored. A session is within its duration while its {@code endsAt} is after {@code now}. */
    public enum Status {
        /** Not stopped, and within its duration. */
        RUNNING,
        /** Stopped before its end, by a user or because its API was stopped. */
        STOPPED,
        /** Not stopped, and no longer within its duration. */
        EXPIRED,
    }
}
