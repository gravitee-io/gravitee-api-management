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
package io.gravitee.rest.api.management.v2.rest.resource.api;

import static io.gravitee.common.http.HttpStatusCode.FORBIDDEN_403;
import static io.gravitee.common.http.HttpStatusCode.NOT_FOUND_404;
import static io.gravitee.common.http.HttpStatusCode.OK_200;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import fixtures.ApplicationFixtures;
import fixtures.PlanFixtures;
import fixtures.SubscriptionFixtures;
import fixtures.UserFixtures;
import fixtures.core.model.IntegrationFixture;
import inmemory.ApiCrudServiceInMemory;
import inmemory.FederatedSubscriptionStatusCrudServiceInMemory;
import inmemory.IntegrationCrudServiceInMemory;
import inmemory.PlanCrudServiceInMemory;
import io.gravitee.apim.core.application_certificate.domain_service.FederatedMtlsCertificateRulesDomainService;
import io.gravitee.apim.core.application_certificate.model.FederatedMtlsCertificate;
import io.gravitee.apim.core.application_certificate.model.FederatedMtlsCertificateFlag;
import io.gravitee.apim.core.federated_subscription_status.model.FederatedSubscriptionStatus;
import io.gravitee.apim.core.integration.model.IntegrationAgentState;
import io.gravitee.definition.model.DefinitionVersion;
import io.gravitee.definition.model.federation.FederatedPlan;
import io.gravitee.definition.model.v4.plan.PlanSecurity;
import io.gravitee.repository.management.model.ApplicationType;
import io.gravitee.rest.api.management.v2.rest.model.BrokerBasicAuthenticationRead;
import io.gravitee.rest.api.management.v2.rest.model.Error;
import io.gravitee.rest.api.management.v2.rest.model.FederatedAccessStatus;
import io.gravitee.rest.api.management.v2.rest.model.PlanSecurityType;
import io.gravitee.rest.api.management.v2.rest.model.Subscription;
import io.gravitee.rest.api.management.v2.rest.model.SubscriptionCertificateFlag;
import io.gravitee.rest.api.management.v2.rest.model.SubscriptionUnavailableFact;
import io.gravitee.rest.api.model.SubscriptionEntity;
import io.gravitee.rest.api.model.SubscriptionStatus;
import io.gravitee.rest.api.model.application.ApplicationSettings;
import io.gravitee.rest.api.model.application.OAuthClientSettings;
import io.gravitee.rest.api.model.application.SimpleApplicationSettings;
import io.gravitee.rest.api.model.context.OriginContext;
import io.gravitee.rest.api.model.permissions.RolePermission;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import io.gravitee.rest.api.model.v4.plan.GenericPlanEntity;
import io.gravitee.rest.api.service.common.GraviteeContext;
import io.gravitee.rest.api.service.exceptions.SubscriptionNotFoundException;
import jakarta.ws.rs.core.Response;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;

public class ApiSubscriptionsResource_GetTest extends AbstractApiSubscriptionsResourceTest {

    @Autowired
    private FederatedMtlsCertificateRulesDomainService federatedMtlsCertificateRulesDomainService;

    @AfterEach
    void resetCertificateFlag() {
        Mockito.reset(federatedMtlsCertificateRulesDomainService);
    }

    @Autowired
    private FederatedSubscriptionStatusCrudServiceInMemory federatedSubscriptionStatusCrudService;

    @Autowired
    private PlanCrudServiceInMemory planCrudService;

    @Autowired
    private ApiCrudServiceInMemory apiCrudService;

    @Autowired
    private IntegrationCrudServiceInMemory integrationCrudService;

    @AfterEach
    void resetFederatedStatuses() {
        federatedSubscriptionStatusCrudService.reset();
        planCrudService.reset();
        apiCrudService.reset();
        integrationCrudService.reset();
    }

    @Override
    protected String contextPath() {
        return "/environments/" + ENVIRONMENT + "/apis/" + API + "/subscriptions/" + SUBSCRIPTION;
    }

    @Test
    public void should_return_404_if_not_found() {
        when(subscriptionService.findById(SUBSCRIPTION)).thenThrow(new SubscriptionNotFoundException(SUBSCRIPTION));

        final Response response = rootTarget().request().get();
        assertEquals(NOT_FOUND_404, response.getStatus());

        var error = response.readEntity(Error.class);
        assertEquals(NOT_FOUND_404, (int) error.getHttpStatus());
        assertEquals("Subscription [" + SUBSCRIPTION + "] cannot be found.", error.getMessage());
    }

