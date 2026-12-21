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
package io.gravitee.repository.noop.management;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.repository.management.api.FederatedSubscriptionStatusRepository;
import io.gravitee.repository.noop.AbstractNoOpRepositoryTest;
import java.util.List;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class NoOpFederatedSubscriptionStatusRepositoryTest extends AbstractNoOpRepositoryTest {

    @Autowired
    private FederatedSubscriptionStatusRepository cut;

    @Test
    void should_find_no_status() throws TechnicalException {
        assertThat(cut.findById("subscription-1")).isEmpty();
        assertThat(cut.findAll()).isEmpty();
        assertThat(cut.countByIntegrationIdAndConsecutiveReadFailuresAtLeast("integration-1", 3)).isZero();
        assertThat(cut.existsByOrganizationIdAndCommonNameAndStatusNot("organization-1", "consumer_alpha", "NOT_FOUND")).isFalse();
        assertThat(cut.findAllByIds(List.of("subscription-1"))).isEmpty();
        assertThat(cut.findAllByIntegrationIdAndClosedByProviderNotNullAndDeletionStateNot("integration-1", "DONE")).isEmpty();
        assertThat(cut.findAllByIntegrationIdAndDeletionStateIn("integration-1", List.of("PENDING"))).isEmpty();
    }

    @Test
    void should_change_nothing() {
        assertThatCode(() -> cut.deleteByEnvironmentId("environment-1")).doesNotThrowAnyException();
    }
}
