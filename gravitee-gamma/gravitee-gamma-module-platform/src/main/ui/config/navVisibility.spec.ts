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

import { NAV_SECTIONS } from './navigation';
import {
    firstVisibleNavItemKey,
    isFederationAvailable,
    isNavItemVisible,
    landingNavItemKey,
    modulePathFor,
    NAV_ITEM_PERMISSIONS,
    pageGuardForNavItem,
    requiresOrganizationSettingsGate,
    visibleNavItemKeys,
    type NavVisibilityInput,
} from './navVisibility';

const ORGANIZATION_USER = [
    'organization-environment-r',
    'organization-role-r',
    'organization-tag-r',
    'organization-tenant-r',
    'organization-entrypoint-r',
] as const;

const ENVIRONMENT_USER = [
    'environment-api-r',
    'environment-application-c',
    'environment-application-r',
    'environment-application-u',
    'environment-application-d',
    'environment-group-r',
    'environment-documentation-r',
    'environment-integration-r',
    'environment-api_product-r',
    'environment-shared_policy_group-r',
] as const;

const FEDERATION_AGENT = [
    'environment-integration-c',
    'environment-integration-r',
    'environment-integration-u',
    'environment-integration-d',
] as const;

const GAMMA_IDENTITY_ADMIN = [
    'environment-am_configuration-c',
    'environment-am_configuration-r',
    'environment-am_configuration-u',
    'environment-agent_identity-c',
    'environment-agent_identity-r',
    'environment-agent_identity-u',
    'environment-agent_identity-d',
] as const;

const ENVIRONMENT_ADMIN = [
    ...ENVIRONMENT_USER,
    'environment-metadata-r',
    'environment-dictionary-r',
    'environment-instance-r',
    'environment-alert-r',
    'environment-notification-r',
    'environment-settings-r',
    'environment-audit-r',
    'environment-am_configuration-r',
    'environment-message-c',
    'environment-client_registration_provider-r',
] as const;

const ORGANIZATION_ADMIN = [
    ...ORGANIZATION_USER,
    'organization-settings-r',
    'organization-settings-u',
    'organization-identity_provider-r',
    'organization-audit-r',
    'organization-policies-r',
    'organization-policies-c',
    'organization-policies-d',
    'organization-policies-u',
    'organization-user-c',
    'organization-user-r',
    'organization-user-u',
    'organization-user-d',
    'organization-notification_templates-r',
    'organization-custom_user_fields-r',
] as const;

const ENTITLED_LICENSE: License = { tier: 'enterprise', packs: [], features: [], isExpired: false };
const OSS_LICENSE: License = { tier: 'oss', packs: [], features: [], isExpired: false };
const EXPIRED_LICENSE: License = { tier: 'enterprise', packs: [], features: [], isExpired: true };

function hasOf(granted: readonly string[]): (permission: string) => boolean {
    const set = new Set(granted);
    return permission => set.has(permission);
}

function visibility(granted: readonly string[], extra: Partial<NavVisibilityInput> = {}): NavVisibilityInput {
    return {
        permissionsReady: true,
        has: hasOf(granted),
        ...extra,
    };
}

