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
package io.gravitee.gateway.services.sync.process.repository.synchronizer.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.gravitee.gateway.api.service.Subscription;
import io.gravitee.gateway.handlers.api.manager.ApiManager;
import io.gravitee.gateway.handlers.api.registry.ApiProductRegistry;
import io.gravitee.gateway.handlers.api.services.ApiKeyCacheService;
import io.gravitee.gateway.handlers.api.services.SubscriptionCacheService;
import io.gravitee.gateway.reactive.api.policy.SecurityToken;
import io.gravitee.gateway.reactive.reactor.v4.subscription.SubscriptionDispatcher;
import io.gravitee.gateway.reactor.ReactableApi;
import io.gravitee.gateway.security.core.SubscriptionTrustStoreLoaderManager;
import io.gravitee.gateway.services.sync.process.common.deployer.ApiDeployer;
import io.gravitee.gateway.services.sync.process.common.deployer.ApiKeyDeployer;
import io.gravitee.gateway.services.sync.process.common.deployer.DeployerFactory;
import io.gravitee.gateway.services.sync.process.common.deployer.SubscriptionDeployer;
import io.gravitee.gateway.services.sync.process.distributed.service.NoopDistributedSyncService;
import io.gravitee.gateway.services.sync.process.repository.fetcher.ApiKeyFetcher;
import io.gravitee.gateway.services.sync.process.repository.mapper.ApiKeyMapper;
import io.gravitee.gateway.services.sync.process.repository.service.PlanService;
import io.gravitee.gateway.services.sync.process.repository.synchronizer.apikey.ApiKeySynchronizer;
import io.gravitee.node.api.Node;
import io.gravitee.repository.management.api.CommandRepository;
import io.gravitee.repository.management.model.ApiKey;
import io.reactivex.rxjava3.core.Flowable;
import java.util.List;
import java.util.Set;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * Replaces the plan of an API through the deployers and the real subscription and API key caches, then synchronizes a
 * shared API key that lists the subscription of the new plan before the closed one of the removed plan.
 */
@ExtendWith(MockitoExtension.class)
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class PlanReplacementRedeployTest {

    private static final String API_ID = "api-1";
    private static final String APPLICATION_ID = "app-1";
    private static final String SHARED_KEY = "shared-key";

    @Mock
    private ApiManager apiManager;

    @Mock
    private ApiKeyFetcher apiKeyFetcher;

    @Mock
    private DeployerFactory deployerFactory;

    private SubscriptionCacheService subscriptionService;
    private SubscriptionDeployer subscriptionDeployer;
    private ApiDeployer apiDeployer;
    private ApiKeySynchronizer apiKeySynchronizer;

    @BeforeEach
    void setUp() {
        ApiProductRegistry apiProductRegistry = mock(ApiProductRegistry.class);
        ApiKeyCacheService apiKeyService = new ApiKeyCacheService(apiProductRegistry);
        subscriptionService = new SubscriptionCacheService(
            apiKeyService,
            mock(SubscriptionTrustStoreLoaderManager.class),
            apiManager,
            apiProductRegistry
        );
        subscriptionDeployer = new SubscriptionDeployer(
            subscriptionService,
            mock(SubscriptionDispatcher.class),
            mock(CommandRepository.class),
            mock(Node.class),
            new ObjectMapper(),
            new NoopDistributedSyncService()
        );
        apiDeployer = new ApiDeployer(apiManager, new PlanService(), subscriptionService, new NoopDistributedSyncService());
        when(deployerFactory.createApiKeyDeployer()).thenReturn(new ApiKeyDeployer(apiKeyService, new NoopDistributedSyncService()));
        apiKeySynchronizer = new ApiKeySynchronizer(
            apiKeyFetcher,
            subscriptionService,
            new ApiKeyMapper(),
            deployerFactory,
            new ThreadPoolExecutor(1, 1, 15L, TimeUnit.SECONDS, new LinkedBlockingQueue<>()),
            new ThreadPoolExecutor(1, 1, 15L, TimeUnit.SECONDS, new LinkedBlockingQueue<>())
        );
    }

    @Test
    void should_resolve_a_shared_api_key_to_the_subscription_of_the_new_plan_after_the_old_plan_is_removed() throws InterruptedException {
        deploy(Set.of("plan-1"), subscription("subscription-1", "plan-1"));
        deploy(Set.of("plan-2"));
        subscriptionService.register(subscription("subscription-2", "plan-2"));

        synchronizeSharedKey("subscription-2", "subscription-1");

        assertThat(subscriptionService.getByApiAndSecurityToken(API_ID, SecurityToken.forApiKey(SHARED_KEY), "plan-2")).hasValueSatisfying(
            subscription -> assertThat(subscription.getId()).isEqualTo("subscription-2")
        );
        assertThat(subscriptionService.getById("subscription-1")).isEmpty();
    }

    private void deploy(Set<String> plans, Subscription... subscriptions) {
        ApiReactorDeployable deployable = ApiReactorDeployable.builder()
            .apiId(API_ID)
            .reactableApi(mock(ReactableApi.class))
            .subscribablePlans(plans)
            .subscriptions(List.of(subscriptions))
            .build();
        subscriptionDeployer
            .deploy(deployable)
            .andThen(apiDeployer.deploy(deployable))
            .andThen(apiDeployer.doAfterDeployment(deployable))
            .test()
            .assertComplete();
    }

    private void synchronizeSharedKey(String... subscriptions) throws InterruptedException {
        ApiKey apiKey = new ApiKey();
        apiKey.setId("key-1");
        apiKey.setKey(SHARED_KEY);
        apiKey.setApplication(APPLICATION_ID);
        apiKey.setSubscriptions(List.of(subscriptions));
        when(apiKeyFetcher.fetchLatest(1L, 2L, Set.of("env"))).thenReturn(Flowable.just(List.of(apiKey)));

        apiKeySynchronizer.synchronize(1L, 2L, Set.of("env")).test().await().assertComplete();
    }

    private static Subscription subscription(String id, String plan) {
        Subscription subscription = new Subscription();
        subscription.setId(id);
        subscription.setApi(API_ID);
        subscription.setPlan(plan);
        subscription.setApplication(APPLICATION_ID);
        subscription.setStatus("ACCEPTED");
        return subscription;
    }
}
