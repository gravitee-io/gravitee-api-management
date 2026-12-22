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
package io.gravitee.apim.rest.api.automation.spring;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;

import com.fasterxml.jackson.databind.ObjectMapper;
import fakes.spring.FakeConfiguration;
import inmemory.ApiCRDExportDomainServiceInMemory;
import inmemory.ApiCrudServiceInMemory;
import inmemory.ApiExposedEntrypointDomainServiceInMemory;
import inmemory.ApplicationCrudServiceInMemory;
import inmemory.CRDMembersDomainServiceInMemory;
import inmemory.ClientCertificateCrudServiceInMemory;
import inmemory.EventLatestCrudInMemory;
import inmemory.GroupCrudServiceInMemory;
import inmemory.GroupQueryServiceInMemory;
import inmemory.PageCrudServiceInMemory;
import inmemory.PageSourceDomainServiceInMemory;
import inmemory.ParametersQueryServiceInMemory;
import inmemory.PortalNavigationItemSourceDomainServiceInMemory;
import inmemory.PortalPageContentQueryServiceInMemory;
import inmemory.SharedPolicyGroupCrudServiceInMemory;
import inmemory.SharedPolicyGroupHistoryCrudServiceInMemory;
import inmemory.SubscriptionSearchQueryServiceInMemory;
import inmemory.spring.InMemoryConfiguration;
import io.gravitee.apim.core.analytics_engine.domain_service.AnalyticsQueryContextLoader;
import io.gravitee.apim.core.analytics_engine.domain_service.AnalyticsQueryContextLoaderResolver;
import io.gravitee.apim.core.analytics_engine.domain_service.BucketNamesPostProcessor;
import io.gravitee.apim.core.analytics_engine.domain_service.FilterValueNameResolver;
import io.gravitee.apim.core.analytics_engine.domain_service.QueryFilterTransformer;
import io.gravitee.apim.core.analytics_engine.domain_service.UnitEnrichmentPostProcessor;
import io.gravitee.apim.core.analytics_engine.query_service.AnalyticsDefinitionQueryService;
import io.gravitee.apim.core.analytics_engine.query_service.FilterValuesQueryService;
import io.gravitee.apim.core.analytics_engine.use_case.GetApiMetricSpecUseCase;
import io.gravitee.apim.core.analytics_engine.use_case.GetApiSpecUseCase;
import io.gravitee.apim.core.analytics_engine.use_case.GetMetricFacetSpecUseCase;
import io.gravitee.apim.core.analytics_engine.use_case.GetMetricFilterSpecUseCase;
import io.gravitee.apim.core.api.crud_service.ApiCrudService;
import io.gravitee.apim.core.api.domain_service.ApiCRDTargetDomainService;
import io.gravitee.apim.core.api.domain_service.ApiExportDomainService;
import io.gravitee.apim.core.api.domain_service.ApiImportDomainService;
import io.gravitee.apim.core.api.domain_service.ApiMetadataDecoderDomainService;
import io.gravitee.apim.core.api.domain_service.ApiMetadataDomainService;
import io.gravitee.apim.core.api.domain_service.ApiStateDomainService;
import io.gravitee.apim.core.api.domain_service.CategoryDomainService;
import io.gravitee.apim.core.api.domain_service.CreateApiDomainService;
import io.gravitee.apim.core.api.domain_service.OAIDomainService;
import io.gravitee.apim.core.api.domain_service.OpenApiPathMappingsExtractor;
import io.gravitee.apim.core.api.domain_service.UpdateApiDomainService;
import io.gravitee.apim.core.api.domain_service.ValidateApiCRDDomainService;
import io.gravitee.apim.core.api.domain_service.ValidateApiDomainService;
import io.gravitee.apim.core.api.domain_service.VerifyApiPathDomainService;
import io.gravitee.apim.core.api.domain_service.WsdlParserDomainService;
import io.gravitee.apim.core.api.query_service.ApiEventQueryService;
import io.gravitee.apim.core.api.query_service.ApiQueryService;
import io.gravitee.apim.core.api.service_provider.ApiTemplateModelProvider;
import io.gravitee.apim.core.api.use_case.ExportApiCRDUseCase;
import io.gravitee.apim.core.api.use_case.ExportApiUseCase;
import io.gravitee.apim.core.api.use_case.GetApiDefinitionUseCase;
import io.gravitee.apim.core.api.use_case.GetExposedEntrypointsUseCase;
import io.gravitee.apim.core.api.use_case.ImportApiCRDUseCase;
import io.gravitee.apim.core.api.use_case.PatchApiUseCase.ApiV4Deserializer;
import io.gravitee.apim.core.api.use_case.RollbackApiUseCase;
import io.gravitee.apim.core.api.use_case.WsdlToImportApiUseCase;
import io.gravitee.apim.core.api_key.domain_service.ReconcileApiKeysDomainService;
import io.gravitee.apim.core.api_product.domain_service.ApiProductResourceValidationDomainService;
import io.gravitee.apim.core.api_product.domain_service.ApiProductTagsValidationDomainService;
import io.gravitee.apim.core.apim.service_provider.ApimProductInfo;
import io.gravitee.apim.core.application.domain_service.ValidateApplicationCRDDomainService;
import io.gravitee.apim.core.application.domain_service.ValidateApplicationSettingsDomainService;
import io.gravitee.apim.core.application.use_case.ImportApplicationCRDUseCase;
import io.gravitee.apim.core.application_certificate.crud_service.ClientCertificateCrudService;
import io.gravitee.apim.core.application_certificate.domain_service.CertificateSigningRequestValidationDomainService;
import io.gravitee.apim.core.application_certificate.domain_service.ClientCertificateDomainService;
import io.gravitee.apim.core.application_certificate.domain_service.ClientCertificateValidationDomainService;
import io.gravitee.apim.core.application_certificate.domain_service.FederatedMtlsCertificateRulesDomainService;
import io.gravitee.apim.core.application_certificate.domain_service.MtlsSubscriptionSyncDomainService;
import io.gravitee.apim.core.audit.domain_service.AuditDomainService;
import io.gravitee.apim.core.audit.domain_service.SearchAuditDomainService;
import io.gravitee.apim.core.audit.query_service.AuditMetadataQueryService;
import io.gravitee.apim.core.audit.query_service.AuditQueryService;
import io.gravitee.apim.core.cluster.domain_service.ClusterConfigurationSchemaService;
import io.gravitee.apim.core.cluster.use_case.CreateClusterUseCase;
import io.gravitee.apim.core.cluster.use_case.DeleteClusterUseCase;
import io.gravitee.apim.core.cluster.use_case.DeployClusterUseCase;
import io.gravitee.apim.core.cluster.use_case.GetClusterUseCase;
import io.gravitee.apim.core.cluster.use_case.SearchClusterUseCase;
import io.gravitee.apim.core.cluster.use_case.UndeployClusterUseCase;
import io.gravitee.apim.core.cluster.use_case.UpdateClusterGroupsUseCase;
import io.gravitee.apim.core.cluster.use_case.UpdateClusterUseCase;
import io.gravitee.apim.core.cluster.use_case.members.AddClusterMemberUseCase;
import io.gravitee.apim.core.cluster.use_case.members.DeleteClusterMemberUseCase;
import io.gravitee.apim.core.cluster.use_case.members.GetClusterMembersUseCase;
import io.gravitee.apim.core.cluster.use_case.members.GetClusterPermissionsUseCase;
import io.gravitee.apim.core.cluster.use_case.members.TransferClusterOwnershipUseCase;
import io.gravitee.apim.core.cluster.use_case.members.UpdateClusterMemberUseCase;
import io.gravitee.apim.core.cn_reservation.domain_service.CnReservationDomainService;
import io.gravitee.apim.core.cn_reservation.query_service.CnApprovalInFlightQueryService;
import io.gravitee.apim.core.dictionary.domain_service.DictionaryAutomationDomainService;
import io.gravitee.apim.core.dictionary.domain_service.ValidateDictionaryDomainService;
import io.gravitee.apim.core.dictionary.use_case.CreateOrUpdateDictionaryUseCase;
import io.gravitee.apim.core.dictionary.use_case.DeleteDictionaryUseCase;
import io.gravitee.apim.core.dictionary.use_case.ValidateDictionaryUseCase;
import io.gravitee.apim.core.documentation.crud_service.PageCrudService;
import io.gravitee.apim.core.documentation.domain_service.ValidatePageAccessControlsDomainService;
import io.gravitee.apim.core.documentation.domain_service.ValidatePageSourceDomainService;
import io.gravitee.apim.core.environment.service_provider.EnvironmentTemplateModelProvider;
import io.gravitee.apim.core.event.crud_service.EventCrudService;
import io.gravitee.apim.core.group.domain_service.ValidateGroupCRDDomainService;
import io.gravitee.apim.core.group.query_service.GroupQueryService;
import io.gravitee.apim.core.group.use_case.ImportGroupCRDUseCase;
import io.gravitee.apim.core.group.use_case.ValidateGroupCRDUseCase;
import io.gravitee.apim.core.invitation.crud_service.InvitationCrudService;
import io.gravitee.apim.core.invitation.domain_service.AcceptInvitationDomainService;
import io.gravitee.apim.core.invitation.domain_service.ApplicationInvitationNotificationDomainService;
import io.gravitee.apim.core.invitation.query_service.InvitationQueryService;
import io.gravitee.apim.core.json.JsonSchemaChecker;
import io.gravitee.apim.core.json_patch.domain_service.JsonMergePatchService;
import io.gravitee.apim.core.json_patch.domain_service.JsonPatchDomainService;
import io.gravitee.apim.core.json_patch.domain_service.JsonPatchService;
import io.gravitee.apim.core.license.domain_service.GraviteeLicenseDomainService;
import io.gravitee.apim.core.logs_engine.domain_service.LogNamesPostProcessor;
import io.gravitee.apim.core.member.domain_service.MemberDomainService;
import io.gravitee.apim.core.member.domain_service.ValidateCRDMembersDomainService;
import io.gravitee.apim.core.member.query_service.MemberQueryService;
import io.gravitee.apim.core.membership.domain_service.ApplicationPrimaryOwnerDomainService;
import io.gravitee.apim.core.membership.domain_service.MembershipDomainService;
import io.gravitee.apim.core.membership.domain_service.PublishPlanDomainService;
import io.gravitee.apim.core.membership.domain_service.SearchApplicationMembersDomainService;
import io.gravitee.apim.core.newtai.service_provider.NewtAIProvider;
import io.gravitee.apim.core.notification.crud_service.NotificationConfigCrudService;
import io.gravitee.apim.core.parameters.domain_service.ParameterGuards;
import io.gravitee.apim.core.parameters.query_service.ParametersQueryService;
import io.gravitee.apim.core.permission.domain_service.PermissionDomainService;
import io.gravitee.apim.core.plan.crud_service.PlanCrudService;
import io.gravitee.apim.core.plan.domain_service.CreatePlanDomainService;
import io.gravitee.apim.core.plan.domain_service.PlanSynchronizationService;
import io.gravitee.apim.core.plan.domain_service.UpdatePlanDomainService;
import io.gravitee.apim.core.plan.domain_service.ValidatePlanDomainService;
import io.gravitee.apim.core.plan.query_service.PlanSearchQueryService;
import io.gravitee.apim.core.plan.use_case.PatchPlanUseCase.PlanFlowsConverter;
import io.gravitee.apim.core.plugin.crud_service.PolicyPluginCrudService;
import io.gravitee.apim.core.plugin.domain_service.EndpointConnectorPluginDomainService;
import io.gravitee.apim.core.policy.domain_service.PolicyValidationDomainService;
import io.gravitee.apim.core.portal.use_case.CreateOrUpdatePortalUseCase;
import io.gravitee.apim.core.portal.use_case.DeletePortalUseCase;
import io.gravitee.apim.core.portal.use_case.GetPortalUseCase;
import io.gravitee.apim.core.portal_listing.use_case.CreateOrUpdatePortalListingUseCase;
import io.gravitee.apim.core.portal_listing.use_case.DeletePortalListingUseCase;
import io.gravitee.apim.core.portal_listing.use_case.GetPortalListingUseCase;
import io.gravitee.apim.core.portal_listing.use_case.ValidatePortalListingUseCase;
import io.gravitee.apim.core.portal_page.domain_service.OpenApiContentTransformer;
import io.gravitee.apim.core.portal_page.domain_service.PortalNavigationItemDomainService;
import io.gravitee.apim.core.portal_page.domain_service.PortalNavigationItemSourceDomainService;
import io.gravitee.apim.core.portal_page.domain_service.PortalNavigationItemValidatorService;
import io.gravitee.apim.core.portal_page.domain_service.PortalNavigationSourcedItemsDomainService;
import io.gravitee.apim.core.portal_page.query_service.PortalNavigationItemsQueryService;
import io.gravitee.apim.core.portal_page.query_service.PortalPageContentQueryService;
import io.gravitee.apim.core.portal_page.service_provider.PortalNavigationTemplatingService;
import io.gravitee.apim.core.portal_page.use_case.CreateDefaultPortalNavigationItemsUseCase;
import io.gravitee.apim.core.portal_page.use_case.CreateOrUpdateApiDocumentationUseCase;
import io.gravitee.apim.core.portal_page.use_case.CreateOrUpdateApiLinkUseCase;
import io.gravitee.apim.core.portal_page.use_case.CreateOrUpdatePortalDocumentationUseCase;
import io.gravitee.apim.core.portal_page.use_case.CreateOrUpdatePortalLinkUseCase;
import io.gravitee.apim.core.portal_page.use_case.CreatePortalNavigationItemUseCase;
import io.gravitee.apim.core.portal_page.use_case.DeleteApiDocumentationUseCase;
import io.gravitee.apim.core.portal_page.use_case.DeleteApiLinkUseCase;
import io.gravitee.apim.core.portal_page.use_case.DeletePortalDocumentationUseCase;
import io.gravitee.apim.core.portal_page.use_case.DeletePortalLinkUseCase;
import io.gravitee.apim.core.portal_page.use_case.GetApiDocumentationUseCase;
import io.gravitee.apim.core.portal_page.use_case.GetApiLinkUseCase;
import io.gravitee.apim.core.portal_page.use_case.GetPortalDocumentationUseCase;
import io.gravitee.apim.core.portal_page.use_case.GetPortalLinkUseCase;
import io.gravitee.apim.core.portal_page.use_case.GetPortalPageContentUseCase;
import io.gravitee.apim.core.portal_page.use_case.ListPortalNavigationItemsUseCase;
import io.gravitee.apim.core.portal_page.use_case.UpdatePortalNavigationItemUseCase;
import io.gravitee.apim.core.portal_page.use_case.ValidateApiDocumentationUseCase;
import io.gravitee.apim.core.portal_page.use_case.ValidateApiLinkUseCase;
import io.gravitee.apim.core.portal_page.use_case.ValidatePortalDocumentationUseCase;
import io.gravitee.apim.core.portal_page.use_case.ValidatePortalLinkUseCase;
import io.gravitee.apim.core.promotion.service_provider.CockpitPromotionServiceProvider;
import io.gravitee.apim.core.promotion.use_case.CreatePromotionUseCase;
import io.gravitee.apim.core.promotion.use_case.ProcessPromotionUseCase;
import io.gravitee.apim.core.sanitizer.HtmlSanitizer;
import io.gravitee.apim.core.shared_policy_group.crud_service.SharedPolicyGroupCrudService;
import io.gravitee.apim.core.shared_policy_group.crud_service.SharedPolicyGroupHistoryCrudService;
import io.gravitee.apim.core.shared_policy_group.domain_service.ValidateSharedPolicyGroupCRDDomainService;
import io.gravitee.apim.core.shared_policy_group.use_case.CreateSharedPolicyGroupUseCase;
import io.gravitee.apim.core.shared_policy_group.use_case.DeleteSharedPolicyGroupUseCase;
import io.gravitee.apim.core.shared_policy_group.use_case.DeploySharedPolicyGroupUseCase;
import io.gravitee.apim.core.shared_policy_group.use_case.GetSharedPolicyGroupPolicyPluginsUseCase;
import io.gravitee.apim.core.shared_policy_group.use_case.GetSharedPolicyGroupUseCase;
import io.gravitee.apim.core.shared_policy_group.use_case.ImportSharedPolicyGroupCRDCRDUseCase;
import io.gravitee.apim.core.shared_policy_group.use_case.InitializeSharedPolicyGroupUseCase;
import io.gravitee.apim.core.shared_policy_group.use_case.SearchSharedPolicyGroupHistoryUseCase;
import io.gravitee.apim.core.shared_policy_group.use_case.SearchSharedPolicyGroupUseCase;
import io.gravitee.apim.core.shared_policy_group.use_case.UndeploySharedPolicyGroupUseCase;
import io.gravitee.apim.core.shared_policy_group.use_case.UpdateSharedPolicyGroupUseCase;
import io.gravitee.apim.core.specgen.use_case.SpecGenRequestUseCase;
import io.gravitee.apim.core.subscription.crud_service.SubscriptionCrudService;
import io.gravitee.apim.core.subscription.domain_service.AcceptSubscriptionDomainService;
import io.gravitee.apim.core.subscription.domain_service.CloseSubscriptionDomainService;
import io.gravitee.apim.core.subscription.domain_service.SubscriptionCRDDomainService;
import io.gravitee.apim.core.subscription.domain_service.ValidateSubscriptionCRDDomainService;
import io.gravitee.apim.core.subscription.query_service.SubscriptionSearchQueryService;
import io.gravitee.apim.core.subscription.query_service.SubscriptionTargetSearchQueryService;
import io.gravitee.apim.core.subscription.use_case.AcceptSubscriptionUseCase;
import io.gravitee.apim.core.subscription.use_case.CloseSubscriptionUseCase;
import io.gravitee.apim.core.subscription.use_case.CreateSubscriptionUseCase;
import io.gravitee.apim.core.subscription.use_case.DeleteSubscriptionSpecUseCase;
import io.gravitee.apim.core.subscription.use_case.GetSubscriptionsUseCase;
import io.gravitee.apim.core.subscription.use_case.ImportSubscriptionCRDUseCase;
import io.gravitee.apim.core.subscription.use_case.RejectSubscriptionUseCase;
import io.gravitee.apim.core.subscription.use_case.UpdateSubscriptionUseCase;
import io.gravitee.apim.core.subscription_form.domain_service.SubscriptionFormSchemaGenerator;
import io.gravitee.apim.core.theme.use_case.CreateOrUpdatePortalThemeUseCase;
import io.gravitee.apim.core.theme.use_case.DeletePortalThemeUseCase;
import io.gravitee.apim.core.theme.use_case.GetPortalThemeUseCase;
import io.gravitee.apim.core.theme.use_case.ValidatePortalThemeUseCase;
import io.gravitee.apim.core.user.domain_service.CreateUserDomainService;
import io.gravitee.apim.core.user.domain_service.UserContextLoader;
import io.gravitee.apim.core.user.service_provider.UserPasswordService;
import io.gravitee.apim.core.user.service_provider.UserPortalNotificationService;
import io.gravitee.apim.core.user.service_provider.UserRegistrationEnabledService;
import io.gravitee.apim.infra.adapter.SubscriptionAdapter;
import io.gravitee.apim.infra.adapter.SubscriptionAdapterImpl;
import io.gravitee.apim.infra.domain_service.analytics_engine.definition.AnalyticsDefinitionYAMLQueryService;
import io.gravitee.apim.infra.domain_service.analytics_engine.processors.UnitEnrichmentPostProcessorImpl;
import io.gravitee.apim.infra.domain_service.application.ValidateApplicationSettingsDomainServiceImpl;
import io.gravitee.apim.infra.domain_service.application_certificates.CertificateSigningRequestValidationDomainServiceImpl;
import io.gravitee.apim.infra.domain_service.application_certificates.ClientCertificateValidationDomainServiceImpl;
import io.gravitee.apim.infra.domain_service.documentation.ValidatePageSourceDomainServiceImpl;
import io.gravitee.apim.infra.domain_service.group.ValidateGroupCRDDomainServiceImpl;
import io.gravitee.apim.infra.domain_service.json_patch.JsonMergePatchServiceImpl;
import io.gravitee.apim.infra.domain_service.json_patch.JsonPatchServiceImpl;
import io.gravitee.apim.infra.domain_service.logs_engine.LogNamesPostProcessorImpl;
import io.gravitee.apim.infra.domain_service.permission.PermissionDomainServiceLegacyWrapper;
import io.gravitee.apim.infra.domain_service.subscription.SubscriptionCRDDomainServiceImpl;
import io.gravitee.apim.infra.json.jackson.JacksonSpringConfiguration;
import io.gravitee.apim.infra.sanitizer.HtmlSanitizerImpl;
import io.gravitee.apim.infra.spring.UsecaseSpringConfiguration;
import io.gravitee.apim.plugin.gamma.api.automation.GammaAutomationPort;
import io.gravitee.common.util.DataEncryptor;
import io.gravitee.node.api.license.LicenseManager;
import io.gravitee.repository.management.api.ApiRepository;
import io.gravitee.repository.management.api.ApplicationRepository;
import io.gravitee.rest.api.management.v2.rest.adapter.PatchApiV4Deserializer;
import io.gravitee.rest.api.management.v2.rest.adapter.PatchPlanFlowsDeserializer;
import io.gravitee.rest.api.service.ApiDuplicatorService;
import io.gravitee.rest.api.service.ApiKeyService;
import io.gravitee.rest.api.service.ApiMetadataService;
import io.gravitee.rest.api.service.ApiService;
import io.gravitee.rest.api.service.ApplicationService;
import io.gravitee.rest.api.service.ConfigService;
import io.gravitee.rest.api.service.EnvironmentService;
import io.gravitee.rest.api.service.GroupService;
import io.gravitee.rest.api.service.MediaService;
import io.gravitee.rest.api.service.MembershipService;
import io.gravitee.rest.api.service.OrganizationService;
import io.gravitee.rest.api.service.PageService;
import io.gravitee.rest.api.service.ParameterService;
import io.gravitee.rest.api.service.PermissionService;
import io.gravitee.rest.api.service.RoleService;
import io.gravitee.rest.api.service.SubscriptionService;
import io.gravitee.rest.api.service.UserService;
import io.gravitee.rest.api.service.WorkflowService;
import io.gravitee.rest.api.service.configuration.application.ApplicationTypeService;
import io.gravitee.rest.api.service.configuration.dictionary.DictionaryService;
import io.gravitee.rest.api.service.impl.configuration.application.ApplicationTypeServiceImpl;
import io.gravitee.rest.api.service.v4.ApiDuplicateService;
import io.gravitee.rest.api.service.v4.ApiLicenseService;
import io.gravitee.rest.api.service.v4.ApiWorkflowStateService;
import io.gravitee.rest.api.service.v4.EndpointConnectorPluginService;
import io.gravitee.rest.api.service.v4.EntrypointConnectorPluginService;
import io.gravitee.rest.api.service.v4.PlanSearchService;
import io.gravitee.rest.api.service.v4.PlanService;
import io.gravitee.rest.api.service.v4.PolicyPluginService;
import io.vertx.rxjava3.core.Vertx;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.mock.env.MockEnvironment;

