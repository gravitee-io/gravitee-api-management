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
import io.gravitee.repository.management.api.CnReservationRepository;
import io.gravitee.repository.management.model.CnReservation;
import java.sql.Types;
import java.util.Date;
import java.util.List;
import java.util.Optional;
import lombok.CustomLog;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Repository;

/**
 * The unique constraint on (organization_id, common_name_key) makes {@link #create(CnReservation)} the atomic take.
 *
 * @author GraviteeSource Team
 */
@CustomLog
@Repository
public class JdbcCnReservationRepository extends JdbcAbstractCrudRepository<CnReservation, String> implements CnReservationRepository {

    private static final String UPDATE = "update ";
    private static final String DELETE_FROM = "delete from ";

    JdbcCnReservationRepository(@Value("${management.jdbc.prefix:}") String tablePrefix) {
        super(tablePrefix, "cn_reservations");
    }

    @Override
    protected JdbcObjectMapper<CnReservation> buildOrm() {
        return JdbcObjectMapper.builder(CnReservation.class, this.tableName, "id")
            .addColumn("id", Types.NVARCHAR, String.class)
            .addColumn("organization_id", Types.NVARCHAR, String.class)
            .addColumn("common_name", Types.NVARCHAR, String.class)
            .addMirroredColumn("common_name_key", Types.NVARCHAR, CnReservation::getCommonNameKey)
            .addColumn("application_id", Types.NVARCHAR, String.class)
            .addColumn("environment_id", Types.NVARCHAR, String.class)
            .addColumn("latest_certificate_expiry", Types.TIMESTAMP, Date.class)
            .addColumn("sent", Types.BOOLEAN, boolean.class)
            .addColumn("approval_in_flight_until", Types.TIMESTAMP, Date.class)
            .addColumn("created_at", Types.TIMESTAMP, Date.class)
            .addColumn("updated_at", Types.TIMESTAMP, Date.class)
            .build();
    }

    @Override
    protected String getId(CnReservation item) {
        return item.getId();
    }

    @Override
    public Optional<CnReservation> findByOrganizationIdAndCommonName(String organizationId, String commonName) throws TechnicalException {
        log.debug("JdbcCnReservationRepository.findByOrganizationIdAndCommonName({}, {})", organizationId, commonName);
        try {
            return jdbcTemplate
                .query(
                    getOrm().getSelectAllSql() + " where organization_id = ? and common_name_key = ?",
                    getRowMapper(),
                    organizationId,
                    CnReservation.keyOf(commonName)
                )
                .stream()
                .findFirst();
        } catch (Exception ex) {
            throw new TechnicalException("Failed to find the reservation of CN " + commonName + " in organization " + organizationId, ex);
        }
    }

    @Override
    public List<CnReservation> findByApplicationId(String applicationId) throws TechnicalException {
        log.debug("JdbcCnReservationRepository.findByApplicationId({})", applicationId);
        try {
            return jdbcTemplate.query(getOrm().getSelectAllSql() + " where application_id = ?", getRowMapper(), applicationId);
        } catch (Exception ex) {
            throw new TechnicalException("Failed to find the CN reservations of application " + applicationId, ex);
        }
    }

    @Override
    public List<CnReservation> findByOrganizationId(String organizationId) throws TechnicalException {
        log.debug("JdbcCnReservationRepository.findByOrganizationId({})", organizationId);
        try {
            return jdbcTemplate.query(getOrm().getSelectAllSql() + " where organization_id = ?", getRowMapper(), organizationId);
        } catch (Exception ex) {
            throw new TechnicalException("Failed to find the CN reservations of organization " + organizationId, ex);
        }
    }

    @Override
    public boolean extendCertificateExpiry(String id, Date certificateExpiry, Date updatedAt) throws TechnicalException {
        log.debug("JdbcCnReservationRepository.extendCertificateExpiry({})", id);
        try {
            return (
                jdbcTemplate.update(
                    UPDATE +
                        this.tableName +
                        " set latest_certificate_expiry = ?, updated_at = ? where id = ?" +
                        " and (latest_certificate_expiry is null or latest_certificate_expiry < ?)",
                    certificateExpiry,
                    updatedAt,
                    id,
                    certificateExpiry
                ) >
                0
            );
        } catch (Exception ex) {
            throw new TechnicalException("Failed to extend the certificate expiry of CN reservation " + id, ex);
        }
    }

