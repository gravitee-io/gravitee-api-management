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
package io.gravitee.rest.api.portal.rest.resource;

import static jakarta.ws.rs.client.Entity.json;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.eq;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import io.gravitee.apim.core.application_certificate.domain_service.FederatedMtlsCertificateRulesDomainService;
import io.gravitee.apim.core.application_certificate.model.FederatedMtlsCertificateFlag;
import io.gravitee.apim.core.federated_subscription_status.domain_service.DeletionWarningDomainService;
import io.gravitee.apim.core.federated_subscription_status.model.FederatedSubscriptionStatus;
import io.gravitee.apim.core.federated_subscription_status.use_case.GetFederatedSubscriptionAccessUseCase;
import io.gravitee.apim.core.subscription.exception.FederatedCloseRefusedException;
import io.gravitee.apim.core.subscription.model.DeletionWarning;
import io.gravitee.apim.core.subscription.model.FederatedSubscriptionMetadata;
import io.gravitee.apim.core.subscription.model.PortalApiProductSubscriptionDetails;
import io.gravitee.apim.core.subscription.use_case.CloseSubscriptionUseCase;
import io.gravitee.apim.core.subscription.use_case.GetPortalApiProductSubscriptionDetailsUseCase;
import io.gravitee.apim.core.subscription.use_case.SearchPortalSubscriptionsUseCase;
import io.gravitee.common.data.domain.Page;
import io.gravitee.common.http.HttpStatusCode;
import io.gravitee.rest.api.model.ApiKeyEntity;
import io.gravitee.rest.api.model.SubscriptionConfigurationEntity;
import io.gravitee.rest.api.model.SubscriptionConsumerStatus;
import io.gravitee.rest.api.model.SubscriptionEntity;
import io.gravitee.rest.api.model.SubscriptionStatus;
import io.gravitee.rest.api.model.UpdateSubscriptionConfigurationEntity;
import io.gravitee.rest.api.model.pagedresult.Metadata;
import io.gravitee.rest.api.model.permissions.RolePermission;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import io.gravitee.rest.api.portal.rest.model.Error;
import io.gravitee.rest.api.portal.rest.model.ErrorResponse;
import io.gravitee.rest.api.portal.rest.model.Key;
import io.gravitee.rest.api.portal.rest.model.Subscription;
import io.gravitee.rest.api.portal.rest.model.SubscriptionCloseWarning;
import io.gravitee.rest.api.portal.rest.model.SubscriptionConfigurationInput;
import io.gravitee.rest.api.portal.rest.model.UpdateSubscriptionInput;
import io.gravitee.rest.api.service.common.GraviteeContext;
import io.gravitee.rest.api.service.exceptions.SubscriptionNotFoundException;
import jakarta.ws.rs.core.Response;
import java.time.Duration;
import java.time.Instant;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Getter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * @author Florent CHAMFROY (florent.chamfroy at graviteesource.com)
 * @author GraviteeSource Team
 */
class SubscriptionResourceTest extends AbstractResourceTest {

    @Override
    protected String contextPath() {
        return "subscriptions/";
    }

    private static final String SUBSCRIPTION = "my-subscription";
    private static final String UNKNOWN_SUBSCRIPTION = "unknown-subscription";
    private static final String API = "my-api";
    private static final String API_PRODUCT = "00000000-0000-0000-0000-000000000100";
    private static final String APPLICATION = "my-application";
    private static final String PLAN = "my-plan";

    @Autowired
    private GetPortalApiProductSubscriptionDetailsUseCase getPortalApiProductSubscriptionDetailsUseCase;

    @Autowired
    private CloseSubscriptionUseCase closeSubscriptionUseCase;

    @Autowired
    private FederatedMtlsCertificateRulesDomainService federatedMtlsCertificateRulesDomainService;

    @Autowired
    private GetFederatedSubscriptionAccessUseCase getFederatedSubscriptionAccessUseCase;

    @Autowired
    private DeletionWarningDomainService deletionWarningDomainService;

    private SubscriptionEntity subscriptionEntity;

    @BeforeEach
    void init() {
        resetAllMocks();
        reset(
            getPortalApiProductSubscriptionDetailsUseCase,
            closeSubscriptionUseCase,
            federatedMtlsCertificateRulesDomainService,
            getFederatedSubscriptionAccessUseCase,
            deletionWarningDomainService
        );

        subscriptionEntity = new SubscriptionEntity();
        subscriptionEntity.setId(SUBSCRIPTION);
        subscriptionEntity.setApi(API);
        subscriptionEntity.setApplication(APPLICATION);
        subscriptionEntity.setPlan(PLAN);
        subscriptionEntity.setEnvironmentId(GraviteeContext.getCurrentEnvironment());
        subscriptionEntity.setStatus(SubscriptionStatus.ACCEPTED);

        when(subscriptionService.findById(SUBSCRIPTION)).thenReturn(subscriptionEntity);
        when(subscriptionService.findById(UNKNOWN_SUBSCRIPTION)).thenThrow(new SubscriptionNotFoundException(SUBSCRIPTION));
        when(subscriptionService.pauseConsumer(any(), any())).thenReturn(subscriptionEntity);
        when(subscriptionService.resumeConsumer(any(), any())).thenReturn(subscriptionEntity);
        when(subscriptionService.resumeFailed(any(), any())).thenReturn(subscriptionEntity);

        when(apiKeyService.findBySubscription(GraviteeContext.getExecutionContext(), SUBSCRIPTION)).thenReturn(List.of(new ApiKeyEntity()));

        when(keyMapper.convert(any(ApiKeyEntity.class))).thenReturn(new Key());
        when(permissionService.hasPermission(any(), any(), any(), any())).thenReturn(true);
    }

    private void mockSubscriptionSearch(List<SubscriptionEntity> subscriptions) {
        doReturn(new SearchPortalSubscriptionsUseCase.Output(new Page<>(subscriptions, 0, subscriptions.size(), subscriptions.size())))
            .when(searchPortalSubscriptionsUseCase)
            .execute(any(SearchPortalSubscriptionsUseCase.Input.class));
    }

    @Nested
    class GetFederatedSubscription {

        private static final String COMMON_NAME = "consumer-app-01";
        private static final Instant LAST_READ_AT = Instant.parse("2026-12-20T10:15:30Z");