/**
 * @author Antoine CORDIER (antoine.cordier at graviteesource.com)
 * @author GraviteeSource Team
 */
@Configuration
@Import({ UsecaseSpringConfiguration.class, JacksonSpringConfiguration.class, InMemoryConfiguration.class, FakeConfiguration.class })
public class ResourceContextConfiguration {

    @Bean
    public ApiV4Deserializer apiV4Deserializer(ObjectMapper objectMapper) {
        return new PatchApiV4Deserializer(objectMapper);
    }

    @Bean
    public PlanFlowsConverter planFlowsDeserializer(ObjectMapper objectMapper) {
        return new PatchPlanFlowsDeserializer(objectMapper);
    }

    @Bean
    public ApiRepository apiRepository() {
        return mock(ApiRepository.class);
    }

    @Bean
    public ApplicationRepository applicationRepository() {
        return mock(ApplicationRepository.class);
    }

    @Bean
    public ApiService apiService() {
        return mock(ApiService.class);
    }

    @Bean
    public io.gravitee.rest.api.service.v4.ApiService apiServiceV4() {
        return mock(io.gravitee.rest.api.service.v4.ApiService.class);
    }

    @Bean
    public io.gravitee.rest.api.service.v4.ApiSearchService apiSearchServiceV4() {
        return mock(io.gravitee.rest.api.service.v4.ApiSearchService.class);
    }

