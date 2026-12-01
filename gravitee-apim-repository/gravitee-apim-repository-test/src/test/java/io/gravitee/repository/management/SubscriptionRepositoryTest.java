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
package io.gravitee.repository.management;

import static io.gravitee.repository.management.model.Plan.PlanSecurityType.API_KEY;
import static io.gravitee.repository.management.model.Plan.PlanSecurityType.OAUTH2;
import static io.gravitee.repository.management.model.Subscription.Status.PENDING;
import static io.gravitee.repository.utils.DateUtils.compareDate;
import static java.util.Collections.singleton;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import io.gravitee.common.data.domain.Page;
import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.repository.management.api.search.Order;
import io.gravitee.repository.management.api.search.SubscriptionCriteria;
import io.gravitee.repository.management.api.search.SubscriptionCursor;
import io.gravitee.repository.management.api.search.builder.PageableBuilder;
import io.gravitee.repository.management.api.search.builder.SortableBuilder;
import io.gravitee.repository.management.model.Subscription;
import io.gravitee.repository.management.model.SubscriptionReferenceType;
import java.util.Arrays;
import java.util.Date;
import java.util.Iterator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.Test;

/**
 * @author Nicolas GERAUD (nicolas.geraud at graviteesource.com)
 * @author GraviteeSource Team
 */
public class SubscriptionRepositoryTest extends AbstractManagementRepositoryTest {

    @Override
    protected String getTestCasesPath() {
        return "/data/subscription-tests/";
    }

    @Test
    public void shouldFindByPlan() throws TechnicalException {
        List<Subscription> subscriptions = this.subscriptionRepository.search(
            SubscriptionCriteria.builder().plans(singleton("plan1")).build()
        );

        assertNotNull(subscriptions);
        assertFalse(subscriptions.isEmpty());
        assertEquals("Subscriptions size", 1, subscriptions.size());
        final Subscription subscription = subscriptions.getFirst();
        assertEquals("Subscription id", "sub1", subscription.getId());
        assertEquals("Subscription plan", "plan1", subscription.getPlan());
        assertEquals("Subscription application", "app1", subscription.getApplication());
        assertEquals("Subscription application name", "app1 name", subscription.getApplicationName());
        assertEquals("Subscription api", "api1", subscription.getApi());
        assertEquals("Subscription reason", "reason", subscription.getReason());
        assertEquals("Subscription request", "request", subscription.getRequest());
        assertEquals("Subscription status", PENDING, subscription.getStatus());
        assertEquals("Subscription consumer status", Subscription.ConsumerStatus.STARTED, subscription.getConsumerStatus());
        assertEquals("Subscription processed by", "user1", subscription.getProcessedBy());
        assertEquals("Subscription subscribed by", "user2", subscription.getSubscribedBy());
        assertTrue("Subscription starting at", compareDate(1439022010883L, subscription.getStartingAt().getTime()));
        assertTrue("Subscription ending at", compareDate(1449022010883L, subscription.getEndingAt().getTime()));
        assertTrue("Subscription created at", compareDate(1459022010883L, subscription.getCreatedAt().getTime()));
        assertTrue("Subscription updated at", compareDate(1469022010883L, subscription.getUpdatedAt().getTime()));
        assertTrue("Subscription processed at", compareDate(1479022010883L, subscription.getProcessedAt().getTime()));
        assertTrue("Subscription paused at", compareDate(1479022010883L, subscription.getPausedAt().getTime()));
        assertTrue("Subscription consumer paused at", compareDate(1479022010883L, subscription.getConsumerPausedAt().getTime()));
        assertEquals("Subscription client id", "my-client-id", subscription.getClientId());
        assertEquals("Subscription client certficate", "my-client-certificate", subscription.getClientCertificate());
        assertTrue("Subscription GCU accepted", subscription.getGeneralConditionsAccepted());
        assertEquals("Subscription GCU content pageId", "ref", subscription.getGeneralConditionsContentPageId());
        assertEquals("Subscription GCU content revision", Integer.valueOf(2), subscription.getGeneralConditionsContentRevision());
        assertTrue("Subscription metadata", subscription.getMetadata().containsKey("key"));
        assertEquals("Subscription metadata", "value", subscription.getMetadata().get("key"));
        assertEquals("Subscription configuration", "{}", subscription.getConfiguration());
        assertEquals("Subscription type", Subscription.Type.STANDARD, subscription.getType());
        assertEquals(
            "Subscription days to expiration on last notification",
            Integer.valueOf(30),
            subscription.getDaysToExpirationOnLastNotification()
        );
    }

    @Test
    public void shouldNotFindByPlan() throws TechnicalException {
        List<Subscription> subscriptions = this.subscriptionRepository.search(
            SubscriptionCriteria.builder().plans(singleton("unknown-plan")).build()
        );

        assertNotNull(subscriptions);
        assertTrue(subscriptions.isEmpty());
    }

    @Test
    public void shouldFindByApplication() throws TechnicalException {
        List<Subscription> subscriptions = this.subscriptionRepository.search(
            SubscriptionCriteria.builder().applications(singleton("app1")).build()
        );

        assertNotNull(subscriptions);
        assertFalse(subscriptions.isEmpty());
        assertEquals("Subscriptions size", 3, subscriptions.size());
        final Iterator<Subscription> iterator = subscriptions.iterator();
        assertEquals("Subscription id", "sub3", iterator.next().getId());
        assertEquals("Subscription id", "sub4", iterator.next().getId());
        assertEquals("Subscription id", "sub1", iterator.next().getId());
    }

    @Test
    public void shoulNotFindByApplication() throws TechnicalException {
        List<Subscription> subscriptions = this.subscriptionRepository.search(
            SubscriptionCriteria.builder().applications(singleton("unknown-app")).build()
        );

        assertNotNull(subscriptions);
        assertTrue(subscriptions.isEmpty());
    }

    @Test
    public void shouldFindByEnvironment() throws TechnicalException {
        List<Subscription> subscriptions = this.subscriptionRepository.search(
            SubscriptionCriteria.builder().environments(singleton("DEFAULT")).build()
        );

        assertNotNull(subscriptions);
        assertFalse(subscriptions.isEmpty());
        assertEquals("Subscriptions size", 3, subscriptions.size());
        final Iterator<Subscription> iterator = subscriptions.iterator();
        assertEquals("Subscription id", "sub3", iterator.next().getId());
        assertEquals("Subscription id", "sub2", iterator.next().getId());
        assertEquals("Subscription id", "sub1", iterator.next().getId());
    }

    @Test
    public void shoulNotFindByEnvironment() throws TechnicalException {
        List<Subscription> subscriptions = this.subscriptionRepository.search(
            SubscriptionCriteria.builder().applications(singleton("unknown-env")).build()
        );

        assertNotNull(subscriptions);
        assertTrue(subscriptions.isEmpty());
    }

    @Test
    public void shouldFindByIds() throws TechnicalException {
        List<Subscription> subscriptions = this.subscriptionRepository.search(
            SubscriptionCriteria.builder().ids(List.of("sub1", "sub3", "sub4")).build()
        );

        assertNotNull(subscriptions);
        assertFalse(subscriptions.isEmpty());
        assertEquals("Subscriptions size", 3, subscriptions.size());
        final Iterator<Subscription> iterator = subscriptions.iterator();
        assertEquals("Subscription id", "sub3", iterator.next().getId());
        assertEquals("Subscription id", "sub4", iterator.next().getId());
        assertEquals("Subscription id", "sub1", iterator.next().getId());
    }

