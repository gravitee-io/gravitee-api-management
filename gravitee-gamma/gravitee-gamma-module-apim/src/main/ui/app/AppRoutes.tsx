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
import '@gravitee/gamma-lib-observability/styles';
import '@gravitee/graphene-charts/lineage/styles.css';
import { CapabilityProvider } from '@gravitee/gamma-lib-observability';
import { ExportProvider } from '@gravitee/gamma-lib-observability/export';
import { useEnvironment, useHasFeature } from '@gravitee/gamma-modules-sdk';
import { useModuleRouting } from '@gravitee/gamma-modules-sdk/routing';
import { getPrimaryHrid } from '@gravitee/gamma-ui-shared/environment';
import { useEnvironmentId, useObservabilityBaseUrl } from '@gravitee/gamma-ui-shared/observability';
import { SidebarNavigation, useLayoutConfig, type NavGroup } from '@gravitee/graphene-core';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { useMemo } from 'react';
import { Navigate, Outlet, Route, Routes, useLocation } from 'react-router-dom';

import { detailPageOwnsBreadcrumbs, moduleShellLayout } from './detailPageOwnsBreadcrumbs';
import { OnboardingProvider, OnboardingTourHost } from './onboarding';
import { useModuleBreadcrumbs } from './useModuleBreadcrumbs';
import { useModuleNavigation } from './useModuleNavigation';
import { NAV_GROUPS } from '../config/navigation';
import { PERMISSIVE_CAPABILITIES, observabilityFor } from '../config/observability';
import { APIM_ROUTE_CONFIG, getActiveNavKey } from '../config/routes';
import { ApiProductDetailLayout, ApiProductIndexRedirect } from '../features/api-products/components';
import { ApiProductsPage } from '../features/api-products/pages/ApiProductsPage';
import { CreateApiProductPage } from '../features/api-products/pages/CreateApiProductPage';
import { ApiProductOverviewPage } from '../features/api-products/pages/detail/ApiProductOverviewPage';
import { ApiProductApisPage } from '../features/api-products/pages/detail/apis/ApiProductApisPage';
import { ApiProductConsumerDetailPage } from '../features/api-products/pages/detail/consumers/ApiProductConsumerDetailPage';
import { ApiProductConsumersPage } from '../features/api-products/pages/detail/consumers/ApiProductConsumersPage';
import { ApiProductDeploymentConfigurationPage } from '../features/api-products/pages/detail/deployment/ApiProductDeploymentConfigurationPage';
import { ApiProductGeneralPage } from '../features/api-products/pages/detail/general/ApiProductGeneralPage';
import { ApiProductPlanFormPage } from '../features/api-products/pages/detail/plans/ApiProductPlanFormPage';
import { ApiProductPlansPage } from '../features/api-products/pages/detail/plans/ApiProductPlansPage';
import { ApiProductPolicyStudioPage } from '../features/api-products/pages/detail/policy-studio/ApiProductPolicyStudioPage';
import { ApiProductResourcesPage } from '../features/api-products/pages/detail/resources/ApiProductResourcesPage';
import { ApiProductResourceWizardPage } from '../features/api-products/pages/detail/resources/ApiProductResourceWizardPage';
import { ApiProductUserPermissionsPage } from '../features/api-products/pages/detail/user-permissions/ApiProductUserPermissionsPage';
import { ApiDetailIndexRedirect, ApiDetailLayout } from '../features/apis/components/detail/ApiDetailLayout';
import { ApisPage } from '../features/apis/pages/ApisPage';
import { CreateApiGate } from '../features/apis/pages/CreateApiGate';
import { CreateApiProxyPage } from '../features/apis/pages/CreateApiProxyPage';
import { AlertFormPage } from '../features/apis/pages/detail/alerts/AlertFormPage';
import { ApiAlertsPage } from '../features/apis/pages/detail/alerts/ApiAlertsPage';
import { ApiScoringPage } from '../features/apis/pages/detail/api-score/ApiScoringPage';
import { ApiDetailOverviewPage } from '../features/apis/pages/detail/ApiDetailOverviewPage';
import { ApiDocumentationEditPage } from '../features/apis/pages/detail/ApiDocumentationEditPage';
import { ApiDocumentationPage } from '../features/apis/pages/detail/ApiDocumentationPage';
import { AuditLogsPage } from '../features/apis/pages/detail/audit-logs/AuditLogsPage';
import { ApiBroadcastsPage } from '../features/apis/pages/detail/broadcasts/ApiBroadcastsPage';
import { ApiConsumerDetailPage } from '../features/apis/pages/detail/consumers/ApiConsumerDetailPage';
import { ApiConsumersPage } from '../features/apis/pages/detail/consumers/ApiConsumersPage';
import { ApiCorsPage } from '../features/apis/pages/detail/cors/ApiCorsPage';
import { DeploymentConfigurationPage } from '../features/apis/pages/detail/deployment/DeploymentConfigurationPage';
import { DeploymentHistoryPage } from '../features/apis/pages/detail/deployment/DeploymentHistoryPage';
import { ApiEndpointsPage } from '../features/apis/pages/detail/endpoints/ApiEndpointsPage';
import { ApiHealthCheckDashboardPage } from '../features/apis/pages/detail/endpoints/health-check-dashboard/ApiHealthCheckDashboardPage';
import { ApiEntrypointsPage } from '../features/apis/pages/detail/entrypoints/ApiEntrypointsPage';
import { ApiFailoverPage } from '../features/apis/pages/detail/failover/ApiFailoverPage';
import { ApiGeneralPage } from '../features/apis/pages/detail/general/ApiGeneralPage';
import { ApiMetadataPage } from '../features/apis/pages/detail/metadata/ApiMetadataPage';
import { ApiNotificationFormPage } from '../features/apis/pages/detail/notifications/ApiNotificationFormPage';
import { ApiNotificationsPage } from '../features/apis/pages/detail/notifications/ApiNotificationsPage';
import { ApiPathMappingsPage } from '../features/apis/pages/detail/path-mappings/ApiPathMappingsPage';
import { ApiPlanFormPage } from '../features/apis/pages/detail/plans/ApiPlanFormPage';
import { ApiPlansPage } from '../features/apis/pages/detail/plans/ApiPlansPage';
import { ApiPropertiesPage } from '../features/apis/pages/detail/properties/ApiPropertiesPage';
import { ApiDynamicPropertiesPage } from '../features/apis/pages/detail/properties/dynamic/ApiDynamicPropertiesPage';
import { ApiReporterSettingsPage } from '../features/apis/pages/detail/reporter-settings/ApiReporterSettingsPage';
import { ApiResourcesPage } from '../features/apis/pages/detail/resources/ApiResourcesPage';
import { ApiResourceWizardPage } from '../features/apis/pages/detail/resources/ApiResourceWizardPage';
import { ApiResponseTemplateFormPage } from '../features/apis/pages/detail/response-templates/ApiResponseTemplateFormPage';
import { ApiResponseTemplatesPage } from '../features/apis/pages/detail/response-templates/ApiResponseTemplatesPage';
import { UserPermissionsPage } from '../features/apis/pages/detail/user-permissions/UserPermissionsPage';
import { ImportApiPage } from '../features/apis/pages/ImportApiPage';
import { PolicyStudioPage } from '../features/apis/pages/policy-studio/PolicyStudioPage';
import { ScratchWizardPage } from '../features/apis/pages/ScratchWizardPage';
import { TemplateWizardPage } from '../features/apis/pages/TemplateWizardPage';
import { QuickStartPage } from '../features/dashboard/pages/QuickStartPage';
import { ApimLicenseFeature, RequireFeatureLicense } from '../features/license';
import { SettingsPage } from '../features/settings/pages/SettingsPage';
import { createTracingApiPaginatedLoader } from '../lib/api/tracing-api-loader';
import { gammaConsoleHttpOptions } from '../shared/api/apimClient';