describe('platform nav visibility', () => {
    it('declares a permission map for every nav item and none for organization-groups', () => {
        const keys = NAV_SECTIONS.flatMap(section => section.groups.flatMap(group => group.items.map(item => item.key)));
        expect(keys).not.toContain('organization-groups');
        expect(Object.keys(NAV_ITEM_PERMISSIONS).sort()).toEqual([...keys].sort());
        expect(Object.keys(NAV_ITEM_PERMISSIONS)).toEqual(expect.arrayContaining(['groups']));
        expect(Object.keys(NAV_ITEM_PERMISSIONS)).not.toContain('user-groups');
    });

    it('hides every item until environment permissions are ready', () => {
        const admin = visibility([...ORGANIZATION_ADMIN, ...ENVIRONMENT_ADMIN], { permissionsReady: false });
        expect(visibleNavItemKeys(admin)).toEqual([]);
    });

    it('hides unknown keys', () => {
        expect(isNavItemVisible('organization-groups', visibility([...ORGANIZATION_ADMIN, ...ENVIRONMENT_ADMIN]))).toBe(false);
        expect(isNavItemVisible('missing', visibility(['environment-application-r']))).toBe(false);
    });

    it('shows Applications, Shared Policy Groups, Groups, and Roles for ENVIRONMENT:USER with org USER', () => {
        const keys = visibleNavItemKeys(visibility([...ORGANIZATION_USER, ...ENVIRONMENT_USER]));
        expect(keys.sort()).toEqual(['api-health-check', 'applications', 'groups', 'roles', 'shared-policy-groups']);
        expect(keys).not.toContain('broadcasts');
        expect(
            firstVisibleNavItemKey(NAV_SECTIONS, itemKey =>
                isNavItemVisible(itemKey, visibility([...ORGANIZATION_USER, ...ENVIRONMENT_USER])),
            ),
        ).toBe('applications');
    });

    it('shows only Roles for FEDERATION_AGENT with org USER', () => {
        // FEDERATION_AGENT itself grants no environment-scoped Platform item; Roles is visible purely on
        // ORGANIZATION_USER's own organization-role-r, which every org member already carries.
        const input = visibility([...ORGANIZATION_USER, ...FEDERATION_AGENT]);
        expect(visibleNavItemKeys(input)).toEqual(['roles']);
        expect(firstVisibleNavItemKey(NAV_SECTIONS, itemKey => isNavItemVisible(itemKey, input))).toBe('roles');
        expect(landingNavItemKey(input)).toBe('roles');
    });

    it('lands on Applications when that item is visible, even if Organization is first in the nav', () => {
        expect(landingNavItemKey(visibility([...ORGANIZATION_ADMIN, ...ENVIRONMENT_ADMIN]))).toBe('applications');
        expect(landingNavItemKey(visibility([...ORGANIZATION_USER, ...ENVIRONMENT_USER]))).toBe('applications');
    });

    it('lands on the first remaining item when Applications is not visible', () => {
        expect(landingNavItemKey(visibility([...ORGANIZATION_ADMIN]))).toBe('tenants');
        expect(landingNavItemKey(visibility(['environment-group-r']))).toBe('groups');
        expect(landingNavItemKey(visibility([]))).toBeUndefined();
    });

    // A locked item stays in the sidebar but its route redirects away, so landing on it would bounce
    // straight back out. It must never be chosen as the landing target.
    it('never lands on a locked item, even when it is the only visible one', () => {
        const alertsOnly = visibility(['environment-alert-r'], { lockedItemKeys: ['alerts'] });
        expect(visibleNavItemKeys(alertsOnly)).toEqual(['alerts']);
        expect(landingNavItemKey(alertsOnly)).toBeUndefined();
        expect(landingNavItemKey(visibility(['environment-alert-r']))).toBe('alerts');
    });

    // A 403 on an organization-scoped page strips nothing from the environment permissions, so without
    // the denial the item stays visible and stays the landing key the page keeps redirecting back to.
    it('hides a denied item and lands elsewhere, even while its permission is still granted', () => {
        const denied = visibility([...ORGANIZATION_ADMIN], { deniedItemKeys: new Set(['tenants']) });
        expect(visibleNavItemKeys(denied)).not.toContain('tenants');
        expect(landingNavItemKey(denied)).not.toBe('tenants');
        expect(landingNavItemKey(visibility([...ORGANIZATION_ADMIN]))).toBe('tenants');
    });

    it('skips a locked item and lands on the next visible one', () => {
        const input = visibility(['environment-alert-r', 'environment-group-r'], { lockedItemKeys: ['alerts'] });
        expect(landingNavItemKey(input)).toBe('groups');
    });

    it('hides Organization and Users for ENVIRONMENT:ADMIN who is still org USER', () => {
        const keys = visibleNavItemKeys(visibility([...ORGANIZATION_USER, ...ENVIRONMENT_ADMIN]));
        expect(keys).toEqual(
            expect.arrayContaining([
                'applications',
                'metadata',
                'dictionaries',
                'shared-policy-groups',
                'gateways',
                'alerts',
                'notification-settings',
                'environment-smtp',
                'environment-cors',
                'environment-metrics-configuration',
                'security-plan-types',
                'primary-owner-mode',
                'api-review',
                'api-health-check',
                'environment-audit',
                'access-management',
                'client-registration',
                'groups',
            ]),
        );
        expect(keys).not.toContain('tenants');
        expect(keys).not.toContain('users');
        expect(keys).not.toContain('cors');
        expect(keys).not.toContain('policy-studio');
    });

    it('shows Access Management for GAMMA_IDENTITY_ADMIN or env ADMIN without org settings', () => {
        expect(requiresOrganizationSettingsGate('access-management')).toBe(false);
        expect(pageGuardForNavItem('access-management')).toEqual({ anyOf: ['environment-am_configuration-r'] });
        expect(visibleNavItemKeys(visibility([...ORGANIZATION_USER, ...GAMMA_IDENTITY_ADMIN]))).toEqual(['access-management', 'roles']);
        expect(isNavItemVisible('access-management', visibility(['environment-am_configuration-r']))).toBe(true);
        expect(isNavItemVisible('access-management', visibility([...ORGANIZATION_USER, ...ENVIRONMENT_USER]))).toBe(false);
        expect(isNavItemVisible('access-management', visibility([...ORGANIZATION_USER, ...FEDERATION_AGENT]))).toBe(false);
    });

    it('shows API Score for environment-integration-r when scoring is enabled', () => {
        const entitled = visibility(['environment-integration-r'], { apiScoreEnabled: true });

        expect(isNavItemVisible('api-score', entitled)).toBe(true);
        expect(visibleNavItemKeys(entitled)).toEqual(['api-score']);
        expect(pageGuardForNavItem('api-score')).toEqual({ anyOf: ['environment-integration-r'] });
        expect(requiresOrganizationSettingsGate('api-score')).toBe(false);
    });

    it('hides API Score without environment-integration-r even when scoring is enabled', () => {
        const unpermitted = visibility([], { apiScoreEnabled: true });

        expect(isNavItemVisible('api-score', unpermitted)).toBe(false);
        expect(visibleNavItemKeys(unpermitted)).not.toContain('api-score');
    });

    it('hides API Score when scoring is disabled, even with environment-integration-r', () => {
        const permitted = visibility(['environment-integration-r']);

        expect(isNavItemVisible('api-score', permitted)).toBe(false);
        expect(visibleNavItemKeys(permitted)).not.toContain('api-score');
    });

    it('shows TLS Capture for environment-settings-r or environment-platform-r when enabled', () => {
        expect(requiresOrganizationSettingsGate('tls-capture')).toBe(false);
        expect(pageGuardForNavItem('tls-capture')).toEqual({ anyOf: ['environment-settings-r', 'environment-platform-r'] });
        expect(isNavItemVisible('tls-capture', visibility(['environment-settings-r'], { tlsCaptureEnabled: true }))).toBe(true);
        expect(isNavItemVisible('tls-capture', visibility(['environment-platform-r'], { tlsCaptureEnabled: true }))).toBe(true);
    });

    it('hides TLS Capture when the feature flag is off or permissions are missing', () => {
        expect(isNavItemVisible('tls-capture', visibility(['environment-settings-r']))).toBe(false);
        expect(isNavItemVisible('tls-capture', visibility(['environment-settings-r'], { tlsCaptureEnabled: false }))).toBe(false);
        expect(isNavItemVisible('tls-capture', visibility([], { tlsCaptureEnabled: true }))).toBe(false);
        expect(visibleNavItemKeys(visibility([...ORGANIZATION_ADMIN, ...ENVIRONMENT_ADMIN]))).not.toContain('tls-capture');
    });

    it('shows Integrations for environment-integration-r when the federation availability gate passes', () => {
        const entitled = visibility(['environment-integration-r'], { federationAvailable: true });

        expect(isNavItemVisible('integrations', entitled)).toBe(true);
        expect(visibleNavItemKeys(entitled)).toEqual(['integrations']);
    });

    it('hides Integrations without environment-integration-r even when the availability gate passes', () => {
        const unpermitted = visibility([], { federationAvailable: true });

        expect(isNavItemVisible('integrations', unpermitted)).toBe(false);
        expect(visibleNavItemKeys(unpermitted)).not.toContain('integrations');
    });

    it('gates Integrations on environment-integration-r without the org settings gate', () => {
        expect(requiresOrganizationSettingsGate('integrations')).toBe(false);
        expect(pageGuardForNavItem('integrations')).toEqual({ anyOf: ['environment-integration-r'] });
    });

    it('makes Federation available for an entitled license', () => {
        expect(isFederationAvailable({ federationEnabled: true, license: ENTITLED_LICENSE })).toBe(true);
    });

    it.each([
        ['no license has been reported yet', true, null],
        ['the license tier is oss', true, OSS_LICENSE],
        ['the license has expired', true, EXPIRED_LICENSE],
        ['Federation is not enabled for the organization', false, ENTITLED_LICENSE],
    ])('withholds Federation availability when %s', (_case, federationEnabled, license) => {
        expect(isFederationAvailable({ federationEnabled, license })).toBe(false);
    });

    it('hides Management, CORS, SMTP, and API Logging when the user has organization-settings-u without -r', () => {
        const onlyUpdate = visibility(['organization-settings-u']);
        expect(isNavItemVisible('management-and-schedulers', onlyUpdate)).toBe(false);
        expect(isNavItemVisible('cors', onlyUpdate)).toBe(false);
        expect(isNavItemVisible('smtp', onlyUpdate)).toBe(false);
        expect(isNavItemVisible('api-logging', onlyUpdate)).toBe(false);
        expect(isNavItemVisible('users', visibility(['organization-settings-u', 'organization-user-r']))).toBe(true);
    });

    it('shows Management, CORS, SMTP, and API Logging when the user has organization-settings-r', () => {
        const canRead = visibility(['organization-settings-r']);
        expect(isNavItemVisible('management-and-schedulers', canRead)).toBe(true);
        expect(isNavItemVisible('cors', canRead)).toBe(true);
        expect(isNavItemVisible('smtp', canRead)).toBe(true);
        expect(isNavItemVisible('api-logging', canRead)).toBe(true);
        expect(isNavItemVisible('templates', canRead)).toBe(false);
    });

    it('hides API Logging for environment admin without org settings', () => {
        expect(isNavItemVisible('api-logging', visibility([...ENVIRONMENT_ADMIN]))).toBe(false);
        expect(isNavItemVisible('api-logging', visibility([...ORGANIZATION_USER, ...ENVIRONMENT_ADMIN]))).toBe(false);
    });

    it('gates Templates on organization-notification_templates-r after the org settings gate', () => {
        expect(requiresOrganizationSettingsGate('templates')).toBe(true);
        expect(isNavItemVisible('templates', visibility(['organization-settings-r']))).toBe(false);
        expect(isNavItemVisible('templates', visibility(['organization-notification_templates-r']))).toBe(false);
        expect(isNavItemVisible('templates', visibility(['organization-settings-r', 'organization-notification_templates-r']))).toBe(true);
    });

    it('shows Organization items for org ADMIN after the outer gate plus item-level -r', () => {
        const keys = visibleNavItemKeys(visibility([...ORGANIZATION_ADMIN, ...ENVIRONMENT_ADMIN]));
        expect(keys).toEqual(
            expect.arrayContaining([
                'tenants',
                'entrypoints-and-sharding-tags',
                'policy-studio',
                'access-management',
                'authentication',
                'management-and-schedulers',
                'cors',
                'smtp',
                'templates',
                'organization-audit',
                'users',
            ]),
        );
    });

    it('gates Policy Studio on organization-policies read/create/delete/update after the org settings gate', () => {
        expect(requiresOrganizationSettingsGate('policy-studio')).toBe(true);
        expect(isNavItemVisible('policy-studio', visibility(['organization-settings-r', 'organization-policies-r']))).toBe(true);
        expect(isNavItemVisible('policy-studio', visibility(['organization-policies-u']))).toBe(false);
        expect(isNavItemVisible('policy-studio', visibility(['organization-settings-r', 'organization-policies-u']))).toBe(true);
        expect(isNavItemVisible('policy-studio', visibility(['organization-settings-r']))).toBe(false);
    });

    it('does not show Tenants without organization-tenant-r even with the org settings gate', () => {
        expect(isNavItemVisible('tenants', visibility(['organization-settings-r', 'organization-tag-r']))).toBe(false);
        expect(isNavItemVisible('tenants', visibility(['organization-settings-r', 'environment-tenant-r']))).toBe(false);
        expect(isNavItemVisible('tenants', visibility(['organization-settings-r', 'organization-tenant-r']))).toBe(true);
    });

    it('gates Entrypoints on organization-tag-r after the org settings gate', () => {
        expect(
            isNavItemVisible('entrypoints-and-sharding-tags', visibility(['organization-settings-r', 'organization-entrypoint-r'])),
        ).toBe(false);
        expect(isNavItemVisible('entrypoints-and-sharding-tags', visibility(['organization-settings-r', 'organization-tag-r']))).toBe(true);
    });

    it('requires the org settings gate for Users even when the user has organization-user-r', () => {
        expect(requiresOrganizationSettingsGate('users')).toBe(true);
        expect(isNavItemVisible('users', visibility(['organization-user-r']))).toBe(false);
        expect(isNavItemVisible('users', visibility(['organization-settings-r', 'organization-user-r']))).toBe(true);
    });

    it('hides API Health Check without environment-api-r', () => {
        expect(requiresOrganizationSettingsGate('api-health-check')).toBe(false);
        expect(pageGuardForNavItem('api-health-check')).toEqual({ anyOf: ['environment-api-r'] });
        expect(isNavItemVisible('api-health-check', visibility(['environment-api-r']))).toBe(true);
        expect(isNavItemVisible('api-health-check', visibility([...ORGANIZATION_USER, 'environment-application-r']))).toBe(false);
        expect(visibleNavItemKeys(visibility([...ORGANIZATION_USER, ...ENVIRONMENT_USER]))).toContain('api-health-check');
        expect(visibleNavItemKeys(visibility([...ORGANIZATION_USER, 'environment-application-r', 'environment-group-r']))).not.toContain(
            'api-health-check',
        );
    });

    it('builds page guards from the same map as nav visibility', () => {
        expect(pageGuardForNavItem('applications')).toEqual({ anyOf: ['environment-application-r'] });
        expect(pageGuardForNavItem('access-management')).toEqual({ anyOf: ['environment-am_configuration-r'] });
        expect(pageGuardForNavItem('cors')).toEqual({
            anyOf: ['organization-settings-r'],
            alsoAnyOf: ['organization-settings-r', 'organization-settings-u'],
        });
        expect(pageGuardForNavItem('api-logging')).toEqual({
            anyOf: ['organization-settings-r'],
            alsoAnyOf: ['organization-settings-r', 'organization-settings-u'],
        });
        expect(pageGuardForNavItem('tenants')).toEqual({
            anyOf: ['organization-tenant-r'],
            alsoAnyOf: ['organization-settings-r', 'organization-settings-u'],
        });
    });

    it('gates User Fields on organization-custom_user_fields-r without the org settings gate', () => {
        expect(requiresOrganizationSettingsGate('user-fields')).toBe(false);
        expect(pageGuardForNavItem('user-fields')).toEqual({ anyOf: ['organization-custom_user_fields-r'] });
        expect(isNavItemVisible('user-fields', visibility(['organization-custom_user_fields-r']))).toBe(true);
        expect(isNavItemVisible('user-fields', visibility([...ORGANIZATION_USER, ...ENVIRONMENT_USER]))).toBe(false);
        expect(isNavItemVisible('user-fields', visibility([...ORGANIZATION_ADMIN, ...ENVIRONMENT_ADMIN]))).toBe(true);
    });

    it('gates API Review on environment-settings-r without the org settings gate', () => {
        expect(requiresOrganizationSettingsGate('api-review')).toBe(false);
        expect(pageGuardForNavItem('api-review')).toEqual({ anyOf: ['environment-settings-r'] });
        expect(isNavItemVisible('api-review', visibility(['environment-settings-r']))).toBe(true);
        expect(isNavItemVisible('api-review', visibility(['environment-quality_rule-r']))).toBe(false);
        expect(isNavItemVisible('api-review', visibility([...ORGANIZATION_USER, ...ENVIRONMENT_USER]))).toBe(false);
    });

    it('gates Metrics configuration on environment-settings-r without the org settings gate', () => {
        expect(requiresOrganizationSettingsGate('environment-metrics-configuration')).toBe(false);
        expect(pageGuardForNavItem('environment-metrics-configuration')).toEqual({ anyOf: ['environment-settings-r'] });
        expect(isNavItemVisible('environment-metrics-configuration', visibility(['environment-settings-r']))).toBe(true);
        expect(isNavItemVisible('environment-metrics-configuration', visibility(['environment-settings-u']))).toBe(false);
        expect(isNavItemVisible('environment-metrics-configuration', visibility([...ORGANIZATION_USER, ...ENVIRONMENT_USER]))).toBe(false);
        expect(isNavItemVisible('environment-metrics-configuration', visibility([...ORGANIZATION_ADMIN, ...ENVIRONMENT_ADMIN]))).toBe(true);
    });

    it('gates Broadcasts on environment-message-c without the org settings gate', () => {
        expect(requiresOrganizationSettingsGate('broadcasts')).toBe(false);
        expect(pageGuardForNavItem('broadcasts')).toEqual({ anyOf: ['environment-message-c'] });
        expect(isNavItemVisible('broadcasts', visibility(['environment-message-c']))).toBe(true);
        expect(isNavItemVisible('broadcasts', visibility([...ORGANIZATION_USER, ...ENVIRONMENT_USER]))).toBe(false);
        expect(landingNavItemKey(visibility(['environment-application-r', 'environment-message-c']))).toBe('applications');
    });

    it('gates Credentials on environment-credential-r without the org settings gate', () => {
        expect(requiresOrganizationSettingsGate('credentials')).toBe(false);
        expect(pageGuardForNavItem('credentials')).toEqual({ anyOf: ['environment-credential-r'] });
        expect(isNavItemVisible('credentials', visibility(['environment-credential-r']))).toBe(true);
        expect(isNavItemVisible('credentials', visibility([...ORGANIZATION_USER, ...ENVIRONMENT_USER]))).toBe(false);
    });

    it('gates Client Registration on environment-client_registration_provider-r without the org settings gate', () => {
        expect(requiresOrganizationSettingsGate('client-registration')).toBe(false);
        expect(pageGuardForNavItem('client-registration')).toEqual({ anyOf: ['environment-client_registration_provider-r'] });
        expect(isNavItemVisible('client-registration', visibility(['environment-client_registration_provider-r']))).toBe(true);
        expect(isNavItemVisible('client-registration', visibility([...ORGANIZATION_USER, ...ENVIRONMENT_USER]))).toBe(false);
    });

    it('gates Notifications on environment-notification-r without the org settings gate', () => {
        expect(requiresOrganizationSettingsGate('notification-settings')).toBe(false);
        expect(pageGuardForNavItem('notification-settings')).toEqual({ anyOf: ['environment-notification-r'] });
        expect(isNavItemVisible('notification-settings', visibility(['environment-notification-r']))).toBe(true);
        expect(isNavItemVisible('notification-settings', visibility([...ORGANIZATION_USER, ...ENVIRONMENT_USER]))).toBe(false);
    });

    it('does not require the org settings gate for env Groups', () => {
        expect(requiresOrganizationSettingsGate('groups')).toBe(false);
        expect(isNavItemVisible('groups', visibility(['environment-group-r']))).toBe(true);
    });

    it('fails closed for an unmapped page-guard key', () => {
        expect(pageGuardForNavItem('user-groups')).toEqual({ anyOf: [] });
        expect(pageGuardForNavItem('missing')).toEqual({ anyOf: [] });
    });

    it('hides metadata and dictionaries when the list API 403s', () => {
        const granted = visibility(['environment-metadata-r', 'environment-dictionary-r'], {
            metadataForbidden: true,
            dictionariesForbidden: true,
        });
        expect(isNavItemVisible('metadata', granted)).toBe(false);
        expect(isNavItemVisible('dictionaries', granted)).toBe(false);
    });

    it('rewrites a pasted module URL onto another leaf without dropping the host prefix', () => {
        expect(modulePathFor('/alerts', 'applications')).toBe('/applications');
        expect(modulePathFor('/environments/dev/platform/alerts', 'applications')).toBe('/environments/dev/platform/applications');
        expect(modulePathFor('/groups/group-1', 'applications')).toBe('/applications');
        expect(modulePathFor('/environments/dev/platform/environment/smtp', 'applications')).toBe(
            '/environments/dev/platform/applications',
        );
        expect(modulePathFor('/environments/dev/platform/environment/smtp', 'smtp')).toBe('/environments/dev/platform/smtp');
        expect(modulePathFor('/environments/dev/platform/environment/cors', 'environment-cors')).toBe(
            '/environments/dev/platform/environment/cors',
        );
        expect(modulePathFor('/environments/dev/platform/environment/cors', 'applications')).toBe(
            '/environments/dev/platform/applications',
        );
        expect(modulePathFor('/environments/dev/platform/applications/app-1/subscriptions/sub-1', 'groups')).toBe(
            '/environments/dev/platform/groups',
        );
        expect(modulePathFor('/environments/dev/platform', 'no-access')).toBe('/environments/dev/platform/no-access');
        expect(modulePathFor('/', 'no-access')).toBe('/no-access');
    });
});
