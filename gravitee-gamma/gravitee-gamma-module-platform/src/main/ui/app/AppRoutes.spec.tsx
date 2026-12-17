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
import type { License } from '@gravitee/gamma-modules-sdk/types';
import { act, render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import type { ComponentType } from 'react';
import { MemoryRouter, useLocation, useNavigationType } from 'react-router-dom';

import type * as GammaModulesSdk from '@gravitee/gamma-modules-sdk';

import { AppRoutes } from './AppRoutes';
import { ROUTES } from '../config/routes';
import { useApiScoreEnabled } from '../features/api-score/hooks/useApiScoreEnabled';
import { useEnvironmentDictionaries } from '../features/dictionaries/hooks/useEnvironmentDictionaries';
import { useEnvironmentMetadata } from '../features/metadata/hooks/useEnvironmentMetadata';
import { ApimApiError, loadApimBootstrap, resetApimClientForTests } from '../shared/api/apimClient';
import { useEnvironmentPermissionsReady } from '../shared/hooks/useEnvironmentPermissions';
import { markNavItemDenied, resetDeniedNavItemsForEnvironment } from '../shared/nav/deniedNavItems';
import { notify } from '../shared/notify/notify';

interface MetricsConfigurationPageLoads {
    metricsConfigurationPageLoads?: number;
}

function mockMetricsConfigurationPageLoads(): number {
    return (globalThis as MetricsConfigurationPageLoads).metricsConfigurationPageLoads ?? 0;
}

// Read once AppRoutes is imported and before any route renders.
const metricsConfigurationPageLoadsAtImport = mockMetricsConfigurationPageLoads();

const mockUseModuleRouting = jest.fn(() => ({
    activeNavKey: 'applications',
    navigateToKey: jest.fn(),
    rootPath: '/platform',
}));

const mockHrefForKey = (key: string) => `/${key}`;

jest.mock('@gravitee/gamma-modules-sdk/routing', () => ({
    useModuleRouting: () => ({ hrefForKey: mockHrefForKey, ...mockUseModuleRouting() }),
}));

const mockUseLayoutConfig = jest.fn();
const mockUseEnvironment = jest.fn<{ id: string } | undefined, []>();
const mockUseHasPermission = jest.fn().mockReturnValue(true);
const mockUseHasFeature = jest.fn().mockReturnValue(true);
const mockUseHasEnvironmentPermission = jest.fn().mockReturnValue(true);

// The permission store is an external store, not React state: nav visibility only stays correct if it
// re-reads on every version bump. A stub with a no-op `subscribe` and a constant `getSnapshot` makes a
// frozen memo indistinguishable from a reactive one, so the fake keeps real listeners and a real version.
const mockPermissionListeners = new Set<() => void>();
let mockPermissionStoreVersion = 0;

const mockUseEnvironmentPermissionGrant = jest.fn<boolean | undefined, [string[]]>();

// Same reasoning as the permission store above: the license arrives from the host and can land after the
// first render, so the fake keeps real listeners. The holder is read back by reference — a `getSnapshot`
// returning a fresh object literal per call trips React's "result of getSnapshot should be cached" loop.
const mockLicenseListeners = new Set<() => void>();
let mockLicense: License | null = null;

const ENTITLED_LICENSE: License = { tier: 'enterprise', packs: [], features: [], isExpired: false };
const OSS_LICENSE: License = { tier: 'oss', packs: [], features: [], isExpired: false };
const EXPIRED_LICENSE: License = { tier: 'enterprise', packs: [], features: [], isExpired: true };

const mockUseConsoleSettings = jest.fn();
const mockUseConsoleSettingsReady = jest.fn().mockReturnValue(true);

let deniedNavItemResetCount = 0;

function emitPermissionChange() {
    mockPermissionStoreVersion += 1;
    mockPermissionListeners.forEach(listener => listener());
}

function mockSetLicense(license: License | null) {
    mockLicense = license;
    mockLicenseListeners.forEach(listener => listener());
}

jest.mock('@gravitee/graphene-core', () => {
    const actual = jest.requireActual('@gravitee/graphene-core') as object;
    return {
        ...actual,
        useLayoutConfig: (config: unknown, deps: unknown) => mockUseLayoutConfig(config, deps),
        ContextSidebar: ({ children }: { children?: React.ReactNode }) => <>{children}</>,
        ContextToggleButton: () => null,
        SidebarNavigation: () => null,
        buildLinearBreadcrumbs: () => [],
    };
});

jest.mock('../shared/console-settings', () => ({
    ConsoleSettingsProvider: ({ children }: { children: React.ReactNode }) => <>{children}</>,
    useConsoleSettings: () => mockUseConsoleSettings(),
    useConsoleSettingsReady: () => mockUseConsoleSettingsReady(),
}));

jest.mock('../shared/hooks/useEnvironmentPermissions', () => ({
    useEnvironmentPermissions: jest.fn(),
    useEnvironmentPermissionsReady: jest.fn().mockReturnValue(true),
    useHasEnvironmentPermission: (anyOf: string[]) => mockUseHasEnvironmentPermission(anyOf),
    useEnvironmentPermissionGrant: (anyOf: string[]) => mockUseEnvironmentPermissionGrant(anyOf),
}));

jest.mock('@gravitee/gamma-modules-sdk', () => ({
    normalizeCrudMapRecord: jest.requireActual<typeof GammaModulesSdk>('@gravitee/gamma-modules-sdk').normalizeCrudMapRecord,
    useEnvironment: () => mockUseEnvironment(),
    useHasPermission: (options: unknown) => mockUseHasPermission(options),
    useHasFeature: (feature: unknown) => mockUseHasFeature(feature),
    permissionService: {
        hasAnyOf: (required?: string[]) => mockUseHasPermission({ anyOf: required ?? [] }),
        subscribe: (listener: () => void) => {
            mockPermissionListeners.add(listener);
            return () => mockPermissionListeners.delete(listener);
        },
        getSnapshot: () => mockPermissionStoreVersion,
    },
    licenseService: {
        setLicense: mockSetLicense,
        getLicense: () => mockLicense,
        subscribe: (listener: () => void) => {
            mockLicenseListeners.add(listener);
            return () => mockLicenseListeners.delete(listener);
        },
        getSnapshot: () => mockLicense,
    },
}));

jest.mock('../features/dictionaries/hooks/useEnvironmentDictionaries');
jest.mock('../features/metadata/hooks/useEnvironmentMetadata');
jest.mock('../features/api-score/hooks/useApiScoreEnabled');

const mockUseEnvironmentDictionaries = jest.mocked(useEnvironmentDictionaries);
const mockUseEnvironmentMetadata = jest.mocked(useEnvironmentMetadata);
const mockUseEnvironmentPermissionsReady = jest.mocked(useEnvironmentPermissionsReady);
const mockUseApiScoreEnabled = jest.mocked(useApiScoreEnabled);

function denyPermissions(...denied: string[]) {
    mockUseHasPermission.mockImplementation(({ anyOf }: { anyOf: string[] }) => !anyOf.some(permission => denied.includes(permission)));
}

/** Grants exactly `allowed` and nothing else, to pin the landing item down to a single nav entry. */
function grantOnlyPermissions(...allowed: string[]) {
    mockUseHasPermission.mockImplementation(({ anyOf }: { anyOf: string[] }) => anyOf.some(permission => allowed.includes(permission)));
}

jest.mock('../pages/ApplicationsPage', () => ({
    ApplicationsPage: () => <div data-testid="applications-page" />,
}));

// The routing assertions only need a marker, but the fetch assertions need the real page: its
// useIntegrations hook is the only code in the module that ever calls the integrations endpoint, so a
// permanently stubbed page would make "no integrations request happened" true no matter what the gate does.
let mockUseRealIntegrationsPage = false;

jest.mock('../pages/IntegrationsPage', () => {
    const { IntegrationsPage: RealIntegrationsPage } = jest.requireActual<{ IntegrationsPage: ComponentType }>('../pages/IntegrationsPage');
    return {
        IntegrationsPage: () => (mockUseRealIntegrationsPage ? <RealIntegrationsPage /> : <div data-testid="integrations-page" />),
    };
});

jest.mock('../features/api-score/pages/ApiScoreDashboardPage', () => ({
    ApiScoreDashboardPage: () => <div data-testid="api-score-dashboard-page" />,
}));

jest.mock('../features/api-score/pages/ApiScoreRulesetsPage', () => ({
    ApiScoreRulesetsPage: () => <div data-testid="api-score-rulesets-page" />,
}));

jest.mock('../features/api-score/pages/ImportApiScoreRulesetPage', () => ({
    ImportApiScoreRulesetPage: () => <div data-testid="import-api-score-ruleset-page" />,
}));

jest.mock('../features/api-score/pages/ImportScoringFunctionPage', () => ({
    ImportScoringFunctionPage: () => <div data-testid="import-scoring-function-page" />,
}));

jest.mock('../features/api-score/pages/EditApiScoreRulesetPage', () => ({
    EditApiScoreRulesetPage: () => <div data-testid="edit-api-score-ruleset-page" />,
}));

jest.mock('../pages/UsersPage', () => ({
    UsersPage: () => <div data-testid="users-page" />,
}));

jest.mock('../pages/UserDetailPage', () => ({
    UserDetailPage: () => <div data-testid="user-detail-page" />,
}));

jest.mock('../pages/GroupsPage', () => ({
    GroupsPage: () => <div data-testid="groups-page" />,
}));

jest.mock('../pages/GroupDetailPage', () => ({
    GroupDetailPage: () => <div data-testid="group-detail-page" />,
}));

jest.mock('../pages/RolesPage', () => ({
    RolesPage: () => <div data-testid="roles-page" />,
}));

jest.mock('../pages/UserFieldsPage', () => ({
    UserFieldsPage: () => <div data-testid="user-fields-page" />,
}));

jest.mock('../pages/RoleFormPage', () => ({
    RoleFormPage: () => <div data-testid="role-form-page" />,
}));

jest.mock('../pages/RoleMembersPage', () => ({
    RoleMembersPage: () => <div data-testid="role-members-page" />,
}));

jest.mock('../pages/SharedPolicyGroupsPage', () => ({
    SharedPolicyGroupsPage: () => <div data-testid="shared-policy-groups-page" />,
}));

jest.mock('../features/shared-policy-groups/components/SharedPolicyGroupDetailLayout', () => {
    const { Outlet } = jest.requireActual<{ Outlet: ComponentType }>('react-router-dom');
    return {
        SharedPolicyGroupDetailLayout: () => (
            <div data-testid="shared-policy-group-detail-layout">
                <Outlet />
            </div>
        ),
    };
});

jest.mock('../pages/SharedPolicyGroupStudioPage', () => ({
    SharedPolicyGroupStudioPage: () => <div data-testid="shared-policy-group-studio-page" />,
}));

jest.mock('../pages/SharedPolicyGroupHistoryPage', () => ({
    SharedPolicyGroupHistoryPage: () => <div data-testid="shared-policy-group-history-page" />,
}));

jest.mock('../pages/AccessManagementPage', () => ({
    AccessManagementPage: () => <div data-testid="access-management-page" />,
}));

jest.mock('../pages/AuthenticationPage', () => ({
    AuthenticationPage: () => <div data-testid="authentication-page" />,
}));

jest.mock('../pages/CreateIdentityProviderPage', () => ({
    CreateIdentityProviderPage: () => <div data-testid="create-identity-provider-page" />,
}));

jest.mock('../pages/EditIdentityProviderPage', () => ({
    EditIdentityProviderPage: () => <div data-testid="edit-identity-provider-page" />,
}));

jest.mock('../pages/RegisterApplicationPage', () => ({
    RegisterApplicationPage: () => <div data-testid="register-application-page" />,
}));

jest.mock('../pages/OrganizationPolicyStudioPage', () => ({
    OrganizationPolicyStudioPage: () => <div data-testid="organization-policy-studio-page" />,
}));

jest.mock('../pages/TenantsPage', () => ({
    TenantsPage: () => <div data-testid="tenants-page" />,
}));

jest.mock('../pages/ManagementAndSchedulersPage', () => ({
    ManagementAndSchedulersPage: () => <div data-testid="management-and-schedulers-page" />,
}));

jest.mock('../pages/CorsSettingsPage', () => ({
    CorsSettingsPage: () => <div data-testid="cors-settings-page" />,
}));

jest.mock('../pages/SmtpSettingsPage', () => ({
    SmtpSettingsPage: () => <div data-testid="smtp-settings-page" />,
}));

jest.mock('../pages/EnvironmentSmtpSettingsPage', () => ({
    EnvironmentSmtpSettingsPage: () => <div data-testid="environment-smtp-settings-page" />,
}));

jest.mock('../pages/EnvironmentCorsSettingsPage', () => ({
    EnvironmentCorsSettingsPage: () => <div data-testid="environment-cors-settings-page" />,
}));

jest.mock('../pages/MetricsConfigurationPage', () => {
    (globalThis as MetricsConfigurationPageLoads).metricsConfigurationPageLoads = mockMetricsConfigurationPageLoads() + 1;
    return { MetricsConfigurationPage: () => <div data-testid="metrics-configuration-page" /> };
});

jest.mock('../pages/PrimaryOwnerModePage', () => ({
    PrimaryOwnerModePage: () => <div data-testid="primary-owner-mode-page" />,
}));

jest.mock('../pages/NotificationTemplatesPage', () => ({
    NotificationTemplatesPage: () => <div data-testid="notification-templates-page" />,
}));

jest.mock('../pages/NotificationTemplateDetailPage', () => ({
    NotificationTemplateDetailPage: () => <div data-testid="notification-template-detail-page" />,
}));

jest.mock('../pages/PlatformNoAccessPage', () => ({
    PlatformNoAccessPage: () => <div data-testid="platform-no-access-page" />,
}));

jest.mock('../pages/EntrypointsAndShardingTagsPage', () => ({
    EntrypointsAndShardingTagsPage: () => <div data-testid="entrypoints-page" />,
}));

jest.mock('../features/security-plan-types/SecurityPlanTypesPage', () => ({
    SecurityPlanTypesPage: () => <div data-testid="security-plan-types-page" />,
}));

jest.mock('../pages/ApiReviewSettingsPage', () => ({
    ApiReviewSettingsPage: () => <div data-testid="api-review-settings-page" />,
}));

jest.mock('../pages/ApiHealthCheckPage', () => ({
    ApiHealthCheckPage: () => <div data-testid="api-health-check-page" />,
}));

jest.mock('../pages/GatewayInstancesPage', () => ({
    GatewayInstancesPage: () => <div data-testid="gateways-page" />,
}));

jest.mock('../pages/TlsCapturePage', () => ({
    TlsCapturePage: () => <div data-testid="tls-capture-page" />,
}));

jest.mock('../features/applications/components/detail', () => ({
    ApplicationDetailLayout: () => <div data-testid="application-detail-layout" />,
    ApplicationDetailIndexRedirect: () => null,
}));

jest.mock('../pages/ApplicationDetailSubscriptionPage', () => ({
    ApplicationDetailSubscriptionPage: () => null,
}));

jest.mock('../pages/AlertsPage', () => ({
    AlertsPage: () => <div data-testid="alerts-page" />,
}));

jest.mock('../pages/OrgAuditLogsPage', () => ({
    OrgAuditLogsPage: () => <div data-testid="org-audit-logs-page" />,
}));

jest.mock('../pages/EnvAuditLogsPage', () => ({
    EnvAuditLogsPage: () => <div data-testid="env-audit-logs-page" />,
}));

jest.mock('../features/alerts/pages/AlertsActivityPage', () => ({
    AlertsActivityPage: () => <div data-testid="alerts-activity-page" />,
}));

jest.mock('../features/alerts/pages/AlertFormPage', () => ({
    AlertFormPage: () => <div data-testid="alert-form-page" />,
}));

jest.mock('../pages/EnvironmentNotificationSettingsPage', () => ({
    EnvironmentNotificationSettingsPage: () => <div data-testid="environment-notification-settings-page" />,
}));

jest.mock('../pages/BroadcastsPage', () => ({
    BroadcastsPage: () => <div data-testid="broadcasts-page" />,
}));

jest.mock('../features/credentials/pages/CredentialsPage', () => ({
    CredentialsPage: () => <div data-testid="credentials-page" />,
}));
jest.mock('../features/credentials/pages/NewCredentialPage', () => ({
    NewCredentialPage: () => <div data-testid="new-credential-page" />,
}));
jest.mock('../features/credentials/pages/CredentialDetailPage', () => ({
    CredentialDetailPage: () => <div data-testid="credential-detail-page" />,
}));
jest.mock('../features/credentials/pages/EditCredentialPage', () => ({
    EditCredentialPage: () => <div data-testid="edit-credential-page" />,
}));
jest.mock('../pages/ClientRegistrationPage', () => ({
    ClientRegistrationPage: () => <div data-testid="client-registration-page" />,
}));

jest.mock('../pages/ClientRegistrationProviderPage', () => ({
    ClientRegistrationProviderPage: () => <div data-testid="client-registration-provider-page" />,
}));

function LocationProbe() {
    return <div data-testid="location">{useLocation().pathname}</div>;
}

function NavigationTypeProbe() {
    return <div data-testid="navigation-type">{useNavigationType()}</div>;
}

function renderIntegrationsUrl() {
    render(
        <MemoryRouter initialEntries={['/integrations']}>
            <AppRoutes />
            <LocationProbe />
            <NavigationTypeProbe />
        </MemoryRouter>,
    );
}

function renderApiScoreUrl(path = '/api-score') {
    render(
        <MemoryRouter initialEntries={[path]}>
            <AppRoutes />
            <LocationProbe />
            <NavigationTypeProbe />
        </MemoryRouter>,
    );
}

function enableApiScore() {
    mockUseApiScoreEnabled.mockReturnValue({ enabled: true, isFetched: true });
}

function renderPlatform(path = '/applications') {
    render(
        <MemoryRouter initialEntries={[path]}>
            <AppRoutes />
        </MemoryRouter>,
    );
}

type NavGroupProps = { label?: string; items: { key: string; title?: string; access?: string; href?: string }[] };

type LayoutConfig = {
    navigation?: { props?: { groups?: NavGroupProps[]; onItemSelect?: (key: string) => void } };
    contextSidebar?: {
        props?: {
            groups?: NavGroupProps[];
            onItemSelect?: (key: string) => void;
            children?: { props?: { groups?: NavGroupProps[]; onItemSelect?: (key: string) => void } };
        };
    };
    viewMode?: 'global' | 'context';
    breadcrumbs?: unknown;
};

function sectionLayout(): LayoutConfig | undefined {
    return layoutConfigs().findLast(config => 'breadcrumbs' in config);
}

function layoutConfigs(): LayoutConfig[] {
    return mockUseLayoutConfig.mock.calls.map(call => call[0] as LayoutConfig);
}

function primaryNav() {
    return layoutConfigs().findLast(config => config.navigation)?.navigation;
}

function contextSidebar() {
    return layoutConfigs().findLast(config => config.contextSidebar)?.contextSidebar;
}

function contextNav() {
    const sidebar = contextSidebar();
    return sidebar?.props?.children ?? sidebar;
}

function contextGroups(): NavGroupProps[] {
    return contextNav()?.props?.groups ?? [];
}

function visibleNavKeys(): string[] {
    return contextGroups().flatMap(group => group.items.map(item => item.key));
}

function navGroupItemKeys(groupLabel: string): string[] {
    return (
        contextGroups()
            .find(group => group.label === groupLabel)
            ?.items.map(item => item.key) ?? []
    );
}

function navItemAccess(key: string): string | undefined {
    return contextGroups()
        .flatMap(group => group.items)
        .find(item => item.key === key)?.access;
}

function primaryNavItems() {
    return primaryNav()?.props?.groups?.flatMap(group => group.items) ?? [];
}

function primaryNavKeys(): string[] {
    return primaryNavItems().map(item => item.key);
}

function navItemHref(key: string): string | undefined {
    return contextGroups()
        .flatMap(group => group.items)
        .find(item => item.key === key)?.href;
}

const APIM_BOOTSTRAP = {
    managementBaseURL: 'https://apim.test/management',
    gammaBaseURL: 'https://apim.test/gamma',
    organizationId: 'org-1',
};

const NO_INTEGRATIONS_RESPONSE = {
    data: [],
    pagination: { page: 1, perPage: 10, pageCount: 0, pageItemsCount: 0, totalCount: 0 },
};

const INTEGRATIONS_REQUEST_URL = 'https://apim.test/management/v2/environments/env-1/integrations?page=1&perPage=10';

function jsonResponse(body: unknown, status = 200) {
    return Promise.resolve(new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } }));
}

