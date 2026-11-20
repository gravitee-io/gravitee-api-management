/*
 * Copyright (C) 2026 The Gravitee team (http://gravitee.io)
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *         http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
import { useToHref } from '@gravitee/gamma-modules-sdk/routing';
import { AppContextBar, AppLayout, AppSidebar, ContentHeader, LayoutSlotsProvider, useLayoutSlots } from '@gravitee/graphene-core';
import { Globe } from 'lucide-react';
import type { ReactNode } from 'react';
import { Suspense, useCallback, useEffect, useMemo } from 'react';
import { Outlet, useLocation, useNavigate } from 'react-router-dom';

import { ContentSkeleton } from './ContentSkeleton';
import { UserMenu } from './UserMenu';
import { useAvatarCacheBust, useLogout, useUser } from '../../features/auth';
import { useEnvironmentStore } from '../../features/environment/environment.store';
import { getPrimaryHrid, useEnvHrid } from '../../features/environment/environment.utils';
import {
    ACCOUNT_MANAGEMENT,
    PORTALS_MODULE_ID,
    HOME_ICON,
    MODULE_ICONS,
    buildPortalNextEditorUrl,
    findModuleProduct,
    orderByCatalog,
    type GammaModule,
} from '../../features/modules';
import { currentUserAvatarUrl } from '../../pages/my-account/myAccount.mapping';
import { PendingTasksBadge } from '../../pages/tasks';
import { useBootstrapStore } from '../config/bootstrap.store';
import { buildPathnameAfterEnvironmentChange, pathSegmentsAfterEnvironment } from '../config/routes';

const GAMMA_APP_KEY = 'gamma-console';

const hostAppDefinition = {
    key: GAMMA_APP_KEY,
    label: 'Home',
    // Only shown when Home sits in the grid, next to a pinned Account Management.
    description: 'Overview and quick actions',
    icon: <HOME_ICON className="size-5" />,
    pinned: true,
};

function moduleIcon(moduleId: string): ReactNode {
    const Icon = MODULE_ICONS[moduleId];
    return Icon ? <Icon className="size-5" /> : <Globe size={20} />;
}

function appPath(appKey: string, envHrid: string): string {
    return `/environments/${envHrid}/${appKey === GAMMA_APP_KEY ? 'home' : appKey}`;
}

function buildAppDefinitions(modules: readonly GammaModule[], appHref: (appKey: string) => string | undefined) {
    const hasAccountManagement = modules.some(m => m.id === ACCOUNT_MANAGEMENT.id);
    // Home is environment-scoped: next to Account Management it is one more app of the grid.
    const accountManagement = hasAccountManagement
        ? [
              {
                  key: ACCOUNT_MANAGEMENT.id,
                  label: ACCOUNT_MANAGEMENT.label,
                  icon: moduleIcon(ACCOUNT_MANAGEMENT.id),
                  href: appHref(ACCOUNT_MANAGEMENT.id),
                  pinned: true,
              },
          ]
        : [];
    return [
        ...accountManagement,
        { ...hostAppDefinition, href: appHref(GAMMA_APP_KEY), pinned: !hasAccountManagement },
        ...orderByCatalog(modules.filter(m => m.id !== ACCOUNT_MANAGEMENT.id)).map(m => {
            const product = findModuleProduct(m.id);
            return {
                key: m.id,
                label: product?.label ?? m.name,
                description: product?.tagline ?? m.name,
                icon: moduleIcon(m.id),
                href: appHref(m.id),
            };
        }),
    ];
}

function resolveActiveAppKey(pathname: string, envHrid: string, modules: readonly GammaModule[]): string {
    const rest = pathSegmentsAfterEnvironment(pathname, envHrid);
    if (rest.length === 0) {
        return GAMMA_APP_KEY;
    }
    if (rest[0] === 'home' || rest[0] === 'about') {
        return GAMMA_APP_KEY;
    }
    for (const m of modules) {
        if (rest[0] === m.id) {
            return m.id;
        }
    }
    return GAMMA_APP_KEY;
}

/** Most specific first, so a tab truncated by the browser still shows which page it holds. */
function buildDocumentTitle(breadcrumbLabels: readonly string[], appLabel: string | undefined, suffix: string): string {
    const segments = [...breadcrumbLabels].reverse();
    if (appLabel) {
        segments.push(appLabel);
    }
    return [...segments, suffix].join(' · ');
}

function documentTitleSuffix(managementTitle: string | undefined): string {
    const trimmed = managementTitle?.trim();
    // 'Gravitee.io Management' mirrors the backend default Key.MANAGEMENT_TITLE.
    if (!trimmed || trimmed === 'Gravitee.io Management') {
        return 'Gravitee Gamma';
    }
    return trimmed;
}

function useDocumentTitle(title: string) {
    useEffect(() => {
        const previousTitle = document.title;
        document.title = title;
        return () => {
            document.title = previousTitle;
        };
    }, [title]);
}

