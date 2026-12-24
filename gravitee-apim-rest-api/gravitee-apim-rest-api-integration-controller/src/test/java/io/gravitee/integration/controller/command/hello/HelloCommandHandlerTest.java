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
package io.gravitee.integration.controller.command.hello;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import inmemory.EnvironmentCrudServiceInMemory;
import inmemory.InMemoryAlternative;
import inmemory.IntegrationCrudServiceInMemory;
import io.gravitee.apim.core.environment.model.Environment;
import io.gravitee.apim.core.exception.TechnicalDomainException;
import io.gravitee.apim.core.federated_subscription_status.use_case.SendWatchedListUseCase;
import io.gravitee.apim.core.integration.model.Integration;
import io.gravitee.apim.core.integration.model.IntegrationAgentState;
import io.gravitee.apim.core.integration.use_case.CheckIntegrationUseCase;
import io.gravitee.apim.core.integration.use_case.RecordIntegrationAgentConnectionUseCase;
import io.gravitee.apim.core.permission.domain_service.PermissionDomainService;
import io.gravitee.apim.infra.integration.IntegrationAgentCapabilities;
import io.gravitee.common.utils.TimeProvider;
import io.gravitee.exchange.api.command.CommandStatus;
import io.gravitee.exchange.api.command.hello.HelloReplyPayload;
import io.gravitee.integration.api.command.IntegrationCommandType;
import io.gravitee.integration.api.command.hello.HelloCommand;
import io.gravitee.integration.api.model.OrganizationRead;
import io.gravitee.integration.controller.command.IntegrationCommandContext;
import io.gravitee.integration.controller.command.IntegrationControllerCommandHandlerFactory;
import io.gravitee.integration.controller.command.status.WatchedListSender;
import io.gravitee.node.api.cache.CacheConfiguration;
import io.gravitee.node.api.cache.CacheManager;
import io.gravitee.node.plugin.cache.common.InMemoryCache;
import io.gravitee.rest.api.model.permissions.RolePermission;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import io.reactivex.rxjava3.core.Single;
import io.reactivex.rxjava3.schedulers.Schedulers;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

class HelloCommandHandlerTest {

    private static final Instant INSTANT_NOW = Instant.parse("2023-10-22T10:15:30Z");
    private static final String ORGANIZATION_ID = "organization-id";
    private static final String USER_ID = "user-id";
    private static final Environment ENVIRONMENT = Environment.builder().id("env1").organizationId(ORGANIZATION_ID).build();
    private static final String COMMAND_ID = "command-id";
    private static final String INTEGRATION_ID = "my-integration-id";
    private static final String INTEGRATION_PROVIDER = "aws-api-gateway";

    private static final IntegrationCommandContext CONTEXT = new IntegrationCommandContext(true, ORGANIZATION_ID, USER_ID);
    private static final HelloCommand COMMAND = new HelloCommand(
        COMMAND_ID,
        new HelloCommand.Payload(INTEGRATION_ID, INTEGRATION_PROVIDER)
    );

    IntegrationCrudServiceInMemory integrationCrudServiceInMemory = new IntegrationCrudServiceInMemory();
    EnvironmentCrudServiceInMemory environmentCrudService = new EnvironmentCrudServiceInMemory();
    PermissionDomainService permissionDomainService = mock(PermissionDomainService.class);
    IntegrationAgentCapabilities agentCapabilities;
    SendWatchedListUseCase sendWatchedListUseCase = mock(SendWatchedListUseCase.class);
    HelloCommandHandler commandHandler;

    @BeforeAll
    static void beforeAll() {
        TimeProvider.overrideClock(Clock.fixed(INSTANT_NOW, ZoneId.systemDefault()));
    }

    @AfterAll
    static void afterAll() {
        TimeProvider.overrideClock(Clock.systemDefaultZone());
    }

    @BeforeEach
    void setUp() {
        var cacheManager = mock(CacheManager.class);
        when(cacheManager.getOrCreateCache(any(), any(CacheConfiguration.class))).thenReturn(
            new InMemoryCache<>("capabilities", CacheConfiguration.builder().build())
        );
        agentCapabilities = new IntegrationAgentCapabilities(cacheManager);
        when(sendWatchedListUseCase.execute(any())).thenReturn(Single.just(new SendWatchedListUseCase.Output(null, null)));
        var factory = new IntegrationControllerCommandHandlerFactory(
            new CheckIntegrationUseCase(integrationCrudServiceInMemory, environmentCrudService, permissionDomainService),
            null,
            agentCapabilities,
            new RecordIntegrationAgentConnectionUseCase(integrationCrudServiceInMemory),
            null,
            sendWatchedListUseCase,
            null,
            null,
            null,
            Schedulers.trampoline()
        );

        commandHandler = (HelloCommandHandler) factory
            .buildCommandHandlers(CONTEXT)
            .stream()
            .filter(handler -> handler.supportType().equals(IntegrationCommandType.HELLO.name()))
            .findFirst()
            .orElseThrow(() -> new IllegalStateException("No handler found for type [HELLO]"));

        environmentCrudService.initWith(List.of(ENVIRONMENT));
    }

