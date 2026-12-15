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
package io.gravitee.gateway.services.sync.process.repository.synchronizer.apiproduct;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.gravitee.gateway.handlers.api.ReactableApiProduct;
import io.gravitee.gateway.handlers.api.manager.ApiManager;
import io.gravitee.gateway.handlers.api.manager.ApiProductManager;
import io.gravitee.gateway.handlers.api.registry.ApiProductRegistry;
import io.gravitee.gateway.handlers.api.services.ApiKeyCacheService;
import io.gravitee.gateway.handlers.api.services.SubscriptionCacheService;
import io.gravitee.gateway.reactive.api.policy.SecurityToken;
import io.gravitee.gateway.security.core.SubscriptionTrustStoreLoaderManager;
import io.gravitee.gateway.services.sync.process.common.deployer.ApiKeyDeployer;
import io.gravitee.gateway.services.sync.process.common.deployer.ApiProductDeployer;
import io.gravitee.gateway.services.sync.process.common.deployer.ApiProductSubscriptionRefresher;
import io.gravitee.gateway.services.sync.process.common.deployer.DeployerFactory;
import io.gravitee.gateway.services.sync.process.common.mapper.SubscriptionMapper;
import io.gravitee.gateway.services.sync.process.common.model.SyncAction;
import io.gravitee.gateway.services.sync.process.common.model.SyncException;
import io.gravitee.gateway.services.sync.process.distributed.service.NoopDistributedSyncService;
import io.gravitee.gateway.services.sync.process.repository.fetcher.ApiKeyFetcher;
import io.gravitee.gateway.services.sync.process.repository.mapper.ApiKeyMapper;
import io.gravitee.gateway.services.sync.process.repository.service.PlanService;
import io.gravitee.gateway.services.sync.process.repository.synchronizer.apikey.ApiKeySynchronizer;
import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.repository.management.api.ApiKeyRepository;
import io.gravitee.repository.management.api.SubscriptionRepository;
import io.gravitee.repository.management.api.search.ApiKeyCriteria;
import io.gravitee.repository.management.api.search.SubscriptionCriteria;
import io.gravitee.repository.management.model.ApiKey;
import io.gravitee.repository.management.model.Subscription;
import io.gravitee.repository.management.model.SubscriptionReferenceType;
import io.reactivex.rxjava3.core.Completable;
import io.reactivex.rxjava3.core.Flowable;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Set;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * Replaces the plan of an API Product through the product deployer, the subscription refresher over a repository, and the
 * real subscription and API key caches, then synchronizes a shared API key that lists the subscription of the new plan
 * before the one of the removed plan, whose closing the subscription sync never processes.
 */
