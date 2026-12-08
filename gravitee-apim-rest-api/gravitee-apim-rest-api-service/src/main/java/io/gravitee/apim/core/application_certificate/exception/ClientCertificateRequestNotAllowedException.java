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

import io.gravitee.apim.core.exception.NotAllowedDomainException;

public class ClientCertificateRequestNotAllowedException extends NotAllowedDomainException {

    private ClientCertificateRequestNotAllowedException(String message) {
        super(message);
    }

    public static ClientCertificateRequestNotAllowedException csrUploadDisabled() {
        return new ClientCertificateRequestNotAllowedException("Certificate signing requests are not enabled on this environment.");
    }

    public static ClientCertificateRequestNotAllowedException managedByKubernetes(String applicationId) {
        return new ClientCertificateRequestNotAllowedException(
            "Application " + applicationId + " is managed by Kubernetes: a certificate signing request cannot be submitted on it."
        );
    }

    public static ClientCertificateRequestNotAllowedException archived(String applicationId) {
        return new ClientCertificateRequestNotAllowedException(
            "Application " + applicationId + " is archived: a certificate signing request cannot be submitted on it."
        );
    }
}