    @Test
    public void should_return_404_if_subscription_associated_to_another_api() {
        final SubscriptionEntity subscriptionEntity = SubscriptionFixtures.aSubscriptionEntity()
            .toBuilder()
            .id(SUBSCRIPTION)
            .referenceId("ANOTHER-API")
            .referenceType("API")
            .build();

        when(subscriptionService.findById(SUBSCRIPTION)).thenReturn(subscriptionEntity);

        final Response response = rootTarget().request().get();
        assertEquals(NOT_FOUND_404, response.getStatus());

        var error = response.readEntity(Error.class);
        assertEquals(NOT_FOUND_404, (int) error.getHttpStatus());
        assertEquals("Subscription [" + SUBSCRIPTION + "] cannot be found.", error.getMessage());
    }

    @Test
    public void should_return_403_if_incorrect_permissions() {
        when(
            permissionService.hasPermission(
                eq(GraviteeContext.getExecutionContext()),
                eq(RolePermission.API_SUBSCRIPTION),
                eq(API),
                eq(RolePermissionAction.READ)
            )
        ).thenReturn(false);

        final Response response = rootTarget().request().get();
        assertEquals(FORBIDDEN_403, response.getStatus());

        var error = response.readEntity(Error.class);
        assertEquals(FORBIDDEN_403, (int) error.getHttpStatus());
        assertEquals("You do not have sufficient rights to access this resource", error.getMessage());
    }

    @Test
    public void should_return_subscription() {
        final SubscriptionEntity subscriptionEntity = SubscriptionFixtures.aSubscriptionEntity()
            .toBuilder()
            .id(SUBSCRIPTION)
            .api(API)
            .plan(PLAN)
            .application(APPLICATION)
            .build();

        when(subscriptionService.findById(SUBSCRIPTION)).thenReturn(subscriptionEntity);

        final Response response = rootTarget().request().get();
        assertEquals(OK_200, response.getStatus());

        var subscription = response.readEntity(Subscription.class);
        assertEquals(subscriptionEntity.getId(), subscription.getId());
    }

    @Test
    public void should_show_why_the_approval_is_held_with_each_message_vpn_concerned() {
        givenHeldProduct();
        when(subscriptionService.findById(SUBSCRIPTION)).thenReturn(heldSubscription(SubscriptionStatus.PENDING));

        var subscription = rootTarget().request().get().readEntity(Subscription.class);

        var hold = subscription.getApprovalHold();
        assertNotNull(hold);
        assertEquals("certificate-only access is not confirmed", hold.getReason());
        assertEquals(Instant.ofEpochMilli(1000).atOffset(ZoneOffset.UTC), hold.getSince());
        assertEquals(1, hold.getBrokers().size());
        assertEquals("ms-1", hold.getBrokers().getFirst().getMessagingServiceId());
        assertEquals(
            "Certificate-only not enforced: basic authentication enabled on Message VPN ms-1",
            hold.getBrokers().getFirst().getMessage()
        );
    }

    @Test
    public void should_show_no_hold_once_the_subscription_is_rejected() {
        givenHeldProduct();
        when(subscriptionService.findById(SUBSCRIPTION)).thenReturn(heldSubscription(SubscriptionStatus.REJECTED));

        assertNull(rootTarget().request().get().readEntity(Subscription.class).getApprovalHold());
    }

    @Test
    public void should_show_no_message_vpn_for_a_held_approval_whose_plan_is_gone() throws Exception {
        when(subscriptionService.findById(SUBSCRIPTION)).thenReturn(heldSubscription(SubscriptionStatus.PENDING));

        var response = rootTarget().request().get();

        assertEquals(OK_200, response.getStatus());
        var brokers = new ObjectMapper().readTree(response.readEntity(String.class)).at("/approvalHold/brokers");
        assertTrue(brokers.isArray());
        assertTrue(brokers.isEmpty());
    }

