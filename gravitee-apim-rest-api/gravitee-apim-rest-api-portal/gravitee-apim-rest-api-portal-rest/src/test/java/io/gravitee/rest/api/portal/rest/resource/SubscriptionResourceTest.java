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

import com.fasterxml.jackson.databind.JsonNode;
import io.gravitee.apim.core.application_certificate.domain_service.FederatedMtlsCertificateRulesDomainService;
import io.gravitee.apim.core.application_certificate.model.FederatedMtlsCertificateFlag;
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
import io.gravitee.rest.api.portal.rest.model.SubscriptionConfigurationInput;
import io.gravitee.rest.api.portal.rest.model.UpdateSubscriptionInput;
import io.gravitee.rest.api.service.common.GraviteeContext;
import io.gravitee.rest.api.service.exceptions.SubscriptionNotFoundException;
import jakarta.ws.rs.core.Response;
import java.util.Collections;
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

    private SubscriptionEntity subscriptionEntity;

    @BeforeEach
    void init() {
        resetAllMocks();
        reset(getPortalApiProductSubscriptionDetailsUseCase, closeSubscriptionUseCase, federatedMtlsCertificateRulesDomainService);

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

            SubscriptionEntity subscriptionEntityResponse = response.readEntity(SubscriptionEntity.class);
            assertEquals("{\"url\":\"my-url\"}", subscriptionEntityResponse.getConfiguration().getEntrypointConfiguration());

            ArgumentCaptor<UpdateSubscriptionConfigurationEntity> subscriptionCaptor = ArgumentCaptor.forClass(
                UpdateSubscriptionConfigurationEntity.class
            );
            verify(subscriptionService).update(eq(GraviteeContext.getExecutionContext()), subscriptionCaptor.capture());
            assertEquals(SUBSCRIPTION, subscriptionCaptor.getValue().getSubscriptionId());
            assertTrue(Boolean.TRUE.equals(subscriptionCaptor.getValue().getSubscriptionFormMetadataValidationRequired()));
            assertFalse(subscriptionCaptor.getValue().isUpdateMetadata());
        }

        @Test
        void should_not_return_why_an_approval_is_held() {
            subscriptionEntity.setMetadata(Map.of("heldReason", "broker b1 not confirmed", "heldBy", "approver", "custom", "kept"));
            when(
                subscriptionService.update(eq(GraviteeContext.getExecutionContext()), any(UpdateSubscriptionConfigurationEntity.class))
            ).thenReturn(subscriptionEntity);

            Response response = target(SUBSCRIPTION).request().put(json(new UpdateSubscriptionInput()));

            assertEquals(200, response.getStatus());
            JsonNode metadata = response.readEntity(JsonNode.class).get("metadata");
            assertEquals("kept", metadata.get("custom").asText());
            assertFalse(metadata.has("heldReason"));
            assertFalse(metadata.has("heldBy"));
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
        void should_not_return_why_an_approval_is_held_on_pause() {
            subscriptionEntity.setMetadata(Map.of("heldReason", "broker b1 not confirmed", "heldBy", "approver", "custom", "kept"));
            when(subscriptionService.pauseConsumer(GraviteeContext.getExecutionContext(), SUBSCRIPTION)).thenReturn(subscriptionEntity);

            Response response = target(SUBSCRIPTION).path("_changeConsumerStatus").queryParam("status", "STOPPED").request().post(null);

            assertEquals(200, response.getStatus());
            JsonNode metadata = response.readEntity(JsonNode.class).get("metadata");
            assertEquals("kept", metadata.get("custom").asText());
            assertFalse(metadata.has("heldReason"));
            assertFalse(metadata.has("heldBy"));
        }

        @Test
        void should_not_return_why_an_approval_is_held_on_resume() {
            subscriptionEntity.setMetadata(Map.of("heldReason", "broker b1 not confirmed", "heldBy", "approver", "custom", "kept"));
            when(subscriptionService.resumeConsumer(GraviteeContext.getExecutionContext(), SUBSCRIPTION)).thenReturn(subscriptionEntity);

            Response response = target(SUBSCRIPTION).path("_changeConsumerStatus").queryParam("status", "STARTED").request().post(null);

            assertEquals(200, response.getStatus());
            JsonNode metadata = response.readEntity(JsonNode.class).get("metadata");
            assertEquals("kept", metadata.get("custom").asText());
            assertFalse(metadata.has("heldReason"));
            assertFalse(metadata.has("heldBy"));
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
        void should_not_return_why_an_approval_is_held_on_failure_resume() {
            subscriptionEntity.setConsumerStatus(SubscriptionConsumerStatus.FAILURE);
            subscriptionEntity.setMetadata(Map.of("heldReason", "broker b1 not confirmed", "heldBy", "approver", "custom", "kept"));
            when(subscriptionService.resumeFailed(GraviteeContext.getExecutionContext(), SUBSCRIPTION)).thenReturn(subscriptionEntity);

            Response response = target(SUBSCRIPTION).path("_resumeFailure").request().post(null);

            assertEquals(200, response.getStatus());
            JsonNode metadata = response.readEntity(JsonNode.class).get("metadata");
            assertEquals("kept", metadata.get("custom").asText());
            assertFalse(metadata.has("heldReason"));
            assertFalse(metadata.has("heldBy"));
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

            SubscriptionEntity subscriptionEntity = new SubscriptionEntity();
            SubscriptionConfigurationEntity subscriptionConfigurationEntity = new SubscriptionConfigurationEntity();
            subscriptionConfigurationEntity.setEntrypointConfiguration("{\"url\":\"my-url\"}");
            subscriptionEntity.setConfiguration(subscriptionConfigurationEntity);
            when(
                subscriptionService.update(eq(GraviteeContext.getExecutionContext()), any(UpdateSubscriptionConfigurationEntity.class))
            ).thenReturn(subscriptionEntity);

            Response response = target(SUBSCRIPTION).request().put(json(updateSubscriptionInput));

            assertEquals(200, response.getStatus());

            SubscriptionEntity subscriptionEntityResponse = response.readEntity(SubscriptionEntity.class);
            assertEquals("{\"url\":\"my-url\"}", subscriptionEntityResponse.getConfiguration().getEntrypointConfiguration());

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

    private void givenApiProductSubscription(SubscriptionStatus status) {
        subscriptionEntity.setApi(null);
        subscriptionEntity.setReferenceId(API_PRODUCT);
        subscriptionEntity.setReferenceType("API_PRODUCT");
        subscriptionEntity.setStatus(status);
    }
}
