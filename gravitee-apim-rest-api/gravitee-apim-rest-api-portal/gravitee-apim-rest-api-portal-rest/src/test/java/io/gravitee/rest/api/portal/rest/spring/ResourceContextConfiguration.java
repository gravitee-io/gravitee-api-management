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
package io.gravitee.rest.api.portal.rest.spring;

import static org.mockito.Mockito.mock;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import fakes.spring.FakeConfiguration;
import inmemory.ApiCrudServiceInMemory;
import inmemory.ApiExposedEntrypointDomainServiceInMemory;
import inmemory.ApiPortalSearchQueryServiceInMemory;
import inmemory.ApplicationCrudServiceInMemory;
import inmemory.ApplicationMetadataQueryServiceInMemory;
import inmemory.CRDMembersDomainServiceInMemory;
import inmemory.GroupCrudServiceInMemory;
import inmemory.MembershipQueryServiceInMemory;
import inmemory.PageSourceDomainServiceInMemory;
import inmemory.ParametersQueryServiceInMemory;
import inmemory.PortalNavigationItemSourceDomainServiceInMemory;
import inmemory.PortalPageContentQueryServiceInMemory;
import inmemory.SharedPolicyGroupCrudServiceInMemory;
import inmemory.SubscriptionQueryServiceInMemory;
import inmemory.SubscriptionSearchQueryServiceInMemory;
import inmemory.spring.InMemoryConfiguration;
import io.gravitee.apim.core.analytics_engine.domain_service.AnalyticsQueryContextLoaderResolver;
import io.gravitee.apim.core.analytics_engine.domain_service.BucketNamesPostProcessor;
import io.gravitee.apim.core.analytics_engine.domain_service.FilterValueNameResolver;
import io.gravitee.apim.core.analytics_engine.domain_service.QueryFilterTransformer;
import io.gravitee.apim.core.analytics_engine.domain_service.UnitEnrichmentPostProcessor;
import io.gravitee.apim.core.analytics_engine.query_service.AnalyticsDefinitionQueryService;
import io.gravitee.apim.core.analytics_engine.query_service.FilterValuesQueryService;
import io.gravitee.apim.core.analytics_engine.use_case.ComputeFacetsUseCase;
import io.gravitee.apim.core.analytics_engine.use_case.ComputeMeasuresUseCase;
import io.gravitee.apim.core.analytics_engine.use_case.ComputeTimeSeriesUseCase;
import io.gravitee.apim.core.analytics_engine.use_case.GetApiMetricSpecUseCase;
import io.gravitee.apim.core.analytics_engine.use_case.GetApiSpecUseCase;
import io.gravitee.apim.core.analytics_engine.use_case.GetMetricFacetSpecUseCase;
import io.gravitee.apim.core.analytics_engine.use_case.GetMetricFilterSpecUseCase;
import io.gravitee.apim.core.api.crud_service.ApiCrudService;
import io.gravitee.apim.core.api.domain_service.ApiExportDomainService;
import io.gravitee.apim.core.api.domain_service.ApiImportDomainService;
import io.gravitee.apim.core.api.domain_service.ApiMetadataDecoderDomainService;
import io.gravitee.apim.core.api.domain_service.ApiMetadataDomainService;
import io.gravitee.apim.core.api.domain_service.ApiPolicyValidatorDomainService;
import io.gravitee.apim.core.api.domain_service.ApiStateDomainService;
import io.gravitee.apim.core.api.domain_service.CategoryDomainService;
import io.gravitee.apim.core.api.domain_service.CreateApiDomainService;
import io.gravitee.apim.core.api.domain_service.OAIDomainService;
import io.gravitee.apim.core.api.domain_service.OpenApiPathMappingsExtractor;
import io.gravitee.apim.core.api.domain_service.UpdateApiDomainService;
import io.gravitee.apim.core.api.domain_service.ValidateApiDomainService;
import io.gravitee.apim.core.api.domain_service.VerifyApiPathDomainService;
import io.gravitee.apim.core.api.domain_service.WsdlParserDomainService;
import io.gravitee.apim.core.api.model.Api;
import io.gravitee.apim.core.api.query_service.ApiEventQueryService;
import io.gravitee.apim.core.api.query_service.ApiMetadataQueryService;
import io.gravitee.apim.core.api.query_service.ApiPortalSearchQueryService;
import io.gravitee.apim.core.api.query_service.ApiQueryService;
import io.gravitee.apim.core.api.service_provider.ApiTemplateModelProvider;
import io.gravitee.apim.core.api.use_case.GetExposedEntrypointsUseCase;
import io.gravitee.apim.core.api.use_case.PatchApiUseCase.ApiV4Deserializer;
import io.gravitee.apim.core.api.use_case.PatchApiUseCase.ApiV4Fields;
import io.gravitee.apim.core.api.use_case.RollbackApiUseCase;
import io.gravitee.apim.core.api.use_case.WsdlToImportApiUseCase;
import io.gravitee.apim.core.api_key.domain_service.ReconcileApiKeysDomainService;
import io.gravitee.apim.core.api_product.domain_service.ApiProductAccessibleIdsDomainService;
import io.gravitee.apim.core.api_product.domain_service.ApiProductResourceValidationDomainService;
import io.gravitee.apim.core.api_product.domain_service.ApiProductTagsValidationDomainService;
import io.gravitee.apim.core.api_product.query_service.ApiProductQueryService;
import io.gravitee.apim.core.api_product.use_case.TransferApiProductOwnershipUseCase;
import io.gravitee.apim.core.apim.service_provider.ApimProductInfo;
import io.gravitee.apim.core.application.domain_service.ValidateApplicationMetadataDomainService;
import io.gravitee.apim.core.application.domain_service.ValidateApplicationSettingsDomainService;
import io.gravitee.apim.core.application_certificate.crud_service.ClientCertificateCrudService;
import io.gravitee.apim.core.application_certificate.domain_service.CertificateSigningRequestValidationDomainService;
import io.gravitee.apim.core.application_certificate.domain_service.ClientCertificateDomainService;
import io.gravitee.apim.core.application_certificate.domain_service.ClientCertificateValidationDomainService;
import io.gravitee.apim.core.application_certificate.domain_service.FederatedMtlsCertificateRulesDomainService;
import io.gravitee.apim.core.application_certificate.domain_service.MtlsSubscriptionSyncDomainService;
import io.gravitee.apim.core.application_certificate.use_case.CreateClientCertificateUseCase;
import io.gravitee.apim.core.application_certificate.use_case.DeleteClientCertificateUseCase;
import io.gravitee.apim.core.application_certificate.use_case.GetClientCertificateUseCase;
import io.gravitee.apim.core.application_certificate.use_case.GetClientCertificatesUseCase;
import io.gravitee.apim.core.application_certificate.use_case.GetLatestClientCertificateUseCase;
import io.gravitee.apim.core.application_certificate.use_case.UpdateClientCertificateUseCase;
import io.gravitee.apim.core.application_certificate.use_case.ValidateClientCertificateUseCase;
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
import io.gravitee.apim.core.dashboard.use_case.GetDashboardUseCase;
import io.gravitee.apim.core.dashboard.use_case.ListDashboardsUseCase;
import io.gravitee.apim.core.dictionary.domain_service.DictionaryAutomationDomainService;
import io.gravitee.apim.core.documentation.domain_service.ValidatePageSourceDomainService;
import io.gravitee.apim.core.environment.service_provider.EnvironmentTemplateModelProvider;
import io.gravitee.apim.core.federated_subscription_status.domain_service.DeletionWarningDomainService;
import io.gravitee.apim.core.federated_subscription_status.use_case.GetFederatedSubscriptionAccessUseCase;
import io.gravitee.apim.core.group.crud_service.GroupCrudService;
import io.gravitee.apim.core.group.domain_service.ValidateGroupCRDDomainService;
import io.gravitee.apim.core.group.query_service.GroupQueryService;
import io.gravitee.apim.core.group.use_case.ImportGroupCRDUseCase;
import io.gravitee.apim.core.installation.query_service.InstallationAccessQueryService;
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
import io.gravitee.apim.core.member.domain_service.CRDMembersDomainService;
import io.gravitee.apim.core.member.domain_service.MemberDomainService;
import io.gravitee.apim.core.member.domain_service.ValidateCRDMembersDomainService;
import io.gravitee.apim.core.member.query_service.MemberQueryService;
import io.gravitee.apim.core.membership.domain_service.ApiPortalMembershipDomainService;
import io.gravitee.apim.core.membership.domain_service.ApplicationPrimaryOwnerDomainService;
import io.gravitee.apim.core.membership.domain_service.MembershipDomainService;
import io.gravitee.apim.core.membership.domain_service.PublishPlanDomainService;
import io.gravitee.apim.core.membership.domain_service.SearchApplicationMembersDomainService;
import io.gravitee.apim.core.membership.query_service.MembershipQueryService;
import io.gravitee.apim.core.newtai.service_provider.NewtAIProvider;
import io.gravitee.apim.core.notification.crud_service.NotificationConfigCrudService;
import io.gravitee.apim.core.parameters.domain_service.ParameterGuards;
import io.gravitee.apim.core.parameters.domain_service.ParametersDomainService;
import io.gravitee.apim.core.parameters.query_service.ParametersQueryService;
import io.gravitee.apim.core.permission.domain_service.PermissionDomainService;
import io.gravitee.apim.core.plan.crud_service.PlanCrudService;
import io.gravitee.apim.core.plan.domain_service.CreatePlanDomainService;
import io.gravitee.apim.core.plan.domain_service.PlanSynchronizationService;
import io.gravitee.apim.core.plan.query_service.PlanSearchQueryService;
import io.gravitee.apim.core.plan.use_case.PatchPlanUseCase.PlanFlowsConverter;
import io.gravitee.apim.core.plugin.crud_service.PolicyPluginCrudService;
import io.gravitee.apim.core.plugin.domain_service.EndpointConnectorPluginDomainService;
import io.gravitee.apim.core.policy.domain_service.PolicyValidationDomainService;
import io.gravitee.apim.core.portal_page.crud_service.PortalNavigationItemCrudService;
import io.gravitee.apim.core.portal_page.domain_service.ApiOwnedNavigationDomainService;
import io.gravitee.apim.core.portal_page.domain_service.CheckTypoToleranceDomainService;
import io.gravitee.apim.core.portal_page.domain_service.OpenApiContentTransformer;
import io.gravitee.apim.core.portal_page.domain_service.PortalCatalogNavigationVisibilityDomainService;
import io.gravitee.apim.core.portal_page.domain_service.PortalNavigationAccessDomainService;
import io.gravitee.apim.core.portal_page.domain_service.PortalNavigationApiProductVisibilityDomainService;
import io.gravitee.apim.core.portal_page.domain_service.PortalNavigationApiVisibilityDomainService;
import io.gravitee.apim.core.portal_page.domain_service.PortalNavigationItemDomainService;
import io.gravitee.apim.core.portal_page.domain_service.PortalNavigationItemReadDomainService;
import io.gravitee.apim.core.portal_page.domain_service.PortalNavigationItemRenderingDomainService;
import io.gravitee.apim.core.portal_page.domain_service.PortalNavigationItemSourceDomainService;
import io.gravitee.apim.core.portal_page.domain_service.PortalNavigationItemValidatorService;
import io.gravitee.apim.core.portal_page.domain_service.PortalNavigationSourcedItemsDomainService;
import io.gravitee.apim.core.portal_page.query_service.PortalNavigationItemsQueryService;
import io.gravitee.apim.core.portal_page.query_service.PortalPageContentQueryService;
import io.gravitee.apim.core.portal_page.service_provider.PortalNavigationTemplatingService;
import io.gravitee.apim.core.portal_page.use_case.CreateDefaultPortalNavigationItemsUseCase;
import io.gravitee.apim.core.portal_page.use_case.CreatePortalNavigationItemUseCase;
import io.gravitee.apim.core.portal_page.use_case.GetPortalPageContentUseCase;
import io.gravitee.apim.core.portal_page.use_case.GetVisiblePortalCatalogItemsUseCase;
import io.gravitee.apim.core.portal_page.use_case.GetVisiblePortalNavigationApisUseCase;
import io.gravitee.apim.core.portal_page.use_case.ListPortalNavigationItemsUseCase;
import io.gravitee.apim.core.portal_page.use_case.UpdatePortalNavigationItemUseCase;
import io.gravitee.apim.core.promotion.service_provider.CockpitPromotionServiceProvider;
import io.gravitee.apim.core.promotion.use_case.CreatePromotionUseCase;
import io.gravitee.apim.core.promotion.use_case.ProcessPromotionUseCase;
import io.gravitee.apim.core.sanitizer.HtmlSanitizer;
import io.gravitee.apim.core.shared_policy_group.crud_service.SharedPolicyGroupCrudService;
import io.gravitee.apim.core.shared_policy_group.use_case.CreateSharedPolicyGroupUseCase;
import io.gravitee.apim.core.shared_policy_group.use_case.DeleteSharedPolicyGroupUseCase;
import io.gravitee.apim.core.shared_policy_group.use_case.DeploySharedPolicyGroupUseCase;
import io.gravitee.apim.core.shared_policy_group.use_case.GetSharedPolicyGroupPolicyPluginsUseCase;
import io.gravitee.apim.core.shared_policy_group.use_case.GetSharedPolicyGroupUseCase;
import io.gravitee.apim.core.shared_policy_group.use_case.InitializeSharedPolicyGroupUseCase;
import io.gravitee.apim.core.shared_policy_group.use_case.SearchSharedPolicyGroupHistoryUseCase;
import io.gravitee.apim.core.shared_policy_group.use_case.SearchSharedPolicyGroupUseCase;
import io.gravitee.apim.core.shared_policy_group.use_case.UndeploySharedPolicyGroupUseCase;
import io.gravitee.apim.core.shared_policy_group.use_case.UpdateSharedPolicyGroupUseCase;
import io.gravitee.apim.core.subscription.crud_service.SubscriptionCrudService;
import io.gravitee.apim.core.subscription.domain_service.AcceptSubscriptionDomainService;
import io.gravitee.apim.core.subscription.domain_service.CloseSubscriptionDomainService;
import io.gravitee.apim.core.subscription.domain_service.SubscriptionCRDDomainService;
import io.gravitee.apim.core.subscription.domain_service.ValidateSubscriptionCRDDomainService;
import io.gravitee.apim.core.subscription.query_service.SubscriptionQueryService;
import io.gravitee.apim.core.subscription.query_service.SubscriptionSearchQueryService;
import io.gravitee.apim.core.subscription.use_case.CloseSubscriptionUseCase;
import io.gravitee.apim.core.subscription.use_case.CreateSubscriptionUseCase;
import io.gravitee.apim.core.subscription.use_case.DeleteSubscriptionSpecUseCase;
import io.gravitee.apim.core.subscription.use_case.GetPortalApiProductSubscriptionDetailsUseCase;
import io.gravitee.apim.core.subscription.use_case.GetSubscriptionsUseCase;
import io.gravitee.apim.core.subscription.use_case.ImportSubscriptionCRDUseCase;
import io.gravitee.apim.core.subscription.use_case.SearchPortalSubscriptionsUseCase;
import io.gravitee.apim.core.subscription.use_case.UpdateSubscriptionUseCase;
import io.gravitee.apim.core.subscription_form.domain_service.SubscriptionFormSchemaGenerator;
import io.gravitee.apim.core.user.domain_service.CreateUserDomainService;
import io.gravitee.apim.core.user.domain_service.UserContextLoader;
import io.gravitee.apim.core.user.service_provider.UserPasswordService;
import io.gravitee.apim.core.user.service_provider.UserPortalNotificationService;
import io.gravitee.apim.core.user.service_provider.UserRegistrationEnabledService;
import io.gravitee.apim.core.user.use_case.SearchUsersUseCase;
import io.gravitee.apim.infra.adapter.SubscriptionAdapter;
import io.gravitee.apim.infra.adapter.SubscriptionAdapterImpl;
import io.gravitee.apim.infra.domain_service.analytics_engine.definition.AnalyticsDefinitionYAMLQueryService;
import io.gravitee.apim.infra.domain_service.analytics_engine.processors.UnitEnrichmentPostProcessorImpl;
import io.gravitee.apim.infra.domain_service.api.ApiHostValidatorDomainServiceImpl;
import io.gravitee.apim.infra.domain_service.application.ValidateApplicationMetadataDomainServiceImpl;
import io.gravitee.apim.infra.domain_service.application.ValidateApplicationSettingsDomainServiceImpl;
import io.gravitee.apim.infra.domain_service.application_certificates.CertificateSigningRequestValidationDomainServiceImpl;
import io.gravitee.apim.infra.domain_service.documentation.ValidatePageSourceDomainServiceImpl;
import io.gravitee.apim.infra.domain_service.group.ValidateGroupCRDDomainServiceImpl;
import io.gravitee.apim.infra.domain_service.json_patch.JsonMergePatchServiceImpl;
import io.gravitee.apim.infra.domain_service.json_patch.JsonPatchServiceImpl;
import io.gravitee.apim.infra.domain_service.logs_engine.LogNamesPostProcessorImpl;
import io.gravitee.apim.infra.domain_service.permission.PermissionDomainServiceLegacyWrapper;
import io.gravitee.apim.infra.domain_service.portal_page.OpenApiContentTransformerImpl;
import io.gravitee.apim.infra.domain_service.subscription.SubscriptionCRDDomainServiceImpl;
import io.gravitee.apim.infra.domain_service.subscription_form.SubscriptionFormSchemaGeneratorImpl;
import io.gravitee.apim.infra.json.jackson.JacksonSpringConfiguration;
import io.gravitee.apim.infra.sanitizer.HtmlSanitizerImpl;
import io.gravitee.apim.infra.spring.UsecaseSpringConfiguration;
import io.gravitee.common.util.DataEncryptor;
import io.gravitee.definition.jackson.datatype.GraviteeMapper;
import io.gravitee.definition.model.v4.flow.Flow;
import io.gravitee.node.api.license.LicenseManager;
import io.gravitee.repository.management.api.ApplicationRepository;
import io.gravitee.rest.api.portal.rest.mapper.AnalyticsMapper;
import io.gravitee.rest.api.portal.rest.mapper.ApiMapper;
import io.gravitee.rest.api.portal.rest.mapper.ApplicationMapper;
import io.gravitee.rest.api.portal.rest.mapper.CategoryMapper;
import io.gravitee.rest.api.portal.rest.mapper.ConfigurationMapper;
import io.gravitee.rest.api.portal.rest.mapper.DashboardMapper;
import io.gravitee.rest.api.portal.rest.mapper.IdentityProviderMapper;
import io.gravitee.rest.api.portal.rest.mapper.KeyMapper;
import io.gravitee.rest.api.portal.rest.mapper.MemberMapper;
import io.gravitee.rest.api.portal.rest.mapper.PageMapper;
import io.gravitee.rest.api.portal.rest.mapper.PlanMapper;
import io.gravitee.rest.api.portal.rest.mapper.PortalNotificationMapper;
import io.gravitee.rest.api.portal.rest.mapper.RatingMapper;
import io.gravitee.rest.api.portal.rest.mapper.ReferenceMetadataMapper;
import io.gravitee.rest.api.portal.rest.mapper.SubscriptionMapper;
import io.gravitee.rest.api.portal.rest.mapper.ThemeMapper;
import io.gravitee.rest.api.portal.rest.mapper.TicketMapper;
import io.gravitee.rest.api.portal.rest.mapper.UserMapper;
import io.gravitee.rest.api.security.authentication.AuthenticationProvider;
import io.gravitee.rest.api.security.cookies.CookieGenerator;
import io.gravitee.rest.api.security.utils.AuthoritiesProvider;
import io.gravitee.rest.api.service.AccessControlService;
import io.gravitee.rest.api.service.AnalyticsService;
import io.gravitee.rest.api.service.ApiKeyService;
import io.gravitee.rest.api.service.ApiMetadataService;
import io.gravitee.rest.api.service.ApiService;
import io.gravitee.rest.api.service.ApplicationMetadataService;
import io.gravitee.rest.api.service.ApplicationService;
import io.gravitee.rest.api.service.CategoryService;
import io.gravitee.rest.api.service.ConfigService;
import io.gravitee.rest.api.service.CustomUserFieldService;
import io.gravitee.rest.api.service.DashboardService;
import io.gravitee.rest.api.service.EntrypointService;
import io.gravitee.rest.api.service.EnvironmentService;
import io.gravitee.rest.api.service.FetcherService;
import io.gravitee.rest.api.service.GenericNotificationConfigService;
import io.gravitee.rest.api.service.GroupService;
import io.gravitee.rest.api.service.HealthCheckService;
import io.gravitee.rest.api.service.IdentityService;
import io.gravitee.rest.api.service.LogsService;
import io.gravitee.rest.api.service.MediaService;
import io.gravitee.rest.api.service.MembershipService;
import io.gravitee.rest.api.service.MessageService;
import io.gravitee.rest.api.service.NotifierService;
import io.gravitee.rest.api.service.PageService;
import io.gravitee.rest.api.service.ParameterService;
import io.gravitee.rest.api.service.PermissionService;
import io.gravitee.rest.api.service.PlanService;
import io.gravitee.rest.api.service.PolicyService;
import io.gravitee.rest.api.service.PortalNotificationConfigService;
import io.gravitee.rest.api.service.PortalNotificationService;
import io.gravitee.rest.api.service.QualityMetricsService;
import io.gravitee.rest.api.service.RatingService;
import io.gravitee.rest.api.service.RoleService;
import io.gravitee.rest.api.service.SocialIdentityProviderService;
import io.gravitee.rest.api.service.SubscriptionService;
import io.gravitee.rest.api.service.SwaggerService;
import io.gravitee.rest.api.service.TagService;
import io.gravitee.rest.api.service.TaskService;
import io.gravitee.rest.api.service.ThemeService;
import io.gravitee.rest.api.service.TicketService;
import io.gravitee.rest.api.service.TopApiService;
import io.gravitee.rest.api.service.UserAccessGuard;
import io.gravitee.rest.api.service.UserService;
import io.gravitee.rest.api.service.configuration.application.ApplicationTypeService;
import io.gravitee.rest.api.service.configuration.identity.IdentityProviderActivationService;
import io.gravitee.rest.api.service.filtering.FilteringService;
import io.gravitee.rest.api.service.impl.MetadataServiceImpl;
import io.gravitee.rest.api.service.v4.ApiAuthorizationService;
import io.gravitee.rest.api.service.v4.ApiCategoryService;
import io.gravitee.rest.api.service.v4.ApiEntrypointService;
import io.gravitee.rest.api.service.v4.ApiSearchService;
import io.gravitee.rest.api.service.v4.EndpointConnectorPluginService;
import io.gravitee.rest.api.service.v4.PlanSearchService;
import io.vertx.rxjava3.core.Vertx;
import java.util.List;
import org.mockito.Mockito;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.context.annotation.PropertySource;
import org.springframework.mock.env.MockEnvironment;

