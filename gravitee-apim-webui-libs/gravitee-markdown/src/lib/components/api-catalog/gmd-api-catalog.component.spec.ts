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
import { TestbedHarnessEnvironment } from '@angular/cdk/testing/testbed';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { of } from 'rxjs';

import { GmdApiCatalogComponent } from './gmd-api-catalog.component';
import { GmdApiCatalogComponentHarness } from './gmd-api-catalog.component.harness';
import { GMD_PORTAL_CATALOG } from '../catalog/gmd-portal-catalog.tokens';
import { GmdCatalogItem, GmdPortalCatalog } from '../../models/gmdPortalCatalog';

describe('GmdApiCatalogComponent', () => {
  let fixture: ComponentFixture<GmdApiCatalogComponent>;
  let harness: GmdApiCatalogComponentHarness;
  let catalog: jest.Mocked<GmdPortalCatalog>;

  const items: GmdCatalogItem[] = [
    {
      type: 'API',
      id: 'api-1',
      name: 'Weather API',
      version: '1.0',
      typeLabel: 'PROXY',
      rootId: 'root-1',
      navItemId: 'nav-1',
    },
    {
      type: 'API',
      id: 'api-2',
      name: 'Payments LLM',
      version: '2.0',
      typeLabel: 'LLM_PROXY',
      rootId: 'root-2',
      navItemId: 'nav-2',
    },
    {
      type: 'API',
      id: 'api-3',
      name: 'MCP Tools',
      version: '1.0',
      typeLabel: 'MCP_PROXY',
      rootId: 'root-3',
      navItemId: 'nav-3',
    },
  ];

  beforeEach(async () => {
    catalog = {
      searchCatalogItems: jest.fn().mockReturnValue(
        of({
          items,
          page: 1,
          size: 8,
          total: 3,
          totalPages: 1,
        }),
      ),
      getCatalogItem: jest.fn(),
      getCategories: jest.fn(),
      navigateToItem: jest.fn(),
      navigateToCategory: jest.fn(),
    };

    await TestBed.configureTestingModule({
      imports: [GmdApiCatalogComponent],
      providers: [{ provide: GMD_PORTAL_CATALOG, useValue: catalog }],
    }).compileComponents();

    fixture = TestBed.createComponent(GmdApiCatalogComponent);
    harness = await TestbedHarnessEnvironment.harnessForFixture(fixture, GmdApiCatalogComponentHarness);
  });

  it('should render catalog cards from the adapter', async () => {
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();

    expect(catalog.searchCatalogItems).toHaveBeenCalled();
    expect(await harness.getCardCount()).toBe(3);
  });

  it('should pass query and category filters to the adapter', async () => {
    fixture.componentRef.setInput('query', 'weather');
    fixture.componentRef.setInput('categoryId', 'cat-1');
    fixture.componentRef.setInput('pageSize', '4');
    fixture.detectChanges();
    await fixture.whenStable();

    expect(catalog.searchCatalogItems).toHaveBeenCalledWith({
      page: 1,
      size: 4,
      query: 'weather',
      categoryId: 'cat-1',
    });
  });

  it('should filter cards by apiTypes', async () => {
    fixture.componentRef.setInput('apiTypes', 'LLM');
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();

    expect(catalog.searchCatalogItems).toHaveBeenCalledWith(
      expect.objectContaining({
        page: 1,
        size: 200,
      }),
    );
    expect(await harness.getCardCount()).toBe(1);
  });

  it('should render custom cardTemplate content', async () => {
    fixture.componentRef.setInput(
      'cardTemplate',
      '<gmd-md>**{#api.name}** — {#api.description}</gmd-md>',
    );
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();

    expect(await harness.getCardCount()).toBe(3);
    expect(fixture.nativeElement.querySelector('gmd-catalog-tile-content')).toBeTruthy();
  });

  it('should show a view toggle and switch to list layout', async () => {
    catalog.navigateToView = jest.fn();
    fixture.componentRef.setInput('showViewToggle', 'true');
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();

    expect(await harness.hasViewToggle()).toBe(true);
    expect(await harness.getViewMode()).toBe('tiles');

    await harness.clickListView();
    expect(catalog.navigateToView).toHaveBeenCalledWith('list');
  });

  it('should force list view via view attribute', async () => {
    fixture.componentRef.setInput('view', 'list');
    fixture.detectChanges();
    expect(await harness.getViewMode()).toBe('list');
  });

  it('should render a configurable table in list view', async () => {
    fixture.componentRef.setInput('view', 'list');
    fixture.componentRef.setInput('listColumns', 'name,version,type,owner');
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();

    expect(await harness.hasTable()).toBe(true);
    expect(await harness.getTableHeaders()).toEqual(['Name', 'Version', 'Type', 'Owner']);
    expect(await harness.getCardCount()).toBe(3);
  });
});
