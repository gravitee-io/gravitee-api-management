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
package io.gravitee.apim.infra.query_service.cn_reservation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import io.gravitee.repository.management.api.FederatedSubscriptionStatusRepository;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;

class EventPortalCnQueryServiceImplTest {

    private final FederatedSubscriptionStatusRepository repository = mock(FederatedSubscriptionStatusRepository.class);
    private final EventPortalCnQueryServiceImpl service = new EventPortalCnQueryServiceImpl(repository);

    @Test
    @SneakyThrows
    void should_show_a_cn_read_in_another_status_than_not_found_whatever_its_case() {
        when(repository.existsByOrganizationIdAndCommonNameAndStatusNot("organization-1", "consumer_alpha", "NOT_FOUND")).thenReturn(true);

        assertThat(service.isShown("organization-1", "Consumer_Alpha")).isTrue();
        assertThat(service.isShown("organization-2", "consumer_alpha")).isFalse();
    }

    @Test
    void should_show_nothing_without_organization_or_cn() {
        assertThat(service.isShown(null, "consumer_alpha")).isFalse();
        assertThat(service.isShown("organization-1", null)).isFalse();
        verifyNoInteractions(repository);
    }
}
