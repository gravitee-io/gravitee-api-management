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
package io.gravitee.apim.infra.domain_service.alert;

import io.gravitee.apim.core.alert.domain_service.ApiDefaultAlertsDomainService;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.rest.api.model.alert.AlertReferenceType;
import io.gravitee.rest.api.service.AlertService;
import io.gravitee.rest.api.service.common.ExecutionContext;
import lombok.CustomLog;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

@CustomLog
@Service
public class ApiDefaultAlertsDomainServiceLegacyWrapper implements ApiDefaultAlertsDomainService {

    private final AlertService alertService;

    public ApiDefaultAlertsDomainServiceLegacyWrapper(@Lazy AlertService alertService) {
        this.alertService = alertService;
    }

    @Override
    public void createDefaultAlerts(String apiId, AuditInfo auditInfo) {
        try {
            alertService.createDefaults(
                new ExecutionContext(auditInfo.organizationId(), auditInfo.environmentId()),
                AlertReferenceType.API,
                apiId
            );
        } catch (RuntimeException e) {
            log.warn("Unable to create default alerts for API {}", apiId, e);
        }
    }
}