const queryClient = new QueryClient();

/** Host console env root (`/environments/:hrid`) — used to deep-link log rows to APIs. */
const HOST_ENV_ROOT_RE = /\/environments\/[^/]+/;

/** Host routes mount this module under `/environments/:envHrid/apim/...`. */
const HOST_ENV_PATH_RE = /\/environments\/[^/]+\//;

function useLicenseAwareNavGroups(): NavGroup[] {
    const hasApiProducts = useHasFeature(ApimLicenseFeature.API_PRODUCTS);

    return useMemo(
        () =>
            NAV_GROUPS.map(group => ({
                ...group,
                items: group.items.map(item =>
                    item.key === 'api-products' && !hasApiProducts ? { ...item, access: 'locked' as const } : item,
                ),
            })),
        [hasApiProducts],
    );
}

function ModuleLayout() {
    const location = useLocation();
    const routing = useModuleRouting(APIM_ROUTE_CONFIG);
    const activeNavKey = useMemo(() => getActiveNavKey(location.pathname, routing.modulePrefix), [location.pathname, routing.modulePrefix]);
    const licenseAwareNavGroups = useLicenseAwareNavGroups();
    const { navGroups, handleNavSelect } = useModuleNavigation(licenseAwareNavGroups, routing);

    const detailOwnsBreadcrumbs = detailPageOwnsBreadcrumbs(location.pathname);
    const breadcrumbs = useModuleBreadcrumbs(activeNavKey, routing);

    const layoutBreadcrumbs = detailOwnsBreadcrumbs ? null : breadcrumbs;
    const navigation = <SidebarNavigation groups={navGroups} activeItemKey={activeNavKey} onItemSelect={handleNavSelect} />;

    useLayoutConfig(moduleShellLayout(detailOwnsBreadcrumbs, navigation, breadcrumbs), [
        activeNavKey,
        layoutBreadcrumbs,
        handleNavSelect,
        navGroups,
    ]);

    return <Outlet />;
}

