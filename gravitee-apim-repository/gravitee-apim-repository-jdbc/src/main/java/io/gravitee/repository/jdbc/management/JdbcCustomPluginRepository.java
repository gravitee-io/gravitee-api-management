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

import io.gravitee.repository.exceptions.DuplicateKeyException;
import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.repository.jdbc.orm.JdbcObjectMapper;
import io.gravitee.repository.management.api.CustomPluginRepository;
import io.gravitee.repository.management.model.CustomPlugin;
import java.sql.Types;
import java.util.Date;
import java.util.List;
import java.util.Optional;
import lombok.CustomLog;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * @author GraviteeSource Team
 */
@CustomLog
@Repository
public class JdbcCustomPluginRepository extends JdbcAbstractCrudRepository<CustomPlugin, String> implements CustomPluginRepository {

    /**
     * Runs the insert in a savepoint of the caller's transaction: on PostgreSQL a statement refused as a duplicate
     * would otherwise abort the caller's whole transaction.
     */
    private final TransactionTemplate savepoint;

    JdbcCustomPluginRepository(
        @Value("${management.jdbc.prefix:}") String tablePrefix,
        @Lazy @Autowired @Qualifier("graviteeTransactionManager") PlatformTransactionManager transactionManager
    ) {
        super(tablePrefix, "custom_plugins");
        savepoint = new TransactionTemplate(transactionManager);
        savepoint.setPropagationBehavior(TransactionDefinition.PROPAGATION_NESTED);
    }

    @Override
    protected JdbcObjectMapper<CustomPlugin> buildOrm() {
        return JdbcObjectMapper.builder(CustomPlugin.class, this.tableName, "id")
            .addColumn("id", Types.NVARCHAR, String.class)
            .addColumn("organization_id", Types.NVARCHAR, String.class)
            .addColumn("type", Types.NVARCHAR, CustomPlugin.Type.class)
            .addColumn("plugin_id", Types.NVARCHAR, String.class)
            .addColumn("name", Types.NVARCHAR, String.class)
            .addColumn("version", Types.NVARCHAR, String.class)
            .addColumn("description", Types.NVARCHAR, String.class)
            .addColumn("category", Types.NVARCHAR, String.class)
            .addColumn("feature", Types.NVARCHAR, String.class)
            .addColumn("definition", Types.NCLOB, String.class)
            .addColumn("icon", Types.NCLOB, String.class)
            .addColumn("checksum", Types.NVARCHAR, String.class)
            .addColumn("created_by", Types.NVARCHAR, String.class)
            .addColumn("created_at", Types.TIMESTAMP, Date.class)
            .addColumn("updated_at", Types.TIMESTAMP, Date.class)
            .build();
    }

    @Override
    protected String getId(CustomPlugin item) {
        return item.getId();
    }

    /**
     * Inserts directly rather than through the inherited {@code create}, which logs every failure at error level: a
     * second upload of a plugin id is an expected outcome, answered as a duplicate.
     */
    @Override
    public CustomPlugin create(CustomPlugin item) throws TechnicalException {
        log.debug("JdbcCustomPluginRepository.create({})", item.getPluginId());
        try {
            savepoint.executeWithoutResult(status -> jdbcTemplate.update(getOrm().buildInsertPreparedStatementCreator(item)));
        } catch (org.springframework.dao.DuplicateKeyException ex) {
            throw new DuplicateKeyException(
                "Custom plugin [" +
                    item.getType() +
                    "/" +
                    item.getPluginId() +
                    "] already exists in organization [" +
                    item.getOrganizationId() +
                    "]",
                ex
            );
        } catch (Exception ex) {
            throw new TechnicalException("Failed to create custom plugin [" + item.getPluginId() + "]", ex);
        }
        return findById(item.getId()).orElseThrow(() ->
            new TechnicalException("Custom plugin [" + item.getId() + "] not found after its creation")
        );
    }

    @Override
    public List<CustomPlugin> findByOrganizationIdAndType(String organizationId, CustomPlugin.Type type) throws TechnicalException {
        log.debug("JdbcCustomPluginRepository.findByOrganizationIdAndType({}, {})", organizationId, type);
        try {
            return jdbcTemplate.query(
                getOrm().getSelectAllSql() + " where organization_id = ? and type = ? order by plugin_id",
                getRowMapper(),
                organizationId,
                type.name()
            );
        } catch (Exception ex) {
            throw new TechnicalException("Failed to find custom plugins of organization: " + organizationId, ex);
        }
    }

    @Override
    public Optional<CustomPlugin> findByOrganizationIdAndTypeAndPluginId(String organizationId, CustomPlugin.Type type, String pluginId)
        throws TechnicalException {
        log.debug("JdbcCustomPluginRepository.findByOrganizationIdAndTypeAndPluginId({}, {}, {})", organizationId, type, pluginId);
        try {
            return jdbcTemplate
                .query(
                    getOrm().getSelectAllSql() + " where organization_id = ? and type = ? and plugin_id = ?",
                    getRowMapper(),
                    organizationId,
                    type.name(),
                    pluginId
                )
                .stream()
                .findFirst();
        } catch (Exception ex) {
            throw new TechnicalException("Failed to find custom plugin [" + pluginId + "] of organization: " + organizationId, ex);
        }
    }

    @Override
    public void deleteByOrganizationId(String organizationId) throws TechnicalException {
        log.debug("JdbcCustomPluginRepository.deleteByOrganizationId({})", organizationId);
        try {
            jdbcTemplate.update("delete from " + this.tableName + " where organization_id = ?", organizationId);
        } catch (Exception ex) {
            throw new TechnicalException("Failed to delete custom plugins of organization: " + organizationId, ex);
        }
    }
}
