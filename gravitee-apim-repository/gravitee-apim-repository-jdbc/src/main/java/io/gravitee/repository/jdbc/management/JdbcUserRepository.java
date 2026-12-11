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

import static io.gravitee.repository.jdbc.common.AbstractJdbcRepositoryConfiguration.escapeReservedWord;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.gravitee.common.data.domain.Page;
import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.repository.jdbc.orm.JdbcObjectMapper;
import io.gravitee.repository.management.api.UserRepository;
import io.gravitee.repository.management.api.search.Pageable;
import io.gravitee.repository.management.api.search.UserCriteria;
import io.gravitee.repository.management.model.RegistrationOrigin;
import io.gravitee.repository.management.model.User;
import io.gravitee.repository.management.model.UserStatus;
import java.io.IOException;
import java.sql.PreparedStatement;
import java.sql.Types;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.CustomLog;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.PreparedStatementCreator;
import org.springframework.stereotype.Repository;

@CustomLog
@Repository
public class JdbcUserRepository extends JdbcAbstractCrudRepository<User, String> implements UserRepository {

    private static final String STATUS_FIELD = "status";
    private static final String SESSIONS_VALID_AFTER_FIELD = "sessions_valid_after";

    private static final ObjectMapper JSON = new ObjectMapper();

    JdbcUserRepository(@Value("${management.jdbc.prefix:}") String tablePrefix) {
        super(tablePrefix, "users");
    }

    private static String serializeIdpClaims(Map claims) {
        if (claims == null) {
            return null;
        }
        try {
            return JSON.writeValueAsString(claims);
        } catch (JsonProcessingException e) {
            // The ORM's per-column writer swallows and mislabels a thrown exception ("Failed to invoke getter"),
            // so log an accurate message here instead. Serializing a String map is effectively never expected to fail.
            log.warn("Failed to serialize user idp_claims; storing null", e);
            return null;
        }
    }

    private static Map deserializeIdpClaims(String json) {
        if (json == null || json.isEmpty()) {
            return null;
        }
        try {
            return JSON.readValue(json, new TypeReference<Map<String, String>>() {});
        } catch (IOException e) {
            // Let the ORM's setFromResultSet handler deal with it: it logs with the partially-built row (user id
            // already set) and skips the column, so a corrupt/legacy value degrades to null without blocking the read.
            throw new IllegalArgumentException("Failed to deserialize user idp_claims", e);
        }
    }

    @Override
    protected JdbcObjectMapper<User> buildOrm() {
        return JdbcObjectMapper.builder(User.class, this.tableName, "id")
            .addColumn("id", Types.NVARCHAR, String.class)
            .addColumn("organization_id", Types.NVARCHAR, String.class)
            .addColumn("created_at", Types.TIMESTAMP, Date.class)
            .addColumn("email", Types.NVARCHAR, String.class)
            .addColumn("firstname", Types.NVARCHAR, String.class)
            .addColumn("last_connection_at", Types.TIMESTAMP, Date.class)
            .addColumn("lastname", Types.NVARCHAR, String.class)
            .addColumn("password", Types.NVARCHAR, String.class)
            .addColumn("picture", Types.NVARCHAR, String.class)
            .addColumn("source", Types.NVARCHAR, String.class)
            .addColumn("source_id", Types.NVARCHAR, String.class)
            .addColumn("updated_at", Types.TIMESTAMP, Date.class)
            .addColumn(STATUS_FIELD, Types.NVARCHAR, UserStatus.class)
            .addColumn("login_count", Types.BIGINT, long.class)
            .addColumn("first_connection_at", Types.TIMESTAMP, Date.class)
            .addColumn("newsletter_subscribed", Types.BOOLEAN, Boolean.class)
            .addColumn("is_service_account", Types.BOOLEAN, Boolean.class)
            .addColumn("registration_origin", Types.NVARCHAR, RegistrationOrigin.class)
            .addColumn("sessions_valid_after", Types.TIMESTAMP, Date.class)
            .addColumn(
                "idp_claims",
                Types.NCLOB,
                Map.class,
                JdbcUserRepository::serializeIdpClaims,
                JdbcUserRepository::deserializeIdpClaims
            )
            .build();
    }

    @Override
    protected String getId(User item) {
        return item.getId();
    }

