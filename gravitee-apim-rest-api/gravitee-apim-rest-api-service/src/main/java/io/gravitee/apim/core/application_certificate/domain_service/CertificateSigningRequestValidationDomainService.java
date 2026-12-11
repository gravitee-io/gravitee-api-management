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
package io.gravitee.apim.core.application_certificate.domain_service;

import io.gravitee.apim.core.application_certificate.exception.InvalidCertificateSigningRequestException;
import io.gravitee.apim.core.application_certificate.model.CertificateSigningRequest;

public interface CertificateSigningRequestValidationDomainService {
    /** 16 KB: room for RSA-16384 keys and long lists of subject alternative names. PEM is ASCII, so characters are bytes. */
    int MAX_LENGTH = 16_384;

    /**
     * Checks the format only: one PEM-encoded PKCS#10 request of at most {@link #MAX_LENGTH} characters and nothing else. Its subject, signature, key and
     * algorithms are left to the signing service.
     *
     * @throws InvalidCertificateSigningRequestException when the content is anything else
     */
    void validate(CertificateSigningRequest csr);

    /**
     * The subject of a request that passed {@link #validate(CertificateSigningRequest)}, in RFC 2253 form (e.g.
     * {@code CN=payments.example.test,O=Example,C=CH}), or {@code null} if it cannot be read.
     */
    String subject(CertificateSigningRequest csr);
}
