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
import { useBootstrapStore } from './bootstrap.store';
import type { SocialIdentityProvider } from '../../features/auth';
import { TEST_CONFIG, TEST_MANAGEMENT_BASE } from '../../testing/factories';
import { trackHandler, respondWithError, respondWith, resetAllStores, serveUnder } from '../../testing/helpers';

describe('bootstrapStore', () => {
    beforeEach(() => {
        // Reset all stores, including bootstrap store, for bootstrap store tests
        resetAllStores();
    });
    it('should fetch and store config', async () => {
        await useBootstrapStore.getState().initialize();

        const { config, loading, error } = useBootstrapStore.getState();
        expect(config).toEqual(TEST_CONFIG);
        expect(loading).toBe(false);
        expect(error).toBeNull();
    });

    it('should not refetch if already initialized', async () => {
        const tracker = trackHandler('get', '/constants.json', { gammaBaseURL: TEST_CONFIG.gammaBaseURL });

        await useBootstrapStore.getState().initialize();
        await useBootstrapStore.getState().initialize();

        expect(tracker.callCount).toBe(1);
    });

    it('should fetch constants.json under the base href when served from a sub-path', async () => {
        const stopServingUnder = serveUnder('/gamma-console/');
        try {
            const tracker = trackHandler('get', `${window.location.origin}/gamma-console/constants.json`, {
                gammaBaseURL: TEST_CONFIG.gammaBaseURL,
            });

            await useBootstrapStore.getState().initialize();

            expect(tracker.callCount).toBe(1);
        } finally {
            stopServingUnder();
        }
    });

    it('should set error on bootstrap failure', async () => {
        respondWithError('get', '/constants.json', 500);

        await expect(useBootstrapStore.getState().initialize()).rejects.toThrow();
        expect(useBootstrapStore.getState().error).toBeTruthy();
        expect(useBootstrapStore.getState().config).toBeNull();
    });

    it('should fetch and store identity providers', async () => {
        const providers: SocialIdentityProvider[] = [
            {
                id: 'google-idp',
                name: 'Google',
                clientId: 'google-client-id',
                type: 'GOOGLE',
                authorizationEndpoint: 'https://accounts.google.com/o/oauth2/v2/auth',
                scopes: ['openid', 'profile', 'email'],
                color: '#4285F4',
            },
        ];
        respondWith('get', `${TEST_MANAGEMENT_BASE}/social-identities`, providers);

        await useBootstrapStore.getState().initialize();

        expect(useBootstrapStore.getState().config?.identityProviders).toEqual(providers);
    });

    it('should default to empty array when social-identities fetch fails', async () => {
        respondWithError('get', `${TEST_MANAGEMENT_BASE}/social-identities`, 500);

        await useBootstrapStore.getState().initialize();

        expect(useBootstrapStore.getState().config?.identityProviders).toEqual([]);
    });

    it('should treat a missing exposeIdToken setting as exposed', async () => {
        respondWith('get', `${TEST_MANAGEMENT_BASE}/console`, { authentication: { localLogin: { enabled: true } } });

        await useBootstrapStore.getState().initialize();

        expect(useBootstrapStore.getState().config?.idTokenExposed).toBe(true);
    });

    it('should store idTokenExposed from console settings', async () => {
        respondWith('get', `${TEST_MANAGEMENT_BASE}/console`, { authentication: { exposeIdToken: { enabled: false } } });

        await useBootstrapStore.getState().initialize();

        expect(useBootstrapStore.getState().config?.idTokenExposed).toBe(false);
    });

    it('should treat the ID token as not exposed when the console settings cannot be read', async () => {
        respondWithError('get', `${TEST_MANAGEMENT_BASE}/console`, 500);

        await useBootstrapStore.getState().initialize();

        expect(useBootstrapStore.getState().config?.idTokenExposed).toBe(false);
    });
});
