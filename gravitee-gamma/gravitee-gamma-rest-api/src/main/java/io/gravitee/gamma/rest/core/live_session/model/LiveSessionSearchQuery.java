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
package io.gravitee.gamma.rest.core.live_session.model;

import java.time.Instant;
import java.util.Set;
import lombok.Builder;

/**
 * The sessions of one API a search keeps. A filter left null or empty keeps every session, and the filters set combine
 * with AND.
 *
 * @param environmentId the environment the API was found in: the store keeps only the sessions stored under it
 * @param statuses a session is kept when it has any of them at {@code now}
 * @param now the instant the statuses are decided at, required as soon as a status is asked: the store reads no clock
 * @param q literal text the name contains, ignoring case
 * @param createdBy the id of the user who started the session
 * @param stoppedBy the id of the user who stopped the session, or who stopped its API
 */
@Builder
public record LiveSessionSearchQuery(
    String apiId,
    String environmentId,
    Set<LiveSessionStatus> statuses,
    Instant now,
    String q,
    String createdBy,
    String stoppedBy
) {}
