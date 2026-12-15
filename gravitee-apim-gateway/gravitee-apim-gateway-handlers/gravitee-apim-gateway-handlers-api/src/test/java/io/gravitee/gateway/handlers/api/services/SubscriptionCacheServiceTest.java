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

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.gravitee.definition.model.v4.listener.http.HttpListener;
import io.gravitee.gateway.api.service.ApiKey;
import io.gravitee.gateway.api.service.ApiKeyService;
import io.gravitee.gateway.api.service.Subscription;
import io.gravitee.gateway.handlers.api.ReactableApiProduct;
import io.gravitee.gateway.handlers.api.manager.ApiManager;
import io.gravitee.gateway.handlers.api.registry.ApiProductRegistry;
import io.gravitee.gateway.reactive.api.policy.SecurityToken;
import io.gravitee.gateway.reactive.handlers.api.v4.Api;
import io.gravitee.gateway.reactor.ReactableApi;
import io.gravitee.gateway.security.core.SubscriptionTrustStoreLoaderManager;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.util.DigestUtils;

@ExtendWith(MockitoExtension.class)
class SubscriptionCacheServiceTest {

    private static final String PLAN_ID = "my-test-plan-id";
    private static final String API_ID = "my-test-api-id";
    private static final String SUB_ID = "my-test-subscription-id";
    private static final String API_ID_2 = "my-test-api-id-2";
    private static final String PLAN_ID_2 = "my-test-plan-id-2";
    private static final String SUB_ID_2 = "my-test-subscription-id-2";
    private static final String CLIENT_ID = "my-test-client-id";
    private static final String CLIENT_CERTIFICATE = "my-test-client-certificate";
    private static final String PRODUCT_ID = "my-test-api-product-id";

    @Mock
    private ApiKeyService apiKeyService;

    @Mock
    private SubscriptionTrustStoreLoaderManager subscriptionTrustStoreLoaderManager;

    @Mock
    private ApiManager apiManager;

    @Mock
    private ApiProductRegistry apiProductRegistry;

    private SubscriptionCacheService subscriptionService;

    @BeforeEach
    void setup() {
        subscriptionService = new SubscriptionCacheService(
            apiKeyService,
            subscriptionTrustStoreLoaderManager,
            apiManager,
            apiProductRegistry
        );
    }

    /** Makes API_ID and API_ID_2 members of PRODUCT_ID, as the registry would after a deployment. */
    private void givenProductWithMemberApis() {
        lenient().when(apiProductRegistry.getApiProductIdsForApi(API_ID)).thenReturn(Set.of(PRODUCT_ID));
        lenient().when(apiProductRegistry.getApiProductIdsForApi(API_ID_2)).thenReturn(Set.of(PRODUCT_ID));
    }

    @Nested
    class RegisterTest {

        @Test
        void should_register_subscription_with_client_certificate() {
            Subscription subscription = buildAcceptedSubscriptionWithClientCertificate(SUB_ID, API_ID, CLIENT_CERTIFICATE, PLAN_ID);
            subscriptionService.register(subscription);

            assertThat(subscriptionService.getById(SUB_ID)).isPresent().get().isEqualTo(subscription);

            // With plan key
            assertThat(subscriptionService.getByClientCertificate(subscription)).isPresent().get().isEqualTo(subscription);

            // Without plan key
            Subscription lookupWithoutPlan = buildAcceptedSubscriptionWithClientCertificate(SUB_ID, API_ID, CLIENT_CERTIFICATE, null);
            assertThat(subscriptionService.getByClientCertificate(lookupWithoutPlan)).isPresent().get().isEqualTo(subscription);

            // By api
            assertThat(subscriptionService.getByScopeId(API_ID)).containsExactly(SUB_ID);

            ArgumentCaptor<Set<String>> serversListCaptor = ArgumentCaptor.forClass(Set.class);
            verify(subscriptionTrustStoreLoaderManager).registerSubscription(eq(subscription), serversListCaptor.capture());
            assertThat(serversListCaptor.getValue()).isEmpty();
        }

        @Test
        void should_register_subscription_with_client_certificate_for_api_servers() {
            final Api api = new Api(new io.gravitee.definition.model.v4.Api());
            final HttpListener httpListener = new HttpListener();
            api.getDefinition().setListeners(List.of(httpListener));
            httpListener.setServers(List.of("server1", "server3"));
            when(apiManager.get(API_ID)).thenReturn((ReactableApi) api);
            Subscription subscription = buildAcceptedSubscriptionWithClientCertificate(SUB_ID, API_ID, CLIENT_CERTIFICATE, PLAN_ID);
            subscriptionService.register(subscription);

            assertThat(subscriptionService.getById(SUB_ID)).isPresent().get().isEqualTo(subscription);

            // With plan key
            assertThat(subscriptionService.getByClientCertificate(subscription)).isPresent().get().isEqualTo(subscription);

            // Without plan key
            Subscription lookupWithoutPlan = buildAcceptedSubscriptionWithClientCertificate(SUB_ID, API_ID, CLIENT_CERTIFICATE, null);
            assertThat(subscriptionService.getByClientCertificate(lookupWithoutPlan)).isPresent().get().isEqualTo(subscription);

            // By api
            assertThat(subscriptionService.getByScopeId(API_ID)).containsExactly(SUB_ID);

            ArgumentCaptor<Set<String>> serversListCaptor = ArgumentCaptor.forClass(Set.class);
            verify(subscriptionTrustStoreLoaderManager).registerSubscription(eq(subscription), serversListCaptor.capture());
            assertThat(serversListCaptor.getValue()).hasSize(2).contains("server1", "server3");
        }

        @Test
        void should_register_subscription_with_new_client_certificate_when_already_registered() {
            Subscription subscription = buildAcceptedSubscriptionWithClientCertificate(SUB_ID, API_ID, CLIENT_CERTIFICATE, PLAN_ID);
            subscriptionService.register(subscription);

            assertThat(subscriptionService.getById(SUB_ID)).isPresent().get().isEqualTo(subscription);

            Subscription subscriptionUpdated = buildAcceptedSubscriptionWithClientCertificate(
                SUB_ID,
                API_ID,
                "client_cert_updated",
                PLAN_ID
            );
            subscriptionService.register(subscriptionUpdated);

            assertThat(subscriptionService.getById(SUB_ID)).isPresent().get().isEqualTo(subscriptionUpdated);

            // With plan key
            assertThat(subscriptionService.getByClientCertificate(subscriptionUpdated)).isPresent().get().isEqualTo(subscriptionUpdated);

            // Without plan key
            Subscription lookupWithoutPlan = buildAcceptedSubscriptionWithClientCertificate(SUB_ID, API_ID, "client_cert_updated", null);
            assertThat(subscriptionService.getByClientCertificate(lookupWithoutPlan)).isPresent().get().isEqualTo(subscriptionUpdated);

            // By api
            assertThat(subscriptionService.getByScopeId(API_ID)).containsExactly(SUB_ID);
        }

        @Test
        void should_register_subscription_with_client_id() {
            Subscription subscription = buildAcceptedSubscriptionWithClientId(SUB_ID, API_ID, CLIENT_ID, PLAN_ID);
            subscriptionService.register(subscription);

            assertThat(subscriptionService.getById(SUB_ID)).isPresent().get().isEqualTo(subscription);

            // With plan key
            assertThat(subscriptionService.getByApiAndClientIdAndPlan(API_ID, CLIENT_ID, PLAN_ID))
                .isPresent()
                .get()
                .isEqualTo(subscription);

            // Without plan key
            assertThat(subscriptionService.getByApiAndClientId(API_ID, CLIENT_ID)).isPresent().get().isEqualTo(subscription);

            // By api
            assertThat(subscriptionService.getByScopeId(API_ID)).containsExactly(SUB_ID);
        }

