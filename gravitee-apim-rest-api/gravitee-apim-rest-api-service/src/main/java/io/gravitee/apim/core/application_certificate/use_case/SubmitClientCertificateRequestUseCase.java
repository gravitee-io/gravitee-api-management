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
import io.gravitee.apim.core.application.model.ApplicationStatus;
import io.gravitee.apim.core.application_certificate.crud_service.ClientCertificateRequestCrudService;
import io.gravitee.apim.core.application_certificate.domain_service.CertificateSigningRequestValidationDomainService;
import io.gravitee.apim.core.application_certificate.exception.ClientCertificateRequestNotAllowedException;
import io.gravitee.apim.core.application_certificate.model.CertificateSigningRequest;
import io.gravitee.apim.core.application_certificate.model.ClientCertificateRequest;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.notification.domain_service.TriggerNotificationDomainService;
import io.gravitee.apim.core.notification.model.hook.CsrUploadedApplicationHookContext;
import io.gravitee.apim.core.parameters.domain_service.ParameterGuards;
import io.gravitee.definition.model.Origin;
import lombok.CustomLog;
import lombok.RequiredArgsConstructor;

@UseCase
@CustomLog
@RequiredArgsConstructor
public class SubmitClientCertificateRequestUseCase {

    private final ParameterGuards parameterGuards;
    private final ApplicationCrudService applicationCrudService;
    private final CertificateSigningRequestValidationDomainService certificateSigningRequestValidationDomainService;
    private final ClientCertificateRequestCrudService clientCertificateRequestCrudService;
    private final TriggerNotificationDomainService triggerNotificationDomainService;

    public Output execute(Input input) {
        var auditInfo = input.auditInfo();
        parameterGuards.ensureCsrUploadEnabled(auditInfo, ClientCertificateRequestNotAllowedException::csrUploadDisabled);
        var application = applicationCrudService.findById(input.applicationId(), auditInfo.environmentId());
        if (application.getOrigin() == Origin.KUBERNETES) {
            throw ClientCertificateRequestNotAllowedException.managedByKubernetes(input.applicationId());
        }
        if (ApplicationStatus.ARCHIVED.name().equals(application.getStatus())) {
            throw ClientCertificateRequestNotAllowedException.archived(input.applicationId());
        }
        var csr = CertificateSigningRequest.fromSubmitted(input.csr());
        certificateSigningRequestValidationDomainService.validate(csr);

        clientCertificateRequestCrudService.deleteByApplicationId(input.applicationId());
        var created = clientCertificateRequestCrudService.create(
            ClientCertificateRequest.submit(input.applicationId(), auditInfo.environmentId(), csr, auditInfo.actor().userId())
        );
        try {
            triggerNotificationDomainService.triggerApplicationNotification(
                auditInfo.organizationId(),
                auditInfo.environmentId(),
                new CsrUploadedApplicationHookContext(created.getApplicationId(), created.getId())
            );
        } catch (RuntimeException notificationFailure) {
            // Creating an application archives it when this use case throws, so a notification failure must not undo the stored request.
            log.error(
                "Failed to notify CSR upload for request [{}] on application [{}]",
                created.getId(),
                created.getApplicationId(),
                notificationFailure
            );
        }
        return new Output(created);
    }

    public record Input(String applicationId, String csr, AuditInfo auditInfo) {}

    public record Output(ClientCertificateRequest clientCertificateRequest) {}
}
