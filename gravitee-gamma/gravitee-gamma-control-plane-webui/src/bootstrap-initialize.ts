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
import { useAuthStore } from './features/auth';
import { useEnvironmentStore } from './features/environment';
import { startEnvironmentSync } from './features/environment/environment-sync';
import { loadOrganizationLicense } from './features/license/load-organization-license';
import { startPermissionSync } from './features/permissions/permission-sync';
import { useBootstrapStore } from './shared/config/bootstrap.store';
import { consolePath } from './shared/config/console-path';
import { resolveRouterBasename } from './shared/config/resolve-router-basename';

/**
 * Loads config, session, and (when the user is authenticated) the environment list
 * before the React app mounts.
 */
export async function runApplicationBootstrap(): Promise<void> {
    await useBootstrapStore.getState().initialize();

    startPermissionSync();
    startEnvironmentSync();

    const config = useBootstrapStore.getState().config!;

    await useAuthStore.getState().initialize();
    if (useAuthStore.getState().user) {
        await useEnvironmentStore.getState().initialize(config.organizationId);
        await loadOrganizationLicense().catch((error: unknown) => {
            console.error('Failed to load organization license', error);
        });
    }

    // The OAuth state holds a router path, so the base path must be put back before leaving the callback URL.
    const oauthRedirectUrl = useAuthStore.getState().oauthRedirectUrl;
    if (oauthRedirectUrl) {
        const basename = resolveRouterBasename().replace(/\/$/, '');
        window.history.replaceState({}, '', `${basename}${consolePath(oauthRedirectUrl)}`);
    }
}