        @Test
        void should_remove_old_plan_cache_entries_when_subscription_plan_changes_for_client_id() {
            String plan1 = "plan-1";
            String plan2 = "plan-2";

            // Register subscription on plan1
            Subscription subscription = buildAcceptedSubscriptionWithClientId(SUB_ID, API_ID, CLIENT_ID, plan1);
            subscriptionService.register(subscription);

            // Verify plan1 entry exists
            assertThat(subscriptionService.getByApiAndClientIdAndPlan(API_ID, CLIENT_ID, plan1)).isPresent();

            // Transfer: re-register same subscription with plan2
            Subscription transferred = buildAcceptedSubscriptionWithClientId(SUB_ID, API_ID, CLIENT_ID, plan2);
            subscriptionService.register(transferred);

            // Plan2 entry should exist
            assertThat(subscriptionService.getByApiAndClientIdAndPlan(API_ID, CLIENT_ID, plan2)).isPresent().get().isEqualTo(transferred);

            // Plan1 entry should be gone (stale entry removed)
            assertThat(subscriptionService.getByApiAndClientIdAndPlan(API_ID, CLIENT_ID, plan1)).isEmpty();

            // Subscription by ID should return the transferred subscription
            assertThat(subscriptionService.getById(SUB_ID)).isPresent().get().isEqualTo(transferred);
        }

        @Test
        void should_remove_old_plan_cache_entries_when_subscription_plan_changes_for_client_certificate() {
            String plan1 = "plan-1";
            String plan2 = "plan-2";

            // Register subscription on plan1
            Subscription subscription = buildAcceptedSubscriptionWithClientCertificate(SUB_ID, API_ID, CLIENT_CERTIFICATE, plan1);
            subscriptionService.register(subscription);

            // Verify plan1 entry exists
            assertThat(subscriptionService.getByClientCertificate(subscription)).isPresent();

            // Transfer: re-register same subscription with plan2
            Subscription transferred = buildAcceptedSubscriptionWithClientCertificate(SUB_ID, API_ID, CLIENT_CERTIFICATE, plan2);
            subscriptionService.register(transferred);

            // Plan2 entry should exist
            assertThat(subscriptionService.getByClientCertificate(transferred)).isPresent().get().isEqualTo(transferred);

            // Plan1 entry should be gone (stale entry removed)
            assertThat(subscriptionService.getByClientCertificate(subscription)).isEmpty();

            // Subscription by ID should return the transferred subscription
            assertThat(subscriptionService.getById(SUB_ID)).isPresent().get().isEqualTo(transferred);
        }

        @Test
        void should_allow_close_after_plan_transfer_for_client_id() {
            String plan1 = "plan-1";
            String plan2 = "plan-2";

            // Register on plan1, then transfer to plan2
            Subscription sub1 = buildAcceptedSubscriptionWithClientId(SUB_ID, API_ID, CLIENT_ID, plan1);
            subscriptionService.register(sub1);
            Subscription sub2 = buildAcceptedSubscriptionWithClientId(SUB_ID, API_ID, CLIENT_ID, plan2);
            subscriptionService.register(sub2);

            // Close (unregister) the subscription
            subscriptionService.unregister(sub2);

            // Both plan keys should be gone
            assertThat(subscriptionService.getByApiAndClientIdAndPlan(API_ID, CLIENT_ID, plan1)).isEmpty();
            assertThat(subscriptionService.getByApiAndClientIdAndPlan(API_ID, CLIENT_ID, plan2)).isEmpty();
            assertThat(subscriptionService.getById(SUB_ID)).isEmpty();
        }

        @Test
        void should_register_subscription_with_new_client_id_when_already_registered() {
            Subscription subscription = buildAcceptedSubscriptionWithClientId(SUB_ID, API_ID, CLIENT_ID, PLAN_ID);
            subscriptionService.register(subscription);

            assertThat(subscriptionService.getById(SUB_ID)).isPresent().get().isEqualTo(subscription);

            Subscription subscriptionUpdated = buildAcceptedSubscriptionWithClientId(SUB_ID, API_ID, "client_id_updated", PLAN_ID);
            subscriptionService.register(subscriptionUpdated);

            assertThat(subscriptionService.getById(SUB_ID)).isPresent().get().isEqualTo(subscriptionUpdated);

            // With plan key
            assertThat(subscriptionService.getByApiAndClientIdAndPlan(API_ID, "client_id_updated", PLAN_ID))
                .isPresent()
                .get()
                .isEqualTo(subscriptionUpdated);

            // Without plan key
            assertThat(subscriptionService.getByApiAndClientId(API_ID, "client_id_updated"))
                .isPresent()
                .get()
                .isEqualTo(subscriptionUpdated);

            // By api
            assertThat(subscriptionService.getByScopeId(API_ID)).containsExactly(SUB_ID);
        }

        @Test
        void should_register_subscription_without_client_id() {
            Subscription subscription = buildAcceptedSubscription(SUB_ID, API_ID);
            subscriptionService.register(subscription);

            assertThat(subscriptionService.getById(SUB_ID)).isPresent().get().isEqualTo(subscription);
            assertThat(subscriptionService.getByApiAndClientIdAndPlan(API_ID, CLIENT_ID, PLAN_ID)).isEmpty();
            assertThat(subscriptionService.getByScopeId(API_ID)).containsExactly(SUB_ID);
        }

        @Test
        void should_be_idempotent_when_registering_same_subscription_twice() {
            Subscription subscription = buildAcceptedSubscriptionWithClientId(SUB_ID, API_ID, CLIENT_ID, PLAN_ID);
            subscriptionService.register(subscription);
            subscriptionService.register(subscription);

            assertThat(subscriptionService.getById(SUB_ID)).isPresent().get().isEqualTo(subscription);
            assertThat(subscriptionService.getByApiAndClientIdAndPlan(API_ID, CLIENT_ID, PLAN_ID))
                .isPresent()
                .get()
                .isEqualTo(subscription);
            assertThat(subscriptionService.getByApiAndClientId(API_ID, CLIENT_ID)).isPresent().get().isEqualTo(subscription);
        }

        @Test
        void should_cleanup_old_client_id_when_updating() {
            Subscription subscription = buildAcceptedSubscriptionWithClientId(SUB_ID, API_ID, CLIENT_ID, PLAN_ID);
            subscriptionService.register(subscription);

            Subscription updated = buildAcceptedSubscriptionWithClientId(SUB_ID, API_ID, "new-client-id", PLAN_ID);
            subscriptionService.register(updated);

            // New client ID is found
            assertThat(subscriptionService.getByApiAndClientIdAndPlan(API_ID, "new-client-id", PLAN_ID))
                .isPresent()
                .get()
                .isEqualTo(updated);
            assertThat(subscriptionService.getByApiAndClientId(API_ID, "new-client-id")).isPresent().get().isEqualTo(updated);

            // Old client ID is gone
            assertThat(subscriptionService.getByApiAndClientIdAndPlan(API_ID, CLIENT_ID, PLAN_ID)).isEmpty();
            assertThat(subscriptionService.getByApiAndClientId(API_ID, CLIENT_ID)).isEmpty();
        }

        @Test
        void should_register_new_cert_and_keep_old_cert_in_cache_when_updating() {
            // Note: when a cert changes, the old cert entries in cacheByClientCertificate are NOT cleaned up.
            // This is acceptable because the real security token lookup goes through
            // subscriptionTrustStoreLoaderManager.getByCertificate, not through cacheByClientCertificate.
            Subscription subscription = buildAcceptedSubscriptionWithClientCertificate(SUB_ID, API_ID, CLIENT_CERTIFICATE, PLAN_ID);
            subscriptionService.register(subscription);

            Subscription updated = buildAcceptedSubscriptionWithClientCertificate(SUB_ID, API_ID, "new-client-cert", PLAN_ID);
            subscriptionService.register(updated);

            // New cert is found
            assertThat(subscriptionService.getByClientCertificate(updated)).isPresent().get().isEqualTo(updated);
            Subscription lookupNewWithoutPlan = buildAcceptedSubscriptionWithClientCertificate(SUB_ID, API_ID, "new-client-cert", null);
            assertThat(subscriptionService.getByClientCertificate(lookupNewWithoutPlan)).isPresent().get().isEqualTo(updated);

            // getById returns the updated subscription
            assertThat(subscriptionService.getById(SUB_ID)).isPresent().get().isEqualTo(updated);

            assertThat(subscriptionService.getByClientCertificate(subscription)).isEmpty();
        }

