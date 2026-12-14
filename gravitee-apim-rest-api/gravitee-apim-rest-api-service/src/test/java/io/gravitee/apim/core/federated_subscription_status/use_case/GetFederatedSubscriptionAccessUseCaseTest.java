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
package io.gravitee.apim.core.federated_subscription_status.use_case;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import inmemory.FederatedSubscriptionStatusCrudServiceInMemory;
import io.gravitee.apim.core.application_certificate.domain_service.FederatedMtlsCertificateRulesDomainService;
import io.gravitee.apim.core.application_certificate.model.FederatedMtlsCertificate;
import io.gravitee.apim.core.federated_subscription_status.model.FederatedSubscriptionStatus;
import io.gravitee.apim.core.federated_subscription_status.use_case.GetFederatedSubscriptionAccessUseCase.Input;
import io.gravitee.apim.core.federated_subscription_status.use_case.GetFederatedSubscriptionAccessUseCase.Subscription;
import io.gravitee.apim.infra.domain_service.federated_subscription_status.FederatedAccessPropertiesImpl;
import java.time.Duration;
import java.util.Date;
import java.util.List;
import org.junit.jupiter.api.Test;

class GetFederatedSubscriptionAccessUseCaseTest {

    private static final FederatedMtlsCertificate CERTIFICATE = new FederatedMtlsCertificate(
        "CN=consumer_alpha",
        "CN=Example CA",
        new Date(1_000),
        new Date(2_000)
    );

    private final FederatedSubscriptionStatusCrudServiceInMemory statusCrudService = new FederatedSubscriptionStatusCrudServiceInMemory();
    private final FederatedMtlsCertificateRulesDomainService rules = mock(FederatedMtlsCertificateRulesDomainService.class);
    private final GetFederatedSubscriptionAccessUseCase useCase = new GetFederatedSubscriptionAccessUseCase(
        statusCrudService,
        rules,
        new FederatedAccessPropertiesImpl(30, 5, 24, 10)
    );

    @Test
    void should_read_the_status_of_each_subscription_and_the_certificates_of_the_mtls_ones() {
        var status = FederatedSubscriptionStatus.builder()
            .subscriptionId("mtls")
            .status(FederatedSubscriptionStatus.Status.GRANTED)
            .build();
        statusCrudService.initWith(List.of(status, FederatedSubscriptionStatus.builder().subscriptionId("not-listed").build()));
        when(rules.certificatesOf("application-1", "consumer_alpha")).thenReturn(List.of(CERTIFICATE));

        var output = useCase.execute(
            new Input(
                List.of(
                    new Subscription("mtls", "application-1", "consumer_alpha"),
                    new Subscription("same-application", "application-1", "consumer_alpha"),
                    new Subscription("oauth", "application-1", null)
                )
            )
        );

        assertThat(output.statuses()).containsOnlyKeys("mtls").containsEntry("mtls", status);
        assertThat(output.certificates()).containsOnlyKeys("mtls", "same-application").containsEntry("mtls", List.of(CERTIFICATE));
        verify(rules, times(1)).certificatesOf(any(), any());
        assertThat(output.readAt()).isNotNull();
        assertThat(output.approvalWaitBound()).isEqualTo(Duration.ofMinutes(30));
    }

    @Test
    void should_read_nothing_for_no_subscription() {
        var output = useCase.execute(new Input(List.of()));

        assertThat(output.statuses()).isEmpty();
        assertThat(output.certificates()).isEmpty();
        verify(rules, never()).certificatesOf(any(), any());
    }

    @Test
    void should_read_no_certificate_for_a_subscription_without_application() {
        var output = useCase.execute(new Input(List.of(new Subscription("mtls", null, "consumer_alpha"))));

        assertThat(output.certificates()).isEmpty();
        verify(rules, never()).certificatesOf(any(), any());
    }

    @Test
    void should_show_the_other_applications_when_the_certificates_of_one_cannot_be_read() {
        when(rules.certificatesOf("application-1", "consumer_alpha")).thenThrow(new IllegalStateException("unreadable"));
        when(rules.certificatesOf("application-2", "consumer_beta")).thenReturn(List.of(CERTIFICATE));

        var output = useCase.execute(
            new Input(
                List.of(
                    new Subscription("unreadable", "application-1", "consumer_alpha"),
                    new Subscription("readable", "application-2", "consumer_beta")
                )
            )
        );

        assertThat(output.certificates()).containsOnlyKeys("readable").containsEntry("readable", List.of(CERTIFICATE));
    }
}
