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

import static fixtures.core.model.AsyncJobFixture.aPendingFederatedApiIngestionJob;
import static fixtures.core.model.RoleFixtures.apiPrimaryOwnerRoleId;
import static io.gravitee.apim.core.metadata.model.Metadata.MetadataFormat.STRING;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.when;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.fasterxml.jackson.databind.ObjectMapper;
import fixtures.ApplicationModelFixtures;
import fixtures.core.model.ApiFixtures;
import fixtures.core.model.IntegrationApiFixtures;
import fixtures.core.model.LicenseFixtures;
import fixtures.core.model.SubscriptionFixtures;
import inmemory.ApiCategoryQueryServiceInMemory;
import inmemory.ApiCrudServiceInMemory;
import inmemory.ApiDefaultAlertsDomainServiceInMemory;
import inmemory.ApiKeyCrudServiceInMemory;
import inmemory.ApiKeyQueryServiceInMemory;
import inmemory.ApiMetadataQueryServiceInMemory;
import inmemory.ApplicationCrudServiceInMemory;
import inmemory.AsyncJobCrudServiceInMemory;
import inmemory.AuditCrudServiceInMemory;
import inmemory.CreateCategoryApiDomainServiceInMemory;
import inmemory.EntrypointPluginQueryServiceInMemory;
import inmemory.FederatedSubscriptionStatusCrudServiceInMemory;
import inmemory.FlowCrudServiceInMemory;
import inmemory.GroupQueryServiceInMemory;
import inmemory.InMemoryAlternative;
import inmemory.IndexerInMemory;
import inmemory.IntegrationAgentInMemory;
import inmemory.IntegrationCrudServiceInMemory;
import inmemory.MembershipCrudServiceInMemory;
import inmemory.MembershipQueryServiceInMemory;
import inmemory.MetadataCrudServiceInMemory;
import inmemory.NotificationConfigCrudServiceInMemory;
import inmemory.PageCrudServiceInMemory;
import inmemory.PageQueryServiceInMemory;
import inmemory.PageRevisionCrudServiceInMemory;
import inmemory.PageSourceDomainServiceInMemory;
import inmemory.ParametersQueryServiceInMemory;
import inmemory.PlanCrudServiceInMemory;
import inmemory.PlanQueryServiceInMemory;
import inmemory.RoleQueryServiceInMemory;
import inmemory.SubscriptionCrudServiceInMemory;
import inmemory.SubscriptionQueryServiceInMemory;
import inmemory.TriggerNotificationDomainServiceInMemory;
import inmemory.UserCrudServiceInMemory;
import inmemory.WorkflowCrudServiceInMemory;
import io.gravitee.apim.core.api.domain_service.ApiIndexerDomainService;
import io.gravitee.apim.core.api.domain_service.ApiMetadataDecoderDomainService;
import io.gravitee.apim.core.api.domain_service.ApiMetadataDomainService;
import io.gravitee.apim.core.api.domain_service.CategoryDomainService;
import io.gravitee.apim.core.api.domain_service.CreateApiDomainService;
import io.gravitee.apim.core.api.domain_service.GroupValidationService;
import io.gravitee.apim.core.api.domain_service.UpdateFederatedApiDomainService;
import io.gravitee.apim.core.api.domain_service.ValidateFederatedApiDomainService;
import io.gravitee.apim.core.api.model.Api;
import io.gravitee.apim.core.api_key.domain_service.RevokeApiKeyDomainService;
import io.gravitee.apim.core.async_job.model.AsyncJob;
import io.gravitee.apim.core.audit.domain_service.AuditDomainService;
import io.gravitee.apim.core.audit.model.AuditEntity;
import io.gravitee.apim.core.audit.model.AuditProperties;
import io.gravitee.apim.core.audit.model.event.ApiAuditEvent;
import io.gravitee.apim.core.audit.model.event.MembershipAuditEvent;
import io.gravitee.apim.core.audit.model.event.PageAuditEvent;
import io.gravitee.apim.core.audit.model.event.PlanAuditEvent;
import io.gravitee.apim.core.audit.model.event.SubscriptionAuditEvent;
import io.gravitee.apim.core.category.domain_service.CreateCategoryApiDomainService;
import io.gravitee.apim.core.documentation.domain_service.ClearIngestedApiDocumentationDomainService;
import io.gravitee.apim.core.documentation.domain_service.CreateApiDocumentationDomainService;
import io.gravitee.apim.core.documentation.domain_service.HomepageDomainService;
import io.gravitee.apim.core.documentation.domain_service.UpdateApiDocumentationDomainService;
import io.gravitee.apim.core.documentation.model.AccessControl;
import io.gravitee.apim.core.documentation.model.Page;
import io.gravitee.apim.core.event.crud_service.EventCrudService;
import io.gravitee.apim.core.event.crud_service.EventLatestCrudService;
import io.gravitee.apim.core.exception.ValidationDomainException;
import io.gravitee.apim.core.flow.domain_service.FlowValidationDomainService;
import io.gravitee.apim.core.group.model.Group;
import io.gravitee.apim.core.integration.exception.IntegrationAgentRefusedException;
import io.gravitee.apim.core.integration.model.Integration;
import io.gravitee.apim.core.integration.model.IntegrationAgentState;
import io.gravitee.apim.core.integration.model.IntegrationApi;
import io.gravitee.apim.core.membership.domain_service.ApiPrimaryOwnerDomainService;
import io.gravitee.apim.core.membership.domain_service.ApiPrimaryOwnerFactory;
import io.gravitee.apim.core.membership.domain_service.ApplicationPrimaryOwnerDomainService;
import io.gravitee.apim.core.membership.model.Membership;
import io.gravitee.apim.core.membership.model.PrimaryOwnerEntity;
import io.gravitee.apim.core.metadata.model.Metadata;
import io.gravitee.apim.core.notification.model.hook.FederatedPlanNotFoundApiHookContext;
import io.gravitee.apim.core.plan.domain_service.CreatePlanDomainService;
import io.gravitee.apim.core.plan.domain_service.DeletePlanDomainService;
import io.gravitee.apim.core.plan.domain_service.PlanValidatorDomainService;
import io.gravitee.apim.core.plan.domain_service.ReorderPlanDomainService;
import io.gravitee.apim.core.plan.domain_service.UpdatePlanDomainService;
import io.gravitee.apim.core.plan.model.Plan;
import io.gravitee.apim.core.policy.domain_service.PolicyValidationDomainService;
import io.gravitee.apim.core.search.model.IndexableApi;
import io.gravitee.apim.core.search.model.IndexablePage;
import io.gravitee.apim.core.subscription.domain_service.CloseSubscriptionDomainService;
import io.gravitee.apim.core.subscription.domain_service.DeleteSubscriptionDomainService;
import io.gravitee.apim.core.subscription.domain_service.RejectSubscriptionDomainService;
import io.gravitee.apim.core.subscription.model.SubscriptionEntity;
import io.gravitee.apim.core.user.model.BaseUserEntity;
import io.gravitee.apim.infra.domain_service.plan.PlanSynchronizationLegacyWrapper;
import io.gravitee.apim.infra.json.jackson.JacksonJsonDiffProcessor;
import io.gravitee.apim.infra.sanitizer.HtmlSanitizerImpl;
import io.gravitee.apim.infra.template.FreemarkerTemplateProcessor;
import io.gravitee.common.utils.TimeProvider;
import io.gravitee.definition.model.DefinitionVersion;
import io.gravitee.definition.model.federation.FederatedApi;
import io.gravitee.definition.model.federation.FederatedPlan;
import io.gravitee.definition.model.v4.ApiType;
import io.gravitee.definition.model.v4.plan.PlanMode;
import io.gravitee.definition.model.v4.plan.PlanSecurity;
import io.gravitee.definition.model.v4.plan.PlanStatus;
import io.gravitee.node.api.license.LicenseManager;
import io.gravitee.repository.management.model.Parameter;
import io.gravitee.repository.management.model.ParameterReferenceType;
import io.gravitee.rest.api.model.context.OriginContext;
import io.gravitee.rest.api.model.parameters.Key;
import io.gravitee.rest.api.model.settings.ApiPrimaryOwnerMode;
import io.gravitee.rest.api.model.v4.plan.GenericPlanEntity;
import io.gravitee.rest.api.model.v4.plan.PlanSecurityType;
import io.gravitee.rest.api.service.common.UuidString;
import io.gravitee.rest.api.service.processor.SynchronizationService;
import io.gravitee.rest.api.service.sanitizer.HtmlSanitizer;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;
import org.assertj.core.api.Assertions;
import org.assertj.core.api.Condition;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.slf4j.LoggerFactory;
import org.springframework.mock.env.MockEnvironment;

class IngestFederatedApisUseCaseTest {

    private static final Instant INSTANT_NOW = Instant.parse("2023-10-22T10:15:30Z");
    private static final Instant UPDATE_TIME = Instant.parse("2023-11-22T10:15:30Z");
    private static final String INGEST_JOB_ID = "job-id";
    private static final String INTEGRATION_ID = "integration-id";
    private static final String ORGANIZATION_ID = "organization-id";
    private static final String ENVIRONMENT_ID = "environment-id";
    private static final String USER_ID = "user-id";
    private static final String APPLICATION_ID = "my-application";
    private static final String API_ID = ENVIRONMENT_ID + INTEGRATION_ID + "asset-uid";

    private static final AsyncJob INGEST_JOB = aPendingFederatedApiIngestionJob()
        .toBuilder()
        .id(INGEST_JOB_ID)
        .sourceId(INTEGRATION_ID)
        .initiatorId(USER_ID)
        .environmentId(ENVIRONMENT_ID)
        .build();

    PolicyValidationDomainService policyValidationDomainService = mock(PolicyValidationDomainService.class);
    CategoryDomainService categoryDomainService = mock(CategoryDomainService.class);
    ApiCrudServiceInMemory apiCrudService = new ApiCrudServiceInMemory();
    AuditCrudServiceInMemory auditCrudService = new AuditCrudServiceInMemory();
    GroupQueryServiceInMemory groupQueryService = new GroupQueryServiceInMemory();
    AsyncJobCrudServiceInMemory asyncJobCrudService = new AsyncJobCrudServiceInMemory();
    IntegrationCrudServiceInMemory integrationCrudService = new IntegrationCrudServiceInMemory();
    MembershipCrudServiceInMemory membershipCrudService = new MembershipCrudServiceInMemory();
    MetadataCrudServiceInMemory metadataCrudService = new MetadataCrudServiceInMemory();
    ApiMetadataQueryServiceInMemory apiMetadataQueryServiceInMemory = new ApiMetadataQueryServiceInMemory(metadataCrudService);
    NotificationConfigCrudServiceInMemory notificationConfigCrudService = new NotificationConfigCrudServiceInMemory();
    ParametersQueryServiceInMemory parametersQueryService = new ParametersQueryServiceInMemory();
    RoleQueryServiceInMemory roleQueryService = new RoleQueryServiceInMemory();
    UserCrudServiceInMemory userCrudService = new UserCrudServiceInMemory();
    WorkflowCrudServiceInMemory workflowCrudService = new WorkflowCrudServiceInMemory();
    LicenseManager licenseManager = mock(LicenseManager.class);
    PlanCrudServiceInMemory planCrudService = spy(new PlanCrudServiceInMemory());
    PlanQueryServiceInMemory planQueryService = new PlanQueryServiceInMemory(planCrudService);
    FlowCrudServiceInMemory flowCrudService = new FlowCrudServiceInMemory();
    SubscriptionCrudServiceInMemory subscriptionCrudService = new SubscriptionCrudServiceInMemory();
    IntegrationAgentInMemory integrationAgent = new IntegrationAgentInMemory();
    SubscriptionQueryServiceInMemory subscriptionQueryService = new SubscriptionQueryServiceInMemory(subscriptionCrudService);
    ApplicationCrudServiceInMemory applicationCrudService = new ApplicationCrudServiceInMemory();

    IndexerInMemory indexer = new IndexerInMemory();
    PageCrudServiceInMemory pageCrudService = new PageCrudServiceInMemory();
    PageQueryServiceInMemory pageQueryServiceInMemory = new PageQueryServiceInMemory(pageCrudService);
    PageRevisionCrudServiceInMemory pageRevisionCrudService = new PageRevisionCrudServiceInMemory();
    TriggerNotificationDomainServiceInMemory triggerNotificationDomainService = new TriggerNotificationDomainServiceInMemory();

    GroupValidationService groupValidationService = new GroupValidationService(groupQueryService);
    ValidateFederatedApiDomainService validateFederatedApiDomainService = spy(
        new ValidateFederatedApiDomainService(groupValidationService, categoryDomainService)
    );
    IngestFederatedApisUseCase useCase;
    CloseSubscriptionDomainService closeSubscriptionDomainService;
    DeleteSubscriptionDomainService deleteSubscriptionDomainService;
    DeletePlanDomainService deletePlanDomainService;
    CreateCategoryApiDomainService createCategoryApiDomainService = new CreateCategoryApiDomainServiceInMemory();
    ApiDefaultAlertsDomainServiceInMemory apiDefaultAlertsDomainService = new ApiDefaultAlertsDomainServiceInMemory();

    @BeforeAll
    static void beforeAll() {
        UuidString.overrideGenerator(seed -> seed != null ? seed : "generated-id");
    }

    @AfterAll
    static void afterAll() {
        UuidString.reset();
    }

    @BeforeEach
    void setUp() {
        var auditDomainService = new AuditDomainService(auditCrudService, userCrudService, new JacksonJsonDiffProcessor());

        var metadataQueryService = new ApiMetadataQueryServiceInMemory(metadataCrudService);
        var membershipQueryService = new MembershipQueryServiceInMemory(membershipCrudService);
        var apiPrimaryOwnerFactory = new ApiPrimaryOwnerFactory(
            groupQueryService,
            membershipQueryService,
            parametersQueryService,
            roleQueryService,
            userCrudService
        );
        applicationCrudService.initWith(
            List.of(
                ApplicationModelFixtures.anApplicationEntity()
                    .toBuilder()
                    .id(APPLICATION_ID)
                    .primaryOwner(io.gravitee.rest.api.model.PrimaryOwnerEntity.builder().id(USER_ID).displayName("Jane").build())
                    .build()
            )
        );
        var apiPrimaryOwnerDomainService = new ApiPrimaryOwnerDomainService(
            auditDomainService,
            groupQueryService,
            membershipCrudService,
            membershipQueryService,
            roleQueryService,
            userCrudService
        );
        var apiMetadataDomainService = new ApiMetadataDomainService(
            metadataCrudService,
            apiMetadataQueryServiceInMemory,
            auditDomainService
        );
        var createApiDomainService = new CreateApiDomainService(
            apiCrudService,
            auditDomainService,
            new ApiIndexerDomainService(
                new ApiMetadataDecoderDomainService(metadataQueryService, new FreemarkerTemplateProcessor()),
                apiPrimaryOwnerDomainService,
                new ApiCategoryQueryServiceInMemory(),
                indexer
            ),
            apiMetadataDomainService,
            apiPrimaryOwnerDomainService,
            new FlowCrudServiceInMemory(),
            notificationConfigCrudService,
            parametersQueryService,
            workflowCrudService,
            createCategoryApiDomainService,
            apiDefaultAlertsDomainService
        );
        var kafkaPortRanges = new inmemory.KafkaPortRangeCrudServiceInMemory();
        deletePlanDomainService = spy(
            new DeletePlanDomainService(planCrudService, subscriptionQueryService, auditDomainService, kafkaPortRanges)
        );
        var planValidatorService = new PlanValidatorDomainService(
            parametersQueryService,
            policyValidationDomainService,
            new PageCrudServiceInMemory()
        );
        var flowValidationDomainService = new FlowValidationDomainService(
            policyValidationDomainService,
            new EntrypointPluginQueryServiceInMemory()
        );
        var createApiDocumentationDomainService = new CreateApiDocumentationDomainService(
            pageCrudService,
            pageRevisionCrudService,
            auditDomainService,
            indexer,
            new PageSourceDomainServiceInMemory()
        );

        var updateApiDocumentationDomainService = new UpdateApiDocumentationDomainService(
            pageCrudService,
            pageRevisionCrudService,
            auditDomainService,
            indexer,
            new PageSourceDomainServiceInMemory()
        );

        var synchronizationService = new SynchronizationService(new ObjectMapper());

        var planSynchronizationService = new PlanSynchronizationLegacyWrapper(synchronizationService);

        var reorderPlanDomainService = new ReorderPlanDomainService(planQueryService, planCrudService);

        var createPlanDomainService = new CreatePlanDomainService(
            planValidatorService,
            flowValidationDomainService,
            planCrudService,
            flowCrudService,
            auditDomainService,
            new io.gravitee.apim.core.plan.domain_service.VerifyPlanPortRangesDomainService(kafkaPortRanges),
            kafkaPortRanges
        );

        var eventCrudService = mock(EventCrudService.class);
        var eventLatestCrudService = mock(EventLatestCrudService.class);
        var updatePlanDomainService = new UpdatePlanDomainService(
            planQueryService,
            planCrudService,
            planValidatorService,
            flowValidationDomainService,
            flowCrudService,
            auditDomainService,
            planSynchronizationService,
            reorderPlanDomainService,
            new io.gravitee.apim.core.plan.domain_service.VerifyPlanPortRangesDomainService(kafkaPortRanges),
            kafkaPortRanges
        );

        var apiIndexerDomainService = new ApiIndexerDomainService(
            new ApiMetadataDecoderDomainService(metadataQueryService, new FreemarkerTemplateProcessor()),
            apiPrimaryOwnerDomainService,
            new ApiCategoryQueryServiceInMemory(),
            indexer
        );

        var updateFederatedApiDomainService = new UpdateFederatedApiDomainService(
            apiCrudService,
            auditDomainService,
            validateFederatedApiDomainService,
            categoryDomainService,
            apiIndexerDomainService
        );
        var applicationPrimaryOwnerDomainService = new ApplicationPrimaryOwnerDomainService(
            groupQueryService,
            membershipQueryService,
            roleQueryService,
            userCrudService
        );
        var closeSubscription = new CloseSubscriptionDomainService(
            subscriptionCrudService,
            applicationCrudService,
            auditDomainService,
            triggerNotificationDomainService,
            new RejectSubscriptionDomainService(
                subscriptionCrudService,
                auditDomainService,
                triggerNotificationDomainService,
                new UserCrudServiceInMemory(),
                applicationPrimaryOwnerDomainService
            ),
            new RevokeApiKeyDomainService(
                new ApiKeyCrudServiceInMemory(),
                new ApiKeyQueryServiceInMemory(),
                subscriptionCrudService,
                auditDomainService,
                triggerNotificationDomainService
            ),
            apiCrudService,
            integrationAgent
        );
        closeSubscriptionDomainService = spy(closeSubscription);
        deleteSubscriptionDomainService = spy(
            new DeleteSubscriptionDomainService(
                subscriptionCrudService,
                auditDomainService,
                new FederatedSubscriptionStatusCrudServiceInMemory()
            )
        );

        var homepageDomainService = new HomepageDomainService(pageQueryServiceInMemory, pageCrudService);

        var clearIngestedApiDocumentationDomainService = new ClearIngestedApiDocumentationDomainService(
            pageCrudService,
            auditDomainService,
            indexer,
            pageQueryServiceInMemory
        );
        useCase = new IngestFederatedApisUseCase(
            asyncJobCrudService,
            apiPrimaryOwnerFactory,
            validateFederatedApiDomainService,
            apiCrudService,
            planCrudService,
            pageQueryServiceInMemory,
            createApiDomainService,
            updateFederatedApiDomainService,
            subscriptionQueryService,
            closeSubscriptionDomainService,
            deleteSubscriptionDomainService,
            deletePlanDomainService,
            createPlanDomainService,
            updatePlanDomainService,
            createApiDocumentationDomainService,
            updateApiDocumentationDomainService,
            triggerNotificationDomainService,
            apiMetadataDomainService,
            apiIndexerDomainService,
            homepageDomainService,
            clearIngestedApiDocumentationDomainService,
            integrationCrudService,
            new HtmlSanitizerImpl(new HtmlSanitizer(new MockEnvironment())),
            auditDomainService
        );

        enableApiPrimaryOwnerMode(ApiPrimaryOwnerMode.USER);
        when(policyValidationDomainService.validateAndSanitizeConfiguration(any(), any())).thenAnswer(invocation ->
            invocation.getArgument(1)
        );

        roleQueryService.resetSystemRoles(ORGANIZATION_ID);
        givenExistingUsers(
            List.of(BaseUserEntity.builder().id(USER_ID).firstname("Jane").lastname("Doe").email("jane.doe@gravitee.io").build())
        );

        when(licenseManager.getOrganizationLicenseOrPlatform(ORGANIZATION_ID)).thenReturn(LicenseFixtures.anEnterpriseLicense());

        TimeProvider.overrideClock(Clock.fixed(INSTANT_NOW, ZoneId.systemDefault()));

        membershipQueryService.initWith(
            List.of(
                Membership.builder()
                    .id("member-id")
                    .memberId("my-member-id")
                    .memberType(Membership.Type.USER)
                    .referenceType(Membership.ReferenceType.API)
                    .referenceId("uid-1")
                    .roleId("api-po-id-organization-id")
                    .build()
            )
        );
        groupQueryService.initWith(
            List.of(
                Group.builder()
                    .id("group-1")
                    .environmentId("environment-id")
                    .eventRules(List.of(new Group.GroupEventRule(Group.GroupEvent.API_CREATE)))
                    .build()
            )
        );
        userCrudService.initWith(List.of(BaseUserEntity.builder().id("my-member-id").email("one_valid@email.com").build()));

        integrationCrudService.create(new Integration.ApiIntegration(INTEGRATION_ID, null, null, null, null, null, null, null));
    }