        private void mockAccess(FederatedSubscriptionStatus status) {
            when(
                getFederatedSubscriptionAccessUseCase.execute(
                    new GetFederatedSubscriptionAccessUseCase.Input(
                        List.of(new GetFederatedSubscriptionAccessUseCase.Subscription(SUBSCRIPTION, APPLICATION, COMMON_NAME))
                    )
                )
            ).thenReturn(
                new GetFederatedSubscriptionAccessUseCase.Output(
                    status == null ? Map.of() : Map.of(SUBSCRIPTION, status),
                    Map.of(),
                    Instant.now(),
                    Duration.ofMinutes(15)
                )
            );
        }

        private Subscription get() {
            Response response = target(SUBSCRIPTION).request().get();
            assertEquals(HttpStatusCode.OK_200, response.getStatus());
            return response.readEntity(Subscription.class);
        }

        @BeforeEach
        void federatedMtls() {
            subscriptionEntity.setFederatedMtlsCommonName(COMMON_NAME);
        }

        @Test
        void should_return_the_common_name_the_broker_uses_as_client_username() {
            assertEquals(COMMON_NAME, get().getFederatedMtlsCommonName());
        }

        @Test
        void should_return_the_provider_access_status_and_when_it_was_read() {
            mockAccess(
                FederatedSubscriptionStatus.builder()
                    .subscriptionId(SUBSCRIPTION)
                    .status(FederatedSubscriptionStatus.Status.NOT_FOUND)
                    .lastReadAt(Date.from(LAST_READ_AT))
                    .build()
            );

            var access = get().getProviderAccess();

            assertEquals("NOT_FOUND", access.getStatus().getValue());
            assertEquals(LAST_READ_AT, access.getLastReadAt().toInstant());
        }

        @Test
        void should_return_unknown_when_the_last_read_failed() {
            mockAccess(
                FederatedSubscriptionStatus.builder()
                    .subscriptionId(SUBSCRIPTION)
                    .status(FederatedSubscriptionStatus.Status.GRANTED)
                    .lastReadAt(Date.from(LAST_READ_AT))
                    .unreadableSince(Date.from(LAST_READ_AT.plusSeconds(60)))
                    .build()
            );

            assertEquals("UNKNOWN", get().getProviderAccess().getStatus().getValue());
        }

        @ParameterizedTest
        @EnumSource(value = SubscriptionStatus.class, names = { "ACCEPTED", "PAUSED" })
        void should_return_unknown_on_a_live_mtls_subscription_not_read_yet(SubscriptionStatus status) {
            subscriptionEntity.setStatus(status);
            mockAccess(null);

            var access = get().getProviderAccess();

            assertEquals("UNKNOWN", access.getStatus().getValue());
            assertNull(access.getLastReadAt());
        }

        @Test
        void should_return_no_provider_access_on_a_pending_subscription_not_read_yet() {
            subscriptionEntity.setStatus(SubscriptionStatus.PENDING);
            mockAccess(null);

            assertNull(get().getProviderAccess());
        }

        @Test
        void should_return_the_subscription_without_provider_access_when_the_read_fails() {
            when(getFederatedSubscriptionAccessUseCase.execute(any())).thenThrow(new IllegalStateException("repository down"));

            var subscription = get();

            assertEquals(SUBSCRIPTION, subscription.getId());
            assertNull(subscription.getProviderAccess());
        }

        @Test
        void should_return_since_when_a_pending_approval_is_held_without_its_reason() {
            var heldSince = Instant.parse("2026-12-19T08:00:00Z");
            subscriptionEntity.setStatus(SubscriptionStatus.PENDING);
            subscriptionEntity.setMetadata(
                Map.of(
                    FederatedSubscriptionMetadata.HELD_REASON,
                    "broker vpn-internal not confirmed",
                    FederatedSubscriptionMetadata.HELD_SINCE,
                    String.valueOf(heldSince.toEpochMilli())
                )
            );

            Response response = target(SUBSCRIPTION).request().get();
            String body = response.readEntity(String.class);

            assertEquals(HttpStatusCode.OK_200, response.getStatus());
            assertTrue(body.contains("\"approvalHold\""));
            assertFalse(body.contains("vpn-internal"));
            var hold = target(SUBSCRIPTION).request().get().readEntity(Subscription.class).getApprovalHold();
            assertEquals(heldSince, hold.getSince().toInstant());
        }

        @ParameterizedTest
        @EnumSource(value = SubscriptionStatus.class, names = { "CLOSED", "REJECTED", "PAUSED" })
        void should_return_no_approval_hold_on_a_subscription_no_longer_waiting_for_approval(SubscriptionStatus status) {
            subscriptionEntity.setStatus(status);
            subscriptionEntity.setMetadata(Map.of(FederatedSubscriptionMetadata.HELD_REASON, "held"));

            assertNull(get().getApprovalHold());
        }

        @Test
        void should_return_no_provider_access_on_an_accepted_subscription_without_mtls_not_read_yet() {
            subscriptionEntity.setFederatedMtlsCommonName(null);
            when(getFederatedSubscriptionAccessUseCase.execute(any())).thenReturn(
                new GetFederatedSubscriptionAccessUseCase.Output(Map.of(), Map.of(), Instant.now(), Duration.ofMinutes(15))
            );

            assertNull(get().getProviderAccess());
        }

        @Test
        void should_return_the_approval_hold_on_an_accepted_subscription_waiting_for_a_broker_check() {
            subscriptionEntity.setMetadata(Map.of(FederatedSubscriptionMetadata.HELD_REASON, "held"));

            var hold = get().getApprovalHold();

            assertNotNull(hold);
            assertNull(hold.getSince());
        }

        @Test
        void should_return_the_approval_hold_without_its_date_when_the_date_cannot_be_read() {
            subscriptionEntity.setStatus(SubscriptionStatus.PENDING);
            subscriptionEntity.setMetadata(
                Map.of(FederatedSubscriptionMetadata.HELD_REASON, "held", FederatedSubscriptionMetadata.HELD_SINCE, "not-a-date")
            );

            var hold = get().getApprovalHold();

            assertNotNull(hold);
            assertNull(hold.getSince());
        }

