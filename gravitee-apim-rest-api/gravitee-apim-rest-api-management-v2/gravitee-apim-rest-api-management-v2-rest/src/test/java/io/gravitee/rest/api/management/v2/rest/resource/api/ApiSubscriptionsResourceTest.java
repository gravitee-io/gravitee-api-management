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

import static assertions.MAPIAssertions.assertThat;
import static io.gravitee.common.http.HttpStatusCode.ACCEPTED_202;
import static io.gravitee.common.http.HttpStatusCode.BAD_REQUEST_400;
import static io.gravitee.common.http.HttpStatusCode.CREATED_201;
import static io.gravitee.common.http.HttpStatusCode.FORBIDDEN_403;
import static io.gravitee.common.http.HttpStatusCode.NOT_FOUND_404;
import static io.gravitee.common.http.HttpStatusCode.OK_200;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import fixtures.SubscriptionFixtures;
import inmemory.SubscriptionCrudServiceInMemory;
import io.gravitee.apim.core.subscription.exception.FederatedMtlsApprovalHeldException;
import io.gravitee.apim.core.subscription.model.SubscriptionReferenceType;
import io.gravitee.apim.core.subscription.use_case.AcceptSubscriptionUseCase;
import io.gravitee.apim.core.subscription.use_case.RejectSubscriptionUseCase;
import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.repository.management.model.Api;
import io.gravitee.rest.api.management.v2.rest.model.AcceptedSubscription;
import io.gravitee.rest.api.management.v2.rest.model.ApiKeyMode;
import io.gravitee.rest.api.management.v2.rest.model.BaseApplication;
import io.gravitee.rest.api.management.v2.rest.model.BasePlan;
import io.gravitee.rest.api.management.v2.rest.model.CreateSubscription;
import io.gravitee.rest.api.management.v2.rest.model.Subscription;
import io.gravitee.rest.api.management.v2.rest.resource.AbstractResourceTest;
import io.gravitee.rest.api.model.EnvironmentEntity;
import io.gravitee.rest.api.model.NewSubscriptionEntity;
import io.gravitee.rest.api.model.PlanEntity;
import io.gravitee.rest.api.model.SubscriptionEntity;
import io.gravitee.rest.api.model.SubscriptionStatus;
import io.gravitee.rest.api.model.parameters.Key;
import io.gravitee.rest.api.model.parameters.ParameterReferenceType;
import io.gravitee.rest.api.model.permissions.RolePermission;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import io.gravitee.rest.api.model.v4.plan.GenericPlanEntity;
import io.gravitee.rest.api.service.ApiKeyService;
import io.gravitee.rest.api.service.ApplicationService;
import io.gravitee.rest.api.service.SubscriptionService;
import io.gravitee.rest.api.service.common.GraviteeContext;
import io.gravitee.rest.api.service.exceptions.InvalidDataException;
import io.gravitee.rest.api.service.v4.PlanSearchService;
import jakarta.ws.rs.client.Entity;
import jakarta.ws.rs.client.WebTarget;
import jakarta.ws.rs.core.Response;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;

public class ApiSubscriptionsResourceTest extends AbstractResourceTest {

    private static final String ENVIRONMENT = "fake-env";
    private static final String API = "my-api";
    private static final String PLAN = "my-plan";
    private static final String APPLICATION = "my-application";
    private static final String SUBSCRIPTION = "my-subscription";

    @Autowired
    protected SubscriptionService subscriptionService;

    @Autowired
    protected PlanSearchService planSearchService;

    @Autowired
    protected ApplicationService applicationService;

    @Autowired
    protected ApiKeyService apiKeyService;

    @Autowired
    AcceptSubscriptionUseCase acceptSubscriptionUseCase;

    @Autowired
    SubscriptionCrudServiceInMemory subscriptionCrudServiceInMemory;

    @Autowired
    RejectSubscriptionUseCase rejectSubscriptionUseCase;

    WebTarget target;

