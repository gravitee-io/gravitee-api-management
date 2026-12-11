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
package io.gravitee.gamma.rest.infra.adapter;

import io.gravitee.common.data.domain.Page;
import io.gravitee.gamma.rest.core.live_session.exception.LiveSessionNotFoundException;
import io.gravitee.gamma.rest.core.live_session.model.LiveSession;
import io.gravitee.gamma.rest.core.live_session.model.LiveSessionSearchQuery;
import io.gravitee.gamma.rest.core.live_session.model.LiveSessionStatus;
import io.gravitee.gamma.rest.core.live_session.port.repository.LiveSessionRepository;
import io.gravitee.repository.management.api.search.LiveSessionCriteria;
import io.gravitee.repository.management.api.search.builder.PageableBuilder;
import java.time.Instant;
import java.util.Date;
import java.util.Optional;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;

/**
 * The core's {@link LiveSessionRepository} port on the platform's management repository SPI.
 *
 * @author GraviteeSource Team
 */
@RequiredArgsConstructor
public class GammaLiveSessionRepositoryAdapter implements LiveSessionRepository {

    private final io.gravitee.repository.management.api.LiveSessionRepository liveSessionRepository;

    @Override
    public LiveSession create(LiveSession session) {
        return RepositoryCalls.wrap(
            () -> toCore(liveSessionRepository.create(toRepository(session))),
            "Failed to create live session '%s'".formatted(session.id())
        );
    }

    @Override
    public boolean stop(String sessionId, Instant stoppedAt, String stoppedBy) {
        try {
            return RepositoryCalls.wrap(
                () -> liveSessionRepository.stop(sessionId, toDate(stoppedAt), stoppedBy),
                "Failed to stop live session '%s'".formatted(sessionId)
            );
        } catch (IllegalStateException absent) {
            // how MongoDB and JDBC refuse to stop an id they do not store
            throw new LiveSessionNotFoundException(sessionId);
        }
    }

    @Override
    public LiveSession updateName(String sessionId, String name) {
        try {
            return RepositoryCalls.wrap(
                () -> toCore(liveSessionRepository.updateName(sessionId, name)),
                "Failed to update the name of live session '%s'".formatted(sessionId)
            );
        } catch (IllegalStateException absent) {
            // how MongoDB and JDBC refuse to update an id they do not store
            throw new LiveSessionNotFoundException(sessionId);
        }
    }

    @Override
    public Optional<LiveSession> findByIdAndEnvironmentId(String id, String environmentId) {
        var found = RepositoryCalls.wrap(
            () -> liveSessionRepository.findById(id),
            "Failed to find live session '%s' of environment '%s'".formatted(id, environmentId)
        );
        return found.filter(session -> environmentId.equals(session.getEnvironmentId())).map(GammaLiveSessionRepositoryAdapter::toCore);
    }

    @Override
    public Optional<LiveSession> findLatestByApiId(String apiId) {
        return RepositoryCalls.wrap(
            () -> liveSessionRepository.findLatestByApiId(apiId).map(GammaLiveSessionRepositoryAdapter::toCore),
            "Failed to find the latest live session of API '%s'".formatted(apiId)
        );
    }

    @Override
    public Page<LiveSession> findByApiId(String apiId, int pageNumber, int pageSize) {
        var page = RepositoryCalls.wrap(
            // the core counts pages from one, the SPI from zero
            () -> liveSessionRepository.findByApiId(apiId, new PageableBuilder().pageNumber(pageNumber - 1).pageSize(pageSize).build()),
            "Failed to find the live sessions of API '%s'".formatted(apiId)
        );
        var sessions = page.getContent().stream().map(GammaLiveSessionRepositoryAdapter::toCore).toList();
        return new Page<>(sessions, pageNumber, sessions.size(), page.getTotalElements());
    }

