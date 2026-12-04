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
import io.gravitee.repository.management.api.ClientCertificateRequestRepository;
import io.gravitee.repository.management.model.ClientCertificateRequest;
import io.gravitee.repository.management.model.ClientCertificateRequestStatus;
import java.sql.Types;
import java.util.Date;
import java.util.Optional;
import java.util.function.Function;
import lombok.CustomLog;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Repository;

/**
 * @author GraviteeSource Team
 */
@CustomLog
@Repository
public class JdbcClientCertificateRequestRepository
    extends JdbcAbstractCrudRepository<ClientCertificateRequest, String>
    implements ClientCertificateRequestRepository {

    JdbcClientCertificateRequestRepository(@Value("${management.jdbc.prefix:}") String tablePrefix) {
        super(tablePrefix, "client_certificate_requests");
    }

    @Override
    protected JdbcObjectMapper<ClientCertificateRequest> buildOrm() {
        return JdbcObjectMapper.builder(ClientCertificateRequest.class, this.tableName, "id")
            .addColumn("id", Types.NVARCHAR, String.class)
            .addColumn("application_id", Types.NVARCHAR, String.class)
            .addColumn("environment_id", Types.NVARCHAR, String.class)
            // Bound through a serializer so the mapper never logs the CSR itself.
            .addColumn("csr", Types.NCLOB, String.class, Function.identity(), Function.identity())
            .addColumn("status", Types.NVARCHAR, ClientCertificateRequestStatus.class)
            .addColumn("created_by", Types.NVARCHAR, String.class)
            .addColumn("created_at", Types.TIMESTAMP, Date.class)
            .addColumn("updated_at", Types.TIMESTAMP, Date.class)
            .build();
    }

    @Override
    protected String getId(ClientCertificateRequest item) {
        return item.getId();
    }

    @Override
    public Optional<ClientCertificateRequest> findByApplicationId(String applicationId) throws TechnicalException {
        log.debug("JdbcClientCertificateRequestRepository.findByApplicationId({})", applicationId);
        try {
            return jdbcTemplate
                .query(getOrm().getSelectAllSql() + " where application_id = ?", getRowMapper(), applicationId)
                .stream()
                .findFirst();
        } catch (Exception ex) {
            throw new TechnicalException("Failed to find the client certificate request of application " + applicationId, ex);
        }
    }

    @Override
    public void deleteByApplicationId(String applicationId) throws TechnicalException {
        log.debug("JdbcClientCertificateRequestRepository.deleteByApplicationId({})", applicationId);
        try {
            jdbcTemplate.update("delete from " + this.tableName + " where application_id = ?", applicationId);
        } catch (Exception ex) {
            throw new TechnicalException("Failed to delete the client certificate request of application " + applicationId, ex);
        }
    }
}