    @AfterEach
    void tearDown() {
        Stream.of(environmentCrudService, integrationCrudServiceInMemory).forEach(InMemoryAlternative::reset);
    }

    @Test
    void should_reply_succeeded_when_integration_exists() {
        var integration = givenIntegration(
            new Integration.ApiIntegration(
                INTEGRATION_ID,
                "test-name",
                "integration-description",
                INTEGRATION_PROVIDER,
                ENVIRONMENT.getId(),
                Instant.parse("2020-02-03T20:22:02.00Z").atZone(ZoneId.systemDefault()),
                Instant.parse("2020-02-03T20:22:02.00Z").atZone(ZoneId.systemDefault()),
                Set.of()
            )
        );
        givenPermission(
            RolePermission.ENVIRONMENT_INTEGRATION,
            ENVIRONMENT.getId(),
            RolePermissionAction.CREATE,
            RolePermissionAction.READ,
            RolePermissionAction.UPDATE,
            RolePermissionAction.DELETE
        );

        commandHandler
            .handle(COMMAND)
            .test()
            .awaitDone(10, TimeUnit.SECONDS)
            .assertValue(reply -> {
                SoftAssertions.assertSoftly(soft -> {
                    soft.assertThat(reply.getCommandStatus()).isEqualTo(CommandStatus.SUCCEEDED);
                    soft.assertThat(reply.getCommandId()).isEqualTo(COMMAND_ID);
                    soft.assertThat(reply.getPayload()).isEqualTo(HelloReplyPayload.builder().targetId(integration.id()).build());
                });

                return true;
            })
            .assertNoErrors();
        verify(sendWatchedListUseCase).execute(new SendWatchedListUseCase.Input(INTEGRATION_ID, null, false));
    }

    @Test
    void should_keep_the_capabilities_the_agent_declared() {
        givenAnExistingIntegration();

        commandHandler
            .handle(
                new HelloCommand(
                    COMMAND_ID,
                    new HelloCommand.Payload(
                        INTEGRATION_ID,
                        INTEGRATION_PROVIDER,
                        Set.of(HelloCommand.CAPABILITY_SUBSCRIPTION_VALUES),
                        null
                    )
                )
            )
            .test()
            .awaitDone(10, TimeUnit.SECONDS)
            .assertNoErrors();

        assertThat(agentCapabilities.supports(INTEGRATION_ID, HelloCommand.CAPABILITY_SUBSCRIPTION_VALUES)).isTrue();
    }

    @Test
    void should_forget_previous_capabilities_when_the_agent_declares_none() {
        givenAnExistingIntegration();
        agentCapabilities.register(INTEGRATION_ID, Set.of(HelloCommand.CAPABILITY_SUBSCRIPTION_VALUES));

        commandHandler.handle(COMMAND).test().awaitDone(10, TimeUnit.SECONDS).assertNoErrors();

        assertThat(agentCapabilities.supports(INTEGRATION_ID, HelloCommand.CAPABILITY_SUBSCRIPTION_VALUES)).isFalse();
    }

    @Test
    void should_not_keep_capabilities_when_the_integration_does_not_exist() {
        commandHandler
            .handle(
                new HelloCommand(
                    COMMAND_ID,
                    new HelloCommand.Payload(
                        INTEGRATION_ID,
                        INTEGRATION_PROVIDER,
                        Set.of(HelloCommand.CAPABILITY_SUBSCRIPTION_VALUES),
                        null
                    )
                )
            )
            .test()
            .awaitDone(10, TimeUnit.SECONDS)
            .assertNoErrors();

        assertThat(agentCapabilities.supports(INTEGRATION_ID, HelloCommand.CAPABILITY_SUBSCRIPTION_VALUES)).isFalse();
    }