        @Test
        void should_update_trust_store_when_subscription_transitions_to_empty_certificate() {
            // Register with a client certificate
            Subscription subscription = buildAcceptedSubscriptionWithClientCertificate(SUB_ID, API_ID, CLIENT_CERTIFICATE, PLAN_ID);
            subscriptionService.register(subscription);

            assertThat(subscriptionService.getById(SUB_ID)).isPresent();
            assertThat(subscriptionService.getByClientCertificate(subscription)).isPresent();

            // Re-register with empty string — simulates all certs expired
            Subscription updatedWithEmptyCert = buildAcceptedSubscriptionWithClientCertificate(SUB_ID, API_ID, "", PLAN_ID);
            subscriptionService.register(updatedWithEmptyCert);

            // Subscription should still be registered by ID with the new cert value
            assertThat(subscriptionService.getById(SUB_ID)).isPresent().get().isEqualTo(updatedWithEmptyCert);

            // New cert entry is present
            assertThat(subscriptionService.getByClientCertificate(updatedWithEmptyCert)).isPresent();

            // Trust store loaders should have been re-registered with the new cert
            verify(subscriptionTrustStoreLoaderManager).registerSubscription(eq(updatedWithEmptyCert), eq(Set.of()));
        }

        @Test
        void should_replace_stale_metadata_when_api_key_subscription_is_re_registered_with_updated_metadata() {
            // Simulates incremental gateway sync after a PUT /subscriptions/{id} that only changes metadata.
            // The by-id index holds exactly one entry per subscription, so the re-registration replaces
            // the previous one instead of accumulating next to it.
            Subscription initial = buildAcceptedSubscription(SUB_ID, API_ID);
            initial.setMetadata(Map.of("key", "foo"));
            initial.setEnvironmentId("env-1");
            subscriptionService.register(initial);

            Subscription updated = buildAcceptedSubscription(SUB_ID, API_ID);
            updated.setMetadata(Map.of("key", "bar"));
            updated.setEnvironmentId("env-1");
            subscriptionService.register(updated);

            // getById must return the updated subscription
            assertThat(subscriptionService.getById(SUB_ID))
                .isPresent()
                .get()
                .extracting(s -> s.getMetadata().get("key"))
                .isEqualTo("bar");

            // API key lookup path (getByApiAndId) must also return the fresh metadata
            ApiKey apiKey = new ApiKey();
            apiKey.setSubscription(SUB_ID);
            when(apiKeyService.getByApiAndKey(API_ID, "someKey")).thenReturn(Optional.of(apiKey));
            assertThat(
                subscriptionService
                    .getByApiAndSecurityToken(API_ID, SecurityToken.forApiKey("someKey"), PLAN_ID)
                    .flatMap(s -> Optional.ofNullable(s.getMetadata()))
                    .map(m -> m.get("key"))
            ).hasValue("bar");
        }

        @Test
        void should_not_register_subscription_when_subscription_is_not_accepted() {
            Subscription subscription = buildAcceptedSubscriptionWithClientId(SUB_ID, API_ID, CLIENT_ID, PLAN_ID);
            subscription.setStatus(io.gravitee.repository.management.model.Subscription.Status.CLOSED.name());

            subscriptionService.register(subscription);

            assertThat(subscriptionService.getById(SUB_ID)).isEmpty();
            assertThat(subscriptionService.getByApiAndClientIdAndPlan(API_ID, CLIENT_ID, PLAN_ID)).isEmpty();
            assertThat(subscriptionService.getByApiAndClientId(API_ID, CLIENT_ID)).isEmpty();
            assertThat(subscriptionService.getByScopeId(API_ID)).isEmpty();
        }
    }

    @Nested
    class UnregisterTest {

        @Test
        void should_unregister_subscription_with_client_certificate() {
            Subscription subscription = buildAcceptedSubscriptionWithClientCertificate(SUB_ID, API_ID, CLIENT_CERTIFICATE, PLAN_ID);
            subscriptionService.register(subscription);

            assertThat(subscriptionService.getById(SUB_ID)).isPresent().get().isEqualTo(subscription);

            subscriptionService.unregister(subscription);

            assertThat(subscriptionService.getById(SUB_ID)).isEmpty();
            assertThat(subscriptionService.getByClientCertificate(subscription)).isEmpty();
            Subscription lookupWithoutPlan = buildAcceptedSubscriptionWithClientCertificate(SUB_ID, API_ID, CLIENT_CERTIFICATE, null);
            assertThat(subscriptionService.getByClientCertificate(lookupWithoutPlan)).isEmpty();
            assertThat(subscriptionService.getByScopeId(API_ID)).isEmpty();
        }

        @Test
        void should_unregister_subscription_with_client_id() {
            Subscription subscription = buildAcceptedSubscriptionWithClientId(SUB_ID, API_ID, CLIENT_ID, PLAN_ID);
            subscriptionService.register(subscription);

            assertThat(subscriptionService.getById(SUB_ID)).isPresent().get().isEqualTo(subscription);

            subscriptionService.unregister(subscription);

            assertThat(subscriptionService.getById(SUB_ID)).isEmpty();
            assertThat(subscriptionService.getByApiAndClientIdAndPlan(API_ID, CLIENT_ID, PLAN_ID)).isEmpty();
            assertThat(subscriptionService.getByApiAndClientId(API_ID, CLIENT_ID)).isEmpty();
            assertThat(subscriptionService.getByScopeId(API_ID)).isEmpty();
        }

        @Test
        void should_do_nothing_when_unregistered_an_non_registered_subscription() {
            Subscription subscription = buildAcceptedSubscriptionWithClientId(SUB_ID, API_ID, CLIENT_ID, PLAN_ID);
            subscriptionService.unregister(subscription);

            assertThat(subscriptionService.getById(SUB_ID)).isEmpty();
            assertThat(subscriptionService.getByApiAndClientIdAndPlan(API_ID, CLIENT_ID, PLAN_ID)).isEmpty();
            assertThat(subscriptionService.getByApiAndClientId(API_ID, CLIENT_ID)).isEmpty();
            assertThat(subscriptionService.getByScopeId(API_ID)).isEmpty();
        }

        @Test
        void should_unregister_all_subscriptions_by_api() {
            for (int i = 0; i < 5; i++) {
                Subscription subscription = buildAcceptedSubscriptionWithClientId(SUB_ID + i, API_ID, CLIENT_ID, PLAN_ID);
                subscriptionService.register(subscription);
            }
            subscriptionService.unregisterByApiId(API_ID);

            assertThat(subscriptionService.getByApiAndClientIdAndPlan(API_ID, CLIENT_ID, PLAN_ID)).isEmpty();
            assertThat(subscriptionService.getByApiAndClientId(API_ID, CLIENT_ID)).isEmpty();
            assertThat(subscriptionService.getByScopeId(API_ID)).isEmpty();
        }