function okIntegrationsResponse() {
    return jsonResponse(NO_INTEGRATIONS_RESPONSE);
}

// 403 rather than 5xx so retryTransientRequest gives up after the first attempt: a retried request would
// only report isError after react-query's backoff, well past any reasonable wait budget.
function forbiddenIntegrationsResponse() {
    return jsonResponse({ httpStatus: 403, message: 'You do not have permission to list integrations.' }, 403);
}

// The API client resolves /constants.json then /ui/bootstrap before any environment-scoped call and caches
// the result process-wide, so both have to answer here for an integrations request to be attempted at all.
function spyOnApimFetch(integrationsResponse: () => Promise<Response> = okIntegrationsResponse) {
    resetApimClientForTests();
    return jest.spyOn(global, 'fetch').mockImplementation(input => {
        const url = String(input);
        if (url.endsWith('/constants.json')) return jsonResponse({ gammaBaseURL: APIM_BOOTSTRAP.gammaBaseURL });
        if (url.endsWith('/ui/bootstrap')) return jsonResponse(APIM_BOOTSTRAP);
        return integrationsResponse();
    });
}

const GATEWAY_INTEGRATION = { id: 'integration-gateway', name: 'Payments gateway', provider: 'aws-api-gateway', agentStatus: 'CONNECTED' };

const A2A_INTEGRATION = { id: 'integration-a2a', name: 'Support agents', provider: 'A2A', agentStatus: 'CONNECTED' };

function emptyFederatedApisResponse() {
    return jsonResponse({ data: [], pagination: { page: 1, perPage: 10, pageCount: 0, pageItemsCount: 0, totalCount: 0 } });
}

function spyOnIntegrationOverviewFetch(
    integration: { id: string },
    permissionsResponse: () => Promise<Response>,
    detailResponse: () => Promise<Response> = () => jsonResponse(integration),
) {
    resetApimClientForTests();
    return jest.spyOn(global, 'fetch').mockImplementation(input => {
        const url = String(input);
        if (url.endsWith('/constants.json')) return jsonResponse({ gammaBaseURL: APIM_BOOTSTRAP.gammaBaseURL });
        if (url.endsWith('/ui/bootstrap')) return jsonResponse(APIM_BOOTSTRAP);
        if (url.endsWith(`/integrations/${integration.id}/permissions`)) return permissionsResponse();
        if (url.includes(`/integrations/${integration.id}/apis?`)) return emptyFederatedApisResponse();
        if (url.endsWith(`/integrations/${integration.id}`)) return detailResponse();
        return jsonResponse({ httpStatus: 404, message: 'Not found' }, 404);
    });
}

function spyOnIntegrationCreateAndListFetch(created: { id: string }) {
    resetApimClientForTests();
    let createRequested = false;
    return jest.spyOn(global, 'fetch').mockImplementation((input, init) => {
        const url = String(input);
        if (url.endsWith('/constants.json')) return jsonResponse({ gammaBaseURL: APIM_BOOTSTRAP.gammaBaseURL });
        if (url.endsWith('/ui/bootstrap')) return jsonResponse(APIM_BOOTSTRAP);
        if (init?.method === 'POST' && url.endsWith('/integrations')) {
            createRequested = true;
            return jsonResponse(created);
        }
        if (url === INTEGRATIONS_REQUEST_URL) {
            return createRequested
                ? jsonResponse({ data: [created], pagination: { page: 1, perPage: 10, pageCount: 1, pageItemsCount: 1, totalCount: 1 } })
                : okIntegrationsResponse();
        }
        if (url.endsWith(`/integrations/${created.id}/permissions`)) return jsonResponse({ DEFINITION: 'R' });
        if (url.includes(`/integrations/${created.id}/apis?`)) return emptyFederatedApisResponse();
        if (url.endsWith(`/integrations/${created.id}`)) return jsonResponse(created);
        return jsonResponse({ httpStatus: 404, message: 'Not found' }, 404);
    });
}

function renderIntegrationOverviewUrl(integrationId: string) {
    renderIntegrationPath(`/integrations/${integrationId}`);
}

function renderIntegrationPath(path: string) {
    return render(
        <MemoryRouter initialEntries={[path]}>
            <AppRoutes />
            <LocationProbe />
        </MemoryRouter>,
    );
}

function integrationsRequestUrls(fetchSpy: ReturnType<typeof spyOnApimFetch>): string[] {
    return fetchSpy.mock.calls.map(([input]) => String(input)).filter(url => /integration/i.test(url));
}

function integrationCreateRequestUrls(fetchSpy: ReturnType<typeof spyOnApimFetch>): string[] {
    return fetchSpy.mock.calls
        .filter(([input, init]) => init?.method === 'POST' && /\/integrations(\?|$)/.test(String(input)))
        .map(([input]) => String(input));
}