    @AfterEach
    void tearDown() {
        Stream.of(
            apiCrudService,
            auditCrudService,
            groupQueryService,
            integrationCrudService,
            membershipCrudService,
            metadataCrudService,
            apiMetadataQueryServiceInMemory,
            notificationConfigCrudService,
            parametersQueryService,
            roleQueryService,
            userCrudService,
            workflowCrudService,
            planCrudService,
            planQueryService,
            flowCrudService,
            pageCrudService,
            pageQueryServiceInMemory,
            pageRevisionCrudService,
            apiDefaultAlertsDomainService
        ).forEach(InMemoryAlternative::reset);
        reset(licenseManager);
        triggerNotificationDomainService.reset();

        TimeProvider.overrideClock(Clock.systemDefaultZone());
    }

    @Nested
    class FederatedApiCreation {

        @Test
        void should_create_and_index_a_federated_api() {
            // Given
            givenAnIngestJob(INGEST_JOB);
            var apiToIngest = (IntegrationApiFixtures.anIntegrationApiForIntegration(INTEGRATION_ID)
                    .toBuilder()
                    .uniqueId("uid-1")
                    .id("asset-1")
                    .name("api-1")
                    .description("my description")
                    .version("1.1.1")
                    .connectionDetails(Map.of("url", "https://example.com"))
                    .build());

            // When
            useCase
                .execute(new IngestFederatedApisUseCase.Input(ORGANIZATION_ID, INGEST_JOB_ID, List.of(apiToIngest), false))
                .test()
                .awaitDone(10, TimeUnit.SECONDS);

            // Then
            SoftAssertions.assertSoftly(soft -> {
                Api expectedApi = Api.builder()
                    .id("environment-idintegration-iduid-1")
                    .definitionVersion(DefinitionVersion.FEDERATED)
                    .name("api-1")
                    .description("my description")
                    .version("1.1.1")
                    .createdAt(INSTANT_NOW.atZone(ZoneId.systemDefault()))
                    .updatedAt(INSTANT_NOW.atZone(ZoneId.systemDefault()))
                    .environmentId(ENVIRONMENT_ID)
                    .lifecycleState(null)
                    .originContext(new OriginContext.Integration(INTEGRATION_ID))
                    .federatedApiDefinition(
                        FederatedApi.builder()
                            .id("environment-idintegration-iduid-1")
                            .providerId("asset-1")
                            .apiVersion("1.1.1")
                            .name("api-1")
                            .server(Map.of("url", "https://example.com"))
                            .build()
                    )
                    .groups(Set.of("group-1"))
                    .build();
                soft.assertThat(apiCrudService.storage()).containsExactlyInAnyOrder(expectedApi);
                soft
                    .assertThat(indexer.storage())
                    .containsExactly(
                        new IndexableApi(
                            expectedApi,
                            new PrimaryOwnerEntity(USER_ID, "jane.doe@gravitee.io", "Jane Doe", PrimaryOwnerEntity.Type.USER),
                            Map.of(),
                            Set.of()
                        )
                    );
            });
        }

        @Test
        void should_not_apply_an_ingest_report_while_the_integration_is_held() {
            // Given
            givenAnIngestJob(INGEST_JOB);
            integrationCrudService.updateAgentState(INTEGRATION_ID, current ->
                IntegrationAgentState.initial().connected(Set.of(IntegrationAgentState.IDENTITY), null)
            );
            var apiToIngest = IntegrationApiFixtures.anIntegrationApiForIntegration(INTEGRATION_ID);

            // When
            var obs = useCase
                .execute(new IngestFederatedApisUseCase.Input(ORGANIZATION_ID, INGEST_JOB_ID, List.of(apiToIngest), false))
                .test()
                .awaitDone(10, TimeUnit.SECONDS);

            // Then
            obs.assertError(IntegrationAgentRefusedException.class);
            assertThat(apiCrudService.storage()).isEmpty();
        }

        @Test
        void should_create_federated_api_with_default_version_if_none_exist() {
            // Given
            var expectedDefaultApiVersion = "0.0.0";
            givenAnIngestJob(INGEST_JOB);
            var apiToIngest = IntegrationApiFixtures.anIntegrationApiForIntegration(INTEGRATION_ID).toBuilder().version(null).build();

            // When
            useCase
                .execute(new IngestFederatedApisUseCase.Input(ORGANIZATION_ID, INGEST_JOB_ID, List.of(apiToIngest), false))
                .test()
                .awaitDone(10, TimeUnit.SECONDS);

            //Then
            assertThat(apiCrudService.storage()).extracting(Api::getVersion).containsExactly(expectedDefaultApiVersion);
        }

        @Test
        void should_create_an_audit() {
            // Given
            givenAnIngestJob(INGEST_JOB);
            var apiToIngest = (IntegrationApiFixtures.anIntegrationApiForIntegration(INTEGRATION_ID));

            // When
            useCase
                .execute(new IngestFederatedApisUseCase.Input(ORGANIZATION_ID, INGEST_JOB_ID, List.of(apiToIngest), false))
                .test()
                .awaitDone(10, TimeUnit.SECONDS);

            // Then
            assertThat(auditCrudService.storage())
                .usingRecursiveFieldByFieldElementComparatorIgnoringFields("patch")
                .containsExactly(
                    // API Audit
                    AuditEntity.builder()
                        .id("generated-id")
                        .organizationId(ORGANIZATION_ID)
                        .environmentId(ENVIRONMENT_ID)
                        .referenceType(AuditEntity.AuditReferenceType.API)
                        .referenceId("environment-idintegration-idasset-uid")
                        .user(USER_ID)
                        .properties(Collections.emptyMap())
                        .event(ApiAuditEvent.API_CREATED.name())
                        .createdAt(INSTANT_NOW.atZone(ZoneId.systemDefault()))
                        .build(),
                    // Membership Audit
                    AuditEntity.builder()
                        .id("generated-id")
                        .organizationId(ORGANIZATION_ID)
                        .environmentId(ENVIRONMENT_ID)
                        .referenceType(AuditEntity.AuditReferenceType.API)
                        .referenceId("environment-idintegration-idasset-uid")
                        .user(USER_ID)
                        .properties(Map.of("USER", USER_ID))
                        .event(MembershipAuditEvent.MEMBERSHIP_CREATED.name())
                        .createdAt(INSTANT_NOW.atZone(ZoneId.systemDefault()))
                        .build()
                );
        }

        @ParameterizedTest
        @EnumSource(value = ApiPrimaryOwnerMode.class, mode = EnumSource.Mode.INCLUDE, names = { "USER", "HYBRID" })
        void should_create_primary_owner_membership_when_user_or_hybrid_mode_is_enabled(ApiPrimaryOwnerMode mode) {
            // Given
            enableApiPrimaryOwnerMode(mode);
            givenAnIngestJob(INGEST_JOB);
            var apiToIngest = (IntegrationApiFixtures.anIntegrationApiForIntegration(INTEGRATION_ID));

            // When
            useCase
                .execute(new IngestFederatedApisUseCase.Input(ORGANIZATION_ID, INGEST_JOB_ID, List.of(apiToIngest), false))
                .test()
                .awaitDone(10, TimeUnit.SECONDS);

            // Then
            assertThat(membershipCrudService.storage()).contains(
                Membership.builder()
                    .id("generated-id")
                    .roleId(apiPrimaryOwnerRoleId(ORGANIZATION_ID))
                    .memberId(USER_ID)
                    .memberType(Membership.Type.USER)
                    .referenceId("environment-idintegration-idasset-uid")
                    .referenceType(Membership.ReferenceType.API)
                    .source("system")
                    .createdAt(INSTANT_NOW.atZone(ZoneId.systemDefault()))
                    .updatedAt(INSTANT_NOW.atZone(ZoneId.systemDefault()))
                    .build()
            );
        }

        @Test
        void should_not_create_default_metadata() {
            // Given
            givenAnIngestJob(INGEST_JOB);
            var apiToIngest = (IntegrationApiFixtures.anIntegrationApiForIntegration(INTEGRATION_ID));

            // When
            useCase
                .execute(new IngestFederatedApisUseCase.Input(ORGANIZATION_ID, INGEST_JOB_ID, List.of(apiToIngest), false))
                .test()
                .awaitDone(10, TimeUnit.SECONDS);

            // Then
            assertThat(metadataCrudService.storage()).isEmpty();
        }

        @Test
        void should_not_create_default_alerts() {
            // Given
            givenAnIngestJob(INGEST_JOB);
            var apiToIngest = (IntegrationApiFixtures.anIntegrationApiForIntegration(INTEGRATION_ID));

            // When
            useCase
                .execute(new IngestFederatedApisUseCase.Input(ORGANIZATION_ID, INGEST_JOB_ID, List.of(apiToIngest), false))
                .test()
                .awaitDone(10, TimeUnit.SECONDS);

            // Then
            assertThat(apiDefaultAlertsDomainService.storage()).isEmpty();
        }

        @Test
        void should_not_create_default_email_notification_configuration() {
            // Given
            givenAnIngestJob(INGEST_JOB);
            var apiToIngest = (IntegrationApiFixtures.anIntegrationApiForIntegration(INTEGRATION_ID));

            // When
            useCase
                .execute(new IngestFederatedApisUseCase.Input(ORGANIZATION_ID, INGEST_JOB_ID, List.of(apiToIngest), false))
                .test()
                .awaitDone(10, TimeUnit.SECONDS);

            // Then
            assertThat(notificationConfigCrudService.storage()).isEmpty();
        }

        @Test
        void should_ignore_api_review_mode() {
            // Given
            enableApiReview();
            givenAnIngestJob(INGEST_JOB);
            var apisToIngest = List.of(
                IntegrationApiFixtures.anIntegrationApiForIntegration(INTEGRATION_ID).toBuilder().id("asset-1").name("api-1").build(),
                IntegrationApiFixtures.anIntegrationApiForIntegration(INTEGRATION_ID).toBuilder().id("asset-2").name("api-2").build()
            );

            // When
            useCase
                .execute(new IngestFederatedApisUseCase.Input(ORGANIZATION_ID, INGEST_JOB_ID, apisToIngest, false))
                .test()
                .awaitDone(10, TimeUnit.SECONDS)
                .assertComplete();

            // Then
            assertThat(workflowCrudService.storage()).isEmpty();
        }

        @Test
        void should_create_api_metadata() {
            //Given
            givenAnIngestJob(INGEST_JOB);
            var apiToIngest = (IntegrationApiFixtures.anIntegrationApiForIntegration(INTEGRATION_ID)
                    .toBuilder()
                    .metadata(List.of(new IntegrationApi.Metadata("name1", "value1", STRING)))
                    .build());

            // When
            useCase
                .execute(new IngestFederatedApisUseCase.Input(ORGANIZATION_ID, INGEST_JOB_ID, List.of(apiToIngest), false))
                .test()
                .awaitDone(10, TimeUnit.SECONDS);

            // Then
            assertThat(metadataCrudService.storage())
                .hasSize(1)
                .allMatch(
                    newMetadata ->
                        newMetadata.getName().equals("name1") &&
                        newMetadata.getValue().equals("value1") &&
                        newMetadata.getFormat().equals(STRING)
                );
        }

        private void enableApiReview() {
            parametersQueryService.define(
                new Parameter(Key.API_REVIEW_ENABLED.key(), ENVIRONMENT_ID, ParameterReferenceType.ENVIRONMENT, "true")
            );
        }
    }

    @Nested
    class FederatedApiUpdate {

        @Test
        void should_update_federated_api_if_exists() {
            // Given
            givenAnIngestJob(INGEST_JOB);
            var apiToIngest = (IntegrationApiFixtures.anIntegrationApiForIntegration(INTEGRATION_ID)
                    .toBuilder()
                    .uniqueId("uid-1")
                    .name("api-1-updated")
                    .description("my description updated")
                    .version("1.1.2")
                    .build());
            givenExistingApi(
                ApiFixtures.aFederatedApi()
                    .toBuilder()
                    .id(ENVIRONMENT_ID + INTEGRATION_ID + "uid-1")
                    .name("api-1")
                    .deployedAt(INSTANT_NOW.atZone(ZoneId.systemDefault()))
                    .createdAt(INSTANT_NOW.atZone(ZoneId.systemDefault()))
                    .description("my description")
                    .version("1.1.1")
                    .build()
            );
            TimeProvider.overrideClock(Clock.fixed(UPDATE_TIME, ZoneId.systemDefault()));

            // When
            useCase
                .execute(new IngestFederatedApisUseCase.Input(ORGANIZATION_ID, INGEST_JOB_ID, List.of(apiToIngest), false))
                .test()
                .awaitDone(10, TimeUnit.SECONDS);

            // Then
            SoftAssertions.assertSoftly(soft -> {
                Api expectedApi = Api.builder()
                    .id("environment-idintegration-iduid-1")
                    .definitionVersion(DefinitionVersion.FEDERATED)
                    .name("api-1-updated")
                    .description("my description updated")
                    .version("1.1.2")
                    .picture("api-picture")
                    .background("api-background")
                    .categories(Set.of())
                    .deployedAt(INSTANT_NOW.atZone(ZoneId.systemDefault()))
                    .createdAt(INSTANT_NOW.atZone(ZoneId.systemDefault()))
                    .updatedAt(UPDATE_TIME.atZone(ZoneId.systemDefault()))
                    .visibility(Api.Visibility.PUBLIC)
                    .apiLifecycleState(Api.ApiLifecycleState.PUBLISHED)
                    .groups(Set.of("group-1"))
                    .labels(List.of("label-1"))
                    .environmentId(ENVIRONMENT_ID)
                    .lifecycleState(null)
                    .disableMembershipNotifications(true)
                    .originContext(new OriginContext.Integration(INTEGRATION_ID))
                    .federatedApiDefinition(
                        FederatedApi.builder()
                            .id(ENVIRONMENT_ID + INTEGRATION_ID + "uid-1")
                            .providerId("asset-id")
                            .apiVersion("1.1.2")
                            .name("api-1-updated")
                            .build()
                    )
                    .build();
                soft.assertThat(apiCrudService.storage()).containsExactlyInAnyOrder(expectedApi);
                soft
                    .assertThat(indexer.storage())
                    .containsExactly(
                        new IndexableApi(
                            expectedApi,
                            new PrimaryOwnerEntity(USER_ID, "jane.doe@gravitee.io", "Jane Doe", PrimaryOwnerEntity.Type.USER),
                            Map.of(),
                            Collections.emptySet()
                        )
                    );
            });
        }

        @Test
        void should_create_updated_api_audit_log() {
            //Given
            givenAnIngestJob(INGEST_JOB);
            var apiToIngest = (IntegrationApiFixtures.anIntegrationApiForIntegration(INTEGRATION_ID)
                    .toBuilder()
                    .plans(
                        List.of(
                            new IntegrationApi.Plan(
                                "plan1",
                                "Updated Plan 1",
                                "Updated description 1",
                                IntegrationApi.PlanType.API_KEY,
                                List.of()
                            )
                        )
                    )
                    .build());
            givenExistingApi(
                ApiFixtures.aFederatedApi()
                    .toBuilder()
                    .id(ENVIRONMENT_ID + INTEGRATION_ID + "asset-uid")
                    .name("api-1")
                    .description("my description")
                    .version("1.1.1")
                    .build()
            );
            TimeProvider.overrideClock(Clock.fixed(UPDATE_TIME, ZoneId.systemDefault()));

            // When
            useCase
                .execute(new IngestFederatedApisUseCase.Input(ORGANIZATION_ID, INGEST_JOB_ID, List.of(apiToIngest), false))
                .test()
                .awaitDone(10, TimeUnit.SECONDS);

            // Then
            assertThat(auditCrudService.storage())
                .usingRecursiveFieldByFieldElementComparatorIgnoringFields("patch")
                .contains(
                    // API Audit
                    AuditEntity.builder()
                        .id("generated-id")
                        .organizationId(ORGANIZATION_ID)
                        .environmentId(ENVIRONMENT_ID)
                        .referenceType(AuditEntity.AuditReferenceType.API)
                        .referenceId("environment-idintegration-idasset-uid")
                        .user(USER_ID)
                        .properties(Collections.emptyMap())
                        .event(ApiAuditEvent.API_UPDATED.name())
                        .createdAt(UPDATE_TIME.atZone(ZoneId.systemDefault()))
                        .build()
                );
        }

        @Test
        void should_update_already_ingested_api_metadata() {
            //Given
            givenAnIngestJob(INGEST_JOB);
            var apiToIngest = (IntegrationApiFixtures.anIntegrationApiForIntegration(INTEGRATION_ID)
                    .toBuilder()
                    .metadata(List.of(new IntegrationApi.Metadata("name1", "value1", STRING)))
                    .build());
            metadataCrudService.create(
                io.gravitee.apim.core.metadata.model.Metadata.builder()
                    .name("name1")
                    .key("name1")
                    .format(STRING)
                    .value("oldValue")
                    .referenceId("environment-idintegration-idasset-uid")
                    .referenceType(Metadata.ReferenceType.API)
                    .build()
            );

            // When
            useCase
                .execute(new IngestFederatedApisUseCase.Input(ORGANIZATION_ID, INGEST_JOB_ID, List.of(apiToIngest), false))
                .test()
                .awaitDone(10, TimeUnit.SECONDS);

            // Then
            assertThat(metadataCrudService.storage())
                .hasSize(1)
                .allMatch(
                    newMetadata ->
                        newMetadata.getName().equals("name1") &&
                        newMetadata.getValue().equals("value1") &&
                        newMetadata.getFormat().equals(STRING)
                );
        }

        @Test
        void should_not_touch_any_other_metadata() {
            //Given
            givenAnIngestJob(INGEST_JOB);
            var apiToIngest = (IntegrationApiFixtures.anIntegrationApiForIntegration(INTEGRATION_ID)
                    .toBuilder()
                    .metadata(List.of(new IntegrationApi.Metadata("name1", "value1", STRING)))
                    .build());
            metadataCrudService.create(
                io.gravitee.apim.core.metadata.model.Metadata.builder()
                    .name("name2")
                    .key("name2")
                    .format(STRING)
                    .referenceId("environment-idintegration-idasset-uid")
                    .referenceType(Metadata.ReferenceType.API)
                    .value("oldValue")
                    .build()
            );

            // When
            useCase
                .execute(new IngestFederatedApisUseCase.Input(ORGANIZATION_ID, INGEST_JOB_ID, List.of(apiToIngest), false))
                .test()
                .awaitDone(10, TimeUnit.SECONDS);

            // Then
            assertThat(metadataCrudService.storage())
                .hasSize(2)
                .anyMatch(
                    newMetadata ->
                        newMetadata.getName().equals("name1") &&
                        newMetadata.getValue().equals("value1") &&
                        newMetadata.getFormat().equals(STRING)
                )
                .anyMatch(
                    newMetadata ->
                        newMetadata.getName().equals("name2") &&
                        newMetadata.getValue().equals("oldValue") &&
                        newMetadata.getFormat().equals(STRING)
                );
        }
    }

    @Nested
    class PlanCreation {

        @Test
        void should_skip_a_plan_without_type_and_create_the_other_plans() {
            givenAnIngestJob(INGEST_JOB);
            var apiToIngest = IntegrationApiFixtures.anIntegrationApiForIntegration(INTEGRATION_ID)
                .toBuilder()
                .plans(
                    List.of(
                        new IntegrationApi.Plan("plan-mtls", "mTLS plan", null, null, List.of()),
                        new IntegrationApi.Plan("plan1", "My Plan 1", null, IntegrationApi.PlanType.API_KEY, List.of())
                    )
                )
                .build();

            useCase
                .execute(new IngestFederatedApisUseCase.Input(ORGANIZATION_ID, INGEST_JOB_ID, List.of(apiToIngest), false))
                .test()
                .awaitDone(10, TimeUnit.SECONDS);

            assertThat(planCrudService.storage()).extracting(Plan::getId).containsExactly("environment-idintegration-idasset-uidplan1");
        }

