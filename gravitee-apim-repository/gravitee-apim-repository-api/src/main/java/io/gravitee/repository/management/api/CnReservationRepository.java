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
package io.gravitee.repository.management.api;

import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.repository.management.model.CnReservation;
import java.util.Date;
import java.util.List;
import java.util.Optional;

/**
 * Reservations of certificate CNs per provider organization. {@link #create(Object)} refuses a second reservation of
 * the same organization and CN, ignoring case: two concurrent takes cannot both succeed. Every conditional write
 * answers whether it changed the stored reservation.
 *
 * @author GraviteeSource Team
 */
public interface CnReservationRepository extends CrudRepository<CnReservation, String> {
    /** The reservation of the CN in the organization, the CN compared ignoring case. */
    Optional<CnReservation> findByOrganizationIdAndCommonName(String organizationId, String commonName) throws TechnicalException;

    List<CnReservation> findByApplicationId(String applicationId) throws TechnicalException;

    /** Sets the latest certificate expiry when it is later than the stored one; never lowers it. */
    boolean extendCertificateExpiry(String id, Date certificateExpiry, Date updatedAt) throws TechnicalException;

    /** Marks the reservation as sent to the provider, when it was not. */
    boolean markSent(String id, Date updatedAt) throws TechnicalException;

    /**
     * Records an approval in flight until {@code until}, and sets {@code updatedAt} so a conditional delete read before
     * fails.
     *
     * @return false when the reservation no longer exists
     */
    boolean markApprovalInFlight(String id, Date until, Date updatedAt) throws TechnicalException;

    /** Clears the approval in flight only when it is still the one recorded until {@code until}. */
    boolean clearApprovalInFlight(String id, Date until) throws TechnicalException;

    /** Deletes the reservation only when it was not updated since {@code updatedAt}. */
    boolean deleteIfUnchanged(String id, Date updatedAt) throws TechnicalException;

    /** Deletes the reservation only when it was never sent to the provider. */
    boolean deleteIfUnsent(String id) throws TechnicalException;

    /** Deletes the reservations held by the applications of an environment. */
    void deleteByEnvironmentId(String environmentId) throws TechnicalException;
}
