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
import io.gravitee.apim.core.application_certificate.crud_service.ClientCertificateCrudService;
import io.gravitee.apim.core.application_certificate.crud_service.ClientCertificateRequestCrudService;
import io.gravitee.apim.core.application_certificate.domain_service.ClientCertificateDomainService;
import io.gravitee.apim.core.application_certificate.domain_service.ClientCertificateValidationDomainService;
import io.gravitee.apim.core.application_certificate.domain_service.MtlsSubscriptionSyncDomainService;
import io.gravitee.apim.core.application_certificate.exception.ClientCertificateNotAllowedException;
import io.gravitee.apim.core.application_certificate.model.ClientCertificate;
import io.gravitee.apim.core.application_certificate.model.ClientCertificateRequestStatus;
import io.gravitee.apim.core.application_certificate.model.ClientCertificateStatus;
import io.gravitee.apim.core.notification.domain_service.TriggerNotificationDomainService;
import io.gravitee.apim.core.notification.model.hook.CertificateUploadedApplicationHookContext;
import io.gravitee.definition.model.Origin;
import io.gravitee.rest.api.service.common.GraviteeContext;
import io.gravitee.rest.api.service.exceptions.ApplicationNotFoundException;
import io.gravitee.rest.api.service.exceptions.ClientCertificateAlreadyUsedException;
import java.util.Date;
import java.util.Objects;
import java.util.Optional;
import lombok.CustomLog;
import lombok.RequiredArgsConstructor;

@UseCase
@CustomLog
@RequiredArgsConstructor
public class CreateClientCertificateUseCase {

    private final ClientCertificateDomainService clientCertificateDomainService;
    private final ClientCertificateValidationDomainService clientCertificateValidationDomainService;
    private final ClientCertificateRequestCrudService clientCertificateRequestCrudService;
    private final ApplicationCrudService applicationCrudService;
    private final ClientCertificateCrudService clientCertificateCrudService;
    private final MtlsSubscriptionSyncDomainService mtlsSubscriptionSyncDomainService;
    private final TriggerNotificationDomainService triggerNotificationDomainService;

    public Output execute(Input input) {
        String environmentId = GraviteeContext.getCurrentEnvironment();
        ensureApplicationAcceptsCertificates(input, environmentId);

        ClientCertificateValidationDomainService.CertificateInfo certInfo;
        try {
            certInfo = clientCertificateValidationDomainService.validateForCreation(input.toCreate(), environmentId);
        } catch (ClientCertificateAlreadyUsedException e) {
            return new Output(resumeInterruptedCreation(input).orElseThrow(() -> e));
        }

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
        notifyCertificateUploaded(certificate);
        return new Output(certificate);
    }

    /**
     * A caller holding the environment's CLIENT_CERTIFICATE permission is not a member of the application, so the
     * permission check does not tie the application to the environment: this does. Archiving deletes an application's
     * certificates, so none is added afterwards.
     */
    private void ensureApplicationAcceptsCertificates(Input input, String environmentId) {
        var applicationId = input.applicationId();
        var application = applicationCrudService.findById(applicationId, environmentId);
        if (!Objects.equals(environmentId, application.getEnvironmentId())) {
            throw new ApplicationNotFoundException(applicationId);
        }
        if (ApplicationStatus.ARCHIVED.name().equals(application.getStatus())) {
            throw ClientCertificateNotAllowedException.archived(applicationId);
        }
        if (input.refuseManagedByKubernetes() && application.getOrigin() == Origin.KUBERNETES) {
            throw ClientCertificateNotAllowedException.managedByKubernetes(applicationId);
        }
    }

    /**
     * The writes of a creation are not in one transaction. When one fails after the certificate is stored, the signing
     * request stays PENDING and the caller posts the same certificate again: the remaining steps are done and the stored
     * certificate is returned. A certificate stored before the request was submitted does not answer it, so it is not
     * resumed.
     */
    private Optional<ClientCertificate> resumeInterruptedCreation(Input input) {
        var applicationId = input.applicationId();
        return clientCertificateRequestCrudService
            .findByApplicationId(applicationId)
            .filter(request -> request.getStatus() == ClientCertificateRequestStatus.PENDING)
            .flatMap(request -> {
                var fingerprint = clientCertificateValidationDomainService.validate(input.toCreate().certificate()).fingerprint();
                return clientCertificateCrudService
                    .findByApplicationIdAndStatuses(
                        applicationId,
                        ClientCertificateStatus.ACTIVE,
                        ClientCertificateStatus.ACTIVE_WITH_END,
                        ClientCertificateStatus.SCHEDULED
                    )
                    .stream()
                    .filter(stored -> fingerprint.equals(stored.fingerprint()))
                    .filter(stored -> !stored.createdAt().before(request.getCreatedAt()))
                    .findFirst();
            })
            .map(stored -> {
                mtlsSubscriptionSyncDomainService.updateActiveMTLSSubscriptions(applicationId);
                markPendingRequestIssued(applicationId);
                notifyCertificateUploaded(stored);
                return stored;
            });
    }

    private void notifyCertificateUploaded(ClientCertificate certificate) {
        try {
            triggerNotificationDomainService.triggerApplicationNotification(
                GraviteeContext.getCurrentOrganization(),
                GraviteeContext.getCurrentEnvironment(),
                new CertificateUploadedApplicationHookContext(certificate.applicationId(), certificate.id())
            );
        } catch (RuntimeException notificationFailure) {
            log.error(
                "Failed to notify certificate upload for [{}] on application [{}]",
                certificate.id(),
                certificate.applicationId(),
                notificationFailure
            );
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
     * @param currentCertificateEndsAt the end date of the application's active certificates (the grace period), or null
     *                                 to leave them unchanged
     * @param refuseManagedByKubernetes whether to refuse an application managed by Kubernetes
     */
    public record Input(
        String applicationId,
        ClientCertificate toCreate,
        Date currentCertificateEndsAt,
        boolean refuseManagedByKubernetes
    ) {
        public Input(String applicationId, ClientCertificate toCreate) {
            this(applicationId, toCreate, null, false);
        }
    }

    public record Output(ClientCertificate clientCertificate) {}
}
