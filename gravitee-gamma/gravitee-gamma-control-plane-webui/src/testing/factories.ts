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
import type { CurrentUser } from '../features/auth/auth.types';
import type { Environment } from '../features/environment/environment.types';
import type { BootstrapConfig } from '../shared/config/bootstrap.store';

export const TEST_CONFIG: BootstrapConfig = {
    managementBaseURL: 'http://api.test/management',
    organizationId: 'test-org',
    gammaBaseURL: 'http://api.test/gamma',
    consoleUrl: 'http://console.test',
    productLinksEnabled: true,
    identityProviders: [],
    localLoginEnabled: true,
    registrationEnabled: false,
    automaticValidationEnabled: false,
    idTokenExposed: true,
};

export const TEST_MANAGEMENT_BASE = `${TEST_CONFIG.managementBaseURL}/organizations/${TEST_CONFIG.organizationId}`;

export const TEST_GAMMA_BASE = `${TEST_CONFIG.gammaBaseURL}/organizations/${TEST_CONFIG.organizationId}`;

/** Base URL for the APIM v2 environment-scoped surface — paths are `/{envId}/...`. */
export const TEST_MANAGEMENT_V2_ENVIRONMENT_BASE = `${TEST_CONFIG.managementBaseURL}/v2/environments`;

/** Base URL for the APIM v2 organization-scoped surface — paths are `/license`, etc. */
export const TEST_MANAGEMENT_V2_ORGANIZATION_BASE = `${TEST_CONFIG.managementBaseURL}/v2/organizations/${TEST_CONFIG.organizationId}`;

export function buildUser(overrides: Partial<CurrentUser> = {}): CurrentUser {
    return {
        id: 'user-1',
        displayName: 'Test User',
        email: 'test@gravitee.io',
        firstname: 'Test',
        lastname: 'User',
        source: 'gravitee',
        primaryOwner: false,
        customFields: {},
        groupsByEnvironment: {},
        ...overrides,
    };
}

export function buildBootstrapConfig(overrides: Partial<BootstrapConfig> = {}): BootstrapConfig {
    return { ...TEST_CONFIG, ...overrides };
}

export function buildEnvironment(overrides: Partial<Environment> = {}): Environment {
    return {
        id: 'env-1-id',
        hrids: ['env-1'],
        name: 'Environment 1',
        description: 'First environment',
        organizationId: TEST_CONFIG.organizationId,
        ...overrides,
    };
}

/** Two environments for MSW and integration-style tests. */
export const TEST_ENVIRONMENTS: Environment[] = [
    buildEnvironment(),
    buildEnvironment({ id: 'env-2-id', hrids: ['env-2'], name: 'Environment 2' }),
];

/** What the bundler throws when a file of a module cannot be fetched, as during a rolling restart. */
export function buildChunkLoadError(chunkId = 8201): Error {
    return Object.assign(new Error(`Loading chunk ${chunkId} failed.`), { name: 'ChunkLoadError' });
}

/** What a module's own code can throw while it starts, here React 18's runtime against the console's React 19. */
export function buildModuleCodeError(): TypeError {
    return new TypeError("Cannot read properties of undefined (reading 'ReactCurrentOwner')");
}

/**
 * What Module Federation throws when a module's entry file loads but throws while it runs: the script error, wrapped
 * in the RUNTIME-008 it also gives to an entry file it could not load.
 */
export function buildEntryExecutionError(): Error {
    const url = 'http://api.test/gamma/organizations/test-org/modules/aim/assets/remoteEntry.js';
    return new Error(
        [
            '[ Federation Runtime ]: Failed to load script resources. #RUNTIME-008',
            `args: {"remoteName":"aim","resourceUrl":"${url}"}`,
            'View the docs to see how to solve: https://module-federation.io/guide/troubleshooting/runtime#runtime-008',
            'Original Error Message:',
            ` ScriptExecutionError: Script "${url}" loaded but threw a runtime error during execution: Uncaught TypeError: render is not a function (${url}:1:42)`,
        ].join('\n'),
    );
}
