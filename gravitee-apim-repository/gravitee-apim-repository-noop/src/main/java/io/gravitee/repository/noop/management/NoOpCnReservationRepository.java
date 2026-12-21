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
package io.gravitee.repository.noop.management;

import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.repository.management.api.CnReservationRepository;
import io.gravitee.repository.management.model.CnReservation;
import java.util.Date;
import java.util.List;
import java.util.Optional;

/**
 * @author GraviteeSource Team
 */
public class NoOpCnReservationRepository
    extends AbstractNoOpManagementRepository<CnReservation, String>
    implements CnReservationRepository {

    @Override
    public Optional<CnReservation> findByOrganizationIdAndCommonName(String organizationId, String commonName) throws TechnicalException {
        return Optional.empty();
    }

    @Override
    public List<CnReservation> findByApplicationId(String applicationId) throws TechnicalException {
        return List.of();
    }

    @Override
    public List<CnReservation> findByOrganizationId(String organizationId) throws TechnicalException {
        return List.of();
    }

    @Override
    public boolean extendCertificateExpiry(String id, Date certificateExpiry, Date updatedAt) throws TechnicalException {
        return false;
    }

    @Override
    public boolean markSent(String id, Date updatedAt) throws TechnicalException {
        return false;
    }

    @Override
    public boolean markUnsentIfUnchanged(String id, Date unchangedSince, Date updatedAt) throws TechnicalException {
        return false;
    }

    @Override
    public boolean markApprovalInFlight(String id, Date until, Date updatedAt) throws TechnicalException {
        return false;
    }

    @Override
    public boolean clearApprovalInFlight(String id) throws TechnicalException {
        return false;
    }

    @Override
    public boolean deleteIfUnchanged(String id, Date updatedAt) throws TechnicalException {
        return false;
    }

    @Override
    public boolean deleteIfUnsent(String id) throws TechnicalException {
        return false;
    }
}
