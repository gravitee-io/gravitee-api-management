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
import java.util.Set;
import lombok.CustomLog;
import org.bouncycastle.pkcs.PKCS10CertificationRequest;
import org.bouncycastle.util.io.pem.PemObject;
import org.bouncycastle.util.io.pem.PemReader;
import org.springframework.stereotype.Service;

@CustomLog
@Service
public class CertificateSigningRequestValidationDomainServiceImpl implements CertificateSigningRequestValidationDomainService {

    private static final String PEM_BEGIN = "-----BEGIN ";
    private static final Set<String> REQUEST_TYPES = Set.of("CERTIFICATE REQUEST", "NEW CERTIFICATE REQUEST");

    @Override
    public void validate(CertificateSigningRequest csr) {
        var pem = csr.pem();
        if (pem.length() > MAX_LENGTH) {
            throw InvalidCertificateSigningRequestException.tooLong(MAX_LENGTH);
        }
        if (!isOnlyOneRequest(pem.strip())) {
            throw InvalidCertificateSigningRequestException.notAPemRequest();
        }
    }

    /**
     * The PEM reader skips any text outside its blocks, so the request must also start and end the content: nothing
     * else, such as a private key or a note, is ever stored with it.
     */
    private static boolean isOnlyOneRequest(String pem) {
        if (!pem.startsWith(PEM_BEGIN)) {
            return false;
        }
        try (var reader = new PemReader(new StringReader(pem))) {
            var request = reader.readPemObject();
            return (
                isHeaderlessRequest(request) &&
                endsWithItsOwnEndLine(pem, request.getType()) &&
                reader.readPemObject() == null &&
                isPkcs10(request.getContent())
            );
        } catch (IOException | RuntimeException e) {
            log.debug("Refused a certificate signing request that could not be parsed: {}", e.getMessage());
            return false;
        }
    }

    private static boolean isHeaderlessRequest(PemObject pemObject) {
        return pemObject != null && REQUEST_TYPES.contains(pemObject.getType()) && pemObject.getHeaders().isEmpty();
    }

    /** The constructor parses the DER content and throws when it is not a PKCS#10 request. */
    private static boolean isPkcs10(byte[] content) throws IOException {
        new PKCS10CertificationRequest(content);
        return true;
    }

    private static boolean endsWithItsOwnEndLine(String pem, String type) {
        var endLine = "-----END " + type + "-----";
        return pem.indexOf(endLine) == pem.length() - endLine.length();
    }
}
