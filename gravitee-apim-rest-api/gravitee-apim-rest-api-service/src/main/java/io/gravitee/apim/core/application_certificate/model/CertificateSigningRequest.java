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

import io.gravitee.apim.core.application_certificate.exception.InvalidCertificateSigningRequestException;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

/**
 * The PEM text of a certificate signing request. Its PKCS#10 format is checked by
 * {@link io.gravitee.apim.core.application_certificate.domain_service.CertificateSigningRequestValidationDomainService}.
 */
public record CertificateSigningRequest(String pem) {
    private static final String PEM_BEGIN = "-----BEGIN ";
    private static final Base64.Encoder PEM_BODY_ENCODER = Base64.getMimeEncoder(64, "\n".getBytes(StandardCharsets.US_ASCII));

    public CertificateSigningRequest {
        if (pem == null || pem.isBlank()) {
            throw InvalidCertificateSigningRequestException.notAValidRequest();
        }
    }

    /**
     * Reads a request as submitted: PEM text is kept exactly as it is; anything else must be the base64 of a DER
     * request, which is stored as PEM. Both are checked by the validation domain service afterwards.
     */
    public static CertificateSigningRequest fromSubmitted(String submitted) {
        if (submitted == null || submitted.isBlank()) {
            throw InvalidCertificateSigningRequestException.notAValidRequest();
        }
        if (submitted.strip().startsWith(PEM_BEGIN)) {
            return new CertificateSigningRequest(submitted);
        }
        return new CertificateSigningRequest(derToPem(submitted));
    }

    private static String derToPem(String base64Der) {
        byte[] der;
        try {
            der = Base64.getDecoder().decode(base64Der.replaceAll("\\s", ""));
        } catch (IllegalArgumentException e) {
            throw InvalidCertificateSigningRequestException.notAValidRequest();
        }
        if (der.length == 0) {
            throw InvalidCertificateSigningRequestException.notAValidRequest();
        }
        return (PEM_BEGIN + "CERTIFICATE REQUEST-----\n" + PEM_BODY_ENCODER.encodeToString(der) + "\n-----END CERTIFICATE REQUEST-----\n");
    }
}
