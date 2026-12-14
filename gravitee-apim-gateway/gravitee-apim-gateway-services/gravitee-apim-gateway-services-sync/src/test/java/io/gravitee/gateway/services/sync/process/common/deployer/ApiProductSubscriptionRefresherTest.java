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
package io.gravitee.gateway.services.sync.process.common.deployer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import io.gravitee.gateway.api.service.ApiKey;
import io.gravitee.gateway.api.service.Subscription;
import io.gravitee.gateway.handlers.api.services.ApiKeyCacheService;
import io.gravitee.gateway.handlers.api.services.SubscriptionCacheService;
import io.gravitee.gateway.services.sync.process.common.mapper.SubscriptionMapper;
import io.gravitee.gateway.services.sync.process.common.model.SyncException;
import io.gravitee.gateway.services.sync.process.repository.mapper.ApiKeyMapper;
import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.repository.management.api.ApiKeyRepository;
import io.gravitee.repository.management.api.SubscriptionRepository;
import io.gravitee.repository.management.model.SubscriptionReferenceType;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * @author Arpit Mishra (arpit.mishra at graviteesource.com)
 * @author GraviteeSource Team
 */
@ExtendWith(MockitoExtension.class)
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class ApiProductSubscriptionRefresherTest {

    private static final String PLAN_1 = "plan-1";
    private static final String ENV_1 = "env-1";
    private static final String SUB_1 = "sub-1";
    private static final String API_1 = "api-1";
    private static final String API_2 = "api-2";
    private static final String PRODUCT_1 = "product-1";
    private static final String KEY_ID = "key-id";

    @Mock
    private SubscriptionRepository subscriptionRepository;

    @Mock
    private ApiKeyRepository apiKeyRepository;

    @Mock
    private SubscriptionMapper subscriptionMapper;

    @Mock
    private ApiKeyMapper apiKeyMapper;

    @Mock
    private SubscriptionCacheService subscriptionService;

    @Mock
    private ApiKeyCacheService apiKeyService;

    private ApiProductSubscriptionRefresher cut;

    private static final int BULK_ITEMS = 100;
    private static final int CHUNK_SIZE = 900;

    @BeforeEach
    void setUp() {
        cut = new ApiProductSubscriptionRefresher(
            subscriptionRepository,
            apiKeyRepository,
            subscriptionMapper,
            apiKeyMapper,
            subscriptionService,
            apiKeyService,
            BULK_ITEMS,
            CHUNK_SIZE
        );
    }

    @Nested
    class RefreshTest {

        @Test
        void returns_complete_when_plans_null_or_empty() throws TechnicalException {
            cut.refresh(null, Set.of(ENV_1)).test().assertComplete();
            cut.refresh(Set.of(), Set.of(ENV_1)).test().assertComplete();
            verify(subscriptionRepository, never()).search(any(), any());
        }

        @Test
        void loads_and_deploys_subscriptions() throws TechnicalException {
            var repoSub = productSubscription(SUB_1, PLAN_1, ENV_1);
            var gatewaySub = Subscription.builder().id(SUB_1).api(API_1).plan(PLAN_1).build();
            when(subscriptionRepository.search(any(), any())).thenReturn(List.of(repoSub));
            when(subscriptionMapper.to(repoSub)).thenReturn(List.of(gatewaySub));

            cut.refresh(Set.of(PLAN_1), Set.of(ENV_1)).test().assertComplete();

            verify(subscriptionService).register(gatewaySub);
        }

        @Test
        void loads_and_deploys_api_keys() throws TechnicalException {
            var repoSub = productSubscription(SUB_1, PLAN_1, ENV_1);
            var gatewaySub = Subscription.builder().id(SUB_1).api(API_1).plan(PLAN_1).build();
            var repoKey = productApiKey(KEY_ID, ENV_1, SUB_1);
            var gatewayKey = ApiKey.builder().id(KEY_ID).api(API_1).subscription(SUB_1).build();
            when(subscriptionRepository.search(any(), any())).thenReturn(List.of(repoSub));
            when(subscriptionMapper.to(repoSub)).thenReturn(List.of(gatewaySub));
            when(apiKeyRepository.searchAfter(any(), any(), any(), eq(BULK_ITEMS))).thenReturn(List.of(repoKey));
            when(apiKeyMapper.to(repoKey, gatewaySub)).thenReturn(gatewayKey);

            cut.refresh(Set.of(PLAN_1), Set.of(ENV_1)).test().assertComplete();

            verify(subscriptionService).register(gatewaySub);
            verify(apiKeyService).register(gatewayKey);
        }

        @Test
        void registers_only_the_active_mapping_of_a_shared_key_still_linked_to_a_closed_subscription() throws TechnicalException {
            var localCut = refresherWithRealApiKeyMapper();
            givenProductSubscriptions(gatewaySubscription("accepted-sub", "ACCEPTED"), gatewaySubscription("closed-sub", "CLOSED"));
            var sharedKey = productApiKey(KEY_ID, ENV_1, "accepted-sub");
            sharedKey.setSubscriptions(List.of("accepted-sub", "closed-sub"));
            when(apiKeyRepository.searchAfter(any(), any(), any(), eq(BULK_ITEMS))).thenReturn(List.of(sharedKey));

            localCut.refresh(Set.of(PLAN_1), Set.of(ENV_1)).test().assertComplete();

            ArgumentCaptor<ApiKey> registered = ArgumentCaptor.forClass(ApiKey.class);
            verify(apiKeyService).register(registered.capture());
            assertThat(registered.getValue().getSubscription()).isEqualTo("accepted-sub");
            assertThat(registered.getValue().isActive()).isTrue();
        }

        @Test
        void registers_the_inactive_mapping_of_a_key_with_no_active_one() throws TechnicalException {
            var localCut = refresherWithRealApiKeyMapper();
            givenProductSubscriptions(gatewaySubscription("paused-sub", "PAUSED"));
            var pausedKey = productApiKey(KEY_ID, ENV_1, "paused-sub");
            when(apiKeyRepository.searchAfter(any(), any(), any(), eq(BULK_ITEMS))).thenReturn(List.of(pausedKey));

            localCut.refresh(Set.of(PLAN_1), Set.of(ENV_1)).test().assertComplete();

            ArgumentCaptor<ApiKey> registered = ArgumentCaptor.forClass(ApiKey.class);
            verify(apiKeyService).register(registered.capture());
            assertThat(registered.getValue().getSubscription()).isEqualTo("paused-sub");
            assertThat(registered.getValue().isActive()).isFalse();
        }

        @Test
        void does_not_register_the_closed_mapping_of_a_shared_key_whose_accepted_subscription_is_not_reloaded() throws TechnicalException {
            var localCut = refresherWithRealApiKeyMapper();
            givenProductSubscriptions(gatewaySubscription("closed-sub", "CLOSED"));
            when(subscriptionService.getAllById("accepted-sub")).thenReturn(List.of(gatewaySubscription("accepted-sub", "ACCEPTED")));
            var sharedKey = productApiKey(KEY_ID, ENV_1, "accepted-sub");
            sharedKey.setSubscriptions(List.of("accepted-sub", "closed-sub"));
            when(apiKeyRepository.searchAfter(any(), any(), any(), eq(BULK_ITEMS))).thenReturn(List.of(sharedKey));

            localCut.refresh(Set.of(PLAN_1), Set.of(ENV_1)).test().assertComplete();

            verify(apiKeyService, never()).register(any());
        }

        @Test
        void does_not_register_the_closed_mapping_on_any_member_api_when_the_accepted_subscription_is_not_reloaded()
            throws TechnicalException {
            var localCut = refresherWithRealApiKeyMapper();
            var closedSubscription = productSubscription("closed-sub", PLAN_1, ENV_1);
            when(subscriptionRepository.search(any(), any())).thenReturn(List.of(closedSubscription));
            when(subscriptionMapper.to(closedSubscription)).thenReturn(
                List.of(gatewaySubscription("closed-sub", "CLOSED", API_1), gatewaySubscription("closed-sub", "CLOSED", API_2))
            );
            when(subscriptionService.getAllById("accepted-sub")).thenReturn(
                List.of(gatewaySubscription("accepted-sub", "ACCEPTED", API_1), gatewaySubscription("accepted-sub", "ACCEPTED", API_2))
            );
            var sharedKey = productApiKey(KEY_ID, ENV_1, "accepted-sub");
            sharedKey.setSubscriptions(List.of("accepted-sub", "closed-sub"));
            when(apiKeyRepository.searchAfter(any(), any(), any(), eq(BULK_ITEMS))).thenReturn(List.of(sharedKey));

            localCut.refresh(Set.of(PLAN_1), Set.of(ENV_1)).test().assertComplete();

            verify(apiKeyService, never()).register(any());
        }

        @Test
        void registers_the_closed_mapping_of_a_revoked_shared_key_whose_accepted_subscription_is_not_reloaded() throws TechnicalException {
            var localCut = refresherWithRealApiKeyMapper();
            givenProductSubscriptions(gatewaySubscription("closed-sub", "CLOSED"));
            lenient()
                .when(subscriptionService.getAllById("accepted-sub"))
                .thenReturn(List.of(gatewaySubscription("accepted-sub", "ACCEPTED")));
            var revokedKey = productApiKey(KEY_ID, ENV_1, "accepted-sub");
            revokedKey.setSubscriptions(List.of("accepted-sub", "closed-sub"));
            revokedKey.setRevoked(true);
            when(apiKeyRepository.searchAfter(any(), any(), any(), eq(BULK_ITEMS))).thenReturn(List.of(revokedKey));

            localCut.refresh(Set.of(PLAN_1), Set.of(ENV_1)).test().assertComplete();

            ArgumentCaptor<ApiKey> registered = ArgumentCaptor.forClass(ApiKey.class);
            verify(apiKeyService).register(registered.capture());
            assertThat(registered.getValue().getSubscription()).isEqualTo("closed-sub");
            assertThat(registered.getValue().isRevoked()).isTrue();
        }

        @Test
        void registers_the_closed_mapping_of_a_shared_key_whose_other_subscription_is_not_cached() throws TechnicalException {
            var localCut = refresherWithRealApiKeyMapper();
            givenProductSubscriptions(gatewaySubscription("closed-sub", "CLOSED"));
            var sharedKey = productApiKey(KEY_ID, ENV_1, "paused-sub");
            sharedKey.setSubscriptions(List.of("paused-sub", "closed-sub"));
            when(apiKeyRepository.searchAfter(any(), any(), any(), eq(BULK_ITEMS))).thenReturn(List.of(sharedKey));

            localCut.refresh(Set.of(PLAN_1), Set.of(ENV_1)).test().assertComplete();

            ArgumentCaptor<ApiKey> registered = ArgumentCaptor.forClass(ApiKey.class);
            verify(apiKeyService).register(registered.capture());
            assertThat(registered.getValue().getSubscription()).isEqualTo("closed-sub");
            assertThat(registered.getValue().isActive()).isFalse();
        }

        @Test
        void does_not_call_api_key_repository_when_no_subscriptions() throws TechnicalException {
            when(subscriptionRepository.search(any(), any())).thenReturn(List.of());

            cut.refresh(Set.of(PLAN_1), Set.of(ENV_1)).test().assertComplete();

            verify(subscriptionRepository).search(any(), any());
            verify(apiKeyRepository, never()).searchAfter(any(), any(), any(), any(int.class));
        }

        @Test
        void chunks_subscriptions_in_list_and_dedups_federated_keys_across_chunks() throws TechnicalException {
            // 5 subscription ids → 2 chunks of size 3 (last chunk has 2). A federated api key tied
            // to subscriptions across both chunks must be processed exactly once (its mapped
            // gateway keys still produced — one per matched subscription).
            var localCut = new ApiProductSubscriptionRefresher(
                subscriptionRepository,
                apiKeyRepository,
                subscriptionMapper,
                apiKeyMapper,
                subscriptionService,
                apiKeyService,
                BULK_ITEMS,
                3 // small chunk size to force chunking with 5 subs
            );

            var repoSubs = IntStream.range(0, 5)
                .mapToObj(i -> productSubscription("sub" + i, PLAN_1, ENV_1))
                .toList();
            when(subscriptionRepository.search(any(), any())).thenReturn(repoSubs);
            var gatewaySubs = IntStream.range(0, 5)
                .mapToObj(i -> Subscription.builder().id("sub" + i).api(API_1).plan(PLAN_1).build())
                .toList();
            for (int i = 0; i < 5; i++) {
                when(subscriptionMapper.to(repoSubs.get(i))).thenReturn(List.of(gatewaySubs.get(i)));
            }

            // Federated key tied to sub0 (chunk 0) AND sub3 (chunk 1). With sorted IDs the chunks
            // are deterministic: [sub0,sub1,sub2] and [sub3,sub4].
            var federated = productApiKey("federated-key", ENV_1, "sub0");
            federated.setSubscriptions(List.of("sub0", "sub3"));
            var chunk1Only = productApiKey("k-chunk1", ENV_1, "sub4");

            when(apiKeyRepository.searchAfter(any(), any(), any(), eq(BULK_ITEMS))).thenAnswer(invocation -> {
                var criteria = (io.gravitee.repository.management.api.search.ApiKeyCriteria) invocation.getArgument(0);
                if (criteria.getSubscriptions() != null && criteria.getSubscriptions().contains("sub0")) {
                    return List.of(federated);
                }
                if (criteria.getSubscriptions() != null && criteria.getSubscriptions().contains("sub3")) {
                    return List.of(federated, chunk1Only);
                }
                return List.of();
            });
            // Each (repoKey, gatewaySub) pair maps to a distinct gateway ApiKey.
            when(apiKeyMapper.to(federated, gatewaySubs.get(0))).thenReturn(
                ApiKey.builder().id("k-fed-sub0").api(API_1).subscription("sub0").build()
            );
            when(apiKeyMapper.to(federated, gatewaySubs.get(3))).thenReturn(
                ApiKey.builder().id("k-fed-sub3").api(API_1).subscription("sub3").build()
            );
            when(apiKeyMapper.to(chunk1Only, gatewaySubs.get(4))).thenReturn(
                ApiKey.builder().id("k-chunk1-sub4").api(API_1).subscription("sub4").build()
            );

            localCut.refresh(Set.of(PLAN_1), Set.of(ENV_1)).test().assertComplete();

            // With dedup: federated processed once → emits 2 mapped keys (sub0, sub3) + chunk1Only's 1 = 3 register calls.
            // Without dedup: federated processed in both chunks → 4 federated mappings + 1 chunk1Only = 5 register calls.
            verify(apiKeyService, org.mockito.Mockito.times(3)).register(any(ApiKey.class));
        }

        @Test
        void throws_when_repository_fails() throws TechnicalException {
            when(subscriptionRepository.search(any(), any())).thenThrow(new TechnicalException("DB error"));

            var thrown = catchThrowable(() -> cut.refresh(Set.of(PLAN_1), Set.of(ENV_1)).blockingAwait());

            assertThat(thrown)
                .isInstanceOf(SyncException.class)
                .hasMessageContaining("Error occurred when refreshing subscriptions for API Product");
            assertThat(thrown.getCause().getCause()).isInstanceOf(TechnicalException.class);
        }
    }

    @Nested
    class UnregisterRemovedApisTest {

        @Test
        void returns_complete_when_removedApiIds_null_or_empty() throws TechnicalException {
            cut.unregisterRemovedApis(null, Set.of(PLAN_1), Set.of(ENV_1)).test().assertComplete();
            cut.unregisterRemovedApis(Set.of(), Set.of(PLAN_1), Set.of(ENV_1)).test().assertComplete();
            verify(subscriptionRepository, never()).search(any(), any());
        }

        @Test
        void returns_complete_when_plans_empty() throws TechnicalException {
            cut.unregisterRemovedApis(Set.of("api-removed"), Set.of(), Set.of(ENV_1)).test().assertComplete();
            verify(subscriptionRepository, never()).search(any(), any());
        }

        @Test
        void unregisters_subscriptions_and_api_keys_for_removed_apis() throws TechnicalException {
            var repoSub = productSubscription(SUB_1, PLAN_1, ENV_1);
            var subForRemoved = Subscription.builder().id(SUB_1).api("api-removed").plan(PLAN_1).build();
            var repoKey = productApiKey(KEY_ID, ENV_1, SUB_1);
            var gatewayKey = ApiKey.builder().id(KEY_ID).api("api-removed").subscription(SUB_1).build();

            when(subscriptionRepository.search(any(), any())).thenReturn(List.of(repoSub));
            when(subscriptionMapper.toSubscriptionForApi(repoSub, "api-removed")).thenReturn(subForRemoved);
            when(apiKeyRepository.searchAfter(any(), any(), any(), eq(BULK_ITEMS))).thenReturn(List.of(repoKey));
            when(apiKeyMapper.to(repoKey, subForRemoved)).thenReturn(gatewayKey);

            cut.unregisterRemovedApis(Set.of("api-removed"), Set.of(PLAN_1), Set.of(ENV_1)).test().assertComplete();

            verify(subscriptionService).unregister(subForRemoved);
            verify(apiKeyService).unregister(gatewayKey);
        }
    }

    @Nested
    class UnregisterRemovedPlansTest {

        @Test
        void returns_complete_when_no_plan_or_no_api_is_given() {
            cut.unregisterRemovedPlans(Set.of(API_1), Set.of()).test().assertComplete();
            cut.unregisterRemovedPlans(Set.of(), Set.of(PLAN_1)).test().assertComplete();

            verifyNoInteractions(subscriptionService, apiKeyService);
        }

        @Test
        void evicts_subscriptions_and_api_keys_of_the_removed_plans_from_every_member_api_without_hitting_the_repository()
            throws TechnicalException {
            cut.unregisterRemovedPlans(Set.of(API_1, API_2), Set.of(PLAN_1)).test().assertComplete();

            verify(subscriptionService).unregisterByApiPlans(API_1, Set.of(PLAN_1));
            verify(subscriptionService).unregisterByApiPlans(API_2, Set.of(PLAN_1));
            verify(apiKeyService).unregisterByApiPlans(API_1, Set.of(PLAN_1));
            verify(apiKeyService).unregisterByApiPlans(API_2, Set.of(PLAN_1));
            verify(subscriptionRepository, never()).search(any(), any());
            verify(apiKeyRepository, never()).searchAfter(any(), any(), any(), any(int.class));
        }

        @Test
        void keeps_evicting_the_other_cache_and_member_apis_when_one_eviction_fails() {
            doThrow(new IllegalStateException("subscription cache unavailable"))
                .when(subscriptionService)
                .unregisterByApiPlans(API_1, Set.of(PLAN_1));

            cut.unregisterRemovedPlans(new LinkedHashSet<>(List.of(API_1, API_2)), Set.of(PLAN_1)).test().assertComplete();

            verify(apiKeyService).unregisterByApiPlans(API_1, Set.of(PLAN_1));
            verify(subscriptionService).unregisterByApiPlans(API_2, Set.of(PLAN_1));
            verify(apiKeyService).unregisterByApiPlans(API_2, Set.of(PLAN_1));
        }

        @Test
        void keeps_evicting_the_other_member_apis_when_the_api_key_eviction_fails() {
            doThrow(new IllegalStateException("api key cache unavailable")).when(apiKeyService).unregisterByApiPlans(API_1, Set.of(PLAN_1));

            cut.unregisterRemovedPlans(new LinkedHashSet<>(List.of(API_1, API_2)), Set.of(PLAN_1)).test().assertComplete();

            verify(subscriptionService).unregisterByApiPlans(API_2, Set.of(PLAN_1));
            verify(apiKeyService).unregisterByApiPlans(API_2, Set.of(PLAN_1));
        }
    }

    private ApiProductSubscriptionRefresher refresherWithRealApiKeyMapper() {
        return new ApiProductSubscriptionRefresher(
            subscriptionRepository,
            apiKeyRepository,
            subscriptionMapper,
            new ApiKeyMapper(),
            subscriptionService,
            apiKeyService,
            BULK_ITEMS,
            CHUNK_SIZE
        );
    }

    private void givenProductSubscriptions(Subscription... gatewaySubscriptions) throws TechnicalException {
        List<io.gravitee.repository.management.model.Subscription> repoSubscriptions = Stream.of(gatewaySubscriptions)
            .map(subscription -> productSubscription(subscription.getId(), PLAN_1, ENV_1))
            .toList();
        when(subscriptionRepository.search(any(), any())).thenReturn(repoSubscriptions);
        for (int i = 0; i < gatewaySubscriptions.length; i++) {
            when(subscriptionMapper.to(repoSubscriptions.get(i))).thenReturn(List.of(gatewaySubscriptions[i]));
        }
    }

    private static Subscription gatewaySubscription(String id, String status) {
        return gatewaySubscription(id, status, API_1);
    }

    private static Subscription gatewaySubscription(String id, String status, String api) {
        return Subscription.builder().id(id).api(api).apiProductId(PRODUCT_1).plan(PLAN_1).status(status).build();
    }

    private static io.gravitee.repository.management.model.Subscription productSubscription(String id, String plan, String env) {
        var s = new io.gravitee.repository.management.model.Subscription();
        s.setId(id);
        s.setReferenceId("product-1");
        s.setReferenceType(SubscriptionReferenceType.API_PRODUCT);
        s.setPlan(plan);
        s.setStatus(io.gravitee.repository.management.model.Subscription.Status.ACCEPTED);
        s.setEnvironmentId(env);
        return s;
    }

    private static io.gravitee.repository.management.model.ApiKey productApiKey(String id, String env, String subscriptionId) {
        var k = new io.gravitee.repository.management.model.ApiKey();
        k.setId(id);
        k.setKey("key-" + id);
        k.setSubscriptions(List.of(subscriptionId));
        k.setEnvironmentId(env);
        return k;
    }
}
