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

import { GmdApiTypeFilterComponent } from './gmd-api-type-filter.component';
import { GmdApiTypeFilterComponentHarness } from './gmd-api-type-filter.component.harness';
import { GMD_PORTAL_CATALOG } from '../catalog/gmd-portal-catalog.tokens';
import { GmdPortalCatalog } from '../../models/gmdPortalCatalog';

describe('GmdApiTypeFilterComponent', () => {
  let fixture: ComponentFixture<GmdApiTypeFilterComponent>;
  let harness: GmdApiTypeFilterComponentHarness;
  let catalog: jest.Mocked<GmdPortalCatalog>;

  beforeEach(async () => {
    catalog = {
      searchCatalogItems: jest.fn(),
      getCatalogItem: jest.fn(),
      getCategories: jest.fn().mockReturnValue(of([])),
      navigateToItem: jest.fn(),
      navigateToCategory: jest.fn(),
      navigateToApiTypes: jest.fn(),
    };

    await TestBed.configureTestingModule({
      imports: [GmdApiTypeFilterComponent],
      providers: [{ provide: GMD_PORTAL_CATALOG, useValue: catalog }],
    }).compileComponents();

    fixture = TestBed.createComponent(GmdApiTypeFilterComponent);
    harness = await TestbedHarnessEnvironment.harnessForFixture(fixture, GmdApiTypeFilterComponentHarness);
  });

  it('should render all API type chips by default', async () => {
    fixture.detectChanges();
    expect(await harness.getLayout()).toBe('chips');
    expect(await harness.getChipLabels()).toEqual(['All', 'HTTP', 'LLM', 'MCP']);
  });

  it('should limit visible options with types attribute', async () => {
    fixture.componentRef.setInput('types', 'HTTP,LLM');
    fixture.detectChanges();
    expect(await harness.getChipLabels()).toEqual(['All', 'HTTP', 'LLM']);
  });

  it('should navigate when a type chip is clicked', async () => {
    fixture.detectChanges();
    await harness.clickType('LLM');
    expect(catalog.navigateToApiTypes).toHaveBeenCalledWith('LLM');
  });

  it('should clear the filter when All is clicked', async () => {
    fixture.detectChanges();
    await harness.clickAll();
    expect(catalog.navigateToApiTypes).toHaveBeenCalledWith(null);
  });

  it('should render as a dropdown', async () => {
    fixture.componentRef.setInput('layout', 'dropdown');
    fixture.componentRef.setInput('types', 'HTTP,LLM');
    fixture.detectChanges();

    expect(await harness.getLayout()).toBe('dropdown');
    expect(await harness.getDropdownOptions()).toEqual(['All', 'HTTP', 'LLM']);

    await harness.selectDropdownType('HTTP');
    expect(catalog.navigateToApiTypes).toHaveBeenCalledWith('HTTP');
  });

  it('should render as a sidebar/list layout', async () => {
    fixture.componentRef.setInput('layout', 'sidebar');
    fixture.detectChanges();

    expect(await harness.getLayout()).toBe('list');
    expect(await harness.getOrientation()).toBe('vertical');
    expect(fixture.nativeElement.classList.contains('gmd-api-type-filter-host--sidebar')).toBe(true);
  });

  it('should collapse and expand a collapsible list', async () => {
    fixture.componentRef.setInput('layout', 'list');
    fixture.componentRef.setInput('collapsible', 'true');
    fixture.componentRef.setInput('collapsed', 'true');
    fixture.detectChanges();

    expect(await harness.isCollapsed()).toBe(true);
    expect(await harness.getChipLabels()).toEqual([]);

    await harness.toggleCollapsed();
    fixture.detectChanges();
    expect(await harness.isCollapsed()).toBe(false);
    expect(await harness.getChipLabels()).toEqual(['All', 'HTTP', 'LLM', 'MCP']);
  });
});
