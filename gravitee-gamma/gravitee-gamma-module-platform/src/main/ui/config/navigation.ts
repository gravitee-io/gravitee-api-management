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
import type { NavGroup, NavItem } from '@gravitee/graphene-core';
import {
    ActivityIcon,
    AppWindowIcon,
    BarChart3Icon,
    BellIcon,
    BookOpenIcon,
    BoxesIcon,
    CloudIcon,
    DatabaseIcon,
    EyeIcon,
    FileTextIcon,
    FingerprintIcon,
    GlobeIcon,
    KeyIcon,
    KeyRoundIcon,
    LayersIcon,
    MailIcon,
    MessageSquareIcon,
    PuzzleIcon,
    RadioIcon,
    ScrollTextIcon,
    ServerIcon,
    SettingsIcon,
    ShieldCheckIcon,
    ShieldIcon,
    UserIcon,
    UsersIcon,
    UsersRoundIcon,
    WaypointsIcon,
    WorkflowIcon,
} from '@gravitee/graphene-core/icons';
import type { ElementType } from 'react';

import { ROUTES } from './routes';

export type PlatformNavSectionKey = 'organization' | 'environment' | 'team';

export interface PlatformNavSection {
    readonly key: PlatformNavSectionKey;
    readonly title: string;
    readonly icon: ElementType;
    readonly groups: NavGroup[];
}

export const NAV_SECTIONS: PlatformNavSection[] = [
    {
        key: 'organization',
        title: 'Organization',
        icon: GlobeIcon,
        groups: [
            {
                label: 'Assets',
                items: [
                    {
                        key: 'tenants',
                        title: ROUTES.tenants.label,
                        icon: BoxesIcon,
                    },
                    {
                        key: 'entrypoints-and-sharding-tags',
                        title: ROUTES['entrypoints-and-sharding-tags'].label,
                        icon: RadioIcon,
                    },
                ],
            },
            {
                label: 'Design',
                items: [
                    { key: 'policy-studio', title: ROUTES['policy-studio'].label, icon: WorkflowIcon },
                    { key: 'custom-plugins', title: ROUTES['custom-plugins'].label, icon: PuzzleIcon },
                ],
            },
            {
                label: 'System & Security',
                items: [
                    { key: 'authentication', title: ROUTES.authentication.label, icon: FingerprintIcon },
                    { key: 'management-and-schedulers', title: ROUTES['management-and-schedulers'].label, icon: SettingsIcon },
                    { key: 'cors', title: ROUTES.cors.label, icon: GlobeIcon },
                    { key: 'smtp', title: ROUTES.smtp.label, icon: MailIcon },
                    { key: 'templates', title: ROUTES.templates.label, icon: FileTextIcon },
                    { key: 'organization-audit', title: ROUTES['organization-audit'].label, icon: ScrollTextIcon },
                ],
            },
        ],
    },
    {
        key: 'environment',
        title: 'Environment',
        icon: CloudIcon,
        groups: [
            {
                label: 'APIs & Assets',
                items: [
                    { key: 'applications', title: ROUTES.applications.label, icon: AppWindowIcon },
                    { key: 'api-score', title: ROUTES['api-score'].label, icon: ShieldCheckIcon },
                    { key: 'integrations', title: ROUTES.integrations.label, icon: WaypointsIcon },
                    { key: 'metadata', title: ROUTES.metadata.label, icon: DatabaseIcon },
                    { key: 'dictionaries', title: ROUTES.dictionaries.label, icon: BookOpenIcon },
                    { key: 'user-fields', title: ROUTES['user-fields'].label, icon: UserIcon },
                    { key: 'shared-policy-groups', title: ROUTES['shared-policy-groups'].label, icon: LayersIcon },
                    { key: 'broadcasts', title: ROUTES.broadcasts.label, icon: MessageSquareIcon },
                ],
            },
            {
                label: 'System & Security',
                items: [
                    { key: 'credentials', title: ROUTES.credentials.label, icon: KeyRoundIcon },
                    { key: 'primary-owner-mode', title: ROUTES['primary-owner-mode'].label, icon: UsersRoundIcon },
                    { key: 'access-management', title: ROUTES['access-management'].label, icon: ShieldIcon },
                    { key: 'api-review', title: ROUTES['api-review'].label, icon: EyeIcon },
                    { key: 'gateways', title: ROUTES.gateways.label, icon: ServerIcon },
                    { key: 'alerts', title: ROUTES.alerts.label, icon: BellIcon },
                    { key: 'notification-settings', title: ROUTES['notification-settings'].label, icon: MailIcon },
                    { key: 'api-health-check', title: ROUTES['api-health-check'].label, icon: ActivityIcon },
                    { key: 'environment-smtp', title: ROUTES['environment-smtp'].label, icon: SettingsIcon },
                    { key: 'environment-cors', title: ROUTES['environment-cors'].label, icon: GlobeIcon },
                    { key: 'api-logging', title: ROUTES['api-logging'].label, icon: FileTextIcon },
                    {
                        key: 'environment-metrics-configuration',
                        title: ROUTES['environment-metrics-configuration'].label,
                        icon: BarChart3Icon,
                    },
                    { key: 'security-plan-types', title: ROUTES['security-plan-types'].label, icon: KeyIcon },
                    { key: 'client-registration', title: ROUTES['client-registration'].label, icon: KeyRoundIcon },
                    { key: 'environment-audit', title: ROUTES['environment-audit'].label, icon: ScrollTextIcon },
                ],
            },
        ],
    },
    {
        key: 'team',
        title: 'Team',
        icon: UsersIcon,
        groups: [
            {
                label: 'Team',
                items: [
                    { key: 'users', title: ROUTES.users.label, icon: UsersIcon },
                    { key: 'groups', title: ROUTES.groups.label, icon: UsersRoundIcon },
                    { key: 'roles', title: ROUTES.roles.label, icon: ShieldIcon },
                ],
            },
        ],
    },
];