function OnboardingTourHostConnected() {
    const { navigateToKey } = useModuleRouting(APIM_ROUTE_CONFIG);

    return <OnboardingTourHost onNavigate={navigateToKey} />;
}

function ObservabilitySection() {
    const env = useEnvironment();
    const { pathname } = useLocation();
    const environmentId = useEnvironmentId();
    const { baseUrl, isLoading: baseUrlLoading, isError, error } = useObservabilityBaseUrl();
    const loadTracingApis = useMemo(() => createTracingApiPaginatedLoader(environmentId), [environmentId]);
    const consoleBasePath = useMemo(() => HOST_ENV_ROOT_RE.exec(pathname)?.[0] ?? '', [pathname]);
    const environmentHrid = env ? getPrimaryHrid(env) : environmentId;
    const observability = useMemo(() => observabilityFor(environmentHrid), [environmentHrid]);

    const awaitingHostEnv = HOST_ENV_PATH_RE.test(pathname) && !env;
    if (isError && error) throw error;
    if (awaitingHostEnv || baseUrlLoading || !baseUrl) return null;

    return (
        <CapabilityProvider capabilities={PERMISSIVE_CAPABILITIES}>
            <observability.Routes
                baseUrl={baseUrl}
                tracesBaseUrl={baseUrl}
                http={gammaConsoleHttpOptions}
                logsDetailBasePath={consoleBasePath}
                tracesDetailBasePath={consoleBasePath}
                loadTracingApis={loadTracingApis}
            />
        </CapabilityProvider>
    );
}