    @BeforeEach
    public void init() throws TechnicalException {
        target = rootTarget();

        when(apiRepository.findById(API)).thenReturn(Optional.of(Api.builder().id(API).environmentId(ENVIRONMENT).build()));

        EnvironmentEntity environmentEntity = EnvironmentEntity.builder().id(ENVIRONMENT).organizationId(ORGANIZATION).build();
        when(environmentService.findById(ENVIRONMENT)).thenReturn(environmentEntity);
        when(environmentService.findByOrgAndIdOrHrid(ORGANIZATION, ENVIRONMENT)).thenReturn(environmentEntity);

        GraviteeContext.setCurrentEnvironment(ENVIRONMENT);
        GraviteeContext.setCurrentOrganization(ORGANIZATION);
    }

    @Override
    @AfterEach
    public void tearDown() {
        Mockito.reset(
            subscriptionService,
            applicationService,
            planSearchService,
            parameterService,
            apiKeyService,
            acceptSubscriptionUseCase
        );
        GraviteeContext.cleanContext();
        subscriptionCrudServiceInMemory.reset();

        super.tearDown();
    }

    @Override
    protected String contextPath() {
        return "/environments/" + ENVIRONMENT + "/apis/" + API + "/subscriptions";
    }

    @Nested
    class Create {

        @BeforeEach
        void setUp() {
            when(planSearchService.findById(GraviteeContext.getExecutionContext(), PLAN)).thenReturn(
                PlanEntity.builder().id(PLAN).referenceId(API).referenceType(GenericPlanEntity.ReferenceType.API).build()
            );
        }

        @Test
        public void should_return_404_when_plan_belongs_to_another_api() {
            when(planSearchService.findById(GraviteeContext.getExecutionContext(), PLAN)).thenReturn(
                PlanEntity.builder().id(PLAN).referenceId("another-api").referenceType(GenericPlanEntity.ReferenceType.API).build()
            );

            final Response response = target
                .request()
                .post(Entity.json(SubscriptionFixtures.aCreateSubscription().applicationId(APPLICATION).planId(PLAN).customApiKey(null)));

            assertThat(response).hasStatus(NOT_FOUND_404);
            verify(subscriptionService, never()).create(any(), any(), any());
        }

        @Test
        public void should_return_403_when_user_cannot_subscribe_the_application() {
            shouldReturn403(RolePermission.APPLICATION_SUBSCRIPTION, APPLICATION, RolePermissionAction.CREATE, () ->
                target
                    .request()
                    .post(
                        Entity.json(SubscriptionFixtures.aCreateSubscription().applicationId(APPLICATION).planId(PLAN).customApiKey(null))
                    )
            );
            verify(subscriptionService, never()).create(any(), any(), any());
        }

        @Test
        public void should_create_subscription() {
            final CreateSubscription createSubscription = SubscriptionFixtures.aCreateSubscription()
                .applicationId(APPLICATION)
                .planId(PLAN)
                .customApiKey(null);

            when(subscriptionService.create(eq(GraviteeContext.getExecutionContext()), any(NewSubscriptionEntity.class), any())).thenReturn(
                SubscriptionFixtures.aSubscriptionEntity().toBuilder().id(SUBSCRIPTION).application(APPLICATION).plan(PLAN).build()
            );

            final Response response = target.request().post(Entity.json(createSubscription));
            assertThat(response)
                .hasStatus(CREATED_201)
                .asEntity(Subscription.class)
                .satisfies(subscription ->
                    SoftAssertions.assertSoftly(soft -> {
                        soft.assertThat(subscription.getId()).isEqualTo(SUBSCRIPTION);
                        soft.assertThat(subscription.getPlan()).extracting(BasePlan::getId).isEqualTo(PLAN);
                        soft.assertThat(subscription.getApplication()).extracting(BaseApplication::getId).isEqualTo(APPLICATION);
                    })
                );

            verify(subscriptionService).create(
                eq(GraviteeContext.getExecutionContext()),
                argThat(newSubscriptionEntity -> {
                    assertThat(newSubscriptionEntity.getPlan()).isEqualTo(PLAN);
                    assertThat(newSubscriptionEntity.getApplication()).isEqualTo(APPLICATION);
                    return true;
                }),
                isNull()
            );
        }

