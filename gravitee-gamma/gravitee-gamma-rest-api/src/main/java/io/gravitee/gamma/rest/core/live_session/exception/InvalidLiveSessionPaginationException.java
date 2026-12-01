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

public class InvalidLiveSessionPaginationException extends ValidationDomainException {

    private InvalidLiveSessionPaginationException(String message) {
        super(message);
    }

    public static InvalidLiveSessionPaginationException page() {
        return new InvalidLiveSessionPaginationException("'page' must be at least 1.");
    }

    public static InvalidLiveSessionPaginationException perPage(int max) {
        return new InvalidLiveSessionPaginationException("'perPage' must be between 1 and " + max + ".");
    }

    public static InvalidLiveSessionPaginationException outOfRange() {
        return new InvalidLiveSessionPaginationException(
            "The page is out of range: (page - 1) * perPage must not exceed " + Integer.MAX_VALUE + "."
        );
    }
}
