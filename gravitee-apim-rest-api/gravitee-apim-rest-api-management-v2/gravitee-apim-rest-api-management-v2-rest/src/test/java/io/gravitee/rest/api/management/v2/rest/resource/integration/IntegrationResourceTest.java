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
package io.gravitee.rest.api.management.v2.rest.resource.integration;

import static assertions.MAPIAssertions.assertThat;
import static io.gravitee.common.http.HttpStatusCode.BAD_REQUEST_400;
import static io.gravitee.common.http.HttpStatusCode.FORBIDDEN_403;
import static io.gravitee.common.http.HttpStatusCode.NOT_FOUND_404;
import static io.gravitee.common.http.HttpStatusCode.NO_CONTENT_204;
import static io.gravitee.common.http.HttpStatusCode.OK_200;
import static io.gravitee.rest.api.management.v2.rest.model.IngestionPreviewResponseApisInner.StateEnum.NEW;
import static io.gravitee.rest.api.management.v2.rest.resource.integration.IntegrationsResourceTest.INTEGRATION_PROVIDER;
import static jakarta.ws.rs.client.Entity.json;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.when;

import fixtures.core.model.ApiFixtures;
import fixtures.core.model.AsyncJobFixture;
import fixtures.core.model.IntegrationApiFixtures;
import fixtures.core.model.IntegrationFixture;
import fixtures.core.model.LicenseFixtures;
import fixtures.core.model.PlanFixtures;
import fixtures.core.model.SubscriptionFixtures;
import inmemory.ApiCrudServiceInMemory;
import inmemory.ApplicationCrudServiceInMemory;
import inmemory.ApplicationQueryServiceInMemory;
import inmemory.AsyncJobCrudServiceInMemory;
import inmemory.AuditCrudServiceInMemory;
import inmemory.CnReservationCrudServiceInMemory;
import inmemory.FederatedSubscriptionStatusCrudServiceInMemory;
import inmemory.InMemoryAlternative;
import inmemory.IntegrationAgentInMemory;
import inmemory.IntegrationCrudServiceInMemory;
import inmemory.PlanCrudServiceInMemory;
import inmemory.SubscriptionCrudServiceInMemory;
import io.gravitee.apim.core.api.model.Api;
import io.gravitee.apim.core.async_job.model.AsyncJob;
import io.gravitee.apim.core.cn_reservation.domain_service.CnReservationDomainService;
import io.gravitee.apim.core.cn_reservation.model.CnReservation;
import io.gravitee.apim.core.federated_subscription_status.model.FederatedSubscriptionStatus;
import io.gravitee.apim.core.group.model.Group;
import io.gravitee.apim.core.integration.service_provider.IntegrationAgent;
import io.gravitee.apim.core.membership.model.Membership;
import io.gravitee.apim.core.subscription.model.SubscriptionEntity;
import io.gravitee.apim.core.user.model.BaseUserEntity;
import io.gravitee.common.http.HttpStatusCode;
import io.gravitee.definition.model.federation.FederatedPlan;
import io.gravitee.node.api.license.LicenseManager;
import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.rest.api.management.v2.rest.model.ApisIngest;
import io.gravitee.rest.api.management.v2.rest.model.AsyncJobStatus;
import io.gravitee.rest.api.management.v2.rest.model.BrokerBasicAuthenticationRead;
import io.gravitee.rest.api.management.v2.rest.model.CnReservationRelease;
import io.gravitee.rest.api.management.v2.rest.model.CnReservationReleaseResponse;
import io.gravitee.rest.api.management.v2.rest.model.CnReservationReleaseResponseHolder;
import io.gravitee.rest.api.management.v2.rest.model.DeletedIngestedApisResponse;
import io.gravitee.rest.api.management.v2.rest.model.FederatedAccessRequest;
import io.gravitee.rest.api.management.v2.rest.model.FederatedAccessStatus;
import io.gravitee.rest.api.management.v2.rest.model.IngestedApi;
import io.gravitee.rest.api.management.v2.rest.model.IngestedApiNotDeleted;
import io.gravitee.rest.api.management.v2.rest.model.IngestedApisResponse;
import io.gravitee.rest.api.management.v2.rest.model.IngestionPreviewResponse;
import io.gravitee.rest.api.management.v2.rest.model.IngestionPreviewResponseApisInner;
import io.gravitee.rest.api.management.v2.rest.model.Integration;
import io.gravitee.rest.api.management.v2.rest.model.IntegrationAccessLeftToRemove;
import io.gravitee.rest.api.management.v2.rest.model.IntegrationAccessToRemoveByHand;
import io.gravitee.rest.api.management.v2.rest.model.IntegrationAgentState;
import io.gravitee.rest.api.management.v2.rest.model.IntegrationBrokerCertificateOnlyIssue;
import io.gravitee.rest.api.management.v2.rest.model.IntegrationHealth;
import io.gravitee.rest.api.management.v2.rest.model.IntegrationIngestionResponse;
import io.gravitee.rest.api.management.v2.rest.model.IntegrationPlanNotFound;
import io.gravitee.rest.api.management.v2.rest.model.IntegrationProductCertificateOnlyAccess;
import io.gravitee.rest.api.management.v2.rest.model.IntegrationReservedCn;
import io.gravitee.rest.api.management.v2.rest.model.IntegrationReservedPrefixClientId;
import io.gravitee.rest.api.management.v2.rest.model.IntegrationSelfHostedDeclaration;
import io.gravitee.rest.api.management.v2.rest.model.IntegrationStuckSubscriptions;
import io.gravitee.rest.api.management.v2.rest.model.Links;
import io.gravitee.rest.api.management.v2.rest.model.Pagination;
import io.gravitee.rest.api.management.v2.rest.model.PrimaryOwner;
import io.gravitee.rest.api.management.v2.rest.model.SelfHostedBrokerDeclaration;
import io.gravitee.rest.api.management.v2.rest.resource.AbstractResourceTest;
import io.gravitee.rest.api.model.ApplicationEntity;
import io.gravitee.rest.api.model.BaseApplicationEntity;
import io.gravitee.rest.api.model.EnvironmentEntity;
import io.gravitee.rest.api.model.MembershipMemberType;
import io.gravitee.rest.api.model.MembershipReferenceType;
import io.gravitee.rest.api.model.RoleEntity;
import io.gravitee.rest.api.model.application.ApplicationSettings;
import io.gravitee.rest.api.model.application.SimpleApplicationSettings;
import io.gravitee.rest.api.model.permissions.RolePermission;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import io.gravitee.rest.api.model.permissions.RoleScope;
import io.gravitee.rest.api.model.permissions.SystemRole;
import io.gravitee.rest.api.model.settings.ApiPrimaryOwnerMode;
import io.gravitee.rest.api.service.ApplicationService;
import io.gravitee.rest.api.service.common.ExecutionContext;
import io.gravitee.rest.api.service.common.GraviteeContext;
import jakarta.ws.rs.client.Entity;
import jakarta.ws.rs.client.WebTarget;
import jakarta.ws.rs.container.ContainerRequestFilter;
import jakarta.ws.rs.core.GenericType;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.SecurityContext;
import java.security.Principal;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.glassfish.jersey.server.ResourceConfig;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;

public class IntegrationResourceTest extends AbstractResourceTest {

    @Autowired
    IntegrationCrudServiceInMemory integrationCrudServiceInMemory;

    @Autowired
    CnReservationCrudServiceInMemory cnReservationCrudServiceInMemory;

    @Autowired
    ApplicationCrudServiceInMemory applicationCrudServiceInMemory;

    @Autowired
    AuditCrudServiceInMemory auditCrudServiceInMemory;

    @Autowired
    CnReservationDomainService cnReservationDomainService;

    @Autowired
    AsyncJobCrudServiceInMemory asyncJobCrudServiceInMemory;

    @Autowired
    ApiCrudServiceInMemory apiCrudServiceInMemory;

    @Autowired
    PlanCrudServiceInMemory planCrudServiceInMemory;

    @Autowired
    SubscriptionCrudServiceInMemory subscriptionCrudServiceInMemory;

    @Autowired
    IntegrationAgentInMemory integrationAgentInMemory;

    @Autowired
    LicenseManager licenseManager;

    @Autowired
    ApplicationQueryServiceInMemory applicationQueryServiceInMemory;

    @Autowired
    ApplicationService applicationService;

    /** The default test caller is an organization admin; tests set this to false to call as a plain user. */
    static boolean callerIsAdmin = true;

    @Autowired
    FederatedSubscriptionStatusCrudServiceInMemory federatedSubscriptionStatusCrudServiceInMemory;

    static final String ENVIRONMENT = "my-env";
    static final String INTEGRATION_ID = "integration-id";

    WebTarget target;

    @Override
    protected void decorate(ResourceConfig resourceConfig) {
        super.decorate(resourceConfig);
        resourceConfig.register(
            (ContainerRequestFilter) requestContext -> {
                if (!callerIsAdmin) {
                    requestContext.setSecurityContext(notAnAdmin(requestContext.getSecurityContext()));
                }
            },
            6
        );
    }

    private static SecurityContext notAnAdmin(SecurityContext securityContext) {
        return new SecurityContext() {
            @Override
            public Principal getUserPrincipal() {
                return securityContext.getUserPrincipal();
            }

            @Override
            public boolean isUserInRole(String role) {
                return false;
            }

            @Override
            public boolean isSecure() {
                return securityContext.isSecure();
            }

            @Override
            public String getAuthenticationScheme() {
                return securityContext.getAuthenticationScheme();
            }
        };
    }

    @Override
    protected String contextPath() {
        return "/environments/" + ENVIRONMENT + "/integrations/" + INTEGRATION_ID;
    }

    @BeforeEach
    public void init() throws TechnicalException {
        target = rootTarget();

        EnvironmentEntity environmentEntity = EnvironmentEntity.builder().id(ENVIRONMENT).organizationId(ORGANIZATION).build();
        when(environmentService.findById(ENVIRONMENT)).thenReturn(environmentEntity);
        when(environmentService.findByOrgAndIdOrHrid(ORGANIZATION, ENVIRONMENT)).thenReturn(environmentEntity);

        GraviteeContext.setCurrentEnvironment(ENVIRONMENT);
        GraviteeContext.setCurrentOrganization(ORGANIZATION);

        roleQueryService.resetSystemRoles(ORGANIZATION);
        enableApiPrimaryOwnerMode(ENVIRONMENT, ApiPrimaryOwnerMode.USER);
        givenExistingUsers(
            List.of(BaseUserEntity.builder().id(USER_NAME).firstname("Jane").lastname("Doe").email("jane.doe@gravitee.io").build())
        );

        when(licenseManager.getOrganizationLicenseOrPlatform(anyString())).thenReturn(LicenseFixtures.anEnterpriseLicense());
        integrationCrudServiceInMemory.initWith(List.of(IntegrationFixture.anApiIntegration()));
        apiCrudServiceInMemory.initWith(List.of(ApiFixtures.aFederatedApi()));
    }

