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
package io.gravitee.repository.management.model;

import java.util.Date;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.ToString;

/**
 * A certificate signing request (CSR) submitted on an application, stored apart from its client certificates. An
 * application has at most one.
 *
 * @author GraviteeSource Team
 */
@Builder(toBuilder = true)
@NoArgsConstructor
@AllArgsConstructor
@Data
public class ClientCertificateRequest {

    private String id;
    private String applicationId;
    private String environmentId;

    /** The PEM-encoded PKCS#10 request, as submitted. Left out of {@code toString} so it stays out of logs. */
    @ToString.Exclude
    private String csr;

    private ClientCertificateRequestStatus status;
    private String createdBy;
    private Date createdAt;
    private Date updatedAt;
}
