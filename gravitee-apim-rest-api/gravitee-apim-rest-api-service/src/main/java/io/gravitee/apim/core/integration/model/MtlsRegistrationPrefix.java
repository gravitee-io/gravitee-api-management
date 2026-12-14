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
package io.gravitee.apim.core.integration.model;

/**
 * The prefix of the provider app registration the agent keeps for each application with a federated mTLS
 * subscription: the prefix followed by the Gravitee application id. The OAuth2 registration of an
 * application is keyed by its client id, so a client id starting with the prefix could collide with an mTLS
 * registration and is refused.
 */
public final class MtlsRegistrationPrefix {

    public static final String RESERVED_PREFIX = "gravitee-mtls-";

    private MtlsRegistrationPrefix() {}

    /** The id of the application's mTLS registration, as the agent keys it. */
    public static String registrationIdOf(String applicationId) {
        return RESERVED_PREFIX + applicationId;
    }

    public static boolean isMtlsRegistration(String registrationId) {
        return registrationId != null && registrationId.startsWith(RESERVED_PREFIX);
    }

    /** Case-insensitive, so that a provider comparing ids without case still sees no collision. */
    public static boolean isReserved(String clientId) {
        return clientId != null && clientId.regionMatches(true, 0, RESERVED_PREFIX, 0, RESERVED_PREFIX.length());
    }
}
