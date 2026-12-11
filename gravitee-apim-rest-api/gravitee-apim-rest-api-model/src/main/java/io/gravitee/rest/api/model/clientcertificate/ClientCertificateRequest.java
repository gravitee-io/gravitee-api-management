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

@Schema(name = "ClientCertificateRequest", description = "The certificate signing request stored on an application")
public record ClientCertificateRequest(
    @Schema(description = "Id of the stored request") String id,
    @Schema(
        description = "PEM-encoded PKCS#10 certificate signing request, as submitted. A request submitted as base64 DER is stored as PEM."
    )
    String csr,
    @Schema(
        description = "Subject of the request in RFC 2253 form, for example `CN=payments.example.test,O=Example,C=CH`. Null when it cannot be read."
    )
    String subject,
    @Schema(description = "PENDING until the signing service posts the certificate, then ISSUED.") ClientCertificateRequestStatus status,
    @Schema(description = "When the request was stored") Date createdAt
) {}
