/*
 * Copyright (C) 2024 The Gravitee team (http://gravitee.io)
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
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { HttpTestingController } from '@angular/common/http/testing';

import { CatalogComponent } from './catalog.component';
import { AppTestingModule, TESTING_BASE_URL } from '../../testing/app-testing.module';
import { ConfigService } from '../../services/config.service';

describe('CatalogComponent', () => {
  let fixture: ComponentFixture<CatalogComponent>;
  let httpTestingController: HttpTestingController;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [CatalogComponent, AppTestingModule],
    }).compileComponents();

    const configService = TestBed.inject(ConfigService) as ConfigService & {
      configuration: unknown;
      loadConfiguration?: () => unknown;
    };
    configService.configuration = {
      portalNext: {
        catalog: {
          pageContent:
            'This is my Top Page contents\n\n<gmd-category-list showAll="true" />\n\n<gmd-api-catalog pageSize="20" columns="2" />\n\nThis is my Bottom Page content',
        },
      },
    };

    fixture = TestBed.createComponent(CatalogComponent);
    httpTestingController = TestBed.inject(HttpTestingController);
    fixture.detectChanges();
  });

  afterEach(() => {
    httpTestingController.verify();
  });

  it('should render catalog page content through gmd-viewer', () => {
    const page = fixture.nativeElement.querySelector('[data-testid="catalog-gmd-page"]') as HTMLElement | null;
    expect(page).toBeTruthy();
    expect(page?.querySelector('gmd-viewer')).toBeTruthy();
    expect(fixture.componentInstance.pageContent()).toContain('This is my Top Page contents');
    expect(fixture.componentInstance.pageContent()).toContain('gmd-api-catalog');
    expect(fixture.componentInstance.pageContent()).toContain('columns="2"');
  });

  it('should load categories and catalog items via GMD widgets', () => {
    const categoriesReq = httpTestingController.expectOne(`${TESTING_BASE_URL}/portal-categories`);
    categoriesReq.flush({ data: [{ id: 'cat-1', title: 'Category One' }] });

    const catalogReq = httpTestingController.expectOne(
      request =>
        request.method === 'GET' &&
        request.url === `${TESTING_BASE_URL}/portal-navigation-items/_search` &&
        request.params.get('type') === 'catalog',
    );
    catalogReq.flush({
      data: [],
      apis: [],
      apiProducts: [],
      metadata: { pagination: { current_page: 1, size: 20, total: 0, total_pages: 0 } },
    });
    fixture.detectChanges();

    expect(fixture.nativeElement.querySelector('[data-testid="catalog-gmd-page"]')).toBeTruthy();
  });
});
