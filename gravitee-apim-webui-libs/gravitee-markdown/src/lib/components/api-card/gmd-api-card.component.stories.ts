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

import { GmdApiCardComponent } from './gmd-api-card.component';
import { GMD_PORTAL_CATALOG } from '../catalog/gmd-portal-catalog.tokens';
import { GmdPortalCatalog } from '../../models/gmdPortalCatalog';

const mockCatalog: GmdPortalCatalog = {
  searchCatalogItems: () => of({ items: [], page: 1, size: 8, total: 0, totalPages: 0 }),
  getCatalogItem: () =>
    of({
      type: 'API',
      id: 'api-1',
      name: 'Weather API',
      version: '1.0',
      description: 'Current conditions and forecasts',
      typeLabel: 'PROXY',
      isMcp: true,
      ownerName: 'Platform',
      rootId: 'root-1',
      navItemId: 'nav-1',
    }),
  getCategories: () => of([]),
  navigateToItem: () => undefined,
};

export default {
  title: 'Gravitee Markdown/Components/API Card',
  component: GmdApiCardComponent,
  parameters: { layout: 'centered' },
  decorators: [
    moduleMetadata({
      imports: [GmdApiCardComponent],
      providers: [{ provide: GMD_PORTAL_CATALOG, useValue: mockCatalog }],
    }),
  ],
} as Meta<GmdApiCardComponent>;

export const Default: StoryObj<GmdApiCardComponent> = {
  render: () => ({
    template: `<div class="gmd-api-card-story"><gmd-api-card apiId="api-1" /></div>`,
  }),
};

export const MissingProvider: StoryObj<GmdApiCardComponent> = {
  decorators: [
    moduleMetadata({
      imports: [GmdApiCardComponent],
      providers: [],
    }),
  ],
  render: () => ({
    template: `<div class="gmd-api-card-story"><gmd-api-card apiId="api-1" /></div>`,
  }),
};
