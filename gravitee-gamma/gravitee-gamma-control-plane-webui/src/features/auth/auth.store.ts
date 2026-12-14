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
import { UserManager, WebStorageStateStore } from 'oidc-client-ts';
import { create } from 'zustand';
import { devtools } from 'zustand/middleware';

import { licenseService } from '@gravitee/gamma-modules-sdk';

import type { CurrentUser, SocialIdentityProvider } from './auth.types';
import { leaveTo } from './leaveTo';
import { normalizeCurrentUser } from './normalizeCurrentUser';
import { OpenIdScopeFilteringStateStore } from './openIdScopeFilteringStateStore';
import { isPlatformUnavailable, managementApi } from '../../shared/api/api-client';
import { useBootstrapStore } from '../../shared/config/bootstrap.store';
import { useEnvironmentStore } from '../environment/environment.store';
import { loadOrganizationLicense } from '../license/load-organization-license';

const USER_PROVIDER_ID_SELECTED = 'user-provider-id-selected';
const LOGIN_LICENSE_TIMEOUT_MS = 2000;

/** One UserManager per provider, rebuilt when idTokenExposed changes so its state store follows the setting. */
const oidcManagers: Record<string, { manager: UserManager; idTokenExposed: boolean }> = {};

/** Bumped on logout so in-flight GET /user cannot write the store after sign-out. */
let sessionEpoch = 0;

function getOrCreateUserManager(provider: SocialIdentityProvider): UserManager {
    const config = useBootstrapStore.getState().config!;
    const cached = oidcManagers[provider.id];
    if (cached?.idTokenExposed === config.idTokenExposed) return cached.manager;

    const baseURL = `${config.managementBaseURL}/organizations/${config.organizationId}`;

    const manager = new UserManager({
        authority: provider.authorizationEndpoint,
        client_id: provider.clientId,
        redirect_uri: `${(window.location.origin + window.location.pathname).replace(/\/$/, '')}`,
        post_logout_redirect_uri: `${(window.location.origin + window.location.pathname).replace(/\/$/, '') + '/login'}`,
        scope: (provider.scopes ?? []).join(provider.scopeDelimiter ?? ' '),
        response_type: 'code',
        response_mode: 'query',
        loadUserInfo: false,
        userStore: new WebStorageStateStore({ store: window.localStorage }),
        stateStore: config.idTokenExposed
            ? new WebStorageStateStore({ store: window.localStorage })
            : new OpenIdScopeFilteringStateStore({ store: window.localStorage }),
        fetchRequestCredentials: 'include',
        extraHeaders: {
            'X-Requested-With': 'XMLHttpRequest',
            'X-Xsrf-Token': localStorage.getItem('XSRF-TOKEN') ?? '',
        },
        metadata: {
            authorization_endpoint: provider.authorizationEndpoint,
            introspection_endpoint: provider.tokenIntrospectionEndpoint,
            token_endpoint: `${baseURL}/auth/oauth2/${provider.id}`,
            end_session_endpoint:
                provider.userLogoutEndpoint ?? `${(window.location.origin + window.location.pathname).replace(/\/$/, '') + '/login'}`,
        },
    });

    oidcManagers[provider.id] = { manager, idTokenExposed: config.idTokenExposed };
    return manager;
}

function findProvider(providerId: string): SocialIdentityProvider | undefined {
    return useBootstrapStore.getState().config?.identityProviders.find(p => p.id === providerId);
}

async function loadLicenseBeforeSignIn(): Promise<void> {
    let timer: ReturnType<typeof setTimeout> | undefined;
    const timeout = new Promise<void>(resolve => {
        timer = setTimeout(() => {
            console.warn(`Organization license did not load within ${LOGIN_LICENSE_TIMEOUT_MS} ms; continuing sign-in`);
            resolve();
        }, LOGIN_LICENSE_TIMEOUT_MS);
    });
    try {
        await Promise.race([
            loadOrganizationLicense().catch((error: unknown) => {
                console.error('Failed to load organization license', error);
            }),
            timeout,
        ]);
    } finally {
        clearTimeout(timer);
    }
}

interface AuthState {
    user: CurrentUser | null;
    loading: boolean;
    initialized: boolean;
    /** The session could not be checked at startup: the login page says so. */
    sessionCheckFailed: boolean;
    oauthRedirectUrl: string | null;
    avatarCacheBust: number;
    initialize: () => Promise<void>;
    login: (username: string, password: string) => Promise<void>;
    loginWithProvider: (providerId: string, redirectUrl: string) => Promise<void>;
    /** @param cloudLogoutUrl the page that ends the Gravitee Cloud session, when the APIM session is already gone */
    logout: (cloudLogoutUrl?: string) => Promise<void>;
    refreshCurrentUser: () => Promise<CurrentUser>;
    applySessionUser: (user: CurrentUser) => void;
}

