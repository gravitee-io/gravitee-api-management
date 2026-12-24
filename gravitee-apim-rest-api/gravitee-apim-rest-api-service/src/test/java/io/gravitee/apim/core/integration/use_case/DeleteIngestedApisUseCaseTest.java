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

import static fixtures.core.model.MembershipFixtures.anApplicationPrimaryOwnerUserMembership;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import fixtures.ApplicationModelFixtures;
import fixtures.core.model.ApiFixtures;
import fixtures.core.model.AuditInfoFixtures;
import fixtures.core.model.MembershipFixtures;
import fixtures.core.model.MetadataFixtures;
import fixtures.core.model.PageFixture;
import fixtures.core.model.PlanFixtures;
import fixtures.core.model.SubscriptionFixtures;
import fixtures.core.model.SubscriptionFormFixtures;
import inmemory.ApiCategoryQueryServiceInMemory;
import inmemory.ApiCrudServiceInMemory;
import inmemory.ApiKeyCrudServiceInMemory;
import inmemory.ApiKeyQueryServiceInMemory;
import inmemory.ApiMetadataQueryServiceInMemory;
import inmemory.ApiQueryServiceInMemory;
import inmemory.ApplicationCrudServiceInMemory;
import inmemory.AuditCrudServiceInMemory;
import inmemory.FederatedSubscriptionStatusCrudServiceInMemory;
import inmemory.GroupQueryServiceInMemory;
import inmemory.InMemoryAlternative;
import inmemory.IndexerInMemory;
import inmemory.IntegrationAgentInMemory;
import inmemory.IntegrationCrudServiceInMemory;
import inmemory.MembershipCrudServiceInMemory;
import inmemory.MembershipQueryServiceInMemory;
import inmemory.MetadataCrudServiceInMemory;
import inmemory.PageCrudServiceInMemory;
import inmemory.PageQueryServiceInMemory;
import inmemory.PageRevisionCrudServiceInMemory;
import inmemory.PageSourceDomainServiceInMemory;
import inmemory.PlanCrudServiceInMemory;
import inmemory.PlanQueryServiceInMemory;
import inmemory.RoleQueryServiceInMemory;
import inmemory.SubscriptionCrudServiceInMemory;
import inmemory.SubscriptionFormCrudServiceInMemory;
import inmemory.SubscriptionFormQueryServiceInMemory;
import inmemory.SubscriptionQueryServiceInMemory;
import inmemory.TriggerNotificationDomainServiceInMemory;
import inmemory.UserCrudServiceInMemory;
import io.gravitee.apim.core.api.domain_service.ApiIndexerDomainService;
import io.gravitee.apim.core.api.domain_service.ApiMetadataDecoderDomainService;
import io.gravitee.apim.core.api.domain_service.ApiMetadataDomainService;
import io.gravitee.apim.core.api.model.Api;
import io.gravitee.apim.core.api_key.domain_service.RevokeApiKeyDomainService;
import io.gravitee.apim.core.audit.domain_service.AuditDomainService;
import io.gravitee.apim.core.audit.model.AuditEntity;
import io.gravitee.apim.core.audit.model.event.ApiAuditEvent;
import io.gravitee.apim.core.audit.model.event.SubscriptionAuditEvent;
import io.gravitee.apim.core.documentation.domain_service.ApiDocumentationDomainService;
import io.gravitee.apim.core.documentation.domain_service.DeleteApiDocumentationDomainService;
import io.gravitee.apim.core.documentation.domain_service.UpdateApiDocumentationDomainService;
import io.gravitee.apim.core.exception.ValidationDomainException;
import io.gravitee.apim.core.federated_subscription_status.domain_service.ClosedByProviderAccessDomainService;
import io.gravitee.apim.core.federated_subscription_status.domain_service.DeletionWarningDomainService;
import io.gravitee.apim.core.integration.service_provider.IntegrationAgent;
import io.gravitee.apim.core.membership.domain_service.ApiPrimaryOwnerDomainService;
import io.gravitee.apim.core.membership.domain_service.ApplicationPrimaryOwnerDomainService;
import io.gravitee.apim.core.membership.domain_service.DeleteMembershipDomainService;
import io.gravitee.apim.core.membership.model.Membership;
import io.gravitee.apim.core.membership.model.PrimaryOwnerEntity;
import io.gravitee.apim.core.membership.model.Role;
import io.gravitee.apim.core.plan.domain_service.DeletePlanDomainService;
import io.gravitee.apim.core.search.model.IndexableApi;
import io.gravitee.apim.core.subscription.domain_service.CloseSubscriptionDomainService;
import io.gravitee.apim.core.subscription.domain_service.DeleteSubscriptionDomainService;
import io.gravitee.apim.core.subscription.domain_service.FederatedSubscriptionsClosureDomainService;
import io.gravitee.apim.core.subscription.domain_service.RejectSubscriptionDomainService;
import io.gravitee.apim.core.subscription.model.FederatedAccessRequest;
import io.gravitee.apim.core.subscription.model.SubscriptionEntity;
import io.gravitee.apim.core.subscription.service_provider.FederatedSubscribeLeftoverWatch;
import io.gravitee.apim.core.subscription_form.domain_service.RemoveApiFromSubscriptionFormDomainService;
import io.gravitee.apim.core.subscription_form.model.SubscriptionForm;
import io.gravitee.apim.core.user.model.BaseUserEntity;
import io.gravitee.apim.infra.json.jackson.JacksonJsonDiffProcessor;
import io.gravitee.apim.infra.template.FreemarkerTemplateProcessor;
import io.gravitee.common.utils.TimeProvider;
import io.gravitee.rest.api.service.common.UuidString;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class DeleteIngestedApisUseCaseTest {

    private static final Instant INSTANT_NOW = Instant.parse("2023-10-22T10:15:30Z");
    private static final String INTEGRATION_ID = "integration-id";
    private static final String ORGANIZATION_ID = "organization-id";
    private static final String USER_ID = "user-id";
    private static final String ENVIRONMENT_ID = "environment-id";
    private static final String MY_API = "my-api";
    private static final String APPLICATION_ID = "application-id";

    PlanCrudServiceInMemory planCrudService = new PlanCrudServiceInMemory();
    PlanQueryServiceInMemory planQueryService = new PlanQueryServiceInMemory(planCrudService);
    SubscriptionCrudServiceInMemory subscriptionCrudService = new SubscriptionCrudServiceInMemory();
    SubscriptionQueryServiceInMemory subscriptionQueryService = new SubscriptionQueryServiceInMemory(subscriptionCrudService);
    ApplicationCrudServiceInMemory applicationService = new ApplicationCrudServiceInMemory();
    AuditCrudServiceInMemory auditCrudService = new AuditCrudServiceInMemory();
    UserCrudServiceInMemory userCrudService = new UserCrudServiceInMemory();
    PageCrudServiceInMemory pageCrudService = new PageCrudServiceInMemory();
    PageQueryServiceInMemory pageQueryService = new PageQueryServiceInMemory(pageCrudService);
    PageRevisionCrudServiceInMemory pageRevisionCrudServiceInMemory = new PageRevisionCrudServiceInMemory();
    IndexerInMemory indexer = new IndexerInMemory();
    TriggerNotificationDomainServiceInMemory triggerNotificationDomainServiceInMemory = new TriggerNotificationDomainServiceInMemory();
    ApiKeyCrudServiceInMemory apiKeyCrudServiceInMemory = new ApiKeyCrudServiceInMemory();
    ApiKeyQueryServiceInMemory apiKeyQueryServiceInMemory = new ApiKeyQueryServiceInMemory(apiKeyCrudServiceInMemory);
    String apiWhoseDeletionFails;
    ApiCrudServiceInMemory apiCrudServiceInMemory = new ApiCrudServiceInMemory() {
        @Override
        public void delete(String id) {
            if (id.equals(apiWhoseDeletionFails)) {
                throw new IllegalStateException("API deletion failed");
            }
            super.delete(id);
        }
    };
    List<SubscriptionEntity> endedWatches = new ArrayList<>();
    ApiQueryServiceInMemory apiQueryServiceInMemory = new ApiQueryServiceInMemory(apiCrudServiceInMemory);
    MetadataCrudServiceInMemory metadataCrudServiceInMemory = new MetadataCrudServiceInMemory();
    ApiMetadataQueryServiceInMemory apiMetadataQueryServiceInMemory = new ApiMetadataQueryServiceInMemory(metadataCrudServiceInMemory);
    MembershipCrudServiceInMemory membershipCrudServiceInMemory = new MembershipCrudServiceInMemory();
    MembershipQueryServiceInMemory membershipQueryServiceInMemory = new MembershipQueryServiceInMemory(membershipCrudServiceInMemory);
    RoleQueryServiceInMemory roleQueryServiceInMemory = new RoleQueryServiceInMemory();
    GroupQueryServiceInMemory groupQueryServiceInMemory = new GroupQueryServiceInMemory();
    ApiCategoryQueryServiceInMemory apiCategoryQueryServiceInMemory = new ApiCategoryQueryServiceInMemory();
    SubscriptionFormCrudServiceInMemory subscriptionFormCrudService = new SubscriptionFormCrudServiceInMemory();
    SubscriptionFormQueryServiceInMemory subscriptionFormQueryService = new SubscriptionFormQueryServiceInMemory();

    IntegrationAgentInMemory integrationAgent = new IntegrationAgentInMemory();

    private DeleteIngestedApisUseCase useCase;

    @BeforeEach
    public void setUp() {
        var auditDomainService = new AuditDomainService(auditCrudService, userCrudService, new JacksonJsonDiffProcessor());
        var revokeApiKeyDomainService = new RevokeApiKeyDomainService(
            apiKeyCrudServiceInMemory,
            apiKeyQueryServiceInMemory,
            subscriptionCrudService,
            auditDomainService,
            triggerNotificationDomainServiceInMemory
        );
        var applicationPrimaryOwnerDomainService = new ApplicationPrimaryOwnerDomainService(
            groupQueryServiceInMemory,
            membershipQueryServiceInMemory,
            roleQueryServiceInMemory,
            userCrudService
        );
        var rejectSubscriptionDomainService = new RejectSubscriptionDomainService(
            subscriptionCrudService,
            auditDomainService,
            triggerNotificationDomainServiceInMemory,
            userCrudService,
            applicationPrimaryOwnerDomainService
        );
        var closeSubscriptionDomainService = new CloseSubscriptionDomainService(
            subscriptionCrudService,
            applicationService,
            auditDomainService,
            triggerNotificationDomainServiceInMemory,
            rejectSubscriptionDomainService,
            revokeApiKeyDomainService,
            apiCrudServiceInMemory,
            integrationAgent
        );
        closeSubscriptionDomainService.setDeletionWarningDomainService(
            new DeletionWarningDomainService(
                subscriptionCrudService,
                subscriptionQueryService,
                apiCrudServiceInMemory,
                new IntegrationCrudServiceInMemory(),
                planCrudService,
                new FederatedSubscriptionStatusCrudServiceInMemory()
            )
        );
        var federatedSubscriptionsClosureDomainService = new FederatedSubscriptionsClosureDomainService(
            subscriptionCrudService,
            apiCrudServiceInMemory,
            new IntegrationCrudServiceInMemory(),
            integrationAgent,
            closeSubscriptionDomainService,
            new FederatedSubscribeLeftoverWatch() {
                @Override
                public void watchRejectedAfterSubscribe(SubscriptionEntity rejected) {}

                @Override
                public void endWatch(SubscriptionEntity leftover) {
                    endedWatches.add(leftover);
                }
            },
            new ClosedByProviderAccessDomainService(new FederatedSubscriptionStatusCrudServiceInMemory(), auditDomainService)
        );
        var deleteSubscriptionDomainService = new DeleteSubscriptionDomainService(
            subscriptionCrudService,
            auditDomainService,
            new FederatedSubscriptionStatusCrudServiceInMemory()
        );
        var deletePlanDomainService = new DeletePlanDomainService(
            planCrudService,
            subscriptionQueryService,
            auditDomainService,
            new inmemory.KafkaPortRangeCrudServiceInMemory()
        );
        var updateApiDocumentationService = new UpdateApiDocumentationDomainService(
            pageCrudService,
            pageRevisionCrudServiceInMemory,
            auditDomainService,
            indexer,
            new PageSourceDomainServiceInMemory()
        );
        var deleteApiDocumentationDomainService = new DeleteApiDocumentationDomainService(
            pageCrudService,
            pageQueryService,
            auditDomainService,
            updateApiDocumentationService,
            planQueryService,
            indexer,
            new ApiDocumentationDomainService(pageQueryService, planQueryService)
        );
        var apiMetadataDomainService = new ApiMetadataDomainService(
            metadataCrudServiceInMemory,
            apiMetadataQueryServiceInMemory,
            auditDomainService
        );
        var deleteMembershipDomainService = new DeleteMembershipDomainService(
            membershipQueryServiceInMemory,
            membershipCrudServiceInMemory,
            auditDomainService
        );
        var templateProcessor = new FreemarkerTemplateProcessor();
        var apiMetadataDecoderDomainService = new ApiMetadataDecoderDomainService(apiMetadataQueryServiceInMemory, templateProcessor);
        var apiPrimaryOwnerDomainService = new ApiPrimaryOwnerDomainService(
            auditDomainService,
            groupQueryServiceInMemory,
            membershipCrudServiceInMemory,
            membershipQueryServiceInMemory,
            roleQueryServiceInMemory,
            userCrudService
        );
        var apiIndexerDomainService = new ApiIndexerDomainService(
            apiMetadataDecoderDomainService,
            apiPrimaryOwnerDomainService,
            apiCategoryQueryServiceInMemory,
            indexer
        );

        useCase = new DeleteIngestedApisUseCase(
            apiQueryServiceInMemory,
            planQueryService,
            subscriptionQueryService,
            federatedSubscriptionsClosureDomainService,
            deleteSubscriptionDomainService,
            deletePlanDomainService,
            pageQueryService,
            deleteApiDocumentationDomainService,
            auditDomainService,
            apiMetadataDomainService,
            deleteMembershipDomainService,
            apiCrudServiceInMemory,
            apiIndexerDomainService,
            new RemoveApiFromSubscriptionFormDomainService(subscriptionFormQueryService, subscriptionFormCrudService)
        );
        initializePrimaryOwnerData();
    }

    @AfterEach
    void tearDown() {
        Stream.of(
            planCrudService,
            planQueryService,
            subscriptionCrudService,
            subscriptionQueryService,
            applicationService,
            auditCrudService,
            userCrudService,
            pageCrudService,
            pageQueryService,
            pageRevisionCrudServiceInMemory,
            indexer,
            apiKeyCrudServiceInMemory,
            apiKeyQueryServiceInMemory,
            apiCrudServiceInMemory,
            apiQueryServiceInMemory,
            metadataCrudServiceInMemory,
            apiMetadataQueryServiceInMemory,
            membershipCrudServiceInMemory,
            membershipQueryServiceInMemory,
            roleQueryServiceInMemory,
            groupQueryServiceInMemory,
            apiCategoryQueryServiceInMemory,
            subscriptionFormCrudService,
            subscriptionFormQueryService
        ).forEach(InMemoryAlternative::reset);
    }

    @AfterAll
    static void afterAll() {
        UuidString.reset();
        TimeProvider.overrideClock(Clock.systemDefaultZone());
    }

    @BeforeAll
    static void beforeAll() {
        UuidString.overrideGenerator(() -> "generated-id");
        TimeProvider.overrideClock(Clock.fixed(INSTANT_NOW, ZoneId.systemDefault()));
    }

    @ParameterizedTest
    @EnumSource(value = Api.ApiLifecycleState.class, mode = EnumSource.Mode.EXCLUDE, names = { "PUBLISHED" })
    public void should_delete_all_apis_except_published_one(Api.ApiLifecycleState apiLifecycleState) {
        //given
        apiCrudServiceInMemory.initWith(List.of(ApiFixtures.aFederatedApi().toBuilder().apiLifecycleState(apiLifecycleState).build()));
        var auditInfo = AuditInfoFixtures.anAuditInfo(ORGANIZATION_ID, ENVIRONMENT_ID, USER_ID);
        var input = DeleteIngestedApisUseCase.Input.builder().integrationId(INTEGRATION_ID).auditInfo(auditInfo).build();

        //when
        var output = useCase.execute(input);

        //then
        SoftAssertions.assertSoftly(softly -> {
            softly.assertThat(apiCrudServiceInMemory.storage()).isNotNull().isEmpty();
            softly.assertThat(output.deleted()).isEqualTo(1);
            softly.assertThat(output.skipped()).isEmpty();
            softly.assertThat(output.failed()).isEmpty();
        });
    }

    @Test
    public void should_remove_the_deleted_api_from_its_subscription_form() {
        //given
        var api = ApiFixtures.aFederatedApi().toBuilder().apiLifecycleState(Api.ApiLifecycleState.UNPUBLISHED).build();
        apiCrudServiceInMemory.initWith(List.of(api));
        var form = SubscriptionFormFixtures.aSubscriptionFormBuilder()
            .environmentId(api.getEnvironmentId())
            .apiIds(List.of(api.getId(), "other-api"))
            .build();
        subscriptionFormQueryService.initWith(List.of(form));
        subscriptionFormCrudService.initWith(List.of(form));
        var auditInfo = AuditInfoFixtures.anAuditInfo(ORGANIZATION_ID, ENVIRONMENT_ID, USER_ID);
        var input = DeleteIngestedApisUseCase.Input.builder().integrationId(INTEGRATION_ID).auditInfo(auditInfo).build();

        //when
        useCase.execute(input);

        //then
        assertThat(subscriptionFormCrudService.storage())
            .singleElement()
            .extracting(SubscriptionForm::getApiIds)
            .isEqualTo(List.of("other-api"));
    }

    @Test
    void should_not_delete_the_apis_of_another_environment() {
        apiCrudServiceInMemory.initWith(
            List.of(
                ApiFixtures.aFederatedApi()
                    .toBuilder()
                    .environmentId("another-environment-id")
                    .apiLifecycleState(Api.ApiLifecycleState.UNPUBLISHED)
                    .build()
            )
        );
        var auditInfo = AuditInfoFixtures.anAuditInfo(ORGANIZATION_ID, ENVIRONMENT_ID, USER_ID);

        var output = useCase.execute(DeleteIngestedApisUseCase.Input.builder().integrationId(INTEGRATION_ID).auditInfo(auditInfo).build());

        assertThat(output.deleted()).isZero();
        assertThat(apiCrudServiceInMemory.storage()).hasSize(1);
    }

    @Test
    public void should_not_delete_published_api() {
        //given
        apiCrudServiceInMemory.initWith(List.of(ApiFixtures.aFederatedApi()));
        var auditInfo = AuditInfoFixtures.anAuditInfo(ORGANIZATION_ID, ENVIRONMENT_ID, USER_ID);
        var input = DeleteIngestedApisUseCase.Input.builder().integrationId(INTEGRATION_ID).auditInfo(auditInfo).build();

        //when
        var output = useCase.execute(input);

        //then
        SoftAssertions.assertSoftly(softly -> {
            softly
                .assertThat(apiCrudServiceInMemory.storage())
                .hasSize(1)
                .extracting(Api::getApiLifecycleState)
                .containsExactly(Api.ApiLifecycleState.PUBLISHED);
            softly.assertThat(output.deleted()).isEqualTo(0);
            softly
                .assertThat(output.skipped())
                .containsExactly(
                    new DeleteIngestedApisUseCase.NotDeleted(MY_API, ApiFixtures.aFederatedApi().getName(), "The API is published")
                );
            softly.assertThat(output.failed()).isEmpty();
        });
    }

    @Test
    void should_correctly_count_errors() {
        //given
        apiCrudServiceInMemory.initWith(List.of(ApiFixtures.aFederatedApi().toBuilder().apiLifecycleState(null).build()));
        var auditInfo = AuditInfoFixtures.anAuditInfo(ORGANIZATION_ID, ENVIRONMENT_ID, USER_ID);
        var input = DeleteIngestedApisUseCase.Input.builder().integrationId(INTEGRATION_ID).auditInfo(auditInfo).build();

        //when
        var output = useCase.execute(input);

        //then
        SoftAssertions.assertSoftly(softly -> {
            softly.assertThat(output.deleted()).isEqualTo(0);
            softly.assertThat(output.skipped()).isEmpty();
            softly.assertThat(output.failed()).hasSize(1);
        });
    }

    @ParameterizedTest
    @EnumSource(value = SubscriptionEntity.Status.class, mode = EnumSource.Mode.INCLUDE, names = { "ACCEPTED", "PAUSED" })
    public void should_close_active_subscriptions(SubscriptionEntity.Status subscriptionStatus) {
        var activeSubscription = SubscriptionFixtures.aSubscription()
            .toBuilder()
            .apiId(MY_API)
            .referenceId(MY_API)
            .planId("federated")
            .status(subscriptionStatus)
            .build();
        subscriptionCrudService.initWith(List.of(activeSubscription));

        apiCrudServiceInMemory.initWith(
            List.of(ApiFixtures.aFederatedApi().toBuilder().apiLifecycleState(Api.ApiLifecycleState.UNPUBLISHED).build())
        );
        planCrudService.initWith(List.of(PlanFixtures.aFederatedPlan()));
        applicationService.initWith(List.of(ApplicationModelFixtures.anApplicationEntity().toBuilder().id("application-id").build()));
        var auditInfo = AuditInfoFixtures.anAuditInfo(ORGANIZATION_ID, ENVIRONMENT_ID, USER_ID);
        var input = DeleteIngestedApisUseCase.Input.builder().integrationId(INTEGRATION_ID).auditInfo(auditInfo).build();

        //when
        useCase.execute(input);

        //then
        assertThat(auditCrudService.storage())
            .usingRecursiveFieldByFieldElementComparatorIgnoringFields("patch", "createdAt")
            .contains(
                AuditEntity.builder()
                    .id("generated-id")
                    .organizationId(ORGANIZATION_ID)
                    .environmentId(ENVIRONMENT_ID)
                    .referenceType(AuditEntity.AuditReferenceType.API)
                    .referenceId(MY_API)
                    .user(USER_ID)
                    .event(SubscriptionAuditEvent.SUBSCRIPTION_CLOSED.name())
                    .properties(Map.of("APPLICATION", "application-id"))
                    .build()
            );
    }

    @Test
    void should_delete_nothing_while_a_federated_close_cannot_be_confirmed() {
        var api = givenExistingApi(ApiFixtures.aFederatedApi().toBuilder().apiLifecycleState(Api.ApiLifecycleState.UNPUBLISHED).build());
        subscriptionCrudService.initWith(
            List.of(
                SubscriptionFixtures.aSubscription()
                    .toBuilder()
                    .apiId(api.getId())
                    .referenceId(api.getId())
                    .planId("federated")
                    .status(SubscriptionEntity.Status.ACCEPTED)
                    .build()
            )
        );
        planCrudService.initWith(List.of(PlanFixtures.aFederatedPlan()));
        integrationAgent.configureAgentFor(INTEGRATION_ID, IntegrationAgent.Status.DISCONNECTED);
        var auditInfo = AuditInfoFixtures.anAuditInfo(ORGANIZATION_ID, ENVIRONMENT_ID, USER_ID);

        var throwable = catchThrowable(() ->
            useCase.execute(DeleteIngestedApisUseCase.Input.builder().integrationId(INTEGRATION_ID).auditInfo(auditInfo).build())
        );

        assertThat(throwable).isInstanceOf(ValidationDomainException.class).hasMessageContaining("the agent is not connected");
        assertThat(subscriptionCrudService.storage())
            .extracting(SubscriptionEntity::getStatus)
            .containsExactly(SubscriptionEntity.Status.ACCEPTED);
        assertThat(apiCrudServiceInMemory.storage()).hasSize(1);
    }

    @Test
    void should_close_in_gravitee_only_and_delete_when_the_agent_is_offline_and_the_caller_acknowledged() {
        var api = givenAnApiWithAFederatedSubscriptionWhileTheAgentIsOffline();
        var auditInfo = AuditInfoFixtures.anAuditInfo(ORGANIZATION_ID, ENVIRONMENT_ID, USER_ID);

        var output = useCase.execute(
            DeleteIngestedApisUseCase.Input.builder()
                .integrationId(INTEGRATION_ID)
                .auditInfo(auditInfo)
                .closeInGraviteeOnly(true)
                .acknowledged(true)
                .build()
        );

        assertThat(output.deletionWarning().accessRequestsToRemove())
            .extracting(FederatedAccessRequest::subscriptionId)
            .containsExactly(SubscriptionFixtures.aSubscription().getId());
        assertThat(apiCrudServiceInMemory.storage()).extracting(Api::getId).doesNotContain(api.getId());
        assertThat(subscriptionCrudService.storage()).isEmpty();
    }

    @Test
    void should_delete_nothing_when_closing_in_gravitee_only_without_the_acknowledgement() {
        givenAnApiWithAFederatedSubscriptionWhileTheAgentIsOffline();
        var auditInfo = AuditInfoFixtures.anAuditInfo(ORGANIZATION_ID, ENVIRONMENT_ID, USER_ID);

        var throwable = catchThrowable(() ->
            useCase.execute(
                DeleteIngestedApisUseCase.Input.builder()
                    .integrationId(INTEGRATION_ID)
                    .auditInfo(auditInfo)
                    .closeInGraviteeOnly(true)
                    .build()
            )
        );

        assertThat(throwable).isInstanceOf(ValidationDomainException.class).hasMessageContaining("Access at the provider may remain");
        assertThat(subscriptionCrudService.storage())
            .extracting(SubscriptionEntity::getStatus)
            .containsExactly(SubscriptionEntity.Status.ACCEPTED);
        assertThat(apiCrudServiceInMemory.storage()).hasSize(1);
    }

    private Api givenAnApiWithAFederatedSubscriptionWhileTheAgentIsOffline() {
        var api = givenExistingApi(ApiFixtures.aFederatedApi().toBuilder().apiLifecycleState(Api.ApiLifecycleState.UNPUBLISHED).build());
        subscriptionCrudService.initWith(
            List.of(
                SubscriptionFixtures.aSubscription()
                    .toBuilder()
                    .apiId(api.getId())
                    .referenceId(api.getId())
                    .planId("federated")
                    .status(SubscriptionEntity.Status.ACCEPTED)
                    .build()
            )
        );
        planCrudService.initWith(List.of(PlanFixtures.aFederatedPlan()));
        integrationAgent.configureAgentFor(INTEGRATION_ID, IntegrationAgent.Status.DISCONNECTED);
        return api;
    }

    @Test
    void should_refuse_deleting_a_pending_subscription_whose_subscribe_was_sent_without_the_acknowledgement() {
        var api = givenExistingApi(ApiFixtures.aFederatedApi().toBuilder().apiLifecycleState(Api.ApiLifecycleState.UNPUBLISHED).build());
        subscriptionCrudService.initWith(
            List.of(
                SubscriptionFixtures.aSubscription()
                    .toBuilder()
                    .apiId(api.getId())
                    .referenceId(api.getId())
                    .planId("federated")
                    .status(SubscriptionEntity.Status.PENDING)
                    .metadata(Map.of("subscribeCommandSentAt", "1"))
                    .build()
            )
        );
        planCrudService.initWith(List.of(PlanFixtures.aFederatedPlan()));
        var auditInfo = AuditInfoFixtures.anAuditInfo(ORGANIZATION_ID, ENVIRONMENT_ID, USER_ID);

        var throwable = catchThrowable(() ->
            useCase.execute(DeleteIngestedApisUseCase.Input.builder().integrationId(INTEGRATION_ID).auditInfo(auditInfo).build())
        );

        assertThat(throwable).isInstanceOf(ValidationDomainException.class).hasMessageContaining("Access at the provider may remain");
        assertThat(subscriptionCrudService.storage())
            .extracting(SubscriptionEntity::getStatus)
            .containsExactly(SubscriptionEntity.Status.PENDING);
        assertThat(auditCrudService.storage())
            .extracting(AuditEntity::getEvent)
            .doesNotContain(SubscriptionAuditEvent.SUBSCRIPTION_LEFTOVER_ACKNOWLEDGED.name());
    }

    @Test
    void should_leave_the_subscriptions_of_a_published_api_untouched() {
        var api = givenExistingApi(ApiFixtures.aFederatedApi().toBuilder().apiLifecycleState(Api.ApiLifecycleState.PUBLISHED).build());
        subscriptionCrudService.initWith(
            List.of(
                SubscriptionFixtures.aSubscription()
                    .toBuilder()
                    .apiId(api.getId())
                    .referenceId(api.getId())
                    .planId("federated")
                    .status(SubscriptionEntity.Status.ACCEPTED)
                    .build()
            )
        );
        planCrudService.initWith(List.of(PlanFixtures.aFederatedPlan()));
        var auditInfo = AuditInfoFixtures.anAuditInfo(ORGANIZATION_ID, ENVIRONMENT_ID, USER_ID);

        useCase.execute(DeleteIngestedApisUseCase.Input.builder().integrationId(INTEGRATION_ID).auditInfo(auditInfo).build());

        assertThat(subscriptionCrudService.storage())
            .extracting(SubscriptionEntity::getStatus)
            .containsExactly(SubscriptionEntity.Status.ACCEPTED);
    }

    @Test
    void should_delete_the_other_apis_when_one_deletion_fails() {
        var unpublished = ApiFixtures.aFederatedApi().toBuilder().apiLifecycleState(Api.ApiLifecycleState.UNPUBLISHED);
        apiCrudServiceInMemory.initWith(List.of(unpublished.id("api-1").build(), unpublished.id("api-2").build()));
        apiWhoseDeletionFails = "api-1";
        var auditInfo = AuditInfoFixtures.anAuditInfo(ORGANIZATION_ID, ENVIRONMENT_ID, USER_ID);

        var output = useCase.execute(DeleteIngestedApisUseCase.Input.builder().integrationId(INTEGRATION_ID).auditInfo(auditInfo).build());

        assertThat(output.deleted()).isOne();
        assertThat(output.failed()).extracting(DeleteIngestedApisUseCase.NotDeleted::id).containsExactly("api-1");
        assertThat(apiCrudServiceInMemory.storage()).extracting(Api::getId).containsExactly("api-1");
    }

    @Test
    void should_keep_watching_the_leftovers_of_an_api_whose_deletion_fails() {
        var api = givenExistingApi(ApiFixtures.aFederatedApi().toBuilder().apiLifecycleState(Api.ApiLifecycleState.UNPUBLISHED).build());
        subscriptionCrudService.initWith(
            List.of(
                SubscriptionFixtures.aSubscription()
                    .toBuilder()
                    .apiId(api.getId())
                    .referenceId(api.getId())
                    .planId("federated")
                    .status(SubscriptionEntity.Status.CLOSED)
                    .metadata(Map.of("closedInGraviteeOnly", "true"))
                    .build()
            )
        );
        planCrudService.initWith(List.of(PlanFixtures.aFederatedPlan()));
        apiWhoseDeletionFails = api.getId();
        var auditInfo = AuditInfoFixtures.anAuditInfo(ORGANIZATION_ID, ENVIRONMENT_ID, USER_ID);

        var output = useCase.execute(
            DeleteIngestedApisUseCase.Input.builder().integrationId(INTEGRATION_ID).auditInfo(auditInfo).acknowledged(true).build()
        );

        assertThat(output.failed()).containsExactly(
            new DeleteIngestedApisUseCase.NotDeleted(api.getId(), api.getName(), "API deletion failed")
        );
        assertThat(endedWatches).isEmpty();
        assertThat(auditCrudService.storage())
            .extracting(AuditEntity::getEvent)
            .doesNotContain(SubscriptionAuditEvent.SUBSCRIPTION_LEFTOVER_ACKNOWLEDGED.name());
    }

    @Test
    void should_return_the_warning_on_the_broker_username_even_when_its_message_vpns_are_unknown() {
        var api = givenExistingApi(ApiFixtures.aFederatedApi().toBuilder().apiLifecycleState(Api.ApiLifecycleState.UNPUBLISHED).build());
        subscriptionCrudService.initWith(
            List.of(
                SubscriptionFixtures.aSubscription()
                    .toBuilder()
                    .apiId(api.getId())
                    .referenceId(api.getId())
                    .planId("federated")
                    .status(SubscriptionEntity.Status.ACCEPTED)
                    .federatedMtlsCommonName("client.example.com")
                    .build()
            )
        );
        planCrudService.initWith(List.of(PlanFixtures.aFederatedPlan()));
        applicationService.initWith(List.of(ApplicationModelFixtures.anApplicationEntity().toBuilder().id("application-id").build()));

        var output = useCase.execute(
            DeleteIngestedApisUseCase.Input.builder()
                .integrationId(INTEGRATION_ID)
                .auditInfo(AuditInfoFixtures.anAuditInfo(ORGANIZATION_ID, ENVIRONMENT_ID, USER_ID))
                .build()
        );

        assertThat(output.deletionWarning().present()).isTrue();
        assertThat(output.deletionWarning().computed()).isFalse();
    }

    @Test
    void should_delete_a_subscription_closed_in_gravitee_only_only_with_the_acknowledgement() {
        var api = givenExistingApi(ApiFixtures.aFederatedApi().toBuilder().apiLifecycleState(Api.ApiLifecycleState.UNPUBLISHED).build());
        subscriptionCrudService.initWith(
            List.of(
                SubscriptionFixtures.aSubscription()
                    .toBuilder()
                    .apiId(api.getId())
                    .referenceId(api.getId())
                    .planId("federated")
                    .status(SubscriptionEntity.Status.CLOSED)
                    .metadata(Map.of("closedInGraviteeOnly", "true"))
                    .build()
            )
        );
        planCrudService.initWith(List.of(PlanFixtures.aFederatedPlan()));
        var auditInfo = AuditInfoFixtures.anAuditInfo(ORGANIZATION_ID, ENVIRONMENT_ID, USER_ID);
        var input = DeleteIngestedApisUseCase.Input.builder().integrationId(INTEGRATION_ID).auditInfo(auditInfo);

        var throwable = catchThrowable(() -> useCase.execute(input.build()));

        assertThat(throwable).isInstanceOf(ValidationDomainException.class).hasMessageContaining("Access at the provider may remain");
        assertThat(subscriptionCrudService.storage()).hasSize(1);

        var output = useCase.execute(input.acknowledged(true).build());

        assertThat(output.deletionWarning().accessRequestsToRemove())
            .extracting(FederatedAccessRequest::subscriptionId)
            .containsExactly(SubscriptionFixtures.aSubscription().getId());
        assertThat(subscriptionCrudService.storage()).isEmpty();
        assertThat(auditCrudService.storage())
            .extracting(AuditEntity::getEvent)
            .contains(SubscriptionAuditEvent.SUBSCRIPTION_LEFTOVER_ACKNOWLEDGED.name());
        assertThat(endedWatches).extracting(SubscriptionEntity::getId).containsExactly(SubscriptionFixtures.aSubscription().getId());
    }

    @Test
    public void should_delete_all_subscriptions() {
        var api = givenExistingApi(ApiFixtures.aFederatedApi().toBuilder().apiLifecycleState(Api.ApiLifecycleState.UNPUBLISHED).build());
        var allSubscriptions = Stream.of(SubscriptionEntity.Status.values())
            .map(value ->
                SubscriptionFixtures.aSubscription()
                    .toBuilder()
                    .apiId(api.getId())
                    .referenceId(api.getId())
                    .planId("federated")
                    .status(value)
                    .build()
            )
            .toList();
        subscriptionCrudService.initWith(allSubscriptions);
        planCrudService.initWith(List.of(PlanFixtures.aFederatedPlan()));
        applicationService.initWith(List.of(ApplicationModelFixtures.anApplicationEntity().toBuilder().id("application-id").build()));
        var auditInfo = AuditInfoFixtures.anAuditInfo(ORGANIZATION_ID, ENVIRONMENT_ID, USER_ID);
        var input = DeleteIngestedApisUseCase.Input.builder().integrationId(INTEGRATION_ID).auditInfo(auditInfo).build();

        useCase.execute(input);

        assertThat(subscriptionCrudService.storage()).isNotNull().isEmpty();
    }

    @Test
    public void should_delete_plans() {
        apiCrudServiceInMemory.initWith(
            List.of(ApiFixtures.aFederatedApi().toBuilder().apiLifecycleState(Api.ApiLifecycleState.UNPUBLISHED).build())
        );
        planCrudService.initWith(List.of(PlanFixtures.aFederatedPlan()));
        var auditInfo = AuditInfoFixtures.anAuditInfo(ORGANIZATION_ID, ENVIRONMENT_ID, USER_ID);
        var input = DeleteIngestedApisUseCase.Input.builder().integrationId(INTEGRATION_ID).auditInfo(auditInfo).build();

        //when
        useCase.execute(input);

        //then
        assertThat(planCrudService.storage()).isNotNull().isEmpty();
    }

    @Test
    public void should_delete_pages() {
        apiCrudServiceInMemory.initWith(
            List.of(ApiFixtures.aFederatedApi().toBuilder().apiLifecycleState(Api.ApiLifecycleState.UNPUBLISHED).build())
        );
        pageCrudService.initWith(List.of(PageFixture.aPage()));
        var auditInfo = AuditInfoFixtures.anAuditInfo(ORGANIZATION_ID, ENVIRONMENT_ID, USER_ID);
        var input = DeleteIngestedApisUseCase.Input.builder().integrationId(INTEGRATION_ID).auditInfo(auditInfo).build();

        //when
        useCase.execute(input);

        //then
        assertThat(pageCrudService.storage()).isNotNull().isEmpty();
    }

    @Test
    public void should_create_audit_log() {
        //given
        apiCrudServiceInMemory.initWith(
            List.of(ApiFixtures.aFederatedApi().toBuilder().apiLifecycleState(Api.ApiLifecycleState.UNPUBLISHED).build())
        );
        var auditInfo = AuditInfoFixtures.anAuditInfo(ORGANIZATION_ID, ENVIRONMENT_ID, USER_ID);
        var input = DeleteIngestedApisUseCase.Input.builder().integrationId(INTEGRATION_ID).auditInfo(auditInfo).build();

        //when
        useCase.execute(input);

        //then
        assertThat(auditCrudService.storage())
            .usingRecursiveFieldByFieldElementComparatorIgnoringFields("patch")
            .contains(
                AuditEntity.builder()
                    .id("generated-id")
                    .organizationId(ORGANIZATION_ID)
                    .environmentId(ENVIRONMENT_ID)
                    .referenceType(AuditEntity.AuditReferenceType.API)
                    .referenceId(MY_API)
                    .user(USER_ID)
                    .event(ApiAuditEvent.API_DELETED.name())
                    .properties(Map.of())
                    .createdAt(INSTANT_NOW.atZone(ZoneId.systemDefault()))
                    .build()
            );
    }

    @Test
    void should_delete_membership() {
        //given
        apiCrudServiceInMemory.initWith(
            List.of(ApiFixtures.aFederatedApi().toBuilder().apiLifecycleState(Api.ApiLifecycleState.UNPUBLISHED).build())
        );
        membershipCrudServiceInMemory.initWith(List.of(MembershipFixtures.anApiMembership(MY_API)));
        var auditInfo = AuditInfoFixtures.anAuditInfo(ORGANIZATION_ID, ENVIRONMENT_ID, USER_ID);
        var input = DeleteIngestedApisUseCase.Input.builder().integrationId(INTEGRATION_ID).auditInfo(auditInfo).build();

        //when
        useCase.execute(input);

        //then
        assertThat(membershipCrudServiceInMemory.storage()).isNotNull().isEmpty();
    }

    @Test
    void should_delete_api_metadata() {
        //given
        apiCrudServiceInMemory.initWith(
            List.of(ApiFixtures.aFederatedApi().toBuilder().apiLifecycleState(Api.ApiLifecycleState.UNPUBLISHED).build())
        );
        metadataCrudServiceInMemory.initWith(List.of(MetadataFixtures.anApiMetadata(MY_API)));
        var auditInfo = AuditInfoFixtures.anAuditInfo(ORGANIZATION_ID, ENVIRONMENT_ID, USER_ID);
        var input = DeleteIngestedApisUseCase.Input.builder().integrationId(INTEGRATION_ID).auditInfo(auditInfo).build();

        //when
        useCase.execute(input);

        //then
        assertThat(metadataCrudServiceInMemory.storage()).isNotNull().isEmpty();
    }

    @Test
    void should_delete_api_index() {
        var primaryOwner = PrimaryOwnerEntity.builder().id(USER_ID).type(PrimaryOwnerEntity.Type.USER).build();
        var apiToDelete = ApiFixtures.aFederatedApi().toBuilder().apiLifecycleState(Api.ApiLifecycleState.UNPUBLISHED).build();
        var apiToIndex = new IndexableApi(apiToDelete, primaryOwner, null, null);
        indexer.initWith(List.of(apiToIndex));
        apiCrudServiceInMemory.initWith(List.of(apiToDelete));
        var auditInfo = AuditInfoFixtures.anAuditInfo(ORGANIZATION_ID, ENVIRONMENT_ID, USER_ID);
        var input = DeleteIngestedApisUseCase.Input.builder().integrationId(INTEGRATION_ID).auditInfo(auditInfo).build();

        useCase.execute(input);

        assertThat(indexer.storage()).isNotNull().isEmpty();
    }

    private void initializePrimaryOwnerData() {
        roleQueryServiceInMemory.resetSystemRoles(ORGANIZATION_ID);
        membershipCrudServiceInMemory.initWith(
            List.of(
                Membership.builder()
                    .id("member-id")
                    .memberId("my-member-id")
                    .memberType(Membership.Type.USER)
                    .referenceType(Membership.ReferenceType.API)
                    .referenceId(MY_API)
                    .roleId("role-id")
                    .build(),
                anApplicationPrimaryOwnerUserMembership(APPLICATION_ID, USER_ID, ORGANIZATION_ID)
            )
        );

        applicationService.initWith(
            List.of(
                ApplicationModelFixtures.anApplicationEntity()
                    .toBuilder()
                    .id(APPLICATION_ID)
                    .primaryOwner(io.gravitee.rest.api.model.PrimaryOwnerEntity.builder().id(USER_ID).displayName("Jane").build())
                    .build()
            )
        );
        userCrudService.initWith(
            List.of(BaseUserEntity.builder().id(USER_ID).firstname("Jane").lastname("Doe").email("jane.doe@gravitee.io").build())
        );
    }

    private Api givenExistingApi(Api api) {
        apiCrudServiceInMemory.initWith(List.of(api));
        return api;
    }
}