@Configuration
@Import({ UsecaseSpringConfiguration.class, FakeConfiguration.class, InMemoryConfiguration.class, JacksonSpringConfiguration.class })
@PropertySource("classpath:/io/gravitee/rest/api/portal/rest/resource/jwt.properties")
public class ResourceContextConfiguration {

    @Bean
    public ApiService apiService() {
        return mock(ApiService.class);
    }

    @Bean
    public ApiSearchService apiSearchService() {
        return mock(ApiSearchService.class);
    }

    @Bean
    public ApiAuthorizationService apiAuthorizationService() {
        return mock(ApiAuthorizationService.class);
    }

    @Bean
    public ApiEntrypointService apiEntrypointService() {
        return mock(ApiEntrypointService.class);
    }

    @Bean
    public ApplicationService applicationService() {
        return mock(ApplicationService.class);
    }

    @Bean
    public ApplicationTypeService applicationTypeService() {
        return mock(ApplicationTypeService.class);
    }

    @Bean
    public UserService userService() {
        return mock(UserService.class);
    }

    @Bean
    public PolicyService policyService() {
        return mock(PolicyService.class);
    }

    @Bean
    public FetcherService fetcherService() {
        return mock(FetcherService.class);
    }

    @Bean
    public SwaggerService swaggerService() {
        return mock(SwaggerService.class);
    }

