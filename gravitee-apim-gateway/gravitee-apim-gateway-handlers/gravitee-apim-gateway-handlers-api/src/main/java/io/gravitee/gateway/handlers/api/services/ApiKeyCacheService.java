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
package io.gravitee.gateway.handlers.api.services;

import io.gravitee.gateway.api.service.ApiKey;
import io.gravitee.gateway.api.service.ApiKeyService;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import lombok.CustomLog;
import org.springframework.util.DigestUtils;

@CustomLog
public class ApiKeyCacheService implements ApiKeyService {

    // ConcurrentMap on purpose (not plain Map): register()/unregister() rely on thread-safe
    // compute()/computeIfPresent() for the per-API index. Unlike SubscriptionCacheService, the
    // lambdas here are idempotent, so any honest ConcurrentMap implementation is acceptable.
    private final ConcurrentMap<CacheKey, ApiKey> cacheApiKeys = new ConcurrentHashMap<>();
    private final ConcurrentMap<CacheKey, ApiKey> cacheMd5ApiKeys = new ConcurrentHashMap<>();
    // Holds api-key values only (the API id is already the map key); unregisterByApiId()
    // re-derives the cache keys from them.
    private final ConcurrentMap<String, Set<String>> cacheApiKeysByApi = new ConcurrentHashMap<>();

    /**
     * Cache key referencing the api-key's own field strings instead of a formatted composite
     * String: no String.format and no byte[] allocation on the request hot path
     * ({@link #getByApiAndKey(String, String)} runs for every API-key authenticated request).
     */
    record CacheKey(String api, String key) {}

    @Override
    public void register(final ApiKey apiKey) {
        if (apiKey.isActive()) {
            CacheKey cacheKey = buildCacheKey(apiKey);
            log.debug(
                "Load active api-key [id: {}] [api: {}] [plan: {}] [app: {}]",
                apiKey.getId(),
                apiKey.getApi(),
                apiKey.getPlan(),
                apiKey.getApplication()
            );
            cacheApiKeys.put(cacheKey, apiKey);
            /*
             FIXME: Kafka Gateway - find a way to not systematically cache md5 version of apiKey.
              We could use md5 cache only if `cache.apikey.md5` property is true (`config.kafka.enabled`value by default)
              Or
              We could also add a `md5Key` field in the `keys` collection, populated only when it's required.
              Based on that, we could cache only what is required
             */
            cacheMd5ApiKeys.put(buildMd5CacheKey(apiKey), apiKey);
            // compute() so concurrent register/unregister calls for the same API (sync appenders
            // run in parallel) cannot lose updates or mutate a plain HashSet across threads.
            cacheApiKeysByApi.compute(apiKey.getApi(), (api, keysByApi) -> {
                Set<String> keys = keysByApi != null ? keysByApi : ConcurrentHashMap.newKeySet();
                keys.add(apiKey.getKey());
                return keys;
            });
        } else {
            unregister(apiKey);
        }
    }

    @Override
    public void unregister(final ApiKey apiKey) {
        CacheKey cacheKey = buildCacheKey(apiKey);
        // The cache is keyed by API and key value, so two records can share an entry, and a revoked duplicate must leave
        // the active one in place. The cached record itself is evicted through any of its subscriptions: a revoke or pause
        // belongs to the record and may reach this gateway through a subscription other than the cached one. The
        // synchronizers drop a record's inactive mapping on an API where it has an active one. A null id matches a null id.
        // Checked and removed together so a concurrent register is not lost.
        cacheApiKeys.computeIfPresent(cacheKey, (key, cached) -> {
            if (!Objects.equals(cached.getId(), apiKey.getId())) {
                log.debug(
                    "Keep api-key [id: {}] [subscription: {}] [api: {}]: not evicted by [id: {}] [subscription: {}]",
                    cached.getId(),
                    cached.getSubscription(),
                    cached.getApi(),
                    apiKey.getId(),
                    apiKey.getSubscription()
                );
                return cached;
            }
            log.debug(
                "Unload inactive api-key [id: {}] [api: {}] [plan: {}] [app: {}]",
                apiKey.getId(),
                apiKey.getApi(),
                apiKey.getPlan(),
                apiKey.getApplication()
            );
            cacheMd5ApiKeys.remove(buildMd5CacheKey(apiKey));
            cacheApiKeysByApi.computeIfPresent(apiKey.getApi(), (api, keysByApi) -> {
                keysByApi.remove(apiKey.getKey());
                return keysByApi.isEmpty() ? null : keysByApi;
            });
            return null;
        });
    }

    @Override
    public void unregisterByApiId(final String apiId) {
        log.debug("Unload all api-key by api [api_id: {}]", apiId);
        Set<String> keysByApi = cacheApiKeysByApi.remove(apiId);
        if (keysByApi != null) {
            keysByApi.forEach(key -> {
                ApiKey evictedApiKey = cacheApiKeys.remove(buildCacheKey(apiId, key));
                if (evictedApiKey != null) {
                    cacheMd5ApiKeys.remove(buildMd5CacheKey(evictedApiKey));
                    log.debug(
                        "Unload inactive api-key [id: {}] [api: {}] [plan: {}] [app: {}]",
                        evictedApiKey.getId(),
                        evictedApiKey.getApi(),
                        evictedApiKey.getPlan(),
                        evictedApiKey.getApplication()
                    );
                }
            });
        }
    }

    /**
     * Unregisters the API keys mapped to subscriptions of the given plans of an API and keeps the keys of its other plans.
     * Driven by an API redeploy that removes plans, together with the eviction of their subscriptions.
     */
    public void unregisterByApiPlans(final String apiId, final Set<String> planIds) {
        Set<String> keysByApi = cacheApiKeysByApi.get(apiId);
        if (keysByApi == null) {
            return;
        }
        log.debug("Unload api-keys of plans {} of api [api_id: {}]", planIds, apiId);
        keysByApi.forEach(key ->
            // Checked and removed in one step, so a key registered again meanwhile on a kept plan stays cached
            cacheApiKeys.computeIfPresent(buildCacheKey(apiId, key), (cacheKey, cached) -> {
                if (cached.getPlan() == null || !planIds.contains(cached.getPlan())) {
                    return cached;
                }
                cacheMd5ApiKeys.remove(buildMd5CacheKey(cached));
                cacheApiKeysByApi.computeIfPresent(apiId, (api, keys) -> {
                    keys.remove(key);
                    return keys.isEmpty() ? null : keys;
                });
                return null;
            })
        );
    }

    @Override
    public Optional<ApiKey> getByApiAndKey(String api, String key) {
        return Optional.ofNullable(cacheApiKeys.get(buildCacheKey(api, key)));
    }

    @Override
    public Optional<ApiKey> getByApiAndMd5Key(String api, String md5ApiKey) {
        return Optional.ofNullable(cacheMd5ApiKeys.get(buildCacheKey(api, md5ApiKey)));
    }

    CacheKey buildCacheKey(ApiKey apiKey) {
        return buildCacheKey(apiKey.getApi(), apiKey.getKey());
    }

    CacheKey buildCacheKey(String api, String key) {
        return new CacheKey(api, key);
    }

    CacheKey buildMd5CacheKey(ApiKey apiKey) {
        return buildCacheKey(apiKey.getApi(), DigestUtils.md5DigestAsHex(apiKey.getKey().getBytes(StandardCharsets.UTF_8)));
    }
}
