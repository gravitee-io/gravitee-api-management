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
import type { ApiDetailDto } from '../types';

type WithDefinitionContext = Pick<ApiDetailDto, 'definitionContext'> | null | undefined;

/** Published by the Gravitee Kubernetes Operator or by Terraform: the next apply overwrites edits made in the console. */
export function isKubernetesManaged(api: WithDefinitionContext): boolean {
    return api?.definitionContext?.origin === 'KUBERNETES';
}

/** Gateways load the API from a Kubernetes ConfigMap, so a console deployment or rollback never reaches them. */
export function deploysFromConfigMap(api: WithDefinitionContext): boolean {
    return isKubernetesManaged(api) && api?.definitionContext?.syncFrom?.toUpperCase() === 'KUBERNETES';
}
