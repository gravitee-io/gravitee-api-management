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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.InstanceOfAssertFactories.LIST;
import static org.mockito.Mockito.mock;

import io.gravitee.apim.core.api.crud_service.ApiCrudService;
import io.gravitee.apim.core.api_key.domain_service.GenerateApiKeyDomainService;
import io.gravitee.apim.core.api_key.domain_service.RevokeApiKeyDomainService;
import io.gravitee.apim.core.application.crud_service.ApplicationCrudService;
import io.gravitee.apim.core.application_certificate.domain_service.FederatedMtlsCertificateRulesDomainService;
import io.gravitee.apim.core.audit.domain_service.AuditDomainService;
import io.gravitee.apim.core.cn_reservation.crud_service.CnReservationCrudService;
import io.gravitee.apim.core.cn_reservation.domain_service.CnReservationDomainService;
import io.gravitee.apim.core.cn_reservation.query_service.CnApprovalInFlightQueryService;
import io.gravitee.apim.core.federated_subscription_status.crud_service.FederatedSubscriptionStatusCrudService;
import io.gravitee.apim.core.federated_subscription_status.domain_service.DeletionWarningDomainService;
import io.gravitee.apim.core.integration.crud_service.IntegrationCrudService;
import io.gravitee.apim.core.integration.domain_service.CertificateOnlyAccessDomainService;
import io.gravitee.apim.core.integration.service_provider.IntegrationAgent;
import io.gravitee.apim.core.membership.domain_service.ApplicationPrimaryOwnerDomainService;
import io.gravitee.apim.core.metadata.crud_service.MetadataCrudService;
import io.gravitee.apim.core.notification.domain_service.TriggerNotificationDomainService;
import io.gravitee.apim.core.plan.crud_service.PlanCrudService;
import io.gravitee.apim.core.subscription.crud_service.SubscriptionCrudService;
import io.gravitee.apim.core.subscription.domain_service.AcceptSubscriptionDomainService;
import io.gravitee.apim.core.subscription.domain_service.CloseSubscriptionDomainService;
import io.gravitee.apim.core.subscription.domain_service.RejectSubscriptionDomainService;
import io.gravitee.apim.core.subscription.query_service.SubscriptionQueryService;
import io.gravitee.apim.core.user.crud_service.UserCrudService;
import io.gravitee.apim.infra.query_service.subscription.SolaceNotFoundQueryServiceImpl;
import io.gravitee.apim.infra.service_provider.subscription.NoFederatedSubscribeLeftoverWatch;
import io.gravitee.repository.management.api.FederatedSubscriptionStatusRepository;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * Spring injects the federated mTLS approvals into the accept service, the withdrawals into the reject service and the
 * leftover watch into both, the certificate-only access check into the approval gate, and the deletion warning into the close
 * service.
 */
class FederatedMtlsApprovalWiringTest {

    @Test
    void should_wire_the_federated_mtls_approval_into_the_accept_service() {
        try (var context = new AnnotationConfigApplicationContext()) {
            for (var type : List.of(
                SubscriptionCrudService.class,
                AuditDomainService.class,
                ApiCrudService.class,
                ApplicationCrudService.class,
                PlanCrudService.class,
                GenerateApiKeyDomainService.class,
                IntegrationAgent.class,
                TriggerNotificationDomainService.class,
                UserCrudService.class,
                ApplicationPrimaryOwnerDomainService.class,
                MetadataCrudService.class,
                IntegrationCrudService.class,
                FederatedMtlsCertificateRulesDomainService.class,
                CnReservationDomainService.class,
                CnReservationCrudService.class,
                SubscriptionQueryService.class,
                CnApprovalInFlightQueryService.class,
                RevokeApiKeyDomainService.class,
                FederatedSubscriptionStatusRepository.class,
                FederatedSubscriptionStatusCrudService.class
            )) {
                registerMock(context, type);
            }
            context.register(
                CertificateOnlyAccessDomainService.class,
                FederatedMtlsApprovalDomainServiceImpl.class,
                AcceptSubscriptionDomainService.class,
                FederatedMtlsWithdrawalDomainServiceImpl.class,
                NoFederatedSubscribeLeftoverWatch.class,
                RejectSubscriptionDomainService.class,
                CloseSubscriptionDomainService.class,
                SolaceNotFoundQueryServiceImpl.class,
                DeletionWarningDomainService.class
            );
            context.refresh();

            var approval = context.getBean(FederatedMtlsApprovalDomainServiceImpl.class);
            assertThat(ReflectionTestUtils.getField(approval, "approvalRules"))
                .asInstanceOf(LIST)
                .containsExactly(context.getBean(CertificateOnlyAccessDomainService.class));
            assertThat(
                ReflectionTestUtils.getField(context.getBean(AcceptSubscriptionDomainService.class), "federatedMtlsApprovalDomainService")
            ).isSameAs(approval);
            var watch = context.getBean(NoFederatedSubscribeLeftoverWatch.class);
            assertThat(
                ReflectionTestUtils.getField(context.getBean(AcceptSubscriptionDomainService.class), "federatedSubscribeLeftoverWatch")
            ).isSameAs(watch);
            var withdrawal = context.getBean(FederatedMtlsWithdrawalDomainServiceImpl.class);
            assertThat(
                ReflectionTestUtils.getField(context.getBean(RejectSubscriptionDomainService.class), "federatedMtlsWithdrawalDomainService")
            ).isSameAs(withdrawal);
            assertThat(
                ReflectionTestUtils.getField(context.getBean(AcceptSubscriptionDomainService.class), "federatedMtlsWithdrawalDomainService")
            ).isSameAs(withdrawal);
            assertThat(ReflectionTestUtils.getField(withdrawal, "federatedSubscribeLeftoverWatch")).isSameAs(watch);
            assertThat(
                ReflectionTestUtils.getField(context.getBean(CloseSubscriptionDomainService.class), "solaceNotFoundQueryService")
            ).isSameAs(context.getBean(SolaceNotFoundQueryServiceImpl.class));
            assertThat(
                ReflectionTestUtils.getField(
                    context.getBean(CloseSubscriptionDomainService.class),
                    "federatedSubscriptionStatusCrudService"
                )
            ).isSameAs(context.getBean(FederatedSubscriptionStatusCrudService.class));
            assertThat(
                ReflectionTestUtils.getField(context.getBean(CloseSubscriptionDomainService.class), "deletionWarningDomainService")
            ).isSameAs(context.getBean(DeletionWarningDomainService.class));
        }
    }

    private static <T> void registerMock(AnnotationConfigApplicationContext context, Class<T> type) {
        context.registerBean(type, () -> mock(type));
    }
}