    @Bean
    public MembershipService membershipService() {
        return mock(MembershipService.class);
    }

    @Bean
    public RoleService roleService() {
        return mock(RoleService.class);
    }

    @Bean("oauth2")
    public AuthenticationProvider authenticationProvider() {
        return mock(AuthenticationProvider.class);
    }

    @Bean
    public PageService pageService() {
        return mock(PageService.class);
    }

    @Bean
    public GroupService groupService() {
        return mock(GroupService.class);
    }

    @Bean
    public RatingService ratingService() {
        return mock(RatingService.class);
    }

    @Bean
    public PermissionService permissionService() {
        return mock(PermissionService.class);
    }

    @Bean
    public NotifierService notifierService() {
        return mock(NotifierService.class);
    }

    @Bean
    public TopApiService topApiService() {
        return mock(TopApiService.class);
    }

    @Bean
    public CookieGenerator jwtCookieGenerator() {
        return mock(CookieGenerator.class);
    }

    @Bean
    public TaskService taskService() {
        return mock(TaskService.class);
    }

    @Bean
    public LogsService logsService() {
        return mock(LogsService.class);
    }

    @Bean
    public QualityMetricsService qualityMetricsService() {
        return mock(QualityMetricsService.class);
    }

    @Bean
    public MessageService messageService() {
        return mock(MessageService.class);
    }