    /**
     * Writes every column but the access of the user, which {@link #updateAccess} alone changes: the sessions cut-off is
     * kept, so is a suspension unless the user is archived, and no other user becomes suspended. All are decided by the
     * statement itself, from what is stored, so that an update made from an older copy of the user undoes neither a
     * suspension nor a reactivation.
     */
    @Override
    protected PreparedStatementCreator buildUpdatePreparedStatementCreator(User user) {
        final String cutOff = escapeReservedWord(SESSIONS_VALID_AFTER_FIELD);
        String sql = replaceAssignment(getOrm().getUpdateSql(), cutOff, "coalesce(?, " + cutOff + ")");
        final String status = escapeReservedWord(STATUS_FIELD);
        if (user.getStatus() == UserStatus.SUSPENDED) {
            sql = replaceAssignment(sql, status, "coalesce(?, " + status + ")");
        } else if (user.getStatus() != UserStatus.ARCHIVED) {
            sql = replaceAssignment(
                sql,
                status,
                "case when " + status + " = '" + UserStatus.SUSPENDED.name() + "' then " + status + " else ? end"
            );
        }
        // Bound as null, the cut-off and a suspended status fall back to the stored ones.
        final User written = new User(user);
        written.setSessionsValidAfter(null);
        if (user.getStatus() == UserStatus.SUSPENDED) {
            written.setStatus(null);
        }
        return getOrm().buildUpdatePreparedStatementCreator(sql, written, user.getId());
    }

    private static String replaceAssignment(String sql, String column, String value) {
        final String assignment = column + " = ?";
        if (!sql.contains(assignment)) {
            throw new IllegalStateException("No assignment of " + column + " in " + sql);
        }
        return sql.replace(assignment, column + " = " + value);
    }

    @Override
    public Optional<User> updateAccess(String userId, UserStatus status, Date sessionsValidAfter, Date updatedAt)
        throws TechnicalException {
        log.debug("JdbcUserRepository.updateAccess({}, {})", userId, status);
        final String cutOff = escapeReservedWord(SESSIONS_VALID_AFTER_FIELD);
        try {
            final int rows = jdbcTemplate.update(
                "update " +
                    escapeReservedWord(this.tableName) +
                    " set " +
                    escapeReservedWord(STATUS_FIELD) +
                    " = ?, " +
                    cutOff +
                    " = coalesce(?, " +
                    cutOff +
                    "), " +
                    escapeReservedWord("updated_at") +
                    " = ? where " +
                    escapeReservedWord("id") +
                    " = ? and (" +
                    escapeReservedWord(STATUS_FIELD) +
                    " is null or " +
                    escapeReservedWord(STATUS_FIELD) +
                    " <> '" +
                    UserStatus.ARCHIVED.name() +
                    "')",
                new Object[] { status.name(), sessionsValidAfter, updatedAt, userId },
                new int[] { Types.VARCHAR, Types.TIMESTAMP, Types.TIMESTAMP, Types.VARCHAR }
            );
            return rows == 0 ? Optional.empty() : findById(userId);
        } catch (final Exception ex) {
            log.error("Failed to update the access of user {}", userId, ex);
            throw new TechnicalException("Failed to update the access of user " + userId, ex);
        }
    }

    @Override
    public Optional<User> findBySource(String source, String sourceId, String organizationId) throws TechnicalException {
        log.debug("JdbcUserRepository.findBySource({}, {})", source, sourceId);
        try {
            List<User> users = jdbcTemplate.query(
                getOrm().getSelectAllSql() + " u where u.source = ? and UPPER(u.source_id) = UPPER(?) and organization_id = ?",
                getOrm().getRowMapper(),
                source,
                sourceId,
                organizationId
            );
            return users.stream().findFirst();
        } catch (final Exception ex) {
            log.error("Failed to find user by source", ex);
            throw new TechnicalException("Failed to find user by source", ex);
        }
    }

    @Override
    public List<User> findByEmail(String email, String organizationId) throws TechnicalException {
        log.debug("JdbcUserRepository.findByEmail({})", email);
        try {
            return jdbcTemplate.query(
                getOrm().getSelectAllSql() + " u where UPPER(u.email) = UPPER(?) and organization_id = ?",
                getOrm().getRowMapper(),
                email,
                organizationId
            );
        } catch (final Exception ex) {
            log.error("Failed to find user by email", ex);
            throw new TechnicalException("Failed to find user by email", ex);
        }
    }

    @Override
    public Set<User> findByIds(final Collection<String> ids) throws TechnicalException {
        if (ids == null || ids.isEmpty()) {
            return Collections.emptySet();
        }
        final String[] lastId = new String[1];
        List<String> uniqueIds = ids
            .stream()
            .filter(id -> {
                if (id.equals(lastId[0])) {
                    return false;
                } else {
                    lastId[0] = id;
                    return true;
                }
            })
            .collect(Collectors.toList());
        log.debug("JdbcUserRepository.findByIds({})", uniqueIds);
        try {
            final List<User> users = jdbcTemplate.query(
                getOrm().getSelectAllSql() + " u where u.id in ( " + getOrm().buildInClause(uniqueIds) + " )",
                (PreparedStatement ps) -> getOrm().setArguments(ps, uniqueIds, 1),
                getOrm().getRowMapper()
            );
            return new HashSet<>(users);
        } catch (final Exception ex) {
            final String msg = "Failed to find users by ids";
            log.error(msg, ex);
            throw new TechnicalException(msg, ex);
        }
    }

