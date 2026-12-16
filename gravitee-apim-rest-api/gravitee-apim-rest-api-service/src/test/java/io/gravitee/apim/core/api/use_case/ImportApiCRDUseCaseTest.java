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
package io.gravitee.apim.core.api.use_case;

import static fixtures.ApplicationModelFixtures.anApplicationEntity;
import static fixtures.core.model.ApiFixtures.aNativeApi;
import static fixtures.core.model.ApiFixtures.aProxyApiV4;
import static fixtures.core.model.BaseUserEntityFixtures.aBaseUserEntity;
import static fixtures.core.model.MembershipFixtures.anApplicationPrimaryOwnerUserMembership;
import static fixtures.core.model.SubscriptionFixtures.aSubscription;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atMostOnce;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import fixtures.ApplicationModelFixtures;
import fixtures.core.model.AuditInfoFixtures;
import fixtures.core.model.PlanFixtures;
import fixtures.definition.ApiDefinitionFixtures;
import fixtures.definition.FlowFixtures;
import inmemory.ApiCategoryQueryServiceInMemory;
import inmemory.ApiCrudServiceInMemory;
import inmemory.ApiDefaultAlertsDomainServiceInMemory;
import inmemory.ApiKeyCrudServiceInMemory;
import inmemory.ApiKeyQueryServiceInMemory;
import inmemory.ApiMetadataQueryServiceInMemory;
import inmemory.ApiProductQueryServiceInMemory;
import inmemory.ApiQueryServiceInMemory;
import inmemory.ApplicationCrudServiceInMemory;
import inmemory.AuditCrudServiceInMemory;
import inmemory.CRDMembersDomainServiceInMemory;
import inmemory.CategoryQueryServiceInMemory;
import inmemory.CreateCategoryApiDomainServiceInMemory;
import inmemory.EntrypointPluginQueryServiceInMemory;
import inmemory.EventLatestCrudInMemory;
import inmemory.FlowCrudServiceInMemory;
import inmemory.GroupQueryServiceInMemory;
import inmemory.InMemoryAlternative;
import inmemory.IndexerInMemory;
import inmemory.IntegrationAgentInMemory;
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
import inmemory.UserDomainServiceInMemory;
import inmemory.ValidateResourceDomainServiceInMemory;
import inmemory.WorkflowCrudServiceInMemory;
import io.gravitee.apim.core.api.domain_service.ApiCRDTargetDomainService;
import io.gravitee.apim.core.api.domain_service.ApiIndexerDomainService;
import io.gravitee.apim.core.api.domain_service.ApiMetadataDecoderDomainService;
import io.gravitee.apim.core.api.domain_service.ApiMetadataDomainService;
import io.gravitee.apim.core.api.domain_service.ApiStateDomainService;
import io.gravitee.apim.core.api.domain_service.CategoryDomainService;
import io.gravitee.apim.core.api.domain_service.CreateApiDomainService;
import io.gravitee.apim.core.api.domain_service.NotificationCRDDomainService;
import io.gravitee.apim.core.api.domain_service.UpdateApiDomainService;
import io.gravitee.apim.core.api.domain_service.UpdateNativeApiDomainService;
import io.gravitee.apim.core.api.domain_service.ValidateApiCRDDomainService;
import io.gravitee.apim.core.api.domain_service.ValidateApiDomainService;
import io.gravitee.apim.core.api.domain_service.ValidateHealthCheckScheduleDomainService;
import io.gravitee.apim.core.api.domain_service.VerifyApiHostsDomainService;
import io.gravitee.apim.core.api.domain_service.VerifyApiPathDomainService;
import io.gravitee.apim.core.api.domain_service.property.PropertyDomainService;
import io.gravitee.apim.core.api.exception.ApiDeprecatedException;
import io.gravitee.apim.core.api.exception.ApiPropertyEncryptedToPlainException;
import io.gravitee.apim.core.api.exception.ApiTypeChangeNotAllowedException;
import io.gravitee.apim.core.api.exception.NativeApiWithMultipleFlowsException;
import io.gravitee.apim.core.api.model.Api;
import io.gravitee.apim.core.api.model.ApiMetadata;
import io.gravitee.apim.core.api.model.crd.ApiCRDSpec;
import io.gravitee.apim.core.api.model.crd.ApiCRDStatus;
import io.gravitee.apim.core.api.model.crd.PageCRD;
import io.gravitee.apim.core.api.model.crd.PlanCRD;
import io.gravitee.apim.core.api.model.property.EncryptableProperty;
import io.gravitee.apim.core.api_key.domain_service.RevokeApiKeyDomainService;
import io.gravitee.apim.core.audit.domain_service.AuditDomainService;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.category.domain_service.ValidateCategoryIdsDomainService;
import io.gravitee.apim.core.category.model.Category;
import io.gravitee.apim.core.cluster.domain_service.ClusterBindingPermissionDomainService;
import io.gravitee.apim.core.cluster.domain_service.ValidateApiClusterBindingService;
import io.gravitee.apim.core.cluster.domain_service.ValidateKafkaClusterBindingDomainService;
import io.gravitee.apim.core.documentation.domain_service.CreateApiDocumentationDomainService;
import io.gravitee.apim.core.documentation.domain_service.DocumentationValidationDomainService;
import io.gravitee.apim.core.documentation.domain_service.UpdateApiDocumentationDomainService;
import io.gravitee.apim.core.documentation.domain_service.ValidatePageAccessControlsDomainService;
import io.gravitee.apim.core.documentation.domain_service.ValidatePagesDomainService;
import io.gravitee.apim.core.documentation.exception.InvalidPageParentException;
import io.gravitee.apim.core.documentation.model.Page;
import io.gravitee.apim.core.event.crud_service.EventCrudService;
import io.gravitee.apim.core.event.crud_service.EventLatestCrudService;
import io.gravitee.apim.core.event.model.Event;
import io.gravitee.apim.core.exception.AbstractDomainException;
import io.gravitee.apim.core.exception.ValidationDomainException;
import io.gravitee.apim.core.flow.domain_service.FlowValidationDomainService;
import io.gravitee.apim.core.flow.exception.InvalidFlowException;
import io.gravitee.apim.core.group.domain_service.ValidateGroupsDomainService;
import io.gravitee.apim.core.group.model.Group;
import io.gravitee.apim.core.member.domain_service.ValidateCRDMembersDomainService;
import io.gravitee.apim.core.member.model.crd.MemberCRD;
import io.gravitee.apim.core.membership.domain_service.ApiPrimaryOwnerDomainService;
import io.gravitee.apim.core.membership.domain_service.ApiPrimaryOwnerFactory;
import io.gravitee.apim.core.membership.domain_service.ApplicationPrimaryOwnerDomainService;
import io.gravitee.apim.core.membership.exception.NoPrimaryOwnerGroupForUserException;
import io.gravitee.apim.core.membership.model.Membership;
import io.gravitee.apim.core.membership.model.PrimaryOwnerEntity;
import io.gravitee.apim.core.membership.model.Role;
import io.gravitee.apim.core.metadata.model.Metadata;
import io.gravitee.apim.core.notification.domain_service.ValidatePortalNotificationDomainService;
import io.gravitee.apim.core.plan.domain_service.CreatePlanDomainService;
import io.gravitee.apim.core.plan.domain_service.DeletePlanDomainService;
import io.gravitee.apim.core.plan.domain_service.DeprecatePlanDomainService;
import io.gravitee.apim.core.plan.domain_service.PlanSynchronizationService;
import io.gravitee.apim.core.plan.domain_service.PlanValidatorDomainService;
import io.gravitee.apim.core.plan.domain_service.ReorderPlanDomainService;
import io.gravitee.apim.core.plan.domain_service.UpdatePlanDomainService;
import io.gravitee.apim.core.plan.domain_service.ValidatePlanDomainService;
import io.gravitee.apim.core.plan.exception.PortRangeConflictException;
import io.gravitee.apim.core.plan.model.Plan;
import io.gravitee.apim.core.policy.domain_service.PolicyValidationDomainService;
import io.gravitee.apim.core.portal.exception.PathConflictException;
import io.gravitee.apim.core.portal.model.NavigationPath;
import io.gravitee.apim.core.portal_listing.domain_service.PortalListingSyncDomainService;
import io.gravitee.apim.core.search.model.IndexableApi;
import io.gravitee.apim.core.subscription.domain_service.CloseSubscriptionDomainService;
import io.gravitee.apim.core.subscription.domain_service.RejectSubscriptionDomainService;
import io.gravitee.apim.core.subscription.model.SubscriptionEntity;
import io.gravitee.apim.core.user.model.BaseUserEntity;
import io.gravitee.apim.core.validation.Validator;
import io.gravitee.apim.infra.adapter.PlanAdapter;
import io.gravitee.apim.infra.domain_service.documentation.ValidatePageSourceDomainServiceImpl;
import io.gravitee.apim.infra.json.jackson.JacksonJsonDiffProcessor;
import io.gravitee.apim.infra.template.FreemarkerTemplateProcessor;
import io.gravitee.common.util.DataEncryptor;
import io.gravitee.common.utils.TimeProvider;
import io.gravitee.definition.model.DefinitionContext;
import io.gravitee.definition.model.ResponseTemplate;
import io.gravitee.definition.model.flow.Operator;
import io.gravitee.definition.model.v4.analytics.Analytics;
import io.gravitee.definition.model.v4.endpointgroup.Endpoint;
import io.gravitee.definition.model.v4.endpointgroup.EndpointGroup;
import io.gravitee.definition.model.v4.flow.AbstractFlow;
import io.gravitee.definition.model.v4.flow.Flow;
import io.gravitee.definition.model.v4.flow.selector.HttpSelector;
import io.gravitee.definition.model.v4.listener.ListenerType;
import io.gravitee.definition.model.v4.listener.entrypoint.Entrypoint;
import io.gravitee.definition.model.v4.listener.http.HttpListener;
import io.gravitee.definition.model.v4.listener.http.Path;
import io.gravitee.definition.model.v4.nativeapi.NativeEndpoint;
import io.gravitee.definition.model.v4.nativeapi.NativeEndpointGroup;
import io.gravitee.definition.model.v4.nativeapi.NativeEntrypoint;
import io.gravitee.definition.model.v4.nativeapi.NativePlan;
import io.gravitee.definition.model.v4.nativeapi.kafka.KafkaListener;
import io.gravitee.definition.model.v4.plan.PlanMode;
import io.gravitee.definition.model.v4.plan.PlanSecurity;
import io.gravitee.definition.model.v4.plan.PlanStatus;
import io.gravitee.definition.model.v4.property.Property;
import io.gravitee.definition.model.v4.resource.Resource;
import io.gravitee.repository.management.model.Parameter;
import io.gravitee.repository.management.model.ParameterReferenceType;
import io.gravitee.rest.api.model.BaseApplicationEntity;
import io.gravitee.rest.api.model.EventType;
import io.gravitee.rest.api.model.context.OriginContext;
import io.gravitee.rest.api.model.notification.NotificationConfigType;
import io.gravitee.rest.api.model.notification.PortalNotificationConfigEntity;
import io.gravitee.rest.api.model.parameters.Key;
import io.gravitee.rest.api.model.settings.ApiPrimaryOwnerMode;
import io.gravitee.rest.api.service.common.UuidString;
import io.gravitee.rest.api.service.exceptions.AbstractManagementException;
import io.gravitee.rest.api.service.exceptions.ApiNotDeployableException;
import io.gravitee.rest.api.service.exceptions.EndpointGroupNameAlreadyExistsException;
import io.gravitee.rest.api.service.exceptions.EndpointMissingException;
import io.gravitee.rest.api.service.exceptions.EndpointNameAlreadyExistsException;
import io.gravitee.rest.api.service.exceptions.EndpointNameInvalidException;
import io.gravitee.rest.api.service.exceptions.ForbiddenAccessException;
import io.gravitee.rest.api.service.exceptions.InvalidDataException;
import io.gravitee.rest.api.service.exceptions.LifecycleStateChangeNotAllowedException;
import io.gravitee.rest.api.service.exceptions.PluginNotFoundException;
import io.gravitee.rest.api.service.exceptions.TagNotAllowedException;
import io.gravitee.rest.api.service.exceptions.TechnicalManagementException;
import io.gravitee.rest.api.service.v4.exception.ApiTypeException;
import io.gravitee.rest.api.service.v4.exception.ListenerEntrypointInvalidQosException;
import io.vertx.rxjava3.core.Vertx;
import java.security.GeneralSecurityException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

class ImportApiCRDUseCaseTest {

    private static final Instant INSTANT_NOW = Instant.parse("2023-10-22T10:15:30Z");
    private static final String API_HRID_ID = "my-api-hrid-id";
    private static final String ORGANIZATION_ID = "organization-id";
    private static final String ENVIRONMENT_ID = "environment-id";
    private static final String USER_ID = "user-id";
    private static final String ACTOR_USER_ID = "actor-user-id";
    private static final String TAG = "tag1";
    private static final String GROUP_ID_1 = UuidString.generateRandom();
    private static final String GROUP_ID_2 = UuidString.generateRandom();
    private static final String DEFAULT_GROUP = "default-group";
    private static final String GROUP_NAME = "developers";
    private static final String USER_ENTITY_SOURCE = "gravitee";
    private static final String USER_ENTITY_SOURCE_ID = "jane.doe@gravitee.io";
    private static final String APPLICATION_ID = "my-application";
    private static final String MEMBER_EMAIL = "one_valid@email.com";
    private static final String MY_MEMBER_ID = "my-member-id";

    private static final AuditInfo AUDIT_INFO = AuditInfoFixtures.anAuditInfo(ORGANIZATION_ID, ENVIRONMENT_ID, ACTOR_USER_ID);
    private static final String API_ID = "test-api-id";
    private static final String API_CROSS_ID = "test-api-cross-id";
    private static final String KEYLESS_PLAN_ID = "test-keyless-plan-id";
    private static final String APIKEY_PLAN_ID = "test-apikey-plan-id";

    PolicyValidationDomainService policyValidationDomainService = mock(PolicyValidationDomainService.class);
    ApiCrudServiceInMemory apiCrudService = new ApiCrudServiceInMemory();
    ApiQueryServiceInMemory apiQueryService = new ApiQueryServiceInMemory(apiCrudService);
    ApiCRDTargetDomainService apiCRDTargetDomainService = new ApiCRDTargetDomainService(apiQueryService, apiCrudService);
    PageCrudServiceInMemory pageCrudService = new PageCrudServiceInMemory();
    PageQueryServiceInMemory pageQueryService = new PageQueryServiceInMemory();
    ParametersQueryServiceInMemory parametersQueryService = new ParametersQueryServiceInMemory();
    PlanCrudServiceInMemory planCrudService = new PlanCrudServiceInMemory();
    FlowCrudServiceInMemory flowCrudService = new FlowCrudServiceInMemory();
    ApplicationCrudServiceInMemory applicationCrudService = new ApplicationCrudServiceInMemory();
    SubscriptionCrudServiceInMemory subscriptionCrudService = new SubscriptionCrudServiceInMemory();
    SubscriptionQueryServiceInMemory subscriptionQueryService = new SubscriptionQueryServiceInMemory(subscriptionCrudService);
    AuditCrudServiceInMemory auditCrudService = new AuditCrudServiceInMemory();
    GroupQueryServiceInMemory groupQueryService = new GroupQueryServiceInMemory();
    MembershipCrudServiceInMemory membershipCrudService = new MembershipCrudServiceInMemory();
    NotificationConfigCrudServiceInMemory notificationConfigCrudService = new NotificationConfigCrudServiceInMemory();
    ApiDefaultAlertsDomainServiceInMemory apiDefaultAlertsDomainService = new ApiDefaultAlertsDomainServiceInMemory();
    MetadataCrudServiceInMemory metadataCrudService = new MetadataCrudServiceInMemory();
    ApiMetadataQueryServiceInMemory apiMetadataQueryService = new ApiMetadataQueryServiceInMemory(metadataCrudService);
    RoleQueryServiceInMemory roleQueryService = new RoleQueryServiceInMemory();
    UserCrudServiceInMemory userCrudService = new UserCrudServiceInMemory();
    UserDomainServiceInMemory userDomainService = new UserDomainServiceInMemory();
    WorkflowCrudServiceInMemory workflowCrudService = new WorkflowCrudServiceInMemory();
    CategoryQueryServiceInMemory categoryQueryService = new CategoryQueryServiceInMemory();

    ValidateApiDomainService validateApiDomainService = mock(ValidateApiDomainService.class);
    PlanSynchronizationService planSynchronizationService = mock(PlanSynchronizationService.class);
    PlanQueryServiceInMemory planQueryService = new PlanQueryServiceInMemory(planCrudService);
    IndexerInMemory indexer = new IndexerInMemory();
    UpdateApiDomainService updateApiDomainService;
    ApiMetadataDomainService apiMetadataDomainService = mock(ApiMetadataDomainService.class);
    ApiCategoryQueryServiceInMemory apiCategoryQueryService = new ApiCategoryQueryServiceInMemory();
    ApiStateDomainService apiStateDomainService = mock(ApiStateDomainService.class);
    VerifyApiPathDomainService verifyApiPathDomainService = mock(VerifyApiPathDomainService.class);
    VerifyApiHostsDomainService verifyApiHostsDomainService = mock(VerifyApiHostsDomainService.class);
    ValidateResourceDomainServiceInMemory validateResourceDomainService = new ValidateResourceDomainServiceInMemory();
    DocumentationValidationDomainService validationDomainService = mock(DocumentationValidationDomainService.class);
    CRDMembersDomainServiceInMemory crdMembersDomainService = new CRDMembersDomainServiceInMemory();
    CategoryDomainService categoryDomainService = mock(CategoryDomainService.class);
    DataEncryptor dataEncryptor = mock(DataEncryptor.class);
    CreateCategoryApiDomainServiceInMemory createCategoryApiDomainService = new CreateCategoryApiDomainServiceInMemory();
    EventLatestCrudInMemory eventLatestCrudService = new EventLatestCrudInMemory();
    PropertyDomainService propertyDomainService;
    UpdateNativeApiDomainService updateNativeApiDomainService;
    UpdateNativeApiUseCase updateNativeApiUseCase = null;
    NotificationCRDDomainService notificationCRDService = mock(NotificationCRDDomainService.class);
    PortalListingSyncDomainService portalListingSyncDomainService = mock(PortalListingSyncDomainService.class);

