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
package io.gravitee.apim.core.integration.use_case;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

import fixtures.core.model.IntegrationFixture;
import inmemory.AuditCrudServiceInMemory;
import inmemory.IntegrationCrudServiceInMemory;
import inmemory.UserCrudServiceInMemory;
import io.gravitee.apim.core.audit.domain_service.AuditDomainService;
import io.gravitee.apim.core.audit.model.AuditActor;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.exception.NotAllowedDomainException;
import io.gravitee.apim.core.exception.NotFoundDomainException;
import io.gravitee.apim.core.exception.ValidationDomainException;
import io.gravitee.apim.core.integration.exception.IntegrationNotFoundException;
import io.gravitee.apim.core.integration.model.IntegrationAgentState;
import io.gravitee.apim.core.integration.model.IntegrationAgentState.Broker;
import io.gravitee.apim.core.integration.model.IntegrationAgentState.SelfHostedDeclaration;
import io.gravitee.apim.core.permission.domain_service.PermissionDomainService;
import io.gravitee.apim.infra.json.jackson.JacksonJsonDiffProcessor;
import io.gravitee.common.utils.TimeProvider;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class SelfHostedBrokerUseCaseTest {

    private static final String ORGANIZATION_ID = "DEFAULT";
    private static final String ENVIRONMENT_ID = "my-env";
    private static final String USER_ID = "admin-user";
    private static final String INTEGRATION_ID = "integration-id";
    private static final String ACCEPTANCE = "Basic authentication is disabled on the Message VPN of this broker";
    private static final Instant NOW = Instant.parse("2026-12-22T10:00:00Z");
    private static final AuditInfo AUDIT_INFO = AuditInfo.builder()
        .organizationId(ORGANIZATION_ID)
        .environmentId(ENVIRONMENT_ID)
        .actor(AuditActor.builder().userId(USER_ID).build())
        .build();

    private final IntegrationCrudServiceInMemory integrationCrudService = new IntegrationCrudServiceInMemory();
    private final AuditCrudServiceInMemory auditCrudService = new AuditCrudServiceInMemory();

    @Mock
    private PermissionDomainService permissionDomainService;

    private DeclareSelfHostedBrokerUseCase declare;
    private WithdrawSelfHostedBrokerUseCase withdraw;

    @BeforeEach
    void setUp() {
        TimeProvider.overrideClock(Clock.fixed(NOW, ZoneId.of("UTC")));
        var auditDomainService = new AuditDomainService(auditCrudService, new UserCrudServiceInMemory(), new JacksonJsonDiffProcessor());
        declare = new DeclareSelfHostedBrokerUseCase(integrationCrudService, permissionDomainService, auditDomainService);
        withdraw = new WithdrawSelfHostedBrokerUseCase(integrationCrudService, permissionDomainService, auditDomainService);
        lenient().when(permissionDomainService.isAdmin(ORGANIZATION_ID, ENVIRONMENT_ID, USER_ID)).thenReturn(true);
        givenBrokers(
            new Broker("ms-onprem", null, null, null, null, null, null),
            new Broker("ms-gone", "cs-gone", "DOES_NOT_EXIST", null, null, null, null),
            new Broker("ms-blank", " ", "EXISTS", "ENABLED", null, null, null),
            new Broker("ms-cloud", "cs-cloud", "EXISTS", "ENABLED", null, null, null),
            new Broker("ms-failed", "cs-failed", "READ_FAILED", null, null, null, null),
            new Broker("ms-unread", "cs-unread", null, null, null, null, null)
        );
    }

    @AfterEach
    void tearDown() {
        TimeProvider.overrideClock(Clock.systemDefaultZone());
        integrationCrudService.reset();
        auditCrudService.reset();
    }

    @Nested
    class Declare {

        @Test
        void should_declare_a_service_without_cloud_service_id_and_audit_the_acceptance() {
            var output = declare.execute(declareInput("ms-onprem", "  " + ACCEPTANCE + " "));

            var expected = new SelfHostedDeclaration("ms-onprem", USER_ID, NOW, ACCEPTANCE, null);
            assertThat(output.declaration()).isEqualTo(expected);
            assertThat(output.prerequisite()).contains("basic authentication disabled on its Message VPN");
            assertThat(storedState().selfHostedDeclarations()).containsExactly(expected);
            assertThat(auditCrudService.storage())
                .singleElement()
                .satisfies(audit -> {
                    assertThat(audit.getEvent()).isEqualTo("SELF_HOSTED_BROKER_DECLARED");
                    assertThat(audit.getReferenceId()).isEqualTo(ENVIRONMENT_ID);
                    assertThat(audit.getUser()).isEqualTo(USER_ID);
                    assertThat(audit.getPatch()).contains(ACCEPTANCE).contains(INTEGRATION_ID).contains("ms-onprem");
                });
        }

        @Test
        void should_declare_a_service_a_solace_cloud_read_says_does_not_exist() {
            declare.execute(declareInput("ms-gone", ACCEPTANCE));

            assertThat(storedState().selfHostedDeclaration("ms-gone")).isPresent();
        }

        @Test
        void should_declare_a_service_with_a_blank_cloud_service_id() {
            declare.execute(declareInput("ms-blank", ACCEPTANCE));

            assertThat(storedState().selfHostedDeclaration("ms-blank")).isPresent();
        }

        @Test
        void should_replace_the_declaration_of_the_same_service() {
            declare.execute(declareInput("ms-onprem", "first"));
            declare.execute(declareInput("ms-onprem", ACCEPTANCE));

            assertThat(storedState().selfHostedDeclarations()).extracting(SelfHostedDeclaration::acceptance).containsExactly(ACCEPTANCE);
        }

        @Test
        void should_refuse_a_service_that_resolves_in_solace_cloud() {
            assertRefused("ms-cloud", ACCEPTANCE, "resolves in Solace Cloud");
        }

        @Test
        void should_refuse_a_service_whose_solace_cloud_read_failed() {
            assertRefused("ms-failed", ACCEPTANCE, "No successful Solace Cloud read");
        }

        @Test
        void should_refuse_a_service_with_cloud_service_id_never_read() {
            assertRefused("ms-unread", ACCEPTANCE, "No successful Solace Cloud read");
        }

        @Test
        void should_refuse_a_service_the_agent_never_read() {
            assertRefused("ms-unknown", ACCEPTANCE, "no broker with messaging service id ms-unknown");
        }

        @Test
        void should_refuse_a_blank_acceptance() {
            assertRefused("ms-onprem", "  ", "Accept the self-hosted prerequisite");
        }

        @Test
        void should_refuse_a_missing_acceptance() {
            assertRefused("ms-onprem", null, "Accept the self-hosted prerequisite");
        }

        @Test
        void should_refuse_an_acceptance_too_long() {
            assertRefused("ms-onprem", "a".repeat(DeclareSelfHostedBrokerUseCase.MAX_ACCEPTANCE_LENGTH + 1), "longer than");
        }

        @Test
        void should_accept_an_acceptance_at_the_maximum_length() {
            declare.execute(declareInput("ms-onprem", "a".repeat(DeclareSelfHostedBrokerUseCase.MAX_ACCEPTANCE_LENGTH)));

            assertThat(storedState().selfHostedDeclaration("ms-onprem")).isPresent();
        }

        @Test
        void should_refuse_a_caller_who_is_not_environment_admin() {
            when(permissionDomainService.isAdmin(ORGANIZATION_ID, ENVIRONMENT_ID, USER_ID)).thenReturn(false);

            assertThatThrownBy(() -> declare.execute(declareInput("ms-onprem", ACCEPTANCE))).isInstanceOf(NotAllowedDomainException.class);
            assertNothingDeclared();
        }

        @Test
        void should_refuse_an_integration_of_another_environment() {
            integrationCrudService.initWith(
                List.of(IntegrationFixture.anApiIntegration().withEnvironmentId("other-env").withAgentState(storedState()))
            );

            assertThatThrownBy(() -> declare.execute(declareInput("ms-onprem", ACCEPTANCE))).isInstanceOf(
                IntegrationNotFoundException.class
            );
            assertNothingDeclared();
        }

        private void assertRefused(String messagingServiceId, String acceptance, String reason) {
            assertThatThrownBy(() -> declare.execute(declareInput(messagingServiceId, acceptance)))
                .isInstanceOf(ValidationDomainException.class)
                .hasMessageContaining(reason);
            assertNothingDeclared();
        }
    }

    @Nested
    class Withdraw {

        @Test
        void should_withdraw_a_declaration_and_audit_it() {
            declare.execute(declareInput("ms-onprem", ACCEPTANCE));
            declare.execute(declareInput("ms-gone", ACCEPTANCE));
            auditCrudService.reset();

            withdraw.execute(new WithdrawSelfHostedBrokerUseCase.Input(INTEGRATION_ID, "ms-onprem", AUDIT_INFO));

            assertThat(storedState().selfHostedDeclarations())
                .extracting(SelfHostedDeclaration::messagingServiceId)
                .containsExactly("ms-gone");
            assertThat(auditCrudService.storage())
                .singleElement()
                .satisfies(audit -> {
                    assertThat(audit.getEvent()).isEqualTo("SELF_HOSTED_BROKER_WITHDRAWN");
                    assertThat(audit.getUser()).isEqualTo(USER_ID);
                    assertThat(audit.getPatch()).contains("ms-onprem").contains(ACCEPTANCE);
                });
        }

        @Test
        void should_refuse_an_integration_of_another_environment() {
            declare.execute(declareInput("ms-onprem", ACCEPTANCE));
            integrationCrudService.initWith(
                List.of(IntegrationFixture.anApiIntegration().withEnvironmentId("other-env").withAgentState(storedState()))
            );
            auditCrudService.reset();

            assertThatThrownBy(() ->
                withdraw.execute(new WithdrawSelfHostedBrokerUseCase.Input(INTEGRATION_ID, "ms-onprem", AUDIT_INFO))
            ).isInstanceOf(IntegrationNotFoundException.class);
            assertThat(storedState().selfHostedDeclaration("ms-onprem")).isPresent();
            assertThat(auditCrudService.storage()).isEmpty();
        }

        @Test
        void should_refuse_a_service_not_declared() {
            assertThatThrownBy(() ->
                withdraw.execute(new WithdrawSelfHostedBrokerUseCase.Input(INTEGRATION_ID, "ms-onprem", AUDIT_INFO))
            ).isInstanceOf(NotFoundDomainException.class);
            assertThat(auditCrudService.storage()).isEmpty();
        }

        @Test
        void should_refuse_a_caller_who_is_not_environment_admin() {
            declare.execute(declareInput("ms-onprem", ACCEPTANCE));
            when(permissionDomainService.isAdmin(ORGANIZATION_ID, ENVIRONMENT_ID, USER_ID)).thenReturn(false);

            assertThatThrownBy(() ->
                withdraw.execute(new WithdrawSelfHostedBrokerUseCase.Input(INTEGRATION_ID, "ms-onprem", AUDIT_INFO))
            ).isInstanceOf(NotAllowedDomainException.class);
            assertThat(storedState().selfHostedDeclaration("ms-onprem")).isPresent();
        }
    }

    private void assertNothingDeclared() {
        assertThat(storedState().selfHostedDeclarations()).isNull();
        assertThat(auditCrudService.storage()).isEmpty();
    }

    private void givenBrokers(Broker... brokers) {
        var state = new IntegrationAgentState(
            Set.of("identity", "mtls"),
            true,
            "org",
            "org",
            Map.of(),
            Map.of("product-1", List.of(brokers)),
            null
        );
        integrationCrudService.initWith(
            List.of(IntegrationFixture.anApiIntegration().withEnvironmentId(ENVIRONMENT_ID).withAgentState(state))
        );
    }

    private IntegrationAgentState storedState() {
        return integrationCrudService.findApiIntegrationById(INTEGRATION_ID).orElseThrow().agentStateOrInitial();
    }

    private static DeclareSelfHostedBrokerUseCase.Input declareInput(String messagingServiceId, String acceptance) {
        return new DeclareSelfHostedBrokerUseCase.Input(INTEGRATION_ID, messagingServiceId, acceptance, AUDIT_INFO);
    }
}