    @Bean
    public io.gravitee.rest.api.service.v4.ApiStateService apiStateServiceV4() {
        return mock(io.gravitee.rest.api.service.v4.ApiStateService.class);
    }

    @Bean
    public io.gravitee.rest.api.service.v4.ApiImagesService apiImageService() {
        return mock(io.gravitee.rest.api.service.v4.ApiImagesService.class);
    }

    @Bean
    public ExportApiUseCase exportApiUseCase() {
        return mock(ExportApiUseCase.class);
    }

    @Bean
    public io.gravitee.rest.api.service.v4.ApiAuthorizationService apiAuthorizationServiceV4() {
        return mock(io.gravitee.rest.api.service.v4.ApiAuthorizationService.class);
    }

    @Bean
    public MembershipService membershipService() {
        return mock(MembershipService.class);
    }

    @Bean
    public RoleService roleService() {
        return mock(RoleService.class);
    }

    @Bean
    public GroupService groupService() {
        return mock(GroupService.class);
    }

    @Bean
    public PermissionService permissionService() {
        return mock(PermissionService.class);
    }

    @Bean
    public ParameterService parameterService() {
        return mock(ParameterService.class);
    }

    @Bean
    public PlanService planServiceV4() {
        return mock(PlanService.class);
    }

    @Bean
    public io.gravitee.rest.api.service.PlanService planService() {
        return mock(io.gravitee.rest.api.service.PlanService.class);
    }

