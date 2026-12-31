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
import { readFileSync } from 'node:fs';
import { resolve } from 'node:path';

import {
    defineObservabilityFeatures,
    resolveLogEntityLink,
    type LogEntity,
    type LogEntityRef,
    type ObservabilityFeaturesConfig,
} from '@gravitee/gamma-lib-observability';

import {
    LOGS_COLUMNS_STORAGE_KEY,
    PERMISSIVE_CAPABILITIES,
    SETTINGS_READ_MODE_HINT,
    TRACES_COLUMNS_STORAGE_KEY,
    observabilityFor,
} from '../observability';

jest.mock('@gravitee/gamma-lib-observability', () => {
    const actual = jest.requireActual('@gravitee/gamma-lib-observability');
    return { ...actual, defineObservabilityFeatures: jest.fn(actual.defineObservabilityFeatures) };
});

const ENVIRONMENT_ROOT = '/environments/DEFAULT';
const LOG_ROW: LogEntityRef = { apiType: 'HTTP_PROXY', apiId: 'api-1', planId: 'plan-1', applicationId: 'app-1' };

function declaredConfig(): ObservabilityFeaturesConfig {
    const [config] = jest.mocked(defineObservabilityFeatures).mock.calls[0] as [ObservabilityFeaturesConfig];
    return config;
}

function configDeclaredFor(environmentHrid: string): ObservabilityFeaturesConfig {
    const calls = jest.mocked(defineObservabilityFeatures).mock.calls.length;
    observabilityFor(environmentHrid);
    const [config] = jest.mocked(defineObservabilityFeatures).mock.calls[calls] as [ObservabilityFeaturesConfig];
    return config;
}

function linkOf(entity: LogEntity): string | undefined {
    return resolveLogEntityLink(ENVIRONMENT_ROOT, entity, LOG_ROW, declaredConfig().features.logs?.entityLinks);
}

function pluginId(): string | undefined {
    const properties = readFileSync(resolve(__dirname, '../../../resources/plugin.properties'), 'utf8');
    return /^id=(.+)$/m.exec(properties)?.[1]?.trim();
}

describe('observability log entity links', () => {
    it('links an API name to its page in this module', () => {
        expect(linkOf('api')).toBe('/environments/DEFAULT/apim/apis/api-1');
    });

    it('links a plan name to the plans tab of its API', () => {
        expect(linkOf('plan')).toBe('/environments/DEFAULT/apim/apis/api-1/plans');
    });

    it('links an application name to its page in the Platform module', () => {
        expect(linkOf('application')).toBe('/environments/DEFAULT/platform/applications/app-1');
    });
});

describe('observability module scope', () => {
    it('scopes custom dashboards and trace filters to the id this plugin is installed under', () => {
        expect(pluginId()).toBe('apim');
        expect(declaredConfig().module).toBe(pluginId());
    });
});

describe('observability settings', () => {
    it("lists the additional metrics catalog read-only, with this module's hint", () => {
        expect(declaredConfig().features.settings).toEqual({ enabled: true, readModeHint: SETTINGS_READ_MODE_HINT });
    });

    it('sends the reader to the Platform page that edits the catalog, by the labels the shell and Platform show', () => {
        expect(SETTINGS_READ_MODE_HINT).toBe(
            'To declare a metric or change its label, unit or visibility, go to Platform Management › Environment › System & Security › Metrics configuration.',
        );
    });
});

describe('observability capabilities', () => {
    it('lets users create, edit and delete custom dashboards', () => {
        expect(PERMISSIVE_CAPABILITIES['observability.dashboards.write']).toBe(true);
    });
});

describe('observability column choices', () => {
    it('keeps the logs columns under its own key, apart from the other modules that share the origin', () => {
        expect(LOGS_COLUMNS_STORAGE_KEY).toBe('gravitee-apim-logs-columns');
        expect(declaredConfig().features.logs?.columnVisibilityStorageKey).toBe(LOGS_COLUMNS_STORAGE_KEY);
        expect(configDeclaredFor('default').features.logs?.columnVisibilityStorageKey).toBe(LOGS_COLUMNS_STORAGE_KEY);
    });

    it('keeps the traces columns under its own key, apart from the other modules that share the origin', () => {
        expect(TRACES_COLUMNS_STORAGE_KEY).toBe('gravitee-apim-traces-columns');
        expect(declaredConfig().features.tracing?.columnVisibilityStorageKey).toBe(TRACES_COLUMNS_STORAGE_KEY);
        expect(configDeclaredFor('default').features.tracing?.columnVisibilityStorageKey).toBe(TRACES_COLUMNS_STORAGE_KEY);
    });
});

describe('observability logs export', () => {
    it('names the exported file after the module and the environment', () => {
        expect(configDeclaredFor('prod-eu').features.logs?.export).toEqual({ fileNamePrefix: 'apim-logs-prod-eu' });
    });

    it('declares no export without an environment', () => {
        expect(declaredConfig().features.logs).not.toHaveProperty('export');
    });

    it('declares the same features for an environment, apart from the export', () => {
        const { logs, ...features } = configDeclaredFor('prod-eu').features;
        const { logs: logsWithoutEnvironment, ...featuresWithoutEnvironment } = declaredConfig().features;
        const { export: logsExport, ...logsWithoutExport } = logs ?? {};

        expect(logsExport).toBeDefined();
        expect(logsWithoutExport).toEqual(logsWithoutEnvironment);
        expect(features).toEqual(featuresWithoutEnvironment);
        expect({ ...configDeclaredFor('prod-eu'), features: {} }).toEqual({ ...declaredConfig(), features: {} });
    });
});