    @Override
    public Page<LiveSession> search(LiveSessionSearchQuery query, int pageNumber, int pageSize) {
        var page = RepositoryCalls.wrap(
            // the core counts pages from one, the SPI from zero
            () ->
                liveSessionRepository.search(
                    toCriteria(query),
                    new PageableBuilder().pageNumber(pageNumber - 1).pageSize(pageSize).build()
                ),
            "Failed to search the live sessions of API '%s'".formatted(query.apiId())
        );
        var sessions = page.getContent().stream().map(GammaLiveSessionRepositoryAdapter::toCore).toList();
        return new Page<>(sessions, pageNumber, sessions.size(), page.getTotalElements());
    }

    @Override
    public void delete(String sessionId) {
        RepositoryCalls.wrap(
            () -> {
                liveSessionRepository.delete(sessionId);
                return null;
            },
            "Failed to delete live session '%s'".formatted(sessionId)
        );
    }

    @Override
    public void deleteByApiId(String apiId) {
        RepositoryCalls.wrap(
            () -> {
                liveSessionRepository.deleteByApiId(apiId);
                return null;
            },
            "Failed to delete the live sessions of API '%s'".formatted(apiId)
        );
    }

    private static LiveSessionCriteria toCriteria(LiveSessionSearchQuery query) {
        return LiveSessionCriteria.builder()
            .apiId(query.apiId())
            .environmentId(query.environmentId())
            .statuses(
                query.statuses() == null
                    ? null
                    : query.statuses().stream().map(GammaLiveSessionRepositoryAdapter::toRepository).collect(Collectors.toSet())
            )
            .now(toDate(query.now()))
            .query(query.q())
            .createdBy(query.createdBy())
            .stoppedBy(query.stoppedBy())
            .build();
    }

    private static LiveSessionCriteria.Status toRepository(LiveSessionStatus status) {
        return switch (status) {
            case RUNNING -> LiveSessionCriteria.Status.RUNNING;
            case STOPPED -> LiveSessionCriteria.Status.STOPPED;
            case EXPIRED -> LiveSessionCriteria.Status.EXPIRED;
        };
    }

    private static LiveSession toCore(io.gravitee.repository.management.model.LiveSession source) {
        return LiveSession.builder()
            .id(source.getId())
            .environmentId(source.getEnvironmentId())
            .apiId(source.getApiId())
            .name(source.getName())
            .createdBy(source.getCreatedBy())
            .createdAt(toInstant(source.getCreatedAt()))
            .duration(source.getDuration())
            .includeBodies(source.isIncludeBodies())
            .deploymentId(source.getDeploymentId())
            .filters(toCore(source.getFilters()))
            .stoppedAt(toInstant(source.getStoppedAt()))
            .stoppedBy(source.getStoppedBy())
            .build();
    }

    private static LiveSession.Filters toCore(io.gravitee.repository.management.model.LiveSession.Filters source) {
        return source == null
            ? LiveSession.Filters.none()
            : new LiveSession.Filters(source.getMethods(), source.getPaths(), source.getStatuses());
    }

    private static io.gravitee.repository.management.model.LiveSession toRepository(LiveSession source) {
        return io.gravitee.repository.management.model.LiveSession.builder()
            .id(source.id())
            .environmentId(source.environmentId())
            .apiId(source.apiId())
            .name(source.name())
            .createdBy(source.createdBy())
            .createdAt(toDate(source.createdAt()))
            .duration(source.duration())
            .endsAt(toDate(source.expiresAt()))
            .includeBodies(source.includeBodies())
            .deploymentId(source.deploymentId())
            .filters(toRepository(source.filters()))
            .stoppedAt(toDate(source.stoppedAt()))
            .stoppedBy(source.stoppedBy())
            .build();
    }

    private static io.gravitee.repository.management.model.LiveSession.Filters toRepository(LiveSession.Filters source) {
        return io.gravitee.repository.management.model.LiveSession.Filters.builder()
            .methods(source.methods())
            .paths(source.paths())
            .statuses(source.statuses())
            .build();
    }

    private static Instant toInstant(Date date) {
        return date == null ? null : date.toInstant();
    }

    private static Date toDate(Instant instant) {
        return instant == null ? null : Date.from(instant);
    }
}
