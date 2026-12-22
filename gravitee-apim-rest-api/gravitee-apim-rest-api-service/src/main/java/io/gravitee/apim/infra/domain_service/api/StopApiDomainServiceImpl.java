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
package io.gravitee.apim.infra.domain_service.api;

import io.gravitee.apim.core.api.domain_service.ApiStateDomainService;
import io.gravitee.apim.core.api.domain_service.StopApiDomainService;
import io.gravitee.apim.core.api.model.Api;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.rest.api.model.context.OriginContext;
import io.gravitee.rest.api.service.EventService;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class StopApiDomainServiceImpl implements StopApiDomainService {

    private final ApiStateDomainService apiStateDomainService;
    private final EventService eventService;

    public StopApiDomainServiceImpl(@Lazy ApiStateDomainService apiStateDomainService, @Lazy EventService eventService) {
        this.apiStateDomainService = apiStateDomainService;
        this.eventService = eventService;
    }

    @Override
    @Transactional(value = "graviteeTransactionManager", propagation = Propagation.REQUIRES_NEW)
    public boolean stop(Api api, AuditInfo auditInfo) {
        if (isFedByKubernetes(api)) {
            return false;
        }
        apiStateDomainService.stop(api, auditInfo);
        return true;
    }

    // The gateways read such an API from a ConfigMap: a stop would change its state here and send them nothing.
    private boolean isFedByKubernetes(Api api) {
        return (
            api.getOriginContext() instanceof OriginContext.Kubernetes kubernetes &&
            kubernetes.syncsFromKubernetes() &&
            !eventService.isApiPublishedToGateways(api.getId())
        );
    }
}