        @Test
        void should_only_unregister_subscriptions_client_id_for_given_api() {
            Subscription subApi1 = buildAcceptedSubscriptionWithClientId(SUB_ID, API_ID, CLIENT_ID, PLAN_ID);
            Subscription subApi2 = buildAcceptedSubscriptionWithClientId(SUB_ID_2, API_ID_2, CLIENT_ID, PLAN_ID);
            subscriptionService.register(subApi1);
            subscriptionService.register(subApi2);

            assertThat(subscriptionService.getById(SUB_ID)).isPresent();
            assertThat(subscriptionService.getByApiAndClientIdAndPlan(API_ID, CLIENT_ID, PLAN_ID)).isPresent().get().isEqualTo(subApi1);
            assertThat(subscriptionService.getByScopeId(API_ID)).isNotEmpty();

            subscriptionService.unregisterByApiId(API_ID);

            // API_ID subscriptions are gone
            assertThat(subscriptionService.getById(SUB_ID)).isEmpty();
            assertThat(subscriptionService.getByApiAndClientIdAndPlan(API_ID, CLIENT_ID, PLAN_ID)).isEmpty();
            assertThat(subscriptionService.getByScopeId(API_ID)).isEmpty();

            // API_ID_2 subscriptions are intact
            assertThat(subscriptionService.getById(SUB_ID_2)).isPresent().get().isEqualTo(subApi2);
            assertThat(subscriptionService.getByApiAndClientIdAndPlan(API_ID_2, CLIENT_ID, PLAN_ID)).isPresent().get().isEqualTo(subApi2);
            assertThat(subscriptionService.getByScopeId(API_ID_2)).isNotEmpty();
        }

        @Test
        void should_only_unregister_subscriptions_for_cert_given_api() {
            Subscription subApi1 = buildAcceptedSubscriptionWithClientCertificate(SUB_ID, API_ID, CLIENT_CERTIFICATE, PLAN_ID);
            Subscription subApi2 = buildAcceptedSubscriptionWithClientCertificate(SUB_ID_2, API_ID_2, CLIENT_CERTIFICATE, PLAN_ID);
            subscriptionService.register(subApi1);
            subscriptionService.register(subApi2);

            assertThat(subscriptionService.getById(SUB_ID)).isPresent();
            assertThat(subscriptionService.getByClientCertificate(subApi1)).isPresent().get().isEqualTo(subApi1);
            assertThat(subscriptionService.getByScopeId(API_ID)).isNotEmpty();

            subscriptionService.unregisterByApiId(API_ID);

            // API_ID subscriptions are gone
            assertThat(subscriptionService.getById(SUB_ID)).isEmpty();
            assertThat(subscriptionService.getByClientCertificate(subApi1)).isEmpty();
            assertThat(subscriptionService.getByScopeId(API_ID)).isEmpty();

            // API_ID_2 subscriptions are intact
            assertThat(subscriptionService.getById(SUB_ID_2)).isPresent().get().isEqualTo(subApi2);
            assertThat(subscriptionService.getByClientCertificate(subApi2)).isPresent().get().isEqualTo(subApi2);
            assertThat(subscriptionService.getByScopeId(API_ID_2)).isNotEmpty();
        }

        @Test
        void should_evict_subscription_when_re_registered_as_closed() {
            Subscription accepted = buildAcceptedSubscriptionWithClientId(SUB_ID, API_ID, CLIENT_ID, PLAN_ID);
            subscriptionService.register(accepted);
            assertThat(subscriptionService.getById(SUB_ID)).isPresent();

            // Re-register the same subscription as CLOSED
            subscriptionService.unregister(accepted);

            assertThat(subscriptionService.getById(SUB_ID)).isEmpty();
            assertThat(subscriptionService.getByApiAndClientIdAndPlan(API_ID, CLIENT_ID, PLAN_ID)).isEmpty();
            assertThat(subscriptionService.getByApiAndClientId(API_ID, CLIENT_ID)).isEmpty();
            assertThat(subscriptionService.getByScopeId(API_ID)).isEmpty();
        }

        @Test
        void should_evict_stale_client_id_when_unregister_candidate_has_different_client_id() {
            // Register with current clientId
            Subscription registered = buildAcceptedSubscriptionWithClientId(SUB_ID, API_ID, "clientId-current", PLAN_ID);
            subscriptionService.register(registered);

            // An unregister event arrives carrying the old clientId (credential was rotated before this event)
            Subscription staleCandidate = buildAcceptedSubscriptionWithClientId(SUB_ID, API_ID, "clientId-old", PLAN_ID);
            subscriptionService.unregister(staleCandidate);

            // The subscription is removed
            assertThat(subscriptionService.getById(SUB_ID)).isEmpty();
            // Both the current and the stale client-id keys are gone
            assertThat(subscriptionService.getByApiAndClientIdAndPlan(API_ID, "clientId-current", PLAN_ID)).isEmpty();
            assertThat(subscriptionService.getByApiAndClientIdAndPlan(API_ID, "clientId-old", PLAN_ID)).isEmpty();
        }
    }

    @Nested
    class UnregisterByApiPlansTest {

        @Test
        void should_unregister_subscriptions_of_the_given_plans_and_keep_the_others() {
            Subscription removedPlanSubscription = buildAcceptedSubscriptionWithClientId(SUB_ID, API_ID, CLIENT_ID, PLAN_ID);
            Subscription keptPlanSubscription = buildAcceptedSubscriptionWithClientId(SUB_ID_2, API_ID, "other-client-id", PLAN_ID_2);
            subscriptionService.register(removedPlanSubscription);
            subscriptionService.register(keptPlanSubscription);

            subscriptionService.unregisterByApiPlans(API_ID, Set.of(PLAN_ID));

            assertThat(subscriptionService.getById(SUB_ID)).isEmpty();
            assertThat(subscriptionService.getByApiAndClientIdAndPlan(API_ID, CLIENT_ID, PLAN_ID)).isEmpty();
            assertThat(subscriptionService.getByApiAndClientId(API_ID, CLIENT_ID)).isEmpty();
            assertThat(subscriptionService.getById(SUB_ID_2)).contains(keptPlanSubscription);
            assertThat(subscriptionService.getByApiAndClientIdAndPlan(API_ID, "other-client-id", PLAN_ID_2)).contains(keptPlanSubscription);
            assertThat(subscriptionService.getByScopeId(API_ID)).containsExactly(SUB_ID_2);
        }

        @Test
        void should_keep_subscriptions_of_another_api_on_the_same_plan() {
            Subscription otherApiSubscription = buildAcceptedSubscriptionWithClientId(SUB_ID_2, API_ID_2, CLIENT_ID, PLAN_ID);
            subscriptionService.register(buildAcceptedSubscriptionWithClientId(SUB_ID, API_ID, CLIENT_ID, PLAN_ID));
            subscriptionService.register(otherApiSubscription);

            subscriptionService.unregisterByApiPlans(API_ID, Set.of(PLAN_ID));

            assertThat(subscriptionService.getById(SUB_ID)).isEmpty();
            assertThat(subscriptionService.getById(SUB_ID_2)).contains(otherApiSubscription);
            assertThat(subscriptionService.getByApiAndClientIdAndPlan(API_ID_2, CLIENT_ID, PLAN_ID)).contains(otherApiSubscription);
        }

        @Test
        void should_unregister_certificate_subscription_of_a_removed_plan_from_trust_store() {
            Subscription subscription = buildAcceptedSubscriptionWithClientCertificate(SUB_ID, API_ID, CLIENT_CERTIFICATE, PLAN_ID);
            subscriptionService.register(subscription);

            subscriptionService.unregisterByApiPlans(API_ID, Set.of(PLAN_ID));

            verify(subscriptionTrustStoreLoaderManager).unregisterSubscription(subscription);
            assertThat(subscriptionService.getByClientCertificate(subscription)).isEmpty();
        }