    ImportApiCRDUseCase useCase;

    // What the Automation API dry run runs (ApisResource, dryRun=true)
    ValidateApiCRDDomainService crdValidator;

    @BeforeAll
    static void beforeAll() {
        TimeProvider.overrideClock(Clock.fixed(INSTANT_NOW, ZoneId.systemDefault()));
    }

    @AfterAll
    static void afterAll() {
        TimeProvider.overrideClock(Clock.systemDefaultZone());
    }

    @BeforeEach
    void setUp() {
        var triggerNotificationDomainService = new TriggerNotificationDomainServiceInMemory();
        var auditDomainService = new AuditDomainService(auditCrudService, userCrudService, new JacksonJsonDiffProcessor());
        var planValidatorService = new PlanValidatorDomainService(parametersQueryService, policyValidationDomainService, pageCrudService);
        var flowValidationDomainService = new FlowValidationDomainService(
            policyValidationDomainService,
            new EntrypointPluginQueryServiceInMemory()
        );
        var kafkaPortRanges = new inmemory.KafkaPortRangeCrudServiceInMemory();
        var verifyPlanPortRanges = new io.gravitee.apim.core.plan.domain_service.VerifyPlanPortRangesDomainService(kafkaPortRanges);
        var createPlanDomainService = new CreatePlanDomainService(
            planValidatorService,
            flowValidationDomainService,
            planCrudService,
            flowCrudService,
            auditDomainService,
            verifyPlanPortRanges,
            kafkaPortRanges
        );
        var reorderPlanDomainService = new ReorderPlanDomainService(planQueryService, planCrudService);
        var updatePlanDomainService = new UpdatePlanDomainService(
            planQueryService,
            planCrudService,
            planValidatorService,
            flowValidationDomainService,
            flowCrudService,
            auditDomainService,
            planSynchronizationService,
            reorderPlanDomainService,
            verifyPlanPortRanges,
            kafkaPortRanges
        );
        var deletePlanDomainService = new DeletePlanDomainService(
            planCrudService,
            subscriptionQueryService,
            auditDomainService,
            kafkaPortRanges
        );
        var membershipQueryService = new MembershipQueryServiceInMemory(membershipCrudService);

        var applicationPrimaryOwnerDomainService = new ApplicationPrimaryOwnerDomainService(
            groupQueryService,
            membershipQueryService,
            roleQueryService,
            userCrudService
        );

        var closeSubscriptionDomainService = new CloseSubscriptionDomainService(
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
            new IntegrationAgentInMemory()
        );
        var metadataQueryService = new ApiMetadataQueryServiceInMemory(metadataCrudService);
        var apiPrimaryOwnerFactory = new ApiPrimaryOwnerFactory(
            groupQueryService,
            membershipQueryService,
            parametersQueryService,
            roleQueryService,
            userCrudService
        );

        var createApiDomainService = buildCreateApiDomainService(auditDomainService, membershipQueryService, metadataQueryService);

        updateApiDomainService = mock(UpdateApiDomainService.class);
        PageRevisionCrudServiceInMemory pageRevisionCrudService = new PageRevisionCrudServiceInMemory();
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
            new AuditDomainService(auditCrudService, userCrudService, new JacksonJsonDiffProcessor()),
            indexer,
            new PageSourceDomainServiceInMemory()
        );

        var pageSourceValidator = new ValidatePageSourceDomainServiceImpl(new ObjectMapper(), mock(Vertx.class));
        var accessControlValidator = new ValidatePageAccessControlsDomainService(groupQueryService);

        userDomainService.initWith(
            List.of(
                aBaseUserEntity(USER_ID, ORGANIZATION_ID, USER_ENTITY_SOURCE_ID),
                aBaseUserEntity(ACTOR_USER_ID, ORGANIZATION_ID, ACTOR_USER_ID)
            )
        );

        propertyDomainService = new PropertyDomainService(dataEncryptor);

        planQueryService = new PlanQueryServiceInMemory(planCrudService);

        roleQueryService.resetSystemRoles(ORGANIZATION_ID);
        membershipQueryService.initWith(
            List.of(
                Membership.builder()
                    .id("member-id")
                    .memberId("my-member-id")
                    .memberType(Membership.Type.USER)
                    .referenceType(Membership.ReferenceType.API)
                    .referenceId(API_ID)
                    .roleId("api-po-id-organization-id")
                    .build()
            )
        );
        groupQueryService.initWith(
            List.of(
                Group.builder()
                    .id(DEFAULT_GROUP)
                    .environmentId("environment-id")
                    .eventRules(List.of(new Group.GroupEventRule(Group.GroupEvent.API_CREATE)))
                    .build()
            )
        );
        userCrudService.initWith(List.of(aBaseUserEntity(MY_MEMBER_ID, MEMBER_EMAIL)));

        var apiPrimaryOwnerService = new ApiPrimaryOwnerDomainService(
            auditDomainService,
            groupQueryService,
            membershipCrudService,
            membershipQueryService,
            roleQueryService,
            userCrudService
        );

        updateNativeApiDomainService = new UpdateNativeApiDomainService(
            apiCrudService,
            planQueryService,
            new DeprecatePlanDomainService(planCrudService, auditDomainService),
            triggerNotificationDomainService,
            flowCrudService,
            categoryDomainService,
            auditDomainService,
            new ApiIndexerDomainService(
                new ApiMetadataDecoderDomainService(
                    new ApiMetadataQueryServiceInMemory(metadataCrudService),
                    new FreemarkerTemplateProcessor()
                ),
                apiPrimaryOwnerService,
                new ApiCategoryQueryServiceInMemory(),
                indexer
            )
        );

        updateNativeApiUseCase = new UpdateNativeApiUseCase(
            apiPrimaryOwnerService,
            propertyDomainService,
            validateApiDomainService,
            updateNativeApiDomainService
        );

        categoryQueryService.reset();

        crdValidator = new ValidateApiCRDDomainService(
            new ValidateCategoryIdsDomainService(categoryQueryService),
            verifyApiPathDomainService,
            verifyApiHostsDomainService,
            new ValidateCRDMembersDomainService(userDomainService, roleQueryService),
            new ValidateGroupsDomainService(groupQueryService),
            validateResourceDomainService,
            new ValidatePagesDomainService(pageSourceValidator, accessControlValidator, validationDomainService, pageCrudService),
            new ValidatePlanDomainService(planValidatorService, verifyPlanPortRanges, planCrudService),
            new ValidatePortalNotificationDomainService(new ValidateGroupsDomainService(groupQueryService)),
            new ValidateHealthCheckScheduleDomainService(new ObjectMapper()),
            apiCRDTargetDomainService,
            propertyDomainService,
            crdMembersDomainService,
            mock(ValidateKafkaClusterBindingDomainService.class),
            mock(ClusterBindingPermissionDomainService.class),
            mock(ValidateApiClusterBindingService.class),
            apiPrimaryOwnerFactory,
            validateApiDomainService,
            updateApiDomainService,
            flowValidationDomainService,
            planQueryService,
            apiPrimaryOwnerService,
            portalListingSyncDomainService,
            new ApiProductQueryServiceInMemory()
        );

        useCase = new ImportApiCRDUseCase(
            apiCrudService,
            apiCRDTargetDomainService,
            apiPrimaryOwnerFactory,
            validateApiDomainService,
            createApiDomainService,
            createPlanDomainService,
            apiStateDomainService,
            updateApiDomainService,
            updateNativeApiUseCase,
            planQueryService,
            updatePlanDomainService,
            deletePlanDomainService,
            subscriptionQueryService,
            closeSubscriptionDomainService,
            reorderPlanDomainService,
            crdMembersDomainService,
            apiMetadataDomainService,
            pageQueryService,
            pageCrudService,
            createApiDocumentationDomainService,
            updateApiDocumentationDomainService,
            crdValidator,
            notificationCRDService,
            portalListingSyncDomainService,
            propertyDomainService,
            eventLatestCrudService
        );

        enableApiPrimaryOwnerMode();
        parametersQueryService.define(
            new Parameter(Key.PLAN_SECURITY_KEYLESS_ENABLED.key(), ENVIRONMENT_ID, ParameterReferenceType.ENVIRONMENT, "true")
        );
        parametersQueryService.define(
            new Parameter(Key.PLAN_SECURITY_APIKEY_ENABLED.key(), ENVIRONMENT_ID, ParameterReferenceType.ENVIRONMENT, "true")
        );
        when(policyValidationDomainService.validateAndSanitizeConfiguration(any(), any())).thenAnswer(invocation ->
            invocation.getArgument(1)
        );
        when(planSynchronizationService.checkSynchronized(any(), any(), any(), any())).thenReturn(true);
        when(validateApiDomainService.validateAndSanitizeForCreation(any(), any(), any(), any())).thenAnswer(invocation ->
            invocation.getArgument(0)
        );

        roleQueryService.resetSystemRoles(ORGANIZATION_ID);
        givenExistingUsers(
            List.of(
                aBaseUserEntity(ACTOR_USER_ID, ORGANIZATION_ID, "devops@gravitee.io"),
                aBaseUserEntity(USER_ID, ORGANIZATION_ID, USER_ENTITY_SOURCE_ID)
            )
        );

        groupQueryService.initWith(
            List.of(
                Group.builder().id(GROUP_ID_1).environmentId(ENVIRONMENT_ID).build(),
                Group.builder().id(GROUP_ID_2).environmentId(ENVIRONMENT_ID).name(GROUP_NAME).build()
            )
        );

        membershipQueryService.initWith(
            List.of(anApplicationPrimaryOwnerUserMembership(APPLICATION_ID, USER_ID, ORGANIZATION_ID).withId("member-id-2"))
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

        when(verifyApiPathDomainService.validateAndSanitize(any())).thenAnswer(call -> Validator.Result.ofValue(call.getArgument(0)));
        when(verifyApiHostsDomainService.checkApiHosts(any(), any(), any(), any())).thenReturn(true);
    }

    private CreateApiDomainService buildCreateApiDomainService(
        AuditDomainService auditDomainService,
        MembershipQueryServiceInMemory membershipQueryService,
        ApiMetadataQueryServiceInMemory metadataQueryService
    ) {
        var apiPrimaryOwnerDomainService = new ApiPrimaryOwnerDomainService(
            auditDomainService,
            groupQueryService,
            membershipCrudService,
            membershipQueryService,
            roleQueryService,
            userCrudService
        );

        return new CreateApiDomainService(
            apiCrudService,
            auditDomainService,
            new ApiIndexerDomainService(
                new ApiMetadataDecoderDomainService(metadataQueryService, new FreemarkerTemplateProcessor()),
                apiPrimaryOwnerDomainService,
                apiCategoryQueryService,
                indexer
            ),
            new ApiMetadataDomainService(metadataCrudService, apiMetadataQueryService, auditDomainService),
            apiPrimaryOwnerDomainService,
            flowCrudService,
            notificationConfigCrudService,
            parametersQueryService,
            workflowCrudService,
            createCategoryApiDomainService,
            apiDefaultAlertsDomainService
        );
    }

    @AfterEach
    void tearDown() {
        Stream.of(
            apiCrudService,
            apiDefaultAlertsDomainService,
            applicationCrudService,
            auditCrudService,
            eventLatestCrudService,
            flowCrudService,
            groupQueryService,
            membershipCrudService,
            metadataCrudService,
            notificationConfigCrudService,
            pageCrudService,
            parametersQueryService,
            parametersQueryService,
            planCrudService,
            subscriptionCrudService,
            userCrudService,
            workflowCrudService
        ).forEach(InMemoryAlternative::reset);
        reset(policyValidationDomainService, planSynchronizationService);
    }

    @Nested
    class Create {

        @Test
        void should_not_create_api_if_validation_fails() {
            when(validateApiDomainService.validateAndSanitizeForCreation(any(), any(), any(), any())).thenThrow(
                new ValidationDomainException("Validation error")
            );

            var throwable = catchThrowable(() -> useCase.execute(new ImportApiCRDUseCase.Input(AUDIT_INFO, aCRD().build())));

            SoftAssertions.assertSoftly(soft -> {
                soft.assertThat(throwable).isInstanceOf(ValidationDomainException.class);
                soft.assertThat(apiCrudService.storage()).isEmpty();
            });
        }

        @Test
        void should_refuse_an_id_that_names_an_api_of_another_environment() {
            // An export of another environment carries that API's id and cross id
            var foreignApi = aProxyApiV4().toBuilder().id(API_ID).environmentId("other-environment-id").crossId(API_CROSS_ID).build();
            apiCrudService.initWith(List.of(foreignApi));

            var throwable = catchThrowable(() -> useCase.execute(new ImportApiCRDUseCase.Input(AUDIT_INFO, aCRD().build())));

            assertThat(throwable).isInstanceOf(ValidationDomainException.class).hasMessageContaining(API_ID);
            assertThat(apiCrudService.storage()).containsExactly(foreignApi);
            verifyNoInteractions(apiStateDomainService);
        }

        @Test
        void should_refuse_a_plan_id_of_another_api() {
            var otherApi = aProxyApiV4().toBuilder().id("other-api-id").environmentId(ENVIRONMENT_ID).crossId("other-api-cross-id").build();
            apiQueryService.initWith(List.of(otherApi));
            var otherApiPlan = Update.API_KEY.toBuilder()
                .id("other-api-plan-id")
                .apiId(otherApi.getId())
                .referenceId(otherApi.getId())
                .build();
            givenExistingPlans(List.of(otherApiPlan));

            var throwable = catchThrowable(() ->
                useCase.execute(new ImportApiCRDUseCase.Input(AUDIT_INFO, aCRDWithPlanId(otherApiPlan.getId())))
            );

            assertThat(throwable).isInstanceOf(ValidationDomainException.class).hasMessageContaining(otherApiPlan.getId());
            assertThat(planCrudService.storage()).containsExactly(otherApiPlan);
            assertThat(apiCrudService.storage()).containsExactly(otherApi);
        }

        @Test
        void should_create_a_stopped_api_when_the_spec_has_no_state() {
            // Synced from management, so a STARTED spec would start the API
            var spec = aCRD()
                .state(null)
                .definitionContext(DefinitionContext.builder().origin("KUBERNETES").syncFrom("MANAGEMENT").build())
                .build();

            useCase.execute(new ImportApiCRDUseCase.Input(AUDIT_INFO, spec));

            assertThat(apiCrudService.get(API_ID).getLifecycleState()).isEqualTo(Api.LifecycleState.STOPPED);
            verify(apiStateDomainService, never()).start(any(), any());
        }

        @Test
        void should_drop_the_unpublish_event_left_under_its_id_when_synced_from_kubernetes() {
            eventLatestCrudService.initWith(List.of(Event.builder().id(API_ID).type(EventType.UNPUBLISH_API).build()));
            var spec = aCRD().definitionContext(DefinitionContext.builder().origin("KUBERNETES").syncFrom("KUBERNETES").build()).build();

            useCase.execute(new ImportApiCRDUseCase.Input(AUDIT_INFO, spec));

            assertThat(eventLatestCrudService.storage()).isEmpty();
        }

        @Test
        void should_keep_the_unpublish_event_left_under_its_id_when_synced_from_management() {
            var unpublishLeftByTheDelete = Event.builder().id(API_ID).type(EventType.UNPUBLISH_API).build();
            eventLatestCrudService.initWith(List.of(unpublishLeftByTheDelete));
            var spec = aCRD()
                .state("STOPPED")
                .definitionContext(DefinitionContext.builder().origin("KUBERNETES").syncFrom("MANAGEMENT").build())
                .build();

            useCase.execute(new ImportApiCRDUseCase.Input(AUDIT_INFO, spec));

            assertThat(eventLatestCrudService.storage()).containsExactly(unpublishLeftByTheDelete);
        }

        @Test
        void should_refuse_an_endpoint_name_the_api_validation_refuses_with_a_400() {
            var refusal = new EndpointNameAlreadyExistsException("same");
            when(validateApiDomainService.validateAndSanitizeForCreation(any(), any(), any(), any())).thenThrow(refusal);

            var throwable = catchThrowable(() -> useCase.execute(new ImportApiCRDUseCase.Input(AUDIT_INFO, aCRD().build())));

            assertThat(throwable).isInstanceOf(ValidationDomainException.class).hasMessageContaining(refusal.getMessage());
            assertThat(apiCrudService.storage()).isEmpty();
        }

        @Test
        void should_store_encryptable_properties_encrypted() throws GeneralSecurityException {
            when(dataEncryptor.encrypt("prop-value")).thenReturn("ciphertext");

            useCase.execute(
                new ImportApiCRDUseCase.Input(
                    AUDIT_INFO,
                    aCRD()
                        .plans(Map.of())
                        .properties(List.of(EncryptableProperty.builder().key("prop-key").value("prop-value").encryptable(true).build()))
                        .build()
                )
            );

            assertThat(apiCrudService.storage().getFirst().getApiDefinitionHttpV4().getProperties()).containsExactly(
                Property.builder().key("prop-key").value("ciphertext").encrypted(true).build()
            );
            var created = auditCrudService
                .storage()
                .stream()
                .filter(audit -> audit.getEvent().equals("API_CREATED"))
                .findFirst()
                .orElseThrow();
            assertThat(created.getPatch()).doesNotContain("ciphertext").doesNotContain("prop-value");
            assertThat(created.getProperties()).containsEntry("ENCRYPTED", "true");
        }

        @Test
        void should_create_and_index_a_new_api() {
            var expected = expectedApiV4Proxy().toBuilder().id(API_ID).crossId(API_CROSS_ID).build();
            expected.getApiDefinitionHttpV4().setPlans(List.of());

            useCase.execute(new ImportApiCRDUseCase.Input(AUDIT_INFO, aCRD().plans(Map.of()).build()));

            SoftAssertions.assertSoftly(soft -> {
                soft.assertThat(apiCrudService.storage()).contains(expected);
                soft
                    .assertThat(indexer.storage())
                    .containsExactly(
                        new IndexableApi(
                            expected,
                            new PrimaryOwnerEntity(ACTOR_USER_ID, "devops@gravitee.io", "devops@gravitee.io", PrimaryOwnerEntity.Type.USER),
                            Map.ofEntries(Map.entry("email-support", "devops@gravitee.io")),
                            Collections.emptySet()
                        )
                    );
            });
        }