function ShellLayoutInner({ modules }: { readonly modules: readonly GammaModule[] }) {
    const user = useUser();
    const logout = useLogout();
    const navigate = useNavigate();
    const envHrid = useEnvHrid();
    const { pathname } = useLocation();
    const { slots } = useLayoutSlots();
    const cacheBust = useAvatarCacheBust();
    const config = useBootstrapStore(s => s.config);

    const environments = useEnvironmentStore(s => s.environments);

    const toHref = useToHref();
    const consoleUrl = config?.consoleUrl;
    const apps = useMemo(
        () =>
            buildAppDefinitions(modules, appKey => {
                if (appKey === PORTALS_MODULE_ID) {
                    return consoleUrl ? buildPortalNextEditorUrl(consoleUrl, envHrid) : undefined;
                }
                return toHref(appPath(appKey, envHrid));
            }),
        [consoleUrl, modules, toHref, envHrid],
    );
    const activeAppKey = useMemo(() => resolveActiveAppKey(pathname, envHrid, modules), [pathname, envHrid, modules]);
    // Account Management sits above the environments, so switching environments means nothing there.
    const isAccountScoped = activeAppKey === ACCOUNT_MANAGEMENT.id;

    // Home is the host, not a product: its pages are titled by their breadcrumbs alone.
    const activeAppLabel = activeAppKey === GAMMA_APP_KEY ? undefined : apps.find(app => app.key === activeAppKey)?.label;
    useDocumentTitle(
        buildDocumentTitle(
            slots.breadcrumbs.map(crumb => crumb.label),
            activeAppLabel,
            documentTitleSuffix(config?.managementTitle),
        ),
    );

    const envItems = useMemo(
        () => environments.map(env => ({ key: getPrimaryHrid(env), label: env.name ?? getPrimaryHrid(env) })),
        [environments],
    );

    const handleAppChange = useCallback(
        (key: string) => {
            if (key === PORTALS_MODULE_ID) {
                if (config?.consoleUrl) {
                    window.open(buildPortalNextEditorUrl(config.consoleUrl, envHrid), '_blank', 'noopener,noreferrer');
                }
                return;
            }
            navigate(appPath(key, envHrid));
        },
        [config?.consoleUrl, envHrid, navigate],
    );

    // `search` and `hash` are dropped along with the sub-path -- they carry filters and tabs that
    // are just as environment-scoped. EnvironmentGuard owns adopting the new environment.
    const handleEnvironmentChange = useCallback(
        (newEnvHrid: string) => {
            navigate({ pathname: buildPathnameAfterEnvironmentChange(pathname, envHrid, newEnvHrid) });
        },
        [envHrid, navigate, pathname],
    );

    const handleSignOut = useCallback(() => {
        void logout();
    }, [logout]);

    return (
        <AppLayout
            defaultSidebarMode="hover-expand"
            defaultTheme="system"
            fullHeight
            viewMode={slots.viewMode}
            contextExpanded={slots.contextExpanded}
            contextSidebar={slots.contextSidebar}
            contentVariant={slots.contentVariant}
            banner={slots.banner}
            bannerSticky={slots.bannerSticky}
            sidebar={
                <AppSidebar
                    onLogoClick={() => navigate('/')}
                    renderNavigation={() => slots.navigation}
                    renderFooter={slots.footer ? () => slots.footer : undefined}
                />
            }
            subheader={
                <ContentHeader
                    appContext={
                        <AppContextBar
                            apps={apps}
                            activeAppKey={activeAppKey}
                            onAppChange={handleAppChange}
                            environments={isAccountScoped ? undefined : envItems}
                            activeEnvironmentKey={envHrid}
                            onEnvironmentChange={handleEnvironmentChange}
                        />
                    }
                    leading={slots.leading}
                    breadcrumbs={slots.breadcrumbs}
                    trailing={
                        user ? (
                            <div className="flex items-center gap-3">
                                <PendingTasksBadge />
                                <UserMenu
                                    name={user.displayName}
                                    email={user.email}
                                    avatarSrc={
                                        user.id && config
                                            ? currentUserAvatarUrl(config.managementBaseURL, config.organizationId, user.id, cacheBust)
                                            : undefined
                                    }
                                    onMyAccount={() => navigate(`/environments/${envHrid}/my-account`)}
                                    onSignOut={handleSignOut}
                                />
                            </div>
                        ) : undefined
                    }
                />
            }
        >
            <Suspense fallback={<ContentSkeleton />}>
                <Outlet />
            </Suspense>
        </AppLayout>
    );
}

export function ShellLayout({ modules }: { readonly modules: readonly GammaModule[] }) {
    return (
        <LayoutSlotsProvider>
            <ShellLayoutInner modules={modules} />
        </LayoutSlotsProvider>
    );
}
