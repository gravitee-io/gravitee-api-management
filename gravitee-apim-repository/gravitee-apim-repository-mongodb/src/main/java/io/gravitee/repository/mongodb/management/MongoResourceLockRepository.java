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
package io.gravitee.repository.mongodb.management;

import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.repository.management.api.ResourceLockRepository;
import io.gravitee.repository.management.model.ResourceLock;
import io.gravitee.repository.mongodb.management.internal.model.ResourceLockMongo;
import java.util.Date;
import lombok.CustomLog;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Component;

@CustomLog
@Component
public class MongoResourceLockRepository implements ResourceLockRepository {

    @Autowired
    private MongoTemplate mongoTemplate;

    @Override
    public boolean tryAcquire(ResourceLock lock, Date now) throws TechnicalException {
        log.debug("MongoResourceLockRepository.tryAcquire({})", lock.getId());
        var freeOrExpired = Query.query(Criteria.where("_id").is(lock.getId()).and("expiresAt").lt(now));
        var takeIt = new Update().set("owner", lock.getOwner()).set("expiresAt", lock.getExpiresAt());
        try {
            // A lock still held does not match, so the upsert inserts its _id again and the unique _id refuses it
            mongoTemplate.upsert(freeOrExpired, takeIt, ResourceLockMongo.class);
            return true;
        } catch (DuplicateKeyException held) {
            return false;
        } catch (Exception ex) {
            throw new TechnicalException("Failed to acquire the lock " + lock.getId(), ex);
        }
    }

    @Override
    public boolean release(String id, String owner) throws TechnicalException {
        log.debug("MongoResourceLockRepository.release({})", id);
        try {
            return (
                mongoTemplate
                    .remove(Query.query(Criteria.where("_id").is(id).and("owner").is(owner)), ResourceLockMongo.class)
                    .getDeletedCount() ==
                1
            );
        } catch (Exception ex) {
            throw new TechnicalException("Failed to release the lock " + id, ex);
        }
    }
}
