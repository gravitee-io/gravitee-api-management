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

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import lombok.Builder;

/**
 * @param identity where the provider created the access, null when the agent reports none
 */
@Builder(toBuilder = true)
public record IntegrationSubscription(String integrationId, Type type, String apiKey, Map<String, String> metadata, Identity identity) {
    /** Subscription metadata keys of the recorded identity, the values the integration contract reads on a close. */
    public static final String METADATA_REGISTRATION_ID = "registrationId";
    public static final String METADATA_ACCESS_REQUEST_ID = "accessRequestId";
    public static final String METADATA_IDENTITY_CONFIRMED = "identityConfirmed";
    public static final Set<String> IDENTITY_METADATA_KEYS = Set.of(
        METADATA_REGISTRATION_ID,
        METADATA_ACCESS_REQUEST_ID,
        METADATA_IDENTITY_CONFIRMED
    );

    public IntegrationSubscription(String integrationId, Type type, String apiKey, Map<String, String> metadata) {
        this(integrationId, type, apiKey, metadata, null);
    }

    public enum Type {
        API_KEY,
        OAUTH2,
        MTLS,
    }

    /**
     * Where the provider created the access: the registration, the access request in it, and the provider organization.
     */
    public record Identity(String registrationId, String accessRequestId, String organizationId) {}

    public static IntegrationSubscription apiKey(String integrationId, String apiKey, Map<String, String> metadata) {
        return new IntegrationSubscription(integrationId, Type.API_KEY, apiKey, metadata);
    }

    public static IntegrationSubscription oAuth(String integrationId, Map<String, String> metadata) {
        return new IntegrationSubscription(integrationId, Type.OAUTH2, null, metadata);
    }

    public IntegrationSubscription withIdentity(Identity identity) {
        return new IntegrationSubscription(integrationId, type, apiKey, metadata, identity);
    }

    /**
     * The subscription metadata to store: the provider's metadata without identity keys, which only APIM writes, plus
     * the identity the agent returned, recorded as confirmed. A reply without a registration records no identity.
     */
    public Map<String, String> metadataWithIdentity() {
        if (metadata == null && !hasIdentity()) {
            return null;
        }
        var result = new HashMap<String, String>();
        if (metadata != null) {
            metadata.forEach((key, value) -> {
                if (!IDENTITY_METADATA_KEYS.contains(key)) {
                    result.put(key, value);
                }
            });
        }
        if (hasIdentity()) {
            result.put(METADATA_REGISTRATION_ID, identity.registrationId());
            if (identity.accessRequestId() != null && !identity.accessRequestId().isBlank()) {
                result.put(METADATA_ACCESS_REQUEST_ID, identity.accessRequestId());
            }
            result.put(METADATA_IDENTITY_CONFIRMED, "true");
        }
        return result;
    }

    private boolean hasIdentity() {
        return identity != null && identity.registrationId() != null && !identity.registrationId().isBlank();
    }
}
