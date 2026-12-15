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
export default {
    displayName: 'gravitee-gamma-control-plane-webui',
    testEnvironment: 'jest-fixed-jsdom',
    setupFilesAfterEnv: ['./src/test-setup.ts'],
    transformIgnorePatterns: ['/node_modules/(?!(until-async|@gravitee/graphene-core|@gravitee/gamma-modules-sdk)/)'],
    moduleNameMapper: {
        '^@gravitee/graphene-core$': '<rootDir>/../../node_modules/@gravitee/graphene-core/dist/index.js',
        // Subpath imports like `@gravitee/graphene-core/icons` resolve to `dist/<subpath>/index.js`.
        '^@gravitee/graphene-core/(.+)$': '<rootDir>/../../node_modules/@gravitee/graphene-core/dist/$1/index.js',
        '^@gravitee/gamma-modules-sdk$': '<rootDir>/src/shared/gamma-modules-sdk.ts',
        '^@gravitee/gamma-modules-sdk/(.+)$': '<rootDir>/../../node_modules/@gravitee/gamma-modules-sdk/dist/$1.js',
        '^@gravitee/gamma-ui-shared/environment$': '<rootDir>/../gamma-ui-shared/src/environment/index.ts',
        '^@gravitee/gamma-ui-shared/federation$': '<rootDir>/../gamma-ui-shared/src/federation/index.ts',
    },
    transform: {
        '^(?!.*\\.(js|jsx|ts|tsx|css|json)$)': '@nx/react/plugins/jest',
        '^.+\\.[tj]sx?$': ['babel-jest', { presets: ['@nx/react/babel'] }],
    },
    moduleFileExtensions: ['ts', 'tsx', 'js', 'jsx'],
    coverageDirectory: '<rootDir>/coverage',
};
