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

import io.gravitee.apim.core.integration.exception.IntegrationAgentRefusedException;
import io.gravitee.common.utils.TimeProvider;
import io.gravitee.rest.api.service.common.UuidString;
import java.time.ZonedDateTime;
import java.util.Collection;
import java.util.Set;

/**
 * @author Remi Baptiste (remi.baptiste at graviteesource.com)
 * @author GraviteeSource Team
 */
public sealed interface Integration {
    String id();

    String name();
    String description();
    String provider();
    String environmentId();
    ZonedDateTime createdAt();
    ZonedDateTime updatedAt();
    Set<String> groups();

    record ApiIntegration(
        String id,
        String name,
        String description,
        String provider,
        String environmentId,
        ZonedDateTime createdAt,
        ZonedDateTime updatedAt,
        Set<String> groups,
        IntegrationAgentState agentState
    ) implements Integration {
        /** Providers whose agent reports a recorded identity once upgraded, and keeps an mTLS app registration per application. */
        private static final Set<String> IDENTITY_PROVIDERS = Set.of("solace");

        public ApiIntegration(
            String id,
            String name,
            String description,
            String provider,
            String environmentId,
            ZonedDateTime createdAt,
            ZonedDateTime updatedAt,
            Set<String> groups
        ) {
            this(id, name, description, provider, environmentId, createdAt, updatedAt, groups, null);
        }

        public ApiIntegration update(String name, String description, Set<String> groups) {
            return new ApiIntegration(id, name, description, provider, environmentId, createdAt, TimeProvider.now(), groups, agentState);
        }

        public ApiIntegration withId(String id) {
            return new ApiIntegration(id, name, description, provider, environmentId, createdAt, updatedAt, groups, agentState);
        }

        public ApiIntegration withEnvironmentId(String environmentId) {
            return new ApiIntegration(id, name, description, provider, environmentId, createdAt, updatedAt, groups, agentState);
        }

        /** Whether the agent keeps an mTLS app registration per application, under the reserved prefix. */
        public boolean hasMtlsRegistrations() {
            return IDENTITY_PROVIDERS.contains(provider);
        }

        /** Whether ingest keeps a plan the provider no longer sends, with its subscriptions, instead of removing it. */
        public boolean keepsPlansNoLongerSent() {
            return "solace".equals(provider);
        }

        public IntegrationAgentState agentStateOrInitial() {
            return agentState != null ? agentState : IntegrationAgentState.initial();
        }

        public ApiIntegration withAgentState(IntegrationAgentState agentState) {
            return new ApiIntegration(id, name, description, provider, environmentId, createdAt, updatedAt, groups, agentState);
        }

        /**
         * While the agent reads no organization, or another one than recorded, it gets no command and none of its reports is applied.
         */
        public void checkCommandsAllowed() {
            if (agentState != null && agentState.held()) {
                throw new IntegrationAgentRefusedException(id, agentState.holdMessage());
            }
        }

        /**
         * A downgraded agent would close by the current client id, which may miss the recorded access request.
         */
        public void checkFederatedCloseAllowed() {
            if (agentState != null && agentState.downgraded()) {
                throw new IntegrationAgentRefusedException(id, IntegrationAgentState.AGENT_DOWNGRADED_MESSAGE);
            }
            checkCommandsAllowed();
        }

        /** An agent without the mtls capability cannot remove a certificate access. */
        public void checkFederatedMtlsCloseAllowed() {
            checkFederatedCloseAllowed();
            if (!agentStateOrInitial().mtlsSupported()) {
                throw new IntegrationAgentRefusedException(id, IntegrationAgentState.MTLS_NOT_SUPPORTED_MESSAGE);
            }
        }

        /** The agent of a provider that records identities has never reported it: it predates that capability. */
        public boolean agentUpgradeRequired() {
            return IDENTITY_PROVIDERS.contains(provider) && (agentState == null || !agentState.identityReported());
        }
    }

    record A2aIntegration(
        String id,
        String name,
        String description,
        String provider,
        String environmentId,
        ZonedDateTime createdAt,
        ZonedDateTime updatedAt,
        Set<String> groups,
        Collection<WellKnownUrl> wellKnownUrls
    ) implements Integration {
        public record WellKnownUrl(String url) {}

        public A2aIntegration update(String name, String description, Set<String> groups, Collection<WellKnownUrl> wellKnownUrls) {
            return new A2aIntegration(id, name, description, provider, environmentId, createdAt, TimeProvider.now(), groups, wellKnownUrls);
        }

        public A2aIntegration withEnvironmentId(String environmentId) {
            return new A2aIntegration(id, name, description, provider, environmentId, createdAt, updatedAt, groups, wellKnownUrls);
        }
    }

    static ApiIntegration create(ApiIntegration integration) {
        var now = TimeProvider.now();
        return new ApiIntegration(
            UuidString.generateRandom(),
            integration.name(),
            integration.description(),
            integration.provider(),
            integration.environmentId(),
            now,
            now,
            Set.of()
        );
    }

    static A2aIntegration create(A2aIntegration integration) {
        var now = TimeProvider.now();
        return new A2aIntegration(
            UuidString.generateRandom(),
            integration.name(),
            integration.description(),
            integration.provider(),
            integration.environmentId(),
            now,
            now,
            Set.of(),
            integration.wellKnownUrls()
        );
    }
}
