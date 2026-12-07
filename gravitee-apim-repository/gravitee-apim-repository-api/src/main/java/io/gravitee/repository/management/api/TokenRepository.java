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

import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.repository.management.model.Token;
import java.util.List;
import java.util.Optional;

/**
 * @author Azize ELAMRANI (azize.elamrani at graviteesource.com)
 * @author GraviteeSource Team
 */
public interface TokenRepository extends CrudRepository<Token, String> {
    List<Token> findByReference(String referenceType, String referenceId) throws TechnicalException;

    /**
     * Looks a token up by the deterministic hash of its value. Implementations must serve this on an index: every
     * request that carries a token reaches it.
     *
     * @param tokenHash the hash, scheme prefix included, as {@link Token#getTokenHash()} stores it
     */
    Optional<Token> findByTokenHash(String tokenHash) throws TechnicalException;

    /**
     * The tokens created before {@link Token#getTokenHash()} existed, the only ones a token value has to be matched
     * against one by one. Empty once every token has been presented at least once.
     * <p>
     * Ordered by decreasing usage date, those never used last, so that the most likely candidates come first and the
     * caller can stop early. The order is the implementation's job, not the caller's: matching is costly enough that
     * sorting the whole set in memory first would defeat the limit.
     *
     * @param limit how many to return at most, so that a caller holding a lock does not hold it for the whole set. At
     *              least one: the implementations do not agree on what a smaller one means.
     */
    List<Token> findWithoutTokenHash(int limit) throws TechnicalException;

    /**
     * Delete tokens by reference
     * @param referenceId
     * @param referenceType
     * @return List of IDs for deleted tokens
     * @throws TechnicalException
     */
    List<String> deleteByReferenceIdAndReferenceType(String referenceId, String referenceType) throws TechnicalException;
}
