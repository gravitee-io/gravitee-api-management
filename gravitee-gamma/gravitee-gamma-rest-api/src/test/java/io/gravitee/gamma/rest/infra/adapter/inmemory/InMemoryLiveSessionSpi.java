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
package io.gravitee.gamma.rest.infra.adapter.inmemory;

import io.gravitee.common.data.domain.Page;
import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.repository.management.api.LiveSessionRepository;
import io.gravitee.repository.management.api.search.Pageable;
import io.gravitee.repository.management.model.LiveSession;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** The repository a plugin provides, in memory. */
public class InMemoryLiveSessionSpi implements LiveSessionRepository {

    private final Map<String, LiveSession> rows = new HashMap<>();
    private TechnicalException failure;

    public void failWith(TechnicalException failure) {
        this.failure = failure;
    }

    @Override
    public Optional<LiveSession> findLatestByApiId(String apiId) throws TechnicalException {
        return rows()
            .values()
            .stream()
            .filter(row -> row.getApiId().equals(apiId))
            .max(Comparator.comparing(LiveSession::getCreatedAt));
    }

    @Override
    public Page<LiveSession> findByApiId(String apiId, Pageable pageable) throws TechnicalException {
        var sessions = rows()
            .values()
            .stream()
            .filter(row -> row.getApiId().equals(apiId))
            .sorted(Comparator.comparing(LiveSession::getCreatedAt).thenComparing(LiveSession::getId).reversed())
            .toList();
        var content = sessions.stream().skip(pageable.from()).limit(pageable.pageSize()).toList();
        return new Page<>(content, pageable.pageNumber(), content.size(), sessions.size());
    }

    @Override
    public void deleteByEnvironmentId(String environmentId) throws TechnicalException {
        rows()
            .values()
            .removeIf(row -> row.getEnvironmentId().equals(environmentId));
    }

    @Override
    public void deleteByApiId(String apiId) throws TechnicalException {
        rows()
            .values()
            .removeIf(row -> row.getApiId().equals(apiId));
    }

    @Override
    public Optional<LiveSession> findById(String id) throws TechnicalException {
        return Optional.ofNullable(rows().get(id));
    }

    @Override
    public LiveSession create(LiveSession item) throws TechnicalException {
        rows().put(item.getId(), item);
        return item;
    }

    @Override
    public LiveSession update(LiveSession item) throws TechnicalException {
        rows().put(item.getId(), item);
        return item;
    }

    /** Refuses an id it does not store, and keeps a stop already stored, the way MongoDB and JDBC do. */
    @Override
    public boolean stop(String id, Date stoppedAt, String stoppedBy) throws TechnicalException {
        var row = rows().get(id);
        if (row == null) {
            throw new IllegalStateException("No live session found with id [" + id + "]");
        }
        if (row.getStoppedAt() != null) {
            return false;
        }
        rows().put(id, row.toBuilder().stoppedAt(stoppedAt).stoppedBy(stoppedBy).build());
        return true;
    }

    /** Refuses an id it does not store the way MongoDB and JDBC do. */
    @Override
    public LiveSession updateName(String id, String name) throws TechnicalException {
        var row = rows().get(id);
        if (row == null) {
            throw new IllegalStateException("No live session found with id [" + id + "]");
        }
        var renamed = row.toBuilder().name(name).build();
        rows().put(id, renamed);
        return renamed;
    }

    @Override
    public void delete(String id) throws TechnicalException {
        rows().remove(id);
    }

    @Override
    public Set<LiveSession> findAll() throws TechnicalException {
        return new HashSet<>(rows().values());
    }

    private Map<String, LiveSession> rows() throws TechnicalException {
        if (failure != null) {
            throw failure;
        }
        return rows;
    }
}