    @Test
    public void should_show_the_brokers_to_check_before_approving_a_pending_mtls_subscription() {
        givenHeldProduct();
        var integration = integrationCrudService.findApiIntegrationById("integration-id").orElseThrow();
        var readAt = Instant.parse("2026-12-23T10:00:00Z");
        integrationCrudService.initWith(
            List.of(
                integration.withAgentState(
                    IntegrationAgentState.initial().withBrokers(
                        Map.of(
                            "product-1",
                            List.of(
                                new IntegrationAgentState.Broker(
                                    "ms-1",
                                    "cs-1",
                                    "EXISTS",
                                    "DISABLED",
                                    null,
                                    null,
                                    "vpn-1",
                                    "BROKER",
                                    readAt
                                ),
                                new IntegrationAgentState.Broker(
                                    "ms-2",
                                    "cs-2",
                                    "EXISTS",
                                    "ENABLED",
                                    null,
                                    null,
                                    "vpn-2",
                                    "MISSION_CONTROL",
                                    readAt
                                ),
                                new IntegrationAgentState.Broker("ms-3", "cs-3", "READ_FAILED", null, null, null, "", "UNKNOWN", null),
                                new IntegrationAgentState.Broker("ms-onprem", null, null, null, null, null, null)
                            )
                        )
                    )
                )
            )
        );
        when(subscriptionService.findById(SUBSCRIPTION)).thenReturn(pendingSubscription());

        var subscription = rootTarget().request().get().readEntity(Subscription.class);

        assertThat(subscription.getUnavailableFacts()).isEmpty();
        assertThat(subscription.getApprovalBrokers()).containsExactly(
            new BrokerBasicAuthenticationRead()
                .messagingServiceId("ms-1")
                .msgVpnName("vpn-1")
                .basicAuthentication(BrokerBasicAuthenticationRead.BasicAuthenticationEnum.DISABLED)
                .source(BrokerBasicAuthenticationRead.SourceEnum.BROKER)
                .readAt(readAt.atOffset(ZoneOffset.UTC)),
            new BrokerBasicAuthenticationRead()
                .messagingServiceId("ms-2")
                .msgVpnName("vpn-2")
                .basicAuthentication(BrokerBasicAuthenticationRead.BasicAuthenticationEnum.ENABLED)
                .source(BrokerBasicAuthenticationRead.SourceEnum.MISSION_CONTROL)
                .message("Mission Control value, can be several hours behind the broker")
                .readAt(readAt.atOffset(ZoneOffset.UTC)),
            new BrokerBasicAuthenticationRead().messagingServiceId("ms-3")
        );
    }

    @Test
    public void should_show_the_brokers_of_an_accepted_mtls_subscription_not_found_in_solace() {
        givenHeldProduct();
        when(subscriptionService.findById(SUBSCRIPTION)).thenReturn(heldSubscription(SubscriptionStatus.ACCEPTED));
        givenProviderStatus(FederatedSubscriptionStatus.Status.NOT_FOUND);

        assertThat(rootTarget().request().get().readEntity(Subscription.class).getApprovalBrokers())
            .extracting(BrokerBasicAuthenticationRead::getMessagingServiceId)
            .containsExactly("ms-1");
    }

    @Test
    public void should_show_no_broker_of_a_closed_mtls_subscription_not_found_in_solace() {
        givenHeldProduct();
        when(subscriptionService.findById(SUBSCRIPTION)).thenReturn(heldSubscription(SubscriptionStatus.CLOSED));
        givenProviderStatus(FederatedSubscriptionStatus.Status.NOT_FOUND);

        var subscription = rootTarget().request().get().readEntity(Subscription.class);

        assertEquals(FederatedAccessStatus.NOT_FOUND, subscription.getProviderAccess().getStatus());
        assertThat(subscription.getApprovalBrokers()).isEmpty();
    }

    @Test
    public void should_show_no_broker_of_an_accepted_mtls_subscription_found_in_solace() {
        givenHeldProduct();
        when(subscriptionService.findById(SUBSCRIPTION)).thenReturn(heldSubscription(SubscriptionStatus.ACCEPTED));
        givenProviderStatus(FederatedSubscriptionStatus.Status.GRANTED);

        var subscription = rootTarget().request().get().readEntity(Subscription.class);

        assertThat(subscription.getApprovalBrokers()).isEmpty();
        assertThat(subscription.getUnavailableFacts()).doesNotContain(SubscriptionUnavailableFact.APPROVAL_BROKERS);
    }

    @Test
    public void should_show_the_brokers_of_a_held_subscription_only_while_it_is_pending() {
        givenHeldProduct();
        when(subscriptionService.findById(SUBSCRIPTION)).thenReturn(
            heldSubscription(SubscriptionStatus.PENDING),
            heldSubscription(SubscriptionStatus.ACCEPTED)
        );

        assertThat(rootTarget().request().get().readEntity(Subscription.class).getApprovalBrokers())
            .extracting(BrokerBasicAuthenticationRead::getMessagingServiceId)
            .containsExactly("ms-1");
        assertThat(rootTarget().request().get().readEntity(Subscription.class).getApprovalBrokers()).isEmpty();
    }

