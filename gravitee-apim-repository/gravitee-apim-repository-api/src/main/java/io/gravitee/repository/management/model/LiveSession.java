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
package io.gravitee.repository.management.model;

import java.util.Date;
import java.util.Set;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * @author GraviteeSource Team
 */
@Builder(toBuilder = true)
@NoArgsConstructor
@AllArgsConstructor
@Data
public class LiveSession {

    /** Also the id of the generic event of the session. */
    private String id;

    private String environmentId;
    private String apiId;
    private String name;
    private String createdBy;
    private Date createdAt;

    /** In milliseconds. */
    private long duration;

    /**
     * {@code createdAt} plus {@code duration}, written once at the start and never changed: the search compares it with
     * the instant of its criteria.
     */
    private Date endsAt;

    private boolean includeBodies;

    /**
     * Id of the API event ({@code PUBLISH_API} or {@code START_API}) the gateways run at start: the {@code id} property of
     * the row in {@code events_latest}, not the id of that row.
     */
    private String deploymentId;

    /** {@code null} means no filter, and so does, for one criterion, a set that is null or empty. */
    private Filters filters;

    /** Empty until the session is stopped, by a user or because its API was stopped. */
    private Date stoppedAt;

    /** Id of the user who stopped the session or its API. Empty until a stop, and when that stop has no user. */
    private String stoppedBy;

    @Builder(toBuilder = true)
    @NoArgsConstructor
    @AllArgsConstructor
    @Data
    public static class Filters {

        private Set<String> methods;
        private Set<String> paths;
        private Set<Integer> statuses;
    }
}