        @Test
        void should_skip_a_plan_of_an_unsupported_type_and_ingest_the_rest_of_the_batch() {
            // Given
            givenAnIngestJob(INGEST_JOB);
            var apiWithMtlsPlan = IntegrationApiFixtures.anIntegrationApiForIntegration(INTEGRATION_ID)
                .toBuilder()
                .uniqueId("uid-1")
                .id("asset-1")
                .plans(
                    List.of(
                        new IntegrationApi.Plan("plan-mtls", "mTLS", "Certificate plan", null, List.of()),
                        new IntegrationApi.Plan("plan-oauth", "OAuth2", "Client credentials", IntegrationApi.PlanType.OAUTH2, List.of())
                    )
                )
                .build();
            var otherApi = IntegrationApiFixtures.anIntegrationApiForIntegration(INTEGRATION_ID)
                .toBuilder()
                .uniqueId("uid-2")
                .id("asset-2")
                .plans(List.of(new IntegrationApi.Plan("plan-key", "Key", "API key", IntegrationApi.PlanType.API_KEY, List.of())))
                .build();

            // When
            useCase
                .execute(new IngestFederatedApisUseCase.Input(ORGANIZATION_ID, INGEST_JOB_ID, List.of(apiWithMtlsPlan, otherApi), false))
                .test()
                .awaitDone(10, TimeUnit.SECONDS)
                .assertNoErrors();

            // Then
            assertThat(apiCrudService.storage())
                .extracting(Api::getId)
                .containsExactlyInAnyOrder("environment-idintegration-iduid-1", "environment-idintegration-iduid-2");
            assertThat(planCrudService.storage())
                .extracting(Plan::getId)
                .containsExactlyInAnyOrder("environment-idintegration-iduid-1plan-oauth", "environment-idintegration-iduid-2plan-key");
        }

        @Test
        void should_create_all_plans_associated() {
            // Given
            givenAnIngestJob(INGEST_JOB);
            var apiToIngest = (IntegrationApiFixtures.anIntegrationApiForIntegration(INTEGRATION_ID)
                    .toBuilder()
                    .plans(
                        List.of(
                            new IntegrationApi.Plan(
                                "plan1",
                                "My Plan 1",
                                "Description 1",
                                IntegrationApi.PlanType.API_KEY,
                                List.of("Rate: 10.0 requests per second", "Burst: 10 requests", "Quota: 1000 requests per day")
                            ),
                            new IntegrationApi.Plan("plan2", "My Plan 2", "Description 2", IntegrationApi.PlanType.API_KEY, List.of())
                        )
                    )
                    .build());

            // When
            useCase
                .execute(new IngestFederatedApisUseCase.Input(ORGANIZATION_ID, INGEST_JOB_ID, List.of(apiToIngest), false))
                .test()
                .awaitDone(10, TimeUnit.SECONDS);

            // Then
            SoftAssertions.assertSoftly(soft ->
                soft
                    .assertThat(planCrudService.storage())
                    .containsExactlyInAnyOrder(
                        Plan.builder()
                            .id("environment-idintegration-idasset-uidplan1")
                            .name("My Plan 1")
                            .description("Description 1")
                            .validation(Plan.PlanValidationType.MANUAL)
                            .environmentId(ENVIRONMENT_ID)
                            .referenceId("environment-idintegration-idasset-uid")
                            .referenceType(io.gravitee.rest.api.model.v4.plan.GenericPlanEntity.ReferenceType.API)
                            .federatedPlanDefinition(
                                FederatedPlan.builder()
                                    .id("environment-idintegration-idasset-uidplan1")
                                    .providerId("plan1")
                                    .security(PlanSecurity.builder().type(PlanSecurityType.API_KEY.getLabel()).build())
                                    .status(PlanStatus.PUBLISHED)
                                    .mode(PlanMode.STANDARD)
                                    .build()
                            )
                            .characteristics(
                                List.of("Rate: 10.0 requests per second", "Burst: 10 requests", "Quota: 1000 requests per day")
                            )
                            .createdAt(INSTANT_NOW.atZone(ZoneId.systemDefault()))
                            .updatedAt(INSTANT_NOW.atZone(ZoneId.systemDefault()))
                            .build(),
                        Plan.builder()
                            .id("environment-idintegration-idasset-uidplan2")
                            .name("My Plan 2")
                            .description("Description 2")
                            .validation(Plan.PlanValidationType.MANUAL)
                            .environmentId(ENVIRONMENT_ID)
                            .referenceId("environment-idintegration-idasset-uid")
                            .referenceType(io.gravitee.rest.api.model.v4.plan.GenericPlanEntity.ReferenceType.API)
                            .federatedPlanDefinition(
                                FederatedPlan.builder()
                                    .id("environment-idintegration-idasset-uidplan2")
                                    .providerId("plan2")
                                    .security(PlanSecurity.builder().type(PlanSecurityType.API_KEY.getLabel()).build())
                                    .status(PlanStatus.PUBLISHED)
                                    .mode(PlanMode.STANDARD)
                                    .build()
                            )
                            .createdAt(INSTANT_NOW.atZone(ZoneId.systemDefault()))
                            .updatedAt(INSTANT_NOW.atZone(ZoneId.systemDefault()))
                            .build()
                    )
            );
        }
    }

    @Nested
    class PlanUpdate {

        @Test
        void should_keep_an_existing_plan_as_is_when_the_provider_now_sends_it_with_an_unsupported_type() {
            givenAnIngestJob(INGEST_JOB);
            var apiToIngest = IntegrationApiFixtures.anIntegrationApiForIntegration(INTEGRATION_ID)
                .toBuilder()
                .plans(List.of(new IntegrationApi.Plan("plan1", "Renamed plan", null, null, List.of())))
                .build();
            givenExistingApi(ApiFixtures.aFederatedApi().toBuilder().id(ENVIRONMENT_ID + INTEGRATION_ID + "asset-uid").build());
            givenExistingPlans(
                Plan.builder()
                    .id("environment-idintegration-idasset-uidplan1")
                    .name("My Plan 1")
                    .definitionVersion(DefinitionVersion.FEDERATED)
                    .federatedPlanDefinition(
                        FederatedPlan.builder()
                            .id("environment-idintegration-idasset-uidplan1")
                            .providerId("plan1")
                            .security(PlanSecurity.builder().type(PlanSecurityType.API_KEY.getLabel()).build())
                            .status(PlanStatus.PUBLISHED)
                            .build()
                    )
                    .referenceType(GenericPlanEntity.ReferenceType.API)
                    .referenceId("environment-idintegration-idasset-uid")
                    .build()
            );
            subscriptionCrudService.initWith(
                List.of(
                    SubscriptionFixtures.aSubscription()
                        .toBuilder()
                        .id("sub-1")
                        .planId("environment-idintegration-idasset-uidplan1")
                        .status(SubscriptionEntity.Status.ACCEPTED)
                        .build()
                )
            );

            useCase
                .execute(new IngestFederatedApisUseCase.Input(ORGANIZATION_ID, INGEST_JOB_ID, List.of(apiToIngest), false))
                .test()
                .awaitDone(10, TimeUnit.SECONDS);

            assertThat(planCrudService.storage())
                .extracting(Plan::getId, Plan::getName)
                .containsExactly(tuple("environment-idintegration-idasset-uidplan1", "My Plan 1"));
            assertThat(subscriptionCrudService.storage())
                .extracting(SubscriptionEntity::getId, SubscriptionEntity::getStatus)
                .containsExactly(tuple("sub-1", SubscriptionEntity.Status.ACCEPTED));
        }

        @Test
        void should_warn_once_when_keeping_a_plan_sent_with_an_unsupported_type() {
            givenAnIngestJob(INGEST_JOB);
            givenExistingApi(ApiFixtures.aFederatedApi().toBuilder().id(ENVIRONMENT_ID + INTEGRATION_ID + "asset-uid").build());
            givenExistingPlans(anExistingFederatedPlan("plan1"));
            var apiToIngest = IntegrationApiFixtures.anIntegrationApiForIntegration(INTEGRATION_ID)
                .toBuilder()
                .plans(List.of(new IntegrationApi.Plan("plan1", "My Plan 1", null, null, List.of())))
                .pages(List.of())
                .build();

            var warnings = warningsOf(() ->
                useCase
                    .execute(new IngestFederatedApisUseCase.Input(ORGANIZATION_ID, INGEST_JOB_ID, List.of(apiToIngest), false))
                    .test()
                    .awaitDone(10, TimeUnit.SECONDS)
            );

            assertThat(warnings).singleElement().asString().contains("environment-idintegration-idasset-uidplan1", "kept as is");
        }

        @Test
        void should_keep_a_plan_whose_definition_cannot_be_read_and_update_the_rest_of_the_api() {
            givenAnIngestJob(INGEST_JOB);
            givenExistingApi(ApiFixtures.aFederatedApi().toBuilder().id(ENVIRONMENT_ID + INTEGRATION_ID + "asset-uid").build());
            planCrudService.create(anExistingFederatedPlan("plan1").toBuilder().federatedPlanDefinition(null).build());
            subscriptionCrudService.initWith(
                List.of(
                    SubscriptionFixtures.aSubscription()
                        .toBuilder()
                        .id("sub-1")
                        .planId("environment-idintegration-idasset-uidplan1")
                        .status(SubscriptionEntity.Status.ACCEPTED)
                        .build()
                )
            );
            var apiToIngest = IntegrationApiFixtures.anIntegrationApiForIntegration(INTEGRATION_ID)
                .toBuilder()
                .plans(
                    List.of(
                        new IntegrationApi.Plan("plan1", "My Plan 1", null, IntegrationApi.PlanType.API_KEY, List.of()),
                        new IntegrationApi.Plan("plan2", "My Plan 2", null, IntegrationApi.PlanType.API_KEY, List.of())
                    )
                )
                .pages(List.of())
                .build();

            useCase
                .execute(new IngestFederatedApisUseCase.Input(ORGANIZATION_ID, INGEST_JOB_ID, List.of(apiToIngest), false))
                .test()
                .awaitDone(10, TimeUnit.SECONDS);

            assertThat(planCrudService.storage())
                .extracting(Plan::getId, plan ->
                    plan.getFederatedPlanDefinition() == null ? null : plan.getFederatedPlanDefinition().getProviderId()
                )
                .containsExactlyInAnyOrder(
                    tuple("environment-idintegration-idasset-uidplan1", null),
                    tuple("environment-idintegration-idasset-uidplan2", "plan2")
                );
            assertThat(subscriptionCrudService.storage())
                .extracting(SubscriptionEntity::getId, SubscriptionEntity::getStatus)
                .containsExactly(tuple("sub-1", SubscriptionEntity.Status.ACCEPTED));
        }

        private Plan anExistingFederatedPlan(String providerPlanId) {
            return Plan.builder()
                .id("environment-idintegration-idasset-uid" + providerPlanId)
                .name("My Plan 1")
                .definitionVersion(DefinitionVersion.FEDERATED)
                .federatedPlanDefinition(
                    FederatedPlan.builder()
                        .id("environment-idintegration-idasset-uid" + providerPlanId)
                        .providerId(providerPlanId)
                        .security(PlanSecurity.builder().type(PlanSecurityType.API_KEY.getLabel()).build())
                        .status(PlanStatus.PUBLISHED)
                        .build()
                )
                .referenceType(GenericPlanEntity.ReferenceType.API)
                .referenceId("environment-idintegration-idasset-uid")
                .build();
        }

        private static List<String> warningsOf(Runnable action) {
            var logger = (Logger) LoggerFactory.getLogger(IngestFederatedApisUseCase.class);
            var appender = new ListAppender<ILoggingEvent>();
            appender.start();
            logger.addAppender(appender);
            try {
                action.run();
            } finally {
                logger.detachAppender(appender);
            }
            return appender.list
                .stream()
                .filter(event -> event.getLevel() == Level.WARN)
                .map(ILoggingEvent::getFormattedMessage)
                .toList();
        }

        @Test
        void should_skip_a_plan_without_type_and_update_the_other_plans() {
            givenAnIngestJob(INGEST_JOB);
            var apiToIngest = IntegrationApiFixtures.anIntegrationApiForIntegration(INTEGRATION_ID)
                .toBuilder()
                .plans(
                    List.of(
                        new IntegrationApi.Plan("plan-mtls", "mTLS plan", null, null, List.of()),
                        new IntegrationApi.Plan("plan1", "Renamed plan", null, IntegrationApi.PlanType.API_KEY, List.of())
                    )
                )
                .build();
            givenExistingApi(ApiFixtures.aFederatedApi().toBuilder().id(ENVIRONMENT_ID + INTEGRATION_ID + "asset-uid").build());
            givenExistingPlans(
                Plan.builder()
                    .id("environment-idintegration-idasset-uidplan1")
                    .name("My Plan 1")
                    .definitionVersion(DefinitionVersion.FEDERATED)
                    .federatedPlanDefinition(
                        FederatedPlan.builder()
                            .id("environment-idintegration-idasset-uidplan1")
                            .providerId("plan1")
                            .security(PlanSecurity.builder().type(PlanSecurityType.API_KEY.getLabel()).build())
                            .status(PlanStatus.PUBLISHED)
                            .build()
                    )
                    .referenceType(GenericPlanEntity.ReferenceType.API)
                    .referenceId("environment-idintegration-idasset-uid")
                    .build()
            );

            useCase
                .execute(new IngestFederatedApisUseCase.Input(ORGANIZATION_ID, INGEST_JOB_ID, List.of(apiToIngest), false))
                .test()
                .awaitDone(10, TimeUnit.SECONDS);

            assertThat(planCrudService.storage())
                .extracting(Plan::getId, Plan::getName)
                .containsExactly(tuple("environment-idintegration-idasset-uidplan1", "Renamed plan"));
        }

        @Test
        void should_update_plans_if_exist() {
            // Given
            givenAnIngestJob(INGEST_JOB);
            var apiToIngest = (IntegrationApiFixtures.anIntegrationApiForIntegration(INTEGRATION_ID)
                    .toBuilder()
                    .plans(
                        List.of(
                            new IntegrationApi.Plan(
                                "plan1",
                                "Updated Plan 1",
                                "Updated description 1",
                                IntegrationApi.PlanType.API_KEY,
                                List.of()
                            )
                        )
                    )
                    .build());
            givenExistingApi(
                ApiFixtures.aFederatedApi()
                    .toBuilder()
                    .id(ENVIRONMENT_ID + INTEGRATION_ID + "asset-uid")
                    .name("api-1")
                    .description("my description")
                    .version("1.1.1")
                    .build()
            );
            givenExistingPlans(
                Plan.builder()
                    .id("environment-idintegration-idasset-uidplan1")
                    .name("My Plan 1")
                    .description("Description 1")
                    .createdAt(INSTANT_NOW.atZone(ZoneId.systemDefault()))
                    .definitionVersion(DefinitionVersion.FEDERATED)
                    .federatedPlanDefinition(
                        FederatedPlan.builder()
                            .id("generated-id")
                            .providerId("plan1")
                            .security(PlanSecurity.builder().type(PlanSecurityType.API_KEY.getLabel()).build())
                            .status(PlanStatus.PUBLISHED)
                            .mode(PlanMode.STANDARD)
                            .build()
                    )
                    .validation(Plan.PlanValidationType.MANUAL)
                    .referenceType(GenericPlanEntity.ReferenceType.API)
                    .referenceId("environment-idintegration-idasset-uid")
                    .build()
            );
            TimeProvider.overrideClock(Clock.fixed(UPDATE_TIME, ZoneId.systemDefault()));

            // When
            useCase
                .execute(new IngestFederatedApisUseCase.Input(ORGANIZATION_ID, INGEST_JOB_ID, List.of(apiToIngest), false))
                .test()
                .awaitDone(10, TimeUnit.SECONDS);

            // Then
            SoftAssertions.assertSoftly(soft ->
                soft
                    .assertThat(planCrudService.storage())
                    .containsExactlyInAnyOrder(
                        Plan.builder()
                            .id("environment-idintegration-idasset-uidplan1")
                            .name("Updated Plan 1")
                            .description("Updated description 1")
                            .environmentId(ENVIRONMENT_ID)
                            .validation(Plan.PlanValidationType.MANUAL)
                            .referenceId("environment-idintegration-idasset-uid")
                            .referenceType(io.gravitee.rest.api.model.v4.plan.GenericPlanEntity.ReferenceType.API)
                            .federatedPlanDefinition(
                                FederatedPlan.builder()
                                    .id("generated-id")
                                    .providerId("plan1")
                                    .security(PlanSecurity.builder().type(PlanSecurityType.API_KEY.getLabel()).build())
                                    .status(PlanStatus.PUBLISHED)
                                    .mode(PlanMode.STANDARD)
                                    .build()
                            )
                            .createdAt(INSTANT_NOW.atZone(ZoneId.systemDefault()))
                            .updatedAt(UPDATE_TIME.atZone(ZoneId.systemDefault()))
                            .build()
                    )
            );
        }

        @Test
        void should_set_the_api_environment_on_an_existing_plan_stored_without_one() {
            // Given
            givenAnIngestJob(INGEST_JOB);
            givenExistingApi(ApiFixtures.aFederatedApi().toBuilder().id(ENVIRONMENT_ID + INTEGRATION_ID + "asset-uid").build());
            givenExistingPlans(aStoredFederatedPlan(null));

            // When
            useCase
                .execute(
                    new IngestFederatedApisUseCase.Input(ORGANIZATION_ID, INGEST_JOB_ID, List.of(anIntegrationApiWithOnePlan()), false)
                )
                .test()
                .awaitDone(10, TimeUnit.SECONDS);

            // Then
            assertThat(planCrudService.storage())
                .extracting(Plan::getId, Plan::getEnvironmentId)
                .containsExactly(tuple("environment-idintegration-idasset-uidplan1", ENVIRONMENT_ID));
        }

        @Test
        void should_keep_the_environment_stored_on_an_existing_plan() {
            // Given
            givenAnIngestJob(INGEST_JOB);
            givenExistingApi(ApiFixtures.aFederatedApi().toBuilder().id(ENVIRONMENT_ID + INTEGRATION_ID + "asset-uid").build());
            givenExistingPlans(aStoredFederatedPlan("stored-environment-id"));

            // When
            useCase
                .execute(
                    new IngestFederatedApisUseCase.Input(ORGANIZATION_ID, INGEST_JOB_ID, List.of(anIntegrationApiWithOnePlan()), false)
                )
                .test()
                .awaitDone(10, TimeUnit.SECONDS);

            // Then
            assertThat(planCrudService.storage())
                .extracting(Plan::getId, Plan::getEnvironmentId)
                .containsExactly(tuple("environment-idintegration-idasset-uidplan1", "stored-environment-id"));
        }

        @Test
        void should_create_new_plan_in_the_environment_of_the_api() {
            // Given
            givenAnIngestJob(INGEST_JOB);
            var apiToIngest = anIntegrationApiWithOnePlan();
            givenExistingApi(ApiFixtures.aFederatedApi().toBuilder().id(ENVIRONMENT_ID + INTEGRATION_ID + "asset-uid").build());

            // When
            useCase
                .execute(new IngestFederatedApisUseCase.Input(ORGANIZATION_ID, INGEST_JOB_ID, List.of(apiToIngest), false))
                .test()
                .awaitDone(10, TimeUnit.SECONDS);

            // Then
            assertThat(planCrudService.storage())
                .extracting(Plan::getId, Plan::getEnvironmentId)
                .containsExactly(tuple("environment-idintegration-idasset-uidplan1", ENVIRONMENT_ID));
        }

        @Test
        void should_delete_plans_if_ingest_doesnt_contain() {
            // Given
            givenAnIngestJob(INGEST_JOB);
            var apiToIngest = (IntegrationApiFixtures.anIntegrationApiForIntegration(INTEGRATION_ID).toBuilder().build());
            givenExistingApi(
                ApiFixtures.aFederatedApi()
                    .toBuilder()
                    .id(ENVIRONMENT_ID + INTEGRATION_ID + "asset-uid")
                    .name("api-1")
                    .description("my description")
                    .version("1.1.1")
                    .build()
            );
            givenExistingPlans(
                Plan.builder()
                    .id("environment-idintegration-idasset-uidplan1")
                    .name("My Plan 1")
                    .description("Description 1")
                    .createdAt(INSTANT_NOW.atZone(ZoneId.systemDefault()))
                    .definitionVersion(DefinitionVersion.FEDERATED)
                    .federatedPlanDefinition(
                        FederatedPlan.builder()
                            .id("generated-id")
                            .providerId("plan1")
                            .security(PlanSecurity.builder().type(PlanSecurityType.API_KEY.getLabel()).build())
                            .status(PlanStatus.PUBLISHED)
                            .mode(PlanMode.STANDARD)
                            .build()
                    )
                    .validation(Plan.PlanValidationType.MANUAL)
                    .referenceId("environment-idintegration-idasset-uid")
                    .referenceType(GenericPlanEntity.ReferenceType.API)
                    .build()
            );
            TimeProvider.overrideClock(Clock.fixed(UPDATE_TIME, ZoneId.systemDefault()));

            // When
            useCase
                .execute(new IngestFederatedApisUseCase.Input(ORGANIZATION_ID, INGEST_JOB_ID, List.of(apiToIngest), false))
                .test()
                .awaitDone(10, TimeUnit.SECONDS);

            // Then
            SoftAssertions.assertSoftly(soft ->
                soft
                    .assertThat(planCrudService.storage())
                    .doesNotContain(Plan.builder().id("environment-idintegration-idasset-uidplan1").build())
            );
        }

