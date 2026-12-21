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
package inmemory.spring;

import inmemory.*;
import io.gravitee.apim.core.api.domain_service.NotificationCRDDomainService;
import io.gravitee.apim.core.api.query_service.ApiPortalSearchQueryService;
import io.gravitee.apim.core.application.domain_service.ValidateApplicationImagesDomainService;
import io.gravitee.apim.core.credential.service_provider.SecretExpressionParser;
import io.gravitee.apim.core.event.query_service.EventLatestQueryService;
import io.gravitee.apim.core.federated_subscription_status.domain_service.FederatedAccessProperties;
import io.gravitee.apim.core.integration.service_provider.A2aAgentFetcher;
import io.gravitee.apim.core.newtai.service_provider.NewtAIProvider;
import io.gravitee.apim.core.portal.domain_service.PortalAutomationProperties;
import io.gravitee.apim.core.portal_category.domain_service.PortalCategoryDomainService;
import io.gravitee.apim.core.portal_page.crud_service.PortalPageContentCrudService;
import io.gravitee.apim.core.portal_page.query_service.PortalNavigationItemsQueryService;
import io.gravitee.apim.core.portal_page.query_service.PortalPageContentQueryService;
import io.gravitee.apim.core.specgen.crud_service.ApiSpecGenCrudService;
import io.gravitee.apim.core.specgen.query_service.ApiSpecGenQueryService;
import io.gravitee.apim.core.specgen.service_provider.OasProvider;
import io.gravitee.apim.core.specgen.service_provider.SpecGenNotificationProvider;
import io.gravitee.apim.core.specgen.service_provider.SpecGenProvider;
import io.gravitee.apim.core.theme.domain_service.ThemeImageWriteValidator;
import io.gravitee.apim.core.workflow.query_service.WorkflowQueryService;
import io.gravitee.apim.infra.credential.SpelSecretExpressionParser;
import io.gravitee.apim.infra.domain_service.application.ValidateApplicationImagesDomainServiceImpl;
import io.gravitee.apim.infra.domain_service.federated_subscription_status.FederatedAccessPropertiesImpl;
import io.gravitee.apim.infra.domain_service.theme.ThemeImageWriteValidatorImpl;
import io.gravitee.apim.infra.query_service.audit.AuditEventQueryServiceImpl;
import org.mockito.Mockito;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class InMemoryConfiguration {

    @Bean
    public ApiQueryServiceInMemory apiQueryService(ApiCrudServiceInMemory apiCrudServiceInMemory) {
        return new ApiQueryServiceInMemory(apiCrudServiceInMemory);
    }

    @Bean
    public ApiCrudServiceInMemory apiCrudService() {
        return new ApiCrudServiceInMemory();
    }

    @Bean
    public ApiDefinitionCrudServiceInMemory apiDefinitionCrudService(ApiCrudServiceInMemory apiCrudServiceInMemory) {
        return new ApiDefinitionCrudServiceInMemory(apiCrudServiceInMemory);
    }

    @Bean
    public ApiMetadataQueryServiceInMemory apiMetadataQueryService() {
        return new ApiMetadataQueryServiceInMemory();
    }

    @Bean
    public ApplicationCrudServiceInMemory applicationRepository() {
        return new ApplicationCrudServiceInMemory();
    }

    @Bean
    public ApplicationMetadataCrudServiceInMemory applicationMetadataCrudService() {
        return new ApplicationMetadataCrudServiceInMemory();
    }

    @Bean
    public ApiKeyCrudServiceInMemory apiKeyCrudService() {
        return Mockito.spy(new ApiKeyCrudServiceInMemory());
    }

    @Bean
    public ApiKeyQueryServiceInMemory apiKeyQueryService(
        ApiKeyCrudServiceInMemory apiKeyCrudService,
        SubscriptionCrudServiceInMemory subscriptionCrudService
    ) {
        return new ApiKeyQueryServiceInMemory(apiKeyCrudService, subscriptionCrudService);
    }

    @Bean
    public AuditCrudServiceInMemory auditCrudService() {
        return new AuditCrudServiceInMemory();
    }

    @Bean
    public ConnectionLogsCrudServiceInMemory connectionLogRepository() {
        return new ConnectionLogsCrudServiceInMemory();
    }

    @Bean
    public DashboardCrudServiceInMemory dashboardCrudService() {
        return new DashboardCrudServiceInMemory();
    }

    @Bean
    public MessageLogsCrudServiceInMemory messageLogsCrudService() {
        return new MessageLogsCrudServiceInMemory();
    }

    @Bean
    public EnvironmentCrudServiceInMemory environmentCrudService() {
        return new EnvironmentCrudServiceInMemory();
    }

    @Bean
    public AggregatedMessageLogCrudServiceInMemory aggregatedMessageLogRepository() {
        return new AggregatedMessageLogCrudServiceInMemory();
    }

    @Bean
    public PlanCrudServiceInMemory planCrudService() {
        return new PlanCrudServiceInMemory();
    }

    @Bean
    public PlanQueryServiceInMemory planQueryService(PlanCrudServiceInMemory planCrudService) {
        return new PlanQueryServiceInMemory(planCrudService);
    }

    @Bean
    public KafkaPortRangeCrudServiceInMemory kafkaPortRangeCrudService() {
        return new KafkaPortRangeCrudServiceInMemory();
    }

    @Bean
    public SubscriptionCrudServiceInMemory subscriptionCrudService() {
        return new SubscriptionCrudServiceInMemory();
    }

    @Bean
    public SubscriptionQueryServiceInMemory subscriptionQueryService(
        SubscriptionCrudServiceInMemory subscriptionCrudService,
        PlanCrudServiceInMemory planCrudService
    ) {
        return new SubscriptionQueryServiceInMemory(subscriptionCrudService, planCrudService);
    }

    @Bean
    TriggerNotificationDomainServiceInMemory triggerNotificationDomainService() {
        return new TriggerNotificationDomainServiceInMemory();
    }

    @Bean
    public UserCrudServiceInMemory userCrudService() {
        return new UserCrudServiceInMemory();
    }

    @Bean
    public PauseSubscriptionDomainServiceInMemory pauseSubscriptionDomainService() {
        return new PauseSubscriptionDomainServiceInMemory();
    }

    @Bean
    public StopApiDomainServiceInMemory stopApiDomainService() {
        return new StopApiDomainServiceInMemory();
    }

    @Bean
    public UserAccessServiceInMemory userAccessService() {
        return new UserAccessServiceInMemory();
    }

    @Bean
    public PersonalAccessTokenServiceInMemory personalAccessTokenService() {
        return new PersonalAccessTokenServiceInMemory();
    }

    @Bean
    public UserQueryServiceInMemory userQueryService(UserCrudServiceInMemory userCrudService) {
        return new UserQueryServiceInMemory(userCrudService);
    }

    @Bean
    public UserDomainServiceInMemory userDomainService() {
        return new UserDomainServiceInMemory();
    }

    @Bean
    public PageQueryServiceInMemory pageQueryService() {
        return new PageQueryServiceInMemory();
    }

    @Bean
    public PageCrudServiceInMemory pageCrudService() {
        return new PageCrudServiceInMemory();
    }

    @Bean
    public PageRevisionCrudServiceInMemory pageRevisionCrudService() {
        return new PageRevisionCrudServiceInMemory();
    }

    @Bean
    public AccessPointQueryServiceInMemory accessPointQueryService() {
        return new AccessPointQueryServiceInMemory();
    }

    @Bean
    public AccessPointCrudServiceInMemory accessPointCrudService(AccessPointQueryServiceInMemory accessPointQueryService) {
        return new AccessPointCrudServiceInMemory(accessPointQueryService);
    }

    @Bean
    public InstallationAccessQueryServiceInMemory installationAccessService() {
        return new InstallationAccessQueryServiceInMemory();
    }

    @Bean
    public InstallationTypeDomainServiceInMemory installationTypeDomainService() {
        return new InstallationTypeDomainServiceInMemory();
    }

    @Bean
    public ParametersDomainServiceInMemory parametersDomainService() {
        return new ParametersDomainServiceInMemory();
    }

    @Bean
    public InstanceQueryServiceInMemory instanceQueryService() {
        return new InstanceQueryServiceInMemory();
    }

    @Bean
    public EventCrudInMemory eventCrudService() {
        return new EventCrudInMemory();
    }

    @Bean
    public EventLatestCrudInMemory eventLatestCrudService() {
        return new EventLatestCrudInMemory();
    }

    @Bean
    public EventLatestQueryService eventLatestQueryService() {
        return new EventLatestQueryServiceInMemory();
    }

    @Bean
    public ParametersQueryServiceInMemory parametersQueryService() {
        return new ParametersQueryServiceInMemory();
    }

    @Bean
    public EntrypointPluginQueryServiceInMemory entrypointPluginQueryService() {
        return new EntrypointPluginQueryServiceInMemory();
    }

    @Bean
    public EndpointPluginQueryServiceInMemory endpointPluginQueryService() {
        return new EndpointPluginQueryServiceInMemory();
    }

    @Bean
    public PolicyPluginQueryServiceInMemory policyPluginQueryService() {
        return new PolicyPluginQueryServiceInMemory();
    }

    @Bean
    public ResourcePluginQueryServiceInMemory resourcePluginQueryService() {
        return new ResourcePluginQueryServiceInMemory();
    }

    @Bean
    public ResourcePluginCrudServiceInMemory resourcePluginCrudService() {
        return new ResourcePluginCrudServiceInMemory();
    }

    @Bean
    public FlowCrudServiceInMemory flowCrudService() {
        return new FlowCrudServiceInMemory();
    }

    @Bean
    public LicenseCrudServiceInMemory licenseCrudService() {
        return new LicenseCrudServiceInMemory();
    }

    @Bean
    public AuditQueryServiceInMemory auditQueryService(AuditCrudServiceInMemory auditCrudServiceInMemory) {
        return new AuditQueryServiceInMemory(auditCrudServiceInMemory);
    }

    @Bean
    public AuditMetadataQueryServiceInMemory auditMetadataQueryService() {
        return new AuditMetadataQueryServiceInMemory();
    }

    @Bean
    public AuditEventQueryServiceImpl auditEventQueryService() {
        return new AuditEventQueryServiceImpl();
    }

    @Bean
    public EventQueryServiceInMemory eventQueryService() {
        return new EventQueryServiceInMemory();
    }

    @Bean
    public GroupQueryServiceInMemory groupQueryService() {
        return new GroupQueryServiceInMemory();
    }

    @Bean
    public CreateGroupDomainServiceInMemory createGroupDomainService(GroupQueryServiceInMemory groupQueryService) {
        return new CreateGroupDomainServiceInMemory(groupQueryService);
    }

    @Bean
    public MembershipCrudServiceInMemory membershipCrudService() {
        return new MembershipCrudServiceInMemory();
    }

    @Bean
    public MembershipQueryServiceInMemory membershipQueryService(MembershipCrudServiceInMemory membershipCrudService) {
        return new MembershipQueryServiceInMemory(membershipCrudService);
    }

    @Bean
    public RoleQueryServiceInMemory roleQueryService() {
        return new RoleQueryServiceInMemory();
    }

    @Bean
    public IndexerInMemory indexer() {
        return new IndexerInMemory();
    }

    @Bean
    public NoopTemplateResolverDomainService noopTemplateResolverDomainService() {
        return new NoopTemplateResolverDomainService();
    }

    @Bean
    public NoopSwaggerOpenApiResolver noopSwaggerOpenApiResolver() {
        return new NoopSwaggerOpenApiResolver();
    }

    @Bean
    public IntegrationCrudServiceInMemory integrationCrudService() {
        return new IntegrationCrudServiceInMemory();
    }

    @Bean
    public AsyncJobCrudServiceInMemory asyncJobCrudService() {
        return new AsyncJobCrudServiceInMemory();
    }

    @Bean
    public IntegrationQueryServiceInMemory integrationQueryService(IntegrationCrudServiceInMemory integrationCrudServiceInMemory) {
        return new IntegrationQueryServiceInMemory(integrationCrudServiceInMemory);
    }

    @Bean
    public AsyncJobQueryServiceInMemory asyncJobQueryService(AsyncJobCrudServiceInMemory asyncJobCrudServiceInMemory) {
        return new AsyncJobQueryServiceInMemory(asyncJobCrudServiceInMemory);
    }

    @Bean
    public MetadataCrudServiceInMemory metadataCrudService() {
        return new MetadataCrudServiceInMemory();
    }

    @Bean
    public IntegrationAgentInMemory integrationAgent() {
        return new IntegrationAgentInMemory();
    }

    @Bean
    public ApiCategoryQueryServiceInMemory apiCategoryQueryService() {
        return new ApiCategoryQueryServiceInMemory();
    }

    @Bean
    public PrimaryOwnerDomainServiceInMemory primaryOwnerDomainService() {
        return new PrimaryOwnerDomainServiceInMemory();
    }

    @Bean
    public ImportApplicationCRDDomainServiceInMemory applicationCRDDomainService() {
        return new ImportApplicationCRDDomainServiceInMemory();
    }

    @Bean
    public FetchApiDefinitionFromUrlDomainServiceInMemory fetchApiDefinitionFromUrlDomainService() {
        return new FetchApiDefinitionFromUrlDomainServiceInMemory();
    }

    @Bean
    public ApplicationMetadataQueryServiceInMemory applicationMetadataQueryService() {
        return new ApplicationMetadataQueryServiceInMemory();
    }

    @Bean
    public ApiCRDExportDomainServiceInMemory apiCRDExportDomainService() {
        return new ApiCRDExportDomainServiceInMemory();
    }

    @Bean
    public ThemeQueryServiceInMemory themeQueryService() {
        return new ThemeQueryServiceInMemory();
    }

    @Bean
    public TagQueryServiceInMemory tagQueryService() {
        return new TagQueryServiceInMemory();
    }

    @Bean
    public ApiAuthorizationDomainServiceInMemory apiAuthorizationDomainService() {
        return new ApiAuthorizationDomainServiceInMemory();
    }

    @Bean
    public ApiCategoryOrderQueryServiceInMemory categoryApiQueryService() {
        return new ApiCategoryOrderQueryServiceInMemory();
    }

    @Bean
    public CategoryQueryServiceInMemory categoryQueryService() {
        return new CategoryQueryServiceInMemory();
    }

    @Bean
    public ValidateResourceDomainServiceInMemory validateResourceDomainService() {
        return new ValidateResourceDomainServiceInMemory();
    }

    @Bean
    public CategoryApiCrudServiceInMemory categoryApiCrudService() {
        return new CategoryApiCrudServiceInMemory();
    }

    @Bean
    public UpdateCategoryApiDomainServiceInMemory updateCategoryApiDomainService() {
        return new UpdateCategoryApiDomainServiceInMemory();
    }

    @Bean
    public ThemeCrudServiceInMemory themeCrudService() {
        return new ThemeCrudServiceInMemory();
    }

    @Bean
    public ThemeImageWriteValidator themeImageWriteValidator() {
        return new ThemeImageWriteValidatorImpl();
    }

    @Bean
    public ValidateApplicationImagesDomainService validateApplicationImagesDomainService() {
        return new ValidateApplicationImagesDomainServiceImpl();
    }

    @Bean
    public ThemeServiceLegacyWrapperInMemory themeServiceLegacyWrapper() {
        return new ThemeServiceLegacyWrapperInMemory();
    }

    @Bean
    public ThemePortalNextAssetsDomainServiceInMemory themePortalNextAssetsDomainServiceInMemory() {
        return new ThemePortalNextAssetsDomainServiceInMemory();
    }

    @Bean
    public ScoringProviderInMemory scoringProviderInMemory() {
        return new ScoringProviderInMemory();
    }

    @Bean
    public PortalMenuLinkCrudServiceInMemory portalMenuLinkCrudService() {
        return new PortalMenuLinkCrudServiceInMemory();
    }

    @Bean
    public PortalMenuLinkQueryServiceInMemory portalMenuLinkQueryService(
        PortalMenuLinkCrudServiceInMemory portalMenuLinkCrudServiceInMemory
    ) {
        return new PortalMenuLinkQueryServiceInMemory(portalMenuLinkCrudServiceInMemory);
    }

    @Bean
    public ScoringProviderInMemory scoringProvider() {
        return new ScoringProviderInMemory();
    }

    @Bean
    public ScoringReportCrudServiceInMemory scoringReportCrudService() {
        return new ScoringReportCrudServiceInMemory();
    }

    @Bean
    public ScoringReportQueryServiceInMemory scoringReportQueryService() {
        return new ScoringReportQueryServiceInMemory();
    }

    @Bean
    public ScoringRulesetCrudServiceInMemory scoringRulesetCrudService() {
        return new ScoringRulesetCrudServiceInMemory();
    }

    @Bean
    public ScoringRulesetQueryServiceInMemory scoringRulesetQueryService(ScoringRulesetCrudServiceInMemory scoringRulesetCrudService) {
        return new ScoringRulesetQueryServiceInMemory(scoringRulesetCrudService);
    }

    @Bean
    public ScoringFunctionCrudServiceInMemory scoringFunctionCrudService() {
        return new ScoringFunctionCrudServiceInMemory();
    }

    @Bean
    public ScoringFunctionQueryServiceInMemory scoringFunctionQueryService(ScoringFunctionCrudServiceInMemory scoringFunctionCrudService) {
        return new ScoringFunctionQueryServiceInMemory(scoringFunctionCrudService);
    }

    @Bean
    public ApiSpecGenQueryService apiSpecGenQueryService() {
        return new ApiSpecGenQueryServiceInMemory();
    }

    @Bean
    public SpecGenProvider specGenProvider() {
        return new SpecGenProviderInMemory();
    }

    @Bean
    public SpecGenNotificationProvider specGenNotificationProvider() {
        return new SpecGenNotificationProviderInMemory();
    }

    @Bean
    public OasProvider oasProvider() {
        return new OasProviderInMemory();
    }

    @Bean
    public ApiSpecGenCrudService apiSpecGenCrudService() {
        return new ApiSpecGenCrudServiceInMemory();
    }

    @Bean
    public WorkflowQueryService workflowQueryService() {
        return new WorkflowQueryServiceInMemory();
    }

    @Bean
    public ApplicationQueryServiceInMemory applicationQueryService(ApplicationCrudServiceInMemory applicationCrudService) {
        return new ApplicationQueryServiceInMemory(applicationCrudService);
    }

    @Bean
    public ApiExposedEntrypointDomainServiceInMemory apiExposedEntrypointDomainServiceInMemory() {
        return new ApiExposedEntrypointDomainServiceInMemory();
    }

    @Bean
    NotificationCRDDomainService notificationCRDDomainServiceInMemory() {
        return new NotificationCRDDomainServiceInMemory();
    }

    @Bean
    public A2aAgentFetcher a2aAgentFetcher() {
        return new A2aAgentFetcherInMemory();
    }

    @Bean
    public NewtAIProvider newtAIProvider() {
        return new NewtAIProviderInMemory();
    }

    @Bean
    public PromotionQueryServiceInMemory promotionQueryService() {
        return new PromotionQueryServiceInMemory();
    }

    @Bean
    public PromotionCrudServiceInMemory promotionCrudService() {
        return new PromotionCrudServiceInMemory();
    }

    @Bean
    public PortalPageContentCrudService portalPageContentCrudService() {
        return new PortalPageContentCrudServiceInMemory();
    }

    @Bean
    public PortalPageContentQueryService portalPageContentQueryService() {
        return new PortalPageContentQueryServiceInMemory();
    }

    @Bean
    public PortalNavigationManifestParserInMemory portalNavigationManifestParser() {
        return new PortalNavigationManifestParserInMemory();
    }

    @Bean
    public PortalNavigationItemsQueryService portalNavigationItemsQueryService(
        PortalNavigationItemsCrudServiceInMemory portalNavigationItemsCrudService
    ) {
        // Shares the crud storage so items created during a request are queryable, as with a real repository
        return new PortalNavigationItemsQueryServiceInMemory(portalNavigationItemsCrudService.storage());
    }

    @Bean
    public ApiPortalSearchQueryService apiPortalSearchQueryService() {
        return new ApiPortalSearchQueryServiceInMemory();
    }

    @Bean
    public ClusterApiSearchQueryServiceInMemory clusterApiSearchQueryService() {
        return new ClusterApiSearchQueryServiceInMemory();
    }

    @Bean
    public PortalNavigationItemsCrudServiceInMemory portalNavigationItemsCrudService() {
        return new PortalNavigationItemsCrudServiceInMemory();
    }

    @Bean
    public PortalCrudServiceInMemory portalCrudService() {
        return new PortalCrudServiceInMemory();
    }

    @Bean
    public PortalAutomationProperties portalAutomationProperties() {
        return () -> false;
    }

    @Bean
    public FederatedAccessProperties federatedAccessProperties() {
        return new FederatedAccessPropertiesImpl(15, 5, 24, 10);
    }

    @Bean
    public PortalListingCrudServiceInMemory portalListingCrudService() {
        return new PortalListingCrudServiceInMemory();
    }

    @Bean
    public ApiProductCrudServiceInMemory apiProductCrudService() {
        return new ApiProductCrudServiceInMemory();
    }

    @Bean
    public ApiProductQueryServiceInMemory apiProductQueryService(ApiProductCrudServiceInMemory apiProductCrudServiceInMemory) {
        return new ApiProductQueryServiceInMemory();
    }

    @Bean
    public ApiProductSearchQueryServiceInMemory apiProductSearchQueryService() {
        return new ApiProductSearchQueryServiceInMemory();
    }

    @Bean
    public ClientCertificateCrudServiceInMemory clientCertificateCrudService() {
        return new ClientCertificateCrudServiceInMemory();
    }

    @Bean
    public ClientCertificateRequestCrudServiceInMemory clientCertificateRequestCrudService() {
        return new ClientCertificateRequestCrudServiceInMemory();
    }

    @Bean
    public SubscriptionFormCrudServiceInMemory subscriptionFormCrudService() {
        return new SubscriptionFormCrudServiceInMemory();
    }

    @Bean
    public SubscriptionFormQueryServiceInMemory subscriptionFormQueryService() {
        return new SubscriptionFormQueryServiceInMemory();
    }

    @Bean
    public SubscriptionFormElResolverInMemory subscriptionFormElResolver() {
        return new SubscriptionFormElResolverInMemory();
    }

    @Bean
    public ClusterQueryServiceInMemory clusterQueryService() {
        return new ClusterQueryServiceInMemory();
    }

    @Bean
    public ClusterCrudServiceInMemory clusterCrudService() {
        return new ClusterCrudServiceInMemory();
    }

    @Bean
    public ClusterSecretResolverInMemory clusterSecretResolver() {
        return new ClusterSecretResolverInMemory();
    }

    @Bean
    public SecretCrudServiceInMemory secretCrudService() {
        return new SecretCrudServiceInMemory();
    }

    @Bean
    public SecretQueryServiceInMemory secretQueryService() {
        return new SecretQueryServiceInMemory();
    }

    @Bean
    public SecretValueEncryptorInMemory secretValueEncryptor() {
        return new SecretValueEncryptorInMemory();
    }

    @Bean
    public CredentialCrudServiceInMemory credentialCrudService() {
        return new CredentialCrudServiceInMemory();
    }

    @Bean
    public CredentialQueryServiceInMemory credentialQueryService(CredentialCrudServiceInMemory credentialCrudService) {
        return new CredentialQueryServiceInMemory(credentialCrudService);
    }

    @Bean
    public CredentialConsumersInMemory credentialConsumers() {
        return new CredentialConsumersInMemory();
    }

    @Bean
    public SecretExpressionParser secretExpressionParser() {
        return new SpelSecretExpressionParser();
    }

    @Bean
    public PortalCategoryCrudServiceInMemory portalCategoryCrudService() {
        return new PortalCategoryCrudServiceInMemory();
    }

    @Bean
    public PortalCategoryQueryServiceInMemory portalCategoryQueryService() {
        return new PortalCategoryQueryServiceInMemory();
    }

    @Bean
    public PortalCategoryDomainService portalCategoryDomainService(
        PortalCategoryCrudServiceInMemory portalCategoryCrudServiceInMemory,
        PortalCategoryQueryServiceInMemory portalCategoryQueryServiceInMemory
    ) {
        return new PortalCategoryDomainService(portalCategoryCrudServiceInMemory, portalCategoryQueryServiceInMemory);
    }

    @Bean
    public CnReservationCrudServiceInMemory cnReservationCrudService() {
        return new CnReservationCrudServiceInMemory();
    }

    @Bean
    public FederatedSubscriptionStatusCrudServiceInMemory federatedSubscriptionStatusCrudService() {
        return new FederatedSubscriptionStatusCrudServiceInMemory();
    }
}