        @Test
        @Disabled
        void should_create_and_index_a_new_native_api() {
            planQueryService.reset();
            apiCrudService.reset();
            var expected = expectedNativeApi().toBuilder().groups(Set.of(DEFAULT_GROUP)).build();

            useCase.execute(new ImportApiCRDUseCase.Input(AUDIT_INFO, aNativeApiCRD().groups(Set.of()).build()));

            SoftAssertions.assertSoftly(soft -> {
                soft.assertThat(apiCrudService.storage()).contains(expected);
                soft
                    .assertThat(indexer.storage())
                    .containsExactly(
                        new IndexableApi(
                            expected,
                            new PrimaryOwnerEntity(ACTOR_USER_ID, "devops@gravitee.io", "devops@gravitee.io", PrimaryOwnerEntity.Type.USER),
                            Map.ofEntries(Map.entry("email-support", "devops@gravitee.io")),
                            Collections.emptySet()
                        )
                    );
            });
        }

        @Test
        void should_create_default_alerts() {
            useCase.execute(new ImportApiCRDUseCase.Input(AUDIT_INFO, aCRD().build()));

            assertThat(apiDefaultAlertsDomainService.storage()).containsExactly(API_ID);
        }

        @Test
        void should_create_plans() {
            useCase.execute(new ImportApiCRDUseCase.Input(AUDIT_INFO, aCRD().build()));

            assertThat(planCrudService.storage())
                .hasSize(1)
                .extracting(Plan::getId, Plan::getName, Plan::getPublishedAt)
                .containsExactly(tuple(KEYLESS_PLAN_ID, "Keyless", INSTANT_NOW.atZone(ZoneId.systemDefault())));
            assertThat(flowCrudService.storage()).extracting(AbstractFlow::getName).containsExactly("plan-flow");
        }

        @Test
        void should_reject_crd_import_when_plan_flow_has_null_path_operator() {
            var corruptFlow = Flow.builder()
                .name("plan-flow")
                .selectors(List.of(HttpSelector.builder().path("/calls").pathOperator(null).build()))
                .build();
            var crd = aCRD()
                .plans(
                    Map.of(
                        "keyless-key",
                        PlanCRD.builder()
                            .id("keyless-id")
                            .name("Keyless")
                            .security(PlanSecurity.builder().type("KEY_LESS").build())
                            .mode(PlanMode.STANDARD)
                            .validation(Plan.PlanValidationType.AUTO)
                            .status(PlanStatus.PUBLISHED)
                            .type(Plan.PlanType.API)
                            .flows(List.of(corruptFlow))
                            .build()
                    )
                )
                .build();

            var throwable = catchThrowable(() -> useCase.execute(new ImportApiCRDUseCase.Input(AUDIT_INFO, crd)));

            SoftAssertions.assertSoftly(soft -> {
                soft
                    .assertThat(throwable)
                    .isInstanceOf(ValidationDomainException.class)
                    .hasMessageContaining(InvalidFlowException.missingPathOperator("plan-flow").getMessage());
                soft.assertThat(flowCrudService.storage()).extracting(AbstractFlow::getName).doesNotContain("plan-flow");
            });
        }

        @Test
        void should_reject_crd_import_when_api_flow_has_null_path_operator() {
            var corruptFlow = Flow.builder()
                .name("api-flow")
                .selectors(List.of(HttpSelector.builder().path("/calls").pathOperator(null).build()))
                .build();
            var crd = aCRD().flows(List.of(corruptFlow)).build();

            var throwable = catchThrowable(() -> useCase.execute(new ImportApiCRDUseCase.Input(AUDIT_INFO, crd)));

            SoftAssertions.assertSoftly(soft -> {
                soft.assertThat(throwable).isInstanceOf(InvalidFlowException.class);
                soft.assertThat(flowCrudService.storage()).extracting(AbstractFlow::getName).doesNotContain("api-flow");
            });
        }

        @Test
        void should_not_validate_ignored_groups_on_create() {
            var result = useCase.execute(new ImportApiCRDUseCase.Input(AUDIT_INFO, aCRD().ignoreGroups(true).build()));

            assertThat(result.status().getErrors().warning()).isEmpty();
        }

        @Test
        void should_return_CRD_status() {
            var result = useCase.execute(new ImportApiCRDUseCase.Input(AUDIT_INFO, aCRD().build()));

            assertThat(result.status()).isEqualTo(
                ApiCRDStatus.builder()
                    .id(API_ID)
                    .crossId(API_CROSS_ID)
                    .environmentId(ENVIRONMENT_ID)
                    .organizationId(ORGANIZATION_ID)
                    .state("STARTED")
                    .plans(Map.of("keyless-key", KEYLESS_PLAN_ID))
                    .errors(
                        ApiCRDStatus.Errors.builder()
                            .severe(List.of())
                            .warning(List.of("Group [non-existing-group] could not be found in environment [environment-id]"))
                            .build()
                    )
                    .build()
            );
        }

        @Test
        void should_return_NATIVE_CRD_status() {
            var result = useCase.execute(new ImportApiCRDUseCase.Input(AUDIT_INFO, aNativeApiCRD().build()));

            assertThat(result.status()).isEqualTo(
                ApiCRDStatus.builder()
                    .id(API_ID)
                    .crossId(API_CROSS_ID)
                    .environmentId(ENVIRONMENT_ID)
                    .organizationId(ORGANIZATION_ID)
                    .state("STARTED")
                    .plans(Map.of("keyless-key", KEYLESS_PLAN_ID))
                    .errors(
                        ApiCRDStatus.Errors.builder()
                            .severe(List.of())
                            .warning(List.of("Group [non-existing-group] could not be found in environment [environment-id]"))
                            .build()
                    )
                    .build()
            );
        }

        @Test
        void should_return_CRD_status_with_warnings() {
            var result = useCase.execute(new ImportApiCRDUseCase.Input(AUDIT_INFO, aCRD().categories(Set.of("unknown-category")).build()));

            assertThat(result.status()).isEqualTo(
                ApiCRDStatus.builder()
                    .id(API_ID)
                    .crossId(API_CROSS_ID)
                    .environmentId(ENVIRONMENT_ID)
                    .organizationId(ORGANIZATION_ID)
                    .state("STARTED")
                    .plans(Map.of("keyless-key", KEYLESS_PLAN_ID))
                    .errors(
                        ApiCRDStatus.Errors.builder()
                            .severe(List.of())
                            .warning(
                                List.of(
                                    "Group [non-existing-group] could not be found in environment [environment-id]",
                                    "category [unknown-category] is not defined in environment [environment-id]"
                                )
                            )
                            .build()
                    )
                    .build()
            );
        }

        @Test
        void should_return_NATIVE_CRD_status_with_warnings() {
            var result = useCase.execute(
                new ImportApiCRDUseCase.Input(AUDIT_INFO, aNativeApiCRD().categories(Set.of("unknown-category")).build())
            );

            assertThat(result.status()).isEqualTo(
                ApiCRDStatus.builder()
                    .id(API_ID)
                    .crossId(API_CROSS_ID)
                    .environmentId(ENVIRONMENT_ID)
                    .organizationId(ORGANIZATION_ID)
                    .state("STARTED")
                    .plans(Map.of("keyless-key", KEYLESS_PLAN_ID))
                    .errors(
                        ApiCRDStatus.Errors.builder()
                            .severe(List.of())
                            .warning(
                                List.of(
                                    "Group [non-existing-group] could not be found in environment [environment-id]",
                                    "category [unknown-category] is not defined in environment [environment-id]"
                                )
                            )
                            .build()
                    )
                    .build()
            );
        }

        @Test
        void should_sanitize_and_create_members() {
            roleQueryService.initWith(
                List.of(
                    Role.builder()
                        .name("USER")
                        .referenceType(Role.ReferenceType.ORGANIZATION)
                        .referenceId(ORGANIZATION_ID)
                        .id("user_role_id")
                        .scope(Role.Scope.API)
                        .build()
                )
            );

            var member = MemberCRD.builder().source(USER_ENTITY_SOURCE).sourceId(USER_ENTITY_SOURCE_ID).role("USER").build();

            useCase.execute(new ImportApiCRDUseCase.Input(AUDIT_INFO, aCRD().members(new LinkedHashSet<>(Set.of(member))).build()));

            assertThat(crdMembersDomainService.getApiMembers(API_ID)).contains(member.toBuilder().id(USER_ID).build());
        }

        @Test
        void should_sanitize_and_create_members_native_api() {
            roleQueryService.initWith(
                List.of(
                    Role.builder()
                        .name("USER")
                        .referenceType(Role.ReferenceType.ORGANIZATION)
                        .referenceId(ORGANIZATION_ID)
                        .id("user_role_id")
                        .scope(Role.Scope.API)
                        .build()
                )
            );

            var member = MemberCRD.builder().source(USER_ENTITY_SOURCE).sourceId(USER_ENTITY_SOURCE_ID).role("USER").build();

            useCase.execute(
                new ImportApiCRDUseCase.Input(AUDIT_INFO, aNativeApiCRD().members(new LinkedHashSet<>(Set.of(member))).build())
            );

            assertThat(crdMembersDomainService.getApiMembers(API_ID)).contains(member.toBuilder().id(USER_ID).build());
        }

        @Test
        void should_create_pages() {
            var pages = new HashMap<String, PageCRD>();
            var folder = getMarkdownsFolderPage();
            pages.put("markdowns-folder", folder);

            var markdown = getMarkdownPage(folder);
            pages.put("markdown", markdown);

            when(validationDomainService.validateAndSanitizeForUpdate(any(), anyString(), anyBoolean())).thenAnswer(call ->
                call.getArgument(0)
            );

            useCase.execute(new ImportApiCRDUseCase.Input(AUDIT_INFO, aCRD().pages(pages).build()));

            assertThat(pageCrudService.storage())
                .hasSize(2)
                .extracting(Page::getId, Page::getCrossId, Page::getName)
                .containsExactly(
                    tuple(markdown.getId(), markdown.getCrossId(), markdown.getName()),
                    tuple(folder.getId(), folder.getCrossId(), folder.getName())
                );
        }

        @Test
        void should_create_pages_native_api() {
            var pages = new HashMap<String, PageCRD>();
            var folder = getMarkdownsFolderPage();
            pages.put("markdowns-folder", folder);

            var markdown = getMarkdownPage(folder);
            pages.put("markdown", markdown);

            when(validationDomainService.validateAndSanitizeForUpdate(any(), anyString(), anyBoolean())).thenAnswer(call ->
                call.getArgument(0)
            );

            useCase.execute(new ImportApiCRDUseCase.Input(AUDIT_INFO, aNativeApiCRD().pages(pages).build()));

            assertThat(pageCrudService.storage())
                .hasSize(2)
                .extracting(Page::getId, Page::getCrossId, Page::getName)
                .containsExactly(
                    tuple(markdown.getId(), markdown.getCrossId(), markdown.getName()),
                    tuple(folder.getId(), folder.getCrossId(), folder.getName())
                );
        }

        @Test
        void should_throw_when_page_parent_is_not_a_folder() {
            var markdownParent = PageCRD.builder()
                .id("markdown-parent-id")
                .hrid("markdown-parent")
                .name("markdown-parent")
                .type(PageCRD.Type.MARKDOWN)
                .content("I am not a folder")
                .visibility(PageCRD.Visibility.PUBLIC)
                .build();

            var child = PageCRD.builder()
                .id("child-page-id")
                .hrid("child-page")
                .name("child-page")
                .type(PageCRD.Type.MARKDOWN)
                .parentId("markdown-parent-id")
                .content("I have a bad parent")
                .visibility(PageCRD.Visibility.PUBLIC)
                .build();

            var pages = new HashMap<String, PageCRD>();
            pages.put("markdown-parent", markdownParent);
            pages.put("child-page", child);

            when(validationDomainService.validateAndSanitizeForUpdate(any(), anyString(), anyBoolean())).thenAnswer(call ->
                call.getArgument(0)
            );

            var throwable = catchThrowable(() -> useCase.execute(new ImportApiCRDUseCase.Input(AUDIT_INFO, aCRD().pages(pages).build())));

            assertThat(throwable)
                .isInstanceOf(ValidationDomainException.class)
                .hasMessageContaining(new InvalidPageParentException("markdown-parent-id").getMessage());
        }

        @Test
        void should_reject_a_page_id_of_another_api() {
            pageCrudService.initWith(List.of(aStoredPage("foreign-page-id", "other-api-id", Page.ReferenceType.API)));
            givenPagesPassValidation();

            var pages = Map.of("markdown", aMarkdownPageCRD("foreign-page-id", null));
            var throwable = catchThrowable(() -> useCase.execute(new ImportApiCRDUseCase.Input(AUDIT_INFO, aCRD().pages(pages).build())));

            assertThat(throwable).isInstanceOf(ValidationDomainException.class);
            assertThat(apiCrudService.storage()).isEmpty();
            assertThat(pageCrudService.storage()).containsExactly(aStoredPage("foreign-page-id", "other-api-id", Page.ReferenceType.API));
        }

        @Test
        void should_not_attach_a_group_of_another_environment() {
            groupQueryService.initWith(
                List.of(Group.builder().id("other-environment-group-id").environmentId("other-environment-id").build())
            );

            var result = useCase.execute(
                new ImportApiCRDUseCase.Input(AUDIT_INFO, aCRD().groups(Set.of("other-environment-group-id")).build())
            );

            assertThat(apiCrudService.get(API_ID).getGroups()).doesNotContain("other-environment-group-id");
            assertThat(result.status().getErrors().warning()).containsExactly(
                "Group [other-environment-group-id] could not be found in environment [environment-id]"
            );
        }

        @Test
        void should_handle_null_pages() {
            useCase.execute(new ImportApiCRDUseCase.Input(AUDIT_INFO, aCRD().pages(null).build()));

            assertThat(pageCrudService.storage()).isEmpty();
        }

        @Test
        void should_handle_empty_members() {
            useCase.execute(new ImportApiCRDUseCase.Input(AUDIT_INFO, aCRD().members(new LinkedHashSet<>()).build()));

            assertThat(crdMembersDomainService.getApiMembers(API_ID)).isEmpty();
        }

        @Test
        void should_create_notification() {
            when(validationDomainService.validateAndSanitizeForUpdate(any(), anyString(), anyBoolean())).thenAnswer(call ->
                call.getArgument(0)
            );

            PortalNotificationConfigEntity notification = new PortalNotificationConfigEntity();
            notification.setReferenceId(API_ID);
            notification.setHooks(List.of());
            notification.setGroups(List.of());
            notification.setConfigType(NotificationConfigType.PORTAL);
            useCase.execute(new ImportApiCRDUseCase.Input(AUDIT_INFO, aCRD().consoleNotificationConfiguration(notification).build()));

            verify(notificationCRDService, atMostOnce()).syncApiPortalNotifications(API_ID, ACTOR_USER_ID, notification);
        }

        @Test
        void should_start_the_api() {
            when(updateApiDomainService.update(eq(API_ID), any(ApiCRDSpec.class), eq(AUDIT_INFO))).thenReturn(expectedApiV4Proxy());

            useCase.execute(
                new ImportApiCRDUseCase.Input(
                    AUDIT_INFO,
                    aCRD().definitionContext(DefinitionContext.builder().origin("KUBERNETES").syncFrom("MANAGEMENT").build()).build()
                )
            );

            verify(apiStateDomainService, times(1)).start(argThat(api -> API_ID.equals(api.getId())), any());
        }

        @Test
        void should_start_the_native_api() {
            when(updateApiDomainService.update(eq(API_ID), any(ApiCRDSpec.class), eq(AUDIT_INFO))).thenReturn(expectedNativeApi());

            useCase.execute(
                new ImportApiCRDUseCase.Input(
                    AUDIT_INFO,
                    aNativeApiCRD()
                        .definitionContext(DefinitionContext.builder().origin("KUBERNETES").syncFrom("MANAGEMENT").build())
                        .build()
                )
            );

            verify(apiStateDomainService, times(1)).start(argThat(api -> API_ID.equals(api.getId())), any());
        }

        @Test
        void should_not_start_the_api_with_no_plan() {
            when(updateApiDomainService.update(eq(API_ID), any(ApiCRDSpec.class), eq(AUDIT_INFO))).thenReturn(expectedApiV4Proxy());

            useCase.execute(
                new ImportApiCRDUseCase.Input(
                    AUDIT_INFO,
                    aCRD()
                        .plans(Map.of())
                        .definitionContext(DefinitionContext.builder().origin("KUBERNETES").syncFrom("MANAGEMENT").build())
                        .build()
                )
            );

            verify(apiStateDomainService, never()).start(argThat(api -> API_ID.equals(api.getId())), any());
        }

        @Test
        void should_not_start_the_native_api_with_no_plan() {
            when(updateApiDomainService.update(eq(API_ID), any(ApiCRDSpec.class), eq(AUDIT_INFO))).thenReturn(expectedNativeApi());

            useCase.execute(
                new ImportApiCRDUseCase.Input(
                    AUDIT_INFO,
                    aNativeApiCRD()
                        .plans(Map.of())
                        .definitionContext(DefinitionContext.builder().origin("KUBERNETES").syncFrom("MANAGEMENT").build())
                        .build()
                )
            );

            verify(apiStateDomainService, never()).start(argThat(api -> API_ID.equals(api.getId())), any());
        }

        @Test
        void should_not_stop_the_api_on_creation() {
            when(updateApiDomainService.update(eq(API_ID), any(ApiCRDSpec.class), eq(AUDIT_INFO))).thenReturn(expectedApiV4Proxy());

            useCase.execute(
                new ImportApiCRDUseCase.Input(
                    AUDIT_INFO,
                    aCRD()
                        .state("STOPPED")
                        .definitionContext(DefinitionContext.builder().origin("KUBERNETES").syncFrom("MANAGEMENT").build())
                        .build()
                )
            );

            verify(apiStateDomainService, never()).stop(argThat(api -> API_ID.equals(api.getId())), any());
            verify(apiStateDomainService, never()).start(argThat(api -> API_ID.equals(api.getId())), any());
            verify(apiStateDomainService, never()).deploy(argThat(api -> API_ID.equals(api.getId())), eq("Updated by GKO"), any());
        }

