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
package io.gravitee.gamma.rest.core.live_session.inmemory;

import io.gravitee.common.data.domain.Page;
import io.gravitee.gamma.rest.core.live_session.exception.LiveSessionNotFoundException;
import io.gravitee.gamma.rest.core.live_session.model.LiveSession;
import io.gravitee.gamma.rest.core.live_session.model.LiveSessionSearchQuery;
import io.gravitee.gamma.rest.core.live_session.port.repository.LiveSessionRepository;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

public class InMemoryLiveSessionRepository implements LiveSessionRepository {

    private final List<LiveSession> sessions = new ArrayList<>();
    private final List<LiveSessionSearchQuery> searches = new ArrayList<>();
    private RuntimeException createFailure;
    private RuntimeException stopFailure;
    private RuntimeException deleteFailure;
    private Runnable beforeNextStop = () -> {};
    private RuntimeException updateNameFailure;
    private Runnable beforeNextNameUpdate;

    @Override
    public LiveSession create(LiveSession session) {
        if (createFailure != null) {
            throw createFailure;
        }
        sessions.add(session);
        return session;
    }

    @Override
    public Optional<LiveSession> findByIdAndEnvironmentId(String id, String environmentId) {
        return sessions
            .stream()
            .filter(session -> session.id().equals(id) && environmentId.equals(session.environmentId()))
            .findFirst();
    }

    @Override
    public Optional<LiveSession> findLatestByApiId(String apiId) {
        return sessions
            .stream()
            .filter(session -> session.apiId().equals(apiId))
            .max(Comparator.comparing(LiveSession::createdAt));
    }

    @Override
    public Page<LiveSession> findByApiId(String apiId, int pageNumber, int pageSize) {
        var found = sessions
            .stream()
            .filter(session -> session.apiId().equals(apiId))
            .sorted(Comparator.comparing(LiveSession::createdAt).thenComparing(LiveSession::id).reversed())
            .toList();
        var content = found.stream().skip((long) (pageNumber - 1) * pageSize).limit(pageSize).toList();
        return new Page<>(content, pageNumber, content.size(), found.size());
    }

    /** The rules of the stores: the status of each session decided at the instant of the query, never on the clock. */
    @Override
    public Page<LiveSession> search(LiveSessionSearchQuery query, int pageNumber, int pageSize) {
        searches.add(query);
        var found = sessions
            .stream()
            .filter(session -> session.apiId().equals(query.apiId()))
            .filter(session -> query.environmentId().equals(session.environmentId()))
            .filter(session -> hasAnyStatus(session, query))
            .filter(session -> isEmpty(query.createdBy()) || query.createdBy().equals(session.createdBy()))
            .filter(session -> isEmpty(query.stoppedBy()) || query.stoppedBy().equals(session.stoppedBy()))
            .filter(session -> isEmpty(query.q()) || session.name().toLowerCase(Locale.ROOT).contains(query.q().toLowerCase(Locale.ROOT)))
            .sorted(Comparator.comparing(LiveSession::createdAt).thenComparing(LiveSession::id).reversed())
            .toList();
        var content = found.stream().skip((long) (pageNumber - 1) * pageSize).limit(pageSize).toList();
        return new Page<>(content, pageNumber, content.size(), found.size());
    }

    private static boolean hasAnyStatus(LiveSession session, LiveSessionSearchQuery query) {
        var statuses = query.statuses();
        if (statuses == null || statuses.isEmpty()) {
            return true;
        }
        return statuses.contains(
            session.statusAt(Objects.requireNonNull(query.now(), "The instant to decide the statuses at is required"))
        );
    }

    private static boolean isEmpty(String value) {
        return value == null || value.isEmpty();
    }

    @Override
    public boolean stop(String sessionId, Instant stoppedAt, String stoppedBy) {
        if (stopFailure != null) {
            throw stopFailure;
        }
        var meanwhile = beforeNextStop;
        beforeNextStop = () -> {};
        meanwhile.run();
        if (sessions.stream().noneMatch(stored -> stored.id().equals(sessionId))) {
            throw new LiveSessionNotFoundException(sessionId);
        }
        return storeStop(sessionId, stoppedAt, stoppedBy);
    }

    private boolean storeStop(String sessionId, Instant stoppedAt, String stoppedBy) {
        var running = sessions.stream().anyMatch(stored -> stored.id().equals(sessionId) && stored.stoppedAt() == null);
        if (running) {
            sessions.replaceAll(stored ->
                stored.id().equals(sessionId) ? stored.toBuilder().stoppedAt(stoppedAt).stoppedBy(stoppedBy).build() : stored
            );
        }
        return running;
    }

    @Override
    public LiveSession updateName(String sessionId, String name) {
        if (updateNameFailure != null) {
            throw updateNameFailure;
        }
        if (beforeNextNameUpdate != null) {
            var concurrentWrite = beforeNextNameUpdate;
            beforeNextNameUpdate = null;
            concurrentWrite.run();
        }
        var stored = sessions
            .stream()
            .filter(session -> session.id().equals(sessionId))
            .findFirst()
            .orElseThrow(() -> new LiveSessionNotFoundException(sessionId));
        var renamed = stored.toBuilder().name(name).build();
        sessions.replaceAll(session -> session.id().equals(sessionId) ? renamed : session);
        return renamed;
    }

    @Override
    public void delete(String sessionId) {
        if (deleteFailure != null) {
            throw deleteFailure;
        }
        sessions.removeIf(session -> session.id().equals(sessionId));
    }

    @Override
    public void deleteByApiId(String apiId) {
        if (deleteFailure != null) {
            throw deleteFailure;
        }
        sessions.removeIf(session -> session.apiId().equals(apiId));
    }

    public List<LiveSession> sessions() {
        return List.copyOf(sessions);
    }

    public List<LiveSessionSearchQuery> searches() {
        return List.copyOf(searches);
    }

    public void failToCreate(RuntimeException failure) {
        createFailure = failure;
    }

    /** Another request stores that stop right before the next one is written, once that one has read the session. */
    public void stopMeanwhile(String sessionId, Instant stoppedAt, String stoppedBy) {
        beforeNextStop = () -> storeStop(sessionId, stoppedAt, stoppedBy);
    }

    public void failToStop(RuntimeException failure) {
        stopFailure = failure;
    }

    public void failToDelete(RuntimeException failure) {
        deleteFailure = failure;
    }

    public void failToUpdateName(RuntimeException failure) {
        updateNameFailure = failure;
    }

    /** Runs once, right before the next write of a name, as the write of another request would. */
    public void beforeTheNextNameUpdate(Runnable concurrentWrite) {
        beforeNextNameUpdate = concurrentWrite;
    }

    public void reset() {
        sessions.clear();
        searches.clear();
        createFailure = null;
        stopFailure = null;
        deleteFailure = null;
        beforeNextStop = () -> {};
        updateNameFailure = null;
        beforeNextNameUpdate = null;
    }
}
