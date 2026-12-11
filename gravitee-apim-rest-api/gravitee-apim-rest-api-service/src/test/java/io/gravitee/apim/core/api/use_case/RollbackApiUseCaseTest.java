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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.assertj.core.api.SoftAssertions.assertSoftly;
import static org.assertj.core.groups.Tuple.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.core.JsonProcessingException;
import fixtures.ApiModelFixtures;
import fixtures.core.model.ApiFixtures;
import fixtures.core.model.AuditInfoFixtures;
import fixtures.core.model.PlanFixtures;
import fixtures.definition.ApiDefinitionFixtures;
import inmemory.*;
import inmemory.ApiCrudServiceInMemory;
import inmemory.AuditCrudServiceInMemory;
import inmemory.CredentialCrudServiceInMemory;
import inmemory.EventCrudInMemory;
import inmemory.EventQueryServiceInMemory;
import inmemory.FlowCrudServiceInMemory;
import inmemory.InMemoryAlternative;
import inmemory.PlanCrudServiceInMemory;
import inmemory.PlanQueryServiceInMemory;
import inmemory.SubscriptionQueryServiceInMemory;
import inmemory.UserCrudServiceInMemory;
import io.gravitee.apim.core.api.domain_service.ApiIndexerDomainService;
import io.gravitee.apim.core.api.domain_service.ApiMetadataDecoderDomainService;
import io.gravitee.apim.core.api.domain_service.ApiStateDomainService;
import io.gravitee.apim.core.api.domain_service.DeployApiInternalFlowDomainService;
import io.gravitee.apim.core.api.domain_service.UpdateApiDomainService;
import io.gravitee.apim.core.api.domain_service.UpdateNativeApiDomainService;
import io.gravitee.apim.core.api.domain_service.property.PropertyDomainService;
import io.gravitee.apim.core.audit.domain_service.AuditDomainService;
import io.gravitee.apim.core.audit.model.AuditEntity;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.audit.model.event.ApiAuditEvent;
import io.gravitee.apim.core.audit.model.event.PlanAuditEvent;
import io.gravitee.apim.core.cluster.domain_service.ClusterBindingPermissionDomainService;
import io.gravitee.apim.core.cluster.exception.ClusterBindingNotAllowedException;
import io.gravitee.apim.core.cluster.model.Cluster;
import io.gravitee.apim.core.deployment.service_provider.ApiDeploymentContributions;
import io.gravitee.apim.core.deployment.service_provider.ApiDeploymentGate;
import io.gravitee.apim.core.event.model.Event;
import io.gravitee.apim.core.exception.ConflictDomainException;
import io.gravitee.apim.core.exception.TechnicalDomainException;
import io.gravitee.apim.core.exception.ValidationDomainException;
import io.gravitee.apim.core.membership.domain_service.ApiPrimaryOwnerDomainService;
import io.gravitee.apim.core.membership.model.Membership;
import io.gravitee.apim.core.membership.model.Role;
import io.gravitee.apim.core.notification.domain_service.TriggerNotificationDomainService;
import io.gravitee.apim.core.permission.domain_service.PermissionDomainService;
import io.gravitee.apim.core.plan.domain_service.ClosePlanDomainService;
import io.gravitee.apim.core.plan.domain_service.CreatePlanDomainService;
import io.gravitee.apim.core.plan.domain_service.DeprecatePlanDomainService;
import io.gravitee.apim.core.plan.domain_service.UpdatePlanDomainService;
import io.gravitee.apim.core.plan.model.Plan;
import io.gravitee.apim.core.search.model.IndexableApi;
import io.gravitee.apim.core.secret.domain_service.SecretReferencePermissionDomainService;
import io.gravitee.apim.core.secret.exception.SecretReferenceNotAllowedException;
import io.gravitee.apim.core.subscription.domain_service.CloseSubscriptionDomainService;
import io.gravitee.apim.core.user.model.BaseUserEntity;
import io.gravitee.apim.infra.adapter.ApiAdapter;
import io.gravitee.apim.infra.adapter.GraviteeJacksonMapper;
import io.gravitee.apim.infra.credential.SpelSecretExpressionParser;
import io.gravitee.apim.infra.domain_service.api.ApiStateDomainServiceLegacyWrapper;
import io.gravitee.apim.infra.domain_service.api.CategoryDomainServiceImpl;
import io.gravitee.apim.infra.domain_service.api.UpdateApiDomainServiceImpl;
import io.gravitee.apim.infra.json.jackson.JacksonJsonDiffProcessor;
import io.gravitee.apim.infra.template.FreemarkerTemplateProcessor;
import io.gravitee.common.util.DataEncryptor;
import io.gravitee.common.utils.TimeProvider;
import io.gravitee.definition.model.*;
import io.gravitee.definition.model.cluster.ClusterType;
import io.gravitee.definition.model.flow.Flow;
import io.gravitee.definition.model.guardrail.GuardrailSteps;
import io.gravitee.definition.model.v4.ApiType;
import io.gravitee.definition.model.v4.flow.AbstractFlow;
import io.gravitee.definition.model.v4.listener.entrypoint.Entrypoint;
import io.gravitee.definition.model.v4.nativeapi.NativeApiServices;
import io.gravitee.definition.model.v4.plan.PlanStatus;
import io.gravitee.definition.model.v4.property.Property;
import io.gravitee.repository.management.api.ApiCategoryOrderRepository;
import io.gravitee.repository.management.model.Api;
import io.gravitee.repository.management.model.ApiLifecycleState;
import io.gravitee.repository.management.model.LifecycleState;
import io.gravitee.repository.management.model.Visibility;
import io.gravitee.rest.api.model.EventType;
import io.gravitee.rest.api.model.context.OriginContext;
import io.gravitee.rest.api.model.v4.api.UpdateApiEntity;
import io.gravitee.rest.api.service.common.ExecutionContext;
import io.gravitee.rest.api.service.common.UuidString;
import io.gravitee.rest.api.service.converter.CategoryMapper;
import io.gravitee.rest.api.service.exceptions.ApiNotDeployableException;
import io.gravitee.rest.api.service.v4.ApiService;
import java.sql.Date;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class RollbackApiUseCaseTest {

    private static final Instant INSTANT_NOW = Instant.parse("2023-10-22T10:15:30Z");
    private static final String ORGANIZATION_ID = "organization-id";
    private static final String ENVIRONMENT_ID = "environment-id";
    private static final String API_ID = "my-id";
    private static final String USER_ID = "user-id";
    private static final AuditInfo AUDIT_INFO = AuditInfoFixtures.anAuditInfo(ORGANIZATION_ID, ENVIRONMENT_ID, USER_ID);

    private final AuditCrudServiceInMemory auditCrudService = new AuditCrudServiceInMemory();
    private final EventCrudInMemory eventCrudService = new EventCrudInMemory();
    private final EventLatestCrudInMemory eventLatestCrudService = new EventLatestCrudInMemory();
    private final EventLatestQueryServiceInMemory deployments = new EventLatestQueryServiceInMemory();
    private final EventQueryServiceInMemory eventQueryService = new EventQueryServiceInMemory();
    private final PlanCrudServiceInMemory planCrudService = new PlanCrudServiceInMemory();
    private final PlanQueryServiceInMemory planQueryService = new PlanQueryServiceInMemory();
    private final UserCrudServiceInMemory userCrudService = new UserCrudServiceInMemory();
    private final SubscriptionQueryServiceInMemory subscriptionCrudService = new SubscriptionQueryServiceInMemory();
    private final ApiCrudServiceInMemory apiCrudService = new ApiCrudServiceInMemory();
    private final ApiDefinitionCrudServiceInMemory definitions = new ApiDefinitionCrudServiceInMemory(apiCrudService);
    private final ApiQueryServiceInMemory apiQueryService = new ApiQueryServiceInMemory(apiCrudService);
    private final SubscriptionQueryServiceInMemory subscriptionQueryService = new SubscriptionQueryServiceInMemory();
    private final FlowCrudServiceInMemory flowCrudService = new FlowCrudServiceInMemory();
    private final ApiStateDomainService apiStateDomainService = mock(ApiStateDomainServiceLegacyWrapper.class);
    private final ApiMetadataQueryServiceInMemory metadataQueryService = new ApiMetadataQueryServiceInMemory();
    private final ApiCategoryQueryServiceInMemory apiCategoryQueryService = new ApiCategoryQueryServiceInMemory();
    private final IndexerInMemory indexer = new IndexerInMemory();
    private final GroupQueryServiceInMemory groupQueryService = new GroupQueryServiceInMemory();
    private final MembershipQueryServiceInMemory membershipQueryService = new MembershipQueryServiceInMemory();
    private final MembershipCrudServiceInMemory membershipCrudService = new MembershipCrudServiceInMemory();
    private final RoleQueryServiceInMemory roleQueryService = new RoleQueryServiceInMemory();
    private final ClusterQueryServiceInMemory clusterQueryService = new ClusterQueryServiceInMemory();
    private final PermissionDomainService permissionDomainService = mock(PermissionDomainService.class);
    private final ApiDeploymentGate apiDeploymentValidator = mock(ApiDeploymentGate.class);
    /** What a module answers for the API's plans, by definition; empty when none manages them. */
    private Optional<List<io.gravitee.definition.model.v4.plan.Plan>> contributedPlans = Optional.empty();
    private Function<io.gravitee.definition.model.v4.Api, Optional<List<io.gravitee.definition.model.v4.plan.Plan>>> contribution =
        definition -> contributedPlans;
    private final ApiDeploymentContributions deploymentContributions = (organizationId, environmentId, definition) ->
        contribution.apply(definition);

    @Mock
    CreatePlanDomainService createPlanDomainService;

    @Mock
    UpdatePlanDomainService updatePlanDomainService;

    ApiService delegateApiService = mock(ApiService.class);
    DataEncryptor dataEncryptor = mock(DataEncryptor.class);
    UpdateApiDomainService updateApiDomainService = new UpdateApiDomainServiceImpl(delegateApiService, apiCrudService);
    ApiPrimaryOwnerDomainService apiPrimaryOwnerDomainService;

    RollbackApiUseCase useCase;

    Api existingApi;

    @BeforeAll
    static void beforeAll() {
        UuidString.overrideGenerator(() -> "generated-id");
        TimeProvider.overrideClock(Clock.fixed(INSTANT_NOW, ZoneId.systemDefault()));
    }

    @AfterAll
    static void afterAll() {
        UuidString.reset();
        TimeProvider.overrideClock(Clock.systemDefaultZone());
    }

    @BeforeEach
    void setUp() {
        var auditDomainService = new AuditDomainService(auditCrudService, userCrudService, new JacksonJsonDiffProcessor());
        var closeSubscriptionDomainService = mock(CloseSubscriptionDomainService.class);
        var closePlanDomainService = new ClosePlanDomainService(
            planCrudService,
            subscriptionCrudService,
            closeSubscriptionDomainService,
            auditDomainService
        );
        this.apiPrimaryOwnerDomainService = new ApiPrimaryOwnerDomainService(
            auditDomainService,
            groupQueryService,
            membershipCrudService,
            membershipQueryService,
            roleQueryService,
            userCrudService
        );
        var apiIndexerDomainService = new ApiIndexerDomainService(
            new ApiMetadataDecoderDomainService(metadataQueryService, new FreemarkerTemplateProcessor()),
            this.apiPrimaryOwnerDomainService,
            apiCategoryQueryService,
            indexer
        );

        var updateNativeApiDomainService = new UpdateNativeApiDomainService(
            apiCrudService,
            planQueryService,
            mock(DeprecatePlanDomainService.class),
            mock(TriggerNotificationDomainService.class),
            flowCrudService,
            new CategoryDomainServiceImpl(mock(CategoryMapper.class), mock(ApiCategoryOrderRepository.class)),
            auditDomainService,
            apiIndexerDomainService
        );

        useCase = new RollbackApiUseCase(
            eventQueryService,
            apiCrudService,
            updateApiDomainService,
            planQueryService,
            createPlanDomainService,
            updatePlanDomainService,
            closePlanDomainService,
            planCrudService,
            auditDomainService,
            flowCrudService,
            apiIndexerDomainService,
            this.apiPrimaryOwnerDomainService,
            apiStateDomainService,
            updateNativeApiDomainService,
            new PropertyDomainService(dataEncryptor),
            new ClusterBindingPermissionDomainService(clusterQueryService, permissionDomainService, GraviteeJacksonMapper.getInstance()),
            new DeployApiInternalFlowDomainService(definitions, eventCrudService, eventLatestCrudService, deployments),
            apiDeploymentValidator,
            new SecretReferencePermissionDomainService(
                new SpelSecretExpressionParser(),
                permissionDomainService,
                new CredentialCrudServiceInMemory(),
                GraviteeJacksonMapper.getInstance()
            ),
            deploymentContributions
        );

        this.initializePrimaryOwnerData();

        // Add existing API
        existingApi = apiV4().build();
        apiCrudService.create(ApiAdapter.INSTANCE.toCoreModel(existingApi));
    }

    @AfterEach
    void tearDown() {
        Stream.of(
            auditCrudService,
            eventCrudService,
            eventLatestCrudService,
            deployments,
            eventQueryService,
            planCrudService,
            planQueryService,
            userCrudService,
            subscriptionCrudService,
            apiCrudService,
            subscriptionQueryService,
            flowCrudService,
            clusterQueryService
        ).forEach(InMemoryAlternative::reset);
        reset(delegateApiService);
    }

    @Test
    void should_not_rollback_an_api_deployed_from_a_kubernetes_config_map() {
        var current = apiCrudService.get(API_ID);
        current.setOriginContext(
            new OriginContext.Kubernetes(OriginContext.Kubernetes.Mode.FULLY_MANAGED, OriginContext.Origin.KUBERNETES.name())
        );
        apiCrudService.update(current);

        var throwable = catchThrowable(() -> useCase.execute(new RollbackApiUseCase.Input(API_ID, "event-id", AUDIT_INFO)));

        assertSoftly(softly -> {
            softly
                .assertThat(throwable)
                .isInstanceOf(ValidationDomainException.class)
                .hasMessage(
                    "Cannot roll back an API whose syncFrom is KUBERNETES: roll back its resource in Kubernetes, or detach the API first."
                );
            softly.assertThat(apiCrudService.get(API_ID).getName()).isEqualTo("api-name");
            softly.assertThat(apiCrudService.get(API_ID).getOriginContext()).isInstanceOf(OriginContext.Kubernetes.class);
            softly.assertThat(eventCrudService.storage()).isEmpty();
        });
        verifyNoInteractions(delegateApiService);
    }

    @Test
    void should_not_rollback_api_when_no_previous_event() {
        // Given
        var eventId = "event-not-found-id";

        // When
        var throwable = catchThrowable(() -> useCase.execute(new RollbackApiUseCase.Input(API_ID, eventId, AUDIT_INFO)));

        // Then
        assertThat(throwable).isInstanceOf(ValidationDomainException.class).hasMessageContaining("is not a deployment of the api");
    }

    @Test
    void should_not_rollback_api_when_event_is_not_publish() {
        // Given
        var event = Event.builder().id("event-id").type(EventType.START_API).environments(Set.of(ENVIRONMENT_ID)).payload("{}").build();
        eventQueryService.initWith(List.of(event));

        // When
        var throwable = catchThrowable(() -> useCase.execute(new RollbackApiUseCase.Input(API_ID, event.getId(), AUDIT_INFO)));

        // Then
        assertThat(throwable).isInstanceOf(ValidationDomainException.class).hasMessageContaining("is not a deployment of the api");
    }

    /**
     * The caller hands over an event id, and the permission filter checked the API of the URL: a deployment of
     * another environment is another tenant's, and restoring it here would spend this authorization on it.
     */
    @Test
    void should_not_rollback_api_from_an_event_of_another_environment() throws JsonProcessingException {
        var event = givenARevisionRunning(null);
        eventQueryService.initWith(List.of(event.toBuilder().environments(Set.of("another-environment")).build()));

        var throwable = catchThrowable(() -> useCase.execute(new RollbackApiUseCase.Input(API_ID, event.getId(), AUDIT_INFO)));

        assertSoftly(softly -> {
            softly.assertThat(throwable).as("an event of another environment").isInstanceOf(ValidationDomainException.class);
            softly.assertThat(eventCrudService.storage()).as("events written").isEmpty();
            softly.assertThat(apiCrudService.get(API_ID).getName()).as("stored api name").isEqualTo("api-name");
        });
    }

    /** The event names the API to restore, and the permission filter checked another one: the two must be the same. */
    @Test
    void should_not_rollback_api_from_an_event_of_another_api() throws JsonProcessingException {
        var event = givenARevisionRunning(null);

        var throwable = catchThrowable(() -> useCase.execute(new RollbackApiUseCase.Input("another-api", event.getId(), AUDIT_INFO)));

        assertSoftly(softly -> {
            softly.assertThat(throwable).as("an event of another api").isInstanceOf(ValidationDomainException.class);
            softly.assertThat(eventCrudService.storage()).as("events written").isEmpty();
            softly.assertThat(apiCrudService.get(API_ID).getName()).as("stored api name").isEqualTo("api-name");
        });
    }

    @Test
    void should_not_rollback_api_when_event_payload_is_null() {
        // Given
        var event = Event.builder().id("event-id").type(EventType.PUBLISH_API).environments(Set.of(ENVIRONMENT_ID)).build();
        eventQueryService.initWith(List.of(event));

        // When
        var throwable = catchThrowable(() -> useCase.execute(new RollbackApiUseCase.Input(API_ID, event.getId(), AUDIT_INFO)));

        // Then
        assertThat(throwable).isInstanceOf(ValidationDomainException.class).hasMessageContaining("is not a deployment of the api");
    }

    @Test
    void should_not_rollback_api_when_api_definition_version_is_null() {
        // Given
        var event = Event.builder()
            .id("event-id")
            .type(EventType.PUBLISH_API)
            .environments(Set.of(ENVIRONMENT_ID))
            .payload("{\"id\":\"" + API_ID + "\"}")
            .build();
        eventQueryService.initWith(List.of(event));

        // Whenx
        var throwable = catchThrowable(() -> useCase.execute(new RollbackApiUseCase.Input(API_ID, event.getId(), AUDIT_INFO)));

        // Then
        assertThat(throwable)
            .isInstanceOf(IllegalStateException.class)
            .hasMessage("Cannot rollback this API: only V2 and V4 APIs are supported (%s)".formatted(event.getId()));
    }

    @Test
    void should_not_rollback_api_when_api_definition_version_is_federated() {
        // Given
        var event = Event.builder()
            .id("event-id")
            .type(EventType.PUBLISH_API)
            .environments(Set.of(ENVIRONMENT_ID))
            .payload("{\"id\":\"" + API_ID + "\",\"definitionVersion\":\"FEDERATED\"}")
            .build();
        eventQueryService.initWith(List.of(event));

        // When
        var throwable = catchThrowable(() -> useCase.execute(new RollbackApiUseCase.Input(API_ID, event.getId(), AUDIT_INFO)));

        // Then
        assertThat(throwable)
            .isInstanceOf(IllegalStateException.class)
            .hasMessage("Cannot rollback this API: only V2 and V4 APIs are supported (%s)".formatted(event.getId()));
    }

    @Test
    void should_rollback_a_native_api() throws Exception {
        // Given a NATIVE API whose stored definition drifted from the one in the last publish event
        var deployedPlan = fixtures.definition.PlanFixtures.NativeV4Definition.aKeylessV4()
            .toBuilder()
            .id("native-plan")
            .name("deployed-plan-name")
            .bootstrapPort(9092)
            .brokerRangeStart(10)
            .brokerRangeEnd(20)
            .build();
        var deployedDefinition = ApiDefinitionFixtures.aNativeApiV4(API_ID)
            .toBuilder()
            .plans(Map.of(deployedPlan.getId(), deployedPlan))
            .tags(Set.of("deployed-tag"))
            .properties(List.of(new Property("deployed-prop", "deployed-value", false, true)))
            .services(
                new NativeApiServices(
                    io.gravitee.definition.model.v4.service.Service.builder().type("http-dynamic-properties").enabled(true).build()
                )
            )
            .build();
        apiCrudService.initWith(
            List.of(
                ApiFixtures.aNativeApi()
                    .toBuilder()
                    .id(API_ID)
                    .environmentId(ENVIRONMENT_ID)
                    .apiDefinitionNativeV4(
                        ApiDefinitionFixtures.aNativeApiV4(API_ID).toBuilder().tags(Set.of("drifted-tag")).properties(List.of()).build()
                    )
                    .build()
            )
        );

        givenExistingPlan(
            PlanFixtures.aPlanNativeV4()
                .toBuilder()
                .id("native-plan")
                .referenceId(API_ID)
                .name("drifted-plan-name")
                .planDefinitionNativeV4(
                    fixtures.definition.PlanFixtures.NativeV4Definition.aKeylessV4()
                        .toBuilder()
                        .id("native-plan")
                        .name("drifted-plan-name")
                        .bootstrapPort(7000)
                        .brokerRangeStart(1)
                        .brokerRangeEnd(2)
                        .build()
                )
                .build()
        );

        var apiRepositoryModel = io.gravitee.repository.management.model.Api.builder()
            .id(deployedDefinition.getId())
            .name(deployedDefinition.getName())
            .version(deployedDefinition.getApiVersion())
            .definitionVersion(deployedDefinition.getDefinitionVersion())
            // ApiAdapter#toApiDefinition picks NativeApi on the repository model's type, not on the definition
            .type(io.gravitee.definition.model.v4.ApiType.NATIVE)
            .description("deployed-description")
            .definition(GraviteeJacksonMapper.getInstance().writeValueAsString(deployedDefinition))
            .build();
        var event = Event.builder()
            .id("event-id")
            .type(EventType.PUBLISH_API)
            .environments(Set.of(ENVIRONMENT_ID))
            .payload(GraviteeJacksonMapper.getInstance().writeValueAsString(apiRepositoryModel))
            .build();
        eventQueryService.initWith(List.of(event));

        // When
        useCase.execute(new RollbackApiUseCase.Input(API_ID, event.getId(), AUDIT_INFO));

        // Then the stored definition carries the deployed one again
        var rolledBack = apiCrudService.get(API_ID);
        assertSoftly(softly -> {
            var definition = rolledBack.getApiDefinitionNativeV4();
            softly.assertThat(definition).isNotNull();
            softly.assertThat(definition.getTags()).containsExactly("deployed-tag");
            softly.assertThat(definition.getProperties()).extracting(Property::getKey).containsExactly("deployed-prop");
            softly.assertThat(definition.getServices()).isNotNull();
            softly.assertThat(definition.getServices().getDynamicProperty().getType()).isEqualTo("http-dynamic-properties");
            // the description is not stored in the definition, it comes from the event payload
            softly.assertThat(rolledBack.getDescription()).isEqualTo("deployed-description");
        });
        // the plan is rolled back too, port routing included - it is part of the deployed definition
        var planCaptor = ArgumentCaptor.forClass(io.gravitee.apim.core.plan.model.Plan.class);
        verify(updatePlanDomainService).update(planCaptor.capture(), any(), any(), any(), any());
        assertSoftly(softly -> {
            var rolledBackPlan = planCaptor.getValue().getPlanDefinitionNativeV4();
            softly.assertThat(rolledBackPlan.getName()).isEqualTo("deployed-plan-name");
            softly.assertThat(rolledBackPlan.getBootstrapPort()).isEqualTo(9092);
            softly.assertThat(rolledBackPlan.getBrokerRangeStart()).isEqualTo(10);
            softly.assertThat(rolledBackPlan.getBrokerRangeEnd()).isEqualTo(20);
        });

        assertRollbackAuditHasBeenCreated();
    }

    @Test
    void should_refuse_a_native_rollback_moving_to_a_connection_of_a_cluster_the_user_is_not_a_member_of() throws Exception {
        clusterQueryService.initWith(
            List.of(
                Cluster.builder()
                    .id("prod-id")
                    .crossId("prod")
                    .name("Production")
                    .type(ClusterType.KAFKA_CLUSTER)
                    .environmentId(ENVIRONMENT_ID)
                    .build()
            )
        );
        var stored = ApiFixtures.aNativeApiBoundToCluster(
            API_ID,
            ENVIRONMENT_ID,
            io.gravitee.apim.core.api.model.Api.LifecycleState.STARTED,
            "prod",
            "sasl"
        );
        apiCrudService.initWith(List.of(stored));
        var deployedDefinition = ApiFixtures.aNativeApiBoundToCluster(
            API_ID,
            ENVIRONMENT_ID,
            io.gravitee.apim.core.api.model.Api.LifecycleState.STARTED,
            "prod",
            "plain"
        ).getApiDefinitionNativeV4();
        var apiRepositoryModel = io.gravitee.repository.management.model.Api.builder()
            .id(API_ID)
            .name(deployedDefinition.getName())
            .definitionVersion(DefinitionVersion.V4)
            .type(ApiType.NATIVE)
            .definition(GraviteeJacksonMapper.getInstance().writeValueAsString(deployedDefinition))
            .build();
        var event = Event.builder()
            .id("event-id")
            .type(EventType.PUBLISH_API)
            .environments(Set.of(ENVIRONMENT_ID))
            .payload(GraviteeJacksonMapper.getInstance().writeValueAsString(apiRepositoryModel))
            .build();
        eventQueryService.initWith(List.of(event));

        var throwable = catchThrowable(() -> useCase.execute(new RollbackApiUseCase.Input(API_ID, event.getId(), AUDIT_INFO)));

        assertThat(throwable).isInstanceOf(ClusterBindingNotAllowedException.class).hasMessageContaining("[Production]");
        assertThat(
            apiCrudService.get(API_ID).getApiDefinitionNativeV4().getEndpointGroups().get(0).getEndpoints().get(0).getConfiguration()
        ).contains("\"sasl\"");
    }

    @Test
    void should_rollback_a_native_api_keeping_the_encryption_of_properties_stored_encrypted() throws Exception {
        apiCrudService.initWith(
            List.of(
                ApiFixtures.aNativeApi()
                    .toBuilder()
                    .id(API_ID)
                    .environmentId(ENVIRONMENT_ID)
                    .apiDefinitionNativeV4(
                        ApiDefinitionFixtures.aNativeApiV4(API_ID)
                            .toBuilder()
                            .properties(List.of(Property.builder().key("secret").value("current-ciphertext").encrypted(true).build()))
                            .build()
                    )
                    .build()
            )
        );
        when(dataEncryptor.encrypt("old")).thenReturn("old-ciphertext");

        var deployedDefinition = ApiDefinitionFixtures.aNativeApiV4(API_ID)
            .toBuilder()
            .properties(List.of(Property.builder().key("secret").value("old").build()))
            .build();
        var apiRepositoryModel = io.gravitee.repository.management.model.Api.builder()
            .id(deployedDefinition.getId())
            .name(deployedDefinition.getName())
            .version(deployedDefinition.getApiVersion())
            .definitionVersion(deployedDefinition.getDefinitionVersion())
            .type(io.gravitee.definition.model.v4.ApiType.NATIVE)
            .definition(GraviteeJacksonMapper.getInstance().writeValueAsString(deployedDefinition))
            .build();
        var event = Event.builder()
            .id("event-id")
            .type(EventType.PUBLISH_API)
            .environments(Set.of(ENVIRONMENT_ID))
            .payload(GraviteeJacksonMapper.getInstance().writeValueAsString(apiRepositoryModel))
            .build();
        eventQueryService.initWith(List.of(event));

        useCase.execute(new RollbackApiUseCase.Input(API_ID, event.getId(), AUDIT_INFO));

        assertThat(apiCrudService.get(API_ID).getApiDefinitionNativeV4().getProperties())
            .extracting(Property::getKey, Property::getValue, Property::isEncrypted)
            .containsExactly(tuple("secret", "old-ciphertext", true));
    }

    @Test
    void should_not_rollback_api_when_api_definition_version_is_not_v4() {
        // Given
        var event = Event.builder()
            .id("event-id")
            .type(EventType.PUBLISH_API)
            .environments(Set.of(ENVIRONMENT_ID))
            .payload("{\"id\":\"" + API_ID + "\",\"definitionVersion\":\"1.0.0\"}")
            .build();
        eventQueryService.initWith(List.of(event));

        // When
        var throwable = catchThrowable(() -> useCase.execute(new RollbackApiUseCase.Input(API_ID, event.getId(), AUDIT_INFO)));

        // Then
        assertThat(throwable)
            .isInstanceOf(IllegalStateException.class)
            .hasMessage("Cannot rollback this API: only V2 and V4 APIs are supported (%s)".formatted(event.getId()));
    }

    @Test
    void should_rollback_api() throws JsonProcessingException {
        // Given

        // Api definition contained in the Api repository
        var eventApiDefinition = io.gravitee.definition.model.v4.Api.builder()
            .id(existingApi.getId())
            .name("api-previous-name")
            .apiVersion("api-previous-version")
            .listeners(
                List.of(
                    io.gravitee.definition.model.v4.listener.http.HttpListener.builder()
                        .paths(List.of(io.gravitee.definition.model.v4.listener.http.Path.builder().path("/api-previous-path").build()))
                        .entrypoints(List.of(Entrypoint.builder().type("http-proxy").configuration("{}").build()))
                        .build()
                )
            )
            .flows(List.of(io.gravitee.definition.model.v4.flow.Flow.builder().name("api-previous-flow-name").build()))
            .build();

        // Api repository contained in the Event payload
        var apiRepositoryModel = io.gravitee.repository.management.model.Api.builder()
            .id(eventApiDefinition.getId())
            .name(eventApiDefinition.getName())
            .version(eventApiDefinition.getApiVersion())
            .definitionVersion(eventApiDefinition.getDefinitionVersion())
            .description("api-previous-api-description")
            .visibility(io.gravitee.repository.management.model.Visibility.PUBLIC)
            .definition(GraviteeJacksonMapper.getInstance().writeValueAsString(eventApiDefinition))
            .build();

        // Event
        var event = Event.builder()
            .id("event-id")
            .type(EventType.PUBLISH_API)
            .environments(Set.of(ENVIRONMENT_ID))
            .payload(GraviteeJacksonMapper.getInstance().writeValueAsString(apiRepositoryModel))
            .build();
        eventQueryService.initWith(List.of(event));

        // Simulate the update of the API
        when(
            delegateApiService.update(
                eq(new ExecutionContext(ORGANIZATION_ID, ENVIRONMENT_ID)),
                eq(existingApi.getId()),
                any(),
                eq(false),
                eq(USER_ID)
            )
        ).thenAnswer(invocation -> {
            var api = apiCrudService.get(existingApi.getId());
            api.setUpdatedAt(INSTANT_NOW.atZone(ZoneId.systemDefault()));
            apiCrudService.update(api);
            return ApiModelFixtures.aModelHttpApiV4()
                .toBuilder()
                .id(existingApi.getId())
                .updatedAt(Date.from(INSTANT_NOW.atZone(ZoneId.systemDefault()).toInstant()))
                .build();
        });

        // When
        useCase.execute(new RollbackApiUseCase.Input(API_ID, event.getId(), AUDIT_INFO));

        // Then
        verify(delegateApiService).update(
            eq(new ExecutionContext(ORGANIZATION_ID, ENVIRONMENT_ID)),
            eq(existingApi.getId()),
            argThat(updateApiEntity -> {
                // Rollbacked with previous values
                assertThat(updateApiEntity.getName()).isEqualTo("api-previous-name");
                assertThat(updateApiEntity.getApiVersion()).isEqualTo("api-previous-version");
                assertThat(updateApiEntity.getListeners().getFirst().getEntrypoints().getFirst()).isEqualTo(
                    Entrypoint.builder().type("http-proxy").configuration("{}").build()
                );
                assertThat(
                    ((io.gravitee.definition.model.v4.listener.http.HttpListener) updateApiEntity.getListeners().getFirst()).getPaths()
                        .getFirst()
                        .getPath()
                ).isEqualTo("/api-previous-path");
                assertThat(updateApiEntity.getFlows()).map(AbstractFlow::getName).first().isEqualTo("api-previous-flow-name");

                // Not rollbacked
                assertThat(updateApiEntity.getDescription()).isEqualTo("api-previous-api-description");
                assertThat(updateApiEntity.getVisibility().name()).isEqualTo(existingApi.getVisibility().name());
                return true;
            }),
            eq(false),
            eq(USER_ID)
        );

        assertRollbackAuditHasBeenCreated();
    }

    @Test
    void should_rollback_an_api_managed_by_automation_that_deploys_through_management() throws JsonProcessingException {
        var current = apiCrudService.get(API_ID);
        current.setOriginContext(
            new OriginContext.Kubernetes(OriginContext.Kubernetes.Mode.FULLY_MANAGED, OriginContext.Origin.MANAGEMENT.name())
        );
        apiCrudService.update(current);
        var eventApiDefinition = io.gravitee.definition.model.v4.Api.builder()
            .id(existingApi.getId())
            .name("api-previous-name")
            .apiVersion("api-previous-version")
            .build();
        var apiRepositoryModel = io.gravitee.repository.management.model.Api.builder()
            .id(eventApiDefinition.getId())
            .name(eventApiDefinition.getName())
            .version(eventApiDefinition.getApiVersion())
            .definitionVersion(eventApiDefinition.getDefinitionVersion())
            .definition(GraviteeJacksonMapper.getInstance().writeValueAsString(eventApiDefinition))
            .build();
        var event = Event.builder()
            .id("event-id")
            .type(EventType.PUBLISH_API)
            .environments(Set.of(ENVIRONMENT_ID))
            .payload(GraviteeJacksonMapper.getInstance().writeValueAsString(apiRepositoryModel))
            .build();
        eventQueryService.initWith(List.of(event));
        when(delegateApiService.update(any(), eq(existingApi.getId()), any(), eq(false), eq(USER_ID))).thenReturn(
            ApiModelFixtures.aModelHttpApiV4().toBuilder().id(existingApi.getId()).build()
        );

        useCase.execute(new RollbackApiUseCase.Input(API_ID, event.getId(), AUDIT_INFO));

        verify(delegateApiService).update(
            any(),
            eq(existingApi.getId()),
            argThat(updateApiEntity -> "api-previous-name".equals(updateApiEntity.getName())),
            eq(false),
            eq(USER_ID)
        );
    }

    @Test
    void should_rollback_api_keeping_the_encryption_of_properties_stored_encrypted() throws Exception {
        var current = apiCrudService.get(existingApi.getId());
        current
            .getApiDefinitionHttpV4()
            .setProperties(List.of(Property.builder().key("secret").value("current-ciphertext").encrypted(true).build()));
        apiCrudService.update(current);
        when(dataEncryptor.encrypt("old")).thenReturn("old-ciphertext");

        var eventApiDefinition = io.gravitee.definition.model.v4.Api.builder()
            .id(existingApi.getId())
            .name("api-previous-name")
            .apiVersion("api-previous-version")
            .properties(List.of(Property.builder().key("secret").value("old").build()))
            .build();
        var apiRepositoryModel = io.gravitee.repository.management.model.Api.builder()
            .id(eventApiDefinition.getId())
            .name(eventApiDefinition.getName())
            .version(eventApiDefinition.getApiVersion())
            .definitionVersion(eventApiDefinition.getDefinitionVersion())
            .visibility(io.gravitee.repository.management.model.Visibility.PUBLIC)
            .definition(GraviteeJacksonMapper.getInstance().writeValueAsString(eventApiDefinition))
            .build();
        var event = Event.builder()
            .id("event-id")
            .type(EventType.PUBLISH_API)
            .environments(Set.of(ENVIRONMENT_ID))
            .payload(GraviteeJacksonMapper.getInstance().writeValueAsString(apiRepositoryModel))
            .build();
        eventQueryService.initWith(List.of(event));
        when(delegateApiService.update(any(), eq(existingApi.getId()), any(), eq(false), eq(USER_ID))).thenReturn(
            ApiModelFixtures.aModelHttpApiV4().toBuilder().id(existingApi.getId()).build()
        );

        useCase.execute(new RollbackApiUseCase.Input(API_ID, event.getId(), AUDIT_INFO));

        var updateApiEntity = ArgumentCaptor.forClass(UpdateApiEntity.class);
        verify(delegateApiService).update(any(), eq(existingApi.getId()), updateApiEntity.capture(), eq(false), eq(USER_ID));
        assertThat(updateApiEntity.getValue().getProperties())
            .extracting(Property::getKey, Property::getValue, Property::isEncrypted)
            .containsExactly(tuple("secret", "old-ciphertext", true));
    }

    @Test
    void should_refuse_a_rollback_bringing_back_a_store_secret_reference_without_the_secret_read_permission() throws Exception {
        var eventApiDefinition = io.gravitee.definition.model.v4.Api.builder()
            .id(existingApi.getId())
            .name("api-previous-name")
            .apiVersion("api-previous-version")
            .properties(
                List.of(
                    Property.builder().key("db").value("{#secrets.get('/gravitee/db-password:value?envId=" + ENVIRONMENT_ID + "')}").build()
                )
            )
            .build();
        var apiRepositoryModel = io.gravitee.repository.management.model.Api.builder()
            .id(eventApiDefinition.getId())
            .name(eventApiDefinition.getName())
            .version(eventApiDefinition.getApiVersion())
            .definitionVersion(eventApiDefinition.getDefinitionVersion())
            .visibility(io.gravitee.repository.management.model.Visibility.PUBLIC)
            .definition(GraviteeJacksonMapper.getInstance().writeValueAsString(eventApiDefinition))
            .build();
        var event = Event.builder()
            .id("event-id")
            .type(EventType.PUBLISH_API)
            .environments(Set.of(ENVIRONMENT_ID))
            .payload(GraviteeJacksonMapper.getInstance().writeValueAsString(apiRepositoryModel))
            .build();
        eventQueryService.initWith(List.of(event));

        var throwable = catchThrowable(() -> useCase.execute(new RollbackApiUseCase.Input(API_ID, event.getId(), AUDIT_INFO)));

        assertThat(throwable).isInstanceOf(SecretReferenceNotAllowedException.class);
        verify(delegateApiService, never()).update(any(), any(), any(), anyBoolean(), any());
    }

    @Test
    void should_rollback_api_with_null_resources_and_responseTemplates() throws JsonProcessingException {
        // Given — an event whose definition has no resources and no responseTemplates (as created by
        // the original deploy before any management-API update touched those fields)
        var eventApiDefinition = io.gravitee.definition.model.v4.Api.builder()
            .id(existingApi.getId())
            .name("api-previous-name")
            .apiVersion("api-previous-version")
            .listeners(
                List.of(
                    io.gravitee.definition.model.v4.listener.http.HttpListener.builder()
                        .paths(List.of(io.gravitee.definition.model.v4.listener.http.Path.builder().path("/api-previous-path").build()))
                        .entrypoints(List.of(Entrypoint.builder().type("http-proxy").configuration("{}").build()))
                        .build()
                )
            )
            // resources and responseTemplates intentionally absent (null in definition)
            .build();

        var apiRepositoryModel = io.gravitee.repository.management.model.Api.builder()
            .id(eventApiDefinition.getId())
            .name(eventApiDefinition.getName())
            .version(eventApiDefinition.getApiVersion())
            .definitionVersion(eventApiDefinition.getDefinitionVersion())
            .definition(GraviteeJacksonMapper.getInstance().writeValueAsString(eventApiDefinition))
            .build();

        var event = Event.builder()
            .id("event-id")
            .type(EventType.PUBLISH_API)
            .environments(Set.of(ENVIRONMENT_ID))
            .payload(GraviteeJacksonMapper.getInstance().writeValueAsString(apiRepositoryModel))
            .build();
        eventQueryService.initWith(List.of(event));

        when(
            delegateApiService.update(
                eq(new ExecutionContext(ORGANIZATION_ID, ENVIRONMENT_ID)),
                eq(existingApi.getId()),
                any(),
                eq(false),
                eq(USER_ID)
            )
        ).thenAnswer(invocation -> {
            var api = apiCrudService.get(existingApi.getId());
            api.setUpdatedAt(INSTANT_NOW.atZone(ZoneId.systemDefault()));
            apiCrudService.update(api);
            return ApiModelFixtures.aModelHttpApiV4()
                .toBuilder()
                .id(existingApi.getId())
                .updatedAt(Date.from(INSTANT_NOW.atZone(ZoneId.systemDefault()).toInstant()))
                .build();
        });

        // When
        useCase.execute(new RollbackApiUseCase.Input(API_ID, event.getId(), AUDIT_INFO));

        // Then — null must be propagated, not replaced by empty-collection defaults
        verify(delegateApiService).update(
            eq(new ExecutionContext(ORGANIZATION_ID, ENVIRONMENT_ID)),
            eq(existingApi.getId()),
            argThat(updateApiEntity -> {
                assertThat(updateApiEntity.getResources()).isNull();
                assertThat(updateApiEntity.getResponseTemplates()).isNull();
                return true;
            }),
            eq(false),
            eq(USER_ID)
        );
    }

    @Test
    void should_rollback_api_with_plans() throws JsonProcessingException {
        // Given

        // Existing plan
        Plan existingPlanToUpdate = givenExistingPlan(
            PlanFixtures.aPlanHttpV4()
                .toBuilder()
                .id("plan-to-update")
                .referenceId(existingApi.getId())
                .name("plan-to-update-name")
                .description("Description not updated")
                .commentMessage("Comment message not updated")
                .build()
        );
        Plan existingPlanToClose = givenExistingPlan(
            PlanFixtures.aPlanHttpV4().toBuilder().id("plan-to-close").referenceId(existingApi.getId()).name("plan-to-close-name").build()
        );
        Plan existingPlanToRepublish = givenExistingPlan(
            PlanFixtures.aPlanHttpV4()
                .toBuilder()
                .id("plan-to-republish")
                .referenceId(existingApi.getId())
                .name("plan-to-republish-name")
                .planDefinitionHttpV4(PlanFixtures.aPlanHttpV4().getPlanDefinitionHttpV4().toBuilder().status(PlanStatus.CLOSED).build())
                .build()
        );

        // Api definition contained in the Api repository
        var eventApiDefinition = io.gravitee.definition.model.v4.Api.builder()
            .id(existingApi.getId())
            .name("api-name")
            .apiVersion("1.0.0")
            .plans(
                Map.of(
                    "plan-to-add",
                    io.gravitee.definition.model.v4.plan.Plan.builder()
                        .id("plan-to-add")
                        .name("plan-to-add-name")
                        .status(PlanStatus.PUBLISHED)
                        .flows(List.of(io.gravitee.definition.model.v4.flow.Flow.builder().name("flow-name").build()))
                        .tags(Set.of("tag"))
                        .selectionRule("selection-rule")
                        .security(io.gravitee.definition.model.v4.plan.PlanSecurity.builder().type("KEY_LESS").build())
                        .build(),
                    "plan-to-update",
                    io.gravitee.definition.model.v4.plan.Plan.builder()
                        .id(existingPlanToUpdate.getId())
                        .name("plan-to-update-name-UPDATED")
                        .status(PlanStatus.PUBLISHED)
                        .flows(List.of(io.gravitee.definition.model.v4.flow.Flow.builder().name("plan-to-update-new-flow").build()))
                        .build(),
                    "plan-to-republish",
                    io.gravitee.definition.model.v4.plan.Plan.builder()
                        .id(existingPlanToRepublish.getId())
                        .status(PlanStatus.PUBLISHED)
                        .name("plan-to-republish-name")
                        .build()
                )
            )
            .build();

        // Api repository contained in the Event payload
        var apiRepositoryModel = io.gravitee.repository.management.model.Api.builder()
            .id(eventApiDefinition.getId())
            .name(eventApiDefinition.getName())
            .version(eventApiDefinition.getApiVersion())
            .definitionVersion(eventApiDefinition.getDefinitionVersion())
            .definition(GraviteeJacksonMapper.getInstance().writeValueAsString(eventApiDefinition))
            .build();

        // Event
        var event = Event.builder()
            .id("event-id")
            .type(EventType.PUBLISH_API)
            .environments(Set.of(ENVIRONMENT_ID))
            .payload(GraviteeJacksonMapper.getInstance().writeValueAsString(apiRepositoryModel))
            .build();
        eventQueryService.initWith(List.of(event));

        // Simulate the update of the API
        when(
            delegateApiService.update(
                eq(new ExecutionContext(ORGANIZATION_ID, ENVIRONMENT_ID)),
                eq(existingApi.getId()),
                any(),
                eq(false),
                eq(USER_ID)
            )
        ).thenAnswer(invocation -> {
            var api = apiCrudService.get(existingApi.getId());
            api.setUpdatedAt(INSTANT_NOW.atZone(ZoneId.systemDefault()));
            apiCrudService.update(api);

            return ApiModelFixtures.aModelHttpApiV4()
                .toBuilder()
                .id(existingApi.getId())
                .updatedAt(Date.from(INSTANT_NOW.atZone(ZoneId.systemDefault()).toInstant()))
                .build();
        });
        // Simulate Plan creation
        when(createPlanDomainService.create(any(Plan.class), any(), any(), any())).thenAnswer(invocation -> {
            planCrudService.create(invocation.getArgument(0));
            return null;
        });

        // Simulate Plan update
        when(updatePlanDomainService.update(any(Plan.class), any(), eq(Map.of()), any(), any())).thenAnswer(invocation -> {
            planCrudService.update(invocation.getArgument(0));
            return null;
        });

        // When
        useCase.execute(new RollbackApiUseCase.Input(API_ID, event.getId(), AUDIT_INFO));

        // Then
        verify(delegateApiService).update(
            eq(new ExecutionContext(ORGANIZATION_ID, ENVIRONMENT_ID)),
            eq(existingApi.getId()),
            argThat(updateApiEntity -> {
                assertThat(updateApiEntity.getName()).isEqualTo("api-name");
                assertThat(updateApiEntity.getApiVersion()).isEqualTo("1.0.0");
                return true;
            }),
            eq(false),
            eq(USER_ID)
        );
        assertThat(planCrudService.storage()).hasSize(4);
        assertThat(planCrudService.storage())
            .extracting(Plan::getId, Plan::getPlanStatus)
            .containsExactlyInAnyOrder(
                tuple("plan-to-update", PlanStatus.PUBLISHED),
                tuple("plan-to-close", PlanStatus.CLOSED),
                tuple("plan-to-republish", PlanStatus.PUBLISHED),
                tuple("plan-to-add", PlanStatus.PUBLISHED)
            );

        // Check updated plan
        var updatedPlan = planCrudService.getById(existingPlanToUpdate.getId());
        assertThat(updatedPlan.getName()).isEqualTo("plan-to-update-name-UPDATED");
        assertThat(updatedPlan.getPlanDefinitionHttpV4().getFlows())
            .map(AbstractFlow::getName)
            .first()
            .isEqualTo("plan-to-update-new-flow");
        assertThat(updatedPlan.getDescription()).isEqualTo("Description not updated");
        assertThat(updatedPlan.getCommentMessage()).isEqualTo("Comment message not updated");

        // Check created plan
        var createdPlan = planCrudService.getById("plan-to-add");
        assertThat(createdPlan.getId()).isEqualTo("plan-to-add");
        assertThat(createdPlan.getName()).isEqualTo("plan-to-add-name");
        assertThat(createdPlan.getPlanDefinitionHttpV4().getFlows()).map(AbstractFlow::getName).first().isEqualTo("flow-name");
        assertThat(createdPlan.getPlanDefinitionHttpV4().getTags()).containsExactly("tag");
        assertThat(createdPlan.getPlanDefinitionHttpV4().getSelectionRule()).isEqualTo("selection-rule");
        assertThat(createdPlan.getPlanDefinitionHttpV4().getSecurity().getType()).isEqualTo("KEY_LESS");

        assertClosePlanAuditHasBeenCreated(existingPlanToClose);
        assertRollbackAuditHasBeenCreated();
    }

    @Test
    void should_leave_the_stored_plans_as_they_are_when_a_module_contributes_the_api_s_plans() throws JsonProcessingException {
        // Given
        Plan storedPlan = givenExistingPlan(
            PlanFixtures.aPlanHttpV4().toBuilder().id("stored-plan").referenceId(existingApi.getId()).name("stored-plan-name").build()
        );
        var contributedPlan = io.gravitee.definition.model.v4.plan.Plan.builder()
            .id("contributed-plan")
            .name("contributed-plan-name")
            .status(PlanStatus.PUBLISHED)
            .security(io.gravitee.definition.model.v4.plan.PlanSecurity.builder().type("module-security").build())
            .build();
        contributedPlans = Optional.of(List.of(contributedPlan));
        var eventApiDefinition = io.gravitee.definition.model.v4.Api.builder()
            .id(existingApi.getId())
            .name("api-name")
            .apiVersion("1.0.0")
            .plans(Map.of("contributed-plan", contributedPlan))
            .build();
        var apiRepositoryModel = io.gravitee.repository.management.model.Api.builder()
            .id(eventApiDefinition.getId())
            .name(eventApiDefinition.getName())
            .version(eventApiDefinition.getApiVersion())
            .definitionVersion(eventApiDefinition.getDefinitionVersion())
            .definition(GraviteeJacksonMapper.getInstance().writeValueAsString(eventApiDefinition))
            .build();
        var event = Event.builder()
            .id("event-id")
            .type(EventType.PUBLISH_API)
            .environments(Set.of(ENVIRONMENT_ID))
            .payload(GraviteeJacksonMapper.getInstance().writeValueAsString(apiRepositoryModel))
            .build();
        eventQueryService.initWith(List.of(event));
        when(
            delegateApiService.update(
                eq(new ExecutionContext(ORGANIZATION_ID, ENVIRONMENT_ID)),
                eq(existingApi.getId()),
                any(),
                eq(false),
                eq(USER_ID)
            )
        ).thenAnswer(invocation -> {
            var api = apiCrudService.get(existingApi.getId());
            api.setUpdatedAt(INSTANT_NOW.atZone(ZoneId.systemDefault()));
            apiCrudService.update(api);

            return ApiModelFixtures.aModelHttpApiV4()
                .toBuilder()
                .id(existingApi.getId())
                .updatedAt(Date.from(INSTANT_NOW.atZone(ZoneId.systemDefault()).toInstant()))
                .build();
        });

        // When
        useCase.execute(new RollbackApiUseCase.Input(API_ID, event.getId(), AUDIT_INFO));

        // Then
        verify(delegateApiService).update(
            eq(new ExecutionContext(ORGANIZATION_ID, ENVIRONMENT_ID)),
            eq(existingApi.getId()),
            argThat(updateApiEntity -> "api-name".equals(updateApiEntity.getName())),
            eq(false),
            eq(USER_ID)
        );
        assertThat(planCrudService.storage())
            .extracting(Plan::getId, Plan::getPlanStatus)
            .containsExactly(tuple(storedPlan.getId(), PlanStatus.PUBLISHED));
        verifyNoInteractions(createPlanDomainService, updatePlanDomainService);
        assertThat(auditCrudService.storage()).extracting(AuditEntity::getEvent).doesNotContain(PlanAuditEvent.PLAN_CLOSED.name());
        assertRollbackAuditHasBeenCreated();
    }

    @Test
    void should_refuse_a_rollback_to_a_deployment_a_module_would_give_plans_when_it_gives_the_current_api_none()
        throws JsonProcessingException {
        // Given
        contribution = definition -> definition.getInternalFlow() == null ? Optional.empty() : Optional.of(List.of(aContributedPlan()));
        var event = givenDeploymentOf(
            io.gravitee.definition.model.v4.Api.builder()
                .id(existingApi.getId())
                .name("api-name")
                .apiVersion("1.0.0")
                .internalFlow(io.gravitee.definition.model.v4.flow.Flow.builder().name("platform").enabled(true).build())
                .build()
        );

        // When
        var thrown = catchThrowable(() -> useCase.execute(new RollbackApiUseCase.Input(API_ID, event.getId(), AUDIT_INFO)));

        // Then
        assertThat(thrown).isInstanceOf(ValidationDomainException.class).hasMessageContaining("plans a module gives it would change");
        verifyNoInteractions(delegateApiService, createPlanDomainService, updatePlanDomainService);
    }

    @Test
    void should_refuse_a_rollback_to_a_deployment_a_module_would_give_no_plans_when_it_gives_the_current_api_some()
        throws JsonProcessingException {
        // Given
        var current = apiCrudService.get(existingApi.getId());
        current
            .getApiDefinitionHttpV4()
            .setInternalFlow(io.gravitee.definition.model.v4.flow.Flow.builder().name("platform").enabled(true).build());
        apiCrudService.update(current);
        Plan storedPlan = givenExistingPlan(
            PlanFixtures.aPlanHttpV4().toBuilder().id("stored-plan").referenceId(existingApi.getId()).name("stored-plan-name").build()
        );
        contribution = definition -> definition.getInternalFlow() == null ? Optional.empty() : Optional.of(List.of(aContributedPlan()));
        var event = givenDeploymentOf(
            io.gravitee.definition.model.v4.Api.builder().id(existingApi.getId()).name("api-name").apiVersion("1.0.0").build()
        );

        // When
        var thrown = catchThrowable(() -> useCase.execute(new RollbackApiUseCase.Input(API_ID, event.getId(), AUDIT_INFO)));

        // Then
        assertThat(thrown).isInstanceOf(ValidationDomainException.class).hasMessageContaining("plans a module gives it would change");
        verifyNoInteractions(delegateApiService, createPlanDomainService, updatePlanDomainService);
        assertThat(planCrudService.storage())
            .extracting(Plan::getId, Plan::getPlanStatus)
            .containsExactly(tuple(storedPlan.getId(), PlanStatus.PUBLISHED));
    }

    private static io.gravitee.definition.model.v4.plan.Plan aContributedPlan() {
        return io.gravitee.definition.model.v4.plan.Plan.builder()
            .id("contributed-plan")
            .name("contributed-plan-name")
            .status(PlanStatus.PUBLISHED)
            .security(io.gravitee.definition.model.v4.plan.PlanSecurity.builder().type("module-security").build())
            .build();
    }

    /** A deployment of {@code definition} the rollback can be asked to restore. */
    private Event givenDeploymentOf(io.gravitee.definition.model.v4.Api definition) throws JsonProcessingException {
        var apiRepositoryModel = io.gravitee.repository.management.model.Api.builder()
            .id(definition.getId())
            .name(definition.getName())
            .version(definition.getApiVersion())
            .definitionVersion(definition.getDefinitionVersion())
            .definition(GraviteeJacksonMapper.getInstance().writeValueAsString(definition))
            .build();
        var event = Event.builder()
            .id("event-id")
            .type(EventType.PUBLISH_API)
            .environments(Set.of(ENVIRONMENT_ID))
            .payload(GraviteeJacksonMapper.getInstance().writeValueAsString(apiRepositoryModel))
            .build();
        eventQueryService.initWith(List.of(event));
        return event;
    }

    @Nested
    class RollbackApiV4toV2Proxy {

        /**
         * A V2 definition holds no internal flow, so the rolled-back API runs no Guardrail: the index must say so,
         * and the gateways must stop running the steps instead of keeping them until someone deploys the API.
         */
        @Test
        void should_stop_running_the_guardrails_of_the_v4_definition() throws JsonProcessingException {
            apiCrudService.update(ApiAdapter.INSTANCE.toCoreModel(apiV4().build()));
            givenTheStoredApiRuns(guardrails("guardrail-1"));
            givenTheGatewaysRun(EventType.PUBLISH_API);
            var event = givenAV2Revision();

            useCase.execute(new RollbackApiUseCase.Input(API_ID, event.getId(), AUDIT_INFO));

            assertSoftly(softly -> {
                // the index is written from this definition, by the same targeted write; what it then answers is
                // ApiRepositoryTest's subject, on both stores
                softly
                    .assertThat(apiCrudService.get(API_ID).getApiDefinitionHttpV4())
                    .as("v4 definition the index would project, gone with the rollback")
                    .isNull();
                softly
                    .assertThat(eventCrudService.storage())
                    .as("events written")
                    .singleElement()
                    .satisfies(written -> assertThat(written.getPayload()).as("guardrail sent").doesNotContain("guardrail-1"));
            });
        }

        /**
         * The internal flow this branch republishes is empty, so there is nothing a module could refuse — and the V2
         * definition it restores is not what it hands the gateways, so the broad question is not this write's either.
         */
        @Test
        void should_not_refuse_a_rollback_a_validator_refuses_the_definition_of() throws JsonProcessingException {
            apiCrudService.update(ApiAdapter.INSTANCE.toCoreModel(apiV4().build()));
            givenTheStoredApiRuns(guardrails("guardrail-1"));
            givenTheGatewaysRun(EventType.PUBLISH_API);
            var event = givenAV2Revision();
            givenEveryValidatorRefuses();

            useCase.execute(new RollbackApiUseCase.Input(API_ID, event.getId(), AUDIT_INFO));

            assertSoftly(softly -> {
                softly
                    .assertThat(apiCrudService.get(API_ID).getApiDefinitionHttpV4())
                    .as("v4 definition of the stored API, gone with the rollback")
                    .isNull();
                softly.assertThat(eventCrudService.storage()).as("events written").hasSize(1);
            });
        }

        private Event givenAV2Revision() throws JsonProcessingException {
            var revision = io.gravitee.definition.model.Api.builder()
                .id(API_ID)
                .name("api-previous-name")
                .version("api-previous-version")
                .definitionVersion(DefinitionVersion.V2)
                .proxy(
                    io.gravitee.definition.model.Proxy.builder()
                        .virtualHosts(List.of(new io.gravitee.definition.model.VirtualHost("/api-previous-path")))
                        .groups(
                            Set.of(
                                EndpointGroup.builder()
                                    .name("default-endpoint")
                                    .endpoints(Set.of(Endpoint.builder().target("https://api.gravitee.io/echo-v2").build()))
                                    .build()
                            )
                        )
                        .build()
                )
                .plans(Map.of())
                .flows(List.of())
                .flowMode(FlowMode.BEST_MATCH)
                .build();
            var event = Event.builder()
                .id("rollback-event-id")
                .type(EventType.PUBLISH_API)
                .environments(Set.of(ENVIRONMENT_ID))
                .payload(
                    GraviteeJacksonMapper.getInstance().writeValueAsString(
                        Api.builder()
                            .id(API_ID)
                            .name(revision.getName())
                            .version(revision.getVersion())
                            .definitionVersion(DefinitionVersion.V2)
                            .definition(GraviteeJacksonMapper.getInstance().writeValueAsString(revision))
                            .build()
                    )
                )
                .build();
            eventQueryService.initWith(List.of(event));
            return event;
        }

        @Test
        void should_rollback_api() throws JsonProcessingException {
            // Given
            var existingV4Api = apiV4().build();
            apiCrudService.update(ApiAdapter.INSTANCE.toCoreModel(existingV4Api));

            givenExistingPlan(
                PlanFixtures.aPlanHttpV4()
                    .toBuilder()
                    .id("plan-to-rollback")
                    .referenceId(existingV4Api.getId())
                    .name("plan-current-name")
                    .description("Current plan description")
                    .build()
            );
            Failover failOverV2 = new Failover();
            failOverV2.setMaxAttempts(5);
            failOverV2.setRetryTimeout(1000);

            var resource = new io.gravitee.definition.model.plugins.resources.Resource();
            resource.setName("cache-resource");
            resource.setType("cache");
            resource.setConfiguration("{\"timeToLiveSeconds\": 3600}");
            resource.setEnabled(true);

            var consulDiscoveryService = new io.gravitee.definition.model.services.discovery.EndpointDiscoveryService();
            consulDiscoveryService.setEnabled(true);
            consulDiscoveryService.setProvider("consul-service-discovery");
            consulDiscoveryService.setConfiguration("{\"url\":\"http://localhost:8500\",\"service\":\"my-service\",\"dc\":\"dc1\"}");

            var services = new io.gravitee.definition.model.services.Services();
            services.setDiscoveryService(consulDiscoveryService);

            var eventV2ApiDefinition = io.gravitee.definition.model.Api.builder()
                .id(existingV4Api.getId())
                .name("api-previous-name")
                .version("api-previous-version")
                .definitionVersion(DefinitionVersion.V2)
                .proxy(
                    io.gravitee.definition.model.Proxy.builder()
                        .virtualHosts(List.of(new io.gravitee.definition.model.VirtualHost("/api-previous-path")))
                        .groups(
                            Set.of(
                                EndpointGroup.builder()
                                    .name("default-endpoint")
                                    .endpoints(Set.of(Endpoint.builder().target("https://api.gravitee.io/echo-v2").build()))
                                    .services(services)
                                    .build()
                            )
                        )
                        .logging(new Logging(LoggingMode.CLIENT, LoggingScope.REQUEST, LoggingContent.HEADERS, "someCondition"))
                        .failover(failOverV2)
                        .build()
                )
                .resources(List.of(resource))
                .plans(
                    Map.of(
                        "plan-to-rollback",
                        io.gravitee.definition.model.Plan.builder()
                            .id("plan-to-rollback")
                            .name("plan-previous-name")
                            .status("PUBLISHED")
                            .security("KEY_LESS")
                            .build()
                    )
                )
                .flowMode(FlowMode.BEST_MATCH)
                .build();

            var apiRepositoryModel = io.gravitee.repository.management.model.Api.builder()
                .id(eventV2ApiDefinition.getId())
                .name(eventV2ApiDefinition.getName())
                .version(eventV2ApiDefinition.getVersion())
                .definitionVersion(DefinitionVersion.V2)
                .visibility(io.gravitee.repository.management.model.Visibility.PUBLIC)
                .definition(GraviteeJacksonMapper.getInstance().writeValueAsString(eventV2ApiDefinition))
                .build();

            var event = Event.builder()
                .id("rollback-event-id")
                .type(EventType.PUBLISH_API)
                .environments(Set.of(ENVIRONMENT_ID))
                .payload(GraviteeJacksonMapper.getInstance().writeValueAsString(apiRepositoryModel))
                .build();
            eventQueryService.initWith(List.of(event));

            // When
            useCase.execute(new RollbackApiUseCase.Input(API_ID, event.getId(), AUDIT_INFO));

            // Then
            var rolledBackApi = apiCrudService.get(existingV4Api.getId());
            assertSoftly(softly -> {
                softly.assertThat(rolledBackApi.getDefinitionVersion()).isEqualTo(DefinitionVersion.V2);
                softly.assertThat(rolledBackApi.getName()).isEqualTo("api-previous-name");
                softly.assertThat(rolledBackApi.getVersion()).isEqualTo("api-previous-version");
                softly
                    .assertThat(rolledBackApi.getUpdatedAt())
                    .as("update date, moved past the one of the definition write by the internal flow write")
                    .isEqualTo(INSTANT_NOW.plusMillis(1).atZone(ZoneId.systemDefault()));
            });

            var apiDefinition = rolledBackApi.getApiDefinition();
            assertSoftly(softly -> {
                softly.assertThat(apiDefinition.getName()).isEqualTo("api-previous-name");
                softly.assertThat(apiDefinition.getVersion()).isEqualTo("api-previous-version");
                softly.assertThat(apiDefinition.getProxy().getVirtualHosts().getFirst().getPath()).isEqualTo("/api-previous-path");
                softly
                    .assertThat(apiDefinition.getProxy().getLogging())
                    .extracting(Logging::getMode, Logging::getContent, Logging::getScope, Logging::getCondition)
                    .contains(LoggingMode.CLIENT, LoggingContent.HEADERS, LoggingScope.REQUEST, "someCondition");
                softly.assertThat(apiDefinition.getProxy().failoverEnabled()).isTrue();
                softly.assertThat(apiDefinition.getProxy().getFailover()).isNotNull();
                softly.assertThat(apiDefinition.getProxy().getFailover().getMaxAttempts()).isEqualTo(5);
                softly.assertThat(apiDefinition.getProxy().getFailover().getRetryTimeout()).isEqualTo(1000);
                softly.assertThat(apiDefinition.getFlowMode().name()).isEqualTo(FlowMode.BEST_MATCH.name());

                var rolledBackResource = apiDefinition.getResources().get(0);
                softly.assertThat(rolledBackResource.getName()).isEqualTo("cache-resource");
                softly.assertThat(rolledBackResource.getType()).isEqualTo("cache");
                softly.assertThat(rolledBackResource.getConfiguration()).isEqualTo("{\"timeToLiveSeconds\":3600}");
                softly.assertThat(rolledBackResource.isEnabled()).isTrue();

                var rolledBackDiscoveryService = apiDefinition.getProxy().getGroups().iterator().next().getServices().getDiscoveryService();
                softly.assertThat(rolledBackDiscoveryService).isNotNull();
                softly.assertThat(rolledBackDiscoveryService.getProvider()).isEqualTo("consul-service-discovery");
                softly.assertThat(rolledBackDiscoveryService.isEnabled()).isTrue();
                softly
                    .assertThat(rolledBackDiscoveryService.getConfiguration())
                    .isEqualTo("{\"url\":\"http://localhost:8500\",\"service\":\"my-service\",\"dc\":\"dc1\"}");
            });

            var rolledBackPlan = planCrudService.getById("plan-to-rollback");
            assertSoftly(softly -> {
                softly.assertThat(rolledBackPlan.getName()).isEqualTo("plan-previous-name");
                softly.assertThat(rolledBackPlan.getDefinitionVersion()).isEqualTo(DefinitionVersion.V2);
                softly.assertThat(rolledBackPlan.getUpdatedAt()).isEqualTo(ZonedDateTime.ofInstant(INSTANT_NOW, ZoneId.systemDefault()));
            });

            assertThat(planCrudService.storage()).containsOnly(rolledBackPlan);

            // Verify audit log was created
            assertRollbackAuditHasBeenCreated();
        }

        @Test
        void should_rollback_api_v4_plan_should_be_reopened() throws JsonProcessingException {
            // Given
            var existingV4Api = apiV4().build();
            apiCrudService.update(ApiAdapter.INSTANCE.toCoreModel(existingV4Api));

            givenExistingPlan(
                PlanFixtures.aPlanHttpV4()
                    .toBuilder()
                    .id("plan-to-rollback")
                    .referenceId(existingV4Api.getId())
                    .name("plan-current-name")
                    .description("Current plan description")
                    .build()
            ).setPlanStatus(PlanStatus.CLOSED);

            var eventV2ApiDefinition = io.gravitee.definition.model.Api.builder()
                .id(existingV4Api.getId())
                .name("api-previous-name")
                .version("api-previous-version")
                .definitionVersion(DefinitionVersion.V2)
                .proxy(
                    io.gravitee.definition.model.Proxy.builder()
                        .virtualHosts(List.of(new io.gravitee.definition.model.VirtualHost("/api-previous-path")))
                        .groups(
                            Set.of(
                                EndpointGroup.builder()
                                    .name("default-endpoint")
                                    .endpoints(Set.of(Endpoint.builder().target("https://api.gravitee.io/echo-v2").build()))
                                    .build()
                            )
                        )
                        .logging(new Logging(LoggingMode.CLIENT, LoggingScope.REQUEST, LoggingContent.HEADERS, "someCondition"))
                        .build()
                )
                .plans(
                    Map.of(
                        "plan-to-rollback",
                        io.gravitee.definition.model.Plan.builder()
                            .id("plan-to-rollback")
                            .name("plan-previous-name")
                            .status("PUBLISHED")
                            .security("KEY_LESS")
                            .build()
                    )
                )
                .build();

            var apiRepositoryModel = io.gravitee.repository.management.model.Api.builder()
                .id(eventV2ApiDefinition.getId())
                .name(eventV2ApiDefinition.getName())
                .version(eventV2ApiDefinition.getVersion())
                .definitionVersion(DefinitionVersion.V2)
                .visibility(io.gravitee.repository.management.model.Visibility.PUBLIC)
                .definition(GraviteeJacksonMapper.getInstance().writeValueAsString(eventV2ApiDefinition))
                .build();

            var event = Event.builder()
                .id("rollback-event-id")
                .type(EventType.PUBLISH_API)
                .environments(Set.of(ENVIRONMENT_ID))
                .payload(GraviteeJacksonMapper.getInstance().writeValueAsString(apiRepositoryModel))
                .build();
            eventQueryService.initWith(List.of(event));

            // When
            useCase.execute(new RollbackApiUseCase.Input(API_ID, event.getId(), AUDIT_INFO));

            // Then
            var rolledBackApi = apiCrudService.get(existingV4Api.getId());
            assertSoftly(softly -> {
                softly.assertThat(rolledBackApi.getDefinitionVersion()).isEqualTo(DefinitionVersion.V2);
                softly.assertThat(rolledBackApi.getName()).isEqualTo("api-previous-name");
                softly.assertThat(rolledBackApi.getVersion()).isEqualTo("api-previous-version");
                softly
                    .assertThat(rolledBackApi.getUpdatedAt())
                    .as("update date, moved past the one of the definition write by the internal flow write")
                    .isEqualTo(INSTANT_NOW.plusMillis(1).atZone(ZoneId.systemDefault()));
            });

            var apiDefinition = rolledBackApi.getApiDefinition();
            assertSoftly(softly -> {
                softly.assertThat(apiDefinition.getName()).isEqualTo("api-previous-name");
                softly.assertThat(apiDefinition.getVersion()).isEqualTo("api-previous-version");
                softly.assertThat(apiDefinition.getProxy().getVirtualHosts().getFirst().getPath()).isEqualTo("/api-previous-path");
                softly
                    .assertThat(apiDefinition.getProxy().getLogging())
                    .extracting(Logging::getMode, Logging::getContent, Logging::getScope, Logging::getCondition)
                    .contains(LoggingMode.CLIENT, LoggingContent.HEADERS, LoggingScope.REQUEST, "someCondition");
            });

            var rolledBackPlan = planCrudService.getById("plan-to-rollback");
            assertSoftly(softly -> {
                softly.assertThat(rolledBackPlan.getName()).isEqualTo("plan-previous-name");
                softly.assertThat(rolledBackPlan.getDefinitionVersion()).isEqualTo(DefinitionVersion.V2);
                softly.assertThat(rolledBackPlan.getUpdatedAt()).isEqualTo(ZonedDateTime.ofInstant(INSTANT_NOW, ZoneId.systemDefault()));
                softly.assertThat(rolledBackPlan.getPlanStatus()).isEqualTo(PlanStatus.PUBLISHED);
            });
            assertThat(planCrudService.storage()).containsOnly(rolledBackPlan);

            // Verify audit log was created
            assertRollbackAuditHasBeenCreated();
        }

        @Test
        void should_rollback_api_v4_plan_with_same_name_be_reopened() throws JsonProcessingException {
            // Given
            var existingV4Api = apiV4().build();
            apiCrudService.update(ApiAdapter.INSTANCE.toCoreModel(existingV4Api));

            givenExistingPlan(
                PlanFixtures.aPlanHttpV4()
                    .toBuilder()
                    .id("plan-to-rollback")
                    .referenceId(existingV4Api.getId())
                    .name("plan-current-name")
                    .description("Current plan description")
                    .build()
            ).setPlanStatus(PlanStatus.CLOSED);

            var eventV2ApiDefinition = io.gravitee.definition.model.Api.builder()
                .id(existingV4Api.getId())
                .name("api-previous-name")
                .version("api-previous-version")
                .definitionVersion(DefinitionVersion.V2)
                .proxy(
                    io.gravitee.definition.model.Proxy.builder()
                        .virtualHosts(List.of(new io.gravitee.definition.model.VirtualHost("/api-previous-path")))
                        .groups(
                            Set.of(
                                EndpointGroup.builder()
                                    .name("default-endpoint")
                                    .endpoints(Set.of(Endpoint.builder().target("https://api.gravitee.io/echo-v2").build()))
                                    .build()
                            )
                        )
                        .logging(new Logging(LoggingMode.CLIENT, LoggingScope.REQUEST, LoggingContent.HEADERS, "someCondition"))
                        .build()
                )
                .plans(
                    Map.of(
                        "plan-to-rollback",
                        io.gravitee.definition.model.Plan.builder()
                            .id("plan-to-rollback")
                            .name("plan-previous-name")
                            .status("PUBLISHED")
                            .security("KEY_LESS")
                            .build()
                    )
                )
                .build();

            var apiRepositoryModel = io.gravitee.repository.management.model.Api.builder()
                .id(eventV2ApiDefinition.getId())
                .name(eventV2ApiDefinition.getName())
                .version(eventV2ApiDefinition.getVersion())
                .definitionVersion(DefinitionVersion.V2)
                .visibility(io.gravitee.repository.management.model.Visibility.PUBLIC)
                .definition(GraviteeJacksonMapper.getInstance().writeValueAsString(eventV2ApiDefinition))
                .build();

            var event = Event.builder()
                .id("rollback-event-id")
                .type(EventType.PUBLISH_API)
                .environments(Set.of(ENVIRONMENT_ID))
                .payload(GraviteeJacksonMapper.getInstance().writeValueAsString(apiRepositoryModel))
                .build();
            eventQueryService.initWith(List.of(event));

            // When
            useCase.execute(new RollbackApiUseCase.Input(API_ID, event.getId(), AUDIT_INFO));

            // Then
            var rolledBackApi = apiCrudService.get(existingV4Api.getId());
            assertSoftly(softly -> {
                softly.assertThat(rolledBackApi.getDefinitionVersion()).isEqualTo(DefinitionVersion.V2);
                softly.assertThat(rolledBackApi.getName()).isEqualTo("api-previous-name");
                softly.assertThat(rolledBackApi.getVersion()).isEqualTo("api-previous-version");
                softly
                    .assertThat(rolledBackApi.getUpdatedAt())
                    .as("update date, moved past the one of the definition write by the internal flow write")
                    .isEqualTo(INSTANT_NOW.plusMillis(1).atZone(ZoneId.systemDefault()));
            });

            var apiDefinition = rolledBackApi.getApiDefinition();
            assertSoftly(softly -> {
                softly.assertThat(apiDefinition.getName()).isEqualTo("api-previous-name");
                softly.assertThat(apiDefinition.getVersion()).isEqualTo("api-previous-version");
                softly.assertThat(apiDefinition.getProxy().getVirtualHosts().getFirst().getPath()).isEqualTo("/api-previous-path");
                softly
                    .assertThat(apiDefinition.getProxy().getLogging())
                    .extracting(Logging::getMode, Logging::getContent, Logging::getScope, Logging::getCondition)
                    .contains(LoggingMode.CLIENT, LoggingContent.HEADERS, LoggingScope.REQUEST, "someCondition");
            });

            var rolledBackPlan = planCrudService.getById("plan-to-rollback");
            assertSoftly(softly -> {
                softly.assertThat(rolledBackPlan.getName()).isEqualTo("plan-previous-name");
                softly.assertThat(rolledBackPlan.getDefinitionVersion()).isEqualTo(DefinitionVersion.V2);
                softly.assertThat(rolledBackPlan.getUpdatedAt()).isEqualTo(ZonedDateTime.ofInstant(INSTANT_NOW, ZoneId.systemDefault()));
                softly.assertThat(rolledBackPlan.getPlanStatus()).isEqualTo(PlanStatus.PUBLISHED);
            });
            assertThat(planCrudService.storage()).containsOnly(rolledBackPlan);

            // Verify audit log was created
            assertRollbackAuditHasBeenCreated();
        }

        @Test
        void should_rollback_api_and_flows() throws JsonProcessingException {
            // Given
            var existingV4Api = apiV4()
                .definition(
                    """
                    {"id": "my-id", "name": "api-name", "type": "proxy", "apiVersion": "1.0.0", "definitionVersion": "4.0.0", "listeners": [{"type": "http", "entrypoints": [{ "type": "http-proxy", "configuration": {} }], "paths": [{ "path": "/http_proxy" }]}], "endpointGroups": [{"name": "default-group", "type": "http-proxy", "endpoints": [{"name": "default-endpoint", "type": "http-proxy", "configuration": { "target": "https://api.gravitee.io/echo" }}]}], "flows": [{"name": "v4-api-flow", "enabled": true, "selectors": [ { "type": "HTTP", "path": "/", "pathOperator": "STARTS_WITH" } ], "request": [], "response": [], "subscribe": [], "publish": []}]}
                    """
                )
                .build();
            apiCrudService.update(ApiAdapter.INSTANCE.toCoreModel(existingV4Api));
            flowCrudService.saveApiFlows(
                existingV4Api.getId(),
                List.of(io.gravitee.definition.model.v4.flow.Flow.builder().name("v4-api-flow").build())
            );

            givenExistingPlan(
                PlanFixtures.aPlanHttpV4()
                    .toBuilder()
                    .id("plan-to-rollback")
                    .referenceId(existingV4Api.getId())
                    .name("plan-current-name")
                    .description("Current plan description")
                    .planDefinitionHttpV4(
                        PlanFixtures.aPlanHttpV4()
                            .getPlanDefinitionHttpV4()
                            .toBuilder()
                            .flows(List.of(io.gravitee.definition.model.v4.flow.Flow.builder().name("v4-plan-flow").build()))
                            .build()
                    )
                    .build()
            );
            flowCrudService.savePlanFlows(
                "plan-to-rollback",
                List.of(io.gravitee.definition.model.v4.flow.Flow.builder().name("v4-plan-flow").build())
            );

            var eventV2ApiDefinition = io.gravitee.definition.model.Api.builder()
                .id(existingV4Api.getId())
                .name("api-previous-name")
                .version("api-previous-version")
                .definitionVersion(DefinitionVersion.V2)
                .proxy(
                    Proxy.builder()
                        .virtualHosts(List.of(new VirtualHost("/api-previous-path")))
                        .groups(
                            Set.of(
                                EndpointGroup.builder()
                                    .name("default-endpoint")
                                    .endpoints(Set.of(Endpoint.builder().target("https://api.gravitee.io/echo-v2").build()))
                                    .build()
                            )
                        )
                        .logging(new Logging(LoggingMode.CLIENT, LoggingScope.REQUEST, LoggingContent.HEADERS, "someCondition"))
                        .failover(null)
                        .build()
                )
                .flows(List.of(Flow.builder().name("v2-api-flow").build()))
                .plans(
                    Map.of(
                        "plan-to-rollback",
                        io.gravitee.definition.model.Plan.builder()
                            .id("plan-to-rollback")
                            .name("plan-previous-name")
                            .status("PUBLISHED")
                            .security("KEY_LESS")
                            .flows(List.of(Flow.builder().name("v2-plan-flow").build()))
                            .build()
                    )
                )
                .build();

            var apiRepositoryModel = Api.builder()
                .id(eventV2ApiDefinition.getId())
                .name(eventV2ApiDefinition.getName())
                .version(eventV2ApiDefinition.getVersion())
                .definitionVersion(DefinitionVersion.V2)
                .visibility(Visibility.PUBLIC)
                .definition(GraviteeJacksonMapper.getInstance().writeValueAsString(eventV2ApiDefinition))
                .build();

            var event = Event.builder()
                .id("rollback-event-id")
                .type(EventType.PUBLISH_API)
                .environments(Set.of(ENVIRONMENT_ID))
                .payload(GraviteeJacksonMapper.getInstance().writeValueAsString(apiRepositoryModel))
                .build();
            eventQueryService.initWith(List.of(event));

            // When
            useCase.execute(new RollbackApiUseCase.Input(API_ID, event.getId(), AUDIT_INFO));

            // Then
            var rolledBackApi = apiCrudService.get(existingV4Api.getId());
            assertSoftly(softly -> {
                softly.assertThat(rolledBackApi.getDefinitionVersion()).isEqualTo(DefinitionVersion.V2);
                softly.assertThat(rolledBackApi.getName()).isEqualTo("api-previous-name");
                softly.assertThat(rolledBackApi.getVersion()).isEqualTo("api-previous-version");
                softly
                    .assertThat(rolledBackApi.getUpdatedAt())
                    .as("update date, moved past the one of the definition write by the internal flow write")
                    .isEqualTo(INSTANT_NOW.plusMillis(1).atZone(ZoneId.systemDefault()));
            });

            var apiDefinition = rolledBackApi.getApiDefinition();
            assertSoftly(softly -> {
                softly.assertThat(apiDefinition.getName()).isEqualTo("api-previous-name");
                softly.assertThat(apiDefinition.getVersion()).isEqualTo("api-previous-version");
                softly.assertThat(apiDefinition.getProxy().getVirtualHosts().getFirst().getPath()).isEqualTo("/api-previous-path");
                softly
                    .assertThat(apiDefinition.getProxy().getLogging())
                    .extracting(Logging::getMode, Logging::getContent, Logging::getScope, Logging::getCondition)
                    .contains(LoggingMode.CLIENT, LoggingContent.HEADERS, LoggingScope.REQUEST, "someCondition");
                softly.assertThat(apiDefinition.getProxy().failoverEnabled()).isFalse();
            });

            var rolledBackPlan = planCrudService.getById("plan-to-rollback");
            assertSoftly(softly -> {
                softly.assertThat(rolledBackPlan.getName()).isEqualTo("plan-previous-name");
                softly.assertThat(rolledBackPlan.getDefinitionVersion()).isEqualTo(DefinitionVersion.V2);
                softly.assertThat(rolledBackPlan.getUpdatedAt()).isEqualTo(ZonedDateTime.ofInstant(INSTANT_NOW, ZoneId.systemDefault()));
            });

            assertThat(planCrudService.storage()).containsOnly(rolledBackPlan);

            assertThat(flowCrudService.getApiV4Flows("plan-to-rollback")).isEmpty();
            assertThat(flowCrudService.getApiV2Flows(existingV4Api.getId())).map(Flow::getName).containsOnly("v2-api-flow");
            assertThat(flowCrudService.getPlanV2Flows("plan-to-rollback")).map(Flow::getName).containsOnly("v2-plan-flow");

            // Verify audit log was created
            assertRollbackAuditHasBeenCreated();
        }

        @Test
        void should_refuse_rollback_when_plans_are_missing_without_changing_the_api() throws JsonProcessingException {
            // Given
            var existingV4Api = apiV4().build();
            apiCrudService.update(ApiAdapter.INSTANCE.toCoreModel(existingV4Api));

            var v4IndexableApi = IndexableApi.builder()
                .api(ApiAdapter.INSTANCE.toCoreModel(existingV4Api))
                .primaryOwner(apiPrimaryOwnerDomainService.getApiPrimaryOwner(ORGANIZATION_ID, existingV4Api.getId()))
                .build();
            indexer.initWith(List.of(v4IndexableApi));

            // The current V4 API has one plan that will NOT be present in the V2 definition we roll back to.
            givenExistingPlan(
                PlanFixtures.aPlanHttpV4()
                    .toBuilder()
                    .id("plan-not-in-v2-definition")
                    .referenceId(existingV4Api.getId())
                    .name("plan-current-name")
                    .build()
            );
            flowCrudService.saveApiFlows(
                existingV4Api.getId(),
                List.of(io.gravitee.definition.model.v4.flow.Flow.builder().name("v4-api-flow").build())
            );

            // The V2 deployment to roll back to references a plan that has been removed while the API was V4.
            var eventV2ApiDefinition = io.gravitee.definition.model.Api.builder()
                .id(existingV4Api.getId())
                .name("api-previous-name")
                .version("api-previous-version")
                .definitionVersion(DefinitionVersion.V2)
                .proxy(
                    Proxy.builder()
                        .virtualHosts(List.of(new VirtualHost("/api-previous-path")))
                        .groups(
                            Set.of(
                                EndpointGroup.builder()
                                    .name("default-endpoint")
                                    .endpoints(Set.of(Endpoint.builder().target("https://api.gravitee.io/echo-v2").build()))
                                    .build()
                            )
                        )
                        .build()
                )
                .plans(
                    Map.of(
                        // This plan id still exists in the V4 API, so it must NOT be reported as missing
                        "plan-not-in-v2-definition",
                        io.gravitee.definition.model.Plan.builder()
                            .id("plan-not-in-v2-definition")
                            .name("plan-current-name")
                            .status("PUBLISHED")
                            .security("KEY_LESS")
                            .build(),
                        // This plan id exists in the V2 deployment event but was deleted while the API was V4
                        "plan-to-removed-plan",
                        io.gravitee.definition.model.Plan.builder()
                            .id("plan-to-removed-plan")
                            .name("plan-previous-name")
                            .status("PUBLISHED")
                            .security("KEY_LESS")
                            .build()
                    )
                )
                .build();

            var apiRepositoryModel = io.gravitee.repository.management.model.Api.builder()
                .id(eventV2ApiDefinition.getId())
                .name(eventV2ApiDefinition.getName())
                .version(eventV2ApiDefinition.getVersion())
                .definitionVersion(DefinitionVersion.V2)
                .visibility(io.gravitee.repository.management.model.Visibility.PUBLIC)
                .definition(GraviteeJacksonMapper.getInstance().writeValueAsString(eventV2ApiDefinition))
                .build();

            var event = Event.builder()
                .id("rollback-event-id")
                .type(EventType.PUBLISH_API)
                .environments(Set.of(ENVIRONMENT_ID))
                .payload(GraviteeJacksonMapper.getInstance().writeValueAsString(apiRepositoryModel))
                .build();
            eventQueryService.initWith(List.of(event));

            // When
            var throwable = catchThrowable(() -> useCase.execute(new RollbackApiUseCase.Input(API_ID, event.getId(), AUDIT_INFO)));

            // Then: the rollback is refused and the message names the plans that were removed
            // ValidationDomainException maps to a 400 - a deleted plan is a normal user-correctable condition,
            // not the 500 an IllegalStateException would produce.
            assertThat(throwable).isInstanceOf(ValidationDomainException.class);
            assertThat(throwable).hasMessage("Cannot rollback plans because some plans have been removed: [plan-to-removed-plan]");
            assertThat(((ValidationDomainException) throwable).getTechnicalCode()).isEqualTo("api.rollback.plans_removed");

            // And the API is left exactly as it was: still V4, same flows and same search index entry
            var storedApi = apiCrudService.get(existingV4Api.getId());
            assertSoftly(softly -> {
                softly.assertThat(storedApi.getDefinitionVersion()).isEqualTo(DefinitionVersion.V4);
                softly.assertThat(storedApi.getName()).isEqualTo("api-name");
                softly.assertThat(storedApi.getVersion()).isEqualTo("1.0.0");
            });

            assertThat(flowCrudService.getApiV4Flows(existingV4Api.getId())).map(AbstractFlow::getName).containsOnly("v4-api-flow");
            assertThat(flowCrudService.getApiV2Flows(existingV4Api.getId())).isEmpty();

            var indexedApi = indexer
                .storage()
                .stream()
                .filter(item -> item.getId().equals(existingV4Api.getId()))
                .findFirst()
                .orElseThrow();
            assertThat(((IndexableApi) indexedApi).getApi().getDefinitionVersion()).isEqualTo(DefinitionVersion.V4);

            // And no rollback audit log was created
            assertThat(auditCrudService.storage()).isEmpty();
        }

        @Test
        void should_delete_v4_api_index_and_create_v2_api_index_during_rollback() throws JsonProcessingException {
            // Given
            var existingV4Api = apiV4().build();
            apiCrudService.update(ApiAdapter.INSTANCE.toCoreModel(existingV4Api));

            var v4IndexableApi = IndexableApi.builder()
                .api(ApiAdapter.INSTANCE.toCoreModel(existingV4Api))
                .primaryOwner(apiPrimaryOwnerDomainService.getApiPrimaryOwner(ORGANIZATION_ID, existingV4Api.getId()))
                .build();

            indexer.initWith(List.of(v4IndexableApi));

            var eventV2ApiDefinition = io.gravitee.definition.model.Api.builder()
                .id(existingV4Api.getId())
                .name("api-previous-name")
                .version("api-previous-version")
                .definitionVersion(DefinitionVersion.V2)
                .proxy(
                    io.gravitee.definition.model.Proxy.builder()
                        .virtualHosts(List.of(new io.gravitee.definition.model.VirtualHost("/api-previous-path")))
                        .groups(
                            Set.of(
                                EndpointGroup.builder()
                                    .name("default-endpoint")
                                    .endpoints(Set.of(Endpoint.builder().target("https://api.gravitee.io/echo-v2").build()))
                                    .build()
                            )
                        )
                        .build()
                )
                .build();

            var apiRepositoryModel = io.gravitee.repository.management.model.Api.builder()
                .id(eventV2ApiDefinition.getId())
                .name(eventV2ApiDefinition.getName())
                .version(eventV2ApiDefinition.getVersion())
                .definitionVersion(DefinitionVersion.V2)
                .visibility(io.gravitee.repository.management.model.Visibility.PUBLIC)
                .definition(GraviteeJacksonMapper.getInstance().writeValueAsString(eventV2ApiDefinition))
                .build();

            var event = Event.builder()
                .id("rollback-event-id")
                .type(EventType.PUBLISH_API)
                .environments(Set.of(ENVIRONMENT_ID))
                .payload(GraviteeJacksonMapper.getInstance().writeValueAsString(apiRepositoryModel))
                .build();
            eventQueryService.initWith(List.of(event));

            // When
            useCase.execute(new RollbackApiUseCase.Input(API_ID, event.getId(), AUDIT_INFO));

            // Then
            assertThat(indexer.storage()).hasSize(1);

            var updatedIndexedApi = indexer
                .storage()
                .stream()
                .filter(indexable -> indexable.getId().equals(existingV4Api.getId()))
                .findFirst()
                .orElseThrow();
            var updatedApi = ((IndexableApi) updatedIndexedApi).getApi();
            assertThat(updatedApi.getDefinitionVersion()).isEqualTo(DefinitionVersion.V2);
        }
    }

    private Plan givenExistingPlan(Plan plan) {
        planCrudService.initWith(List.of(plan));
        planQueryService.initWith(List.of(plan));
        return plan;
    }

    private void assertRollbackAuditHasBeenCreated() {
        assertThat(auditCrudService.storage())
            .usingRecursiveFieldByFieldElementComparatorIgnoringFields("patch")
            .contains(
                new AuditEntity(
                    "generated-id",
                    ORGANIZATION_ID,
                    ENVIRONMENT_ID,
                    AuditEntity.AuditReferenceType.API,
                    existingApi.getId(),
                    USER_ID,
                    Map.of(),
                    ApiAuditEvent.API_ROLLBACKED.name(),
                    INSTANT_NOW.atZone(ZoneId.systemDefault()),
                    ""
                )
            );
    }

    private void assertClosePlanAuditHasBeenCreated(Plan plan) {
        assertThat(auditCrudService.storage())
            .usingRecursiveFieldByFieldElementComparatorIgnoringFields("patch")
            .contains(
                new AuditEntity(
                    "generated-id",
                    ORGANIZATION_ID,
                    ENVIRONMENT_ID,
                    AuditEntity.AuditReferenceType.API,
                    plan.getReferenceId(),
                    USER_ID,
                    Map.of("PLAN", plan.getId()),
                    PlanAuditEvent.PLAN_CLOSED.name(),
                    INSTANT_NOW.atZone(ZoneId.systemDefault()),
                    ""
                )
            );
    }

    /**
     * A rollback restores the internal flow, which is where the Guardrails an API runs live. Two things must follow
     * it: the index that answers "which APIs run this Guardrail?", and the gateways — a Guardrail applies as soon as it
     * is written, so a rollback that takes one away must take it away from what they run too.
     */
    @Nested
    class RestoringTheGuardrails {

        @Test
        void should_restore_the_guardrails_the_revision_ran_in_the_index() throws JsonProcessingException {
            var event = givenARevisionRunning(guardrails("guardrail-1"));
            givenTheApiUpdateKeepsTheStoredDefinition();

            useCase.execute(new RollbackApiUseCase.Input(API_ID, event.getId(), AUDIT_INFO));

            assertSoftly(softly -> {
                softly
                    .assertThat(apiCrudService.get(API_ID).getApiDefinitionHttpV4().getInternalFlow())
                    .as("internal flow of the stored definition")
                    .isEqualTo(guardrails("guardrail-1"));
                softly.assertThat(apisRunning("guardrail-1")).as("APIs the index answers for guardrail-1").containsExactly(API_ID);
            });
        }

        @Test
        void should_empty_the_index_when_the_revision_ran_no_guardrail() throws JsonProcessingException {
            givenTheStoredApiRuns(guardrails("guardrail-1"));
            var event = givenARevisionRunning(null);
            givenTheApiUpdateKeepsTheStoredDefinition();

            useCase.execute(new RollbackApiUseCase.Input(API_ID, event.getId(), AUDIT_INFO));

            assertSoftly(softly -> {
                softly
                    .assertThat(apiCrudService.get(API_ID).getApiDefinitionHttpV4().getInternalFlow())
                    .as("internal flow of the stored definition")
                    .isNull();
                softly.assertThat(apisRunning("guardrail-1")).as("APIs the index answers for guardrail-1").isEmpty();
            });
        }

        /**
         * The same guard as a Guardrail write: what the gateways are given is their own deployment with the internal
         * flow replaced, so a plan the rollback restores in the store does not reach them before its publisher
         * deploys the API.
         */
        @Test
        void should_send_the_restored_internal_flow_to_the_gateways_and_nothing_else() throws JsonProcessingException {
            var event = givenARevisionRunning(guardrails("guardrail-1"));
            givenTheGatewaysRun(EventType.PUBLISH_API);
            givenTheApiUpdateKeepsTheStoredDefinition();

            useCase.execute(new RollbackApiUseCase.Input(API_ID, event.getId(), AUDIT_INFO));

            assertThat(eventCrudService.storage())
                .as("events written")
                .singleElement()
                .satisfies(written ->
                    assertSoftly(softly -> {
                        softly.assertThat(written.getType()).as("event type").isEqualTo(EventType.PUBLISH_API);
                        softly.assertThat(written.getPayload()).as("guardrail sent").contains("guardrail-1");
                        softly.assertThat(written.getPayload()).as("plan of the deployment kept").contains("plan-deployed");
                        softly.assertThat(written.getPayload()).as("plan saved without being deployed").doesNotContain("plan-saved");
                    })
                );
        }

        /**
         * A gateway ignores an event of the deployment number it runs, so the restored internal flow is sent under the
         * next one — here the first, the deployment the gateways run carrying none.
         */
        @Test
        void should_send_the_restored_internal_flow_under_a_new_deployment_number() throws JsonProcessingException {
            var event = givenARevisionRunning(guardrails("guardrail-1"));
            givenTheGatewaysRun(EventType.PUBLISH_API);
            givenTheApiUpdateKeepsTheStoredDefinition();

            useCase.execute(new RollbackApiUseCase.Input(API_ID, event.getId(), AUDIT_INFO));

            assertThat(eventCrudService.storage())
                .as("events written")
                .singleElement()
                .satisfies(written ->
                    assertThat(written.getProperties()).as("event properties").containsEntry(Event.EventProperties.DEPLOYMENT_NUMBER, "1")
                );
        }

        @Test
        void should_send_nothing_for_an_api_the_gateways_do_not_run() throws JsonProcessingException {
            var event = givenARevisionRunning(guardrails("guardrail-1"));
            givenTheApiUpdateKeepsTheStoredDefinition();

            useCase.execute(new RollbackApiUseCase.Input(API_ID, event.getId(), AUDIT_INFO));

            assertSoftly(softly -> {
                softly.assertThat(eventCrudService.storage()).as("events written").isEmpty();
                softly
                    .assertThat(apiCrudService.get(API_ID).getApiDefinitionHttpV4().getInternalFlow())
                    .as("internal flow of the stored definition")
                    .isEqualTo(guardrails("guardrail-1"));
            });
        }

        @Test
        void should_send_nothing_for_a_stopped_api() throws JsonProcessingException {
            var event = givenARevisionRunning(guardrails("guardrail-1"));
            givenTheGatewaysRun(EventType.STOP_API);
            givenTheApiUpdateKeepsTheStoredDefinition();

            useCase.execute(new RollbackApiUseCase.Input(API_ID, event.getId(), AUDIT_INFO));

            assertThat(eventCrudService.storage()).as("events written, a stopped API being restarted by none").isEmpty();
        }

        /** What the gateways run is read before anything is written, so a deployment that cannot be read stops it all. */
        @Test
        void should_write_nothing_when_the_deployment_the_gateways_run_cannot_be_read() throws JsonProcessingException {
            var event = givenARevisionRunning(guardrails("guardrail-1"));
            givenTheGatewaysRunAnUnreadableDeployment();

            var throwable = catchThrowable(() -> useCase.execute(new RollbackApiUseCase.Input(API_ID, event.getId(), AUDIT_INFO)));

            assertSoftly(softly -> {
                softly.assertThat(throwable).isInstanceOf(TechnicalDomainException.class);
                softly.assertThat(apiCrudService.get(API_ID).getName()).as("name of the stored API").isEqualTo("api-name");
                softly.assertThat(eventCrudService.storage()).as("events written").isEmpty();
            });
            verifyNoInteractions(delegateApiService);
        }

        /**
         * Another writer moving the API between the rollback's two writes: the rollback answers so rather than
         * reporting a success that lost the Guardrails it restored.
         */
        @Test
        void should_fail_a_rollback_whose_internal_flow_another_writer_got_ahead_of() throws JsonProcessingException {
            var event = givenARevisionRunning(guardrails("guardrail-1"));
            givenTheApiUpdateKeepsTheStoredDefinition();
            definitions.beforeNextReplace = () -> {
                var stored = apiCrudService.get(API_ID);
                stored.setUpdatedAt(INSTANT_NOW.plusSeconds(60).atZone(ZoneId.systemDefault()));
                apiCrudService.update(stored);
            };

            var throwable = catchThrowable(() -> useCase.execute(new RollbackApiUseCase.Input(API_ID, event.getId(), AUDIT_INFO)));

            assertSoftly(softly -> {
                softly.assertThat(throwable).isInstanceOf(ConflictDomainException.class);
                softly.assertThat(eventCrudService.storage()).as("events written").isEmpty();
            });
        }
    }

    private void givenTheGatewaysRunAnUnreadableDeployment() {
        deployments.initWith(
            List.of(
                Event.builder()
                    .id("latest-event-id")
                    .type(EventType.PUBLISH_API)
                    .environments(Set.of(ENVIRONMENT_ID))
                    .properties(new java.util.EnumMap<>(Map.of(Event.EventProperties.API_ID, API_ID)))
                    .payload("not a deployment")
                    .build()
            )
        );
    }

    /**
     * Of the definition it restores, a rollback hands the gateways the internal flow and that alone, so the internal
     * flow is what the modules judge, before anything is written: a revision running a Guardrail that has been
     * undeployed or deleted since is one the gateways would answer with their fail-closed check.
     */
    @Nested
    class ValidatingTheRestoredInternalFlow {

        @Test
        void should_validate_the_internal_flow_the_rollback_restores() throws JsonProcessingException {
            var event = givenARevisionRunning(guardrails("guardrail-1"));
            givenTheApiUpdateKeepsTheStoredDefinition();

            useCase.execute(new RollbackApiUseCase.Input(API_ID, event.getId(), AUDIT_INFO));

            var validated = ArgumentCaptor.forClass(io.gravitee.apim.core.api.model.Api.class);
            verify(apiDeploymentValidator).validateInternalFlowDeployable(validated.capture());
            assertSoftly(softly -> {
                softly.assertThat(validated.getValue().getId()).as("API validated").isEqualTo(API_ID);
                softly
                    .assertThat(validated.getValue().getApiDefinitionHttpV4().getInternalFlow())
                    .as("internal flow of the validated definition")
                    .isEqualTo(guardrails("guardrail-1"));
            });
        }

        @Test
        void should_refuse_a_rollback_a_module_refuses_the_internal_flow_of_and_write_nothing() throws JsonProcessingException {
            var event = givenARevisionRunning(guardrails("guardrail-1"));
            givenTheGatewaysRun(EventType.PUBLISH_API);
            doThrow(new ApiNotDeployableException("Guardrail 'guardrail-1' is not deployed"))
                .when(apiDeploymentValidator)
                .validateInternalFlowDeployable(any());

            var throwable = catchThrowable(() -> useCase.execute(new RollbackApiUseCase.Input(API_ID, event.getId(), AUDIT_INFO)));

            var stored = apiCrudService.get(API_ID);
            assertSoftly(softly -> {
                softly.assertThat(throwable).isInstanceOf(ApiNotDeployableException.class).hasMessageContaining("guardrail-1");
                softly.assertThat(stored.getName()).as("name of the stored API").isEqualTo("api-name");
                softly.assertThat(stored.getApiDefinitionHttpV4().getInternalFlow()).as("internal flow of the stored definition").isNull();
                softly.assertThat(apisRunning("guardrail-1")).as("APIs the index answers for guardrail-1").isEmpty();
                softly.assertThat(eventCrudService.storage()).as("events written").isEmpty();
                softly.assertThat(auditCrudService.storage()).as("audits written").isEmpty();
                softly.assertThat(indexer.storage()).as("search entries written").isEmpty();
            });
            verifyNoInteractions(delegateApiService);
        }

        /**
         * The broad question is the deploy's, and asking it here would refuse a rollback over a part of the definition
         * this write does not republish — a cluster the gateways cannot resolve, which an API is allowed to keep until
         * someone starts it.
         */
        @Test
        void should_not_refuse_a_rollback_over_the_rest_of_the_definition() throws JsonProcessingException {
            var event = givenARevisionRunning(guardrails("guardrail-1"));
            givenTheApiUpdateKeepsTheStoredDefinition();
            doThrow(new ApiNotDeployableException("bound virtual cluster is not deployed"))
                .when(apiDeploymentValidator)
                .validateDeployable(any());

            useCase.execute(new RollbackApiUseCase.Input(API_ID, event.getId(), AUDIT_INFO));

            assertThat(apiCrudService.get(API_ID).getApiDefinitionHttpV4().getInternalFlow())
                .as("internal flow of the stored definition")
                .isEqualTo(guardrails("guardrail-1"));
        }

        /**
         * The native branch republishes nothing at all — the restored definition reaches the gateways when its
         * publisher deploys the API, which is where the gate already is.
         */
        @Test
        void should_not_refuse_a_native_rollback_a_validator_refuses_the_definition_of() throws JsonProcessingException {
            var event = givenANativeRevision();
            givenEveryValidatorRefuses();

            useCase.execute(new RollbackApiUseCase.Input(API_ID, event.getId(), AUDIT_INFO));

            assertSoftly(softly -> {
                softly
                    .assertThat(apiCrudService.get(API_ID).getApiDefinitionNativeV4().getTags())
                    .as("tags of the stored definition, the revision's")
                    .containsExactly("deployed-tag");
                softly.assertThat(eventCrudService.storage()).as("events written, the native branch republishing nothing").isEmpty();
            });
        }

        /** A native deployment to roll back to, whose definition drifted from the stored one. */
        private Event givenANativeRevision() throws JsonProcessingException {
            apiCrudService.initWith(
                List.of(
                    ApiFixtures.aNativeApi()
                        .toBuilder()
                        .id(API_ID)
                        .environmentId(ENVIRONMENT_ID)
                        .apiDefinitionNativeV4(ApiDefinitionFixtures.aNativeApiV4(API_ID).toBuilder().tags(Set.of("drifted-tag")).build())
                        .build()
                )
            );
            var revision = ApiDefinitionFixtures.aNativeApiV4(API_ID).toBuilder().tags(Set.of("deployed-tag")).build();
            var event = Event.builder()
                .id("event-id")
                .type(EventType.PUBLISH_API)
                .environments(Set.of(ENVIRONMENT_ID))
                .payload(
                    GraviteeJacksonMapper.getInstance().writeValueAsString(
                        Api.builder()
                            .id(API_ID)
                            .name(revision.getName())
                            .version(revision.getApiVersion())
                            .definitionVersion(DefinitionVersion.V4)
                            .type(ApiType.NATIVE)
                            .definition(GraviteeJacksonMapper.getInstance().writeValueAsString(revision))
                            .build()
                    )
                )
                .build();
            eventQueryService.initWith(List.of(event));
            return event;
        }
    }

    /** The deployment to roll back to, which ran {@code internalFlow}. */
    private Event givenARevisionRunning(io.gravitee.definition.model.v4.flow.Flow internalFlow) throws JsonProcessingException {
        var revision = io.gravitee.definition.model.v4.Api.builder()
            .id(API_ID)
            .name("api-previous-name")
            .apiVersion("api-previous-version")
            .definitionVersion(DefinitionVersion.V4)
            .internalFlow(internalFlow)
            .build();
        var event = Event.builder()
            .id("event-id")
            .type(EventType.PUBLISH_API)
            .environments(Set.of(ENVIRONMENT_ID))
            .payload(
                GraviteeJacksonMapper.getInstance().writeValueAsString(
                    Api.builder()
                        .id(API_ID)
                        .name(revision.getName())
                        .version(revision.getApiVersion())
                        .definitionVersion(DefinitionVersion.V4)
                        .definition(GraviteeJacksonMapper.getInstance().writeValueAsString(revision))
                        .build()
                )
            )
            .build();
        eventQueryService.initWith(List.of(event));
        return event;
    }

    /**
     * Both questions of the SPI refused, as a module whose Guardrail is gone answers them: a branch that asks neither
     * rolls back all the same.
     */
    private void givenEveryValidatorRefuses() {
        var refusal = new ApiNotDeployableException("Guardrail 'guardrail-1' is not deployed");
        doThrow(refusal).when(apiDeploymentValidator).validateDeployable(any());
        doThrow(refusal).when(apiDeploymentValidator).validateInternalFlowDeployable(any());
    }

    /**
     * The v4 update path takes the internal flow from the API as stored rather than from the payload it is handed, so
     * the double does what the real one does: it keeps the stored definition and advances the date.
     */
    private void givenTheApiUpdateKeepsTheStoredDefinition() {
        when(delegateApiService.update(any(), eq(API_ID), any(), eq(false), eq(USER_ID))).thenAnswer(invocation -> {
            var stored = apiCrudService.get(API_ID);
            stored.setUpdatedAt(INSTANT_NOW.atZone(ZoneId.systemDefault()));
            apiCrudService.update(stored);
            return ApiModelFixtures.aModelHttpApiV4().toBuilder().id(API_ID).build();
        });
    }

    private static io.gravitee.definition.model.v4.flow.Flow guardrails(String... guardrailIds) {
        return io.gravitee.definition.model.v4.flow.Flow.builder()
            .request(
                java.util.Arrays.stream(guardrailIds)
                    .map(id -> GuardrailSteps.of(id, id))
                    .toList()
            )
            .build();
    }

    private void givenTheStoredApiRuns(io.gravitee.definition.model.v4.flow.Flow internalFlow) {
        var stored = apiCrudService.get(API_ID);
        stored.getApiDefinitionHttpV4().setInternalFlow(internalFlow);
        apiCrudService.update(stored);
    }

    /** What the gateways are running: a deployment holding a plan the store does not have any more. */
    private void givenTheGatewaysRun(EventType type) throws JsonProcessingException {
        var deployed = io.gravitee.definition.model.v4.Api.builder()
            .id(API_ID)
            .name("api-name")
            .apiVersion("1.0.0")
            .definitionVersion(DefinitionVersion.V4)
            .plans(
                Map.of(
                    "plan-deployed",
                    io.gravitee.definition.model.v4.plan.Plan.builder()
                        .id("plan-deployed")
                        .name("Deployed plan")
                        .mode(io.gravitee.definition.model.v4.plan.PlanMode.STANDARD)
                        .status(PlanStatus.PUBLISHED)
                        .security(io.gravitee.definition.model.v4.plan.PlanSecurity.builder().type("key-less").build())
                        .build()
                )
            )
            .build();
        deployments.initWith(
            List.of(
                Event.builder()
                    .id("latest-event-id")
                    .type(type)
                    // The deployment is read for the environment of the caller, as both stores scope it.
                    .environments(Set.of(ENVIRONMENT_ID))
                    .properties(new java.util.EnumMap<>(Map.of(Event.EventProperties.API_ID, API_ID)))
                    .payload(
                        GraviteeJacksonMapper.getInstance().writeValueAsString(
                            Api.builder()
                                .id(API_ID)
                                .name(deployed.getName())
                                .definitionVersion(DefinitionVersion.V4)
                                .definition(GraviteeJacksonMapper.getInstance().writeValueAsString(deployed))
                                .build()
                        )
                    )
                    .build()
            )
        );
    }

    private List<String> apisRunning(String guardrailId) {
        return apiQueryService
            .search(
                io.gravitee.apim.core.api.model.ApiSearchCriteria.builder().guardrail(guardrailId).build(),
                null,
                io.gravitee.apim.core.api.model.ApiFieldFilter.builder().build()
            )
            .map(io.gravitee.apim.core.api.model.Api::getId)
            .toList();
    }

    private Api.ApiBuilder apiV4() {
        return Api.builder()
            .id("my-id")
            .environmentId("env-id")
            .crossId("cross-id")
            .name("api-name")
            .description("api-description")
            .version("1.0.0")
            .origin("management")
            .mode("fully_managed")
            .definitionVersion(DefinitionVersion.V4)
            .definition(
                """
                {"id": "my-id", "name": "api-name", "type": "proxy", "apiVersion": "1.0.0", "definitionVersion": "4.0.0", "tags": ["tag1"], "listeners": [{"type": "http", "entrypoints": [{ "type": "http-proxy", "qos": "auto", "configuration": {} }], "paths": [{ "path": "/http_proxy" }]}], "endpointGroups": [{"name": "default-group", "type": "http-proxy", "loadBalancer": { "type": "round-robin" }, "sharedConfiguration": {}, "endpoints": [{"name": "default-endpoint", "type": "http-proxy", "secondary": false, "weight": 1, "inheritConfiguration": true, "configuration": { "target": "https://api.gravitee.io/echo" }, "services": {}}], "services": {}}], "analytics": { "enabled": false }, "failover": { "enabled": true, "maxRetries": 7, "slowCallDuration": 500, "openStateDuration": 11000, "maxFailures": 3, "perSubscription": false }, "flowExecution": { "mode": "default", "matchRequired": false }, "flows": []}
                """
            )
            .type(ApiType.PROXY)
            .createdAt(java.util.Date.from(Instant.parse("2020-02-01T20:22:02.00Z")))
            .updatedAt(java.util.Date.from(Instant.parse("2020-02-02T20:22:02.00Z")))
            .deployedAt(java.util.Date.from(Instant.parse("2020-02-03T20:22:02.00Z")))
            .visibility(io.gravitee.repository.management.model.Visibility.PUBLIC)
            .lifecycleState(LifecycleState.STARTED)
            .picture("my-picture")
            .groups(Set.of("group-1"))
            .categories(Set.of("category-1"))
            .labels(List.of("label-1"))
            .disableMembershipNotifications(true)
            .apiLifecycleState(ApiLifecycleState.PUBLISHED)
            .background("my-background");
    }

    private void initializePrimaryOwnerData() {
        roleQueryService.initWith(
            List.of(
                Role.builder()
                    .id("role-id")
                    .scope(Role.Scope.API)
                    .referenceType(Role.ReferenceType.ORGANIZATION)
                    .referenceId(ORGANIZATION_ID)
                    .name("PRIMARY_OWNER")
                    .build()
            )
        );
        membershipQueryService.initWith(
            List.of(
                Membership.builder()
                    .id("member-id")
                    .memberId("my-member-id")
                    .memberType(Membership.Type.USER)
                    .referenceType(Membership.ReferenceType.API)
                    .referenceId(API_ID)
                    .roleId("role-id")
                    .build()
            )
        );
        userCrudService.initWith(List.of(BaseUserEntity.builder().id("my-member-id").email("one_valid@email.com").build()));
    }
}