        @Test
        void should_not_stop_the_native_api_on_creation() {
            when(updateApiDomainService.update(eq(API_ID), any(ApiCRDSpec.class), eq(AUDIT_INFO))).thenReturn(expectedNativeApi());

            useCase.execute(
                new ImportApiCRDUseCase.Input(
                    AUDIT_INFO,
                    aNativeApiCRD()
                        .state("STOPPED")
                        .definitionContext(DefinitionContext.builder().origin("KUBERNETES").syncFrom("MANAGEMENT").build())
                        .build()
                )
            );

            verify(apiStateDomainService, never()).stop(argThat(api -> API_ID.equals(api.getId())), any());
            verify(apiStateDomainService, never()).start(argThat(api -> API_ID.equals(api.getId())), any());
            verify(apiStateDomainService, never()).deploy(argThat(api -> API_ID.equals(api.getId())), eq("Updated by GKO"), any());
        }

        @Test
        void should_not_stop_the_api_with_no_plan() {
            when(updateApiDomainService.update(eq(API_ID), any(ApiCRDSpec.class), eq(AUDIT_INFO))).thenReturn(expectedApiV4Proxy());

            useCase.execute(
                new ImportApiCRDUseCase.Input(
                    AUDIT_INFO,
                    aCRD()
                        .plans(Map.of())
                        .state("STOPPED")
                        .definitionContext(DefinitionContext.builder().origin("KUBERNETES").syncFrom("MANAGEMENT").build())
                        .build()
                )
            );

            verify(apiStateDomainService, never()).stop(argThat(api -> API_ID.equals(api.getId())), any());
        }

        @Test
        void should_not_stop_the_native_api_with_no_plan() {
            when(updateApiDomainService.update(eq(API_ID), any(ApiCRDSpec.class), eq(AUDIT_INFO))).thenReturn(expectedNativeApi());

            useCase.execute(
                new ImportApiCRDUseCase.Input(
                    AUDIT_INFO,
                    aNativeApiCRD()
                        .plans(Map.of())
                        .state("STOPPED")
                        .definitionContext(DefinitionContext.builder().origin("KUBERNETES").syncFrom("MANAGEMENT").build())
                        .build()
                )
            );

            verify(apiStateDomainService, never()).stop(argThat(api -> API_ID.equals(api.getId())), any());
        }

        @Test
        void should_not_deploy_the_api() {
            when(updateApiDomainService.update(eq(API_ID), any(ApiCRDSpec.class), eq(AUDIT_INFO))).thenReturn(expectedApiV4Proxy());

            useCase.execute(
                new ImportApiCRDUseCase.Input(
                    AUDIT_INFO,
                    aCRD().definitionContext(DefinitionContext.builder().origin("KUBERNETES").syncFrom("KUBERNETES").build()).build()
                )
            );

            verify(apiStateDomainService, never()).start(argThat(api -> API_ID.equals(api.getId())), eq(AUDIT_INFO));

            verify(apiStateDomainService, never()).stop(argThat(api -> API_ID.equals(api.getId())), eq(AUDIT_INFO));
        }

        @Test
        void should_not_deploy_the_native_api() {
            when(updateApiDomainService.update(eq(API_ID), any(ApiCRDSpec.class), eq(AUDIT_INFO))).thenReturn(expectedNativeApi());

            useCase.execute(
                new ImportApiCRDUseCase.Input(
                    AUDIT_INFO,
                    aNativeApiCRD()
                        .definitionContext(DefinitionContext.builder().origin("KUBERNETES").syncFrom("KUBERNETES").build())
                        .build()
                )
            );

            verify(apiStateDomainService, never()).start(argThat(api -> API_ID.equals(api.getId())), eq(AUDIT_INFO));

            verify(apiStateDomainService, never()).stop(argThat(api -> API_ID.equals(api.getId())), eq(AUDIT_INFO));
        }
    }

    @Nested
    class Update {

        private static final Api API_PROXY_V4 = aProxyApiV4()
            .toBuilder()
            .id(API_ID)
            .environmentId(ENVIRONMENT_ID)
            .crossId(API_CROSS_ID)
            .build();

        private static final Api NATIVE_API = aNativeApi()
            .toBuilder()
            .id(API_ID)
            .environmentId(ENVIRONMENT_ID)
            .crossId(API_CROSS_ID)
            .build();

        private static final Plan KEYLESS = PlanFixtures.HttpV4.aKeyless().toBuilder().referenceId(API_ID).build().setPlanTags(Set.of(TAG));
        private static final Plan NATIVE_KEYLESS = PlanFixtures.NativeV4.aKeyless()
            .toBuilder()
            .referenceId(API_ID)
            .build()
            .setPlanTags(Set.of(TAG));
        private static final Plan API_KEY = PlanFixtures.HttpV4.anApiKey().toBuilder().referenceId(API_ID).build().setPlanTags(Set.of(TAG));
        private static final Plan NATIVE_API_KEY = PlanFixtures.NativeV4.anApiKey()
            .toBuilder()
            .referenceId(API_ID)
            .build()
            .setPlanTags(Set.of(TAG));

        @BeforeEach
        void setUp() {
            // TODO fake update API for now until we get rid of Legacy
            when(updateApiDomainService.update(any(), any(), any())).thenAnswer(invocation -> API_PROXY_V4);
            planQueryService.reset();
        }

        @Test
        void should_return_CRD_status() {
            givenExistingApi();
            givenExistingPlans(List.of(KEYLESS));

            var result = useCase.execute(
                new ImportApiCRDUseCase.Input(
                    AUDIT_INFO,
                    aCRD()
                        .plans(
                            Map.of(
                                "keyless-key",
                                PlanCRD.builder()
                                    .id(KEYLESS.getId())
                                    .name(KEYLESS.getName())
                                    .security(KEYLESS.getPlanSecurity())
                                    .mode(KEYLESS.getPlanMode())
                                    .validation(KEYLESS.getValidation())
                                    .status(KEYLESS.getPlanStatus())
                                    .type(KEYLESS.getType())
                                    .flows(List.of(FlowFixtures.aSimpleFlowV4().toBuilder().name("keyless-flow").build()))
                                    .build(),
                                "apikey-key",
                                PlanCRD.builder()
                                    .id(APIKEY_PLAN_ID)
                                    .name("API Key")
                                    .security(PlanSecurity.builder().type("API_KEY").build())
                                    .mode(PlanMode.STANDARD)
                                    .validation(Plan.PlanValidationType.AUTO)
                                    .status(PlanStatus.STAGING)
                                    .type(Plan.PlanType.API)
                                    .flows(List.of(FlowFixtures.aSimpleFlowV4().toBuilder().name("apikey-flow").build()))
                                    .build()
                            )
                        )
                        .build()
                )
            );

            assertThat(result.status()).isEqualTo(
                ApiCRDStatus.builder()
                    .id(API_ID)
                    .crossId(API_CROSS_ID)
                    .environmentId(ENVIRONMENT_ID)
                    .organizationId(ORGANIZATION_ID)
                    .state("STARTED")
                    .plans(Map.of("keyless-key", KEYLESS.getId(), "apikey-key", APIKEY_PLAN_ID))
                    .errors(
                        ApiCRDStatus.Errors.builder()
                            .severe(List.of())
                            .warning(List.of("Group [non-existing-group] could not be found in environment [environment-id]"))
                            .build()
                    )
                    .build()
            );
        }

        @Test
        void should_keep_existing_groups_when_ignoring_groups() {
            apiQueryService.initWith(List.of(API_PROXY_V4.toBuilder().groups(Set.of(GROUP_ID_2)).build()));
            givenExistingPlans(List.of(KEYLESS));

            var result = useCase.execute(new ImportApiCRDUseCase.Input(AUDIT_INFO, aCRD().ignoreGroups(true).build()));

            var spec = org.mockito.ArgumentCaptor.forClass(ApiCRDSpec.class);
            verify(updateApiDomainService).update(eq(API_ID), spec.capture(), any());
            SoftAssertions.assertSoftly(soft -> {
                soft.assertThat(spec.getValue().getGroups()).containsExactly(GROUP_ID_2);
                soft.assertThat(result.status().getErrors().warning()).isEmpty();
            });
        }

        @Test
        void should_apply_spec_groups_when_not_ignoring_groups() {
            apiQueryService.initWith(List.of(API_PROXY_V4.toBuilder().groups(Set.of(GROUP_ID_2)).build()));
            givenExistingPlans(List.of(KEYLESS));

            useCase.execute(new ImportApiCRDUseCase.Input(AUDIT_INFO, aCRD().build()));

            var spec = org.mockito.ArgumentCaptor.forClass(ApiCRDSpec.class);
            verify(updateApiDomainService).update(eq(API_ID), spec.capture(), any());
            assertThat(spec.getValue().getGroups()).containsExactlyInAnyOrder(GROUP_ID_1, GROUP_ID_2, DEFAULT_GROUP);
        }

        @Test
        void should_reject_making_an_encrypted_property_plain() {
            var existing = API_PROXY_V4.toBuilder()
                .apiDefinitionValue(
                    API_PROXY_V4.getApiDefinitionHttpV4()
                        .toBuilder()
                        .properties(List.of(Property.builder().key("prop-key").value("ciphertext").encrypted(true).build()))
                        .build()
                )
                .build();
            apiQueryService.initWith(List.of(existing));

            var throwable = catchThrowable(() ->
                useCase.execute(
                    new ImportApiCRDUseCase.Input(
                        AUDIT_INFO,
                        aCRD().properties(List.of(EncryptableProperty.builder().key("prop-key").value("ciphertext").build())).build()
                    )
                )
            );

            assertThat(throwable).isInstanceOf(ApiPropertyEncryptedToPlainException.class);
            verify(updateApiDomainService, never()).update(any(), any(), any());
        }

        @Test
        void should_write_nothing_when_the_members_update_is_refused() {
            givenExistingApi();
            givenExistingPlans(List.of(KEYLESS, API_KEY));
            var application = givenExistingApplication(anApplicationEntity());
            givenExistingSubscriptions(
                aSubscription()
                    .toBuilder()
                    .id("sub1")
                    .apiId(API_ID)
                    .applicationId(application.getId())
                    .planId(API_KEY.getId())
                    .status(SubscriptionEntity.Status.ACCEPTED)
                    .build()
            );
            crdMembersDomainService.denyApiMembersUpdate(API_ID);

            var throwable = catchThrowable(() ->
                useCase.execute(
                    new ImportApiCRDUseCase.Input(
                        AUDIT_INFO,
                        aCRD().state("STARTED").plans(Map.of("keyless-key", PlanAdapter.INSTANCE.toCRD(KEYLESS))).build()
                    )
                )
            );

            assertThat(throwable).isInstanceOf(ForbiddenAccessException.class);
            verify(updateApiDomainService, never()).update(any(), any(), any());
            verifyNoInteractions(apiStateDomainService);
            assertThat(planCrudService.storage()).extracting(Plan::getId).containsExactlyInAnyOrder(KEYLESS.getId(), API_KEY.getId());
            assertThat(subscriptionCrudService.storage())
                .extracting(SubscriptionEntity::getId, SubscriptionEntity::getStatus)
                .containsExactly(tuple("sub1", SubscriptionEntity.Status.ACCEPTED));
            assertThat(crdMembersDomainService.getApiMembers(API_ID)).isEmpty();
        }

        @Test
        void should_reject_a_body_id_that_differs_from_the_existing_api() {
            var otherApi = NATIVE_API.toBuilder().id("other-api-id").crossId("other-cross-id").name("other-api").build();
            apiQueryService.initWith(List.of(NATIVE_API, otherApi));

            var throwable = catchThrowable(() ->
                useCase.execute(new ImportApiCRDUseCase.Input(AUDIT_INFO, aNativeApiCRD().id(otherApi.getId()).name("renamed").build()))
            );

            assertThat(throwable).isInstanceOf(ValidationDomainException.class);
            assertThat(apiCrudService.get(otherApi.getId()).getName()).isEqualTo("other-api");
            assertThat(apiCrudService.get(API_ID).getName()).isEqualTo(NATIVE_API.getName());
            verifyNoInteractions(apiStateDomainService);
        }

        @Test
        void should_update_the_api_named_by_the_id_when_the_spec_has_no_cross_id() {
            // Stored first, so a lookup by a null cross id finds it instead of the API the id names
            var apiWithoutCrossId = API_PROXY_V4.toBuilder().id("api-without-cross-id").crossId(null).name("without-cross-id").build();
            apiQueryService.initWith(List.of(apiWithoutCrossId, managedByAutomation(API_PROXY_V4)));
            givenExistingPlans(List.of(KEYLESS));

            var throwable = catchThrowable(() -> useCase.execute(new ImportApiCRDUseCase.Input(AUDIT_INFO, aCRD().crossId(null).build())));

            assertThat(throwable).isNull();
            verify(updateApiDomainService).update(eq(API_ID), any(), any());
            assertThat(apiCrudService.get(apiWithoutCrossId.getId())).isEqualTo(apiWithoutCrossId);
        }

        @Test
        void should_leave_an_api_created_in_the_console_alone_when_the_spec_has_no_cross_id() {
            apiQueryService.initWith(List.of(API_PROXY_V4));
            var consolePlan = KEYLESS.toBuilder().id("console-plan").build();
            givenExistingPlans(List.of(consolePlan));

            var throwable = catchThrowable(() -> useCase.execute(new ImportApiCRDUseCase.Input(AUDIT_INFO, aCRD().crossId(null).build())));

            assertThat(throwable)
                .isInstanceOf(ValidationDomainException.class)
                .hasMessageContaining(API_ID)
                .hasMessageContaining("[management]");
            assertThat(apiCrudService.get(API_ID)).isEqualTo(API_PROXY_V4);
            assertThat(planCrudService.storage()).containsExactly(consolePlan);
            verifyNoInteractions(updateApiDomainService, apiStateDomainService);
        }

        private static Api managedByAutomation(Api api) {
            return api
                .toBuilder()
                .originContext(
                    new OriginContext.Kubernetes(OriginContext.Kubernetes.Mode.FULLY_MANAGED, OriginContext.Origin.KUBERNETES.name())
                )
                .build();
        }

        @Test
        void should_keep_the_stored_state_when_the_spec_has_no_state() {
            var stoppedApi = API_PROXY_V4.toBuilder().lifecycleState(Api.LifecycleState.STOPPED).build();
            apiQueryService.initWith(List.of(stoppedApi));
            givenExistingPlans(List.of(KEYLESS));
            when(updateApiDomainService.update(any(), any(), any())).thenReturn(stoppedApi);

            var throwable = catchThrowable(() -> useCase.execute(new ImportApiCRDUseCase.Input(AUDIT_INFO, aCRD().state(null).build())));

            assertThat(throwable).isNull();
            assertThat(apiCrudService.get(API_ID).getLifecycleState()).isEqualTo(Api.LifecycleState.STOPPED);
            verify(apiStateDomainService, never()).start(any(), any());
            verify(apiStateDomainService, never()).stop(any(), any());
        }

        @Test
        void should_keep_a_stored_started_state_when_the_spec_has_no_state() {
            var startedApi = API_PROXY_V4.toBuilder().lifecycleState(Api.LifecycleState.STARTED).build();
            apiQueryService.initWith(List.of(startedApi));
            givenExistingPlans(List.of(KEYLESS));
            when(updateApiDomainService.update(any(), any(), any())).thenReturn(startedApi);

            var throwable = catchThrowable(() -> useCase.execute(new ImportApiCRDUseCase.Input(AUDIT_INFO, aCRD().state(null).build())));

            assertThat(throwable).isNull();
            assertThat(apiCrudService.get(API_ID).getLifecycleState()).isEqualTo(Api.LifecycleState.STARTED);
            verify(apiStateDomainService, never()).start(any(), any());
            verify(apiStateDomainService, never()).stop(any(), any());
        }

        @Test
        void should_deploy_a_stored_started_api_when_the_spec_has_no_state() {
            var startedApi = API_PROXY_V4.toBuilder().lifecycleState(Api.LifecycleState.STARTED).build();
            apiQueryService.initWith(List.of(startedApi));
            givenExistingPlans(List.of(KEYLESS));
            when(updateApiDomainService.update(any(), any(), any())).thenReturn(startedApi);

            useCase.execute(
                new ImportApiCRDUseCase.Input(
                    AUDIT_INFO,
                    aCRD()
                        .state(null)
                        .definitionContext(DefinitionContext.builder().origin("KUBERNETES").syncFrom("MANAGEMENT").build())
                        .build()
                )
            );

            verify(apiStateDomainService).deploy(argThat(api -> API_ID.equals(api.getId())), eq("Updated by GKO"), eq(AUDIT_INFO));
            verify(apiStateDomainService, never()).start(any(), any());
            verify(apiStateDomainService, never()).stop(any(), any());
        }

        @Test
        void should_reject_a_plan_id_of_another_api() {
            var otherApiPlan = givenAnotherApiWithAPlan();

            var throwable = catchThrowable(() ->
                useCase.execute(new ImportApiCRDUseCase.Input(AUDIT_INFO, aCRDWithPlanId(otherApiPlan.getId())))
            );

            assertThat(throwable).isInstanceOf(ValidationDomainException.class).hasMessageContaining(otherApiPlan.getId());
            assertThat(planCrudService.storage())
                .filteredOn(plan -> plan.getId().equals(otherApiPlan.getId()))
                .containsExactly(otherApiPlan);
            verify(updateApiDomainService, never()).update(any(), any(), any());
            assertThat(auditCrudService.storage()).isEmpty();
        }

        @ParameterizedTest(name = "{0}")
        @MethodSource("io.gravitee.apim.core.api.use_case.ImportApiCRDUseCaseTest#refusalsOfTheApiValidation")
        void should_let_a_4xx_refusal_of_the_api_update_propagate_without_wrapping(String row, AbstractManagementException refusal) {
            givenExistingApi();
            givenExistingPlans(List.of(KEYLESS));
            when(updateApiDomainService.update(any(), any(), any())).thenThrow(refusal);

            var throwable = catchThrowable(() -> useCase.execute(new ImportApiCRDUseCase.Input(AUDIT_INFO, aCRD().build())));

            assertThat(throwable).isSameAs(refusal);
        }

