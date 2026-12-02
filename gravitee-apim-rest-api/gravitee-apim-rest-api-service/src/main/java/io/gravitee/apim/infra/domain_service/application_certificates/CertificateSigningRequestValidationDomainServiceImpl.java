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

import io.gravitee.apim.core.application_certificate.domain_service.CertificateSigningRequestValidationDomainService;
import io.gravitee.apim.core.application_certificate.exception.InvalidCertificateSigningRequestException;
import io.gravitee.apim.core.application_certificate.model.CertificateSigningRequest;
import java.io.IOException;
import java.io.StringReader;
import lombok.CustomLog;
import org.bouncycastle.openssl.PEMParser;
import org.bouncycastle.pkcs.PKCS10CertificationRequest;
import org.springframework.stereotype.Service;

@CustomLog
@Service
public class CertificateSigningRequestValidationDomainServiceImpl implements CertificateSigningRequestValidationDomainService {

    private static final String PEM_BEGIN = "-----BEGIN ";
    private static final String PEM_END = "-----";

    @Override
    public void validate(CertificateSigningRequest csr) {
        // The parser skips text around the PEM blocks, so anything outside them is refused here rather than stored.
        var pem = csr.pem();
        if (pem.length() > MAX_LENGTH) {
            throw InvalidCertificateSigningRequestException.tooLong(MAX_LENGTH);
        }
        var trimmed = pem.strip();
        if (!trimmed.startsWith(PEM_BEGIN) || !trimmed.endsWith(PEM_END) || !containsOnlyOneRequest(trimmed)) {
            throw InvalidCertificateSigningRequestException.notAPemRequest();
        }
    }

    /** A private key or a certificate pasted after the request is refused too, so that it is never stored. */
    private static boolean containsOnlyOneRequest(String pem) {
        try (var parser = new PEMParser(new StringReader(pem))) {
            return parser.readObject() instanceof PKCS10CertificationRequest && parser.readObject() == null;
        } catch (IOException | RuntimeException e) {
            log.debug("Refused a certificate signing request that could not be parsed: {}", e.getMessage());
            return false;
        }
    }
}
