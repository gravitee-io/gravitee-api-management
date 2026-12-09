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
package io.gravitee.apim.infra.domain_service.application_certificates;

import static fixtures.core.model.CertificateSigningRequestFixtures.aCertificate;
import static fixtures.core.model.CertificateSigningRequestFixtures.aCsrLongerThan16384Characters;
import static fixtures.core.model.CertificateSigningRequestFixtures.aCsrLongerThan4000Characters;
import static fixtures.core.model.CertificateSigningRequestFixtures.aPrivateKey;
import static fixtures.core.model.CertificateSigningRequestFixtures.aPublicKey;
import static fixtures.core.model.CertificateSigningRequestFixtures.anEcCsr;
import static fixtures.core.model.CertificateSigningRequestFixtures.anRsaCsr;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.gravitee.apim.core.application_certificate.exception.InvalidCertificateSigningRequestException;
import io.gravitee.apim.core.application_certificate.model.CertificateSigningRequest;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class CertificateSigningRequestValidationDomainServiceImplTest {

    private final CertificateSigningRequestValidationDomainServiceImpl cut = new CertificateSigningRequestValidationDomainServiceImpl();

    @Nested
    class Accepted {

        @ParameterizedTest(name = "{0}")
        @MethodSource("csrs")
        void should_accept_a_pem_pkcs10_request(String caseName, String csr) {
            assertThatCode(() -> cut.validate(new CertificateSigningRequest(csr))).doesNotThrowAnyException();
        }

        static Stream<Arguments> csrs() {
            return Stream.of(
                Arguments.of("RSA-2048", anRsaCsr()),
                Arguments.of("RSA-4096", anRsaCsr(4096)),
                Arguments.of("EC P-256", anEcCsr()),
                Arguments.of("longer than 4000 characters", aCsrLongerThan4000Characters()),
                Arguments.of("surrounded by blank lines", "\n\n" + anRsaCsr() + "\n\n"),
                Arguments.of("with Windows line endings", anRsaCsr().replace("\n", "\r\n")),
                Arguments.of(
                    "with the legacy NEW CERTIFICATE REQUEST label",
                    anRsaCsr().replace("CERTIFICATE REQUEST-----", "NEW CERTIFICATE REQUEST-----")
                )
            );
        }
    }

    @Nested
    class AtTheLengthLimit {

        @Test
        void should_accept_a_request_of_exactly_16384_characters() {
            var csr = anRsaCsr();
            var atTheLimit = csr + "\n".repeat(16_384 - csr.length());
            assertThat(atTheLimit).hasSize(16_384);

            assertThatCode(() -> cut.validate(new CertificateSigningRequest(atTheLimit))).doesNotThrowAnyException();
        }

        @Test
        void should_refuse_a_request_of_16385_characters() {
            var csr = anRsaCsr();
            var overTheLimit = csr + "\n".repeat(16_385 - csr.length());

            assertThatThrownBy(() -> cut.validate(new CertificateSigningRequest(overTheLimit)))
                .isInstanceOf(InvalidCertificateSigningRequestException.class)
                .hasMessage("The certificate signing request is longer than the 16384 characters allowed.");
        }
    }

    @Nested
    class Refused {

        @ParameterizedTest(name = "{0}")
        @MethodSource("notCsrs")
        void should_refuse_anything_else(String caseName, String content) {
            assertThatThrownBy(() -> cut.validate(new CertificateSigningRequest(content))).isInstanceOf(
                InvalidCertificateSigningRequestException.class
            );
        }

        static Stream<Arguments> notCsrs() {
            var csr = anRsaCsr();
            return Stream.of(
                Arguments.of("a certificate", aCertificate()),
                Arguments.of("a private key", aPrivateKey()),
                Arguments.of("a public key", aPublicKey()),
                Arguments.of("random text", "Please sign my application, thanks!"),
                Arguments.of("a CSR followed by its private key", csr + aPrivateKey()),
                Arguments.of("a CSR followed by a certificate", csr + aCertificate()),
                Arguments.of("text before the CSR", "my request:\n" + csr),
                Arguments.of("text after the CSR", csr + "thanks"),
                Arguments.of("text and dashes after the CSR", csr + "note\n-----"),
                Arguments.of("text before the END marker on its line", csr.replace("\n-----END", "\nnote-----END")),
                Arguments.of("text after the BEGIN marker on its line", csr.replaceFirst("REQUEST-----\n", "REQUEST-----note\n")),
                Arguments.of("text after the CSR followed by its END line again", csr + "note\n-----END CERTIFICATE REQUEST-----"),
                Arguments.of("a CSR with PEM headers", csr.replaceFirst("-----\n", "-----\nProc-Type: 4,ENCRYPTED\nNote: hello\n\n")),
                Arguments.of("a CSR without its END line", csr.substring(0, csr.indexOf("-----END"))),
                Arguments.of("a CSR whose body is not base64", csr.replaceFirst("\n[A-Za-z0-9+/]{10}", "\n%%%%%%%%%%")),
                Arguments.of("a CSR cut in the middle", truncatedBody(csr)),
                Arguments.of("a certificate relabelled as a CSR", aCertificate().replace("CERTIFICATE-----", "CERTIFICATE REQUEST-----"))
            );
        }

        @Test
        void should_refuse_a_valid_request_longer_than_16384_characters() {
            var csr = aCsrLongerThan16384Characters();
            assertThat(csr.length()).isGreaterThan(16_384);

            assertThatThrownBy(() -> cut.validate(new CertificateSigningRequest(csr)))
                .isInstanceOf(InvalidCertificateSigningRequestException.class)
                .hasMessage("The certificate signing request is longer than the 16384 characters allowed.");
        }

        private static String truncatedBody(String csr) {
            var lines = csr.strip().split("\n");
            return lines[0] + "\n" + lines[1] + "\n" + lines[lines.length - 1] + "\n";
        }
    }

    @Nested
    class Subject {

        @Test
        void should_read_the_subject_of_a_request() {
            assertThat(cut.subject(new CertificateSigningRequest(anRsaCsr()))).isEqualTo("CN=payments.example.test,O=Example,C=CH");
        }

        @Test
        void should_read_the_subject_of_an_ec_request() {
            assertThat(cut.subject(new CertificateSigningRequest(anEcCsr()))).isEqualTo("CN=payments.example.test,O=Example,C=CH");
        }

        @Test
        void should_return_null_when_the_content_is_not_a_request() {
            assertThat(cut.subject(new CertificateSigningRequest(aCertificate()))).isNull();
        }

        @Test
        void should_return_null_for_a_request_stored_under_another_pem_type() {
            var requestLabelledAsCertificate = anRsaCsr().replace("CERTIFICATE REQUEST-----", "CERTIFICATE-----");

            assertThat(cut.subject(new CertificateSigningRequest(requestLabelledAsCertificate))).isNull();
        }
    }
}