        @Test
        void should_reject_a_jwt_plan_id_of_another_api() {
            var otherApiPlan = givenAnotherApiWithAPlan(aJwtPlan("other-api-jwt-config"));

            var throwable = catchThrowable(() ->
                useCase.execute(new ImportApiCRDUseCase.Input(AUDIT_INFO, aCRDWithPlanId(aJwtPlan("b-jwt-config"), otherApiPlan.getId())))
            );

            assertThat(throwable).isInstanceOf(ValidationDomainException.class).hasMessageContaining(otherApiPlan.getId());
            assertThat(planCrudService.storage())
                .filteredOn(plan -> plan.getId().equals(otherApiPlan.getId()))
                .singleElement()
                .satisfies(plan -> assertThat(plan.getPlanSecurity().getConfiguration()).contains("other-api-jwt-config"));
            verify(updateApiDomainService, never()).update(any(), any(), any());
            assertThat(auditCrudService.storage()).isEmpty();
        }

        @Test
        void should_accept_the_plan_ids_of_the_api_found_by_cross_id_when_the_spec_has_no_id() {
            // The spec has no id (mgmt-v2 _import/crd): only the cross id finds the API
            var apiFoundByCrossId = API_PROXY_V4.toBuilder().id("api-found-by-cross-id").build();
            apiQueryService.initWith(List.of(apiFoundByCrossId));
            var ownPlan = KEYLESS.toBuilder()
                .id("own-plan-id")
                .apiId(apiFoundByCrossId.getId())
                .referenceId(apiFoundByCrossId.getId())
                .build();
            givenExistingPlans(List.of(ownPlan));
            when(updateApiDomainService.update(any(), any(), any())).thenReturn(apiFoundByCrossId);

            var throwable = catchThrowable(() ->
                useCase.execute(new ImportApiCRDUseCase.Input(AUDIT_INFO, aCRDWithPlanId(ownPlan.getId()).toBuilder().id(null).build()))
            );

            assertThat(throwable).isNull();
            verify(updateApiDomainService).update(eq(apiFoundByCrossId.getId()), any(), any());
            assertThat(planCrudService.storage())
                .filteredOn(plan -> plan.getId().equals(ownPlan.getId()))
                .singleElement()
                .satisfies(plan -> assertThat(plan.getReferenceId()).isEqualTo(apiFoundByCrossId.getId()));
        }

        @Test
        void should_wrap_a_5xx_failure_of_the_api_update_in_a_technical_management_exception() {
            givenExistingApi();
            givenExistingPlans(List.of(KEYLESS));
            var failure = new TechnicalManagementException("boom");
            when(updateApiDomainService.update(any(), any(), any())).thenThrow(failure);

            var throwable = catchThrowable(() -> useCase.execute(new ImportApiCRDUseCase.Input(AUDIT_INFO, aCRD().build())));

            assertThat(throwable).isInstanceOf(TechnicalManagementException.class).isNotSameAs(failure).hasCause(failure);
        }

        @Test
        void should_let_domain_exceptions_propagate_without_wrapping_in_technical_management_exception() {
            givenExistingApi();
            givenExistingPlans(List.of(KEYLESS));
            var domain = new ValidationDomainException("boom");
            when(updateApiDomainService.update(any(), any(), any())).thenThrow(domain);

            var throwable = catchThrowable(() -> useCase.execute(new ImportApiCRDUseCase.Input(AUDIT_INFO, aCRD().build())));

            assertThat(throwable).isSameAs(domain);
        }

        @Test
        void should_refuse_to_turn_a_native_api_into_a_proxy_api_without_writing() {
            givenExistingNativeApi();

            var throwable = catchThrowable(() ->
                useCase.execute(new ImportApiCRDUseCase.Input(AUDIT_INFO, aCRD().plans(Map.of()).build()))
            );

            assertThat(throwable)
                .isInstanceOf(ValidationDomainException.class)
                .hasMessageContaining(new ApiTypeChangeNotAllowedException(API_ID).getMessage());
            assertThat(apiCrudService.get(API_ID)).isEqualTo(NATIVE_API);
            assertThat(auditCrudService.storage()).isEmpty();
        }

        @Test
        void should_refuse_to_turn_a_proxy_api_into_a_native_api_without_writing() {
            givenExistingApi();

            var throwable = catchThrowable(() ->
                useCase.execute(new ImportApiCRDUseCase.Input(AUDIT_INFO, aNativeApiCRD().plans(Map.of()).build()))
            );

            assertThat(throwable)
                .isInstanceOf(ValidationDomainException.class)
                .hasMessageContaining(new ApiTypeChangeNotAllowedException(API_ID).getMessage());
            verify(updateApiDomainService, never()).update(any(), any(), any());
            assertThat(apiCrudService.get(API_ID)).isEqualTo(API_PROXY_V4);
            assertThat(auditCrudService.storage()).isEmpty();
        }

        @Test
        void should_return_native_CRD_status() {
            givenExistingNativeApi();
            givenExistingPlans(List.of(NATIVE_KEYLESS));
            when(validateApiDomainService.validateAndSanitizeForUpdate(any(), any(), any(), any(), any())).thenAnswer(invocation ->
                invocation.getArgument(0)
            );

            var result = useCase.execute(
                new ImportApiCRDUseCase.Input(
                    AUDIT_INFO,
                    aNativeApiCRD()
                        .plans(
                            Map.of(
                                "keyless-key",
                                PlanCRD.builder()
                                    .id(NATIVE_KEYLESS.getId())
                                    .name(NATIVE_KEYLESS.getName())
                                    .security(NATIVE_KEYLESS.getPlanSecurity())
                                    .mode(NATIVE_KEYLESS.getPlanMode())
                                    .validation(NATIVE_KEYLESS.getValidation())
                                    .status(NATIVE_KEYLESS.getPlanStatus())
                                    .type(NATIVE_KEYLESS.getType())
                                    .flows(List.of(FlowFixtures.aNativeFlowV4().toBuilder().name("keyless-flow").build()))
                                    .build(),
                                "apikey-key",
                                PlanCRD.builder()
                                    .id(APIKEY_PLAN_ID)
                                    .name("API Key")
                                    .security(PlanSecurity.builder().type("API_KEY").build())
                                    .mode(PlanMode.STANDARD)
                                    .validation(Plan.PlanValidationType.AUTO)
                                    .status(PlanStatus.STAGING)
                                    .type(Plan.PlanType.API)
                                    .flows(List.of(FlowFixtures.aNativeFlowV4().toBuilder().name("apikey-flow").build()))
                                    .build()
                            )
                        )
                        .build()
                )
            );

            assertThat(result.status()).isEqualTo(
                ApiCRDStatus.builder()
                    .id(API_ID)
                    .crossId(API_CROSS_ID)
                    .environmentId(ENVIRONMENT_ID)
                    .organizationId(ORGANIZATION_ID)
                    .state("STARTED")
                    .plans(Map.of("keyless-key", KEYLESS.getId(), "apikey-key", APIKEY_PLAN_ID))
                    .errors(
                        ApiCRDStatus.Errors.builder()
                            .severe(List.of())
                            .warning(List.of("Group [non-existing-group] could not be found in environment [environment-id]"))
                            .build()
                    )
                    .build()
            );
        }

        @Test
        void should_return_CRD_status_with_warnings() {
            givenExistingApi();
            givenExistingPlans(List.of(KEYLESS));

            var result = useCase.execute(
                new ImportApiCRDUseCase.Input(
                    AUDIT_INFO,
                    aCRD()
                        .categories(Set.of("unknown-category"))
                        .plans(
                            Map.of(
                                "keyless-key",
                                PlanCRD.builder()
                                    .id(KEYLESS.getId())
                                    .name(KEYLESS.getName())
                                    .security(KEYLESS.getPlanSecurity())
                                    .mode(KEYLESS.getPlanMode())
                                    .validation(KEYLESS.getValidation())
                                    .status(KEYLESS.getPlanStatus())
                                    .type(KEYLESS.getType())
                                    .flows(List.of(FlowFixtures.aSimpleFlowV4().toBuilder().name("keyless-flow").build()))
                                    .build(),
                                "apikey-key",
                                PlanCRD.builder()
                                    .id(APIKEY_PLAN_ID)
                                    .name("API Key")
                                    .security(PlanSecurity.builder().type("API_KEY").build())
                                    .mode(PlanMode.STANDARD)
                                    .validation(Plan.PlanValidationType.AUTO)
                                    .status(PlanStatus.STAGING)
                                    .type(Plan.PlanType.API)
                                    .flows(List.of(FlowFixtures.aSimpleFlowV4().toBuilder().name("apikey-flow").build()))
                                    .build()
                            )
                        )
                        .build()
                )
            );

            assertThat(result.status()).isEqualTo(
                ApiCRDStatus.builder()
                    .id(API_ID)
                    .crossId(API_CROSS_ID)
                    .environmentId(ENVIRONMENT_ID)
                    .organizationId(ORGANIZATION_ID)
                    .state("STARTED")
                    .plans(Map.of("keyless-key", KEYLESS.getId(), "apikey-key", APIKEY_PLAN_ID))
                    .errors(
                        ApiCRDStatus.Errors.builder()
                            .severe(List.of())
                            .warning(
                                List.of(
                                    "Group [non-existing-group] could not be found in environment [environment-id]",
                                    "category [unknown-category] is not defined in environment [environment-id]"
                                )
                            )
                            .build()
                    )
                    .build()
            );
        }

        @Test
        void should_return_native_CRD_status_with_warnings() {
            givenExistingNativeApi();
            givenExistingPlans(List.of(NATIVE_KEYLESS));
            when(validateApiDomainService.validateAndSanitizeForUpdate(any(), any(), any(), any(), any())).thenAnswer(invocation ->
                invocation.getArgument(0)
            );

            var result = useCase.execute(
                new ImportApiCRDUseCase.Input(
                    AUDIT_INFO,
                    aNativeApiCRD()
                        .categories(Set.of("unknown-category"))
                        .plans(
                            Map.of(
                                "keyless-key",
                                PlanCRD.builder()
                                    .id(NATIVE_KEYLESS.getId())
                                    .name(NATIVE_KEYLESS.getName())
                                    .security(NATIVE_KEYLESS.getPlanSecurity())
                                    .mode(NATIVE_KEYLESS.getPlanMode())
                                    .validation(NATIVE_KEYLESS.getValidation())
                                    .status(NATIVE_KEYLESS.getPlanStatus())
                                    .type(NATIVE_KEYLESS.getType())
                                    .flows(List.of(FlowFixtures.aNativeFlowV4().toBuilder().name("keyless-flow").build()))
                                    .build(),
                                "apikey-key",
                                PlanCRD.builder()
                                    .id(APIKEY_PLAN_ID)
                                    .name("API Key")
                                    .security(PlanSecurity.builder().type("API_KEY").build())
                                    .mode(PlanMode.STANDARD)
                                    .validation(Plan.PlanValidationType.AUTO)
                                    .status(PlanStatus.STAGING)
                                    .type(Plan.PlanType.API)
                                    .flows(List.of(FlowFixtures.aNativeFlowV4().toBuilder().name("apikey-flow").build()))
                                    .build()
                            )
                        )
                        .build()
                )
            );

            assertThat(result.status()).isEqualTo(
                ApiCRDStatus.builder()
                    .id(API_ID)
                    .crossId(API_CROSS_ID)
                    .environmentId(ENVIRONMENT_ID)
                    .organizationId(ORGANIZATION_ID)
                    .state("STARTED")
                    .plans(Map.of("keyless-key", KEYLESS.getId(), "apikey-key", APIKEY_PLAN_ID))
                    .errors(
                        ApiCRDStatus.Errors.builder()
                            .severe(List.of())
                            .warning(
                                List.of(
                                    "Group [non-existing-group] could not be found in environment [environment-id]",
                                    "category [unknown-category] is not defined in environment [environment-id]"
                                )
                            )
                            .build()
                    )
                    .build()
            );
        }

        @Test
        void should_create_new_plans() {
            givenExistingApi();
            givenExistingPlans(List.of(KEYLESS));

            useCase.execute(
                new ImportApiCRDUseCase.Input(
                    AUDIT_INFO,
                    aCRD()
                        .plans(
                            Map.of(
                                "keyless-key",
                                PlanCRD.builder()
                                    .id(KEYLESS.getId())
                                    .name(KEYLESS.getName())
                                    .security(KEYLESS.getPlanSecurity())
                                    .mode(KEYLESS.getPlanMode())
                                    .validation(KEYLESS.getValidation())
                                    .status(KEYLESS.getPlanStatus())
                                    .type(KEYLESS.getType())
                                    .flows(List.of((Flow) FlowFixtures.aSimpleFlowV4().toBuilder().name("keyless-flow").build()))
                                    .build(),
                                "apikey-key",
                                PlanCRD.builder()
                                    .id(APIKEY_PLAN_ID)
                                    .name("API Key")
                                    .security(PlanSecurity.builder().type("API_KEY").build())
                                    .mode(PlanMode.STANDARD)
                                    .validation(Plan.PlanValidationType.AUTO)
                                    .status(PlanStatus.STAGING)
                                    .type(Plan.PlanType.API)
                                    .flows(List.of(FlowFixtures.aSimpleFlowV4().toBuilder().name("apikey-flow").build()))
                                    .build()
                            )
                        )
                        .build()
                )
            );

            // Then
            assertThat(planCrudService.storage())
                .hasSize(2)
                .extracting(Plan::getId, Plan::getName)
                .containsExactly(tuple("keyless", "Keyless"), tuple(APIKEY_PLAN_ID, "API Key"));

            assertThat(flowCrudService.storage()).extracting(AbstractFlow::getName).contains("apikey-flow");
        }

        @Test
        void should_create_new_plans_native_api() {
            givenExistingNativeApi();
            givenExistingPlans(List.of(NATIVE_KEYLESS));
            when(validateApiDomainService.validateAndSanitizeForUpdate(any(), any(), any(), any(), any())).thenAnswer(invocation ->
                invocation.getArgument(0)
            );

            useCase.execute(
                new ImportApiCRDUseCase.Input(
                    AUDIT_INFO,
                    aNativeApiCRD()
                        .plans(
                            Map.of(
                                "keyless-key",
                                PlanCRD.builder()
                                    .id(NATIVE_KEYLESS.getId())
                                    .name(NATIVE_KEYLESS.getName())
                                    .security(NATIVE_KEYLESS.getPlanSecurity())
                                    .mode(NATIVE_KEYLESS.getPlanMode())
                                    .validation(NATIVE_KEYLESS.getValidation())
                                    .status(NATIVE_KEYLESS.getPlanStatus())
                                    .type(NATIVE_KEYLESS.getType())
                                    .flows(List.of(FlowFixtures.aNativeFlowV4().toBuilder().name("keyless-flow").build()))
                                    .build(),
                                "apikey-key",
                                PlanCRD.builder()
                                    .id(APIKEY_PLAN_ID)
                                    .name("API Key")
                                    .security(PlanSecurity.builder().type("API_KEY").build())
                                    .mode(PlanMode.STANDARD)
                                    .validation(Plan.PlanValidationType.AUTO)
                                    .status(PlanStatus.STAGING)
                                    .type(Plan.PlanType.API)
                                    .flows(List.of(FlowFixtures.aNativeFlowV4().toBuilder().name("apikey-flow").build()))
                                    .build()
                            )
                        )
                        .build()
                )
            );

            // Then
            assertThat(planCrudService.storage())
                .hasSize(2)
                .extracting(Plan::getId, Plan::getName)
                .containsExactly(tuple("keyless", "Keyless"), tuple(APIKEY_PLAN_ID, "API Key"));

            assertThat(flowCrudService.storage()).extracting(AbstractFlow::getName).contains("apikey-flow");
        }

        @Test
        void should_update_existing_plans() {
            // Given
            givenExistingApi();
            givenExistingPlans(List.of(KEYLESS));

            // When
            useCase.execute(
                new ImportApiCRDUseCase.Input(
                    AUDIT_INFO,
                    aCRD()
                        .plans(
                            Map.of(
                                "keyless-key",
                                PlanAdapter.INSTANCE.toCRD(KEYLESS)
                                    .toBuilder()
                                    .name("Updated Keyless")
                                    .description("Updated description")
                                    .flows(List.of(FlowFixtures.aSimpleFlowV4().toBuilder().name("updated flow").build()))
                                    .build()
                            )
                        )
                        .build()
                )
            );

            // Then
            assertThat(planCrudService.storage())
                .hasSize(1)
                .extracting(Plan::getId, Plan::getName, Plan::getDescription)
                .containsExactly(tuple("keyless", "Updated Keyless", "Updated description"));
            assertThat(flowCrudService.storage()).extracting(AbstractFlow::getName).containsExactly("updated flow");
        }

        @Test
        void should_update_existing_plans_native_api() {
            // Given
            givenExistingNativeApi();
            givenExistingPlans(List.of(NATIVE_KEYLESS));
            when(validateApiDomainService.validateAndSanitizeForUpdate(any(), any(), any(), any(), any())).thenAnswer(invocation ->
                invocation.getArgument(0)
            );

            // When
            useCase.execute(
                new ImportApiCRDUseCase.Input(
                    AUDIT_INFO,
                    aNativeApiCRD()
                        .plans(
                            Map.of(
                                "keyless-key",
                                PlanAdapter.INSTANCE.toCRD(NATIVE_KEYLESS)
                                    .toBuilder()
                                    .name("Updated Keyless")
                                    .description("Updated description")
                                    .flows(List.of(FlowFixtures.aNativeFlowV4().toBuilder().name("updated flow").build()))
                                    .build()
                            )
                        )
                        .build()
                )
            );

            // Then
            assertThat(planCrudService.storage())
                .hasSize(1)
                .extracting(Plan::getId, Plan::getName, Plan::getDescription)
                .containsExactly(tuple("keyless", "Updated Keyless", "Updated description"));
            assertThat(flowCrudService.storage()).extracting(AbstractFlow::getName).containsExactly("updated flow");
        }

        @Test
        void should_delete_existing_plans_not_present_in_crd_anymore() {
            givenExistingApi();
            givenExistingPlans(List.of(KEYLESS, API_KEY));

            useCase.execute(
                new ImportApiCRDUseCase.Input(AUDIT_INFO, aCRD().plans(Map.of("keyless-key", PlanAdapter.INSTANCE.toCRD(KEYLESS))).build())
            );

            assertThat(planCrudService.storage()).hasSize(1).extracting(Plan::getId).containsExactly("keyless");
        }

