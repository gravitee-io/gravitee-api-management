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
package io.gravitee.apim.infra.query_service.cn_reservation;

import io.gravitee.apim.core.cn_reservation.crud_service.CnReservationCrudService;
import io.gravitee.apim.core.cn_reservation.query_service.CnApprovalInFlightQueryService;
import io.gravitee.common.utils.TimeProvider;
import java.util.Date;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * An approval is in flight while the reservation of its CN records one that has not passed its time bound.
 */
@Service
@RequiredArgsConstructor
public class CnApprovalInFlightQueryServiceImpl implements CnApprovalInFlightQueryService {

    private final CnReservationCrudService cnReservationCrudService;

    @Override
    public boolean isInFlight(String organizationId, String commonName) {
        var now = Date.from(TimeProvider.instantNow());
        return cnReservationCrudService
            .findByOrganizationIdAndCommonName(organizationId, commonName)
            .map(reservation -> reservation.approvalInFlight(now))
            .orElse(false);
    }
}
