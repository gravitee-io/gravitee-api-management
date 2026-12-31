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

import config from '../../../../module-federation.config';

const LIBRARY = '@gravitee/gamma-lib-observability';

/** Nx hands the shared function each npm package with its pin in the workspace's root package.json. */
function rootPin(packageName: string): string | undefined {
    const rootPackageJson = JSON.parse(readFileSync(resolve(__dirname, '../../../../../../package.json'), 'utf8')) as {
        dependencies: Record<string, string>;
    };
    return rootPackageJson.dependencies[packageName];
}

function sharing(libraryName: string) {
    const { shared } = config;
    if (typeof shared !== 'function') throw new Error('shared is not a function');
    return shared(libraryName, { singleton: true, requiredVersion: rootPin(libraryName) });
}

function additionallyShared(libraryName: string) {
    return config.additionalShared?.find(entry => Array.isArray(entry) && entry[0] === libraryName)?.[1];
}

describe('apim module federation', () => {
    it('shares the observability library as a singleton', () => {
        expect(sharing(LIBRARY)).toEqual({ singleton: true, strictVersion: false, requiredVersion: rootPin(LIBRARY) });
    });

    it('shares the export kit of the observability library with the settings of its main entry', () => {
        expect(rootPin(LIBRARY)).toMatch(/^\d+\.\d+\.\d+$/);
        expect(additionallyShared(`${LIBRARY}/export`)).toEqual(sharing(LIBRARY));
    });
});