describe('AppRoutes', () => {
    beforeEach(() => {
        mockUseLayoutConfig.mockClear();
        mockUseModuleRouting.mockReturnValue({
            activeNavKey: 'applications',
            navigateToKey: jest.fn(),
            rootPath: '/platform',
        });
        mockUseRealIntegrationsPage = false;
        mockUseEnvironment.mockReset().mockReturnValue({ id: 'env-1' });
        mockUseHasPermission.mockReset().mockReturnValue(true);
        mockUseHasFeature.mockReset().mockReturnValue(true);
        mockUseHasEnvironmentPermission.mockReset().mockReturnValue(true);
        mockUseEnvironmentPermissionGrant.mockReset().mockReturnValue(true);
        mockUseEnvironmentPermissionsReady.mockReturnValue(true);
        mockPermissionListeners.clear();
        mockPermissionStoreVersion = 0;
        mockLicenseListeners.clear();
        // Null on both stores is what the host reports before it pushes anything: entitlement stays
        // unknown until a license lands, and null settings are ConsoleSettingsProvider's pre-fetch value.
        mockLicense = null;
        mockUseConsoleSettings.mockReset().mockReturnValue(null);
        mockUseConsoleSettingsReady.mockReset().mockReturnValue(true);
        // The denial store is module state; a switch to an unused environment id clears it.
        resetDeniedNavItemsForEnvironment(`reset-${(deniedNavItemResetCount += 1)}`);
        mockUseEnvironmentDictionaries.mockReturnValue({
            data: [],
            isLoading: false,
            isError: false,
            error: null,
        } as unknown as ReturnType<typeof useEnvironmentDictionaries>);
        mockUseEnvironmentMetadata.mockReturnValue({
            data: [],
            isLoading: false,
            isError: false,
            error: null,
        } as unknown as ReturnType<typeof useEnvironmentMetadata>);
        mockUseApiScoreEnabled.mockReturnValue({ enabled: false, isFetched: true });
    });

    it('routes to the Applications page under the platform module', () => {
        renderPlatform();

        expect(screen.getByTestId('applications-page')).not.toBeNull();
    });

    it('routes to the Users page under the platform module', () => {
        render(
            <MemoryRouter initialEntries={['/users']}>
                <AppRoutes />
            </MemoryRouter>,
        );

        expect(screen.getByTestId('users-page')).not.toBeNull();
    });

    it('routes to the Groups page under the platform module', () => {
        render(
            <MemoryRouter initialEntries={['/groups']}>
                <AppRoutes />
            </MemoryRouter>,
        );

        expect(screen.getByTestId('groups-page')).not.toBeNull();
    });

    it('routes to the Group detail page under the platform module', () => {
        render(
            <MemoryRouter initialEntries={['/groups/group-1']}>
                <AppRoutes />
            </MemoryRouter>,
        );

        expect(screen.getByTestId('group-detail-page')).not.toBeNull();
    });

    it('routes to the Roles page under the platform module', () => {
        render(
            <MemoryRouter initialEntries={['/roles']}>
                <AppRoutes />
            </MemoryRouter>,
        );

        expect(screen.getByTestId('roles-page')).not.toBeNull();
    });

    it('routes to the Role form page for create and edit', () => {
        render(
            <MemoryRouter initialEntries={['/roles/API']}>
                <AppRoutes />
            </MemoryRouter>,
        );
        expect(screen.getByTestId('role-form-page')).not.toBeNull();
    });

    it('routes to the Role members page', () => {
        render(
            <MemoryRouter initialEntries={['/roles/ORGANIZATION/ADMIN/members']}>
                <AppRoutes />
            </MemoryRouter>,
        );

        expect(screen.getByTestId('role-members-page')).not.toBeNull();
    });

    it('routes a direct Integrations URL visit to the Integrations page without redirecting', () => {
        mockUseConsoleSettings.mockReturnValue({ federation: { enabled: true } });
        mockSetLicense(ENTITLED_LICENSE);

        render(
            <MemoryRouter initialEntries={['/integrations']}>
                <AppRoutes />
                <LocationProbe />
            </MemoryRouter>,
        );

        expect(screen.getByTestId('integrations-page')).not.toBeNull();
        expect(screen.getByTestId('location').textContent).toBe('/integrations');
    });

    it('shows the Integrations nav item next to Applications when the gate passes with no integrations configured', () => {
        mockUseConsoleSettings.mockReturnValue({ federation: { enabled: true } });
        mockSetLicense(ENTITLED_LICENSE);

        renderPlatform();

        expect(navGroupItemKeys('APIs & Assets')).toEqual([
            'applications',
            'integrations',
            'metadata',
            'dictionaries',
            'user-fields',
            'shared-policy-groups',
            'broadcasts',
        ]);
        expect(navItemAccess('integrations')).toBeUndefined();
    });

    it('shows the API Score nav item immediately after Applications when scoring is enabled', () => {
        enableApiScore();
        mockUseConsoleSettings.mockReturnValue({ federation: { enabled: true } });
        mockSetLicense(ENTITLED_LICENSE);

        renderPlatform();

        expect(navGroupItemKeys('APIs & Assets')).toEqual([
            'applications',
            'api-score',
            'integrations',
            'metadata',
            'dictionaries',
            'user-fields',
            'shared-policy-groups',
            'broadcasts',
        ]);
    });

    it('hides the API Score nav item when apiScore.enabled is false', () => {
        renderPlatform();

        expect(visibleNavKeys()).not.toContain('api-score');
    });

    it('hides the API Score nav item when the user lacks environment-integration-r', () => {
        enableApiScore();
        denyPermissions('environment-integration-r');

        renderPlatform();

        expect(visibleNavKeys()).not.toContain('api-score');
    });

    it('routes a direct API Score URL visit to the Overview tab when scoring is enabled', () => {
        enableApiScore();

        renderApiScoreUrl();

        expect(screen.getByTestId('api-score-dashboard-page')).not.toBeNull();
        expect(screen.getByRole('heading', { name: 'API Score' })).not.toBeNull();
        expect(screen.getByTestId('location').textContent).toBe('/api-score');
        expect(screen.getByRole('link', { name: 'Rulesets & Functions' })).not.toBeNull();
    });

    it('routes the Rulesets & Functions tab under API Score', () => {
        enableApiScore();

        renderApiScoreUrl('/api-score/rulesets');

        expect(screen.getByTestId('api-score-rulesets-page')).not.toBeNull();
        expect(screen.getByTestId('location').textContent).toBe('/api-score/rulesets');
        expect(screen.getByRole('link', { name: 'Overview' })).not.toBeNull();
    });

    it('opens ruleset import outside the Overview/Rulesets tabs', () => {
        enableApiScore();

        renderApiScoreUrl('/api-score/rulesets/import');

        expect(screen.getByTestId('import-api-score-ruleset-page')).not.toBeNull();
        expect(screen.queryByTestId('api-score-rulesets-page')).toBeNull();
        expect(screen.queryByRole('link', { name: 'Rulesets & Functions' })).toBeNull();
        expect(screen.getByTestId('location').textContent).toBe('/api-score/rulesets/import');
    });

    it('opens function import outside the Overview/Rulesets tabs', () => {
        enableApiScore();

        renderApiScoreUrl('/api-score/rulesets/import-function');

        expect(screen.getByTestId('import-scoring-function-page')).not.toBeNull();
        expect(screen.queryByRole('link', { name: 'Overview' })).toBeNull();
        expect(screen.getByTestId('location').textContent).toBe('/api-score/rulesets/import-function');
    });

    it('opens ruleset edit outside the Overview/Rulesets tabs', () => {
        enableApiScore();

        renderApiScoreUrl('/api-score/rulesets/rs-1/edit');

        expect(screen.getByTestId('edit-api-score-ruleset-page')).not.toBeNull();
        expect(screen.queryByRole('link', { name: 'Rulesets & Functions' })).toBeNull();
        expect(screen.getByTestId('location').textContent).toBe('/api-score/rulesets/rs-1/edit');
    });

    it('redirects a direct API Score URL visit to Applications when scoring is disabled', () => {
        renderApiScoreUrl();

        expect(screen.queryByTestId('api-score-dashboard-page')).toBeNull();
        expect(screen.getByTestId('applications-page')).not.toBeNull();
        expect(screen.getByTestId('location').textContent).toBe('/applications');
        expect(screen.getByTestId('navigation-type').textContent).toBe('REPLACE');
    });

    it('redirects a direct API Score URL visit to Applications when the user lacks environment-integration-r', () => {
        enableApiScore();
        denyPermissions('environment-integration-r');

        renderApiScoreUrl();

        expect(screen.queryByTestId('api-score-dashboard-page')).toBeNull();
        expect(screen.getByTestId('applications-page')).not.toBeNull();
        expect(screen.getByTestId('location').textContent).toBe('/applications');
    });

    it('lands on the API Score page from the platform index when API Score is the only visible item', () => {
        grantOnlyPermissions('environment-integration-r');
        enableApiScore();

        render(
            <MemoryRouter initialEntries={['/']}>
                <AppRoutes />
                <LocationProbe />
            </MemoryRouter>,
        );

        expect(screen.getByTestId('location').textContent).toBe('/api-score');
        expect(screen.getByTestId('api-score-dashboard-page')).not.toBeNull();
        expect(screen.queryByTestId('platform-no-access-page')).toBeNull();
    });

    it('hides the Integrations nav item when Federation is not enabled for the organization', () => {
        mockUseConsoleSettings.mockReturnValue({ federation: { enabled: false } });
        mockSetLicense(ENTITLED_LICENSE);

        renderPlatform();

        expect(visibleNavKeys()).not.toContain('integrations');
    });

    it('hides the Integrations nav item when console settings carry no federation flag at all', () => {
        mockUseConsoleSettings.mockReturnValue({});
        mockSetLicense(ENTITLED_LICENSE);

        renderPlatform();

        expect(visibleNavKeys()).not.toContain('integrations');
    });

    it('hides the Integrations nav item when the user lacks environment-integration-r', () => {
        mockUseConsoleSettings.mockReturnValue({ federation: { enabled: true } });
        mockSetLicense(ENTITLED_LICENSE);
        denyPermissions('environment-integration-r');

        renderPlatform();

        expect(visibleNavKeys()).not.toContain('integrations');
    });

    it.each([
        ['an oss-tier license', OSS_LICENSE],
        ['an expired license', EXPIRED_LICENSE],
        ['no license reported yet', null],
    ])('hides the Integrations nav item entirely, not as a locked item, with %s', (_case, license) => {
        mockUseConsoleSettings.mockReturnValue({ federation: { enabled: true } });
        mockSetLicense(license);

        renderPlatform();

        expect(visibleNavKeys()).not.toContain('integrations');
    });

    it('redirects a direct Integrations URL visit to Applications when the user lacks environment-integration-r', () => {
        mockUseConsoleSettings.mockReturnValue({ federation: { enabled: true } });
        mockSetLicense(ENTITLED_LICENSE);
        denyPermissions('environment-integration-r');

        renderIntegrationsUrl();

        expect(screen.queryByTestId('integrations-page')).toBeNull();
        expect(screen.getByTestId('applications-page')).not.toBeNull();
        expect(screen.getByTestId('location').textContent).toBe('/applications');
        expect(screen.getByTestId('navigation-type').textContent).toBe('REPLACE');
    });

    it.each([
        ['Federation is not enabled for the organization', { federation: { enabled: false } }, ENTITLED_LICENSE],
        ['the installed license tier is oss', { federation: { enabled: true } }, OSS_LICENSE],
        ['the license has expired', { federation: { enabled: true } }, EXPIRED_LICENSE],
        ['no license has been reported yet', { federation: { enabled: true } }, null],
    ])('redirects a direct Integrations URL visit to Applications when %s', (_case, consoleSettings, license) => {
        mockUseConsoleSettings.mockReturnValue(consoleSettings);
        mockSetLicense(license);

        renderIntegrationsUrl();

        expect(screen.queryByTestId('integrations-page')).toBeNull();
        expect(screen.getByTestId('applications-page')).not.toBeNull();
        expect(screen.getByTestId('location').textContent).toBe('/applications');
        expect(screen.getByTestId('navigation-type').textContent).toBe('REPLACE');
    });

    it('redirects a refused Integrations visit to the landing item when the user cannot see Applications', () => {
        grantOnlyPermissions('environment-integration-r', 'organization-settings-r', 'organization-tenant-r');
        mockUseConsoleSettings.mockReturnValue({ federation: { enabled: false } });
        mockSetLicense(ENTITLED_LICENSE);

        renderIntegrationsUrl();

        expect(screen.queryByTestId('integrations-page')).toBeNull();
        expect(screen.getByTestId('tenants-page')).not.toBeNull();
        expect(screen.getByTestId('location').textContent).toBe('/tenants');
    });

    it('lands on the Integrations page from the platform index when Integrations is the only visible item', () => {
        grantOnlyPermissions('environment-integration-r');
        mockUseConsoleSettings.mockReturnValue({ federation: { enabled: true } });
        mockSetLicense(ENTITLED_LICENSE);

        render(
            <MemoryRouter initialEntries={['/']}>
                <AppRoutes />
                <LocationProbe />
            </MemoryRouter>,
        );

        expect(screen.getByTestId('location').textContent).toBe('/integrations');
        expect(screen.getByTestId('integrations-page')).not.toBeNull();
        expect(screen.queryByTestId('platform-no-access-page')).toBeNull();
    });

    it('warns once while Federation is enabled and no license has been reported', () => {
        const warn = jest.spyOn(console, 'warn').mockImplementation(() => undefined);
        mockUseConsoleSettings.mockReturnValue({ federation: { enabled: true } });

        renderPlatform();

        expect(warn).toHaveBeenCalledTimes(1);
        warn.mockRestore();
    });

    it('does not repeat the unreported-license warning across a re-render', () => {
        const warn = jest.spyOn(console, 'warn').mockImplementation(() => undefined);
        mockUseConsoleSettings.mockReturnValue({ federation: { enabled: true } });
        renderPlatform();

        act(() => {
            emitPermissionChange();
        });

        expect(warn).toHaveBeenCalledTimes(1);
        warn.mockRestore();
    });

    it('does not warn a second time when the refused visit is to the Integrations route itself', () => {
        const warn = jest.spyOn(console, 'warn').mockImplementation(() => undefined);
        mockUseConsoleSettings.mockReturnValue({ federation: { enabled: true } });

        renderIntegrationsUrl();

        expect(screen.queryByTestId('integrations-page')).toBeNull();
        expect(warn).toHaveBeenCalledTimes(1);
        warn.mockRestore();
    });

    it.each([
        ['the license tier is oss', { federation: { enabled: true } }, OSS_LICENSE],
        ['the license has expired', { federation: { enabled: true } }, EXPIRED_LICENSE],
        ['Federation is not enabled', { federation: { enabled: false } }, null],
    ])('stays quiet when %s, which answers the entitlement question', (_case, consoleSettings, license) => {
        const warn = jest.spyOn(console, 'warn').mockImplementation(() => undefined);
        mockUseConsoleSettings.mockReturnValue(consoleSettings);
        mockSetLicense(license);

        renderPlatform();

        expect(warn).not.toHaveBeenCalled();
        warn.mockRestore();
    });

    it('lands on the Integrations page when the Integrations nav item is selected', () => {
        const navigateToKey = jest.fn();
        mockUseModuleRouting.mockReturnValue({ activeNavKey: 'applications', navigateToKey, rootPath: '/platform' });
        mockUseConsoleSettings.mockReturnValue({ federation: { enabled: true } });
        mockSetLicense(ENTITLED_LICENSE);
        renderPlatform();
        expect(visibleNavKeys()).toContain('integrations');

        contextNav()?.props?.onItemSelect?.('integrations');

        expect(navigateToKey).toHaveBeenCalledWith('integrations');
        renderPlatform(`/${ROUTES.integrations.path}`);
        expect(screen.getByTestId('integrations-page')).not.toBeNull();
    });

    it('surfaces no error notification while the Integrations gate runs without environment-integration-r', async () => {
        mockUseRealIntegrationsPage = true;
        const fetchSpy = spyOnApimFetch(forbiddenIntegrationsResponse);
        const notifyError = jest.spyOn(notify, 'error').mockImplementation(() => undefined);
        mockUseConsoleSettings.mockReturnValue({ federation: { enabled: true } });
        mockSetLicense(ENTITLED_LICENSE);
        denyPermissions('environment-integration-r');

        renderPlatform();
        renderIntegrationsUrl();

        // A refused route starts no async work, so there is nothing to await here: only waitFor's own
        // timeout gives the mount path — bootstrap, list request, error state, notify effect — time to run.
        await expect(waitFor(() => expect(notifyError).toHaveBeenCalled())).rejects.toThrow();
        notifyError.mockRestore();
        fetchSpy.mockRestore();
    });

    // Positive control for the assertion above: the same failing integrations response does reach
    // notify.error once the gate lets the page mount, so silence there means the gate refused the route.
    it('surfaces an error notification once the gate lets the Integrations page mount and its list request fails', async () => {
        mockUseRealIntegrationsPage = true;
        const fetchSpy = spyOnApimFetch(forbiddenIntegrationsResponse);
        const notifyError = jest.spyOn(notify, 'error').mockImplementation(() => undefined);
        mockUseConsoleSettings.mockReturnValue({ federation: { enabled: true } });
        mockSetLicense(ENTITLED_LICENSE);

        renderIntegrationsUrl();

        expect(await screen.findByText('Integrations could not be loaded. Please refresh and try again.')).not.toBeNull();
        expect(notifyError).toHaveBeenCalledWith(
            expect.any(ApimApiError),
            'Integrations could not be loaded. Please refresh and try again.',
        );
        notifyError.mockRestore();
        fetchSpy.mockRestore();
    });

    it('requests no integrations endpoint while deciding whether Integrations is available', async () => {
        mockUseRealIntegrationsPage = true;
        const fetchSpy = spyOnApimFetch();
        mockUseConsoleSettings.mockReturnValue({ federation: { enabled: true } });
        mockSetLicense(ENTITLED_LICENSE);
        denyPermissions('environment-integration-r');

        renderPlatform();
        renderIntegrationsUrl();
        await act(async () => {});

        expect(integrationsRequestUrls(fetchSpy)).toEqual([]);
        fetchSpy.mockRestore();
    });

    // Positive control for the assertion above: it proves the real page does reach the endpoint, so an
    // empty list there means the gate refused the route rather than that no fetch was ever reachable.
    it('requests the integrations endpoint once the gate lets the Integrations page mount', async () => {
        mockUseRealIntegrationsPage = true;
        const fetchSpy = spyOnApimFetch();
        mockUseConsoleSettings.mockReturnValue({ federation: { enabled: true } });
        mockSetLicense(ENTITLED_LICENSE);

        renderIntegrationsUrl();

        expect(await screen.findByText('No integrations yet')).not.toBeNull();
        expect(integrationsRequestUrls(fetchSpy)).toEqual([INTEGRATIONS_REQUEST_URL]);
        fetchSpy.mockRestore();
    });

    it('opens a gateway-style integration overview on the shared integration id route, showing its name and provider', async () => {
        const integration = GATEWAY_INTEGRATION;
        const fetchSpy = spyOnIntegrationOverviewFetch(integration, () => jsonResponse({ DEFINITION: 'R' }));
        mockUseConsoleSettings.mockReturnValue({ federation: { enabled: true } });
        mockSetLicense(ENTITLED_LICENSE);

        renderIntegrationOverviewUrl(integration.id);

        const overview = await screen.findByTestId('integration-overview-page');
        expect(await within(overview).findByRole('heading', { name: integration.name })).not.toBeNull();
        expect(within(overview).getByText('AWS API Gateway')).not.toBeNull();
        expect(screen.getByTestId('location').textContent).toBe(`/integrations/${integration.id}`);
        fetchSpy.mockRestore();
    });

    it('redirects a direct visit to an A2A integration overview back to the Integrations list', async () => {
        const fetchSpy = spyOnIntegrationOverviewFetch(A2A_INTEGRATION, () => jsonResponse({ DEFINITION: 'R' }));
        mockUseConsoleSettings.mockReturnValue({ federation: { enabled: true } });
        mockSetLicense(ENTITLED_LICENSE);

        renderIntegrationOverviewUrl(A2A_INTEGRATION.id);

        await waitFor(() => expect(screen.getByTestId('location').textContent).toBe('/integrations'));
        expect(screen.queryByTestId('integration-overview-page')).toBeNull();
        expect(screen.getByTestId('integrations-page')).not.toBeNull();
        expect(screen.queryByText(A2A_INTEGRATION.name)).toBeNull();
        fetchSpy.mockRestore();
    });

    it('opens the create-integration page on its provider-selection step instead of reading new as an integration id', async () => {
        const fetchSpy = spyOnApimFetch();
        mockUseConsoleSettings.mockReturnValue({ federation: { enabled: true } });
        mockSetLicense(ENTITLED_LICENSE);

        renderIntegrationPath('/integrations/new');

        expect(await screen.findByRole('heading', { name: 'Create a new integration' })).not.toBeNull();
        expect(
            ['API gateways', 'Event brokers'].flatMap(group => within(screen.getByRole('region', { name: group })).getAllByRole('button')),
        ).toHaveLength(9);
        expect(screen.queryByTestId('integration-overview-page')).toBeNull();
        expect(screen.getByTestId('location').textContent).toBe('/integrations/new');
        expect(integrationsRequestUrls(fetchSpy)).toEqual([]);
        fetchSpy.mockRestore();
    });

    it.each([
        ['the installed license tier is oss', { federation: { enabled: true } }, OSS_LICENSE],
        ['the license has expired', { federation: { enabled: true } }, EXPIRED_LICENSE],
        ['Federation is not enabled for the organization', { federation: { enabled: false } }, ENTITLED_LICENSE],
    ])('keeps a user allowed to create integrations off the create-integration page when %s', async (_case, consoleSettings, license) => {
        const fetchSpy = spyOnApimFetch();
        mockUseConsoleSettings.mockReturnValue(consoleSettings);
        mockSetLicense(license);

        renderIntegrationPath('/integrations/new');
        await act(async () => {});

        expect(screen.queryByRole('heading', { name: 'Create a new integration' })).toBeNull();
        expect(screen.queryByRole('textbox', { name: 'Filter providers' })).toBeNull();
        expect(screen.getByTestId('location').textContent).not.toBe('/integrations/new');
        fetchSpy.mockRestore();
    });

    it('redirects a direct create-integration visit to the Integrations list when the user lacks environment-integration-c', async () => {
        const fetchSpy = spyOnApimFetch();
        mockUseConsoleSettings.mockReturnValue({ federation: { enabled: true } });
        mockSetLicense(ENTITLED_LICENSE);
        denyPermissions('environment-integration-c');

        renderIntegrationPath('/integrations/new');
        await act(async () => {});

        expect(screen.queryByRole('heading', { name: 'Create a new integration' })).toBeNull();
        expect(screen.queryByRole('textbox', { name: 'Filter providers' })).toBeNull();
        expect(screen.getByTestId('location').textContent).toBe('/integrations');
        fetchSpy.mockRestore();
    });

    // The list stays mounted while the create runs so only the create's invalidation, not a remount, can refetch it.
    it('shows the created integration in the Integrations list under the entered name after a successful create', async () => {
        mockUseRealIntegrationsPage = true;
        const user = userEvent.setup();
        const created = { id: 'created-1', name: 'My integration', provider: 'mulesoft', agentStatus: 'CONNECTED' };
        const fetchSpy = spyOnIntegrationCreateAndListFetch(created);
        mockUseConsoleSettings.mockReturnValue({ federation: { enabled: true } });
        mockSetLicense(ENTITLED_LICENSE);

        const listView = render(
            <MemoryRouter initialEntries={['/integrations']}>
                <AppRoutes />
            </MemoryRouter>,
        );
        expect(await within(listView.container).findByText('No integrations yet')).not.toBeNull();

        const createView = renderIntegrationPath('/integrations/new');
        await user.click(await screen.findByRole('button', { name: /^MuleSoft/ }));
        await user.type(screen.getByRole('textbox', { name: /^Name/ }), created.name);
        await user.click(within(createView.container).getByRole('button', { name: 'Create integration' }));
        await waitFor(() => expect(screen.getByTestId('location').textContent).toBe(`/integrations/${created.id}`));

        expect(integrationCreateRequestUrls(fetchSpy)).toEqual(['https://apim.test/management/v2/environments/env-1/integrations']);
        expect(await within(listView.container).findByRole('link', { name: created.name })).not.toBeNull();
        fetchSpy.mockRestore();
    });

    it('returns to the Integrations list from the create-integration page Back button', async () => {
        const user = userEvent.setup();
        const fetchSpy = spyOnApimFetch();
        mockUseConsoleSettings.mockReturnValue({ federation: { enabled: true } });
        mockSetLicense(ENTITLED_LICENSE);

        renderIntegrationPath('/integrations/new');
        await user.click(await screen.findByRole('button', { name: 'Back to Integrations' }));

        expect(screen.getByTestId('location').textContent).toBe('/integrations');
        fetchSpy.mockRestore();
    });

    // Each row uses its own integration id because AppRoutes shares one QueryClient across tests: a cached
    // grant for the same id from the test above would otherwise let the overview mount before the refetch.
    it.each([
        [
            'a gateway-style integration with no permissions',
            { ...GATEWAY_INTEGRATION, id: 'gateway-no-permissions' },
            () => jsonResponse({}),
        ],
        [
            'a gateway-style integration without definition read',
            { ...GATEWAY_INTEGRATION, id: 'gateway-definition-create-only' },
            () => jsonResponse({ DEFINITION: 'C' }),
        ],
        [
            'a gateway-style integration whose permissions request fails',
            { ...GATEWAY_INTEGRATION, id: 'gateway-permissions-failed' },
            forbiddenIntegrationsResponse,
        ],
    ])(
        'redirects a direct visit to %s back to the Integrations list without loading its details',
        async (_case, integration, permissionsResponse) => {
            const fetchSpy = spyOnIntegrationOverviewFetch(integration, permissionsResponse);
            mockUseConsoleSettings.mockReturnValue({ federation: { enabled: true } });
            mockSetLicense(ENTITLED_LICENSE);

            renderIntegrationOverviewUrl(integration.id);

            await waitFor(() => expect(screen.getByTestId('location').textContent).toBe('/integrations'));
            expect(screen.queryByTestId('integration-overview-page')).toBeNull();
            expect(screen.getByTestId('integrations-page')).not.toBeNull();
            expect(
                fetchSpy.mock.calls.map(([input]) => String(input)).filter(url => url.endsWith(`/integrations/${integration.id}`)),
            ).toEqual([]);
            fetchSpy.mockRestore();
        },
    );

    it('keeps a direct overview visit on its URL without loading details while the integration permissions request is pending', async () => {
        const integration = { ...GATEWAY_INTEGRATION, id: 'gateway-permissions-pending' };
        const fetchSpy = spyOnIntegrationOverviewFetch(integration, () => new Promise<Response>(() => undefined));
        mockUseConsoleSettings.mockReturnValue({ federation: { enabled: true } });
        mockSetLicense(ENTITLED_LICENSE);

        renderIntegrationOverviewUrl(integration.id);

        await waitFor(() =>
            expect(
                fetchSpy.mock.calls
                    .map(([input]) => String(input))
                    .filter(url => url.endsWith(`/integrations/${integration.id}/permissions`)),
            ).toHaveLength(1),
        );
        expect(screen.queryByTestId('integration-overview-page')).toBeNull();
        expect(screen.queryByTestId('integrations-page')).toBeNull();
        expect(screen.getByTestId('location').textContent).toBe(`/integrations/${integration.id}`);
        expect(fetchSpy.mock.calls.map(([input]) => String(input)).filter(url => url.endsWith(`/integrations/${integration.id}`))).toEqual(
            [],
        );
        fetchSpy.mockRestore();
    });

    it('keeps a direct overview visit on its URL without requesting permissions or details while no environment is selected', async () => {
        const integration = { ...GATEWAY_INTEGRATION, id: 'gateway-no-environment' };
        const fetchSpy = spyOnIntegrationOverviewFetch(integration, () => jsonResponse({ DEFINITION: 'R' }));
        mockUseEnvironment.mockReturnValue(undefined);
        mockUseConsoleSettings.mockReturnValue({ federation: { enabled: true } });
        mockSetLicense(ENTITLED_LICENSE);

        // Bootstrap up front so a permissions request built from a missing environment would be sent right after
        // mount instead of waiting on the client bootstrap, and the flush below lets it land.
        await loadApimBootstrap();

        renderIntegrationOverviewUrl(integration.id);

        await act(() => new Promise(resolve => setTimeout(resolve, 0)));
        expect(screen.getByTestId('location').textContent).toBe(`/integrations/${integration.id}`);
        expect(screen.queryByTestId('integration-overview-page')).toBeNull();
        expect(screen.queryByTestId('integrations-page')).toBeNull();
        expect(screen.queryByText(integration.name)).toBeNull();
        const requestedUrls = fetchSpy.mock.calls.map(([input]) => String(input));
        expect(requestedUrls.filter(url => url.endsWith(`/integrations/${integration.id}/permissions`))).toEqual([]);
        expect(requestedUrls.filter(url => url.endsWith(`/integrations/${integration.id}`))).toEqual([]);
        fetchSpy.mockRestore();
    });

    it('warns once with the integration id when the overview permissions request fails', async () => {
        const integration = { ...GATEWAY_INTEGRATION, id: 'gateway-permissions-failed-warning' };
        const warn = jest.spyOn(console, 'warn').mockImplementation(() => undefined);
        const fetchSpy = spyOnIntegrationOverviewFetch(integration, forbiddenIntegrationsResponse);
        mockUseConsoleSettings.mockReturnValue({ federation: { enabled: true } });
        mockSetLicense(ENTITLED_LICENSE);

        renderIntegrationOverviewUrl(integration.id);

        await waitFor(() => expect(screen.getByTestId('location').textContent).toBe('/integrations'));
        expect(warn).toHaveBeenCalledTimes(1);
        expect(String(warn.mock.calls[0][0])).toContain(integration.id);
        fetchSpy.mockRestore();
        warn.mockRestore();
    });

    it('does not warn when the overview permissions request resolves without definition read', async () => {
        const integration = { ...GATEWAY_INTEGRATION, id: 'gateway-definition-create-only-no-warning' };
        const warn = jest.spyOn(console, 'warn').mockImplementation(() => undefined);
        const fetchSpy = spyOnIntegrationOverviewFetch(integration, () => jsonResponse({ DEFINITION: 'C' }));
        mockUseConsoleSettings.mockReturnValue({ federation: { enabled: true } });
        mockSetLicense(ENTITLED_LICENSE);

        renderIntegrationOverviewUrl(integration.id);

        await waitFor(() => expect(screen.getByTestId('location').textContent).toBe('/integrations'));
        expect(warn).not.toHaveBeenCalled();
        fetchSpy.mockRestore();
        warn.mockRestore();
    });

    it.each([
        [
            'a gateway-style integration when the user lacks environment-integration-r',
            { ...GATEWAY_INTEGRATION, id: 'gateway-no-environment-read' },
            { federation: { enabled: true } },
            ENTITLED_LICENSE,
            ['environment-integration-r'],
        ],
        [
            'a gateway-style integration when Federation is not enabled for the organization',
            { ...GATEWAY_INTEGRATION, id: 'gateway-federation-disabled' },
            { federation: { enabled: false } },
            ENTITLED_LICENSE,
            [],
        ],
        [
            'a gateway-style integration when the installed license tier is oss',
            { ...GATEWAY_INTEGRATION, id: 'gateway-oss-license' },
            { federation: { enabled: true } },
            OSS_LICENSE,
            [],
        ],
    ])(
        'redirects a direct overview visit to %s the same way as the list, without any integration request',
        async (_case, integration, consoleSettings, license, deniedPermissions) => {
            const fetchSpy = spyOnIntegrationOverviewFetch(integration, () => jsonResponse({ DEFINITION: 'R' }));
            mockUseConsoleSettings.mockReturnValue(consoleSettings);
            mockSetLicense(license);
            denyPermissions(...deniedPermissions);

            renderIntegrationOverviewUrl(integration.id);

            await waitFor(() => expect(screen.getByTestId('location').textContent).toBe('/applications'));
            expect(screen.queryByTestId('integration-overview-page')).toBeNull();
            expect(screen.getByTestId('applications-page')).not.toBeNull();
            expect(integrationsRequestUrls(fetchSpy)).toEqual([]);
            fetchSpy.mockRestore();
        },
    );

    it('raises one error notification and shows no name, provider or agent status when the overview details request returns 404', async () => {
        const integration = { ...GATEWAY_INTEGRATION, id: 'gateway-details-not-found' };
        const fetchSpy = spyOnIntegrationOverviewFetch(
            integration,
            () => jsonResponse({ DEFINITION: 'R' }),
            () => jsonResponse({ httpStatus: 404, message: 'Integration not found' }, 404),
        );
        const notifyError = jest.spyOn(notify, 'error').mockImplementation(() => undefined);
        mockUseConsoleSettings.mockReturnValue({ federation: { enabled: true } });
        mockSetLicense(ENTITLED_LICENSE);

        renderIntegrationOverviewUrl(integration.id);

        await waitFor(() =>
            expect(notifyError).toHaveBeenCalledWith(
                expect.any(ApimApiError),
                'Integration could not be loaded. Please refresh and try again.',
            ),
        );
        expect(notifyError).toHaveBeenCalledTimes(1);
        const overview = screen.getByTestId('integration-overview-page');
        await waitFor(() => expect(overview.textContent).toBe('Integration could not be loaded. Please refresh and try again.'));
        expect(within(overview).queryByRole('heading')).toBeNull();
        expect(screen.getByTestId('location').textContent).toBe(`/integrations/${integration.id}`);
        notifyError.mockRestore();
        fetchSpy.mockRestore();
    });

    it.each([
        ['CONNECTED', 'Connected', 'Disconnected', false],
        ['DISCONNECTED', 'Disconnected', 'Connected', true],
    ])(
        'shows the agent connection state a gateway-style integration reports as %s on its overview',
        async (agentStatus, shownLabel, hiddenLabel, showsGuidance) => {
            const integration = { ...GATEWAY_INTEGRATION, id: `gateway-agent-${agentStatus.toLowerCase()}`, agentStatus };
            const fetchSpy = spyOnIntegrationOverviewFetch(integration, () => jsonResponse({ DEFINITION: 'R' }));
            mockUseConsoleSettings.mockReturnValue({ federation: { enabled: true } });
            mockSetLicense(ENTITLED_LICENSE);

            renderIntegrationOverviewUrl(integration.id);

            const section = await screen.findByTestId('integration-agent-connection');
            expect(within(section).getByRole('heading', { name: 'Agent Connection' })).not.toBeNull();
            expect(within(section).getByText(shownLabel)).not.toBeNull();
            expect(within(section).queryByText(hiddenLabel)).toBeNull();
            expect(screen.queryByTestId('integration-agent-disconnected-banner') !== null).toBe(showsGuidance);
            if (showsGuidance) {
                expect(screen.getByText(/Check your agent status/)).not.toBeNull();
            } else {
                expect(screen.queryByText(/Check your agent status/)).toBeNull();
            }
            fetchSpy.mockRestore();
        },
    );

    it('opens the Configuration page from the Configuration entry on the detail page of an integration the user can update', async () => {
        const user = userEvent.setup();
        const integration = { ...GATEWAY_INTEGRATION, id: 'integration-1' };
        const fetchSpy = spyOnIntegrationOverviewFetch(integration, () => jsonResponse({ DEFINITION: 'RU' }));
        mockUseConsoleSettings.mockReturnValue({ federation: { enabled: true } });
        mockSetLicense(ENTITLED_LICENSE);

        renderIntegrationOverviewUrl(integration.id);
        await user.click(await screen.findByRole('link', { name: 'Configuration' }));

        expect(screen.getByTestId('location').textContent).toBe('/integrations/integration-1/configuration');
        fetchSpy.mockRestore();
    });

    it('lists a General tab on the Configuration page of an integration the user can update', async () => {
        const integration = { ...GATEWAY_INTEGRATION, id: 'gateway-definition-update' };
        const fetchSpy = spyOnIntegrationOverviewFetch(integration, () => jsonResponse({ DEFINITION: 'RU' }));
        mockUseConsoleSettings.mockReturnValue({ federation: { enabled: true } });
        mockSetLicense(ENTITLED_LICENSE);

        renderIntegrationPath(`/integrations/${integration.id}/configuration`);

        expect(await screen.findByRole('tab', { name: 'General' })).not.toBeNull();
        expect(screen.getByTestId('location').textContent).toBe(`/integrations/${integration.id}/configuration`);
        fetchSpy.mockRestore();
    });

    it('redirects a direct Configuration visit to the Integrations list when the user can neither update nor delete the integration', async () => {
        const integration = { ...GATEWAY_INTEGRATION, id: 'gateway-definition-read-only' };
        const fetchSpy = spyOnIntegrationOverviewFetch(integration, () => jsonResponse({ DEFINITION: 'R' }));
        mockUseConsoleSettings.mockReturnValue({ federation: { enabled: true } });
        mockSetLicense(ENTITLED_LICENSE);

        renderIntegrationPath(`/integrations/${integration.id}/configuration`);

        await waitFor(() => expect(screen.getByTestId('location').textContent).toBe('/integrations'));
        expect(screen.getByTestId('integrations-page')).not.toBeNull();
        expect(screen.queryByRole('tab', { name: 'General' })).toBeNull();
        fetchSpy.mockRestore();
    });

    it('redirects a direct User Permissions visit to the Configuration page when the user can update the integration but not read its members', async () => {
        const integration = { ...GATEWAY_INTEGRATION, id: 'integration-definition-update-only' };
        const fetchSpy = spyOnIntegrationOverviewFetch(integration, () => jsonResponse({ DEFINITION: 'RU' }));
        mockUseConsoleSettings.mockReturnValue({ federation: { enabled: true } });
        mockSetLicense(ENTITLED_LICENSE);

        renderIntegrationPath(`/integrations/${integration.id}/configuration/members`);

        await waitFor(() => expect(screen.getByTestId('location').textContent).toBe(`/integrations/${integration.id}/configuration`));
        expect(await screen.findByRole('tab', { name: 'General' })).not.toBeNull();
        fetchSpy.mockRestore();
    });

    it('opens the User Permissions tab on a direct Configuration visit when the user can read the integration members but can neither update nor delete it', async () => {
        const integration = { ...GATEWAY_INTEGRATION, id: 'integration-definition-read-member-read' };
        const fetchSpy = spyOnIntegrationOverviewFetch(integration, () => jsonResponse({ DEFINITION: 'R', MEMBER: 'R' }));
        mockUseConsoleSettings.mockReturnValue({ federation: { enabled: true } });
        mockSetLicense(ENTITLED_LICENSE);

        renderIntegrationPath(`/integrations/${integration.id}/configuration`);

        await waitFor(() =>
            expect(screen.getByTestId('location').textContent).toBe(`/integrations/${integration.id}/configuration/members`),
        );
        expect(await screen.findByRole('tab', { name: 'User Permissions' })).not.toBeNull();
        expect(screen.queryByRole('tab', { name: 'General' })).toBeNull();
        fetchSpy.mockRestore();
    });

    it('adds the Integrations nav item when the license lands after the first render', () => {
        mockUseConsoleSettings.mockReturnValue({ federation: { enabled: true } });
        renderPlatform();
        expect(visibleNavKeys()).not.toContain('integrations');

        act(() => {
            mockSetLicense(ENTITLED_LICENSE);
        });

        expect(visibleNavKeys()).toContain('integrations');
    });

    it('redirects off the Integrations page when the entitlement lapses while it is open', () => {
        mockUseConsoleSettings.mockReturnValue({ federation: { enabled: true } });
        mockSetLicense(ENTITLED_LICENSE);
        renderIntegrationsUrl();
        expect(screen.getByTestId('integrations-page')).not.toBeNull();

        act(() => {
            mockSetLicense(EXPIRED_LICENSE);
        });

        expect(screen.queryByTestId('integrations-page')).toBeNull();
        expect(screen.getByTestId('applications-page')).not.toBeNull();
        expect(screen.getByTestId('location').textContent).toBe('/applications');
    });

    it('shows Organization, Environment, and Team in the primary sidebar', () => {
        renderPlatform();

        expect(primaryNavKeys()).toEqual(['organization', 'environment', 'team']);
        expect(primaryNavItems().map(item => item.title)).toEqual(['Organization', 'Environment', 'Team']);
    });

    it('groups the primary sidebar sections under a Manage heading', () => {
        renderPlatform();

        expect(primaryNav()?.props?.groups?.map(group => group.label)).toEqual(['Manage']);
    });

    it('links each primary section to its first visible item, the page selecting it opens, so it can be opened in a new tab', () => {
        const navigateToKey = jest.fn();
        mockUseModuleRouting.mockReturnValue({ activeNavKey: 'not-a-nav-item', navigateToKey, rootPath: '/platform' });
        renderPlatform();

        expect(primaryNavItems().map(item => item.href)).toEqual(['/tenants', '/applications', '/users']);
        for (const item of primaryNavItems()) {
            primaryNav()?.props?.onItemSelect?.(item.key);

            expect(item.href).toBe(mockHrefForKey(navigateToKey.mock.lastCall?.[0]));
        }
    });

    it('links each context sidebar item to its page, so it can be opened in a new tab', () => {
        renderPlatform();

        expect(navItemHref('applications')).toBe('/applications');
        expect(navItemHref('metadata')).toBe('/metadata');
    });

    it('does not show a General primary nav item', () => {
        renderPlatform();

        expect(primaryNavKeys()).not.toContain('general');
    });

    it('shows Applications in the Environment context sidebar', () => {
        renderPlatform();

        expect(visibleNavKeys()).toContain('applications');
        expect(visibleNavKeys()).toContain('metadata');
        expect(visibleNavKeys()).toContain('dictionaries');
        expect(visibleNavKeys()).not.toContain('users');
    });

    it('shows the User Groups nav item when the user has read permission', () => {
        mockUseModuleRouting.mockReturnValue({
            activeNavKey: 'groups',
            navigateToKey: jest.fn(),
            rootPath: '/platform',
        });
        renderPlatform('/groups');

        expect(visibleNavKeys()).toContain('groups');
    });

    it('hides the Groups nav item when the user lacks environment-group-r', () => {
        mockUseModuleRouting.mockReturnValue({
            activeNavKey: 'groups',
            navigateToKey: jest.fn(),
            rootPath: '/platform',
        });
        mockUseHasPermission.mockImplementation(({ anyOf }: { anyOf: string[] }) => !anyOf.includes('environment-group-r'));

        renderPlatform('/groups');

        expect(visibleNavKeys()).not.toContain('groups');
    });

    it('shows the Roles nav item when the user has read permission', () => {
        mockUseModuleRouting.mockReturnValue({
            activeNavKey: 'roles',
            navigateToKey: jest.fn(),
            rootPath: '/platform',
        });
        renderPlatform('/roles');

        expect(visibleNavKeys()).toContain('roles');
    });

    it('hides the Roles nav item when the user lacks organization-role-r', () => {
        mockUseModuleRouting.mockReturnValue({
            activeNavKey: 'roles',
            navigateToKey: jest.fn(),
            rootPath: '/platform',
        });
        mockUseHasPermission.mockImplementation(({ anyOf }: { anyOf: string[] }) => !anyOf.includes('organization-role-r'));

        renderPlatform('/roles');

        expect(visibleNavKeys()).not.toContain('roles');
    });

    it('shows the Dictionaries nav item when the user has read permission', () => {
        renderPlatform();

        expect(visibleNavKeys()).toContain('dictionaries');
    });

    it('hides the Dictionaries nav item when the user lacks environment-dictionary-r', () => {
        mockUseHasPermission.mockImplementation(({ anyOf }: { anyOf: string[] }) => !anyOf.includes('environment-dictionary-r'));

        renderPlatform();

        expect(visibleNavKeys()).not.toContain('dictionaries');
    });

    it('hides the Dictionaries nav item on a fresh load when the permissions map is wrong and the resource 403s', () => {
        // The permissions map says the user CAN read dictionaries, but the actual list call always 403s
        // (e.g. a stale backend permission cache) — the nav must not trust the map alone.
        mockUseEnvironmentDictionaries.mockReturnValue({
            data: undefined,
            isLoading: false,
            isError: true,
            error: new ApimApiError(403, 'Forbidden'),
        } as unknown as ReturnType<typeof useEnvironmentDictionaries>);

        renderPlatform();

        expect(visibleNavKeys()).not.toContain('dictionaries');
    });

    it('routes to the User Fields page under the platform module', () => {
        mockUseModuleRouting.mockReturnValue({
            activeNavKey: 'user-fields',
            navigateToKey: jest.fn(),
            rootPath: '/platform',
        });
        renderPlatform('/user-fields');

        expect(screen.getByTestId('user-fields-page')).not.toBeNull();
    });

    it('shows the User Fields nav item when the user has read permission', () => {
        renderPlatform();

        expect(visibleNavKeys()).toContain('user-fields');
    });

    it('hides the User Fields nav item and bounces a direct visit when the user lacks organization-custom_user_fields-r', () => {
        mockUseModuleRouting.mockReturnValue({
            activeNavKey: 'user-fields',
            navigateToKey: jest.fn(),
            rootPath: '/platform',
        });
        mockUseHasPermission.mockImplementation(({ anyOf }: { anyOf: string[] }) => !anyOf.includes('organization-custom_user_fields-r'));

        renderPlatform('/user-fields');

        expect(visibleNavKeys()).not.toContain('user-fields');
        expect(screen.queryByTestId('user-fields-page')).toBeNull();
    });

    it('shows the Metadata nav item when the user has read permission', () => {
        renderPlatform();

        expect(visibleNavKeys()).toContain('metadata');
    });

    it('hides the Metadata nav item when the user lacks environment-metadata-r', () => {
        mockUseHasPermission.mockImplementation(({ anyOf }: { anyOf: string[] }) => !anyOf.includes('environment-metadata-r'));

        renderPlatform();

        expect(visibleNavKeys()).not.toContain('metadata');
    });

    it('hides the Metadata nav item on a fresh load when the permissions map is wrong and the resource 403s', () => {
        mockUseEnvironmentMetadata.mockReturnValue({
            data: undefined,
            isLoading: false,
            isError: true,
            error: new ApimApiError(403, 'Forbidden'),
        } as unknown as ReturnType<typeof useEnvironmentMetadata>);

        renderPlatform();

        expect(visibleNavKeys()).not.toContain('metadata');
    });

    it('routes to the Shared Policy Groups page under the platform module', () => {
        render(
            <MemoryRouter initialEntries={['/shared-policy-groups']}>
                <AppRoutes />
            </MemoryRouter>,
        );

        expect(screen.getByTestId('shared-policy-groups-page')).not.toBeNull();
    });

    it('routes to the shared policy group studio tab by default under the platform module', () => {
        render(
            <MemoryRouter initialEntries={['/shared-policy-groups/spg-1']}>
                <AppRoutes />
            </MemoryRouter>,
        );

        expect(screen.getByTestId('shared-policy-group-detail-layout')).not.toBeNull();
        expect(screen.getByTestId('shared-policy-group-studio-page')).not.toBeNull();
    });

    it('redirects the removed overview route to the studio', () => {
        render(
            <MemoryRouter initialEntries={['/shared-policy-groups/spg-1/overview']}>
                <AppRoutes />
            </MemoryRouter>,
        );

        expect(screen.getByTestId('shared-policy-group-studio-page')).not.toBeNull();
    });

    it('routes to Shared Policy Group version history from the overflow action', () => {
        render(
            <MemoryRouter initialEntries={['/shared-policy-groups/spg-1/history']}>
                <AppRoutes />
            </MemoryRouter>,
        );

        expect(screen.getByTestId('shared-policy-group-history-page')).not.toBeNull();
    });

    it('redirects unknown shared policy group detail routes to the studio tab', () => {
        render(
            <MemoryRouter initialEntries={['/shared-policy-groups/spg-1/unknown']}>
                <AppRoutes />
            </MemoryRouter>,
        );

        expect(screen.getByTestId('shared-policy-group-studio-page')).not.toBeNull();
    });

    it('redirects away from Shared Policy Groups when the user lacks environment-shared_policy_group-r', () => {
        mockUseEnvironmentPermissionGrant.mockImplementation((anyOf: string[]) => !anyOf.includes('environment-shared_policy_group-r'));

        render(
            <MemoryRouter initialEntries={['/shared-policy-groups']}>
                <AppRoutes />
            </MemoryRouter>,
        );

        expect(screen.queryByTestId('shared-policy-groups-page')).toBeNull();
        expect(screen.getByTestId('applications-page')).not.toBeNull();
    });

    it('shows the Shared Policy Groups nav item when the user has read permission', () => {
        renderPlatform();

        expect(visibleNavKeys()).toContain('shared-policy-groups');
    });

    // permissionService is an external store: a 403 patch or a host reload bumps it without changing any
    // React state the sidebar memo depends on, so the memo has to track the store's version explicitly.
    it('recomputes the sidebar when the permission store changes after the first render', () => {
        renderPlatform('/applications');
        expect(visibleNavKeys()).toContain('gateways');

        denyPermissions('environment-instance-r');
        act(() => {
            emitPermissionChange();
        });

        expect(visibleNavKeys()).not.toContain('gateways');
    });

    it('re-adds a nav item when the permission store grants it after the first render', () => {
        denyPermissions('environment-instance-r');
        renderPlatform('/applications');
        expect(visibleNavKeys()).not.toContain('gateways');

        mockUseHasPermission.mockReturnValue(true);
        act(() => {
            emitPermissionChange();
        });

        expect(visibleNavKeys()).toContain('gateways');
    });

    it('hides the Shared Policy Groups nav item when the user lacks environment-shared_policy_group-r', () => {
        mockUseHasPermission.mockImplementation(({ anyOf }: { anyOf: string[] }) => !anyOf.includes('environment-shared_policy_group-r'));

        renderPlatform();

        expect(visibleNavKeys()).not.toContain('shared-policy-groups');
    });

    it('routes to the user detail page under the platform module', () => {
        render(
            <MemoryRouter initialEntries={['/users/user-1']}>
                <AppRoutes />
            </MemoryRouter>,
        );

        expect(screen.getByTestId('user-detail-page')).not.toBeNull();
    });

    it('navigates to the first visible item when a different primary section is selected', () => {
        const navigateToKey = jest.fn();
        mockUseModuleRouting.mockReturnValue({
            activeNavKey: 'applications',
            navigateToKey,
            rootPath: '/platform',
        });
        renderPlatform();

        primaryNav()?.props?.onItemSelect?.('team');

        expect(navigateToKey).toHaveBeenCalledWith('users');
    });

    it('does not navigate when the already-active primary section is selected', () => {
        const navigateToKey = jest.fn();
        mockUseModuleRouting.mockReturnValue({
            activeNavKey: 'applications',
            navigateToKey,
            rootPath: '/platform',
        });
        renderPlatform();

        primaryNav()?.props?.onItemSelect?.('environment');

        expect(navigateToKey).not.toHaveBeenCalled();
    });

    it('navigates context sidebar items by their own keys', () => {
        const navigateToKey = jest.fn();
        mockUseModuleRouting.mockReturnValue({
            activeNavKey: 'applications',
            navigateToKey,
            rootPath: '/platform',
        });
        renderPlatform();

        contextNav()?.props?.onItemSelect?.('metadata');

        expect(navigateToKey).toHaveBeenCalledWith('metadata');
    });

    it('does not set a platform context sidebar on application detail pages', () => {
        renderPlatform('/applications/app-1');

        expect(screen.getByTestId('application-detail-layout')).not.toBeNull();
        expect(primaryNavKeys()).toEqual(['organization', 'environment', 'team']);
        expect(contextSidebar()).toBeUndefined();
    });

    it('routes to the register application page under the platform module', () => {
        renderPlatform('/applications/new');

        expect(screen.getByTestId('register-application-page')).not.toBeNull();
    });

    it('routes to the Alerts page under the platform module', () => {
        render(
            <MemoryRouter initialEntries={['/alerts']}>
                <AppRoutes />
            </MemoryRouter>,
        );

        expect(screen.getByTestId('alerts-page')).not.toBeNull();
        expect(screen.getByRole('link', { name: 'My alerts' })).not.toBeNull();
        expect(screen.getByRole('link', { name: 'Activity' })).not.toBeNull();
    });

    it('routes to the Alerts activity page', () => {
        render(
            <MemoryRouter initialEntries={['/alerts/activity']}>
                <AppRoutes />
            </MemoryRouter>,
        );

        expect(screen.getByTestId('alerts-activity-page')).not.toBeNull();
        expect(screen.getByRole('link', { name: 'Activity' })).not.toBeNull();
    });

    it('does not show My alerts / Activity tabs on the alert form', () => {
        render(
            <MemoryRouter initialEntries={['/alerts/new']}>
                <AppRoutes />
            </MemoryRouter>,
        );

        expect(screen.getByTestId('alert-form-page')).not.toBeNull();
        expect(screen.queryByRole('link', { name: 'My alerts' })).toBeNull();
        expect(screen.queryByRole('link', { name: 'Activity' })).toBeNull();
    });

    it('shows the Alerts nav item when the user has read permission', () => {
        renderPlatform();

        expect(visibleNavKeys()).toContain('alerts');
        expect(navItemAccess('alerts')).toBeUndefined();
    });

    it('locks the Alerts nav item when Alert Engine is unlicensed', () => {
        mockUseHasFeature.mockImplementation((feature: string) => feature !== 'alert-engine');

        renderPlatform();

        expect(visibleNavKeys()).toContain('alerts');
        expect(navItemAccess('alerts')).toBe('locked');
    });

    it('redirects Alerts pages to applications when Alert Engine is unlicensed', () => {
        mockUseHasFeature.mockImplementation((feature: string) => feature !== 'alert-engine');

        render(
            <MemoryRouter initialEntries={['/alerts']}>
                <AppRoutes />
            </MemoryRouter>,
        );

        expect(screen.queryByTestId('alerts-page')).toBeNull();
        expect(screen.getByTestId('applications-page')).not.toBeNull();
    });

    // The audit pages answer an unlicensed visit with an upsell dialog whose dismiss leaves the page.
    // Landing on one makes it undismissable: every exit resolves back to the landing key.
    it('does not land on an audit page when the Audit Trail is unlicensed', () => {
        mockUseHasFeature.mockImplementation((feature: string) => feature !== 'apim-audit-trail');
        grantOnlyPermissions('organization-settings-u', 'organization-audit-r');

        renderPlatform('/');

        expect(screen.queryByTestId('org-audit-logs-page')).toBeNull();
    });

    it('hides the Alerts nav item when the user lacks environment-alert-r', () => {
        mockUseHasPermission.mockImplementation(({ anyOf }: { anyOf: string[] }) => !anyOf.includes('environment-alert-r'));

        renderPlatform();

        expect(visibleNavKeys()).not.toContain('alerts');
    });

    it('routes to the Notifications page under the platform module', () => {
        render(
            <MemoryRouter initialEntries={['/notification-settings']}>
                <AppRoutes />
            </MemoryRouter>,
        );

        expect(screen.getByTestId('environment-notification-settings-page')).not.toBeNull();
    });

    it('shows the Notifications nav item when the user has read permission', () => {
        renderPlatform();

        expect(visibleNavKeys()).toContain('notification-settings');
    });

    it('shows the Broadcasts nav item when the user has environment-message-c', () => {
        renderPlatform();

        expect(visibleNavKeys()).toContain('broadcasts');
    });

    it('hides the Broadcasts nav item when the user lacks environment-message-c', () => {
        mockUseHasPermission.mockImplementation(({ anyOf }: { anyOf: string[] }) => !anyOf.includes('environment-message-c'));

        renderPlatform();

        expect(visibleNavKeys()).not.toContain('broadcasts');
    });

    it('redirects away from Broadcasts when the user lacks environment-message-c', () => {
        mockUseHasPermission.mockImplementation(({ anyOf }: { anyOf: string[] }) => !anyOf.includes('environment-message-c'));

        render(
            <MemoryRouter initialEntries={['/broadcasts']}>
                <AppRoutes />
            </MemoryRouter>,
        );

        expect(screen.queryByTestId('broadcasts-page')).toBeNull();
        expect(screen.getByTestId('applications-page')).not.toBeNull();
    });

    it('routes to the Broadcasts page under the platform module', () => {
        render(
            <MemoryRouter initialEntries={['/broadcasts']}>
                <AppRoutes />
            </MemoryRouter>,
        );

        expect(screen.getByTestId('broadcasts-page')).not.toBeNull();
    });

    it('hides the Notifications nav item when the user lacks environment-notification-r', () => {
        mockUseHasPermission.mockImplementation(({ anyOf }: { anyOf: string[] }) => !anyOf.includes('environment-notification-r'));

        renderPlatform();

        expect(visibleNavKeys()).not.toContain('notification-settings');
    });

    it('redirects away from Notifications when the user lacks environment-notification-r', () => {
        mockUseHasPermission.mockImplementation(({ anyOf }: { anyOf: string[] }) => !anyOf.includes('environment-notification-r'));

        render(
            <MemoryRouter initialEntries={['/notification-settings']}>
                <AppRoutes />
            </MemoryRouter>,
        );

        expect(screen.queryByTestId('environment-notification-settings-page')).toBeNull();
        expect(screen.getByTestId('applications-page')).not.toBeNull();
    });

    // Alerts stays in the sidebar as a locked item, so it must not also be the landing target: the
    // license redirect would bounce to applications, whose guard would bounce back to the landing key.
    it('does not land on Alerts when Alert Engine is unlicensed, so the license redirect cannot loop', () => {
        mockUseHasFeature.mockImplementation((feature: string) => feature !== 'alert-engine');
        grantOnlyPermissions('environment-alert-r');

        expect(() => renderPlatform('/')).not.toThrow();

        expect(screen.queryByTestId('alerts-page')).toBeNull();
        expect(screen.getByTestId('platform-no-access-page')).not.toBeNull();
    });

    it('does not loop when the permission store grants Shared Policy Groups but the module cache denies it', () => {
        grantOnlyPermissions('environment-shared_policy_group-r');
        mockUseEnvironmentPermissionGrant.mockReturnValue(false);

        expect(() => renderPlatform('/')).not.toThrow();

        expect(screen.queryByTestId('shared-policy-groups-page')).toBeNull();
    });

    it('defers to the permission store when the module permission cache has no data', () => {
        mockUseEnvironmentPermissionGrant.mockReturnValue(undefined);

        renderPlatform('/shared-policy-groups');

        expect(screen.getByTestId('shared-policy-groups-page')).not.toBeNull();
    });

    it('routes to the Tenants page under the platform module', () => {
        mockUseModuleRouting.mockReturnValue({
            activeNavKey: 'tenants',
            navigateToKey: jest.fn(),
            rootPath: '/platform',
        });
        renderPlatform('/tenants');

        expect(screen.getByTestId('tenants-page')).not.toBeNull();
    });

    it('shows the Tenants nav item when the user has read permission', () => {
        mockUseModuleRouting.mockReturnValue({
            activeNavKey: 'tenants',
            navigateToKey: jest.fn(),
            rootPath: '/platform',
        });
        renderPlatform('/tenants');

        expect(visibleNavKeys()).toContain('tenants');
        expect(visibleNavKeys()).toContain('entrypoints-and-sharding-tags');
    });

    it('hides the Tenants nav item when the user lacks tenant read permission', () => {
        mockUseModuleRouting.mockReturnValue({
            activeNavKey: 'tenants',
            navigateToKey: jest.fn(),
            rootPath: '/platform',
        });
        mockUseHasPermission.mockImplementation(
            ({ anyOf }: { anyOf: string[] }) => !anyOf.includes('organization-tenant-r') && !anyOf.includes('environment-tenant-r'),
        );

        renderPlatform('/tenants');

        expect(visibleNavKeys()).not.toContain('tenants');
    });

    it('redirects away from Tenants when the user lacks tenant read permission', () => {
        mockUseHasPermission.mockImplementation(
            ({ anyOf }: { anyOf: string[] }) => !anyOf.includes('organization-tenant-r') && !anyOf.includes('environment-tenant-r'),
        );

        renderPlatform('/tenants');

        expect(screen.queryByTestId('tenants-page')).toBeNull();
        expect(screen.getByTestId('applications-page')).not.toBeNull();
    });

    it('routes to the organization Policy Studio under the platform module', () => {
        mockUseModuleRouting.mockReturnValue({
            activeNavKey: 'policy-studio',
            navigateToKey: jest.fn(),
            rootPath: '/platform',
        });
        renderPlatform('/policy-studio');

        expect(screen.getByTestId('organization-policy-studio-page')).not.toBeNull();
        expect(visibleNavKeys()).toContain('policy-studio');
    });

    // The organization GET accepts READ, CREATE, DELETE and UPDATE, so every acl that can reach the
    // endpoint must also reach the page.
    it.each(['organization-policies-r', 'organization-policies-c', 'organization-policies-d', 'organization-policies-u'])(
        'opens the organization Policy Studio for a user who only holds %s',
        heldPermission => {
            mockUseModuleRouting.mockReturnValue({
                activeNavKey: 'policy-studio',
                navigateToKey: jest.fn(),
                rootPath: '/platform',
            });
            mockUseHasPermission.mockImplementation(({ anyOf }: { anyOf: string[] }) => {
                const platformPolicyChecks = anyOf.filter(permission => permission.startsWith('organization-policies-'));
                return platformPolicyChecks.length === 0 || platformPolicyChecks.includes(heldPermission);
            });

            renderPlatform('/policy-studio');

            expect(screen.getByTestId('organization-policy-studio-page')).not.toBeNull();
            expect(visibleNavKeys()).toContain('policy-studio');
        },
    );

    it('hides the organization Policy Studio from a user who holds no platform policy permission', () => {
        mockUseHasPermission.mockImplementation(
            ({ anyOf }: { anyOf: string[] }) => !anyOf.some(permission => permission.startsWith('organization-policies-')),
        );

        renderPlatform('/policy-studio');

        expect(screen.queryByTestId('organization-policy-studio-page')).toBeNull();
        expect(screen.getByTestId('applications-page')).not.toBeNull();
        expect(visibleNavKeys()).not.toContain('policy-studio');
    });

    it('routes to the Organization Audit page under the platform module', () => {
        mockUseModuleRouting.mockReturnValue({
            activeNavKey: 'organization-audit',
            navigateToKey: jest.fn(),
            rootPath: '/platform',
        });
        renderPlatform('/organization-audit');

        expect(screen.getByTestId('org-audit-logs-page')).not.toBeNull();
    });

    it('shows the Organization Audit nav item when the user has audit read permission', () => {
        mockUseModuleRouting.mockReturnValue({
            activeNavKey: 'organization-audit',
            navigateToKey: jest.fn(),
            rootPath: '/platform',
        });
        renderPlatform('/organization-audit');

        expect(visibleNavKeys()).toContain('organization-audit');
    });

    it('hides the Organization Audit nav item when the user lacks audit read permission', () => {
        mockUseModuleRouting.mockReturnValue({
            activeNavKey: 'organization-audit',
            navigateToKey: jest.fn(),
            rootPath: '/platform',
        });
        mockUseHasPermission.mockImplementation(({ anyOf }: { anyOf: string[] }) => !anyOf.includes('organization-audit-r'));

        renderPlatform('/organization-audit');

        expect(visibleNavKeys()).not.toContain('organization-audit');
    });

    it('redirects away from Organization Audit when the user lacks audit read permission', () => {
        mockUseHasPermission.mockImplementation(({ anyOf }: { anyOf: string[] }) => !anyOf.includes('organization-audit-r'));

        renderPlatform('/organization-audit');

        expect(screen.queryByTestId('org-audit-logs-page')).toBeNull();
        expect(screen.getByTestId('applications-page')).not.toBeNull();
    });

    it('routes to the Environment Audit page under the platform module', () => {
        mockUseModuleRouting.mockReturnValue({
            activeNavKey: 'environment-audit',
            navigateToKey: jest.fn(),
            rootPath: '/platform',
        });
        renderPlatform('/environment-audit');

        expect(screen.getByTestId('env-audit-logs-page')).not.toBeNull();
    });

    it('shows the Environment Audit nav item when the user has audit read permission', () => {
        mockUseModuleRouting.mockReturnValue({
            activeNavKey: 'environment-audit',
            navigateToKey: jest.fn(),
            rootPath: '/platform',
        });
        renderPlatform('/environment-audit');

        expect(visibleNavKeys()).toContain('environment-audit');
    });

    it('hides the Environment Audit nav item when the user lacks audit read permission', () => {
        mockUseModuleRouting.mockReturnValue({
            activeNavKey: 'environment-audit',
            navigateToKey: jest.fn(),
            rootPath: '/platform',
        });
        mockUseHasPermission.mockImplementation(({ anyOf }: { anyOf: string[] }) => !anyOf.includes('environment-audit-r'));

        renderPlatform('/environment-audit');

        expect(visibleNavKeys()).not.toContain('environment-audit');
    });

    it('redirects away from Environment Audit when the user lacks audit read permission', () => {
        mockUseHasPermission.mockImplementation(({ anyOf }: { anyOf: string[] }) => !anyOf.includes('environment-audit-r'));

        renderPlatform('/environment-audit');

        expect(screen.queryByTestId('env-audit-logs-page')).toBeNull();
        expect(screen.getByTestId('applications-page')).not.toBeNull();
    });

    it('hides the Organization Audit nav item for a user holding only environment audit read', () => {
        mockUseModuleRouting.mockReturnValue({
            activeNavKey: 'environment-audit',
            navigateToKey: jest.fn(),
            rootPath: '/platform',
        });
        mockUseHasPermission.mockImplementation(({ anyOf }: { anyOf: string[] }) => !anyOf.includes('organization-audit-r'));

        renderPlatform('/environment-audit');

        expect(visibleNavKeys()).not.toContain('organization-audit');
        expect(visibleNavKeys()).toContain('environment-audit');
    });

    it('hides the Environment Audit nav item for a user holding only organization audit read', () => {
        mockUseModuleRouting.mockReturnValue({
            activeNavKey: 'organization-audit',
            navigateToKey: jest.fn(),
            rootPath: '/platform',
        });
        mockUseHasPermission.mockImplementation(({ anyOf }: { anyOf: string[] }) => !anyOf.includes('environment-audit-r'));

        renderPlatform('/organization-audit');

        expect(visibleNavKeys()).not.toContain('environment-audit');
        expect(visibleNavKeys()).toContain('organization-audit');
    });

    it('redirects away from Organization Audit for a user holding only environment audit read', () => {
        mockUseHasPermission.mockImplementation(({ anyOf }: { anyOf: string[] }) => !anyOf.includes('organization-audit-r'));

        renderPlatform('/organization-audit');

        expect(screen.queryByTestId('org-audit-logs-page')).toBeNull();
        expect(screen.getByTestId('applications-page')).not.toBeNull();
    });

    it('redirects away from Environment Audit for a user holding only organization audit read', () => {
        mockUseHasPermission.mockImplementation(({ anyOf }: { anyOf: string[] }) => !anyOf.includes('environment-audit-r'));

        renderPlatform('/environment-audit');

        expect(screen.queryByTestId('env-audit-logs-page')).toBeNull();
        expect(screen.getByTestId('applications-page')).not.toBeNull();
    });

    it('routes to organization console settings pages', () => {
        renderPlatform('/management-and-schedulers');
        expect(screen.getByTestId('management-and-schedulers-page')).not.toBeNull();
        renderPlatform('/cors');
        expect(screen.getByTestId('cors-settings-page')).not.toBeNull();
        renderPlatform('/smtp');
        expect(screen.getByTestId('smtp-settings-page')).not.toBeNull();
    });

    it('routes to environment-scoped SMTP settings', () => {
        renderPlatform('/environment/smtp');
        expect(screen.getByTestId('environment-smtp-settings-page')).not.toBeNull();
    });

    it('blocks environment-scoped SMTP without environment-settings-r', () => {
        denyPermissions('environment-settings-r');
        renderPlatform('/environment/smtp');
        expect(screen.queryByTestId('environment-smtp-settings-page')).toBeNull();
        expect(screen.getByTestId('applications-page')).not.toBeNull();
    });

    it('routes to environment-scoped CORS settings', () => {
        renderPlatform('/environment/cors');
        expect(screen.getByTestId('environment-cors-settings-page')).not.toBeNull();
    });

    it('routes to the environment Metrics configuration, loading its page on that route only', async () => {
        expect(metricsConfigurationPageLoadsAtImport).toBe(0);
        renderPlatform('/environment/metrics-configuration');
        expect(await screen.findByTestId('metrics-configuration-page')).not.toBeNull();
        expect(mockMetricsConfigurationPageLoads()).toBe(1);
    });

    it('blocks Metrics configuration without environment-settings-r', () => {
        denyPermissions('environment-settings-r');
        renderPlatform('/environment/metrics-configuration');
        expect(screen.queryByTestId('metrics-configuration-page')).toBeNull();
        expect(screen.getByTestId('applications-page')).not.toBeNull();
    });

    it('shows Metrics configuration in the Environment nav section, after API Logging', async () => {
        mockUseModuleRouting.mockReturnValue({
            activeNavKey: 'environment-metrics-configuration',
            navigateToKey: jest.fn(),
            rootPath: '/platform',
        });
        renderPlatform('/environment/metrics-configuration');
        await screen.findByTestId('metrics-configuration-page');

        const keys = navGroupItemKeys('System & Security');
        expect(keys).toContain('environment-metrics-configuration');
        expect(keys.indexOf('environment-metrics-configuration')).toBe(keys.indexOf('api-logging') + 1);
    });

    it('routes to the environment API Review settings', () => {
        renderPlatform('/api-review');
        expect(screen.getByTestId('api-review-settings-page')).not.toBeNull();
    });

    it('blocks API Review without environment-settings-r', () => {
        denyPermissions('environment-settings-r');
        renderPlatform('/api-review');
        expect(screen.queryByTestId('api-review-settings-page')).toBeNull();
        expect(screen.getByTestId('applications-page')).not.toBeNull();
    });

    it('shows API Review in the Environment nav section', () => {
        mockUseModuleRouting.mockReturnValue({
            activeNavKey: 'api-review',
            navigateToKey: jest.fn(),
            rootPath: '/platform',
        });
        renderPlatform('/api-review');

        expect(visibleNavKeys()).toContain('api-review');
    });

    it('shows environment SMTP in the Environment nav section', () => {
        mockUseModuleRouting.mockReturnValue({
            activeNavKey: 'environment-smtp',
            navigateToKey: jest.fn(),
            rootPath: '/platform',
        });
        renderPlatform('/environment/smtp');

        expect(visibleNavKeys()).toContain('environment-smtp');
        expect(visibleNavKeys()).not.toContain('smtp');
    });

    it('shows environment CORS in the Environment nav section', () => {
        mockUseModuleRouting.mockReturnValue({
            activeNavKey: 'environment-cors',
            navigateToKey: jest.fn(),
            rootPath: '/platform',
        });
        renderPlatform('/environment/cors');

        expect(visibleNavKeys()).toContain('environment-cors');
        expect(visibleNavKeys()).not.toContain('cors');
    });

    it('routes to organization notification templates', () => {
        renderPlatform('/templates');
        expect(screen.getByTestId('notification-templates-page')).not.toBeNull();
        renderPlatform('/templates/API/API_STARTED');
        expect(screen.getByTestId('notification-template-detail-page')).not.toBeNull();
    });

    it('hides Templates without organization-notification_templates-r', () => {
        mockUseModuleRouting.mockReturnValue({
            activeNavKey: 'smtp',
            navigateToKey: jest.fn(),
            rootPath: '/platform',
        });
        mockUseHasPermission.mockImplementation(
            ({ anyOf }: { anyOf: string[] }) => !anyOf.includes('organization-notification_templates-r'),
        );
        renderPlatform('/smtp');

        expect(visibleNavKeys()).not.toContain('templates');
        expect(visibleNavKeys()).toContain('smtp');
    });

    it('redirects away from Templates without organization-notification_templates-r', () => {
        mockUseHasPermission.mockImplementation(
            ({ anyOf }: { anyOf: string[] }) => !anyOf.includes('organization-notification_templates-r'),
        );

        renderPlatform('/templates');

        expect(screen.queryByTestId('notification-templates-page')).toBeNull();
        expect(screen.getByTestId('applications-page')).not.toBeNull();
    });

    it('shows Management & Schedulers, CORS, SMTP, and Templates when the user can read org settings', () => {
        mockUseModuleRouting.mockReturnValue({
            activeNavKey: 'management-and-schedulers',
            navigateToKey: jest.fn(),
            rootPath: '/platform',
        });
        renderPlatform('/management-and-schedulers');

        expect(visibleNavKeys()).toEqual(
            expect.arrayContaining(['authentication', 'management-and-schedulers', 'cors', 'smtp', 'templates']),
        );
        expect(visibleNavKeys()).not.toContain('access-management');
    });

    it('hides organization console settings nav items without organization-settings-r', () => {
        mockUseModuleRouting.mockReturnValue({
            activeNavKey: 'management-and-schedulers',
            navigateToKey: jest.fn(),
            rootPath: '/platform',
        });
        denyPermissions('organization-settings-r', 'organization-settings-u');
        renderPlatform('/applications');

        expect(visibleNavKeys()).not.toContain('management-and-schedulers');
        expect(visibleNavKeys()).not.toContain('cors');
        expect(visibleNavKeys()).not.toContain('smtp');
        expect(visibleNavKeys()).not.toContain('templates');
        expect(visibleNavKeys()).toContain('access-management');
        expect(visibleNavKeys()).not.toContain('tenants');
        expect(visibleNavKeys()).not.toContain('users');
        expect(visibleNavKeys()).not.toContain('policy-studio');
    });

    it('hides Management, CORS, and SMTP when the user has organization-settings-u without -r', () => {
        denyPermissions('organization-settings-r');
        renderPlatform('/access-management');

        expect(visibleNavKeys()).not.toContain('management-and-schedulers');
        expect(visibleNavKeys()).not.toContain('cors');
        expect(visibleNavKeys()).not.toContain('smtp');
        renderPlatform('/cors');
        expect(screen.queryByTestId('cors-settings-page')).toBeNull();
        expect(screen.getByTestId('applications-page')).not.toBeNull();
    });

    it('routes to Authentication and Create Identity Provider', () => {
        renderPlatform('/authentication');
        expect(screen.getByTestId('authentication-page')).not.toBeNull();
        renderPlatform('/authentication/new');
        expect(screen.getByTestId('create-identity-provider-page')).not.toBeNull();
    });

    it('routes to Edit Identity Provider', () => {
        renderPlatform('/authentication/google-idp');
        expect(screen.getByTestId('edit-identity-provider-page')).not.toBeNull();
    });

    it('hides Authentication without organization-identity_provider-r', () => {
        mockUseModuleRouting.mockReturnValue({
            activeNavKey: 'access-management',
            navigateToKey: jest.fn(),
            rootPath: '/platform',
        });
        mockUseHasPermission.mockImplementation(({ anyOf }: { anyOf: string[] }) => !anyOf.includes('organization-identity_provider-r'));
        renderPlatform('/access-management');

        expect(visibleNavKeys()).not.toContain('authentication');
        expect(visibleNavKeys()).toContain('access-management');
    });

    it('redirects Create Identity Provider to the list without organization-identity_provider-c', () => {
        mockUseHasPermission.mockImplementation(({ anyOf }: { anyOf: string[] }) => !anyOf.includes('organization-identity_provider-c'));
        renderPlatform('/authentication/new');
        expect(screen.queryByTestId('create-identity-provider-page')).toBeNull();
        expect(screen.getByTestId('authentication-page')).not.toBeNull();
    });

    it('redirects Edit Identity Provider to applications without organization-identity_provider-r', () => {
        mockUseHasPermission.mockImplementation(({ anyOf }: { anyOf: string[] }) => !anyOf.includes('organization-identity_provider-r'));
        renderPlatform('/authentication/google-idp');
        expect(screen.queryByTestId('edit-identity-provider-page')).toBeNull();
        expect(screen.getByTestId('applications-page')).not.toBeNull();
    });

    it('hides Applications without environment-application-r', () => {
        denyPermissions('environment-application-r');
        renderPlatform();

        expect(visibleNavKeys()).not.toContain('applications');
    });

    it('does not render Applications for a pasted URL without environment-application-r', () => {
        denyPermissions('environment-application-r');
        renderPlatform('/applications');

        expect(screen.queryByTestId('applications-page')).toBeNull();
        expect(screen.getByTestId('tenants-page')).not.toBeNull();
    });

    it('does not render Alerts for a pasted URL without environment-alert-r', () => {
        denyPermissions('environment-alert-r');
        renderPlatform('/alerts');

        expect(screen.queryByTestId('alerts-page')).toBeNull();
        expect(screen.getByTestId('applications-page')).not.toBeNull();
    });

    it('does not render Gateways for a pasted URL without environment-instance-r', () => {
        denyPermissions('environment-instance-r');
        renderPlatform('/gateways');

        expect(screen.queryByTestId('gateways-page')).toBeNull();
        expect(screen.getByTestId('applications-page')).not.toBeNull();
    });

    it('does not render Security Plan Types for a pasted URL without environment-settings-r', () => {
        denyPermissions('environment-settings-r');
        renderPlatform('/security-plan-types');

        expect(screen.queryByTestId('security-plan-types-page')).toBeNull();
        expect(screen.getByTestId('applications-page')).not.toBeNull();
    });

    it('hides Security Plan Types without environment-settings-r', () => {
        denyPermissions('environment-settings-r');
        renderPlatform();

        expect(visibleNavKeys()).not.toContain('security-plan-types');
    });

    it('routes to Primary Owner Mode', () => {
        renderPlatform('/primary-owner-mode');
        expect(screen.getByTestId('primary-owner-mode-page')).not.toBeNull();
    });

    it('does not render Primary Owner Mode for a pasted URL without environment-settings-r', () => {
        denyPermissions('environment-settings-r');
        renderPlatform('/primary-owner-mode');

        expect(screen.queryByTestId('primary-owner-mode-page')).toBeNull();
        expect(screen.getByTestId('applications-page')).not.toBeNull();
    });

    it('hides Primary Owner Mode without environment-settings-r', () => {
        denyPermissions('environment-settings-r');
        renderPlatform();

        expect(visibleNavKeys()).not.toContain('primary-owner-mode');
    });

    it('shows Primary Owner Mode in the Environment nav section', () => {
        mockUseModuleRouting.mockReturnValue({
            activeNavKey: 'primary-owner-mode',
            navigateToKey: jest.fn(),
            rootPath: '/platform',
        });
        renderPlatform('/primary-owner-mode');

        expect(visibleNavKeys()).toContain('primary-owner-mode');
        expect(navGroupItemKeys('System & Security').slice(0, 2)).toEqual(['credentials', 'primary-owner-mode']);
    });

    it.each([
        ['/credentials', 'credentials-page'],
        ['/credentials/new', 'new-credential-page'],
        ['/credentials/cred-1', 'credential-detail-page'],
        ['/credentials/cred-1/edit', 'edit-credential-page'],
    ])('renders %s from a pasted URL', (path, testId) => {
        renderPlatform(path);
        expect(screen.getByTestId(testId)).not.toBeNull();
    });

    it('redirects a new credential to the list without environment-credential-c', () => {
        mockUseHasPermission.mockImplementation(({ anyOf }: { anyOf: string[] }) => !anyOf.includes('environment-credential-c'));
        renderPlatform('/credentials/new');
        expect(screen.queryByTestId('new-credential-page')).toBeNull();
        expect(screen.getByTestId('credentials-page')).not.toBeNull();
    });

    it('redirects a credential edit to the list without environment-credential-u', () => {
        mockUseHasPermission.mockImplementation(({ anyOf }: { anyOf: string[] }) => !anyOf.includes('environment-credential-u'));
        renderPlatform('/credentials/cred-1/edit');
        expect(screen.queryByTestId('edit-credential-page')).toBeNull();
        expect(screen.getByTestId('credentials-page')).not.toBeNull();
    });

    it('renders Client Registration from a pasted URL', () => {
        renderPlatform('/client-registration');
        expect(screen.getByTestId('client-registration-page')).not.toBeNull();
    });

    it('renders create Client Registration provider when the user can create', () => {
        renderPlatform('/client-registration/new');
        expect(screen.getByTestId('client-registration-provider-page')).not.toBeNull();
    });

    it('redirects create Client Registration provider without environment-client_registration_provider-c', () => {
        mockUseHasPermission.mockImplementation(
            ({ anyOf }: { anyOf: string[] }) => !anyOf.includes('environment-client_registration_provider-c'),
        );
        renderPlatform('/client-registration/new');
        expect(screen.queryByTestId('client-registration-provider-page')).toBeNull();
        expect(screen.getByTestId('client-registration-page')).not.toBeNull();
    });

    it('renders edit Client Registration provider from a pasted URL', () => {
        renderPlatform('/client-registration/prov-1');
        expect(screen.getByTestId('client-registration-provider-page')).not.toBeNull();
    });

    it('does not render Client Registration without environment-client_registration_provider-r', () => {
        denyPermissions('environment-client_registration_provider-r');
        renderPlatform('/client-registration');

        expect(screen.queryByTestId('client-registration-page')).toBeNull();
        expect(screen.getByTestId('applications-page')).not.toBeNull();
    });

    it('hides Client Registration without environment-client_registration_provider-r', () => {
        denyPermissions('environment-client_registration_provider-r');
        renderPlatform();

        expect(visibleNavKeys()).not.toContain('client-registration');
    });

    it('locks the Client Registration nav item when DCR is unlicensed', () => {
        mockUseHasFeature.mockImplementation((feature: string) => feature !== 'apim-dcr-registration');

        renderPlatform();

        expect(visibleNavKeys()).toContain('client-registration');
        expect(navItemAccess('client-registration')).toBe('locked');
    });

    it('still renders the Client Registration list when DCR is unlicensed', () => {
        mockUseHasFeature.mockImplementation((feature: string) => feature !== 'apim-dcr-registration');
        renderPlatform('/client-registration');

        expect(screen.getByTestId('client-registration-page')).not.toBeNull();
    });

    it('redirects create Client Registration provider when DCR is unlicensed', () => {
        mockUseHasFeature.mockImplementation((feature: string) => feature !== 'apim-dcr-registration');
        renderPlatform('/client-registration/new');

        expect(screen.queryByTestId('client-registration-provider-page')).toBeNull();
        expect(screen.getByTestId('client-registration-page')).not.toBeNull();
    });

    it('redirects edit Client Registration provider when DCR is unlicensed', () => {
        mockUseHasFeature.mockImplementation((feature: string) => feature !== 'apim-dcr-registration');
        renderPlatform('/client-registration/prov-1');

        expect(screen.queryByTestId('client-registration-provider-page')).toBeNull();
        expect(screen.getByTestId('client-registration-page')).not.toBeNull();
    });

    it('does not render API Health Check for a pasted URL without environment-api-r', () => {
        denyPermissions('environment-api-r');
        renderPlatform('/api-health-check');

        expect(screen.queryByTestId('api-health-check-page')).toBeNull();
        expect(screen.getByTestId('applications-page')).not.toBeNull();
    });

    it('hides API Health Check without environment-api-r', () => {
        denyPermissions('environment-api-r');
        renderPlatform();

        expect(visibleNavKeys()).not.toContain('api-health-check');
    });

    it('renders Access Management from a pasted URL without organization-settings', () => {
        mockUseModuleRouting.mockReturnValue({
            activeNavKey: 'access-management',
            navigateToKey: jest.fn(),
            rootPath: '/platform',
        });
        denyPermissions('organization-settings-r', 'organization-settings-u');
        renderPlatform('/access-management');

        expect(screen.getByTestId('access-management-page')).not.toBeNull();
        expect(visibleNavKeys()).toContain('access-management');
    });

    it('does not render Access Management without environment-am_configuration-r', () => {
        mockUseModuleRouting.mockReturnValue({
            activeNavKey: 'access-management',
            navigateToKey: jest.fn(),
            rootPath: '/platform',
        });
        denyPermissions('environment-am_configuration-r');
        renderPlatform('/access-management');

        expect(screen.queryByTestId('access-management-page')).toBeNull();
        expect(visibleNavKeys()).not.toContain('access-management');
    });

    it('shows a no-access page when the user has no Platform menus', () => {
        mockUseHasPermission.mockReturnValue(false);
        renderPlatform('/alerts');

        expect(screen.queryByTestId('alerts-page')).toBeNull();
        expect(screen.getByTestId('platform-no-access-page')).not.toBeNull();
    });

    // Tenants is granted by the organization scope, which the 403 strip cannot rewrite. Without the
    // denial it stays visible and stays the landing key, so the redirect out of it lands back on it.
    it('drops an org-scoped item from the sidebar and the landing key once a 403 denies it', () => {
        grantOnlyPermissions('organization-settings-r', 'organization-tenant-r');
        renderPlatform('/');

        expect(visibleNavKeys()).toContain('tenants');
        expect(screen.getByTestId('tenants-page')).not.toBeNull();

        act(() => markNavItemDenied('tenants'));

        expect(visibleNavKeys()).not.toContain('tenants');
        expect(screen.queryByTestId('tenants-page')).toBeNull();
        expect(screen.getByTestId('management-and-schedulers-page')).not.toBeNull();
    });

    it('does not reserve a context sidebar when no Platform menus are visible', () => {
        mockUseHasPermission.mockReturnValue(false);
        renderPlatform('/no-access');

        expect(sectionLayout()?.contextSidebar).toBeUndefined();
        expect(sectionLayout()?.viewMode).toBeUndefined();
    });

    it('keeps no-access when that URL is opened and nothing is visible', () => {
        mockUseHasPermission.mockReturnValue(false);
        renderPlatform('/no-access');

        expect(screen.getByTestId('platform-no-access-page')).not.toBeNull();
    });

    it('leaves a leftover no-access URL when the user has Applications', () => {
        renderPlatform('/no-access');

        expect(screen.queryByTestId('platform-no-access-page')).toBeNull();
        expect(screen.getByTestId('applications-page')).not.toBeNull();
    });

    it('opens Applications from the platform index when the user can read them', () => {
        renderPlatform('/');

        expect(screen.getByTestId('applications-page')).not.toBeNull();
    });

    it('hides all nav items until environment permissions are ready', () => {
        mockUseEnvironmentPermissionsReady.mockReturnValue(false);
        renderPlatform();

        expect(visibleNavKeys()).toEqual([]);
        expect(primaryNavKeys()).toEqual([]);
    });

    it('keeps a stable empty groups list for the section layout while nothing is visible', () => {
        mockUseEnvironmentPermissionsReady.mockReturnValue(false);
        const view = render(
            <MemoryRouter initialEntries={['/applications']}>
                <AppRoutes />
            </MemoryRouter>,
        );

        const groupsAfterFirst = mockUseLayoutConfig.mock.calls
            .filter(call => call[0] !== undefined && typeof call[0] === 'object' && call[0] !== null && 'breadcrumbs' in call[0])
            .at(-1)?.[1] as unknown[];

        view.rerender(
            <MemoryRouter initialEntries={['/applications']}>
                <AppRoutes />
            </MemoryRouter>,
        );

        const groupsAfterRerender = mockUseLayoutConfig.mock.calls
            .filter(call => call[0] !== undefined && typeof call[0] === 'object' && call[0] !== null && 'breadcrumbs' in call[0])
            .at(-1)?.[1] as unknown[];

        expect(groupsAfterFirst?.[3]).toBe(groupsAfterRerender?.[3]);
    });

    it('waits for console settings to load before redirecting a direct /tls-capture visit', () => {
        mockUseConsoleSettingsReady.mockReturnValue(false);
        mockUseConsoleSettings.mockReturnValue(null);
        const { rerender } = render(
            <MemoryRouter initialEntries={['/tls-capture']}>
                <AppRoutes />
                <LocationProbe />
            </MemoryRouter>,
        );

        expect(screen.queryByTestId('tls-capture-page')).toBeNull();
        expect(screen.queryByTestId('applications-page')).toBeNull();
        expect(screen.getByTestId('location').textContent).toBe('/tls-capture');

        mockUseConsoleSettingsReady.mockReturnValue(true);
        mockUseConsoleSettings.mockReturnValue({ tlsCapture: { enabled: true } });
        rerender(
            <MemoryRouter initialEntries={['/tls-capture']}>
                <AppRoutes />
                <LocationProbe />
            </MemoryRouter>,
        );

        expect(screen.getByTestId('tls-capture-page')).not.toBeNull();
    });

    it('hides the TLS Capture nav item and redirects /tls-capture when consoleSettings.tlsCapture.enabled is false', () => {
        mockUseConsoleSettings.mockReturnValue({ tlsCapture: { enabled: false } });
        renderPlatform('/tls-capture');

        expect(visibleNavKeys()).not.toContain('tls-capture');
        expect(screen.queryByTestId('tls-capture-page')).toBeNull();
        expect(screen.getByTestId('applications-page')).not.toBeNull();
    });

    it('shows TLS Capture in the Environment nav and renders the page when tlsCapture.enabled is true', () => {
        mockUseConsoleSettings.mockReturnValue({ tlsCapture: { enabled: true } });
        mockUseModuleRouting.mockReturnValue({
            activeNavKey: 'tls-capture',
            navigateToKey: jest.fn(),
            rootPath: '/platform',
        });
        renderPlatform('/tls-capture');

        expect(screen.getByTestId('tls-capture-page')).not.toBeNull();
        const keys = navGroupItemKeys('System & Security');
        expect(keys).toContain('tls-capture');
        expect(keys.indexOf('tls-capture')).toBe(keys.indexOf('gateways') + 1);
    });

    it('blocks /tls-capture when the user lacks both environment-settings-r and environment-platform-r', () => {
        mockUseConsoleSettings.mockReturnValue({ tlsCapture: { enabled: true } });
        denyPermissions('environment-settings-r', 'environment-platform-r');
        renderPlatform('/tls-capture');

        expect(visibleNavKeys()).not.toContain('tls-capture');
        expect(screen.queryByTestId('tls-capture-page')).toBeNull();
        expect(screen.getByTestId('applications-page')).not.toBeNull();
    });

    it('allows /tls-capture when the user has environment-platform-r without environment-settings-r', () => {
        mockUseConsoleSettings.mockReturnValue({ tlsCapture: { enabled: true } });
        grantOnlyPermissions('environment-platform-r');
        renderPlatform('/tls-capture');

        expect(screen.getByTestId('tls-capture-page')).not.toBeNull();
    });
});
