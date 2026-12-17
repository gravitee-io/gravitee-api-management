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
import { METRICS_CONFIGURATION_LOCATION } from '@gravitee/gamma-ui-shared/observability';
import {
    ActivityIcon,
    BarChart3Icon,
    CloudIcon,
    EyeIcon,
    FileTextIcon,
    GlobeIcon,
    KeyRoundIcon,
    LockIcon,
    MailIcon,
    MessageSquareIcon,
    SettingsIcon,
    ShieldCheckIcon,
    ShieldIcon,
    UserIcon,
    UsersIcon,
    UsersRoundIcon,
} from '@gravitee/graphene-core/icons';

import { filterNavSections, findNavSectionKey, firstNavItemKey, lockNavItem, NAV_SECTIONS, platformPrimaryNavItems } from './navigation';
import { PLATFORM_ROUTE_CONFIG, ROUTES } from './routes';

function sectionKeys(label: string, groupLabel: string): string[] {
    const section = NAV_SECTIONS.find(candidate => candidate.title === label);
    const group = section?.groups.find(candidate => candidate.label === groupLabel);
    return group?.items.map(item => item.key) ?? [];
}

describe('platform navigation config', () => {
    it('exposes Organization, Environment, and Team as the only primary sections', () => {
        expect(NAV_SECTIONS.map(section => section.key)).toEqual(['organization', 'environment', 'team']);
        expect(NAV_SECTIONS.map(section => section.title)).toEqual(['Organization', 'Environment', 'Team']);
        expect(NAV_SECTIONS[0]?.icon).toBe(GlobeIcon);
        expect(NAV_SECTIONS[1]?.icon).toBe(CloudIcon);
        expect(NAV_SECTIONS[2]?.icon).toBe(UsersIcon);
    });

    it('does not include a General primary section', () => {
        expect(NAV_SECTIONS.some(section => section.key === 'general' || section.title === 'General')).toBe(false);
    });

    it('places Tenants then Entrypoints & Sharding Tags under Organization / Assets', () => {
        expect(sectionKeys('Organization', 'Assets')).toEqual(['tenants', 'entrypoints-and-sharding-tags']);
    });

    it('places Policy Studio under Organization / Design', () => {
        expect(sectionKeys('Organization', 'Design')).toEqual(['policy-studio']);
    });

    it('places Authentication, Management & Schedulers, CORS, SMTP, Templates, then Audit under Organization / System & Security', () => {
        expect(sectionKeys('Organization', 'System & Security')).toEqual([
            'authentication',
            'management-and-schedulers',
            'cors',
            'smtp',
            'templates',
            'organization-audit',
        ]);
        expect(sectionKeys('Organization', 'System & Security')).not.toContain('access-management');
        const systemItems =
            NAV_SECTIONS.find(section => section.key === 'organization')?.groups.find(group => group.label === 'System & Security')
                ?.items ?? [];
        expect(systemItems.find(item => item.key === 'smtp')?.icon).toBe(MailIcon);
        expect(systemItems.find(item => item.key === 'templates')?.icon).toBe(FileTextIcon);
    });

    it('places Applications, API Score, Integrations, Metadata, Dictionaries, User Fields, Shared Policy Groups, then Broadcasts under Environment / APIs & Assets', () => {
        expect(sectionKeys('Environment', 'APIs & Assets')).toEqual([
            'applications',
            'api-score',
            'integrations',
            'metadata',
            'dictionaries',
            'user-fields',
            'shared-policy-groups',
            'broadcasts',
        ]);
        const assetItems =
            NAV_SECTIONS.find(section => section.key === 'environment')?.groups.find(group => group.label === 'APIs & Assets')?.items ?? [];
        expect(assetItems.find(item => item.key === 'api-score')?.icon).toBe(ShieldCheckIcon);
        expect(assetItems.find(item => item.key === 'api-score')?.title).toBe('API Score');
        expect(assetItems.find(item => item.key === 'broadcasts')?.icon).toBe(MessageSquareIcon);
        expect(assetItems.find(item => item.key === 'broadcasts')?.title).toBe('Broadcasts');
        expect(assetItems.find(item => item.key === 'user-fields')?.icon).toBe(UserIcon);
        expect(assetItems.find(item => item.key === 'user-fields')?.title).toBe('User Fields');
    });

    it('declares the user-fields route in platform routing config', () => {
        expect(PLATFORM_ROUTE_CONFIG.routeKeys).toContain('user-fields');
        expect(ROUTES['user-fields']).toEqual({ path: 'user-fields', label: 'User Fields' });
        expect(findNavSectionKey(NAV_SECTIONS, 'user-fields')).toBe('environment');
    });

    it('places Credentials, Primary Owner Mode, Access Management, API Review, Gateways, TLS Capture, Alerts, Notifications, API Health Check, SMTP, CORS, API Logging, Metrics configuration, Security Plan Types, Client Registration, and Audit under Environment / System & Security', () => {
        expect(sectionKeys('Environment', 'System & Security')).toEqual([
            'credentials',
            'primary-owner-mode',
            'access-management',
            'api-review',
            'gateways',
            'tls-capture',
            'alerts',
            'notification-settings',
            'api-health-check',
            'environment-smtp',
            'environment-cors',
            'api-logging',
            'environment-metrics-configuration',
            'security-plan-types',
            'client-registration',
            'environment-audit',
        ]);
        const systemItems =
            NAV_SECTIONS.find(section => section.key === 'environment')?.groups.find(group => group.label === 'System & Security')?.items ??
            [];
        expect(systemItems.find(item => item.key === 'credentials')?.title).toBe('Credentials');
        expect(systemItems.find(item => item.key === 'credentials')?.icon).toBe(KeyRoundIcon);
        expect(systemItems.find(item => item.key === 'primary-owner-mode')?.title).toBe('Primary Owner Mode');
        expect(systemItems.find(item => item.key === 'primary-owner-mode')?.icon).toBe(UsersRoundIcon);
        expect(systemItems.find(item => item.key === 'notification-settings')?.title).toBe('Notifications');
        expect(systemItems.find(item => item.key === 'api-review')?.icon).toBe(EyeIcon);
        expect(systemItems.find(item => item.key === 'api-review')?.title).toBe('API Review');
        expect(systemItems.find(item => item.key === 'tls-capture')?.icon).toBe(LockIcon);
        expect(systemItems.find(item => item.key === 'tls-capture')?.title).toBe('TLS Capture');
        expect(systemItems.find(item => item.key === 'environment-metrics-configuration')?.title).toBe('Metrics configuration');
        expect(systemItems.find(item => item.key === 'environment-metrics-configuration')?.icon).toBe(BarChart3Icon);
        expect(systemItems.find(item => item.key === 'api-health-check')?.icon).toBe(ActivityIcon);
        expect(systemItems.find(item => item.key === 'api-health-check')?.title).toBe('API Health Check');
        expect(systemItems.find(item => item.key === 'environment-smtp')?.icon).toBe(SettingsIcon);
        expect(systemItems.find(item => item.key === 'environment-cors')?.icon).toBe(GlobeIcon);
    });

    it('declares the tls-capture route in platform routing config', () => {
        expect(PLATFORM_ROUTE_CONFIG.routeKeys).toContain('tls-capture');
        expect(ROUTES['tls-capture']).toEqual({ path: 'tls-capture', label: 'TLS Capture' });
        expect(findNavSectionKey(NAV_SECTIONS, 'tls-capture')).toBe('environment');
    });

    it('declares the credentials route in platform routing config', () => {
        expect(PLATFORM_ROUTE_CONFIG.routeKeys).toContain('credentials');
        expect(ROUTES.credentials).toEqual({ path: 'credentials', label: 'Credentials' });
        expect(findNavSectionKey(NAV_SECTIONS, 'credentials')).toBe('environment');
    });

    it('declares the primary-owner-mode route in platform routing config', () => {
        expect(PLATFORM_ROUTE_CONFIG.routeKeys).toContain('primary-owner-mode');
        expect(ROUTES['primary-owner-mode']).toEqual({ path: 'primary-owner-mode', label: 'Primary Owner Mode' });
        expect(findNavSectionKey(NAV_SECTIONS, 'primary-owner-mode')).toBe('environment');
    });

    it('declares the api-review route in platform routing config', () => {
        expect(PLATFORM_ROUTE_CONFIG.routeKeys).toContain('api-review');
        expect(ROUTES['api-review']).toEqual({ path: 'api-review', label: 'API Review' });
        expect(findNavSectionKey(NAV_SECTIONS, 'api-review')).toBe('environment');
    });

    it('declares the client-registration route in platform routing config', () => {
        expect(PLATFORM_ROUTE_CONFIG.routeKeys).toContain('client-registration');
        expect(ROUTES['client-registration']).toEqual({ path: 'client-registration', label: 'Client Registration' });
        expect(findNavSectionKey(NAV_SECTIONS, 'client-registration')).toBe('environment');
    });

    it('declares the api-health-check route in platform routing config', () => {
        expect(PLATFORM_ROUTE_CONFIG.routeKeys).toContain('api-health-check');
        expect(ROUTES['api-health-check']).toEqual({ path: 'api-health-check', label: 'API Health Check' });
        expect(findNavSectionKey(NAV_SECTIONS, 'api-health-check')).toBe('environment');
    });

    it('places Users, Groups, and Roles under Team', () => {
        const teamGroup = NAV_SECTIONS.find(section => section.key === 'team')?.groups.find(group => group.label === 'Team');
        expect(teamGroup?.items.map(item => item.key)).toEqual(['users', 'groups', 'roles']);
        expect(teamGroup?.items[0]?.title).toBe('Users');
        expect(teamGroup?.items[0]?.icon).toBe(UsersIcon);
        expect(teamGroup?.items[1]?.title).toBe('Groups');
        expect(teamGroup?.items[1]?.icon).toBe(UsersRoundIcon);
        expect(teamGroup?.items[2]?.title).toBe('Roles');
        expect(teamGroup?.items[2]?.icon).toBe(ShieldIcon);
    });

    it('builds primary items from visible sections', () => {
        const items = platformPrimaryNavItems(NAV_SECTIONS, itemKey => `/${itemKey}`);
        expect(items.map(item => item.key)).toEqual(['organization', 'environment', 'team']);
        expect(items.map(item => item.title)).toEqual(['Organization', 'Environment', 'Team']);
        expect(items.some(item => item.title === 'Platform')).toBe(false);
    });

    it('links each primary item to the first item of its section', () => {
        const items = platformPrimaryNavItems(NAV_SECTIONS, itemKey => `/${itemKey}`);
        expect(items.map(item => item.href)).toEqual(['/tenants', '/applications', '/users']);
    });

    it('leaves a primary item without a link when its section has no items', () => {
        const emptySections = NAV_SECTIONS.map(section => ({ ...section, groups: [] }));
        expect(platformPrimaryNavItems(emptySections, itemKey => `/${itemKey}`).map(item => item.href)).toEqual([
            undefined,
            undefined,
            undefined,
        ]);
    });

    it('resolves the section that owns a nav item', () => {
        expect(findNavSectionKey(NAV_SECTIONS, 'applications')).toBe('environment');
        expect(findNavSectionKey(NAV_SECTIONS, 'users')).toBe('team');
        expect(findNavSectionKey(NAV_SECTIONS, 'access-management')).toBe('environment');
        expect(findNavSectionKey(NAV_SECTIONS, 'tenants')).toBe('organization');
        expect(findNavSectionKey(NAV_SECTIONS, 'policy-studio')).toBe('organization');
        expect(findNavSectionKey(NAV_SECTIONS, 'authentication')).toBe('organization');
        expect(findNavSectionKey(NAV_SECTIONS, 'organization-audit')).toBe('organization');
        expect(findNavSectionKey(NAV_SECTIONS, 'environment-audit')).toBe('environment');
        expect(findNavSectionKey(NAV_SECTIONS, 'missing')).toBeUndefined();
    });

    it('returns the first visible item in a section', () => {
        const organization = NAV_SECTIONS.find(section => section.key === 'organization');
        expect(organization).toBeDefined();
        expect(firstNavItemKey(organization!)).toBe('tenants');
    });

    it('filters hidden items and drops empty groups and sections', () => {
        const filtered = filterNavSections(NAV_SECTIONS, key => key === 'users');

        expect(filtered.map(section => section.key)).toEqual(['team']);
        expect(filtered[0]?.groups).toEqual([
            expect.objectContaining({
                label: 'Team',
                items: [expect.objectContaining({ key: 'users' })],
            }),
        ]);
    });

    it('locks a visible nav item without hiding it', () => {
        const findAlerts = (sections: { groups: { items: { key: string; access?: string }[] }[] }[]) =>
            sections
                .flatMap(section => section.groups)
                .flatMap(group => group.items)
                .find(item => item.key === 'alerts');

        expect(findAlerts(lockNavItem([...NAV_SECTIONS], 'alerts', true))?.access).toBe('locked');
        expect(findAlerts(lockNavItem([...NAV_SECTIONS], 'alerts', false))?.access).toBeUndefined();
    });

    it('declares the api-score route in platform routing config', () => {
        expect(PLATFORM_ROUTE_CONFIG.routeKeys).toContain('api-score');
        expect(ROUTES['api-score']).toEqual({ path: 'api-score', label: 'API Score' });
        expect(findNavSectionKey(NAV_SECTIONS, 'api-score')).toBe('environment');
    });

    it('declares the integrations route in platform routing config', () => {
        expect(PLATFORM_ROUTE_CONFIG.routeKeys).toContain('integrations');
        expect(ROUTES.integrations).toEqual({ path: 'integrations', label: 'Integrations' });
    });

    it('declares the users route in platform routing config', () => {
        expect(PLATFORM_ROUTE_CONFIG.routeKeys).toContain('users');
        expect(ROUTES.users).toEqual({ path: 'users', label: 'Users' });
    });

    it('declares the groups route in platform routing config', () => {
        expect(PLATFORM_ROUTE_CONFIG.routeKeys).toContain('groups');
        expect(ROUTES.groups).toEqual({ path: 'groups', label: 'Groups' });
    });

    it('declares the roles route in platform routing config', () => {
        expect(PLATFORM_ROUTE_CONFIG.routeKeys).toContain('roles');
        expect(ROUTES.roles).toEqual({ path: 'roles', label: 'Roles' });
        expect(findNavSectionKey(NAV_SECTIONS, 'roles')).toBe('team');
    });

    it('declares the tenants route in platform routing config', () => {
        expect(PLATFORM_ROUTE_CONFIG.routeKeys).toContain('tenants');
        expect(ROUTES.tenants).toEqual({ path: 'tenants', label: 'Tenants' });
    });

    it('declares the organization-audit route in platform routing config', () => {
        expect(PLATFORM_ROUTE_CONFIG.routeKeys).toContain('organization-audit');
        expect(ROUTES['organization-audit']).toEqual({ path: 'organization-audit', label: 'Audit' });
    });

    it('declares the environment-audit route in platform routing config', () => {
        expect(PLATFORM_ROUTE_CONFIG.routeKeys).toContain('environment-audit');
        expect(ROUTES['environment-audit']).toEqual({ path: 'environment-audit', label: 'Audit' });
    });

    it('declares the shared-policy-groups route in platform routing config', () => {
        expect(PLATFORM_ROUTE_CONFIG.routeKeys).toContain('shared-policy-groups');
        expect(ROUTES['shared-policy-groups']).toEqual({ path: 'shared-policy-groups', label: 'Shared Policy Groups' });
    });

    it('declares the broadcasts route in platform routing config', () => {
        expect(PLATFORM_ROUTE_CONFIG.routeKeys).toContain('broadcasts');
        expect(ROUTES.broadcasts).toEqual({ path: 'broadcasts', label: 'Broadcasts' });
        expect(findNavSectionKey(NAV_SECTIONS, 'broadcasts')).toBe('environment');
    });

    it('declares organization console settings routes', () => {
        expect(PLATFORM_ROUTE_CONFIG.routeKeys).toEqual(expect.arrayContaining(['management-and-schedulers', 'cors', 'smtp', 'templates']));
        expect(ROUTES['management-and-schedulers']).toEqual({
            path: 'management-and-schedulers',
            label: 'Management & Schedulers',
        });
        expect(ROUTES.cors).toEqual({ path: 'cors', label: 'CORS' });
        expect(ROUTES.smtp).toEqual({ path: 'smtp', label: 'SMTP' });
        expect(ROUTES.templates).toEqual({ path: 'templates', label: 'Templates' });
    });

    it('declares the environment-smtp route in platform routing config', () => {
        expect(PLATFORM_ROUTE_CONFIG.routeKeys).toContain('environment-smtp');
        expect(ROUTES['environment-smtp']).toEqual({ path: 'environment/smtp', label: 'SMTP' });
    });

    it('declares the environment-cors route in platform routing config', () => {
        expect(PLATFORM_ROUTE_CONFIG.routeKeys).toContain('environment-cors');
        expect(ROUTES['environment-cors']).toEqual({ path: 'environment/cors', label: 'CORS' });
    });

    it('declares the authentication route in platform routing config', () => {
        expect(PLATFORM_ROUTE_CONFIG.routeKeys).toContain('authentication');
        expect(ROUTES.authentication).toEqual({ path: 'authentication', label: 'Authentication' });
    });

    it('does not expose no-access as a sidebar item', () => {
        expect(sectionKeys('Organization', 'System & Security')).not.toContain('no-access');
        expect(sectionKeys('Environment', 'System & Security')).not.toContain('no-access');
        expect(sectionKeys('Team', 'Team')).not.toContain('no-access');
        expect(PLATFORM_ROUTE_CONFIG.routeKeys).toContain('no-access');
    });
});

describe('Metrics configuration location', () => {
    // Other modules send their readers here by this location (the APIM module's Observability › Settings hint).
    it('is where the shared location says, by the labels this navigation renders', () => {
        const section = NAV_SECTIONS.find(candidate => candidate.title === METRICS_CONFIGURATION_LOCATION.section);
        const group = section?.groups.find(candidate => candidate.label === METRICS_CONFIGURATION_LOCATION.group);

        expect(group?.items.map(item => item.key)).toContain('environment-metrics-configuration');
        expect(ROUTES['environment-metrics-configuration'].label).toBe(METRICS_CONFIGURATION_LOCATION.page);
    });
});
