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
export const CUSTOM_PLUGIN_TYPES = ['POLICY', 'RESOURCE'] as const;
export type CustomPluginType = (typeof CUSTOM_PLUGIN_TYPES)[number];

export interface CustomPlugin {
    readonly id: string;
    readonly type: CustomPluginType;
    readonly pluginId: string;
    readonly name: string;
    readonly version: string;
    readonly description?: string | null;
    readonly category?: string | null;
    /** Data URI; rendered only through `<img>`, so an SVG icon never runs script. */
    readonly icon?: string | null;
    readonly createdAt: string;
    readonly updatedAt: string;
}

export interface CustomPluginDetail extends CustomPlugin {
    readonly schemas: Record<string, string>;
    readonly documentation: Record<string, string>;
    readonly properties: Record<string, string>;
}