        @Test
        void should_delete_existing_plans_not_present_in_native_crd_anymore() {
            givenExistingNativeApi();
            givenExistingPlans(List.of(NATIVE_KEYLESS, NATIVE_API_KEY));
            when(validateApiDomainService.validateAndSanitizeForUpdate(any(), any(), any(), any(), any())).thenAnswer(invocation ->
                invocation.getArgument(0)
            );

            useCase.execute(
                new ImportApiCRDUseCase.Input(
                    AUDIT_INFO,
                    aNativeApiCRD().plans(Map.of("keyless-key", PlanAdapter.INSTANCE.toCRD(NATIVE_KEYLESS))).build()
                )
            );

            assertThat(planCrudService.storage()).hasSize(1).extracting(Plan::getId).containsExactly("keyless");
        }

        @Test
        void should_close_any_active_subscriptions_before_deleting_plans() {
            givenExistingApi();
            givenExistingPlans(List.of(KEYLESS, API_KEY));

            var application = givenExistingApplication(anApplicationEntity());

            givenExistingSubscriptions(
                aSubscription()
                    .toBuilder()
                    .id("sub1")
                    .apiId(API_ID)
                    .applicationId(application.getId())
                    .planId(API_KEY.getId())
                    .status(SubscriptionEntity.Status.ACCEPTED)
                    .build(),
                aSubscription()
                    .toBuilder()
                    .id("sub2")
                    .apiId(API_ID)
                    .applicationId(application.getId())
                    .planId(API_KEY.getId())
                    .status(SubscriptionEntity.Status.PENDING)
                    .build(),
                aSubscription()
                    .toBuilder()
                    .id("sub3")
                    .apiId(API_ID)
                    .applicationId(application.getId())
                    .planId(API_KEY.getId())
                    .status(SubscriptionEntity.Status.PAUSED)
                    .build()
            );

            // When
            useCase.execute(
                new ImportApiCRDUseCase.Input(AUDIT_INFO, aCRD().plans(Map.of("keyless-key", PlanAdapter.INSTANCE.toCRD(KEYLESS))).build())
            );

            // Then
            assertThat(planCrudService.storage()).hasSize(1).extracting(Plan::getId).containsExactly("keyless");
            assertThat(subscriptionCrudService.storage())
                .extracting(SubscriptionEntity::getId, SubscriptionEntity::getStatus)
                .containsExactly(
                    tuple("sub1", SubscriptionEntity.Status.CLOSED),
                    tuple("sub2", SubscriptionEntity.Status.REJECTED),
                    tuple("sub3", SubscriptionEntity.Status.CLOSED)
                );
        }

        @Test
        void should_refresh_remaining_plan_order_after_deletion() {
            givenExistingApi();
            givenExistingPlans(List.of(KEYLESS.toBuilder().order(2).build(), API_KEY.toBuilder().order(1).build()));

            useCase.execute(
                new ImportApiCRDUseCase.Input(
                    AUDIT_INFO,
                    aCRD().plans(Map.of("keyless-key", PlanAdapter.INSTANCE.toCRD(KEYLESS.toBuilder().order(2).build()))).build()
                )
            );

            assertThat(planCrudService.storage()).hasSize(1).extracting(Plan::getId, Plan::getOrder).containsExactly(tuple("keyless", 1));
        }

        @Test
        void should_refresh_remaining_native_plan_order_after_deletion() {
            givenExistingPlans(List.of(NATIVE_KEYLESS.toBuilder().order(2).build(), NATIVE_API_KEY.toBuilder().order(1).build()));
            givenExistingNativeApi();
            when(validateApiDomainService.validateAndSanitizeForUpdate(any(), any(), any(), any(), any())).thenAnswer(invocation ->
                invocation.getArgument(0)
            );

            useCase.execute(
                new ImportApiCRDUseCase.Input(
                    AUDIT_INFO,
                    aNativeApiCRD()
                        .plans(Map.of("keyless-key", PlanAdapter.INSTANCE.toCRD(NATIVE_KEYLESS.toBuilder().order(2).build())))
                        .build()
                )
            );

            assertThat(planCrudService.storage()).hasSize(1).extracting(Plan::getId, Plan::getOrder).containsExactly(tuple("keyless", 1));
        }

        @Test
        void should_update_pages() {
            var pages = new HashMap<String, PageCRD>();
            var folder = getMarkdownsFolderPage();
            pages.put("markdowns-folder", folder);

            var markdown = getMarkdownPage(folder);
            pages.put("markdown", markdown);

            when(validationDomainService.validateAndSanitizeForUpdate(any(), anyString(), anyBoolean())).thenAnswer(call ->
                call.getArgument(0)
            );

            useCase.execute(new ImportApiCRDUseCase.Input(AUDIT_INFO, aCRD().pages(pages).build()));

            assertThat(pageCrudService.storage())
                .hasSize(2)
                .extracting(Page::getId, Page::getCrossId, Page::getName)
                .containsExactly(
                    tuple(markdown.getId(), markdown.getCrossId(), markdown.getName()),
                    tuple(folder.getId(), folder.getCrossId(), folder.getName())
                );

            folder.setName("new-markdowns-folder");
            pages.put("markdowns-folder", folder);

            markdown.setName("new-markdown");
            pages.put("markdown", markdown);

            useCase.execute(new ImportApiCRDUseCase.Input(AUDIT_INFO, aCRD().pages(pages).build()));

            assertThat(pageCrudService.storage())
                .hasSize(2)
                .extracting(Page::getId, Page::getCrossId, Page::getName)
                .containsExactly(
                    tuple(markdown.getId(), markdown.getCrossId(), markdown.getName()),
                    tuple(folder.getId(), folder.getCrossId(), folder.getName())
                );
        }

        @Test
        void should_reject_a_page_id_of_another_api() {
            givenExistingApi();
            pageCrudService.initWith(List.of(aStoredPage("foreign-page-id", "other-api-id", Page.ReferenceType.API)));
            givenPagesPassValidation();

            var pages = Map.of("markdown", aMarkdownPageCRD("foreign-page-id", null));
            var throwable = catchThrowable(() -> useCase.execute(new ImportApiCRDUseCase.Input(AUDIT_INFO, aCRD().pages(pages).build())));

            assertThat(throwable).isInstanceOf(ValidationDomainException.class).hasMessageContaining("page id [foreign-page-id]");
            assertThat(pageCrudService.storage()).containsExactly(aStoredPage("foreign-page-id", "other-api-id", Page.ReferenceType.API));
            assertThat(auditCrudService.storage()).isEmpty();
        }

        @Test
        void should_reject_a_parent_id_of_another_api() {
            givenExistingApi();
            var foreignFolder = aStoredPage("foreign-folder-id", "other-api-id", Page.ReferenceType.API)
                .toBuilder()
                .type(Page.Type.FOLDER)
                .build();
            pageCrudService.initWith(List.of(foreignFolder));
            givenPagesPassValidation();

            var pages = Map.of("markdown", aMarkdownPageCRD("markdown-page-id", "foreign-folder-id"));
            var throwable = catchThrowable(() -> useCase.execute(new ImportApiCRDUseCase.Input(AUDIT_INFO, aCRD().pages(pages).build())));

            assertThat(throwable).isInstanceOf(ValidationDomainException.class).hasMessageContaining("parent page [foreign-folder-id]");
            assertThat(pageCrudService.storage()).containsExactly(foreignFolder);
            assertThat(auditCrudService.storage()).isEmpty();
        }

        @Test
        void should_reject_a_page_id_of_an_environment_page() {
            givenExistingApi();
            pageCrudService.initWith(List.of(aStoredPage("portal-page-id", ENVIRONMENT_ID, Page.ReferenceType.ENVIRONMENT)));
            givenPagesPassValidation();

            var pages = Map.of("markdown", aMarkdownPageCRD("portal-page-id", null));
            var throwable = catchThrowable(() -> useCase.execute(new ImportApiCRDUseCase.Input(AUDIT_INFO, aCRD().pages(pages).build())));

            assertThat(throwable).isInstanceOf(ValidationDomainException.class);
            assertThat(pageCrudService.storage()).containsExactly(
                aStoredPage("portal-page-id", ENVIRONMENT_ID, Page.ReferenceType.ENVIRONMENT)
            );
            assertThat(auditCrudService.storage()).isEmpty();
        }

        @Test
        void should_delete_pages_not_present_in_crd_anymore() {
            givenExistingApi();

            var existingFolder = Page.builder()
                .id("folder-id")
                .name("markdowns")
                .type(Page.Type.FOLDER)
                .referenceId(API_ID)
                .referenceType(Page.ReferenceType.API)
                .visibility(Page.Visibility.PUBLIC)
                .build();
            var existingMarkdown = Page.builder()
                .id("markdown-id")
                .name("hello-markdown")
                .type(Page.Type.MARKDOWN)
                .referenceId(API_ID)
                .referenceType(Page.ReferenceType.API)
                .visibility(Page.Visibility.PUBLIC)
                .build();

            pageQueryService.initWith(List.of(existingFolder, existingMarkdown));
            pageCrudService.initWith(List.of(existingFolder, existingMarkdown));

            when(validationDomainService.validateAndSanitizeForUpdate(any(), anyString(), anyBoolean())).thenAnswer(call ->
                call.getArgument(0)
            );

            // Only keep the folder in the CRD, markdown should be deleted
            var folderCRD = PageCRD.builder()
                .id("folder-id")
                .hrid("markdowns-folder")
                .name("markdowns")
                .type(PageCRD.Type.FOLDER)
                .visibility(PageCRD.Visibility.PUBLIC)
                .build();

            var pages = new HashMap<String, PageCRD>();
            pages.put("markdowns-folder", folderCRD);

            useCase.execute(new ImportApiCRDUseCase.Input(AUDIT_INFO, aCRD().pages(pages).build()));

            assertThat(pageCrudService.storage()).extracting(Page::getId).contains("folder-id").doesNotContain("markdown-id");
        }

        @Test
        void should_delete_all_pages_when_crd_has_no_pages() {
            givenExistingApi();

            var existingPage = Page.builder()
                .id("existing-page-id")
                .name("existing-page")
                .type(Page.Type.MARKDOWN)
                .referenceId(API_ID)
                .referenceType(Page.ReferenceType.API)
                .visibility(Page.Visibility.PUBLIC)
                .build();

            pageQueryService.initWith(List.of(existingPage));
            pageCrudService.initWith(List.of(existingPage));

            useCase.execute(new ImportApiCRDUseCase.Input(AUDIT_INFO, aCRD().pages(null).build()));

            assertThat(pageCrudService.storage()).isEmpty();
        }

        @Test
        void should_save_notification() {
            when(validationDomainService.validateAndSanitizeForUpdate(any(), anyString(), anyBoolean())).thenAnswer(call ->
                call.getArgument(0)
            );

            PortalNotificationConfigEntity notification = new PortalNotificationConfigEntity();
            notification.setReferenceId(API_ID);
            notification.setHooks(List.of());
            notification.setGroups(List.of());
            notification.setConfigType(NotificationConfigType.PORTAL);

            useCase.execute(new ImportApiCRDUseCase.Input(AUDIT_INFO, aCRD().consoleNotificationConfiguration(notification).build()));

            verify(notificationCRDService, atMostOnce()).syncApiPortalNotifications(API_ID, ACTOR_USER_ID, notification);
        }
    }

    @Nested
    class DryRun {

        @Test
        void should_refuse_a_plan_id_of_another_api() {
            var otherApiPlan = givenAnotherApiWithAPlan();

            assertThat(dryRunErrors(aCRDWithPlanId(otherApiPlan.getId()))).anyMatch(message -> message.contains(otherApiPlan.getId()));
        }

        @Test
        void should_refuse_a_jwt_plan_id_of_another_api() {
            var otherApiPlan = givenAnotherApiWithAPlan(aJwtPlan("other-api-jwt-config"));

            assertThat(dryRunErrors(aCRDWithPlanId(aJwtPlan("b-jwt-config"), otherApiPlan.getId()))).anyMatch(message ->
                message.contains(otherApiPlan.getId())
            );
        }

        @Test
        void should_refuse_a_plan_flow_with_a_wildcard_path_as_the_import_does() {
            var wildcardFlow = Flow.builder()
                .selectors(List.of(HttpSelector.builder().path("/**").pathOperator(Operator.STARTS_WITH).build()))
                .build();
            var spec = aCRD()
                .plans(
                    Map.of(
                        "keyless-key",
                        PlanCRD.builder()
                            .id("keyless-id")
                            .name("Keyless")
                            .security(PlanSecurity.builder().type("KEY_LESS").build())
                            .mode(PlanMode.STANDARD)
                            .validation(Plan.PlanValidationType.AUTO)
                            .status(PlanStatus.PUBLISHED)
                            .type(Plan.PlanType.API)
                            .flows(List.of(wildcardFlow))
                            .build()
                    )
                )
                .build();

            assertRefusedAsByTheImport(spec, InvalidFlowException.invalidWildcardPath(null, "/**"));
        }

        // The API validation of the import is the legacy one, mocked here: the dry run must call it and keep its refusal
        @ParameterizedTest(name = "{0}")
        @MethodSource("io.gravitee.apim.core.api.use_case.ImportApiCRDUseCaseTest#refusalsOfTheApiValidation")
        void should_refuse_a_new_api_the_api_validation_of_the_import_refuses(String row, AbstractManagementException refusal) {
            when(validateApiDomainService.validateAndSanitizeForCreation(any(), any(), any(), any())).thenThrow(refusal);

            assertRefusedAsByTheImport(aCRD().build(), refusal);
        }

        @ParameterizedTest(name = "{0}")
        @MethodSource("io.gravitee.apim.core.api.use_case.ImportApiCRDUseCaseTest#refusalsOfTheApiValidation")
        void should_refuse_an_api_update_the_api_validation_of_the_import_refuses(String row, AbstractManagementException refusal) {
            givenExistingApi();
            doThrow(refusal).when(updateApiDomainService).validate(eq(API_ID), any(), eq(AUDIT_INFO));

            assertRefusedAsByTheImport(aCRD().build(), refusal);
        }

        @Test
        void should_refuse_a_new_plan_on_a_deprecated_api() {
            apiQueryService.initWith(List.of(Update.API_PROXY_V4.toBuilder().apiLifecycleState(Api.ApiLifecycleState.DEPRECATED).build()));

            assertRefusedAsByTheImport(aCRD().lifecycleState("DEPRECATED").build(), new ApiDeprecatedException(API_ID));
        }

        @Test
        void should_refuse_a_new_plan_on_a_deprecated_api_when_the_spec_has_no_lifecycle_state() {
            apiQueryService.initWith(List.of(Update.API_PROXY_V4.toBuilder().apiLifecycleState(Api.ApiLifecycleState.DEPRECATED).build()));

            assertRefusedAsByTheImport(aCRD().lifecycleState(null).build(), new ApiDeprecatedException(API_ID));
        }

        @Test
        void should_validate_the_update_with_the_stored_groups_when_the_spec_ignores_groups() {
            apiQueryService.initWith(List.of(Update.API_PROXY_V4.toBuilder().groups(Set.of(GROUP_ID_1)).build()));

            dryRunSevereErrors(aCRD().ignoreGroups(true).groups(Set.of(GROUP_ID_2)).build());

            verify(updateApiDomainService).validate(
                eq(API_ID),
                argThat(spec -> Set.of(GROUP_ID_1).equals(spec.getGroups())),
                eq(AUDIT_INFO)
            );
        }

        @Test
        void should_let_a_technical_failure_of_the_api_validation_propagate() {
            givenExistingApi();
            var failure = new TechnicalManagementException("boom");
            doThrow(failure).when(updateApiDomainService).validate(eq(API_ID), any(), eq(AUDIT_INFO));

            assertThat(catchThrowable(() -> dryRunSevereErrors(aCRD().build()))).isSameAs(failure);
        }

        @Test
        void should_refuse_a_native_api_update_the_api_validation_of_the_import_refuses() {
            givenExistingNativeApi();
            var refusal = new LifecycleStateChangeNotAllowedException("PUBLISHED");
            when(
                validateApiDomainService.validateAndSanitizeForUpdate(
                    argThat(stored -> API_ID.equals(stored.getId())),
                    argThat(updated -> updated.getApiLifecycleState() == Api.ApiLifecycleState.PUBLISHED),
                    any(),
                    eq(ENVIRONMENT_ID),
                    eq(ORGANIZATION_ID)
                )
            ).thenThrow(refusal);

            assertRefusedAsByTheImport(aNativeApiCRD().lifecycleState("PUBLISHED").plans(Map.of()).build(), refusal);
        }

        @Test
        void should_refuse_to_turn_a_native_api_into_a_proxy_api() {
            givenExistingNativeApi();

            assertRefusedAsByTheImport(aCRD().plans(Map.of()).build(), new ApiTypeChangeNotAllowedException(API_ID));
        }

        @Test
        void should_refuse_to_turn_a_proxy_api_into_a_native_api() {
            givenExistingApi();

            assertRefusedAsByTheImport(aNativeApiCRD().plans(Map.of()).build(), new ApiTypeChangeNotAllowedException(API_ID));
        }

        @Test
        void should_refuse_a_native_plan_with_two_flows_as_the_import_does() {
            var spec = aNativeApiCRD()
                .plans(
                    Map.of(
                        "keyless-key",
                        PlanCRD.builder()
                            .id("keyless-id")
                            .name("Keyless")
                            .security(PlanSecurity.builder().type("KEY_LESS").build())
                            .mode(PlanMode.STANDARD)
                            .validation(Plan.PlanValidationType.AUTO)
                            .status(PlanStatus.PUBLISHED)
                            .type(Plan.PlanType.API)
                            .flows(List.of(FlowFixtures.aNativeFlowV4(), FlowFixtures.aNativeFlowV4()))
                            .build()
                    )
                )
                .build();

            assertRefusedAsByTheImport(spec, new NativeApiWithMultipleFlowsException());
        }

        @Test
        void should_refuse_a_new_api_whose_navigation_conflicts_with_portal_folders() {
            var conflict = PathConflictException.folderPath("/apis/echo");
            doThrow(conflict).when(portalListingSyncDomainService).validateApiFolderConflictsForApi(eq(AUDIT_INFO), eq(API_ID), any());

            assertRefusedAsByTheImport(aCRD().build(), conflict);
            assertThat(apiCrudService.storage()).isEmpty();
        }