        @Test
        public void should_return_403_if_incorrect_permissions() {
            when(
                permissionService.hasPermission(
                    eq(GraviteeContext.getExecutionContext()),
                    eq(RolePermission.API_SUBSCRIPTION),
                    eq(API),
                    eq(RolePermissionAction.CREATE)
                )
            ).thenReturn(false);

            final Response response = target.request().post(Entity.json(SubscriptionFixtures.aCreateSubscription()));

            assertThat(response)
                .hasStatus(FORBIDDEN_403)
                .asError()
                .hasHttpStatus(FORBIDDEN_403)
                .hasMessage("You do not have sufficient rights to access this resource");
        }

        @Test
        public void should_return_400_if_custom_api_key_not_enabled() {
            final CreateSubscription createSubscription = SubscriptionFixtures.aCreateSubscription()
                .applicationId(APPLICATION)
                .planId(PLAN)
                .customApiKey("custom");

            when(
                parameterService.findAsBoolean(
                    GraviteeContext.getExecutionContext(),
                    Key.PLAN_SECURITY_APIKEY_CUSTOM_ALLOWED,
                    ParameterReferenceType.ENVIRONMENT
                )
            ).thenReturn(false);

            final Response response = target.request().post(Entity.json(createSubscription));

            assertThat(response)
                .hasStatus(BAD_REQUEST_400)
                .asError()
                .hasHttpStatus(BAD_REQUEST_400)
                .hasMessage("You are not allowed to provide a custom API Key");
        }

        @Test
        public void should_return_400_when_a_webhook_retry_condition_is_not_valid_el() {
            final CreateSubscription createSubscription = SubscriptionFixtures.aCreateSubscription()
                .applicationId(APPLICATION)
                .planId(PLAN)
                .customApiKey(null);
            when(subscriptionService.create(eq(GraviteeContext.getExecutionContext()), any(NewSubscriptionEntity.class), any())).thenThrow(
                new InvalidDataException("retry.validityCondition is not a valid EL expression")
            );

            final Response response = target.request().post(Entity.json(createSubscription));

            assertThat(response)
                .hasStatus(BAD_REQUEST_400)
                .asError()
                .hasHttpStatus(BAD_REQUEST_400)
                .hasMessage("retry.validityCondition is not a valid EL expression");
        }

        @Test
        public void should_create_subscription_with_custom_api_key() {
            final CreateSubscription createSubscription = SubscriptionFixtures.aCreateSubscription()
                .applicationId(APPLICATION)
                .planId(PLAN)
                .customApiKey("custom");

            when(
                parameterService.findAsBoolean(
                    GraviteeContext.getExecutionContext(),
                    Key.PLAN_SECURITY_APIKEY_CUSTOM_ALLOWED,
                    ParameterReferenceType.ENVIRONMENT
                )
            ).thenReturn(true);
            when(subscriptionService.create(eq(GraviteeContext.getExecutionContext()), any(NewSubscriptionEntity.class), any())).thenReturn(
                SubscriptionFixtures.aSubscriptionEntity()
                    .toBuilder()
                    .id(SUBSCRIPTION)
                    .application(APPLICATION)
                    .plan(PLAN)
                    .status(SubscriptionStatus.ACCEPTED)
                    .build()
            );

            final Response response = target.request().post(Entity.json(createSubscription));

            assertThat(response).hasStatus(CREATED_201);

            verify(subscriptionService).create(eq(GraviteeContext.getExecutionContext()), any(), eq("custom"));
        }

