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
package io.gravitee.rest.api.service.cockpit.command.handler;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.gravitee.apim.core.access_point.crud_service.AccessPointCrudService;
import io.gravitee.apim.core.workflow.model.Workflow;
import io.gravitee.cockpit.api.command.v1.CockpitCommandType;
import io.gravitee.cockpit.api.command.v1.environment.DeleteEnvironmentCommand;
import io.gravitee.cockpit.api.command.v1.environment.DeleteEnvironmentCommandPayload;
import io.gravitee.cockpit.api.command.v1.environment.DeleteEnvironmentReply;
import io.gravitee.exchange.api.command.CommandStatus;
import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.repository.management.api.AccessPointRepository;
import io.gravitee.repository.management.api.AiWorkspaceComponentRepository;
import io.gravitee.repository.management.api.ApiCategoryOrderRepository;
import io.gravitee.repository.management.api.ApiHeaderRepository;
import io.gravitee.repository.management.api.ApiKeyRepository;
import io.gravitee.repository.management.api.ApiProductsRepository;
import io.gravitee.repository.management.api.ApiQualityRuleRepository;
import io.gravitee.repository.management.api.ApiRepository;
import io.gravitee.repository.management.api.ApplicationRepository;
import io.gravitee.repository.management.api.AsyncJobRepository;
import io.gravitee.repository.management.api.AuditRepository;
import io.gravitee.repository.management.api.CategoryRepository;
import io.gravitee.repository.management.api.ClientCertificateRepository;
import io.gravitee.repository.management.api.ClientCertificateRequestRepository;
import io.gravitee.repository.management.api.ClientRegistrationProviderRepository;
import io.gravitee.repository.management.api.ClusterRepository;
import io.gravitee.repository.management.api.CnReservationRepository;
import io.gravitee.repository.management.api.CommandRepository;
import io.gravitee.repository.management.api.CredentialRepository;
import io.gravitee.repository.management.api.CustomDashboardRepository;
import io.gravitee.repository.management.api.CustomUserFieldsRepository;
import io.gravitee.repository.management.api.DashboardRepository;
import io.gravitee.repository.management.api.DictionaryRepository;
import io.gravitee.repository.management.api.FederatedSubscriptionStatusRepository;
import io.gravitee.repository.management.api.FlowRepository;
import io.gravitee.repository.management.api.GammaDashboardRepository;
import io.gravitee.repository.management.api.GammaMetricDefinitionRepository;
import io.gravitee.repository.management.api.GenericNotificationConfigRepository;
import io.gravitee.repository.management.api.GroupRepository;
import io.gravitee.repository.management.api.GuardrailRepository;
import io.gravitee.repository.management.api.IdentityProviderActivationRepository;
import io.gravitee.repository.management.api.IntegrationRepository;
import io.gravitee.repository.management.api.InvitationRepository;
import io.gravitee.repository.management.api.KafkaPortRangeRepository;
import io.gravitee.repository.management.api.LiveSessionRepository;
import io.gravitee.repository.management.api.MembershipRepository;
import io.gravitee.repository.management.api.MetadataRepository;
import io.gravitee.repository.management.api.PageRepository;
import io.gravitee.repository.management.api.PageRevisionRepository;
import io.gravitee.repository.management.api.ParameterRepository;
import io.gravitee.repository.management.api.PlanRepository;
import io.gravitee.repository.management.api.PortalCategoryRepository;
import io.gravitee.repository.management.api.PortalListingRepository;
import io.gravitee.repository.management.api.PortalMenuLinkRepository;
import io.gravitee.repository.management.api.PortalNavigationItemRepository;
import io.gravitee.repository.management.api.PortalNotificationConfigRepository;
import io.gravitee.repository.management.api.PortalPageContentRepository;
import io.gravitee.repository.management.api.PortalPageContextRepository;
import io.gravitee.repository.management.api.PortalPageRepository;
import io.gravitee.repository.management.api.PortalRepository;
import io.gravitee.repository.management.api.PromotionRepository;
import io.gravitee.repository.management.api.QualityRuleRepository;
import io.gravitee.repository.management.api.RatingAnswerRepository;
import io.gravitee.repository.management.api.RatingRepository;
import io.gravitee.repository.management.api.RoleRepository;
import io.gravitee.repository.management.api.ScoringFunctionRepository;
import io.gravitee.repository.management.api.ScoringReportRepository;
import io.gravitee.repository.management.api.ScoringRulesetRepository;
import io.gravitee.repository.management.api.SecretRepository;
import io.gravitee.repository.management.api.SharedPolicyGroupHistoryRepository;
import io.gravitee.repository.management.api.SharedPolicyGroupRepository;
import io.gravitee.repository.management.api.SubscriptionFormRepository;
import io.gravitee.repository.management.api.SubscriptionRepository;
import io.gravitee.repository.management.api.ThemeRepository;
import io.gravitee.repository.management.api.TicketRepository;
import io.gravitee.repository.management.api.UserRepository;
import io.gravitee.repository.management.api.WorkflowRepository;
import io.gravitee.repository.management.api.search.ApiCriteria;
import io.gravitee.repository.management.api.search.ApiFieldFilter;
import io.gravitee.repository.management.model.AccessPointReferenceType;
import io.gravitee.repository.management.model.Api;
import io.gravitee.repository.management.model.ApiProduct;
import io.gravitee.repository.management.model.Audit;
import io.gravitee.repository.management.model.CnReservation;
import io.gravitee.repository.management.model.CustomUserFieldReferenceType;
import io.gravitee.repository.management.model.DashboardReferenceType;
import io.gravitee.repository.management.model.InvitationReferenceType;
import io.gravitee.repository.management.model.LifecycleState;
import io.gravitee.repository.management.model.MembershipReferenceType;
import io.gravitee.repository.management.model.MetadataReferenceType;
import io.gravitee.repository.management.model.NotificationReferenceType;
import io.gravitee.repository.management.model.PageReferenceType;
import io.gravitee.repository.management.model.ParameterReferenceType;
import io.gravitee.repository.management.model.PortalNavigationItem;
import io.gravitee.repository.management.model.QualityRule;
import io.gravitee.repository.management.model.RatingReferenceType;
import io.gravitee.repository.management.model.RoleReferenceType;
import io.gravitee.repository.management.model.ThemeReferenceType;
import io.gravitee.repository.management.model.User;
import io.gravitee.repository.management.model.flow.FlowReferenceType;
import io.gravitee.repository.media.api.MediaRepository;
import io.gravitee.rest.api.model.EnvironmentEntity;
import io.gravitee.rest.api.model.PageEntity;
import io.gravitee.rest.api.model.alert.AlertReferenceType;
import io.gravitee.rest.api.model.api.ApiEntity;
import io.gravitee.rest.api.model.configuration.dictionary.DictionaryEntity;
import io.gravitee.rest.api.model.configuration.identity.IdentityProviderActivationReferenceType;
import io.gravitee.rest.api.service.AlertService;
import io.gravitee.rest.api.service.ApplicationAlertService;
import io.gravitee.rest.api.service.EnvironmentService;
import io.gravitee.rest.api.service.common.ExecutionContext;
import io.gravitee.rest.api.service.configuration.dictionary.DictionaryService;
import io.gravitee.rest.api.service.configuration.identity.IdentityProviderActivationService;
import io.gravitee.rest.api.service.exceptions.EnvironmentNotFoundException;
import io.gravitee.rest.api.service.search.SearchEngineService;
import io.gravitee.rest.api.service.v4.ApiStateService;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class DeleteEnvironmentCommandHandlerTest {

    private static final String EMPTY_ENV_ID = "env#1";

    private static final String ENV_ID = "env#2";
    private static final String COCKPIT_SOURCE = "cockpit";
    private static final String COCKPIT_USER_ID = "cockpitUser#1";
    private static final String RESOLVED_APIM_USER_ID = "user#1";
    private static final String API_ID_1 = "api#1";
    private static final String API_ID_2 = "api#2";
    private static final String APP_ID_1 = "app#1";
    private static final String APP_ID_2 = "app#2";
    private static final String ORG_ID = "org#1";
    private static final String DICTIONARY_ID = "dic#1";
    private static final String PLAN_ID_1 = "plan#1";
    private static final String PLAN_ID_2 = "plan#2";
    private static final String GROUP_ID_1 = "group#1";
    private static final String GROUP_ID_2 = "group#2";
    private static final String NOT_FOUND_ENV_ID = "not-found";
    private static final String ERROR_ENV_ID = "error";
    private static final String SUBSCRIPTION_ID_1 = "subscription#1";
    private static final String SUBSCRIPTION_ID_2 = "subscription#2";
    private static final String PAGE_CONTENT_ID = "page-content-id";
    private static final String API_PRODUCT_ID_1 = "api-product#1";
    private static final String API_PRODUCT_ID_2 = "api-product#2";

    @Mock
    private AccessPointRepository accessPointRepository;

    @Mock
    private ApiRepository apiRepository;

    @Mock
    private ApiHeaderRepository apiHeaderRepository;

    @Mock
    private ApplicationRepository applicationRepository;

    @Mock
    private SubscriptionRepository subscriptionRepository;

    @Mock
    private ApiKeyRepository apiKeyRepository;

    @Mock
    private AiWorkspaceComponentRepository aiWorkspaceComponentRepository;

    @Mock
    private ApiProductsRepository apiProductsRepository;

    @Mock
    private PlanRepository planRepository;

    @Mock
    private FlowRepository flowRepository;

    @Mock
    private PageRepository pageRepository;

    @Mock
    private PageRevisionRepository pageRevisionRepository;

    @Mock
    private ParameterRepository parameterRepository;

    @Mock
    private PortalNotificationConfigRepository portalNotificationConfigRepository;

    @Mock
    private ApiCategoryOrderRepository apiCategoryOrderRepository;

    @Mock
    private ApiQualityRuleRepository apiQualityRuleRepository;

    @Mock
    private AuditRepository auditRepository;

    @Mock
    private MediaRepository mediaRepository;

    @Mock
    private MetadataRepository metadataRepository;

    @Mock
    private CustomUserFieldsRepository customUserFieldsRepository;

    @Mock
    private AsyncJobRepository asyncJobRepository;

    @Mock
    private IntegrationRepository integrationRepository;

    @Mock
    private InvitationRepository invitationRepository;

    @Mock
    private KafkaPortRangeRepository kafkaPortRangeRepository;

    @Mock
    private WorkflowRepository workflowRepository;

    @Mock
    private GroupRepository groupRepository;

    @Mock
    private GuardrailRepository guardrailRepository;

    @Mock
    private RoleRepository roleRepository;

    @Mock
    private CategoryRepository categoryRepository;

    @Mock
    private CustomDashboardRepository customDashboardRepository;

    @Mock
    private GammaDashboardRepository gammaDashboardRepository;

    @Mock
    private GammaMetricDefinitionRepository gammaMetricDefinitionRepository;

    @Mock
    private DashboardRepository dashboardRepository;

    @Mock
    private DictionaryRepository dictionaryRepository;

    @Mock
    private GenericNotificationConfigRepository genericNotificationConfigRepository;

    @Mock
    private SharedPolicyGroupRepository sharedPolicyGroupRepository;

    @Mock
    private SharedPolicyGroupHistoryRepository sharedPolicyGroupHistoryRepository;

    @Mock
    private ThemeRepository themeRepository;

    @Mock
    private IdentityProviderActivationRepository identityProviderActivationRepository;

    @Mock
    private CommandRepository commandRepository;

    @Mock
    private RatingRepository ratingRepository;

    @Mock
    private RatingAnswerRepository ratingAnswerRepository;

    @Mock
    private AlertService alertService;

    @Mock
    private EnvironmentService environmentService;

    @Mock
    private ApiStateService apiStateService;

    @Mock
    private AccessPointCrudService accessPointService;

    @Mock
    private IdentityProviderActivationService identityProviderActivationService;

    @Mock
    private DictionaryService dictionaryService;

    @Mock
    private MembershipRepository membershipRepository;

    @Mock
    private PortalCategoryRepository portalCategoryRepository;

    @Mock
    private PortalMenuLinkRepository portalMenuLinkRepository;

    @Mock
    private PortalPageRepository portalPageRepository;

    @Mock
    private PortalPageContextRepository portalPageContextRepository;

    @Mock
    private PortalPageContentRepository portalPageContentRepository;

    @Mock
    private PortalNavigationItemRepository portalNavigationItemRepository;

    @Mock
    private PortalRepository portalRepository;

    @Mock
    private PortalListingRepository portalListingRepository;

    @Mock
    private PromotionRepository promotionRepository;

    @Mock
    private ApplicationAlertService applicationAlertService;

    @Mock
    private ScoringReportRepository scoringReportRepository;

    @Mock
    private ScoringRulesetRepository scoringRulesetRepository;

    @Mock
    private ScoringFunctionRepository scoringFunctionRepository;

    @Mock
    private SearchEngineService searchEngineService;

    @Mock
    private ClientRegistrationProviderRepository clientRegistrationProviderRepository;

    @Mock
    private CnReservationRepository cnReservationRepository;

    @Mock
    private QualityRuleRepository qualityRuleRepository;

    @Mock
    private TicketRepository ticketRepository;

    @Mock
    private ClusterRepository clusterRepository;

    @Mock
    private FederatedSubscriptionStatusRepository federatedSubscriptionStatusRepository;

    @Mock
    private UserRepository userRepository;

    @Mock
    private ClientCertificateRepository clientCertificateRepository;

    @Mock
    private ClientCertificateRequestRepository clientCertificateRequestRepository;

    @Mock
    private SubscriptionFormRepository subscriptionFormRepository;

    @Mock
    private SecretRepository secretRepository;

    @Mock
    private CredentialRepository credentialRepository;

    @Mock
    private LiveSessionRepository liveSessionRepository;

    private DeleteEnvironmentCommandHandler cut;

    @BeforeEach
    public void setUp() throws Exception {
        when(environmentService.findByCockpitId(NOT_FOUND_ENV_ID)).thenThrow(new EnvironmentNotFoundException(NOT_FOUND_ENV_ID));
        when(environmentService.findByCockpitId(ERROR_ENV_ID)).thenThrow(new RuntimeException(ERROR_ENV_ID));
        EnvironmentEntity emptyEnvironment = new EnvironmentEntity();
        emptyEnvironment.setId(EMPTY_ENV_ID);
        emptyEnvironment.setName("Empty environment to delete");
        when(environmentService.findByCockpitId(EMPTY_ENV_ID)).thenReturn(emptyEnvironment);
        when(
            apiRepository.search(
                new ApiCriteria.Builder().state(LifecycleState.STARTED).environmentId(EMPTY_ENV_ID).build(),
                new ApiFieldFilter.Builder().excludeDefinition().excludePicture().build()
            )
        ).thenReturn(List.of());

        EnvironmentEntity environment = new EnvironmentEntity();
        environment.setId(ENV_ID);
        environment.setName("Environment to delete");
        environment.setOrganizationId(ORG_ID);
        when(environmentService.findByCockpitId(ENV_ID)).thenReturn(environment);
        when(dictionaryService.findAll(new ExecutionContext(ORG_ID, ENV_ID))).thenReturn(
            Set.of(DictionaryEntity.builder().id(DICTIONARY_ID).build())
        );

        Api api1 = Api.builder().id(API_ID_1).build();
        Api api2 = Api.builder().id(API_ID_2).build();

        when(
            apiRepository.search(
                new ApiCriteria.Builder().state(LifecycleState.STARTED).environmentId(ENV_ID).build(),
                new ApiFieldFilter.Builder().excludeDefinition().excludePicture().build()
            )
        ).thenReturn(List.of(api1, api2));

        when(apiProductsRepository.findByEnvironmentId(anyString())).thenReturn(Collections.emptySet());
        when(apiRepository.deleteByEnvironmentId(ENV_ID)).thenReturn(List.of(API_ID_1, API_ID_2));
        when(pageRepository.deleteByReferenceIdAndReferenceType(ENV_ID, PageReferenceType.ENVIRONMENT)).thenReturn(
            Map.of(ENV_ID, Collections.emptyList())
        );
        when(pageRepository.deleteByReferenceIdAndReferenceType(API_ID_1, PageReferenceType.API)).thenReturn(
            Map.of(API_ID_1, Collections.emptyList())
        );
        when(pageRepository.deleteByReferenceIdAndReferenceType(API_ID_2, PageReferenceType.API)).thenReturn(
            Map.of(API_ID_2, Collections.emptyList())
        );
        when(ratingRepository.deleteByReferenceIdAndReferenceType(API_ID_1, RatingReferenceType.API)).thenReturn(List.of(API_ID_1));
        when(ratingRepository.deleteByReferenceIdAndReferenceType(API_ID_2, RatingReferenceType.API)).thenReturn(List.of(API_ID_2));
        when(applicationRepository.deleteByEnvironmentId(ENV_ID)).thenReturn(List.of(APP_ID_1, APP_ID_2));
        when(planRepository.deleteByEnvironmentId(ENV_ID)).thenReturn(List.of(PLAN_ID_1, PLAN_ID_2));
        when(groupRepository.deleteByEnvironmentId(ENV_ID)).thenReturn(List.of(GROUP_ID_1, GROUP_ID_2));
        when(subscriptionRepository.deleteByEnvironmentId(ENV_ID)).thenReturn(List.of(SUBSCRIPTION_ID_1, SUBSCRIPTION_ID_2));
        when(userRepository.findBySource(COCKPIT_SOURCE, COCKPIT_USER_ID, ORG_ID)).thenReturn(
            Optional.ofNullable(User.builder().id(RESOLVED_APIM_USER_ID).build())
        );
        when(portalNavigationItemRepository.findAllByOrganizationIdAndEnvironmentId(ORG_ID, ENV_ID)).thenReturn(
            List.of(
                PortalNavigationItem.builder()
                    .referenceId("11111111-1111-1111-1111-111111111111")
                    .id("portal-nav-item-id")
                    .organizationId(ORG_ID)
                    .environmentId(ENV_ID)
                    .title("title")
                    .type(PortalNavigationItem.Type.PAGE)
                    .area(PortalNavigationItem.Area.HOMEPAGE)
                    .rootId("root-id")
                    .order(13)
                    .configuration("{\"portalPageContentId\":\"" + PAGE_CONTENT_ID + "\"}")
                    .published(true)
                    .visibility(PortalNavigationItem.Visibility.PUBLIC)
                    .build()
            )
        );

        cut = new DeleteEnvironmentCommandHandler(
            accessPointRepository,
            apiCategoryOrderRepository,
            apiHeaderRepository,
            apiKeyRepository,
            aiWorkspaceComponentRepository,
            apiProductsRepository,
            apiQualityRuleRepository,
            apiRepository,
            applicationRepository,
            asyncJobRepository,
            auditRepository,
            categoryRepository,
            clientCertificateRepository,
            clientCertificateRequestRepository,
            clientRegistrationProviderRepository,
            cnReservationRepository,
            commandRepository,
            customDashboardRepository,
            customUserFieldsRepository,
            dashboardRepository,
            dictionaryRepository,
            flowRepository,
            gammaDashboardRepository,
            gammaMetricDefinitionRepository,
            genericNotificationConfigRepository,
            groupRepository,
            guardrailRepository,
            identityProviderActivationRepository,
            integrationRepository,
            invitationRepository,
            kafkaPortRangeRepository,
            mediaRepository,
            membershipRepository,
            metadataRepository,
            pageRepository,
            pageRevisionRepository,
            parameterRepository,
            planRepository,
            portalCategoryRepository,
            portalMenuLinkRepository,
            portalNotificationConfigRepository,
            portalPageRepository,
            portalPageContextRepository,
            portalNavigationItemRepository,
            portalPageContentRepository,
            portalRepository,
            portalListingRepository,
            promotionRepository,
            qualityRuleRepository,
            ratingAnswerRepository,
            ratingRepository,
            roleRepository,
            scoringReportRepository,
            scoringRulesetRepository,
            scoringFunctionRepository,
            secretRepository,
            credentialRepository,
            liveSessionRepository,
            sharedPolicyGroupRepository,
            sharedPolicyGroupHistoryRepository,
            subscriptionFormRepository,
            subscriptionRepository,
            themeRepository,
            ticketRepository,
            workflowRepository,
            clusterRepository,
            federatedSubscriptionStatusRepository,
            accessPointService,
            alertService,
            apiStateService,
            applicationAlertService,
            dictionaryService,
            environmentService,
            identityProviderActivationService,
            searchEngineService,
            userRepository
        );
    }

    @Test
    public void should_delete_empty_environment() {
        DeleteEnvironmentReply reply = cut
            .handle(new DeleteEnvironmentCommand(new DeleteEnvironmentCommandPayload("delete-empty-env", EMPTY_ENV_ID, COCKPIT_USER_ID)))
            .blockingGet();

        verify(environmentService).delete(EMPTY_ENV_ID);
        assertEquals(CommandStatus.SUCCEEDED, reply.getCommandStatus());
    }

    @Test
    public void should_delete_unsent_cn_reservations_and_keep_sent_ones() throws TechnicalException {
        when(cnReservationRepository.findByApplicationId(APP_ID_1)).thenReturn(
            List.of(
                CnReservation.builder().id("unsent-reservation").applicationId(APP_ID_1).sent(false).build(),
                CnReservation.builder().id("sent-reservation").applicationId(APP_ID_1).sent(true).build()
            )
        );

        DeleteEnvironmentReply reply = cut
            .handle(new DeleteEnvironmentCommand(new DeleteEnvironmentCommandPayload("delete-env", ENV_ID, COCKPIT_USER_ID)))
            .blockingGet();

        assertEquals(CommandStatus.SUCCEEDED, reply.getCommandStatus());
        verify(cnReservationRepository).deleteIfUnsent("unsent-reservation");
        verify(cnReservationRepository, never()).deleteIfUnsent("sent-reservation");
    }

    @Test
    public void should_reply_succeeded_if_environment_not_found() {
        DeleteEnvironmentReply reply = cut
            .handle(
                new DeleteEnvironmentCommand(new DeleteEnvironmentCommandPayload("delete-empty-env", NOT_FOUND_ENV_ID, COCKPIT_USER_ID))
            )
            .blockingGet();

        assertEquals(CommandStatus.SUCCEEDED, reply.getCommandStatus());
    }

    @Test
    public void should_reply_error_if_throw_an_error() {
        DeleteEnvironmentReply reply = cut
            .handle(new DeleteEnvironmentCommand(new DeleteEnvironmentCommandPayload("delete-empty-env", ERROR_ENV_ID, COCKPIT_USER_ID)))
            .blockingGet();

        assertEquals(CommandStatus.ERROR, reply.getCommandStatus());
    }

    @Test
    public void should_delete_environment() throws TechnicalException {
        DeleteEnvironmentReply reply = cut
            .handle(new DeleteEnvironmentCommand(new DeleteEnvironmentCommandPayload("delete-env", ENV_ID, COCKPIT_USER_ID)))
            .blockingGet();

        ExecutionContext executionContext = new ExecutionContext(ORG_ID, ENV_ID);
        assertEquals(CommandStatus.SUCCEEDED, reply.getCommandStatus());
        verifyDisableEnvironment(executionContext);
        verifyDeleteApis(executionContext);
        verifyDeleteApplications(executionContext);
        verifyDeletePages(executionContext, PageReferenceType.ENVIRONMENT, ENV_ID);

        verify(subscriptionRepository).deleteByEnvironmentId(ENV_ID);
        verify(apiKeyRepository).deleteByEnvironmentId(ENV_ID);
        verify(planRepository).deleteByEnvironmentId(ENV_ID);
        verify(flowRepository).deleteByReferenceIdAndReferenceType(PLAN_ID_1, FlowReferenceType.PLAN);
        verify(flowRepository).deleteByReferenceIdAndReferenceType(PLAN_ID_2, FlowReferenceType.PLAN);
        verify(alertService).deleteAll(AlertReferenceType.ENVIRONMENT, ENV_ID);
        verify(apiHeaderRepository).deleteByEnvironmentId(ENV_ID);
        verify(accessPointRepository).deleteByReferenceIdAndReferenceType(ENV_ID, AccessPointReferenceType.ENVIRONMENT);
        verify(parameterRepository).deleteByReferenceIdAndReferenceType(ENV_ID, ParameterReferenceType.ENVIRONMENT);
        verify(auditRepository).deleteByReferenceIdAndReferenceType(ENV_ID, Audit.AuditReferenceType.ENVIRONMENT);
        verify(customUserFieldsRepository).deleteByReferenceIdAndReferenceType(ENV_ID, CustomUserFieldReferenceType.ENVIRONMENT);
        verify(groupRepository).deleteByEnvironmentId(ENV_ID);
        verify(asyncJobRepository).deleteByEnvironmentId(ENV_ID);
        verify(integrationRepository).deleteByEnvironmentId(ENV_ID);
        verify(membershipRepository).deleteByReferenceIdAndReferenceType(GROUP_ID_1, MembershipReferenceType.GROUP);
        verify(invitationRepository).deleteByReferenceIdAndReferenceType(GROUP_ID_1, InvitationReferenceType.GROUP);
        verify(membershipRepository).deleteByReferenceIdAndReferenceType(GROUP_ID_2, MembershipReferenceType.GROUP);
        verify(invitationRepository).deleteByReferenceIdAndReferenceType(GROUP_ID_2, InvitationReferenceType.GROUP);
        verify(membershipRepository).deleteByReferenceIdAndReferenceType(ENV_ID, MembershipReferenceType.ENVIRONMENT);
        verify(roleRepository).deleteByReferenceIdAndReferenceType(ENV_ID, RoleReferenceType.ENVIRONMENT);
        verify(categoryRepository).deleteByEnvironmentId(ENV_ID);
        verify(dashboardRepository).deleteByReferenceIdAndReferenceType(ENV_ID, DashboardReferenceType.ENVIRONMENT);
        verify(customDashboardRepository).deleteByEnvironmentId(ENV_ID);
        verify(gammaDashboardRepository).deleteByEnvironmentId(ENV_ID);
        verify(gammaMetricDefinitionRepository).deleteByEnvironmentId(ENV_ID);
        verify(dictionaryRepository).deleteByEnvironmentId(ENV_ID);
        verify(portalNotificationConfigRepository).deleteByReferenceIdAndReferenceType(ENV_ID, NotificationReferenceType.ENVIRONMENT);
        verify(genericNotificationConfigRepository).deleteByReferenceIdAndReferenceType(ENV_ID, NotificationReferenceType.ENVIRONMENT);
        verify(guardrailRepository).deleteByEnvironmentId(ENV_ID);
        verify(sharedPolicyGroupRepository).deleteByEnvironmentId(ENV_ID);
        verify(sharedPolicyGroupHistoryRepository).deleteByEnvironmentId(ENV_ID);
        verify(themeRepository).deleteByReferenceIdAndReferenceType(ENV_ID, ThemeReferenceType.ENVIRONMENT);
        verify(identityProviderActivationRepository).deleteByReferenceIdAndReferenceType(
            ENV_ID,
            io.gravitee.repository.management.model.IdentityProviderActivationReferenceType.ENVIRONMENT
        );
        verify(commandRepository).deleteByEnvironmentId(ENV_ID);
        verify(mediaRepository).deleteByEnvironment(ENV_ID);
        verify(portalCategoryRepository).deleteByEnvironmentId(ENV_ID);
        verify(portalMenuLinkRepository).deleteByEnvironmentId(ENV_ID);
        verify(portalPageRepository).deleteByEnvironmentId(ENV_ID);
        verify(portalPageContextRepository).deleteByEnvironmentId(ENV_ID);

        verify(portalPageContentRepository).delete(PAGE_CONTENT_ID);
        verify(portalNavigationItemRepository).deleteByEnvironmentId(ENV_ID);
        verify(portalListingRepository).deleteByEnvironmentId(ENV_ID);

        verify(metadataRepository).deleteByReferenceIdAndReferenceType(ENV_ID, MetadataReferenceType.ENVIRONMENT);
        verify(scoringRulesetRepository).deleteByReferenceId(ENV_ID, "ENVIRONMENT");
        verify(environmentService).delete(ENV_ID);
        verify(clientRegistrationProviderRepository).deleteByEnvironmentId(ENV_ID);
        verify(qualityRuleRepository).deleteByReferenceIdAndReferenceType(ENV_ID, QualityRule.ReferenceType.ENVIRONMENT);
        verify(clusterRepository).deleteByEnvironmentId(ENV_ID);
        verify(federatedSubscriptionStatusRepository).deleteByEnvironmentId(ENV_ID);
        verify(subscriptionFormRepository).deleteByEnvironmentId(ENV_ID);
        verify(secretRepository).deleteByEnvironmentId(ENV_ID);
        verify(credentialRepository).deleteByEnvironmentId(ENV_ID);
        verify(liveSessionRepository).deleteByEnvironmentId(ENV_ID);
    }

    @Test
    public void should_delete_all_api_products_in_environment() throws TechnicalException {
        ApiProduct apiProduct1 = ApiProduct.builder().id(API_PRODUCT_ID_1).environmentId(ENV_ID).name("Product 1").build();
        ApiProduct apiProduct2 = ApiProduct.builder().id(API_PRODUCT_ID_2).environmentId(ENV_ID).name("Product 2").build();
        when(apiProductsRepository.findByEnvironmentId(ENV_ID)).thenReturn(Set.of(apiProduct1, apiProduct2));

        DeleteEnvironmentReply reply = cut
            .handle(new DeleteEnvironmentCommand(new DeleteEnvironmentCommandPayload("delete-env", ENV_ID, COCKPIT_USER_ID)))
            .blockingGet();

        assertEquals(CommandStatus.SUCCEEDED, reply.getCommandStatus());
        verify(apiProductsRepository).findByEnvironmentId(ENV_ID);
        verify(apiProductsRepository).delete(API_PRODUCT_ID_1);
        verify(apiProductsRepository).delete(API_PRODUCT_ID_2);
        verify(flowRepository).deleteByReferenceIdAndReferenceType(API_PRODUCT_ID_1, FlowReferenceType.API_PRODUCT);
        verify(flowRepository).deleteByReferenceIdAndReferenceType(API_PRODUCT_ID_2, FlowReferenceType.API_PRODUCT);
    }

    @Test
    public void should_fail_when_delete_api_product_throws() throws TechnicalException {
        ApiProduct apiProduct = ApiProduct.builder().id(API_PRODUCT_ID_1).environmentId(ENV_ID).name("Product 1").build();
        when(apiProductsRepository.findByEnvironmentId(ENV_ID)).thenReturn(Set.of(apiProduct));
        org.mockito.Mockito.doThrow(new TechnicalException("delete failed")).when(apiProductsRepository).delete(API_PRODUCT_ID_1);

        DeleteEnvironmentReply reply = cut
            .handle(new DeleteEnvironmentCommand(new DeleteEnvironmentCommandPayload("delete-env", ENV_ID, COCKPIT_USER_ID)))
            .blockingGet();

        assertEquals(CommandStatus.ERROR, reply.getCommandStatus());
    }

    @Test
    public void should_fail_when_portal_page_content_delete_throws() throws Exception {
        org.mockito.Mockito.doThrow(new TechnicalException("delete failed")).when(portalPageContentRepository).delete(PAGE_CONTENT_ID);

        DeleteEnvironmentReply reply = cut
            .handle(new DeleteEnvironmentCommand(new DeleteEnvironmentCommandPayload("delete-env", ENV_ID, COCKPIT_USER_ID)))
            .blockingGet();

        assertEquals(CommandStatus.ERROR, reply.getCommandStatus());
    }

    @Test
    public void should_keep_the_environment_when_its_credentials_cannot_be_deleted() throws Exception {
        doThrow(new TechnicalException("delete failed")).when(credentialRepository).deleteByEnvironmentId(ENV_ID);

        DeleteEnvironmentReply reply = cut
            .handle(new DeleteEnvironmentCommand(new DeleteEnvironmentCommandPayload("delete-env", ENV_ID, COCKPIT_USER_ID)))
            .blockingGet();

        assertEquals(CommandStatus.ERROR, reply.getCommandStatus());
        verify(environmentService, never()).delete(ENV_ID);
    }

    @Test
    public void should_keep_the_environment_when_its_secrets_cannot_be_deleted() throws Exception {
        doThrow(new TechnicalException("delete failed")).when(secretRepository).deleteByEnvironmentId(ENV_ID);

        DeleteEnvironmentReply reply = cut
            .handle(new DeleteEnvironmentCommand(new DeleteEnvironmentCommandPayload("delete-env", ENV_ID, COCKPIT_USER_ID)))
            .blockingGet();

        assertEquals(CommandStatus.ERROR, reply.getCommandStatus());
        verify(environmentService, never()).delete(ENV_ID);
    }

    @Test
    public void should_keep_the_environment_when_its_live_sessions_cannot_be_deleted() throws Exception {
        doThrow(new TechnicalException("delete failed")).when(liveSessionRepository).deleteByEnvironmentId(ENV_ID);

        DeleteEnvironmentReply reply = cut
            .handle(new DeleteEnvironmentCommand(new DeleteEnvironmentCommandPayload("delete-env", ENV_ID, COCKPIT_USER_ID)))
            .blockingGet();

        assertEquals(CommandStatus.ERROR, reply.getCommandStatus());
        verify(environmentService, never()).delete(ENV_ID);
    }

    @Test
    public void should_skip_portal_page_content_delete_when_portalPageContentId_cannot_be_extracted() throws Exception {
        // override navigation items to provide an item without portalPageContentId in configuration
        when(portalNavigationItemRepository.findAllByOrganizationIdAndEnvironmentId(ORG_ID, ENV_ID)).thenReturn(
            List.of(
                PortalNavigationItem.builder()
                    .referenceId("11111111-1111-1111-1111-111111111111")
                    .id("portal-nav-item-id")
                    .organizationId(ORG_ID)
                    .environmentId(ENV_ID)
                    .title("title")
                    .type(PortalNavigationItem.Type.PAGE)
                    .area(PortalNavigationItem.Area.HOMEPAGE)
                    .rootId("root-id")
                    .order(13)
                    .configuration("{}")
                    .published(true)
                    .visibility(PortalNavigationItem.Visibility.PUBLIC)
                    .build()
            )
        );

        DeleteEnvironmentReply reply = cut
            .handle(new DeleteEnvironmentCommand(new DeleteEnvironmentCommandPayload("delete-env", ENV_ID, COCKPIT_USER_ID)))
            .blockingGet();

        assertEquals(CommandStatus.SUCCEEDED, reply.getCommandStatus());

        // page delete should not be invoked because no portalPageContentId could be extracted
        org.mockito.Mockito.verify(portalPageContentRepository, org.mockito.Mockito.never()).delete(org.mockito.Mockito.anyString());
        // navigation items should still be deleted
        verify(portalNavigationItemRepository).deleteByEnvironmentId(ENV_ID);
    }

    private void verifyDeleteApplications(ExecutionContext executionContext) throws TechnicalException {
        verify(applicationRepository).deleteByEnvironmentId(executionContext.getEnvironmentId());
        verifyDeleteApplication(executionContext, APP_ID_1);
        verifyDeleteApplication(executionContext, APP_ID_2);
    }

    private void verifyDeleteApplication(ExecutionContext executionContext, String appId) throws TechnicalException {
        verify(genericNotificationConfigRepository).deleteByReferenceIdAndReferenceType(appId, NotificationReferenceType.APPLICATION);
        verify(membershipRepository).deleteByReferenceIdAndReferenceType(appId, MembershipReferenceType.APPLICATION);
        verify(applicationAlertService).deleteAll(appId);
        verify(portalNotificationConfigRepository).deleteByReferenceIdAndReferenceType(appId, NotificationReferenceType.APPLICATION);
        verify(auditRepository).deleteByReferenceIdAndReferenceType(appId, Audit.AuditReferenceType.APPLICATION);
        verify(metadataRepository).deleteByReferenceIdAndReferenceType(appId, MetadataReferenceType.APPLICATION);
        verify(invitationRepository).deleteByReferenceIdAndReferenceType(appId, InvitationReferenceType.APPLICATION);
        verify(workflowRepository).deleteByReferenceIdAndReferenceType(appId, Workflow.ReferenceType.APPLICATION.name());
        verify(ticketRepository).deleteByApplicationId(appId);
        verify(clientCertificateRepository).deleteByApplicationId(appId);
        verify(clientCertificateRequestRepository).deleteByApplicationId(appId);
    }

    private void verifyDeleteApis(ExecutionContext executionContext) throws TechnicalException {
        verify(apiRepository).deleteByEnvironmentId(executionContext.getEnvironmentId());
        verifyDeleteApi(executionContext, API_ID_1);
        verifyDeleteApi(executionContext, API_ID_2);
    }

    private void verifyDeleteApi(ExecutionContext executionContext, String apiId) throws TechnicalException {
        verify(alertService).deleteAll(AlertReferenceType.API, apiId);
        verify(membershipRepository).deleteByReferenceIdAndReferenceType(apiId, MembershipReferenceType.API);
        verify(genericNotificationConfigRepository).deleteByReferenceIdAndReferenceType(apiId, NotificationReferenceType.API);
        verify(searchEngineService).delete(executionContext, ApiEntity.builder().id(apiId).build());
        verifyDeletePages(executionContext, PageReferenceType.API, apiId);
        verify(portalNotificationConfigRepository).deleteByReferenceIdAndReferenceType(apiId, NotificationReferenceType.API);
        verify(promotionRepository).deleteByApiId(apiId);
        verify(apiCategoryOrderRepository).deleteByApiId(apiId);
        verify(apiQualityRuleRepository).deleteByApi(apiId);
        verify(mediaRepository).deleteAllByApi(apiId);
        verify(metadataRepository).deleteByReferenceIdAndReferenceType(apiId, MetadataReferenceType.API);
        verify(invitationRepository).deleteByReferenceIdAndReferenceType(apiId, InvitationReferenceType.API);
        verify(ratingRepository).deleteByReferenceIdAndReferenceType(apiId, RatingReferenceType.API);
        verify(ratingAnswerRepository).deleteByRating(apiId);
        verify(scoringReportRepository).deleteByApi(apiId);
        verify(flowRepository).deleteByReferenceIdAndReferenceType(apiId, FlowReferenceType.API);
        verify(ticketRepository).deleteByApiId(apiId);
    }

    private void verifyDeletePages(ExecutionContext executionContext, PageReferenceType type, String id) throws TechnicalException {
        verify(pageRepository).deleteByReferenceIdAndReferenceType(id, type);
        verify(searchEngineService).delete(executionContext, PageEntity.builder().id(id).build());
        verify(pageRevisionRepository).deleteByPageId(id);
    }

    private void verifyDisableEnvironment(ExecutionContext executionContext) {
        verify(apiStateService).stopWithoutNotification(executionContext, API_ID_1, RESOLVED_APIM_USER_ID);
        verify(apiStateService).stopWithoutNotification(executionContext, API_ID_2, RESOLVED_APIM_USER_ID);
        verify(dictionaryService).stop(executionContext, DICTIONARY_ID);
        verify(identityProviderActivationService).removeAllIdpsFromTarget(
            executionContext,
            new IdentityProviderActivationService.ActivationTarget(
                executionContext.getEnvironmentId(),
                IdentityProviderActivationReferenceType.ENVIRONMENT
            )
        );
    }

    @Test
    public void should_support_type() {
        assertEquals(CockpitCommandType.DELETE_ENVIRONMENT.name(), cut.supportType());
    }
}