/** A section links to its first visible item, the page selecting it navigates to. */
export function platformPrimaryNavItems(sections: readonly PlatformNavSection[], hrefForItem: (itemKey: string) => string): NavItem[] {
    return sections.map(section => {
        const firstKey = firstNavItemKey(section);
        return { key: section.key, title: section.title, icon: section.icon, href: firstKey ? hrefForItem(firstKey) : undefined };
    });
}

export function findNavSectionKey(sections: readonly PlatformNavSection[], itemKey: string): PlatformNavSectionKey | undefined {
    return sections.find(section => section.groups.some(group => group.items.some(item => item.key === itemKey)))?.key;
}

export function firstNavItemKey(section: PlatformNavSection): string | undefined {
    for (const group of section.groups) {
        const firstItem = group.items[0];
        if (firstItem) {
            return firstItem.key;
        }
    }
    return undefined;
}

export function filterNavSections(sections: readonly PlatformNavSection[], isVisible: (itemKey: string) => boolean): PlatformNavSection[] {
    return sections
        .map(section => ({
            ...section,
            groups: section.groups
                .map(group => ({
                    ...group,
                    items: group.items.filter(item => isVisible(item.key)),
                }))
                .filter(group => group.items.length > 0),
        }))
        .filter(section => section.groups.length > 0);
}

/** Marks a visible nav item as license-locked (`access: 'locked'`) so Graphene shows the Upgrade pill. */
export function lockNavItem(sections: PlatformNavSection[], itemKey: string, locked: boolean): PlatformNavSection[] {
    if (!locked) {
        return sections;
    }
    return sections.map(section => ({
        ...section,
        groups: section.groups.map(group => ({
            ...group,
            items: group.items.map(item => (item.key === itemKey ? { ...item, access: 'locked' as const } : item)),
        })),
    }));
}