        @Test
        public void should_create_subscription_with_custom_api_key_and_auto_process_it_if_pending() {
            final CreateSubscription createSubscription = SubscriptionFixtures.aCreateSubscription()
                .applicationId(APPLICATION)
                .planId(PLAN)
                .customApiKey(null);

            doReturn(
                SubscriptionFixtures.aSubscriptionEntity()
                    .toBuilder()
                    .id(SUBSCRIPTION)
                    .application(APPLICATION)
                    .plan(PLAN)
                    .status(SubscriptionStatus.PENDING)
                    .build()
            )
                .when(subscriptionService)
                .create(eq(GraviteeContext.getExecutionContext()), any(NewSubscriptionEntity.class), any());
            doReturn(
                new AcceptSubscriptionUseCase.Output(
                    fixtures.core.model.SubscriptionFixtures.aSubscription()
                        .toBuilder()
                        .id(SUBSCRIPTION)
                        .planId(PLAN)
                        .applicationId(APPLICATION)
                        .status(io.gravitee.apim.core.subscription.model.SubscriptionEntity.Status.ACCEPTED)
                        .build()
                )
            )
                .when(acceptSubscriptionUseCase)
                .execute(any());

            final Response response = target.request().post(Entity.json(createSubscription));
            assertThat(response)
                .hasStatus(CREATED_201)
                .asEntity(Subscription.class)
                .satisfies(subscription ->
                    SoftAssertions.assertSoftly(soft -> {
                        soft.assertThat(subscription.getId()).isEqualTo(SUBSCRIPTION);
                        soft.assertThat(subscription.getPlan()).extracting(BasePlan::getId).isEqualTo(PLAN);
                        soft.assertThat(subscription.getApplication()).extracting(BaseApplication::getId).isEqualTo(APPLICATION);
                    })
                );
        }

        @Test
        public void should_not_return_the_integration_error_when_creating_and_auto_processing() {
            when(subscriptionService.create(eq(GraviteeContext.getExecutionContext()), any(NewSubscriptionEntity.class), any())).thenReturn(
                SubscriptionFixtures.aSubscriptionEntity()
                    .toBuilder()
                    .id(SUBSCRIPTION)
                    .application(APPLICATION)
                    .plan(PLAN)
                    .status(SubscriptionStatus.PENDING)
                    .build()
            );
            doReturn(
                new AcceptSubscriptionUseCase.Output(
                    fixtures.core.model.SubscriptionFixtures.aSubscription()
                        .toBuilder()
                        .id(SUBSCRIPTION)
                        .planId(PLAN)
                        .applicationId(APPLICATION)
                        .status(io.gravitee.apim.core.subscription.model.SubscriptionEntity.Status.REJECTED)
                        .build(),
                    "agent error"
                )
            )
                .when(acceptSubscriptionUseCase)
                .execute(any());

            final Response response = target
                .request()
                .post(Entity.json(SubscriptionFixtures.aCreateSubscription().applicationId(APPLICATION).planId(PLAN).customApiKey(null)));

            assertThat(response.getStatus()).isEqualTo(CREATED_201);
            assertThat(response.readEntity(String.class)).doesNotContain("integrationError").doesNotContain("agent error");
        }

        @Test
        public void should_create_subscription_with_null_custom_api_key_and_auto_process_it_if_pending() {
            final CreateSubscription createSubscription = SubscriptionFixtures.aCreateSubscription()
                .applicationId(APPLICATION)
                .planId(PLAN)
                .customApiKey(null);

            when(
                parameterService.findAsBoolean(
                    GraviteeContext.getExecutionContext(),
                    Key.PLAN_SECURITY_APIKEY_CUSTOM_ALLOWED,
                    ParameterReferenceType.ENVIRONMENT
                )
            ).thenReturn(true);
            when(
                subscriptionService.create(eq(GraviteeContext.getExecutionContext()), any(NewSubscriptionEntity.class), eq(null))
            ).thenReturn(
                SubscriptionFixtures.aSubscriptionEntity()
                    .toBuilder()
                    .id(SUBSCRIPTION)
                    .application(APPLICATION)
                    .plan(PLAN)
                    .status(SubscriptionStatus.PENDING)
                    .build()
            );

            doReturn(
                new AcceptSubscriptionUseCase.Output(
                    fixtures.core.model.SubscriptionFixtures.aSubscription()
                        .toBuilder()
                        .id(SUBSCRIPTION)
                        .planId(PLAN)
                        .applicationId(APPLICATION)
                        .status(io.gravitee.apim.core.subscription.model.SubscriptionEntity.Status.ACCEPTED)
                        .build()
                )
            )
                .when(acceptSubscriptionUseCase)
                .execute(any());

            final Response response = target.request().post(Entity.json(createSubscription));

            assertThat(response)
                .hasStatus(CREATED_201)
                .asEntity(Subscription.class)
                .satisfies(subscription -> {
                    SoftAssertions.assertSoftly(soft -> {
                        soft.assertThat(subscription.getId()).isEqualTo(SUBSCRIPTION);
                        soft.assertThat(subscription.getPlan()).extracting(BasePlan::getId).isEqualTo(PLAN);
                        soft.assertThat(subscription.getApplication()).extracting(BaseApplication::getId).isEqualTo(APPLICATION);
                    });
                });

            ArgumentCaptor<AcceptSubscriptionUseCase.Input> inputCaptor = ArgumentCaptor.forClass(AcceptSubscriptionUseCase.Input.class);
            verify(acceptSubscriptionUseCase, atLeastOnce()).execute(inputCaptor.capture());

            AcceptSubscriptionUseCase.Input capturedInput = inputCaptor.getValue();
            SoftAssertions.assertSoftly(soft -> {
                soft.assertThat(capturedInput.referenceId()).isEqualTo(API);
                soft.assertThat(capturedInput.referenceType()).isEqualTo(SubscriptionReferenceType.API);
                soft.assertThat(capturedInput.customKey()).isNull();
            });
        }

