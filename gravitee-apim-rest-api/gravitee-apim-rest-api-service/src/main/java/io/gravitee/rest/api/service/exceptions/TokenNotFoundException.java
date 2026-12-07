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

import static java.util.Collections.singletonMap;

import java.util.Map;

public class TokenNotFoundException extends AbstractNotFoundException {

    private final String tokenId;

    public TokenNotFoundException(String tokenId) {
        this.tokenId = tokenId;
    }

    private TokenNotFoundException() {
        this.tokenId = null;
    }

    /**
     * No token matches a value a client presented. The value itself is never carried: this message reaches the logs,
     * and it is not an identifier anyway.
     */
    public static TokenNotFoundException forPresentedValue() {
        return new TokenNotFoundException();
    }

    @Override
    public String getMessage() {
        return tokenId == null ? "Token cannot be found." : "Token [" + tokenId + "] cannot be found.";
    }

    @Override
    public String getTechnicalCode() {
        return "tokenId.notFound";
    }

    @Override
    public Map<String, String> getParameters() {
        return tokenId == null ? Map.of() : singletonMap("tokenId", tokenId);
    }
}
