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
package io.gravitee.apim.infra.query_service.subscription;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.gravitee.apim.core.subscription.model.SubscriptionEntity;
import io.gravitee.repository.management.api.FederatedSubscriptionStatusRepository;
import io.gravitee.repository.management.model.FederatedSubscriptionStatus;
import java.util.Optional;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class SolaceNotFoundQueryServiceImplTest {

    private final FederatedSubscriptionStatusRepository repository = mock(FederatedSubscriptionStatusRepository.class);
    private final SolaceNotFoundQueryServiceImpl service = new SolaceNotFoundQueryServiceImpl(repository);

    @ParameterizedTest
    @CsvSource(value = { "NOT_FOUND,true", "GRANTED,false", "ERROR,false", "null,false" }, nullValues = "null")
    @SneakyThrows
    void should_be_not_found_only_while_the_last_status_read_is_not_found(String status, boolean notFound) {
        when(repository.findById("subscription-1")).thenReturn(
            Optional.of(FederatedSubscriptionStatus.builder().id("subscription-1").status(status).consecutiveReadFailures(4).build())
        );

        assertThat(service.isNotFound(SubscriptionEntity.builder().id("subscription-1").build())).isEqualTo(notFound);
    }

    @Test
    @SneakyThrows
    void should_not_be_not_found_before_any_read() {
        when(repository.findById("subscription-1")).thenReturn(Optional.empty());

        assertThat(service.isNotFound(SubscriptionEntity.builder().id("subscription-1").build())).isFalse();
    }
}
