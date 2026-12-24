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

import static fixtures.core.model.RoleFixtures.integrationPrimaryOwnerRoleId;
import static org.assertj.core.api.AssertionsForClassTypes.assertThat;
import static org.assertj.core.api.AssertionsForClassTypes.assertThatExceptionOfType;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import fixtures.core.model.AsyncJobFixture;
import fixtures.core.model.IntegrationFixture;
import fixtures.core.model.LicenseFixtures;
import inmemory.ApplicationQueryServiceInMemory;
import inmemory.AsyncJobQueryServiceInMemory;
import inmemory.FederatedSubscriptionStatusCrudServiceInMemory;
import inmemory.GroupQueryServiceInMemory;
import inmemory.InMemoryAlternative;
import inmemory.IntegrationAgentInMemory;
import inmemory.IntegrationCrudServiceInMemory;
import inmemory.LicenseCrudServiceInMemory;
import inmemory.MembershipCrudServiceInMemory;
import inmemory.MembershipQueryServiceInMemory;
import inmemory.RoleQueryServiceInMemory;
import inmemory.UserCrudServiceInMemory;
import io.gravitee.apim.core.application.model.ApplicationClientId;
import io.gravitee.apim.core.application.query_service.ApplicationQueryService;
import io.gravitee.apim.core.async_job.model.AsyncJob;
import io.gravitee.apim.core.exception.NotAllowedDomainException;
import io.gravitee.apim.core.federated_subscription_status.crud_service.FederatedSubscriptionStatusCrudService;
import io.gravitee.apim.core.federated_subscription_status.model.FederatedSubscriptionStatus;
import io.gravitee.apim.core.integration.exception.IntegrationNotFoundException;
import io.gravitee.apim.core.integration.model.Integration;
import io.gravitee.apim.core.integration.model.IntegrationAgentState;
import io.gravitee.apim.core.integration.model.IntegrationView;
import io.gravitee.apim.core.integration.service_provider.IntegrationAgent;
import io.gravitee.apim.core.integration.use_case.GetIntegrationUseCase.ApplicationVisibility;
import io.gravitee.apim.core.integration.use_case.GetIntegrationUseCase.Input;
import io.gravitee.apim.core.license.domain_service.LicenseDomainService;
import io.gravitee.apim.core.membership.domain_service.IntegrationPrimaryOwnerDomainService;
import io.gravitee.apim.core.membership.model.Membership;
import io.gravitee.apim.core.user.crud_service.UserCrudService;
import io.gravitee.apim.core.user.model.BaseUserEntity;
import io.gravitee.node.api.license.LicenseManager;
import io.gravitee.rest.api.model.ApplicationEntity;
import io.gravitee.rest.api.model.application.ApplicationSettings;
import io.gravitee.rest.api.model.application.SimpleApplicationSettings;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class GetIntegrationUseCaseTest {

    private static final String INTEGRATION_ID = "generated-id";
    private static final String NAME = "test-name";
    private static final String DESCRIPTION = "integration-description";
    private static final String PROVIDER = "test-provider";
    private static final ZonedDateTime CREATED_AT = Instant.parse("2020-02-03T20:22:02.00Z").atZone(ZoneId.systemDefault());
    private static final ZonedDateTime UPDATED_AT = CREATED_AT;
    private static final String ORGANIZATION_ID = "organization-id";
    private static final String ENV_ID = "my-env";
    private static final String USER_ID = "user-id";

    IntegrationCrudServiceInMemory integrationCrudServiceInMemory = new IntegrationCrudServiceInMemory();
    AsyncJobQueryServiceInMemory asyncJobQueryService = new AsyncJobQueryServiceInMemory();
    LicenseCrudServiceInMemory licenseCrudService = new LicenseCrudServiceInMemory();
    LicenseManager licenseManager = mock(LicenseManager.class);
    IntegrationAgentInMemory integrationAgent = new IntegrationAgentInMemory();
    MembershipCrudServiceInMemory membershipCrudServiceInMemory = new MembershipCrudServiceInMemory();
    RoleQueryServiceInMemory roleQueryServiceInMemory = new RoleQueryServiceInMemory();
    MembershipQueryServiceInMemory membershipQueryService = new MembershipQueryServiceInMemory(membershipCrudServiceInMemory);
    GroupQueryServiceInMemory groupQueryService = new GroupQueryServiceInMemory();
    UserCrudServiceInMemory userCrudService = new UserCrudServiceInMemory();
    ApplicationQueryServiceInMemory applicationQueryService = new ApplicationQueryServiceInMemory();
    FederatedSubscriptionStatusCrudServiceInMemory federatedSubscriptionStatusCrudService =
        new FederatedSubscriptionStatusCrudServiceInMemory();

    GetIntegrationUseCase usecase;

    @BeforeEach
    void setUp() {
        usecase = usecaseReading(applicationQueryService, federatedSubscriptionStatusCrudService);
        var integration = List.<Integration>of(IntegrationFixture.anApiIntegration().withId(INTEGRATION_ID));
        integrationCrudServiceInMemory.initWith(integration);
        federatedSubscriptionStatusCrudService.initWith(List.of());

        roleQueryServiceInMemory.resetSystemRoles(ORGANIZATION_ID);
        givenExistingUsers(
            List.of(BaseUserEntity.builder().id(USER_ID).firstname("Jane").lastname("Doe").email("jane.doe@gravitee.io").build())
        );
        givenExistingMemberships(
            List.of(
                Membership.builder()
                    .referenceType(Membership.ReferenceType.INTEGRATION)
                    .referenceId(INTEGRATION_ID)
                    .memberType(Membership.Type.USER)
                    .memberId(USER_ID)
                    .roleId(integrationPrimaryOwnerRoleId(ORGANIZATION_ID))
                    .build()
            )
        );

        when(licenseManager.getOrganizationLicenseOrPlatform(ORGANIZATION_ID)).thenReturn(LicenseFixtures.anEnterpriseLicense());
    }

    private GetIntegrationUseCase usecaseReading(ApplicationQueryService applications, FederatedSubscriptionStatusCrudService statuses) {
        return usecaseReading(applications, statuses, userCrudService);
    }

    private GetIntegrationUseCase usecaseReading(
        ApplicationQueryService applications,
        FederatedSubscriptionStatusCrudService statuses,
        UserCrudService users
    ) {
        return new GetIntegrationUseCase(
            integrationCrudServiceInMemory,
            asyncJobQueryService,
            new LicenseDomainService(licenseCrudService, licenseManager),
            integrationAgent,
            new IntegrationPrimaryOwnerDomainService(
                membershipCrudServiceInMemory,
                roleQueryServiceInMemory,
                membershipQueryService,
                userCrudService
            ),
            applications,
            statuses,
            users
        );
    }

    @AfterEach
    void tearDown() {
        Stream.of(
            integrationCrudServiceInMemory,
            asyncJobQueryService,
            licenseCrudService,
            integrationAgent,
            membershipCrudServiceInMemory,
            roleQueryServiceInMemory,
            membershipQueryService,
            groupQueryService,
            userCrudService,
            applicationQueryService
        ).forEach(InMemoryAlternative::reset);
    }

    @Test
    void should_get_integration() {
        //Given
        integrationAgent.configureAgentFor(INTEGRATION_ID, IntegrationAgent.Status.DISCONNECTED);
        var input = new Input(INTEGRATION_ID, ORGANIZATION_ID, ENV_ID);

        //When
        GetIntegrationUseCase.Output output = usecase.execute(input);

        //Then
        assertThat(output).isNotNull();
        assertThat(output.integration().getIntegration().id()).isEqualTo(INTEGRATION_ID);
        assertThat(output.integration())
            .extracting(
                view -> view.getIntegration().name(),
                view -> view.getIntegration().description(),
                view -> view.getIntegration().provider(),
                view -> view.getIntegration().environmentId(),
                view -> view.getIntegration().createdAt(),
                view -> view.getIntegration().updatedAt(),
                IntegrationView::getAgentStatus,
                IntegrationView::getPrimaryOwner
            )
            .containsExactly(
                NAME,
                DESCRIPTION,
                PROVIDER,
                ENV_ID,
                CREATED_AT,
                UPDATED_AT,
                IntegrationView.AgentStatus.DISCONNECTED,
                new IntegrationView.PrimaryOwner(USER_ID, "jane.doe@gravitee.io", "Jane Doe")
            );
    }

    @ParameterizedTest
    @CsvSource({ "2, false", "3, true" })
    void should_show_a_status_sync_error_once_a_watched_access_failed_three_reads_in_a_row(int failures, boolean syncError) {
        integrationAgent.configureAgentFor(INTEGRATION_ID, IntegrationAgent.Status.CONNECTED);
        federatedSubscriptionStatusCrudService.initWith(
            List.of(
                FederatedSubscriptionStatus.builder()
                    .subscriptionId("subscription-1")
                    .integrationId(INTEGRATION_ID)
                    .consecutiveReadFailures(failures)
                    .build(),
                FederatedSubscriptionStatus.builder()
                    .subscriptionId("subscription-2")
                    .integrationId("another-integration")
                    .consecutiveReadFailures(3)
                    .build()
            )
        );

        var output = usecase.execute(new Input(INTEGRATION_ID, ORGANIZATION_ID, ENV_ID));

        assertThat(output.integration().getStatusSyncError()).isEqualTo(syncError);
    }

    @Test
    void should_list_the_client_ids_starting_with_the_reserved_mtls_registration_prefix_on_a_solace_integration() {
        integrationCrudServiceInMemory.initWith(
            List.of(new Integration.ApiIntegration(INTEGRATION_ID, NAME, DESCRIPTION, "solace", ENV_ID, CREATED_AT, UPDATED_AT, Set.of()))
        );
        integrationAgent.configureAgentFor(INTEGRATION_ID, IntegrationAgent.Status.CONNECTED);
        applicationQueryService.initWith(
            List.of(
                application("app-1", "Legacy app", ENV_ID, "gravitee-mtls-legacy"),
                application("app-2", "Regular app", ENV_ID, "regular-client"),
                application("app-3", "Other env app", "other-env", "gravitee-mtls-other")
            )
        );

        var output = usecase.execute(new Input(INTEGRATION_ID, ORGANIZATION_ID, ENV_ID, true, ApplicationVisibility.ALL));

        assertThat(output.integration().getReservedPrefixClientIds()).isEqualTo(
            List.of(new ApplicationClientId("app-1", "Legacy app", "gravitee-mtls-legacy"))
        );
        assertThat(output.integration().getReservedPrefixClientIdCount()).isEqualTo(1);
    }

    @Test
    void should_only_count_the_reserved_client_ids_for_a_caller_who_cannot_read_the_applications() {
        integrationCrudServiceInMemory.initWith(
            List.of(new Integration.ApiIntegration(INTEGRATION_ID, NAME, DESCRIPTION, "solace", ENV_ID, CREATED_AT, UPDATED_AT, Set.of()))
        );
        integrationAgent.configureAgentFor(INTEGRATION_ID, IntegrationAgent.Status.CONNECTED);
        applicationQueryService.initWith(List.of(application("app-1", "Legacy app", ENV_ID, "gravitee-mtls-legacy")));

        var output = usecase.execute(new Input(INTEGRATION_ID, ORGANIZATION_ID, ENV_ID, true, ApplicationVisibility.NONE));

        assertThat(output.integration().getReservedPrefixClientIds()).isNull();
        assertThat(output.integration().getReservedPrefixClientIdCount()).isEqualTo(1);
    }

    @Test
    void should_not_list_reserved_client_ids_on_an_integration_of_another_provider() {
        integrationAgent.configureAgentFor(INTEGRATION_ID, IntegrationAgent.Status.CONNECTED);
        applicationQueryService.initWith(List.of(application("app-1", "Legacy app", ENV_ID, "gravitee-mtls-legacy")));

        var output = usecase.execute(new Input(INTEGRATION_ID, ORGANIZATION_ID, ENV_ID, true, ApplicationVisibility.ALL));

        assertThat(output.integration().getReservedPrefixClientIds()).isNull();
        assertThat(output.integration().getReservedPrefixClientIdCount()).isNull();
    }

    @Test
    void should_not_scan_the_reserved_client_ids_for_an_existence_check() {
        integrationCrudServiceInMemory.initWith(
            List.of(new Integration.ApiIntegration(INTEGRATION_ID, NAME, DESCRIPTION, "solace", ENV_ID, CREATED_AT, UPDATED_AT, Set.of()))
        );
        integrationAgent.configureAgentFor(INTEGRATION_ID, IntegrationAgent.Status.CONNECTED);
        applicationQueryService.initWith(List.of(application("app-1", "Legacy app", ENV_ID, "gravitee-mtls-legacy")));

        var output = usecase.execute(new Input(INTEGRATION_ID, ORGANIZATION_ID, ENV_ID));

        assertThat(output.integration().getReservedPrefixClientIds()).isNull();
        assertThat(output.integration().getReservedPrefixClientIdCount()).isNull();
    }

    @Test
    void should_only_list_the_reserved_client_ids_of_the_applications_the_caller_can_read() {
        givenASolaceIntegration();
        applicationQueryService.initWith(
            List.of(
                application("app-1", "Legacy app", ENV_ID, "gravitee-mtls-legacy"),
                application("app-2", "Someone else's app", ENV_ID, "gravitee-mtls-other")
            )
        );

        var output = usecase.execute(
            new Input(INTEGRATION_ID, ORGANIZATION_ID, ENV_ID, true, ApplicationVisibility.only(() -> Set.of("app-1", "app-9")))
        );

        assertThat(output.integration().getReservedPrefixClientIds()).isEqualTo(
            List.of(new ApplicationClientId("app-1", "Legacy app", "gravitee-mtls-legacy"))
        );
        assertThat(output.integration().getReservedPrefixClientIdCount()).isEqualTo(2);
    }

    @Test
    void should_list_no_reserved_client_id_to_a_caller_who_reads_none_of_the_applications() {
        givenASolaceIntegration();
        applicationQueryService.initWith(List.of(application("app-1", "Legacy app", ENV_ID, "gravitee-mtls-legacy")));

        var output = usecase.execute(new Input(INTEGRATION_ID, ORGANIZATION_ID, ENV_ID, true, ApplicationVisibility.only(Set::of)));

        assertThat(output.integration().getReservedPrefixClientIds()).isEqualTo(List.of());
        assertThat(output.integration().getReservedPrefixClientIdCount()).isEqualTo(1);
    }

    @Test
    void should_not_look_up_the_caller_applications_when_no_client_id_is_reserved() {
        givenASolaceIntegration();
        applicationQueryService.initWith(List.of(application("app-1", "Regular app", ENV_ID, "regular-client")));

        var output = usecase.execute(
            new Input(
                INTEGRATION_ID,
                ORGANIZATION_ID,
                ENV_ID,
                true,
                ApplicationVisibility.only(() -> {
                    throw new IllegalStateException("the caller's applications are looked up for nothing");
                })
            )
        );

        assertThat(output.integration().getReservedPrefixClientIds()).isEqualTo(List.of());
        assertThat(output.integration().getReservedPrefixClientIdCount()).isZero();
    }

    @Test
    void should_say_which_facts_could_not_be_read_and_give_the_integration() {
        givenASolaceIntegration();
        var statuses = mock(FederatedSubscriptionStatusCrudService.class);
        when(statuses.hasStatusSyncError(INTEGRATION_ID)).thenThrow(new IllegalStateException("no database"));
        var applications = mock(ApplicationQueryService.class);
        when(applications.findByClientIdPrefix(ENV_ID, "gravitee-mtls-")).thenThrow(new IllegalStateException("no database"));

        var view = usecaseReading(applications, statuses)
            .execute(new Input(INTEGRATION_ID, ORGANIZATION_ID, ENV_ID, true, ApplicationVisibility.ALL))
            .integration();

        assertThat(view.getUnavailableFacts()).isEqualTo(
            List.of(IntegrationView.UnavailableFact.STATUS_SYNC_ERROR, IntegrationView.UnavailableFact.RESERVED_PREFIX_CLIENT_IDS)
        );
        assertThat(view.getStatusSyncError()).isNull();
        assertThat(view.getReservedPrefixClientIds()).isNull();
        assertThat(view.getReservedPrefixClientIdCount()).isNull();
        assertThat(view.getAgentStatus()).isEqualTo(IntegrationView.AgentStatus.CONNECTED);
    }

    @Test
    void should_give_no_count_when_the_caller_applications_cannot_be_read() {
        givenASolaceIntegration();
        applicationQueryService.initWith(List.of(application("app-1", "Legacy app", ENV_ID, "gravitee-mtls-legacy")));
        ApplicationVisibility failing = ApplicationVisibility.only(() -> {
            throw new IllegalStateException("no database");
        });

        var view = usecase.execute(new Input(INTEGRATION_ID, ORGANIZATION_ID, ENV_ID, true, failing)).integration();

        assertThat(view.getUnavailableFacts()).isEqualTo(List.of(IntegrationView.UnavailableFact.RESERVED_PREFIX_CLIENT_IDS));
        assertThat(view.getReservedPrefixClientIdCount()).isNull();
        assertThat(view.getStatusSyncError()).isFalse();
    }

    @Test
    void should_name_no_unavailable_fact_when_all_were_read() {
        givenASolaceIntegration();

        var view = usecase.execute(new Input(INTEGRATION_ID, ORGANIZATION_ID, ENV_ID, true, ApplicationVisibility.ALL)).integration();

        assertThat(view.getUnavailableFacts()).isNull();
    }

    @Test
    void should_name_the_admins_who_declared_a_broker_self_hosted() {
        givenExistingUsers(List.of(BaseUserEntity.builder().id("nameless-user").build()));
        givenBrokersDeclaredBy(USER_ID, "nameless-user", "deleted-user");

        var view = usecase.execute(new Input(INTEGRATION_ID, ORGANIZATION_ID, ENV_ID)).integration();

        assertThat(view.getDeclarantNames()).isEqualTo(Map.of(USER_ID, "Jane Doe"));
    }

    @Test
    void should_give_the_integration_when_the_declaring_admins_cannot_be_read() {
        givenBrokersDeclaredBy(USER_ID);
        var users = mock(UserCrudService.class);
        when(users.findBaseUsersByIds(List.of(USER_ID))).thenThrow(new IllegalStateException("no database"));

        var view = usecaseReading(applicationQueryService, federatedSubscriptionStatusCrudService, users)
            .execute(new Input(INTEGRATION_ID, ORGANIZATION_ID, ENV_ID))
            .integration();

        assertThat(view.getDeclarantNames()).isNull();
        assertThat(view.getIntegration().id()).isEqualTo(INTEGRATION_ID);
    }

    @Test
    void should_not_read_users_when_no_broker_is_declared_self_hosted() {
        givenBrokersDeclaredBy();
        var users = mock(UserCrudService.class);

        usecaseReading(applicationQueryService, federatedSubscriptionStatusCrudService, users).execute(
            new Input(INTEGRATION_ID, ORGANIZATION_ID, ENV_ID)
        );

        verifyNoInteractions(users);
    }

    private void givenBrokersDeclaredBy(String... userIds) {
        var state = IntegrationAgentState.initial();
        for (var userId : userIds) {
            state = state.withSelfHostedDeclaration(
                new IntegrationAgentState.SelfHostedDeclaration("ms-" + userId, userId, Instant.EPOCH, "accepted", null)
            );
        }
        integrationCrudServiceInMemory.initWith(
            List.of(IntegrationFixture.anApiIntegration().withId(INTEGRATION_ID).withAgentState(state))
        );
    }

    private void givenASolaceIntegration() {
        integrationCrudServiceInMemory.initWith(
            List.of(new Integration.ApiIntegration(INTEGRATION_ID, NAME, DESCRIPTION, "solace", ENV_ID, CREATED_AT, UPDATED_AT, Set.of()))
        );
        integrationAgent.configureAgentFor(INTEGRATION_ID, IntegrationAgent.Status.CONNECTED);
    }

    private static ApplicationEntity application(String id, String name, String environmentId, String clientId) {
        var application = new ApplicationEntity();
        application.setId(id);
        application.setName(name);
        application.setEnvironmentId(environmentId);
        application.setSettings(ApplicationSettings.builder().app(SimpleApplicationSettings.builder().clientId(clientId).build()).build());
        return application;
    }

    @Test
    void should_return_integration_with_a_pending_job() {
        // Given
        integrationAgent.configureAgentFor(INTEGRATION_ID, IntegrationAgent.Status.DISCONNECTED);
        var job = givenAnAsyncJob(AsyncJobFixture.aPendingFederatedApiIngestionJob().withSourceId(INTEGRATION_ID));

        // When
        var output = usecase.execute(new Input(INTEGRATION_ID, ORGANIZATION_ID, ENV_ID));

        // Then
        assertThat(output.integration().getPendingJob()).isEqualTo(job);
    }

    @Test
    void should_throw_error_when_integration_not_found() {
        var input = new Input("not-existing-integration-id", ORGANIZATION_ID, ENV_ID);

        assertThatExceptionOfType(IntegrationNotFoundException.class)
            .isThrownBy(() -> usecase.execute(input))
            .withMessage("Integration not found.");
    }

    @Test
    void should_throw_when_no_enterprise_license_found() {
        // Given
        when(licenseManager.getOrganizationLicenseOrPlatform(ORGANIZATION_ID)).thenReturn(LicenseFixtures.anOssLicense());

        // When
        var throwable = Assertions.catchThrowable(() -> usecase.execute(new Input(INTEGRATION_ID, ORGANIZATION_ID, ENV_ID)));

        // Then
        assertThat(throwable).isInstanceOf(NotAllowedDomainException.class);
    }

    private AsyncJob givenAnAsyncJob(AsyncJob job) {
        asyncJobQueryService.initWith(List.of(job));
        return job;
    }

    private void givenExistingUsers(List<BaseUserEntity> users) {
        userCrudService.initWith(users);
    }

    private void givenExistingMemberships(List<Membership> memberships) {
        membershipCrudServiceInMemory.initWith(memberships);
    }
}