    @Test
    public void should_say_that_the_brokers_of_a_pending_mtls_subscription_are_not_known() {
        givenHeldProduct();
        var integration = integrationCrudService.findApiIntegrationById("integration-id").orElseThrow();
        integrationCrudService.initWith(List.of(integration.withAgentState(IntegrationAgentState.initial())));
        when(subscriptionService.findById(SUBSCRIPTION)).thenReturn(pendingSubscription());

        var subscription = rootTarget().request().get().readEntity(Subscription.class);

        assertThat(subscription.getApprovalBrokers()).isEmpty();
        assertThat(subscription.getUnavailableFacts()).containsExactly(SubscriptionUnavailableFact.APPROVAL_BROKERS);
    }

    @Test
    public void should_still_return_a_pending_subscription_when_reading_its_brokers_fails() {
        givenHeldProduct();
        // A stored integration that cannot be read makes the lookup throw
        integrationCrudService.initWith(java.util.Collections.singletonList(null));
        when(subscriptionService.findById(SUBSCRIPTION)).thenReturn(pendingSubscription());

        var response = rootTarget().request().get();

        assertEquals(200, response.getStatus());
        var subscription = response.readEntity(Subscription.class);
        assertThat(subscription.getApprovalBrokers()).isEmpty();
        assertThat(subscription.getUnavailableFacts()).containsExactly(SubscriptionUnavailableFact.APPROVAL_BROKERS);
    }

    @Test
    public void should_say_nothing_of_brokers_on_a_pending_subscription_of_another_type() {
        when(subscriptionService.findById(SUBSCRIPTION)).thenReturn(pendingSubscription());

        var subscription = rootTarget().request().get().readEntity(Subscription.class);

        assertThat(subscription.getApprovalBrokers()).isEmpty();
        assertThat(subscription.getUnavailableFacts()).isEmpty();
    }

    private static SubscriptionEntity pendingSubscription() {
        return SubscriptionFixtures.aSubscriptionEntity()
            .toBuilder()
            .id(SUBSCRIPTION)
            .api(API)
            .plan(PLAN)
            .application(APPLICATION)
            .status(SubscriptionStatus.PENDING)
            .metadata(Map.of())
            .build();
    }

    private SubscriptionEntity heldSubscription(SubscriptionStatus status) {
        return SubscriptionFixtures.aSubscriptionEntity()
            .toBuilder()
            .id(SUBSCRIPTION)
            .api(API)
            .plan(PLAN)
            .application(APPLICATION)
            .status(status)
            .metadata(Map.of("heldReason", "certificate-only access is not confirmed", "heldSince", "1000", "heldBy", "approver"))
            .build();
    }

    private void givenProviderStatus(FederatedSubscriptionStatus.Status status) {
        federatedSubscriptionStatusCrudService.initWith(
            List.of(FederatedSubscriptionStatus.builder().subscriptionId(SUBSCRIPTION).status(status).lastReadAt(new Date(1_000)).build())
        );
    }

    private void givenHeldProduct() {
        apiCrudService.initWith(
            List.of(
                fixtures.core.model.ApiFixtures.aFederatedApi()
                    .toBuilder()
                    .id(API)
                    .originContext(new OriginContext.Integration("integration-id"))
                    .build()
            )
        );
        planCrudService.initWith(
            List.of(
                io.gravitee.apim.core.plan.model.Plan.builder()
                    .id(PLAN)
                    .referenceId(API)
                    .referenceType(GenericPlanEntity.ReferenceType.API)
                    .definitionVersion(DefinitionVersion.FEDERATED)
                    .federatedPlanDefinition(
                        FederatedPlan.builder().id(PLAN).stableId("product-1").security(PlanSecurity.builder().type("mtls").build()).build()
                    )
                    .build()
            )
        );
        integrationCrudService.initWith(
            List.of(
                IntegrationFixture.anApiIntegration()
                    .withId("integration-id")
                    .withAgentState(
                        IntegrationAgentState.initial().withBrokers(
                            Map.of(
                                "product-1",
                                List.of(new IntegrationAgentState.Broker("ms-1", "cloud-1", "EXISTS", "ENABLED", "REACHABLE", null, null))
                            )
                        )
                    )
            )
        );
    }

