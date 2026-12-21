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

import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.repository.jdbc.orm.JdbcObjectMapper;
import io.gravitee.repository.management.api.FederatedSubscriptionStatusRepository;
import io.gravitee.repository.management.model.FederatedSubscriptionStatus;
import java.sql.Types;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import lombok.CustomLog;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Repository;

/**
 * @author GraviteeSource Team
 */
@CustomLog
@Repository
public class JdbcFederatedSubscriptionStatusRepository
    extends JdbcAbstractCrudRepository<FederatedSubscriptionStatus, String>
    implements FederatedSubscriptionStatusRepository {

    JdbcFederatedSubscriptionStatusRepository(@Value("${management.jdbc.prefix:}") String tablePrefix) {
        super(tablePrefix, "federated_subscription_statuses");
    }

    @Override
    protected JdbcObjectMapper<FederatedSubscriptionStatus> buildOrm() {
        return JdbcObjectMapper.builder(FederatedSubscriptionStatus.class, this.tableName, "id")
            .addColumn("id", Types.NVARCHAR, String.class)
            .addColumn("integration_id", Types.NVARCHAR, String.class)
            .addColumn("environment_id", Types.NVARCHAR, String.class)
            .addColumn("api_id", Types.NVARCHAR, String.class)
            .addColumn("organization_id", Types.NVARCHAR, String.class)
            .addColumn("common_name", Types.NVARCHAR, String.class)
            .addColumn("status", Types.NVARCHAR, String.class)
            .addColumn("message", Types.NVARCHAR, String.class)
            .addColumn("status_since", Types.TIMESTAMP, Date.class)
            .addColumn("last_read_at", Types.TIMESTAMP, Date.class)
            .addColumn("unreadable_since", Types.TIMESTAMP, Date.class)
            .addColumn("consecutive_read_failures", Types.INTEGER, int.class)
            .addColumn("notified_status", Types.NVARCHAR, String.class)
            .addColumn("closed_by_provider", Types.NVARCHAR, String.class)
            .addColumn("live_access_on_closed_since", Types.TIMESTAMP, Date.class)
            .addColumn("released_at", Types.TIMESTAMP, Date.class)
            .addColumn("deletion_state", Types.NVARCHAR, String.class)
            .addColumn("deletion_kind", Types.NVARCHAR, String.class)
            .addColumn("deletion_listed_at", Types.TIMESTAMP, Date.class)
            .addColumn("deletion_last_outcome", Types.NVARCHAR, String.class)
            .addColumn("updated_at", Types.TIMESTAMP, Date.class)
            .build();
    }

    @Override
    protected String getId(FederatedSubscriptionStatus item) {
        return item.getId();
    }

    @Override
    public long countByIntegrationIdAndConsecutiveReadFailuresAtLeast(String integrationId, int failures) throws TechnicalException {
        log.debug(
            "JdbcFederatedSubscriptionStatusRepository.countByIntegrationIdAndConsecutiveReadFailuresAtLeast({}, {})",
            integrationId,
            failures
        );
        try {
            Long count = jdbcTemplate.queryForObject(
                "select count(*) from " + this.tableName + " where integration_id = ? and consecutive_read_failures >= ?",
                Long.class,
                integrationId,
                failures
            );
            return count == null ? 0 : count;
        } catch (Exception ex) {
            throw new TechnicalException("Failed to count the failing status reads of integration " + integrationId, ex);
        }
    }

    @Override
    public boolean existsByOrganizationIdAndCommonNameAndStatusNot(String organizationId, String commonName, String status)
        throws TechnicalException {
        log.debug(
            "JdbcFederatedSubscriptionStatusRepository.existsByOrganizationIdAndCommonNameAndStatusNot({}, {})",
            organizationId,
            status
        );
        try {
            Long count = jdbcTemplate.queryForObject(
                "select count(*) from " +
                    this.tableName +
                    " where organization_id = ? and common_name = ? and (status is null or status <> ?)",
                Long.class,
                organizationId,
                commonName,
                status
            );
            return count != null && count > 0;
        } catch (Exception ex) {
            throw new TechnicalException("Failed to find the statuses of a common name in organization " + organizationId, ex);
        }
    }

    @Override
    public List<FederatedSubscriptionStatus> findAllByIds(Collection<String> ids) throws TechnicalException {
        log.debug("JdbcFederatedSubscriptionStatusRepository.findAllByIds({})", ids);
        if (ids == null || ids.isEmpty()) {
            return List.of();
        }
        try {
            return jdbcTemplate.query(
                getOrm().getSelectAllSql() + " where id in (" + getOrm().buildInClause(ids) + ")",
                getOrm().getRowMapper(),
                ids.toArray()
            );
        } catch (Exception ex) {
            throw new TechnicalException("Failed to find the federated subscription statuses of subscriptions " + ids, ex);
        }
    }

    @Override
    public List<FederatedSubscriptionStatus> findAllByIntegrationIdAndClosedByProviderNotNullAndDeletionStateNot(
        String integrationId,
        String deletionState
    ) throws TechnicalException {
        log.debug(
            "JdbcFederatedSubscriptionStatusRepository.findAllByIntegrationIdAndClosedByProviderNotNullAndDeletionStateNot({}, {})",
            integrationId,
            deletionState
        );
        try {
            return jdbcTemplate.query(
                getOrm().getSelectAllSql() +
                    " where integration_id = ? and closed_by_provider is not null and (deletion_state is null or deletion_state <> ?)",
                getOrm().getRowMapper(),
                integrationId,
                deletionState
            );
        } catch (Exception ex) {
            throw new TechnicalException("Failed to find the accesses closed by the provider of integration " + integrationId, ex);
        }
    }

    @Override
    public List<FederatedSubscriptionStatus> findAllByIntegrationIdAndDeletionStateIn(
        String integrationId,
        Collection<String> deletionStates
    ) throws TechnicalException {
        log.debug(
            "JdbcFederatedSubscriptionStatusRepository.findAllByIntegrationIdAndDeletionStateIn({}, {})",
            integrationId,
            deletionStates
        );
        if (deletionStates.isEmpty()) {
            return List.of();
        }
        try {
            var args = new ArrayList<Object>();
            args.add(integrationId);
            args.addAll(deletionStates);
            return jdbcTemplate.query(
                getOrm().getSelectAllSql() +
                    " where integration_id = ? and deletion_state in (" +
                    String.join(", ", Collections.nCopies(deletionStates.size(), "?")) +
                    ")",
                getOrm().getRowMapper(),
                args.toArray()
            );
        } catch (Exception ex) {
            throw new TechnicalException("Failed to find the accesses of integration " + integrationId + " by deletion state", ex);
        }
    }

    @Override
    public void deleteByEnvironmentId(String environmentId) throws TechnicalException {
        log.debug("JdbcFederatedSubscriptionStatusRepository.deleteByEnvironmentId({})", environmentId);
        try {
            jdbcTemplate.update("delete from " + this.tableName + " where environment_id = ?", environmentId);
        } catch (Exception ex) {
            throw new TechnicalException("Failed to delete the federated subscription statuses of environment " + environmentId, ex);
        }
    }
}