    @AfterEach
    public void tearDown() {
        super.tearDown();
        Stream.of(
            apiCrudServiceInMemory,
            integrationCrudServiceInMemory,
            asyncJobCrudServiceInMemory,
            membershipQueryServiceInMemory,
            integrationAgentInMemory,
            applicationQueryServiceInMemory,
            applicationCrudServiceInMemory,
            federatedSubscriptionStatusCrudServiceInMemory,
            planCrudServiceInMemory,
            subscriptionCrudServiceInMemory
        ).forEach(InMemoryAlternative::reset);
        GraviteeContext.cleanContext();
        reset(licenseManager, applicationService);
        callerIsAdmin = true;
    }

    @Nested
    class GetIntegration {

        @BeforeEach
        void setup() {
            membershipQueryServiceInMemory.initWith(
                List.of(
                    Membership.builder()
                        .memberId(USER_NAME)
                        .referenceId(INTEGRATION_ID)
                        .roleId("int-po-id-fake-org")
                        .referenceType(Membership.ReferenceType.INTEGRATION)
                        .memberType(Membership.Type.USER)
                        .build()
                )
            );
        }

        @Test
        public void should_get_integration() {
            // Given
            var integration = givenAnIntegration(IntegrationFixture.anApiIntegration().withId(INTEGRATION_ID));

            //When
            Response response = target.request().get();

            //Then
            assertThat(response)
                .hasStatus(HttpStatusCode.OK_200)
                .asEntity(Integration.class)
                .isEqualTo(
                    new Integration()
                        .id(INTEGRATION_ID)
                        .name(integration.name())
                        .description(integration.description())
                        .provider(integration.provider())
                        .agentStatus(Integration.AgentStatusEnum.CONNECTED)
                        .primaryOwner(new PrimaryOwner().id("UnitTests").email("jane.doe@gravitee.io").displayName("Jane Doe"))
                        .groups(List.of())
                );
        }

        @Test
        void should_get_integration_with_its_agent_state() {
            // Given
            var base = IntegrationFixture.anApiIntegration();
            givenAnIntegration(
                new io.gravitee.apim.core.integration.model.Integration.ApiIntegration(
                    INTEGRATION_ID,
                    base.name(),
                    base.description(),
                    "solace",
                    base.environmentId(),
                    base.createdAt(),
                    base.updatedAt(),
                    base.groups(),
                    io.gravitee.apim.core.integration.model.IntegrationAgentState.initial()
                        .connected(Set.of("mtls", "identity"), "org-1")
                        .connected(Set.of("mtls", "identity"), "org-2")
                )
            );

            //When
            Response response = target.request().get();

            //Then
            assertThat(response)
                .hasStatus(HttpStatusCode.OK_200)
                .asEntity(Integration.class)
                .extracting(Integration::getAgentState)
                .isEqualTo(
                    new IntegrationAgentState()
                        .capabilities(List.of("identity", "mtls"))
                        .mtlsSupported(true)
                        .recordedOrganizationId("org-1")
                        .held(true)
                        .holdReason(IntegrationAgentState.HoldReasonEnum.ORGANIZATION_MISMATCH)
                        .holdMessage("Organization mismatch: reconnect the agent to org-1")
                        .agentUpgradeRequired(false)
                        .agentDowngraded(false)
                        .tokenRefused(false)
                        .statusSyncError(false)
                );
        }

        @Test
        void should_get_an_integration_held_because_its_agent_reads_no_organization() {
            givenASolaceIntegrationWithAgentState(
                io.gravitee.apim.core.integration.model.IntegrationAgentState.initial().connected(Set.of("mtls", "identity"), null)
            );

            Response response = target.request().get();

            assertThat(response)
                .hasStatus(HttpStatusCode.OK_200)
                .asEntity(Integration.class)
                .extracting(Integration::getAgentState)
                .extracting(IntegrationAgentState::getHeld, IntegrationAgentState::getHoldReason)
                .containsExactly(true, IntegrationAgentState.HoldReasonEnum.ORGANIZATION_UNREADABLE);
        }

        @Test
        void should_get_an_integration_whose_agent_token_is_refused() {
            givenASolaceIntegrationWithAgentState(
                io.gravitee.apim.core.integration.model.IntegrationAgentState.initial()
                    .connected(Set.of("mtls", "identity"), "org-1")
                    .tokenRefusedOnOrganizationRead()
            );

            Response response = target.request().get();

            assertThat(response)
                .hasStatus(HttpStatusCode.OK_200)
                .asEntity(Integration.class)
                .extracting(Integration::getAgentState)
                .extracting(IntegrationAgentState::getTokenRefused, IntegrationAgentState::getHoldReason)
                .containsExactly(true, IntegrationAgentState.HoldReasonEnum.ORGANIZATION_UNREADABLE);
        }

        @Test
        void should_get_an_integration_whose_agent_was_downgraded() {
            givenASolaceIntegrationWithAgentState(
                io.gravitee.apim.core.integration.model.IntegrationAgentState.initial()
                    .connected(Set.of("mtls", "identity"), "org-1")
                    .connected(Set.of(), null)
            );

            Response response = target.request().get();

            assertThat(response)
                .hasStatus(HttpStatusCode.OK_200)
                .asEntity(Integration.class)
                .extracting(Integration::getAgentState)
                .extracting(IntegrationAgentState::getAgentDowngraded)
                .isEqualTo(true);
        }

        private void givenASolaceIntegrationWithAgentState(io.gravitee.apim.core.integration.model.IntegrationAgentState agentState) {
            var base = IntegrationFixture.anApiIntegration();
            givenAnIntegration(
                new io.gravitee.apim.core.integration.model.Integration.ApiIntegration(
                    INTEGRATION_ID,
                    base.name(),
                    base.description(),
                    "solace",
                    base.environmentId(),
                    base.createdAt(),
                    base.updatedAt(),
                    base.groups(),
                    agentState
                )
            );
        }

        @Test
        void should_get_integration_with_its_status_sync_error_and_failure() {
            var base = IntegrationFixture.anApiIntegration();
            givenAnIntegration(
                new io.gravitee.apim.core.integration.model.Integration.ApiIntegration(
                    INTEGRATION_ID,
                    base.name(),
                    base.description(),
                    "solace",
                    base.environmentId(),
                    base.createdAt(),
                    base.updatedAt(),
                    base.groups(),
                    io.gravitee.apim.core.integration.model.IntegrationAgentState.initial()
                        .connected(Set.of("mtls", "identity"), "org-1")
                        .withStatusSyncFailure("Status sync not started: not supported by this agent")
                )
            );
            federatedSubscriptionStatusCrudServiceInMemory.initWith(
                List.of(
                    FederatedSubscriptionStatus.builder()
                        .subscriptionId("subscription-1")
                        .integrationId(INTEGRATION_ID)
                        .consecutiveReadFailures(3)
                        .build()
                )
            );

            Response response = target.request().get();

            assertThat(response)
                .hasStatus(HttpStatusCode.OK_200)
                .asEntity(Integration.class)
                .extracting(Integration::getAgentState)
                .extracting(IntegrationAgentState::getStatusSyncError, IntegrationAgentState::getStatusSyncFailure)
                .containsExactly(true, "Status sync not started: not supported by this agent");
        }

        @Test
        void should_get_integration_with_the_certificate_only_access_of_each_product() {
            var since = Instant.parse("2026-12-01T10:00:00Z");
            var state = new io.gravitee.apim.core.integration.model.IntegrationAgentState(
                Set.of("mtls", "identity"),
                true,
                "org-1",
                "org-1",
                null,
                Map.of(
                    "product-2",
                    List.of(
                        new io.gravitee.apim.core.integration.model.IntegrationAgentState.Broker(
                            "ms-2",
                            null,
                            null,
                            null,
                            null,
                            since,
                            null
                        )
                    ),
                    "product-1",
                    List.of(
                        new io.gravitee.apim.core.integration.model.IntegrationAgentState.Broker(
                            "ms-1",
                            "cs-1",
                            "EXISTS",
                            "ENABLED",
                            "REACHABLE",
                            since,
                            "vpn-1"
                        ),
                        new io.gravitee.apim.core.integration.model.IntegrationAgentState.Broker(
                            "ms-3",
                            "cs-3",
                            "EXISTS",
                            "DISABLED",
                            null,
                            null,
                            null
                        )
                    ),
                    "product-3",
                    List.of(
                        new io.gravitee.apim.core.integration.model.IntegrationAgentState.Broker(
                            "ms-4",
                            "cs-4",
                            "EXISTS",
                            "DISABLED",
                            null,
                            null,
                            null
                        )
                    ),
                    "product-4",
                    List.of()
                ),
                null
            );
            var base = IntegrationFixture.anApiIntegration();
            givenAnIntegration(
                new io.gravitee.apim.core.integration.model.Integration.ApiIntegration(
                    INTEGRATION_ID,
                    base.name(),
                    base.description(),
                    "solace",
                    base.environmentId(),
                    base.createdAt(),
                    base.updatedAt(),
                    base.groups(),
                    state
                )
            );

            Response response = target.request().get();

            var sinceUtc = since.atOffset(ZoneOffset.UTC);
            assertThat(response)
                .hasStatus(HttpStatusCode.OK_200)
                .asEntity(Integration.class)
                .extracting(integration -> integration.getAgentState().getCertificateOnlyAccess())
                .isEqualTo(
                    List.of(
                        new IntegrationProductCertificateOnlyAccess()
                            .productId("product-1")
                            .confirmed(false)
                            .brokers(
                                List.of(
                                    new IntegrationBrokerCertificateOnlyIssue()
                                        .messagingServiceId("ms-1")
                                        .msgVpnName("vpn-1")
                                        .issue(IntegrationBrokerCertificateOnlyIssue.IssueEnum.BASIC_AUTH_ENABLED)
                                        .message("Certificate-only not enforced: basic authentication enabled on Message VPN vpn-1")
                                        .since(sinceUtc)
                                )
                            )
                            .brokerReads(
                                List.of(
                                    new BrokerBasicAuthenticationRead()
                                        .messagingServiceId("ms-1")
                                        .msgVpnName("vpn-1")
                                        .basicAuthentication(BrokerBasicAuthenticationRead.BasicAuthenticationEnum.ENABLED),
                                    new BrokerBasicAuthenticationRead()
                                        .messagingServiceId("ms-3")
                                        .basicAuthentication(BrokerBasicAuthenticationRead.BasicAuthenticationEnum.DISABLED)
                                )
                            ),
                        new IntegrationProductCertificateOnlyAccess()
                            .productId("product-2")
                            .confirmed(false)
                            .notCheckedOnAllBrokers("Gravitee does not check certificate-only access on all brokers")
                            .brokers(
                                List.of(
                                    new IntegrationBrokerCertificateOnlyIssue()
                                        .messagingServiceId("ms-2")
                                        .issue(IntegrationBrokerCertificateOnlyIssue.IssueEnum.NOT_RESOLVED)
                                        .message("Broker of product-2 could not be resolved")
                                        .since(sinceUtc)
                                )
                            ),
                        new IntegrationProductCertificateOnlyAccess()
                            .productId("product-3")
                            .confirmed(true)
                            .brokers(List.of())
                            .brokerReads(
                                List.of(
                                    new BrokerBasicAuthenticationRead()
                                        .messagingServiceId("ms-4")
                                        .basicAuthentication(BrokerBasicAuthenticationRead.BasicAuthenticationEnum.DISABLED)
                                )
                            ),
                        // A product the last report did not name is kept without broker, and listed as unresolved
                        new IntegrationProductCertificateOnlyAccess()
                            .productId("product-4")
                            .confirmed(false)
                            .notCheckedOnAllBrokers("Gravitee does not check certificate-only access on all brokers")
                            .brokers(
                                List.of(
                                    new IntegrationBrokerCertificateOnlyIssue()
                                        .issue(IntegrationBrokerCertificateOnlyIssue.IssueEnum.NOT_RESOLVED)
                                        .message("Broker of product-4 could not be resolved")
                                )
                            )
                    )
                );
        }

