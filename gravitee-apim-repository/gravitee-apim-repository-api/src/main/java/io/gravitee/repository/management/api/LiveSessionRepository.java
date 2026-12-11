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
package io.gravitee.repository.management.api;

import io.gravitee.common.data.domain.Page;
import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.repository.management.api.search.LiveSessionCriteria;
import io.gravitee.repository.management.api.search.Pageable;
import io.gravitee.repository.management.model.LiveSession;
import java.util.Date;
import java.util.Optional;

/**
 * @author GraviteeSource Team
 */
public interface LiveSessionRepository extends CrudRepository<LiveSession, String> {
    /** The session of the API with the newest {@code createdAt}, stopped or not. */
    Optional<LiveSession> findLatestByApiId(String apiId) throws TechnicalException;

    /**
     * The sessions of the API, newest {@code createdAt} first, then highest {@code id} first: two sessions of the same
     * instant keep their order from one page to the next.
     */
    Page<LiveSession> findByApiId(String apiId, Pageable pageable) throws TechnicalException;

    /**
     * The sessions that match the criteria, in the order of {@link #findByApiId}: newest {@code createdAt} first, then
     * highest {@code id} first. The first page is page 0.
     */
    Page<LiveSession> search(LiveSessionCriteria criteria, Pageable pageable) throws TechnicalException;

    /**
     * Sets {@code stoppedAt} and {@code stoppedBy} of the session and nothing else, unless a stop is already stored: a
     * change of another field stored since the session was read is kept, and so is a stop stored since.
     *
     * @return false when a stop was already stored; nothing is written
     * @throws IllegalStateException when no session of that id is stored; nothing is created
     */
    boolean stop(String id, Date stoppedAt, String stoppedBy) throws TechnicalException;

    /**
     * Writes only the name of the session of that id: unlike {@link #update}, it cannot write back the stop of a session
     * stored since the session was read.
     *
     * @return the stored session after the write
     * @throws IllegalStateException when no session of that id is stored, as {@link #update} does
     */
    LiveSession updateName(String id, String name) throws TechnicalException;

    void deleteByEnvironmentId(String environmentId) throws TechnicalException;

    void deleteByApiId(String apiId) throws TechnicalException;
}
