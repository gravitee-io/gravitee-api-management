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
package io.gravitee.apim.core.application_certificate.exception;

import io.gravitee.apim.core.exception.ValidationDomainException;
import java.util.Map;

public class InvalidCertificateSigningRequestException extends ValidationDomainException {

    public static final String INVALID = "clientCertificateRequest.invalid";
    public static final String TOO_LONG = "clientCertificateRequest.tooLong";

    private InvalidCertificateSigningRequestException(String message, Map<String, String> parameters, String technicalCode) {
        super(message, parameters, technicalCode);
    }

    public static InvalidCertificateSigningRequestException notAValidRequest() {
        return new InvalidCertificateSigningRequestException(
            "The content is not a valid certificate signing request (PKCS#10, PEM or base64-encoded DER).",
            Map.of(),
            INVALID
        );
    }

    public static InvalidCertificateSigningRequestException tooLong(int maxLength) {
        return new InvalidCertificateSigningRequestException(
            "The certificate signing request is longer than the " + maxLength + " characters allowed.",
            Map.of("maxLength", String.valueOf(maxLength)),
            TOO_LONG
        );
    }
}
