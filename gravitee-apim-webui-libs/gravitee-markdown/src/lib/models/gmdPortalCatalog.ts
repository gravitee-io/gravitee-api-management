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
import { Observable } from 'rxjs';

export type GmdCatalogItemType = 'API' | 'API_PRODUCT';

export interface GmdCatalogItem {
  type: GmdCatalogItemType;
  id: string;
  name: string;
  version?: string;
  description?: string;
  pictureUrl?: string;
  labels?: string[];
  ownerName?: string;
  status?: string;
  typeLabel?: string;
  isMcp?: boolean;
  rootId: string;
  navItemId: string;
  categoryIds?: string[];
}

export interface GmdCatalogSearchParams {
  page: number;
  size: number;
  query?: string;
  categoryId?: string;
}

export interface GmdCatalogSearchResult {
  items: GmdCatalogItem[];
  page: number;
  size: number;
  total: number;
  totalPages: number;
}

export interface GmdCatalogCategory {
  id: string;
  title: string;
  description?: string;
}

export type GmdCatalogViewMode = 'tiles' | 'list';

export interface GmdCatalogRouteQuery {
  categoryId?: string | null;
  query?: string | null;
  /** Comma-separated API type filters (`?apiTypes=HTTP,LLM`). */
  apiTypes?: string | null;
  /** Catalog display mode (`?view=tiles|list`). */
  view?: string | null;
}

/**
 * Host-app adapter for data-bound catalog GMD components.
 * Portal (and console preview) provide this token; Storybook can supply a mock.
 */
export interface GmdPortalCatalog {
  searchCatalogItems(params: GmdCatalogSearchParams): Observable<GmdCatalogSearchResult>;
  getCatalogItem(apiId: string): Observable<GmdCatalogItem | null>;
  getCategories(): Observable<GmdCatalogCategory[]>;
  navigateToItem(item: GmdCatalogItem): void;
  navigateToCategory?(categoryId: string | null): void;
  /** Update `?apiTypes=` (comma-separated canonical tokens, or null to clear). */
  navigateToApiTypes?(apiTypes: string | null): void;
  /** Update `?view=` (`tiles` | `list`). */
  navigateToView?(view: GmdCatalogViewMode): void;
  /** Optional live catalog URL filters (`?category=` / `?query=` / `?apiTypes=` / `?view=`). */
  routeQuery$?: Observable<GmdCatalogRouteQuery>;
}
