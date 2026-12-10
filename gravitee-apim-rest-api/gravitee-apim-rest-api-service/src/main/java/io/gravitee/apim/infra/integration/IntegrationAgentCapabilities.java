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

import io.gravitee.node.api.cache.Cache;
import io.gravitee.node.api.cache.CacheConfiguration;
import io.gravitee.node.api.cache.CacheManager;
import java.util.Collection;
import java.util.HashSet;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

/**
 * The capabilities each integration agent declared in its last HELLO. They are kept in a cluster cache: a command can
 * be sent from another node than the one the agent is connected to.
 */
@Component
public class IntegrationAgentCapabilities {

    static final String CACHE_NAME = "integration-agent-capabilities";

    private final CacheManager cacheManager;

    public IntegrationAgentCapabilities(@Lazy CacheManager cacheManager) {
        this.cacheManager = cacheManager;
    }

    public void register(String integrationId, Collection<String> capabilities) {
        cache().put(integrationId, capabilities != null ? new HashSet<>(capabilities) : new HashSet<>());
    }

    public boolean supports(String integrationId, String capability) {
        var capabilities = cache().get(integrationId);
        return capabilities != null && capabilities.contains(capability);
    }

    private Cache<String, HashSet<String>> cache() {
        return cacheManager.getOrCreateCache(CACHE_NAME, CacheConfiguration.builder().distributed(true).build());
    }
}