        @Test
        void should_return_no_approval_hold_without_a_held_reason() {
            subscriptionEntity.setStatus(SubscriptionStatus.PENDING);
            subscriptionEntity.setMetadata(Map.of(FederatedSubscriptionMetadata.HELD_SINCE, "1766131200000"));

            assertNull(get().getApprovalHold());
        }
    }

    @Nested
    class GetSubscription {

        @Test
        void should_return_the_certificate_flag_to_the_application_owner() {
            var brokerAcceptsUntil = java.time.Instant.parse("2026-07-15T12:00:00Z");
            when(
                federatedMtlsCertificateRulesDomainService.subscriptionCertificateFlag(SUBSCRIPTION, "ACCEPTED", PLAN, APPLICATION)
            ).thenReturn(
                java.util.Optional.of(
                    new FederatedMtlsCertificateFlag(
                        FederatedMtlsCertificateFlag.Type.NO_ACTIVE_CERTIFICATE_IN_GRAVITEE,
                        java.util.Date.from(brokerAcceptsUntil)
                    )
                )
            );

            Response response = target(SUBSCRIPTION).request().get();
            assertEquals(HttpStatusCode.OK_200, response.getStatus());

            var flag = response.readEntity(Subscription.class).getCertificateFlag();
            assertEquals("NO_ACTIVE_CERTIFICATE_IN_GRAVITEE", flag.getType().getValue());
            assertEquals(brokerAcceptsUntil, flag.getBrokerAcceptsUntil().toInstant());
        }

        @Test
        void shouldGetSubscription() {
            Response response = target(SUBSCRIPTION).request().get();
            assertEquals(HttpStatusCode.OK_200, response.getStatus());

            Subscription subscription = response.readEntity(Subscription.class);
            assertNotNull(subscription);
            assertNull(subscription.getKeys());
            assertNull(subscription.getApiProduct());
            verifyNoInteractions(getPortalApiProductSubscriptionDetailsUseCase);
        }

        @Test
        void should_return_api_product_subscription_details_with_requested_includes() {
            subscriptionEntity.setApi(null);
            subscriptionEntity.setReferenceId(API_PRODUCT);
            subscriptionEntity.setReferenceType("API_PRODUCT");
            reset(permissionService);
            when(
                permissionService.hasPermission(
                    GraviteeContext.getExecutionContext(),
                    RolePermission.APPLICATION_SUBSCRIPTION,
                    APPLICATION,
                    RolePermissionAction.READ
                )
            ).thenReturn(true);
            var details = new PortalApiProductSubscriptionDetails(
                API_PRODUCT,
                "API Product",
                "1.0",
                PortalApiProductSubscriptionDetails.Availability.AVAILABLE,
                new PortalApiProductSubscriptionDetails.PlanSummary(PLAN, "Product plan", "key-less", "STANDARD"),
                List.of(
                    new PortalApiProductSubscriptionDetails.ApiSummary(
                        API,
                        "API",
                        "2.0",
                        "PROXY",
                        PortalApiProductSubscriptionDetails.ApiAvailability.AVAILABLE,
                        List.of("https://gateway.example.com/api"),
                        new PortalApiProductSubscriptionDetails.DocumentationTarget(
                            "00000000-0000-0000-0000-000000000101",
                            "00000000-0000-0000-0000-000000000102"
                        )
                    )
                )
            );
            when(getPortalApiProductSubscriptionDetailsUseCase.execute(any())).thenReturn(
                new GetPortalApiProductSubscriptionDetailsUseCase.Output(details)
            );

            var response = target(SUBSCRIPTION).queryParam("include", "keys", "apiProduct").request().get();

            assertEquals(HttpStatusCode.OK_200, response.getStatus());
            var subscription = response.readEntity(Subscription.class);
            assertNotNull(subscription.getKeys());
            assertNotNull(subscription.getApiProduct());
            assertEquals(UUID.fromString(API_PRODUCT), subscription.getApiProduct().getId());
            assertEquals("API Product", subscription.getApiProduct().getName());
            assertEquals("Product plan", subscription.getApiProduct().getPlan().getName());
            assertEquals("https://gateway.example.com/api", subscription.getApiProduct().getApis().getFirst().getEntrypoints().getFirst());
            verify(getPortalApiProductSubscriptionDetailsUseCase).execute(
                argThat(
                    input ->
                        GraviteeContext.getCurrentOrganization().equals(input.organizationId()) &&
                        GraviteeContext.getCurrentEnvironment().equals(input.environmentId()) &&
                        API_PRODUCT.equals(input.apiProductId()) &&
                        PLAN.equals(input.planId())
                )
            );
        }

        @Test
        void should_not_resolve_api_product_subscription_details_without_include() {
            subscriptionEntity.setApi(null);
            subscriptionEntity.setReferenceId(API_PRODUCT);
            subscriptionEntity.setReferenceType("API_PRODUCT");

            var response = target(SUBSCRIPTION).request().get();

            assertEquals(HttpStatusCode.OK_200, response.getStatus());
            assertNull(response.readEntity(Subscription.class).getApiProduct());
            verifyNoInteractions(getPortalApiProductSubscriptionDetailsUseCase);
        }

        @Test
        void should_require_application_permission_for_api_product_subscription() {
            subscriptionEntity.setApi(null);
            subscriptionEntity.setReferenceId(API_PRODUCT);
            subscriptionEntity.setReferenceType("API_PRODUCT");
            reset(permissionService);
            when(permissionService.hasPermission(any(), any(), any(), any())).thenReturn(false);

            var response = target(SUBSCRIPTION).request().get();

            assertEquals(HttpStatusCode.FORBIDDEN_403, response.getStatus());
            verifyNoInteractions(getPortalApiProductSubscriptionDetailsUseCase);
            verify(permissionService, times(1)).hasPermission(
                GraviteeContext.getExecutionContext(),
                RolePermission.APPLICATION_SUBSCRIPTION,
                APPLICATION,
                RolePermissionAction.READ
            );
        }

        @Test
        void should_not_return_api_product_subscription_from_another_environment() {
            subscriptionEntity.setApi(null);
            subscriptionEntity.setReferenceId(API_PRODUCT);
            subscriptionEntity.setReferenceType("API_PRODUCT");
            subscriptionEntity.setEnvironmentId("other-environment");

            var response = target(SUBSCRIPTION).request().get();

            assertEquals(HttpStatusCode.NOT_FOUND_404, response.getStatus());
            verifyNoInteractions(getPortalApiProductSubscriptionDetailsUseCase);
        }

