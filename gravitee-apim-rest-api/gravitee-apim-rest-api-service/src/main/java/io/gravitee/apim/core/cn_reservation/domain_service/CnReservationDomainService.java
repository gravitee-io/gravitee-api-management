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
package io.gravitee.apim.core.cn_reservation.domain_service;

import io.gravitee.apim.core.application_certificate.domain_service.CnReservationChecker;
import io.gravitee.apim.core.application_certificate.model.ClientCertificate;
import io.gravitee.apim.core.cn_reservation.model.CnReservation;
import io.gravitee.apim.core.plan.model.Plan;
import java.util.Collection;
import java.util.Date;
import java.util.Optional;

/**
 * CN reservations per provider organization. A reservation of a CN that was sent holds while a certificate of the holder
 * with that CN is within its X.509 validity, Event Portal shows the CN, or the holder has an accepted or paused federated
 * mTLS subscription with that CN in the organization. A reservation never sent (a held approval) holds until it ends.
 */
public interface CnReservationDomainService extends CnReservationChecker {
    /** The recorded organization of the integration the plan's API comes from, empty when none is recorded. */
    Optional<String> organizationOf(Plan plan);

    /**
     * Reserves the CN for the application at an approval that sends it, even one that then fails.
     *
     * @throws io.gravitee.apim.core.cn_reservation.exception.CnReservedException when another application holds it
     * @throws io.gravitee.apim.core.exception.ValidationDomainException when no organization is recorded
     */
    Reserved reserve(String organizationId, String applicationId, String environmentId, String commonName);

    /** Reserves the CN for a held approval, which sends nothing; same refusals as {@link #reserve}. */
    CnReservation reserveHeld(String organizationId, String applicationId, String environmentId, String commonName);

    /**
     * @param created whether this call created the reservation, rather than finding it held by the same application
     * @param heldBefore whether it found the reservation of a held approval, not sent until this call
     */
    record Reserved(CnReservation reservation, boolean created, boolean heldBefore) {}

    /** Ends the reservation of a held approval that was never sent: rejected, closed or deleted. */
    void endHeld(String organizationId, String applicationId, String commonName);

    /** Keeps the X.509 expiry of the application's written certificates on its reservations with the same CN. */
    void recordCertificates(String applicationId, Collection<ClientCertificate> certificates);

    boolean holds(CnReservation reservation);

    /** The latest X.509 expiry of the holder's certificates with the CN, kept or current. */
    Optional<Date> latestCertificateExpiry(CnReservation reservation);

    /** Whether the holder has an accepted or paused federated mTLS subscription with the CN in the organization. */
    boolean holderHasLiveSubscription(CnReservation reservation);
}
