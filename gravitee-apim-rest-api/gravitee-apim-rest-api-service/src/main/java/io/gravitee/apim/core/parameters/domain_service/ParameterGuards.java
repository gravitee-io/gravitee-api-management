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
package io.gravitee.apim.core.parameters.domain_service;

import io.gravitee.apim.core.DomainService;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.parameters.model.ParameterContext;
import io.gravitee.apim.core.parameters.query_service.ParametersQueryService;
import io.gravitee.rest.api.model.parameters.Key;
import io.gravitee.rest.api.model.parameters.ParameterReferenceType;
import java.util.function.Supplier;
import lombok.RequiredArgsConstructor;

@DomainService
@RequiredArgsConstructor
public class ParameterGuards {

    private final ParametersQueryService parametersQueryService;

    /**
     * @param refusal creates the exception thrown when the environment of {@code auditInfo} has CSR upload turned off
     */
    public void ensureCsrUploadEnabled(AuditInfo auditInfo, Supplier<? extends RuntimeException> refusal) {
        if (!isEnabled(Key.PORTAL_NEXT_CSR_UPLOAD_ENABLED, auditInfo)) {
            throw refusal.get();
        }
    }

    /**
     * @param refusal creates the exception thrown when the environment of {@code auditInfo} has certificate download turned off
     */
    public void ensureCertificateDownloadEnabled(AuditInfo auditInfo, Supplier<? extends RuntimeException> refusal) {
        if (!isEnabled(Key.PORTAL_NEXT_CERTIFICATE_DOWNLOAD_ENABLED, auditInfo)) {
            throw refusal.get();
        }
    }

    private boolean isEnabled(Key key, AuditInfo auditInfo) {
        return parametersQueryService.findAsBoolean(
            key,
            new ParameterContext(auditInfo.environmentId(), auditInfo.organizationId(), ParameterReferenceType.ENVIRONMENT)
        );
    }
}