        @Test
        void testPermissionsForGettingASubscription() {
            reset(permissionService);

            when(
                permissionService.hasPermission(
                    GraviteeContext.getExecutionContext(),
                    RolePermission.API_SUBSCRIPTION,
                    API,
                    RolePermissionAction.READ
                )
            ).thenReturn(true);
            when(
                permissionService.hasPermission(
                    GraviteeContext.getExecutionContext(),
                    RolePermission.APPLICATION_SUBSCRIPTION,
                    APPLICATION,
                    RolePermissionAction.READ
                )
            ).thenReturn(true);
            assertEquals(HttpStatusCode.OK_200, target(SUBSCRIPTION).request().get().getStatus());

            when(
                permissionService.hasPermission(
                    GraviteeContext.getExecutionContext(),
                    RolePermission.API_SUBSCRIPTION,
                    API,
                    RolePermissionAction.READ
                )
            ).thenReturn(true);
            when(
                permissionService.hasPermission(
                    GraviteeContext.getExecutionContext(),
                    RolePermission.APPLICATION_SUBSCRIPTION,
                    APPLICATION,
                    RolePermissionAction.READ
                )
            ).thenReturn(false);
            assertEquals(HttpStatusCode.OK_200, target(SUBSCRIPTION).request().get().getStatus());

            when(
                permissionService.hasPermission(
                    GraviteeContext.getExecutionContext(),
                    RolePermission.API_SUBSCRIPTION,
                    API,
                    RolePermissionAction.READ
                )
            ).thenReturn(false);
            when(
                permissionService.hasPermission(
                    GraviteeContext.getExecutionContext(),
                    RolePermission.APPLICATION_SUBSCRIPTION,
                    APPLICATION,
                    RolePermissionAction.READ
                )
            ).thenReturn(true);
            assertEquals(HttpStatusCode.OK_200, target(SUBSCRIPTION).request().get().getStatus());

            when(
                permissionService.hasPermission(
                    GraviteeContext.getExecutionContext(),
                    RolePermission.API_SUBSCRIPTION,
                    API,
                    RolePermissionAction.READ
                )
            ).thenReturn(false);
            when(
                permissionService.hasPermission(
                    GraviteeContext.getExecutionContext(),
                    RolePermission.APPLICATION_SUBSCRIPTION,
                    APPLICATION,
                    RolePermissionAction.READ
                )
            ).thenReturn(false);
            assertEquals(HttpStatusCode.FORBIDDEN_403, target(SUBSCRIPTION).request().get().getStatus());
        }

        @Test
        void shouldGetSubscriptionWithKeys() {
            when(
                permissionService.hasPermission(
                    GraviteeContext.getExecutionContext(),
                    RolePermission.API_SUBSCRIPTION,
                    API,
                    RolePermissionAction.READ
                )
            ).thenReturn(true);
            when(
                permissionService.hasPermission(
                    GraviteeContext.getExecutionContext(),
                    RolePermission.APPLICATION_SUBSCRIPTION,
                    APPLICATION,
                    RolePermissionAction.READ
                )
            ).thenReturn(true);

            final Response response = target(SUBSCRIPTION).queryParam("include", "keys").request().get();
            assertEquals(HttpStatusCode.OK_200, response.getStatus());

            Subscription subscription = response.readEntity(Subscription.class);
            assertNotNull(subscription);
            assertNotNull(subscription.getKeys());
            assertFalse(subscription.getKeys().isEmpty());
        }

        @Test
        void shouldGetSubscriptionWithConsumerStatus() {
            when(
                permissionService.hasPermission(
                    GraviteeContext.getExecutionContext(),
                    RolePermission.API_SUBSCRIPTION,
                    API,
                    RolePermissionAction.READ
                )
            ).thenReturn(true);
            when(
                permissionService.hasPermission(
                    GraviteeContext.getExecutionContext(),
                    RolePermission.APPLICATION_SUBSCRIPTION,
                    APPLICATION,
                    RolePermissionAction.READ
                )
            ).thenReturn(true);

            SubscriptionConfigurationEntity subscriptionConfigurationEntity = new SubscriptionConfigurationEntity();
            subscriptionConfigurationEntity.setEntrypointId("entrypointId");
            subscriptionConfigurationEntity.setChannel("channel");
            subscriptionConfigurationEntity.setEntrypointConfiguration(
                "{\"auth\":{\"type\":\"none\"},\"callbackUrl\":\"https://webhook.example/1234\",\"ssl\":{\"keyStore\":{\"type\":\"\"},\"hostnameVerifier\":false,\"trustStore\":{\"type\":\"\"},\"trustAll\":true},\"retry\":{\"retryOption\":\"No Retry\"}}"
            );
            subscriptionEntity.setConfiguration(subscriptionConfigurationEntity);

            final Response response = target(SUBSCRIPTION).queryParam("include", "consumerConfiguration").request().get();
            assertEquals(HttpStatusCode.OK_200, response.getStatus());

            Subscription subscription = response.readEntity(Subscription.class);
            assertNotNull(subscription);
            assertNotNull(subscription.getConsumerConfiguration());
        }

        @Test
        void shouldNotGetSubscription() {
            final Response response = target(UNKNOWN_SUBSCRIPTION).request().get();
            assertEquals(HttpStatusCode.NOT_FOUND_404, response.getStatus());

            ErrorResponse errorResponse = response.readEntity(ErrorResponse.class);
            List<Error> errors = errorResponse.getErrors();
            assertNotNull(errors);
        }
    }

    @Nested
    class CloseSubscription {

        @Test
        void should_close_api_product_subscription() {
            givenApiProductSubscription(SubscriptionStatus.ACCEPTED);

            var response = target(SUBSCRIPTION).path("_close").request().post(null);

            assertEquals(HttpStatusCode.NO_CONTENT_204, response.getStatus());
            verify(closeSubscriptionUseCase).execute(any(CloseSubscriptionUseCase.Input.class));
        }

