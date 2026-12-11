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

/** The messages name the parameter, not its value: the format tells what to send. */
public class InvalidLiveSessionCallPositionException extends ValidationDomainException {

    private InvalidLiveSessionCallPositionException(String message) {
        super(message);
    }

    private InvalidLiveSessionCallPositionException(String message, Throwable cause) {
        super(message, cause);
    }

    public static InvalidLiveSessionCallPositionException unreadable(String parameter) {
        return new InvalidLiveSessionCallPositionException(unreadableMessage(parameter));
    }

    public static InvalidLiveSessionCallPositionException unreadable(String parameter, Throwable cause) {
        return new InvalidLiveSessionCallPositionException(unreadableMessage(parameter), cause);
    }

    public static InvalidLiveSessionCallPositionException outsideTheSession(String parameter) {
        return new InvalidLiveSessionCallPositionException("'" + parameter + "' has a start time outside the live session.");
    }

    public static InvalidLiveSessionCallPositionException fromAndBefore() {
        return new InvalidLiveSessionCallPositionException("'from' and 'before' cannot be used together.");
    }

    private static String unreadableMessage(String parameter) {
        return "'" + parameter + "' is not the position of a call: <startedAt>_<id>, such as 2026-12-10T10:02:03.417Z_f57242c2a1da3ae1.";
    }
}