        @Test
        void should_remove_a_dropped_plan_even_when_the_agent_refuses_to_unsubscribe() {
            // Given
            givenAnIngestJob(INGEST_JOB);
            givenAnExistingIngestedApi();
            givenExistingPlans(aFederatedPlan("plan1"), aFederatedPlan("plan2"));
            subscriptionCrudService.initWith(List.of(anAcceptedSubscriptionOn("plan1")));
            integrationAgent.configureUnsubscribeFailureFor(
                INTEGRATION_ID,
                new IntegrationAgentRefusedException(INTEGRATION_ID, IntegrationAgentState.AGENT_DOWNGRADED_MESSAGE)
            );

            // When
            ingest(new IntegrationApi.Plan("plan2", "Renamed plan 2", null, IntegrationApi.PlanType.API_KEY, List.of()));

            // Then
            assertThat(planCrudService.storage())
                .extracting(Plan::getId, Plan::getName)
                .containsExactly(tuple("environment-idintegration-idasset-uidplan2", "Renamed plan 2"));
            assertThat(subscriptionCrudService.storage()).isEmpty();
        }

        @Test
        void should_keep_a_dropped_plan_and_warn_when_removing_its_subscriptions_fails() {
            givenAnIngestJob(INGEST_JOB);
            givenAnExistingIngestedApi();
            givenExistingPlans(aFederatedPlan("plan1"), aFederatedPlan("plan2"));
            subscriptionCrudService.initWith(List.of(anAcceptedSubscriptionOn("plan1")));
            doThrow(new IllegalStateException("Subscription store unavailable")).when(deleteSubscriptionDomainService).delete(any(), any());

            var warnings = warningsOf(() ->
                ingest(new IntegrationApi.Plan("plan2", "Renamed plan 2", null, IntegrationApi.PlanType.API_KEY, List.of()))
            );

            assertThat(warnings).singleElement().asString().contains(API_ID + "plan1", "removing its subscriptions or the plan failed");
            assertThat(planCrudService.storage())
                .extracting(Plan::getId, Plan::getName)
                .containsExactlyInAnyOrder(tuple(API_ID + "plan1", "Plan plan1"), tuple(API_ID + "plan2", "Renamed plan 2"));
            assertThat(subscriptionCrudService.storage())
                .extracting(SubscriptionEntity::getId, SubscriptionEntity::getStatus)
                .containsExactly(tuple("sub-1", SubscriptionEntity.Status.CLOSED));
        }

        @Test
        void should_keep_a_dropped_plan_and_warn_when_closing_its_subscriptions_fails() {
            givenAnIngestJob(INGEST_JOB);
            givenAnExistingIngestedApi();
            givenExistingPlans(aFederatedPlan("plan1"), aFederatedPlan("plan2"));
            subscriptionCrudService.initWith(List.of(anAcceptedSubscriptionOn("plan1")));
            doThrow(new IllegalStateException("Subscription store unavailable"))
                .when(closeSubscriptionDomainService)
                .closeWithoutUnsubscribingFromProvider(any(), any());

            var warnings = warningsOf(() ->
                ingest(new IntegrationApi.Plan("plan2", "Renamed plan 2", null, IntegrationApi.PlanType.API_KEY, List.of()))
            );

            assertThat(warnings).singleElement().asString().contains(API_ID + "plan1", "removing its subscriptions or the plan failed");
            assertThat(planCrudService.storage())
                .extracting(Plan::getId, Plan::getName)
                .containsExactlyInAnyOrder(tuple(API_ID + "plan1", "Plan plan1"), tuple(API_ID + "plan2", "Renamed plan 2"));
            assertThat(subscriptionCrudService.storage())
                .extracting(SubscriptionEntity::getId, SubscriptionEntity::getStatus)
                .containsExactly(tuple("sub-1", SubscriptionEntity.Status.ACCEPTED));
        }

        @Test
        void should_keep_a_dropped_plan_and_warn_when_deleting_the_plan_fails() {
            givenAnIngestJob(INGEST_JOB);
            givenAnExistingIngestedApi();
            givenExistingPlans(aFederatedPlan("plan1"), aFederatedPlan("plan2"));
            subscriptionCrudService.initWith(List.of(anAcceptedSubscriptionOn("plan1")));
            doThrow(new IllegalStateException("Plan store unavailable")).when(deletePlanDomainService).delete(any(), any());

            var warnings = warningsOf(() ->
                ingest(new IntegrationApi.Plan("plan2", "Renamed plan 2", null, IntegrationApi.PlanType.API_KEY, List.of()))
            );

            assertThat(warnings).singleElement().asString().contains(API_ID + "plan1", "removing its subscriptions or the plan failed");
            assertThat(planCrudService.storage())
                .extracting(Plan::getId, Plan::getName)
                .containsExactlyInAnyOrder(tuple(API_ID + "plan1", "Plan plan1"), tuple(API_ID + "plan2", "Renamed plan 2"));
            assertThat(subscriptionCrudService.storage()).isEmpty();
        }

        @Test
        void should_not_let_a_plan_sent_with_an_unsupported_type_follow_a_new_plan() {
            givenAnIngestJob(INGEST_JOB);
            givenAnExistingIngestedApi();
            givenExistingPlans(aFederatedPlan("plan-v1", "product-1"));
            subscriptionCrudService.initWith(List.of(anAcceptedSubscriptionOn("plan-v1")));

            ingest(
                new IntegrationApi.Plan("plan-v1", "Plan plan-v1", null, null, List.of(), "product-1"),
                aPlanOfProvider("plan-v2", "product-1", "Product 1 v2")
            );

            assertThat(planCrudService.storage())
                .extracting(Plan::getId, plan -> plan.getFederatedPlanDefinition().getProviderId())
                .containsExactlyInAnyOrder(tuple(API_ID + "plan-v1", "plan-v1"), tuple(API_ID + "plan-v2", "plan-v2"));
            assertThat(subscriptionCrudService.storage())
                .extracting(SubscriptionEntity::getPlanId, SubscriptionEntity::getStatus)
                .containsExactly(tuple(API_ID + "plan-v1", SubscriptionEntity.Status.ACCEPTED));
        }

        @Test
        void should_close_subscriptions_in_gravitee_only_when_the_provider_replaces_a_plan() {
            // Given
            givenAnIngestJob(INGEST_JOB);
            givenAnExistingIngestedApi();
            givenExistingPlans(aFederatedPlan("plan-v1"));
            subscriptionCrudService.initWith(List.of(anAcceptedSubscriptionOn("plan-v1")));

            // When
            ingest(aPlanOfProvider("plan-v2"));

            // Then
            assertThat(integrationAgent.closedSubscriptions(INTEGRATION_ID)).isNullOrEmpty();
            assertThat(auditCrudService.storage())
                .extracting(AuditEntity::getEvent)
                .contains(SubscriptionAuditEvent.SUBSCRIPTION_CLOSED.name());
            assertThat(subscriptionCrudService.storage()).isEmpty();
            assertThat(planCrudService.storage())
                .extracting(plan -> plan.getFederatedPlanDefinition().getProviderId())
                .containsExactly("plan-v2");
        }

        @Test
        void should_close_subscriptions_in_gravitee_only_when_the_provider_no_longer_sends_any_plan() {
            // Given
            givenAnIngestJob(INGEST_JOB);
            givenAnExistingIngestedApi();
            givenExistingPlans(aFederatedPlan("plan-v1"));
            subscriptionCrudService.initWith(List.of(anAcceptedSubscriptionOn("plan-v1")));

            // When
            ingest();

            // Then
            assertThat(integrationAgent.closedSubscriptions(INTEGRATION_ID)).isNullOrEmpty();
            assertThat(auditCrudService.storage())
                .extracting(AuditEntity::getEvent)
                .contains(SubscriptionAuditEvent.SUBSCRIPTION_CLOSED.name());
            assertThat(subscriptionCrudService.storage()).isEmpty();
            assertThat(planCrudService.storage()).isEmpty();
        }

        private void givenAnExistingIngestedApi() {
            givenExistingApi(
                ApiFixtures.aFederatedApi().toBuilder().id(API_ID).originContext(new OriginContext.Integration(INTEGRATION_ID)).build()
            );
        }

        @Test
        void should_create_update_plan_audit_log() {
            //Given
            givenAnIngestJob(INGEST_JOB);
            var apiToIngest = (IntegrationApiFixtures.anIntegrationApiForIntegration(INTEGRATION_ID)
                    .toBuilder()
                    .plans(
                        List.of(
                            new IntegrationApi.Plan(
                                "plan1",
                                "Updated Plan 1",
                                "Updated description 1",
                                IntegrationApi.PlanType.API_KEY,
                                List.of()
                            )
                        )
                    )
                    .build());
            givenExistingApi(
                ApiFixtures.aFederatedApi()
                    .toBuilder()
                    .id(ENVIRONMENT_ID + INTEGRATION_ID + "asset-uid")
                    .name("api-1")
                    .description("my description")
                    .version("1.1.1")
                    .build()
            );
            givenExistingPlans(
                Plan.builder()
                    .id("environment-idintegration-idasset-uidplan1")
                    .name("My Plan 1")
                    .description("Description 1")
                    .createdAt(INSTANT_NOW.atZone(ZoneId.systemDefault()))
                    .definitionVersion(DefinitionVersion.FEDERATED)
                    .referenceId("environment-idintegration-idasset-uid")
                    .referenceType(GenericPlanEntity.ReferenceType.API)
                    .federatedPlanDefinition(
                        FederatedPlan.builder()
                            .id("generated-id")
                            .providerId("plan1")
                            .security(PlanSecurity.builder().type(PlanSecurityType.API_KEY.getLabel()).build())
                            .status(PlanStatus.PUBLISHED)
                            .mode(PlanMode.STANDARD)
                            .build()
                    )
                    .validation(Plan.PlanValidationType.MANUAL)
                    .build()
            );

            // When
            useCase
                .execute(new IngestFederatedApisUseCase.Input(ORGANIZATION_ID, INGEST_JOB_ID, List.of(apiToIngest), false))
                .test()
                .awaitDone(10, TimeUnit.SECONDS);

            assertThat(auditCrudService.storage())
                .usingRecursiveFieldByFieldElementComparatorIgnoringFields("patch")
                .contains(
                    // Plan Update Audit
                    AuditEntity.builder()
                        .id("generated-id")
                        .organizationId(ORGANIZATION_ID)
                        .environmentId(ENVIRONMENT_ID)
                        .referenceType(AuditEntity.AuditReferenceType.API)
                        .referenceId("environment-idintegration-idasset-uid")
                        .user(USER_ID)
                        .properties(Map.of("PLAN", "environment-idintegration-idasset-uidplan1"))
                        .event(PlanAuditEvent.PLAN_UPDATED.name())
                        .createdAt(INSTANT_NOW.atZone(ZoneId.systemDefault()))
                        .build()
                );
        }

        private IntegrationApi anIntegrationApiWithOnePlan() {
            return IntegrationApiFixtures.anIntegrationApiForIntegration(INTEGRATION_ID)
                .toBuilder()
                .plans(List.of(new IntegrationApi.Plan("plan1", "My Plan 1", "Description 1", IntegrationApi.PlanType.API_KEY, List.of())))
                .build();
        }

        private Plan aStoredFederatedPlan(String environmentId) {
            return Plan.builder()
                .id("environment-idintegration-idasset-uidplan1")
                .name("My Plan 1")
                .description("Description 1")
                .environmentId(environmentId)
                .createdAt(INSTANT_NOW.atZone(ZoneId.systemDefault()))
                .definitionVersion(DefinitionVersion.FEDERATED)
                .federatedPlanDefinition(
                    FederatedPlan.builder()
                        .id("generated-id")
                        .providerId("plan1")
                        .security(PlanSecurity.builder().type(PlanSecurityType.API_KEY.getLabel()).build())
                        .status(PlanStatus.PUBLISHED)
                        .mode(PlanMode.STANDARD)
                        .build()
                )
                .validation(Plan.PlanValidationType.MANUAL)
                .referenceType(GenericPlanEntity.ReferenceType.API)
                .referenceId("environment-idintegration-idasset-uid")
                .build();
        }
    }

    @Nested
    class MtlsPlan {

        private static final String API_ID = ENVIRONMENT_ID + INTEGRATION_ID + "asset-uid";
        // Plan ids pinned as literals: an OAuth2 plan ingested before mTLS existed must keep its Gravitee id.
        private static final String OAUTH2_PLAN_ID = "environment-idintegration-idasset-uidplan1";
        private static final String MTLS_PLAN_ID = "environment-idintegration-idasset-uidplan1-mtls";

        @BeforeEach
        void setUp() {
            givenAnIngestJob(INGEST_JOB);
        }

        @Test
        void should_keep_the_oauth2_plan_id_and_its_subscriptions_when_the_mtls_plan_is_added() {
            // Given
            givenAgentCapabilities(IntegrationAgentState.MTLS, IntegrationAgentState.IDENTITY);
            givenExistingApi(ApiFixtures.aFederatedApi().toBuilder().id(API_ID).build());
            givenExistingPlans(aStoredPlan(OAUTH2_PLAN_ID, "plan1", PlanSecurityType.OAUTH2, Plan.PlanValidationType.MANUAL));
            givenAcceptedSubscription("subscription-1", OAUTH2_PLAN_ID);

            // When
            reIngest(oauth2AndMtlsPlans());

            // Then
            assertThat(planCrudService.storage())
                .extracting(Plan::getId, plan -> plan.getFederatedPlanDefinition().getSecurity().getType())
                .containsExactlyInAnyOrder(tuple(OAUTH2_PLAN_ID, "oauth2"), tuple(MTLS_PLAN_ID, "mtls"));
            assertThat(subscriptionCrudService.storage())
                .extracting(SubscriptionEntity::getId, SubscriptionEntity::getPlanId, SubscriptionEntity::getStatus)
                .containsExactly(tuple("subscription-1", OAUTH2_PLAN_ID, SubscriptionEntity.Status.ACCEPTED));
        }

        @Test
        void should_create_the_mtls_plan_with_manual_validation_then_keep_the_validation_set_by_the_api_owner() {
            // Given
            givenAgentCapabilities(IntegrationAgentState.MTLS, IntegrationAgentState.IDENTITY);
            reIngest(oauth2AndMtlsPlans());
            assertThat(planCrudService.getById(MTLS_PLAN_ID).getValidation()).isEqualTo(Plan.PlanValidationType.MANUAL);
            planCrudService.update(planCrudService.getById(MTLS_PLAN_ID).toBuilder().validation(Plan.PlanValidationType.AUTO).build());

            // When
            reIngest(oauth2AndMtlsPlans());

            // Then
            assertThat(planCrudService.getById(MTLS_PLAN_ID).getValidation()).isEqualTo(Plan.PlanValidationType.AUTO);
            assertThat(planCrudService.getById(OAUTH2_PLAN_ID).getValidation()).isEqualTo(Plan.PlanValidationType.MANUAL);
        }

        @Test
        void should_keep_the_validation_set_by_the_api_owner_on_an_existing_oauth2_plan() {
            // Given
            givenAgentCapabilities(IntegrationAgentState.MTLS, IntegrationAgentState.IDENTITY);
            givenExistingApi(ApiFixtures.aFederatedApi().toBuilder().id(API_ID).build());
            givenExistingPlans(aStoredPlan(OAUTH2_PLAN_ID, "plan1", PlanSecurityType.OAUTH2, Plan.PlanValidationType.AUTO));

            // When
            reIngest(oauth2AndMtlsPlans());

            // Then
            assertThat(planCrudService.getById(OAUTH2_PLAN_ID).getValidation()).isEqualTo(Plan.PlanValidationType.AUTO);
        }

        @Test
        void should_keep_automatic_validation_on_oauth2_and_mtls_plans_across_two_reingests() {
            // Given
            givenAgentCapabilities(IntegrationAgentState.MTLS, IntegrationAgentState.IDENTITY);
            reIngest(oauth2AndMtlsPlans());
            planCrudService.update(planCrudService.getById(OAUTH2_PLAN_ID).toBuilder().validation(Plan.PlanValidationType.AUTO).build());
            planCrudService.update(planCrudService.getById(MTLS_PLAN_ID).toBuilder().validation(Plan.PlanValidationType.AUTO).build());

            // When
            reIngest(oauth2AndMtlsPlans());
            reIngest(oauth2AndMtlsPlans());

            // Then
            assertThat(planCrudService.storage())
                .extracting(Plan::getId, Plan::getValidation)
                .containsExactlyInAnyOrder(
                    tuple(OAUTH2_PLAN_ID, Plan.PlanValidationType.AUTO),
                    tuple(MTLS_PLAN_ID, Plan.PlanValidationType.AUTO)
                );
        }

        @Test
        void should_leave_an_existing_plan_as_stored_when_its_incoming_type_differs() {
            // Given
            givenAgentCapabilities(IntegrationAgentState.MTLS, IntegrationAgentState.IDENTITY);
            givenExistingApi(ApiFixtures.aFederatedApi().toBuilder().id(API_ID).build());
            var stored = aStoredPlan(OAUTH2_PLAN_ID, "plan1", PlanSecurityType.OAUTH2, Plan.PlanValidationType.MANUAL);
            givenExistingPlans(stored);

            // When
            reIngest(
                IntegrationApiFixtures.anIntegrationApiForIntegration(INTEGRATION_ID)
                    .toBuilder()
                    .plans(List.of(new IntegrationApi.Plan("plan1", "Renamed", "Renamed plan", IntegrationApi.PlanType.MTLS, List.of())))
                    .build()
            );

            // Then
            assertThat(planCrudService.storage()).containsExactly(stored);
        }

        @Test
        void should_update_an_existing_plan_whose_type_is_stored_as_the_enum_name() {
            // Given
            givenAgentCapabilities(IntegrationAgentState.MTLS, IntegrationAgentState.IDENTITY);
            givenExistingApi(ApiFixtures.aFederatedApi().toBuilder().id(API_ID).build());
            var stored = aStoredPlan(OAUTH2_PLAN_ID, "plan1", PlanSecurityType.OAUTH2, Plan.PlanValidationType.MANUAL);
            stored.getFederatedPlanDefinition().setSecurity(PlanSecurity.builder().type(PlanSecurityType.OAUTH2.name()).build());
            givenExistingPlans(stored);

            // When
            reIngest(
                IntegrationApiFixtures.anIntegrationApiForIntegration(INTEGRATION_ID)
                    .toBuilder()
                    .plans(List.of(new IntegrationApi.Plan("plan1", "Renamed", "Renamed plan", IntegrationApi.PlanType.OAUTH2, List.of())))
                    .build()
            );

            // Then
            assertThat(planCrudService.storage()).extracting(Plan::getId, Plan::getName).containsExactly(tuple(OAUTH2_PLAN_ID, "Renamed"));
        }

        @Test
        void should_not_create_the_mtls_plan_when_the_agent_does_not_report_mtls() {
            // Given
            givenAgentCapabilities(IntegrationAgentState.IDENTITY);

            // When
            reIngest(oauth2AndMtlsPlans());

            // Then
            assertThat(planCrudService.storage()).extracting(Plan::getId).containsExactly(OAUTH2_PLAN_ID);
        }

        @Test
        void should_not_add_the_mtls_plan_to_an_ingested_api_when_the_agent_never_reported_its_state() {
            // Given
            givenExistingApi(ApiFixtures.aFederatedApi().toBuilder().id(API_ID).build());
            givenExistingPlans(aStoredPlan(OAUTH2_PLAN_ID, "plan1", PlanSecurityType.OAUTH2, Plan.PlanValidationType.MANUAL));

            // When
            reIngest(oauth2AndMtlsPlans());

            // Then
            assertThat(planCrudService.storage()).extracting(Plan::getId).containsExactly(OAUTH2_PLAN_ID);
        }

