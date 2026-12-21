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
package io.gravitee.apim.core.cn_reservation.crud_service;

import io.gravitee.apim.core.cn_reservation.model.CnReservation;
import java.util.Date;
import java.util.List;
import java.util.Optional;

/**
 * The storage refuses a second reservation of an organization and CN, ignoring case: {@link #create(CnReservation)} is
 * the atomic take. Conditional writes answer whether they changed the stored reservation.
 */
public interface CnReservationCrudService {
    Optional<CnReservation> findByOrganizationIdAndCommonName(String organizationId, String commonName);

    List<CnReservation> findByApplicationId(String applicationId);

    List<CnReservation> findByOrganizationId(String organizationId);

    /** @throws io.gravitee.apim.core.exception.TechnicalDomainException when the storage refuses or fails the write */
    CnReservation create(CnReservation reservation);

    boolean extendCertificateExpiry(String id, Date certificateExpiry, Date updatedAt);

    boolean markSent(String id, Date updatedAt);

    /**
     * Marks the reservation as not sent and updated at {@code updatedAt}, only when it was not
     * updated since {@code unchangedSince}.
     */
    boolean markUnsentIfUnchanged(String id, Date unchangedSince, Date updatedAt);

    /**
     * Records one more approval in flight, the reservation staying in flight until the latest {@code until}; false when
     * the reservation no longer exists.
     */
    boolean markApprovalInFlight(String id, Date until, Date updatedAt);

    /** Ends one approval in flight; the reservation is no longer in flight once the last one ends. */
    boolean clearApprovalInFlight(String id);

    boolean deleteIfUnchanged(String id, Date updatedAt);

    boolean deleteIfUnsent(String id);
}