    @Test
    public void should_return_nothing_when_the_id_filter_is_empty() throws TechnicalException {
        List<Subscription> subscriptions = this.subscriptionRepository.search(SubscriptionCriteria.builder().ids(List.of()).build());

        assertTrue(subscriptions.isEmpty());
    }

    @Test
    public void should_not_filter_when_the_id_filter_is_null() throws TechnicalException {
        List<Subscription> unfiltered = this.subscriptionRepository.search(
            SubscriptionCriteria.builder().environments(singleton("DEFAULT")).build()
        );
        List<Subscription> withNullIds = this.subscriptionRepository.search(
            SubscriptionCriteria.builder().environments(singleton("DEFAULT")).ids(null).build()
        );

        assertFalse(unfiltered.isEmpty());
        assertEquals(unfiltered.size(), withNullIds.size());
    }

    @Test
    public void shoulNotFindByIds() throws TechnicalException {
        List<Subscription> subscriptions = this.subscriptionRepository.search(
            SubscriptionCriteria.builder().ids(singleton("unknown-subscription")).build()
        );

        assertNotNull(subscriptions);
        assertTrue(subscriptions.isEmpty());
    }

    @Test
    public void shouldFindById() throws TechnicalException {
        Optional<Subscription> optionalSubscription = this.subscriptionRepository.findById("sub1");

        assertNotNull(optionalSubscription);
        assertTrue(optionalSubscription.isPresent());
        final Subscription subscription = optionalSubscription.get();
        assertEquals("Subscription id", "sub1", subscription.getId());
        assertEquals("Subscription plan", "plan1", subscription.getPlan());
        assertEquals("Subscription application", "app1", subscription.getApplication());
        assertEquals("Subscription api", "api1", subscription.getApi());
        assertEquals("Subscription reason", "reason", subscription.getReason());
        assertEquals("Subscription status", PENDING, subscription.getStatus());
        assertEquals("Subscription processed by", "user1", subscription.getProcessedBy());
        assertEquals("Subscription subscribed by", "user2", subscription.getSubscribedBy());
        assertTrue("Subscription starting at", compareDate(1439022010883L, subscription.getStartingAt().getTime()));
        assertTrue("Subscription ending at", compareDate(1449022010883L, subscription.getEndingAt().getTime()));
        assertTrue("Subscription created at", compareDate(1459022010883L, subscription.getCreatedAt().getTime()));
        assertTrue("Subscription updated at", compareDate(1469022010883L, subscription.getUpdatedAt().getTime()));
        assertTrue("Subscription processed at", compareDate(1479022010883L, subscription.getProcessedAt().getTime()));
        assertEquals("Subscription client id", "my-client-id", subscription.getClientId());
        assertEquals("Subscription client certificate", "my-client-certificate", subscription.getClientCertificate());
    }

    @Test
    public void shouldFindByIdIn_withUnknownId() throws TechnicalException {
        List<Subscription> subscriptions = subscriptionRepository.findByIdIn(Set.of("sub1", "unknown-id"));
        assertEquals(1, subscriptions.size());
        Subscription subscription = subscriptions.getFirst();
        assertEquals("Subscription id", "sub1", subscription.getId());
        assertEquals("Subscription plan", "plan1", subscription.getPlan());
        assertEquals("Subscription application", "app1", subscription.getApplication());
        assertEquals("Subscription api", "api1", subscription.getApi());
    }

    @Test
    public void shouldFindByIdIn_withEmptyList() throws TechnicalException {
        List<Subscription> subscriptions = subscriptionRepository.findByIdIn(Set.of());
        assertEquals(0, subscriptions.size());
    }

    @Test
    public void shouldNotFindById() throws TechnicalException {
        Optional<Subscription> subscription = this.subscriptionRepository.findById("unknown-sub");

        assertNotNull(subscription);
        assertFalse(subscription.isPresent());
    }

    @Test
    public void shouldUpdate() throws TechnicalException {
        var subscription = this.subscriptionRepository.findById("sub1").orElseThrow();
        subscription.setUpdatedAt(new Date(1000000000000L));

        Subscription update = this.subscriptionRepository.update(subscription);

        assertNotNull(update);
        assertTrue(compareDate(update.getUpdatedAt(), new Date(1000000000000L)));
    }

    @Test
    public void shouldDelete() throws TechnicalException {
        this.subscriptionRepository.delete("sub2");

        Optional<Subscription> subscription = this.subscriptionRepository.findById("sub2");
        assertNotNull(subscription);
        assertFalse(subscription.isPresent());
    }

    @Test(expected = IllegalStateException.class)
    public void shouldNotUpdateUnknownSubscription() throws Exception {
        Subscription unknownSubscription = new Subscription();
        unknownSubscription.setId("unknown");
        subscriptionRepository.update(unknownSubscription);
        fail("An unknown subscription should not be updated");
    }

    @Test(expected = IllegalStateException.class)
    public void shouldNotUpdateNull() throws Exception {
        subscriptionRepository.update(null);
        fail("A null subscription should not be updated");
    }

    @Test
    public void shouldFindBetweenDates() throws TechnicalException {
        List<Subscription> subscriptions = this.subscriptionRepository.search(
            SubscriptionCriteria.builder().from(1469022010883L).to(1569022010883L).build()
        );

        assertNotNull(subscriptions);
        assertFalse(subscriptions.isEmpty());
        assertEquals("Subscriptions size", 1, subscriptions.size());
        assertEquals("Subscription id", "sub1", subscriptions.getFirst().getId());
    }

    @Test
    public void shouldFindAfterFromDate() throws TechnicalException {
        List<Subscription> subscriptions = this.subscriptionRepository.search(SubscriptionCriteria.builder().from(1469022010883L).build());

        assertEquals("Subscriptions size", 4, subscriptions.size());
        Set<String> subscriptionIds = subscriptions.stream().map(Subscription::getId).collect(Collectors.toSet());
        assertTrue("Should contain sub3", subscriptionIds.contains("sub3"));
        assertTrue("Should contain sub1", subscriptionIds.contains("sub1"));
        assertTrue("Should contain sub-api-product-1", subscriptionIds.contains("sub-api-product-1"));
        assertTrue("Should contain sub-api-product-2", subscriptionIds.contains("sub-api-product-2"));
    }

    @Test
    public void shouldFindBeforeToDate() throws TechnicalException {
        List<Subscription> subscriptions = this.subscriptionRepository.search(SubscriptionCriteria.builder().to(1569022010883L).build());

        assertEquals("Subscriptions size", 13, subscriptions.size());
        Set<String> subscriptionIds = subscriptions.stream().map(Subscription::getId).collect(Collectors.toSet());
        assertTrue(subscriptionIds.contains("sub1"));
        assertTrue(
            subscriptionIds.containsAll(
                List.of(
                    "sub-sa-1",
                    "sub-sa-2a",
                    "sub-sa-2b",
                    "sub-sa-3-a",
                    "sub-sa-3-b",
                    "sub-sa-3-c",
                    "sub-sa-3-d",
                    "sub-sa-3-e",
                    "sub-sa-4-a",
                    "sub-sa-4-b",
                    "sub-sa-4-c",
                    "sub-sa-4-d"
                )
            )
        );
    }