    @Bean
    public PlanSearchService planSearchService() {
        return mock(PlanSearchService.class);
    }

    /**
     * Required by API Product plans core use cases (created by UsecaseSpringConfiguration).
     * Automation resource tests don't need real implementation, so a mock is enough.
     */
    @Bean
    public PlanSearchQueryService planSearchQueryService() {
        return mock(PlanSearchQueryService.class);
    }

    /**
     * Required by PlanOperationsUseCase.
     */
    @Bean
    public PublishPlanDomainService planOperationsDomainService() {
        return mock(PublishPlanDomainService.class);
    }

    /**
     * Required by SearchApplicationMembersUseCase.
     */
    @Bean
    public SearchApplicationMembersDomainService searchApplicationMembersDomainService() {
        return mock(SearchApplicationMembersDomainService.class);
    }

    /**
     * Required by SearchApplicationInvitationsUseCase.
     */
    @Bean
    public InvitationQueryService invitationQueryService() {
        return mock(InvitationQueryService.class);
    }

    @Bean
    public InvitationCrudService invitationCrudService() {
        return mock(InvitationCrudService.class);
    }

    @Bean
    public ApplicationInvitationNotificationDomainService applicationInvitationNotificationDomainService() {
        return mock(ApplicationInvitationNotificationDomainService.class);
    }

    @Bean
    public io.gravitee.apim.core.user.service_provider.TokenService registrationTokenService() {
        return mock(io.gravitee.apim.core.user.service_provider.TokenService.class);
    }

    @Bean
    public CreateUserDomainService createUserDomainService() {
        return mock(CreateUserDomainService.class);
    }

    @Bean
    public AcceptInvitationDomainService acceptInvitationDomainService() {
        return mock(AcceptInvitationDomainService.class);
    }

    @Bean
    public UserRegistrationEnabledService userRegistrationEnabledService() {
        return mock(UserRegistrationEnabledService.class);
    }

    @Bean
    public UserPasswordService userPasswordService() {
        return mock(UserPasswordService.class);
    }

    @Bean
    public UserPortalNotificationService userPortalNotificationService() {
        return mock(UserPortalNotificationService.class);
    }

    @Bean
    public EntrypointConnectorPluginService entrypointConnectorPluginService() {
        return mock(EntrypointConnectorPluginService.class);
    }

    @Bean
    public CategoryDomainService categoryDomainService() {
        return mock(CategoryDomainService.class);
    }

    @Bean
    public EndpointConnectorPluginService endpointConnectorPluginService() {
        return mock(EndpointConnectorPluginService.class);
    }

    @Bean
    public PolicyPluginService policyPluginService() {
        return mock(PolicyPluginService.class);
    }

    @Bean
    public EnvironmentService environmentService() {
        return mock(EnvironmentService.class);
    }

    @Bean
    public OrganizationService organizationService() {
        return mock(OrganizationService.class);
    }

    @Bean
    public ApiMetadataService apiMetadataService() {
        return mock(ApiMetadataService.class);
    }

    @Bean
    public PageService pageService() {
        return mock(PageService.class);
    }

    @Bean
    public MediaService mediaService() {
        return mock(MediaService.class);
    }

    @Bean
    public WorkflowService workflowService() {
        return mock(WorkflowService.class);
    }

    @Bean
    public SubscriptionService subscriptionService() {
        return mock(SubscriptionService.class);
    }

    @Bean
    public SubscriptionSearchQueryService subscriptionSearchQueryService() {
        return new SubscriptionSearchQueryServiceInMemory();
    }

    @Bean
    public SubscriptionTargetSearchQueryService subscriptionTargetSearchQueryService() {
        return mock(SubscriptionTargetSearchQueryService.class);
    }

    @Bean
    public ApplicationService applicationService() {
        return mock(ApplicationService.class);
    }

    @Bean
    public ApiKeyService apiKeyService() {
        return mock(ApiKeyService.class);
    }

    @Bean
    public UserService userService() {
        return mock(UserService.class);
    }

    @Bean
    public ApiLicenseService apiLicenseService() {
        return mock(ApiLicenseService.class);
    }

    @Bean
    public ApiWorkflowStateService apiWorkflowStateService() {
        return mock(ApiWorkflowStateService.class);
    }

    @Bean
    public ApiDuplicatorService apiDuplicatorService() {
        return mock(ApiDuplicatorService.class);
    }

    @Bean
    public ApiDuplicateService apiDuplicateService() {
        return mock(ApiDuplicateService.class);
    }

    @Bean
    public VerifyApiPathDomainService verifyApiPathDomainService() {
        return mock(VerifyApiPathDomainService.class);
    }

    @Bean
    public ValidatePlanDomainService validatePlanDomainService() {
        return mock(ValidatePlanDomainService.class);
    }

    @Bean
    public LicenseManager licenseManager() {
        return mock(LicenseManager.class);
    }

    @Bean
    public GraviteeLicenseDomainService graviteeLicenseDomainService(LicenseManager licenseManager) {
        return new GraviteeLicenseDomainService(licenseManager);
    }

    @Bean
    public CreateApiDomainService createApiDomainService() {
        return mock(CreateApiDomainService.class);
    }

    @Bean
    public NotificationConfigCrudService notificationConfigCrudService() {
        return mock(NotificationConfigCrudService.class);
    }

    @Bean
    public CreatePlanDomainService createPlanDomainService() {
        return mock(CreatePlanDomainService.class);
    }

    @Bean
    public ApiMetadataDomainService apiMetadataDomainService() {
        return mock(ApiMetadataDomainService.class);
    }

    @Bean
    public PolicyValidationDomainService policyDomainService() {
        return mock(PolicyValidationDomainService.class);
    }

