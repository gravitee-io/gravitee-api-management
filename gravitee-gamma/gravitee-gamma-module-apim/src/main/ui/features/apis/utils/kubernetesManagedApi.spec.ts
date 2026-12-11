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
import { deploysFromConfigMap } from './kubernetesManagedApi';

describe('kubernetesManagedApi', () => {
    it.each([
        ['a console API', { origin: 'MANAGEMENT' as const }, false],
        ['a Kubernetes API deployed through management', { origin: 'KUBERNETES' as const, syncFrom: 'MANAGEMENT' }, false],
        ['a Kubernetes API deployed from a ConfigMap', { origin: 'KUBERNETES' as const, syncFrom: 'KUBERNETES' }, true],
        ['a Kubernetes API with a lower-case syncFrom', { origin: 'KUBERNETES' as const, syncFrom: 'kubernetes' }, true],
        ['a Kubernetes API with no syncFrom', { origin: 'KUBERNETES' as const }, false],
    ])('classifies %s', (_label, definitionContext, fromConfigMap) => {
        expect(deploysFromConfigMap({ definitionContext })).toBe(fromConfigMap);
    });

    it('classifies a missing API as not deployed from a ConfigMap', () => {
        expect(deploysFromConfigMap(undefined)).toBe(false);
        expect(deploysFromConfigMap(null)).toBe(false);
    });
});