/** Route tree for this module: mounted under the host router when federated, or under the local dev root for standalone. */
export function AppRoutes() {
    const environmentId = useEnvironmentId();
    return (
        <QueryClientProvider client={queryClient}>
            <OnboardingProvider>
                <OnboardingTourHostConnected />
                {/* Above the routes, so an export keeps running between the module's pages; keyed, so another environment starts afresh. */}
                <ExportProvider key={environmentId}>
                    <Routes>
                        <Route element={<ModuleLayout />}>
                            <Route index element={<QuickStartPage />} />
                            <Route path="quick-start" element={<QuickStartPage />} />
                            <Route path="apis">
                                <Route index element={<ApisPage />} />
                                <Route path="new" element={<CreateApiGate />}>
                                    <Route index element={<CreateApiProxyPage />} />
                                    <Route path="scratch" element={<ScratchWizardPage />} />
                                    <Route path="template/:id" element={<TemplateWizardPage />} />
                                    <Route path="import/:format" element={<ImportApiPage />} />
                                </Route>
                                <Route path=":apiId" element={<ApiDetailLayout />}>
                                    <Route index element={<ApiDetailIndexRedirect />} />
                                    <Route path="overview" element={<ApiDetailOverviewPage />} />
                                    <Route path="general" element={<ApiGeneralPage />} />
                                    <Route path="properties">
                                        <Route index element={<ApiPropertiesPage />} />
                                        <Route path="dynamic" element={<ApiDynamicPropertiesPage />} />
                                    </Route>
                                    <Route path="resources">
                                        <Route index element={<ApiResourcesPage />} />
                                        <Route path="new" element={<ApiResourceWizardPage />} />
                                        <Route path=":resourceName/edit" element={<ApiResourceWizardPage />} />
                                    </Route>
                                    <Route path="notifications">
                                        <Route index element={<ApiNotificationsPage />} />
                                        <Route path="new" element={<ApiNotificationFormPage />} />
                                        <Route path=":notificationKey" element={<ApiNotificationFormPage />} />
                                    </Route>
                                    <Route path="api-score" element={<ApiScoringPage />} />
                                    <Route path="entrypoints" element={<ApiEntrypointsPage />} />
                                    <Route path="cors" element={<ApiCorsPage />} />
                                    <Route path="path-mappings" element={<ApiPathMappingsPage />} />
                                    <Route path="metadata" element={<ApiMetadataPage />} />
                                    <Route path="response-templates">
                                        <Route index element={<ApiResponseTemplatesPage />} />
                                        <Route path="new" element={<ApiResponseTemplateFormPage />} />
                                        <Route path=":templateKey/:contentType" element={<ApiResponseTemplateFormPage />} />
                                    </Route>
                                    <Route path="endpoints">
                                        <Route index element={<Navigate to="list" replace />} />
                                        <Route path="list" element={<ApiEndpointsPage />} />
                                        <Route path="failover" element={<ApiFailoverPage />} />
                                        <Route path="health-check-dashboard" element={<ApiHealthCheckDashboardPage />} />
                                    </Route>
                                    <Route path="reporter-settings" element={<ApiReporterSettingsPage />} />
                                    <Route path="policy-studio" element={<PolicyStudioPage />} />
                                    <Route path="documentation">
                                        <Route index element={<ApiDocumentationPage />} />
                                        <Route path=":pageId/edit" element={<ApiDocumentationEditPage />} />
                                    </Route>
                                    <Route path="plans">
                                        <Route index element={<ApiPlansPage />} />
                                        <Route path="new/:securityType" element={<ApiPlanFormPage />} />
                                        <Route path=":planId" element={<ApiPlanFormPage />} />
                                    </Route>
                                    <Route path="consumers">
                                        <Route index element={<ApiConsumersPage />} />
                                        <Route path=":subscriptionId" element={<ApiConsumerDetailPage />} />
                                    </Route>
                                    <Route path="broadcasts" element={<ApiBroadcastsPage />} />
                                    <Route path="user-permissions" element={<UserPermissionsPage />} />
                                    <Route path="alerts">
                                        <Route index element={<ApiAlertsPage />} />
                                        <Route path="new" element={<AlertFormPage />} />
                                        <Route path=":alertId" element={<AlertFormPage />} />
                                    </Route>
                                    <Route path="audit-logs" element={<AuditLogsPage />} />
                                    <Route path="deployment">
                                        <Route index element={<Navigate to="configuration" replace />} />
                                        <Route path="configuration" element={<DeploymentConfigurationPage />} />
                                        <Route path="history" element={<DeploymentHistoryPage />} />
                                    </Route>
                                    <Route path="*" element={<ApiDetailIndexRedirect />} />
                                </Route>
                            </Route>
                            <Route
                                path="api-products"
                                element={
                                    <RequireFeatureLicense feature={ApimLicenseFeature.API_PRODUCTS}>
                                        <Outlet />
                                    </RequireFeatureLicense>
                                }
                            >
                                <Route index element={<ApiProductsPage />} />
                                <Route path="new" element={<CreateApiProductPage />} />
                                <Route path=":productId" element={<ApiProductDetailLayout />}>
                                    <Route index element={<ApiProductIndexRedirect />} />
                                    <Route path="overview" element={<ApiProductOverviewPage />} />
                                    <Route path="general" element={<ApiProductGeneralPage />} />
                                    <Route path="apis" element={<ApiProductApisPage />} />
                                    <Route path="plans">
                                        <Route index element={<ApiProductPlansPage />} />
                                        <Route path="new/:securityType" element={<ApiProductPlanFormPage />} />
                                        <Route path=":planId" element={<ApiProductPlanFormPage />} />
                                    </Route>
                                    <Route path="policy-studio" element={<ApiProductPolicyStudioPage />} />
                                    <Route path="consumers">
                                        <Route index element={<ApiProductConsumersPage />} />
                                        <Route path=":subscriptionId" element={<ApiProductConsumerDetailPage />} />
                                    </Route>
                                    <Route path="user-permissions" element={<ApiProductUserPermissionsPage />} />
                                    <Route path="resources">
                                        <Route index element={<ApiProductResourcesPage />} />
                                        <Route path="new" element={<ApiProductResourceWizardPage />} />
                                        <Route path=":resourceName/edit" element={<ApiProductResourceWizardPage />} />
                                    </Route>
                                    <Route path="deployment">
                                        <Route index element={<Navigate to="configuration" replace />} />
                                        <Route path="configuration" element={<ApiProductDeploymentConfigurationPage />} />
                                    </Route>
                                    <Route path="*" element={<ApiProductIndexRedirect />} />
                                </Route>
                            </Route>
                            {/* Analytics is out of scope for now; restore this route (and the dashboard tile) when the feature is ready. */}
                            <Route path="settings" element={<SettingsPage />} />
                            <Route path="observe/*" element={<ObservabilitySection />} />
                        </Route>
                    </Routes>
                </ExportProvider>
            </OnboardingProvider>
        </QueryClientProvider>
    );
}