        @Test
        void should_keep_subscriptions_without_plan() {
            Subscription subscriptionWithoutPlan = buildAcceptedSubscriptionWithClientId(SUB_ID, API_ID, CLIENT_ID, null);
            subscriptionService.register(subscriptionWithoutPlan);

            subscriptionService.unregisterByApiPlans(API_ID, Set.of(PLAN_ID));

            assertThat(subscriptionService.getById(SUB_ID)).contains(subscriptionWithoutPlan);
            assertThat(subscriptionService.getByScopeId(API_ID)).containsExactly(SUB_ID);
        }

        @Test
        void should_keep_a_subscription_moved_to_another_scope_after_the_api_scope_was_read() {
            Subscription productSubscription = movedToProductScopeAfterApiScopeWasRead();

            subscriptionService.unregisterByApiPlans(API_ID, Set.of(PLAN_ID));

            assertThat(subscriptionService.getById(SUB_ID)).contains(productSubscription);
            assertThat(subscriptionService.getByScopeId("product-1")).containsExactly(SUB_ID);
        }

        @Test
        void should_keep_a_subscription_moved_to_another_scope_when_unregistering_the_api() {
            Subscription productSubscription = movedToProductScopeAfterApiScopeWasRead();

            subscriptionService.unregisterByApiId(API_ID);

            assertThat(subscriptionService.getById(SUB_ID)).contains(productSubscription);
            assertThat(subscriptionService.getByScopeId("product-1")).containsExactly(SUB_ID);
        }

        /**
         * Leaves the subscription id in the API scope index while the cached subscription belongs to an API Product, as
         * when the subscription is re-registered under the product between the read of the index and the eviction.
         */
        private Subscription movedToProductScopeAfterApiScopeWasRead() {
            subscriptionService.register(buildAcceptedSubscriptionWithClientId(SUB_ID, API_ID, CLIENT_ID, PLAN_ID));
            Subscription productSubscription = buildAcceptedSubscriptionWithClientId(SUB_ID, API_ID, CLIENT_ID, PLAN_ID);
            productSubscription.setApiProductId("product-1");
            subscriptionService.register(productSubscription);
            subscriptionService.updateCacheIdsByScope(API_ID, SUB_ID);
            return productSubscription;
        }

        @Test
        void should_do_nothing_when_the_api_has_no_subscription() {
            subscriptionService.unregisterByApiPlans(API_ID, Set.of(PLAN_ID));

            assertThat(subscriptionService.getByScopeId(API_ID)).isEmpty();
        }
    }

    @Nested
    class UnregisterByApiProductPlansTest {

        @Test
        void should_unregister_subscriptions_of_the_given_plans_and_keep_the_other_plans_of_the_product() {
            givenProductWithMemberApis();
            Subscription removedPlanSubscription = buildAcceptedProductSubscriptionWithClientId(SUB_ID, PRODUCT_ID, CLIENT_ID, PLAN_ID);
            Subscription keptPlanSubscription = buildAcceptedProductSubscriptionWithClientId(
                SUB_ID_2,
                PRODUCT_ID,
                "other-client-id",
                PLAN_ID_2
            );
            subscriptionService.register(removedPlanSubscription);
            subscriptionService.register(keptPlanSubscription);

            subscriptionService.unregisterByApiProductPlans(PRODUCT_ID, Set.of(PLAN_ID));

            assertThat(subscriptionService.getById(SUB_ID)).isEmpty();
            assertThat(subscriptionService.getByApiAndClientIdAndPlan(API_ID, CLIENT_ID, PLAN_ID)).isEmpty();
            assertThat(subscriptionService.getByApiAndClientId(API_ID, CLIENT_ID)).isEmpty();
            assertThat(subscriptionService.getById(SUB_ID_2)).contains(keptPlanSubscription);
            assertThat(subscriptionService.getByApiAndClientIdAndPlan(API_ID, "other-client-id", PLAN_ID_2)).contains(keptPlanSubscription);
            assertThat(subscriptionService.getByScopeId(PRODUCT_ID)).containsExactly(SUB_ID_2);
        }

        @Test
        void should_keep_the_subscriptions_of_a_member_api_on_the_same_plan_and_client() {
            givenProductWithMemberApis();
            Subscription apiSubscription = buildAcceptedSubscriptionWithClientId(SUB_ID_2, API_ID, CLIENT_ID, PLAN_ID);
            subscriptionService.register(buildAcceptedProductSubscriptionWithClientId(SUB_ID, PRODUCT_ID, CLIENT_ID, PLAN_ID));
            subscriptionService.register(apiSubscription);

            subscriptionService.unregisterByApiProductPlans(PRODUCT_ID, Set.of(PLAN_ID));

            assertThat(subscriptionService.getById(SUB_ID)).isEmpty();
            assertThat(subscriptionService.getById(SUB_ID_2)).contains(apiSubscription);
            assertThat(subscriptionService.getByApiAndClientIdAndPlan(API_ID, CLIENT_ID, PLAN_ID)).contains(apiSubscription);
            assertThat(subscriptionService.getByScopeId(API_ID)).containsExactly(SUB_ID_2);
        }

        @Test
        void should_unregister_certificate_subscription_of_a_removed_plan_from_trust_store() {
            Subscription subscription = buildAcceptedProductSubscriptionWithClientCertificate(
                SUB_ID,
                PRODUCT_ID,
                CLIENT_CERTIFICATE,
                PLAN_ID
            );
            subscriptionService.register(subscription);

            subscriptionService.unregisterByApiProductPlans(PRODUCT_ID, Set.of(PLAN_ID));

            verify(subscriptionTrustStoreLoaderManager).unregisterSubscription(subscription);
            assertThat(subscriptionService.getByClientCertificate(subscription)).isEmpty();
            assertThat(subscriptionService.getByScopeId(PRODUCT_ID)).isEmpty();
        }

        @Test
        void should_keep_every_subscription_when_no_plan_is_given() {
            Subscription subscription = buildAcceptedProductSubscriptionWithClientId(SUB_ID, PRODUCT_ID, CLIENT_ID, PLAN_ID);
            subscriptionService.register(subscription);

            subscriptionService.unregisterByApiProductPlans(PRODUCT_ID, Set.of());

            assertThat(subscriptionService.getById(SUB_ID)).contains(subscription);
        }

        @Test
        void should_do_nothing_when_the_product_has_no_subscription() {
            subscriptionService.unregisterByApiProductPlans(PRODUCT_ID, Set.of(PLAN_ID));

            assertThat(subscriptionService.getByScopeId(PRODUCT_ID)).isEmpty();
        }
    }

    @Nested
    class GetTest {

        @Test
        void should_get_subscriptions_by_id() {
            Subscription subscription = buildAcceptedSubscription(SUB_ID, API_ID);
            subscriptionService.register(subscription);

            Optional<Subscription> subscriptionOpt = subscriptionService.getById(SUB_ID);
            assertThat(subscriptionOpt).contains(subscription);
        }

        @Test
        void should_get_subscriptions_by_client_id() {
            Subscription subscription = buildAcceptedSubscriptionWithClientId(SUB_ID, API_ID, CLIENT_ID, PLAN_ID);
            subscriptionService.register(subscription);

            Optional<Subscription> subscriptionOpt = subscriptionService.getByApiAndClientIdAndPlan(API_ID, CLIENT_ID, PLAN_ID);
            assertThat(subscriptionOpt).contains(subscription);
        }

        @Test
        void should_get_subscription_by_api_id_and_apiKey() {
            Subscription subscription = buildAcceptedSubscriptionWithClientId(SUB_ID, API_ID, CLIENT_ID, PLAN_ID);
            subscriptionService.register(subscription);
            SecurityToken securityToken = SecurityToken.forApiKey("apiKeyValue");
            ApiKey apiKey = new ApiKey();
            apiKey.setSubscription(SUB_ID);
            when(apiKeyService.getByApiAndKey(API_ID, "apiKeyValue")).thenReturn(Optional.of(apiKey));

            Optional<Subscription> subscriptionOpt = subscriptionService.getByApiAndSecurityToken(API_ID, securityToken, PLAN_ID);
            assertThat(subscriptionOpt).contains(subscription);
        }