        @Test
        public void should_create_subscription_with_custom_api_key_and_auto_accept_it() {
            final String customApiKey = "custom-api-key";
            final CreateSubscription createSubscription = SubscriptionFixtures.aCreateSubscription()
                .applicationId(APPLICATION)
                .planId(PLAN)
                .customApiKey(customApiKey);

            when(
                parameterService.findAsBoolean(
                    GraviteeContext.getExecutionContext(),
                    Key.PLAN_SECURITY_APIKEY_CUSTOM_ALLOWED,
                    ParameterReferenceType.ENVIRONMENT
                )
            ).thenReturn(true);
            when(
                subscriptionService.create(eq(GraviteeContext.getExecutionContext()), any(NewSubscriptionEntity.class), eq(customApiKey))
            ).thenReturn(
                SubscriptionFixtures.aSubscriptionEntity()
                    .toBuilder()
                    .id(SUBSCRIPTION)
                    .application(APPLICATION)
                    .plan(PLAN)
                    .status(SubscriptionStatus.PENDING)
                    .build()
            );

            doReturn(
                new AcceptSubscriptionUseCase.Output(
                    fixtures.core.model.SubscriptionFixtures.aSubscription()
                        .toBuilder()
                        .id(SUBSCRIPTION)
                        .planId(PLAN)
                        .applicationId(APPLICATION)
                        .status(io.gravitee.apim.core.subscription.model.SubscriptionEntity.Status.ACCEPTED)
                        .build()
                )
            )
                .when(acceptSubscriptionUseCase)
                .execute(any());

            final Response response = target.request().post(Entity.json(createSubscription));

            assertThat(response)
                .hasStatus(CREATED_201)
                .asEntity(Subscription.class)
                .satisfies(subscription -> {
                    SoftAssertions.assertSoftly(soft -> {
                        soft.assertThat(subscription.getId()).isEqualTo(SUBSCRIPTION);
                        soft.assertThat(subscription.getPlan()).extracting(BasePlan::getId).isEqualTo(PLAN);
                        soft.assertThat(subscription.getApplication()).extracting(BaseApplication::getId).isEqualTo(APPLICATION);
                    });
                });

            ArgumentCaptor<AcceptSubscriptionUseCase.Input> inputCaptor = ArgumentCaptor.forClass(AcceptSubscriptionUseCase.Input.class);
            verify(acceptSubscriptionUseCase, atLeastOnce()).execute(inputCaptor.capture());

            AcceptSubscriptionUseCase.Input capturedInput = inputCaptor.getValue();
            SoftAssertions.assertSoftly(soft -> {
                soft.assertThat(capturedInput.referenceId()).isEqualTo(API);
                soft.assertThat(capturedInput.referenceType()).isEqualTo(SubscriptionReferenceType.API);
                soft.assertThat(capturedInput.customKey()).isEqualTo(customApiKey);
            });
        }
    }

