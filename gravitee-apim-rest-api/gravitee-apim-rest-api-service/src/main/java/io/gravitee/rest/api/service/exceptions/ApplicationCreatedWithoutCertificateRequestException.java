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
package io.gravitee.rest.api.service.exceptions;

import io.gravitee.common.http.HttpStatusCode;
import java.util.Map;

/**
 * The application was created, its certificate signing request could not be stored, and archiving the application
 * failed too: the application is still active, without its request. The caller must not create it again.
 */
public class ApplicationCreatedWithoutCertificateRequestException extends AbstractManagementException {

    private final String applicationId;

    public ApplicationCreatedWithoutCertificateRequestException(String applicationId, Throwable cause) {
        super(cause);
        this.applicationId = applicationId;
    }

    @Override
    public int getHttpStatusCode() {
        return HttpStatusCode.INTERNAL_SERVER_ERROR_500;
    }

    @Override
    public String getMessage() {
        return (
            "Application [" +
            applicationId +
            "] was created, but its certificate signing request could not be stored and the application could not be archived."
        );
    }

    @Override
    public String getTechnicalCode() {
        return "application.createdWithoutCertificateRequest";
    }

    @Override
    public Map<String, String> getParameters() {
        return Map.of("applicationId", applicationId);
    }
}
