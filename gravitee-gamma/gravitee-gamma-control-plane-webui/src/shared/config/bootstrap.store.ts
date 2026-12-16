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
import { create } from 'zustand';
import { devtools } from 'zustand/middleware';

import type { SocialIdentityProvider } from '../../features/auth/auth.types';

export interface BootstrapConfig {
    managementBaseURL: string;
    gammaBaseURL: string;
    organizationId: string;
    identityProviders: SocialIdentityProvider[];
    /** Whether the Management API returns the identity provider's ID token after an SSO login. */
    idTokenExposed: boolean;
}

interface BootstrapState {
    config: BootstrapConfig | null;
    loading: boolean;
    error: Error | null;
    initialize: () => Promise<void>;
}

function sanitizeBaseURL(url: string): string {
    return url.endsWith('/') ? url.slice(0, -1) : url;
}

export const useBootstrapStore = create<BootstrapState>()(
    devtools(
        (set, get) => ({
            config: null,
            loading: false,
            error: null,

            initialize: async () => {
                if (get().config || get().loading) return;
                set({ loading: true, error: null });

                try {
                    // Relative to <base href>, so the console also starts when served under a sub-path.
                    const constantsRes = await fetch(new URL('constants.json', document.baseURI));
                    if (!constantsRes.ok) throw new Error(`Failed to fetch constants.json: ${constantsRes.status}`);
                    const constants = await constantsRes.json();
                    const gammaBaseURL = sanitizeBaseURL(constants.gammaBaseURL);

                    const bootstrapRes = await fetch(`${gammaBaseURL}/ui/bootstrap`);
                    if (!bootstrapRes.ok) throw new Error(`Failed to fetch bootstrap config: ${bootstrapRes.status}`);
                    const bootstrap = await bootstrapRes.json();

                    const managementBaseURL = sanitizeBaseURL(bootstrap.managementBaseURL);
                    const organizationId = bootstrap.organizationId as string;

                    let identityProviders: SocialIdentityProvider[] = [];
                    try {
                        const idpRes = await fetch(`${managementBaseURL}/organizations/${organizationId}/social-identities`);
                        if (idpRes.ok) {
                            identityProviders = await idpRes.json();
                        }
                    } catch {
                        // Non-fatal: login page will still work with username/password
                    }

                    // Unread settings count as "not exposed": an SSO login must still complete, so the
                    // sign-in then accepts a response without an ID token.
                    let idTokenExposed = false;
                    try {
                        const consoleRes = await fetch(`${managementBaseURL}/organizations/${organizationId}/console`);
                        if (consoleRes.ok) {
                            const consoleSettings = await consoleRes.json();
                            idTokenExposed = consoleSettings?.authentication?.exposeIdToken?.enabled !== false;
                        }
                    } catch {
                        // Non-fatal: keep the default above
                    }

                    set({
                        config: {
                            managementBaseURL,
                            gammaBaseURL: sanitizeBaseURL(bootstrap.gammaBaseURL),
                            organizationId,
                            identityProviders,
                            idTokenExposed,
                        },
                        loading: false,
                    });
                } catch (error) {
                    set({ error: error instanceof Error ? error : new Error(String(error)), loading: false });
                    throw error;
                }
            },
        }),
        { name: 'bootstrap' },
    ),
);
