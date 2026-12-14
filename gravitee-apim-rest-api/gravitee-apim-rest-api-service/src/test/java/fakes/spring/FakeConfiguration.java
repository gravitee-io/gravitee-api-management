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
package fakes.spring;

import fakes.FakeAnalyticsQueryService;
import fakes.FakeApiHealthQueryService;
import fakes.FakeApiImagesService;
import io.gravitee.apim.core.api.service_provider.ApiImagesServiceProvider;
import io.gravitee.apim.core.subscription.domain_service.FederatedMtlsApprovalDomainService;
import io.gravitee.apim.core.subscription.domain_service.FederatedMtlsWithdrawalDomainService;
import io.gravitee.apim.core.subscription.model.SubscriptionEntity;
import io.gravitee.apim.core.subscription.query_service.SolaceNotFoundQueryService;
import io.gravitee.apim.core.subscription.service_provider.FederatedSubscribeLeftoverWatch;
import io.gravitee.common.event.EventManager;
import io.gravitee.common.event.impl.EventManagerImpl;
import java.util.Optional;
import org.mockito.Mockito;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class FakeConfiguration {

    @Bean
    public FakeAnalyticsQueryService fakeAnalyticsQueryService() {
        return new FakeAnalyticsQueryService();
    }

    @Bean
    public FakeApiHealthQueryService apiHealthQueryServiceInMemory() {
        return new FakeApiHealthQueryService();
    }

    @Bean
    public EventManager eventManager() {
        return new EventManagerImpl();
    }

    @Bean
    public ApiImagesServiceProvider apiImagesServiceProvider() {
        return new FakeApiImagesService();
    }

    @Bean
    public FederatedMtlsApprovalDomainService federatedMtlsApprovalDomainService() {
        return Mockito.mock(FederatedMtlsApprovalDomainService.class);
    }

    @Bean
    public FederatedMtlsWithdrawalDomainService federatedMtlsWithdrawalDomainService() {
        return new FederatedMtlsWithdrawalDomainService() {
            @Override
            public Optional<String> withdrawalRefusal(SubscriptionEntity pending) {
                // nothing is in flight
                return Optional.empty();
            }

            @Override
            public SubscriptionEntity afterWithdrawal(SubscriptionEntity rejected) {
                return rejected;
            }

            @Override
            public void endHold(SubscriptionEntity subscription) {
                // no reservation is held
            }
        };
    }

    @Bean
    public FederatedSubscribeLeftoverWatch federatedSubscribeLeftoverWatch() {
        return rejected -> {};
    }

    @Bean
    public SolaceNotFoundQueryService solaceNotFoundQueryService() {
        return subscription -> false;
    }
}
