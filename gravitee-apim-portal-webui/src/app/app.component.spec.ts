/*
 * Copyright (C) 2015 The Gravitee team (http://gravitee.io)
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
import { RouterTestingModule } from '@angular/router/testing';
import { createComponentFactory, Spectator } from '@ngneat/spectator/jest';
import { CUSTOM_ELEMENTS_SCHEMA } from '@angular/core';
import { HttpClientTestingModule } from '@angular/common/http/testing';
import { Router } from '@angular/router';
import { TestBed } from '@angular/core/testing';

import { FilterApiQuery, Link } from '../../projects/portal-webclient-sdk/src/lib';

import { AppComponent } from './app.component';
import { SearchQueryParam } from './utils/search-query-param.enum';

describe('AppComponent', () => {
  const createComponent = createComponentFactory({
    component: AppComponent,
    imports: [RouterTestingModule, HttpClientTestingModule],
    schemas: [CUSTOM_ELEMENTS_SCHEMA],
  });

  let spectator: Spectator<AppComponent>;

  beforeEach(() => {
    spectator = createComponent();
  });

  it('should create the app', () => {
    const app = spectator.component;
    expect(app).toBeTruthy();
  });

  it('resolves generated links against the Classic entry and preserves configured external links', () => {
    const links = spectator.component._buildLinks([
      { resourceType: Link.ResourceTypeEnum.Page, resourceRef: 'guide' },
      { resourceType: Link.ResourceTypeEnum.Page, folder: true, resourceRef: 'docs' },
      { resourceType: Link.ResourceTypeEnum.Category, resourceRef: 'public' },
      { resourceType: Link.ResourceTypeEnum.External, resourceRef: 'https://docs.example/guide' },
    ]);
    const base = 'https://portal.example/apim-portal/classic/';
    expect(links.map(link => new URL(link.path, base).href)).toEqual([
      base + 'pages/guide',
      base + 'documentation/docs',
      base + 'catalog/categories/public',
      'https://docs.example/guide',
    ]);
    expect(links.map(link => link.target)).toEqual(['_self', '_self', '_self', '_blank']);
  });

  it.each(['/applications', 'applications'])('preserves navigation context without the documentation page for %s', path => {
    const router = TestBed.inject(Router);
    jest.spyOn(router, 'navigate').mockResolvedValue(true);
    jest.spyOn(router, 'parseUrl').mockImplementation(url => {
      if (url === path) {
        return {
          root: { children: { primary: { segments: [{ toString: () => 'applications' }] } } },
          queryParams: {},
        } as any;
      }
      return {
        root: { children: { primary: { segments: [] } } },
        queryParams: {
          [SearchQueryParam.API_QUERY]: FilterApiQuery.ALL,
          page: 'documentation-page-id',
        },
      } as any;
    });
    Object.defineProperty(router, 'url', {
      get: () => '/catalog/api/123/doc?page=documentation-page-id&aq=ALL',
    });

    spectator.component.onNavChange({ path, title: 'Applications' });

    expect(router.navigate).toHaveBeenCalledWith(['applications'], { queryParams: { [SearchQueryParam.API_QUERY]: FilterApiQuery.ALL } });
  });
});
