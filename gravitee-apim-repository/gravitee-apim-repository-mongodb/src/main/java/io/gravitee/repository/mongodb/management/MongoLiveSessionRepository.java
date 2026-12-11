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

import static org.springframework.util.StringUtils.hasLength;

import io.gravitee.common.data.domain.Page;
import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.repository.management.api.LiveSessionRepository;
import io.gravitee.repository.management.api.search.LiveSessionCriteria;
import io.gravitee.repository.management.api.search.Pageable;
import io.gravitee.repository.management.model.LiveSession;
import io.gravitee.repository.mongodb.management.internal.livesession.LiveSessionMongoRepository;
import io.gravitee.repository.mongodb.management.internal.model.LiveSessionMongo;
import io.gravitee.repository.mongodb.management.mapper.GraviteeMapper;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import lombok.CustomLog;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.FindAndReplaceOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Component;

/**
 * @author GraviteeSource Team
 */
@CustomLog
@Component
@RequiredArgsConstructor
public class MongoLiveSessionRepository implements LiveSessionRepository {

    private static final String STOPPED_AT = "stoppedAt";

    private final LiveSessionMongoRepository internalRepository;
    private final GraviteeMapper mapper;
    private final MongoTemplate mongoTemplate;

    @Override
    public Set<LiveSession> findAll() throws TechnicalException {
        log.debug("MongoLiveSessionRepository.findAll()");
        try {
            return internalRepository.findAll().stream().map(mapper::map).collect(Collectors.toSet());
        } catch (Exception e) {
            throw new TechnicalException("Failed to find all live sessions", e);
        }
    }

    @Override
    public Optional<LiveSession> findById(String id) throws TechnicalException {
        log.debug("MongoLiveSessionRepository.findById({})", id);
        try {
            return internalRepository.findById(id).map(mapper::map);
        } catch (Exception e) {
            throw new TechnicalException("Failed to find live session " + id, e);
        }
    }

    @Override
    public LiveSession create(LiveSession item) throws TechnicalException {
        log.debug("MongoLiveSessionRepository.create({})", item.getId());
        try {
            return mapper.map(internalRepository.insert(mapper.map(item)));
        } catch (Exception e) {
            throw new TechnicalException("Failed to create live session " + item.getId(), e);
        }
    }

    /**
     * A conditional replace on {@code _id} rather than {@code save()}, which would upsert: a session deleted meanwhile
     * is reported, as the JDBC implementation does through its affected-row count, instead of being re-inserted.
     */
    @Override
    public LiveSession update(LiveSession item) throws TechnicalException {
        if (item == null) {
            throw new IllegalStateException("Unable to update a null live session");
        }
        log.debug("MongoLiveSessionRepository.update({})", item.getId());
        Optional<LiveSession> replaced;
        try {
            replaced = Optional.ofNullable(
                mongoTemplate.findAndReplace(
                    Query.query(Criteria.where("_id").is(item.getId())),
                    mapper.map(item),
                    FindAndReplaceOptions.options().returnNew()
                )
            ).map(mapper::map);
        } catch (Exception e) {
            throw new TechnicalException("Failed to update live session " + item.getId(), e);
        }
        return replaced.orElseThrow(() -> new IllegalStateException("No live session found with id [" + item.getId() + "]"));
    }

    @Override
    public LiveSession updateName(String id, String name) throws TechnicalException {
        log.debug("MongoLiveSessionRepository.updateName({})", id);
        Optional<LiveSession> renamed;
        try {
            renamed = Optional.ofNullable(
                mongoTemplate.findAndModify(
                    Query.query(Criteria.where("_id").is(id)),
                    Update.update("name", name),
                    FindAndModifyOptions.options().returnNew(true),
                    LiveSessionMongo.class
                )
            ).map(mapper::map);
        } catch (Exception e) {
            throw new TechnicalException("Failed to update the name of live session " + id, e);
        }
        return renamed.orElseThrow(() -> new IllegalStateException("No live session found with id [" + id + "]"));
    }

    @Override
    public void delete(String id) throws TechnicalException {
        log.debug("MongoLiveSessionRepository.delete({})", id);
        try {
            internalRepository.deleteById(id);
        } catch (Exception e) {
            throw new TechnicalException("Failed to delete live session " + id, e);
        }
    }

    @Override
    public Optional<LiveSession> findLatestByApiId(String apiId) throws TechnicalException {
        log.debug("MongoLiveSessionRepository.findLatestByApiId({})", apiId);
        try {
            return internalRepository.findFirstByApiIdOrderByCreatedAtDesc(apiId).map(mapper::map);
        } catch (Exception e) {
            throw new TechnicalException("Failed to find the latest live session of API " + apiId, e);
        }
    }