        @Test
        void should_require_an_agent_upgrade_on_a_solace_integration_whose_agent_never_connected() {
            // Given
            var base = IntegrationFixture.anApiIntegration();
            givenAnIntegration(
                new io.gravitee.apim.core.integration.model.Integration.ApiIntegration(
                    INTEGRATION_ID,
                    base.name(),
                    base.description(),
                    "solace",
                    base.environmentId(),
                    base.createdAt(),
                    base.updatedAt(),
                    base.groups()
                )
            );

            //When
            Response response = target.request().get();

            //Then
            assertThat(response)
                .hasStatus(HttpStatusCode.OK_200)
                .asEntity(Integration.class)
                .extracting(Integration::getAgentState)
                .isEqualTo(
                    new IntegrationAgentState()
                        .mtlsSupported(false)
                        .held(false)
                        .agentUpgradeRequired(true)
                        .agentDowngraded(false)
                        .tokenRefused(false)
                        .statusSyncError(false)
                );
        }

        @Test
        void should_list_the_client_ids_starting_with_the_reserved_mtls_registration_prefix_on_a_solace_integration() {
            givenASolaceIntegrationAndAnApplicationWithAReservedClientId();
            when(
                permissionService.hasPermission(
                    GraviteeContext.getExecutionContext(),
                    RolePermission.ENVIRONMENT_APPLICATION,
                    ENVIRONMENT,
                    RolePermissionAction.READ
                )
            ).thenReturn(true);

            Response response = target.request().get();

            var integration = response.readEntity(Integration.class);
            assertThat(integration.getReservedPrefixClientIds()).isEqualTo(
                List.of(
                    new IntegrationReservedPrefixClientId()
                        .applicationId("app-1")
                        .applicationName("Legacy app")
                        .clientId("gravitee-mtls-legacy")
                )
            );
            assertThat(integration.getReservedPrefixClientIdCount()).isEqualTo(1);
        }

        @Test
        void should_get_the_health_of_a_solace_integration() {
            givenASolaceIntegrationAndAnApplicationWithAReservedClientId();
            apiCrudServiceInMemory.initWith(List.of(ApiFixtures.aFederatedApi().toBuilder().environmentId(ENVIRONMENT).build()));
            var errorSince = Instant.now().minus(Duration.ofHours(2)).truncatedTo(ChronoUnit.MILLIS);
            var readAt = errorSince.plus(Duration.ofMinutes(30));
            var notFoundSince = errorSince.minus(Duration.ofDays(1));
            var listedAt = errorSince.plus(Duration.ofMinutes(10));
            var subscription = SubscriptionFixtures.aSubscription()
                .toBuilder()
                .apiId(ApiFixtures.aFederatedApi().getId())
                .referenceId(ApiFixtures.aFederatedApi().getId())
                .planId("plan-gone")
                .build();
            subscriptionCrudServiceInMemory.initWith(
                List.of(
                    subscription.toBuilder().id("subscription-1").federatedMtlsCommonName("cn").build(),
                    subscription.toBuilder().id("subscription-closed").status(SubscriptionEntity.Status.CLOSED).build(),
                    subscription
                        .toBuilder()
                        .id("subscription-left")
                        .status(SubscriptionEntity.Status.CLOSED)
                        .metadata(Map.of("closedInGraviteeOnly", "true"))
                        .build()
                )
            );
            planCrudServiceInMemory.initWith(
                List.of(
                    PlanFixtures.aPlanHttpV4()
                        .toBuilder()
                        .id("plan-gone")
                        .name("Gold")
                        .referenceId(ApiFixtures.aFederatedApi().getId())
                        .federatedPlanDefinition(FederatedPlan.builder().id("plan-gone").notFoundSince(Date.from(notFoundSince)).build())
                        .build()
                )
            );
            federatedSubscriptionStatusCrudServiceInMemory.initWith(
                List.of(
                    FederatedSubscriptionStatus.builder()
                        .subscriptionId("subscription-1")
                        .integrationId(INTEGRATION_ID)
                        .status(FederatedSubscriptionStatus.Status.ERROR)
                        .statusSince(Date.from(errorSince))
                        .lastReadAt(Date.from(readAt))
                        .build(),
                    FederatedSubscriptionStatus.builder()
                        .subscriptionId("subscription-closed")
                        .integrationId(INTEGRATION_ID)
                        .deletionKind(FederatedSubscriptionStatus.DeletionKind.REGISTRATION)
                        .deletionState(FederatedSubscriptionStatus.DeletionState.LISTED)
                        .deletionLastOutcome(FederatedSubscriptionStatus.DeletionOutcome.FAILED)
                        .deletionListedAt(Date.from(listedAt))
                        .build(),
                    FederatedSubscriptionStatus.builder()
                        .subscriptionId("subscription-left")
                        .integrationId(INTEGRATION_ID)
                        .status(FederatedSubscriptionStatus.Status.GRANTED)
                        .lastReadAt(Date.from(readAt))
                        .build()
                )
            );

            Response response = target.path("health").request().get();

            var none = new IntegrationStuckSubscriptions().count(0);
            assertThat(response.readEntity(IntegrationHealth.class)).isEqualTo(
                new IntegrationHealth()
                    .federatedMtlsSubscriptions(1)
                    .error(new IntegrationStuckSubscriptions().count(1).oldestSince(errorSince.atOffset(ZoneOffset.UTC)))
                    .unknown(none)
                    .notFound(none)
                    .approvalOverdue(none)
                    .heldApprovals(none)
                    .liveAccessOnClosed(none)
                    .expiredStillLive(none)
                    .oldestSuccessfulRead(readAt.atOffset(ZoneOffset.UTC))
                    .plansNotFound(
                        List.of(
                            new IntegrationPlanNotFound()
                                .apiId(ApiFixtures.aFederatedApi().getId())
                                .planId("plan-gone")
                                .planName("Gold")
                                .since(notFoundSince.atOffset(ZoneOffset.UTC))
                                .subscriptionIds(List.of("subscription-1"))
                        )
                    )
                    .accessesLeftToRemove(
                        List.of(
                            new IntegrationAccessLeftToRemove()
                                .subscriptionId("subscription-closed")
                                .kind(IntegrationAccessLeftToRemove.KindEnum.REGISTRATION)
                                .state(IntegrationAccessLeftToRemove.StateEnum.LISTED)
                                .lastOutcome(IntegrationAccessLeftToRemove.LastOutcomeEnum.FAILED)
                                .listedAt(listedAt.atOffset(ZoneOffset.UTC))
                        )
                    )
                    .accessesToRemoveByHand(
                        List.of(
                            new IntegrationAccessToRemoveByHand()
                                .subscriptionId("subscription-left")
                                .accessRequestId("subscription-left")
                                .lastKnownStatus(FederatedAccessStatus.GRANTED)
                                .lastReadAt(readAt.atOffset(ZoneOffset.UTC))
                                .identityConfirmed(false)
                        )
                    )
                    .reservedCns(List.of())
                    .reservedElsewhere(0)
                    .unreadAccessRequests(none)
                    .unavailableFacts(List.of())
            );
        }

        @Test
        void should_name_the_holder_of_a_reserved_cn_to_a_caller_who_can_read_its_application() {
            givenACnReservedInTheIntegrationOrganization();
            when(
                permissionService.hasPermission(
                    GraviteeContext.getExecutionContext(),
                    RolePermission.APPLICATION_DEFINITION,
                    "app-holder",
                    RolePermissionAction.READ
                )
            ).thenReturn(true);

            Response response = target.path("health").request().get();

            assertThat(response.readEntity(IntegrationHealth.class).getReservedCns()).containsExactly(
                new IntegrationReservedCn().commonName("consumer-a").applicationId("app-holder").applicationName("Holder app")
            );
        }