    @Override
    public Page<User> search(UserCriteria criteria, Pageable pageable) throws TechnicalException {
        log.debug("JdbcUserRepository<{}>.search()", getOrm().getTableName());

        /*
            Encryption has been introduced in mongo repository plugin.
            As a consequence, the search method for users has to rely on encrypted field to be consistent.
            To order users by `name` (or another encrypted field), Lucene search engine has to be used
            (See io.gravitee.rest.api.service.impl.UserServiceImpl.search(ExecutionContext, String, Pageable))
        */

        try {
            List result;
            if (criteria == null) {
                result = jdbcTemplate.query(getOrm().getSelectAllSql() + "order by id", getRowMapper());
            } else {
                final StringBuilder query = new StringBuilder(getOrm().getSelectAllSql());

                query.append(" where 1=1 ");

                if (criteria.getStatuses() != null && criteria.getStatuses().length > 0) {
                    List<UserStatus> statuses = Arrays.asList(criteria.getStatuses());
                    getOrm().buildInCondition(false, query, STATUS_FIELD, statuses);
                }

                if (criteria.hasNoStatus()) {
                    query.append(" and ").append(escapeReservedWord(STATUS_FIELD)).append(" is null ");
                }

                if (criteria.getOrganizationId() != null) {
                    query.append(" and organization_id = ? ");
                }

                final String sourceField = escapeReservedWord("source");
                if (criteria.getExcludedSources() != null && criteria.getExcludedSources().length > 0) {
                    query
                        .append(" and (")
                        .append(sourceField)
                        .append(" is null or ")
                        .append(sourceField)
                        .append(" not in (")
                        .append(getOrm().buildInClause(Arrays.asList(criteria.getExcludedSources())))
                        .append(")) ");
                }

                if (criteria.getExcludedServiceAccountSource() != null) {
                    // Bound rather than written as a literal: not every supported database has boolean literals.
                    query
                        .append(" and (is_service_account is null or is_service_account = ? or ")
                        .append(sourceField)
                        .append(" is null or ")
                        .append(sourceField)
                        .append(" <> ?) ");
                }

                query.append(" order by id ");

                result = jdbcTemplate.query(
                    query.toString(),
                    (PreparedStatement ps) -> {
                        int idx = 1;
                        if (criteria.getStatuses() != null && criteria.getStatuses().length > 0) {
                            List<UserStatus> statuses = Arrays.asList(criteria.getStatuses());
                            idx = getOrm().setArguments(ps, statuses, idx);
                        }
                        if (criteria.getOrganizationId() != null) {
                            idx = getOrm().setArguments(ps, Arrays.asList(criteria.getOrganizationId()), idx);
                        }
                        if (criteria.getExcludedSources() != null && criteria.getExcludedSources().length > 0) {
                            idx = getOrm().setArguments(ps, Arrays.asList(criteria.getExcludedSources()), idx);
                        }
                        if (criteria.getExcludedServiceAccountSource() != null) {
                            ps.setBoolean(idx++, false);
                            ps.setString(idx, criteria.getExcludedServiceAccountSource());
                        }
                    },
                    getOrm().getRowMapper()
                );
            }
            return getResultAsPage(pageable, result);
        } catch (final Exception ex) {
            log.error("Failed to find all {} items:", getOrm().getTableName(), ex);
            throw new TechnicalException("Failed to find all " + getOrm().getTableName() + " items", ex);
        }
    }

    @Override
    public List<String> deleteByOrganizationId(String organizationId) throws TechnicalException {
        log.debug("JdbcUserRepository.deleteByOrganizationId({})", organizationId);
        try {
            final var rows = jdbcTemplate.queryForList(
                "select id from " + tableName + " where organization_id = ?",
                String.class,
                organizationId
            );

            if (!rows.isEmpty()) {
                jdbcTemplate.update("delete from " + tableName + " where organization_id = ?", organizationId);
            }

            log.debug("JdbcUserRepository.deleteByOrganizationId({}) - Done", organizationId);
            return rows;
        } catch (final Exception ex) {
            log.error("Failed to delete user by organization", ex);
            throw new TechnicalException("Failed to delete user by organization", ex);
        }
    }
}
