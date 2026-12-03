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
import type { Meta, StoryObj } from '@storybook/angular';
import { moduleMetadata } from '@storybook/angular';
import { of } from 'rxjs';

import { GmdApiCatalogComponent } from './gmd-api-catalog.component';
import { GMD_PORTAL_CATALOG } from '../catalog/gmd-portal-catalog.tokens';
import { GmdCatalogItem, GmdPortalCatalog } from '../../models/gmdPortalCatalog';

const items: GmdCatalogItem[] = [
  {
    type: 'API',
    id: 'api-1',
    name: 'Weather API',
    version: '1.0',
    description: 'Forecasts',
    typeLabel: 'PROXY',
    rootId: 'root-1',
    navItemId: 'nav-1',
  },
  {
    type: 'API',
    id: 'api-2',
    name: 'Payments API',
    version: '2.0',
    description: 'Checkout',
    typeLabel: 'LLM_PROXY',
    rootId: 'root-2',
    navItemId: 'nav-2',
  },
  {
    type: 'API',
    id: 'api-3',
    name: 'MCP Gateway',
    version: '1.0',
    description: 'Tools',
    typeLabel: 'MCP_PROXY',
    rootId: 'root-3',
    navItemId: 'nav-3',
  },
];

const mockCatalog: GmdPortalCatalog = {
  searchCatalogItems: () => of({ items, page: 1, size: 8, total: 2, totalPages: 1 }),
  getCatalogItem: apiId => of(items.find(item => item.id === apiId) ?? null),
  getCategories: () => of([]),
  navigateToItem: () => undefined,
};

export default {
  title: 'Gravitee Markdown/Components/API Catalog',
  component: GmdApiCatalogComponent,
  parameters: { layout: 'padded' },
  decorators: [
    moduleMetadata({
      imports: [GmdApiCatalogComponent],
      providers: [{ provide: GMD_PORTAL_CATALOG, useValue: mockCatalog }],
    }),
  ],
} as Meta<GmdApiCatalogComponent>;

export const Default: StoryObj<GmdApiCatalogComponent> = {
  render: () => ({
    template: `<gmd-api-catalog pageSize="8" columns="2" />`,
  }),
};

export const HttpOnly: StoryObj<GmdApiCatalogComponent> = {
  render: () => ({
    template: `<gmd-api-catalog apiTypes="HTTP" pageSize="8" columns="2" />`,
  }),
};

export const LlmOnly: StoryObj<GmdApiCatalogComponent> = {
  render: () => ({
    template: `<gmd-api-catalog apiTypes="LLM" pageSize="8" columns="2" />`,
  }),
};

export const McpOnly: StoryObj<GmdApiCatalogComponent> = {
  render: () => ({
    template: `<gmd-api-catalog apiTypes="MCP" pageSize="8" columns="2" />`,
  }),
};
