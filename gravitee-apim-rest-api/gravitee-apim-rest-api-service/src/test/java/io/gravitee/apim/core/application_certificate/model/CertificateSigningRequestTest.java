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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.gravitee.apim.core.application_certificate.exception.InvalidCertificateSigningRequestException;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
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
            .hasMessage("The content is not a PEM-encoded certificate signing request (PKCS#10).");
    }
}
