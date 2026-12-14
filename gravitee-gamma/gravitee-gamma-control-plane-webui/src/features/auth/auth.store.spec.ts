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
import type { License } from '@gravitee/gamma-modules-sdk/types';
import { waitFor } from '@testing-library/react';
import { http, HttpResponse } from 'msw';
import { OidcClient, type SigninRequest, UserManager } from 'oidc-client-ts';

import { licenseService } from '@gravitee/gamma-modules-sdk';

import { useAuthStore } from './auth.store';
import type { SocialIdentityProvider } from './auth.types';
import { TEST_ENVIRONMENTS, TEST_MANAGEMENT_BASE, TEST_MANAGEMENT_V2_ORGANIZATION_BASE, buildUser } from '../../testing/factories';
import { respondWith, respondWithError, seedBootstrap, trackHandler } from '../../testing/helpers';
import { server } from '../../testing/server';
import { useEnvironmentStore } from '../environment/environment.store';

const LICENSE: License = { tier: 'enterprise', packs: [], features: [], scope: 'ORGANIZATION', isExpired: false };

describe('authStore', () => {
    beforeEach(() => {
        licenseService.setLicense(null);
    });

    it('should initialize with existing session', async () => {
        await useAuthStore.getState().initialize();

        expect(useAuthStore.getState().user?.displayName).toBe('Test User');
        expect(useAuthStore.getState().initialized).toBe(true);
    });

    it('should initialize as null when not authenticated', async () => {
        respondWithError('get', `${TEST_MANAGEMENT_BASE}/user`, 401);

        await useAuthStore.getState().initialize();

        expect(useAuthStore.getState().user).toBeNull();
        expect(useAuthStore.getState().initialized).toBe(true);
        expect(useAuthStore.getState().sessionCheckFailed).toBe(false);
    });

    it('should not say the session could not be checked when the platform refuses the request, as waiting would not change it', async () => {
        respondWithError('get', `${TEST_MANAGEMENT_BASE}/user`, 400);

        await useAuthStore.getState().initialize();

        expect(useAuthStore.getState().user).toBeNull();
        expect(useAuthStore.getState().sessionCheckFailed).toBe(false);
    });

    describe('when the session cannot be checked', () => {
        let error: jest.SpyInstance;

        beforeEach(() => {
            error = jest.spyOn(console, 'error').mockImplementation(() => undefined);
        });

        afterEach(() => {
            jest.restoreAllMocks();
        });

        it.each([
            ['the platform answers with an error', () => HttpResponse.json({ message: 'Error 503' }, { status: 503 })],
            ['the platform does not answer', () => HttpResponse.error()],
        ])('should say so instead of passing for a sign-out when %s', async (_case, respond) => {
            server.use(http.get(`${TEST_MANAGEMENT_BASE}/user`, respond));

            await useAuthStore.getState().initialize();

            expect(useAuthStore.getState().user).toBeNull();
            expect(useAuthStore.getState().initialized).toBe(true);
            expect(useAuthStore.getState().sessionCheckFailed).toBe(true);
            expect(error).not.toHaveBeenCalled();
        });

        it('should forget it as soon as a sign-in starts, whatever its outcome', async () => {
            useAuthStore.setState({ sessionCheckFailed: true });
            respondWithError('post', `${TEST_MANAGEMENT_BASE}/user/login`, 503);

            await expect(useAuthStore.getState().login('bob', 'password')).rejects.toBeTruthy();

            expect(useAuthStore.getState().sessionCheckFailed).toBe(false);
            expect(useAuthStore.getState().user).toBeNull();
        });
    });

    it('should not reinitialize if already done', async () => {
        const tracker = trackHandler('get', `${TEST_MANAGEMENT_BASE}/user`, buildUser());

        await useAuthStore.getState().initialize();
        await useAuthStore.getState().initialize();

        expect(tracker.callCount).toBe(1);
    });

    it('should call login then get user', async () => {
        const loginTracker = trackHandler('post', `${TEST_MANAGEMENT_BASE}/user/login`, null, 200);
        const userTracker = trackHandler('get', `${TEST_MANAGEMENT_BASE}/user`, buildUser({ displayName: 'Bob' }));

        await useAuthStore.getState().login('bob', 'password');

        expect(loginTracker.callCount).toBe(1);
        expect(userTracker.callCount).toBe(1);
        expect(useAuthStore.getState().user?.displayName).toBe('Bob');
        await waitFor(() => {
            expect(useEnvironmentStore.getState().initialized).toBe(true);
        });
    });

    it('should load environments after login', async () => {
        useEnvironmentStore.getState().reset();
        const envTracker = trackHandler('get', `${TEST_MANAGEMENT_BASE}/environments`, TEST_ENVIRONMENTS);
        trackHandler('post', `${TEST_MANAGEMENT_BASE}/user/login`, null, 200);
        trackHandler('get', `${TEST_MANAGEMENT_BASE}/user`, buildUser({ displayName: 'Bob' }));

        await useAuthStore.getState().login('bob', 'password');

        await waitFor(() => {
            expect(envTracker.callCount).toBe(1);
        });
        expect(useEnvironmentStore.getState().environments).toEqual(TEST_ENVIRONMENTS);
    });

    it('should load the organization license before login resolves', async () => {
        trackHandler('post', `${TEST_MANAGEMENT_BASE}/user/login`, null, 200);
        trackHandler('get', `${TEST_MANAGEMENT_BASE}/user`, buildUser());
        respondWith('get', `${TEST_MANAGEMENT_V2_ORGANIZATION_BASE}/license`, LICENSE);

        await useAuthStore.getState().login('bob', 'password');

        expect(licenseService.getLicense()).toEqual(LICENSE);
    });

    it('should load the organization license before setting the user on login', async () => {
        trackHandler('post', `${TEST_MANAGEMENT_BASE}/user/login`, null, 200);
        trackHandler('get', `${TEST_MANAGEMENT_BASE}/user`, buildUser({ displayName: 'Bob' }));
        let licenseRequested = false;
        let releaseLicense: (() => void) | undefined;
        const gate = new Promise<void>(resolve => {
            releaseLicense = resolve;
        });
        server.use(
            http.get(`${TEST_MANAGEMENT_V2_ORGANIZATION_BASE}/license`, async () => {
                licenseRequested = true;
                await gate;
                return HttpResponse.json(LICENSE);
            }),
        );
        let licenseWhenUserSet: License | null | undefined;
        const unsubscribe = useAuthStore.subscribe(state => {
            if (state.user && licenseWhenUserSet === undefined) {
                licenseWhenUserSet = licenseService.getLicense();
            }
        });

        const login = useAuthStore.getState().login('bob', 'password');
        await waitFor(() => expect(licenseRequested).toBe(true));
        expect(useAuthStore.getState().user).toBeNull();
        releaseLicense?.();
        await login;
        unsubscribe();

        expect(licenseWhenUserSet).toEqual(LICENSE);
        expect(useAuthStore.getState().user?.displayName).toBe('Bob');
    });

    it('should finish login when the license does not respond within 2 seconds', async () => {
        jest.useFakeTimers();
        jest.spyOn(console, 'warn').mockImplementation(() => {});
        trackHandler('post', `${TEST_MANAGEMENT_BASE}/user/login`, null, 200);
        trackHandler('get', `${TEST_MANAGEMENT_BASE}/user`, buildUser({ displayName: 'Bob' }));
        let licenseRequested = false;
        let releaseLicense: (() => void) | undefined;
        const gate = new Promise<void>(resolve => {
            releaseLicense = resolve;
        });
        server.use(
            http.get(`${TEST_MANAGEMENT_V2_ORGANIZATION_BASE}/license`, async () => {
                licenseRequested = true;
                await gate;
                return HttpResponse.json(LICENSE);
            }),
        );

        let settled = false;
        const login = useAuthStore
            .getState()
            .login('bob', 'password')
            .then(() => {
                settled = true;
            });
        try {
            await waitFor(() => expect(licenseRequested).toBe(true));
            await jest.advanceTimersByTimeAsync(2000);

            expect(settled).toBe(true);
            expect(useAuthStore.getState().user?.displayName).toBe('Bob');
            expect(licenseService.getLicense()).toBeNull();
        } finally {
            releaseLicense?.();
            await login;
            jest.useRealTimers();
        }
    });

    it('should still sign the user in when the license request fails', async () => {
        jest.spyOn(console, 'error').mockImplementation(() => {});
        trackHandler('post', `${TEST_MANAGEMENT_BASE}/user/login`, null, 200);
        trackHandler('get', `${TEST_MANAGEMENT_BASE}/user`, buildUser({ displayName: 'Bob' }));
        respondWithError('get', `${TEST_MANAGEMENT_V2_ORGANIZATION_BASE}/license`, 500);

        await useAuthStore.getState().login('bob', 'password');

        expect(useAuthStore.getState().user?.displayName).toBe('Bob');
        expect(licenseService.getLicense()).toBeNull();
    });

    it('should clear the license on logout', async () => {
        licenseService.setLicense(LICENSE);
        useAuthStore.setState({ user: buildUser() });

        await useAuthStore.getState().logout();

        expect(licenseService.getLicense()).toBeNull();
    });

    it('should refresh the current user and bump the avatar cache', async () => {
        useAuthStore.setState({ user: buildUser(), avatarCacheBust: 1 });
        trackHandler('get', `${TEST_MANAGEMENT_BASE}/user`, buildUser({ displayName: 'Ada Lovelace', firstname: 'Ada' }));

        const user = await useAuthStore.getState().refreshCurrentUser();

        expect(user.displayName).toBe('Ada Lovelace');
        expect(useAuthStore.getState().user?.displayName).toBe('Ada Lovelace');
        expect(useAuthStore.getState().avatarCacheBust).toBeGreaterThan(1);
    });

    it('should not restore the user if refresh finishes after logout', async () => {
        useAuthStore.setState({ user: buildUser(), initialized: true });
        let releaseGet: (() => void) | undefined;
        const gate = new Promise<void>(resolve => {
            releaseGet = resolve;
        });
        server.use(
            http.get(`${TEST_MANAGEMENT_BASE}/user`, async () => {
                await gate;
                return HttpResponse.json(buildUser({ displayName: 'Stale' }));
            }),
        );

        const refresh = useAuthStore.getState().refreshCurrentUser();
        await useAuthStore.getState().logout();
        releaseGet?.();

        await expect(refresh).rejects.toThrow(/signed out/i);
        expect(useAuthStore.getState().user).toBeNull();
    });

    it('should clear user and reset environment state on logout', async () => {
        useAuthStore.setState({ user: buildUser() });
        useEnvironmentStore.setState({
            organizationId: 'test-org',
            environmentId: 'e1',
            environments: TEST_ENVIRONMENTS,
            currentEnvironment: TEST_ENVIRONMENTS[0]!,
            loading: false,
            error: null,
            initialized: true,
        });

        await useAuthStore.getState().logout();

        expect(useAuthStore.getState().user).toBeNull();
        expect(useEnvironmentStore.getState().environments).toEqual([]);
        expect(useEnvironmentStore.getState().initialized).toBe(false);
    });

<<<<<<< HEAD
=======
    it('should send a session opened from Gravitee Cloud to its logout page, to end the Cloud session too', async () => {
        useAuthStore.setState({ user: buildUser() });
        server.use(
            http.post(`${TEST_MANAGEMENT_BASE}/user/logout`, () => HttpResponse.json({ redirectUrl: 'https://ai-hub.gravitee.io/logout' })),
        );

        await useAuthStore.getState().logout();

        expect(leaveTo).toHaveBeenCalledWith('https://ai-hub.gravitee.io/logout');
    });

    it('should keep the console on screen while leaving for the Gravitee Cloud logout page, so the login page never flashes', async () => {
        useAuthStore.setState({ user: buildUser() });
        server.use(
            http.post(`${TEST_MANAGEMENT_BASE}/user/logout`, () => HttpResponse.json({ redirectUrl: 'https://ai-hub.gravitee.io/logout' })),
        );

        await useAuthStore.getState().logout();

        expect(useAuthStore.getState().user).not.toBeNull();
    });

    it('should forget the signed-out user once the browser has left for the Gravitee Cloud logout page, so Back cannot show their console', async () => {
        licenseService.setLicense(LICENSE);
        useAuthStore.setState({ user: buildUser() });
        useEnvironmentStore.setState({ environments: TEST_ENVIRONMENTS, initialized: true });
        server.use(
            http.post(`${TEST_MANAGEMENT_BASE}/user/logout`, () => HttpResponse.json({ redirectUrl: 'https://ai-hub.gravitee.io/logout' })),
        );

        await useAuthStore.getState().logout();
        window.dispatchEvent(new Event('pagehide'));

        expect(useAuthStore.getState().user).toBeNull();
        expect(useEnvironmentStore.getState().environments).toEqual([]);
        expect(licenseService.getLicense()).toBeNull();
    });

    it('should stay in the console on logout when the session does not come from Gravitee Cloud', async () => {
        useAuthStore.setState({ user: buildUser() });

        await useAuthStore.getState().logout();

        expect(leaveTo).not.toHaveBeenCalled();
    });

>>>>>>> f476a62 (fix(gamma): keep the console on screen while leaving for the Cloud logout (AIHUB-80))
    describe('when signing in with an identity provider', () => {
        // Each test uses its own provider: the store keeps one UserManager per provider for the whole module.
        let providerCount = 0;
        let provider: SocialIdentityProvider;

        const idToken = (claims: Record<string, unknown>): string =>
            ['{"alg":"none"}', JSON.stringify(claims)].map(part => btoa(part).replace(/=+$/, '')).join('.') + '.signature';

        const pendingSigninStateId = async (): Promise<string> =>
            waitFor(() => {
                const key = Object.keys(localStorage).find(k => k.startsWith('oidc.') && !k.startsWith('oidc.user:'));
                if (!key) {
                    throw new Error('No signin state was stored');
                }
                return key.substring('oidc.'.length);
            });

        const startSignIn = async (idTokenExposed: boolean): Promise<string> => {
            seedBootstrap({ identityProviders: [provider], idTokenExposed });
            // The redirect to the identity provider never completes in a test; only the stored state matters.
            void useAuthStore.getState().loginWithProvider(provider.id, '/apis');
            return pendingSigninStateId();
        };

        /** Lands on the redirect URI with an authorization code, as the identity provider does after a sign-in. */
        const signIn = async (tokenResponse: Record<string, unknown>, idTokenExposed: boolean) => {
            const stateId = await startSignIn(idTokenExposed);
            const tokenEndpoint = trackHandler('post', `${TEST_MANAGEMENT_BASE}/auth/oauth2/${provider.id}`, tokenResponse);
            window.history.replaceState({}, '', `/?code=authorization-code&state=${stateId}`);

            await useAuthStore.getState().initialize();

            return tokenEndpoint;
        };

        beforeEach(() => {
            // jsdom reports the redirect to the identity provider as an unimplemented navigation.
            jest.spyOn(console, 'error').mockImplementation(() => undefined);
            providerCount += 1;
            provider = {
                id: `oidc-idp-${providerCount}`,
                name: 'OIDC',
                type: 'OIDC',
                clientId: 'gamma-client',
                authorizationEndpoint: 'https://idp.test/oauth/authorize',
                scopes: ['openid', 'profile'],
            };
        });

        afterEach(() => {
            jest.restoreAllMocks();
            window.history.replaceState({}, '', '/');
        });

        describe('and the ID token is not exposed', () => {
            it('should sign the user in with the empty id_token the Management API returns', async () => {
                const tokenEndpoint = await signIn({ token: 'session', type: 'BEARER', access_token: '', id_token: '' }, false);

                expect(tokenEndpoint.callCount).toBe(1);
                expect(useAuthStore.getState().user?.displayName).toBe('Test User');
                expect(useAuthStore.getState().oauthRedirectUrl).toBe('/apis');
            });

            it('should still reject an ID token without a subject', async () => {
                const tokenEndpoint = await signIn({ token: 'session', type: 'BEARER', id_token: idToken({ name: 'Test User' }) }, false);

                expect(tokenEndpoint.callCount).toBe(1);
                expect(useAuthStore.getState().user).toBeNull();
                expect(useAuthStore.getState().oauthRedirectUrl).toBeNull();
            });

            it('should sign the user in with a valid ID token', async () => {
                const tokenEndpoint = await signIn({ token: 'session', type: 'BEARER', id_token: idToken({ sub: 'user-1' }) }, false);

                expect(tokenEndpoint.callCount).toBe(1);
                expect(useAuthStore.getState().user?.displayName).toBe('Test User');
            });

            it('should still request the openid scope from the identity provider', async () => {
                const createSigninRequest = jest.spyOn(OidcClient.prototype, 'createSigninRequest');

                await startSignIn(false);

                const request = (await createSigninRequest.mock.results[0]!.value) as SigninRequest;
                expect(new URL(request.url).searchParams.get('scope')).toBe('openid profile');
            });
        });

        it('should follow a change of the setting since the first sign-in attempt', async () => {
            await startSignIn(true);
            Object.keys(localStorage)
                .filter(key => key.startsWith('oidc.'))
                .forEach(key => localStorage.removeItem(key));

            await signIn({ token: 'session', type: 'BEARER', access_token: '', id_token: '' }, false);

            expect(useAuthStore.getState().user?.displayName).toBe('Test User');
        });

        it('should clear the stored user and stale state of the selected provider on logout', async () => {
            await signIn({ token: 'session', type: 'BEARER', access_token: '', id_token: '' }, false);
            localStorage.setItem('user-provider-id-selected', provider.id);
            const removeUser = jest.spyOn(UserManager.prototype, 'removeUser');
            const clearStaleState = jest.spyOn(UserManager.prototype, 'clearStaleState');

            await useAuthStore.getState().logout();

            expect(removeUser).toHaveBeenCalledTimes(1);
            expect(clearStaleState).toHaveBeenCalledTimes(1);
        });

        it('should require a valid ID token when the ID token is exposed', async () => {
            const tokenEndpoint = await signIn({ token: 'session', type: 'BEARER', access_token: '', id_token: '' }, true);

            expect(tokenEndpoint.callCount).toBe(1);
            expect(useAuthStore.getState().user).toBeNull();
        });
    });
});