    @Nested
    class Accept {

        @BeforeEach
        void setUp() {
            target = target.path(SUBSCRIPTION).path("_accept");
        }

        @Test
        public void should_answer_accepted_with_the_pending_subscription_when_the_approval_is_held() {
            subscriptionCrudServiceInMemory.initWith(
                List.of(
                    fixtures.core.model.SubscriptionFixtures.aSubscription()
                        .toBuilder()
                        .id(SUBSCRIPTION)
                        .planId(PLAN)
                        .applicationId(APPLICATION)
                        .status(io.gravitee.apim.core.subscription.model.SubscriptionEntity.Status.PENDING)
                        .metadata(Map.of("heldReason", "certificate-only access is not confirmed", "heldSince", "1000"))
                        .build()
                )
            );
            doThrow(new FederatedMtlsApprovalHeldException("held: ", "certificate-only access is not confirmed", SUBSCRIPTION))
                .when(acceptSubscriptionUseCase)
                .execute(any());

            final Response response = target.request().post(Entity.json(SubscriptionFixtures.anAcceptSubscription()));

            assertThat(response)
                .hasStatus(ACCEPTED_202)
                .asEntity(AcceptedSubscription.class)
                .satisfies(held -> {
                    assertThat(held.getId()).isEqualTo(SUBSCRIPTION);
                    assertThat(held.getStatus()).isEqualTo(io.gravitee.rest.api.management.v2.rest.model.SubscriptionStatus.PENDING);
                    assertThat(held.getApprovalHold().getReason()).isEqualTo("certificate-only access is not confirmed");
                });
        }

        @Test
        public void should_answer_accepted_without_the_hold_when_the_hold_cannot_be_read() {
            subscriptionCrudServiceInMemory.initWith(
                List.of(
                    fixtures.core.model.SubscriptionFixtures.aSubscription()
                        .toBuilder()
                        .id(SUBSCRIPTION)
                        .planId(PLAN)
                        .applicationId(APPLICATION)
                        .status(io.gravitee.apim.core.subscription.model.SubscriptionEntity.Status.PENDING)
                        .metadata(Map.of("heldReason", "certificate-only access is not confirmed", "heldSince", "not-a-number"))
                        .build()
                )
            );
            doThrow(new FederatedMtlsApprovalHeldException("held: ", "certificate-only access is not confirmed", SUBSCRIPTION))
                .when(acceptSubscriptionUseCase)
                .execute(any());

            final Response response = target.request().post(Entity.json(SubscriptionFixtures.anAcceptSubscription()));

            assertThat(response)
                .hasStatus(ACCEPTED_202)
                .asEntity(AcceptedSubscription.class)
                .satisfies(held -> {
                    assertThat(held.getId()).isEqualTo(SUBSCRIPTION);
                    assertThat(held.getApprovalHold()).isNull();
                });
        }

        @Test
        public void should_accept_subscription() {
            final var acceptSubscription = SubscriptionFixtures.anAcceptSubscription();

            doReturn(
                new AcceptSubscriptionUseCase.Output(
                    fixtures.core.model.SubscriptionFixtures.aSubscription()
                        .toBuilder()
                        .id(SUBSCRIPTION)
                        .planId(PLAN)
                        .applicationId(APPLICATION)
                        .build()
                )
            )
                .when(acceptSubscriptionUseCase)
                .execute(any());

            final Response response = target.request().post(Entity.json(acceptSubscription));
            assertThat(response)
                .hasStatus(OK_200)
                .asEntity(Subscription.class)
                .satisfies(subscription ->
                    SoftAssertions.assertSoftly(soft -> {
                        soft.assertThat(subscription.getId()).isEqualTo(SUBSCRIPTION);
                        soft.assertThat(subscription.getPlan()).extracting(BasePlan::getId).isEqualTo(PLAN);
                        soft.assertThat(subscription.getApplication()).extracting(BaseApplication::getId).isEqualTo(APPLICATION);
                    })
                );

            var captor = ArgumentCaptor.forClass(AcceptSubscriptionUseCase.Input.class);
            verify(acceptSubscriptionUseCase).execute(captor.capture());
            SoftAssertions.assertSoftly(soft -> {
                var input = captor.getValue();
                soft.assertThat(input.subscriptionId()).isEqualTo(SUBSCRIPTION);
                soft.assertThat(input.referenceId()).isEqualTo(API);
                soft.assertThat(input.referenceType()).isEqualTo(SubscriptionReferenceType.API);
                soft.assertThat(input.startingAt()).isEqualTo(Objects.requireNonNull(acceptSubscription.getStartingAt()).toZonedDateTime());
                soft.assertThat(input.endingAt()).isEqualTo(Objects.requireNonNull(acceptSubscription.getEndingAt()).toZonedDateTime());
                soft.assertThat(input.reasonMessage()).isEqualTo(acceptSubscription.getReason());
                soft.assertThat(input.customKey()).isEqualTo(acceptSubscription.getCustomApiKey());
            });
        }

