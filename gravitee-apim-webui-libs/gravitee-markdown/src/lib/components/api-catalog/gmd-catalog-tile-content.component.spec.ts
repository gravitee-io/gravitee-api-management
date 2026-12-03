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
import { ComponentFixture, TestBed } from '@angular/core/testing';

import {
  generatedCatalogPicture,
  GmdCatalogTileContentComponent,
  toCatalogApiElContext,
} from './gmd-catalog-tile-content.component';
import { GmdCatalogItem } from '../../models/gmdPortalCatalog';

describe('GmdCatalogTileContentComponent', () => {
  const itemWithoutPicture: GmdCatalogItem = {
    type: 'API',
    id: 'api-1',
    name: 'Weather API',
    version: '1.0',
    description: 'Forecasts',
    rootId: 'root-1',
    navItemId: 'nav-1',
  };

  describe('toCatalogApiElContext', () => {
    it('should fall back to a generated picture when pictureUrl is missing', () => {
      const context = toCatalogApiElContext(itemWithoutPicture);
      expect(context.api?.picture).toBe(generatedCatalogPicture('Weather API 1.0'));
      expect(String(context.api?.picture)).toMatch(/^data:image\/svg\+xml;base64,/);
    });

    it('should prefer the provided picture URL', () => {
      const context = toCatalogApiElContext({
        ...itemWithoutPicture,
        pictureUrl: 'https://example.com/api.png',
      });
      expect(context.api?.picture).toBe('https://example.com/api.png');
    });

    it('should prefer an explicit picture override', () => {
      const context = toCatalogApiElContext(
        { ...itemWithoutPicture, pictureUrl: 'https://example.com/api.png' },
        'data:image/svg+xml;base64,abc',
      );
      expect(context.api?.picture).toBe('data:image/svg+xml;base64,abc');
    });
  });

  describe('rendering', () => {
    let fixture: ComponentFixture<GmdCatalogTileContentComponent>;

    beforeEach(async () => {
      await TestBed.configureTestingModule({
        imports: [GmdCatalogTileContentComponent],
      }).compileComponents();

      fixture = TestBed.createComponent(GmdCatalogTileContentComponent);
    });

    it('should render a markdown image when pictureUrl is missing', async () => {
      fixture.componentRef.setInput(
        'template',
        '![{#api.name}]({#api.picture}) **{#api.name}** {#api.description}',
      );
      fixture.componentRef.setInput('item', itemWithoutPicture);
      fixture.detectChanges();
      await fixture.whenStable();
      fixture.detectChanges();

      const img = fixture.nativeElement.shadowRoot?.querySelector('img') as HTMLImageElement | null;
      expect(img).toBeTruthy();
      expect(img?.getAttribute('src')).toMatch(/^data:image\/svg\+xml;base64,/);
      expect(img?.getAttribute('alt')).toBe('Weather API');
      expect(fixture.nativeElement.shadowRoot?.textContent).toContain('Weather API');
      expect(fixture.nativeElement.shadowRoot?.textContent).toContain('Forecasts');
    });

    it('should render the provided picture URL', async () => {
      fixture.componentRef.setInput('template', '![{#api.name}]({#api.picture})');
      fixture.componentRef.setInput('item', {
        ...itemWithoutPicture,
        pictureUrl: 'https://example.com/weather.png',
      });
      fixture.detectChanges();
      await fixture.whenStable();
      fixture.detectChanges();

      const img = fixture.nativeElement.shadowRoot?.querySelector('img') as HTMLImageElement | null;
      expect(img?.getAttribute('src')).toBe('https://example.com/weather.png');
    });
  });
});
