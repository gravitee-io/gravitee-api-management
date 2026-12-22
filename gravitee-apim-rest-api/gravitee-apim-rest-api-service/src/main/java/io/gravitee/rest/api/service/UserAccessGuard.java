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
package io.gravitee.rest.api.service;

import java.util.Date;

/**
 * The one place that decides whether a user may still act: log in, use a session or use a personal access token.
 *
 * <p>A suspended, archived or rejected user is refused, and so is a session issued before the user's
 * {@code sessionsValidAfter}. What it reads about a user is cached for a short time on each node; a change made
 * through {@link #invalidate(String, String)} reaches every node, while a change written straight in the database
 * takes effect when the cached entry expires.
 */
public interface UserAccessGuard {
    /**
     * @throws io.gravitee.rest.api.service.exceptions.UserNotActiveException when the user may not act
     */
    void assertCanAct(String userId);

    /**
     * Checks the user, then that the session was issued after the user's sessions cut-off.
     *
     * @throws io.gravitee.rest.api.service.exceptions.UserNotActiveException when the user may not act
     * @throws io.gravitee.rest.api.service.exceptions.UserSessionRevokedException when the session was issued before the cut-off
     */
    void assertSessionIsValid(String userId, Date issuedAt);

    /**
     * Drops what this node cached about the user and tells the other nodes to do the same.
     */
    void invalidate(String organizationId, String userId);

    /**
     * Drops what this node cached about the user.
     */
    void invalidateLocally(String userId);
}
