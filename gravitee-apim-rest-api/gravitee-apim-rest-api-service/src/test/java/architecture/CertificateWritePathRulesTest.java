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
package architecture;

import static com.tngtech.archunit.core.domain.JavaClass.Predicates.assignableTo;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static org.assertj.core.api.Assertions.assertThat;

import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import io.gravitee.apim.core.integration.service_provider.IntegrationAgent;
import io.gravitee.apim.core.subscription.domain_service.AcceptSubscriptionDomainService;
import io.gravitee.apim.core.subscription.domain_service.FederatedSubscriptionsClosureDomainService;
import io.gravitee.apim.core.subscription.use_case.AcceptSubscriptionUseCase;
import io.gravitee.apim.infra.domain_service.application_certificates.ClientCertificateDomainServiceImpl;
import io.gravitee.apim.infra.domain_service.application_certificates.FederatedMtlsCertificateRulesDomainServiceImpl;
import io.gravitee.apim.infra.domain_service.application_certificates.MtlsSubscriptionSyncDomainServiceImpl;
import io.gravitee.apim.infra.domain_service.cn_reservation.CnReservationDomainServiceImpl;
import io.gravitee.rest.api.service.impl.ApplicationServiceImpl;
import org.junit.jupiter.api.Test;

/**
 * A certificate renewal with the same CN must send nothing to a federation agent: the certificate write path never
 * reaches the integration agent, nor the subscription approval that sends it commands.
 */
public class CertificateWritePathRulesTest extends AbstractApimArchitectureTest {

    private static final Class<?>[] CERTIFICATE_WRITE_PATH = {
        ClientCertificateDomainServiceImpl.class,
        MtlsSubscriptionSyncDomainServiceImpl.class,
        FederatedMtlsCertificateRulesDomainServiceImpl.class,
        CnReservationDomainServiceImpl.class,
        ApplicationServiceImpl.class,
    };

    @Test
    public void certificate_writes_should_not_reach_the_integration_agent() {
        // The shared import covers io.gravitee.apim only, and ApplicationServiceImpl lives outside it.
        var classes = new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackagesOf(CERTIFICATE_WRITE_PATH);

        noClasses()
            .that()
            .belongToAnyOf(CERTIFICATE_WRITE_PATH)
            .should()
            .dependOnClassesThat(
                assignableTo(IntegrationAgent.class)
                    .or(assignableTo(AcceptSubscriptionDomainService.class))
                    .or(assignableTo(AcceptSubscriptionUseCase.class))
            )
            .check(classes);
    }

    @Test
    public void only_the_application_archive_should_close_federated_subscriptions() {
        // The closure sends commands to the agent: the certificate writes of ApplicationServiceImpl must not reach it.
        var callers = new ClassFileImporter()
            .importClasses(ApplicationServiceImpl.class)
            .get(ApplicationServiceImpl.class)
            .getCodeUnits()
            .stream()
            .filter(codeUnit ->
                codeUnit
                    .getCallsFromSelf()
                    .stream()
                    .anyMatch(call -> call.getTargetOwner().isAssignableTo(FederatedSubscriptionsClosureDomainService.class))
            )
            .map(codeUnit -> codeUnit.getName())
            .toList();

        assertThat(callers).containsOnly("archive");
    }
}