        @Test
        void should_withdraw_pending_api_product_subscription() {
            givenApiProductSubscription(SubscriptionStatus.PENDING);

            var response = target(SUBSCRIPTION).path("_close").request().post(null);

            assertEquals(HttpStatusCode.NO_CONTENT_204, response.getStatus());
            verify(closeSubscriptionUseCase).execute(any(CloseSubscriptionUseCase.Input.class));
        }

        @ParameterizedTest
        @EnumSource(value = SubscriptionStatus.class, names = { "CLOSED", "REJECTED" })
        void should_reject_closing_api_product_subscription_with_invalid_status(SubscriptionStatus status) {
            givenApiProductSubscription(status);

            var response = target(SUBSCRIPTION).path("_close").request().post(null);

            assertEquals(HttpStatusCode.BAD_REQUEST_400, response.getStatus());
            verifyNoInteractions(closeSubscriptionUseCase);
        }

        @Test
        void should_not_close_api_product_subscription_from_another_environment() {
            givenApiProductSubscription(SubscriptionStatus.ACCEPTED);
            subscriptionEntity.setEnvironmentId("other-environment");

            var response = target(SUBSCRIPTION).path("_close").request().post(null);

            assertEquals(HttpStatusCode.NOT_FOUND_404, response.getStatus());
            verifyNoInteractions(closeSubscriptionUseCase);
        }

        @Test
        void should_answer_a_refused_federated_close_without_the_provider_reason() {
            doThrow(new FederatedCloseRefusedException(SUBSCRIPTION, "Organization mismatch: reconnect the agent to org-internal"))
                .when(closeSubscriptionUseCase)
                .execute(any(CloseSubscriptionUseCase.Input.class));

            var response = target(SUBSCRIPTION).path("_close").request().post(null);

            assertEquals(HttpStatusCode.BAD_REQUEST_400, response.getStatus());
            String body = response.readEntity(String.class);
            assertTrue(body.contains(FederatedCloseRefusedException.MESSAGE));
            assertTrue(body.contains("errors.validation"));
            assertFalse(body.contains("Organization mismatch"));
            assertFalse(body.contains("org-internal"));
        }

        @Test
        void testPermissionsForClosingASubscription() {
            reset(permissionService);

            when(
                permissionService.hasPermission(
                    GraviteeContext.getExecutionContext(),
                    RolePermission.APPLICATION_SUBSCRIPTION,
                    APPLICATION,
                    RolePermissionAction.DELETE
                )
            ).thenReturn(false);
            assertEquals(HttpStatusCode.FORBIDDEN_403, target(SUBSCRIPTION).path("_close").request().post(null).getStatus());
        }
    }

    @Nested
    class CloseWarning {

        private void givenOnlyTheClosePermission(boolean granted) {
            reset(permissionService);
            when(
                permissionService.hasPermission(
                    GraviteeContext.getExecutionContext(),
                    RolePermission.APPLICATION_SUBSCRIPTION,
                    APPLICATION,
                    RolePermissionAction.DELETE
                )
            ).thenReturn(granted);
        }

        @Test
        void should_answer_the_message_vpns_named_by_the_warning() {
            givenOnlyTheClosePermission(true);
            when(deletionWarningDomainService.of(SUBSCRIPTION)).thenReturn(new DeletionWarning(List.of("vpn-a"), true));

            var response = target(SUBSCRIPTION).path("_close-warning").request().get();

            assertEquals(HttpStatusCode.OK_200, response.getStatus());
            var warning = response.readEntity(SubscriptionCloseWarning.class);
            assertEquals(List.of("vpn-a"), warning.getMessageVpns());
            assertTrue(warning.getMessage().contains("Message VPN vpn-a"));
        }

        @Test
        void should_answer_no_message_when_there_is_nothing_to_warn_about() {
            givenOnlyTheClosePermission(true);
            when(deletionWarningDomainService.of(SUBSCRIPTION)).thenReturn(DeletionWarning.NONE);

            var warning = target(SUBSCRIPTION).path("_close-warning").request().get().readEntity(SubscriptionCloseWarning.class);

            assertEquals(List.of(), warning.getMessageVpns());
            assertNull(warning.getMessage());
        }

        @ParameterizedTest
        @EnumSource(value = SubscriptionStatus.class, names = { "PENDING", "CLOSED" })
        void should_answer_no_warning_for_a_subscription_that_is_not_accepted_or_paused(SubscriptionStatus status) {
            givenOnlyTheClosePermission(true);
            subscriptionEntity.setStatus(status);
            when(deletionWarningDomainService.of(SUBSCRIPTION)).thenReturn(new DeletionWarning(List.of("vpn-a"), true));

            var response = target(SUBSCRIPTION).path("_close-warning").request().get();

            assertEquals(HttpStatusCode.OK_200, response.getStatus());
            var warning = response.readEntity(SubscriptionCloseWarning.class);
            assertEquals(List.of(), warning.getMessageVpns());
            assertNull(warning.getMessage());
        }

        @Test
        void should_refuse_the_warning_without_the_close_permission() {
            givenOnlyTheClosePermission(false);

            var response = target(SUBSCRIPTION).path("_close-warning").request().get();

            assertEquals(HttpStatusCode.FORBIDDEN_403, response.getStatus());
            verifyNoInteractions(deletionWarningDomainService);
        }

        @Test
        void should_not_answer_the_warning_of_a_subscription_from_another_environment() {
            givenApiProductSubscription(SubscriptionStatus.ACCEPTED);
            subscriptionEntity.setEnvironmentId("other-environment");

            var response = target(SUBSCRIPTION).path("_close-warning").request().get();

            assertEquals(HttpStatusCode.NOT_FOUND_404, response.getStatus());
            verifyNoInteractions(deletionWarningDomainService);
        }
    }

    @Nested
    class UpdateSubscription {

        @Test
        void shouldNotUpdateSubscriptionConfigurationCauseNotFound() {
            SubscriptionConfigurationInput subscriptionConfigurationInput = new SubscriptionConfigurationInput();
            Response response = target(UNKNOWN_SUBSCRIPTION).request().put(json(subscriptionConfigurationInput));

            assertEquals(404, response.getStatus());
            verify(subscriptionService).findById(UNKNOWN_SUBSCRIPTION);
            verifyNoMoreInteractions(subscriptionService);
        }

