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
import io.gravitee.apim.core.application_certificate.crud_service.ClientCertificateCrudService;
import io.gravitee.apim.core.application_certificate.exception.ClientCertificateDownloadNotAllowedException;
import io.gravitee.apim.core.application_certificate.exception.LatestClientCertificateNotFoundException;
import io.gravitee.apim.core.application_certificate.model.ClientCertificate;
import io.gravitee.apim.core.application_certificate.model.ClientCertificateStatus;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.parameters.domain_service.ParameterGuards;
import io.gravitee.common.utils.TimeProvider;
import java.util.Comparator;
import lombok.RequiredArgsConstructor;

/**
 * Returns the application's latest certificate, PEM included, for download from the portal.
 * Latest = the most recently added certificate that is active now; a scheduled certificate is returned only when none is
 * active. Revoked certificates never count.
 * The application must belong to the caller's environment, whose setting allows the download.
 */
@UseCase
@RequiredArgsConstructor
public class GetLatestClientCertificateUseCase {

    private final ParameterGuards parameterGuards;
    private final ApplicationCrudService applicationCrudService;
    private final ClientCertificateCrudService clientCertificateCrudService;

    public Output execute(Input input) {
        parameterGuards.ensureCertificateDownloadEnabled(input.auditInfo(), ClientCertificateDownloadNotAllowedException::new);
        // Throws ApplicationNotFoundException (404) when the application belongs to another environment.
        applicationCrudService.findById(input.applicationId(), input.auditInfo().environmentId());

        var now = TimeProvider.instantNow();
        return clientCertificateCrudService
            .findByApplicationIdAndStatuses(
                input.applicationId(),
                ClientCertificateStatus.ACTIVE,
                ClientCertificateStatus.ACTIVE_WITH_END,
                ClientCertificateStatus.SCHEDULED
            )
            .stream()
            // The stored status is refreshed by a scheduled job, so rank on the status computed against now:
            // an end date already passed means revoked, a start date not reached yet means scheduled.
            .map(certificate ->
                new Ranked(certificate, ClientCertificateStatus.computeStatus(certificate.startsAt(), certificate.endsAt(), now))
            )
            .filter(ranked -> ranked.status() != ClientCertificateStatus.REVOKED)
            .max(
                Comparator.comparing((Ranked ranked) -> ranked.status() != ClientCertificateStatus.SCHEDULED).thenComparing(
                    ranked -> ranked.certificate().createdAt(),
                    Comparator.nullsFirst(Comparator.naturalOrder())
                )
            )
            .map(Ranked::certificate)
            .map(Output::new)
            .orElseThrow(() -> new LatestClientCertificateNotFoundException(input.applicationId()));
    }

    private record Ranked(ClientCertificate certificate, ClientCertificateStatus status) {}

    public record Input(String applicationId, AuditInfo auditInfo) {}

    public record Output(ClientCertificate clientCertificate) {}
}
