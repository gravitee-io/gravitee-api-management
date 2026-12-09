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

import static fixtures.core.model.CertificateSigningRequestFixtures.anEcCsr;
import static fixtures.core.model.CertificateSigningRequestFixtures.anRsaCsr;
import static fixtures.core.model.CertificateSigningRequestFixtures.base64Der;
import static fixtures.core.model.CertificateSigningRequestFixtures.der;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.gravitee.apim.core.application_certificate.exception.InvalidCertificateSigningRequestException;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class CertificateSigningRequestTest {

    @Test
    void should_keep_the_pem_text_as_submitted() {
        var pem = "\n-----BEGIN CERTIFICATE REQUEST-----\r\nMIIB\r\n-----END CERTIFICATE REQUEST-----\r\n";

        assertThat(new CertificateSigningRequest(pem).pem()).isEqualTo(pem);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = { "", "  \n " })
    void should_refuse_a_missing_or_blank_pem(String pem) {
        assertThatThrownBy(() -> new CertificateSigningRequest(pem))
            .isInstanceOf(InvalidCertificateSigningRequestException.class)
            .hasMessage("The content is not a valid certificate signing request (PKCS#10, PEM or base64-encoded DER).");
    }

    @Nested
    class FromSubmitted {

        @Test
        void should_keep_a_pem_request_as_submitted() {
            var pem = "  \n" + anRsaCsr();

            assertThat(CertificateSigningRequest.fromSubmitted(pem).pem()).isEqualTo(pem);
        }

        @Test
        void should_store_a_der_request_as_pem() {
            var pem = anRsaCsr();

            var csr = CertificateSigningRequest.fromSubmitted(base64Der(pem));

            assertThat(csr.pem()).isEqualTo(pem.replace("\r\n", "\n"));
            assertThat(csr.pem().lines()).allSatisfy(line -> assertThat(line).hasSizeLessThanOrEqualTo(64));
        }

        @Test
        void should_read_base64_split_over_several_lines() {
            var pem = anEcCsr();
            var wrapped = Base64.getMimeEncoder(40, "\r\n".getBytes(StandardCharsets.US_ASCII)).encodeToString(der(pem));

            assertThat(CertificateSigningRequest.fromSubmitted(wrapped).pem()).isEqualTo(pem.replace("\r\n", "\n"));
        }

        @ParameterizedTest
        @NullSource
        @ValueSource(strings = { "", "  \n ", "not base64 at all!", "Zm9v=bar", "====" })
        void should_refuse_content_that_is_neither_pem_nor_base64(String submitted) {
            assertThatThrownBy(() -> CertificateSigningRequest.fromSubmitted(submitted))
                .isInstanceOf(InvalidCertificateSigningRequestException.class)
                .hasMessageContaining("not a valid certificate signing request");
        }
    }
}
