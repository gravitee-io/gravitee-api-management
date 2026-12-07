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
 * @author GraviteeSource Team
 */
public class TooManyTokensException extends AbstractManagementException {

    private final int maximum;

    public TooManyTokensException(int maximum) {
        this.maximum = maximum;
    }

    @Override
    public int getHttpStatusCode() {
        return HttpStatusCode.BAD_REQUEST_400;
    }

    /**
     * Says nothing about who the holder is: an organisation admin can create a token for another user, and the holder
     * is that user, not the caller.
     */
    @Override
    public String getMessage() {
        return "The maximum of " + maximum + " personal tokens is already reached. One has to be revoked before another is created.";
    }

    @Override
    public String getTechnicalCode() {
        return "token.tooMany";
    }

    @Override
    public Map<String, String> getParameters() {
        return Map.of("maximum", String.valueOf(maximum));
    }
}