    @Bean
    public SocialIdentityProviderService socialIdentityProviderService() {
        return mock(SocialIdentityProviderService.class);
    }

    @Bean
    public TagService tagService() {
        return mock(TagService.class);
    }

    @Bean
    public MediaService mediaService() {
        return mock(MediaService.class);
    }

    @Bean
    public ParameterService parameterService() {
        return mock(ParameterService.class);
    }

    @Bean
    public ApiMetadataService metadataService() {
        return mock(ApiMetadataService.class);
    }

    @Bean
    public PlanService planService() {
        return mock(PlanService.class);
    }

    @Bean
    public PlanSearchService planSearchService() {
        return mock(PlanSearchService.class);
    }

    /**
     * Required by API Product plans core use cases (created by UsecaseSpringConfiguration).
     * Portal resource tests don't need real implementation, so a mock is enough.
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
    public SubscriptionService subscriptionService() {
        return mock(SubscriptionService.class);
    }

    @Bean
    public SubscriptionSearchQueryService subscriptionSearchQueryService() {
        return new SubscriptionSearchQueryServiceInMemory();
    }

    @Bean
    public EntrypointService entrypointService() {
        return mock(EntrypointService.class);
    }

    @Bean
    public ApiKeyService apiKeyService() {
        return mock(ApiKeyService.class);
    }

    @Bean
    public AnalyticsService analyticsService() {
        return mock(AnalyticsService.class);
    }

    @Bean
    public PortalNotificationConfigService portalNotificationConfigService() {
        return mock(PortalNotificationConfigService.class);
    }

    @Bean
    public PortalNotificationService portalNotificationService() {
        return mock(PortalNotificationService.class);
    }

    @Bean
    public GenericNotificationConfigService genericNotificationConfigService() {
        return mock(GenericNotificationConfigService.class);
    }

    @Bean
    public CategoryService categoryService() {
        return mock(CategoryService.class);
    }

    @Bean
    public ApiCategoryService apiCategoryService() {
        return mock(ApiCategoryService.class);
    }

    @Bean
    public TicketService ticketService() {
        return mock(TicketService.class);
    }

    @Bean
    public ConfigService configService() {
        return mock(ConfigService.class);
    }

    @Bean
    public DashboardService dashboardService() {
        return mock(DashboardService.class);
    }

    @Bean
    public DashboardMapper dashboardMapper() {
        return new DashboardMapper();
    }

    @Bean
    public ApiMapper apiMapper() {
        return mock(ApiMapper.class);
    }

    @Bean
    public PageMapper pageMapper() {
        return mock(PageMapper.class);
    }

    @Bean
    public PlanMapper planMapper() {
        return mock(PlanMapper.class);
    }

    @Bean
    public RatingMapper ratingMapper() {
        return mock(RatingMapper.class);
    }

    @Bean
    public SubscriptionMapper subscriptionMapper() {
        return mock(SubscriptionMapper.class);
    }

    @Bean
    public KeyMapper keyMapper() {
        return mock(KeyMapper.class);
    }

    @Bean
    public ApplicationMapper applicationMapper() {
        return mock(ApplicationMapper.class);
    }

    @Bean
    public MemberMapper memberMapper() {
        return mock(MemberMapper.class);
    }

    @Bean
    public UserMapper userMapper() {
        return mock(UserMapper.class);
    }

    @Bean
    public io.gravitee.rest.api.portal.rest.mapper.FinalizeRegistrationMapper finalizeRegistrationMapper() {
        return new io.gravitee.rest.api.portal.rest.mapper.FinalizeRegistrationMapper();
    }

    @Bean
    @org.springframework.context.annotation.Primary
    public io.gravitee.apim.core.invitation.use_case.AcceptUserInvitationUseCase primaryAcceptUserInvitationUseCase() {
        return mock(io.gravitee.apim.core.invitation.use_case.AcceptUserInvitationUseCase.class);
    }

    @Bean
    public AnalyticsMapper analyticsMapper() {
        return mock(AnalyticsMapper.class);
    }

    @Bean
    public PortalNotificationMapper portalNotificationMapper() {
        return mock(PortalNotificationMapper.class);
    }

    @Bean
    public io.gravitee.rest.api.portal.rest.mapper.CategoryMapper categoryMapper() {
        return mock(CategoryMapper.class);
    }

    @Bean
    public TicketMapper ticketMapper() {
        return mock(TicketMapper.class);
    }

    @Bean
    public ConfigurationMapper configMapper() {
        return mock(ConfigurationMapper.class);
    }

    @Bean
    public IdentityProviderMapper identityProviderMapper() {
        return mock(IdentityProviderMapper.class);
    }

    @Bean
    public HealthCheckService healthCheckService() {
        return mock(HealthCheckService.class);
    }

    @Bean
    public IdentityService identityService() {
        return mock(IdentityService.class);
    }

    @Bean
    public FilteringService filteringService() {
        return mock(FilteringService.class);
    }

    @Bean
    public ApplicationMetadataService applicationMetadataService() {
        return mock(ApplicationMetadataService.class);
    }

    @Bean
    public ReferenceMetadataMapper referenceMetadataMapper() {
        return mock(ReferenceMetadataMapper.class);
    }

    @Bean
    public CustomUserFieldService customUserFieldService() {
        return mock(CustomUserFieldService.class);
    }

    @Bean
    public IdentityProviderActivationService identityProviderActivationService() {
        return mock(IdentityProviderActivationService.class);
    }

    @Bean
    public AuthoritiesProvider authoritiesProvider() {
        return mock(AuthoritiesProvider.class);
    }

    @Bean
    public UserAccessGuard userAccessGuard() {
        return mock(UserAccessGuard.class);
    }

    @Bean
    public EnvironmentService environmentService() {
        return mock(EnvironmentService.class);
    }

    @Bean
    public AccessControlService accessControlService() {
        return mock(AccessControlService.class);
    }

    @Bean
    public ThemeService themeService() {
        return mock(ThemeService.class);
    }

    @Bean
    public ThemeMapper themeMapper() {
        return mock(ThemeMapper.class);
    }

    @Bean
    public ObjectMapper objectMapper() {
        return new GraviteeMapper();
    }

    @Bean
    public ApiV4Deserializer apiV4Deserializer() {
        return new V4PatchNotSupportedDeserializer();
    }

    @Bean
    public PlanFlowsConverter planFlowsDeserializer() {
        return new PlanFlowsPatchNotSupportedDeserializer();
    }

    @Bean
    public CategoryDomainService categoryDomainService() {
        return mock(CategoryDomainService.class);
    }

    @Bean
    public InstallationAccessQueryService installationAccessService() {
        return mock(InstallationAccessQueryService.class);
    }

    @Bean
    public VerifyApiPathDomainService verifyApiPathDomainService(
        ApiQueryService apiQueryService,
        InstallationAccessQueryService installationAccessQueryService,
        PermissionDomainService permissionDomainService
    ) {
        return new VerifyApiPathDomainService(
            apiQueryService,
            installationAccessQueryService,
            new ApiHostValidatorDomainServiceImpl(),
            new io.gravitee.apim.core.api.domain_service.ApiPathIndex(),
            permissionDomainService
        );
    }

    @Bean
    public CloseSubscriptionDomainService closeSubscriptionDomainService() {
        return mock(CloseSubscriptionDomainService.class);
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
    public ParametersDomainService parametersDomainService() {
        return mock(ParametersDomainService.class);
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
    public ApiPolicyValidatorDomainService apiPolicyValidatorDomainService() {
        return mock(ApiPolicyValidatorDomainService.class);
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
    public ApiMetadataDecoderDomainService apiMetadataDecoderDomainService() {
        return mock(ApiMetadataDecoderDomainService.class);
    }

    @Bean
    public ApiMetadataQueryService apiMetadataQueryService() {
        return mock(ApiMetadataQueryService.class);
    }

    @Bean
    public ValidateApiDomainService validateApiDomainService() {
        return mock(ValidateApiDomainService.class);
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
    public CreateSharedPolicyGroupUseCase createSharedPolicyGroupUseCase() {
        return mock(CreateSharedPolicyGroupUseCase.class);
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
    public DeleteSharedPolicyGroupUseCase deleteSharedPolicyGroupUseCase() {
        return mock(DeleteSharedPolicyGroupUseCase.class);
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
    public CRDMembersDomainServiceInMemory crdMembersDomainService() {
        return new CRDMembersDomainServiceInMemory();
    }

    @Bean
    public ApplicationCrudServiceInMemory applicationCrudService() {
        return new ApplicationCrudServiceInMemory();
    }

    @Bean
    public ApplicationRepository applicationRepository() {
        return mock(ApplicationRepository.class);
    }

    @Bean
    public ValidateApplicationMetadataDomainService validateApplicationMetadataDomainService(
        ApplicationMetadataQueryServiceInMemory applicationMetadataQueryService
    ) {
        return new ValidateApplicationMetadataDomainServiceImpl(new MetadataServiceImpl(), applicationMetadataQueryService);
    }

    @Bean
    public ValidateApplicationSettingsDomainService validateApplicationSettingsDomainService(
        ApplicationRepository applicationRepository,
        ApplicationTypeService applicationTypeService,
        ParameterService parameterService,
        ClientCertificateValidationDomainService clientCertificateValidationDomainService,
        ClientCertificateCrudService clientCertificateCrudService,
        ApplicationService applicationService,
        FederatedMtlsCertificateRulesDomainService federatedMtlsCertificateRulesDomainService
    ) {
        return new ValidateApplicationSettingsDomainServiceImpl(
            applicationRepository,
            applicationTypeService,
            parameterService,
            clientCertificateValidationDomainService,
            clientCertificateCrudService,
            applicationService,
            federatedMtlsCertificateRulesDomainService
        );
    }

    @Bean
    public FederatedMtlsCertificateRulesDomainService federatedMtlsCertificateRulesDomainService() {
        return mock(FederatedMtlsCertificateRulesDomainService.class);
    }

    @Bean
    public DeletionWarningDomainService deletionWarningDomainService() {
        return mock(DeletionWarningDomainService.class);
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
        return new ValidatePageSourceDomainServiceImpl(new ObjectMapper(), mock(Vertx.class));
    }

    @Bean
    public PermissionDomainService permissionDomainService(MembershipService membershipService, PermissionService permissionService) {
        return new PermissionDomainServiceLegacyWrapper(membershipService, permissionService);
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
    public ImportSubscriptionCRDUseCase importSubscriptionSpecUseCase(
        SubscriptionCRDDomainService subscriptionSpecDomainService,
        ValidateSubscriptionCRDDomainService validateSubscriptionCRDDomainService
    ) {
        return new ImportSubscriptionCRDUseCase(subscriptionSpecDomainService, validateSubscriptionCRDDomainService);
    }

    @Bean
    public DeleteSubscriptionSpecUseCase deleteSubscriptionSpecUseCase(SubscriptionCRDDomainService subscriptionCRDDomainService) {
        return new DeleteSubscriptionSpecUseCase(subscriptionCRDDomainService);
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
    public SharedPolicyGroupCrudService sharedPolicyGroupCrudService() {
        return new SharedPolicyGroupCrudServiceInMemory();
    }

    @Bean
    public DataEncryptor dataEncryptor() {
        return mock(DataEncryptor.class);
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
    public ImportGroupCRDUseCase importGroupCRDUseCase(
        ValidateGroupCRDDomainService validateGroupCRDDomainService,
        GroupQueryService groupQueryService,
        GroupCrudService groupCrudService,
        CRDMembersDomainService crdMembersDomainService
    ) {
        return new ImportGroupCRDUseCase(validateGroupCRDDomainService, groupQueryService, groupCrudService, crdMembersDomainService);
    }

    @Bean
    public EndpointConnectorPluginService endpointConnectorPluginService() {
        return mock(EndpointConnectorPluginService.class);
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
        return new OpenApiContentTransformerImpl();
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
    public TransferApiProductOwnershipUseCase transferApiProductOwnershipUseCase() {
        return mock(TransferApiProductOwnershipUseCase.class);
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
    public ListPortalNavigationItemsUseCase listPortalNavigationItemsUseCase(
        PortalNavigationAccessDomainService portalNavigationAccessDomainService,
        PortalNavigationItemsQueryService portalNavigationItemsQueryService,
        PortalNavigationApiVisibilityDomainService portalNavigationApiVisibilityDomainService,
        PortalNavigationApiProductVisibilityDomainService portalNavigationApiProductVisibilityDomainService,
        ApiPortalSearchQueryService apiPortalSearchQueryService,
        PortalNavigationItemCrudService portalNavigationItemCrudService
    ) {
        return new ListPortalNavigationItemsUseCase(
            portalNavigationAccessDomainService,
            new PortalNavigationItemReadDomainService(
                portalNavigationItemsQueryService,
                List.of(portalNavigationApiVisibilityDomainService, portalNavigationApiProductVisibilityDomainService),
                new PortalNavigationItemSourceDomainServiceInMemory(),
                apiPortalSearchQueryService,
                new ApiOwnedNavigationDomainService(portalNavigationItemsQueryService, portalNavigationItemCrudService),
                new PortalNavigationItemRenderingDomainService(portalNavigationItemsQueryService),
                mock(PortalNavigationAccessDomainService.class)
            )
        );
    }

    @Bean
    public ApiPortalSearchQueryServiceInMemory apiPortalSearchQueryService() {
        return new ApiPortalSearchQueryServiceInMemory();
    }

    @Bean
    public MembershipQueryServiceInMemory membershipQueryService() {
        return new MembershipQueryServiceInMemory();
    }

    @Bean
    public SubscriptionQueryServiceInMemory subscriptionQueryService() {
        return new SubscriptionQueryServiceInMemory();
    }

    @Bean
    public ApiPortalMembershipDomainService apiPortalMembershipDomainService(
        MembershipQueryService membershipQueryService,
        SubscriptionQueryService subscriptionQueryService,
        ApiQueryService apiQueryService
    ) {
        return new ApiPortalMembershipDomainService(membershipQueryService, subscriptionQueryService, apiQueryService);
    }

    @Bean
    public PortalNavigationApiVisibilityDomainService portalNavigationApiVisibilityDomainService(
        PortalNavigationItemsQueryService portalNavigationItemsQueryService,
        ApiPortalMembershipDomainService apiPortalMembershipDomainService
    ) {
        return new PortalNavigationApiVisibilityDomainService(portalNavigationItemsQueryService, apiPortalMembershipDomainService);
    }

    @Bean
    public ApiProductAccessibleIdsDomainService apiProductAccessibleIdsDomainService(
        ApiProductQueryService apiProductQueryService,
        MembershipQueryService membershipQueryService
    ) {
        return new ApiProductAccessibleIdsDomainService(apiProductQueryService, membershipQueryService);
    }

    @Bean
    public PortalNavigationApiProductVisibilityDomainService portalNavigationApiProductVisibilityDomainService(
        PortalNavigationItemsQueryService portalNavigationItemsQueryService,
        ApiProductAccessibleIdsDomainService apiProductAccessibleIdsDomainService
    ) {
        return new PortalNavigationApiProductVisibilityDomainService(
            portalNavigationItemsQueryService,
            apiProductAccessibleIdsDomainService
        );
    }

    @Bean
    public PortalCatalogNavigationVisibilityDomainService portalCatalogNavigationVisibilityDomainService(
        PortalNavigationApiProductVisibilityDomainService portalNavigationApiProductVisibilityDomainService
    ) {
        return new PortalCatalogNavigationVisibilityDomainService(portalNavigationApiProductVisibilityDomainService);
    }

    @Bean
    public CheckTypoToleranceDomainService checkTypoToleranceDomainService(ParametersQueryServiceInMemory parametersQueryService) {
        return new CheckTypoToleranceDomainService(parametersQueryService);
    }

    @Bean
    public GetVisiblePortalNavigationApisUseCase getVisiblePortalNavigationApisUseCase(
        PortalNavigationAccessDomainService portalNavigationAccessDomainService,
        PortalNavigationApiVisibilityDomainService portalNavigationApiVisibilityDomainService,
        ApiPortalSearchQueryServiceInMemory apiPortalSearchQueryService,
        CheckTypoToleranceDomainService checkTypoToleranceDomainService
    ) {
        return new GetVisiblePortalNavigationApisUseCase(
            portalNavigationAccessDomainService,
            portalNavigationApiVisibilityDomainService,
            apiPortalSearchQueryService,
            checkTypoToleranceDomainService
        );
    }

    @Bean
    public GetVisiblePortalCatalogItemsUseCase getVisiblePortalCatalogItemsUseCase(
        PortalNavigationAccessDomainService portalNavigationAccessDomainService,
        PortalNavigationItemsQueryService portalNavigationItemsQueryService,
        PortalNavigationApiVisibilityDomainService portalNavigationApiVisibilityDomainService,
        PortalNavigationApiProductVisibilityDomainService portalNavigationApiProductVisibilityDomainService,
        PortalCatalogNavigationVisibilityDomainService portalCatalogNavigationVisibilityDomainService,
        ApiPortalSearchQueryServiceInMemory apiPortalSearchQueryService,
        ApiQueryService apiQueryService,
        ApiProductQueryService apiProductQueryService,
        CheckTypoToleranceDomainService checkTypoToleranceDomainService
    ) {
        return new GetVisiblePortalCatalogItemsUseCase(
            portalNavigationAccessDomainService,
            portalNavigationItemsQueryService,
            portalNavigationApiVisibilityDomainService,
            portalNavigationApiProductVisibilityDomainService,
            portalCatalogNavigationVisibilityDomainService,
            apiPortalSearchQueryService,
            apiQueryService,
            apiProductQueryService,
            checkTypoToleranceDomainService
        );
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
    public CreateSubscriptionUseCase createSubscriptionUseCase() {
        return mock(CreateSubscriptionUseCase.class);
    }

    @Bean
    public SearchPortalSubscriptionsUseCase searchPortalSubscriptionsUseCase() {
        return mock(SearchPortalSubscriptionsUseCase.class);
    }

    @Bean
    public GetPortalApiProductSubscriptionDetailsUseCase getPortalApiProductSubscriptionDetailsUseCase() {
        return mock(GetPortalApiProductSubscriptionDetailsUseCase.class);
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
    public GetFederatedSubscriptionAccessUseCase getFederatedSubscriptionAccessUseCase() {
        return mock(GetFederatedSubscriptionAccessUseCase.class);
    }

    @Bean
    public UserContextLoader userContextLoader() {
        return mock(UserContextLoader.class);
    }

    @Bean
    public AnalyticsQueryContextLoaderResolver analyticsQueryContextLoader() {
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
    public ListDashboardsUseCase listDashboardsUseCase() {
        return mock(ListDashboardsUseCase.class);
    }

    @Bean
    public GetDashboardUseCase getDashboardUseCase() {
        return mock(GetDashboardUseCase.class);
    }

    @Bean
    public ComputeMeasuresUseCase computeMeasuresUseCase() {
        return mock(ComputeMeasuresUseCase.class);
    }

    @Bean
    public ComputeFacetsUseCase computeFacetsUseCase() {
        return mock(ComputeFacetsUseCase.class);
    }

    @Bean
    public ComputeTimeSeriesUseCase computeTimeSeriesUseCase() {
        return mock(ComputeTimeSeriesUseCase.class);
    }

    @Bean
    MtlsSubscriptionSyncDomainService mtlsSubscriptionSyncDomainService() {
        return mock(MtlsSubscriptionSyncDomainService.class);
    }

    @Bean
    ClientCertificateDomainService clientCertificateDomainService() {
        return mock(ClientCertificateDomainService.class);
    }

    @Bean
    public ClientCertificateCrudService clientCertificateCrudService() {
        return mock(ClientCertificateCrudService.class);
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
    public ClientCertificateValidationDomainService clientCertificateValidationDomainService() {
        return mock(ClientCertificateValidationDomainService.class);
    }

    @Bean
    public SearchUsersUseCase searchUsersUseCase() {
        return mock(SearchUsersUseCase.class);
    }

    @Bean
    public GetClientCertificatesUseCase getClientCertificatesUseCase() {
        return mock(GetClientCertificatesUseCase.class);
    }

    @Bean
    public GetClientCertificateUseCase getClientCertificateUseCase() {
        return mock(GetClientCertificateUseCase.class);
    }

    @Bean
    public CreateClientCertificateUseCase createClientCertificateUseCase() {
        return mock(CreateClientCertificateUseCase.class);
    }

    @Bean
    public UpdateClientCertificateUseCase updateClientCertificateUseCase() {
        return mock(UpdateClientCertificateUseCase.class);
    }

    @Bean
    public DeleteClientCertificateUseCase deleteClientCertificateUseCase() {
        return mock(DeleteClientCertificateUseCase.class);
    }

    @Bean
    public ValidateClientCertificateUseCase validateClientCertificateUseCase() {
        return mock(ValidateClientCertificateUseCase.class);
    }

    @Bean
    public GetLatestClientCertificateUseCase getLatestClientCertificateUseCase() {
        return mock(GetLatestClientCertificateUseCase.class);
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
    SubscriptionFormSchemaGenerator subscriptionFormSchemaGenerator() {
        return new SubscriptionFormSchemaGeneratorImpl();
    }

    @Bean
    public DictionaryAutomationDomainService dictionaryAutomationDomainService() {
        return mock(DictionaryAutomationDomainService.class);
    }

    @Bean
    public io.gravitee.apim.core.log.crud_service.NativeApiLogCrudService nativeApiLogCrudService() {
        return mock(io.gravitee.apim.core.log.crud_service.NativeApiLogCrudService.class);
    }

    private static class V4PatchNotSupportedDeserializer implements ApiV4Deserializer {

        private static final String MESSAGE = "v4 PATCH is served only by management-v2 REST API";

        @Override
        public JsonNode toCurrentStateNode(Api api) {
            throw new UnsupportedOperationException(MESSAGE);
        }

        @Override
        public ApiV4Fields fromPatchedNode(JsonNode patchedNode) {
            throw new UnsupportedOperationException(MESSAGE);
        }
    }

    private static class PlanFlowsPatchNotSupportedDeserializer implements PlanFlowsConverter {

        private static final String MESSAGE = "plan flows PATCH is served only by management-v2 REST API";

        @Override
        public JsonNode toCurrentFlowsNode(List<Flow> flows) {
            throw new UnsupportedOperationException(MESSAGE);
        }

        @Override
        public List<Flow> fromPatchedFlowsNode(JsonNode flowsNode) {
            throw new UnsupportedOperationException(MESSAGE);
        }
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