        @Test
        void shouldNotUpdateSubscriptionConfigurationCauseInsufficientPermissions() {
            when(permissionService.hasPermission(any(), any(), any(), any())).thenReturn(false);

            SubscriptionConfigurationInput subscriptionConfigurationInput = new SubscriptionConfigurationInput();
            Response response = target(SUBSCRIPTION).request().put(json(subscriptionConfigurationInput));

            assertEquals(403, response.getStatus());
            verify(subscriptionService).findById(SUBSCRIPTION);
            verifyNoMoreInteractions(subscriptionService);
        }

        @Test
        void should_not_update_api_product_subscription_from_another_environment() {
            givenApiProductSubscription(SubscriptionStatus.ACCEPTED);
            subscriptionEntity.setEnvironmentId("other-environment");

            Response response = target(SUBSCRIPTION).request().put(json(new UpdateSubscriptionInput()));

            assertEquals(HttpStatusCode.NOT_FOUND_404, response.getStatus());
            verify(subscriptionService).findById(SUBSCRIPTION);
            verifyNoMoreInteractions(subscriptionService);
        }

        @Test
        void shouldUpdateSubscriptionConfiguration() {
            UpdateSubscriptionInput updateSubscriptionInput = new UpdateSubscriptionInput();
            SubscriptionConfigurationInput subscriptionConfigurationInput = new SubscriptionConfigurationInput();
            subscriptionConfigurationInput.setEntrypointConfiguration("{\"url\":\"my-url\"}");
            updateSubscriptionInput.setConfiguration(subscriptionConfigurationInput);

            SubscriptionConfigurationEntity subscriptionConfigurationEntity = new SubscriptionConfigurationEntity();
            subscriptionConfigurationEntity.setEntrypointConfiguration("{\"url\":\"my-url\"}");
            subscriptionEntity.setConfiguration(subscriptionConfigurationEntity);
            when(
                subscriptionService.update(eq(GraviteeContext.getExecutionContext()), any(UpdateSubscriptionConfigurationEntity.class))
            ).thenReturn(subscriptionEntity);

            Response response = target(SUBSCRIPTION).request().put(json(updateSubscriptionInput));

            assertEquals(200, response.getStatus());

            Subscription subscriptionResponse = response.readEntity(Subscription.class);
            assertEquals(Map.of("url", "my-url"), subscriptionResponse.getConsumerConfiguration().getEntrypointConfiguration());

            ArgumentCaptor<UpdateSubscriptionConfigurationEntity> subscriptionCaptor = ArgumentCaptor.forClass(
                UpdateSubscriptionConfigurationEntity.class
            );
            verify(subscriptionService).update(eq(GraviteeContext.getExecutionContext()), subscriptionCaptor.capture());
            assertEquals(SUBSCRIPTION, subscriptionCaptor.getValue().getSubscriptionId());
            assertTrue(Boolean.TRUE.equals(subscriptionCaptor.getValue().getSubscriptionFormMetadataValidationRequired()));
            assertFalse(subscriptionCaptor.getValue().isUpdateMetadata());
        }

        @Test
        void should_not_return_the_internal_metadata_of_the_updated_subscription() {
            givenInternalMetadata();
            when(
                subscriptionService.update(eq(GraviteeContext.getExecutionContext()), any(UpdateSubscriptionConfigurationEntity.class))
            ).thenReturn(subscriptionEntity);

            Response response = target(SUBSCRIPTION).request().put(json(new UpdateSubscriptionInput()));

            assertEquals(HttpStatusCode.OK_200, response.getStatus());
            assertNoInternalMetadata(response);
        }
    }

    @Nested
    class ChangeSubscriptionConsumerStatus {

        @Test
        void should_pause_api_product_subscription_by_consumer() {
            givenApiProductSubscription(SubscriptionStatus.ACCEPTED);
            subscriptionEntity.setConsumerStatus(SubscriptionConsumerStatus.STARTED);

            var response = target(SUBSCRIPTION).path("_changeConsumerStatus").queryParam("status", "STOPPED").request().post(null);

            assertEquals(HttpStatusCode.OK_200, response.getStatus());
            verify(subscriptionService).pauseConsumer(GraviteeContext.getExecutionContext(), SUBSCRIPTION);
        }

        @Test
        void should_resume_api_product_subscription_by_consumer() {
            givenApiProductSubscription(SubscriptionStatus.ACCEPTED);
            subscriptionEntity.setConsumerStatus(SubscriptionConsumerStatus.STOPPED);

            var response = target(SUBSCRIPTION).path("_changeConsumerStatus").queryParam("status", "STARTED").request().post(null);

            assertEquals(HttpStatusCode.OK_200, response.getStatus());
            verify(subscriptionService).resumeConsumer(GraviteeContext.getExecutionContext(), SUBSCRIPTION);
        }

        @ParameterizedTest
        @EnumSource(value = SubscriptionStatus.class, names = { "PENDING", "PAUSED", "CLOSED", "REJECTED" })
        void should_reject_consumer_status_change_for_api_product_subscription_with_invalid_status(SubscriptionStatus status) {
            givenApiProductSubscription(status);

            var response = target(SUBSCRIPTION).path("_changeConsumerStatus").queryParam("status", "STOPPED").request().post(null);

            assertEquals(HttpStatusCode.BAD_REQUEST_400, response.getStatus());
            verify(subscriptionService, times(0)).pauseConsumer(any(), any());
            verify(subscriptionService, times(0)).resumeConsumer(any(), any());
        }

        @Test
        void should_not_change_consumer_status_for_api_product_subscription_from_another_environment() {
            givenApiProductSubscription(SubscriptionStatus.ACCEPTED);
            subscriptionEntity.setEnvironmentId("other-environment");

            var response = target(SUBSCRIPTION).path("_changeConsumerStatus").queryParam("status", "STOPPED").request().post(null);

            assertEquals(HttpStatusCode.NOT_FOUND_404, response.getStatus());
            verify(subscriptionService, times(0)).pauseConsumer(any(), any());
            verify(subscriptionService, times(0)).resumeConsumer(any(), any());
        }

        @Test
        void shouldPauseSubscriptionByConsumer() {
            Response response = target(SUBSCRIPTION).path("_changeConsumerStatus").queryParam("status", "STOPPED").request().post(null);

            assertEquals(200, response.getStatus());
            verify(subscriptionService, times(1)).pauseConsumer(GraviteeContext.getExecutionContext(), subscriptionEntity.getId());
        }