    @Test
    public void should_return_the_solace_access_and_certificates_of_a_federated_mtls_subscription() {
        Mockito.reset(federatedMtlsCertificateRulesDomainService);
        var readAt = Date.from(Instant.parse("2026-07-15T12:00:00Z"));
        when(subscriptionService.findById(SUBSCRIPTION)).thenReturn(
            SubscriptionFixtures.aSubscriptionEntity()
                .toBuilder()
                .id(SUBSCRIPTION)
                .api(API)
                .plan(PLAN)
                .application(APPLICATION)
                .status(SubscriptionStatus.PENDING)
                .federatedMtlsCommonName("consumer_alpha")
                .build()
        );
        federatedSubscriptionStatusCrudService.initWith(
            List.of(
                FederatedSubscriptionStatus.builder()
                    .subscriptionId(SUBSCRIPTION)
                    .status(FederatedSubscriptionStatus.Status.PENDING_APPROVAL)
                    .lastReadAt(readAt)
                    .build()
            )
        );
        when(federatedMtlsCertificateRulesDomainService.certificatesOf(APPLICATION, "consumer_alpha")).thenReturn(
            List.of(new FederatedMtlsCertificate("CN=consumer_alpha", "CN=Example CA", readAt, readAt))
        );

        final Response response = rootTarget().request().get();
        assertEquals(OK_200, response.getStatus());

        var subscription = response.readEntity(Subscription.class);
        assertEquals("consumer_alpha", subscription.getFederatedMtlsCommonName());
        assertNotNull(subscription.getProviderAccess());
        assertEquals(FederatedAccessStatus.PENDING_APPROVAL, subscription.getProviderAccess().getStatus());
        assertEquals(readAt.toInstant(), subscription.getProviderAccess().getLastReadAt().toInstant());
        assertThat(subscription.getUnavailableFacts()).isNullOrEmpty();
        assertEquals("CN=Example CA", subscription.getFederatedCertificates().getFirst().getIssuer());
        assertEquals(readAt.toInstant(), subscription.getFederatedCertificates().getFirst().getNotAfter().toInstant());
    }

    @Test
    public void should_return_an_unknown_provider_access_for_an_accepted_mtls_subscription_not_read_yet() {
        Mockito.reset(federatedMtlsCertificateRulesDomainService);
        when(subscriptionService.findById(SUBSCRIPTION)).thenReturn(
            SubscriptionFixtures.aSubscriptionEntity()
                .toBuilder()
                .id(SUBSCRIPTION)
                .api(API)
                .plan(PLAN)
                .application(APPLICATION)
                .status(SubscriptionStatus.ACCEPTED)
                .federatedMtlsCommonName("consumer_alpha")
                .build()
        );
        federatedSubscriptionStatusCrudService.initWith(List.of());

        final Response response = rootTarget().request().get();
        assertEquals(OK_200, response.getStatus());

        var subscription = response.readEntity(Subscription.class);
        assertEquals(FederatedAccessStatus.UNKNOWN, subscription.getProviderAccess().getStatus());
        assertNull(subscription.getProviderAccess().getLastKnownStatus());
    }

    @Test
    public void should_return_the_subscription_without_its_federated_access_when_it_cannot_be_read() {
        when(subscriptionService.findById(SUBSCRIPTION)).thenReturn(
            SubscriptionFixtures.aSubscriptionEntity()
                .toBuilder()
                .id(SUBSCRIPTION)
                .api(API)
                .plan(PLAN)
                .application(APPLICATION)
                .status(SubscriptionStatus.ACCEPTED)
                .federatedMtlsCommonName("consumer_alpha")
                .build()
        );
        federatedSubscriptionStatusCrudService.failReads();

        final Response response = rootTarget().request().get();
        assertEquals(OK_200, response.getStatus());

        var subscription = response.readEntity(Subscription.class);
        assertEquals(SUBSCRIPTION, subscription.getId());
        assertNull(subscription.getProviderAccess());
        assertThat(subscription.getUnavailableFacts()).containsExactly(
            SubscriptionUnavailableFact.PROVIDER_ACCESS,
            SubscriptionUnavailableFact.FEDERATED_CERTIFICATES
        );
    }

