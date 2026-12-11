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
package io.gravitee.rest.api.security.authentication;

import io.gravitee.apim.core.user.exception.UserLimitReachedException;
import lombok.Getter;
import org.springframework.security.core.AuthenticationException;

/** Refuses a first sign-in when creating the user would exceed the license user limit. */
@Getter
public class UserLimitAuthenticationException extends AuthenticationException {

    private final transient UserLimitReachedException reason;

    public UserLimitAuthenticationException(UserLimitReachedException reason) {
        super(reason.getMessage(), reason);
        this.reason = reason;
    }
}
