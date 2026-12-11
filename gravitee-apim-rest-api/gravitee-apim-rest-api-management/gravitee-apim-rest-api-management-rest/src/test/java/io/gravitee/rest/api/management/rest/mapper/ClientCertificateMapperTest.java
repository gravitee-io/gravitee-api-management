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
package io.gravitee.rest.api.management.rest.mapper;

import static org.assertj.core.api.Assertions.assertThat;

import io.gravitee.apim.core.application_certificate.model.CertificateSigningRequest;
import io.gravitee.apim.core.application_certificate.model.ClientCertificateRequest;
import io.gravitee.apim.core.application_certificate.model.ClientCertificateRequestStatus;
import java.util.Date;
import org.junit.jupiter.api.Test;

class ClientCertificateMapperTest {

    private static final String CSR = "-----BEGIN CERTIFICATE REQUEST-----\nMIIB\n-----END CERTIFICATE REQUEST-----\n";
    private static final Date CREATED_AT = new Date(1765198660000L);

    @Test
    void should_return_null_when_the_request_is_absent() {
        assertThat(ClientCertificateMapper.INSTANCE.toRequestDto(null, "CN=payments.example.test")).isNull();
    }

    @Test
    void should_leave_the_csr_empty_when_the_stored_request_has_none() {
        var stored = new ClientCertificateRequest(
            "request-1",
            "app",
            "DEFAULT",
            null,
            ClientCertificateRequestStatus.PENDING,
            "user",
            CREATED_AT,
            null
        );

        var dto = ClientCertificateMapper.INSTANCE.toRequestDto(stored, "CN=payments.example.test");

        assertThat(dto.id()).isEqualTo("request-1");
        assertThat(dto.csr()).isNull();
        assertThat(dto.subject()).isEqualTo("CN=payments.example.test");
        assertThat(dto.status().name()).isEqualTo("PENDING");
        assertThat(dto.createdAt()).isEqualTo(CREATED_AT);
    }

    @Test
    void should_leave_the_status_empty_when_the_stored_request_has_none() {
        var stored = new ClientCertificateRequest(
            "request-1",
            "app",
            "DEFAULT",
            new CertificateSigningRequest(CSR),
            null,
            "user",
            CREATED_AT,
            null
        );

        var dto = ClientCertificateMapper.INSTANCE.toRequestDto(stored, null);

        assertThat(dto.csr()).isEqualTo(CSR);
        assertThat(dto.subject()).isNull();
        assertThat(dto.status()).isNull();
    }
}
