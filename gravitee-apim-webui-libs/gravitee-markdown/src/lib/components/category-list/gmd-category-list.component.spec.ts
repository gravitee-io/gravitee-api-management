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

import { GmdCategoryListComponent } from './gmd-category-list.component';
import { GmdCategoryListComponentHarness } from './gmd-category-list.component.harness';
import { GMD_PORTAL_CATALOG } from '../catalog/gmd-portal-catalog.tokens';
import { GmdPortalCatalog } from '../../models/gmdPortalCatalog';

describe('GmdCategoryListComponent', () => {
  let fixture: ComponentFixture<GmdCategoryListComponent>;
  let harness: GmdCategoryListComponentHarness;
  let catalog: jest.Mocked<GmdPortalCatalog>;

  beforeEach(async () => {
    catalog = {
      searchCatalogItems: jest.fn(),
      getCatalogItem: jest.fn(),
      getCategories: jest.fn().mockReturnValue(
        of([
          { id: 'cat-1', title: 'Finance' },
          { id: 'cat-2', title: 'Weather' },
        ]),
      ),
      navigateToItem: jest.fn(),
      navigateToCategory: jest.fn(),
    };

    await TestBed.configureTestingModule({
      imports: [GmdCategoryListComponent],
      providers: [{ provide: GMD_PORTAL_CATALOG, useValue: catalog }],
    }).compileComponents();

    fixture = TestBed.createComponent(GmdCategoryListComponent);
    harness = await TestbedHarnessEnvironment.harnessForFixture(fixture, GmdCategoryListComponentHarness);
  });

  it('should render categories from the adapter as chips by default', async () => {
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();

    expect(await harness.getLayout()).toBe('chips');
    expect(await harness.getChipLabels()).toEqual(['All', 'Finance', 'Weather']);
  });

  it('should navigate when a category chip is clicked', async () => {
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();

    await harness.clickCategory('cat-1');
    expect(catalog.navigateToCategory).toHaveBeenCalledWith('cat-1');
  });

  it('should render categories as a dropdown', async () => {
    fixture.componentRef.setInput('layout', 'dropdown');
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();

    expect(await harness.getLayout()).toBe('dropdown');
    expect(await harness.getDropdownOptions()).toEqual(['All', 'Finance', 'Weather']);

    await harness.selectDropdownCategory('cat-2');
    expect(catalog.navigateToCategory).toHaveBeenCalledWith('cat-2');
  });

  it('should render categories as a sidebar/list layout', async () => {
    fixture.componentRef.setInput('layout', 'sidebar');
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();

    expect(await harness.getLayout()).toBe('list');
    expect(await harness.getOrientation()).toBe('vertical');
    expect(await harness.getChipLabels()).toEqual(['All', 'Finance', 'Weather']);
    expect(fixture.nativeElement.classList.contains('gmd-category-list-host--sidebar')).toBe(true);
  });

  it('should support horizontal list orientation', async () => {
    fixture.componentRef.setInput('layout', 'list');
    fixture.componentRef.setInput('orientation', 'horizontal');
    fixture.detectChanges();

    expect(await harness.getLayout()).toBe('list');
    expect(await harness.getOrientation()).toBe('horizontal');
  });

  it('should collapse and expand a collapsible list', async () => {
    fixture.componentRef.setInput('layout', 'list');
    fixture.componentRef.setInput('collapsible', 'true');
    fixture.componentRef.setInput('collapsed', 'true');
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();

    expect(await harness.isCollapsed()).toBe(true);
    expect(await harness.getChipLabels()).toEqual([]);

    await harness.toggleCollapsed();
    fixture.detectChanges();
    expect(await harness.isCollapsed()).toBe(false);
    expect(await harness.getChipLabels()).toEqual(['All', 'Finance', 'Weather']);
  });
});
