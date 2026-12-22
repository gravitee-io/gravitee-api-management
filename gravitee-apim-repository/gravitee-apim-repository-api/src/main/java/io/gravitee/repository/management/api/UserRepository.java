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
import io.gravitee.repository.management.api.search.Pageable;
import io.gravitee.repository.management.api.search.UserCriteria;
import io.gravitee.repository.management.model.User;
import io.gravitee.repository.management.model.UserStatus;
import java.util.Collection;
import java.util.Date;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * @author David BRASSELY (david.brassely at graviteesource.com)
 * @author Nicolas GERAUD (nicolas.geraud at graviteesource.com)
 * @author GraviteeSource Team
 */
public interface UserRepository extends CrudRepository<User, String> {
    /**
     * Find a {@link User} by its source and user ID.
     *
     * @param source The source identifier.
     * @param sourceId The user identifier (from the source).
     * @param organizationId The organization the user belongs to
     * @return Option user found
     */
    Optional<User> findBySource(String source, String sourceId, String organizationId) throws TechnicalException;

    /**
     * Find a {@link User} by its email.
     *
     * @param email The email to search
     * @param organizationId The organization the user belongs to
     * @return
     * @throws TechnicalException
     */
    List<User> findByEmail(String email, String organizationId) throws TechnicalException;

    /**
     * Find a list of {@link User} by IDs
     *
     * @param ids Identifier of the searched users
     * @return list of users found
     */
    Set<User> findByIds(Collection<String> ids) throws TechnicalException;

    /**
     * search {@link User}s
     *
     * @return Users found ordered by id ascending
     */
    Page<User> search(UserCriteria criteria, Pageable pageable) throws TechnicalException;

    /**
     * Delete user by organization ID
     * @param organizationId
     * @return List of IDs for deleted user
     * @throws TechnicalException
     */
    List<String> deleteByOrganizationId(String organizationId) throws TechnicalException;

    /**
     * Update a {@link User}, except its access: the sessions cut-off is left as it is, a {@link UserStatus#SUSPENDED} user
     * stays suspended unless the update archives it, and no other user becomes suspended. An update made from an older copy
     * of the user therefore undoes neither a suspension nor a reactivation; {@link #updateAccess} is the way to change the
     * access.
     */
    @Override
    User update(User user) throws TechnicalException;

    /**
     * Change the access of a user, without reading it first. An {@link UserStatus#ARCHIVED} user is left as it is.
     *
     * @param status the new status
     * @param sessionsValidAfter the date before which the sessions of the user are refused, or {@code null} to keep the
     *                           current one
     * @param updatedAt the date of the change
     * @return the updated user, or empty when no user has this id, or when it is archived
     */
    Optional<User> updateAccess(String userId, UserStatus status, Date sessionsValidAfter, Date updatedAt) throws TechnicalException;
}