    @Test
    public void should_say_whether_solace_confirmed_the_client_username() {
        var pending = SubscriptionFixtures.aSubscriptionEntity()
            .toBuilder()
            .id(SUBSCRIPTION)
            .api(API)
            .plan(PLAN)
            .application(APPLICATION)
            .status(SubscriptionStatus.PENDING)
            .federatedMtlsCommonName("consumer_alpha")
            .metadata(Map.of())
            .build();
        when(subscriptionService.findById(SUBSCRIPTION)).thenReturn(
            pending,
            pending.toBuilder().status(SubscriptionStatus.ACCEPTED).metadata(Map.of("identityConfirmed", "true")).build(),
            pending.toBuilder().federatedMtlsCommonName(null).metadata(Map.of("identityConfirmed", "true")).build()
        );

        assertEquals(false, rootTarget().request().get().readEntity(Subscription.class).getFederatedMtlsCommonNameConfirmed());
        assertEquals(true, rootTarget().request().get().readEntity(Subscription.class).getFederatedMtlsCommonNameConfirmed());
        assertNull(rootTarget().request().get().readEntity(Subscription.class).getFederatedMtlsCommonNameConfirmed());
    }

    @Test
    public void should_say_that_the_approval_hold_cannot_be_read() {
        when(subscriptionService.findById(SUBSCRIPTION)).thenReturn(
            SubscriptionFixtures.aSubscriptionEntity()
                .toBuilder()
                .id(SUBSCRIPTION)
                .api(API)
                .plan(PLAN)
                .application(APPLICATION)
                .status(SubscriptionStatus.PENDING)
                .metadata(Map.of("heldReason", "certificate-only access is not confirmed", "heldSince", "not a time"))
                .build()
        );

        var subscription = rootTarget().request().get().readEntity(Subscription.class);

        assertNull(subscription.getApprovalHold());
        assertThat(subscription.getUnavailableFacts()).containsExactly(SubscriptionUnavailableFact.APPROVAL_HOLD);
    }

    @Test
    public void should_return_the_federated_access_without_certificates_when_they_cannot_be_read() {
        Mockito.reset(federatedMtlsCertificateRulesDomainService);
        when(subscriptionService.findById(SUBSCRIPTION)).thenReturn(
            SubscriptionFixtures.aSubscriptionEntity()
                .toBuilder()
                .id(SUBSCRIPTION)
                .api(API)
                .plan(PLAN)
                .application(APPLICATION)
                .status(SubscriptionStatus.ACCEPTED)
                .federatedMtlsCommonName("consumer_alpha")
                .build()
        );
        federatedSubscriptionStatusCrudService.initWith(
            List.of(
                FederatedSubscriptionStatus.builder()
                    .subscriptionId(SUBSCRIPTION)
                    .status(FederatedSubscriptionStatus.Status.GRANTED)
                    .build()
            )
        );
        when(federatedMtlsCertificateRulesDomainService.certificatesOf(APPLICATION, "consumer_alpha")).thenThrow(
            new IllegalStateException("certificates unavailable")
        );

        final Response response = rootTarget().request().get();
        assertEquals(OK_200, response.getStatus());

        var subscription = response.readEntity(Subscription.class);
        assertEquals(SUBSCRIPTION, subscription.getId());
        assertEquals(FederatedAccessStatus.GRANTED, subscription.getProviderAccess().getStatus());
        assertThat(subscription.getFederatedCertificates()).isNullOrEmpty();
        assertThat(subscription.getUnavailableFacts()).containsExactly(SubscriptionUnavailableFact.FEDERATED_CERTIFICATES);
    }

    @Test
    public void should_return_the_certificate_flag_of_a_federated_mtls_subscription() {
        var brokerAcceptsUntil = Instant.parse("2026-07-15T12:00:00Z");
        when(subscriptionService.findById(SUBSCRIPTION)).thenReturn(
            SubscriptionFixtures.aSubscriptionEntity()
                .toBuilder()
                .id(SUBSCRIPTION)
                .api(API)
                .plan(PLAN)
                .application(APPLICATION)
                .status(SubscriptionStatus.ACCEPTED)
                .build()
        );
        when(
            federatedMtlsCertificateRulesDomainService.subscriptionCertificateFlag(
                eq(SUBSCRIPTION),
                eq("ACCEPTED"),
                eq(PLAN),
                eq(APPLICATION),
                any()
            )
        ).thenReturn(
            Optional.of(
                new FederatedMtlsCertificateFlag(
                    FederatedMtlsCertificateFlag.Type.NO_ACTIVE_CERTIFICATE_IN_GRAVITEE,
                    Date.from(brokerAcceptsUntil)
                )
            )
        );

        final Response response = rootTarget().request().get();
        assertEquals(OK_200, response.getStatus());

        var flag = response.readEntity(Subscription.class).getCertificateFlag();
        assertEquals(SubscriptionCertificateFlag.TypeEnum.NO_ACTIVE_CERTIFICATE_IN_GRAVITEE, flag.getType());
        assertEquals(brokerAcceptsUntil.atOffset(ZoneOffset.UTC).toInstant(), flag.getBrokerAcceptsUntil().toInstant());
    }

