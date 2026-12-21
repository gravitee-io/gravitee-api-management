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
package io.gravitee.apim.infra.crud_service.federated_subscription_status;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.gravitee.apim.core.exception.TechnicalDomainException;
import io.gravitee.apim.core.federated_subscription_status.model.FederatedSubscriptionStatus;
import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.repository.management.api.FederatedSubscriptionStatusRepository;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Date;
import java.util.List;
import java.util.Optional;
import java.util.stream.IntStream;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class FederatedSubscriptionStatusCrudServiceImplTest {

    private static final FederatedSubscriptionStatus STATUS = new FederatedSubscriptionStatus(
        "subscription-1",
        "integration-1",
        "env-1",
        "api-1",
        "organization-1",
        "consumer_alpha",
        FederatedSubscriptionStatus.Status.ERROR,
        "a message",
        new Date(1_000),
        new Date(2_000),
        new Date(3_000),
        2,
        FederatedSubscriptionStatus.Status.ERROR,
        FederatedSubscriptionStatus.Status.REVOKED,
        new Date(5_000),
        new Date(6_000),
        FederatedSubscriptionStatus.DeletionState.LISTED,
        FederatedSubscriptionStatus.DeletionKind.REGISTRATION,
        new Date(7_000),
        FederatedSubscriptionStatus.DeletionOutcome.SKIPPED,
        new Date(4_000)
    );
    private static final io.gravitee.repository.management.model.FederatedSubscriptionStatus STORED =
        new io.gravitee.repository.management.model.FederatedSubscriptionStatus(
            "subscription-1",
            "integration-1",
            "env-1",
            "api-1",
            "organization-1",
            "consumer_alpha",
            "ERROR",
            "a message",
            new Date(1_000),
            new Date(2_000),
            new Date(3_000),
            2,
            "ERROR",
            "REVOKED",
            new Date(5_000),
            new Date(6_000),
            "LISTED",
            "REGISTRATION",
            new Date(7_000),
            "SKIPPED",
            new Date(4_000)
        );

    @Mock
    FederatedSubscriptionStatusRepository repository;

    @SneakyThrows
    @Test
    void should_read_a_stored_status() {
        when(repository.findById("subscription-1")).thenReturn(Optional.of(STORED));

        assertThat(service().findBySubscriptionId("subscription-1")).contains(STATUS);
    }

    @SneakyThrows
    @Test
    void should_store_every_field_on_create_and_update() {
        when(repository.create(any())).thenReturn(STORED);
        when(repository.update(any())).thenReturn(STORED);
        var captor = ArgumentCaptor.forClass(io.gravitee.repository.management.model.FederatedSubscriptionStatus.class);

        assertThat(service().create(STATUS)).isEqualTo(STATUS);
        assertThat(service().update(STATUS)).isEqualTo(STATUS);

        verify(repository).create(captor.capture());
        assertThat(captor.getValue()).isEqualTo(STORED);
        verify(repository).update(captor.capture());
        assertThat(captor.getValue()).isEqualTo(STORED);
    }

    @SneakyThrows
    @Test
    void should_report_a_status_sync_error_from_three_failed_reads() {
        when(repository.countByIntegrationIdAndConsecutiveReadFailuresAtLeast("integration-1", 3)).thenReturn(1L);
        when(repository.countByIntegrationIdAndConsecutiveReadFailuresAtLeast("integration-2", 3)).thenReturn(0L);

        assertThat(service().hasStatusSyncError("integration-1")).isTrue();
        assertThat(service().hasStatusSyncError("integration-2")).isFalse();
    }

    @SneakyThrows
    @Test
    void should_find_the_statuses_of_subscriptions_and_those_closed_by_the_provider_not_deleted() {
        when(repository.findAllByIds(List.of("subscription-1"))).thenReturn(List.of(STORED));
        when(repository.findAllByIntegrationIdAndClosedByProviderNotNullAndDeletionStateNot("integration-1", "DONE")).thenReturn(
            List.of(STORED)
        );

        assertThat(service().findBySubscriptionIds(List.of("subscription-1"))).containsExactly(STATUS);
        assertThat(service().findClosedByProviderNotDeleted("integration-1")).containsExactly(STATUS);
    }

    @SneakyThrows
    @Test
    void should_find_the_deletions_left_of_an_integration() {
        when(repository.findAllByIntegrationIdAndDeletionStateIn("integration-1", List.of("PENDING", "LISTED"))).thenReturn(
            List.of(STORED)
        );

        assertThat(service().findDeletionsLeft("integration-1")).containsExactly(STATUS);
    }

    @SneakyThrows
    @Test
    void should_read_a_deletion_stored_without_kind_as_the_deletion_of_an_access_request() {
        when(repository.findById("subscription-1")).thenReturn(Optional.of(STORED.toBuilder().deletionKind(null).build()));

        assertThat(service().findBySubscriptionId("subscription-1"))
            .map(FederatedSubscriptionStatus::deletionKind)
            .contains(FederatedSubscriptionStatus.DeletionKind.ACCESS_REQUEST);
    }

    @SneakyThrows
    @Test
    void should_find_the_statuses_of_many_subscriptions_in_queries_of_bounded_size() {
        var ids = IntStream.range(0, 2 * FederatedSubscriptionStatusCrudServiceImpl.IDS_PER_QUERY + 1)
            .mapToObj(i -> "subscription-" + i)
            .toList();
        when(repository.findAllByIds(any())).thenAnswer(invocation -> {
            Collection<String> queried = invocation.getArgument(0);
            return queried
                .stream()
                .map(id -> STORED.toBuilder().id(id).build())
                .toList();
        });

        var found = service().findBySubscriptionIds(ids);

        assertThat(found).extracting(FederatedSubscriptionStatus::subscriptionId).containsExactlyElementsOf(ids);
        var captor = ArgumentCaptor.forClass(Collection.class);
        verify(repository, times(3)).findAllByIds(captor.capture());
        assertThat(captor.getAllValues()).extracting(Collection::size).containsExactly(500, 500, 1);
    }

    @SneakyThrows
    @Test
    void should_find_each_status_once_when_an_id_is_repeated_across_queries() {
        var ids = new ArrayList<>(
            IntStream.range(0, FederatedSubscriptionStatusCrudServiceImpl.IDS_PER_QUERY)
                .mapToObj(i -> "subscription-" + i)
                .toList()
        );
        ids.add("subscription-0");
        when(repository.findAllByIds(any())).thenAnswer(invocation -> {
            Collection<String> queried = invocation.getArgument(0);
            return queried
                .stream()
                .map(id -> STORED.toBuilder().id(id).build())
                .toList();
        });

        var found = service().findBySubscriptionIds(ids);

        assertThat(found).extracting(FederatedSubscriptionStatus::subscriptionId).doesNotHaveDuplicates().hasSize(ids.size() - 1);
    }

    @SneakyThrows
    @Test
    void should_delete_a_status() {
        service().delete("subscription-1");

        verify(repository).delete("subscription-1");
    }

    @SneakyThrows
    @Test
    void should_wrap_a_repository_failure_on_every_new_operation() {
        when(repository.findAllByIds(any())).thenThrow(new TechnicalException("down"));
        when(repository.findAllByIntegrationIdAndClosedByProviderNotNullAndDeletionStateNot(any(), any())).thenThrow(
            new TechnicalException("down")
        );
        when(repository.findAllByIntegrationIdAndDeletionStateIn(any(), any())).thenThrow(new TechnicalException("down"));
        doThrow(new TechnicalException("down")).when(repository).delete(any());

        assertThatThrownBy(() -> service().findBySubscriptionIds(List.of("subscription-1"))).isInstanceOf(TechnicalDomainException.class);
        assertThatThrownBy(() -> service().findClosedByProviderNotDeleted("integration-1")).isInstanceOf(TechnicalDomainException.class);
        assertThatThrownBy(() -> service().findDeletionsLeft("integration-1")).isInstanceOf(TechnicalDomainException.class);
        assertThatThrownBy(() -> service().delete("subscription-1")).isInstanceOf(TechnicalDomainException.class);
    }

    @SneakyThrows
    @Test
    void should_wrap_a_repository_failure() {
        when(repository.findById("subscription-1")).thenThrow(new TechnicalException("down"));

        assertThatThrownBy(() -> service().findBySubscriptionId("subscription-1")).isInstanceOf(TechnicalDomainException.class);
    }

    private FederatedSubscriptionStatusCrudServiceImpl service() {
        return new FederatedSubscriptionStatusCrudServiceImpl(repository);
    }
}
