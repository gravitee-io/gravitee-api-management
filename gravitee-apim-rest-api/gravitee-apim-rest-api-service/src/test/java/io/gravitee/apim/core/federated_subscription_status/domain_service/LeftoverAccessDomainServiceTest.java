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
package io.gravitee.apim.core.federated_subscription_status.domain_service;

import static org.assertj.core.api.Assertions.assertThat;

import fixtures.core.model.SubscriptionFixtures;
import inmemory.ApiQueryServiceInMemory;
import inmemory.FederatedSubscriptionStatusCrudServiceInMemory;
import inmemory.SubscriptionCrudServiceInMemory;
import inmemory.SubscriptionQueryServiceInMemory;
import io.gravitee.apim.core.subscription.model.FederatedSubscriptionMetadata;
import io.gravitee.apim.core.subscription.model.SubscriptionEntity;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class LeftoverAccessDomainServiceTest {

    private final SubscriptionCrudServiceInMemory subscriptionCrudService = new SubscriptionCrudServiceInMemory();
    private final FederatedSubscriptionStatusCrudServiceInMemory statusCrudService = new FederatedSubscriptionStatusCrudServiceInMemory();
    private final SubscriptionQueryServiceInMemory subscriptionQueryService = new SubscriptionQueryServiceInMemory(subscriptionCrudService);
    private final LeftoverAccessDomainService service = new LeftoverAccessDomainService(
        subscriptionQueryService,
        subscriptionCrudService,
        statusCrudService,
        new Properties(
            FederatedAccessProperties.DEFAULT_APPROVAL_WAIT_BOUND,
            FederatedAccessProperties.DEFAULT_CLOSE_REQUEST_WINDOW,
            FederatedAccessProperties.DEFAULT_FAILED_APPROVAL_MARGIN
        ),
        new WatchedAccessDomainService(new ApiQueryServiceInMemory(), subscriptionQueryService, subscriptionCrudService, statusCrudService)
    );

    @AfterEach
    void tearDown() {
        subscriptionCrudService.reset();
        statusCrudService.reset();
    }

    @Test
    void should_end_the_watch_by_removing_the_subscribe_command_mark_only() {
        var failed = failedApproval("1000");
        subscriptionCrudService.initWith(List.of(failed));

        service.endWatch(failed);

        assertThat(subscriptionCrudService.get("failed").getMetadata()).isEqualTo(
            Map.of(FederatedSubscriptionMetadata.SUBSCRIBE_COMMAND_ORGANIZATION_ID, "org-1")
        );
    }

    @Test
    void should_keep_watching_a_subscription_whose_subscribe_command_was_sent_again_meanwhile() {
        var read = failedApproval("1000");
        subscriptionCrudService.initWith(List.of(failedApproval("2000")));

        service.endWatch(read);

        assertThat(subscriptionCrudService.get("failed").getMetadata()).containsEntry(
            FederatedSubscriptionMetadata.SUBSCRIBE_COMMAND_SENT_AT,
            "2000"
        );
    }

    @Test
    void should_leave_a_subscription_that_is_no_longer_a_failed_approval() {
        var read = failedApproval("1000");
        var closed = read.toBuilder().status(SubscriptionEntity.Status.CLOSED).build();
        subscriptionCrudService.initWith(List.of(closed));

        service.endWatch(read);

        assertThat(subscriptionCrudService.get("failed")).isEqualTo(closed);
    }

    private static SubscriptionEntity failedApproval(String sentAt) {
        return SubscriptionFixtures.aSubscription()
            .toBuilder()
            .id("failed")
            .status(SubscriptionEntity.Status.REJECTED)
            .metadata(
                Map.of(
                    FederatedSubscriptionMetadata.SUBSCRIBE_COMMAND_SENT_AT,
                    sentAt,
                    FederatedSubscriptionMetadata.SUBSCRIBE_COMMAND_ORGANIZATION_ID,
                    "org-1"
                )
            )
            .build();
    }

    private record Properties(Duration approvalWaitBound, Duration closeRequestWindow, Duration failedApprovalMargin) implements
        FederatedAccessProperties {
        @Override
        public Duration heldApprovalNotice() {
            return DEFAULT_HELD_APPROVAL_NOTICE;
        }
    }
}