        @Test
        void should_get_subscription_by_api_id_and_md5_apiKey() {
            Subscription subscription = buildAcceptedSubscriptionWithClientId(SUB_ID, API_ID, CLIENT_ID, PLAN_ID);
            subscriptionService.register(subscription);
            String md5ApiKeyValue = DigestUtils.md5DigestAsHex("apiKeyValue".getBytes());
            SecurityToken securityToken = SecurityToken.forMD5ApiKey(md5ApiKeyValue);
            ApiKey apiKey = new ApiKey();
            apiKey.setSubscription(SUB_ID);
            when(apiKeyService.getByApiAndMd5Key(API_ID, md5ApiKeyValue)).thenReturn(Optional.of(apiKey));

            Optional<Subscription> subscriptionOpt = subscriptionService.getByApiAndSecurityToken(API_ID, securityToken, PLAN_ID);
            assertThat(subscriptionOpt).contains(subscription);
        }

        @Test
        void should_get_subscription_by_api_id_and_clientCertificate() {
            Subscription subscription = buildAcceptedSubscriptionWithClientCertificate(SUB_ID, API_ID, CLIENT_CERTIFICATE, PLAN_ID);
            subscriptionService.register(subscription);
            SecurityToken securityToken = SecurityToken.forClientCertificate(CLIENT_CERTIFICATE);
            when(subscriptionTrustStoreLoaderManager.getByCertificate(API_ID, PLAN_ID, CLIENT_CERTIFICATE)).thenReturn(
                Optional.of(subscription)
            );

            Optional<Subscription> subscriptionOpt = subscriptionService.getByApiAndSecurityToken(API_ID, securityToken, PLAN_ID);
            assertThat(subscriptionOpt).contains(subscription);
        }

        @Test
        void should_not_get_subscription_by_api_id_without_apiKey() {
            Subscription subscription = buildAcceptedSubscriptionWithClientId(SUB_ID, API_ID, CLIENT_ID, PLAN_ID);
            subscriptionService.register(subscription);
            SecurityToken securityToken = SecurityToken.forApiKey("apiKeyValue");
            when(apiKeyService.getByApiAndKey(API_ID, "apiKeyValue")).thenReturn(Optional.empty());

            Optional<Subscription> subscriptionOpt = subscriptionService.getByApiAndSecurityToken(API_ID, securityToken, PLAN_ID);
            assertThat(subscriptionOpt).isEmpty();
        }

        @Test
        void should_get_subscription_by_api_id_and_clientId() {
            Subscription subscription = buildAcceptedSubscriptionWithClientId(SUB_ID, API_ID, CLIENT_ID, PLAN_ID);
            subscriptionService.register(subscription);
            SecurityToken securityToken = SecurityToken.forClientId(CLIENT_ID);
            Optional<Subscription> subscriptionOpt = subscriptionService.getByApiAndSecurityToken(API_ID, securityToken, PLAN_ID);
            assertThat(subscriptionOpt).contains(subscription);
        }

        @Test
        void should_not_get_subscription_by_api_id_and_unknown_security_token() {
            Subscription subscription = buildAcceptedSubscriptionWithClientId(SUB_ID, API_ID, CLIENT_ID, PLAN_ID);
            subscriptionService.register(subscription);
            SecurityToken securityToken = SecurityToken.builder().tokenValue("unknown").tokenType("unknown").build();
            Optional<Subscription> subscriptionOpt = subscriptionService.getByApiAndSecurityToken(API_ID, securityToken, PLAN_ID);
            assertThat(subscriptionOpt).isEmpty();
        }

        @Test
        void should_not_get_subscription_of_another_api_with_the_same_client_id() {
            Subscription subApi1 = buildAcceptedSubscriptionWithClientId(SUB_ID, API_ID, CLIENT_ID, PLAN_ID);
            Subscription subApi2 = buildAcceptedSubscriptionWithClientId(SUB_ID_2, API_ID_2, CLIENT_ID, PLAN_ID_2);
            subscriptionService.register(subApi1);
            subscriptionService.register(subApi2);

            assertThat(subscriptionService.getByApiAndSecurityToken(API_ID, SecurityToken.forClientId(CLIENT_ID), PLAN_ID)).contains(
                subApi1
            );
            assertThat(subscriptionService.getByApiAndSecurityToken(API_ID_2, SecurityToken.forClientId(CLIENT_ID), PLAN_ID_2)).contains(
                subApi2
            );
            assertThat(subscriptionService.getByApiAndSecurityToken(API_ID_2, SecurityToken.forClientId("unknown"), PLAN_ID_2)).isEmpty();
        }
    }

    @Nested
    class ApiProductScopeTest {

        @Test
        void should_cache_product_subscription_once_and_reach_it_from_every_member_api() {
            givenProductWithMemberApis();
            Subscription subscription = buildAcceptedProductSubscriptionWithClientId(SUB_ID, PRODUCT_ID, CLIENT_ID, PLAN_ID);
            subscriptionService.register(subscription);

            // A single entry, indexed under the product
            assertThat(subscriptionService.getByScopeId(PRODUCT_ID)).containsExactly(SUB_ID);
            assertThat(subscriptionService.getByScopeId(API_ID)).isEmpty();
            assertThat(subscriptionService.getByScopeId(API_ID_2)).isEmpty();

            // Reachable from every member API, with and without the plan
            assertThat(subscriptionService.getByApiAndClientIdAndPlan(API_ID, CLIENT_ID, PLAN_ID)).contains(subscription);
            assertThat(subscriptionService.getByApiAndClientIdAndPlan(API_ID_2, CLIENT_ID, PLAN_ID)).contains(subscription);
            assertThat(subscriptionService.getByApiAndClientId(API_ID_2, CLIENT_ID)).contains(subscription);
        }

        @Test
        void should_not_reach_product_subscription_from_an_api_outside_the_product() {
            givenProductWithMemberApis();
            subscriptionService.register(buildAcceptedProductSubscriptionWithClientId(SUB_ID, PRODUCT_ID, CLIENT_ID, PLAN_ID));

            assertThat(subscriptionService.getByApiAndClientIdAndPlan("api-outside", CLIENT_ID, PLAN_ID)).isEmpty();
        }

        @Test
        void should_resolve_product_subscription_by_api_key_from_a_member_api() {
            givenProductWithMemberApis();
            Subscription subscription = buildAcceptedProductSubscriptionWithClientId(SUB_ID, PRODUCT_ID, CLIENT_ID, PLAN_ID);
            subscriptionService.register(subscription);

            ApiKey apiKey = new ApiKey();
            apiKey.setSubscription(SUB_ID);
            when(apiKeyService.getByApiAndKey(API_ID_2, "apiKeyValue")).thenReturn(Optional.of(apiKey));

            assertThat(subscriptionService.getByApiAndSecurityToken(API_ID_2, SecurityToken.forApiKey("apiKeyValue"), PLAN_ID)).contains(
                subscription
            );
        }

        @Test
        void should_resolve_product_subscription_by_certificate_from_a_member_api() {
            givenProductWithMemberApis();
            Subscription subscription = buildAcceptedProductSubscriptionWithClientCertificate(
                SUB_ID,
                PRODUCT_ID,
                CLIENT_CERTIFICATE,
                PLAN_ID
            );
            when(subscriptionTrustStoreLoaderManager.getByCertificate(API_ID, PLAN_ID, CLIENT_CERTIFICATE)).thenReturn(Optional.empty());
            when(subscriptionTrustStoreLoaderManager.getByCertificate(PRODUCT_ID, PLAN_ID, CLIENT_CERTIFICATE)).thenReturn(
                Optional.of(subscription)
            );

            assertThat(
                subscriptionService.getByApiAndSecurityToken(API_ID, SecurityToken.forClientCertificate(CLIENT_CERTIFICATE), PLAN_ID)
            ).contains(subscription);
        }

