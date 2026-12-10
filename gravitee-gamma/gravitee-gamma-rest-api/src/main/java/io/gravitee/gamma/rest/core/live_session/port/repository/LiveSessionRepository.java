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
package io.gravitee.gamma.rest.core.live_session.port.repository;

import io.gravitee.common.data.domain.Page;
import io.gravitee.gamma.rest.core.live_session.exception.LiveSessionNotFoundException;
import io.gravitee.gamma.rest.core.live_session.model.LiveSession;
import io.gravitee.gamma.rest.core.live_session.model.LiveSessionSearchQuery;
import java.time.Instant;
import java.util.Optional;

/** The live sessions, as the domain needs them stored. */
public interface LiveSessionRepository {
    LiveSession create(LiveSession session);

    /**
     * Stores the stop of the session and nothing else, unless a stop is already stored: a change of another field stored
     * since the session was read is kept, and so is a stop stored since.
     *
     * @return false when a stop was already stored; nothing is written
     * @throws LiveSessionNotFoundException when no session of that id is stored, as after the deletion of its environment
     */
    boolean stop(String sessionId, Instant stoppedAt, String stoppedBy);

    /**
     * Writes only the name of the stored session of that id, so that a stop saved since the session was read is kept.
     *
     * @return the stored session after the write
     * @throws LiveSessionNotFoundException when no session of that id is stored
     */
    LiveSession updateName(String sessionId, String name);

    /** The session of that id, only when it belongs to the environment. */
    Optional<LiveSession> findByIdAndEnvironmentId(String id, String environmentId);

    /** The newest session of the API, running or not. */
    Optional<LiveSession> findLatestByApiId(String apiId);

    /**
     * The sessions of the API, newest first. Two sessions of the same instant are sorted by descending id.
     *
     * @param pageNumber counted from 1
     */
    Page<LiveSession> findByApiId(String apiId, int pageNumber, int pageSize);

    /**
     * The sessions the query keeps, in the order of {@link #findByApiId}.
     *
     * @param pageNumber counted from 1
     */
    Page<LiveSession> search(LiveSessionSearchQuery query, int pageNumber, int pageSize);

    void delete(String sessionId);

    /** Deletes every session of the API, running or not. */
    void deleteByApiId(String apiId);
}
