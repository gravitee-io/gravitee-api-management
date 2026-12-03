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
import { inject, Provider } from '@angular/core';
import { ActivatedRoute, Router } from '@angular/router';
import {
  GMD_PORTAL_CATALOG,
  GmdCatalogItem,
  GmdCatalogSearchParams,
  GmdCatalogSearchResult,
  GmdCatalogViewMode,
  GmdPortalCatalog,
} from '@gravitee/gravitee-markdown';
import { map, Observable } from 'rxjs';

import { PortalCategoriesService } from './portal-categories.service';
import { PortalNavigationItemsService } from './portal-navigation-items.service';
import { PortalCatalogSearchItem } from '../entities/portal-navigation/portal-catalog-search';

function mapCatalogItem(item: PortalCatalogSearchItem): GmdCatalogItem {
  if (item.type === 'API') {
    return {
      type: 'API',
      id: item.id,
      name: item.name,
      version: item.version,
      description: item.description,
      pictureUrl: item._links?.picture,
      labels: item.labels,
      ownerName: item.ownerName,
      status: item.running === undefined ? undefined : item.running ? 'Running' : 'Not running',
      typeLabel: item.apiType,
      isMcp: !!item.mcp,
      rootId: item.rootId,
      navItemId: item.navItemId,
      categoryIds: item.categoryIds,
    };
  }

  return {
    type: 'API_PRODUCT',
    id: item.id,
    name: item.name,
    version: item.version,
    description: item.description,
    rootId: item.rootId,
    navItemId: item.navItemId,
    categoryIds: item.categoryIds,
  };
}

function mapSearchResult(
  items: PortalCatalogSearchItem[],
  metadata?: { pagination?: { current_page: number; size: number; total: number; total_pages: number } },
  fallback?: GmdCatalogSearchParams,
): GmdCatalogSearchResult {
  return {
    items: items.map(mapCatalogItem),
    page: metadata?.pagination?.current_page ?? fallback?.page ?? 1,
    size: metadata?.pagination?.size ?? fallback?.size ?? items.length,
    total: metadata?.pagination?.total ?? items.length,
    totalPages: metadata?.pagination?.total_pages ?? 1,
  };
}

export function createPortalGmdCatalogAdapter(): GmdPortalCatalog {
  const portalNavigationItemsService = inject(PortalNavigationItemsService);
  const portalCategoriesService = inject(PortalCategoriesService);
  const router = inject(Router);
  const route = inject(ActivatedRoute);

  return {
    searchCatalogItems(params: GmdCatalogSearchParams): Observable<GmdCatalogSearchResult> {
      return portalNavigationItemsService
        .searchCatalogItems(params.page, params.query ?? '', params.size, params.categoryId)
        .pipe(map(response => mapSearchResult(response.data ?? [], response.metadata, params)));
    },

    getCatalogItem(apiId: string): Observable<GmdCatalogItem | null> {
      return portalNavigationItemsService.searchCatalogItems(1, apiId, 50).pipe(
        map(response => {
          const match = (response.data ?? []).find(item => item.id === apiId);
          return match ? mapCatalogItem(match) : null;
        }),
      );
    },

    getCategories() {
      return portalCategoriesService.getCategories().pipe(
        map(categories =>
          categories.map(category => ({
            id: category.id,
            title: category.title,
            description: category.description,
          })),
        ),
      );
    },

    navigateToItem(item: GmdCatalogItem): void {
      router.navigate(['/documentation', item.rootId], { queryParams: { selectedId: item.navItemId } });
    },

    navigateToCategory(categoryId: string | null): void {
      router.navigate(['/catalog'], {
        queryParams: { category: categoryId, query: null, page: null },
        queryParamsHandling: 'merge',
      });
    },

    navigateToApiTypes(apiTypes: string | null): void {
      router.navigate(['/catalog'], {
        queryParams: { apiTypes, page: null },
        queryParamsHandling: 'merge',
      });
    },

    navigateToView(view: GmdCatalogViewMode): void {
      router.navigate(['/catalog'], {
        queryParams: { view, page: null },
        queryParamsHandling: 'merge',
      });
    },

    routeQuery$: route.queryParamMap.pipe(
      map(params => ({
        categoryId: params.get('category'),
        query: params.get('query'),
        apiTypes: params.get('apiTypes'),
        view: params.get('view'),
      })),
    ),
  };
}

export const providePortalGmdCatalog = (): Provider => ({
  provide: GMD_PORTAL_CATALOG,
  useFactory: createPortalGmdCatalogAdapter,
});

export const DEFAULT_CATALOG_PAGE_CONTENT = `<gmd-md>
## Explore the catalog
Browse published APIs and API Products. Filter by category, then open an item to view documentation.
</gmd-md>

<gmd-category-list showAll="true" />

<gmd-api-type-filter showAll="true" layout="chips" />

<gmd-api-catalog pageSize="20" columns="3" showViewToggle="true" />
`;

export function resolveCatalogPageContent(catalog?: { pageContent?: string } | null): string {
  return catalog?.pageContent?.trim() || DEFAULT_CATALOG_PAGE_CONTENT;
}
