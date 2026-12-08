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
     * One page of them, by increasing id, so that a caller can reach every one of them by passing the last id of a
     * page to get the next. The id is the key because it never changes: a usage date would move a token from one page
     * to another while the pages are read, for instance when a node of the previous version records a use, and the
     * pass would skip it.
     *
     * @param afterId the id the page starts after, exclusive; {@code null} for the first page
     * @param limit how many to return at most, so that a caller holding a lock does not hold it for the whole set. At
     *              least one: the implementations do not agree on what a smaller one means.
     */
    List<Token> findWithoutTokenHash(String afterId, int limit) throws TechnicalException;

    /**
     * Delete tokens by reference
     * @param referenceId
     * @param referenceType
     * @return List of IDs for deleted tokens
     * @throws TechnicalException
     */
    List<String> deleteByReferenceIdAndReferenceType(String referenceId, String referenceType) throws TechnicalException;
}
