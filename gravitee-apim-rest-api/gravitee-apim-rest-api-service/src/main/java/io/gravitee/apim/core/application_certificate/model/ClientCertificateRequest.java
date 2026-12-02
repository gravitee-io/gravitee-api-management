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
package io.gravitee.apim.core.application_certificate.model;

import io.gravitee.common.utils.TimeProvider;
import io.gravitee.rest.api.service.common.UuidString;
import java.util.Date;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.ToString;

/**
 * A certificate signing request (CSR) submitted on an application, kept apart from its client certificates until the
 * signing service posts the certificate. An application has at most one.
 */
@Getter
@EqualsAndHashCode
@ToString
public final class ClientCertificateRequest {

    private final String id;
    private final String applicationId;
    private final String environmentId;
    private final CertificateSigningRequest csr;
    private ClientCertificateRequestStatus status;
    private final String createdBy;
    private final Date createdAt;
    private Date updatedAt;

    public ClientCertificateRequest(
        String id,
        String applicationId,
        String environmentId,
        CertificateSigningRequest csr,
        ClientCertificateRequestStatus status,
        String createdBy,
        Date createdAt,
        Date updatedAt
    ) {
        this.id = id;
        this.applicationId = applicationId;
        this.environmentId = environmentId;
        this.csr = csr;
        this.status = status;
        this.createdBy = createdBy;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
    }

    /** A new request, waiting for its certificate. */
    public static ClientCertificateRequest submit(
        String applicationId,
        String environmentId,
        CertificateSigningRequest csr,
        String createdBy
    ) {
        return new ClientCertificateRequest(
            UuidString.generateRandom(),
            applicationId,
            environmentId,
            csr,
            ClientCertificateRequestStatus.PENDING,
            createdBy,
            Date.from(TimeProvider.instantNow()),
            null
        );
    }

    /** The signing service posted the certificate for this request. */
    public void markIssued() {
        this.status = ClientCertificateRequestStatus.ISSUED;
        this.updatedAt = Date.from(TimeProvider.instantNow());
    }
}
