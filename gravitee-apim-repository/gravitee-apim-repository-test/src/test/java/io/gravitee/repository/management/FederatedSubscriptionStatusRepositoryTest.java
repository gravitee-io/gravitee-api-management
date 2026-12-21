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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.gravitee.repository.management.model.FederatedSubscriptionStatus;
import java.util.Date;
import java.util.List;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class FederatedSubscriptionStatusRepositoryTest extends AbstractManagementRepositoryTest {

    @Override
    protected String getTestCasesPath() {
        return "/data/federatedsubscriptionstatus-tests/";
    }

    @Test
    void should_create_and_read_a_status_with_every_field() throws Exception {
        var status = FederatedSubscriptionStatus.builder()
            .id("subscription-new")
            .integrationId("integration-3")
            .environmentId("env-3")
            .apiId("api-3")
            .organizationId("organization-3")
            .commonName("consumer_new")
            .status("PENDING_APPROVAL")
            .message("waiting")
            .statusSince(new Date(1764547200000L))
            .lastReadAt(new Date(1764550800000L))
            .unreadableSince(new Date(1764554400000L))
            .consecutiveReadFailures(2)
            .notifiedStatus("ERROR")
            .closedByProvider("REJECTED")
            .liveAccessOnClosedSince(new Date(1764555000000L))
            .releasedAt(new Date(1764556000000L))
            .deletionState("LISTED")
            .deletionKind("REGISTRATION")
            .deletionListedAt(new Date(1764557000000L))
            .deletionLastOutcome("FAILED")
            .updatedAt(new Date(1764558000000L))
            .build();

        federatedSubscriptionStatusRepository.create(status);

        assertThat(federatedSubscriptionStatusRepository.findById("subscription-new")).hasValue(status);
    }

    @Test
    void should_update_a_status() throws Exception {
        var updated = federatedSubscriptionStatusRepository
            .findById("subscription-unreadable")
            .orElseThrow()
            .toBuilder()
            .status("GRANTED")
            .message(null)
            .unreadableSince(null)
            .consecutiveReadFailures(0)
            .notifiedStatus(null)
            .closedByProvider("REVOKED")
            .releasedAt(new Date(1764640800000L))
            .deletionState("PENDING")
            .deletionKind("ACCESS_REQUEST")
            .lastReadAt(new Date(1764640800000L))
            .updatedAt(new Date(1764640800000L))
            .build();

        federatedSubscriptionStatusRepository.update(updated);

        assertThat(federatedSubscriptionStatusRepository.findById("subscription-unreadable")).hasValue(updated);
    }

    @Test
    void should_count_the_statuses_of_an_integration_with_enough_failed_reads() throws Exception {
        assertThat(federatedSubscriptionStatusRepository.countByIntegrationIdAndConsecutiveReadFailuresAtLeast("integration-1", 3)).isOne();
        assertThat(
            federatedSubscriptionStatusRepository.countByIntegrationIdAndConsecutiveReadFailuresAtLeast("integration-1", 4)
        ).isZero();
        assertThat(
            federatedSubscriptionStatusRepository.countByIntegrationIdAndConsecutiveReadFailuresAtLeast("integration-1", 0)
        ).isEqualTo(8);
    }

    @Test
    void should_find_a_common_name_of_an_organization_in_another_status() throws Exception {
        assertThat(
            federatedSubscriptionStatusRepository.existsByOrganizationIdAndCommonNameAndStatusNot(
                "organization-1",
                "consumer_alpha",
                "NOT_FOUND"
            )
        ).isTrue();
        assertThat(
            federatedSubscriptionStatusRepository.existsByOrganizationIdAndCommonNameAndStatusNot(
                "organization-1",
                "consumer_delta",
                "NOT_FOUND"
            )
        ).isTrue();
        assertThat(
            federatedSubscriptionStatusRepository.existsByOrganizationIdAndCommonNameAndStatusNot(
                "organization-1",
                "consumer_gamma",
                "NOT_FOUND"
            )
        ).isFalse();
        assertThat(
            federatedSubscriptionStatusRepository.existsByOrganizationIdAndCommonNameAndStatusNot(
                "organization-2",
                "consumer_alpha",
                "NOT_FOUND"
            )
        ).isFalse();
        assertThat(
            federatedSubscriptionStatusRepository.existsByOrganizationIdAndCommonNameAndStatusNot(
                "organization-1",
                "consumer_other",
                "NOT_FOUND"
            )
        ).isFalse();
    }

    @Test
    void should_count_a_common_name_never_read_as_in_another_status() throws Exception {
        assertThat(
            federatedSubscriptionStatusRepository.existsByOrganizationIdAndCommonNameAndStatusNot(
                "organization-1",
                "consumer_eta",
                "NOT_FOUND"
            )
        ).isTrue();
    }

    @Test
    void should_find_the_statuses_of_subscriptions() throws Exception {
        assertThat(federatedSubscriptionStatusRepository.findAllByIds(List.of("subscription-granted", "subscription-released", "missing")))
            .extracting(FederatedSubscriptionStatus::getId)
            .containsExactlyInAnyOrder("subscription-granted", "subscription-released");
        assertThat(federatedSubscriptionStatusRepository.findAllByIds(List.of())).isEmpty();
    }

    @Test
    void should_find_the_accesses_closed_by_the_provider_and_not_deleted() throws Exception {
        assertThat(
            federatedSubscriptionStatusRepository.findAllByIntegrationIdAndClosedByProviderNotNullAndDeletionStateNot(
                "integration-1",
                "DONE"
            )
        )
            .extracting(FederatedSubscriptionStatus::getId)
            .containsExactlyInAnyOrder("subscription-revoked", "subscription-released");
        assertThat(
            federatedSubscriptionStatusRepository.findAllByIntegrationIdAndClosedByProviderNotNullAndDeletionStateNot(
                "integration-2",
                "DONE"
            )
        ).isEmpty();
    }

    @Test
    void should_find_the_accesses_of_an_integration_by_deletion_state() throws Exception {
        assertThat(
            federatedSubscriptionStatusRepository.findAllByIntegrationIdAndDeletionStateIn("integration-1", List.of("PENDING", "LISTED"))
        )
            .extracting(FederatedSubscriptionStatus::getId)
            .containsExactlyInAnyOrder("subscription-orphan", "subscription-released");
        assertThat(federatedSubscriptionStatusRepository.findAllByIntegrationIdAndDeletionStateIn("integration-1", List.of("DONE")))
            .extracting(FederatedSubscriptionStatus::getId)
            .containsExactly("subscription-deleted");
        assertThat(
            federatedSubscriptionStatusRepository.findAllByIntegrationIdAndDeletionStateIn("integration-2", List.of("PENDING", "LISTED"))
        ).isEmpty();
    }

    @Test
    void should_delete_the_statuses_of_an_environment_only() throws Exception {
        federatedSubscriptionStatusRepository.deleteByEnvironmentId("DEFAULT");

        assertThat(federatedSubscriptionStatusRepository.findAll())
            .extracting(FederatedSubscriptionStatus::getId)
            .containsExactly("subscription-other-integration");
    }

    @Test
    void should_delete_a_status() throws Exception {
        federatedSubscriptionStatusRepository.delete("subscription-granted");

        assertThat(federatedSubscriptionStatusRepository.findById("subscription-granted")).isEmpty();
    }

    @Test
    void should_not_create_again_a_status_deleted_before_its_update() throws Exception {
        var deleted = federatedSubscriptionStatusRepository.findById("subscription-granted").orElseThrow();
        federatedSubscriptionStatusRepository.delete("subscription-granted");

        assertThatThrownBy(() -> federatedSubscriptionStatusRepository.update(deleted)).isInstanceOf(IllegalStateException.class);
        assertThat(federatedSubscriptionStatusRepository.findById("subscription-granted")).isEmpty();
    }
}