    @Test
    public void shouldFindBetweenDatesPageable() throws Exception {
        Page<Subscription> subscriptionPage = subscriptionRepository.search(
            SubscriptionCriteria.builder().from(1339022010883L).to(1839022010883L).build(),
            null,
            new PageableBuilder().pageNumber(0).pageSize(2).build()
        );

        assertEquals(0, subscriptionPage.getPageNumber());
        assertEquals(2, subscriptionPage.getPageElements());
        assertEquals(2, subscriptionPage.getTotalElements());

        assertEquals(2, subscriptionPage.getContent().size());
        assertEquals("sub3", subscriptionPage.getContent().get(0).getId());
        assertEquals("sub1", subscriptionPage.getContent().get(1).getId());

        subscriptionPage = subscriptionRepository.search(
            SubscriptionCriteria.builder().from(1339022010883L).to(1839022010883L).build(),
            null,
            new PageableBuilder().pageNumber(1).pageSize(2).build()
        );

        assertEquals(1, subscriptionPage.getPageNumber());
        assertEquals(0, subscriptionPage.getPageElements());
        assertEquals(2, subscriptionPage.getTotalElements());

        assertEquals(0, subscriptionPage.getContent().size());
    }

    @Test
    public void shouldFindBetweenEndingAtDates() throws TechnicalException {
        List<Subscription> subscriptions = this.subscriptionRepository.search(
            SubscriptionCriteria.builder().endingAtAfter(1449022010880L).endingAtBefore(1569022010883L).build()
        );

        assertEquals("Subscriptions size", 1, subscriptions.size());
        assertEquals("Subscription id", "sub1", subscriptions.getFirst().getId());
    }

    @Test
    public void shouldFindAfterEndingAtDate() throws TechnicalException {
        List<Subscription> subscriptions = this.subscriptionRepository.search(
            SubscriptionCriteria.builder().endingAtAfter(1449022010880L).build()
        );

        assertEquals("Subscriptions size", 1, subscriptions.size());
        assertEquals("Subscription id", "sub1", subscriptions.getFirst().getId());
    }

    @Test
    public void shouldFindAfterEndingAtDateWithoutEndingAt() throws TechnicalException {
        List<Subscription> subscriptions = this.subscriptionRepository.search(
            SubscriptionCriteria.builder().endingAtAfter(1449022010880L).includeWithoutEnd(true).build()
        );

        assertEquals("Subscriptions size", 21, subscriptions.size());
        assertTrue(
            "Subscription id",
            List.of(
                "sub3",
                "sub2",
                "sub5",
                "sub4",
                "sub1",
                "sub6",
                "sub7",
                "sub8",
                "sub-legacy-push",
                "sub-sa-1",
                "sub-sa-2a",
                "sub-sa-2b",
                "sub-sa-3-a",
                "sub-sa-3-b",
                "sub-sa-3-c",
                "sub-sa-3-d",
                "sub-sa-3-e",
                "sub-sa-4-a",
                "sub-sa-4-b",
                "sub-sa-4-c",
                "sub-sa-4-d"
            ).containsAll(subscriptions.stream().map(Subscription::getId).toList())
        );
    }

    @Test
    public void shouldFindBeforeEndingAtDate() throws TechnicalException {
        List<Subscription> subscriptions = this.subscriptionRepository.search(
            SubscriptionCriteria.builder().endingAtBefore(1569022010883L).build()
        );

        assertEquals("Subscriptions size", 3, subscriptions.size());
        Set<String> subscriptionIds = subscriptions.stream().map(Subscription::getId).collect(Collectors.toSet());
        assertTrue("Should contain sub1", subscriptionIds.contains("sub1"));
        assertTrue("Should contain sub-api-product-1", subscriptionIds.contains("sub-api-product-1"));
        assertTrue("Should contain sub-api-product-2", subscriptionIds.contains("sub-api-product-2"));
    }

    @Test
    public void shouldFindBeforeEndingAtDateIncludingWithoutEndingAt() throws TechnicalException {
        List<Subscription> subscriptions = this.subscriptionRepository.search(
            SubscriptionCriteria.builder().endingAtBefore(1569022010883L).includeWithoutEnd(true).build()
        );

        assertEquals("Subscriptions size", 23, subscriptions.size());
        Set<String> subscriptionIds = subscriptions.stream().map(Subscription::getId).collect(Collectors.toSet());
        assertTrue(
            "Should contain expected subscriptions",
            subscriptionIds.containsAll(
                List.of(
                    "sub3",
                    "sub2",
                    "sub5",
                    "sub4",
                    "sub1",
                    "sub6",
                    "sub7",
                    "sub8",
                    "sub-api-product-1",
                    "sub-api-product-2",
                    "sub-legacy-push"
                )
            )
        );
    }

    @Test
    public void shouldFindReferenceIdsOrderByNumberOfSubscriptionsDesc() throws TechnicalException {
        Set<String> ranking = this.subscriptionRepository.findReferenceIdsOrderByNumberOfSubscriptions(
            SubscriptionCriteria.builder().statuses(List.of(PENDING.name())).build(),
            Order.DESC
        );

        assertEquals("Ranking size", 1, ranking.size());
        assertEquals("Ranking", "api1", ranking.iterator().next());
    }

    @Test
    public void shouldComputeRankingByReferenceTypeAndIds() throws TechnicalException {
        Set<String> ranking = this.subscriptionRepository.findReferenceIdsOrderByNumberOfSubscriptions(
            SubscriptionCriteria.builder()
                .referenceType(SubscriptionReferenceType.API)
                .referenceIds(List.of("api1"))
                .statuses(List.of(PENDING.name()))
                .build(),
            Order.DESC
        );

        assertNotNull(ranking);
        assertEquals("Ranking size", 1, ranking.size());
        assertEquals("Ranking", "api1", ranking.iterator().next());
    }

    @Test
    public void should_search_subscriptions_including_legacy_api_field() throws TechnicalException {
        // Regression test for APIM-13150: subscriptions with api field set but no referenceId/referenceType
        // (created by old nodes during rolling upgrade from 4.10 to 4.11) must be included in results
        List<Subscription> subscriptions = this.subscriptionRepository.search(
            SubscriptionCriteria.builder().referenceIds(List.of("api1")).referenceType(SubscriptionReferenceType.API).build()
        );

        assertNotNull(subscriptions);
        Set<String> ids = subscriptions.stream().map(Subscription::getId).collect(Collectors.toSet());
        assertTrue("Should include migrated subscription (referenceId/referenceType set)", ids.contains("sub1"));
        assertTrue("Should include legacy subscription with only api field set", ids.contains("sub-legacy-push"));
    }

    @Test
    public void shouldComputeRankingByApplications() throws TechnicalException {
        Set<String> ranking = this.subscriptionRepository.findReferenceIdsOrderByNumberOfSubscriptions(
            SubscriptionCriteria.builder().applications(Arrays.asList("app1", "app2")).build(),
            Order.DESC
        );

        assertEquals("Ranking size", 2, ranking.size());
        Iterator<String> iterator = ranking.iterator();
        assertEquals("First", "app1", iterator.next());
        assertEquals("Second", "app2", iterator.next());
    }

