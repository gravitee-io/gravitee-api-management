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
package io.gravitee.apim.rest.api.automation.resource;

import static io.gravitee.apim.core.subscription.model.SubscriptionEntity.Status.ACCEPTED;
import static io.gravitee.rest.api.model.permissions.RolePermission.API_SUBSCRIPTION;
import static io.gravitee.rest.api.model.permissions.RolePermission.APPLICATION_SUBSCRIPTION;
import static io.gravitee.rest.api.model.permissions.RolePermissionAction.CREATE;
import static io.gravitee.rest.api.model.permissions.RolePermissionAction.READ;
import static io.gravitee.rest.api.model.permissions.RolePermissionAction.UPDATE;
import static org.assertj.core.api.AssertionsForClassTypes.assertThat;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.argThat;
import static org.mockito.Mockito.atMostOnce;
import static org.mockito.Mockito.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import fixtures.ApplicationModelFixtures;
import fixtures.core.model.PlanFixtures;
import fixtures.core.model.SubscriptionFixtures;
import inmemory.ApplicationCrudServiceInMemory;
import inmemory.PlanCrudServiceInMemory;
import inmemory.SubscriptionCrudServiceInMemory;
import io.gravitee.apim.core.subscription.model.SubscriptionConfiguration;
import io.gravitee.apim.core.subscription.model.SubscriptionEntity;
import io.gravitee.apim.core.subscription.model.SubscriptionReferenceType;
import io.gravitee.apim.core.subscription.model.crd.SubscriptionCRDSpec;
import io.gravitee.apim.core.subscription.model.crd.SubscriptionCRDStatus;
import io.gravitee.apim.core.subscription.use_case.ImportSubscriptionCRDUseCase;
import io.gravitee.apim.rest.api.automation.model.SubscriptionState;
import io.gravitee.apim.rest.api.automation.resource.base.AbstractResourceTest;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import io.gravitee.rest.api.service.common.ExecutionContext;
import io.gravitee.rest.api.service.common.HRIDToUUID;
import jakarta.ws.rs.client.Entity;
import jakarta.ws.rs.core.MediaType;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class ApiSubscriptionsResourceTest extends AbstractResourceTest {

    @Autowired
    private ImportSubscriptionCRDUseCase importSubscriptionCRDUseCase;

    @Autowired
    private SubscriptionCrudServiceInMemory subscriptionCrudService;

    @Autowired
    private ApplicationCrudServiceInMemory applicationCrudService;

    @Autowired
    private PlanCrudServiceInMemory planCrudService;

    @AfterEach
    void tearDown() {
        reset(importSubscriptionCRDUseCase, permissionService);
        subscriptionCrudService.reset();
        applicationCrudService.reset();
        planCrudService.reset();
    }

    static final String API_HRID = "api-hrid";
    static final String APPLICATION_HRID = "application_hrid";
    static final String PLAN_HRID = "plan_hrid";

    private static final ObjectMapper JSON = new ObjectMapper();

    private static final ZonedDateTime STARTING_AT = Instant.parse("2026-01-01T00:00:00Z").atZone(ZoneOffset.UTC);

    /**
     * Answers like the import: stores the subscription of the input, its application and its plan, so that a read finds them, and
     * answers the status under the subscription's id.
     */
    private void givenTheImportStores(SubscriptionCRDStatus.SubscriptionCRDStatusBuilder status) {
        when(importSubscriptionCRDUseCase.execute(any(ImportSubscriptionCRDUseCase.Input.class))).thenAnswer(call -> {
            var input = call.getArgument(0, ImportSubscriptionCRDUseCase.Input.class);
            var spec = input.spec();
            subscriptionCrudService.initWith(
                List.of(
                    SubscriptionFixtures.aSubscription()
                        .toBuilder()
                        .id(spec.getId())
                        .referenceId(input.apiId())
                        .referenceType(SubscriptionReferenceType.API)
                        .applicationId(spec.getApplicationId())
                        .planId(spec.getPlanId())
                        .status(ACCEPTED)
                        .startingAt(STARTING_AT)
                        .endingAt(spec.getEndingAt())
                        .metadata(spec.getMetadata())
                        .configuration(toConfiguration(spec.getConsumerConfiguration()))
                        .build()
                )
            );
            applicationCrudService.initWith(
                List.of(
                    ApplicationModelFixtures.anApplicationEntity().toBuilder().id(spec.getApplicationId()).hrid(APPLICATION_HRID).build()
                )
            );
            planCrudService.initWith(List.of(PlanFixtures.aPlanHttpV4().toBuilder().id(spec.getPlanId()).hrid(PLAN_HRID).build()));
            return new ImportSubscriptionCRDUseCase.Output(
                status.id(spec.getId()).startingAt(STARTING_AT).endingAt(spec.getEndingAt()).build()
            );
        });
    }

    private static SubscriptionConfiguration toConfiguration(SubscriptionCRDSpec.ConsumerConfiguration configuration)
        throws JsonProcessingException {
        if (configuration == null) {
            return null;
        }
        return SubscriptionConfiguration.builder()
            .entrypointId(configuration.getEntrypointId())
            .channel(configuration.getChannel())
            .entrypointConfiguration(JSON.writeValueAsString(configuration.getEntrypointConfiguration()))
            .build();
    }

    private static SubscriptionCRDStatus.SubscriptionCRDStatusBuilder acceptedStatus() {
        return SubscriptionCRDStatus.builder().status(ACCEPTED.name()).organizationId(ORGANIZATION).environmentId(ENVIRONMENT);
    }

    @Nested
    class Run {

        @Test
        void should_return_state_from_hrid() {
            givenTheImportStores(acceptedStatus());

            var state = expectEntity("subscription-with-hrid.json");
            SoftAssertions.assertSoftly(soft -> {
                soft.assertThat(state.getHrid()).isEqualTo("subscription_hrid");
                soft.assertThat(state.getApiHrid()).isEqualTo(API_HRID);
                soft.assertThat(state.getApplicationHrid()).isEqualTo(APPLICATION_HRID);
                soft.assertThat(state.getPlanHrid()).isEqualTo(PLAN_HRID);
                soft.assertThat(state.getConsumerConfiguration().getEntrypointId()).isEqualTo("webhook");
                soft.assertThat(state.getStartingAt()).isEqualTo(STARTING_AT.toOffsetDateTime());
                soft.assertThat(state.getOrganizationId()).isEqualTo(ORGANIZATION);
                soft.assertThat(state.getEnvironmentId()).isEqualTo(ENVIRONMENT);
            });

            verify(importSubscriptionCRDUseCase, atMostOnce()).execute(
                argThat(input -> {
                    var consumerConfiguration = input.spec().getConsumerConfiguration();
                    return (
                        consumerConfiguration != null &&
                        "webhook".equals(consumerConfiguration.getEntrypointId()) &&
                        "/notifications".equals(consumerConfiguration.getChannel()) &&
                        Map.of(
                            "callbackUrl",
                            "https://exmaple.com/callback",
                            "headers",
                            List.of(
                                Map.of("name", "demoHeader", "value", "my-value"),
                                Map.of("name", "anotherHeader", "value", "my-value2")
                            )
                        ).equals(consumerConfiguration.getEntrypointConfiguration())
                    );
                })
            );
        }

        @Test
        void should_answer_the_subscription_as_stored_which_a_get_reads_back() throws Exception {
            givenTheImportStores(acceptedStatus());

            String put;
            try (
                var response = rootTarget()
                    .request()
                    .accept(MediaType.APPLICATION_JSON_TYPE)
                    .put(Entity.json(readJSON("subscription-with-hrid.json")))
            ) {
                assertThat(response.getStatus()).isEqualTo(200);
                assertThat(response.getHeaderString(AbstractResource.STORED_STATE_HEADER)).isEqualTo("true");
                put = response.readEntity(String.class);
            }
            String get;
            try (var response = rootTarget().path("subscription_hrid").request().get()) {
                assertThat(response.getStatus()).isEqualTo(200);
                get = response.readEntity(String.class);
            }

            assertThat(JSON.readTree(put)).isEqualTo(JSON.readTree(get));
            // Like the GET, the answer holds no API key, not even the request's custom one
            assertThat(JSON.readTree(put).path("apiKeys").isEmpty()).isTrue();
        }

        @Test
        void should_answer_the_import_errors_with_the_stored_subscription() {
            givenTheImportStores(acceptedStatus().errors(new SubscriptionCRDStatus.Errors(List.of(), List.of("warning one"))));

            var state = expectEntity("subscription-with-hrid.json");

            assertThat(state.getErrors().getWarning()).isEqualTo(List.of("warning one"));
        }

        @Test
        void should_answer_its_request_to_a_caller_who_cannot_read_subscriptions() {
            givenTheImportStores(acceptedStatus());
            String apiId = HRIDToUUID.api().context(new ExecutionContext(ORGANIZATION, ENVIRONMENT)).hrid(API_HRID).id();
            when(permissionService.hasPermission(any(), eq(API_SUBSCRIPTION), eq(apiId), eq(READ))).thenReturn(false);

            var state = expectEntity("subscription-with-hrid.json");

            SoftAssertions.assertSoftly(soft -> {
                soft.assertThat(state.getApplicationHrid()).isEqualTo("application_hrid");
                soft
                    .assertThat(state.getApiKeys())
                    .singleElement()
                    .satisfies(k -> assertThat(k.getKey()).isEqualTo("custom-api-key"));
            });
        }

        @Test
        void should_not_mark_the_request_it_answers_to_a_caller_who_cannot_read_subscriptions_as_the_stored_state() {
            givenTheImportStores(acceptedStatus());
            String apiId = HRIDToUUID.api().context(new ExecutionContext(ORGANIZATION, ENVIRONMENT)).hrid(API_HRID).id();
            when(permissionService.hasPermission(any(), eq(API_SUBSCRIPTION), eq(apiId), eq(READ))).thenReturn(false);

            try (
                var response = rootTarget()
                    .request()
                    .accept(MediaType.APPLICATION_JSON_TYPE)
                    .put(Entity.json(readJSON("subscription-with-hrid.json")))
            ) {
                assertThat(response.getStatus()).isEqualTo(200);
                assertThat(response.getHeaderString(AbstractResource.STORED_STATE_HEADER)).isNull();
            }
        }

        @Test
        void should_import_on_the_path_api() {
            givenTheImportStores(acceptedStatus());

            expectEntity("subscription-with-hrid.json");

            String apiId = HRIDToUUID.api().context(new ExecutionContext(ORGANIZATION, ENVIRONMENT)).hrid(API_HRID).id();
            verify(importSubscriptionCRDUseCase).execute(argThat(input -> apiId.equals(input.apiId())));
        }

        @Test
        void should_return_state_from_guid() {
            givenTheImportStores(acceptedStatus());

            var state = expectEntity("subscription-with-id.json", true);
            SoftAssertions.assertSoftly(soft -> {
                soft.assertThat(state.getId()).isEqualTo("subscription_id");
                // As a GET answers a subscription addressed by its UUID: no hrid, and the hrids APIM keeps for its application and plan
                soft.assertThat(state.getHrid()).isNull();
                soft.assertThat(state.getApiHrid()).isEqualTo(API_HRID);
                soft.assertThat(state.getApplicationHrid()).isEqualTo(APPLICATION_HRID);
                soft.assertThat(state.getPlanHrid()).isEqualTo(PLAN_HRID);
                soft.assertThat(state.getOrganizationId()).isEqualTo(ORGANIZATION);
                soft.assertThat(state.getEnvironmentId()).isEqualTo(ENVIRONMENT);
            });
        }
    }

    @Nested
    class Authorization {

        private final ExecutionContext executionContext = new ExecutionContext(ORGANIZATION, ENVIRONMENT);
        private final String apiId = HRIDToUUID.api().context(executionContext).hrid(API_HRID).id();
        private final String subscriptionId = HRIDToUUID.subscription()
            .context(executionContext)
            .api(API_HRID)
            .subscription("subscription_hrid")
            .id();
        private final String applicationId = HRIDToUUID.application().context(executionContext).hrid("application_hrid").id();

        @BeforeEach
        void setUp() {
            givenTheImportStores(acceptedStatus());
        }

        @Test
        void should_return_403_when_the_caller_cannot_update_the_existing_subscription() {
            givenExistingSubscription();
            deny(UPDATE);

            assertThat(put()).isEqualTo(403);
            verify(importSubscriptionCRDUseCase, never()).execute(any());
        }

        @Test
        void should_update_the_existing_subscription_with_update_and_no_create() {
            givenExistingSubscription();
            deny(CREATE);

            assertThat(put()).isEqualTo(200);
            verify(importSubscriptionCRDUseCase).execute(any());
        }

        @Test
        void should_return_403_when_the_caller_cannot_create_a_new_subscription() {
            deny(CREATE);

            assertThat(put()).isEqualTo(403);
            verify(importSubscriptionCRDUseCase, never()).execute(any());
        }

        @Test
        void should_create_a_new_subscription_with_create_and_no_update() {
            deny(UPDATE);

            assertThat(put()).isEqualTo(200);
            verify(importSubscriptionCRDUseCase).execute(any());
        }

        @Test
        void should_return_403_when_the_caller_cannot_subscribe_the_application() {
            denyApplicationSubscription();

            assertThat(put()).isEqualTo(403);
            verify(importSubscriptionCRDUseCase, never()).execute(any());
        }

        @Test
        void should_return_403_when_the_caller_cannot_subscribe_the_application_of_a_closed_subscription() {
            givenExistingSubscription(SubscriptionEntity.Status.CLOSED);
            denyApplicationSubscription();

            assertThat(put()).isEqualTo(403);
            verify(importSubscriptionCRDUseCase, never()).execute(any());
        }

        @Test
        void should_update_an_open_subscription_without_the_application_permission() {
            givenExistingSubscription();
            denyApplicationSubscription();

            assertThat(put()).isEqualTo(200);
            verify(importSubscriptionCRDUseCase).execute(any());
        }

        private void givenExistingSubscription() {
            givenExistingSubscription(SubscriptionEntity.Status.ACCEPTED);
        }

        private void givenExistingSubscription(SubscriptionEntity.Status status) {
            subscriptionCrudService.initWith(
                List.of(
                    SubscriptionFixtures.aSubscription()
                        .toBuilder()
                        .id(subscriptionId)
                        .referenceId(apiId)
                        .referenceType(SubscriptionReferenceType.API)
                        .applicationId(applicationId)
                        .status(status)
                        .build()
                )
            );
        }

        private void deny(RolePermissionAction action) {
            when(permissionService.hasPermission(any(), eq(API_SUBSCRIPTION), eq(apiId), eq(action))).thenReturn(false);
        }

        private void denyApplicationSubscription() {
            when(permissionService.hasPermission(any(), eq(APPLICATION_SUBSCRIPTION), eq(applicationId), eq(CREATE))).thenReturn(false);
        }

        private int put() {
            try (
                var response = rootTarget()
                    .request()
                    .accept(MediaType.APPLICATION_JSON_TYPE)
                    .put(Entity.json(readJSON("subscription-with-hrid.json")))
            ) {
                return response.getStatus();
            }
        }
    }

    @Override
    protected String contextPath() {
        return "/organizations/" + ORGANIZATION + "/environments/" + ENVIRONMENT + "/apis/" + API_HRID + "/subscriptions";
    }

    private SubscriptionState expectEntity(String spec) {
        return expectEntity(spec, false);
    }

    private SubscriptionState expectEntity(String spec, boolean hridContainsUUID) {
        try (
            var response = rootTarget()
                .queryParam("hridContainsUUID", hridContainsUUID)
                .request()
                .accept(MediaType.APPLICATION_JSON_TYPE)
                .put(Entity.json(readJSON(spec)))
        ) {
            assertThat(response.getStatus()).isEqualTo(200);
            return response.readEntity(SubscriptionState.class);
        }
    }
}