        @Test
        void should_refuse_an_api_update_whose_navigation_conflicts_with_portal_folders() {
            var storedId = "stored-api-id";
            apiQueryService.initWith(List.of(Update.API_PROXY_V4.toBuilder().id(storedId).build()));
            var conflict = PathConflictException.folderPath("/apis/echo");
            doThrow(conflict).when(portalListingSyncDomainService).validateApiFolderConflictsForApi(eq(AUDIT_INFO), eq(storedId), any());

            // No spec id: the import finds the API by cross id and checks the stored API's folders
            assertRefusedAsByTheImport(aCRD().id(null).plans(Map.of()).build(), conflict);
        }

        @Test
        void should_refuse_to_reopen_a_closed_plan() {
            givenExistingApi();
            givenExistingPlans(List.of(Update.KEYLESS.copy().toBuilder().id(KEYLESS_PLAN_ID).build().setPlanStatus(PlanStatus.CLOSED)));

            assertRefusedAsByTheImport(aCRD().build(), new ValidationDomainException("Invalid status for plan 'Keyless'"));
        }

        @Test
        void should_refuse_a_page_whose_parent_is_not_a_folder() {
            when(validationDomainService.validateAndSanitizeForUpdate(any(), anyString(), anyBoolean())).thenAnswer(call ->
                call.getArgument(0)
            );
            var pages = Map.of(
                "markdown-parent",
                PageCRD.builder()
                    .id("markdown-parent-id")
                    .name("markdown-parent")
                    .type(PageCRD.Type.MARKDOWN)
                    .visibility(PageCRD.Visibility.PUBLIC)
                    .build(),
                "child-page",
                PageCRD.builder()
                    .id("child-page-id")
                    .name("child-page")
                    .type(PageCRD.Type.MARKDOWN)
                    .parentId("markdown-parent-id")
                    .visibility(PageCRD.Visibility.PUBLIC)
                    .build()
            );

            assertRefusedAsByTheImport(aCRD().pages(pages).build(), new InvalidPageParentException("markdown-parent-id"));
            assertThat(apiCrudService.storage()).isEmpty();
        }

        @Test
        void should_refuse_a_new_api_when_the_caller_is_primary_owner_of_no_group() {
            parametersQueryService.initWith(
                List.of(
                    new Parameter(Key.API_PRIMARY_OWNER_MODE.key(), ENVIRONMENT_ID, ParameterReferenceType.ENVIRONMENT, "GROUP"),
                    new Parameter(Key.PLAN_SECURITY_KEYLESS_ENABLED.key(), ENVIRONMENT_ID, ParameterReferenceType.ENVIRONMENT, "true")
                )
            );

            assertRefusedAsByTheImport(aCRD().build(), new NoPrimaryOwnerGroupForUserException(ACTOR_USER_ID));
        }

        @Test
        void should_refuse_an_empty_portal_navigation_path() {
            var spec = aCRD().portalNavigation(List.of(new NavigationPath("", null))).build();

            var importError = catchThrowable(() -> useCase.execute(new ImportApiCRDUseCase.Input(AUDIT_INFO, spec)));

            assertThat(dryRunErrors(spec)).containsExactly("A portal navigation path must not be empty");
            assertThat(importError)
                .isInstanceOf(ValidationDomainException.class)
                .hasMessageContaining("A portal navigation path must not be empty");
            assertThat(apiCrudService.storage()).isEmpty();
        }

        // The dry run answers 200 with the refusal's message as a severe error; the import refuses with a 400 carrying it
        @Test
        void should_refuse_to_start_a_stopped_api_without_a_published_plan_as_the_import_does() {
            apiQueryService.initWith(List.of(Update.API_PROXY_V4.toBuilder().lifecycleState(Api.LifecycleState.STOPPED).build()));
            var spec = aCRD().build();
            var stagedPlans = new LinkedHashMap<String, PlanCRD>();
            spec.getPlans().forEach((key, plan) -> stagedPlans.put(key, plan.toBuilder().status(PlanStatus.STAGING).build()));

            assertRefusedAsByTheImport(
                spec.toBuilder().state("STARTED").plans(stagedPlans).build(),
                ApiNotDeployableException.withoutPublishedPlanToStart(API_ID)
            );
        }

        @Test
        void should_refuse_two_plans_of_the_spec_on_the_same_kafka_ports_as_the_import_does() {
            var spec = aNativeApiCRD().build();
            var plan = spec.getPlans().values().iterator().next();
            var first = plan
                .toBuilder()
                .id("first-plan-id")
                .name("first")
                .bootstrapPort(19092)
                .brokerRangeStart(19093)
                .brokerRangeEnd(19095)
                .build();
            var plans = new LinkedHashMap<String, PlanCRD>();
            plans.put("first", first);
            plans.put("second", first.toBuilder().id("second-plan-id").name("second").build());
            var conflict = new PortRangeConflictException("first-plan-id", API_ID, 19093, 19095, 19092).getMessage();

            var refusal = "invalid plan [second]. Error: " + conflict;
            assertThat(dryRunSevereErrors(spec.toBuilder().plans(plans).build())).containsExactly(refusal);
            assertThat(
                catchThrowable(() -> useCase.execute(new ImportApiCRDUseCase.Input(AUDIT_INFO, spec.toBuilder().plans(plans).build())))
            )
                .isInstanceOf(ValidationDomainException.class)
                .hasMessageContaining(refusal);
        }

        private void assertRefusedAsByTheImport(ApiCRDSpec spec, Exception expected) {
            var dryRunErrors = dryRunSevereErrors(spec);
            var importError = catchThrowable(() -> useCase.execute(new ImportApiCRDUseCase.Input(AUDIT_INFO, spec)));

            assertThat(dryRunErrors).containsExactly(expected.getMessage());
            assertThat(importError).isInstanceOf(ValidationDomainException.class).hasMessageContaining(expected.getMessage());
        }

        private List<String> dryRunSevereErrors(ApiCRDSpec spec) {
            return crdValidator
                .validateAndSanitize(new ValidateApiCRDDomainService.Input(AUDIT_INFO, spec))
                .severe()
                .orElseGet(List::of)
                .stream()
                .map(Validator.Error::getMessage)
                .toList();
        }

        // Checks that ran before the import's write validation still refuse with an exception the resource maps to a 4xx
        private List<String> dryRunErrors(ApiCRDSpec spec) {
            try {
                return dryRunSevereErrors(spec);
            } catch (AbstractDomainException e) {
                return List.of(e.getMessage());
            } catch (AbstractManagementException e) {
                if (e.getHttpStatusCode() >= 500) {
                    throw e;
                }
                return List.of(e.getMessage());
            }
        }
    }

    @Test
    void should_save_metadata() {
        var metadata = List.of(
            ApiMetadata.builder().apiId(API_ID).key("metadata-key").value("metadata-value").format(Metadata.MetadataFormat.STRING).build()
        );

        useCase.execute(new ImportApiCRDUseCase.Input(AUDIT_INFO, aCRD().metadata(metadata).build()));

        verify(apiMetadataDomainService, times(1)).importApiMetadata(API_ID, metadata, AUDIT_INFO);
    }

    @Test
    void should_save_native_api_metadata() {
        var metadata = List.of(
            ApiMetadata.builder().apiId(API_ID).key("metadata-key").value("metadata-value").format(Metadata.MetadataFormat.STRING).build()
        );

        useCase.execute(new ImportApiCRDUseCase.Input(AUDIT_INFO, aNativeApiCRD().metadata(metadata).build()));

        verify(apiMetadataDomainService, times(1)).importApiMetadata(API_ID, metadata, AUDIT_INFO);
    }

    @Test
    void should_clean_categories_and_keep_existing_categories() {
        categoryQueryService.reset();
        categoryQueryService.initWith(List.of(Category.builder().name("existing").key("existing").id("existing-id").build()));

        var categories = Set.of("existing", "unknown");

        useCase.execute(new ImportApiCRDUseCase.Input(AUDIT_INFO, aCRD().categories(categories).build()));

        var api = apiCrudService.get(API_ID);

        assertThat(api.getCategories()).isNotEmpty();
        assertThat(api.getCategories()).doesNotContain("unknown");
    }

    @Test
    void should_clean_categories_and_keep_existing_native_api_categories() {
        categoryQueryService.reset();
        categoryQueryService.initWith(List.of(Category.builder().name("existing").key("existing").id("existing-id").build()));

        var categories = Set.of("existing", "unknown");

        useCase.execute(new ImportApiCRDUseCase.Input(AUDIT_INFO, aNativeApiCRD().categories(categories).build()));

        var api = apiCrudService.get(API_ID);

        assertThat(api.getCategories()).isNotEmpty();
        assertThat(api.getCategories()).doesNotContain("unknown");
    }

    @Test
    void should_not_deploy_the_api() {
        givenExistingApi();

        when(updateApiDomainService.update(eq(API_ID), any(ApiCRDSpec.class), eq(AUDIT_INFO))).thenReturn(
            expectedApiV4Proxy().toBuilder().id(API_ID).crossId(API_CROSS_ID).build()
        );

        useCase.execute(
            new ImportApiCRDUseCase.Input(
                AUDIT_INFO,
                aCRD().definitionContext(DefinitionContext.builder().origin("KUBERNETES").syncFrom("KUBERNETES").build()).build()
            )
        );

        verify(apiStateDomainService, never()).deploy(argThat(api -> API_ID.equals(api.getId())), eq("Updated by GKO"), eq(AUDIT_INFO));
        verify(apiStateDomainService, never()).start(argThat(api -> API_ID.equals(api.getId())), eq(AUDIT_INFO));
        verify(apiStateDomainService, never()).stop(argThat(api -> API_ID.equals(api.getId())), eq(AUDIT_INFO));
    }

    @Test
    void should_not_deploy_the_native_api() {
        givenExistingNativeApi();
        when(validateApiDomainService.validateAndSanitizeForUpdate(any(), any(), any(), any(), any())).thenAnswer(invocation ->
            invocation.getArgument(0)
        );

        when(updateApiDomainService.update(eq(API_ID), any(ApiCRDSpec.class), eq(AUDIT_INFO))).thenReturn(expectedNativeApi());

        useCase.execute(
            new ImportApiCRDUseCase.Input(
                AUDIT_INFO,
                aNativeApiCRD().definitionContext(DefinitionContext.builder().origin("KUBERNETES").syncFrom("KUBERNETES").build()).build()
            )
        );

        verify(apiStateDomainService, never()).deploy(argThat(api -> API_ID.equals(api.getId())), eq("Updated by GKO"), eq(AUDIT_INFO));
        verify(apiStateDomainService, never()).start(argThat(api -> API_ID.equals(api.getId())), eq(AUDIT_INFO));
        verify(apiStateDomainService, never()).stop(argThat(api -> API_ID.equals(api.getId())), eq(AUDIT_INFO));
    }

    @Test
    void should_deploy_the_api() {
        givenExistingApi();

        when(updateApiDomainService.update(eq(API_ID), any(ApiCRDSpec.class), eq(AUDIT_INFO))).thenReturn(
            expectedApiV4Proxy().toBuilder().id(API_ID).crossId(API_CROSS_ID).build()
        );

        useCase.execute(
            new ImportApiCRDUseCase.Input(
                AUDIT_INFO,
                aCRD()
                    .state("STARTED")
                    .definitionContext(DefinitionContext.builder().origin("KUBERNETES").syncFrom("MANAGEMENT").build())
                    .build()
            )
        );

        verify(apiStateDomainService).deploy(argThat(api -> API_ID.equals(api.getId())), eq("Updated by GKO"), eq(AUDIT_INFO));
        verify(apiStateDomainService, never()).start(argThat(api -> API_ID.equals(api.getId())), eq(AUDIT_INFO));
        verify(apiStateDomainService, never()).stop(argThat(api -> API_ID.equals(api.getId())), eq(AUDIT_INFO));
    }

    @Test
    void should_deploy_the_native_api() {
        givenExistingNativeApi();
        when(validateApiDomainService.validateAndSanitizeForUpdate(any(), any(), any(), any(), any())).thenAnswer(invocation ->
            invocation.getArgument(0)
        );

        when(updateApiDomainService.update(eq(API_ID), any(ApiCRDSpec.class), eq(AUDIT_INFO))).thenReturn(expectedNativeApi());

        useCase.execute(
            new ImportApiCRDUseCase.Input(
                AUDIT_INFO,
                aNativeApiCRD()
                    .state("STARTED")
                    .definitionContext(DefinitionContext.builder().origin("KUBERNETES").syncFrom("MANAGEMENT").build())
                    .build()
            )
        );

        verify(apiStateDomainService).deploy(argThat(api -> API_ID.equals(api.getId())), eq("Updated by GKO"), eq(AUDIT_INFO));
        verify(apiStateDomainService, never()).start(argThat(api -> API_ID.equals(api.getId())), eq(AUDIT_INFO));
        verify(apiStateDomainService, never()).stop(argThat(api -> API_ID.equals(api.getId())), eq(AUDIT_INFO));
    }

    @Test
    void should_stop_the_api() {
        givenExistingApi();

        when(updateApiDomainService.update(eq(API_ID), any(ApiCRDSpec.class), eq(AUDIT_INFO))).thenReturn(
            expectedApiV4Proxy().toBuilder().id(API_ID).crossId(API_CROSS_ID).build()
        );

        useCase.execute(
            new ImportApiCRDUseCase.Input(
                AUDIT_INFO,
                aCRD()
                    .state("STOPPED")
                    .definitionContext(DefinitionContext.builder().origin("KUBERNETES").syncFrom("MANAGEMENT").build())
                    .build()
            )
        );

        verify(apiStateDomainService, never()).deploy(argThat(api -> API_ID.equals(api.getId())), eq("Updated by GKO"), eq(AUDIT_INFO));
        verify(apiStateDomainService).stop(argThat(api -> API_ID.equals(api.getId())), eq(AUDIT_INFO));
    }

    @Test
    void should_stop_the_native_api() {
        givenExistingNativeApi();
        when(validateApiDomainService.validateAndSanitizeForUpdate(any(), any(), any(), any(), any())).thenAnswer(invocation ->
            invocation.getArgument(0)
        );

        when(updateApiDomainService.update(eq(API_ID), any(ApiCRDSpec.class), eq(AUDIT_INFO))).thenReturn(expectedNativeApi());

        useCase.execute(
            new ImportApiCRDUseCase.Input(
                AUDIT_INFO,
                aNativeApiCRD()
                    .state("STOPPED")
                    .definitionContext(DefinitionContext.builder().origin("KUBERNETES").syncFrom("MANAGEMENT").build())
                    .build()
            )
        );

        verify(apiStateDomainService, never()).deploy(argThat(api -> API_ID.equals(api.getId())), eq("Updated by GKO"), eq(AUDIT_INFO));
        verify(apiStateDomainService).stop(argThat(api -> API_ID.equals(api.getId())), eq(AUDIT_INFO));
    }

    @Test
    void should_start_the_api() {
        apiQueryService.initWith(List.of(Update.API_PROXY_V4.toBuilder().lifecycleState(Api.LifecycleState.STOPPED).build()));

        when(updateApiDomainService.update(eq(API_ID), any(ApiCRDSpec.class), eq(AUDIT_INFO))).thenReturn(
            expectedApiV4Proxy().toBuilder().id(API_ID).crossId(API_CROSS_ID).build()
        );

        useCase.execute(
            new ImportApiCRDUseCase.Input(
                AUDIT_INFO,
                aCRD()
                    .state("STARTED")
                    .definitionContext(DefinitionContext.builder().origin("KUBERNETES").syncFrom("MANAGEMENT").build())
                    .build()
            )
        );

        var inOrder = inOrder(apiStateDomainService);
        inOrder.verify(apiStateDomainService).deploy(argThat(api -> API_ID.equals(api.getId())), eq("Updated by GKO"), eq(AUDIT_INFO));
        inOrder.verify(apiStateDomainService).start(argThat(api -> API_ID.equals(api.getId())), eq(AUDIT_INFO));
    }

    @Test
    void should_start_the_native_api() {
        apiQueryService.initWith(List.of(Update.NATIVE_API.toBuilder().id(API_ID).lifecycleState(Api.LifecycleState.STOPPED).build()));
        when(validateApiDomainService.validateAndSanitizeForUpdate(any(), any(), any(), any(), any())).thenAnswer(invocation ->
            invocation.getArgument(0)
        );

        when(updateApiDomainService.update(eq(API_ID), any(ApiCRDSpec.class), eq(AUDIT_INFO))).thenReturn(expectedNativeApi());

        useCase.execute(
            new ImportApiCRDUseCase.Input(
                AUDIT_INFO,
                aNativeApiCRD()
                    .state("STARTED")
                    .definitionContext(DefinitionContext.builder().origin("KUBERNETES").syncFrom("MANAGEMENT").build())
                    .build()
            )
        );

        var inOrder = inOrder(apiStateDomainService);
        inOrder.verify(apiStateDomainService).deploy(argThat(api -> API_ID.equals(api.getId())), eq("Updated by GKO"), eq(AUDIT_INFO));
        inOrder.verify(apiStateDomainService).start(argThat(api -> API_ID.equals(api.getId())), eq(AUDIT_INFO));
    }

    @Test
    void should_not_deploy_when_no_plan_is_published_or_deprecated() {
        givenExistingApi();

        when(updateApiDomainService.update(eq(API_ID), any(ApiCRDSpec.class), eq(AUDIT_INFO))).thenReturn(
            expectedApiV4Proxy().toBuilder().id(API_ID).crossId(API_CROSS_ID).build()
        );

        useCase.execute(
            new ImportApiCRDUseCase.Input(
                AUDIT_INFO,
                aCRD()
                    .state("STARTED")
                    .definitionContext(DefinitionContext.builder().origin("KUBERNETES").syncFrom("MANAGEMENT").build())
                    .plans(
                        Map.of(
                            "staging-plan",
                            PlanCRD.builder()
                                .id("staging-plan-id")
                                .name("Staging Plan")
                                .security(PlanSecurity.builder().type("KEY_LESS").build())
                                .mode(PlanMode.STANDARD)
                                .validation(Plan.PlanValidationType.AUTO)
                                .status(PlanStatus.STAGING)
                                .type(Plan.PlanType.API)
                                .flows(List.of())
                                .build()
                        )
                    )
                    .build()
            )
        );

        verify(apiStateDomainService, never()).deploy(argThat(api -> API_ID.equals(api.getId())), eq("Updated by GKO"), eq(AUDIT_INFO));
    }