        @Test
        void should_trust_product_certificate_on_the_servers_of_every_member_api() {
            ReactableApiProduct product = new ReactableApiProduct();
            product.setId(PRODUCT_ID);
            product.setApiIds(Set.of(API_ID, API_ID_2));
            when(apiProductRegistry.get(PRODUCT_ID, "env-1")).thenReturn(product);
            when(apiManager.get(API_ID)).thenReturn((ReactableApi) apiWithServers("server1"));
            when(apiManager.get(API_ID_2)).thenReturn((ReactableApi) apiWithServers("server2"));

            Subscription subscription = buildAcceptedProductSubscriptionWithClientCertificate(
                SUB_ID,
                PRODUCT_ID,
                CLIENT_CERTIFICATE,
                PLAN_ID
            );
            subscription.setEnvironmentId("env-1");
            subscriptionService.register(subscription);

            ArgumentCaptor<Set<String>> servers = ArgumentCaptor.forClass(Set.class);
            verify(subscriptionTrustStoreLoaderManager).registerSubscription(eq(subscription), servers.capture());
            assertThat(servers.getValue()).containsExactlyInAnyOrder("server1", "server2");
        }

        @Test
        void should_keep_product_subscription_when_a_member_api_is_undeployed() {
            givenProductWithMemberApis();
            Subscription subscription = buildAcceptedProductSubscriptionWithClientId(SUB_ID, PRODUCT_ID, CLIENT_ID, PLAN_ID);
            subscriptionService.register(subscription);

            subscriptionService.unregisterByApiId(API_ID);

            // The product's other APIs still serve it
            assertThat(subscriptionService.getById(SUB_ID)).contains(subscription);
            assertThat(subscriptionService.getByApiAndClientIdAndPlan(API_ID_2, CLIENT_ID, PLAN_ID)).contains(subscription);
        }

        @Test
        void should_evict_product_subscription_when_the_product_is_undeployed() {
            givenProductWithMemberApis();
            Subscription subscription = buildAcceptedProductSubscriptionWithClientId(SUB_ID, PRODUCT_ID, CLIENT_ID, PLAN_ID);
            subscriptionService.register(subscription);

            subscriptionService.unregisterByApiProductId(PRODUCT_ID);

            assertThat(subscriptionService.getById(SUB_ID)).isEmpty();
            assertThat(subscriptionService.getByScopeId(PRODUCT_ID)).isEmpty();
            assertThat(subscriptionService.getByApiAndClientIdAndPlan(API_ID, CLIENT_ID, PLAN_ID)).isEmpty();
            assertThat(subscriptionService.getByApiAndClientIdAndPlan(API_ID_2, CLIENT_ID, PLAN_ID)).isEmpty();
        }

        @Test
        void should_move_subscription_between_scopes_when_it_is_re_registered_on_another_scope() {
            givenProductWithMemberApis();
            subscriptionService.register(buildAcceptedSubscriptionWithClientId(SUB_ID, API_ID, CLIENT_ID, PLAN_ID));

            Subscription onProduct = buildAcceptedProductSubscriptionWithClientId(SUB_ID, PRODUCT_ID, CLIENT_ID, PLAN_ID);
            subscriptionService.register(onProduct);

            assertThat(subscriptionService.getByScopeId(API_ID)).isEmpty();
            assertThat(subscriptionService.getByScopeId(PRODUCT_ID)).containsExactly(SUB_ID);
            assertThat(subscriptionService.getById(SUB_ID)).contains(onProduct);
        }
    }

    @Nested
    class CredentialTransitionTest {

        @Test
        void should_evict_client_id_keys_when_subscription_loses_its_client_id() {
            Subscription withClientId = buildAcceptedSubscriptionWithClientId(SUB_ID, API_ID, CLIENT_ID, PLAN_ID);
            subscriptionService.register(withClientId);
            assertThat(subscriptionService.getByApiAndClientIdAndPlan(API_ID, CLIENT_ID, PLAN_ID)).isPresent();

            // Same subscription re-registered without any credential (registered by id)
            Subscription withoutCredentials = buildAcceptedSubscription(SUB_ID, API_ID);
            withoutCredentials.setPlan(PLAN_ID);
            subscriptionService.register(withoutCredentials);

            assertThat(subscriptionService.getByApiAndClientIdAndPlan(API_ID, CLIENT_ID, PLAN_ID)).isEmpty();
            assertThat(subscriptionService.getByApiAndClientId(API_ID, CLIENT_ID)).isEmpty();
            assertThat(subscriptionService.getById(SUB_ID)).isPresent();

            subscriptionService.unregisterByApiId(API_ID);
            assertThat(subscriptionService.getById(SUB_ID)).isEmpty();
            assertThat(subscriptionService.getByScopeId(API_ID)).isEmpty();
        }

        @Test
        void should_evict_certificate_keys_when_subscription_switches_to_client_id() {
            Subscription withCertificate = buildAcceptedSubscriptionWithClientCertificate(SUB_ID, API_ID, CLIENT_CERTIFICATE, PLAN_ID);
            subscriptionService.register(withCertificate);
            assertThat(subscriptionService.getByClientCertificate(withCertificate)).isPresent();

            Subscription withClientId = buildAcceptedSubscriptionWithClientId(SUB_ID, API_ID, CLIENT_ID, PLAN_ID);
            subscriptionService.register(withClientId);

            assertThat(subscriptionService.getByClientCertificate(withCertificate)).isEmpty();
            verify(subscriptionTrustStoreLoaderManager).unregisterSubscription(withCertificate);
            assertThat(subscriptionService.getByApiAndClientIdAndPlan(API_ID, CLIENT_ID, PLAN_ID)).isPresent();
        }

        @Test
        void should_evict_client_id_keys_when_subscription_switches_to_certificate() {
            Subscription withClientId = buildAcceptedSubscriptionWithClientId(SUB_ID, API_ID, CLIENT_ID, PLAN_ID);
            subscriptionService.register(withClientId);
            assertThat(subscriptionService.getByApiAndClientIdAndPlan(API_ID, CLIENT_ID, PLAN_ID)).isPresent();

            Subscription withCertificate = buildAcceptedSubscriptionWithClientCertificate(SUB_ID, API_ID, CLIENT_CERTIFICATE, PLAN_ID);
            subscriptionService.register(withCertificate);

            assertThat(subscriptionService.getByApiAndClientIdAndPlan(API_ID, CLIENT_ID, PLAN_ID)).isEmpty();
            assertThat(subscriptionService.getByClientCertificate(withCertificate)).isPresent();
        }

        @Test
        void should_unregister_certificate_subscription_from_trust_store_when_unregistering_by_api_id() {
            Subscription withCertificate = buildAcceptedSubscriptionWithClientCertificate(SUB_ID, API_ID, CLIENT_CERTIFICATE, PLAN_ID);
            subscriptionService.register(withCertificate);

            subscriptionService.unregisterByApiId(API_ID);

            verify(subscriptionTrustStoreLoaderManager).unregisterSubscription(withCertificate);
            assertThat(subscriptionService.getByClientCertificate(withCertificate)).isEmpty();
            assertThat(subscriptionService.getById(SUB_ID)).isEmpty();
        }
    }

    @Nested
    //@Disabled
    class ConcurrentUpdateTest {

        private static final int READER_COUNT = 10;