        @Test
        void should_hide_the_holder_of_a_reserved_cn_from_a_caller_who_cannot_read_its_application() {
            givenACnReservedInTheIntegrationOrganization();
            when(
                permissionService.hasPermission(
                    GraviteeContext.getExecutionContext(),
                    RolePermission.APPLICATION_DEFINITION,
                    "app-holder",
                    RolePermissionAction.READ
                )
            ).thenReturn(false);

            Response response = target.path("health").request().get();

            assertThat(response.readEntity(IntegrationHealth.class).getReservedCns()).containsExactly(
                new IntegrationReservedCn().commonName("consumer-a")
            );
        }

        private void givenACnReservedInTheIntegrationOrganization() {
            givenASolaceIntegration(
                io.gravitee.apim.core.integration.model.IntegrationAgentState.initial().connected(
                    Set.of(
                        io.gravitee.apim.core.integration.model.IntegrationAgentState.IDENTITY,
                        io.gravitee.apim.core.integration.model.IntegrationAgentState.MTLS
                    ),
                    "solace-org"
                )
            );
            cnReservationCrudServiceInMemory.initWith(
                List.of(
                    CnReservation.builder()
                        .id("reservation-1")
                        .organizationId("solace-org")
                        .commonName("consumer-a")
                        .applicationId("app-holder")
                        .environmentId(ENVIRONMENT)
                        .build()
                )
            );
            applicationCrudServiceInMemory.initWith(
                List.of(BaseApplicationEntity.builder().id("app-holder").name("Holder app").environmentId(ENVIRONMENT).build())
            );
        }

        @Test
        void should_return_no_health_for_an_integration_without_mtls_registrations() {
            givenAnIntegration(IntegrationFixture.anApiIntegration().withId(INTEGRATION_ID));

            Response response = target.path("health").request().get();

            assertThat(response).hasStatus(HttpStatusCode.NO_CONTENT_204);
        }

        @Test
        void should_return_403_on_the_health_without_the_integration_read_permission() {
            givenASolaceIntegrationAndAnApplicationWithAReservedClientId();
            when(
                permissionService.hasPermission(
                    eq(GraviteeContext.getExecutionContext()),
                    eq(RolePermission.INTEGRATION_DEFINITION),
                    eq(INTEGRATION_ID),
                    eq(RolePermissionAction.READ)
                )
            ).thenReturn(false);

            Response response = target.path("health").request().get();

            assertThat(response).hasStatus(HttpStatusCode.FORBIDDEN_403);
        }

        @Test
        void should_only_count_the_reserved_client_ids_for_a_caller_who_cannot_read_the_environment_applications() {
            givenASolaceIntegrationAndAnApplicationWithAReservedClientId();
            when(
                permissionService.hasPermission(
                    GraviteeContext.getExecutionContext(),
                    RolePermission.ENVIRONMENT_APPLICATION,
                    ENVIRONMENT,
                    RolePermissionAction.READ
                )
            ).thenReturn(false);

            Response response = target.request().get();

            var integration = response.readEntity(Integration.class);
            assertThat(integration.getReservedPrefixClientIds()).isEmpty();
            assertThat(integration.getReservedPrefixClientIdCount()).isEqualTo(1);
        }

        @Test
        void should_only_list_the_reserved_client_ids_of_the_applications_a_plain_user_is_a_member_of() {
            givenASolaceIntegrationAndAnApplicationWithAReservedClientId();
            givenAPlainUserWhoCanReadTheEnvironmentApplications();
            when(applicationService.findIdsByUser(any(ExecutionContext.class), eq(USER_NAME))).thenReturn(Set.of("app-1"));

            Response response = target.request().get();

            var integration = response.readEntity(Integration.class);
            assertThat(integration.getReservedPrefixClientIds()).isEqualTo(
                List.of(
                    new IntegrationReservedPrefixClientId()
                        .applicationId("app-1")
                        .applicationName("Legacy app")
                        .clientId("gravitee-mtls-legacy")
                )
            );
            assertThat(integration.getReservedPrefixClientIdCount()).isEqualTo(1);
        }

        @Test
        void should_not_list_a_reserved_client_id_of_an_application_a_plain_user_is_not_a_member_of() {
            givenASolaceIntegrationAndAnApplicationWithAReservedClientId();
            givenAPlainUserWhoCanReadTheEnvironmentApplications();
            when(applicationService.findIdsByUser(any(ExecutionContext.class), eq(USER_NAME))).thenReturn(Set.of("another-app"));

            Response response = target.request().get();

            var integration = response.readEntity(Integration.class);
            assertThat(integration.getReservedPrefixClientIds()).isEmpty();
            assertThat(integration.getReservedPrefixClientIdCount()).isEqualTo(1);
        }

        private void givenAPlainUserWhoCanReadTheEnvironmentApplications() {
            callerIsAdmin = false;
            when(
                permissionService.hasPermission(
                    GraviteeContext.getExecutionContext(),
                    RolePermission.ENVIRONMENT_APPLICATION,
                    ENVIRONMENT,
                    RolePermissionAction.READ
                )
            ).thenReturn(true);
        }

        private void givenASolaceIntegrationAndAnApplicationWithAReservedClientId() {
            givenASolaceIntegration(null);
            var application = new ApplicationEntity();
            application.setId("app-1");
            application.setName("Legacy app");
            application.setEnvironmentId(ENVIRONMENT);
            application.setSettings(
                ApplicationSettings.builder().app(SimpleApplicationSettings.builder().clientId("gravitee-mtls-legacy").build()).build()
            );
            applicationQueryServiceInMemory.initWith(List.of(application));
        }

        private void givenASolaceIntegration(io.gravitee.apim.core.integration.model.IntegrationAgentState agentState) {
            var base = IntegrationFixture.anApiIntegration();
            givenAnIntegration(
                new io.gravitee.apim.core.integration.model.Integration.ApiIntegration(
                    INTEGRATION_ID,
                    base.name(),
                    base.description(),
                    "solace",
                    ENVIRONMENT,
                    base.createdAt(),
                    base.updatedAt(),
                    base.groups()
                ).withAgentState(agentState)
            );
        }

        @Test
        void should_get_integration_with_pending_job() {
            // Given
            var integration = givenAnIntegration(IntegrationFixture.anApiIntegration().withId(INTEGRATION_ID));
            var job = givenAnAsyncJob(AsyncJobFixture.aPendingFederatedApiIngestionJob().withSourceId(INTEGRATION_ID));

            //When
            Response response = target.request().get();

            //Then
            assertThat(response)
                .hasStatus(HttpStatusCode.OK_200)
                .asEntity(Integration.class)
                .isEqualTo(
                    new Integration()
                        .id(INTEGRATION_ID)
                        .name(integration.name())
                        .description(integration.description())
                        .provider(integration.provider())
                        .agentStatus(Integration.AgentStatusEnum.CONNECTED)
                        .primaryOwner(new PrimaryOwner().id("UnitTests").email("jane.doe@gravitee.io").displayName("Jane Doe"))
                        .pendingJob(
                            new io.gravitee.rest.api.management.v2.rest.model.IngestionJob().id(job.getId()).status(AsyncJobStatus.PENDING)
                        )
                        .groups(List.of())
                );
        }

        @Test
        public void should_throw_error_when_integration_not_found() {
            //Given
            integrationCrudServiceInMemory.reset();
            //When
            Response response = target.request().get();

            //Then
            assertThat(response).hasStatus(HttpStatusCode.NOT_FOUND_404);
        }

        @Test
        public void should_return_403_when_incorrect_permission() {
            when(
                permissionService.hasPermission(
                    eq(GraviteeContext.getExecutionContext()),
                    eq(RolePermission.INTEGRATION_DEFINITION),
                    eq(INTEGRATION_ID),
                    eq(RolePermissionAction.READ)
                )
            ).thenReturn(false);

            Response response = target.request().get();
            assertThat(response).hasStatus(HttpStatusCode.FORBIDDEN_403);
        }
    }

    @Nested
    class IngestApis {

        @BeforeEach
        void setUp() {
            target = rootTarget().path("_ingest");
        }

        @Test
        public void should_get_error_if_user_does_not_have_correct_permissions() {
            //Given
            var entity = Entity.entity(new ApisIngest(), MediaType.APPLICATION_JSON_TYPE);
            when(
                permissionService.hasPermission(
                    GraviteeContext.getExecutionContext(),
                    RolePermission.INTEGRATION_DEFINITION,
                    INTEGRATION_ID,
                    RolePermissionAction.CREATE
                )
            ).thenReturn(false);

            final Response response = target.request().post(entity);

            assertThat(response).hasStatus(FORBIDDEN_403);
        }

        @Test
        public void should_throw_error_when_integration_not_found() {
            //Given
            integrationCrudServiceInMemory.reset();
            var entity = Entity.entity(new ApisIngest(), MediaType.APPLICATION_JSON_TYPE);

            //When
            Response response = target.request().post(entity);

            //Then
            assertThat(response).hasStatus(HttpStatusCode.NOT_FOUND_404);
        }

        @Test
        public void should_return_success_when_ingestion_has_started() {
            //Given
            var entity = Entity.entity(new ApisIngest().apiIds(List.of()), MediaType.APPLICATION_JSON_TYPE);
            integrationCrudServiceInMemory.initWith(List.of(IntegrationFixture.anApiIntegration().withId(INTEGRATION_ID)));
            integrationAgentInMemory.configureApisNumberToIngest(INTEGRATION_ID, 10L);

            //When
            Response response = target.request().post(entity);

            //Then
            assertThat(response)
                .hasStatus(HttpStatusCode.OK_200)
                .asEntity(IntegrationIngestionResponse.class)
                .isEqualTo(new IntegrationIngestionResponse().status(AsyncJobStatus.PENDING));
        }
    }

    @Nested
    class UpdateIntegration {

        @Test
        void should_update_integration() {
            //Given
            var updatedName = "updated-name";
            var updatedDescription = "updated-description";
            var integration = List.of(IntegrationFixture.anApiIntegration());
            integrationCrudServiceInMemory.initializeWith(integration);

            var updateIntegration = new io.gravitee.rest.api.management.v2.rest.model.UpdateIntegration()
                .name(updatedName)
                .description(updatedDescription);

            //When
            Response response = target.request().put(Entity.json(updateIntegration));

            //Then
            assertThat(response)
                .hasStatus(HttpStatusCode.OK_200)
                .asEntity(Integration.class)
                .isEqualTo(
                    new Integration().id(INTEGRATION_ID).name(updatedName).description(updatedDescription).provider(INTEGRATION_PROVIDER)
                );
        }

