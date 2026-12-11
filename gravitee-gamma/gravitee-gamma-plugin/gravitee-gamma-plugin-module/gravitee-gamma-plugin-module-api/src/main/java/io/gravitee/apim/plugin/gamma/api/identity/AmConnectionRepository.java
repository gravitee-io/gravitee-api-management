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
package io.gravitee.apim.plugin.gamma.api.identity;

import java.util.Optional;

/**
 * Read/write access to the per-organization AM connection, shared by gamma modules.
 * The single implementation ({@link ApimAmConnectionRepository}) delegates to APIM rest-api core,
 * which owns persistence and token encryption.
 */
public interface AmConnectionRepository {
    Optional<AmConnection> findByOrg(String orgId);

    /**
     * The connection without its token, so a token that can no longer be decrypted does not block the read.
     * The default reads through {@link #findByOrg} and only keeps an implementation written before this method compiling.
     */
    default Optional<AmConnection> findByOrgWithoutToken(String orgId) {
        return findByOrg(orgId).map(c ->
            new AmConnection(
                c.baseUrl(),
                null,
                c.amOrganizationId(),
                c.environmentId(),
                c.defaultDomainId(),
                c.defaultDomainHrid(),
                c.gatewayUrl()
            )
        );
    }

    boolean hasTokenForOrg(String orgId);

    /**
     * Save semantics for {@link AmConnection#serviceAccountAccessToken()}:
     * {@code null} preserves the existing ciphertext, blank clears the saved token,
     * non-blank encrypts and replaces. The returned connection carries the
     * non-blank token from the request, or null; it never holds the stored token.
     */
    AmConnection save(String orgId, AmConnection connection);

    default AmConnection requireByOrg(String orgId) {
        return findByOrg(orgId).filter(AmConnection::isConfigured).orElseThrow(AmNotConfiguredException::new);
    }
}
