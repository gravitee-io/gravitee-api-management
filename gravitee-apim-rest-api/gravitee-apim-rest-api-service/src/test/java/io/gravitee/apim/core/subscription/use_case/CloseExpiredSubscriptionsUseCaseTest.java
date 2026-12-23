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
package io.gravitee.apim.core.subscription.use_case;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import fixtures.core.model.ApiFixtures;
import fixtures.core.model.PlanFixtures;
import fixtures.core.model.SubscriptionFixtures;
import inmemory.ApiCrudServiceInMemory;
import inmemory.ApiKeyCrudServiceInMemory;
import inmemory.ApiKeyQueryServiceInMemory;
import inmemory.ApiProductCrudServiceInMemory;
import inmemory.ApplicationCrudServiceInMemory;
import inmemory.AuditCrudServiceInMemory;
import inmemory.EnvironmentCrudServiceInMemory;
import inmemory.GroupQueryServiceInMemory;
import inmemory.InMemoryAlternative;
import inmemory.IntegrationAgentInMemory;
import inmemory.MembershipCrudServiceInMemory;
import inmemory.MembershipQueryServiceInMemory;
import inmemory.PlanCrudServiceInMemory;
import inmemory.RoleQueryServiceInMemory;
import inmemory.SubscriptionCrudServiceInMemory;
import inmemory.SubscriptionQueryServiceInMemory;
import inmemory.TriggerNotificationDomainServiceInMemory;
import inmemory.UserCrudServiceInMemory;
import io.gravitee.apim.core.api.model.Api;
import io.gravitee.apim.core.api_key.domain_service.RevokeApiKeyDomainService;
import io.gravitee.apim.core.api_product.model.ApiProduct;
import io.gravitee.apim.core.audit.domain_service.AuditDomainService;
import io.gravitee.apim.core.audit.model.AuditActor;
import io.gravitee.apim.core.audit.model.AuditEntity;
import io.gravitee.apim.core.audit.model.AuditEntity.AuditReferenceType;
import io.gravitee.apim.core.environment.model.Environment;
import io.gravitee.apim.core.federated_subscription_status.domain_service.DeletionWarningDomainService;
import io.gravitee.apim.core.membership.domain_service.ApplicationPrimaryOwnerDomainService;
import io.gravitee.apim.core.membership.query_service.MembershipQueryService;
import io.gravitee.apim.core.plan.model.Plan;
import io.gravitee.apim.core.subscription.domain_service.CloseSubscriptionDomainService;
import io.gravitee.apim.core.subscription.domain_service.RejectSubscriptionDomainService;
import io.gravitee.apim.core.subscription.model.DeletionWarning;
import io.gravitee.apim.core.subscription.model.SubscriptionEntity;
import io.gravitee.apim.core.subscription.model.SubscriptionReferenceType;
import io.gravitee.apim.infra.json.jackson.JacksonJsonDiffProcessor;
import io.gravitee.rest.api.model.BaseApplicationEntity;
import io.gravitee.rest.api.service.common.UuidString;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class CloseExpiredSubscriptionsUseCaseTest {

    private static final String USER_ID = "user-id";
    private static final AuditActor AUDIT_ACTOR = AuditActor.builder().userId(USER_ID).build();

    private final ApiCrudServiceInMemory apiCrudService = new ApiCrudServiceInMemory();
    private final ApiProductCrudServiceInMemory apiProductCrudService = new ApiProductCrudServiceInMemory();
    private final EnvironmentCrudServiceInMemory environmentCrudService = new EnvironmentCrudServiceInMemory();
    private final SubscriptionCrudServiceInMemory subscriptionCrudService = new SubscriptionCrudServiceInMemory();
    private final SubscriptionQueryServiceInMemory subscriptionQueryService = new SubscriptionQueryServiceInMemory(subscriptionCrudService);
    private final AuditCrudServiceInMemory auditCrudServiceInMemory = new AuditCrudServiceInMemory();
    private final ApplicationCrudServiceInMemory applicationCrudService = new ApplicationCrudServiceInMemory();
    private final PlanCrudServiceInMemory planCrudService = new PlanCrudServiceInMemory();
    private final GroupQueryServiceInMemory groupQueryService = new GroupQueryServiceInMemory();
    private final MembershipCrudServiceInMemory membershipCrudService = new MembershipCrudServiceInMemory();
    private final MembershipQueryService membershipQueryService = new MembershipQueryServiceInMemory(membershipCrudService);
    private final RoleQueryServiceInMemory roleQueryService = new RoleQueryServiceInMemory();

    private CloseSubscriptionDomainService closeSubscriptionDomainService;
    private CloseExpiredSubscriptionsUseCase usecase;

    @BeforeEach
    void setUp() {
        UuidString.overrideGenerator(() -> "audit-id");

        var triggerNotificationService = new TriggerNotificationDomainServiceInMemory();
        var userCrudService = new UserCrudServiceInMemory();
        var auditDomainService = new AuditDomainService(auditCrudServiceInMemory, userCrudService, new JacksonJsonDiffProcessor());

        var applicationPrimaryOwnerDomainService = new ApplicationPrimaryOwnerDomainService(
            groupQueryService,
            membershipQueryService,
            roleQueryService,
            userCrudService
        );

        var rejectSubscriptionDomainService = new RejectSubscriptionDomainService(
            subscriptionCrudService,
            auditDomainService,
            triggerNotificationService,
            userCrudService,
            applicationPrimaryOwnerDomainService
        );

        var apiKeyCrudService = new ApiKeyCrudServiceInMemory();
        var revokeApiKeyDomainService = new RevokeApiKeyDomainService(
            apiKeyCrudService,
            new ApiKeyQueryServiceInMemory(apiKeyCrudService),
            subscriptionCrudService,
            auditDomainService,
            triggerNotificationService
        );

        closeSubscriptionDomainService = new CloseSubscriptionDomainService(
            subscriptionCrudService,
            applicationCrudService,
            auditDomainService,
            triggerNotificationService,
            rejectSubscriptionDomainService,
            revokeApiKeyDomainService,
            apiCrudService,
            new IntegrationAgentInMemory()
        );
        usecase = new CloseExpiredSubscriptionsUseCase(
            subscriptionQueryService,
            environmentCrudService,
            apiCrudService,
            apiProductCrudService,
            closeSubscriptionDomainService
        );

        givenExistingEnvironments(
            List.of(
                Environment.builder().id("env1").organizationId("org1").build(),
                Environment.builder().id("env2").organizationId("org2").build()
            )
        );
        givenExistingApis(
            List.of(Api.builder().id("api1").environmentId("env1").build(), Api.builder().id("api2").environmentId("env2").build())
        );
        givenExistingPlans(
            List.of(
                PlanFixtures.HttpV4.anApiKey().toBuilder().id("plan1").apiId("api1").referenceId("api1").build(),
                PlanFixtures.HttpV4.anApiKey().toBuilder().id("plan2").apiId("api2").referenceId("api2").build(),
                PlanFixtures.HttpV4.anApiKey()
                    .toBuilder()
                    .id("plan-product1")
                    .referenceId("product1")
                    .referenceType(io.gravitee.rest.api.model.v4.plan.GenericPlanEntity.ReferenceType.API_PRODUCT)
                    .build()
            )
        );
        givenExistingApplication(
            List.of(BaseApplicationEntity.builder().id("app1").build(), BaseApplicationEntity.builder().id("app2").build())
        );
        givenExistingApiProducts(List.of(ApiProduct.builder().id("product1").environmentId("env1").build()));
    }

    @AfterEach
    void tearDown() {
        Stream.of(
            apiCrudService,
            apiProductCrudService,
            environmentCrudService,
            subscriptionCrudService,
            auditCrudServiceInMemory,
            applicationCrudService,
            planCrudService
        ).forEach(InMemoryAlternative::reset);
    }

    @AfterAll
    static void afterAll() {
        UuidString.reset();
    }

    @Test
    void should_close_expired_subscriptions() {
        // Given
        var now = Instant.now();
        givenExistingSubscriptions(
            List.of(
                SubscriptionFixtures.aSubscription()
                    .toBuilder()
                    .id("s1")
                    .apiId("api1")
                    .referenceId("api1")
                    .referenceType(SubscriptionReferenceType.API)
                    .planId("plan1")
                    .applicationId("app1")
                    .status(SubscriptionEntity.Status.ACCEPTED)
                    .endingAt(now.minusSeconds(30).atZone(ZoneId.systemDefault()))
                    .build(),
                SubscriptionFixtures.aSubscription()
                    .toBuilder()
                    .id("s2")
                    .apiId("api2")
                    .referenceId("api2")
                    .referenceType(SubscriptionReferenceType.API)
                    .planId("plan2")
                    .applicationId("app2")
                    .status(SubscriptionEntity.Status.ACCEPTED)
                    .endingAt(now.minusSeconds(30).atZone(ZoneId.systemDefault()))
                    .build()
            )
        );

        // When
        var result = usecase.execute(new CloseExpiredSubscriptionsUseCase.Input(AUDIT_ACTOR));

        // Then
        assertThat(result.closedSubscriptions())
            .hasSize(2)
            .extracting(SubscriptionEntity::getStatus)
            .containsExactly(SubscriptionEntity.Status.CLOSED, SubscriptionEntity.Status.CLOSED);
    }

    @Test
    void should_audit_the_message_vpns_of_the_deletion_warning_of_an_expired_federated_subscription() {
        var deletionWarnings = mock(DeletionWarningDomainService.class);
        when(deletionWarnings.of(any(SubscriptionEntity.class))).thenReturn(new DeletionWarning(List.of("vpn-a"), true));
        closeSubscriptionDomainService.setDeletionWarningDomainService(deletionWarnings);
        givenExistingApis(List.of(ApiFixtures.aFederatedApi().toBuilder().id("federated-api").environmentId("env1").build()));
        givenExistingSubscriptions(
            List.of(
                SubscriptionFixtures.aSubscription()
                    .toBuilder()
                    .id("s1")
                    .apiId("federated-api")
                    .referenceId("federated-api")
                    .referenceType(SubscriptionReferenceType.API)
                    .planId("plan1")
                    .applicationId("app1")
                    .status(SubscriptionEntity.Status.ACCEPTED)
                    .endingAt(Instant.now().minusSeconds(30).atZone(ZoneId.systemDefault()))
                    .build()
            )
        );

        usecase.execute(new CloseExpiredSubscriptionsUseCase.Input(AUDIT_ACTOR));

        assertThat(auditCrudServiceInMemory.storage())
            .extracting(AuditEntity::getEvent)
            .containsExactly("SUBSCRIPTION_CLOSED", "SUBSCRIPTION_CLOSED");
        assertThat(auditCrudServiceInMemory.storage()).allSatisfy(audit ->
            assertThat(audit.getPatch()).contains("/deletionWarning").contains("vpn-a")
        );
    }

    @Test
    void should_create_audit_using_right_context() {
        // Given
        var now = Instant.now();
        givenExistingSubscriptions(
            List.of(
                SubscriptionFixtures.aSubscription()
                    .toBuilder()
                    .id("s1")
                    .apiId("api1")
                    .referenceId("api1")
                    .referenceType(SubscriptionReferenceType.API)
                    .planId("plan1")
                    .applicationId("app1")
                    .status(SubscriptionEntity.Status.ACCEPTED)
                    .endingAt(now.minusSeconds(30).atZone(ZoneId.systemDefault()))
                    .build(),
                SubscriptionFixtures.aSubscription()
                    .toBuilder()
                    .id("s2")
                    .apiId("api2")
                    .referenceId("api2")
                    .referenceType(SubscriptionReferenceType.API)
                    .planId("plan2")
                    .applicationId("app2")
                    .status(SubscriptionEntity.Status.ACCEPTED)
                    .endingAt(now.minusSeconds(30).atZone(ZoneId.systemDefault()))
                    .build()
            )
        );

        // When
        usecase.execute(new CloseExpiredSubscriptionsUseCase.Input(AUDIT_ACTOR));

        // Then
        assertThat(auditCrudServiceInMemory.storage())
            .hasSize(4)
            .extracting(
                AuditEntity::getOrganizationId,
                AuditEntity::getEnvironmentId,
                AuditEntity::getReferenceType,
                AuditEntity::getReferenceId,
                AuditEntity::getEvent,
                AuditEntity::getUser
            )
            .contains(
                tuple("org1", "env1", AuditReferenceType.API, "api1", "SUBSCRIPTION_CLOSED", USER_ID),
                tuple("org1", "env1", AuditReferenceType.APPLICATION, "app1", "SUBSCRIPTION_CLOSED", USER_ID),
                tuple("org2", "env2", AuditReferenceType.API, "api2", "SUBSCRIPTION_CLOSED", USER_ID),
                tuple("org2", "env2", AuditReferenceType.APPLICATION, "app2", "SUBSCRIPTION_CLOSED", USER_ID)
            );
    }

    @Test
    void should_close_expired_api_product_subscription() {
        var now = Instant.now();
        givenExistingSubscriptions(
            List.of(
                SubscriptionFixtures.aSubscription()
                    .toBuilder()
                    .id("s1")
                    .referenceId("product1")
                    .referenceType(SubscriptionReferenceType.API_PRODUCT)
                    .planId("plan-product1")
                    .applicationId("app1")
                    .status(SubscriptionEntity.Status.ACCEPTED)
                    .endingAt(now.minusSeconds(30).atZone(ZoneId.systemDefault()))
                    .build()
            )
        );

        var result = usecase.execute(new CloseExpiredSubscriptionsUseCase.Input(AUDIT_ACTOR));

        assertThat(result.closedSubscriptions())
            .hasSize(1)
            .extracting(SubscriptionEntity::getStatus)
            .containsExactly(SubscriptionEntity.Status.CLOSED);
    }

    @Test
    void should_close_legacy_subscription_with_apiId_only() {
        // Legacy subscriptions may have apiId set but referenceId/referenceType null
        var now = Instant.now();
        givenExistingSubscriptions(
            List.of(
                SubscriptionFixtures.aSubscription()
                    .toBuilder()
                    .id("s-legacy")
                    .apiId("api1")
                    .referenceId(null)
                    .referenceType(null)
                    .planId("plan1")
                    .applicationId("app1")
                    .status(SubscriptionEntity.Status.ACCEPTED)
                    .endingAt(now.minusSeconds(30).atZone(ZoneId.systemDefault()))
                    .build()
            )
        );

        var result = usecase.execute(new CloseExpiredSubscriptionsUseCase.Input(AUDIT_ACTOR));

        assertThat(result.closedSubscriptions())
            .hasSize(1)
            .extracting(SubscriptionEntity::getStatus)
            .containsExactly(SubscriptionEntity.Status.CLOSED);
    }

    @Test
    void should_do_nothing_when_no_subscription_to_close() {
        // Given
        var now = Instant.now();
        givenExistingSubscriptions(
            List.of(
                SubscriptionFixtures.aSubscription()
                    .toBuilder()
                    .id("s1")
                    .apiId("api1")
                    .referenceId("api1")
                    .referenceType(SubscriptionReferenceType.API)
                    .planId("plan1")
                    .applicationId("app1")
                    .status(SubscriptionEntity.Status.ACCEPTED)
                    .endingAt(now.plusSeconds(30).atZone(ZoneId.systemDefault()))
                    .build(),
                SubscriptionFixtures.aSubscription()
                    .toBuilder()
                    .id("s2")
                    .apiId("api2")
                    .referenceId("api2")
                    .referenceType(SubscriptionReferenceType.API)
                    .planId("plan2")
                    .applicationId("app2")
                    .status(SubscriptionEntity.Status.ACCEPTED)
                    .endingAt(now.plusSeconds(30).atZone(ZoneId.systemDefault()))
                    .build()
            )
        );

        // When
        var result = usecase.execute(new CloseExpiredSubscriptionsUseCase.Input(AUDIT_ACTOR));

        // Then
        assertThat(result.closedSubscriptions()).isEmpty();
        assertThat(auditCrudServiceInMemory.storage()).isEmpty();
    }

    private void givenExistingEnvironments(List<Environment> environments) {
        environmentCrudService.initWith(environments);
    }

    private void givenExistingApis(List<Api> apis) {
        apiCrudService.initWith(apis);
    }

    private void givenExistingPlans(List<Plan> plans) {
        planCrudService.initWith(plans);
    }

    private void givenExistingApplication(List<BaseApplicationEntity> applications) {
        applicationCrudService.initWith(applications);
    }

    private void givenExistingApiProducts(List<ApiProduct> apiProducts) {
        apiProductCrudService.initWith(apiProducts);
    }

    private void givenExistingSubscriptions(List<SubscriptionEntity> subscriptions) {
        subscriptionCrudService.initWith(subscriptions);
    }
}