        @Test
        void should_answer_the_update_with_the_agent_state() {
            //Given
            integrationCrudServiceInMemory.initWith(
                List.of(
                    IntegrationFixture.anApiIntegration().withAgentState(
                        io.gravitee.apim.core.integration.model.IntegrationAgentState.initial().connected(Set.of("identity"), "org-1")
                    )
                )
            );
            var updateIntegration = new io.gravitee.rest.api.management.v2.rest.model.UpdateIntegration().name("updated-name");

            //When
            Response response = target.request().put(Entity.json(updateIntegration));

            //Then
            assertThat(response)
                .hasStatus(HttpStatusCode.OK_200)
                .asEntity(Integration.class)
                .extracting(Integration::getAgentState)
                .isEqualTo(
                    new IntegrationAgentState()
                        .capabilities(List.of("identity"))
                        .mtlsSupported(false)
                        .recordedOrganizationId("org-1")
                        .held(false)
                        .agentUpgradeRequired(false)
                        .agentDowngraded(false)
                        .tokenRefused(false)
                );
        }

        @Test
        public void should_update_integration_with_group() {
            //Given
            var groupId = "group-id";
            var updatedName = "updated-name";
            var updatedDescription = "updated-description";
            var integration = List.<io.gravitee.apim.core.integration.model.Integration>of(IntegrationFixture.anApiIntegration());
            integrationCrudServiceInMemory.initWith(integration);
            givenExistingGroup(List.of(Group.builder().id(groupId).environmentId(ENVIRONMENT).name("group-name").build()));

            var updateIntegration = new io.gravitee.rest.api.management.v2.rest.model.UpdateIntegration()
                .name(updatedName)
                .description(updatedDescription)
                .groups(List.of(groupId));

            //When
            Response response = target.request().put(Entity.json(updateIntegration));

            //Then
            assertThat(response)
                .hasStatus(HttpStatusCode.OK_200)
                .asEntity(Integration.class)
                .isEqualTo(
                    new Integration()
                        .id(INTEGRATION_ID)
                        .name(updatedName)
                        .description(updatedDescription)
                        .provider(INTEGRATION_PROVIDER)
                        .groups(List.of(groupId))
                );
        }

        @Test
        public void should_throw_error_when_integration_to_update_not_found() {
            //Given
            integrationCrudServiceInMemory.reset();
            var updatedName = "updated-name";
            var updatedDescription = "updated-description";

            var updateIntegration = new io.gravitee.rest.api.management.v2.rest.model.UpdateIntegration()
                .name(updatedName)
                .description(updatedDescription);

            //When
            Response response = target.request().put(Entity.json(updateIntegration));

            //Then
            assertThat(response).hasStatus(HttpStatusCode.NOT_FOUND_404);
        }

        @Test
        public void should_return_403_when_incorrect_permission() {
            when(
                permissionService.hasPermission(
                    eq(GraviteeContext.getExecutionContext()),
                    eq(RolePermission.INTEGRATION_DEFINITION),
                    eq(INTEGRATION_ID),
                    eq(RolePermissionAction.UPDATE)
                )
            ).thenReturn(false);

            var updateIntegration = new io.gravitee.rest.api.management.v2.rest.model.UpdateIntegration();

            Response response = target.request().put(Entity.json(updateIntegration));

            assertThat(response).hasStatus(HttpStatusCode.FORBIDDEN_403);
        }

        @Test
        public void should_return_400_when_missing_name_to_update() {
            var updatedDescription = "updated-description";

            var updateIntegration = new io.gravitee.rest.api.management.v2.rest.model.UpdateIntegration().description(updatedDescription);

            Response response = target.request().put(Entity.json(updateIntegration));

            assertThat(response).hasStatus(HttpStatusCode.BAD_REQUEST_400);
        }

        @Test
        public void should_return_400_when_missing_body() {
            var updateIntegration = new io.gravitee.rest.api.management.v2.rest.model.UpdateIntegration();

            Response response = target.request().put(Entity.json(updateIntegration));

            assertThat(response).hasStatus(HttpStatusCode.BAD_REQUEST_400);
        }
    }

    @Nested
    class DeleteIntegration {

        @Test
        public void should_delete_integration() {
            //Given
            apiCrudServiceInMemory.reset();
            integrationCrudServiceInMemory.initWith(List.of(IntegrationFixture.anApiIntegration()));
            //When
            Response response = target.request().delete();

            //Then
            assertThat(response).hasStatus(HttpStatusCode.NO_CONTENT_204);
            assertThat(integrationCrudServiceInMemory.storage()).isEmpty();
        }

        @Test
        public void should_return_404_when_integration_to_delete_not_found() {
            integrationCrudServiceInMemory.reset();
            Response response = target.request().delete();

            assertThat(response).hasStatus(HttpStatusCode.NOT_FOUND_404);
        }

        @Test
        public void should_return_400_when_associated_federated_api_found() {
            integrationCrudServiceInMemory.initWith(List.of(IntegrationFixture.anApiIntegration()));
            apiCrudServiceInMemory.initWith(List.of(ApiFixtures.aFederatedApi()));

            Response response = target.request().delete();
            assertThat(response)
                .hasStatus(HttpStatusCode.BAD_REQUEST_400)
                .asError()
                .hasHttpStatus(HttpStatusCode.BAD_REQUEST_400)
                .hasMessage("Associated APIs found for federation with id: " + INTEGRATION_ID);
        }

        @Test
        public void should_return_403_when_incorrect_permission() {
            when(
                permissionService.hasPermission(
                    eq(GraviteeContext.getExecutionContext()),
                    eq(RolePermission.INTEGRATION_DEFINITION),
                    eq(INTEGRATION_ID),
                    eq(RolePermissionAction.DELETE)
                )
            ).thenReturn(false);

            Response response = target.request().delete();

            assertThat(response).hasStatus(HttpStatusCode.FORBIDDEN_403);
        }
    }

    @Nested
    class GetIngestedApis {

        @BeforeEach
        void setUp() {
            var federatedApis = IntStream.range(0, 15)
                .mapToObj(i -> ApiFixtures.aFederatedApi())
                .toList();
            apiCrudServiceInMemory.initWith(federatedApis);
        }

        @Test
        public void should_return_list_of_ingested_apis_with_default_pagination() {
            Response response = target.path("/apis").request().get();

            assertThat(response)
                .hasStatus(200)
                .asEntity(IngestedApisResponse.class)
                .extracting(IngestedApisResponse::getPagination)
                .isEqualTo(new Pagination().page(1).perPage(10).pageItemsCount(10).pageCount(2).totalCount(15L));
        }

        @Test
        public void should_return_second_page_of_ingested_apis() {
            Response response = target.path("/apis").queryParam("page", 2).queryParam("perPage", 10).request().get();

            assertThat(response)
                .hasStatus(200)
                .asEntity(IngestedApisResponse.class)
                .extracting(IngestedApisResponse::getPagination)
                .isEqualTo(new Pagination().page(2).perPage(10).pageItemsCount(5).pageCount(2).totalCount(15L));
        }

        @Test
        public void should_return_sorted_pages_of_ingested_apis() {
            var recentlyUpdatedApi = ApiFixtures.aFederatedApi()
                .toBuilder()
                .updatedAt(ZonedDateTime.parse("2024-02-01T20:22:02.00Z"))
                .name("recently-updated")
                .build();
            apiCrudServiceInMemory.create(recentlyUpdatedApi);

            Response response = target.path("/apis").request().get();

            assertThat(response)
                .hasStatus(200)
                .asEntity(IngestedApisResponse.class)
                .extracting(IngestedApisResponse::getData)
                .extracting(List::getFirst)
                .extracting(IngestedApi::getName)
                .isEqualTo(recentlyUpdatedApi.getName());
        }

        @Test
        void should_compute_links() {
            var webtarget = target.path("/apis");
            Response response = webtarget.queryParam("page", 2).queryParam("perPage", 5).request().get();

            assertThat(response)
                .hasStatus(OK_200)
                .asEntity(IngestedApisResponse.class)
                .extracting(IngestedApisResponse::getLinks)
                .isEqualTo(
                    new Links()
                        .self(webtarget.queryParam("page", 2).queryParam("perPage", 5).getUri().toString())
                        .first(webtarget.queryParam("page", 1).queryParam("perPage", 5).getUri().toString())
                        .last(webtarget.queryParam("page", 3).queryParam("perPage", 5).getUri().toString())
                        .previous(webtarget.queryParam("page", 1).queryParam("perPage", 5).getUri().toString())
                        .next(webtarget.queryParam("page", 3).queryParam("perPage", 5).getUri().toString())
                );
        }

        @Test
        public void should_return_403_when_incorrect_permission() {
            when(
                permissionService.hasPermission(
                    eq(GraviteeContext.getExecutionContext()),
                    eq(RolePermission.INTEGRATION_DEFINITION),
                    eq(INTEGRATION_ID),
                    eq(RolePermissionAction.READ)
                )
            ).thenReturn(false);

            Response response = target.path("/apis").request().get();

            assertThat(response).hasStatus(HttpStatusCode.FORBIDDEN_403);
        }
    }

    @Nested
    class DeleteIngestedApis {

        private static DeletedIngestedApisResponse answer(int deleted, int skipped, int errors) {
            return new DeletedIngestedApisResponse()
                .deleted(deleted)
                .skipped(skipped)
                .errors(errors)
                .skippedApis(List.of())
                .failedApis(List.of())
                .accessRequestsToRemove(List.of());
        }

        @ParameterizedTest
        @EnumSource(value = Api.ApiLifecycleState.class, mode = EnumSource.Mode.EXCLUDE, names = { "PUBLISHED" })
        public void should_return_deleted_apis(Api.ApiLifecycleState apiLifecycleState) {
            apiCrudServiceInMemory.initWith(
                List.of(ApiFixtures.aFederatedApi().toBuilder().environmentId(ENVIRONMENT).apiLifecycleState(apiLifecycleState).build())
            );

            Response response = target.path("/apis").request().delete();

            assertThat(response).hasStatus(OK_200).asEntity(DeletedIngestedApisResponse.class).isEqualTo(answer(1, 0, 0));
        }