        @Test
        void shouldResumeSubscriptionByConsumer() {
            Response response = target(SUBSCRIPTION).path("_changeConsumerStatus").queryParam("status", "STARTED").request().post(null);

            assertEquals(200, response.getStatus());
            verify(subscriptionService, times(1)).resumeConsumer(GraviteeContext.getExecutionContext(), subscriptionEntity.getId());
        }

        @Test
        void shouldHaveBadRequestIfTryingAWrongConsumerStatus() {
            Response response = target(SUBSCRIPTION).path("_changeConsumerStatus").queryParam("status", "INVALID").request().post(null);

            assertEquals(400, response.getStatus());
            verify(subscriptionService, times(0)).pauseConsumer(GraviteeContext.getExecutionContext(), subscriptionEntity.getId());
            verify(subscriptionService, times(0)).resumeConsumer(GraviteeContext.getExecutionContext(), subscriptionEntity.getId());
        }

        @Test
        void shouldBeForbiddenWhenUpdatingConsumerStatus() {
            reset(permissionService);

            when(
                permissionService.hasPermission(
                    GraviteeContext.getExecutionContext(),
                    RolePermission.APPLICATION_SUBSCRIPTION,
                    APPLICATION,
                    RolePermissionAction.UPDATE
                )
            ).thenReturn(false);
            Response response = target(SUBSCRIPTION).path("_changeConsumerStatus").queryParam("status", "STOPPED").request().post(null);

            assertEquals(HttpStatusCode.FORBIDDEN_403, response.getStatus());
        }

        @ParameterizedTest
        @EnumSource(value = SubscriptionConsumerStatus.class, names = { "STARTED", "STOPPED" })
        void should_not_return_the_internal_metadata_of_the_subscription_whose_consumer_status_changed(SubscriptionConsumerStatus status) {
            givenInternalMetadata();
            when(subscriptionService.pauseConsumer(GraviteeContext.getExecutionContext(), SUBSCRIPTION)).thenReturn(subscriptionEntity);
            when(subscriptionService.resumeConsumer(GraviteeContext.getExecutionContext(), SUBSCRIPTION)).thenReturn(subscriptionEntity);

            Response response = target(SUBSCRIPTION).path("_changeConsumerStatus").queryParam("status", status.name()).request().post(null);

            assertEquals(HttpStatusCode.OK_200, response.getStatus());
            assertNoInternalMetadata(response);
        }
    }

    @Nested
    class ResumeFailedSubscription {

        @Test
        void shouldReturn403IfIncorrectPermission() {
            reset(permissionService);

            when(
                permissionService.hasPermission(
                    GraviteeContext.getExecutionContext(),
                    RolePermission.APPLICATION_SUBSCRIPTION,
                    APPLICATION,
                    RolePermissionAction.UPDATE
                )
            ).thenReturn(false);
            assertEquals(HttpStatusCode.FORBIDDEN_403, target(SUBSCRIPTION).path("_resumeFailure").request().post(null).getStatus());
        }

        @ParameterizedTest
        @EnumSource(value = SubscriptionConsumerStatus.class, names = { "STARTED", "STOPPED" })
        void shouldReturnBadRequestIfTryingAWrongConsumerStatus(SubscriptionConsumerStatus status) {
            subscriptionEntity.setConsumerStatus(status);
            Response response = target(SUBSCRIPTION).path("_resumeFailure").request().post(null);

            assertEquals(400, response.getStatus());
        }

        @Test
        void shouldResumeFailedSubscription() {
            subscriptionEntity.setConsumerStatus(SubscriptionConsumerStatus.FAILURE);
            Response response = target(SUBSCRIPTION).path("_resumeFailure").request().post(null);

            verify(subscriptionService, times(1)).resumeFailed(GraviteeContext.getExecutionContext(), subscriptionEntity.getId());
            assertEquals(200, response.getStatus());
        }

        @Test
        void should_not_return_the_internal_metadata_of_the_resumed_subscription() {
            givenInternalMetadata();
            subscriptionEntity.setConsumerStatus(SubscriptionConsumerStatus.FAILURE);
            when(subscriptionService.resumeFailed(GraviteeContext.getExecutionContext(), SUBSCRIPTION)).thenReturn(subscriptionEntity);

            Response response = target(SUBSCRIPTION).path("_resumeFailure").request().post(null);

            assertEquals(HttpStatusCode.OK_200, response.getStatus());
            assertNoInternalMetadata(response);
        }

        @Test
        void should_not_resume_failed_api_product_subscription_from_another_environment() {
            givenApiProductSubscription(SubscriptionStatus.ACCEPTED);
            subscriptionEntity.setConsumerStatus(SubscriptionConsumerStatus.FAILURE);
            subscriptionEntity.setEnvironmentId("other-environment");

            Response response = target(SUBSCRIPTION).path("_resumeFailure").request().post(null);

            assertEquals(HttpStatusCode.NOT_FOUND_404, response.getStatus());
            verify(subscriptionService, times(0)).resumeFailed(any(), any());
        }

        @Test
        public void shouldUpdateSubscriptionConfiguration() {
            UpdateSubscriptionInput updateSubscriptionInput = new UpdateSubscriptionInput();
            SubscriptionConfigurationInput subscriptionConfigurationInput = new SubscriptionConfigurationInput();
            subscriptionConfigurationInput.setEntrypointConfiguration("{\"url\":\"my-url\"}");
            updateSubscriptionInput.setConfiguration(subscriptionConfigurationInput);

            SubscriptionConfigurationEntity subscriptionConfigurationEntity = new SubscriptionConfigurationEntity();
            subscriptionConfigurationEntity.setEntrypointConfiguration("{\"url\":\"my-url\"}");
            subscriptionEntity.setConfiguration(subscriptionConfigurationEntity);
            when(
                subscriptionService.update(eq(GraviteeContext.getExecutionContext()), any(UpdateSubscriptionConfigurationEntity.class))
            ).thenReturn(subscriptionEntity);

            Response response = target(SUBSCRIPTION).request().put(json(updateSubscriptionInput));

            assertEquals(200, response.getStatus());

            Subscription subscriptionResponse = response.readEntity(Subscription.class);
            assertEquals(Map.of("url", "my-url"), subscriptionResponse.getConsumerConfiguration().getEntrypointConfiguration());

            ArgumentCaptor<UpdateSubscriptionConfigurationEntity> subscriptionCaptor = ArgumentCaptor.forClass(
                UpdateSubscriptionConfigurationEntity.class
            );
            verify(subscriptionService).update(eq(GraviteeContext.getExecutionContext()), subscriptionCaptor.capture());
            assertEquals(SUBSCRIPTION, subscriptionCaptor.getValue().getSubscriptionId());
        }