        @Test
        public void should_return_the_integration_error_in_the_accept_answer() {
            doReturn(
                new AcceptSubscriptionUseCase.Output(
                    fixtures.core.model.SubscriptionFixtures.aSubscription()
                        .toBuilder()
                        .id(SUBSCRIPTION)
                        .planId(PLAN)
                        .applicationId(APPLICATION)
                        .status(io.gravitee.apim.core.subscription.model.SubscriptionEntity.Status.REJECTED)
                        .reasonMessage("Solace could not create the access")
                        .build(),
                    "Registration [registration-1] already holds CN [consumer-beta]"
                )
            )
                .when(acceptSubscriptionUseCase)
                .execute(any());

            final Response response = target.request().post(Entity.json(SubscriptionFixtures.anAcceptSubscription()));

            assertThat(response)
                .hasStatus(OK_200)
                .asEntity(AcceptedSubscription.class)
                .satisfies(accepted -> {
                    assertThat(accepted.getIntegrationError()).isEqualTo("Registration [registration-1] already holds CN [consumer-beta]");
                    assertThat(accepted.getStatus().name()).isEqualTo("REJECTED");
                    assertThat(accepted.getId()).isEqualTo(SUBSCRIPTION);
                });
        }

        @Test
        public void should_accept_subscription_with_random_api_key() {
            final SubscriptionEntity subscriptionEntity = SubscriptionFixtures.aSubscriptionEntity()
                .toBuilder()
                .id(SUBSCRIPTION)
                .api(API)
                .plan(PLAN)
                .status(SubscriptionStatus.PENDING)
                .build();
            final var acceptSubscription = SubscriptionFixtures.anAcceptSubscriptionWithRandomKey();
            doReturn(
                new AcceptSubscriptionUseCase.Output(
                    fixtures.core.model.SubscriptionFixtures.aSubscription()
                        .toBuilder()
                        .id(SUBSCRIPTION)
                        .planId(PLAN)
                        .applicationId(APPLICATION)
                        .build()
                )
            )
                .when(acceptSubscriptionUseCase)
                .execute(any());
            final Response response = target.request().post(Entity.json(acceptSubscription));

            assertThat(response)
                .hasStatus(OK_200)
                .asEntity(Subscription.class)
                .satisfies(subscription -> {
                    SoftAssertions.assertSoftly(soft -> {
                        soft.assertThat(subscription.getId()).isEqualTo(SUBSCRIPTION);
                        soft.assertThat(subscription.getPlan()).extracting(BasePlan::getId).isEqualTo(PLAN);
                        soft.assertThat(subscription.getApplication()).extracting(BaseApplication::getId).isEqualTo(APPLICATION);
                    });
                });

            var captor = ArgumentCaptor.forClass(AcceptSubscriptionUseCase.Input.class);
            verify(acceptSubscriptionUseCase, atLeastOnce()).execute(captor.capture());

            SoftAssertions.assertSoftly(soft -> {
                var input = captor.getValue();
                soft.assertThat(input.subscriptionId()).isEqualTo(SUBSCRIPTION);
                soft.assertThat(input.referenceId()).isEqualTo(API);
                soft.assertThat(input.referenceType()).isEqualTo(SubscriptionReferenceType.API);
                soft.assertThat(input.startingAt()).isEqualTo(Objects.requireNonNull(acceptSubscription.getStartingAt()).toZonedDateTime());
                soft.assertThat(input.endingAt()).isEqualTo(Objects.requireNonNull(acceptSubscription.getEndingAt()).toZonedDateTime());
                soft.assertThat(input.reasonMessage()).isEqualTo(acceptSubscription.getReason());
                soft.assertThat(input.customKey()).isNotNull();
                soft.assertThat(input.customKey()).matches("^[a-f0-9\\-]{36}$"); // Validate it's a valid UUID format (e.g., 123e4567-e89b-12d3-a456-426614174000)
            });
        }

