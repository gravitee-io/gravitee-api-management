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
package io.gravitee.gamma.rest.core.live_session.exception;

import io.gravitee.apim.core.exception.ValidationDomainException;

public class ApiCannotRunLiveSessionException extends ValidationDomainException {

    private ApiCannotRunLiveSessionException(String apiId, String reason) {
        super("API '" + apiId + "' cannot run a live session: " + reason);
    }

    public static ApiCannotRunLiveSessionException notV4(String apiId) {
        return new ApiCannotRunLiveSessionException(apiId, "it is not a V4 API.");
    }

    public static ApiCannotRunLiveSessionException notAnHttpProxy(String apiId) {
        return new ApiCannotRunLiveSessionException(apiId, "it is not an HTTP proxy API.");
    }

    public static ApiCannotRunLiveSessionException notStarted(String apiId) {
        return new ApiCannotRunLiveSessionException(apiId, "it is not started.");
    }

    public static ApiCannotRunLiveSessionException notDeployed(String apiId) {
        return new ApiCannotRunLiveSessionException(apiId, "it is not deployed.");
    }
}
