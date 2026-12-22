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
package io.gravitee.apim.infra.domain_service.subscription;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import fixtures.core.model.AuditInfoFixtures;
import fixtures.core.model.SubscriptionFixtures;
import io.gravitee.apim.core.subscription.domain_service.PauseSubscriptionDomainService;
import io.gravitee.apim.core.subscription.model.SubscriptionEntity;
import io.gravitee.rest.api.service.SubscriptionService;
import io.gravitee.rest.api.service.common.ExecutionContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.annotation.EnableTransactionManagement;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = PauseSubscriptionDomainServiceLegacyWrapperTest.TestConfiguration.class)
class PauseSubscriptionDomainServiceLegacyWrapperTest {

    private static final SubscriptionEntity SUBSCRIPTION = SubscriptionFixtures.aSubscription()
        .toBuilder()
        .id("subscription-id")
        .environmentId("subscription-env")
        .build();

    @Autowired
    private PauseSubscriptionDomainService cut;

    @Autowired
    private SubscriptionService subscriptionService;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @BeforeEach
    void setUp() {
        reset(subscriptionService, transactionManager);
        when(transactionManager.getTransaction(any())).thenReturn(mock(TransactionStatus.class));
    }

    @Test
    void should_pause_in_the_environment_of_the_subscription_and_in_a_new_transaction() {
        cut.pause(SUBSCRIPTION, AuditInfoFixtures.anAuditInfo("org-id", "another-env", "user-id"));

        verify(subscriptionService).pause(new ExecutionContext("org-id", "subscription-env"), "subscription-id");
        verify(transactionManager).getTransaction(
            argThat(definition -> definition.getPropagationBehavior() == TransactionDefinition.PROPAGATION_REQUIRES_NEW)
        );
        verify(transactionManager).commit(any());
    }

    @Test
    void should_roll_back_only_its_own_transaction_when_the_pause_fails() {
        doThrow(new IllegalStateException("Unable to update")).when(subscriptionService).pause(any(), any());

        assertThatThrownBy(() -> cut.pause(SUBSCRIPTION, AuditInfoFixtures.anAuditInfo("org-id", "another-env", "user-id"))).isInstanceOf(
            IllegalStateException.class
        );
        verify(transactionManager).getTransaction(
            argThat(definition -> definition.getPropagationBehavior() == TransactionDefinition.PROPAGATION_REQUIRES_NEW)
        );
        verify(transactionManager).rollback(any());
    }

    @Configuration
    @EnableTransactionManagement
    static class TestConfiguration {

        @Bean
        PlatformTransactionManager graviteeTransactionManager() {
            return mock(PlatformTransactionManager.class);
        }

        @Bean
        SubscriptionService subscriptionService() {
            return mock(SubscriptionService.class);
        }

        @Bean
        PauseSubscriptionDomainService pauseSubscriptionDomainService(SubscriptionService subscriptionService) {
            return new PauseSubscriptionDomainServiceLegacyWrapper(subscriptionService);
        }
    }
}