        @Test
        public void should_return_403_if_incorrect_permissions() {
            when(
                permissionService.hasPermission(
                    eq(GraviteeContext.getExecutionContext()),
                    eq(RolePermission.API_SUBSCRIPTION),
                    eq(API),
                    eq(RolePermissionAction.UPDATE)
                )
            ).thenReturn(false);

            final Response response = target.request().post(Entity.json(SubscriptionFixtures.anAcceptSubscription()));
            assertThat(response)
                .hasStatus(FORBIDDEN_403)
                .asError()
                .hasHttpStatus(FORBIDDEN_403)
                .hasMessage("You do not have sufficient rights to access this resource");
        }
    }

    @Nested
    class Reject {

        @BeforeEach
        void setUp() {
            target = target.path(SUBSCRIPTION).path("_reject");
        }

        @Test
        public void should_reject_subscription() {
            final var rejectPayload = SubscriptionFixtures.aRejectSubscription();

            doReturn(
                new RejectSubscriptionUseCase.Output(
                    fixtures.core.model.SubscriptionFixtures.aSubscription()
                        .toBuilder()
                        .id(SUBSCRIPTION)
                        .planId(PLAN)
                        .applicationId(APPLICATION)
                        .status(io.gravitee.apim.core.subscription.model.SubscriptionEntity.Status.REJECTED)
                        .build()
                )
            )
                .when(rejectSubscriptionUseCase)
                .execute(any());

            final Response response = target.request().post(Entity.json(rejectPayload));
            assertThat(response)
                .hasStatus(OK_200)
                .asEntity(Subscription.class)
                .satisfies(subscription ->
                    SoftAssertions.assertSoftly(soft -> {
                        soft.assertThat(subscription.getId()).isEqualTo(SUBSCRIPTION);
                        soft
                            .assertThat(subscription.getStatus())
                            .isEqualTo(io.gravitee.rest.api.management.v2.rest.model.SubscriptionStatus.REJECTED);
                    })
                );

            var captor = ArgumentCaptor.forClass(RejectSubscriptionUseCase.Input.class);
            verify(rejectSubscriptionUseCase).execute(captor.capture());
            SoftAssertions.assertSoftly(soft -> {
                var input = captor.getValue();
                soft.assertThat(input.subscriptionId()).isEqualTo(SUBSCRIPTION);
                soft.assertThat(input.referenceId()).isEqualTo(API);
                soft.assertThat(input.referenceType()).isEqualTo(SubscriptionReferenceType.API);
                soft.assertThat(input.reasonMessage()).isEqualTo(rejectPayload.getReason());
            });
        }

        @Test
        public void should_return_403_if_incorrect_permissions() {
            when(
                permissionService.hasPermission(
                    eq(GraviteeContext.getExecutionContext()),
                    eq(RolePermission.API_SUBSCRIPTION),
                    eq(API),
                    eq(RolePermissionAction.UPDATE)
                )
            ).thenReturn(false);

            final Response response = target.request().post(Entity.json(SubscriptionFixtures.aRejectSubscription()));
            assertThat(response)
                .hasStatus(FORBIDDEN_403)
                .asError()
                .hasHttpStatus(FORBIDDEN_403)
                .hasMessage("You do not have sufficient rights to access this resource");
        }
    }
}
