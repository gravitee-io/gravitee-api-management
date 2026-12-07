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
package io.gravitee.repository.jdbc.management;

import static io.gravitee.repository.jdbc.common.AbstractJdbcRepositoryConfiguration.createPagingClause;
import static io.gravitee.repository.jdbc.common.AbstractJdbcRepositoryConfiguration.escapeReservedWord;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.gravitee.common.data.domain.Page;
import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.repository.jdbc.orm.JdbcObjectMapper;
import io.gravitee.repository.management.api.LiveSessionRepository;
import io.gravitee.repository.management.api.search.Pageable;
import io.gravitee.repository.management.model.LiveSession;
import java.sql.Types;
import java.util.Date;
import java.util.List;
import java.util.Optional;
import lombok.CustomLog;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Repository;

/**
 * @author GraviteeSource Team
 */
@CustomLog
@Repository
public class JdbcLiveSessionRepository extends JdbcAbstractCrudRepository<LiveSession, String> implements LiveSessionRepository {

    // The ORM only logs a failed read: one unknown property would leave all the filters null, and the next update would store that null.
    private static final ObjectMapper JSON_MAPPER = new ObjectMapper().configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    JdbcLiveSessionRepository(@Value("${management.jdbc.prefix:}") String tablePrefix) {
        super(tablePrefix, "live_sessions");
    }

    @Override
    protected JdbcObjectMapper<LiveSession> buildOrm() {
        return JdbcObjectMapper.builder(LiveSession.class, this.tableName, "id")
            .addColumn("id", Types.NVARCHAR, String.class)
            .addColumn("environment_id", Types.NVARCHAR, String.class)
            .addColumn("api_id", Types.NVARCHAR, String.class)
            .addColumn("name", Types.NVARCHAR, String.class)
            .addColumn("created_by", Types.NVARCHAR, String.class)
            .addColumn("created_at", Types.TIMESTAMP, Date.class)
            .addColumn("duration", Types.BIGINT, long.class)
            .addColumn("include_bodies", Types.BOOLEAN, boolean.class)
            .addColumn("deployment_id", Types.NVARCHAR, String.class)
            .addColumn(
                "filters",
                Types.NCLOB,
                LiveSession.Filters.class,
                JdbcLiveSessionRepository::serializeFilters,
                JdbcLiveSessionRepository::deserializeFilters
            )
            .addColumn("stopped_at", Types.TIMESTAMP, Date.class)
            .addColumn("stopped_by", Types.NVARCHAR, String.class)
            .build();
    }

    @Override
    protected String getId(LiveSession item) {
        return item.getId();
    }

    @Override
    public Optional<LiveSession> findLatestByApiId(String apiId) throws TechnicalException {
        log.debug("JdbcLiveSessionRepository.findLatestByApiId({})", apiId);
        try {
            return jdbcTemplate
                .query(
                    getOrm().getSelectAllSql() + " where api_id = ? order by created_at desc " + createPagingClause(1, 0),
                    getRowMapper(),
                    apiId
                )
                .stream()
                .findFirst();
        } catch (Exception ex) {
            throw new TechnicalException("Failed to find the latest live session of API " + apiId, ex);
        }
    }

    @Override
    public Page<LiveSession> findByApiId(String apiId, Pageable pageable) throws TechnicalException {
        log.debug("JdbcLiveSessionRepository.findByApiId({}, {})", apiId, pageable);
        try {
            var total = jdbcTemplate.queryForObject("select count(*) from " + this.tableName + " where api_id = ?", Long.class, apiId);
            if (total == null || total == 0) {
                return new Page<>(List.of(), pageable.pageNumber(), 0, 0);
            }
            var sessions = jdbcTemplate.query(
                getOrm().getSelectAllSql() +
                    " where api_id = ? order by created_at desc, id desc " +
                    createPagingClause(pageable.pageSize(), pageable.from()),
                getRowMapper(),
                apiId
            );
            return new Page<>(sessions, pageable.pageNumber(), sessions.size(), total);
        } catch (Exception ex) {
            throw new TechnicalException("Failed to find the live sessions of API " + apiId, ex);
        }
    }

    @Override
    public boolean stop(String id, Date stoppedAt, String stoppedBy) throws TechnicalException {
        log.debug("JdbcLiveSessionRepository.stop({})", id);
        int rows;
        try {
            // MariaDB gives the first TIMESTAMP column ON UPDATE CURRENT_TIMESTAMP unless the statement sets it.
            rows = jdbcTemplate.update(
                "update " +
                    this.tableName +
                    " set stopped_at = ?, stopped_by = ?, created_at = created_at where id = ? and stopped_at is null",
                stoppedAt,
                stoppedBy,
                id
            );
        } catch (Exception ex) {
            throw new TechnicalException("Failed to stop live session " + id, ex);
        }
        if (rows > 0) {
            return true;
        }
        if (findById(id).isEmpty()) {
            throw new IllegalStateException("Unable to stop " + this.tableName + " " + id);
        }
        return false;
    }

    @Override
    public LiveSession updateName(String id, String name) throws TechnicalException {
        log.debug("JdbcLiveSessionRepository.updateName({})", id);
        // MariaDB gives the first TIMESTAMP column ON UPDATE CURRENT_TIMESTAMP unless the statement sets it.
        var sql = "update %s set %s = ?, %s = %s where %s = ?".formatted(
            escapeReservedWord(this.tableName),
            escapeReservedWord("name"),
            escapeReservedWord("created_at"),
            escapeReservedWord("created_at"),
            escapeReservedWord("id")
        );
        try {
            jdbcTemplate.update(sql, name, id);
        } catch (Exception ex) {
            throw new TechnicalException("Failed to update the name of live session " + id, ex);
        }
        return findById(id).orElseThrow(() -> noSessionWithId(id));
    }

    private static IllegalStateException noSessionWithId(String id) {
        return new IllegalStateException("No live session found with id [" + id + "]");
    }

    @Override
    public void deleteByEnvironmentId(String environmentId) throws TechnicalException {
        log.debug("JdbcLiveSessionRepository.deleteByEnvironmentId({})", environmentId);
        try {
            jdbcTemplate.update("delete from " + this.tableName + " where environment_id = ?", environmentId);
        } catch (Exception ex) {
            throw new TechnicalException("Failed to delete live sessions of environment " + environmentId, ex);
        }
    }

    @Override
    public void deleteByApiId(String apiId) throws TechnicalException {
        log.debug("JdbcLiveSessionRepository.deleteByApiId({})", apiId);
        try {
            jdbcTemplate.update("delete from " + this.tableName + " where api_id = ?", apiId);
        } catch (Exception ex) {
            throw new TechnicalException("Failed to delete live sessions of API " + apiId, ex);
        }
    }

    private static String serializeFilters(LiveSession.Filters filters) {
        try {
            return JSON_MAPPER.writeValueAsString(filters);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Failed to serialize the filters of a live session", e);
        }
    }

    private static LiveSession.Filters deserializeFilters(String json) {
        try {
            return JSON_MAPPER.readValue(json, LiveSession.Filters.class);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Failed to deserialize the filters of a live session", e);
        }
    }
}
