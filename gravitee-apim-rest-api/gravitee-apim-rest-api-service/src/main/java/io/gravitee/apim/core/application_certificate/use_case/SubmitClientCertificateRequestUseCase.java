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
package io.gravitee.apim.core.application_certificate.use_case;

import io.gravitee.apim.core.UseCase;
import io.gravitee.apim.core.application.crud_service.ApplicationCrudService;
import io.gravitee.apim.core.application_certificate.crud_service.ClientCertificateRequestCrudService;
import io.gravitee.apim.core.application_certificate.domain_service.CertificateSigningRequestValidationDomainService;
import io.gravitee.apim.core.application_certificate.exception.ClientCertificateRequestNotAllowedException;
import io.gravitee.apim.core.application_certificate.model.ClientCertificateRequest;
import io.gravitee.apim.core.application_certificate.model.ClientCertificateRequestStatus;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.parameters.model.ParameterContext;
import io.gravitee.apim.core.parameters.query_service.ParametersQueryService;
import io.gravitee.common.utils.TimeProvider;
import io.gravitee.definition.model.Origin;
import io.gravitee.rest.api.model.parameters.Key;
import io.gravitee.rest.api.model.parameters.ParameterReferenceType;
import io.gravitee.rest.api.service.common.UuidString;
import java.util.Date;
import lombok.RequiredArgsConstructor;

/**
 * Stores a CSR on an application, replacing the one it may already have.
 */
@UseCase
@RequiredArgsConstructor
public class SubmitClientCertificateRequestUseCase {

    private final ParametersQueryService parametersQueryService;
    private final ApplicationCrudService applicationCrudService;
    private final CertificateSigningRequestValidationDomainService certificateSigningRequestValidationDomainService;
    private final ClientCertificateRequestCrudService clientCertificateRequestCrudService;

    public Output execute(Input input) {
        var auditInfo = input.auditInfo();
        if (!isCsrUploadEnabled(auditInfo)) {
            throw ClientCertificateRequestNotAllowedException.csrUploadDisabled();
        }
        var application = applicationCrudService.findById(input.applicationId(), auditInfo.environmentId());
        if (application.getOrigin() == Origin.KUBERNETES) {
            throw ClientCertificateRequestNotAllowedException.managedByKubernetes(input.applicationId());
        }
        certificateSigningRequestValidationDomainService.validate(input.csr());

        clientCertificateRequestCrudService.deleteByApplicationId(input.applicationId());
        var created = clientCertificateRequestCrudService.create(
            ClientCertificateRequest.builder()
                .id(UuidString.generateRandom())
                .applicationId(input.applicationId())
                .environmentId(auditInfo.environmentId())
                .csr(input.csr())
                .status(ClientCertificateRequestStatus.PENDING)
                .createdBy(auditInfo.actor().userId())
                .createdAt(Date.from(TimeProvider.instantNow()))
                .build()
        );
        return new Output(created);
    }

    private boolean isCsrUploadEnabled(AuditInfo auditInfo) {
        return parametersQueryService.findAsBoolean(
            Key.PORTAL_NEXT_CSR_UPLOAD_ENABLED,
            new ParameterContext(auditInfo.environmentId(), auditInfo.organizationId(), ParameterReferenceType.ENVIRONMENT)
        );
    }

    public record Input(String applicationId, String csr, AuditInfo auditInfo) {}

    public record Output(ClientCertificateRequest clientCertificateRequest) {}
}
