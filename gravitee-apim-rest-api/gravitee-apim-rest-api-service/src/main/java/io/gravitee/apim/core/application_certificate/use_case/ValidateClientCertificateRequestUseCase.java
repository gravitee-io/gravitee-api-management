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
import io.gravitee.apim.core.application_certificate.domain_service.CertificateSigningRequestValidationDomainService;
import io.gravitee.apim.core.application_certificate.exception.ClientCertificateRequestNotAllowedException;
import io.gravitee.apim.core.application_certificate.model.CertificateSigningRequest;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.parameters.domain_service.ParameterGuards;
import lombok.RequiredArgsConstructor;

/**
 * Checks a CSR before the application it is for exists, so that a refused request leaves nothing behind: the
 * application is created, and the request stored with {@link SubmitClientCertificateRequestUseCase}, only after this
 * passes.
 */
@UseCase
@RequiredArgsConstructor
public class ValidateClientCertificateRequestUseCase {

    private final ParameterGuards parameterGuards;
    private final CertificateSigningRequestValidationDomainService certificateSigningRequestValidationDomainService;

    public void execute(Input input) {
        parameterGuards.ensureCsrUploadEnabled(input.auditInfo(), ClientCertificateRequestNotAllowedException::csrUploadDisabled);
        certificateSigningRequestValidationDomainService.validate(CertificateSigningRequest.fromSubmitted(input.csr()));
    }

    public record Input(String csr, AuditInfo auditInfo) {}
}