        @Test
        public void shouldPauseSubscriptionByConsumer() {
            Response response = target(SUBSCRIPTION).path("_changeConsumerStatus").queryParam("status", "STOPPED").request().post(null);

            assertEquals(200, response.getStatus());
            verify(subscriptionService, times(1)).pauseConsumer(eq(GraviteeContext.getExecutionContext()), eq(subscriptionEntity.getId()));
        }

        @Test
        public void shouldResumeSubscriptionByConsumer() {
            Response response = target(SUBSCRIPTION).path("_changeConsumerStatus").queryParam("status", "STARTED").request().post(null);

            assertEquals(200, response.getStatus());
            verify(subscriptionService, times(1)).resumeConsumer(eq(GraviteeContext.getExecutionContext()), eq(subscriptionEntity.getId()));
        }

        @Test
        public void shouldHaveBadRequestIfTryingAWrongConsumerStatus() {
            Response response = target(SUBSCRIPTION).path("_changeConsumerStatus").queryParam("status", "INVALID").request().post(null);

            assertEquals(400, response.getStatus());
            verify(subscriptionService, times(0)).pauseConsumer(eq(GraviteeContext.getExecutionContext()), eq(subscriptionEntity.getId()));
            verify(subscriptionService, times(0)).resumeConsumer(eq(GraviteeContext.getExecutionContext()), eq(subscriptionEntity.getId()));
        }

        @Test
        public void shouldBeForbiddenWhenUpdatingConsumerStatus() {
            reset(permissionService);

            doReturn(false)
                .when(permissionService)
                .hasPermission(
                    eq(GraviteeContext.getExecutionContext()),
                    eq(RolePermission.APPLICATION_SUBSCRIPTION),
                    eq(APPLICATION),
                    eq(RolePermissionAction.UPDATE)
                );
            Response response = target(SUBSCRIPTION).path("_changeConsumerStatus").queryParam("status", "STOPPED").request().post(null);

            assertEquals(HttpStatusCode.FORBIDDEN_403, response.getStatus());
        }

        @Test
        public void shouldReturnEmptyWhenNoAppsFound() {
            when(applicationService.findByUser(any(), any())).thenReturn(Collections.emptySet());

            final Response response = target().queryParam("apiId", API).request().get();

            assertEquals(HttpStatusCode.OK_200, response.getStatus());
        }

        @Test
        public void shouldThrowForbiddenWhenNoPermission() {
            doReturn(false).when(permissionService).hasPermission(any(), any(), any(), any());

            final Response response = target().queryParam("apiId", API).queryParam("applicationId", APPLICATION).request().get();

            assertEquals(HttpStatusCode.FORBIDDEN_403, response.getStatus());
        }

        @Test
        public void shouldReturnEmptyWhenNoSubscriptions() {
            doReturn(true).when(permissionService).hasPermission(any(), any(), any(), any());
            mockSubscriptionSearch(Collections.emptyList());

            final Response response = target().queryParam("apiId", API).queryParam("applicationId", APPLICATION).request().get();

            assertEquals(HttpStatusCode.OK_200, response.getStatus());
        }

        @Test
        public void shouldReturnMappedSubscriptions() {
            doReturn(true).when(permissionService).hasPermission(any(), any(), any(), any());

            SubscriptionEntity subscription = new SubscriptionEntity();
            subscription.setId("sub-id");
            subscription.setStatus(SubscriptionStatus.ACCEPTED);
            mockSubscriptionSearch(Collections.singletonList(subscription));
            doReturn(new Metadata()).when(subscriptionService).getMetadata(any(), any());

            final Response response = target().queryParam("apiId", API).queryParam("applicationId", APPLICATION).request().get();

            assertEquals(HttpStatusCode.OK_200, response.getStatus());
        }

        @Test
        public void shouldReturnAllSubscriptionsWhenPaginationIsDisabled() {
            doReturn(true).when(permissionService).hasPermission(any(), any(), any(), any());
            SubscriptionEntity subscription = new SubscriptionEntity();
            subscription.setId("sub-id");
            subscription.setStatus(SubscriptionStatus.ACCEPTED);
            mockSubscriptionSearch(Collections.singletonList(subscription));
            doReturn(new Metadata()).when(subscriptionService).getMetadata(any(), any());

            final Response response = target()
                .queryParam("apiId", API)
                .queryParam("applicationId", APPLICATION)
                .queryParam("size", -1)
                .request()
                .get();

            assertEquals(HttpStatusCode.OK_200, response.getStatus());
        }

        @Getter
        @AllArgsConstructor
        private class SubscriptionConfiguration {

            private String url;
        }
    }

    private void givenInternalMetadata() {
        subscriptionEntity.setMetadata(
            Map.of(
                FederatedSubscriptionMetadata.HELD_REASON,
                "vpn-internal unreachable",
                FederatedSubscriptionMetadata.SUBSCRIBE_COMMAND_ORGANIZATION_ID,
                "org-internal"
            )
        );
    }

    private static void assertNoInternalMetadata(Response response) {
        String body = response.readEntity(String.class);
        assertTrue(body.contains(SUBSCRIPTION));
        assertFalse(body.contains("vpn-internal"));
        assertFalse(body.contains("org-internal"));
        assertFalse(body.contains(FederatedSubscriptionMetadata.HELD_REASON));
        assertFalse(body.contains(FederatedSubscriptionMetadata.SUBSCRIBE_COMMAND_ORGANIZATION_ID));
    }

    private void givenApiProductSubscription(SubscriptionStatus status) {
        subscriptionEntity.setApi(null);
        subscriptionEntity.setReferenceId(API_PRODUCT);
        subscriptionEntity.setReferenceType("API_PRODUCT");
        subscriptionEntity.setStatus(status);
    }
}