        @Test
        void should_keep_an_ingested_mtls_plan_and_its_subscriptions_when_the_agent_no_longer_reports_mtls() {
            // Given
            givenAgentCapabilities(IntegrationAgentState.IDENTITY);
            givenExistingApi(ApiFixtures.aFederatedApi().toBuilder().id(API_ID).build());
            givenExistingPlans(
                aStoredPlan(OAUTH2_PLAN_ID, "plan1", PlanSecurityType.OAUTH2, Plan.PlanValidationType.MANUAL),
                aStoredPlan(MTLS_PLAN_ID, "plan1-mtls", PlanSecurityType.MTLS, Plan.PlanValidationType.MANUAL)
            );
            givenAcceptedSubscription("subscription-1", MTLS_PLAN_ID);

            // When
            reIngest(oauth2AndMtlsPlans());

            // Then
            assertThat(planCrudService.storage()).extracting(Plan::getId).containsExactlyInAnyOrder(OAUTH2_PLAN_ID, MTLS_PLAN_ID);
            assertThat(subscriptionCrudService.storage())
                .extracting(SubscriptionEntity::getId, SubscriptionEntity::getStatus)
                .containsExactly(tuple("subscription-1", SubscriptionEntity.Status.ACCEPTED));
        }

        @Test
        void should_follow_the_oauth2_and_mtls_plans_of_a_new_product_version_sharing_one_stable_id() {
            givenAgentCapabilities(IntegrationAgentState.MTLS, IntegrationAgentState.IDENTITY);
            givenExistingApi(ApiFixtures.aFederatedApi().toBuilder().id(API_ID).build());
            var oauth2Plan = aStoredPlan(OAUTH2_PLAN_ID, "plan1", PlanSecurityType.OAUTH2, Plan.PlanValidationType.MANUAL);
            oauth2Plan.getFederatedPlanDefinition().setStableId("product-1");
            var mtlsPlan = aStoredPlan(MTLS_PLAN_ID, "plan1-mtls", PlanSecurityType.MTLS, Plan.PlanValidationType.MANUAL);
            mtlsPlan.getFederatedPlanDefinition().setStableId("product-1");
            givenExistingPlans(oauth2Plan, mtlsPlan);
            subscriptionCrudService.initWith(List.of(anAcceptedSubscriptionOn("plan1")));

            reIngest(aNewProductVersion(true));

            assertThat(planCrudService.storage())
                .extracting(Plan::getId, plan -> plan.getFederatedPlanDefinition().getProviderId())
                .containsExactlyInAnyOrder(tuple(OAUTH2_PLAN_ID, "plan2"), tuple(MTLS_PLAN_ID, "plan2-mtls"));
            assertThat(subscriptionCrudService.storage())
                .extracting(SubscriptionEntity::getStatus)
                .containsExactly(SubscriptionEntity.Status.ACCEPTED);
        }

        @Test
        void should_keep_an_oauth2_plan_ingested_before_stable_ids_when_a_new_version_also_brings_an_mtls_plan() {
            givenAgentCapabilities(IntegrationAgentState.MTLS, IntegrationAgentState.IDENTITY);
            givenExistingApi(ApiFixtures.aFederatedApi().toBuilder().id(API_ID).build());
            givenExistingPlans(aStoredPlan(OAUTH2_PLAN_ID, "plan1", PlanSecurityType.OAUTH2, Plan.PlanValidationType.MANUAL));
            subscriptionCrudService.initWith(List.of(anAcceptedSubscriptionOn("plan1")));

            reIngest(aNewProductVersion(true));

            assertThat(planCrudService.storage())
                .extracting(Plan::getId, plan -> plan.getFederatedPlanDefinition().getProviderId())
                .containsExactlyInAnyOrder(tuple(OAUTH2_PLAN_ID, "plan2"), tuple(API_ID + "plan2-mtls", "plan2-mtls"));
            assertThat(subscriptionCrudService.storage())
                .extracting(SubscriptionEntity::getStatus)
                .containsExactly(SubscriptionEntity.Status.ACCEPTED);
        }

        @Test
        void should_keep_an_oauth2_plan_ingested_before_stable_ids_when_the_new_mtls_plan_is_held_back() {
            givenAgentCapabilities(IntegrationAgentState.IDENTITY);
            givenExistingApi(ApiFixtures.aFederatedApi().toBuilder().id(API_ID).build());
            givenExistingPlans(aStoredPlan(OAUTH2_PLAN_ID, "plan1", PlanSecurityType.OAUTH2, Plan.PlanValidationType.MANUAL));
            subscriptionCrudService.initWith(List.of(anAcceptedSubscriptionOn("plan1")));

            reIngest(aNewProductVersion(true));

            assertThat(planCrudService.storage())
                .extracting(Plan::getId, plan -> plan.getFederatedPlanDefinition().getProviderId())
                .containsExactly(tuple(OAUTH2_PLAN_ID, "plan2"));
            assertThat(subscriptionCrudService.storage())
                .extracting(SubscriptionEntity::getStatus)
                .containsExactly(SubscriptionEntity.Status.ACCEPTED);
        }

        @Test
        void should_not_keep_a_plan_ingested_before_stable_ids_when_the_only_new_plan_has_another_security_type() {
            givenExistingApi(ApiFixtures.aFederatedApi().toBuilder().id(API_ID).build());
            givenExistingPlans(aStoredPlan(OAUTH2_PLAN_ID, "plan1", PlanSecurityType.API_KEY, Plan.PlanValidationType.MANUAL));
            subscriptionCrudService.initWith(List.of(anAcceptedSubscriptionOn("plan1")));

            reIngest(aNewProductVersion(false));

            assertThat(planCrudService.storage()).extracting(Plan::getId).containsExactly(API_ID + "plan2");
            assertThat(subscriptionCrudService.storage()).isEmpty();
        }

        private IntegrationApi aNewProductVersion(boolean withMtlsPlan) {
            var oauth2Plan = new IntegrationApi.Plan("plan2", "Gold", "Gold plan", IntegrationApi.PlanType.OAUTH2, List.of(), "product-1");
            var mtlsPlan = new IntegrationApi.Plan(
                "plan2-mtls",
                "Gold (mTLS)",
                "Gold plan",
                IntegrationApi.PlanType.MTLS,
                List.of(),
                "product-1"
            );
            return IntegrationApiFixtures.anIntegrationApiForIntegration(INTEGRATION_ID)
                .toBuilder()
                .plans(withMtlsPlan ? List.of(oauth2Plan, mtlsPlan) : List.of(oauth2Plan))
                .pages(List.of())
                .build();
        }

        private void givenAgentCapabilities(String... capabilities) {
            integrationCrudService.updateAgentState(INTEGRATION_ID, current ->
                IntegrationAgentState.initial().connected(Set.of(capabilities), "organization-1")
            );
        }

        private void givenAcceptedSubscription(String id, String planId) {
            subscriptionCrudService.initWith(
                List.of(
                    SubscriptionFixtures.aSubscription()
                        .toBuilder()
                        .id(id)
                        .apiId(API_ID)
                        .referenceId(API_ID)
                        .planId(planId)
                        .status(SubscriptionEntity.Status.ACCEPTED)
                        .build()
                )
            );
        }

        private void reIngest(IntegrationApi api) {
            useCase
                .execute(new IngestFederatedApisUseCase.Input(ORGANIZATION_ID, INGEST_JOB_ID, List.of(api), false))
                .test()
                .awaitDone(10, TimeUnit.SECONDS)
                .assertNoErrors();
        }

        private IntegrationApi oauth2AndMtlsPlans() {
            return IntegrationApiFixtures.anIntegrationApiForIntegration(INTEGRATION_ID)
                .toBuilder()
                .plans(
                    List.of(
                        new IntegrationApi.Plan("plan1", "Gold", "Gold plan", IntegrationApi.PlanType.OAUTH2, List.of()),
                        new IntegrationApi.Plan("plan1-mtls", "Gold (mTLS)", "Gold plan", IntegrationApi.PlanType.MTLS, List.of())
                    )
                )
                .build();
        }

        private Plan aStoredPlan(String id, String providerId, PlanSecurityType type, Plan.PlanValidationType validation) {
            return Plan.builder()
                .id(id)
                .name("Gold")
                .description("Gold plan")
                .environmentId(ENVIRONMENT_ID)
                .createdAt(INSTANT_NOW.atZone(ZoneId.systemDefault()))
                .definitionVersion(DefinitionVersion.FEDERATED)
                .federatedPlanDefinition(
                    FederatedPlan.builder()
                        .id(id)
                        .providerId(providerId)
                        .security(PlanSecurity.builder().type(type.getLabel()).build())
                        .status(PlanStatus.PUBLISHED)
                        .mode(PlanMode.STANDARD)
                        .build()
                )
                .validation(validation)
                .referenceType(GenericPlanEntity.ReferenceType.API)
                .referenceId(API_ID)
                .build();
        }
    }

    @Nested
    class PlanFollowedByStableId {

        @BeforeEach
        void setUp() {
            givenAnIngestJob(INGEST_JOB);
            givenExistingApi(
                ApiFixtures.aFederatedApi().toBuilder().id(API_ID).originContext(new OriginContext.Integration(INTEGRATION_ID)).build()
            );
        }

        @Test
        void should_keep_the_plan_and_its_subscriptions_when_a_new_version_of_the_product_is_ingested() {
            givenExistingPlans(aFederatedPlan("plan-v1", "product-1"));
            subscriptionCrudService.initWith(List.of(anAcceptedSubscriptionOn("plan-v1")));

            ingest(aPlanOfProvider("plan-v2", "product-1", "Product 1 v2"));

            assertThat(planCrudService.storage())
                .extracting(
                    Plan::getId,
                    Plan::getName,
                    plan -> plan.getFederatedPlanDefinition().getProviderId(),
                    plan -> plan.getFederatedPlanDefinition().getStableId()
                )
                .containsExactly(tuple(API_ID + "plan-v1", "Product 1 v2", "plan-v2", "product-1"));
            thenTheSubscriptionIsStillAcceptedOn(API_ID + "plan-v1");
        }

        @Test
        void should_create_the_previous_version_with_another_id_when_the_provider_sends_it_again_next_to_the_followed_one() {
            givenExistingPlans(aFederatedPlan("plan-v1", "product-1"));
            subscriptionCrudService.initWith(List.of(anAcceptedSubscriptionOn("plan-v1")));
            ingest(aPlanOfProvider("plan-v2", "product-1", "Product 1 v2"));

            ingest(aPlanOfProvider("plan-v1", "product-1", "Product 1 v1"), aPlanOfProvider("plan-v2", "product-1", "Product 1 v2"));

            assertThat(planCrudService.storage())
                .extracting(
                    Plan::getId,
                    plan -> plan.getFederatedPlanDefinition().getId(),
                    plan -> plan.getFederatedPlanDefinition().getProviderId()
                )
                .containsExactlyInAnyOrder(
                    tuple(API_ID + "plan-v1", API_ID + "plan-v1", "plan-v2"),
                    tuple("generated-id", "generated-id", "plan-v1")
                );
            thenTheSubscriptionIsStillAcceptedOn(API_ID + "plan-v1");
        }

        @Test
        void should_keep_following_a_plan_ingested_again_without_stable_id_after_a_new_version() {
            givenExistingPlans(aFederatedPlan("plan-v1", "product-1"));
            subscriptionCrudService.initWith(List.of(anAcceptedSubscriptionOn("plan-v1")));

            ingest(aPlanOfProvider("plan-v2", "product-1", "Product 1"));
            ingest(aPlanOfProvider("plan-v2"));

            assertThat(planCrudService.storage())
                .extracting(Plan::getId, plan -> plan.getFederatedPlanDefinition().getProviderId())
                .containsExactly(tuple(API_ID + "plan-v1", "plan-v2"));
            thenTheSubscriptionIsStillAcceptedOn(API_ID + "plan-v1");
        }

        @Test
        void should_keep_the_followed_plan_and_create_the_other_one_when_two_versions_are_ingested() {
            givenExistingPlans(aFederatedPlan("plan-v1", "product-1"));
            subscriptionCrudService.initWith(List.of(anAcceptedSubscriptionOn("plan-v1")));

            ingest(aPlanOfProvider("plan-v2", "product-1", "Product 1 v2"));
            ingest(aPlanOfProvider("plan-v2", "product-1", "Product 1 v2"), aPlanOfProvider("plan-v3", "product-1", "Product 1 v3"));

            assertThat(planCrudService.storage())
                .extracting(Plan::getId, plan -> plan.getFederatedPlanDefinition().getProviderId())
                .containsExactlyInAnyOrder(tuple(API_ID + "plan-v1", "plan-v2"), tuple(API_ID + "plan-v3", "plan-v3"));
            thenTheSubscriptionIsStillAcceptedOn(API_ID + "plan-v1");
        }

        @Test
        void should_replace_a_closed_plan_instead_of_following_it() {
            var closedPlan = aFederatedPlan("plan-v1", "product-1");
            closedPlan.getFederatedPlanDefinition().setStatus(PlanStatus.CLOSED);
            givenExistingPlans(closedPlan);

            ingest(aPlanOfProvider("plan-v2", "product-1", "Product 1"));

            assertThat(planCrudService.storage())
                .extracting(Plan::getId, Plan::getPlanStatus)
                .containsExactly(tuple(API_ID + "plan-v2", PlanStatus.PUBLISHED));
        }

        @Test
        void should_replace_the_plan_when_the_new_version_has_another_security_type() {
            givenExistingPlans(aFederatedPlan("plan-v1", "product-1"));
            subscriptionCrudService.initWith(List.of(anAcceptedSubscriptionOn("plan-v1")));

            ingest(new IntegrationApi.Plan("plan-v2", "Product 1", null, IntegrationApi.PlanType.OAUTH2, List.of(), "product-1"));

            assertThat(planCrudService.storage()).extracting(Plan::getId).containsExactly(API_ID + "plan-v2");
            assertThat(subscriptionCrudService.storage()).isEmpty();
        }

        @Test
        void should_record_the_stable_id_of_a_plan_ingested_before_the_agent_sent_one_and_follow_its_next_versions() {
            givenExistingPlans(aFederatedPlan("plan-v1"));
            subscriptionCrudService.initWith(List.of(anAcceptedSubscriptionOn("plan-v1")));

            ingest(aPlanOfProvider("plan-v1", "product-1", "Product 1"));
            assertThat(planCrudService.storage())
                .extracting(plan -> plan.getFederatedPlanDefinition().getStableId())
                .containsExactly("product-1");
            ingest(aPlanOfProvider("plan-v2", "product-1", "Product 1"));

            assertThat(planCrudService.storage())
                .extracting(Plan::getId, plan -> plan.getFederatedPlanDefinition().getProviderId())
                .containsExactly(tuple(API_ID + "plan-v1", "plan-v2"));
            thenTheSubscriptionIsStillAcceptedOn(API_ID + "plan-v1");
        }

        @Test
        void should_keep_a_plan_ingested_before_the_agent_sent_a_stable_id_when_its_only_plan_is_replaced() {
            givenExistingPlans(aFederatedPlan("plan-v1"));
            subscriptionCrudService.initWith(List.of(anAcceptedSubscriptionOn("plan-v1")));

            ingest(aPlanOfProvider("plan-v2", "product-1", "Product 1"));

            assertThat(planCrudService.storage())
                .extracting(
                    Plan::getId,
                    plan -> plan.getFederatedPlanDefinition().getProviderId(),
                    plan -> plan.getFederatedPlanDefinition().getStableId()
                )
                .containsExactly(tuple(API_ID + "plan-v1", "plan-v2", "product-1"));
            thenTheSubscriptionIsStillAcceptedOn(API_ID + "plan-v1");
        }

        @Test
        void should_not_guess_the_successor_of_a_plan_without_stable_id_when_several_plans_are_replaced() {
            givenExistingPlans(aFederatedPlan("plan-a-v1"), aFederatedPlan("plan-b-v1"));
            subscriptionCrudService.initWith(List.of(anAcceptedSubscriptionOn("plan-a-v1")));

            ingest(aPlanOfProvider("plan-a-v2", "product-a", "Product A"), aPlanOfProvider("plan-b-v2", "product-b", "Product B"));

            assertThat(planCrudService.storage())
                .extracting(Plan::getId)
                .containsExactlyInAnyOrder(API_ID + "plan-a-v2", API_ID + "plan-b-v2");
            assertThat(subscriptionCrudService.storage()).isEmpty();
            assertThat(integrationAgent.closedSubscriptions(INTEGRATION_ID)).isNullOrEmpty();
        }

        @Test
        void should_not_guess_the_successor_when_several_plans_without_stable_id_are_replaced_by_a_single_plan() {
            givenExistingPlans(aFederatedPlan("plan-a-v1"), aFederatedPlan("plan-b-v1"));
            subscriptionCrudService.initWith(List.of(anAcceptedSubscriptionOn("plan-a-v1")));

            ingest(aPlanOfProvider("plan-v2", "product-1", "Product 1"));

            assertThat(planCrudService.storage()).extracting(Plan::getId).containsExactly(API_ID + "plan-v2");
            assertThat(subscriptionCrudService.storage()).isEmpty();
        }

        @Test
        void should_not_guess_the_successor_of_a_plan_without_stable_id_when_several_plans_arrive() {
            givenExistingPlans(aFederatedPlan("plan-v1"));
            subscriptionCrudService.initWith(List.of(anAcceptedSubscriptionOn("plan-v1")));

            ingest(aPlanOfProvider("plan-a", "product-a", "Product A"), aPlanOfProvider("plan-b", "product-b", "Product B"));

            assertThat(planCrudService.storage()).extracting(Plan::getId).containsExactlyInAnyOrder(API_ID + "plan-a", API_ID + "plan-b");
            assertThat(subscriptionCrudService.storage()).isEmpty();
        }

        @Test
        void should_not_guess_the_successor_when_several_leaving_plans_share_the_stable_id() {
            givenExistingPlans(aFederatedPlan("plan-v1a", "product-1"), aFederatedPlan("plan-v1b", "product-1"));
            subscriptionCrudService.initWith(List.of(anAcceptedSubscriptionOn("plan-v1a")));

            ingest(aPlanOfProvider("plan-v2", "product-1", "Product 1"));

            assertThat(planCrudService.storage()).extracting(Plan::getId).containsExactly(API_ID + "plan-v2");
            assertThat(subscriptionCrudService.storage()).isEmpty();
        }

        @Test
        void should_not_guess_the_successor_when_several_arriving_plans_share_the_stable_id() {
            givenExistingPlans(aFederatedPlan("plan-v1", "product-1"));
            subscriptionCrudService.initWith(List.of(anAcceptedSubscriptionOn("plan-v1")));

            ingest(aPlanOfProvider("plan-v2a", "product-1", "Product 1"), aPlanOfProvider("plan-v2b", "product-1", "Product 1"));

            assertThat(planCrudService.storage())
                .extracting(Plan::getId)
                .containsExactlyInAnyOrder(API_ID + "plan-v2a", API_ID + "plan-v2b");
            assertThat(subscriptionCrudService.storage()).isEmpty();
        }

        @Test
        void should_replace_the_plan_when_an_agent_without_stable_id_sends_a_new_plan() {
            givenExistingPlans(aFederatedPlan("plan-v1", "product-1"));
            subscriptionCrudService.initWith(List.of(anAcceptedSubscriptionOn("plan-v1")));

            ingest(aPlanOfProvider("plan-v2"));

            assertThat(planCrudService.storage()).extracting(Plan::getId).containsExactly(API_ID + "plan-v2");
            assertThat(subscriptionCrudService.storage()).isEmpty();
            assertThat(integrationAgent.closedSubscriptions(INTEGRATION_ID)).isNullOrEmpty();
        }

        @Test
        void should_update_the_plan_name_when_the_product_is_renamed() {
            givenExistingPlans(aFederatedPlan("plan-v1", "product-1"));
            subscriptionCrudService.initWith(List.of(anAcceptedSubscriptionOn("plan-v1")));

            ingest(aPlanOfProvider("plan-v1", "product-1", "Renamed product"));

            assertThat(planCrudService.storage())
                .extracting(Plan::getId, Plan::getName)
                .containsExactly(tuple(API_ID + "plan-v1", "Renamed product"));
            thenTheSubscriptionIsStillAcceptedOn(API_ID + "plan-v1");
        }

        @Test
        void should_close_subscriptions_in_gravitee_only_when_the_product_is_deleted() {
            givenExistingPlans(aFederatedPlan("plan-v1", "product-1"));
            subscriptionCrudService.initWith(List.of(anAcceptedSubscriptionOn("plan-v1")));

            ingest();

            assertThat(planCrudService.storage()).isEmpty();
            assertThat(subscriptionCrudService.storage()).isEmpty();
            assertThat(integrationAgent.closedSubscriptions(INTEGRATION_ID)).isNullOrEmpty();
        }

        @Test
        void should_create_a_new_plan_when_the_new_plan_belongs_to_another_product() {
            givenExistingPlans(aFederatedPlan("plan-v1", "product-1"));
            subscriptionCrudService.initWith(List.of(anAcceptedSubscriptionOn("plan-v1")));

            ingest(aPlanOfProvider("plan-x", "product-2", "Product 2"));

            assertThat(planCrudService.storage()).extracting(Plan::getId).containsExactly(API_ID + "plan-x");
            assertThat(subscriptionCrudService.storage()).isEmpty();
            assertThat(integrationAgent.closedSubscriptions(INTEGRATION_ID)).isNullOrEmpty();
        }

