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
import {
    defineObservabilityFeatures,
    type DashboardCapabilities,
    type LogsExportConfig,
    type ObservabilityFeatures,
    type ObservabilityFeaturesConfig,
} from '@gravitee/gamma-lib-observability';
import { METRICS_CONFIGURATION_PATH } from '@gravitee/gamma-ui-shared/observability';

import { observabilityTemplates } from './templates';

/** This module lists the catalog read-only; the reader is sent to the page that declares and edits it. */
export const SETTINGS_READ_MODE_HINT = `To declare a metric or change its label, unit or visibility, go to ${METRICS_CONFIGURATION_PATH}.`;

export const PERMISSIVE_CAPABILITIES: DashboardCapabilities = {
    'observability.dashboards.read': true,
    'observability.dashboards.write': true,
    'observability.logs.read': true,
    'observability.traces.read': true,
};

/** Column choices are kept per module: the modules of the shell share one origin, so one localStorage. */
export const LOGS_COLUMNS_STORAGE_KEY = 'gravitee-apim-logs-columns';
export const TRACES_COLUMNS_STORAGE_KEY = 'gravitee-apim-traces-columns';

function apimObservabilityConfig(logsExport?: LogsExportConfig): ObservabilityFeaturesConfig {
    return {
        // The plugin id (plugin.properties): scopes custom dashboards and tracing filters to APIM.
        module: 'apim',
        scopeApiTypes: ['HTTP_PROXY'],
        features: {
            dashboards: { enabled: true, templates: observabilityTemplates },
            logs: {
                enabled: true,
                columnVisibilityStorageKey: LOGS_COLUMNS_STORAGE_KEY,
                entityLinks: {
                    api: '/apim/apis/:apiId',
                    plan: '/apim/apis/:apiId/plans',
                    application: '/platform/applications/:applicationId',
                },
                ...(logsExport ? { export: logsExport } : {}),
            },
            tracing: { enabled: true, columnVisibilityStorageKey: TRACES_COLUMNS_STORAGE_KEY },
            settings: { enabled: true, readModeHint: SETTINGS_READ_MODE_HINT },
        },
        nav: { label: 'Observability' },
    };
}

/** The module's observability pages, for its navigation and breadcrumbs. */
export const observability = defineObservabilityFeatures(apimObservabilityConfig());

/** The same pages for one environment, with the logs export: `apim-logs-{environment hrid}-{timestamp}.csv`. */
export function observabilityFor(environmentHrid: string): ObservabilityFeatures {
    return defineObservabilityFeatures(apimObservabilityConfig({ fileNamePrefix: `apim-logs-${environmentHrid}` }));
}
