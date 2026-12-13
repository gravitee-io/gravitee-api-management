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
package io.gravitee.rest.api.management.v2.rest.spring;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import fakes.spring.FakeConfiguration;
import fixtures.core.model.LicenseFixtures;
import inmemory.ApiCRDExportDomainServiceInMemory;
import inmemory.ApiCrudServiceInMemory;
import inmemory.ApiExposedEntrypointDomainServiceInMemory;
import inmemory.ApiQueryServiceInMemory;
import inmemory.ApplicationCrudServiceInMemory;
import inmemory.ApplicationMetadataQueryServiceInMemory;
import inmemory.CRDMembersDomainServiceInMemory;
import inmemory.CategoryQueryServiceInMemory;
import inmemory.EnvironmentCrudServiceInMemory;
import inmemory.GroupCrudServiceInMemory;
import inmemory.GroupQueryServiceInMemory;
import inmemory.InstallationAccessQueryServiceInMemory;
import inmemory.KafkaPortRangeCrudServiceInMemory;
import inmemory.MembershipQueryServiceInMemory;
import inmemory.NavigationPortalDomainServiceInMemory;
import inmemory.NewtAIProviderInMemory;
import inmemory.PageCrudServiceInMemory;
import inmemory.PageSourceDomainServiceInMemory;
import inmemory.ParametersQueryServiceInMemory;
import inmemory.PortalCrudServiceInMemory;
import inmemory.PortalNavigationItemSourceDomainServiceInMemory;
import inmemory.PortalNavigationManifestParserInMemory;
import inmemory.RoleQueryServiceInMemory;
import inmemory.SharedPolicyGroupCrudServiceInMemory;
import inmemory.UserCrudServiceInMemory;
import inmemory.UserDomainServiceInMemory;
import inmemory.spring.InMemoryConfiguration;
import io.gravitee.apim.core.analytics.domain_service.AiWorkspaceAnalyticsApisDomainService;
import io.gravitee.apim.core.analytics_engine.domain_service.AnalyticsQueryContextLoaderResolver;
import io.gravitee.apim.core.analytics_engine.domain_service.AnalyticsQueryValidator;
import io.gravitee.apim.core.analytics_engine.domain_service.BucketNamesPostProcessor;
import io.gravitee.apim.core.analytics_engine.domain_service.EndUserDisplaySettingDomainService;
import io.gravitee.apim.core.analytics_engine.domain_service.FilterValueNameResolver;
import io.gravitee.apim.core.analytics_engine.domain_service.QueryFilterTransformer;
import io.gravitee.apim.core.analytics_engine.domain_service.UnitEnrichmentPostProcessor;
import io.gravitee.apim.core.analytics_engine.query_service.AnalyticsDefinitionQueryService;
import io.gravitee.apim.core.analytics_engine.query_service.FilterValuesQueryService;
import io.gravitee.apim.core.analytics_engine.service_provider.AnalyticsQueryContextProvider;
import io.gravitee.apim.core.analytics_engine.use_case.GetAnalyticsFilterDefinitionsUseCase;
import io.gravitee.apim.core.analytics_engine.use_case.GetApiMetricSpecUseCase;
import io.gravitee.apim.core.analytics_engine.use_case.GetApiSpecUseCase;
import io.gravitee.apim.core.analytics_engine.use_case.GetFilterValuesUseCase;
import io.gravitee.apim.core.analytics_engine.use_case.GetMetricFacetSpecUseCase;
import io.gravitee.apim.core.analytics_engine.use_case.GetMetricFilterSpecUseCase;
import io.gravitee.apim.core.analytics_engine.use_case.ResolveFilterLabelsUseCase;
import io.gravitee.apim.core.api.crud_service.ApiCrudService;
import io.gravitee.apim.core.api.domain_service.ApiCRDTargetDomainService;
import io.gravitee.apim.core.api.domain_service.ApiExportDomainService;
import io.gravitee.apim.core.api.domain_service.ApiFolderConflictsDomainService;
import io.gravitee.apim.core.api.domain_service.ApiImportDomainService;
import io.gravitee.apim.core.api.domain_service.ApiMetadataDecoderDomainService;
import io.gravitee.apim.core.api.domain_service.ApiMetadataDomainService;
import io.gravitee.apim.core.api.domain_service.ApiStateDomainService;
import io.gravitee.apim.core.api.domain_service.CategoryDomainService;
import io.gravitee.apim.core.api.domain_service.CreateApiDomainService;
import io.gravitee.apim.core.api.domain_service.FetchApiDefinitionFromUrlDomainService;
import io.gravitee.apim.core.api.domain_service.OAIDomainService;
import io.gravitee.apim.core.api.domain_service.UpdateApiDomainService;
import io.gravitee.apim.core.api.domain_service.ValidateApiCRDDomainService;
import io.gravitee.apim.core.api.domain_service.ValidateApiDomainService;
import io.gravitee.apim.core.api.domain_service.ValidateHealthCheckScheduleDomainService;
import io.gravitee.apim.core.api.domain_service.VerifyApiHostsDomainService;
import io.gravitee.apim.core.api.domain_service.VerifyApiPathDomainService;
import io.gravitee.apim.core.api.domain_service.WsdlParserDomainService;
import io.gravitee.apim.core.api.domain_service.property.PropertyDomainService;
import io.gravitee.apim.core.api.query_service.ApiEventQueryService;
import io.gravitee.apim.core.api.query_service.ApiPortalSearchQueryService;
import io.gravitee.apim.core.api.query_service.ApiQueryService;
import io.gravitee.apim.core.api.service_provider.ApiTemplateModelProvider;
import io.gravitee.apim.core.api.use_case.ExportApiUseCase;
import io.gravitee.apim.core.api.use_case.GetApiDefinitionUseCase;
import io.gravitee.apim.core.api.use_case.GetExposedEntrypointsUseCase;
import io.gravitee.apim.core.api.use_case.ImportApiDefinitionFromUrlUseCase;
import io.gravitee.apim.core.api.use_case.ImportApiDefinitionUseCase;
import io.gravitee.apim.core.api.use_case.ImportApiPathMappingsUseCase;
import io.gravitee.apim.core.api.use_case.OAIToUpdateApiUseCase;
import io.gravitee.apim.core.api.use_case.PatchApiUseCase.ApiV4Deserializer;
import io.gravitee.apim.core.api.use_case.RollbackApiUseCase;
import io.gravitee.apim.core.api.use_case.UpdateApiDefinitionFromImportUseCase;
import io.gravitee.apim.core.api.use_case.UpdateApiGroupsUseCase;
import io.gravitee.apim.core.api.use_case.ValidateApiCRDUseCase;
import io.gravitee.apim.core.api.use_case.WsdlToImportApiUseCase;
import io.gravitee.apim.core.api.use_case.WsdlToUpdateApiUseCase;
import io.gravitee.apim.core.api_key.domain_service.ReconcileApiKeysDomainService;
import io.gravitee.apim.core.api_product.domain_service.ApiProductTagsValidationDomainService;
import io.gravitee.apim.core.api_product.use_case.CreateApiProductUseCase;
import io.gravitee.apim.core.api_product.use_case.DeleteApiProductUseCase;
import io.gravitee.apim.core.api_product.use_case.DeployApiProductUseCase;
import io.gravitee.apim.core.api_product.use_case.GetApiProductApisUseCase;
import io.gravitee.apim.core.api_product.use_case.GetApiProductFlowsUseCase;
import io.gravitee.apim.core.api_product.use_case.GetApiProductsUseCase;
import io.gravitee.apim.core.api_product.use_case.SearchApiProductsUseCase;
import io.gravitee.apim.core.api_product.use_case.TransferApiProductOwnershipUseCase;
import io.gravitee.apim.core.api_product.use_case.UpdateApiProductFlowsUseCase;
import io.gravitee.apim.core.api_product.use_case.UpdateApiProductUseCase;
import io.gravitee.apim.core.api_product.use_case.VerifyApiProductDeployUseCase;
import io.gravitee.apim.core.api_product.use_case.VerifyApiProductExistsUseCase;
import io.gravitee.apim.core.api_product.use_case.VerifyApiProductNameUseCase;
import io.gravitee.apim.core.api_product.use_case.members.AddApiProductMemberUseCase;
import io.gravitee.apim.core.api_product.use_case.members.DeleteApiProductMemberUseCase;
import io.gravitee.apim.core.api_product.use_case.members.GetApiProductMembersUseCase;
import io.gravitee.apim.core.api_product.use_case.members.UpdateApiProductMemberUseCase;
import io.gravitee.apim.core.apim.service_provider.ApimProductInfo;
import io.gravitee.apim.core.application.domain_service.ValidateApplicationCRDDomainService;
import io.gravitee.apim.core.application.domain_service.ValidateApplicationMetadataDomainService;
import io.gravitee.apim.core.application.domain_service.ValidateApplicationSettingsDomainService;
import io.gravitee.apim.core.application.use_case.ValidateApplicationCRDUseCase;
import io.gravitee.apim.core.application_certificate.crud_service.ClientCertificateCrudService;
import io.gravitee.apim.core.application_certificate.domain_service.CertificateSigningRequestValidationDomainService;
import io.gravitee.apim.core.application_certificate.domain_service.ClientCertificateDomainService;
import io.gravitee.apim.core.application_certificate.domain_service.ClientCertificateValidationDomainService;
import io.gravitee.apim.core.application_certificate.domain_service.FederatedMtlsCertificateRulesDomainService;
import io.gravitee.apim.core.application_certificate.domain_service.MtlsSubscriptionSyncDomainService;
import io.gravitee.apim.core.audit.domain_service.SearchAuditDomainService;
import io.gravitee.apim.core.audit.query_service.AuditMetadataQueryService;
import io.gravitee.apim.core.audit.query_service.AuditQueryService;
import io.gravitee.apim.core.category.domain_service.ValidateCategoryIdsDomainService;
import io.gravitee.apim.core.cluster.domain_service.ClusterBindingPermissionDomainService;
import io.gravitee.apim.core.cluster.domain_service.ClusterConfigurationSchemaService;
import io.gravitee.apim.core.cluster.domain_service.ValidateApiClusterBindingService;
import io.gravitee.apim.core.cluster.domain_service.ValidateKafkaClusterBindingDomainService;
import io.gravitee.apim.core.cluster.use_case.CountClustersByLifecycleStateUseCase;
import io.gravitee.apim.core.cluster.use_case.CreateClusterUseCase;
import io.gravitee.apim.core.cluster.use_case.DeleteClusterUseCase;
import io.gravitee.apim.core.cluster.use_case.DeployClusterUseCase;
import io.gravitee.apim.core.cluster.use_case.GetClusterApisUseCase;
import io.gravitee.apim.core.cluster.use_case.GetClusterStartedApisUseCase;
import io.gravitee.apim.core.cluster.use_case.GetClusterUseCase;
import io.gravitee.apim.core.cluster.use_case.GetDeployedClustersUseCase;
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
import io.gravitee.apim.core.documentation.crud_service.PageCrudService;
import io.gravitee.apim.core.documentation.domain_service.DocumentationValidationDomainService;
import io.gravitee.apim.core.documentation.domain_service.ValidatePageAccessControlsDomainService;
import io.gravitee.apim.core.documentation.domain_service.ValidatePageSourceDomainService;
import io.gravitee.apim.core.documentation.domain_service.ValidatePagesDomainService;
import io.gravitee.apim.core.environment.domain_service.ValidateEnvironmentInOrganizationDomainService;
import io.gravitee.apim.core.environment.service_provider.EnvironmentTemplateModelProvider;
import io.gravitee.apim.core.flow.domain_service.FlowValidationDomainService;
import io.gravitee.apim.core.gravitee_markdown.GraviteeMarkdownValidator;
import io.gravitee.apim.core.group.crud_service.GroupCrudService;
import io.gravitee.apim.core.group.domain_service.ValidateGroupCRDDomainService;
import io.gravitee.apim.core.group.domain_service.ValidateGroupsDomainService;
import io.gravitee.apim.core.group.query_service.GroupQueryService;
import io.gravitee.apim.core.group.use_case.ImportGroupCRDUseCase;
import io.gravitee.apim.core.invitation.crud_service.InvitationCrudService;
import io.gravitee.apim.core.invitation.domain_service.AcceptInvitationDomainService;
import io.gravitee.apim.core.invitation.domain_service.ApplicationInvitationNotificationDomainService;
import io.gravitee.apim.core.invitation.query_service.InvitationQueryService;
import io.gravitee.apim.core.json.JsonSchemaChecker;
import io.gravitee.apim.core.json_patch.domain_service.JsonMergePatchService;
import io.gravitee.apim.core.json_patch.domain_service.JsonPatchDomainService;
import io.gravitee.apim.core.json_patch.domain_service.JsonPatchService;
import io.gravitee.apim.core.license.crud_service.LicenseCrudService;
import io.gravitee.apim.core.license.domain_service.GraviteeLicenseDomainService;
import io.gravitee.apim.core.license.domain_service.LicenseDomainService;
import io.gravitee.apim.core.log.crud_service.NativeApiLogCrudService;
import io.gravitee.apim.core.logs_engine.domain_service.LogNamesPostProcessor;
import io.gravitee.apim.core.member.domain_service.CRDMembersDomainService;
import io.gravitee.apim.core.member.domain_service.ValidateCRDMembersDomainService;
import io.gravitee.apim.core.membership.domain_service.ApiPrimaryOwnerDomainService;
import io.gravitee.apim.core.membership.domain_service.ApiPrimaryOwnerFactory;
import io.gravitee.apim.core.membership.domain_service.ApplicationPrimaryOwnerDomainService;
import io.gravitee.apim.core.membership.domain_service.MembershipDomainService;
import io.gravitee.apim.core.membership.domain_service.SearchApplicationMembersDomainService;
import io.gravitee.apim.core.newtai.service_provider.NewtAIProvider;
import io.gravitee.apim.core.notification.crud_service.NotificationConfigCrudService;
import io.gravitee.apim.core.notification.domain_service.ValidatePortalNotificationDomainService;
import io.gravitee.apim.core.open_api.OpenApiValidator;
import io.gravitee.apim.core.parameters.domain_service.ParameterGuards;
import io.gravitee.apim.core.parameters.query_service.ParametersQueryService;
import io.gravitee.apim.core.permission.domain_service.PermissionDomainService;
import io.gravitee.apim.core.plan.crud_service.PlanCrudService;
import io.gravitee.apim.core.plan.domain_service.CreatePlanDomainService;
import io.gravitee.apim.core.plan.domain_service.PlanSynchronizationService;
import io.gravitee.apim.core.plan.domain_service.PlanValidatorDomainService;
import io.gravitee.apim.core.plan.domain_service.UpdatePlanDomainService;
import io.gravitee.apim.core.plan.domain_service.ValidatePlanDomainService;
import io.gravitee.apim.core.plan.domain_service.VerifyPlanPortRangesDomainService;
import io.gravitee.apim.core.plan.query_service.PlanSearchQueryService;
import io.gravitee.apim.core.plan.use_case.CreateApiProductPlanUseCase;
import io.gravitee.apim.core.plan.use_case.CreatePlanUseCase;
import io.gravitee.apim.core.plan.use_case.GetPlansUseCase;
import io.gravitee.apim.core.plan.use_case.PatchPlanUseCase.PlanFlowsConverter;
import io.gravitee.apim.core.plan.use_case.PlanOperationsUseCase;
import io.gravitee.apim.core.plan.use_case.UpdateApiProductPlanFlowsUseCase;
import io.gravitee.apim.core.plan.use_case.UpdateApiProductPlanUseCase;
import io.gravitee.apim.core.plan.use_case.UpdateFederatedPlanUseCase;
import io.gravitee.apim.core.plan.use_case.UpdatePlanUseCase;
import io.gravitee.apim.core.plugin.crud_service.PolicyPluginCrudService;
import io.gravitee.apim.core.plugin.domain_service.EndpointConnectorPluginDomainService;
import io.gravitee.apim.core.policy.domain_service.PolicyValidationDomainService;
import io.gravitee.apim.core.portal.crud_service.PortalCrudService;
import io.gravitee.apim.core.portal.domain_service.DefaultPortalDomainService;
import io.gravitee.apim.core.portal.domain_service.NavigationPortalDomainService;
import io.gravitee.apim.core.portal.domain_service.PortalAddressDomainService;
import io.gravitee.apim.core.portal.domain_service.PortalAutomationScopeDomainService;
import io.gravitee.apim.core.portal.domain_service.PortalContentOwnershipDomainService;
import io.gravitee.apim.core.portal.domain_service.PortalUrlDomainService;
import io.gravitee.apim.core.portal.domain_service.ValidatePortalDomainService;
import io.gravitee.apim.core.portal.use_case.DeleteManagedPortalUseCase;
import io.gravitee.apim.core.portal_listing.crud_service.PortalListingCrudService;
import io.gravitee.apim.core.portal_listing.domain_service.ValidatePortalListingDomainService;
import io.gravitee.apim.core.portal_page.crud_service.PortalNavigationItemCrudService;
import io.gravitee.apim.core.portal_page.crud_service.PortalPageContentCrudService;
import io.gravitee.apim.core.portal_page.domain_service.ApiOwnedNavigationDomainService;
import io.gravitee.apim.core.portal_page.domain_service.GraviteePortalPageContentValidatorService;
import io.gravitee.apim.core.portal_page.domain_service.OpenApiContentTransformer;
import io.gravitee.apim.core.portal_page.domain_service.OpenApiPortalPageContentValidatorService;
import io.gravitee.apim.core.portal_page.domain_service.PortalNavigationAccessDomainService;
import io.gravitee.apim.core.portal_page.domain_service.PortalNavigationApiProductVisibilityDomainService;
import io.gravitee.apim.core.portal_page.domain_service.PortalNavigationApiVisibilityDomainService;
import io.gravitee.apim.core.portal_page.domain_service.PortalNavigationBulkImportDomainService;
import io.gravitee.apim.core.portal_page.domain_service.PortalNavigationDefaultPageDomainService;
import io.gravitee.apim.core.portal_page.domain_service.PortalNavigationEnclosingApiDomainService;
import io.gravitee.apim.core.portal_page.domain_service.PortalNavigationItemCreationExpansionDomainService;
import io.gravitee.apim.core.portal_page.domain_service.PortalNavigationItemDomainService;
import io.gravitee.apim.core.portal_page.domain_service.PortalNavigationItemReadDomainService;
import io.gravitee.apim.core.portal_page.domain_service.PortalNavigationItemRenderingDomainService;
import io.gravitee.apim.core.portal_page.domain_service.PortalNavigationItemSourceDomainService;
import io.gravitee.apim.core.portal_page.domain_service.PortalNavigationItemValidatorService;
import io.gravitee.apim.core.portal_page.domain_service.PortalNavigationSourcedItemsDomainService;
import io.gravitee.apim.core.portal_page.domain_service.PortalPageContentValidatorService;
import io.gravitee.apim.core.portal_page.domain_service.PortalStarterContentDomainService;
import io.gravitee.apim.core.portal_page.query_service.PortalNavigationItemsQueryService;
import io.gravitee.apim.core.portal_page.query_service.PortalPageContentQueryService;
import io.gravitee.apim.core.portal_page.service_provider.PortalNavigationTemplatingService;
import io.gravitee.apim.core.portal_page.use_case.BulkCreatePortalNavigationItemUseCase;
import io.gravitee.apim.core.portal_page.use_case.CreateDefaultPortalNavigationItemsUseCase;
import io.gravitee.apim.core.portal_page.use_case.CreatePortalNavigationItemUseCase;
import io.gravitee.apim.core.portal_page.use_case.DeletePortalNavigationItemUseCase;
import io.gravitee.apim.core.portal_page.use_case.FetchPortalNavigationItemUseCase;
import io.gravitee.apim.core.portal_page.use_case.GetApiPortalNavigationItemUseCase;
import io.gravitee.apim.core.portal_page.use_case.GetPortalPageContentUseCase;
import io.gravitee.apim.core.portal_page.use_case.ImportPortalNavigationUseCase;
import io.gravitee.apim.core.portal_page.use_case.ListApiDocumentationUseCase;
import io.gravitee.apim.core.portal_page.use_case.ListApiPublishLocationsUseCase;
import io.gravitee.apim.core.portal_page.use_case.ListApiPublishPortalsUseCase;
import io.gravitee.apim.core.portal_page.use_case.ListPortalNavigationItemsForPortalUseCase;
import io.gravitee.apim.core.portal_page.use_case.PublishApiToPortalUseCase;
import io.gravitee.apim.core.portal_page.use_case.SeedDefaultPagesForPortalNavigationItemsUseCase;
import io.gravitee.apim.core.portal_page.use_case.UnpublishApiFromPortalUseCase;
import io.gravitee.apim.core.portal_page.use_case.UpdatePortalNavigationItemUseCase;
import io.gravitee.apim.core.portal_page.use_case.UpdatePortalPageContentConfigurationUseCase;
import io.gravitee.apim.core.portal_page.use_case.UpdatePortalPageContentUseCase;
import io.gravitee.apim.core.promotion.service_provider.CockpitPromotionServiceProvider;
import io.gravitee.apim.core.promotion.use_case.CreatePromotionUseCase;
import io.gravitee.apim.core.promotion.use_case.ProcessPromotionUseCase;
import io.gravitee.apim.core.resource.domain_service.ValidateResourceDomainService;
import io.gravitee.apim.core.sanitizer.HtmlSanitizer;
import io.gravitee.apim.core.secret.domain_service.SecretReferencePermissionDomainService;
import io.gravitee.apim.core.shared_policy_group.crud_service.SharedPolicyGroupCrudService;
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
import io.gravitee.apim.core.subscription.use_case.RejectSubscriptionUseCase;
import io.gravitee.apim.core.subscription.use_case.UpdateSubscriptionUseCase;
import io.gravitee.apim.core.subscription_form.domain_service.SubscriptionFormSchemaGenerator;
import io.gravitee.apim.core.user.domain_service.CreateUserDomainService;
import io.gravitee.apim.core.user.domain_service.UserContextLoader;
import io.gravitee.apim.core.user.domain_service.UserDomainService;
import io.gravitee.apim.core.user.domain_service.ValidateUserInOrganizationDomainService;
import io.gravitee.apim.core.user.service_provider.UserPasswordService;
import io.gravitee.apim.core.user.service_provider.UserPortalNotificationService;
import io.gravitee.apim.core.user.service_provider.UserRegistrationEnabledService;
import io.gravitee.apim.core.user.use_case.GetUserApiProductsUseCase;
import io.gravitee.apim.core.user.use_case.GetUserApisUseCase;
import io.gravitee.apim.core.user.use_case.GetUserApplicationsUseCase;
import io.gravitee.apim.core.user.use_case.GetUserGroupsUseCase;
import io.gravitee.apim.infra.adapter.SubscriptionAdapter;
import io.gravitee.apim.infra.adapter.SubscriptionAdapterImpl;
import io.gravitee.apim.infra.domain_service.analytics_engine.definition.AnalyticsDefinitionYAMLQueryService;
import io.gravitee.apim.infra.domain_service.analytics_engine.processors.UnitEnrichmentPostProcessorImpl;
import io.gravitee.apim.infra.domain_service.api.FetchApiDefinitionFromUrlDomainServiceImpl;
import io.gravitee.apim.infra.domain_service.application.ValidateApplicationImagesDomainServiceImpl;
import io.gravitee.apim.infra.domain_service.application.ValidateApplicationMetadataDomainServiceImpl;
import io.gravitee.apim.infra.domain_service.application.ValidateApplicationSettingsDomainServiceImpl;
import io.gravitee.apim.infra.domain_service.application_certificates.CertificateSigningRequestValidationDomainServiceImpl;
import io.gravitee.apim.infra.domain_service.documentation.ValidatePageSourceDomainServiceImpl;
import io.gravitee.apim.infra.domain_service.group.ValidateGroupCRDDomainServiceImpl;
import io.gravitee.apim.infra.domain_service.json_patch.JsonMergePatchServiceImpl;
import io.gravitee.apim.infra.domain_service.json_patch.JsonPatchServiceImpl;
import io.gravitee.apim.infra.domain_service.logs_engine.LogNamesPostProcessorImpl;
import io.gravitee.apim.infra.domain_service.permission.PermissionDomainServiceLegacyWrapper;
import io.gravitee.apim.infra.domain_service.subscription.SubscriptionCRDDomainServiceImpl;
import io.gravitee.apim.infra.json.jackson.JacksonSpringConfiguration;
import io.gravitee.apim.infra.query_service.analytics_engine.HTTPDataPlaneAnalyticsQueryService;
import io.gravitee.apim.infra.query_service.analytics_engine.MessageDataPlaneQueryService;
import io.gravitee.apim.infra.query_service.analytics_engine.NativeApiAnalyticsQueryService;
import io.gravitee.apim.infra.query_service.gateway.InstanceQueryServiceLegacyWrapper;
import io.gravitee.apim.infra.query_service.subscription.SubscriptionSearchQueryServiceImpl;
import io.gravitee.apim.infra.sanitizer.HtmlSanitizerImpl;
import io.gravitee.apim.infra.spring.UsecaseSpringConfiguration;
import io.gravitee.common.util.DataEncryptor;
import io.gravitee.definition.jackson.datatype.GraviteeMapper;
import io.gravitee.node.api.license.LicenseManager;
import io.gravitee.repository.log.v4.api.AnalyticsRepository;
import io.gravitee.repository.management.api.ApiRepository;
import io.gravitee.repository.management.api.ApplicationRepository;
import io.gravitee.repository.management.api.CustomDashboardRepository;
import io.gravitee.rest.api.management.v2.rest.adapter.PatchPlanFlowsDeserializer;
import io.gravitee.rest.api.management.v2.rest.mapper.ApiMapper;
import io.gravitee.rest.api.management.v2.rest.model.ApiV4;
import io.gravitee.rest.api.management.v2.rest.resource.environment.NewtAIRateLimiter;
import io.gravitee.rest.api.management.v2.rest.utils.SubscriptionExpandHelper;
import io.gravitee.rest.api.service.ApiDuplicatorService;
import io.gravitee.rest.api.service.ApiKeyService;
import io.gravitee.rest.api.service.ApiMetadataService;
import io.gravitee.rest.api.service.ApiService;
import io.gravitee.rest.api.service.ApplicationService;
import io.gravitee.rest.api.service.ConfigService;
import io.gravitee.rest.api.service.EnvironmentService;
import io.gravitee.rest.api.service.GenericNotificationConfigService;
import io.gravitee.rest.api.service.GroupService;
import io.gravitee.rest.api.service.HttpClientService;
import io.gravitee.rest.api.service.InstanceService;
import io.gravitee.rest.api.service.MediaService;
import io.gravitee.rest.api.service.MembershipService;
import io.gravitee.rest.api.service.OrganizationService;
import io.gravitee.rest.api.service.PageService;
import io.gravitee.rest.api.service.ParameterService;
import io.gravitee.rest.api.service.PermissionService;
import io.gravitee.rest.api.service.PortalNotificationConfigService;
import io.gravitee.rest.api.service.RoleService;
import io.gravitee.rest.api.service.SubscriptionService;
import io.gravitee.rest.api.service.UserService;
import io.gravitee.rest.api.service.WorkflowService;
import io.gravitee.rest.api.service.configuration.application.ApplicationTypeService;
import io.gravitee.rest.api.service.impl.MetadataServiceImpl;
import io.gravitee.rest.api.service.impl.configuration.application.ApplicationTypeServiceImpl;
import io.gravitee.rest.api.service.spring.ImportConfiguration;
import io.gravitee.rest.api.service.v4.ApiDuplicateService;
import io.gravitee.rest.api.service.v4.ApiLicenseService;
import io.gravitee.rest.api.service.v4.ApiProductAuthorizationService;
import io.gravitee.rest.api.service.v4.ApiWorkflowStateService;
import io.gravitee.rest.api.service.v4.EndpointConnectorPluginService;
import io.gravitee.rest.api.service.v4.EntrypointConnectorPluginService;
import io.gravitee.rest.api.service.v4.PlanSearchService;
import io.gravitee.rest.api.service.v4.PlanService;
import io.gravitee.rest.api.service.v4.PolicyPluginService;
import io.gravitee.rest.api.service.v4.impl.ApiProductAuthorizationServiceImpl;
import io.vertx.rxjava3.core.Vertx;
import java.util.List;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.context.annotation.PropertySource;
import org.springframework.mock.env.MockEnvironment;