    @Test
    void should_not_change_lifecycle_when_state_is_unchanged() {
        givenExistingApi();

        when(updateApiDomainService.update(eq(API_ID), any(ApiCRDSpec.class), eq(AUDIT_INFO))).thenReturn(
            expectedApiV4Proxy().toBuilder().id(API_ID).crossId(API_CROSS_ID).build()
        );

        useCase.execute(
            new ImportApiCRDUseCase.Input(
                AUDIT_INFO,
                aCRD()
                    .state("STARTED")
                    .definitionContext(DefinitionContext.builder().origin("KUBERNETES").syncFrom("KUBERNETES").build())
                    .build()
            )
        );

        verify(apiStateDomainService, never()).deploy(argThat(api -> API_ID.equals(api.getId())), eq("Updated by GKO"), eq(AUDIT_INFO));
        verify(apiStateDomainService, never()).start(argThat(api -> API_ID.equals(api.getId())), eq(AUDIT_INFO));
        verify(apiStateDomainService, never()).stop(argThat(api -> API_ID.equals(api.getId())), eq(AUDIT_INFO));
    }

    @Test
    void should_add_category_to_the_api() {
        categoryQueryService.reset();
        categoryQueryService.initWith(List.of(Category.builder().name("existing").key("existing").id("existing-id").build()));

        var categories = Set.of("existing");

        useCase.execute(new ImportApiCRDUseCase.Input(AUDIT_INFO, aCRD().categories(categories).build()));

        var api = apiCrudService.get(API_ID);

        assertThat(api.getCategories()).isNotEmpty();
        assertThat(api.getCategories()).doesNotContain("unknown");
        assertThat(createCategoryApiDomainService.storage()).isNotEmpty();
        assertThat(createCategoryApiDomainService.storage().getFirst().getCategoryId()).isEqualTo("existing-id");
    }

    @Test
    void should_add_category_to_native_api() {
        categoryQueryService.reset();
        categoryQueryService.initWith(List.of(Category.builder().name("existing").key("existing").id("existing-id").build()));

        var categories = Set.of("existing");

        useCase.execute(new ImportApiCRDUseCase.Input(AUDIT_INFO, aNativeApiCRD().categories(categories).build()));

        var api = apiCrudService.get(API_ID);

        assertThat(api.getCategories()).isNotEmpty();
        assertThat(api.getCategories()).doesNotContain("unknown");
        assertThat(createCategoryApiDomainService.storage()).isNotEmpty();
        assertThat(createCategoryApiDomainService.storage().getFirst().getCategoryId()).isEqualTo("existing-id");
    }

    void givenExistingApi() {
        apiQueryService.initWith(List.of(Update.API_PROXY_V4));
    }

    void givenExistingNativeApi() {
        apiQueryService.initWith(List.of(Update.NATIVE_API));
    }

    void givenExistingPlans(List<Plan> plans) {
        planCrudService.initWith(plans);
    }

    // API_PROXY_V4 owns KEYLESS; another API of the environment owns an API key plan
    Plan givenAnotherApiWithAPlan() {
        return givenAnotherApiWithAPlan(Update.API_KEY);
    }

    // API_PROXY_V4 owns KEYLESS; another API of the environment owns the given plan
    Plan givenAnotherApiWithAPlan(Plan plan) {
        var otherApi = Update.API_PROXY_V4.toBuilder().id("other-api-id").crossId("other-api-cross-id").name("other-api").build();
        apiQueryService.initWith(List.of(Update.API_PROXY_V4, otherApi));
        var otherApiPlan = plan.toBuilder().id("other-api-plan-id").apiId(otherApi.getId()).referenceId(otherApi.getId()).build();
        givenExistingPlans(List.of(Update.KEYLESS, otherApiPlan));
        return otherApiPlan;
    }

    private static Plan aJwtPlan(String resolverParameter) {
        return PlanFixtures.HttpV4.aKeyless()
            .toBuilder()
            .id("jwt")
            .name("JWT")
            .planDefinitionHttpV4(
                fixtures.definition.PlanFixtures.HttpV4Definition.anApiKeyV4()
                    .toBuilder()
                    .id("jwt")
                    .name("JWT")
                    .security(
                        PlanSecurity.builder()
                            .type("jwt")
                            .configuration("{\"signature\":\"HMAC_HS256\",\"resolverParameter\":\"%s\"}".formatted(resolverParameter))
                            .build()
                    )
                    .build()
            )
            .build();
    }

    // Refusals of the legacy API validation the import runs, one per row of APIM-16012 and GKO-3435
    static Stream<Arguments> refusalsOfTheApiValidation() {
        return Stream.of(
            Arguments.of("endpoint group and endpoint share a name", new EndpointNameAlreadyExistsException("same")),
            Arguments.of("one endpoint name used twice, in one group or two", new EndpointNameAlreadyExistsException("endpoint")),
            Arguments.of("two endpoint groups with one name", new EndpointGroupNameAlreadyExistsException("group")),
            Arguments.of("endpoint name with a colon", new EndpointNameInvalidException("end:point")),
            Arguments.of("endpoint group without endpoints", new EndpointMissingException()),
            Arguments.of("unknown endpoint type", new PluginNotFoundException("unknown-endpoint")),
            Arguments.of("stored DEPRECATED, lifecycleState PUBLISHED", new LifecycleStateChangeNotAllowedException("PUBLISHED")),
            Arguments.of("stored PROXY, type MESSAGE", new ApiTypeException()),
            Arguments.of("sharding tag the caller may not use", new TagNotAllowedException(new String[] { "unknown-tag" })),
            Arguments.of("sse entrypoint on a PROXY HTTP listener", new ListenerEntrypointInvalidQosException("sse")),
            Arguments.of("unknown policy in an API flow", new PluginNotFoundException("unknown-policy")),
            Arguments.of(
                "policy configuration its schema refuses",
                new InvalidDataException("$.scope: does not have a value in the enumeration")
            )
        );
    }

    private static ApiCRDSpec aCRDWithPlanId(String planId) {
        return aCRDWithPlanId(Update.KEYLESS, planId);
    }

    private static ApiCRDSpec aCRDWithPlanId(Plan plan, String planId) {
        return aCRD().plans(Map.of("b-plan", PlanAdapter.INSTANCE.toCRD(plan).toBuilder().id(planId).build())).build();
    }

    BaseApplicationEntity givenExistingApplication(BaseApplicationEntity application) {
        applicationCrudService.initWith(List.of(application));
        return application;
    }

    void givenExistingSubscriptions(SubscriptionEntity... subscriptions) {
        subscriptionQueryService.initWith(Arrays.asList(subscriptions));
    }

    private static ApiCRDSpec.ApiCRDSpecBuilder aCRD() {
        return ApiCRDSpec.builder()
            .analytics(Analytics.builder().enabled(false).build())
            .id(API_ID)
            .crossId(API_CROSS_ID)
            .hrid(API_HRID_ID)
            .definitionContext(DefinitionContext.builder().origin("KUBERNETES").syncFrom("KUBERNETES").build())
            .description("api-description")
            .endpointGroups(
                List.of(
                    EndpointGroup.builder()
                        .name("default-group")
                        .type("http-proxy")
                        .sharedConfiguration("{}")
                        .endpoints(
                            List.of(
                                Endpoint.builder()
                                    .name("default-endpoint")
                                    .type("http-proxy")
                                    .inheritConfiguration(true)
                                    .configuration("{\"target\":\"https://api.gravitee.io/echo\"}")
                                    .build()
                            )
                        )
                        .build()
                )
            )
            .flows(List.of())
            .labels(Set.of("label-1"))
            .lifecycleState("CREATED")
            .listeners(
                List.of(
                    HttpListener.builder()
                        .paths(List.of(Path.builder().path("/http_proxy").build()))
                        .entrypoints(List.of(Entrypoint.builder().type("http-proxy").configuration("{}").build()))
                        .build()
                )
            )
            .name("My Api")
            .plans(
                Map.of(
                    "keyless-key",
                    PlanCRD.builder()
                        .id(KEYLESS_PLAN_ID)
                        .name("Keyless")
                        .security(PlanSecurity.builder().type("KEY_LESS").build())
                        .mode(PlanMode.STANDARD)
                        .validation(Plan.PlanValidationType.AUTO)
                        .status(PlanStatus.PUBLISHED)
                        .type(Plan.PlanType.API)
                        .flows(List.of(FlowFixtures.aSimpleFlowV4().toBuilder().name("plan-flow").build()))
                        .build()
                )
            )
            .properties(List.of(EncryptableProperty.builder().key("prop-key").value("prop-value").build()))
            .resources(List.of(Resource.builder().name("resource-name").type("resource-type").enabled(true).build()))
            .responseTemplates(Map.of("DEFAULT", Map.of("*.*", ResponseTemplate.builder().statusCode(200).build())))
            .state("STARTED")
            .tags(Set.of(TAG))
            .type("PROXY")
            .version("1.0.0")
            .visibility("PRIVATE")
            .groups(Set.of(GROUP_ID_1, "non-existing-group", GROUP_NAME));
    }

    private static ApiCRDSpec.ApiCRDSpecBuilder aNativeApiCRD() {
        return ApiCRDSpec.builder()
            .analytics(Analytics.builder().enabled(false).build())
            .id(API_ID)
            .crossId(API_CROSS_ID)
            .hrid(API_HRID_ID)
            .definitionContext(DefinitionContext.builder().origin("KUBERNETES").syncFrom("KUBERNETES").build())
            .description("api-description")
            .endpointGroups(
                List.of(
                    NativeEndpointGroup.builder()
                        .name("default-native-group")
                        .type("native-kafka")
                        .sharedConfiguration("{\"security\":{\"protocol\":\"PLAINTEXT\"}}")
                        .endpoints(
                            List.of(
                                NativeEndpoint.builder()
                                    .name("default-native-endpoint")
                                    .type("native-kafka")
                                    .inheritConfiguration(true)
                                    .configuration("{\"bootstrapServers\": \"kafka.local:9001\"}")
                                    .build()
                            )
                        )
                        .build()
                )
            )
            .flows(List.of())
            .labels(Set.of("label-1"))
            .lifecycleState("CREATED")
            .listeners(
                List.of(
                    KafkaListener.builder()
                        .type(ListenerType.KAFKA)
                        .host("kafka.local")
                        .port(9092)
                        .entrypoints(List.of(NativeEntrypoint.builder().type("native-kafka").build()))
                        .build()
                )
            )
            .name("My Api")
            .plans(
                Map.of(
                    "keyless-key",
                    PlanCRD.builder()
                        .id(KEYLESS_PLAN_ID)
                        .name("Keyless")
                        .security(PlanSecurity.builder().type("KEY_LESS").build())
                        .mode(PlanMode.STANDARD)
                        .validation(Plan.PlanValidationType.AUTO)
                        .status(PlanStatus.PUBLISHED)
                        .type(Plan.PlanType.API)
                        .flows(List.of(FlowFixtures.aNativeFlowV4().toBuilder().name("plan-flow").build()))
                        .build()
                )
            )
            .properties(List.of(EncryptableProperty.builder().key("prop-key").value("prop-value").build()))
            .resources(List.of(Resource.builder().name("resource-name").type("resource-type").enabled(true).build()))
            .responseTemplates(Map.of("DEFAULT", Map.of("*.*", ResponseTemplate.builder().statusCode(200).build())))
            .state("STARTED")
            .tags(Set.of(TAG))
            .type("NATIVE")
            .version("1.0.0")
            .visibility("PRIVATE")
            .groups(Set.of(GROUP_ID_1, "non-existing-group", GROUP_NAME));
    }

    private Api expectedApiV4Proxy() {
        return aProxyApiV4()
            .toBuilder()
            .originContext(
                new OriginContext.Kubernetes(OriginContext.Kubernetes.Mode.FULLY_MANAGED, OriginContext.Origin.KUBERNETES.name())
            )
            .hrid(API_HRID_ID)
            .environmentId(ENVIRONMENT_ID)
            .visibility(Api.Visibility.PRIVATE)
            .createdAt(INSTANT_NOW.atZone(ZoneId.systemDefault()))
            .updatedAt(INSTANT_NOW.atZone(ZoneId.systemDefault()))
            .deployedAt(null)
            .disableMembershipNotifications(true)
            .categories(Set.of())
            .picture(null)
            .background(null)
            .apiLifecycleState(Api.ApiLifecycleState.CREATED)
            .apiDefinitionHttpV4(
                ApiDefinitionFixtures.aHttpProxyApiV4(null)
                    .toBuilder()
                    .id(API_ID)
                    .name("My Api")
                    .apiVersion("1.0.0")
                    .properties(List.of(Property.builder().key("prop-key").value("prop-value").build()))
                    .resources(List.of(Resource.builder().name("resource-name").type("resource-type").enabled(true).build()))
                    .responseTemplates(Map.of("DEFAULT", Map.of("*.*", ResponseTemplate.builder().statusCode(200).build())))
                    .plans(
                        Map.of(
                            "keyless-key",
                            io.gravitee.definition.model.v4.plan.Plan.builder()
                                .id("keyless-id")
                                .name("Keyless")
                                .mode(PlanMode.STANDARD)
                                .status(PlanStatus.PUBLISHED)
                                .flows(List.of(FlowFixtures.aSimpleFlowV4().toBuilder().name("plan-flow").build()))
                                .build()
                        )
                    )
                    .tags(Set.of(TAG))
                    .build()
            )
            .groups(Set.of(GROUP_ID_1, GROUP_ID_2, DEFAULT_GROUP))
            .build();
    }

    private Api expectedNativeApi() {
        return aNativeApi()
            .toBuilder()
            .originContext(
                new OriginContext.Kubernetes(OriginContext.Kubernetes.Mode.FULLY_MANAGED, OriginContext.Origin.KUBERNETES.name())
            )
            .hrid(API_ID)
            .environmentId(ENVIRONMENT_ID)
            .visibility(Api.Visibility.PRIVATE)
            .createdAt(INSTANT_NOW.atZone(ZoneId.systemDefault()))
            .updatedAt(INSTANT_NOW.atZone(ZoneId.systemDefault()))
            .deployedAt(null)
            .disableMembershipNotifications(true)
            .categories(Set.of())
            .picture(null)
            .background(null)
            .apiLifecycleState(Api.ApiLifecycleState.CREATED)
            .apiDefinitionNativeV4(
                ApiDefinitionFixtures.aNativeApiV4(null)
                    .toBuilder()
                    .id(API_ID)
                    .name("My Api")
                    .apiVersion("1.0.0")
                    .properties(List.of(Property.builder().key("prop-key").value("prop-value").build()))
                    .resources(List.of(Resource.builder().name("resource-name").type("resource-type").enabled(true).build()))
                    .listeners(
                        List.of(
                            KafkaListener.builder()
                                .host("kafka.local")
                                .port(9092)
                                .entrypoints(List.of(NativeEntrypoint.builder().type("native-type").build()))
                                .build()
                        )
                    )
                    .endpointGroups(
                        List.of(
                            NativeEndpointGroup.builder()
                                .name("default-native-group")
                                .type("native-kafka")
                                .sharedConfiguration("{\"security\":{\"protocol\":\"PLAINTEXT\"}}")
                                .endpoints(
                                    List.of(
                                        NativeEndpoint.builder()
                                            .name("default-native-endpoint")
                                            .type("native-kafka")
                                            .inheritConfiguration(true)
                                            .configuration("{\"bootstrapServers\": \"kafka.local:9001\"}")
                                            .build()
                                    )
                                )
                                .build()
                        )
                    )
                    .flows(List.of())
                    .plans(
                        Map.of(
                            "keyless-key",
                            NativePlan.builder()
                                .id(KEYLESS_PLAN_ID)
                                .name("Keyless")
                                .security(PlanSecurity.builder().type("KEY_LESS").build())
                                .mode(PlanMode.STANDARD)
                                .status(PlanStatus.PUBLISHED)
                                .flows(List.of(FlowFixtures.aNativeFlowV4().toBuilder().name("plan-flow").build()))
                                .build()
                        )
                    )
                    .tags(Set.of(TAG))
                    .build()
            )
            .groups(Set.of(GROUP_ID_1, GROUP_ID_2, DEFAULT_GROUP))
            .build();
    }

    private void enableApiPrimaryOwnerMode() {
        parametersQueryService.initWith(
            List.of(
                new Parameter(
                    Key.API_PRIMARY_OWNER_MODE.key(),
                    ENVIRONMENT_ID,
                    ParameterReferenceType.ENVIRONMENT,
                    ApiPrimaryOwnerMode.USER.name()
                )
            )
        );
    }

    private void givenExistingUsers(List<BaseUserEntity> users) {
        userCrudService.initWith(users);
        userDomainService.initWith(users);
    }

    private PageCRD getMarkdownPage(PageCRD folder) {
        return PageCRD.builder()
            .id("markdown-page-id")
            .parentId(folder.getId())
            .name("hello-markdown")
            .type(PageCRD.Type.MARKDOWN)
            .parentId("markdowns-folder-id")
            .content("Hello world!")
            .visibility(PageCRD.Visibility.PUBLIC)
            .build();
    }

    private void givenPagesPassValidation() {
        when(validationDomainService.validateAndSanitizeForUpdate(any(), anyString(), anyBoolean())).thenAnswer(call ->
            call.getArgument(0)
        );
    }

    private static Page aStoredPage(String id, String referenceId, Page.ReferenceType referenceType) {
        return Page.builder()
            .id(id)
            .name("stored-page")
            .type(Page.Type.MARKDOWN)
            .content("stored content")
            .referenceId(referenceId)
            .referenceType(referenceType)
            .visibility(Page.Visibility.PUBLIC)
            .build();
    }

    private static PageCRD aMarkdownPageCRD(String id, String parentId) {
        return PageCRD.builder()
            .id(id)
            .name("imported-page")
            .type(PageCRD.Type.MARKDOWN)
            .parentId(parentId)
            .content("imported content")
            .visibility(PageCRD.Visibility.PUBLIC)
            .build();
    }

    private PageCRD getMarkdownsFolderPage() {
        return PageCRD.builder()
            .id("markdowns-folder-id")
            .hrid("markdowns-folder")
            .name("markdowns")
            .type(PageCRD.Type.FOLDER)
            .visibility(PageCRD.Visibility.PUBLIC)
            .build();
    }
}
