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
package io.gravitee.apim.core.theme.exception;

import io.gravitee.apim.core.exception.ValidationDomainException;
import lombok.Getter;

@Getter
public class ThemeImageInvalidException extends ValidationDomainException {

    private final String reason;

    public ThemeImageInvalidException(String field, String reason) {
        super("Invalid theme image in " + field + ": " + reason);
        this.reason = reason;
    }

    public ThemeImageInvalidException(String field, String reason, Throwable cause) {
        super("Invalid theme image in " + field + ": " + reason, cause);
        this.reason = reason;
    }
}