@Configuration
@Import({ UsecaseSpringConfiguration.class, JacksonSpringConfiguration.class, InMemoryConfiguration.class, FakeConfiguration.class })
@PropertySource("classpath:/io/gravitee/rest/api/management/v2/rest/resource/jwt.properties")
public class ResourceContextConfiguration {

    @Bean
    @Primary
    public ObjectMapper objectMapper() {
        return new GraviteeMapper();
    }

    @Bean
    public ApiV4Deserializer apiV4Deserializer(ObjectMapper objectMapper) {
        return new io.gravitee.rest.api.management.v2.rest.adapter.PatchApiV4Deserializer(objectMapper);
    }

    @Bean
    public PlanFlowsConverter planFlowsDeserializer(ObjectMapper objectMapper) {
        return new PatchPlanFlowsDeserializer(objectMapper);
    }

    @Bean
    public io.gravitee.rest.api.management.v2.rest.resource.kafka_console.KafkaConsoleClient kafkaConsoleClient() {
        return mock(io.gravitee.rest.api.management.v2.rest.resource.kafka_console.KafkaConsoleClient.class);
    }

    @Bean
    public io.gravitee.rest.api.management.v2.rest.resource.api.RemoteApiDefinitionParser remoteApiDefinitionParser(
        ObjectMapper objectMapper
    ) {
        return new io.gravitee.rest.api.management.v2.rest.resource.api.RemoteApiDefinitionParser(objectMapper);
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
    public io.gravitee.apim.core.api_product.query_service.ApiProductQueryService apiProductQueryService() {
        return mock(io.gravitee.apim.core.api_product.query_service.ApiProductQueryService.class);
    }

    @Bean
    public CustomDashboardRepository customDashboardRepository() {
        return mock(CustomDashboardRepository.class);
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
    public ApiProductAuthorizationService apiProductAuthorizationService() {
        return new ApiProductAuthorizationServiceImpl();
    }

    @Bean
    public GenericNotificationConfigService genericNotificationConfigService() {
        return mock(GenericNotificationConfigService.class);
    }

    @Bean
    public MembershipService membershipService() {
        return mock(MembershipService.class);
    }

    @Bean
    public MembershipDomainService membershipDomainService() {
        return mock(MembershipDomainService.class);
    }

    @Bean
    public PortalNotificationConfigService portalNotificationConfigService() {
        return mock(PortalNotificationConfigService.class);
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

    @Bean
    public PlanSearchQueryService planSearchQueryService() {
        return mock(PlanSearchQueryService.class);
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
    public SubscriptionSearchQueryService subscriptionSearchQueryService(SubscriptionService subscriptionService) {
        return new SubscriptionSearchQueryServiceImpl(subscriptionService);
    }

    @Bean
    public SubscriptionTargetSearchQueryService subscriptionTargetSearchQueryService() {
        return mock(SubscriptionTargetSearchQueryService.class);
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
    public SubscriptionExpandHelper subscriptionExpandHelper(
        PlanSearchService planSearchService,
        ApplicationService applicationService,
        UserService userService
    ) {
        return new SubscriptionExpandHelper(planSearchService, applicationService, userService);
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
        LicenseManager mock = mock(LicenseManager.class);
        when(mock.getOrganizationLicenseOrPlatform(any())).thenReturn(LicenseFixtures.anEnterpriseLicense());
        return mock;
    }

    @Bean
    public GraviteeLicenseDomainService graviteeLicenseDomainService(LicenseManager licenseManager) {
        return new GraviteeLicenseDomainService(licenseManager);
    }

    @Bean
    public LicenseDomainService licenseDomainService(LicenseCrudService licenseCrudService, LicenseManager licenseManager) {
        return new LicenseDomainService(licenseCrudService, licenseManager);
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
    @Primary
    public UpdateApiDefinitionFromImportUseCase updateApiDefinitionUseCase() {
        return mock(UpdateApiDefinitionFromImportUseCase.class);
    }

    @Bean
    public UpdateApiGroupsUseCase updateApiGroupsUseCase() {
        return mock(UpdateApiGroupsUseCase.class);
    }

    @Bean
    public ImportApiPathMappingsUseCase importApiPathMappingsUseCase() {
        return mock(ImportApiPathMappingsUseCase.class);
    }

    @Bean
    @Primary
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
    @Primary
    public OAIToUpdateApiUseCase oaiToUpdateApiUseCase() {
        return mock(OAIToUpdateApiUseCase.class);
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
    @Primary
    public WsdlToUpdateApiUseCase wsdlToUpdateApiUseCase() {
        return mock(WsdlToUpdateApiUseCase.class);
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
    public KafkaPortRangeCrudServiceInMemory kafkaPortRangeCrudService() {
        return new KafkaPortRangeCrudServiceInMemory();
    }

    @Bean
    public ApiCRDTargetDomainService apiCRDTargetDomainService(
        ApiQueryServiceInMemory apiQueryService,
        ApiCrudServiceInMemory apiCrudService
    ) {
        return new ApiCRDTargetDomainService(apiQueryService, apiCrudService);
    }

    @Bean
    public ValidateApiCRDUseCase validateApiCRDUseCase(
        CategoryQueryServiceInMemory categoryQueryService,
        UserDomainServiceInMemory userDomainService,
        VerifyApiPathDomainService verifyApiPathDomainService,
        GroupQueryService groupQueryService,
        ValidateResourceDomainService validateResourceDomainService,
        ValidatePageSourceDomainService validatePageSourceDomainService,
        ValidatePageAccessControlsDomainService validatePageAccessControlsDomainService,
        DocumentationValidationDomainService validationDomainService,
        RoleQueryServiceInMemory roleQueryService,
        ApiQueryServiceInMemory apiQueryService,
        ParametersQueryService parametersQueryService,
        PolicyValidationDomainService policyValidationDomainService,
        PageCrudService pageCrudService,
        KafkaPortRangeCrudServiceInMemory kafkaPortRangeCrudService,
        DataEncryptor dataEncryptor,
        CRDMembersDomainServiceInMemory crdMembersDomainService,
        ValidateKafkaClusterBindingDomainService validateKafkaClusterBindingDomainService,
        ClusterBindingPermissionDomainService clusterBindingPermissionDomainService,
        ValidateApiClusterBindingService validateApiClusterBindingService,
        ApiCRDTargetDomainService apiCRDTargetDomainService,
        PlanCrudService planCrudService,
        ApiPrimaryOwnerFactory apiPrimaryOwnerFactory,
        ValidateApiDomainService validateApiDomainService,
        UpdateApiDomainService updateApiDomainService,
        FlowValidationDomainService flowValidationDomainService,
        io.gravitee.apim.core.plan.query_service.PlanQueryService planQueryService,
        ApiPrimaryOwnerDomainService apiPrimaryOwnerDomainService,
        ApiFolderConflictsDomainService apiFolderConflictsDomainService,
        io.gravitee.apim.core.api_product.query_service.ApiProductQueryService apiProductQueryService
    ) {
        ValidateGroupsDomainService groupsValidator = new ValidateGroupsDomainService(groupQueryService);
        return new ValidateApiCRDUseCase(
            new ValidateApiCRDDomainService(
                new ValidateCategoryIdsDomainService(categoryQueryService),
                verifyApiPathDomainService,
                new VerifyApiHostsDomainService(apiQueryService),
                new ValidateCRDMembersDomainService(userDomainService, roleQueryService),
                groupsValidator,
                validateResourceDomainService,
                new ValidatePagesDomainService(
                    validatePageSourceDomainService,
                    validatePageAccessControlsDomainService,
                    validationDomainService,
                    pageCrudService
                ),
                new ValidatePlanDomainService(
                    new PlanValidatorDomainService(parametersQueryService, policyValidationDomainService, pageCrudService),
                    new VerifyPlanPortRangesDomainService(kafkaPortRangeCrudService),
                    planCrudService
                ),
                new ValidatePortalNotificationDomainService(groupsValidator),
                new ValidateHealthCheckScheduleDomainService(new ObjectMapper()),
                apiCRDTargetDomainService,
                new PropertyDomainService(dataEncryptor),
                crdMembersDomainService,
                validateKafkaClusterBindingDomainService,
                clusterBindingPermissionDomainService,
                validateApiClusterBindingService,
                apiPrimaryOwnerFactory,
                validateApiDomainService,
                updateApiDomainService,
                flowValidationDomainService,
                planQueryService,
                apiPrimaryOwnerDomainService,
                apiFolderConflictsDomainService,
                apiProductQueryService
            )
        );
    }

    @Bean
    public ValidateApplicationCRDUseCase validateApplicationCRDUseCase(
        GroupQueryService groupQueryService,
        UserDomainService userDomainService,
        RoleQueryServiceInMemory roleQueryService,
        ValidateApplicationSettingsDomainService validateApplicationSettingsDomainService,
        ApplicationCrudServiceInMemory applicationCrudService,
        CRDMembersDomainServiceInMemory crdMembersDomainService,
        ValidateApplicationMetadataDomainService validateApplicationMetadataDomainService
    ) {
        return new ValidateApplicationCRDUseCase(
            new ValidateApplicationCRDDomainService(
                new ValidateGroupsDomainService(groupQueryService),
                new ValidateCRDMembersDomainService(userDomainService, roleQueryService),
                validateApplicationSettingsDomainService,
                new ValidateApplicationImagesDomainServiceImpl(),
                validateApplicationMetadataDomainService,
                applicationCrudService,
                crdMembersDomainService
            )
        );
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
    public ImportSharedPolicyGroupCRDCRDUseCase importSharedPolicyGroupCRDCRDUseCase() {
        return mock(ImportSharedPolicyGroupCRDCRDUseCase.class);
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
    public SearchApplicationMembersDomainService searchApplicationMembersDomainService() {
        return mock(SearchApplicationMembersDomainService.class);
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
    public GetExposedEntrypointsUseCase getExposedEntrypointsUseCase(
        ApiCrudServiceInMemory apiCrudServiceInMemory,
        ApiExposedEntrypointDomainServiceInMemory apiExposedEntrypointDomainServiceInMemory
    ) {
        return new GetExposedEntrypointsUseCase(apiCrudServiceInMemory, apiExposedEntrypointDomainServiceInMemory);
    }

    @Bean
    public ClusterConfigurationSchemaService clusterConfigurationSchemaService() {
        return mock(ClusterConfigurationSchemaService.class);
    }

    @Bean
    public CreateClusterUseCase createClusterUseCase() {
        return mock(CreateClusterUseCase.class);
    }

    @Bean
    public ClusterBindingPermissionDomainService clusterBindingPermissionDomainService() {
        return mock(ClusterBindingPermissionDomainService.class);
    }

    @Bean
    public SecretReferencePermissionDomainService secretReferencePermissionDomainService() {
        return mock(SecretReferencePermissionDomainService.class);
    }

    @Bean
    public ValidateKafkaClusterBindingDomainService validateKafkaClusterBindingDomainService() {
        return mock(ValidateKafkaClusterBindingDomainService.class);
    }

    @Bean
    public ValidateApiClusterBindingService validateApiClusterBindingService() {
        return mock(ValidateApiClusterBindingService.class);
    }

    @Bean
    public GetDeployedClustersUseCase getDeployedClustersUseCase() {
        return mock(GetDeployedClustersUseCase.class);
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
    public GetClusterStartedApisUseCase getClusterStartedApisUseCase() {
        return mock(GetClusterStartedApisUseCase.class);
    }

    @Bean
    public GetClusterApisUseCase getClusterApisUseCase() {
        return mock(GetClusterApisUseCase.class);
    }

    @Bean
    public SearchClusterUseCase searchClusterUseCase() {
        return mock(SearchClusterUseCase.class);
    }

    @Bean
    public CountClustersByLifecycleStateUseCase countClustersByLifecycleStateUseCase() {
        return mock(CountClustersByLifecycleStateUseCase.class);
    }

    @Bean
    public TransferClusterOwnershipUseCase transferClusterOwnershipUseCase() {
        return mock(TransferClusterOwnershipUseCase.class);
    }

    @Bean
    public NewtAIProvider newtAIProvider() {
        return new NewtAIProviderInMemory();
    }

    @Bean
    public NewtAIRateLimiter newtAIRateLimiter() {
        return new NewtAIRateLimiter();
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
    @Primary
    public CreateApiProductUseCase createApiProductUseCase() {
        return mock(CreateApiProductUseCase.class);
    }

    @Bean
    @Primary
    public GetApiProductApisUseCase getApiProductApisUseCase() {
        return mock(GetApiProductApisUseCase.class);
    }

    @Bean
    @Primary
    public GetApiProductsUseCase getApiProductsUseCase() {
        return mock(GetApiProductsUseCase.class);
    }

    @Bean
    @Primary
    public SearchApiProductsUseCase searchApiProductsUseCase() {
        return mock(SearchApiProductsUseCase.class);
    }

    @Bean
    @Primary
    public UpdateApiProductUseCase updateApiProductUseCase() {
        return mock(UpdateApiProductUseCase.class);
    }

    @Bean
    @Primary
    public GetApiProductFlowsUseCase getApiProductFlowsUseCase() {
        return mock(GetApiProductFlowsUseCase.class);
    }

    @Bean
    @Primary
    public UpdateApiProductFlowsUseCase updateApiProductFlowsUseCase() {
        return mock(UpdateApiProductFlowsUseCase.class);
    }

    @Bean
    @Primary
    public DeleteApiProductUseCase deleteApiProductUseCase() {
        return mock(DeleteApiProductUseCase.class);
    }

    @Bean
    @Primary
    public DeployApiProductUseCase deployApiProductUseCase() {
        return mock(DeployApiProductUseCase.class);
    }

    @Bean
    public VerifyApiProductNameUseCase verifyApiProductNameUseCase() {
        return mock(VerifyApiProductNameUseCase.class);
    }

    @Bean
    @Primary
    public VerifyApiProductExistsUseCase verifyApiProductExistsUseCase() {
        return mock(VerifyApiProductExistsUseCase.class);
    }

    @Bean
    @Primary
    public VerifyApiProductDeployUseCase verifyApiProductDeployUseCase() {
        return mock(VerifyApiProductDeployUseCase.class);
    }

    @Bean
    public GetApiProductMembersUseCase getApiProductMembersUseCase() {
        return mock(GetApiProductMembersUseCase.class);
    }

    @Bean
    public AddApiProductMemberUseCase addApiProductMemberUseCase() {
        return mock(AddApiProductMemberUseCase.class);
    }

    @Bean
    public UpdateApiProductMemberUseCase updateApiProductMemberUseCase() {
        return mock(UpdateApiProductMemberUseCase.class);
    }

    @Bean
    public DeleteApiProductMemberUseCase deleteApiProductMemberUseCase() {
        return mock(DeleteApiProductMemberUseCase.class);
    }

    @Bean
    public TransferApiProductOwnershipUseCase transferApiProductOwnershipUseCase() {
        return mock(TransferApiProductOwnershipUseCase.class);
    }

    @Bean
    public CreatePlanUseCase createPlanUseCase() {
        return mock(CreatePlanUseCase.class);
    }

    @Bean
    public CreateApiProductPlanUseCase createApiProductPlanUseCase() {
        return mock(CreateApiProductPlanUseCase.class);
    }

    @Bean
    public UpdateApiProductPlanFlowsUseCase updateApiProductPlanFlowsUseCase() {
        return mock(UpdateApiProductPlanFlowsUseCase.class);
    }

    @Bean
    public GetPlansUseCase getPlansUseCase() {
        return mock(GetPlansUseCase.class);
    }

    @Bean
    public UpdatePlanUseCase updatePlanUseCase() {
        return mock(UpdatePlanUseCase.class);
    }

    @Bean
    public UpdateFederatedPlanUseCase updateFederatedPlanUseCase() {
        return mock(UpdateFederatedPlanUseCase.class);
    }

    @Bean
    public UpdateApiProductPlanUseCase updateApiProductPlanUseCase() {
        return mock(UpdateApiProductPlanUseCase.class);
    }

    @Bean
    public PlanOperationsUseCase planOperationsUseCase() {
        return mock(PlanOperationsUseCase.class);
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
    @Primary
    public CloseSubscriptionUseCase spiedCloseSubscriptionUseCase(CloseSubscriptionUseCase usecase) {
        return spy(usecase);
    }

    @Bean
    public InstanceQueryServiceLegacyWrapper instanceQueryServiceLegacyWrapper() {
        return new InstanceQueryServiceLegacyWrapper(mock(InstanceService.class));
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
    public BulkCreatePortalNavigationItemUseCase bulkCreatePortalNavigationItemUseCase() {
        return mock(BulkCreatePortalNavigationItemUseCase.class);
    }

    @Bean
    public SeedDefaultPagesForPortalNavigationItemsUseCase seedDefaultPagesForPortalNavigationItemsUseCase() {
        return mock(SeedDefaultPagesForPortalNavigationItemsUseCase.class);
    }

    @Bean
    public PortalNavigationItemSourceDomainService portalNavigationItemSourceDomainService() {
        return new PortalNavigationItemSourceDomainServiceInMemory();
    }

    @Bean
    public PortalNavigationAccessDomainService portalNavigationAccessDomainService(
        PortalCrudService portalCrudService,
        ApiCrudService apiCrudService,
        PortalNavigationItemsQueryService navigationItemsQueryService,
        PortalPageContentQueryService pageContentQueryService,
        ApiOwnedNavigationDomainService apiOwnedNavigationDomainService,
        ApiQueryService apiQueryService
    ) {
        return new PortalNavigationAccessDomainService(
            portalCrudService,
            apiCrudService,
            navigationItemsQueryService,
            pageContentQueryService,
            apiOwnedNavigationDomainService,
            apiQueryService
        );
    }

    @Bean
    public ApiOwnedNavigationDomainService apiOwnedNavigationDomainService(
        PortalNavigationItemsQueryService portalNavigationItemsQueryService,
        PortalNavigationItemCrudService portalNavigationItemCrudService
    ) {
        return new ApiOwnedNavigationDomainService(portalNavigationItemsQueryService, portalNavigationItemCrudService);
    }

    @Bean
    public UnpublishApiFromPortalUseCase unpublishApiFromPortalUseCase(
        ApiOwnedNavigationDomainService apiOwnedNavigationDomainService,
        PortalNavigationItemValidatorService portalNavigationItemValidatorService,
        PortalNavigationItemDomainService portalNavigationItemDomainService,
        NavigationPortalDomainService navigationPortalDomainService
    ) {
        return new UnpublishApiFromPortalUseCase(
            apiOwnedNavigationDomainService,
            portalNavigationItemValidatorService,
            portalNavigationItemDomainService,
            navigationPortalDomainService
        );
    }

    @Bean
    public PublishApiToPortalUseCase publishApiToPortalUseCase(
        ApiOwnedNavigationDomainService apiOwnedNavigationDomainService,
        PortalNavigationItemValidatorService portalNavigationItemValidatorService,
        PortalNavigationItemDomainService portalNavigationItemDomainService,
        NavigationPortalDomainService navigationPortalDomainService
    ) {
        return new PublishApiToPortalUseCase(
            apiOwnedNavigationDomainService,
            portalNavigationItemValidatorService,
            portalNavigationItemDomainService,
            navigationPortalDomainService
        );
    }

    @Bean
    public ListApiPublishPortalsUseCase listApiPublishPortalsUseCase(NavigationPortalDomainService navigationPortalDomainService) {
        return new ListApiPublishPortalsUseCase(navigationPortalDomainService);
    }

    @Bean
    public ListApiPublishLocationsUseCase listApiPublishLocationsUseCase(
        ApiOwnedNavigationDomainService apiOwnedNavigationDomainService,
        NavigationPortalDomainService navigationPortalDomainService
    ) {
        return new ListApiPublishLocationsUseCase(apiOwnedNavigationDomainService, navigationPortalDomainService);
    }

    @Bean
    public GetApiPortalNavigationItemUseCase getApiPortalNavigationItemUseCase(
        ApiOwnedNavigationDomainService apiOwnedNavigationDomainService,
        PortalNavigationItemSourceDomainService portalNavigationItemSourceDomainService
    ) {
        return new GetApiPortalNavigationItemUseCase(apiOwnedNavigationDomainService, portalNavigationItemSourceDomainService);
    }

    @Bean
    public ListApiDocumentationUseCase listApiDocumentationUseCase(
        ApiOwnedNavigationDomainService apiOwnedNavigationDomainService,
        PortalNavigationItemsQueryService portalNavigationItemsQueryService,
        PortalNavigationItemSourceDomainService portalNavigationItemSourceDomainService
    ) {
        return new ListApiDocumentationUseCase(
            apiOwnedNavigationDomainService,
            portalNavigationItemsQueryService,
            portalNavigationItemSourceDomainService
        );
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
        io.gravitee.apim.core.api_product.query_service.ApiProductQueryService apiProductQueryService,
        PortalNavigationItemSourceDomainService portalNavigationItemSourceDomainService,
        ApiCrudServiceInMemory apiCrudServiceInMemory
    ) {
        return new PortalNavigationItemValidatorService(
            portalNavigationItemsQueryService,
            portalPageContentQueryService,
            apiProductQueryService,
            portalNavigationItemSourceDomainService,
            apiCrudServiceInMemory
        );
    }

    @Bean
    public UpdatePortalNavigationItemUseCase updatePortalNavigationItemUseCase(
        PortalNavigationAccessDomainService accessService,
        PortalNavigationItemValidatorService portalNavigationItemValidatorService,
        PortalNavigationItemDomainService domainService,
        PortalNavigationItemSourceDomainService portalNavigationItemSourceDomainService
    ) {
        return new UpdatePortalNavigationItemUseCase(
            accessService,
            portalNavigationItemValidatorService,
            domainService,
            portalNavigationItemSourceDomainService
        );
    }

    @Bean
    public FetchPortalNavigationItemUseCase fetchPortalNavigationItemUseCase(
        PortalNavigationAccessDomainService accessService,
        PortalNavigationSourcedItemsDomainService portalNavigationSourcedItemsDomainService,
        PortalNavigationItemDomainService domainService,
        PortalNavigationItemSourceDomainService portalNavigationItemSourceDomainService,
        PortalNavigationBulkImportDomainService portalNavigationBulkImportDomainService
    ) {
        return new FetchPortalNavigationItemUseCase(
            accessService,
            portalNavigationSourcedItemsDomainService,
            domainService,
            portalNavigationItemSourceDomainService,
            portalNavigationBulkImportDomainService
        );
    }

    @Bean
    public PortalNavigationBulkImportDomainService portalNavigationBulkImportDomainService(
        PortalNavigationItemSourceDomainService portalNavigationItemSourceDomainService,
        PortalNavigationItemDomainService domainService,
        PortalNavigationItemsQueryService portalNavigationItemsQueryService,
        PortalNavigationItemCrudService portalNavigationItemCrudService,
        PortalPageContentCrudService portalPageContentCrudService,
        PortalPageContentQueryService portalPageContentQueryService,
        PortalCrudService portalCrudService
    ) {
        return new PortalNavigationBulkImportDomainService(
            portalNavigationItemSourceDomainService,
            new PortalNavigationManifestParserInMemory(),
            domainService,
            portalNavigationItemsQueryService,
            portalNavigationItemCrudService,
            portalPageContentCrudService,
            portalPageContentQueryService,
            portalCrudService
        );
    }

    @Bean
    public ImportPortalNavigationUseCase importPortalNavigationUseCase(
        PortalNavigationAccessDomainService accessService,
        PortalNavigationItemValidatorService portalNavigationItemValidatorService,
        PortalNavigationItemDomainService domainService,
        PortalNavigationItemSourceDomainService portalNavigationItemSourceDomainService,
        PortalNavigationBulkImportDomainService portalNavigationBulkImportDomainService,
        PortalNavigationItemsQueryService portalNavigationItemsQueryService,
        PortalNavigationItemCreationExpansionDomainService portalNavigationItemCreationExpansionDomainService,
        PortalNavigationItemRenderingDomainService portalNavigationItemRenderingDomainService
    ) {
        return new ImportPortalNavigationUseCase(
            accessService,
            portalNavigationItemValidatorService,
            domainService,
            portalNavigationItemSourceDomainService,
            portalNavigationBulkImportDomainService,
            portalNavigationItemsQueryService,
            portalNavigationItemCreationExpansionDomainService,
            portalNavigationItemRenderingDomainService
        );
    }

    @Bean
    public PortalNavigationItemDomainService portalNavigationItemDomainService(
        PortalNavigationItemCrudService portalNavigationItemCrudService,
        PortalNavigationItemsQueryService portalNavigationItemsQueryService,
        PortalPageContentCrudService portalPageContentCrudService,
        PortalPageContentQueryService portalPageContentQueryService,
        ApiCrudService apiCrudService,
        PortalNavigationItemSourceDomainService portalNavigationItemSourceDomainService,
        ApiOwnedNavigationDomainService apiOwnedNavigationDomainService,
        NavigationPortalDomainService navigationPortalDomainService
    ) {
        return new PortalNavigationItemDomainService(
            portalNavigationItemCrudService,
            portalNavigationItemsQueryService,
            portalPageContentCrudService,
            portalPageContentQueryService,
            apiCrudService,
            portalNavigationItemSourceDomainService,
            apiOwnedNavigationDomainService,
            navigationPortalDomainService
        );
    }

    @Bean
    public DeleteManagedPortalUseCase deleteManagedPortalUseCase(
        PortalCrudServiceInMemory portals,
        PortalNavigationItemsQueryService navigationQuery,
        PortalNavigationItemCrudService navigationCrud,
        PortalPageContentCrudService contentCrud,
        PortalPageContentQueryService contentQuery,
        ApiOwnedNavigationDomainService apiNavigation,
        PortalListingCrudService listings,
        PortalAddressDomainService portalAddressDomainService
    ) {
        return new DeleteManagedPortalUseCase(
            portals,
            navigationQuery,
            navigationCrud,
            contentCrud,
            contentQuery,
            apiNavigation,
            listings,
            portalAddressDomainService
        );
    }

    @Bean
    public DefaultPortalDomainService defaultPortalDomainService(
        PortalCrudServiceInMemory portalCrudService,
        PortalNavigationItemCrudService navigationItemCrudService,
        PortalAddressDomainService portalAddressDomainService
    ) {
        return new DefaultPortalDomainService(
            portalCrudService,
            portalAddressDomainService,
            new PortalContentOwnershipDomainService(portalCrudService, navigationItemCrudService)
        );
    }

    @Bean
    public NavigationPortalDomainService navigationPortalDomainService(PortalCrudServiceInMemory portalCrudService) {
        return new NavigationPortalDomainServiceInMemory(portalCrudService);
    }

    @Bean
    public PortalNavigationDefaultPageDomainService portalNavigationDefaultPageDomainService(
        PortalNavigationItemsQueryService portalNavigationItemsQueryService,
        PortalNavigationItemDomainService portalNavigationItemDomainService,
        PortalPageContentCrudService portalPageContentCrudService,
        ApiCrudService apiCrudService,
        PortalNavigationItemCreationExpansionDomainService portalNavigationItemCreationExpansionDomainService,
        PortalNavigationItemValidatorService portalNavigationItemValidatorService,
        ApiOwnedNavigationDomainService apiOwnedNavigationDomainService
    ) {
        return new PortalNavigationDefaultPageDomainService(
            portalNavigationItemsQueryService,
            portalNavigationItemDomainService,
            portalPageContentCrudService,
            apiCrudService,
            portalNavigationItemCreationExpansionDomainService,
            portalNavigationItemValidatorService,
            apiOwnedNavigationDomainService
        );
    }

    @Bean
    public OpenApiContentTransformer openApiContentTransformer() {
        return mock(OpenApiContentTransformer.class);
    }

    @Bean
    public CreateDefaultPortalNavigationItemsUseCase createDefaultPortalNavigationItemsUseCase() {
        return mock(CreateDefaultPortalNavigationItemsUseCase.class);
    }

    @Bean
    public PortalStarterContentDomainService portalStarterContentDomainService() {
        return mock(PortalStarterContentDomainService.class);
    }

    @Bean
    public UpdatePortalPageContentUseCase updatePortalPageContentUseCase(
        PortalNavigationAccessDomainService accessService,
        PortalPageContentCrudService portalPageContentCrudService,
        PortalNavigationItemsQueryService portalNavigationItemsQueryService
    ) {
        GraviteeMarkdownValidator gmdValidator = new GraviteeMarkdownValidator();
        GraviteePortalPageContentValidatorService gmdContentValidator = new GraviteePortalPageContentValidatorService(
            gmdValidator,
            portalNavigationItemsQueryService,
            mock(PortalNavigationEnclosingApiDomainService.class),
            mock(PortalNavigationTemplatingService.class),
            mock(ApiTemplateModelProvider.class),
            mock(EnvironmentTemplateModelProvider.class)
        );
        OpenApiValidator openApiValidator = new OpenApiValidator();
        OpenApiPortalPageContentValidatorService openApiContentValidator = new OpenApiPortalPageContentValidatorService(openApiValidator);
        PortalPageContentValidatorService validatorService = new PortalPageContentValidatorService(
            List.of(gmdContentValidator, openApiContentValidator)
        );

        return new UpdatePortalPageContentUseCase(
            accessService,
            portalPageContentCrudService,
            validatorService,
            portalNavigationItemsQueryService,
            new PortalNavigationSourcedItemsDomainService(portalNavigationItemsQueryService)
        );
    }

    @Bean
    public UpdatePortalPageContentConfigurationUseCase updatePortalPageContentConfigurationUseCase(
        PortalNavigationAccessDomainService accessService,
        PortalPageContentCrudService portalPageContentCrudService
    ) {
        return new UpdatePortalPageContentConfigurationUseCase(accessService, portalPageContentCrudService);
    }

    @Bean
    public PortalNavigationItemReadDomainService portalNavigationItemReadDomainService(
        PortalNavigationItemsQueryService portalNavigationItemsQueryService,
        PortalNavigationApiVisibilityDomainService portalNavigationApiVisibilityDomainService,
        PortalNavigationApiProductVisibilityDomainService portalNavigationApiProductVisibilityDomainService,
        PortalNavigationItemSourceDomainService portalNavigationItemSourceDomainService,
        ApiPortalSearchQueryService apiPortalSearchQueryService,
        ApiOwnedNavigationDomainService apiOwnedNavigationDomainService,
        PortalNavigationAccessDomainService accessService
    ) {
        return new PortalNavigationItemReadDomainService(
            portalNavigationItemsQueryService,
            List.of(portalNavigationApiVisibilityDomainService, portalNavigationApiProductVisibilityDomainService),
            portalNavigationItemSourceDomainService,
            apiPortalSearchQueryService,
            apiOwnedNavigationDomainService,
            new PortalNavigationItemRenderingDomainService(portalNavigationItemsQueryService),
            accessService
        );
    }

    @Bean
    public ListPortalNavigationItemsForPortalUseCase listPortalNavigationItemsForPortalUseCase(
        PortalNavigationItemReadDomainService reader
    ) {
        return new ListPortalNavigationItemsForPortalUseCase(reader);
    }

    @Bean
    public PortalNavigationApiProductVisibilityDomainService portalNavigationApiProductVisibilityDomainService() {
        return mock(PortalNavigationApiProductVisibilityDomainService.class);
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
    public AnalyticsDefinitionQueryService analyticsDefinitionQueryService() {
        return new AnalyticsDefinitionYAMLQueryService();
    }

    @Bean
    public AnalyticsQueryValidator analyticsQueryValidator(AnalyticsDefinitionQueryService analyticsDefinitionQueryService) {
        return new AnalyticsQueryValidator(analyticsDefinitionQueryService);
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
    public GetAnalyticsFilterDefinitionsUseCase getAnalyticsFilterDefinitionsUseCase(
        AnalyticsDefinitionQueryService analyticsDefinitionQueryService,
        EndUserDisplaySettingDomainService endUserDisplaySettingDomainService
    ) {
        return new GetAnalyticsFilterDefinitionsUseCase(analyticsDefinitionQueryService, endUserDisplaySettingDomainService);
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
    public GetFilterValuesUseCase getFilterValuesUseCase(
        AnalyticsDefinitionQueryService analyticsDefinitionQueryService,
        FilterValuesQueryService filterValuesQueryService,
        FilterValueNameResolver filterValueNameResolver,
        AnalyticsQueryContextLoaderResolver analyticsQueryContextLoader,
        io.gravitee.apim.core.application.query_service.ApplicationQueryService applicationQueryService,
        io.gravitee.apim.core.plan.query_service.PlanQueryService planQueryService,
        io.gravitee.apim.core.api_product.query_service.ApiProductQueryService apiProductQueryService,
        EndUserDisplaySettingDomainService endUserDisplaySettingDomainService
    ) {
        return new GetFilterValuesUseCase(
            analyticsDefinitionQueryService,
            filterValuesQueryService,
            filterValueNameResolver,
            analyticsQueryContextLoader,
            applicationQueryService,
            planQueryService,
            apiProductQueryService,
            mock(AiWorkspaceAnalyticsApisDomainService.class),
            new AnalyticsQueryContextProvider(List.of()),
            endUserDisplaySettingDomainService
        );
    }

    @Bean
    public ResolveFilterLabelsUseCase resolveFilterLabelsUseCase(
        FilterValueNameResolver filterValueNameResolver,
        AnalyticsQueryContextLoaderResolver analyticsQueryContextLoader,
        FilterValuesQueryService filterValuesQueryService
    ) {
        return new ResolveFilterLabelsUseCase(
            filterValueNameResolver,
            analyticsQueryContextLoader,
            filterValuesQueryService,
            mock(AiWorkspaceAnalyticsApisDomainService.class)
        );
    }

    @Bean
    public ProcessPromotionUseCase processPromotionUseCase() {
        return mock(ProcessPromotionUseCase.class);
    }

    @Bean
    public AnalyticsRepository analyticsRepository() {
        return mock(AnalyticsRepository.class);
    }

    @Bean
    public HTTPDataPlaneAnalyticsQueryService httpProxyDataPlaneQueryService(AnalyticsRepository analyticsRepository) {
        return new HTTPDataPlaneAnalyticsQueryService(analyticsRepository);
    }

    @Bean
    public MessageDataPlaneQueryService messageDataPlaneQueryService(AnalyticsRepository analyticsRepository) {
        return new MessageDataPlaneQueryService(analyticsRepository);
    }

    @Bean
    public NativeApiAnalyticsQueryService nativeDataPlaneAnalyticsQueryService(AnalyticsRepository analyticsRepository) {
        return new NativeApiAnalyticsQueryService(analyticsRepository);
    }

    @Bean
    public NativeApiLogCrudService nativeApiLogCrudService() {
        return mock(NativeApiLogCrudService.class);
    }

    @Bean
    public GetPortalPageContentUseCase getPortalPageContentUseCase() {
        return mock(GetPortalPageContentUseCase.class);
    }

    @Bean
    public QueryFilterTransformer queryFilterTransformer() {
        return mock(QueryFilterTransformer.class);
    }

    @Bean
    public BucketNamesPostProcessor bucketNamesPostProcessor() {
        return mock(BucketNamesPostProcessor.class);
    }

    @Bean
    public UnitEnrichmentPostProcessor unitEnrichmentPostProcessor(AnalyticsDefinitionQueryService analyticsDefinitionQueryService) {
        return new UnitEnrichmentPostProcessorImpl(analyticsDefinitionQueryService);
    }

    @Bean
    public DeletePortalNavigationItemUseCase deletePortalNavigationItemUseCase() {
        return mock(DeletePortalNavigationItemUseCase.class);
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
    public LogNamesPostProcessor logNamesPostProcessor() {
        return new LogNamesPostProcessorImpl();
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
    public JsonSchemaChecker jsonSchemaChecker() {
        return mock(JsonSchemaChecker.class);
    }

    @Bean
    public GetUserApisUseCase getUserApisUseCase(
        UserCrudServiceInMemory userCrudService,
        EnvironmentCrudServiceInMemory environmentCrudService,
        MembershipQueryServiceInMemory membershipQueryService,
        ApiQueryServiceInMemory apiQueryService
    ) {
        return new GetUserApisUseCase(
            new ValidateUserInOrganizationDomainService(userCrudService),
            new ValidateEnvironmentInOrganizationDomainService(environmentCrudService),
            membershipQueryService,
            apiQueryService,
            environmentCrudService
        );
    }

    @Bean
    public GetUserApiProductsUseCase getUserApiProductsUseCase() {
        return mock(GetUserApiProductsUseCase.class);
    }

    @Bean
    public GetUserApplicationsUseCase getUserApplicationsUseCase() {
        return mock(GetUserApplicationsUseCase.class);
    }

    @Bean
    public GetUserGroupsUseCase getUserGroupsUseCase() {
        return mock(GetUserGroupsUseCase.class);
    }

    @Bean
    public SubscriptionFormSchemaGenerator subscriptionFormSchemaGenerator() {
        return mock(SubscriptionFormSchemaGenerator.class);
    }

    @Bean
    public DictionaryAutomationDomainService dictionaryAutomationDomainService() {
        return mock(DictionaryAutomationDomainService.class);
    }

    @Bean
    public HttpClientService httpClientService() {
        return mock(HttpClientService.class);
    }

    @Bean
    public ImportConfiguration importConfiguration() {
        return mock(ImportConfiguration.class);
    }

    @Bean
    @Primary
    public FetchApiDefinitionFromUrlDomainService fetchApiDefinitionFromUrlDomainService(HttpClientService httpClientService) {
        return new FetchApiDefinitionFromUrlDomainServiceImpl(httpClientService);
    }

    @Bean
    public ImportApiDefinitionFromUrlUseCase importApiDefinitionFromUrlUseCase(
        FetchApiDefinitionFromUrlDomainService fetchApiDefinitionFromUrlDomainService
    ) {
        return new ImportApiDefinitionFromUrlUseCase(fetchApiDefinitionFromUrlDomainService);
    }

    @Bean
    public ImportApiDefinitionUseCase importApiDefinitionUseCase() {
        return mock(ImportApiDefinitionUseCase.class);
    }

    @Bean
    public ValidatePortalDomainService validatePortalDomainService(PortalAutomationScopeDomainService portalAutomationScopeDomainService) {
        return new ValidatePortalDomainService(
            portalAutomationScopeDomainService,
            new PortalUrlDomainService(new InstallationAccessQueryServiceInMemory())
        );
    }

    @Bean
    public ValidatePortalListingDomainService validatePortalListingDomainService(
        PortalAutomationScopeDomainService portalAutomationScopeDomainService,
        ApiCrudService apiCrudService
    ) {
        return new ValidatePortalListingDomainService(portalAutomationScopeDomainService, apiCrudService);
    }

    @Bean
    public io.gravitee.rest.api.service.v4.validation.TagsValidationService tagsValidationService() {
        return mock(io.gravitee.rest.api.service.v4.validation.TagsValidationService.class);
    }

    @Bean
    public ApiProductTagsValidationDomainService apiProductTagsValidationDomainService() {
        return mock(ApiProductTagsValidationDomainService.class);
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