    @Bean
    public PolicyValidationDomainService policyValidationDomainService() {
        return mock(PolicyValidationDomainService.class);
    }

    @Bean
    public ApiProductTagsValidationDomainService apiProductTagsValidationDomainService() {
        return mock(ApiProductTagsValidationDomainService.class);
    }

    @Bean
    public ApiProductResourceValidationDomainService apiProductResourceValidationDomainService() {
        return mock(ApiProductResourceValidationDomainService.class);
    }

    @Bean
    public PlanSynchronizationService planSynchronizationService() {
        return mock(PlanSynchronizationService.class);
    }

    @Bean
    public UpdateApiDomainService updateApiDomainService() {
        return mock(UpdateApiDomainService.class);
    }

    @Bean
    public JsonMergePatchService jsonMergePatchService() {
        return new JsonMergePatchServiceImpl();
    }

    @Bean
    public JsonPatchService jsonPatchService() {
        return new JsonPatchServiceImpl();
    }

    @Bean
    public JsonPatchDomainService jsonPatchDomainService(JsonMergePatchService jsonMergePatchService, JsonPatchService jsonPatchService) {
        return new JsonPatchDomainService(jsonMergePatchService, jsonPatchService);
    }

    @Bean
    public SearchAuditDomainService searchAuditDomainService(
        AuditQueryService auditQueryService,
        AuditMetadataQueryService auditMetadataQueryService
    ) {
        return new SearchAuditDomainService(auditQueryService, auditMetadataQueryService);
    }

    @Bean
    public ApiStateDomainService apiStateDomainService() {
        return mock(ApiStateDomainService.class);
    }

    @Bean
    public ApiEventQueryService apiEventQueryService() {
        return mock(ApiEventQueryService.class);
    }

    @Bean
    public ValidateApiCRDDomainService validateApiCRDDomainService() {
        return mock(ValidateApiCRDDomainService.class);
    }

    @Bean
    public ImportApplicationCRDUseCase importApplicationCRDUseCase() {
        return mock(ImportApplicationCRDUseCase.class);
    }

    @Bean
    public ValidateApplicationCRDDomainService validateApplicationCRDDomainService() {
        return mock(ValidateApplicationCRDDomainService.class);
    }

    @Bean
    public ImportApiCRDUseCase importApiCRDUseCase() {
        return mock(ImportApiCRDUseCase.class);
    }

    @Bean
    public ApiQueryService apiQueryService() {
        return mock(ApiQueryService.class);
    }

    @Bean
    public ApiCRDTargetDomainService apiCRDTargetDomainService(ApiQueryService apiQueryService, ApiCrudServiceInMemory apiCrudService) {
        return new ApiCRDTargetDomainService(apiQueryService, apiCrudService);
    }

    @Bean
    public ExportApiCRDUseCase exportApiCRDUseCase() {
        return mock(ExportApiCRDUseCase.class);
    }

    @Bean
    public ApiMetadataDecoderDomainService apiMetadataDecoderDomainService() {
        return mock(ApiMetadataDecoderDomainService.class);
    }

    @Bean
    public ValidateApiDomainService validateApiDomainService() {
        return mock(ValidateApiDomainService.class);
    }

    @Bean
    @Primary
    public AcceptSubscriptionUseCase spiedAcceptSubscriptionUseCase(AcceptSubscriptionUseCase usecase) {
        return spy(usecase);
    }

    @Bean
    @Primary
    public RejectSubscriptionUseCase spiedRejectSubscriptionUseCase(RejectSubscriptionUseCase usecase) {
        return spy(usecase);
    }

    @Bean
    public ApiImportDomainService apiImportDomainService() {
        return mock(ApiImportDomainService.class);
    }

    @Bean
    public RollbackApiUseCase rollbackApiUseCase() {
        return mock(RollbackApiUseCase.class);
    }

    @Bean
    public GetApiDefinitionUseCase getApiDefinitionUseCase() {
        return mock(GetApiDefinitionUseCase.class);
    }

    @Bean
    public ApiCRDExportDomainServiceInMemory apiCRDExportDomainService() {
        return new ApiCRDExportDomainServiceInMemory();
    }

    @Bean
    public OAIDomainService oaiDomainService() {
        return mock(OAIDomainService.class);
    }

    @Bean
    public OpenApiPathMappingsExtractor openApiPathMappingsExtractor() {
        return mock(OpenApiPathMappingsExtractor.class);
    }

    @Bean
    public WsdlParserDomainService wsdlParserDomainService() {
        return mock(WsdlParserDomainService.class);
    }

    @Bean
    @Primary
    public WsdlToImportApiUseCase wsdlToImportApiUseCase() {
        return mock(WsdlToImportApiUseCase.class);
    }

    @Bean
    public EndpointConnectorPluginDomainService endpointConnectorPluginDomainService() {
        return mock(EndpointConnectorPluginDomainService.class);
    }

    @Bean
    public PageSourceDomainServiceInMemory pageSourceDomainService() {
        return new PageSourceDomainServiceInMemory();
    }

    @Bean
    public GroupQueryServiceInMemory groupQueryService() {
        return new GroupQueryServiceInMemory();
    }

    @Bean
    public ParametersQueryService parametersQueryService() {
        return new ParametersQueryServiceInMemory();
    }

    @Bean
    public PageCrudService pageCrudService() {
        return new PageCrudServiceInMemory();
    }

    @Bean
    public CRDMembersDomainServiceInMemory crdMembersDomainService() {
        return new CRDMembersDomainServiceInMemory();
    }

    @Bean
    public ValidateApplicationSettingsDomainService validateApplicationSettingsDomainService(
        ApplicationRepository applicationRepository,
        ApplicationTypeService applicationTypeService,
        ParameterService parameterService,
        ClientCertificateValidationDomainService clientCertificateValidationDomainService,
        ClientCertificateCrudService clientCertificateCrudService,
        ApplicationService applicationService
    ) {
        return new ValidateApplicationSettingsDomainServiceImpl(
            applicationRepository,
            applicationTypeService,
            parameterService,
            clientCertificateValidationDomainService,
            clientCertificateCrudService,
            applicationService
        );
    }

    @Bean
    public ConfigService configService() {
        return mock(ConfigService.class);
    }

    @Bean
    public ApplicationTypeService applicationTypeService() {
        return new ApplicationTypeServiceImpl();
    }

    @Bean
    public CreateSharedPolicyGroupUseCase createSharedPolicyGroupUseCase() {
        return mock(CreateSharedPolicyGroupUseCase.class);
    }

    @Bean
    public ImportSharedPolicyGroupCRDCRDUseCase importSharedPolicyGroupCRDCRDUseCase(
        CreateSharedPolicyGroupUseCase createSharedPolicyGroupUseCase,
        UpdateSharedPolicyGroupUseCase updateSharedPolicyGroupUseCase,
        DeploySharedPolicyGroupUseCase deploySharedPolicyGroupUseCase,
        ValidateSharedPolicyGroupCRDDomainService validateSharedPolicyGroupCRDDomainService,
        SharedPolicyGroupCrudService sharedPolicyGroupCrudService
    ) {
        return new ImportSharedPolicyGroupCRDCRDUseCase(
            createSharedPolicyGroupUseCase,
            updateSharedPolicyGroupUseCase,
            deploySharedPolicyGroupUseCase,
            validateSharedPolicyGroupCRDDomainService,
            sharedPolicyGroupCrudService
        );
    }

    @Bean
    public GetSharedPolicyGroupUseCase getSharedPolicyGroupUseCase() {
        return mock(GetSharedPolicyGroupUseCase.class);
    }

    @Bean
    public UpdateSharedPolicyGroupUseCase updateSharedPolicyGroupUseCase() {
        return mock(UpdateSharedPolicyGroupUseCase.class);
    }

    @Bean
    public SearchSharedPolicyGroupUseCase searchSharedPolicyGroupUseCase() {
        return mock(SearchSharedPolicyGroupUseCase.class);
    }

    @Bean
    public SharedPolicyGroupHistoryCrudServiceInMemory sharedPolicyGroupHistoryCrudService() {
        return new SharedPolicyGroupHistoryCrudServiceInMemory();
    }

