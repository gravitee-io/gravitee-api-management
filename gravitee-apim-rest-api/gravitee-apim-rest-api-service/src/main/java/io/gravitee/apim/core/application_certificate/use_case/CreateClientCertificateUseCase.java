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
import io.gravitee.apim.core.application_certificate.domain_service.ClientCertificateDomainService;
import io.gravitee.apim.core.application_certificate.domain_service.ClientCertificateValidationDomainService;
import io.gravitee.apim.core.application_certificate.exception.ClientCertificateNotAllowedException;
import io.gravitee.apim.core.application_certificate.model.ClientCertificate;
import io.gravitee.apim.core.application_certificate.model.ClientCertificateRequestStatus;
import io.gravitee.rest.api.service.common.GraviteeContext;
import io.gravitee.rest.api.service.exceptions.ApplicationNotFoundException;
import java.util.Date;
import java.util.Objects;
import lombok.RequiredArgsConstructor;

@UseCase
@RequiredArgsConstructor
public class CreateClientCertificateUseCase {

    private static final String ARCHIVED = "ARCHIVED";

    private final ClientCertificateDomainService clientCertificateDomainService;
    private final ClientCertificateValidationDomainService clientCertificateValidationDomainService;
    private final ClientCertificateRequestCrudService clientCertificateRequestCrudService;
    private final ApplicationCrudService applicationCrudService;

    public Output execute(Input input) {
        String environmentId = GraviteeContext.getCurrentEnvironment();
        ensureApplicationInEnvironment(input.applicationId(), environmentId);
        var certInfo = clientCertificateValidationDomainService.validateForCreation(input.toCreate(), environmentId);

        ClientCertificate enriched = new ClientCertificate(
            null,
            null,
            null,
            input.toCreate().name(),
            input.toCreate().startsAt(),
            input.toCreate().endsAt(),
            null,
            null,
            input.toCreate().certificate(),
            certInfo.certificateExpiration(),
            certInfo.subject(),
            certInfo.issuer(),
            certInfo.fingerprint(),
            null,
            null
        );

        var certificate = clientCertificateDomainService.create(input.applicationId(), enriched, input.currentCertificateEndsAt());
        markPendingRequestIssued(input.applicationId());
        return new Output(certificate);
    }

    /**
     * A caller holding the environment's CLIENT_CERTIFICATE permission is not a member of the application, so the
     * permission check does not tie the application to the environment: this does. Archiving deletes an application's
     * certificates, so none is added afterwards.
     */
    private void ensureApplicationInEnvironment(String applicationId, String environmentId) {
        var application = applicationCrudService.findById(applicationId, environmentId);
        if (!Objects.equals(environmentId, application.getEnvironmentId())) {
            throw new ApplicationNotFoundException(applicationId);
        }
        if (ARCHIVED.equals(application.getStatus())) {
            throw ClientCertificateNotAllowedException.archived(applicationId);
        }
    }

    /** A certificate posted on the application answers its pending signing request, if it has one. */
    private void markPendingRequestIssued(String applicationId) {
        clientCertificateRequestCrudService
            .findByApplicationId(applicationId)
            .filter(request -> request.getStatus() == ClientCertificateRequestStatus.PENDING)
            .ifPresent(request -> {
                request.markIssued();
                clientCertificateRequestCrudService.update(request);
            });
    }

    /**
     * @param currentCertificateEndsAt the end date of the application's current certificate (the grace period), or
     *                                 null to leave it unchanged
     */
    public record Input(String applicationId, ClientCertificate toCreate, Date currentCertificateEndsAt) {
        public Input(String applicationId, ClientCertificate toCreate) {
            this(applicationId, toCreate, null);
        }
    }

    public record Output(ClientCertificate clientCertificate) {}
}
