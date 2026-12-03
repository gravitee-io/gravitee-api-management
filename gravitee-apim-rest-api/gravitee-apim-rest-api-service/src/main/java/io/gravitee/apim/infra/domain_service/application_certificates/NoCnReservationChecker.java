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
package io.gravitee.apim.infra.domain_service.application_certificates;

import io.gravitee.apim.core.application_certificate.domain_service.CnReservationChecker;
import org.springframework.stereotype.Service;

/**
 * Reserves no CN, until CN reservations are recorded per Solace organization.
 */
@Service
public class NoCnReservationChecker implements CnReservationChecker {

    @Override
    public boolean isReservedByAnotherApplication(String applicationId, String commonName) {
        return false;
    }
}
