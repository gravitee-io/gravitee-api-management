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
package io.gravitee.repository.mongodb.management.internal.user;

import static org.springframework.data.mongodb.core.query.Criteria.where;

import io.gravitee.common.data.domain.Page;
import io.gravitee.repository.management.api.search.Pageable;
import io.gravitee.repository.management.api.search.UserCriteria;
import io.gravitee.repository.mongodb.management.internal.model.UserMongo;
import io.gravitee.repository.mongodb.utils.MongoQueries;
import java.util.Date;
import java.util.List;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.mapping.PropertyHandler;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.mapping.MongoPersistentProperty;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Repository;

/**
 * @author David BRASSELY (david.brassely at graviteesource.com)
 * @author Nicolas GERAUD (nicolas.geraud at graviteesource.com)
 * @author GraviteeSource Team
 */
@Repository
public class UserMongoRepositoryImpl implements UserMongoRepositoryCustom {

    @Autowired
    private MongoTemplate mongoTemplate;

    @Autowired
    private MongoQueries mongoQueries;

    @Override
    public Page<UserMongo> search(UserCriteria criteria, Pageable pageable) {
        Query query = new Query();
        if (criteria != null) {
            if (criteria.getStatuses() != null && criteria.getStatuses().length > 0) {
                query.addCriteria(where("status").in((Object[]) criteria.getStatuses()));
            }

            if (criteria.hasNoStatus()) {
                query.addCriteria(where("status").exists(false));
            }

            if (criteria.getOrganizationId() != null) {
                query.addCriteria(where("organizationId").is(criteria.getOrganizationId()));
            }

            if (criteria.getExcludedSources() != null && criteria.getExcludedSources().length > 0) {
                query.addCriteria(where("source").nin((Object[]) criteria.getExcludedSources()));
            }

            if (criteria.getExcludedServiceAccountSource() != null) {
                query.addCriteria(
                    new Criteria().orOperator(
                        where("isServiceAccount").ne(true),
                        where("source").ne(criteria.getExcludedServiceAccountSource())
                    )
                );
            }
        }

        /*
            Sort has to be made on un-encrypted field to be consistent.
            To order users by `name` (or another encrypted field), Lucene search engine has to be used
            (See io.gravitee.rest.api.service.impl.UserServiceImpl.search(ExecutionContext, String, Pageable))
        */
        query.with(Sort.by(Sort.Direction.ASC, "_id"));

        long total = mongoQueries.countOrTimeout(mongoTemplate, query, UserMongo.class);

        if (pageable != null) {
            query.with(PageRequest.of(pageable.pageNumber(), pageable.pageSize()));
        }

        List<UserMongo> users = mongoTemplate.find(query, UserMongo.class);

        return new Page<>(users, (pageable != null) ? pageable.pageNumber() : 0, users.size(), total);
    }

    private static final String STATUS = "status";
    private static final String SESSIONS_VALID_AFTER = "sessionsValidAfter";
    private static final String SUSPENDED = "SUSPENDED";
    private static final String ARCHIVED = "ARCHIVED";

    @Override
    public void updateExceptAccess(UserMongo user) {
        final Query byId = Query.query(where("_id").is(user.getId()));
        if (user.getStatus() == null || SUSPENDED.equals(user.getStatus())) {
            mongoTemplate.updateFirst(byId, allButAccess(user), UserMongo.class);
            return;
        }
        // One write with the status, unless the stored user is suspended: then the other fields only.
        final Criteria acceptsStatus = where("_id").is(user.getId());
        if (!ARCHIVED.equals(user.getStatus())) {
            acceptsStatus.and(STATUS).ne(SUSPENDED);
        }
        final Update withStatus = allButAccess(user).set(STATUS, user.getStatus());
        if (mongoTemplate.updateFirst(Query.query(acceptsStatus), withStatus, UserMongo.class).getMatchedCount() == 0) {
            mongoTemplate.updateFirst(byId, allButAccess(user), UserMongo.class);
        }
    }

    private Update allButAccess(UserMongo user) {
        // Raw values, so that the mapping converts and encrypts them as a save would.
        final var entity = mongoTemplate.getConverter().getMappingContext().getRequiredPersistentEntity(UserMongo.class);
        final var accessor = entity.getPropertyAccessor(user);
        final Update update = new Update();
        entity.doWithProperties(
            (PropertyHandler<MongoPersistentProperty>) property -> {
                if (property.isIdProperty() || Set.of(STATUS, SESSIONS_VALID_AFTER).contains(property.getName())) {
                    return;
                }
                final Object value = accessor.getProperty(property);
                if (value != null) {
                    update.set(property.getName(), value);
                } else {
                    update.unset(property.getName());
                }
            }
        );
        return update;
    }

    @Override
    public boolean updateAccess(String id, String status, Date sessionsValidAfter, Date updatedAt) {
        final Update update = Update.update(STATUS, status).set("updatedAt", updatedAt);
        if (sessionsValidAfter != null) {
            update.set(SESSIONS_VALID_AFTER, sessionsValidAfter);
        }
        final Query notArchived = Query.query(where("_id").is(id).and(STATUS).ne(ARCHIVED));
        return mongoTemplate.updateFirst(notArchived, update, UserMongo.class).getMatchedCount() > 0;
    }
}
