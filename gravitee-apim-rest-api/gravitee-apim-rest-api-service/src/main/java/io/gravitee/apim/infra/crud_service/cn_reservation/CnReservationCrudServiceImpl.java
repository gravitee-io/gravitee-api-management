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
package io.gravitee.apim.infra.crud_service.cn_reservation;

import io.gravitee.apim.core.cn_reservation.crud_service.CnReservationCrudService;
import io.gravitee.apim.core.cn_reservation.model.CnReservation;
import io.gravitee.apim.core.exception.TechnicalDomainException;
import io.gravitee.apim.infra.adapter.CnReservationAdapter;
import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.repository.management.api.CnReservationRepository;
import java.util.Date;
import java.util.List;
import java.util.Optional;
import lombok.CustomLog;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

@CustomLog
@Component
public class CnReservationCrudServiceImpl implements CnReservationCrudService {

    private final CnReservationRepository cnReservationRepository;

    public CnReservationCrudServiceImpl(@Lazy CnReservationRepository cnReservationRepository) {
        this.cnReservationRepository = cnReservationRepository;
    }

    @Override
    public Optional<CnReservation> findByOrganizationIdAndCommonName(String organizationId, String commonName) {
        try {
            return cnReservationRepository
                .findByOrganizationIdAndCommonName(organizationId, commonName)
                .map(CnReservationAdapter.INSTANCE::toDomain);
        } catch (TechnicalException e) {
            throw new TechnicalDomainException(
                "An error occurred while finding the reservation of a CN in organization " + organizationId,
                e
            );
        }
    }

    @Override
    public List<CnReservation> findByApplicationId(String applicationId) {
        try {
            return cnReservationRepository
                .findByApplicationId(applicationId)
                .stream()
                .map(CnReservationAdapter.INSTANCE::toDomain)
                .toList();
        } catch (TechnicalException e) {
            throw new TechnicalDomainException("An error occurred while finding the CN reservations of application " + applicationId, e);
        }
    }

    @Override
    public List<CnReservation> findByOrganizationId(String organizationId) {
        try {
            return cnReservationRepository
                .findByOrganizationId(organizationId)
                .stream()
                .map(CnReservationAdapter.INSTANCE::toDomain)
                .toList();
        } catch (TechnicalException e) {
            throw new TechnicalDomainException("An error occurred while finding the CN reservations of organization " + organizationId, e);
        }
    }

    @Override
    public CnReservation create(CnReservation reservation) {
        try {
            log.debug("Create CN reservation {} for application {}", reservation.id(), reservation.applicationId());
            return CnReservationAdapter.INSTANCE.toDomain(
                cnReservationRepository.create(CnReservationAdapter.INSTANCE.toRepo(reservation))
            );
        } catch (TechnicalException e) {
            throw new TechnicalDomainException("An error occurred while creating CN reservation " + reservation.id(), e);
        }
    }

    @Override
    public boolean extendCertificateExpiry(String id, Date certificateExpiry, Date updatedAt) {
        try {
            return cnReservationRepository.extendCertificateExpiry(id, certificateExpiry, updatedAt);
        } catch (TechnicalException e) {
            throw new TechnicalDomainException("An error occurred while extending the certificate expiry of CN reservation " + id, e);
        }
    }

    @Override
    public boolean markSent(String id, Date updatedAt) {
        try {
            return cnReservationRepository.markSent(id, updatedAt);
        } catch (TechnicalException e) {
            throw new TechnicalDomainException("An error occurred while marking CN reservation " + id + " as sent", e);
        }
    }

    @Override
    public boolean markUnsentIfUnchanged(String id, Date unchangedSince, Date updatedAt) {
        try {
            return cnReservationRepository.markUnsentIfUnchanged(id, unchangedSince, updatedAt);
        } catch (TechnicalException e) {
            throw new TechnicalDomainException("An error occurred while marking CN reservation " + id + " as not sent", e);
        }
    }

    @Override
    public boolean markApprovalInFlight(String id, Date until, Date updatedAt) {
        try {
            return cnReservationRepository.markApprovalInFlight(id, until, updatedAt);
        } catch (TechnicalException e) {
            throw new TechnicalDomainException("An error occurred while marking an approval in flight on CN reservation " + id, e);
        }
    }

    @Override
    public boolean clearApprovalInFlight(String id) {
        try {
            return cnReservationRepository.clearApprovalInFlight(id);
        } catch (TechnicalException e) {
            throw new TechnicalDomainException("An error occurred while clearing the approval in flight on CN reservation " + id, e);
        }
    }

    @Override
    public boolean deleteIfUnchanged(String id, Date updatedAt) {
        try {
            return cnReservationRepository.deleteIfUnchanged(id, updatedAt);
        } catch (TechnicalException e) {
            throw new TechnicalDomainException("An error occurred while deleting CN reservation " + id, e);
        }
    }

    @Override
    public boolean deleteIfUnsent(String id) {
        try {
            return cnReservationRepository.deleteIfUnsent(id);
        } catch (TechnicalException e) {
            throw new TechnicalDomainException("An error occurred while deleting unsent CN reservation " + id, e);
        }
    }
}