    @Test
    public void should_return_a_no_valid_certificate_flag_without_a_broker_date() {
        when(subscriptionService.findById(SUBSCRIPTION)).thenReturn(
            SubscriptionFixtures.aSubscriptionEntity()
                .toBuilder()
                .id(SUBSCRIPTION)
                .api(API)
                .plan(PLAN)
                .application(APPLICATION)
                .status(SubscriptionStatus.ACCEPTED)
                .build()
        );
        when(
            federatedMtlsCertificateRulesDomainService.subscriptionCertificateFlag(
                eq(SUBSCRIPTION),
                eq("ACCEPTED"),
                eq(PLAN),
                eq(APPLICATION),
                any()
            )
        ).thenReturn(Optional.of(new FederatedMtlsCertificateFlag(FederatedMtlsCertificateFlag.Type.NO_VALID_CERTIFICATE, null)));

        final Response response = rootTarget().request().get();
        assertEquals(OK_200, response.getStatus());

        var flag = response.readEntity(Subscription.class).getCertificateFlag();
        assertEquals(SubscriptionCertificateFlag.TypeEnum.NO_VALID_CERTIFICATE, flag.getType());
        assertNull(flag.getBrokerAcceptsUntil());
    }

    @Test
    public void should_say_that_the_certificate_flag_cannot_be_read() {
        when(subscriptionService.findById(SUBSCRIPTION)).thenReturn(
            SubscriptionFixtures.aSubscriptionEntity()
                .toBuilder()
                .id(SUBSCRIPTION)
                .api(API)
                .plan(PLAN)
                .application(APPLICATION)
                .status(SubscriptionStatus.ACCEPTED)
                .build()
        );
        when(
            federatedMtlsCertificateRulesDomainService.subscriptionCertificateFlag(
                eq(SUBSCRIPTION),
                eq("ACCEPTED"),
                eq(PLAN),
                eq(APPLICATION),
                any()
            )
        ).thenAnswer(invocation -> {
            invocation.<Runnable>getArgument(4).run();
            return Optional.empty();
        });

        final Response response = rootTarget().request().get();
        assertEquals(OK_200, response.getStatus());

        var subscription = response.readEntity(Subscription.class);
        assertNull(subscription.getCertificateFlag());
        assertThat(subscription.getUnavailableFacts()).containsExactly(SubscriptionUnavailableFact.CERTIFICATE_FLAG);
    }

    @Test
    public void should_return_subscription_with_expands() {
        final SubscriptionEntity subscriptionEntity = SubscriptionFixtures.aSubscriptionEntity()
            .toBuilder()
            .id(SUBSCRIPTION)
            .api(API)
            .plan(PLAN)
            .application(APPLICATION)
            .subscribedBy(SUBSCRIBED_BY)
            .build();

        when(subscriptionService.findById(SUBSCRIPTION)).thenReturn(subscriptionEntity);

        var planEntity = PlanFixtures.aPlanEntityV4().toBuilder().id(PLAN).build();
        when(planSearchService.findByIdIn(GraviteeContext.getExecutionContext(), Set.of(PLAN))).thenReturn(Set.of(planEntity));

        when(
            applicationService.findByIds(
                eq(GraviteeContext.getExecutionContext()),
                argThat(argument -> List.of(APPLICATION).containsAll(argument))
            )
        ).thenReturn(Set.of(ApplicationFixtures.anApplicationListItem().toBuilder().id(APPLICATION).build()));

        when(
            userService.findByIds(
                eq(GraviteeContext.getExecutionContext()),
                argThat(argument -> List.of(SUBSCRIBED_BY).containsAll(argument))
            )
        ).thenReturn(
            Set.of(
                UserFixtures.aUserEntity().toBuilder().id("first-user").build(),
                UserFixtures.aUserEntity().toBuilder().id("second-user").build()
            )
        );

        final Response response = rootTarget().queryParam("expands", "plan,application,subscribedBy").request().get();

        assertEquals(OK_200, response.getStatus());

        var subscription = response.readEntity(Subscription.class);
        assertEquals(subscriptionEntity.getId(), subscription.getId());
        assertEquals(subscriptionEntity.getPlan(), subscription.getPlan().getId());
        assertNotNull(subscription.getPlan().getName());
        assertNotNull(subscription.getPlan().getDescription());
        assertEquals(subscription.getPlan().getMode().name(), planEntity.getMode().name());
        assertEquals(subscriptionEntity.getApplication(), subscription.getApplication().getId());
        assertNotNull(subscription.getApplication().getName());
        assertNotNull(subscription.getApplication().getDescription());
        assertEquals("clientId", subscription.getApplication().getClientId());
        assertEquals("primary-owner-email", subscription.getApplication().getPrimaryOwner().getEmail());

        verify(userService, times(1)).findByIds(any(), any());
    }