        @Test
        void should_delete_a_subscription_closed_in_gravitee_only_only_with_the_acknowledgement() {
            var api = ApiFixtures.aFederatedApi()
                .toBuilder()
                .environmentId(ENVIRONMENT)
                .apiLifecycleState(Api.ApiLifecycleState.UNPUBLISHED)
                .build();
            apiCrudServiceInMemory.initWith(List.of(api));
            planCrudServiceInMemory.initWith(List.of(PlanFixtures.aFederatedPlan()));
            subscriptionCrudServiceInMemory.initWith(
                List.of(
                    SubscriptionFixtures.aSubscription()
                        .toBuilder()
                        .apiId(api.getId())
                        .referenceId(api.getId())
                        .planId(PlanFixtures.aFederatedPlan().getId())
                        .status(SubscriptionEntity.Status.CLOSED)
                        .metadata(Map.of("closedInGraviteeOnly", "true"))
                        .build()
                )
            );

            Response refused = target.path("/apis").request().delete();
            Response deleted = target.path("/apis").queryParam("acknowledged", true).request().delete();

            assertThat(refused).hasStatus(BAD_REQUEST_400);
            assertThat(deleted)
                .hasStatus(OK_200)
                .asEntity(DeletedIngestedApisResponse.class)
                .isEqualTo(
                    answer(1, 0, 0).accessRequestsToRemove(
                        List.of(
                            new FederatedAccessRequest()
                                .subscriptionId(SubscriptionFixtures.aSubscription().getId())
                                .identityConfirmed(false)
                        )
                    )
                );
            assertThat(subscriptionCrudServiceInMemory.storage()).isEmpty();
        }

        @Test
        void should_close_in_gravitee_only_while_the_agent_is_offline() {
            var api = ApiFixtures.aFederatedApi()
                .toBuilder()
                .environmentId(ENVIRONMENT)
                .apiLifecycleState(Api.ApiLifecycleState.UNPUBLISHED)
                .build();
            apiCrudServiceInMemory.initWith(List.of(api));
            planCrudServiceInMemory.initWith(List.of(PlanFixtures.aFederatedPlan()));
            subscriptionCrudServiceInMemory.initWith(
                List.of(
                    SubscriptionFixtures.aSubscription()
                        .toBuilder()
                        .apiId(api.getId())
                        .referenceId(api.getId())
                        .planId(PlanFixtures.aFederatedPlan().getId())
                        .status(SubscriptionEntity.Status.ACCEPTED)
                        .build()
                )
            );
            applicationCrudServiceInMemory.initWith(List.of(BaseApplicationEntity.builder().id("application-id").build()));
            integrationAgentInMemory.configureAgentFor(INTEGRATION_ID, IntegrationAgent.Status.DISCONNECTED);

            Response refused = target.path("/apis").request().delete();
            Response deleted = target
                .path("/apis")
                .queryParam("closeInGraviteeOnly", true)
                .queryParam("acknowledged", true)
                .request()
                .delete();

            assertThat(refused).hasStatus(BAD_REQUEST_400);
            assertThat(deleted)
                .hasStatus(OK_200)
                .asEntity(DeletedIngestedApisResponse.class)
                .isEqualTo(
                    answer(1, 0, 0).accessRequestsToRemove(
                        List.of(
                            new FederatedAccessRequest()
                                .subscriptionId(SubscriptionFixtures.aSubscription().getId())
                                .identityConfirmed(false)
                        )
                    )
                );
        }

        @Test
        void should_return_the_warning_on_the_broker_username_of_the_subscriptions_closed() {
            var api = ApiFixtures.aFederatedApi()
                .toBuilder()
                .environmentId(ENVIRONMENT)
                .apiLifecycleState(Api.ApiLifecycleState.UNPUBLISHED)
                .build();
            var plan = PlanFixtures.aFederatedPlan();
            plan.setFederatedPlanDefinition(plan.getFederatedPlanDefinition().toBuilder().stableId("product-1").build());
            apiCrudServiceInMemory.initWith(List.of(api));
            planCrudServiceInMemory.initWith(List.of(plan));
            subscriptionCrudServiceInMemory.initWith(
                List.of(
                    SubscriptionFixtures.aSubscription()
                        .toBuilder()
                        .apiId(api.getId())
                        .referenceId(api.getId())
                        .planId(plan.getId())
                        .federatedMtlsCommonName("client.example.com")
                        .status(SubscriptionEntity.Status.ACCEPTED)
                        .build()
                )
            );
            applicationCrudServiceInMemory.initWith(List.of(BaseApplicationEntity.builder().id("application-id").build()));
            integrationAgentInMemory.configureAgentFor(INTEGRATION_ID, IntegrationAgent.Status.CONNECTED);
            integrationCrudServiceInMemory.initWith(
                List.of(
                    IntegrationFixture.anApiIntegration()
                        .withId(INTEGRATION_ID)
                        .withAgentState(
                            io.gravitee.apim.core.integration.model.IntegrationAgentState.initial()
                                .connected(Set.of("identity", "mtls"), "org-1")
                                .withBrokers(
                                    Map.of(
                                        "product-1",
                                        List.of(
                                            new io.gravitee.apim.core.integration.model.IntegrationAgentState.Broker(
                                                "ms-1",
                                                "cloud-1",
                                                "EXISTS",
                                                "DISABLED",
                                                "REACHABLE",
                                                null,
                                                "vpn-1"
                                            )
                                        )
                                    )
                                )
                        )
                )
            );

            Response response = target.path("/apis").request().delete();

            var answer = assertThat(response).hasStatus(OK_200).asEntity(DeletedIngestedApisResponse.class).actual();
            assertThat(answer.getDeleted()).isEqualTo(1);
            assertThat(answer.getDeletionWarning().getMessageVpns()).containsExactly("vpn-1");
        }

        @Test
        public void should_return_skipped_apis() {
            apiCrudServiceInMemory.initWith(
                List.of(
                    ApiFixtures.aFederatedApi()
                        .toBuilder()
                        .environmentId(ENVIRONMENT)
                        .apiLifecycleState(Api.ApiLifecycleState.PUBLISHED)
                        .build()
                )
            );

            Response response = target.path("/apis").request().delete();

            assertThat(response)
                .hasStatus(OK_200)
                .asEntity(DeletedIngestedApisResponse.class)
                .isEqualTo(
                    answer(0, 1, 0).skippedApis(
                        List.of(
                            new IngestedApiNotDeleted()
                                .id(ApiFixtures.aFederatedApi().getId())
                                .name(ApiFixtures.aFederatedApi().getName())
                                .reason("The API is published")
                        )
                    )
                );
        }

        @Test
        public void should_return_errors() {
            apiCrudServiceInMemory.initWith(
                List.of(ApiFixtures.aFederatedApi().toBuilder().environmentId(ENVIRONMENT).apiLifecycleState(null).build())
            );

            Response response = target.path("/apis").request().delete();

            assertThat(response)
                .hasStatus(OK_200)
                .asEntity(DeletedIngestedApisResponse.class)
                .satisfies(answer -> {
                    assertThat(answer.getErrors()).isEqualTo(1);
                    assertThat(answer.getFailedApis())
                        .extracting(IngestedApiNotDeleted::getId)
                        .containsExactly(ApiFixtures.aFederatedApi().getId());
                });
        }

        @ParameterizedTest(name = "[{index}] {arguments}")
        @CsvSource(
            delimiterString = "|",
            useHeadersInDisplayName = true,
            textBlock = """
               INTEGRATION_DEFINITION[DELETE] |  ENVIRONMENT_INTEGRATION[DELETE]
               false                  |  false
               true                   |  false
               false                  |  true
            """
        )
        public void should_get_error_if_user_does_not_have_correct_permissions(
            boolean integrationDefinitionDelete,
            boolean environmentIntegrationDelete
        ) {
            when(
                permissionService.hasPermission(
                    GraviteeContext.getExecutionContext(),
                    RolePermission.INTEGRATION_DEFINITION,
                    ENVIRONMENT,
                    RolePermissionAction.DELETE
                )
            ).thenReturn(integrationDefinitionDelete);
            when(
                permissionService.hasPermission(
                    GraviteeContext.getExecutionContext(),
                    RolePermission.ENVIRONMENT_INTEGRATION,
                    ENVIRONMENT,
                    RolePermissionAction.DELETE
                )
            ).thenReturn(environmentIntegrationDelete);

            final Response response = target.path("/apis").request().delete();

            assertThat(response).hasStatus(OK_200);
        }
    }

    @Nested
    class PreviewNewFederatedApis {

        @BeforeEach
        void setUp() {
            target = rootTarget().path("_preview");
        }

        @Test
        public void should_get_error_if_user_does_not_have_correct_permissions() {
            when(
                permissionService.hasPermission(
                    GraviteeContext.getExecutionContext(),
                    RolePermission.INTEGRATION_DEFINITION,
                    INTEGRATION_ID,
                    RolePermissionAction.CREATE
                )
            ).thenReturn(false);

            final Response response = target.request().get();

            assertThat(response).hasStatus(FORBIDDEN_403);
        }

        @Test
        public void should_return_new_integration_apis_count() {
            //Given
            integrationCrudServiceInMemory.initWith(List.of(IntegrationFixture.anApiIntegration().withId(INTEGRATION_ID)));
            integrationAgentInMemory.initWith(List.of(IntegrationApiFixtures.anIntegrationApiForIntegration(INTEGRATION_ID)));

            //When
            Response response = target.request().get();

            assertThat(response)
                .hasStatus(OK_200)
                .asEntity(IngestionPreviewResponse.class)
                .isEqualTo(
                    new IngestionPreviewResponse()
                        .isPartiallyDiscovered(false)
                        .totalCount(1)
                        .newCount(1)
                        .updateCount(0)
                        .apis(
                            List.of(new IngestionPreviewResponseApisInner().id("asset-id").name("An alien API").version("1.0.0").state(NEW))
                        )
                );
        }
    }

    @Nested
    class ReleaseCnReservation {

        private static final String SOLACE_ORGANIZATION = "solace-organization-1";

