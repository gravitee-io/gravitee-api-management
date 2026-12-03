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

import { GmdCategoryListComponent } from './gmd-category-list.component';
import { GMD_PORTAL_CATALOG } from '../catalog/gmd-portal-catalog.tokens';
import { GmdPortalCatalog } from '../../models/gmdPortalCatalog';

const mockCatalog: GmdPortalCatalog = {
  searchCatalogItems: () => of({ items: [], page: 1, size: 8, total: 0, totalPages: 0 }),
  getCatalogItem: () => of(null),
  getCategories: () =>
    of([
      { id: 'cat-1', title: 'Finance' },
      { id: 'cat-2', title: 'Weather' },
      { id: 'cat-3', title: 'Payments' },
    ]),
  navigateToItem: () => undefined,
  navigateToCategory: () => undefined,
};

export default {
  title: 'Gravitee Markdown/Components/Category List',
  component: GmdCategoryListComponent,
  parameters: { layout: 'centered' },
  decorators: [
    moduleMetadata({
      imports: [GmdCategoryListComponent],
      providers: [{ provide: GMD_PORTAL_CATALOG, useValue: mockCatalog }],
    }),
  ],
} as Meta<GmdCategoryListComponent>;

export const Chips: StoryObj<GmdCategoryListComponent> = {
  render: () => ({
    template: `<gmd-category-list selected="cat-1" layout="chips" />`,
  }),
};

export const Dropdown: StoryObj<GmdCategoryListComponent> = {
  render: () => ({
    template: `<gmd-category-list selected="cat-2" layout="dropdown" label="Category" />`,
  }),
};

export const Sidebar: StoryObj<GmdCategoryListComponent> = {
  parameters: { layout: 'padded' },
  render: () => ({
    template: `
      <div style="display:flex; gap:24px; width:720px; align-items:flex-start;">
        <gmd-category-list selected="cat-1" layout="sidebar" style="width:220px;" />
        <div style="flex:1; min-height:180px; border:1px dashed #ccc; border-radius:12px; padding:16px;">
          Catalog content
        </div>
      </div>
    `,
  }),
};
