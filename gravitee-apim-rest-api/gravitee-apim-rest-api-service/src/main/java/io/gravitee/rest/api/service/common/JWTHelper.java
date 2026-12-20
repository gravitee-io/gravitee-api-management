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
package io.gravitee.rest.api.service.common;

import io.gravitee.rest.api.service.exceptions.UserStateConflictException;
import java.util.EnumSet;
import java.util.Set;

/**
 * @author Azize Elamrani (azize.elamrani at graviteesource.com)
 * @author GraviteeSource Team
 */
public interface JWTHelper {
    enum ACTION {
        RESET_PASSWORD,
        USER_REGISTRATION,
        GROUP_INVITATION,
        APPLICATION_INVITATION,
        USER_CREATION,
    }

    Set<ACTION> REGISTRATION_ACTIONS = EnumSet.of(
        ACTION.USER_REGISTRATION,
        ACTION.GROUP_INVITATION,
        ACTION.APPLICATION_INVITATION,
        ACTION.USER_CREATION
    );

    interface Claims {
        String ISSUER = "iss";
        String SUBJECT = "sub";
        String PERMISSIONS = "permissions";
        String EMAIL = "email";
        String FIRSTNAME = "firstname";
        String LASTNAME = "lastname";
        String ACTION = "action";
        String ORG = "org";
        String GCAT = "gcat";
        String TOKEN_TYPE = "token_type";
        String LOGOUT_URL = "logout_url";
    }

    /**
     * Values of the {@link Claims#TOKEN_TYPE} claim.
     */
    interface TokenType {
        /** A Console or Portal session: the only type the session filter authenticates. */
        String SESSION = "session";
        /** A registration, invitation or password-reset link token. */
        String USER_ACTION = "user_action";
        /** A 30-second token the Console hands to the Portal, to be exchanged for a Portal session. */
        String CONSOLE_REDIRECT = "console_redirect";
    }

    /**
     * Ensures the action claim of a token used to finalize a registration is one of {@link #REGISTRATION_ACTIONS}.
     *
     * @param action the value of the {@link Claims#ACTION} claim, possibly {@code null}
     * @throws UserStateConflictException when the action is missing, unknown or not a registration action
     */
    static void checkRegistrationAction(String action) {
        if (ACTION.RESET_PASSWORD.name().equals(action)) {
            throw new UserStateConflictException("Reset password forbidden on this resource");
        }
        if (REGISTRATION_ACTIONS.stream().noneMatch(allowed -> allowed.name().equals(action))) {
            throw new UserStateConflictException("Invalid action on registration resource");
        }
    }

    interface DefaultValues {
        int DEFAULT_JWT_EMAIL_REGISTRATION_EXPIRE_AFTER = 86400;
        int DEFAULT_JWT_EXPIRE_AFTER = 604800;
        String DEFAULT_JWT_ISSUER = "gravitee-management-auth";
    }
}