        @BeforeEach
        void setUp() {
            integrationCrudServiceInMemory.initWith(
                List.of(
                    IntegrationFixture.anApiIntegration().withAgentState(
                        new io.gravitee.apim.core.integration.model.IntegrationAgentState(
                            Set.of("identity", "mtls"),
                            true,
                            SOLACE_ORGANIZATION,
                            SOLACE_ORGANIZATION,
                            Map.of()
                        )
                    )
                )
            );
            applicationCrudServiceInMemory.initWith(
                List.of(BaseApplicationEntity.builder().id("holder-app").name("Holder App").environmentId(ENVIRONMENT).build())
            );
            cnReservationCrudServiceInMemory.initWith(
                List.of(
                    CnReservation.builder()
                        .id("reservation-1")
                        .organizationId(SOLACE_ORGANIZATION)
                        .commonName("Consumer_Alpha")
                        .applicationId("holder-app")
                        .environmentId(ENVIRONMENT)
                        .latestCertificateExpiry(new Date(1798761600000L))
                        .sent(true)
                        .createdAt(new Date(1764547200000L))
                        .updatedAt(new Date(1764547200000L))
                        .build()
                )
            );
            when(cnReservationDomainService.latestCertificateExpiry(any())).thenReturn(Optional.of(new Date(1798761600000L)));
            when(
                membershipService.getRoles(MembershipReferenceType.ENVIRONMENT, ENVIRONMENT, MembershipMemberType.USER, USER_NAME)
            ).thenReturn(Set.of(RoleEntity.builder().scope(RoleScope.ENVIRONMENT).name(SystemRole.ADMIN.name()).build()));
        }

        @AfterEach
        void tearDown() {
            cnReservationCrudServiceInMemory.reset();
            applicationCrudServiceInMemory.reset();
            auditCrudServiceInMemory.reset();
            reset(cnReservationDomainService, membershipService);
        }

        @Test
        void should_answer_the_warning_and_keep_the_reservation_without_acknowledgement() {
            var response = target
                .path("/cn-reservations/_release")
                .request()
                .post(json(new CnReservationRelease().commonName("consumer_alpha")));

            assertThat(response)
                .hasStatus(OK_200)
                .asEntity(CnReservationReleaseResponse.class)
                .isEqualTo(
                    new CnReservationReleaseResponse()
                        .released(false)
                        .commonName("Consumer_Alpha")
                        .holder(new CnReservationReleaseResponseHolder().id("holder-app").name("Holder App"))
                        .latestCertificateExpiry(OffsetDateTime.parse("2027-01-01T00:00:00Z"))
                        .warning(
                            "A certificate with this CN that is still valid will get the broker permissions of the next application that uses this CN."
                        )
                );
            assertThat(cnReservationCrudServiceInMemory.storage()).hasSize(1);
        }

        @Test
        void should_release_the_reservation_and_audit_it_with_acknowledgement() {
            var response = target
                .path("/cn-reservations/_release")
                .request()
                .post(json(new CnReservationRelease().commonName("consumer_alpha").acknowledged(true)));

            assertThat(response)
                .hasStatus(OK_200)
                .asEntity(CnReservationReleaseResponse.class)
                .extracting(CnReservationReleaseResponse::getReleased)
                .isEqualTo(true);
            assertThat(cnReservationCrudServiceInMemory.storage()).isEmpty();
            assertThat(auditCrudServiceInMemory.storage())
                .singleElement()
                .satisfies(audit -> {
                    assertThat(audit.getEvent()).isEqualTo("CN_RESERVATION_RELEASED");
                    assertThat(audit.getPatch()).contains("{\"op\":\"add\",\"path\":\"/acknowledged\",\"value\":true}");
                });
        }

        @Test
        void should_refuse_while_the_holder_has_an_accepted_or_paused_subscription_with_the_cn() {
            when(cnReservationDomainService.holderHasLiveSubscription(any())).thenReturn(true);

            var response = target
                .path("/cn-reservations/_release")
                .request()
                .post(json(new CnReservationRelease().commonName("consumer_alpha").acknowledged(true)));

            assertThat(response).hasStatus(BAD_REQUEST_400);
            assertThat(cnReservationCrudServiceInMemory.storage()).hasSize(1);
        }

        @Test
        void should_refuse_a_caller_who_is_not_environment_admin() {
            when(
                membershipService.getRoles(MembershipReferenceType.ENVIRONMENT, ENVIRONMENT, MembershipMemberType.USER, USER_NAME)
            ).thenReturn(Set.of());

            var response = target
                .path("/cn-reservations/_release")
                .request()
                .post(json(new CnReservationRelease().commonName("consumer_alpha").acknowledged(true)));

            assertThat(response).hasStatus(FORBIDDEN_403);
            assertThat(cnReservationCrudServiceInMemory.storage()).hasSize(1);
        }

        @Test
        void should_refuse_a_caller_without_environment_integration_update() {
            when(
                permissionService.hasPermission(
                    GraviteeContext.getExecutionContext(),
                    RolePermission.ENVIRONMENT_INTEGRATION,
                    ENVIRONMENT,
                    RolePermissionAction.UPDATE
                )
            ).thenReturn(false);

            var response = target
                .path("/cn-reservations/_release")
                .request()
                .post(json(new CnReservationRelease().commonName("consumer_alpha").acknowledged(true)));

            assertThat(response).hasStatus(FORBIDDEN_403);
            assertThat(cnReservationCrudServiceInMemory.storage()).hasSize(1);
        }
    }

    @Nested
    class DismissWatchedAccess {

        private static final String PATH = "/watched-accesses/subscription-left/_dismiss";

        @BeforeEach
        void setUp() {
            integrationCrudServiceInMemory.initWith(List.of(IntegrationFixture.anApiIntegration().withId(INTEGRATION_ID)));
            var api = ApiFixtures.aFederatedApi().toBuilder().environmentId(ENVIRONMENT).build();
            apiCrudServiceInMemory.initWith(List.of(api));
            subscriptionCrudServiceInMemory.initWith(
                List.of(
                    SubscriptionFixtures.aSubscription()
                        .toBuilder()
                        .id("subscription-left")
                        .apiId(api.getId())
                        .referenceId(api.getId())
                        .status(SubscriptionEntity.Status.CLOSED)
                        .metadata(Map.of("closedInGraviteeOnly", "true"))
                        .build()
                )
            );
            when(
                membershipService.getRoles(MembershipReferenceType.ENVIRONMENT, ENVIRONMENT, MembershipMemberType.USER, USER_NAME)
            ).thenReturn(Set.of(RoleEntity.builder().scope(RoleScope.ENVIRONMENT).name(SystemRole.ADMIN.name()).build()));
        }

        @AfterEach
        void tearDown() {
            subscriptionCrudServiceInMemory.reset();
            apiCrudServiceInMemory.reset();
            auditCrudServiceInMemory.reset();
            reset(membershipService);
        }

        @Test
        void should_dismiss_it_for_an_environment_administrator() {
            var response = target.path(PATH).request().post(null);

            assertThat(response).hasStatus(HttpStatusCode.NO_CONTENT_204);
            assertThat(subscriptionCrudServiceInMemory.get("subscription-left").getMetadata()).containsEntry("watchDismissed", "true");
            assertThat(auditCrudServiceInMemory.storage())
                .extracting(audit -> audit.getEvent())
                .containsExactly("SUBSCRIPTION_WATCH_DISMISSED");
        }

        @Test
        void should_refuse_it_to_a_caller_who_is_not_an_environment_administrator() {
            reset(membershipService);

            assertRefused(target.path(PATH).request().post(null));
        }

        @Test
        void should_refuse_it_without_the_integration_update_permission() {
            when(
                permissionService.hasPermission(
                    GraviteeContext.getExecutionContext(),
                    RolePermission.ENVIRONMENT_INTEGRATION,
                    ENVIRONMENT,
                    RolePermissionAction.UPDATE
                )
            ).thenReturn(false);

            assertRefused(target.path(PATH).request().post(null));
        }

        private void assertRefused(Response response) {
            assertThat(response).hasStatus(FORBIDDEN_403);
            assertThat(subscriptionCrudServiceInMemory.get("subscription-left").getMetadata()).doesNotContainKey("watchDismissed");
            assertThat(auditCrudServiceInMemory.storage()).isEmpty();
        }
    }

    @Nested
    class SelfHostedBrokers {

        @BeforeEach
        void setUp() {
            auditCrudServiceInMemory.reset();
            integrationCrudServiceInMemory.initWith(
                List.of(
                    IntegrationFixture.anApiIntegration()
                        .withId(INTEGRATION_ID)
                        .withAgentState(
                            new io.gravitee.apim.core.integration.model.IntegrationAgentState(
                                Set.of("identity", "mtls"),
                                true,
                                "org-1",
                                "org-1",
                                Map.of(),
                                Map.of(
                                    "product-1",
                                    List.of(
                                        new io.gravitee.apim.core.integration.model.IntegrationAgentState.Broker(
                                            "ms-onprem",
                                            null,
                                            null,
                                            null,
                                            null,
                                            null,
                                            "vpn-1"
                                        ),
                                        new io.gravitee.apim.core.integration.model.IntegrationAgentState.Broker(
                                            "ms-cloud",
                                            "cloud-1",
                                            "EXISTS",
                                            "ENABLED",
                                            "REACHABLE",
                                            null,
                                            "vpn-2"
                                        )
                                    )
                                ),
                                null
                            )
                        )
                )
            );
            when(
                membershipService.getRoles(MembershipReferenceType.ENVIRONMENT, ENVIRONMENT, MembershipMemberType.USER, USER_NAME)
            ).thenReturn(Set.of(RoleEntity.builder().scope(RoleScope.ENVIRONMENT).name(SystemRole.ADMIN.name()).build()));
        }

        @AfterEach
        void tearDown() {
            auditCrudServiceInMemory.reset();
            userCrudService.reset();
            reset(membershipService);
        }

        @Test
        void should_show_the_basic_authentication_read_of_each_broker_that_resolves() {
            var stored = integrationCrudServiceInMemory.findApiIntegrationById(INTEGRATION_ID).orElseThrow();
            var readAt = Instant.parse("2026-12-23T10:00:00Z");
            var brokers = new java.util.ArrayList<>(stored.agentState().brokersOf("product-1"));
            brokers.add(
                new io.gravitee.apim.core.integration.model.IntegrationAgentState.Broker(
                    "ms-late",
                    "cloud-2",
                    "EXISTS",
                    "DISABLED",
                    null,
                    null,
                    "vpn-3",
                    "MISSION_CONTROL",
                    readAt
                )
            );
            integrationCrudServiceInMemory.initWith(
                List.of(stored.withAgentState(stored.agentState().withBrokers(Map.of("product-1", brokers))))
            );

            var product = target.request().get().readEntity(Integration.class).getAgentState().getCertificateOnlyAccess().getFirst();

            assertThat(product.getBrokerReads())
                .extracting(
                    BrokerBasicAuthenticationRead::getMessagingServiceId,
                    BrokerBasicAuthenticationRead::getSource,
                    BrokerBasicAuthenticationRead::getMessage,
                    BrokerBasicAuthenticationRead::getReadAt
                )
                .containsExactly(
                    tuple("ms-cloud", null, null, null),
                    tuple(
                        "ms-late",
                        BrokerBasicAuthenticationRead.SourceEnum.MISSION_CONTROL,
                        "Mission Control value, can be several hours behind the broker",
                        readAt.atOffset(java.time.ZoneOffset.UTC)
                    )
                );
        }