    @Test
    void should_record_the_capabilities_and_the_organization_the_agent_reports() {
        givenIntegration(solaceIntegration(null));
        givenEnvironmentIntegrationPermission();

        commandHandler.handle(upgradedAgentHello("org-1")).test().awaitDone(10, TimeUnit.SECONDS).assertNoErrors();

        var state = integrationCrudServiceInMemory.findApiIntegrationById(INTEGRATION_ID).orElseThrow().agentState();
        SoftAssertions.assertSoftly(soft -> {
            soft.assertThat(state.capabilities()).containsExactlyInAnyOrder("mtls", "identity");
            soft.assertThat(state.identityReported()).isTrue();
            soft.assertThat(state.recordedOrganizationId()).isEqualTo("org-1");
            soft.assertThat(state.held()).isFalse();
        });
    }

    @Test
    void should_reply_succeeded_and_hold_the_integration_when_the_agent_reads_another_organization() {
        givenIntegration(solaceIntegration(IntegrationAgentState.initial().connected(Set.of("mtls", "identity"), "org-1")));
        givenEnvironmentIntegrationPermission();

        commandHandler
            .handle(upgradedAgentHello("org-2"))
            .test()
            .awaitDone(10, TimeUnit.SECONDS)
            .assertValue(reply -> reply.getCommandStatus() == CommandStatus.SUCCEEDED);

        var state = integrationCrudServiceInMemory.findApiIntegrationById(INTEGRATION_ID).orElseThrow().agentState();
        SoftAssertions.assertSoftly(soft -> {
            soft.assertThat(state.recordedOrganizationId()).isEqualTo("org-1");
            soft.assertThat(state.holdMessage()).isEqualTo("Organization mismatch: reconnect the agent to org-1");
        });
    }

    @Test
    void should_record_nothing_when_the_check_fails() {
        givenIntegration(solaceIntegration(null));

        commandHandler.handle(upgradedAgentHello("org-1")).test().awaitDone(10, TimeUnit.SECONDS).assertNoErrors();

        assertThat(integrationCrudServiceInMemory.findApiIntegrationById(INTEGRATION_ID).orElseThrow().agentState()).isNull();
    }

    private static Integration.ApiIntegration solaceIntegration(IntegrationAgentState state) {
        return new Integration.ApiIntegration(
            INTEGRATION_ID,
            "test-name",
            "integration-description",
            "solace",
            ENVIRONMENT.getId(),
            Instant.parse("2020-02-03T20:22:02.00Z").atZone(ZoneId.systemDefault()),
            Instant.parse("2020-02-03T20:22:02.00Z").atZone(ZoneId.systemDefault()),
            Set.of(),
            state
        );
    }

    private static HelloCommand upgradedAgentHello(String organizationId) {
        return new HelloCommand(
            COMMAND_ID,
            new HelloCommand.Payload(INTEGRATION_ID, "solace", Set.of("mtls", "identity"), new OrganizationRead(organizationId, null))
        );
    }

    private void givenEnvironmentIntegrationPermission() {
        givenPermission(
            RolePermission.ENVIRONMENT_INTEGRATION,
            ENVIRONMENT.getId(),
            RolePermissionAction.CREATE,
            RolePermissionAction.READ,
            RolePermissionAction.UPDATE,
            RolePermissionAction.DELETE
        );
    }

    @Test
    void should_reply_error_when_integration_does_not_exist() {
        commandHandler
            .handle(COMMAND)
            .test()
            .awaitDone(10, TimeUnit.SECONDS)
            .assertValue(reply -> {
                SoftAssertions.assertSoftly(soft -> {
                    soft.assertThat(reply.getCommandStatus()).isEqualTo(CommandStatus.ERROR);
                    soft.assertThat(reply.getCommandId()).isEqualTo(COMMAND_ID);
                    soft.assertThat(reply.getErrorDetails()).isEqualTo("Integration [id=my-integration-id] not found");
                });

                return true;
            })
            .assertNoErrors();
    }

    @Test
    void should_reply_error_when_integration_exist_but_provider_mismatch() {
        givenIntegration(
            new Integration.ApiIntegration(
                "my-integration-id",
                "test-name",
                "integration-description",
                "other",
                ENVIRONMENT.getId(),
                Instant.parse("2020-02-03T20:22:02.00Z").atZone(ZoneId.systemDefault()),
                Instant.parse("2020-02-03T20:22:02.00Z").atZone(ZoneId.systemDefault()),
                Set.of()
            )
        );
        givenPermission(
            RolePermission.ENVIRONMENT_INTEGRATION,
            ENVIRONMENT.getId(),
            RolePermissionAction.CREATE,
            RolePermissionAction.READ,
            RolePermissionAction.UPDATE,
            RolePermissionAction.DELETE
        );

        commandHandler
            .handle(COMMAND)
            .test()
            .awaitDone(10, TimeUnit.SECONDS)
            .assertValue(reply -> {
                SoftAssertions.assertSoftly(soft -> {
                    soft.assertThat(reply.getCommandStatus()).isEqualTo(CommandStatus.ERROR);
                    soft.assertThat(reply.getCommandId()).isEqualTo(COMMAND_ID);
                    soft
                        .assertThat(reply.getErrorDetails())
                        .isEqualTo("Integration [id=my-integration-id] does not match. Expected provider [provider=other]");
                });

                return true;
            })
            .assertNoErrors();
    }

