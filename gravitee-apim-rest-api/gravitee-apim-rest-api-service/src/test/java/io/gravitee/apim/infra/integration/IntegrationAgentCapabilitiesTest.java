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
package io.gravitee.apim.infra.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.gravitee.node.api.cache.CacheConfiguration;
import io.gravitee.node.api.cache.CacheManager;
import io.gravitee.node.plugin.cache.common.InMemoryCache;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class IntegrationAgentCapabilitiesTest {

    private static final String INTEGRATION_ID = "integration-id";
    private static final String CAPABILITY = "subscription-values";

    IntegrationAgentCapabilities capabilities;

    @BeforeEach
    void setUp() {
        var cacheManager = mock(CacheManager.class);
        when(cacheManager.getOrCreateCache(IntegrationAgentCapabilities.CACHE_NAME)).thenReturn(
            new InMemoryCache<>(IntegrationAgentCapabilities.CACHE_NAME, CacheConfiguration.builder().build())
        );
        capabilities = new IntegrationAgentCapabilities(cacheManager);
    }

    @Test
    void should_not_support_a_capability_when_the_agent_never_said_hello() {
        assertThat(capabilities.supports(INTEGRATION_ID, CAPABILITY)).isFalse();
    }

    @Test
    void should_support_a_capability_the_agent_declared() {
        capabilities.register(INTEGRATION_ID, Set.of("mtls", CAPABILITY));

        assertThat(capabilities.supports(INTEGRATION_ID, CAPABILITY)).isTrue();
    }

    @Test
    void should_not_support_a_capability_when_the_agent_declared_none() {
        capabilities.register(INTEGRATION_ID, null);

        assertThat(capabilities.supports(INTEGRATION_ID, CAPABILITY)).isFalse();
    }

    @Test
    void should_keep_the_capabilities_of_the_last_hello() {
        capabilities.register(INTEGRATION_ID, Set.of(CAPABILITY));
        capabilities.register(INTEGRATION_ID, Set.of("mtls"));

        assertThat(capabilities.supports(INTEGRATION_ID, CAPABILITY)).isFalse();
    }

    @Test
    void should_keep_the_capabilities_of_each_integration_apart() {
        capabilities.register(INTEGRATION_ID, Set.of(CAPABILITY));

        assertThat(capabilities.supports("other-integration-id", CAPABILITY)).isFalse();
    }
}