    @Bean
    public EventLatestCrudInMemory eventLatestCrudService() {
        return new EventLatestCrudInMemory();
    }

    @Bean
    public DeleteSharedPolicyGroupUseCase deleteSharedPolicyGroupUseCase(
        SharedPolicyGroupCrudService sharedPolicyGroupCrudService,
        SharedPolicyGroupHistoryCrudService sharedPolicyGroupHistoryCrudService,
        AuditDomainService auditService,
        EventCrudService eventCrudService,
        EventLatestCrudInMemory eventLatestCrudService
    ) {
        return new DeleteSharedPolicyGroupUseCase(
            sharedPolicyGroupCrudService,
            sharedPolicyGroupHistoryCrudService,
            auditService,
            eventCrudService,
            eventLatestCrudService
        );
    }

    @Bean
    public GetSharedPolicyGroupPolicyPluginsUseCase getSharedPolicyGroupPolicyPluginsUseCase() {
        return mock(GetSharedPolicyGroupPolicyPluginsUseCase.class);
    }

    @Bean
    public DeploySharedPolicyGroupUseCase deploySharedPolicyGroupUseCase() {
        return mock(DeploySharedPolicyGroupUseCase.class);
    }

    @Bean
    public UndeploySharedPolicyGroupUseCase undeploySharedPolicyGroupUseCase() {
        return mock(UndeploySharedPolicyGroupUseCase.class);
    }

    @Bean
    public SearchSharedPolicyGroupHistoryUseCase searchSharedPolicyGroupHistoryUseCase() {
        return mock(SearchSharedPolicyGroupHistoryUseCase.class);
    }

    @Bean
    public ApplicationCrudServiceInMemory applicationCrudService() {
        return new ApplicationCrudServiceInMemory();
    }

    @Bean
    public PolicyPluginCrudService policyPluginCrudService() {
        return mock(PolicyPluginCrudService.class);
    }

    @Bean
    public InitializeSharedPolicyGroupUseCase initializeSharedPolicyGroupUseCase() {
        return mock(InitializeSharedPolicyGroupUseCase.class);
    }

    @Bean
    public ValidatePageSourceDomainService validatePageSourceDomainService() {
        return new ValidatePageSourceDomainServiceImpl(new ObjectMapper(), Vertx.vertx());
    }

    @Bean
    public ValidatePageAccessControlsDomainService validatePageAccessControlsDomainService(GroupQueryService groupQueryService) {
        return new ValidatePageAccessControlsDomainService(groupQueryService);
    }

    @Bean
    public PermissionDomainService permissionDomainService(MembershipService membershipService, PermissionService permissionService) {
        return new PermissionDomainServiceLegacyWrapper(membershipService, permissionService);
    }

    @Bean
    public SpecGenRequestUseCase specGenRequestUseCase() {
        return mock(SpecGenRequestUseCase.class);
    }

    @Bean
    public ReconcileApiKeysDomainService reconcileApiKeysDomainService() {
        return mock(ReconcileApiKeysDomainService.class);
    }

    @Bean
    public SubscriptionCRDDomainService subscriptionSpecDomainService(
        SubscriptionService subscriptionService,
        SubscriptionAdapter subscriptionAdapter,
        AcceptSubscriptionDomainService acceptSubscriptionDomainService,
        CloseSubscriptionDomainService closeSubscriptionDomainService,
        ReconcileApiKeysDomainService reconcileApiKeysDomainService,
        SubscriptionCrudService subscriptionCrudService,
        ApiCrudService apiCrudService,
        PlanCrudService planCrudService,
        ApplicationPrimaryOwnerDomainService applicationPrimaryOwnerDomainService
    ) {
        return new SubscriptionCRDDomainServiceImpl(
            subscriptionService,
            subscriptionAdapter,
            acceptSubscriptionDomainService,
            closeSubscriptionDomainService,
            reconcileApiKeysDomainService,
            subscriptionCrudService,
            apiCrudService,
            planCrudService,
            applicationPrimaryOwnerDomainService
        );
    }

    @Bean
    public ValidateSubscriptionCRDDomainService validateSubscriptionCRDDomainService() {
        return mock(ValidateSubscriptionCRDDomainService.class);
    }

    @Bean
    @Primary
    public ImportSubscriptionCRDUseCase importSubscriptionSpecUseCase() {
        return mock(ImportSubscriptionCRDUseCase.class);
    }

    @Bean
    public DeleteSubscriptionSpecUseCase deleteSubscriptionSpecUseCase(SubscriptionCRDDomainService subscriptionSpecDomainService) {
        return new DeleteSubscriptionSpecUseCase(subscriptionSpecDomainService);
    }

    @Bean
    public SubscriptionAdapter subscriptionAdapter() {
        return new SubscriptionAdapterImpl();
    }

    @Bean
    public ApiExportDomainService apiExportDomainService() {
        return mock(ApiExportDomainService.class);
    }

    @Bean
    public DataEncryptor dataEncryptor() {
        return mock(DataEncryptor.class);
    }

    @Bean
    public ApplicationPrimaryOwnerDomainService applicationPrimaryOwnerDomainService() {
        return mock(ApplicationPrimaryOwnerDomainService.class);
    }

    @Bean
    public UpdatePlanDomainService updatePlanDomainService() {
        return mock(UpdatePlanDomainService.class);
    }

    @Bean
    public GroupCrudServiceInMemory groupCrudService() {
        return new GroupCrudServiceInMemory();
    }

    @Bean
    public MembershipDomainService membershipDomainService() {
        return mock(MembershipDomainService.class);
    }

    @Bean
    public MemberDomainService memberDomainService() {
        return mock(MemberDomainService.class);
    }

    @Bean
    public MemberQueryService memberQueryService() {
        return mock(MemberQueryService.class);
    }

    @Bean
    public ValidateGroupCRDDomainService validateGroupCRDDomainService(
        ValidateCRDMembersDomainService validateCRDMembersDomainService,
        RoleService roleService
    ) {
        return new ValidateGroupCRDDomainServiceImpl(validateCRDMembersDomainService, roleService);
    }

    @Bean
    public ImportGroupCRDUseCase importGroupCRDUseCase() {
        return mock(ImportGroupCRDUseCase.class);
    }

    @Bean
    @Primary
    public ValidateGroupCRDUseCase validateGroupCRDUseCase() {
        return mock(ValidateGroupCRDUseCase.class);
    }

    @Bean
    public SharedPolicyGroupCrudService sharedPolicyGroupCrudService() {
        return new SharedPolicyGroupCrudServiceInMemory();
    }

    @Bean
    public io.gravitee.rest.api.service.sanitizer.HtmlSanitizer legacyHtmlSanitizer() {
        return new io.gravitee.rest.api.service.sanitizer.HtmlSanitizer(new MockEnvironment());
    }

    @Bean
    public HtmlSanitizer htmlSanitizer(io.gravitee.rest.api.service.sanitizer.HtmlSanitizer delegate) {
        return new HtmlSanitizerImpl(delegate);
    }

    @Bean
    public OpenApiContentTransformer openApiContentTransformer() {
        return mock(OpenApiContentTransformer.class);
    }

    @Bean
    public GetExposedEntrypointsUseCase getExposedEntrypointsUseCase(
        ApiCrudServiceInMemory apiCrudServiceInMemory,
        ApiExposedEntrypointDomainServiceInMemory apiExposedEntrypointDomainServiceInMemory
    ) {
        return new GetExposedEntrypointsUseCase(apiCrudServiceInMemory, apiExposedEntrypointDomainServiceInMemory);
    }

    @Bean
    public CreateClusterUseCase createClusterUseCase() {
        return mock(CreateClusterUseCase.class);
    }

    @Bean
    public GetClusterUseCase getClusterUseCase() {
        return mock(GetClusterUseCase.class);
    }

    @Bean
    public UpdateClusterUseCase updateClusterUseCase() {
        return mock(UpdateClusterUseCase.class);
    }