export const useAuthStore = create<AuthState>()(
    devtools(
        (set, get) => ({
            user: null,
            loading: false,
            initialized: false,
            sessionCheckFailed: false,
            oauthRedirectUrl: null,
            avatarCacheBust: 0,

            initialize: async () => {
                if (get().initialized) return;
                set({ loading: true });

                try {
                    const providerIdSelected = localStorage.getItem(USER_PROVIDER_ID_SELECTED);
                    const isOAuthCallback = providerIdSelected && window.location.search.includes('code=');
                    const provider = isOAuthCallback ? findProvider(providerIdSelected) : undefined;

                    if (provider) {
                        const manager = getOrCreateUserManager(provider);
                        const oidcUser = await manager.signinRedirectCallback();
                        const user = normalizeCurrentUser(await managementApi.get<unknown>('/user'));
                        const redirectUrl = (oidcUser.state as string) ?? '/';
                        set({ user, loading: false, initialized: true, oauthRedirectUrl: redirectUrl });
                        return;
                    }

                    const user = normalizeCurrentUser(await managementApi.get<unknown>('/user'));
                    set({ user, loading: false, initialized: true });
                } catch (error) {
                    set({ user: null, loading: false, initialized: true, sessionCheckFailed: isPlatformUnavailable(error) });
                }
            },

            login: async (username: string, password: string) => {
                localStorage.removeItem(USER_PROVIDER_ID_SELECTED);
                // The sign-in now speaks for the session: its outcome replaces what the startup check said.
                set({ sessionCheckFailed: false });
                await managementApi.post<void>('/user/login', undefined, {
                    Authorization: `Basic ${btoa(`${username}:${password}`)}`,
                });
                const user = normalizeCurrentUser(await managementApi.get<unknown>('/user'));
                await loadLicenseBeforeSignIn();
                set({ user });
                const config = useBootstrapStore.getState().config!;
                void useEnvironmentStore.getState().initialize(config.organizationId);
            },

            loginWithProvider: async (providerId: string, redirectUrl: string) => {
                const provider = findProvider(providerId);
                if (!provider) throw new Error(`Identity provider ${providerId} not found`);

                localStorage.setItem(USER_PROVIDER_ID_SELECTED, providerId);
                const manager = getOrCreateUserManager(provider);
                await manager.signinRedirect({ state: redirectUrl });
            },

            logout: async (cloudLogoutUrl?: string) => {
                sessionEpoch += 1;
                // A session opened from Gravitee Cloud comes with the page that ends the Cloud session too
                const logoutResponse = await managementApi
                    .post<{ redirectUrl?: string } | undefined>('/user/logout')
                    .catch(() => undefined);

                const providerIdSelected = localStorage.getItem(USER_PROVIDER_ID_SELECTED);
                if (providerIdSelected) {
                    const manager = oidcManagers[providerIdSelected]?.manager;
                    if (manager) {
                        await manager.removeUser().catch(() => {});
                        await manager.clearStaleState().catch(() => {});
                    }
                }

                localStorage.removeItem(USER_PROVIDER_ID_SELECTED);
                localStorage.removeItem('XSRF-TOKEN');

                const forgetUser = () => {
                    set({ user: null, avatarCacheBust: 0 });
                    useEnvironmentStore.getState().reset();
                    licenseService.setLicense(null);
                };

                const redirectUrl = logoutResponse?.redirectUrl ?? cloudLogoutUrl;
                if (redirectUrl) {
                    // Forgetting the user now would render the login page until the browser leaves. Once it has left,
                    // the page may still be kept for Back, so it must not keep the signed-out user's console.
                    window.addEventListener('pagehide', forgetUser, { once: true });
                    leaveTo(redirectUrl);
                    return;
                }

                forgetUser();
            },

            refreshCurrentUser: async () => {
                const epoch = sessionEpoch;
                const user = normalizeCurrentUser(await managementApi.get<unknown>('/user'));
                if (epoch !== sessionEpoch) {
                    throw new Error('Signed out');
                }
                set({ user, avatarCacheBust: Date.now() });
                return user;
            },

            applySessionUser: user => {
                if (get().user === null) {
                    return;
                }
                set({ user, avatarCacheBust: Date.now() });
            },
        }),
        { name: 'auth' },
    ),
);