    @Test
    public void shouldFindBySecurityType() throws TechnicalException {
        List<Subscription> subscriptions = this.subscriptionRepository.search(
            SubscriptionCriteria.builder().planSecurityTypes(List.of(API_KEY.name(), OAUTH2.name())).build()
        );

        assertNotNull(subscriptions);
        assertEquals(5, subscriptions.size());
        // Results may be in different order, so check that all expected subscriptions are present
        Set<String> subscriptionIds = subscriptions.stream().map(Subscription::getId).collect(java.util.stream.Collectors.toSet());
        assertTrue("Should contain sub5", subscriptionIds.contains("sub5"));
        assertTrue("Should contain sub4", subscriptionIds.contains("sub4"));
        assertTrue("Should contain sub1", subscriptionIds.contains("sub1"));
        assertTrue("Should contain sub-api-product-1", subscriptionIds.contains("sub-api-product-1"));
        assertTrue("Should contain sub-api-product-2", subscriptionIds.contains("sub-api-product-2"));
    }

    @Test
    public void shouldFindBySecurityTypeAndStatus() throws TechnicalException {
        List<Subscription> subscriptions = this.subscriptionRepository.search(
            SubscriptionCriteria.builder()
                .planSecurityTypes(List.of(API_KEY.name(), OAUTH2.name()))
                .statuses(List.of(PENDING.name()))
                .build()
        );

        assertNotNull(subscriptions);
        assertEquals(3, subscriptions.size());
        // Results may be in different order, so check that all expected subscriptions are present
        Set<String> subscriptionIds = subscriptions.stream().map(Subscription::getId).collect(java.util.stream.Collectors.toSet());
        assertTrue("Should contain sub1", subscriptionIds.contains("sub1"));
        assertTrue("Should contain sub4", subscriptionIds.contains("sub4"));
        assertTrue("Should contain sub-api-product-2", subscriptionIds.contains("sub-api-product-2"));
    }

    @Test
    public void shouldSearchByIdsSortedById() throws TechnicalException {
        List<Subscription> subscriptions = this.subscriptionRepository.search(
            SubscriptionCriteria.builder().ids(List.of("sub4", "sub3", "sub1")).build(),
            new SortableBuilder().order(Order.ASC).field("id").build()
        );

        assertNotNull(subscriptions);
        assertFalse(subscriptions.isEmpty());
        assertEquals("Subscriptions size", 3, subscriptions.size());
        final Iterator<Subscription> iterator = subscriptions.iterator();
        assertEquals("Subscription id", "sub1", iterator.next().getId());
        assertEquals("Subscription id", "sub3", iterator.next().getId());
        assertEquals("Subscription id", "sub4", iterator.next().getId());
    }

    @Test
    public void shouldSearchByIdsSortedByCreated() throws TechnicalException {
        List<Subscription> subscriptions = this.subscriptionRepository.search(
            SubscriptionCriteria.builder().ids(List.of("sub4", "sub3", "sub1")).build(),
            new SortableBuilder().order(Order.ASC).field("createdAt").build()
        );

        assertNotNull(subscriptions);
        assertFalse(subscriptions.isEmpty());
        assertEquals("Subscriptions size", 3, subscriptions.size());
        final Iterator<Subscription> iterator = subscriptions.iterator();
        assertEquals("Subscription id", "sub1", iterator.next().getId());
        assertEquals("Subscription id", "sub4", iterator.next().getId());
        assertEquals("Subscription id", "sub3", iterator.next().getId());
    }

    @Test
    public void should_delete_by_environment_id() throws TechnicalException {
        List<Subscription> subscriptionsBeforeDeletion = subscriptionRepository
            .findAll()
            .stream()
            .filter(apiKey -> "ToBeDeleted".equals(apiKey.getEnvironmentId()))
            .toList();
        assertEquals(3, subscriptionsBeforeDeletion.size());

        List<String> subscriptionsIdsDeleted = subscriptionRepository.deleteByEnvironmentId("ToBeDeleted");

        assertEquals(3, subscriptionsIdsDeleted.size());
        assertEquals(
            0,
            subscriptionRepository
                .findAll()
                .stream()
                .filter(apiKey -> "ToBeDeleted".equals(apiKey.getEnvironmentId()))
                .count()
        );
    }

    @Test
    public void shouldSearchByReferenceTypeOnlyApi() throws TechnicalException {
        List<Subscription> subscriptions = this.subscriptionRepository.search(
            SubscriptionCriteria.builder().referenceType(SubscriptionReferenceType.API).build()
        );

        assertNotNull(subscriptions);
        assertFalse(subscriptions.isEmpty());
        subscriptions.forEach(sub ->
            assertTrue(
                "Each result must be API or legacy (null) referenceType",
                sub.getReferenceType() == null || sub.getReferenceType() == SubscriptionReferenceType.API
            )
        );
        Set<String> ids = subscriptions.stream().map(Subscription::getId).collect(Collectors.toSet());
        assertTrue("Should include API subscription sub1", ids.contains("sub1"));
    }

    @Test
    public void shouldSearchByReferenceTypeOnlyApiProduct() throws TechnicalException {
        List<Subscription> subscriptions = this.subscriptionRepository.search(
            SubscriptionCriteria.builder().referenceType(SubscriptionReferenceType.API_PRODUCT).build()
        );

        assertNotNull(subscriptions);
        assertFalse(subscriptions.isEmpty());
        subscriptions.forEach(sub -> assertEquals(SubscriptionReferenceType.API_PRODUCT, sub.getReferenceType()));
        Set<String> ids = subscriptions.stream().map(Subscription::getId).collect(Collectors.toSet());
        assertTrue(ids.contains("sub-api-product-1"));
        assertTrue(ids.contains("sub-api-product-2"));
    }

    @Test
<<<<<<< HEAD
=======
    public void should_search_api_and_api_product_subscriptions_by_reference_types() throws TechnicalException {
        List<Subscription> subscriptions = this.subscriptionRepository.search(
            SubscriptionCriteria.builder()
                .referenceTypes(Set.of(SubscriptionReferenceType.API, SubscriptionReferenceType.API_PRODUCT))
                .build()
        );

        Set<String> ids = subscriptions.stream().map(Subscription::getId).collect(Collectors.toSet());

        assertTrue(ids.contains("sub1"), "Should include API subscriptions");
        assertTrue(ids.contains("sub-legacy-push"), "Should include legacy API subscriptions");
        assertTrue(ids.contains("sub-api-product-1"), "Should include API Product subscriptions");
        assertTrue(ids.contains("sub-api-product-2"), "Should include API Product subscriptions");
    }

    @Test
    public void should_search_api_and_api_product_subscriptions_by_typed_reference_ids() throws TechnicalException {
        List<Subscription> subscriptions = this.subscriptionRepository.search(
            SubscriptionCriteria.builder()
                .referenceTypes(Set.of(SubscriptionReferenceType.API, SubscriptionReferenceType.API_PRODUCT))
                .apis(Set.of("api1"))
                .apiProducts(Set.of("c45b8e66-4d2a-47ad-9b8e-664d2a97ad88"))
                .build()
        );

        Set<String> ids = subscriptions.stream().map(Subscription::getId).collect(Collectors.toSet());

        assertTrue(ids.contains("sub1"), "Should include migrated API subscriptions");
        assertTrue(ids.contains("sub-legacy-push"), "Should include legacy API subscriptions");
        assertTrue(ids.contains("sub-api-product-1"), "Should include API Product subscriptions");
        assertTrue(ids.contains("sub-api-product-2"), "Should include API Product subscriptions");
    }