    @Bean
    public DeleteClusterUseCase deleteClusterUseCase() {
        return mock(DeleteClusterUseCase.class);
    }

    @Bean
    public DeployClusterUseCase deployClusterUseCase() {
        return mock(DeployClusterUseCase.class);
    }

    @Bean
    public UndeployClusterUseCase undeployClusterUseCase() {
        return mock(UndeployClusterUseCase.class);
    }

    @Bean
    public SearchClusterUseCase searchClusterUseCase() {
        return mock(SearchClusterUseCase.class);
    }

    @Bean
    public TransferClusterOwnershipUseCase transferClusterOwnershipUseCase() {
        return mock(TransferClusterOwnershipUseCase.class);
    }

    @Bean
    public NewtAIProvider newtAIProvider() {
        return mock(NewtAIProvider.class);
    }

    @Bean
    public ApimProductInfo apimProductInfo() {
        return mock(ApimProductInfo.class);
    }

    @Bean
    public GetClusterMembersUseCase getClusterMembersUseCase() {
        return mock(GetClusterMembersUseCase.class);
    }

    @Bean
    public GetClusterPermissionsUseCase getClusterPermissionsUseCase() {
        return mock(GetClusterPermissionsUseCase.class);
    }

    @Bean
    public AddClusterMemberUseCase addClusterMemberUseCase() {
        return mock(AddClusterMemberUseCase.class);
    }

    @Bean
    public UpdateClusterMemberUseCase updateClusterMemberUseCase() {
        return mock(UpdateClusterMemberUseCase.class);
    }

    @Bean
    public DeleteClusterMemberUseCase deleteClusterMemberUseCase() {
        return mock(DeleteClusterMemberUseCase.class);
    }

    @Bean
    public UpdateClusterGroupsUseCase updateClusterGroupsUseCase() {
        return mock(UpdateClusterGroupsUseCase.class);
    }

    @Bean
    public CockpitPromotionServiceProvider cockpitPromotionServiceProvider() {
        return mock(CockpitPromotionServiceProvider.class);
    }

    @Bean
    public CreatePromotionUseCase createPromotionUseCase() {
        return mock(CreatePromotionUseCase.class);
    }

    @Bean
    public CreateSubscriptionUseCase createSubscriptionUseCase() {
        return mock(CreateSubscriptionUseCase.class);
    }

    @Bean
    public UpdateSubscriptionUseCase updateSubscriptionUseCase() {
        return mock(UpdateSubscriptionUseCase.class);
    }

    @Bean
    public GetSubscriptionsUseCase getSubscriptionsUseCase() {
        return mock(GetSubscriptionsUseCase.class);
    }

    @Bean
    public CloseSubscriptionUseCase closeSubscriptionUseCase() {
        return mock(CloseSubscriptionUseCase.class);
    }

    @Bean
    public CreatePortalNavigationItemUseCase createPortalNavigationItemUseCase() {
        return mock(CreatePortalNavigationItemUseCase.class);
    }

    @Bean
    public PortalNavigationItemSourceDomainService portalNavigationItemSourceDomainService() {
        return new PortalNavigationItemSourceDomainServiceInMemory();
    }

    @Bean
    public PortalNavigationSourcedItemsDomainService portalNavigationSourcedItemsDomainService(
        PortalNavigationItemsQueryService portalNavigationItemsQueryService
    ) {
        return new PortalNavigationSourcedItemsDomainService(portalNavigationItemsQueryService);
    }

    @Bean
    public PortalNavigationItemValidatorService portalNavigationItemValidatorService(
        PortalNavigationItemsQueryService portalNavigationItemsQueryService,
        PortalPageContentQueryService portalPageContentQueryService,
        ApiCrudServiceInMemory apiCrudServiceInMemory
    ) {
        return new PortalNavigationItemValidatorService(
            portalNavigationItemsQueryService,
            portalPageContentQueryService,
            mock(io.gravitee.apim.core.api_product.query_service.ApiProductQueryService.class),
            new PortalNavigationItemSourceDomainServiceInMemory(),
            apiCrudServiceInMemory
        );
    }

    @Bean
    public PortalPageContentQueryService portalPageContentQueryService() {
        return new PortalPageContentQueryServiceInMemory();
    }

    @Bean
    public UpdatePortalNavigationItemUseCase updatePortalNavigationItemUseCase() {
        return mock(UpdatePortalNavigationItemUseCase.class);
    }

    @Bean
    public PortalNavigationItemDomainService portalNavigationItemDomainService() {
        return mock(PortalNavigationItemDomainService.class);
    }

    @Bean
    public CreateDefaultPortalNavigationItemsUseCase createDefaultPortalNavigationItemsUseCase() {
        return mock(CreateDefaultPortalNavigationItemsUseCase.class);
    }

    @Bean
    public ListPortalNavigationItemsUseCase listPortalNavigationItemsUseCase() {
        return mock(ListPortalNavigationItemsUseCase.class);
    }

    @Bean
    public AnalyticsDefinitionQueryService analyticsDefinitionProvider() {
        return new AnalyticsDefinitionYAMLQueryService();
    }

    @Bean
    public GetApiSpecUseCase getApiSpecUseCase(AnalyticsDefinitionQueryService analyticsDefinitionQueryService) {
        return new GetApiSpecUseCase(analyticsDefinitionQueryService);
    }

    @Bean
    public GetApiMetricSpecUseCase getApiMetricSpecUseCase(AnalyticsDefinitionQueryService analyticsDefinitionQueryService) {
        return new GetApiMetricSpecUseCase(analyticsDefinitionQueryService);
    }

    @Bean
    public GetMetricFilterSpecUseCase getMetricFilterSpecUseCase(AnalyticsDefinitionQueryService analyticsDefinitionQueryService) {
        return new GetMetricFilterSpecUseCase(analyticsDefinitionQueryService);
    }

    @Bean
    public GetMetricFacetSpecUseCase getMetricFacetSpecUseCase(AnalyticsDefinitionQueryService analyticsDefinitionQueryService) {
        return new GetMetricFacetSpecUseCase(analyticsDefinitionQueryService);
    }

    @Bean
    public ProcessPromotionUseCase promotionUseCase() {
        return mock(ProcessPromotionUseCase.class);
    }

    @Bean
    public GetPortalPageContentUseCase getPortalPageContentUseCase() {
        return mock(GetPortalPageContentUseCase.class);
    }

    @Bean
    public PortalNavigationTemplatingService portalNavigationTemplatingService() {
        return mock(PortalNavigationTemplatingService.class);
    }

    @Bean
    public ApiTemplateModelProvider apiTemplateModelProvider() {
        return mock(ApiTemplateModelProvider.class);
    }

    @Bean
    public EnvironmentTemplateModelProvider environmentTemplateModelProvider() {
        return mock(EnvironmentTemplateModelProvider.class);
    }

    @Bean
    public QueryFilterTransformer queryFilterTransformer() {
        return mock(QueryFilterTransformer.class);
    }

    @Bean
    public BucketNamesPostProcessor namesPostprocessor() {
        return mock(BucketNamesPostProcessor.class);
    }

    @Bean
    public UnitEnrichmentPostProcessor unitEnrichmentPostProcessor(AnalyticsDefinitionQueryService analyticsDefinitionQueryService) {
        return new UnitEnrichmentPostProcessorImpl(analyticsDefinitionQueryService);
    }

    @Bean
    public LogNamesPostProcessor logNamesPostProcessor() {
        return new LogNamesPostProcessorImpl();
    }

    @Bean
    public UserContextLoader userContextLoader() {
        return mock(UserContextLoader.class);
    }

    @Bean
    public AnalyticsQueryContextLoader analyticsQueryContextLoader() {
        return mock(AnalyticsQueryContextLoader.class);
    }

    @Bean
    public AnalyticsQueryContextLoaderResolver analyticsQueryContextLoaderResolver() {
        return mock(AnalyticsQueryContextLoaderResolver.class);
    }

    @Bean
    public FilterValuesQueryService filterValuesQueryService() {
        return mock(FilterValuesQueryService.class);
    }