        @Test
        void should_always_find_subscription_by_either_client_id_during_update() throws Exception {
            String oldClientId = "client-old";
            String newClientId = "client-new";
            Subscription initial = buildAcceptedSubscriptionWithClientId(SUB_ID, API_ID, oldClientId, PLAN_ID);
            subscriptionService.register(initial);

            AtomicBoolean updateDone = new AtomicBoolean(false);
            AtomicBoolean foundEmpty = new AtomicBoolean(false);
            CyclicBarrier barrier = new CyclicBarrier(READER_COUNT + 1);

            try (
                ExecutorService read = Executors.newFixedThreadPool(READER_COUNT);
                ExecutorService write = Executors.newFixedThreadPool(1);
            ) {
                for (int i = 0; i < READER_COUNT; i++) {
                    read.submit(() -> {
                        barrier.await();
                        while (!updateDone.get()) {
                            Optional<Subscription> byOld = subscriptionService.getByApiAndSecurityToken(
                                API_ID,
                                SecurityToken.forClientId(oldClientId),
                                PLAN_ID
                            );
                            Optional<Subscription> byNew = subscriptionService.getByApiAndSecurityToken(
                                API_ID,
                                SecurityToken.forClientId(newClientId),
                                PLAN_ID
                            );
                            if (byOld.isEmpty() && byNew.isEmpty()) {
                                foundEmpty.set(true);
                            }
                        }
                        return null;
                    });
                }

                write.submit(() -> {
                    barrier.await();
                    Subscription updated = buildAcceptedSubscriptionWithClientId(SUB_ID, API_ID, newClientId, PLAN_ID);
                    subscriptionService.register(updated);
                    updateDone.set(true);
                    return null;
                });

                read.shutdown();
                write.shutdown();
                assertThat(read.awaitTermination(5, TimeUnit.SECONDS)).isTrue();
                assertThat(write.awaitTermination(5, TimeUnit.SECONDS)).isTrue();
            }
            assertThat(foundEmpty).describedAs("Subscription must always be reachable by at least one clientId during update").isFalse();
        }

        @Test
        void should_always_find_subscription_by_either_client_certificate_during_update() throws Exception {
            String oldCert = "cert-old";
            String newCert = "cert-new";
            Subscription initial = buildAcceptedSubscriptionWithClientCertificate(SUB_ID, API_ID, oldCert, PLAN_ID);
            subscriptionService.register(initial);

            AtomicBoolean updateDone = new AtomicBoolean(false);
            AtomicBoolean foundEmpty = new AtomicBoolean(false);
            CyclicBarrier barrier = new CyclicBarrier(READER_COUNT + 1);

            try (
                ExecutorService read = Executors.newFixedThreadPool(READER_COUNT);
                ExecutorService write = Executors.newFixedThreadPool(1);
            ) {
                for (int i = 0; i < READER_COUNT; i++) {
                    read.submit(() -> {
                        barrier.await();
                        while (!updateDone.get()) {
                            Subscription lookupOld = buildAcceptedSubscriptionWithClientCertificate(SUB_ID, API_ID, oldCert, PLAN_ID);
                            Subscription lookupNew = buildAcceptedSubscriptionWithClientCertificate(SUB_ID, API_ID, newCert, PLAN_ID);
                            Optional<Subscription> byOld = subscriptionService.getByClientCertificate(lookupOld);
                            Optional<Subscription> byNew = subscriptionService.getByClientCertificate(lookupNew);
                            if (byOld.isEmpty() && byNew.isEmpty()) {
                                foundEmpty.set(true);
                            }
                        }
                        return null;
                    });
                }

                write.submit(() -> {
                    barrier.await();
                    Subscription updated = buildAcceptedSubscriptionWithClientCertificate(SUB_ID, API_ID, newCert, PLAN_ID);
                    subscriptionService.register(updated);
                    updateDone.set(true);
                    return null;
                });

                read.shutdown();
                write.shutdown();
                assertThat(read.awaitTermination(5, TimeUnit.SECONDS)).isTrue();
                assertThat(write.awaitTermination(5, TimeUnit.SECONDS)).isTrue();
            }
            assertThat(foundEmpty)
                .describedAs("Subscription must always be reachable by at least one client certificate during update")
                .isFalse();
        }

        @Test
        void should_unregister_every_subscription_registered_concurrently_for_the_same_api() throws Exception {
            // Sync appenders register subscriptions of the same API from several threads
            // (services.sync.appender.parallelism). Every registered cache key must survive the
            // concurrent maintenance of cacheKeysByApiId so unregisterByApiId() can evict them all.
            int writerCount = 8;
            int subscriptionsPerWriter = 200;
            CyclicBarrier barrier = new CyclicBarrier(writerCount);
            List<Future<?>> futures = new ArrayList<>();
            try (ExecutorService writers = Executors.newFixedThreadPool(writerCount)) {
                for (int w = 0; w < writerCount; w++) {
                    int writerId = w;
                    futures.add(
                        writers.submit(() -> {
                            barrier.await();
                            for (int i = 0; i < subscriptionsPerWriter; i++) {
                                String suffix = writerId + "-" + i;
                                subscriptionService.register(
                                    buildAcceptedSubscriptionWithClientId("sub-" + suffix, API_ID, "client-" + suffix, PLAN_ID)
                                );
                            }
                            return null;
                        })
                    );
                }
                for (Future<?> future : futures) {
                    future.get(10, TimeUnit.SECONDS);
                }
            }

            subscriptionService.unregisterByApiId(API_ID);

            for (int w = 0; w < writerCount; w++) {
                for (int i = 0; i < subscriptionsPerWriter; i++) {
                    String suffix = w + "-" + i;
                    assertThat(subscriptionService.getById("sub-" + suffix)).isEmpty();
                    assertThat(subscriptionService.getByApiAndClientIdAndPlan(API_ID, "client-" + suffix, PLAN_ID)).isEmpty();
                }
            }
            assertThat(subscriptionService.getByScopeId(API_ID)).isEmpty();
        }
    }

    private static Api apiWithServers(String... servers) {
        Api api = new Api(new io.gravitee.definition.model.v4.Api());
        HttpListener listener = new HttpListener();
        listener.setServers(List.of(servers));
        api.getDefinition().setListeners(List.of(listener));
        return api;
    }

    /** An API Product subscription carries no API of its own: the product is its scope. */
    private Subscription buildAcceptedProductSubscriptionWithClientId(String id, String productId, String clientId, String plan) {
        Subscription subscription = buildAcceptedSubscriptionWithClientId(id, null, clientId, plan);
        subscription.setApiProductId(productId);
        return subscription;
    }

    private Subscription buildAcceptedProductSubscriptionWithClientCertificate(
        String id,
        String productId,
        String clientCertificate,
        String plan
    ) {
        Subscription subscription = buildAcceptedSubscriptionWithClientCertificate(id, null, clientCertificate, plan);
        subscription.setApiProductId(productId);
        return subscription;
    }

    private Subscription buildAcceptedSubscription(String id, String apiId) {
        return buildSubscription(id, apiId, s -> {}, null, io.gravitee.repository.management.model.Subscription.Status.ACCEPTED);
    }

    private Subscription buildAcceptedSubscriptionWithClientId(String id, String apiId, String clientId, String plan) {
        return buildSubscription(
            id,
            apiId,
            s -> s.setClientId(clientId),
            plan,
            io.gravitee.repository.management.model.Subscription.Status.ACCEPTED
        );
    }

    private Subscription buildAcceptedSubscriptionWithClientCertificate(String id, String apiId, String clientCertificate, String plan) {
        return buildSubscription(
            id,
            apiId,
            s -> s.setClientCertificate(clientCertificate),
            plan,
            io.gravitee.repository.management.model.Subscription.Status.ACCEPTED
        );
    }

    private Subscription buildSubscription(
        String id,
        String api,
        Consumer<Subscription> subscriptionModifier,
        String plan,
        final io.gravitee.repository.management.model.Subscription.Status status
    ) {
        Subscription subscription = new Subscription();
        subscription.setId(id);
        subscription.setApi(api);
        subscription.setPlan(plan);
        subscriptionModifier.accept(subscription);
        subscription.setStatus(status.name());
        return subscription;
    }
}
