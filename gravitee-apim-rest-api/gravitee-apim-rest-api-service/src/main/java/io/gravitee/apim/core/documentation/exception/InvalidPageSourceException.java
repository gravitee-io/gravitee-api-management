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
package io.gravitee.apim.core.documentation.exception;

import io.gravitee.apim.core.exception.ValidationDomainException;

public class InvalidPageSourceException extends ValidationDomainException {

    public InvalidPageSourceException(String message) {
        super(message);
    }

    public InvalidPageSourceException(String message, Throwable cause) {
        super(message, cause);
    }

    public static InvalidPageSourceException unresolvedSensitivePlaceholder(String pageName, String field) {
        return new InvalidPageSourceException(
            "The source configuration field %s of page \"%s\" still holds the masked placeholder: provide its actual value.".formatted(
                field,
                pageName
            )
        );
    }
}
