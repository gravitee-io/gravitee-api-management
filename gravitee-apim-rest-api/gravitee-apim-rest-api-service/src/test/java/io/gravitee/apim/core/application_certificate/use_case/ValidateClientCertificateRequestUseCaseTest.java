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

import static fixtures.core.model.CertificateSigningRequestFixtures.aCertificate;
import static fixtures.core.model.CertificateSigningRequestFixtures.aPrivateKey;
import static fixtures.core.model.CertificateSigningRequestFixtures.anRsaCsr;
import static fixtures.core.model.CertificateSigningRequestFixtures.base64Der;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import inmemory.ParametersQueryServiceInMemory;
import io.gravitee.apim.core.application_certificate.exception.ClientCertificateRequestNotAllowedException;
import io.gravitee.apim.core.application_certificate.exception.InvalidCertificateSigningRequestException;
import io.gravitee.apim.core.audit.model.AuditActor;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.parameters.domain_service.ParameterGuards;
import io.gravitee.apim.infra.domain_service.application_certificates.CertificateSigningRequestValidationDomainServiceImpl;
import io.gravitee.repository.management.model.Parameter;
import io.gravitee.repository.management.model.ParameterReferenceType;
import io.gravitee.rest.api.model.parameters.Key;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class ValidateClientCertificateRequestUseCaseTest {

    private static final String ENVIRONMENT_ID = "DEFAULT";
    private static final AuditInfo AUDIT_INFO = AuditInfo.builder()
        .organizationId("DEFAULT")
        .environmentId(ENVIRONMENT_ID)
        .actor(AuditActor.builder().userId("addb3147-47c7-4d84-992d-6cd7d6b7e9f0").build())
        .build();

    private final ParametersQueryServiceInMemory parametersQueryService = new ParametersQueryServiceInMemory();

    private final ValidateClientCertificateRequestUseCase cut = new ValidateClientCertificateRequestUseCase(
        new ParameterGuards(parametersQueryService),
        new CertificateSigningRequestValidationDomainServiceImpl()
    );

    @BeforeEach
    void setUp() {
        enableCsrUpload(true);
    }

    @Nested
    class Accepted {

        @Test
        void should_accept_a_pem_request() {
            assertThatCode(() ->
                cut.execute(new ValidateClientCertificateRequestUseCase.Input(anRsaCsr(), AUDIT_INFO))
            ).doesNotThrowAnyException();
        }

        @Test
        void should_accept_a_der_request() {
            assertThatCode(() ->
                cut.execute(new ValidateClientCertificateRequestUseCase.Input(base64Der(anRsaCsr()), AUDIT_INFO))
            ).doesNotThrowAnyException();
        }
    }

    @Nested
    class Refused {

        @Test
        void should_refuse_a_valid_request_when_csr_upload_is_disabled() {
            enableCsrUpload(false);

            assertThatThrownBy(() -> cut.execute(new ValidateClientCertificateRequestUseCase.Input(anRsaCsr(), AUDIT_INFO)))
                .isInstanceOf(ClientCertificateRequestNotAllowedException.class)
                .hasMessage("Certificate signing requests are not enabled on this environment.");
        }

        @ParameterizedTest(name = "{0}")
        @MethodSource("io.gravitee.apim.core.application_certificate.use_case.ValidateClientCertificateRequestUseCaseTest#notRequests")
        void should_refuse_content_that_is_not_a_request(String caseName, String content) {
            assertThatThrownBy(() -> cut.execute(new ValidateClientCertificateRequestUseCase.Input(content, AUDIT_INFO)))
                .isInstanceOf(InvalidCertificateSigningRequestException.class)
                .hasMessageContaining("not a valid certificate signing request");
        }
    }

    static Stream<Arguments> notRequests() {
        return Stream.of(
            Arguments.of("plain text", "Payments application, please sign"),
            Arguments.of("PEM certificate", aCertificate()),
            Arguments.of("PEM private key", aPrivateKey()),
            Arguments.of("DER certificate", base64Der(aCertificate())),
            Arguments.of("DER private key", base64Der(aPrivateKey())),
            Arguments.of("base64 text", "UGF5bWVudHMgYXBwbGljYXRpb24=")
        );
    }

    private void enableCsrUpload(boolean enabled) {
        parametersQueryService.initWith(
            List.of(
                Parameter.builder()
                    .key(Key.PORTAL_NEXT_CSR_UPLOAD_ENABLED.key())
                    .value(String.valueOf(enabled))
                    .referenceType(ParameterReferenceType.ENVIRONMENT)
                    .referenceId(ENVIRONMENT_ID)
                    .build()
            )
        );
    }
}
