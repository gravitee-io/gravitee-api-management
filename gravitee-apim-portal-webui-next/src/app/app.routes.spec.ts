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
import { readFileSync } from 'fs';
import { resolve } from 'path';

import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { ActivatedRouteSnapshot, provideRouter, Route, Router, Routes } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';

import { routes } from './app.routes';
import { PortalNavigationItem } from '../entities/portal-navigation/portal-navigation-item';
import { fakePortalNavigationFolder, fakePortalNavigationLink } from '../entities/portal-navigation/portal-navigation-item.fixture';
import { PortalNavigationItemsService } from '../services/portal-navigation-items.service';

@Component({ template: '' })
class StubComponent {}

const DEFAULT_HOMEPAGE_TEMPLATE = resolve(
  __dirname,
  '../../../gravitee-apim-rest-api/gravitee-apim-rest-api-service/src/main/resources/templates/default-portal-homepage-content.md',
);

const GUIDES_FOLDER = fakePortalNavigationFolder({ id: 'guides-folder', rootId: 'guides-folder', title: 'Guides', area: 'TOP_NAVBAR' });
const DOCS_LINK = fakePortalNavigationLink({ id: 'docs-link', rootId: 'docs-link', title: 'Docs', area: 'TOP_NAVBAR' });

// Keep the portal route tree as is, without guards, resolvers or real components, to only check which route a URL reaches
const withoutGuardsAndResolvers = (config: Routes): Routes =>
  config.map(route => {
    const { canActivate: _canActivate, canActivateChild: _canActivateChild, resolve: _resolve, component, children, ...rest } = route;
    const stripped: Route = { ...rest };
    if (component) {
      stripped.component = StubComponent;
    }
    if (children) {
      stripped.children = withoutGuardsAndResolvers(children);
    }
    return stripped;
  });

const deepestRoute = (snapshot: ActivatedRouteSnapshot): ActivatedRouteSnapshot =>
  snapshot.firstChild ? deepestRoute(snapshot.firstChild) : snapshot;

describe('Portal routes', () => {
  const configureRoutes = (topNavbarItems: PortalNavigationItem[]) =>
    TestBed.configureTestingModule({
      providers: [
        provideRouter(withoutGuardsAndResolvers(routes)),
        { provide: PortalNavigationItemsService, useValue: { topNavbarItems: signal(topNavbarItems) } },
      ],
    });

  it('should resolve every link of the default homepage content to a portal page, not the "Page not found" catch-all', async () => {
    configureRoutes([GUIDES_FOLDER, DOCS_LINK]);
    const homepageContent = readFileSync(DEFAULT_HOMEPAGE_TEMPLATE, 'utf-8');
    const links = [...homepageContent.matchAll(/<gmd-button[^>]*\slink="([^"]+)"/g)].map(match => match[1]);
    expect(links.length).toBeGreaterThan(0);

    const harness = await RouterTestingHarness.create();
    const router = TestBed.inject(Router);

    const linksToNotFound: string[] = [];
    for (const link of links) {
      await harness.navigateByUrl(link);
      if (deepestRoute(router.routerState.snapshot.root).routeConfig?.path === '**') {
        linksToNotFound.push(link);
      }
    }

    expect(linksToNotFound).toEqual([]);
  }, 15000);

  describe('/guides', () => {
    it('should open the "Guides" section of the documentation', async () => {
      configureRoutes([DOCS_LINK, GUIDES_FOLDER]);
      const harness = await RouterTestingHarness.create();

      await harness.navigateByUrl('/guides');

      expect(TestBed.inject(Router).url).toEqual('/documentation/guides-folder');
    });

    it('should show "Page not found" when the portal has no "Guides" section', async () => {
      configureRoutes([DOCS_LINK]);
      const harness = await RouterTestingHarness.create();

      await harness.navigateByUrl('/guides');

      expect(TestBed.inject(Router).url).toEqual('/404');
    });
  });
});
