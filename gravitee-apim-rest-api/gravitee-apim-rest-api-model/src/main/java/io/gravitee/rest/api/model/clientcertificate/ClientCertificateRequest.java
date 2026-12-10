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
package io.gravitee.rest.api.model.clientcertificate;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.Date;

/**
 * DTO representing the certificate signing request (CSR) of an application.
 */
@Schema(name = "ClientCertificateRequest", description = "Certificate signing request (CSR) of an application, in PEM format")
public record ClientCertificateRequest(
    @Schema(description = "Generated UUID") String id,
    @Schema(description = "Application owning that request.") String applicationId,
    @Schema(description = "The PKCS#10 certificate signing request in PEM format. A request submitted in DER is returned converted to PEM.")
    String csr,
    @Schema(
        description = "PENDING until a certificate is posted on the application, then ISSUED. A new submission replaces the request and is PENDING again."
    )
    ClientCertificateRequestStatus status,
    @Schema(description = "Subject of the request (RFC 2253), e.g. CN=payments.example.test,O=Example,C=CH. Absent when it cannot be read.")
    String subject,
    @Schema(description = "When the request was submitted") Date createdAt,
    @Schema(description = "When the request was last updated") Date updatedAt
) {}