        private void thenTheSubscriptionIsStillAcceptedOn(String planId) {
            assertThat(subscriptionCrudService.storage())
                .extracting(SubscriptionEntity::getId, SubscriptionEntity::getPlanId, SubscriptionEntity::getStatus)
                .containsExactly(tuple("sub-1", planId, SubscriptionEntity.Status.ACCEPTED));
            assertThat(integrationAgent.closedSubscriptions(INTEGRATION_ID)).isNullOrEmpty();
        }
    }

    @Nested
    class PlanNoLongerSentBySolace {

        private static final String API_ID = ENVIRONMENT_ID + INTEGRATION_ID + "asset-uid";
        private static final String OAUTH2_PLAN_ID = "environment-idintegration-idasset-uidplan1";
        private static final String MTLS_PLAN_ID = "environment-idintegration-idasset-uidplan1-mtls";
        private static final Date MARKED_AT = Date.from(INSTANT_NOW);

        @BeforeEach
        void setUp() {
            givenAnIngestJob(INGEST_JOB);
            integrationCrudService.update(new Integration.ApiIntegration(INTEGRATION_ID, null, null, "solace", null, null, null, null));
            integrationCrudService.updateAgentState(INTEGRATION_ID, current ->
                IntegrationAgentState.initial().connected(Set.of(IntegrationAgentState.MTLS, IntegrationAgentState.IDENTITY), "org-1")
            );
            givenExistingApi(ApiFixtures.aFederatedApi().toBuilder().id(API_ID).build());
        }

        @Test
        void should_notify_the_api_primary_owner_once_across_two_ingests() {
            // Given
            givenExistingPlans(aStoredPlan(OAUTH2_PLAN_ID, "plan1", PlanSecurityType.OAUTH2, PlanStatus.PUBLISHED, null));
            reIngest(mtlsPlanOnly());
            TimeProvider.overrideClock(Clock.fixed(UPDATE_TIME, ZoneId.systemDefault()));

            // When
            reIngest(mtlsPlanOnly());

            // Then
            assertThat(triggerNotificationDomainService.getPrimaryOwnerNotifications()).containsExactly(
                new FederatedPlanNotFoundApiHookContext(API_ID, OAUTH2_PLAN_ID)
            );
        }

        @Test
        void should_keep_the_plan_and_every_subscription_when_the_product_switched_to_mtls_only() {
            // Given
            givenExistingPlans(aStoredPlan(OAUTH2_PLAN_ID, "plan1", PlanSecurityType.OAUTH2, PlanStatus.PUBLISHED, null));
            givenSubscriptions(
                aSubscription("accepted", SubscriptionEntity.Status.ACCEPTED),
                aSubscription("pending", SubscriptionEntity.Status.PENDING),
                aSubscription("paused", SubscriptionEntity.Status.PAUSED),
                aSubscription("closed-in-gravitee-only", SubscriptionEntity.Status.CLOSED)
            );

            // When
            reIngest(mtlsPlanOnly());

            // Then
            assertThat(planCrudService.getById(OAUTH2_PLAN_ID).getFederatedPlanDefinition().getNotFoundSince()).isEqualTo(MARKED_AT);
            assertThat(planCrudService.getById(MTLS_PLAN_ID).getFederatedPlanDefinition().getNotFoundSince()).isNull();
            assertThat(subscriptionCrudService.storage())
                .extracting(SubscriptionEntity::getId, SubscriptionEntity::getStatus)
                .containsExactlyInAnyOrder(
                    tuple("accepted", SubscriptionEntity.Status.ACCEPTED),
                    tuple("pending", SubscriptionEntity.Status.PENDING),
                    tuple("paused", SubscriptionEntity.Status.PAUSED),
                    tuple("closed-in-gravitee-only", SubscriptionEntity.Status.CLOSED)
                );
        }

        @Test
        void should_mark_every_plan_no_longer_sent_when_notifying_the_owner_fails() {
            // Given
            givenExistingPlans(
                aStoredPlan(OAUTH2_PLAN_ID, "plan1", PlanSecurityType.OAUTH2, PlanStatus.PUBLISHED, null),
                aStoredPlan("api-key-plan", "plan2", PlanSecurityType.API_KEY, PlanStatus.PUBLISHED, null)
            );
            triggerNotificationDomainService.failPrimaryOwnerNotifications(new IllegalStateException("mail server down"));

            // When
            var warnings = PlanUpdate.warningsOf(() -> reIngest(mtlsPlanOnly()));

            // Then
            assertThat(warnings).noneMatch(warning -> warning.startsWith("Updating the mark"));
            assertThat(List.of(OAUTH2_PLAN_ID, "api-key-plan")).allSatisfy(planId ->
                assertThat(planCrudService.getById(planId).getFederatedPlanDefinition().getNotFoundSince()).isNotNull()
            );
        }

        @Test
        void should_audit_the_mark() {
            // Given
            givenExistingPlans(aStoredPlan(OAUTH2_PLAN_ID, "plan1", PlanSecurityType.OAUTH2, PlanStatus.PUBLISHED, null));

            // When
            reIngest(mtlsPlanOnly());

            // Then
            assertThat(auditCrudService.storage())
                .filteredOn(audit -> OAUTH2_PLAN_ID.equals(audit.getProperties().get(AuditProperties.PLAN.name())))
                .singleElement()
                .satisfies(audit -> {
                    assertThat(audit.getEvent()).isEqualTo(PlanAuditEvent.PLAN_UPDATED.name());
                    assertThat(audit.getReferenceId()).isEqualTo(API_ID);
                    assertThat(audit.getPatch()).contains("notFoundSince");
                });
        }

        @Test
        void should_keep_the_first_mark_across_later_ingests() {
            // Given
            givenExistingPlans(aStoredPlan(OAUTH2_PLAN_ID, "plan1", PlanSecurityType.OAUTH2, PlanStatus.PUBLISHED, null));
            reIngest(mtlsPlanOnly());
            TimeProvider.overrideClock(Clock.fixed(UPDATE_TIME, ZoneId.systemDefault()));

            // When
            reIngest(mtlsPlanOnly());

            // Then
            assertThat(planCrudService.getById(OAUTH2_PLAN_ID).getFederatedPlanDefinition().getNotFoundSince()).isEqualTo(MARKED_AT);
            assertThat(auditCrudService.storage())
                .filteredOn(audit -> OAUTH2_PLAN_ID.equals(audit.getProperties().get(AuditProperties.PLAN.name())))
                .hasSize(1);
        }

        @Test
        void should_remove_the_mark_when_the_provider_sends_the_plan_again() {
            // Given
            givenExistingPlans(aStoredPlan(OAUTH2_PLAN_ID, "plan1", PlanSecurityType.OAUTH2, PlanStatus.PUBLISHED, MARKED_AT));
            givenSubscriptions(aSubscription("accepted", SubscriptionEntity.Status.ACCEPTED));

            // When
            reIngest(withPlans(new IntegrationApi.Plan("plan1", "Gold", "Gold plan", IntegrationApi.PlanType.OAUTH2, List.of())));

            // Then
            assertThat(planCrudService.getById(OAUTH2_PLAN_ID).getFederatedPlanDefinition().getNotFoundSince()).isNull();
            assertThat(triggerNotificationDomainService.getPrimaryOwnerNotifications()).isEmpty();
            assertThat(subscriptionCrudService.storage())
                .extracting(SubscriptionEntity::getId, SubscriptionEntity::getStatus)
                .containsExactly(tuple("accepted", SubscriptionEntity.Status.ACCEPTED));
        }

        @Test
        void should_not_let_a_marked_plan_follow_a_new_plan_of_its_type() {
            // Given
            givenExistingPlans(aStoredPlan(OAUTH2_PLAN_ID, "plan1", PlanSecurityType.OAUTH2, PlanStatus.PUBLISHED, MARKED_AT));
            givenSubscriptions(aSubscription("accepted", SubscriptionEntity.Status.ACCEPTED));

            // When
            reIngest(
                withPlans(new IntegrationApi.Plan("plan9", "Silver", "Silver plan", IntegrationApi.PlanType.OAUTH2, List.of(), "product-9"))
            );

            // Then
            assertThat(planCrudService.getById(OAUTH2_PLAN_ID).getFederatedPlanDefinition().getNotFoundSince()).isEqualTo(MARKED_AT);
            assertThat(planCrudService.storage()).extracting(Plan::getId).contains(API_ID + "plan9");
        }

        @Test
        void should_neither_remove_nor_mark_a_plan_sent_with_a_type_apim_cannot_ingest() {
            // Given
            var stored = aStoredPlan(OAUTH2_PLAN_ID, "plan1", PlanSecurityType.OAUTH2, PlanStatus.PUBLISHED, null);
            givenExistingPlans(stored);

            // When
            reIngest(withPlans(new IntegrationApi.Plan("plan1", "Gold", "Gold plan", null, List.of())));

            // Then
            assertThat(planCrudService.storage()).containsExactly(stored);
        }

        @Test
        void should_remove_the_mark_when_the_provider_sends_the_plan_again_with_a_type_apim_cannot_ingest() {
            // Given
            givenExistingPlans(aStoredPlan(OAUTH2_PLAN_ID, "plan1", PlanSecurityType.OAUTH2, PlanStatus.PUBLISHED, MARKED_AT));

            // When
            reIngest(withPlans(new IntegrationApi.Plan("plan1", "Gold", "Gold plan", null, List.of())));

            // Then
            assertThat(planCrudService.getById(OAUTH2_PLAN_ID).getFederatedPlanDefinition().getNotFoundSince()).isNull();
        }

        @Test
        void should_still_remove_a_plan_another_provider_no_longer_sends() {
            // Given
            integrationCrudService.update(
                new Integration.ApiIntegration(INTEGRATION_ID, null, null, "aws-api-gateway", null, null, null, null)
            );
            givenExistingPlans(aStoredPlan(OAUTH2_PLAN_ID, "plan1", PlanSecurityType.OAUTH2, PlanStatus.PUBLISHED, null));

            // When
            reIngest(mtlsPlanOnly());

            // Then
            assertThat(planCrudService.storage()).extracting(Plan::getId).doesNotContain(OAUTH2_PLAN_ID);
        }

        @Test
        void should_still_mark_the_other_plans_and_ingest_the_new_ones_when_marking_a_plan_fails() {
            // Given
            givenExistingPlans(
                aStoredPlan(OAUTH2_PLAN_ID, "plan1", PlanSecurityType.OAUTH2, PlanStatus.PUBLISHED, null),
                aStoredPlan("other-plan", "plan2", PlanSecurityType.API_KEY, PlanStatus.PUBLISHED, null)
            );
            doThrow(new IllegalStateException("Plan store unavailable"))
                .when(planCrudService)
                .update(argThat(plan -> OAUTH2_PLAN_ID.equals(plan.getId())));

            // When
            reIngest(mtlsPlanOnly());

            // Then
            assertThat(planCrudService.getById("other-plan").getFederatedPlanDefinition().getNotFoundSince()).isEqualTo(MARKED_AT);
            assertThat(planCrudService.getById(MTLS_PLAN_ID)).isNotNull();
        }

        @Test
        void should_not_mark_a_closed_plan() {
            // Given
            var stored = aStoredPlan(OAUTH2_PLAN_ID, "plan1", PlanSecurityType.OAUTH2, PlanStatus.CLOSED, null);
            givenExistingPlans(stored);

            // When
            reIngest(mtlsPlanOnly());

            // Then
            assertThat(planCrudService.getById(OAUTH2_PLAN_ID)).isEqualTo(stored);
        }

        @Test
        void should_still_mark_the_other_plans_and_ingest_the_new_ones_when_a_stored_plan_has_no_federated_definition() {
            // Given
            var withoutDefinition = aStoredPlan("no-definition", "plan0", PlanSecurityType.API_KEY, PlanStatus.PUBLISHED, null)
                .toBuilder()
                .federatedPlanDefinition(null)
                .build();
            givenExistingPlans(aStoredPlan(OAUTH2_PLAN_ID, "plan1", PlanSecurityType.OAUTH2, PlanStatus.PUBLISHED, null));
            // stored as is: an unreadable definition is read back as null, which the store's copy cannot hold
            planCrudService.create(withoutDefinition);

            // When
            reIngest(mtlsPlanOnly());

            // Then
            assertThat(planCrudService.getById(OAUTH2_PLAN_ID).getFederatedPlanDefinition().getNotFoundSince()).isEqualTo(MARKED_AT);
            assertThat(planCrudService.getById(MTLS_PLAN_ID).getFederatedPlanDefinition().getNotFoundSince()).isNull();
            assertThat(planCrudService.getById("no-definition").getFederatedPlanDefinition()).isNull();
        }

        @Test
        void should_let_a_marked_plan_follow_a_new_version_of_its_product() {
            // Given
            var plan = aFederatedPlan("plan-v1", "product-1");
            givenExistingPlans(
                plan
                    .toBuilder()
                    .federatedPlanDefinition(plan.getFederatedPlanDefinition().toBuilder().notFoundSince(MARKED_AT).build())
                    .build()
            );

            // When
            reIngest(withPlans(aPlanOfProvider("plan-v2", "product-1", "Product 1 v2")));

            // Then
            assertThat(planCrudService.storage())
                .extracting(
                    Plan::getId,
                    p -> p.getFederatedPlanDefinition().getProviderId(),
                    p -> p.getFederatedPlanDefinition().getNotFoundSince()
                )
                .containsExactly(tuple(API_ID + "plan-v1", "plan-v2", null));
        }

        @Test
        void should_not_mark_a_plan_that_follows_a_new_version_of_the_product() {
            // Given
            givenExistingPlans(aFederatedPlan("plan-v1", "product-1"));

            // When
            reIngest(withPlans(aPlanOfProvider("plan-v2", "product-1", "Product 1 v2")));

            // Then
            assertThat(planCrudService.storage())
                .extracting(Plan::getId, plan -> plan.getFederatedPlanDefinition().getProviderId())
                .containsExactly(tuple(API_ID + "plan-v1", "plan-v2"));
            assertThat(auditCrudService.storage())
                .filteredOn(audit -> audit.getPatch() != null && audit.getPatch().contains("notFoundSince"))
                .isEmpty();
        }

        private void reIngest(IntegrationApi api) {
            useCase
                .execute(new IngestFederatedApisUseCase.Input(ORGANIZATION_ID, INGEST_JOB_ID, List.of(api), false))
                .test()
                .awaitDone(10, TimeUnit.SECONDS)
                .assertNoErrors();
        }

        private IntegrationApi mtlsPlanOnly() {
            return withPlans(new IntegrationApi.Plan("plan1-mtls", "Gold (mTLS)", "Gold plan", IntegrationApi.PlanType.MTLS, List.of()));
        }

        private IntegrationApi withPlans(IntegrationApi.Plan... plans) {
            return IntegrationApiFixtures.anIntegrationApiForIntegration(INTEGRATION_ID).toBuilder().plans(List.of(plans)).build();
        }

        private void givenSubscriptions(SubscriptionEntity... subscriptions) {
            subscriptionCrudService.initWith(List.of(subscriptions));
        }

        private SubscriptionEntity aSubscription(String id, SubscriptionEntity.Status status) {
            return SubscriptionFixtures.aSubscription()
                .toBuilder()
                .id(id)
                .apiId(API_ID)
                .referenceId(API_ID)
                .planId(OAUTH2_PLAN_ID)
                .status(status)
                .build();
        }

        private Plan aStoredPlan(String id, String providerId, PlanSecurityType type, PlanStatus status, Date notFoundSince) {
            return Plan.builder()
                .id(id)
                .name("Gold")
                .description("Gold plan")
                .environmentId(ENVIRONMENT_ID)
                .createdAt(INSTANT_NOW.atZone(ZoneId.systemDefault()))
                .definitionVersion(DefinitionVersion.FEDERATED)
                .federatedPlanDefinition(
                    FederatedPlan.builder()
                        .id(id)
                        .providerId(providerId)
                        .security(PlanSecurity.builder().type(type.getLabel()).build())
                        .status(status)
                        .mode(PlanMode.STANDARD)
                        .notFoundSince(notFoundSince)
                        .build()
                )
                .validation(Plan.PlanValidationType.MANUAL)
                .referenceType(GenericPlanEntity.ReferenceType.API)
                .referenceId(API_ID)
                .build();
        }
    }

    @Nested
    class DocumentationCreation {

        @BeforeEach
        void setUp() {
            givenAnIngestJob(INGEST_JOB);
        }

        @Test
        void should_create_swagger_documentation() {
            // Given
            var apiToIngest = (IntegrationApiFixtures.anIntegrationApiForIntegration(INTEGRATION_ID)
                    .toBuilder()
                    .pages(List.of(new IntegrationApi.Page(IntegrationApi.PageType.SWAGGER, "someSwaggerDoc", "MyPageName.yml")))
                    .build());

            // When
            useCase
                .execute(new IngestFederatedApisUseCase.Input(ORGANIZATION_ID, INGEST_JOB_ID, List.of(apiToIngest), false))
                .test()
                .awaitDone(10, TimeUnit.SECONDS);

            var expectedPage = Page.builder()
                .id("generated-id")
                .name("MyPageName.yml")
                .referenceId("environment-idintegration-idasset-uid")
                .referenceType(Page.ReferenceType.API)
                .type(Page.Type.SWAGGER)
                .visibility(Page.Visibility.PRIVATE)
                .createdAt(Date.from(INSTANT_NOW))
                .updatedAt(Date.from(INSTANT_NOW))
                .content("someSwaggerDoc")
                .homepage(true)
                .published(true)
                .configuration(Map.of("tryIt", "true", "viewer", "Swagger"))
                .ingested(true)
                .build();

            //Then
            assertThat(pageCrudService.storage()).isNotEmpty().contains(expectedPage);
        }

        @Test
        void should_create_api_audit_log() {
            //Given
            var apiToIngest = (IntegrationApiFixtures.anIntegrationApiForIntegration(INTEGRATION_ID)
                    .toBuilder()
                    .pages(List.of(new IntegrationApi.Page(IntegrationApi.PageType.SWAGGER, "someSwaggerDoc", "MyPageName.csv")))
                    .build());

            // When
            useCase
                .execute(new IngestFederatedApisUseCase.Input(ORGANIZATION_ID, INGEST_JOB_ID, List.of(apiToIngest), false))
                .test()
                .awaitDone(10, TimeUnit.SECONDS);

            assertThat(auditCrudService.storage())
                .usingRecursiveFieldByFieldElementComparatorIgnoringFields("patch")
                .contains(
                    // Page Audit
                    AuditEntity.builder()
                        .id("generated-id")
                        .organizationId(ORGANIZATION_ID)
                        .environmentId(ENVIRONMENT_ID)
                        .referenceType(AuditEntity.AuditReferenceType.API)
                        .referenceId("environment-idintegration-idasset-uid")
                        .user(USER_ID)
                        .properties(Map.of("PAGE", "generated-id"))
                        .event(PageAuditEvent.PAGE_CREATED.name())
                        .createdAt(INSTANT_NOW.atZone(ZoneId.of("UTC")))
                        .build()
                );
        }

        @Test
        void should_create_and_index_a_federated_page() {
            //Given
            var apiToIngest = (IntegrationApiFixtures.anIntegrationApiForIntegration(INTEGRATION_ID)
                    .toBuilder()
                    .pages(List.of(new IntegrationApi.Page(IntegrationApi.PageType.SWAGGER, "someSwaggerDoc", "MyPageName.csv")))
                    .build());

            // When
            useCase
                .execute(new IngestFederatedApisUseCase.Input(ORGANIZATION_ID, INGEST_JOB_ID, List.of(apiToIngest), false))
                .test()
                .awaitDone(10, TimeUnit.SECONDS);

            var expectedPage = Page.builder()
                .id("generated-id")
                .name("MyPageName.csv")
                .referenceId("environment-idintegration-idasset-uid")
                .referenceType(Page.ReferenceType.API)
                .type(Page.Type.SWAGGER)
                .visibility(Page.Visibility.PRIVATE)
                .createdAt(Date.from(INSTANT_NOW))
                .updatedAt(Date.from(INSTANT_NOW))
                .content("someSwaggerDoc")
                .homepage(true)
                .published(true)
                .configuration(Map.of("tryIt", "true", "viewer", "Swagger"))
                .ingested(true)
                .build();

            // Then
            assertThat(indexer.storage()).contains(new IndexablePage(expectedPage));
        }