    @Test
    void should_reply_error_when_exception_occurs() {
        var spied = Mockito.spy(integrationCrudServiceInMemory);
        lenient().when(spied.findById(any())).thenThrow(new TechnicalDomainException("error"));
        commandHandler = new HelloCommandHandler(
            new CheckIntegrationUseCase(spied, environmentCrudService, permissionDomainService),
            agentCapabilities,
            new RecordIntegrationAgentConnectionUseCase(spied),
            new WatchedListSender(sendWatchedListUseCase, Schedulers.trampoline()),
            CONTEXT
        );

        commandHandler
            .handle(COMMAND)
            .test()
            .awaitDone(10, TimeUnit.SECONDS)
            .assertValue(reply -> {
                SoftAssertions.assertSoftly(soft -> {
                    soft.assertThat(reply.getCommandStatus()).isEqualTo(CommandStatus.ERROR);
                    soft.assertThat(reply.getCommandId()).isEqualTo(COMMAND_ID);
                    soft.assertThat(reply.getErrorDetails()).isEqualTo("error");
                });

                return true;
            })
            .assertNoErrors();
    }

    private void givenAnExistingIntegration() {
        givenIntegration(
            new Integration.ApiIntegration(
                INTEGRATION_ID,
                "test-name",
                "integration-description",
                INTEGRATION_PROVIDER,
                ENVIRONMENT.getId(),
                Instant.parse("2020-02-03T20:22:02.00Z").atZone(ZoneId.systemDefault()),
                Instant.parse("2020-02-03T20:22:02.00Z").atZone(ZoneId.systemDefault()),
                Set.of()
            )
        );
        givenPermission(
            RolePermission.ENVIRONMENT_INTEGRATION,
            ENVIRONMENT.getId(),
            RolePermissionAction.CREATE,
            RolePermissionAction.READ,
            RolePermissionAction.UPDATE,
            RolePermissionAction.DELETE
        );
    }

    @Test
    void should_reply_a_generic_error_when_the_agent_connection_cannot_be_recorded() {
        givenIntegration(solaceIntegration(null));
        givenEnvironmentIntegrationPermission();
        var context = new IntegrationCommandContext(true, ORGANIZATION_ID, USER_ID);
        var recordUseCase = mock(RecordIntegrationAgentConnectionUseCase.class);
        Mockito.doThrow(new TechnicalDomainException("connection refused by db-host:5432")).when(recordUseCase).execute(any());
        commandHandler = new HelloCommandHandler(
            new CheckIntegrationUseCase(integrationCrudServiceInMemory, environmentCrudService, permissionDomainService),
            agentCapabilities,
            recordUseCase,
            new WatchedListSender(sendWatchedListUseCase, Schedulers.trampoline()),
            context
        );

        commandHandler
            .handle(upgradedAgentHello("org-1"))
            .test()
            .awaitDone(10, TimeUnit.SECONDS)
            .assertValue(reply -> {
                SoftAssertions.assertSoftly(soft -> {
                    soft.assertThat(reply.getCommandStatus()).isEqualTo(CommandStatus.ERROR);
                    soft.assertThat(reply.getErrorDetails()).isEqualTo("Unable to record the agent connection");
                });
                return true;
            })
            .assertNoErrors();

        assertThat(context.getIntegrationId()).isNull();
        assertThat(agentCapabilities.supports(INTEGRATION_ID, "mtls")).isFalse();
        verifyNoInteractions(sendWatchedListUseCase);
    }

    private Integration givenIntegration(Integration integration) {
        integrationCrudServiceInMemory.initWith(List.of(integration));
        return integration;
    }

    private void givenPermission(RolePermission rolePermission, String referenceId, RolePermissionAction... acls) {
        when(permissionDomainService.hasExactPermissions(ORGANIZATION_ID, USER_ID, rolePermission, referenceId, acls)).thenReturn(true);
    }
}