    @Test
    public void should_exclude_api_product_subscriptions_when_searching_by_api_reference_ids() throws TechnicalException {
        List<Subscription> subscriptions = this.subscriptionRepository.search(
            SubscriptionCriteria.builder()
                .statuses(List.of("ACCEPTED", "PENDING", "PAUSED"))
                .referenceType(SubscriptionReferenceType.API)
                .referenceIds(List.of("api1"))
                .applications(List.of("app1", "app4"))
                .build()
        );

        Set<String> ids = subscriptions.stream().map(Subscription::getId).collect(Collectors.toSet());

        assertEquals(Set.of("sub1", "sub-legacy-push"), ids);
    }

    @Test
    public void should_page_api_and_api_product_subscriptions_with_an_accurate_total() throws TechnicalException {
        SubscriptionCriteria criteria = SubscriptionCriteria.builder()
            .referenceTypes(Set.of(SubscriptionReferenceType.API, SubscriptionReferenceType.API_PRODUCT))
            .applications(Set.of("app4"))
            .build();
        var sortable = new SortableBuilder().field("id").order(Order.ASC).build();

        Page<Subscription> firstPage = subscriptionRepository.search(
            criteria,
            sortable,
            new PageableBuilder().pageNumber(0).pageSize(2).build()
        );
        Page<Subscription> secondPage = subscriptionRepository.search(
            criteria,
            sortable,
            new PageableBuilder().pageNumber(1).pageSize(2).build()
        );

        assertEquals(2, firstPage.getContent().size());
        assertEquals(firstPage.getTotalElements(), secondPage.getTotalElements());
        assertTrue(firstPage.getTotalElements() > firstPage.getContent().size());
        assertTrue(
            firstPage
                .getContent()
                .stream()
                .map(Subscription::getId)
                .noneMatch(secondPage.getContent().stream().map(Subscription::getId).toList()::contains),
            "Pages must not overlap"
        );
    }

