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
package io.gravitee.gamma.module.platform.core.am.use_case.connection;

import static io.gravitee.apim.core.utils.UrlOrigins.sameOrigin;

import io.gravitee.apim.core.UseCase;
import io.gravitee.apim.core.am_connection.exception.AmConnectionTokenRequiredException;
import io.gravitee.apim.plugin.gamma.api.identity.AmConnection;
import io.gravitee.apim.plugin.gamma.api.identity.AmConnectionRepository;
import io.gravitee.gamma.module.platform.core.am.model.AmModels.AmConnectionTestResult;
import io.gravitee.gamma.module.platform.core.am.port.service_provider.AmConnectionTester;
import java.util.Optional;
import lombok.RequiredArgsConstructor;

@UseCase
@RequiredArgsConstructor
public class TestAmConnectionUseCase {

    private final AmConnectionRepository amConnectionRepository;
    private final AmConnectionTester amConnectionTester;

    public record Input(String orgId, String inboundBaseUrl, String inboundAccessToken, String inboundAmOrganizationId) {}

    public record Output(AmConnectionTestResult result) {}

    public Output execute(Input input) {
        Optional<AmConnection> stored = amConnectionRepository.findByOrgWithoutToken(input.orgId());
        String baseUrl = (input.inboundBaseUrl() != null && !input.inboundBaseUrl().isBlank())
            ? input.inboundBaseUrl().replaceAll("/+$", "")
            : stored.map(AmConnection::baseUrl).orElse("");
        String accessToken = input.inboundAccessToken() == null
            ? storedTokenFor(input.orgId(), stored, baseUrl)
            : input.inboundAccessToken().isEmpty()
                ? null
                : input.inboundAccessToken();

        String amOrganizationId = (input.inboundAmOrganizationId() != null && !input.inboundAmOrganizationId().isBlank())
            ? input.inboundAmOrganizationId().trim()
            : stored.map(AmConnection::amOrganizationId).orElse(null);
        String environmentId = stored.map(AmConnection::environmentId).orElse(null);
        String defaultDomainId = stored.map(AmConnection::defaultDomainId).orElse(null);
        String defaultDomainHrid = stored.map(AmConnection::defaultDomainHrid).orElse(null);
        String gatewayUrl = stored.map(AmConnection::gatewayUrl).orElse(null);
        return new Output(
            amConnectionTester.test(
                input.orgId(),
                new AmConnection(baseUrl, accessToken, amOrganizationId, environmentId, defaultDomainId, defaultDomainHrid, gatewayUrl)
            )
        );
    }

    private String storedTokenFor(String orgId, Optional<AmConnection> stored, String baseUrl) {
        if (!amConnectionRepository.hasTokenForOrg(orgId)) {
            return null;
        }
        if (!sameOrigin(stored.map(AmConnection::baseUrl).orElse(null), baseUrl)) {
            throw new AmConnectionTokenRequiredException();
        }
        // A save between the two reads can change the host and the token together, so check the origin again on the read that holds the token.
        Optional<AmConnection> withToken = amConnectionRepository.findByOrg(orgId);
        if (withToken.isPresent() && !sameOrigin(withToken.get().baseUrl(), baseUrl)) {
            throw new AmConnectionTokenRequiredException();
        }
        return withToken.map(AmConnection::serviceAccountAccessToken).orElse(null);
    }
}
