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
package io.gravitee.apim.core.debug.exceptions;

import io.gravitee.apim.core.exception.ValidationDomainException;
import java.util.Map;

public class DebugApiEncryptedPropertyNotStoredException extends ValidationDomainException {

    public DebugApiEncryptedPropertyNotStoredException(String apiId, String propertyKey) {
        super(
            "Encrypted property [" +
                propertyKey +
                "] is not stored on this API [" +
                apiId +
                "]. A debug session only uses the stored value of an encrypted property: save the property before debugging.",
            Map.of("apiId", apiId, "property", propertyKey),
            "debug.property.encryptedNotStored"
        );
    }
}