    @Test
    public void should_return_expanded_plan_with_security_configuration_when_user_can_read_gateway_definition() {
        when(subscriptionService.findById(SUBSCRIPTION)).thenReturn(aSubscriptionToPlan());
        when(planSearchService.findByIdIn(GraviteeContext.getExecutionContext(), Set.of(PLAN))).thenReturn(
            Set.of(PlanFixtures.aPlanEntityV4().toBuilder().id(PLAN).build())
        );

        final Response response = rootTarget().queryParam("expands", "plan").request().get();

        assertEquals(OK_200, response.getStatus());
        assertNotNull(response.readEntity(Subscription.class).getPlan().getSecurity().getConfiguration());
    }

    @Test
    public void should_return_expanded_plan_without_security_configuration_when_user_cannot_read_gateway_definition() {
        when(subscriptionService.findById(SUBSCRIPTION)).thenReturn(aSubscriptionToPlan());
        when(planSearchService.findByIdIn(GraviteeContext.getExecutionContext(), Set.of(PLAN))).thenReturn(
            Set.of(PlanFixtures.aPlanEntityV4().toBuilder().id(PLAN).build())
        );
        denyGatewayDefinitionRead();

        final Response response = rootTarget().queryParam("expands", "plan").request().get();

        assertEquals(OK_200, response.getStatus());
        var plan = response.readEntity(Subscription.class).getPlan();
        assertNotNull(plan.getSecurity().getType());
        assertNull(plan.getSecurity().getConfiguration());
    }

    private static SubscriptionEntity aSubscriptionToPlan() {
        return SubscriptionFixtures.aSubscriptionEntity().toBuilder().id(SUBSCRIPTION).api(API).plan(PLAN).build();
    }

    @Test
    public void should_return_the_simple_application_client_id_for_an_api_key_plan() {
        final SubscriptionEntity subscriptionEntity = SubscriptionFixtures.aSubscriptionEntity()
            .toBuilder()
            .id(SUBSCRIPTION)
            .api(API)
            .plan(PLAN)
            .application(APPLICATION)
            .clientId(null)
            .build();

        when(subscriptionService.findById(SUBSCRIPTION)).thenReturn(subscriptionEntity);

        var planEntity = PlanFixtures.aPlanEntityV4().toBuilder().id(PLAN).build();
        when(planSearchService.findByIdIn(GraviteeContext.getExecutionContext(), Set.of(PLAN))).thenReturn(Set.of(planEntity));

        when(
            applicationService.findByIds(
                eq(GraviteeContext.getExecutionContext()),
                argThat(argument -> List.of(APPLICATION).containsAll(argument))
            )
        ).thenReturn(
            Set.of(
                ApplicationFixtures.anApplicationListItem()
                    .toBuilder()
                    .id(APPLICATION)
                    .type(ApplicationType.SIMPLE.name())
                    .settings(
                        ApplicationSettings.builder()
                            .app(SimpleApplicationSettings.builder().clientId("simple-client").build())
                            .oauth(OAuthClientSettings.builder().clientId("oauth-client").clientSecret("secret").build())
                            .build()
                    )
                    .build()
            )
        );

        final Response response = rootTarget().queryParam("expands", "plan,application").request().get();

        assertEquals(OK_200, response.getStatus());

        var subscription = response.readEntity(Subscription.class);
        assertNull(subscriptionEntity.getClientId());
        assertEquals(PlanSecurityType.API_KEY, subscription.getPlan().getSecurity().getType());
        assertEquals("simple-client", subscription.getApplication().getClientId());
    }
}
