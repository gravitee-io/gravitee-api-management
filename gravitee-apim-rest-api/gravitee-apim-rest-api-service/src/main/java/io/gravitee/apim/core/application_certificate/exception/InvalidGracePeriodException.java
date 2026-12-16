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

/** The end date asked for the current certificate cannot leave both certificates valid together. */
public class InvalidGracePeriodException extends ValidationDomainException {

    private InvalidGracePeriodException(String message, String applicationId) {
        super(message, Map.of("applicationId", applicationId));
    }

    public static InvalidGracePeriodException inThePast(String applicationId) {
        return new InvalidGracePeriodException("The end date of the current certificate must not be in the past.", applicationId);
    }

    public static InvalidGracePeriodException beforeTheNewCertificateStarts(String applicationId) {
        return new InvalidGracePeriodException(
            "The end date of the current certificate must not be before the new certificate starts.",
            applicationId
        );
    }

    public static InvalidGracePeriodException afterTheCurrentCertificateExpires(String applicationId) {
        return new InvalidGracePeriodException(
            "The end date of the current certificate must not be after the current certificate expires.",
            applicationId
        );
    }
}
