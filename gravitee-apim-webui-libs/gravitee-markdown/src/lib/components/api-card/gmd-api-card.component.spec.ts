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

import { GmdApiCardComponent } from './gmd-api-card.component';
import { GmdApiCardComponentHarness } from './gmd-api-card.component.harness';
import { GMD_PORTAL_CATALOG } from '../catalog/gmd-portal-catalog.tokens';
import { GmdCatalogItem, GmdPortalCatalog } from '../../models/gmdPortalCatalog';

describe('GmdApiCardComponent', () => {
  let fixture: ComponentFixture<GmdApiCardComponent>;
  let harness: GmdApiCardComponentHarness;
  let catalog: jest.Mocked<GmdPortalCatalog>;

  const item: GmdCatalogItem = {
    type: 'API',
    id: 'api-1',
    name: 'Weather API',
    version: '1.0',
    description: 'Forecasts',
    rootId: 'root-1',
    navItemId: 'nav-1',
  };

  beforeEach(async () => {
    catalog = {
      searchCatalogItems: jest.fn(),
      getCatalogItem: jest.fn().mockReturnValue(of(item)),
      getCategories: jest.fn(),
      navigateToItem: jest.fn(),
      navigateToCategory: jest.fn(),
    };

    await TestBed.configureTestingModule({
      imports: [GmdApiCardComponent],
      providers: [{ provide: GMD_PORTAL_CATALOG, useValue: catalog }],
    }).compileComponents();

    fixture = TestBed.createComponent(GmdApiCardComponent);
    harness = await TestbedHarnessEnvironment.harnessForFixture(fixture, GmdApiCardComponentHarness);
  });

  it('should show a placeholder when apiId is missing', async () => {
    fixture.detectChanges();
    await fixture.whenStable();

    expect(await harness.getPlaceholderText()).toContain('Provide an apiId');
  });

  it('should render the loaded catalog item', async () => {
    fixture.componentRef.setInput('apiId', 'api-1');
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();

    expect(await harness.getTitle()).toBe('Weather API');
  });

  it('should navigate when the card is activated', async () => {
    fixture.componentRef.setInput('apiId', 'api-1');
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();

    await harness.clickCard();
    expect(catalog.navigateToItem).toHaveBeenCalledWith(item);
  });
});
