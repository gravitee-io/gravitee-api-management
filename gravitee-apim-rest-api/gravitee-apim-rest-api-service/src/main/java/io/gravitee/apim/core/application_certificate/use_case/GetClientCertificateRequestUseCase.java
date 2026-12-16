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
import io.gravitee.apim.core.application_certificate.model.ClientCertificateRequest;
import io.gravitee.apim.core.exception.DbEntityNotFoundException;
import io.gravitee.rest.api.service.exceptions.ApplicationNotFoundException;
import java.util.Objects;
import lombok.RequiredArgsConstructor;

/**
 * The certificate signing request of an application, pending or issued. Not gated on the CSR upload setting: a request
 * submitted before the setting was turned off still exists.
 */
@UseCase
@RequiredArgsConstructor
public class GetClientCertificateRequestUseCase {

    private final ApplicationCrudService applicationCrudService;
    private final ClientCertificateRequestCrudService clientCertificateRequestCrudService;
    private final CertificateSigningRequestValidationDomainService certificateSigningRequestValidationDomainService;

    public Output execute(Input input) {
        ensureApplicationInEnvironment(input.applicationId(), input.environmentId());
        return clientCertificateRequestCrudService
            .findByApplicationId(input.applicationId())
            .map(request -> new Output(request, certificateSigningRequestValidationDomainService.subject(request.getCsr())))
            .orElseThrow(() -> new DbEntityNotFoundException(ClientCertificateRequest.class, input.applicationId()));
    }

    /** Without an environment, the lookup does not filter on it: the application is refused rather than read from any. */
    private void ensureApplicationInEnvironment(String applicationId, String environmentId) {
        var application = applicationCrudService.findById(applicationId, environmentId);
        if (!Objects.equals(environmentId, application.getEnvironmentId())) {
            throw new ApplicationNotFoundException(applicationId);
        }
    }

    public record Input(String applicationId, String environmentId) {}

    /** {@code subject} is null when the stored request cannot be read. */
    public record Output(ClientCertificateRequest clientCertificateRequest, String subject) {}
}
