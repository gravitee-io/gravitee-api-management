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
import { http, HttpResponse, type JsonBodyType } from 'msw';

import { permissionService } from '@gravitee/gamma-modules-sdk';

import { buildBootstrapConfig, buildUser, TEST_ENVIRONMENTS, TEST_MANAGEMENT_BASE } from './factories';
import { server } from './server';
import { useAuthStore } from '../features/auth/auth.store';
import type { CurrentUser } from '../features/auth/auth.types';
import { useEnvironmentStore } from '../features/environment/environment.store';
import { useModulesStore } from '../features/modules/modules.store';
import { useHumanApprovalsStore } from '../pages/tasks/humanApprovals';
import { useBootstrapStore } from '../shared/config/bootstrap.store';
import type { BootstrapConfig } from '../shared/config/bootstrap.store';

export interface TrackedRequest {
    url: string;
    method: string;
    headers: Headers;
    body: unknown;
}

export interface RequestTracker {
    readonly calls: TrackedRequest[];
    readonly callCount: number;
    readonly lastCall: TrackedRequest | null;
}

/**
 * Registers an MSW handler that records every request it intercepts.
 * Returns a tracker object to inspect call count, URLs, headers, and bodies.
 */
export function trackHandler(
    method: 'get' | 'post' | 'put' | 'delete',
    url: string,
    responseBody: JsonBodyType = undefined,
    status = 200,
): RequestTracker {
    const requests: TrackedRequest[] = [];

    server.use(
        http[method](url, async ({ request }) => {
            const cloned = request.clone();
            requests.push({
                url: request.url,
                method: request.method,
                headers: new Headers(request.headers),
                body: request.method !== 'GET' ? await cloned.json().catch(() => null) : null,
            });
            return status === 204 ? new HttpResponse(null, { status }) : HttpResponse.json(responseBody, { status });
        }),
    );

    return {
        get calls() {
            return requests;
        },
        get callCount() {
            return requests.length;
        },
        get lastCall() {
            return requests[requests.length - 1] ?? null;
        },
    };
}

export function respondWith(method: 'get' | 'post' | 'put' | 'delete', url: string, body: JsonBodyType, status = 200) {
    server.use(http[method](url, () => (status === 204 ? new HttpResponse(null, { status }) : HttpResponse.json(body, { status }))));
}

export function respondWithError(method: 'get' | 'post' | 'put' | 'delete', url: string, status: number) {
    server.use(http[method](url, () => HttpResponse.json({ message: `Error ${status}` }, { status })));
}

export function resetAllStores() {
    useBootstrapStore.setState({ config: null, loading: false, error: null, loginMethodsFetchedAt: null });
    useAuthStore.setState({
        user: null,
        loading: false,
        initialized: false,
        sessionCheckFailed: false,
        oauthRedirectUrl: null,
        avatarCacheBust: 0,
    });
    useEnvironmentStore.getState().reset();
    useModulesStore.setState({ modules: [], moduleLoadStatuses: {}, listStatus: 'loaded', listRequest: 0 });
    useHumanApprovalsStore.getState().reset();
    permissionService.reset();
    localStorage.clear();
}

/** Serves the console under `baseHref`, as nginx does by rewriting `<base href>`. Returns the cleanup. */
export function serveUnder(baseHref: string): () => void {
    const base = document.createElement('base');
    base.href = baseHref;
    document.head.prepend(base);
    return () => base.remove();
}

export function seedBootstrap(overrides: Partial<BootstrapConfig> = {}) {
    useBootstrapStore.setState({
        config: buildBootstrapConfig(overrides),
        loading: false,
        error: null,
        loginMethodsFetchedAt: null,
    });
}

/**
 * Overrides the default environment permissions MSW handler for a single test.
 * Reset automatically by `server.resetHandlers()` in afterEach.
 */
export function fakePermissions(permissions: Record<string, string[]>, envId = 'env-1-id') {
    server.use(http.get(`${TEST_MANAGEMENT_BASE}/environments/${envId}/permissions`, () => HttpResponse.json(permissions)));
}

export function seedUser(overrides: Partial<CurrentUser> = {}) {
    useAuthStore.setState({
        user: buildUser(overrides),
        loading: false,
        initialized: true,
        oauthRedirectUrl: null,
    });
}

/** Pre-populates the modules store as if the platform listed these modules, each shipping a UI. */
export function seedModules(...ids: string[]) {
    useModulesStore.setState({
        modules: ids.map(id => ({ id, name: id, version: '1.0.0', remoteName: id, exposedModule: 'Module' })),
        listStatus: 'loaded',
    });
}

/** A user who may decide human approvals in an environment where the aim module is installed. */
export function seedHumanApprovalDecider() {
    seedModules('aim');
    permissionService.load('environment', ['environment-hitl_decisions-r', 'environment-hitl_decisions-u']);
}

/** Pre-populates the environment store as if `initialize` succeeded with {@link TEST_ENVIRONMENTS}. */
export function seedEnvironments() {
    const first = TEST_ENVIRONMENTS[0]!;
    useEnvironmentStore.setState({
        organizationId: 'test-org',
        environments: TEST_ENVIRONMENTS,
        currentEnvironment: first,
        environmentId: first.id,
        loading: false,
        error: null,
        initialized: true,
    });
}