        @Test
        void should_create_and_index_a_federated_page_for_asyncapi() {
            //Given
            var apiToIngest = (IntegrationApiFixtures.anIntegrationApiForIntegration(INTEGRATION_ID)
                    .toBuilder()
                    .pages(List.of(new IntegrationApi.Page(IntegrationApi.PageType.ASYNCAPI, "some async Doc", "MyPage.md")))
                    .build());

            // When
            useCase
                .execute(new IngestFederatedApisUseCase.Input(ORGANIZATION_ID, INGEST_JOB_ID, List.of(apiToIngest), false))
                .test()
                .awaitDone(10, TimeUnit.SECONDS);

            var expectedPage = Page.builder()
                .id("generated-id")
                .name("MyPage.md")
                .referenceId("environment-idintegration-idasset-uid")
                .referenceType(Page.ReferenceType.API)
                .type(Page.Type.ASYNCAPI)
                .visibility(Page.Visibility.PRIVATE)
                .createdAt(Date.from(INSTANT_NOW))
                .updatedAt(Date.from(INSTANT_NOW))
                .content("some async Doc")
                .homepage(true)
                .published(true)
                .ingested(true)
                .build();

            // Then
            assertThat(pageCrudService.storage()).contains(expectedPage);
        }

        @Test
        void should_not_create_documentation_if_pages_list_is_null() {
            //Given
            var apiToIngest = IntegrationApiFixtures.anIntegrationApiForIntegration(INTEGRATION_ID).toBuilder().pages(null).build();

            // When
            useCase
                .execute(new IngestFederatedApisUseCase.Input(ORGANIZATION_ID, INGEST_JOB_ID, List.of(apiToIngest), false))
                .test()
                .awaitDone(10, TimeUnit.SECONDS);

            //Then
            assertThat(pageCrudService.storage()).isEmpty();
        }

        @ParameterizedTest
        @EnumSource(value = IntegrationApi.PageType.class, names = { "MARKDOWN", "ASCIIDOC" })
        void should_create_markdown_and_asciidoc_documentation(IntegrationApi.PageType pageType) {
            // Given
            var apiToIngest = IntegrationApiFixtures.anIntegrationApiForIntegration(INTEGRATION_ID)
                .toBuilder()
                .pages(List.of(new IntegrationApi.Page(pageType, "someGuide", "guide")))
                .build();

            // When
            useCase
                .execute(new IngestFederatedApisUseCase.Input(ORGANIZATION_ID, INGEST_JOB_ID, List.of(apiToIngest), false))
                .test()
                .awaitDone(10, TimeUnit.SECONDS);

            // Then
            assertThat(pageCrudService.storage()).containsExactly(
                Page.builder()
                    .id("generated-id")
                    .name("guide")
                    .referenceId("environment-idintegration-idasset-uid")
                    .referenceType(Page.ReferenceType.API)
                    .type(Page.Type.valueOf(pageType.name()))
                    .visibility(Page.Visibility.PRIVATE)
                    .createdAt(Date.from(INSTANT_NOW))
                    .updatedAt(Date.from(INSTANT_NOW))
                    .content("someGuide")
                    .homepage(false)
                    .published(true)
                    .ingested(true)
                    .build()
            );
        }

        @Test
        void should_keep_specification_as_homepage_when_markdown_documentation_is_ingested_too() {
            // Given
            var apiToIngest = IntegrationApiFixtures.anIntegrationApiForIntegration(INTEGRATION_ID)
                .toBuilder()
                .pages(
                    List.of(
                        new IntegrationApi.Page(IntegrationApi.PageType.SWAGGER, "someSwaggerDoc", "spec.json"),
                        new IntegrationApi.Page(IntegrationApi.PageType.MARKDOWN, "someGuide", "guide")
                    )
                )
                .build();

            // When
            useCase
                .execute(new IngestFederatedApisUseCase.Input(ORGANIZATION_ID, INGEST_JOB_ID, List.of(apiToIngest), false))
                .test()
                .awaitDone(10, TimeUnit.SECONDS);

            // Then
            assertThat(pageCrudService.storage())
                .hasSize(2)
                .filteredOn(Page::isHomepage)
                .extracting(Page::getName)
                .containsExactly("spec.json");
        }

        @Test
        void should_skip_markdown_documentation_with_unsafe_html() {
            // Given
            var apiToIngest = IntegrationApiFixtures.anIntegrationApiForIntegration(INTEGRATION_ID)
                .toBuilder()
                .pages(
                    List.of(
                        new IntegrationApi.Page(IntegrationApi.PageType.SWAGGER, "someSwaggerDoc", "spec.json"),
                        new IntegrationApi.Page(IntegrationApi.PageType.MARKDOWN, "# Guide <script>alert('xss')</script>", "guide")
                    )
                )
                .build();

            // When
            useCase
                .execute(new IngestFederatedApisUseCase.Input(ORGANIZATION_ID, INGEST_JOB_ID, List.of(apiToIngest), false))
                .test()
                .awaitDone(10, TimeUnit.SECONDS);

            // Then
            assertThat(pageCrudService.storage()).extracting(Page::getName).containsExactly("spec.json");
        }

        @Test
        void should_not_create_documentation_for_markdown_template() {
            //Given
            var apiToIngest = IntegrationApiFixtures.anIntegrationApiForIntegration(INTEGRATION_ID)
                .toBuilder()
                .pages(List.of(new IntegrationApi.Page(IntegrationApi.PageType.MARKDOWN_TEMPLATE, "somePageTypeContent", "MyPage.json")))
                .build();

            // When
            useCase
                .execute(new IngestFederatedApisUseCase.Input(ORGANIZATION_ID, INGEST_JOB_ID, List.of(apiToIngest), false))
                .test()
                .awaitDone(10, TimeUnit.SECONDS);

            //Then
            assertThat(pageCrudService.storage()).isEmpty();
        }
    }

    @Nested
    class DocumentationUpdate {

        @BeforeEach
        void setUp() {
            givenAnIngestJob(INGEST_JOB);
        }

        @Test
        void should_update_swagger_doc_page_if_exists() {
            // Given
            var apiToIngest = (IntegrationApiFixtures.anIntegrationApiForIntegration(INTEGRATION_ID)
                    .toBuilder()
                    .uniqueId("uid-1")
                    .pages(List.of(new IntegrationApi.Page(IntegrationApi.PageType.SWAGGER, "updatedSwaggerDoc", "MyPage.json")))
                    .build());
            givenExistingApi(
                ApiFixtures.aFederatedApi()
                    .toBuilder()
                    .id(ENVIRONMENT_ID + INTEGRATION_ID + "uid-1")
                    .name("An alien API")
                    .description("my description")
                    .version("1.1.1")
                    .build()
            );
            givenExistingPage(
                Page.builder()
                    .id("generated-id")
                    .name("MyPage.json")
                    .referenceId("environment-idintegration-iduid-1")
                    .referenceType(Page.ReferenceType.API)
                    .type(Page.Type.SWAGGER)
                    .visibility(Page.Visibility.PRIVATE)
                    .createdAt(Date.from(INSTANT_NOW))
                    .updatedAt(Date.from(INSTANT_NOW))
                    .content("someOldSwaggerDoc")
                    .homepage(true)
                    .published(true)
                    .configuration(Map.of("tryIt", "true", "viewer", "Swagger"))
                    .build()
            );
            TimeProvider.overrideClock(Clock.fixed(UPDATE_TIME, ZoneId.systemDefault()));

            // When
            useCase
                .execute(new IngestFederatedApisUseCase.Input(ORGANIZATION_ID, INGEST_JOB_ID, List.of(apiToIngest), false))
                .test()
                .awaitDone(10, TimeUnit.SECONDS);

            var expectedPage = Page.builder()
                .id("generated-id")
                .name("MyPage.json")
                .referenceId("environment-idintegration-iduid-1")
                .referenceType(Page.ReferenceType.API)
                .type(Page.Type.SWAGGER)
                .visibility(Page.Visibility.PRIVATE)
                .createdAt(Date.from(INSTANT_NOW))
                .updatedAt(Date.from(UPDATE_TIME))
                .content("updatedSwaggerDoc")
                .homepage(true)
                .published(true)
                .configuration(Map.of("tryIt", "true", "viewer", "Swagger"))
                .ingested(true)
                .build();

            //Then
            assertThat(pageCrudService.storage()).isNotEmpty().contains(expectedPage);
        }

        @Test
        void should_update_async_api_doc_page_if_exists() {
            //Given
            var apiToIngest = (IntegrationApiFixtures.anIntegrationApiForIntegration(INTEGRATION_ID)
                    .toBuilder()
                    .uniqueId("uid-1")
                    .pages(List.of(new IntegrationApi.Page(IntegrationApi.PageType.ASYNCAPI, "some updated async Doc", "MyPage.json")))
                    .build());
            givenExistingApi(
                ApiFixtures.aFederatedApi()
                    .toBuilder()
                    .id(ENVIRONMENT_ID + INTEGRATION_ID + "uid-1")
                    .name("An alien API")
                    .description("my description")
                    .version("1.1.1")
                    .build()
            );
            givenExistingPage(
                Page.builder()
                    .id("generated-id")
                    .name("MyPage.json")
                    .referenceId("environment-idintegration-iduid-1")
                    .referenceType(Page.ReferenceType.API)
                    .type(Page.Type.ASYNCAPI)
                    .visibility(Page.Visibility.PRIVATE)
                    .createdAt(Date.from(INSTANT_NOW))
                    .updatedAt(Date.from(INSTANT_NOW))
                    .content("some async Doc")
                    .homepage(true)
                    .published(true)
                    .build()
            );
            TimeProvider.overrideClock(Clock.fixed(UPDATE_TIME, ZoneId.systemDefault()));

            // When
            useCase
                .execute(new IngestFederatedApisUseCase.Input(ORGANIZATION_ID, INGEST_JOB_ID, List.of(apiToIngest), false))
                .test()
                .awaitDone(10, TimeUnit.SECONDS);

            var expectedPage = Page.builder()
                .id("generated-id")
                .name("MyPage.json")
                .referenceId("environment-idintegration-iduid-1")
                .referenceType(Page.ReferenceType.API)
                .type(Page.Type.ASYNCAPI)
                .visibility(Page.Visibility.PRIVATE)
                .createdAt(Date.from(INSTANT_NOW))
                .updatedAt(Date.from(UPDATE_TIME))
                .content("some updated async Doc")
                .homepage(true)
                .published(true)
                .ingested(true)
                .build();

            // Then
            assertThat(pageCrudService.storage()).contains(expectedPage);
        }

        @Test
        void should_keep_publisher_page_settings_when_updating_an_ingested_page() {
            // Given
            var apiToIngest = (IntegrationApiFixtures.anIntegrationApiForIntegration(INTEGRATION_ID)
                    .toBuilder()
                    .uniqueId("uid-1")
                    .pages(List.of(new IntegrationApi.Page(IntegrationApi.PageType.SWAGGER, "updatedSwaggerDoc", "MyPage.json")))
                    .build());
            givenExistingApi(ApiFixtures.aFederatedApi().toBuilder().id(ENVIRONMENT_ID + INTEGRATION_ID + "uid-1").build());
            var pageEditedByPublisher = Page.builder()
                .id("generated-id")
                .name("MyPage.json")
                .referenceId("environment-idintegration-iduid-1")
                .referenceType(Page.ReferenceType.API)
                .type(Page.Type.SWAGGER)
                .visibility(Page.Visibility.PUBLIC)
                .published(false)
                .homepage(false)
                .parentId("folder-id")
                .order(3)
                .excludedAccessControls(true)
                .accessControls(Set.of(new AccessControl("group-id", "GROUP")))
                .configuration(Map.of("tryIt", "false", "viewer", "Redoc"))
                .createdAt(Date.from(INSTANT_NOW))
                .updatedAt(Date.from(INSTANT_NOW))
                .content("someOldSwaggerDoc")
                .ingested(true)
                .build();
            givenExistingPage(pageEditedByPublisher);
            TimeProvider.overrideClock(Clock.fixed(UPDATE_TIME, ZoneId.systemDefault()));

            // When
            useCase
                .execute(new IngestFederatedApisUseCase.Input(ORGANIZATION_ID, INGEST_JOB_ID, List.of(apiToIngest), false))
                .test()
                .awaitDone(10, TimeUnit.SECONDS);

            // Then
            assertThat(pageCrudService.storage()).containsExactly(
                pageEditedByPublisher.toBuilder().content("updatedSwaggerDoc").updatedAt(Date.from(UPDATE_TIME)).build()
            );
        }

        @Test
        void should_keep_homepage_chosen_by_publisher_when_updating_an_ingested_page() {
            // Given
            var apiToIngest = (IntegrationApiFixtures.anIntegrationApiForIntegration(INTEGRATION_ID)
                    .toBuilder()
                    .uniqueId("uid-1")
                    .pages(List.of(new IntegrationApi.Page(IntegrationApi.PageType.SWAGGER, "updatedSwaggerDoc", "MyPage.json")))
                    .build());
            givenExistingApi(ApiFixtures.aFederatedApi().toBuilder().id(ENVIRONMENT_ID + INTEGRATION_ID + "uid-1").build());
            givenExistingPage(
                Page.builder()
                    .id("ingested-page")
                    .name("MyPage.json")
                    .referenceId("environment-idintegration-iduid-1")
                    .referenceType(Page.ReferenceType.API)
                    .type(Page.Type.SWAGGER)
                    .visibility(Page.Visibility.PRIVATE)
                    .published(true)
                    .homepage(false)
                    .createdAt(Date.from(INSTANT_NOW))
                    .updatedAt(Date.from(INSTANT_NOW))
                    .content("someOldSwaggerDoc")
                    .ingested(true)
                    .build(),
                Page.builder()
                    .id("publisher-homepage")
                    .name("Getting started")
                    .referenceId("environment-idintegration-iduid-1")
                    .referenceType(Page.ReferenceType.API)
                    .type(Page.Type.MARKDOWN)
                    .visibility(Page.Visibility.PUBLIC)
                    .published(true)
                    .homepage(true)
                    .createdAt(Date.from(INSTANT_NOW))
                    .updatedAt(Date.from(INSTANT_NOW))
                    .content("# Getting started")
                    .build()
            );
            TimeProvider.overrideClock(Clock.fixed(UPDATE_TIME, ZoneId.systemDefault()));

            // When
            useCase
                .execute(new IngestFederatedApisUseCase.Input(ORGANIZATION_ID, INGEST_JOB_ID, List.of(apiToIngest), false))
                .test()
                .awaitDone(10, TimeUnit.SECONDS);

            // Then
            assertThat(pageCrudService.storage())
                .filteredOn(Page::isHomepage)
                .extracting(Page::getId)
                .containsExactly("publisher-homepage");
        }

        @Test
        void should_update_markdown_doc_page_if_exists() {
            // Given
            var apiToIngest = IntegrationApiFixtures.anIntegrationApiForIntegration(INTEGRATION_ID)
                .toBuilder()
                .uniqueId("uid-1")
                .pages(List.of(new IntegrationApi.Page(IntegrationApi.PageType.MARKDOWN, "updatedGuide", "guide")))
                .build();
            givenExistingApi(ApiFixtures.aFederatedApi().toBuilder().id(ENVIRONMENT_ID + INTEGRATION_ID + "uid-1").build());
            var ingestedGuide = Page.builder()
                .id("guide-id")
                .name("guide")
                .referenceId("environment-idintegration-iduid-1")
                .referenceType(Page.ReferenceType.API)
                .type(Page.Type.MARKDOWN)
                .visibility(Page.Visibility.PRIVATE)
                .createdAt(Date.from(INSTANT_NOW))
                .updatedAt(Date.from(INSTANT_NOW))
                .content("oldGuide")
                .homepage(false)
                .published(true)
                .ingested(true)
                .build();
            givenExistingPage(ingestedGuide);
            TimeProvider.overrideClock(Clock.fixed(UPDATE_TIME, ZoneId.systemDefault()));

            // When
            useCase
                .execute(new IngestFederatedApisUseCase.Input(ORGANIZATION_ID, INGEST_JOB_ID, List.of(apiToIngest), false))
                .test()
                .awaitDone(10, TimeUnit.SECONDS);

            // Then
            assertThat(pageCrudService.storage()).containsExactly(
                ingestedGuide.toBuilder().content("updatedGuide").updatedAt(Date.from(UPDATE_TIME)).build()
            );
        }

        @Test
        void should_remove_markdown_page_not_sent_anymore_and_keep_pages_created_in_gravitee() {
            // Given
            var apiToIngest = IntegrationApiFixtures.anIntegrationApiForIntegration(INTEGRATION_ID)
                .toBuilder()
                .uniqueId("uid-1")
                .pages(List.of())
                .build();
            givenExistingApi(ApiFixtures.aFederatedApi().toBuilder().id(ENVIRONMENT_ID + INTEGRATION_ID + "uid-1").build());
            var pageCreatedInGravitee = Page.builder()
                .id("publisher-page")
                .name("Getting started")
                .referenceId("environment-idintegration-iduid-1")
                .referenceType(Page.ReferenceType.API)
                .type(Page.Type.MARKDOWN)
                .visibility(Page.Visibility.PUBLIC)
                .createdAt(Date.from(INSTANT_NOW))
                .updatedAt(Date.from(INSTANT_NOW))
                .content("# Getting started")
                .published(true)
                .build();
            givenExistingPage(
                Page.builder()
                    .id("guide-id")
                    .name("guide")
                    .referenceId("environment-idintegration-iduid-1")
                    .referenceType(Page.ReferenceType.API)
                    .type(Page.Type.MARKDOWN)
                    .visibility(Page.Visibility.PRIVATE)
                    .createdAt(Date.from(INSTANT_NOW))
                    .updatedAt(Date.from(INSTANT_NOW))
                    .content("oldGuide")
                    .published(true)
                    .ingested(true)
                    .build(),
                pageCreatedInGravitee
            );

            // When
            useCase
                .execute(new IngestFederatedApisUseCase.Input(ORGANIZATION_ID, INGEST_JOB_ID, List.of(apiToIngest), false))
                .test()
                .awaitDone(10, TimeUnit.SECONDS);

            // Then
            assertThat(pageCrudService.storage()).containsExactly(pageCreatedInGravitee);
        }

        @Test
        void should_not_take_over_a_page_created_in_gravitee_with_the_name_of_a_provider_page() {
            // Given
            givenExistingApi(ApiFixtures.aFederatedApi().toBuilder().id(ENVIRONMENT_ID + INTEGRATION_ID + "uid-1").build());
            var pageCreatedInGravitee = aPageCreatedInGravitee("guide");
            givenExistingPage(pageCreatedInGravitee);

            // When
            ingest(new IntegrationApi.Page(IntegrationApi.PageType.MARKDOWN, "provider guide", "guide"));

            // Then
            assertThat(pageCrudService.storage()).containsExactly(pageCreatedInGravitee);
        }

        @Test
        void should_keep_a_page_created_in_gravitee_once_the_provider_stops_sending_a_page_of_the_same_name() {
            // Given
            givenExistingApi(ApiFixtures.aFederatedApi().toBuilder().id(ENVIRONMENT_ID + INTEGRATION_ID + "uid-1").build());
            var pageCreatedInGravitee = aPageCreatedInGravitee("guide");
            givenExistingPage(pageCreatedInGravitee);
            ingest(new IntegrationApi.Page(IntegrationApi.PageType.MARKDOWN, "provider guide", "guide"));

            // When
            ingest();

            // Then
            assertThat(pageCrudService.storage()).containsExactly(pageCreatedInGravitee);
        }

        @Test
        void should_update_ingested_pages_when_pages_created_in_gravitee_share_a_name_in_different_folders() {
            // Given
            givenExistingApi(ApiFixtures.aFederatedApi().toBuilder().id(ENVIRONMENT_ID + INTEGRATION_ID + "uid-1").build());
            var ingestedSpec = Page.builder()
                .id("spec-id")
                .name("spec.json")
                .referenceId("environment-idintegration-iduid-1")
                .referenceType(Page.ReferenceType.API)
                .type(Page.Type.SWAGGER)
                .visibility(Page.Visibility.PRIVATE)
                .createdAt(Date.from(INSTANT_NOW))
                .updatedAt(Date.from(INSTANT_NOW))
                .content("oldSpec")
                .homepage(true)
                .published(true)
                .ingested(true)
                .build();
            givenExistingPage(
                ingestedSpec,
                aPageCreatedInGravitee("notes").toBuilder().id("notes-a").parentId("folder-a").build(),
                aPageCreatedInGravitee("notes").toBuilder().id("notes-b").parentId("folder-b").build()
            );
            TimeProvider.overrideClock(Clock.fixed(UPDATE_TIME, ZoneId.systemDefault()));

            // When
            ingest(new IntegrationApi.Page(IntegrationApi.PageType.SWAGGER, "newSpec", "spec.json"));

            // Then
            assertThat(pageCrudService.storage())
                .filteredOn(page -> "spec-id".equals(page.getId()))
                .extracting(Page::getContent)
                .containsExactly("newSpec");
        }