    @Bean
    public FilterValueNameResolver filterValueNameResolver() {
        return mock(FilterValueNameResolver.class);
    }

    @Bean
    public MtlsSubscriptionSyncDomainService mtlsSubscriptionSyncDomainService() {
        return mock(MtlsSubscriptionSyncDomainService.class);
    }

    @Bean
    public ClientCertificateDomainService clientCertificateDomainService() {
        return mock(ClientCertificateDomainService.class);
    }

    @Bean
    public FederatedMtlsCertificateRulesDomainService federatedMtlsCertificateRulesDomainService() {
        return mock(FederatedMtlsCertificateRulesDomainService.class);
    }

    @Bean
    public ClientCertificateCrudService clientCertificateCrudService() {
        return new ClientCertificateCrudServiceInMemory();
    }

    @Bean
    public CertificateSigningRequestValidationDomainService certificateSigningRequestValidationDomainService() {
        return new CertificateSigningRequestValidationDomainServiceImpl();
    }

    @Bean
    public ParameterGuards parameterGuards(ParametersQueryService parametersQueryService) {
        return new ParameterGuards(parametersQueryService);
    }

    @Bean
    public ClientCertificateValidationDomainService clientCertificateValidationDomainService(
        ClientCertificateCrudService clientCertificateCrudService
    ) {
        return new ClientCertificateValidationDomainServiceImpl(clientCertificateCrudService);
    }

    @Bean
    public JsonSchemaChecker jsonSchemaChecker() {
        return mock(JsonSchemaChecker.class);
    }

    @Bean
    public ClusterConfigurationSchemaService clusterConfigurationSchemaService() {
        return mock(ClusterConfigurationSchemaService.class);
    }

    @Bean
    public SubscriptionFormSchemaGenerator subscriptionFormSchemaGenerator() {
        return mock(SubscriptionFormSchemaGenerator.class);
    }

    @Bean
    public ValidateDictionaryDomainService validateDictionaryDomainService() {
        return mock(ValidateDictionaryDomainService.class);
    }

    @Bean
    public CreateOrUpdateDictionaryUseCase createOrUpdateDictionaryUseCase() {
        return mock(CreateOrUpdateDictionaryUseCase.class);
    }

    @Bean
    public ValidateDictionaryUseCase validateDictionaryUseCase() {
        return mock(ValidateDictionaryUseCase.class);
    }

    @Bean
    public DeleteDictionaryUseCase deleteDictionaryUseCase() {
        return mock(DeleteDictionaryUseCase.class);
    }

    @Bean
    public DictionaryAutomationDomainService dictionaryAutomationDomainService() {
        return mock(DictionaryAutomationDomainService.class);
    }

    @Bean
    public io.gravitee.apim.core.log.crud_service.NativeApiLogCrudService nativeApiLogCrudService() {
        return mock(io.gravitee.apim.core.log.crud_service.NativeApiLogCrudService.class);
    }

    @Bean
    public CreateOrUpdatePortalUseCase createOrUpdatePortalUseCase() {
        return mock(CreateOrUpdatePortalUseCase.class);
    }

    @Bean
    public io.gravitee.apim.core.portal.use_case.ValidatePortalUseCase validatePortalUseCase() {
        return mock(io.gravitee.apim.core.portal.use_case.ValidatePortalUseCase.class);
    }

    @Bean
    public GetPortalUseCase getPortalUseCase() {
        return mock(GetPortalUseCase.class);
    }

    @Bean
    public DeletePortalUseCase deletePortalUseCase() {
        return mock(DeletePortalUseCase.class);
    }

    @Bean
    public CreateOrUpdatePortalListingUseCase createOrUpdatePortalListingUseCase() {
        return mock(CreateOrUpdatePortalListingUseCase.class);
    }

    @Bean
    public GetPortalListingUseCase getPortalListingUseCase() {
        return mock(GetPortalListingUseCase.class);
    }

    @Bean
    public DeletePortalListingUseCase deletePortalListingUseCase() {
        return mock(DeletePortalListingUseCase.class);
    }

    @Bean
    public ValidatePortalListingUseCase validatePortalListingUseCase() {
        return mock(ValidatePortalListingUseCase.class);
    }

    @Bean
    public CreateOrUpdatePortalDocumentationUseCase createOrUpdatePortalDocumentationUseCase() {
        return mock(CreateOrUpdatePortalDocumentationUseCase.class);
    }

    @Bean
    public GetPortalDocumentationUseCase getPortalDocumentationUseCase() {
        return mock(GetPortalDocumentationUseCase.class);
    }

    @Bean
    public DeletePortalDocumentationUseCase deletePortalDocumentationUseCase() {
        return mock(DeletePortalDocumentationUseCase.class);
    }

    @Bean
    public ValidatePortalDocumentationUseCase validatePortalDocumentationUseCase() {
        return mock(ValidatePortalDocumentationUseCase.class);
    }

    @Bean
    public CreateOrUpdatePortalLinkUseCase createOrUpdatePortalLinkUseCase() {
        return mock(CreateOrUpdatePortalLinkUseCase.class);
    }

    @Bean
    public ValidatePortalLinkUseCase validatePortalLinkUseCase() {
        return mock(ValidatePortalLinkUseCase.class);
    }

    @Bean
    public GetPortalLinkUseCase getPortalLinkUseCase() {
        return mock(GetPortalLinkUseCase.class);
    }

    @Bean
    public DeletePortalLinkUseCase deletePortalLinkUseCase() {
        return mock(DeletePortalLinkUseCase.class);
    }

    @Bean
    public CreateOrUpdateApiLinkUseCase createOrUpdateApiLinkUseCase() {
        return mock(CreateOrUpdateApiLinkUseCase.class);
    }

    @Bean
    public ValidateApiLinkUseCase validateApiLinkUseCase() {
        return mock(ValidateApiLinkUseCase.class);
    }

    @Bean
    public GetApiLinkUseCase getApiLinkUseCase() {
        return mock(GetApiLinkUseCase.class);
    }

    @Bean
    public DeleteApiLinkUseCase deleteApiLinkUseCase() {
        return mock(DeleteApiLinkUseCase.class);
    }

    @Bean
    public CreateOrUpdatePortalThemeUseCase createOrUpdatePortalThemeUseCase() {
        return mock(CreateOrUpdatePortalThemeUseCase.class);
    }

    @Bean
    public ValidatePortalThemeUseCase validatePortalThemeUseCase() {
        return mock(ValidatePortalThemeUseCase.class);
    }

    @Bean
    public GetPortalThemeUseCase getPortalThemeUseCase() {
        return mock(GetPortalThemeUseCase.class);
    }

    @Bean
    public DeletePortalThemeUseCase deletePortalThemeUseCase() {
        return mock(DeletePortalThemeUseCase.class);
    }

    @Bean
    public CreateOrUpdateApiDocumentationUseCase createOrUpdateApiDocumentationUseCase() {
        return mock(CreateOrUpdateApiDocumentationUseCase.class);
    }

    @Bean
    public GetApiDocumentationUseCase getApiDocumentationUseCase() {
        return mock(GetApiDocumentationUseCase.class);
    }

    @Bean
    public DeleteApiDocumentationUseCase deleteApiDocumentationUseCase() {
        return mock(DeleteApiDocumentationUseCase.class);
    }

    @Bean
    public ValidateApiDocumentationUseCase validateApiDocumentationUseCase() {
        return mock(ValidateApiDocumentationUseCase.class);
    }

    @Bean
    public GammaAutomationPorts gammaAutomationPorts() {
        return mock(GammaAutomationPorts.class);
    }

    @Bean
    public GammaAutomationPort gammaAutomationPort() {
        return mock(GammaAutomationPort.class);
    }

    @Bean
    public CnReservationDomainService cnReservationDomainService() {
        return mock(CnReservationDomainService.class);
    }

    @Bean
    public CnApprovalInFlightQueryService cnApprovalInFlightQueryService() {
        return mock(CnApprovalInFlightQueryService.class);
    }
}
