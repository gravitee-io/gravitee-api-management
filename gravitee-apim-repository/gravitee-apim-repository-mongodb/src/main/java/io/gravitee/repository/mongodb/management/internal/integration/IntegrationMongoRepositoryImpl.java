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
package io.gravitee.repository.mongodb.management.internal.integration;

import io.gravitee.common.data.domain.Page;
import io.gravitee.repository.management.api.search.Pageable;
import io.gravitee.repository.mongodb.management.internal.model.IntegrationMongo;
import io.gravitee.repository.mongodb.utils.MongoQueries;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import lombok.AllArgsConstructor;
import lombok.CustomLog;
import org.bson.Document;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Component;

@CustomLog
@Component
@AllArgsConstructor
public class IntegrationMongoRepositoryImpl implements IntegrationMongoRepositoryCustom {

    private static final String AGENT_STATE = "agentState";

    private final MongoTemplate mongoTemplate;
    private final MongoQueries mongoQueries;

    @Override
    public Optional<IntegrationMongo> updateAllButAgentState(IntegrationMongo integration) {
        var document = new Document();
        mongoTemplate.getConverter().write(integration, document);
        var update = new Update();
        mongoTemplate
            .getConverter()
            .getMappingContext()
            .getRequiredPersistentEntity(IntegrationMongo.class)
            .forEach(property -> {
                if (!property.isIdProperty() && !AGENT_STATE.equals(property.getFieldName())) {
                    update.set(property.getFieldName(), document.get(property.getFieldName()));
                }
            });
        return Optional.ofNullable(
            mongoTemplate.findAndModify(
                Query.query(Criteria.where("_id").is(integration.getId())),
                update,
                FindAndModifyOptions.options().returnNew(true),
                IntegrationMongo.class
            )
        );
    }

    @Override
    public boolean updateAgentState(
        String integrationId,
        long revision,
        String recordedOrganizationId,
        IntegrationMongo.AgentState agentState
    ) {
        var storedRevision = Criteria.where(AGENT_STATE + ".revision");
        // An integration without agent state has no revision field: it reads as revision 0
        var query = Criteria.where("_id")
            .is(integrationId)
            .and(AGENT_STATE + ".recordedOrganizationId")
            .is(recordedOrganizationId)
            .andOperator(revision == 0 ? storedRevision.in(0L, null) : storedRevision.is(revision));
        var result = mongoTemplate.updateFirst(Query.query(query), new Update().set(AGENT_STATE, agentState), IntegrationMongo.class);
        return result.getMatchedCount() > 0;
    }

    @Override
    public Page<IntegrationMongo> findAllByEnvironmentIdAndGroups(
        String environmentId,
        Pageable pageable,
        Collection<String> integrationIds,
        Collection<String> groups
    ) {
        if (integrationIds.isEmpty() && groups.isEmpty()) {
            return new Page<>(List.of(), 0, 0, 0);
        }
        Query query = new Query();
        Criteria envCriteria = Criteria.where("environmentId").is(environmentId);
        var groupCriteria = groups.stream().map(group -> Criteria.where("groups").is(group));
        Stream<Criteria> idCriteria = integrationIds.isEmpty() ? Stream.empty() : Stream.of(Criteria.where("_id").in(integrationIds));
        query.addCriteria(
            new Criteria().andOperator(envCriteria, new Criteria().orOperator(Stream.concat(idCriteria, groupCriteria).toList()))
        );
        query.with(Sort.by(Sort.Direction.DESC, "updatedAt"));

        long total = mongoQueries.countOrTimeout(mongoTemplate, query, IntegrationMongo.class);

        if (pageable != null) {
            query.with(PageRequest.of(pageable.pageNumber(), pageable.pageSize()));
        }

        List<IntegrationMongo> integrations = mongoTemplate.find(query, IntegrationMongo.class);

        return new Page<>(integrations, (pageable != null) ? pageable.pageNumber() : 0, integrations.size(), total);
    }

    @Override
    public Page<IntegrationMongo> findAllByEnvironmentId(String environmentId, Pageable pageable) {
        Query query = new Query();
        query.addCriteria(Criteria.where("environmentId").is(environmentId));
        query.with(Sort.by(Sort.Direction.DESC, "updatedAt"));

        long total = mongoQueries.countOrTimeout(mongoTemplate, query, IntegrationMongo.class);

        if (pageable != null) {
            query.with(PageRequest.of(pageable.pageNumber(), pageable.pageSize()));
        }

        List<IntegrationMongo> integrations = mongoTemplate.find(query, IntegrationMongo.class);

        return new Page<>(integrations, (pageable != null) ? pageable.pageNumber() : 0, integrations.size(), total);
    }
}
