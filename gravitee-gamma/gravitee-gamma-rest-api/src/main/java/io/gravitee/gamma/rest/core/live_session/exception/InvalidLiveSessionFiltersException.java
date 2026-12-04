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
import java.util.List;

public class InvalidLiveSessionFiltersException extends ValidationDomainException {

    private InvalidLiveSessionFiltersException(String message) {
        super(message);
    }

    public static InvalidLiveSessionFiltersException unknownMethod(List<String> methods) {
        return new InvalidLiveSessionFiltersException(
            "A method of the filters of a live session must be one of " + String.join(", ", methods) + "."
        );
    }

    public static InvalidLiveSessionFiltersException blankPath() {
        return new InvalidLiveSessionFiltersException("A path of the filters of a live session must not be blank.");
    }

    public static InvalidLiveSessionFiltersException pathWithSurrogate() {
        return new InvalidLiveSessionFiltersException(
            "A path of the filters of a live session must not contain a character outside the Basic Multilingual Plane, such as an emoji, nor half of a surrogate pair."
        );
    }

    // such a path never matches a URL, where the character travels percent-encoded; it would be stored invisible and
    // could fake a log line on the gateways
    public static InvalidLiveSessionFiltersException pathWithControlCharacter() {
        return new InvalidLiveSessionFiltersException("A path of the filters of a live session must not contain control characters.");
    }

    public static InvalidLiveSessionFiltersException pathTooLong(int maxLength) {
        return new InvalidLiveSessionFiltersException(
            "A path of the filters of a live session must not exceed " + maxLength + " characters."
        );
    }

    public static InvalidLiveSessionFiltersException tooManyPaths(int maxPaths) {
        return new InvalidLiveSessionFiltersException("The filters of a live session must not hold more than " + maxPaths + " paths.");
    }

    public static InvalidLiveSessionFiltersException statusOutOfRange(int minStatus, int maxStatus) {
        return new InvalidLiveSessionFiltersException(
            "A status of the filters of a live session must be between " + minStatus + " and " + maxStatus + "."
        );
    }
}