    @Override
    public boolean markSent(String id, Date updatedAt) throws TechnicalException {
        log.debug("JdbcCnReservationRepository.markSent({})", id);
        try {
            return (
                jdbcTemplate.update(
                    UPDATE + this.tableName + " set sent = ?, updated_at = ? where id = ? and sent = ?",
                    true,
                    updatedAt,
                    id,
                    false
                ) >
                0
            );
        } catch (Exception ex) {
            throw new TechnicalException("Failed to mark CN reservation " + id + " as sent", ex);
        }
    }

    @Override
    public boolean markUnsentIfUnchanged(String id, Date unchangedSince, Date updatedAt) throws TechnicalException {
        log.debug("JdbcCnReservationRepository.markUnsentIfUnchanged({})", id);
        try {
            return (
                jdbcTemplate.update(
                    UPDATE + this.tableName + " set sent = ?, updated_at = ? where id = ? and updated_at = ?",
                    false,
                    updatedAt,
                    id,
                    unchangedSince
                ) >
                0
            );
        } catch (Exception ex) {
            throw new TechnicalException("Failed to mark CN reservation " + id + " as not sent", ex);
        }
    }

    @Override
    public boolean markApprovalInFlight(String id, Date until, Date updatedAt) throws TechnicalException {
        log.debug("JdbcCnReservationRepository.markApprovalInFlight({})", id);
        try {
            return (
                jdbcTemplate.update(
                    UPDATE +
                        this.tableName +
                        // The count is set first: MySQL evaluates each assignment with the values already assigned.
                        " set approvals_in_flight = case when approval_in_flight_until > ? then approvals_in_flight + 1 else 1 end," +
                        " approval_in_flight_until = case when approval_in_flight_until > ? then approval_in_flight_until else ? end," +
                        " updated_at = ? where id = ?",
                    updatedAt,
                    until,
                    until,
                    updatedAt,
                    id
                ) >
                0
            );
        } catch (Exception ex) {
            throw new TechnicalException("Failed to mark an approval in flight on CN reservation " + id, ex);
        }
    }

    @Override
    public boolean clearApprovalInFlight(String id) throws TechnicalException {
        log.debug("JdbcCnReservationRepository.clearApprovalInFlight({})", id);
        try {
            return (
                jdbcTemplate.update(
                    UPDATE +
                        this.tableName +
                        // The end is set first: MySQL evaluates each assignment with the values already assigned.
                        " set approval_in_flight_until = case when approvals_in_flight > 1 then approval_in_flight_until else null end," +
                        " approvals_in_flight = case when approvals_in_flight > 0 then approvals_in_flight - 1 else 0 end" +
                        " where id = ? and approval_in_flight_until is not null",
                    id
                ) >
                0
            );
        } catch (Exception ex) {
            throw new TechnicalException("Failed to clear the approval in flight on CN reservation " + id, ex);
        }
    }

    @Override
    public boolean deleteIfUnchanged(String id, Date updatedAt) throws TechnicalException {
        log.debug("JdbcCnReservationRepository.deleteIfUnchanged({})", id);
        try {
            return jdbcTemplate.update(DELETE_FROM + this.tableName + " where id = ? and updated_at = ?", id, updatedAt) > 0;
        } catch (Exception ex) {
            throw new TechnicalException("Failed to delete CN reservation " + id, ex);
        }
    }

    @Override
    public boolean deleteIfUnsent(String id) throws TechnicalException {
        log.debug("JdbcCnReservationRepository.deleteIfUnsent({})", id);
        try {
            return jdbcTemplate.update(DELETE_FROM + this.tableName + " where id = ? and sent = ?", id, false) > 0;
        } catch (Exception ex) {
            throw new TechnicalException("Failed to delete unsent CN reservation " + id, ex);
        }
    }
}