        @Test
        void should_keep_the_previous_version_of_an_ingested_markdown_page_whose_new_content_is_unsafe() {
            // Given
            givenExistingApi(ApiFixtures.aFederatedApi().toBuilder().id(ENVIRONMENT_ID + INTEGRATION_ID + "uid-1").build());
            var ingestedGuide = Page.builder()
                .id("guide-id")
                .name("guide")
                .referenceId("environment-idintegration-iduid-1")
                .referenceType(Page.ReferenceType.API)
                .type(Page.Type.MARKDOWN)
                .visibility(Page.Visibility.PRIVATE)
                .createdAt(Date.from(INSTANT_NOW))
                .updatedAt(Date.from(INSTANT_NOW))
                .content("# Safe guide")
                .homepage(false)
                .published(true)
                .ingested(true)
                .build();
            givenExistingPage(ingestedGuide);

            // When
            ingest(new IntegrationApi.Page(IntegrationApi.PageType.MARKDOWN, "# Guide <script>alert('xss')</script>", "guide"));

            // Then
            assertThat(pageCrudService.storage()).containsExactly(ingestedGuide);
        }

        private void ingest(IntegrationApi.Page... pages) {
            var apiToIngest = IntegrationApiFixtures.anIntegrationApiForIntegration(INTEGRATION_ID)
                .toBuilder()
                .uniqueId("uid-1")
                .pages(List.of(pages))
                .build();
            useCase
                .execute(new IngestFederatedApisUseCase.Input(ORGANIZATION_ID, INGEST_JOB_ID, List.of(apiToIngest), false))
                .test()
                .awaitDone(10, TimeUnit.SECONDS);
        }

        private static Page aPageCreatedInGravitee(String name) {
            return Page.builder()
                .id("publisher-" + name)
                .name(name)
                .referenceId("environment-idintegration-iduid-1")
                .referenceType(Page.ReferenceType.API)
                .type(Page.Type.MARKDOWN)
                .visibility(Page.Visibility.PUBLIC)
                .createdAt(Date.from(INSTANT_NOW))
                .updatedAt(Date.from(INSTANT_NOW))
                .content("# Written in Gravitee")
                .published(true)
                .build();
        }

        @Test
        void should_remove_page_not_exists_anymore() {
            //Given
            var apiToIngest = (IntegrationApiFixtures.anIntegrationApiForIntegration(INTEGRATION_ID)
                    .toBuilder()
                    .uniqueId("uid-1")
                    .pages(List.of())
                    .build());
            givenExistingApi(
                ApiFixtures.aFederatedApi()
                    .toBuilder()
                    .id(ENVIRONMENT_ID + INTEGRATION_ID + "uid-1")
                    .name("An alien API")
                    .description("my description")
                    .version("1.1.1")
                    .build()
            );
            givenExistingPage(
                Page.builder()
                    .id("generated-id")
                    .name("MyPageOne.json")
                    .referenceId("environment-idintegration-iduid-1")
                    .referenceType(Page.ReferenceType.API)
                    .type(Page.Type.ASYNCAPI)
                    .visibility(Page.Visibility.PRIVATE)
                    .createdAt(Date.from(INSTANT_NOW))
                    .updatedAt(Date.from(INSTANT_NOW))
                    .content("some async Doc")
                    .homepage(true)
                    .published(true)
                    .ingested(true)
                    .build()
            );
            TimeProvider.overrideClock(Clock.fixed(UPDATE_TIME, ZoneId.systemDefault()));

            // When
            useCase
                .execute(new IngestFederatedApisUseCase.Input(ORGANIZATION_ID, INGEST_JOB_ID, List.of(apiToIngest), false))
                .test()
                .awaitDone(10, TimeUnit.SECONDS);

            // Then
            assertThat(pageCrudService.storage()).isEmpty();
        }

        @Test
        void should_new_page_replace_previous_homepage() {
            //Given
            String newPageName = "MyPage.json";
            var apiToIngest = (IntegrationApiFixtures.anIntegrationApiForIntegration(INTEGRATION_ID)
                    .toBuilder()
                    .uniqueId("uid-1")
                    .pages(List.of(new IntegrationApi.Page(IntegrationApi.PageType.ASYNCAPI, "some updated async Doc", newPageName)))
                    .build());
            givenExistingApi(
                ApiFixtures.aFederatedApi()
                    .toBuilder()
                    .id(ENVIRONMENT_ID + INTEGRATION_ID + "uid-1")
                    .name("An alien API")
                    .description("my description")
                    .version("1.1.1")
                    .build()
            );
            Page oldPage = Page.builder()
                .id("old-homepage")
                .name("MyOldPage.json")
                .referenceId("environment-idintegration-iduid-1")
                .referenceType(Page.ReferenceType.API)
                .type(Page.Type.ASYNCAPI)
                .visibility(Page.Visibility.PRIVATE)
                .createdAt(Date.from(INSTANT_NOW.minus(Duration.ofDays(1))))
                .updatedAt(Date.from(INSTANT_NOW.minus(Duration.ofDays(1))))
                .content("some async Doc")
                .homepage(true)
                .published(true)
                .build();
            givenExistingPage(oldPage);
            TimeProvider.overrideClock(Clock.fixed(UPDATE_TIME, ZoneId.systemDefault()));

            // When
            useCase
                .execute(new IngestFederatedApisUseCase.Input(ORGANIZATION_ID, INGEST_JOB_ID, List.of(apiToIngest), false))
                .test()
                .awaitDone(10, TimeUnit.SECONDS);

            // Then
            var homepage = new Condition<>(Page::isHomepage, "homepage");
            assertThat(pageCrudService.storage())
                .describedAs("new page is homepage")
                .filteredOn(homepage)
                .map(Page::getName)
                .containsExactly(newPageName);
            assertThat(pageCrudService.storage()).describedAs("only one page is homepage").hasSize(2).areExactly(1, homepage);
        }

        @Test
        void should_create_doc_update_audit_log() {
            //Given
            var apiToIngest = (IntegrationApiFixtures.anIntegrationApiForIntegration(INTEGRATION_ID)
                    .toBuilder()
                    .pages(List.of(new IntegrationApi.Page(IntegrationApi.PageType.ASYNCAPI, "some updated async Doc", "MyPage.json")))
                    .build());
            givenExistingPage(
                Page.builder()
                    .id("generated-id")
                    .name("MyPage.json")
                    .referenceId("environment-idintegration-idasset-uid")
                    .referenceType(Page.ReferenceType.API)
                    .type(Page.Type.ASYNCAPI)
                    .visibility(Page.Visibility.PRIVATE)
                    .createdAt(Date.from(INSTANT_NOW))
                    .updatedAt(Date.from(INSTANT_NOW))
                    .content("some async Doc")
                    .homepage(true)
                    .published(true)
                    .build()
            );
            givenExistingApi(
                ApiFixtures.aFederatedApi()
                    .toBuilder()
                    .id(ENVIRONMENT_ID + INTEGRATION_ID + "asset-uid")
                    .name("An alien API")
                    .description("my description")
                    .version("1.1.1")
                    .build()
            );
            TimeProvider.overrideClock(Clock.fixed(UPDATE_TIME, ZoneId.systemDefault()));

            // When
            useCase
                .execute(new IngestFederatedApisUseCase.Input(ORGANIZATION_ID, INGEST_JOB_ID, List.of(apiToIngest), false))
                .test()
                .awaitDone(10, TimeUnit.SECONDS);

            assertThat(auditCrudService.storage())
                .usingRecursiveFieldByFieldElementComparatorIgnoringFields("patch")
                .contains(
                    // Page Audit
                    AuditEntity.builder()
                        .id("generated-id")
                        .organizationId(ORGANIZATION_ID)
                        .environmentId(ENVIRONMENT_ID)
                        .referenceType(AuditEntity.AuditReferenceType.API)
                        .referenceId("environment-idintegration-idasset-uid")
                        .user(USER_ID)
                        .properties(Map.of("PAGE", "generated-id"))
                        .event(PageAuditEvent.PAGE_UPDATED.name())
                        .createdAt(UPDATE_TIME.atZone(ZoneId.of("UTC")))
                        .build()
                );
        }

        @Test
        void should_update_doc_if_api_name_changed() {
            // Given
            var apiToIngest = (IntegrationApiFixtures.anIntegrationApiForIntegration(INTEGRATION_ID)
                    .toBuilder()
                    .uniqueId("uid-1")
                    .name("new-name")
                    .pages(List.of(new IntegrationApi.Page(IntegrationApi.PageType.SWAGGER, "updatedSwaggerDoc", "MyPage.json")))
                    .build());
            givenExistingApi(
                ApiFixtures.aFederatedApi()
                    .toBuilder()
                    .id(ENVIRONMENT_ID + INTEGRATION_ID + "uid-1")
                    .name("old-name")
                    .description("my description")
                    .version("1.1.1")
                    .build()
            );
            givenExistingPage(
                Page.builder()
                    .id("generated-id")
                    .name("MyPage.json")
                    .referenceId("environment-idintegration-iduid-1")
                    .referenceType(Page.ReferenceType.API)
                    .type(Page.Type.SWAGGER)
                    .visibility(Page.Visibility.PRIVATE)
                    .createdAt(Date.from(INSTANT_NOW))
                    .updatedAt(Date.from(INSTANT_NOW))
                    .content("someOldSwaggerDoc")
                    .homepage(true)
                    .published(true)
                    .configuration(Map.of("tryIt", "true", "viewer", "Swagger"))
                    .build()
            );
            TimeProvider.overrideClock(Clock.fixed(UPDATE_TIME, ZoneId.systemDefault()));

            // When
            useCase
                .execute(new IngestFederatedApisUseCase.Input(ORGANIZATION_ID, INGEST_JOB_ID, List.of(apiToIngest), false))
                .test()
                .awaitDone(10, TimeUnit.SECONDS);

            var expectedPage = Page.builder()
                .id("generated-id")
                .name("MyPage.json")
                .referenceId("environment-idintegration-iduid-1")
                .referenceType(Page.ReferenceType.API)
                .type(Page.Type.SWAGGER)
                .visibility(Page.Visibility.PRIVATE)
                .createdAt(Date.from(INSTANT_NOW))
                .updatedAt(Date.from(UPDATE_TIME))
                .content("updatedSwaggerDoc")
                .homepage(true)
                .published(true)
                .configuration(Map.of("tryIt", "true", "viewer", "Swagger"))
                .ingested(true)
                .build();

            //Then
            assertThat(pageCrudService.storage()).isNotEmpty().contains(expectedPage);
            assertThat(auditCrudService.storage()).extracting(AuditEntity::getEvent).containsExactly("API_UPDATED", "PAGE_UPDATED");
        }
    }

    @Test
    void should_do_nothing_when_no_job_is_found() {
        // When
        useCase
            .execute(
                new IngestFederatedApisUseCase.Input(
                    ORGANIZATION_ID,
                    INGEST_JOB_ID,
                    List.of(IntegrationApiFixtures.anIntegrationApiForIntegration(INTEGRATION_ID)),
                    false
                )
            )
            .test()
            .awaitDone(10, TimeUnit.SECONDS)
            .assertComplete();

        // Then
        assertThat(apiCrudService.storage()).isEmpty();
    }

    @Test
    void should_do_nothing_when_no_apis_to_ingest() {
        // Given
        givenAnIngestJob(INGEST_JOB);

        // When
        useCase
            .execute(new IngestFederatedApisUseCase.Input(ORGANIZATION_ID, INGEST_JOB_ID, List.of(), false))
            .test()
            .awaitDone(10, TimeUnit.SECONDS);

        // Then
        Assertions.assertThat(apiCrudService.storage()).isEmpty();
    }

    @Test
    void should_create_a_federated_api_for_each_integration_apis() {
        // Given
        givenAnIngestJob(INGEST_JOB);
        var apisToIngest = List.of(
            IntegrationApiFixtures.anIntegrationApiForIntegration(INTEGRATION_ID).toBuilder().uniqueId("api-id-1").name("api-1").build(),
            IntegrationApiFixtures.anIntegrationApiForIntegration(INTEGRATION_ID).toBuilder().uniqueId("api-id-2").name("api-2").build()
        );

        // When
        useCase
            .execute(new IngestFederatedApisUseCase.Input(ORGANIZATION_ID, INGEST_JOB_ID, apisToIngest, false))
            .test()
            .awaitDone(10, TimeUnit.SECONDS)
            .assertComplete();

        // Then
        Assertions.assertThat(apiCrudService.storage()).extracting(Api::getName).containsExactlyInAnyOrder("api-1", "api-2");
    }

    @Test
    void should_skip_creating_federated_api_when_validation_fails() {
        // Given
        givenAnIngestJob(INGEST_JOB);
        var apisToIngest = List.of(
            IntegrationApiFixtures.anIntegrationApiForIntegration(INTEGRATION_ID).toBuilder().uniqueId("api-id-1").name("api-1").build(),
            IntegrationApiFixtures.anIntegrationApiForIntegration(INTEGRATION_ID).toBuilder().uniqueId("api-id-2").name("api-2").build(),
            IntegrationApiFixtures.anIntegrationApiForIntegration(INTEGRATION_ID).toBuilder().uniqueId("api-id-3").name("api-3").build()
        );
        doThrow(new ValidationDomainException("validation failed"))
            .when(validateFederatedApiDomainService)
            .validateAndSanitizeForCreation(argThat(api -> api.getName().equals("api-2")), any());

        // When
        useCase
            .execute(new IngestFederatedApisUseCase.Input(ORGANIZATION_ID, INGEST_JOB_ID, apisToIngest, false))
            .test()
            .awaitDone(10, TimeUnit.SECONDS)
            .assertComplete();

        // Then
        Assertions.assertThat(apiCrudService.storage()).extracting(Api::getName).containsExactlyInAnyOrder("api-1", "api-3");
    }

    @Test
    void updating() {
        ZonedDateTime inputDate = ZonedDateTime.now().plusDays(1);
        Api input = Api.builder()
            .id("input")
            .environmentId("input")
            .crossId("input")
            .name("input")
            .description("input")
            .version("input")
            .originContext(new OriginContext.Integration("input"))
            .definitionVersion(DefinitionVersion.V2)
            .apiDefinitionHttpV4(io.gravitee.definition.model.v4.Api.builder().build())
            .apiDefinition(io.gravitee.definition.model.Api.builder().build())
            .federatedApiDefinition(FederatedApi.builder().id("input").build())
            .type(ApiType.MESSAGE)
            .deployedAt(inputDate)
            .createdAt(inputDate)
            .updatedAt(inputDate)
            .visibility(Api.Visibility.PRIVATE)
            .lifecycleState(Api.LifecycleState.STOPPED)
            .picture("input")
            .groups(Set.of("input"))
            .categories(Set.of("input"))
            .labels(List.of("input"))
            .disableMembershipNotifications(false)
            .apiLifecycleState(Api.ApiLifecycleState.DEPRECATED)
            .background("input")
            .build();
        UnaryOperator<Api> update = IngestFederatedApisUseCase.update(input);
        ZonedDateTime oldDate = ZonedDateTime.now().minusDays(1);
        Api old = Api.builder()
            .id("old")
            .environmentId("old")
            .crossId("old")
            .name("old")
            .description("old")
            .version("old")
            .originContext(new OriginContext.Integration("old"))
            .definitionVersion(DefinitionVersion.FEDERATED)
            .apiDefinitionHttpV4(null)
            .apiDefinition(null)
            .federatedApiDefinition(FederatedApi.builder().id("old").build())
            .type(ApiType.PROXY)
            .deployedAt(oldDate)
            .createdAt(oldDate)
            .updatedAt(oldDate)
            .visibility(Api.Visibility.PUBLIC)
            .lifecycleState(Api.LifecycleState.STARTED)
            .picture("old")
            .groups(Set.of("old"))
            .categories(Set.of("old"))
            .labels(List.of("old"))
            .disableMembershipNotifications(true)
            .apiLifecycleState(Api.ApiLifecycleState.PUBLISHED)
            .background("old")
            .build();

        Api result = update.apply(old);

        // Not updated fields
        assertThat(result.getId()).isEqualTo("old");
        assertThat(result.getEnvironmentId()).isEqualTo("old");
        assertThat(result.getCrossId()).isEqualTo("old");
        assertThat(result.getOriginContext()).isEqualTo(new OriginContext.Integration("old"));
        assertThat(result.getDefinitionVersion()).isEqualTo(DefinitionVersion.FEDERATED);
        assertThat(result.getApiDefinitionHttpV4()).isNull();
        assertThat(result.getApiDefinition()).isNull();
        assertThat(result.getType()).isEqualTo(ApiType.PROXY);
        assertThat(result.getDeployedAt()).isEqualTo(oldDate);
        assertThat(result.getCreatedAt()).isEqualTo(oldDate);
        assertThat(result.getUpdatedAt()).isEqualTo(oldDate);
        assertThat(result.getLifecycleState()).isEqualTo(Api.LifecycleState.STARTED);
        assertThat(result.getPicture()).isEqualTo("old");
        assertThat(result.getGroups()).isEqualTo(Set.of("old"));
        assertThat(result.isDisableMembershipNotifications()).isTrue();
        assertThat(result.getBackground()).isEqualTo("old");
        assertThat(result.getVisibility()).isEqualTo(Api.Visibility.PUBLIC);
        assertThat(result.getLabels()).isEqualTo(List.of("old"));
        assertThat(result.getCategories()).isEqualTo(Set.of("old"));
        assertThat(result.getApiLifecycleState()).isEqualTo(Api.ApiLifecycleState.PUBLISHED);

        // updated fields
        assertThat(result.getName()).isEqualTo("input");
        assertThat(result.getDescription()).isEqualTo("input");
        assertThat(result.getVersion()).isEqualTo("input");
        assertThat(result.getApiDefinitionValue()).isEqualTo(FederatedApi.builder().id("input").build());
    }

    private Plan aFederatedPlan(String providerPlanId) {
        return aFederatedPlan(providerPlanId, null);
    }

    private Plan aFederatedPlan(String providerPlanId, String stableId) {
        return Plan.builder()
            .id(API_ID + providerPlanId)
            .name("Plan " + providerPlanId)
            .environmentId(ENVIRONMENT_ID)
            .createdAt(INSTANT_NOW.atZone(ZoneId.systemDefault()))
            .definitionVersion(DefinitionVersion.FEDERATED)
            .federatedPlanDefinition(
                FederatedPlan.builder()
                    .id(API_ID + providerPlanId)
                    .providerId(providerPlanId)
                    .stableId(stableId)
                    .security(PlanSecurity.builder().type(PlanSecurityType.API_KEY.getLabel()).build())
                    .status(PlanStatus.PUBLISHED)
                    .mode(PlanMode.STANDARD)
                    .build()
            )
            .validation(Plan.PlanValidationType.MANUAL)
            .referenceType(GenericPlanEntity.ReferenceType.API)
            .referenceId(API_ID)
            .build();
    }

    private SubscriptionEntity anAcceptedSubscriptionOn(String providerPlanId) {
        return SubscriptionFixtures.aSubscription()
            .toBuilder()
            .id("sub-1")
            .apiId(API_ID)
            .referenceId(API_ID)
            .planId(API_ID + providerPlanId)
            .applicationId(APPLICATION_ID)
            .status(SubscriptionEntity.Status.ACCEPTED)
            .build();
    }

    private IntegrationApi.Plan aPlanOfProvider(String providerPlanId) {
        return aPlanOfProvider(providerPlanId, null, "Plan " + providerPlanId);
    }

    private IntegrationApi.Plan aPlanOfProvider(String providerPlanId, String stableId, String name) {
        return new IntegrationApi.Plan(providerPlanId, name, null, IntegrationApi.PlanType.API_KEY, List.of(), stableId);
    }

    private void ingest(IntegrationApi.Plan... plans) {
        var apiToIngest = IntegrationApiFixtures.anIntegrationApiForIntegration(INTEGRATION_ID)
            .toBuilder()
            .plans(List.of(plans))
            .pages(List.of())
            .build();
        TimeProvider.overrideClock(Clock.fixed(UPDATE_TIME, ZoneId.systemDefault()));
        useCase
            .execute(new IngestFederatedApisUseCase.Input(ORGANIZATION_ID, INGEST_JOB_ID, List.of(apiToIngest), false))
            .test()
            .awaitDone(10, TimeUnit.SECONDS);
    }

    private void givenAnIngestJob(AsyncJob job) {
        asyncJobCrudService.initWith(List.of(job));
    }

    private void givenExistingApi(Api... apis) {
        apiCrudService.initWith(List.of(apis));
    }

    private void givenExistingPlans(Plan... plans) {
        planCrudService.initWith(List.of(plans));
    }

    private void givenExistingPage(Page... pages) {
        pageCrudService.initWith(List.of(pages));
    }

    private void givenExistingUsers(List<BaseUserEntity> users) {
        userCrudService.initWith(users);
    }

    private void enableApiPrimaryOwnerMode(ApiPrimaryOwnerMode mode) {
        parametersQueryService.initWith(
            List.of(new Parameter(Key.API_PRIMARY_OWNER_MODE.key(), ENVIRONMENT_ID, ParameterReferenceType.ENVIRONMENT, mode.name()))
        );
    }
}