@ExtendWith(MockitoExtension.class)
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class ApiProductPlanRemovalRedeployTest {

    private static final String PRODUCT_ID = "product-1";
    private static final String MEMBER_API_ID = "api-1";
    private static final String OTHER_API_ID = "api-2";
    private static final String ENVIRONMENT_ID = "env-1";
    private static final String APPLICATION_ID = "app-1";
    private static final String SHARED_KEY = "shared-key";

    @Mock
    private ApiProductManager apiProductManager;

    @Mock
    private ApiProductRegistry apiProductRegistry;

    @Mock
    private SubscriptionRepository subscriptionRepository;

    @Mock
    private ApiKeyRepository apiKeyRepository;

    @Mock
    private ApiKeyFetcher apiKeyFetcher;

    @Mock
    private DeployerFactory deployerFactory;

    private final ThreadPoolExecutor syncFetcherExecutor = newExecutor();
    private final ThreadPoolExecutor syncDeployerExecutor = newExecutor();

    /** What the management repository holds: subscriptions and API keys. */
    private final List<Subscription> repositorySubscriptions = new ArrayList<>();
    private final List<ApiKey> repositoryApiKeys = new ArrayList<>();
    private boolean repositoryDown;

    private SubscriptionCacheService subscriptionService;
    private ApiKeyCacheService apiKeyService;
    private SubscriptionMapper subscriptionMapper;
    private ApiProductDeployer apiProductDeployer;
    private ApiKeySynchronizer apiKeySynchronizer;

    /** The member APIs of the product version to deploy next. */
    private Set<String> memberApiIds = Set.of(MEMBER_API_ID);
    /** The version being deployed, which the registry already holds while the deployer loads its subscriptions. */
    private ReactableApiProduct deployingProduct;
    /** The version the manager held before the deployment. */
    private ReactableApiProduct deployedProduct;

    @BeforeEach
    void setUp() throws TechnicalException {
        apiKeyService = new ApiKeyCacheService();
        subscriptionService = new SubscriptionCacheService(
            apiKeyService,
            mock(SubscriptionTrustStoreLoaderManager.class),
            mock(ApiManager.class)
        );
        subscriptionMapper = new SubscriptionMapper(new ObjectMapper(), apiProductRegistry);
        ApiProductSubscriptionRefresher subscriptionRefresher = new ApiProductSubscriptionRefresher(
            subscriptionRepository,
            apiKeyRepository,
            subscriptionMapper,
            new ApiKeyMapper(),
            subscriptionService,
            apiKeyService,
            100,
            900
        );
        apiProductDeployer = new ApiProductDeployer(
            apiProductManager,
            new PlanService(),
            new NoopDistributedSyncService(),
            subscriptionRefresher
        );
        apiKeySynchronizer = new ApiKeySynchronizer(
            apiKeyFetcher,
            subscriptionService,
            new ApiKeyMapper(),
            deployerFactory,
            syncFetcherExecutor,
            syncDeployerExecutor
        );

        // The manager deploys or updates the product: it runs the deployer's callback before publishing it.
        lenient()
            .when(apiProductManager.register(any(ReactableApiProduct.class), any(Completable.class)))
            .thenAnswer(invocation -> invocation.getArgument(1));
        lenient()
            .when(apiProductRegistry.get(PRODUCT_ID, ENVIRONMENT_ID))
            .thenAnswer(invocation -> deployingProduct);
        lenient()
            .when(apiProductManager.get(PRODUCT_ID))
            .thenAnswer(invocation -> deployedProduct);
        lenient()
            .when(deployerFactory.createApiKeyDeployer())
            .thenReturn(new ApiKeyDeployer(apiKeyService, new NoopDistributedSyncService()));
        lenient()
            .when(subscriptionRepository.search(any(SubscriptionCriteria.class), any()))
            .thenAnswer(invocation -> {
                if (repositoryDown) {
                    throw new TechnicalException("repository down");
                }
                SubscriptionCriteria criteria = invocation.getArgument(0);
                return repositorySubscriptions
                    .stream()
                    .filter(s -> criteria.getPlans().contains(s.getPlan()))
                    .toList();
            });
        lenient()
            .when(apiKeyRepository.searchAfter(any(), any(), any(), anyInt()))
            .thenAnswer(invocation -> {
                ApiKeyCriteria criteria = invocation.getArgument(0);
                return repositoryApiKeys
                    .stream()
                    .filter(k -> k.getSubscriptions().stream().anyMatch(criteria.getSubscriptions()::contains))
                    .toList();
            });
    }

    @AfterEach
    void tearDown() {
        syncFetcherExecutor.shutdownNow();
        syncDeployerExecutor.shutdownNow();
    }

    @Test
    void should_resolve_a_shared_api_key_to_the_subscription_of_the_new_plan_after_the_old_plan_is_removed() {
        Subscription subscription1 = repositorySubscription("subscription-1", "plan-1");
        repositorySubscriptions.add(subscription1);
        repositoryApiKeys.add(sharedKey("subscription-1"));
        deploy("plan-1");
        assertThat(apiKeyService.getByApiAndKey(MEMBER_API_ID, SHARED_KEY)).hasValueSatisfying(apiKey ->
            assertThat(apiKey.getSubscription()).isEqualTo("subscription-1")
        );

        // plan-1 is closed and removed from the product: its subscription is closed in the repository, but the
        // subscription sync drops that event as plan-1 is no longer deployed.
        subscription1.setStatus(Subscription.Status.CLOSED);
        deploy("plan-2");

        assertThat(subscriptionService.getById("subscription-1")).isEmpty();
        assertThat(apiKeyService.getByApiAndKey(MEMBER_API_ID, SHARED_KEY)).isEmpty();

        Subscription subscription2 = repositorySubscription("subscription-2", "plan-2");
        subscriptionMapper.to(subscription2).forEach(subscriptionService::register);
        synchronizeSharedKey("subscription-2", "subscription-1");

        assertThat(
            subscriptionService.getByApiAndSecurityToken(MEMBER_API_ID, SecurityToken.forApiKey(SHARED_KEY), "plan-2")
        ).hasValueSatisfying(subscription -> assertThat(subscription.getId()).isEqualTo("subscription-2"));
        assertThat(subscriptionService.getById("subscription-1")).isEmpty();
    }

    @Test
    void should_keep_the_subscriptions_and_api_keys_of_the_plans_a_redeployment_keeps() {
        repositorySubscriptions.add(repositorySubscription("subscription-1", "plan-1"));
        repositorySubscriptions.add(repositorySubscription("subscription-2", "plan-2"));
        repositoryApiKeys.add(sharedKey("subscription-2"));
        deploy("plan-1", "plan-2");

        deploy("plan-2");

        assertThat(subscriptionService.getById("subscription-1")).isEmpty();
        assertThat(subscriptionService.getById("subscription-2")).isPresent();
        assertThat(
            subscriptionService.getByApiAndSecurityToken(MEMBER_API_ID, SecurityToken.forApiKey(SHARED_KEY), "plan-2")
        ).hasValueSatisfying(subscription -> assertThat(subscription.getId()).isEqualTo("subscription-2"));
    }

    @Test
    void should_evict_the_removed_plan_from_an_api_the_same_redeployment_removes_and_keep_that_api_own_plan() {
        memberApiIds = Set.of(MEMBER_API_ID, OTHER_API_ID);
        repositorySubscriptions.add(repositorySubscription("subscription-1", "plan-1"));
        repositoryApiKeys.add(sharedKey("subscription-1"));
        deploy("plan-1");
        var ownPlanSubscription = ownPlanSubscription();
        subscriptionService.register(ownPlanSubscription);
        apiKeyService.register(ownPlanApiKey());
        assertThat(apiKeyService.getByApiAndKey(OTHER_API_ID, SHARED_KEY)).isPresent();

        // api-2 and plan-1 both leave the product in the same redeployment.
        memberApiIds = Set.of(MEMBER_API_ID);
        deploy("plan-2");

        assertThat(subscriptionService.getAllById("subscription-1")).isEmpty();
        assertThat(apiKeyService.getByApiAndKey(MEMBER_API_ID, SHARED_KEY)).isEmpty();
        assertThat(apiKeyService.getByApiAndKey(OTHER_API_ID, SHARED_KEY)).isEmpty();
        assertThat(subscriptionService.getAllById("own-plan-subscription")).containsExactly(ownPlanSubscription);
        assertThat(apiKeyService.getByApiAndKey(OTHER_API_ID, "own-plan-key")).isPresent();
    }

    @Test
    void should_evict_on_the_next_redeployment_the_plan_removed_by_a_redeployment_whose_load_failed() {
        repositorySubscriptions.add(repositorySubscription("subscription-1", "plan-1"));
        repositoryApiKeys.add(sharedKey("subscription-1"));
        deploy("plan-1");

        // plan-1 is removed, but loading the subscriptions of plan-2 fails: the member APIs keep serving plan-1.
        repositoryDown = true;
        apiProductDeployer.deploy(deployable("plan-2")).test().assertError(SyncException.class);
        deployedProduct = deployingProduct;
        assertThat(subscriptionService.getAllById("subscription-1")).isNotEmpty();

        // The next redeployment, without plan-1 either, evicts it.
        repositoryDown = false;
        deploy("plan-2");

        assertThat(subscriptionService.getAllById("subscription-1")).isEmpty();
        assertThat(apiKeyService.getByApiAndKey(MEMBER_API_ID, SHARED_KEY)).isEmpty();
    }

    /** Deploys a new version of the product, which the manager and the registry then hold, as a deployment does. */
    private void deploy(String... plans) {
        apiProductDeployer.deploy(deployable(plans)).test().assertComplete();
        deployedProduct = deployingProduct;
    }

    private ApiProductReactorDeployable deployable(String... plans) {
        deployingProduct = product();
        return ApiProductReactorDeployable.builder()
            .syncAction(SyncAction.DEPLOY)
            .apiProductId(PRODUCT_ID)
            .reactableApiProduct(deployingProduct)
            .subscribablePlans(Set.of(plans))
            .build();
    }

    private void synchronizeSharedKey(String... subscriptions) {
        when(apiKeyFetcher.fetchLatest(1L, 2L, Set.of(ENVIRONMENT_ID))).thenReturn(Flowable.just(List.of(sharedKey(subscriptions))));

        apiKeySynchronizer.synchronize(1L, 2L, Set.of(ENVIRONMENT_ID)).test().awaitDone(5, TimeUnit.SECONDS).assertComplete();
    }

    private ReactableApiProduct product() {
        return ReactableApiProduct.builder()
            .id(PRODUCT_ID)
            .name("Product")
            .apiIds(memberApiIds)
            .environmentId(ENVIRONMENT_ID)
            .deployedAt(new Date())
            .build();
    }

    private static Subscription repositorySubscription(String id, String plan) {
        Subscription subscription = new Subscription();
        subscription.setId(id);
        subscription.setPlan(plan);
        subscription.setReferenceType(SubscriptionReferenceType.API_PRODUCT);
        subscription.setReferenceId(PRODUCT_ID);
        subscription.setEnvironmentId(ENVIRONMENT_ID);
        subscription.setApplication(APPLICATION_ID);
        subscription.setStatus(Subscription.Status.ACCEPTED);
        return subscription;
    }

    private static ApiKey sharedKey(String... subscriptions) {
        ApiKey apiKey = new ApiKey();
        apiKey.setId("key-1");
        apiKey.setKey(SHARED_KEY);
        apiKey.setApplication(APPLICATION_ID);
        apiKey.setEnvironmentId(ENVIRONMENT_ID);
        apiKey.setSubscriptions(List.of(subscriptions));
        return apiKey;
    }

    /** A subscription and its API key on a plan of api-2 itself, not of the product. */
    private static io.gravitee.gateway.api.service.Subscription ownPlanSubscription() {
        var subscription = new io.gravitee.gateway.api.service.Subscription();
        subscription.setId("own-plan-subscription");
        subscription.setApi(OTHER_API_ID);
        subscription.setPlan("own-plan");
        subscription.setApplication(APPLICATION_ID);
        subscription.setStatus("ACCEPTED");
        return subscription;
    }

    private static io.gravitee.gateway.api.service.ApiKey ownPlanApiKey() {
        return io.gravitee.gateway.api.service.ApiKey.builder()
            .id("own-plan-key")
            .key("own-plan-key")
            .api(OTHER_API_ID)
            .plan("own-plan")
            .subscription("own-plan-subscription")
            .application(APPLICATION_ID)
            .active(true)
            .build();
    }

    private static ThreadPoolExecutor newExecutor() {
        return new ThreadPoolExecutor(1, 1, 15L, TimeUnit.SECONDS, new LinkedBlockingQueue<>());
    }
}
