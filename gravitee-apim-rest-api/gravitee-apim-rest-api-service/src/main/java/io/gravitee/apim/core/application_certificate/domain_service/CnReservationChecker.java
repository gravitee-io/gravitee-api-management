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
package io.gravitee.apim.core.application_certificate.domain_service;

import io.gravitee.apim.core.cn_reservation.model.CnReservation;
import java.util.Optional;

/**
 * Tells whether a certificate CN is reserved by another application in a Solace organization. A CN reserved elsewhere
 * is another application's broker username. Reservations are keyed by the integration's recorded organization.
 */
public interface CnReservationChecker {
    /**
     * The reservation that another application holds on the CN in the organization, the CN compared ignoring case;
     * empty for the application's own reservation or when no organization is recorded.
     */
    Optional<CnReservation> findHeldByAnotherApplication(String organizationId, String applicationId, String commonName);
}