    @Test
>>>>>>> a05965b (Re-apply: fix(portal): skip product subscriptions in API visibility (APIM-15996) (#22726))
    public void shouldSearchByReferenceIdsAndType() throws TechnicalException {
        // Criteria with referenceIds/referenceType for API subscriptions
        // Expects both the migrated subscription (referenceId/referenceType set) and the legacy one (only api field set)
        List<Subscription> subscriptions = this.subscriptionRepository.search(
            SubscriptionCriteria.builder().referenceIds(List.of("api1")).referenceType(SubscriptionReferenceType.API).build()
        );

        assertNotNull(subscriptions);
        Set<String> ids = subscriptions.stream().map(Subscription::getId).collect(Collectors.toSet());
        assertTrue("Should include migrated subscription", ids.contains("sub1"));
        assertTrue("Should include legacy subscription (only api field set)", ids.contains("sub-legacy-push"));
    }

    @Test
    public void should_search_by_multiple_reference_ids_including_legacy_api_field() throws TechnicalException {
        // Regression test for APIM-13150: the multi-ID (IN clause) path must also include legacy subscriptions
        List<Subscription> subscriptions = this.subscriptionRepository.search(
            SubscriptionCriteria.builder().referenceIds(List.of("api1", "api-unknown")).referenceType(SubscriptionReferenceType.API).build()
        );

        assertNotNull(subscriptions);
        Set<String> ids = subscriptions.stream().map(Subscription::getId).collect(Collectors.toSet());
        assertTrue("Should include migrated subscription", ids.contains("sub1"));
        assertTrue("Should include legacy subscription with only api field set", ids.contains("sub-legacy-push"));
    }

    @Test
    public void shouldSearchByReferenceIdsAndReferenceType() throws TechnicalException {
        List<Subscription> subscriptions = this.subscriptionRepository.search(
            SubscriptionCriteria.builder()
                .referenceIds(List.of("c45b8e66-4d2a-47ad-9b8e-664d2a97ad88"))
                .referenceType(SubscriptionReferenceType.API_PRODUCT)
                .build()
        );

        assertNotNull(subscriptions);
        assertFalse(subscriptions.isEmpty());
        assertEquals("Subscriptions size", 2, subscriptions.size());

        Set<String> subscriptionIds = subscriptions.stream().map(Subscription::getId).collect(Collectors.toSet());
        assertTrue("Should contain sub-api-product-1", subscriptionIds.contains("sub-api-product-1"));
        assertTrue("Should contain sub-api-product-2", subscriptionIds.contains("sub-api-product-2"));

        subscriptions.forEach(subscription -> {
            assertEquals("API Product ID", "c45b8e66-4d2a-47ad-9b8e-664d2a97ad88", subscription.getReferenceId());
            assertEquals("Reference Type", SubscriptionReferenceType.API_PRODUCT, subscription.getReferenceType());
        });
    }

    @Test
    public void shouldFindByReferenceIdAndReferenceType() throws TechnicalException {
        Set<Subscription> subscriptions = subscriptionRepository.findByReferenceIdAndReferenceType(
            "c45b8e66-4d2a-47ad-9b8e-664d2a97ad88",
            SubscriptionReferenceType.API_PRODUCT
        );

        assertNotNull(subscriptions);
        assertFalse(subscriptions.isEmpty());
        assertEquals("Subscriptions size", 2, subscriptions.size());

        // Verify all subscriptions belong to the api-product
        subscriptions.forEach(subscription -> {
            assertEquals("API Product ID", "c45b8e66-4d2a-47ad-9b8e-664d2a97ad88", subscription.getReferenceId());
            assertEquals("Reference Type", SubscriptionReferenceType.API_PRODUCT, subscription.getReferenceType());
        });
    }

    @Test
    public void shouldNotFindByReferenceIdAndReferenceTypeWhenNoMatch() throws TechnicalException {
        Set<Subscription> subscriptions = subscriptionRepository.findByReferenceIdAndReferenceType(
            "non-existent-api-product",
            SubscriptionReferenceType.API_PRODUCT
        );

        assertNotNull(subscriptions);
        assertTrue(subscriptions.isEmpty());
    }

    @Test
    public void shouldFindByIdAndReferenceIdAndReferenceType() throws TechnicalException {
        Optional<Subscription> subscription = subscriptionRepository.findByIdAndReferenceIdAndReferenceType(
            "sub-api-product-1",
            "c45b8e66-4d2a-47ad-9b8e-664d2a97ad88",
            SubscriptionReferenceType.API_PRODUCT
        );

        assertNotNull(subscription);
        assertTrue(subscription.isPresent());
        assertEquals("Subscription id", "sub-api-product-1", subscription.get().getId());
        assertEquals("API Product ID", "c45b8e66-4d2a-47ad-9b8e-664d2a97ad88", subscription.get().getReferenceId());
        assertEquals("Reference Type", SubscriptionReferenceType.API_PRODUCT, subscription.get().getReferenceType());
    }

    @Test
    public void shouldNotFindByIdAndReferenceIdAndReferenceTypeWhenWrongReferenceId() throws TechnicalException {
        Optional<Subscription> subscription = subscriptionRepository.findByIdAndReferenceIdAndReferenceType(
            "sub-api-product-1",
            "api-product-2",
            SubscriptionReferenceType.API_PRODUCT
        );

        assertNotNull(subscription);
        assertFalse(subscription.isPresent());
    }

    @Test
    public void shouldNotFindByIdAndReferenceIdAndReferenceTypeWhenSubscriptionDoesNotExist() throws TechnicalException {
        Optional<Subscription> subscription = subscriptionRepository.findByIdAndReferenceIdAndReferenceType(
            "non-existent",
            "c45b8e66-4d2a-47ad-9b8e-664d2a97ad88",
            SubscriptionReferenceType.API_PRODUCT
        );

        assertNotNull(subscription);
        assertFalse(subscription.isPresent());
    }

    @Test
    public void searchUnorderedShouldReturnSameSetAsSearch() throws TechnicalException {
        SubscriptionCriteria criteria = SubscriptionCriteria.builder().applications(singleton("app1")).build();

        List<Subscription> sorted = subscriptionRepository.search(criteria);
        List<Subscription> unordered = subscriptionRepository.searchUnordered(criteria);

        assertNotNull(unordered);
        assertEquals("Subscriptions size", sorted.size(), unordered.size());
        Set<String> sortedIds = sorted.stream().map(Subscription::getId).collect(Collectors.toSet());
        Set<String> unorderedIds = unordered.stream().map(Subscription::getId).collect(Collectors.toSet());
        assertEquals("Subscription id set", sortedIds, unorderedIds);
    }

    @Test
    public void searchAfter_shouldReturnSingleSubscriptionForEnvironment() throws TechnicalException {
        List<Subscription> page = subscriptionRepository.searchAfter(
            SubscriptionCriteria.builder().environments(singleton("env-sa-1")).build(),
            new SortableBuilder().field("updatedAt").order(Order.ASC).build(),
            null,
            10
        );

        assertNotNull(page);
        assertEquals(1, page.size());
        assertEquals("sub-sa-1", page.getFirst().getId());
    }

    @Test
    public void searchAfter_shouldPaginateByPlanKeysetWithPlansFilter() throws TechnicalException {
        SubscriptionCriteria criteria = SubscriptionCriteria.builder().plans(List.of("plan3")).build();
        // Warmup path: sort field "plan" → (plan, id) keyset, paired with byPlanAndId cursor.
        var sortable = new SortableBuilder().field("plan").order(Order.ASC).build();

        Set<String> collected = new java.util.LinkedHashSet<>();
        SubscriptionCursor cursor = null;
        int pageSize = 2;
        int guard = 10;
        while (guard-- > 0) {
            List<Subscription> page = subscriptionRepository.searchAfter(criteria, sortable, cursor, pageSize);
            if (page.isEmpty()) {
                break;
            }
            for (Subscription s : page) {
                assertTrue("Duplicate id across pages: " + s.getId(), collected.add(s.getId()));
            }
            Subscription last = page.getLast();
            cursor = SubscriptionCursor.byPlanAndId(last.getPlan(), last.getId());
            if (page.size() < pageSize) {
                break;
            }
        }

        assertEquals(
            "plan3 subs returned exactly — no leak from unrelated plans",
            Set.of("sub-legacy-push", "sub2", "sub3", "sub6", "sub7", "sub8"),
            collected
        );
    }

    @Test
    public void searchAfter_shouldPaginateByIdOnlyFallback() throws TechnicalException {
        // Legacy / repository-bridge fallback: sort field "id" → id-only keyset, paired with byId
        // cursor. The seek and the sort must both be id-only — if the sort were (plan, id) here while
        // the seek stays id-only (the bug this guards), keyset pagination would skip or duplicate rows.
        SubscriptionCriteria criteria = SubscriptionCriteria.builder().plans(List.of("plan3")).build();
        var sortable = new SortableBuilder().field("id").order(Order.ASC).build();

        // Ground truth: a single page (no keyset) gives the engine's own id order. Collation differs
        // per engine, so we compare against this rather than a hard-coded order.
        List<String> singlePageOrder = subscriptionRepository
            .searchAfter(criteria, sortable, null, 100)
            .stream()
            .map(Subscription::getId)
            .collect(Collectors.toList());

        // Paginate the same query in small pages via the byId cursor.
        List<String> paged = new java.util.ArrayList<>();
        SubscriptionCursor cursor = null;
        int pageSize = 2;
        int guard = 10;
        while (guard-- > 0) {
            List<Subscription> page = subscriptionRepository.searchAfter(criteria, sortable, cursor, pageSize);
            if (page.isEmpty()) {
                break;
            }
            page.forEach(s -> paged.add(s.getId()));
            cursor = SubscriptionCursor.byId(page.getLast().getId());
            if (page.size() < pageSize) {
                break;
            }
        }

        // Keyset pagination must reproduce the single-page order exactly — same elements, same order,
        // no skips or duplicates. This holds only when the seek predicate agrees with the sort.
        assertEquals("id-only keyset pagination must reproduce the single-page id order (no skip/dup/reorder)", singlePageOrder, paged);
        assertEquals(
            "plan3 subs returned exactly — no leak from unrelated plans",
            Set.of("sub-legacy-push", "sub2", "sub3", "sub6", "sub7", "sub8"),
            new java.util.HashSet<>(paged)
        );
    }

    @Test
    public void searchAfter_shouldHonourEndingAtAfterWithIncludeWithoutEnd() throws TechnicalException {
        // Warmup criteria — initial sync filter uses endingAtAfter(now) + includeWithoutEnd(true)
        // to load subs that are active OR have no expiry. searchAfter's net-new criteria support
        // must produce the same set as the legacy search() for this exact shape.
        SubscriptionCriteria criteria = SubscriptionCriteria.builder()
            .plans(List.of("plan-sa"))
            .endingAtAfter(2500L)
            .includeWithoutEnd(true)
            .build();
        var sortable = new SortableBuilder().field("plan").order(Order.ASC).build();

        Set<String> viaSearchAfter = new java.util.LinkedHashSet<>();
        SubscriptionCursor cursor = null;
        int pageSize = 50;
        int guard = 20;
        while (guard-- > 0) {
            List<Subscription> page = subscriptionRepository.searchAfter(criteria, sortable, cursor, pageSize);
            if (page.isEmpty()) {
                break;
            }
            page.forEach(s -> viaSearchAfter.add(s.getId()));
            cursor = SubscriptionCursor.byPlanAndId(page.getLast().getPlan(), page.getLast().getId());
            if (page.size() < pageSize) {
                break;
            }
        }

        Set<String> viaLegacySearch = subscriptionRepository.search(criteria).stream().map(Subscription::getId).collect(Collectors.toSet());

        assertEquals(
            "searchAfter and legacy search() must return identical set for endingAtAfter+includeWithoutEnd",
            viaLegacySearch,
            viaSearchAfter
        );
    }

    @Test
    public void searchAfter_shouldRejectUnsupportedCriteria() {
        var sortable = new SortableBuilder().field("updatedAt").order(Order.ASC).build();

        // planSecurityTypes rejected
        SubscriptionCriteria withPlanSecurity = SubscriptionCriteria.builder().planSecurityTypes(List.of(API_KEY.name())).build();
        try {
            subscriptionRepository.searchAfter(withPlanSecurity, sortable, null, 10);
            fail("Expected TechnicalException for planSecurityTypes");
        } catch (TechnicalException expected) {
            assertTrue(expected.getMessage().toLowerCase().contains("planscuritytypes".replace("scur", "secur")));
        }

        // excludedApis rejected
        SubscriptionCriteria withExcludedApis = SubscriptionCriteria.builder().excludedApis(List.of("api-1")).build();
        try {
            subscriptionRepository.searchAfter(withExcludedApis, sortable, null, 10);
            fail("Expected TechnicalException for excludedApis");
        } catch (TechnicalException expected) {
            assertTrue(expected.getMessage().toLowerCase().contains("excludedapis"));
        }
    }

    @Test
    public void searchAfter_shouldReturnEmptyWhenNoMatch() throws TechnicalException {
        List<Subscription> page = subscriptionRepository.searchAfter(
            SubscriptionCriteria.builder().environments(singleton("env-sa-empty")).build(),
            new SortableBuilder().field("updatedAt").order(Order.ASC).build(),
            null,
            10
        );

        assertNotNull(page);
        assertTrue(page.isEmpty());
    }

    @Test
    public void searchAfter_shouldTerminateOnExactMultipleOfPageSize() throws TechnicalException {
        SubscriptionCriteria criteria = SubscriptionCriteria.builder().environments(singleton("env-sa-4")).build();
        var sortable = new SortableBuilder().field("updatedAt").order(Order.ASC).build();
        int pageSize = 2;

        List<Subscription> page1 = subscriptionRepository.searchAfter(criteria, sortable, null, pageSize);
        assertEquals(2, page1.size());

        Subscription last = page1.getLast();
        List<Subscription> page2 = subscriptionRepository.searchAfter(
            criteria,
            sortable,
            SubscriptionCursor.byUpdatedAt(last.getUpdatedAt().getTime(), last.getId()),
            pageSize
        );
        assertEquals(2, page2.size());

        last = page2.getLast();
        List<Subscription> page3 = subscriptionRepository.searchAfter(
            criteria,
            sortable,
            SubscriptionCursor.byUpdatedAt(last.getUpdatedAt().getTime(), last.getId()),
            pageSize
        );
        assertTrue("Page after exact-multiple total must be empty", page3.isEmpty());
    }

    @Test
    public void searchAfter_shouldNotSkipOrDuplicateAcrossSameMsBoundary() throws TechnicalException {
        SubscriptionCriteria criteria = SubscriptionCriteria.builder().environments(singleton("env-sa-3")).build();
        var sortable = new SortableBuilder().field("updatedAt").order(Order.ASC).build();

        Set<String> collected = new java.util.LinkedHashSet<>();
        SubscriptionCursor cursor = null;
        int pageSize = 2;
        int guard = 10;
        while (guard-- > 0) {
            List<Subscription> page = subscriptionRepository.searchAfter(criteria, sortable, cursor, pageSize);
            if (page.isEmpty()) {
                break;
            }
            for (Subscription s : page) {
                assertTrue("Duplicate id across pages: " + s.getId(), collected.add(s.getId()));
            }
            Subscription last = page.getLast();
            cursor = SubscriptionCursor.byUpdatedAt(last.getUpdatedAt().getTime(), last.getId());
            if (page.size() < pageSize) {
                break;
            }
        }

        assertEquals(
            "All 5 same-ms subs returned exactly once",
            Set.of("sub-sa-3-a", "sub-sa-3-b", "sub-sa-3-c", "sub-sa-3-d", "sub-sa-3-e"),
            collected
        );
    }

    @Test
    public void searchAfter_shouldReturnCompleteMetadataAndNotShortPageDueToJoin() throws TechnicalException {
        // Regression: SQL `LIMIT` applied to a JOIN of subscriptions + metadata would consume
        // metadata rows against the page budget. With pageSize=2 and two subs (3 + 2 metadata rows),
        // a naive LIMIT 2 on the join returns only the first sub with partial metadata. The page
        // must contain exactly the two subscriptions with their complete metadata maps.
        SubscriptionCriteria criteria = SubscriptionCriteria.builder().environments(singleton("env-sa-2")).build();
        var sortable = new SortableBuilder().field("updatedAt").order(Order.ASC).build();

        List<Subscription> page = subscriptionRepository.searchAfter(criteria, sortable, null, 2);
        assertEquals(2, page.size());
        Subscription a = page
            .stream()
            .filter(s -> "sub-sa-2a".equals(s.getId()))
            .findFirst()
            .orElseThrow();
        Subscription b = page
            .stream()
            .filter(s -> "sub-sa-2b".equals(s.getId()))
            .findFirst()
            .orElseThrow();
        assertEquals(java.util.Map.of("k1", "v1", "k2", "v2", "k3", "v3"), a.getMetadata());
        assertEquals(java.util.Map.of("kA", "vA", "kB", "vB"), b.getMetadata());

        // Short page contract: next call past last sub returns empty
        Subscription last = page.getLast();
        List<Subscription> next = subscriptionRepository.searchAfter(
            criteria,
            sortable,
            SubscriptionCursor.byUpdatedAt(last.getUpdatedAt().getTime(), last.getId()),
            2
        );
        assertTrue(next.isEmpty());
    }

    @Test
    public void searchAfter_shouldAdvanceSubscriptionCursorAcrossPagesAndTerminate() throws TechnicalException {
        SubscriptionCriteria criteria = SubscriptionCriteria.builder().environments(singleton("env-sa-2")).build();
        var sortable = new SortableBuilder().field("updatedAt").order(Order.ASC).build();

        List<Subscription> page1 = subscriptionRepository.searchAfter(criteria, sortable, null, 1);
        assertEquals(1, page1.size());
        assertEquals("sub-sa-2a", page1.getFirst().getId());

        Subscription last = page1.getFirst();
        List<Subscription> page2 = subscriptionRepository.searchAfter(
            criteria,
            sortable,
            SubscriptionCursor.byUpdatedAt(last.getUpdatedAt().getTime(), last.getId()),
            1
        );
        assertEquals(1, page2.size());
        assertEquals("sub-sa-2b", page2.getFirst().getId());

        last = page2.getFirst();
        List<Subscription> page3 = subscriptionRepository.searchAfter(
            criteria,
            sortable,
            SubscriptionCursor.byUpdatedAt(last.getUpdatedAt().getTime(), last.getId()),
            1
        );
        assertTrue(page3.isEmpty());
    }

    private static final String SYNC_ENV = "env-sync-queries";
    // MySQL and MariaDB TIMESTAMP columns only cover 1970-01-01 00:00:01 to 2038-01-19 UTC: stay well inside
    private static final long SYNC_BASE = 1_700_000_000_000L;
    private static final long SYNC_NOW = 2_000_000_000_000L;

    private Subscription syncSubscription(String id, String plan, Subscription.Status status, Long endingAt, long updatedAt, String env) {
        Subscription subscription = new Subscription();
        subscription.setId(id);
        subscription.setEnvironmentId(env);
        subscription.setApi("api-sync");
        subscription.setReferenceId("api-sync");
        subscription.setReferenceType(SubscriptionReferenceType.API);
        subscription.setPlan(plan);
        // One application per subscription: an application cannot have several active subscriptions to a plan.
        subscription.setApplication("app-" + id);
        subscription.setApplicationName("app-" + id + " name");
        subscription.setStatus(status);
        subscription.setEndingAt(endingAt == null ? null : new Date(endingAt));
        subscription.setCreatedAt(new Date(updatedAt));
        subscription.setUpdatedAt(new Date(updatedAt));
        return subscription;
    }

    private List<Subscription> createSyncSubscriptions() throws TechnicalException {
        long future = SYNC_NOW + 1_000_000L;
        long past = SYNC_NOW - 1_000_000L;
        List<Subscription> subscriptions = List.of(
            syncSubscription("sync-b2", "plan-sync-b", Subscription.Status.ACCEPTED, null, SYNC_BASE + 1000, SYNC_ENV),
            syncSubscription("sync-b1", "plan-sync-b", Subscription.Status.ACCEPTED, future, SYNC_BASE + 2000, SYNC_ENV),
            syncSubscription("sync-a2", "plan-sync-a", Subscription.Status.ACCEPTED, future, SYNC_BASE + 3000, SYNC_ENV),
            syncSubscription("sync-a1", "plan-sync-a", Subscription.Status.ACCEPTED, null, SYNC_BASE + 4000, SYNC_ENV),
            syncSubscription("sync-a3", "plan-sync-a", Subscription.Status.ACCEPTED, past, SYNC_BASE + 5000, SYNC_ENV),
            syncSubscription("sync-a4", "plan-sync-a", Subscription.Status.CLOSED, null, SYNC_BASE + 6000, SYNC_ENV),
            syncSubscription("sync-a5", "plan-sync-a", Subscription.Status.REJECTED, null, SYNC_BASE + 7000, SYNC_ENV),
            syncSubscription("sync-c1", "plan-sync-c", Subscription.Status.ACCEPTED, null, SYNC_BASE + 8000, SYNC_ENV),
            syncSubscription("sync-a6", "plan-sync-a", Subscription.Status.ACCEPTED, null, SYNC_BASE + 9000, "env-sync-other")
        );
        for (Subscription subscription : subscriptions) {
            subscriptionRepository.create(subscription);
        }
        return subscriptions;
    }

    private void deleteSyncSubscriptions(List<Subscription> subscriptions) throws TechnicalException {
        for (Subscription subscription : subscriptions) {
            subscriptionRepository.delete(subscription.getId());
        }
    }

    private List<String> searchAllAfter(SubscriptionCriteria criteria, String sortField, int pageSize) throws TechnicalException {
        var sortable = new SortableBuilder().field(sortField).order(Order.ASC).build();
        List<String> ids = new java.util.ArrayList<>();
        SubscriptionCursor cursor = null;
        int guard = 20;
        while (guard-- > 0) {
            List<Subscription> page = subscriptionRepository.searchAfter(criteria, sortable, cursor, pageSize);
            if (page.isEmpty()) {
                break;
            }
            page.forEach(s -> ids.add(s.getId()));
            Subscription last = page.getLast();
            cursor = "plan".equals(sortField)
                ? SubscriptionCursor.byPlanAndId(last.getPlan(), last.getId())
                : SubscriptionCursor.byUpdatedAt(last.getUpdatedAt().getTime(), last.getId());
            if (page.size() < pageSize) {
                break;
            }
        }
        return ids;
    }

    @Test
    public void searchAfter_gatewayInitialSync_shouldReturnActiveAcceptedSubscriptionsOrderedByPlanThenId() throws TechnicalException {
        List<Subscription> created = createSyncSubscriptions();
        try {
            // SubscriptionAppender.loadSubscriptions(initialSync = true)
            SubscriptionCriteria criteria = SubscriptionCriteria.builder()
                .plans(List.of("plan-sync-a", "plan-sync-b"))
                .environments(singleton(SYNC_ENV))
                .statuses(List.of(Subscription.Status.ACCEPTED.name()))
                .endingAtAfter(SYNC_NOW)
                .includeWithoutEnd(true)
                .build();

            // page size 2 forces the (plan, id) keyset to cross plan boundaries
            assertEquals(List.of("sync-a1", "sync-a2", "sync-b1", "sync-b2"), searchAllAfter(criteria, "plan", 2));
        } finally {
            deleteSyncSubscriptions(created);
        }
    }

    @Test
    public void searchAfter_gatewayInitialSyncOnManyPlans_shouldReturnOnlyActiveAcceptedSubscriptions() throws TechnicalException {
        List<Subscription> created = createSyncSubscriptions();
        try {
            // Initial sync as run by a gateway sharded on a plan list: no environment filter and a page size large
            // enough to read everything in one call. Most subscriptions of those plans (closed, rejected, expired)
            // do not match, which is the case the {status, plan, _id} index serves.
            SubscriptionCriteria criteria = SubscriptionCriteria.builder()
                .plans(List.of("plan-sync-a", "plan-sync-b"))
                .statuses(List.of(Subscription.Status.ACCEPTED.name()))
                .endingAtAfter(SYNC_NOW)
                .includeWithoutEnd(true)
                .build();

            assertEquals(List.of("sync-a1", "sync-a2", "sync-a6", "sync-b1", "sync-b2"), searchAllAfter(criteria, "plan", 2000));
        } finally {
            deleteSyncSubscriptions(created);
        }
    }

    @Test
    public void searchAfter_gatewayInitialSync_shouldExcludeSubscriptionsWithoutEndWhenNotIncluded() throws TechnicalException {
        List<Subscription> created = createSyncSubscriptions();
        try {
            SubscriptionCriteria criteria = SubscriptionCriteria.builder()
                .plans(List.of("plan-sync-a", "plan-sync-b"))
                .environments(singleton(SYNC_ENV))
                .statuses(List.of(Subscription.Status.ACCEPTED.name()))
                .endingAtAfter(SYNC_NOW)
                .includeWithoutEnd(false)
                .build();

            assertEquals(List.of("sync-a2", "sync-b1"), searchAllAfter(criteria, "plan", 1));
        } finally {
            deleteSyncSubscriptions(created);
        }
    }

    @Test
    public void searchAfter_gatewayIncrementalSync_shouldReturnAllSyncedStatusesIncludingExpiredOrderedByPlanThenId()
        throws TechnicalException {
        List<Subscription> created = createSyncSubscriptions();
        try {
            // SubscriptionAppender.loadSubscriptions(initialSync = false): no endingAt filter
            SubscriptionCriteria criteria = SubscriptionCriteria.builder()
                .plans(List.of("plan-sync-a", "plan-sync-b"))
                .environments(singleton(SYNC_ENV))
                .statuses(
                    List.of(
                        Subscription.Status.ACCEPTED.name(),
                        Subscription.Status.CLOSED.name(),
                        Subscription.Status.PAUSED.name(),
                        Subscription.Status.PENDING.name()
                    )
                )
                .build();

            assertEquals(List.of("sync-a1", "sync-a2", "sync-a3", "sync-a4", "sync-b1", "sync-b2"), searchAllAfter(criteria, "plan", 4));
        } finally {
            deleteSyncSubscriptions(created);
        }
    }

    @Test
    public void searchAfter_gatewayFetchLatest_shouldReturnTimeWindowOrderedByUpdatedAtThenId() throws TechnicalException {
        List<Subscription> created = createSyncSubscriptions();
        try {
            // SubscriptionFetcher.fetchLatest: statuses + [from, to[ on updatedAt + environments
            SubscriptionCriteria criteria = SubscriptionCriteria.builder()
                .statuses(
                    List.of(
                        Subscription.Status.ACCEPTED.name(),
                        Subscription.Status.CLOSED.name(),
                        Subscription.Status.PAUSED.name(),
                        Subscription.Status.PENDING.name()
                    )
                )
                .from(SYNC_BASE + 2000)
                .to(SYNC_BASE + 8000)
                .environments(singleton(SYNC_ENV))
                .build();

            // from is inclusive, to exclusive; REJECTED (7000) is filtered out by status
            assertEquals(List.of("sync-b1", "sync-a2", "sync-a1", "sync-a3", "sync-a4"), searchAllAfter(criteria, "updatedAt", 2));
        } finally {
            deleteSyncSubscriptions(created);
        }
    }
}