    @Override
    public Page<LiveSession> findByApiId(String apiId, Pageable pageable) throws TechnicalException {
        log.debug("MongoLiveSessionRepository.findByApiId({}, {})", apiId, pageable);
        try {
            var sessions = internalRepository.findByApiId(
                apiId,
                PageRequest.of(pageable.pageNumber(), pageable.pageSize(), Sort.by(Sort.Direction.DESC, "createdAt", "_id"))
            );
            return new Page<>(
                sessions.getContent().stream().map(mapper::map).toList(),
                pageable.pageNumber(),
                sessions.getNumberOfElements(),
                sessions.getTotalElements()
            );
        } catch (Exception e) {
            throw new TechnicalException("Failed to find the live sessions of API " + apiId, e);
        }
    }

    @Override
    public Page<LiveSession> search(LiveSessionCriteria criteria, Pageable pageable) throws TechnicalException {
        log.debug("MongoLiveSessionRepository.search({}, {})", criteria, pageable);
        var query = Query.query(Criteria.where("apiId").is(criteria.getApiId()).and("environmentId").is(criteria.getEnvironmentId()));
        if (criteria.getStatuses() != null && !criteria.getStatuses().isEmpty()) {
            var now = Objects.requireNonNull(criteria.getNow(), "The instant to decide the statuses at is required");
            query.addCriteria(new Criteria().orOperator(anyStatus(criteria.getStatuses(), now)));
        }
        if (hasLength(criteria.getCreatedBy())) {
            query.addCriteria(Criteria.where("createdBy").is(criteria.getCreatedBy()));
        }
        if (hasLength(criteria.getStoppedBy())) {
            query.addCriteria(Criteria.where("stoppedBy").is(criteria.getStoppedBy()));
        }
        if (hasLength(criteria.getQuery())) {
            // Quoted: the JDBC side matches with an escaped LIKE, so the query is literal text on both.
            query.addCriteria(Criteria.where("name").regex(Pattern.quote(criteria.getQuery()), "i"));
        }
        try {
            var total = mongoTemplate.count(query, LiveSessionMongo.class);
            var sessions = mongoTemplate
                .find(
                    query.with(
                        PageRequest.of(pageable.pageNumber(), pageable.pageSize(), Sort.by(Sort.Direction.DESC, "createdAt", "_id"))
                    ),
                    LiveSessionMongo.class
                )
                .stream()
                .map(mapper::map)
                .toList();
            return new Page<>(sessions, pageable.pageNumber(), sessions.size(), total);
        } catch (Exception e) {
            throw new TechnicalException("Failed to search the live sessions of API " + criteria.getApiId(), e);
        }
    }

    private static List<Criteria> anyStatus(Set<LiveSessionCriteria.Status> statuses, Date now) {
        var anyStatus = new ArrayList<Criteria>();
        if (statuses.contains(LiveSessionCriteria.Status.RUNNING)) {
            anyStatus.add(Criteria.where(STOPPED_AT).is(null).and("endsAt").gt(now));
        }
        if (statuses.contains(LiveSessionCriteria.Status.STOPPED)) {
            anyStatus.add(Criteria.where(STOPPED_AT).ne(null));
        }
        if (statuses.contains(LiveSessionCriteria.Status.EXPIRED)) {
            anyStatus.add(Criteria.where(STOPPED_AT).is(null).and("endsAt").lte(now));
        }
        return anyStatus;
    }

    @Override
    public boolean stop(String id, Date stoppedAt, String stoppedBy) throws TechnicalException {
        log.debug("MongoLiveSessionRepository.stop({})", id);
        long matched;
        boolean stored;
        try {
            matched = mongoTemplate
                .updateFirst(
                    Query.query(Criteria.where("_id").is(id).and(STOPPED_AT).is(null)),
                    Update.update(STOPPED_AT, stoppedAt).set("stoppedBy", stoppedBy),
                    LiveSessionMongo.class
                )
                .getMatchedCount();
            stored = matched > 0 || internalRepository.existsById(id);
        } catch (Exception e) {
            throw new TechnicalException("Failed to stop live session " + id, e);
        }
        if (!stored) {
            throw new IllegalStateException("No live session found with id [" + id + "]");
        }
        return matched > 0;
    }

    @Override
    public void deleteByEnvironmentId(String environmentId) throws TechnicalException {
        log.debug("MongoLiveSessionRepository.deleteByEnvironmentId({})", environmentId);
        try {
            internalRepository.deleteByEnvironmentId(environmentId);
        } catch (Exception e) {
            throw new TechnicalException("Failed to delete live sessions of environment " + environmentId, e);
        }
    }

    @Override
    public void deleteByApiId(String apiId) throws TechnicalException {
        log.debug("MongoLiveSessionRepository.deleteByApiId({})", apiId);
        try {
            internalRepository.deleteByApiId(apiId);
        } catch (Exception e) {
            throw new TechnicalException("Failed to delete live sessions of API " + apiId, e);
        }
    }
}
