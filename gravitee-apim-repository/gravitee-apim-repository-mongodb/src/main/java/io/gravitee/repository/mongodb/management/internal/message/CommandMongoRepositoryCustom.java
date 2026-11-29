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
package io.gravitee.repository.mongodb.management.internal.message;

import io.gravitee.repository.management.api.search.CommandCriteria;
import io.gravitee.repository.management.api.search.CommandCursor;
import io.gravitee.repository.mongodb.management.internal.model.CommandMongo;
import java.time.Instant;
import java.util.List;

/**
 * @author Nicolas GERAUD (nicolas.geraud at graviteesource.com)
 * @author GraviteeSource Team
 */
public interface CommandMongoRepositoryCustom {
    List<CommandMongo> search(CommandCriteria criteria);

    List<CommandMongo> searchAfter(CommandCriteria criteria, CommandCursor after, int pageSize);

    boolean deleteIfExists(String id);

    /**
     * Deletes the commands that had expired before {@code before}, by filter: a backlog of expired commands is too large
     * for the ids of its commands to go in a single request.
     *
     * @return how many commands were deleted
     */
    int deleteByExpiredAtBefore(Instant before);
}
