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

import java.util.Date;
import lombok.Builder;

/**
 * A certificate signing request (CSR) submitted on an application, kept apart from its client certificates until the
 * signing service posts the certificate. An application has at most one.
 *
 * @param csr the PEM-encoded PKCS#10 request, as submitted
 */
@Builder(toBuilder = true)
public record ClientCertificateRequest(
    String id,
    String applicationId,
    String environmentId,
    String csr,
    ClientCertificateRequestStatus status,
    String createdBy,
    Date createdAt,
    Date updatedAt
) {}
