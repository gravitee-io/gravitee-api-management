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
import { join } from 'node:path';

import type { ModuleFederationConfig } from '@nx/module-federation';

const OBSERVABILITY_LIBRARY = '@gravitee/gamma-lib-observability';

/** The version Nx gives a shared npm package: its pin in the workspace's root package.json. */
const rootPackageJson = JSON.parse(readFileSync(join(__dirname, '../../package.json'), 'utf8')) as { dependencies: Record<string, string> };

const config: ModuleFederationConfig = {
    name: 'gravitee-gamma-module-apim',
    exposes: {
        './App': './src/main/ui/federation.tsx',
    },
    remotes: [],
    additionalShared: [
        [
            '@gravitee/gamma-modules-sdk',
            {
                singleton: true,
                requiredVersion: false,
                strictVersion: false,
            },
        ],
        // The export provider and the logs page that reads it must come from one copy of the library, so its export
        // kit is shared like its main entry. Nx shares a subpath only when its export has a `default` condition, and
        // the library's `./export` has `import` only, so it is declared here.
        [
            `${OBSERVABILITY_LIBRARY}/export`,
            {
                singleton: true,
                strictVersion: false,
                requiredVersion: rootPackageJson.dependencies[OBSERVABILITY_LIBRARY],
            },
        ],
    ],
    shared: (libraryName, sharedConfig) => {
        if (
            [
                'react',
                'react-dom',
                'react-router-dom',
                '@gravitee/graphene-core',
                '@gravitee/graphene-charts',
                OBSERVABILITY_LIBRARY,
                '@monaco-editor/react',
            ].includes(libraryName)
        ) {
            return {
                singleton: true,
                strictVersion: false,
                requiredVersion: sharedConfig.requiredVersion,
            };
        }
        return false;
    },
};

export default config;
