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
import io.gravitee.apim.core.application_certificate.crud_service.ClientCertificateCrudService;
import io.gravitee.apim.core.application_certificate.exception.ClientCertificateDownloadNotAllowedException;
import io.gravitee.apim.core.application_certificate.exception.LatestClientCertificateNotFoundException;
import io.gravitee.apim.core.application_certificate.model.ClientCertificate;
import io.gravitee.apim.core.application_certificate.model.ClientCertificateStatus;
import io.gravitee.apim.core.parameters.model.ParameterContext;
import io.gravitee.apim.core.parameters.query_service.ParametersQueryService;
import io.gravitee.common.utils.TimeProvider;
import io.gravitee.rest.api.model.parameters.Key;
import io.gravitee.rest.api.model.parameters.ParameterReferenceType;
import java.util.Comparator;
import lombok.RequiredArgsConstructor;

/**
 * Returns the application's latest certificate, PEM included, for download from the portal.
 * Latest = the most recently added certificate that is not revoked (scheduled certificates count).
 */
@UseCase
@RequiredArgsConstructor
public class GetLatestClientCertificateUseCase {

    private final ParametersQueryService parametersQueryService;
    private final ClientCertificateCrudService clientCertificateCrudService;

    public Output execute(Input input) {
        if (!isCertificateDownloadEnabled(input)) {
            throw new ClientCertificateDownloadNotAllowedException();
        }

        var now = TimeProvider.instantNow();
        return clientCertificateCrudService
            .findByApplicationIdAndStatuses(
                input.applicationId(),
                ClientCertificateStatus.ACTIVE,
                ClientCertificateStatus.ACTIVE_WITH_END,
                ClientCertificateStatus.SCHEDULED
            )
            .stream()
            // The stored status is refreshed by a scheduled job: an end date already passed means revoked.
            .filter(
                certificate ->
                    ClientCertificateStatus.computeStatus(certificate.startsAt(), certificate.endsAt(), now) !=
                    ClientCertificateStatus.REVOKED
            )
            .max(Comparator.comparing(ClientCertificate::createdAt, Comparator.nullsFirst(Comparator.naturalOrder())))
            .map(Output::new)
            .orElseThrow(() -> new LatestClientCertificateNotFoundException(input.applicationId()));
    }

    private boolean isCertificateDownloadEnabled(Input input) {
        return parametersQueryService.findAsBoolean(
            Key.PORTAL_NEXT_CERTIFICATE_DOWNLOAD_ENABLED,
            new ParameterContext(input.environmentId(), input.organizationId(), ParameterReferenceType.ENVIRONMENT)
        );
    }

    public record Input(String applicationId, String environmentId, String organizationId) {}

    public record Output(ClientCertificate clientCertificate) {}
}
