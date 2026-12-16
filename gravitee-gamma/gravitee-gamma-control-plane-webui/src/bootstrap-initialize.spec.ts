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
import { licenseService } from '@gravitee/gamma-modules-sdk';

import { runApplicationBootstrap } from './bootstrap-initialize';
import { useAuthStore } from './features/auth/auth.store';
import { useEnvironmentStore } from './features/environment/environment.store';
import * as permissionSync from './features/permissions/permission-sync';
import { buildUser, TEST_ENVIRONMENTS, TEST_MANAGEMENT_BASE, TEST_MANAGEMENT_V2_ORGANIZATION_BASE } from './testing/factories';
import { trackHandler, respondWith, respondWithError, serveUnder } from './testing/helpers';

describe('runApplicationBootstrap', () => {
    let startSyncSpy: jest.SpyInstance;

    beforeEach(() => {
        startSyncSpy = jest.spyOn(permissionSync, 'startPermissionSync').mockReturnValue(jest.fn());
        licenseService.setLicense(null);
    });

    afterEach(() => {
        startSyncSpy.mockRestore();
    });

    it('should not request environments when the user is not authenticated', async () => {
        respondWithError('get', `${TEST_MANAGEMENT_BASE}/user`, 401);
        const envListTracker = trackHandler('get', `${TEST_MANAGEMENT_BASE}/environments`, TEST_ENVIRONMENTS);

        await runApplicationBootstrap();

        expect(useAuthStore.getState().user).toBeNull();
        expect(envListTracker.callCount).toBe(0);
        expect(useEnvironmentStore.getState().initialized).toBe(false);
        expect(licenseService.getLicense()).toBeNull();
    });

    it('should load environments and the organization license when a session is already present', async () => {
        const envListTracker = trackHandler('get', `${TEST_MANAGEMENT_BASE}/environments`, TEST_ENVIRONMENTS);
        respondWith('get', `${TEST_MANAGEMENT_V2_ORGANIZATION_BASE}/license`, { tier: 'enterprise', packs: [], features: [] });

        await runApplicationBootstrap();

        expect(useAuthStore.getState().user).toBeTruthy();
        expect(envListTracker.callCount).toBe(1);
        expect(useEnvironmentStore.getState().environments).toEqual(TEST_ENVIRONMENTS);
        expect(useEnvironmentStore.getState().initialized).toBe(true);
        expect(licenseService.getLicense()?.tier).toBe('enterprise');
    });

    describe('after an SSO callback', () => {
        let replaceStateSpy: jest.SpyInstance;

        beforeEach(() => {
            replaceStateSpy = jest.spyOn(window.history, 'replaceState').mockImplementation(() => undefined);
        });

        let stopServingUnder: (() => void) | undefined;

        afterEach(() => {
            replaceStateSpy.mockRestore();
            stopServingUnder?.();
            stopServingUnder = undefined;
        });

        function completeSsoCallback(redirect: string) {
            useAuthStore.setState({ user: buildUser(), loading: false, initialized: true, oauthRedirectUrl: redirect });
        }

        it('should go back to the page requested before the login', async () => {
            completeSsoCallback('/apis/42?tab=plans');

            await runApplicationBootstrap();

            expect(replaceStateSpy).toHaveBeenCalledWith({}, '', '/apis/42?tab=plans');
        });

        it('should keep the sub-path the console is served under', async () => {
            stopServingUnder = serveUnder('/gamma-console/');
            completeSsoCallback('/apis/42?tab=plans');

            await runApplicationBootstrap();

            expect(replaceStateSpy).toHaveBeenCalledWith({}, '', '/gamma-console/apis/42?tab=plans');
        });

        it('should go to the console home when the page requested is not one of the console', async () => {
            stopServingUnder = serveUnder('/gamma-console/');
            completeSsoCallback('https://elsewhere.example/apis');

            await runApplicationBootstrap();

            expect(replaceStateSpy).toHaveBeenCalledWith({}, '', '/gamma-console/');
        });

        it('should stay in the console when the page requested starts with two slashes', async () => {
            completeSsoCallback('/.//elsewhere.example');

            await runApplicationBootstrap();

            expect(replaceStateSpy).toHaveBeenCalledWith({}, '', '/elsewhere.example');
        });
    });
});
