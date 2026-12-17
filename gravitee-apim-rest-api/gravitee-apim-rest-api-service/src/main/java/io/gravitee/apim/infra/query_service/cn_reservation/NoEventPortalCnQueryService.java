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

import io.gravitee.apim.core.cn_reservation.query_service.EventPortalCnQueryService;
import org.springframework.stereotype.Service;

/**
 * Shows no CN until the Solace access status reports what Event Portal shows.
 */
@Service
public class NoEventPortalCnQueryService implements EventPortalCnQueryService {

    @Override
    public boolean isShown(String organizationId, String commonName) {
        return false;
    }
}
