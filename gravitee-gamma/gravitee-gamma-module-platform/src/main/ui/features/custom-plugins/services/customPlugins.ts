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
import { gammaFetchJson, resolveOrganizationId } from '../../../shared/api/apimClient';
import type { CustomPlugin, CustomPluginDetail, CustomPluginType } from '../types/customPlugin';

async function customPluginsUrl(suffix = ''): Promise<string> {
    const organizationId = await resolveOrganizationId();
    return `/organizations/${encodeURIComponent(organizationId)}/modules/platform/custom-plugins${suffix}`;
}

export async function listCustomPlugins(type?: CustomPluginType): Promise<CustomPlugin[]> {
    const query = type ? `?type=${encodeURIComponent(type)}` : '';
    const response = await gammaFetchJson<{ data: CustomPlugin[] }>(await customPluginsUrl(query));
    return response.data;
}

export async function getCustomPlugin(id: string): Promise<CustomPluginDetail> {
    return gammaFetchJson<CustomPluginDetail>(await customPluginsUrl(`/${encodeURIComponent(id)}`));
}

export async function uploadCustomPlugin(file: File): Promise<CustomPlugin> {
    const body = new FormData();
    body.append('file', file, file.name);
    return gammaFetchJson<CustomPlugin>(await customPluginsUrl(), { method: 'POST', body });
}

export async function deleteCustomPlugin(id: string): Promise<void> {
    return gammaFetchJson<void>(await customPluginsUrl(`/${encodeURIComponent(id)}`), { method: 'DELETE' });
}