        @Test
        void should_count_the_dropped_declarations_and_show_when_each_was_dropped() {
            var droppedAt = Instant.parse("2026-12-22T10:00:00Z");
            var stored = integrationCrudServiceInMemory.findApiIntegrationById(INTEGRATION_ID).orElseThrow();
            var state = stored
                .agentState()
                .withBrokers(
                    Map.of(
                        "product-1",
                        stored.agentState().brokers().get("product-1"),
                        "product-2",
                        List.of(
                            new io.gravitee.apim.core.integration.model.IntegrationAgentState.Broker(
                                "ms-other",
                                "cloud-3",
                                "EXISTS",
                                "DISABLED",
                                "REACHABLE",
                                null,
                                "vpn-3"
                            )
                        )
                    )
                )
                .withSelfHostedDeclaration(
                    new io.gravitee.apim.core.integration.model.IntegrationAgentState.SelfHostedDeclaration(
                        "ms-onprem",
                        USER_NAME,
                        droppedAt.minusSeconds(60),
                        "accepted",
                        null
                    )
                )
                .withSelfHostedDeclaration(
                    new io.gravitee.apim.core.integration.model.IntegrationAgentState.SelfHostedDeclaration(
                        "ms-cloud",
                        USER_NAME,
                        droppedAt.minusSeconds(3600),
                        "accepted",
                        droppedAt
                    )
                );
            integrationCrudServiceInMemory.initWith(List.of(stored.withAgentState(state)));

            var agentState = target
                .request()
                .get()
                .readEntity(io.gravitee.rest.api.management.v2.rest.model.Integration.class)
                .getAgentState();

            assertThat(agentState.getSelfHostedDroppedCount()).isEqualTo(1);
            assertThat(agentState.getSelfHostedProductCount()).isEqualTo(1);
            assertThat(agentState.getSelfHostedDeclarations())
                .extracting(IntegrationSelfHostedDeclaration::getMessagingServiceId, IntegrationSelfHostedDeclaration::getDroppedAt)
                .containsExactlyInAnyOrder(tuple("ms-onprem", null), tuple("ms-cloud", droppedAt.atOffset(ZoneOffset.UTC)));
        }

        @Test
        void should_name_the_admin_who_declared_a_broker_self_hosted() {
            userCrudService.initWith(List.of(BaseUserEntity.builder().id("admin-1").firstname("Jane").lastname("Doe").build()));
            var stored = integrationCrudServiceInMemory.findApiIntegrationById(INTEGRATION_ID).orElseThrow();
            var state = stored.agentState();
            for (var admin : List.of("admin-1", "deleted-admin")) {
                state = state.withSelfHostedDeclaration(
                    new io.gravitee.apim.core.integration.model.IntegrationAgentState.SelfHostedDeclaration(
                        "ms-" + admin,
                        admin,
                        Instant.EPOCH,
                        "accepted",
                        null
                    )
                );
            }
            integrationCrudServiceInMemory.initWith(List.of(stored.withAgentState(state)));

            var agentState = target
                .request()
                .get()
                .readEntity(io.gravitee.rest.api.management.v2.rest.model.Integration.class)
                .getAgentState();

            assertThat(agentState.getSelfHostedDeclarations())
                .extracting(IntegrationSelfHostedDeclaration::getDeclaredBy, IntegrationSelfHostedDeclaration::getDeclaredByName)
                .containsExactlyInAnyOrder(tuple("admin-1", "Jane Doe"), tuple("deleted-admin", null));
        }

        @Test
        void should_declare_a_broker_self_hosted_and_show_it_in_the_integration() {
            var response = target
                .path("/self-hosted-brokers/ms-onprem")
                .request()
                .put(json(new SelfHostedBrokerDeclaration().acceptance("Basic authentication is disabled")));

            assertThat(response)
                .hasStatus(OK_200)
                .asEntity(IntegrationSelfHostedDeclaration.class)
                .satisfies(declaration -> {
                    assertThat(declaration.getMessagingServiceId()).isEqualTo("ms-onprem");
                    assertThat(declaration.getDeclaredBy()).isEqualTo(USER_NAME);
                    assertThat(declaration.getAcceptance()).isEqualTo("Basic authentication is disabled");
                    assertThat(declaration.getPrerequisite()).contains("basic authentication disabled");
                });
            assertThat(auditCrudServiceInMemory.storage())
                .singleElement()
                .extracting(audit -> audit.getEvent())
                .isEqualTo("SELF_HOSTED_BROKER_DECLARED");

            var agentState = target
                .request()
                .get()
                .readEntity(io.gravitee.rest.api.management.v2.rest.model.Integration.class)
                .getAgentState();
            assertThat(agentState.getSelfHostedDeclarations())
                .extracting(IntegrationSelfHostedDeclaration::getMessagingServiceId, IntegrationSelfHostedDeclaration::getDeclaredBy)
                .containsExactly(tuple("ms-onprem", USER_NAME));
            assertThat(agentState.getSelfHostedProductCount()).isEqualTo(1);
            assertThat(agentState.getCertificateOnlyAccess())
                .singleElement()
                .satisfies(access -> {
                    assertThat(access.getNotCheckedOnAllBrokers()).isNotNull();
                    assertThat(access.getBrokers())
                        .extracting(IntegrationBrokerCertificateOnlyIssue::getMessagingServiceId)
                        .containsExactly("ms-cloud");
                });
        }

        @Test
        void should_refuse_a_broker_that_resolves_in_solace_cloud() {
            var response = target
                .path("/self-hosted-brokers/ms-cloud")
                .request()
                .put(json(new SelfHostedBrokerDeclaration().acceptance("Basic authentication is disabled")));

            assertThat(response).hasStatus(BAD_REQUEST_400);
            assertThat(auditCrudServiceInMemory.storage()).isEmpty();
        }

        @Test
        void should_refuse_a_declaration_without_acceptance() {
            var response = target.path("/self-hosted-brokers/ms-onprem").request().put(json(new SelfHostedBrokerDeclaration()));

            assertThat(response).hasStatus(BAD_REQUEST_400);
            assertThat(auditCrudServiceInMemory.storage()).isEmpty();
        }

        @Test
        void should_refuse_a_caller_who_is_not_environment_admin() {
            when(
                membershipService.getRoles(MembershipReferenceType.ENVIRONMENT, ENVIRONMENT, MembershipMemberType.USER, USER_NAME)
            ).thenReturn(Set.of());

            var response = target
                .path("/self-hosted-brokers/ms-onprem")
                .request()
                .put(json(new SelfHostedBrokerDeclaration().acceptance("Basic authentication is disabled")));

            assertThat(response).hasStatus(FORBIDDEN_403);
        }

        @Test
        void should_refuse_a_caller_without_environment_integration_update() {
            when(
                permissionService.hasPermission(
                    GraviteeContext.getExecutionContext(),
                    RolePermission.ENVIRONMENT_INTEGRATION,
                    ENVIRONMENT,
                    RolePermissionAction.UPDATE
                )
            ).thenReturn(false);

            var declare = target
                .path("/self-hosted-brokers/ms-onprem")
                .request()
                .put(json(new SelfHostedBrokerDeclaration().acceptance("Basic authentication is disabled")));
            var withdraw = target.path("/self-hosted-brokers/ms-onprem").request().delete();

            assertThat(declare).hasStatus(FORBIDDEN_403);
            assertThat(withdraw).hasStatus(FORBIDDEN_403);
        }

        @Test
        void should_withdraw_a_declaration() {
            target
                .path("/self-hosted-brokers/ms-onprem")
                .request()
                .put(json(new SelfHostedBrokerDeclaration().acceptance("Basic authentication is disabled")));

            var response = target.path("/self-hosted-brokers/ms-onprem").request().delete();

            assertThat(response).hasStatus(NO_CONTENT_204);
            assertThat(auditCrudServiceInMemory.storage())
                .extracting(audit -> audit.getEvent())
                .containsExactly("SELF_HOSTED_BROKER_DECLARED", "SELF_HOSTED_BROKER_WITHDRAWN");
            var agentState = target
                .request()
                .get()
                .readEntity(io.gravitee.rest.api.management.v2.rest.model.Integration.class)
                .getAgentState();
            assertThat(agentState.getSelfHostedDeclarations()).isEmpty();
        }

        @Test
        void should_answer_404_when_withdrawing_an_undeclared_broker() {
            var response = target.path("/self-hosted-brokers/ms-onprem").request().delete();

            assertThat(response).hasStatus(NOT_FOUND_404);
        }
    }

    @Nested
    class GetPermissions {

        @BeforeEach
        void setUp() {
            target = rootTarget().path("permissions");
        }

        @Test
        void asAdmin() {
            //Given
            integrationCrudServiceInMemory.initWith(List.of(IntegrationFixture.anApiIntegration().withId(INTEGRATION_ID)));
            integrationAgentInMemory.initWith(List.of(IntegrationApiFixtures.anIntegrationApiForIntegration(INTEGRATION_ID)));

            //When
            Response response = target.request().get();

            assertThat(response).hasStatus(OK_200);
            Map<String, char[]> entity = response.readEntity(new GenericType<>() {});
            assertThat(entity)
                .containsEntry("DEFINITION", new char[] { 'C', 'R', 'U', 'D' })
                .containsEntry("MEMBER", new char[] { 'C', 'R', 'U', 'D' });
        }
    }

    private io.gravitee.apim.core.integration.model.Integration givenAnIntegration(
        io.gravitee.apim.core.integration.model.Integration integration
    ) {
        integrationCrudServiceInMemory.initWith(List.of(integration));
        return integration;
    }

    private AsyncJob givenAnAsyncJob(AsyncJob asyncJob) {
        asyncJobCrudServiceInMemory.initWith(List.of(asyncJob));
        return asyncJob;
    }
}
