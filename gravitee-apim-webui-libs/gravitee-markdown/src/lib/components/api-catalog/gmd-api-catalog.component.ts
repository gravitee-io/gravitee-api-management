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
import { Component, computed, effect, inject, input, signal } from '@angular/core';
import { rxResource, toSignal } from '@angular/core/rxjs-interop';
import { of, startWith } from 'rxjs';

import {
  getApiCatalogListCellValue,
  GmdApiCatalogListColumnId,
  parseApiCatalogListColumns,
} from './gmd-api-catalog-list-columns';
import { filterCatalogItemsByApiTypes, parseApiTypeFilters } from './gmd-api-type-filter';
import { GmdCatalogTileContentComponent } from './gmd-catalog-tile-content.component';
import { GMD_PORTAL_CATALOG } from '../catalog/gmd-portal-catalog.tokens';
import { GmdCatalogItem, GmdCatalogRouteQuery, GmdCatalogSearchResult, GmdCatalogViewMode } from '../../models/gmdPortalCatalog';

/** When apiTypes is set, over-fetch then paginate/filter client-side (portal search has no type filter). */
const FILTERED_FETCH_SIZE = 200;

/** Compact default custom-tile example (picture + name + description). */
export const DEFAULT_API_CATALOG_CARD_TEMPLATE = `<gmd-md>
![{#api.name}]({#api.picture})

**{#api.name}**

{#api.description}
</gmd-md>`;

function toPositiveInt(value: string | number | undefined, fallback: number): number {
  const parsed = typeof value === 'number' ? value : Number(value);
  return Number.isFinite(parsed) && parsed > 0 ? Math.floor(parsed) : fallback;
}

function parseViewMode(raw: string | null | undefined): GmdCatalogViewMode | null {
  const value = raw?.trim().toLowerCase();
  if (value === 'list' || value === 'tiles') {
    return value;
  }
  return null;
}

function parseBooleanAttr(value: string | boolean | undefined, defaultValue: boolean): boolean {
  if (typeof value === 'boolean') {
    return value;
  }
  if (value == null || value === '') {
    return defaultValue;
  }
  return value.toLowerCase() !== 'false';
}

@Component({
  selector: 'gmd-api-catalog',
  standalone: true,
  imports: [GmdCatalogTileContentComponent],
  templateUrl: './gmd-api-catalog.component.html',
  styleUrl: './gmd-api-catalog.component.scss',
  host: {
    '[attr.data-view]': 'viewMode()',
    '[class.gmd-api-catalog-host--with-view-toggle]': 'viewToggleVisible()',
  },
})
export class GmdApiCatalogComponent {
  private readonly catalog = inject(GMD_PORTAL_CATALOG, { optional: true });

  query = input<string | undefined>();
  categoryId = input<string | undefined>();
  pageSize = input<string | number | undefined>('8');
  columns = input<string | number | undefined>('3');
  /**
   * Comma-separated API type filters: HTTP (PROXY), LLM (LLM_PROXY), MCP (MCP_PROXY or MCP-enabled).
   * Example: apiTypes="HTTP,LLM" or apiTypes="MCP"
   * Falls back to route `?apiTypes=` when omitted (driven by `gmd-api-type-filter`).
   */
  apiTypes = input<string | undefined>();
  /**
   * Catalog display mode: `tiles` (default grid) or `list` (tabular table).
   * Falls back to route `?view=` when omitted.
   */
  view = input<string | undefined>();
  /**
   * Comma-separated table columns for list view.
   * Supported: picture, name, version, description, type, owner, status, labels, mcp.
   * Example: listColumns="name,version,type,owner"
   * Default: name,version,type,description
   */
  listColumns = input<string | undefined>();
  /** When true, show a Tiles / List toggle above the results. */
  showViewToggle = input<string | boolean | undefined>('false');
  /**
   * Optional GMD/Markdown template for each tile. Supports EL placeholders such as
   * `{#api.name}`, `{#api.picture}`, `{#api.description}`, `{#api.version}`, `{#api.type}`, `{#api.owner}`.
   */
  cardTemplate = input<string | undefined>();

  protected readonly page = signal(1);
  /** Local view override when the host adapter has no `navigateToView` (editor preview). */
  private readonly localView = signal<GmdCatalogViewMode | null>(null);

  private readonly routeQuery = toSignal(
    this.catalog?.routeQuery$?.pipe(startWith({} as GmdCatalogRouteQuery)) ?? of({} as GmdCatalogRouteQuery),
    { initialValue: {} as GmdCatalogRouteQuery },
  );

  private readonly effectiveQuery = computed(() => this.query()?.trim() || this.routeQuery().query?.trim() || undefined);
  private readonly effectiveCategoryId = computed(
    () => this.categoryId()?.trim() || this.routeQuery().categoryId?.trim() || undefined,
  );
  private readonly effectiveApiTypes = computed(
    () => this.apiTypes()?.trim() || this.routeQuery().apiTypes?.trim() || undefined,
  );
  private readonly apiTypeFilters = computed(() => parseApiTypeFilters(this.effectiveApiTypes()));
  private readonly clientSidePaging = computed(() => this.apiTypeFilters().length > 0);
  private readonly pageSizeValue = computed(() => toPositiveInt(this.pageSize(), 8));
  protected readonly customCardTemplate = computed(() => this.cardTemplate()?.trim() || '');
  protected readonly useCustomCardTemplate = computed(() => !!this.customCardTemplate());
  protected readonly viewToggleVisible = computed(() => parseBooleanAttr(this.showViewToggle(), false));
  protected readonly viewMode = computed<GmdCatalogViewMode>(() => {
    return this.localView() ?? parseViewMode(this.view()) ?? parseViewMode(this.routeQuery().view) ?? 'tiles';
  });
  protected readonly tableColumns = computed(() => parseApiCatalogListColumns(this.listColumns()));
  protected readonly isListView = computed(() => this.viewMode() === 'list');

  private readonly resetPageOnFilters = effect(() => {
    this.effectiveQuery();
    this.effectiveCategoryId();
    this.pageSize();
    this.effectiveApiTypes();
    this.page.set(1);
  });

  protected readonly catalogResource = rxResource<
    GmdCatalogSearchResult | null,
    { page: number; size: number; query?: string; categoryId?: string } | null
  >({
    params: () => {
      if (!this.catalog) {
        return null;
      }
      const filtered = this.clientSidePaging();
      return {
        page: filtered ? 1 : this.page(),
        size: filtered ? FILTERED_FETCH_SIZE : this.pageSizeValue(),
        query: this.effectiveQuery(),
        categoryId: this.effectiveCategoryId(),
      };
    },
    stream: ({ params }) => (params && this.catalog ? this.catalog.searchCatalogItems(params) : of(null)),
  });

  protected readonly result = computed(() => this.catalogResource.value());

  private readonly filteredItems = computed(() =>
    filterCatalogItemsByApiTypes(this.result()?.items ?? [], this.apiTypeFilters()),
  );

  protected readonly items = computed(() => {
    const filtered = this.filteredItems();
    if (!this.clientSidePaging()) {
      return filtered;
    }
    const size = this.pageSizeValue();
    const start = (this.page() - 1) * size;
    return filtered.slice(start, start + size);
  });

  protected readonly isLoading = computed(() => this.catalogResource.isLoading());
  protected readonly hasError = computed(() => !!this.catalogResource.error());
  protected readonly totalPages = computed(() => {
    if (this.clientSidePaging()) {
      return Math.max(1, Math.ceil(this.filteredItems().length / this.pageSizeValue()) || 1);
    }
    return this.result()?.totalPages ?? 0;
  });
  protected readonly canGoPrevious = computed(() => this.page() > 1);
  protected readonly canGoNext = computed(() => this.page() < this.totalPages());
  protected readonly gridColumns = computed(() => {
    if (this.viewMode() === 'list') {
      return 1;
    }
    return toPositiveInt(this.columns(), 3);
  });
  protected readonly placeholderMessage = computed(() => {
    if (!this.catalog) {
      return 'Catalog data is unavailable in this preview.';
    }
    if (this.hasError()) {
      return 'Unable to load catalog items.';
    }
    if (!this.isLoading() && this.items().length === 0) {
      return 'No catalog items match this query.';
    }
    return '';
  });

  previousPage(): void {
    if (this.canGoPrevious()) {
      this.page.update(current => current - 1);
    }
  }

  nextPage(): void {
    if (this.canGoNext()) {
      this.page.update(current => current + 1);
    }
  }

  onSelect(item: GmdCatalogItem): void {
    this.catalog?.navigateToItem(item);
  }

  setView(view: GmdCatalogViewMode): void {
    if (this.catalog?.navigateToView) {
      this.localView.set(null);
      this.catalog.navigateToView(view);
      return;
    }
    this.localView.set(view);
  }

  cellValue(item: GmdCatalogItem, columnId: GmdApiCatalogListColumnId): string {
    return getApiCatalogListCellValue(item, columnId);
  }

  onRowKeydown(event: KeyboardEvent, item: GmdCatalogItem): void {
    if (event.key === 'Enter' || event.key === ' ') {
      event.preventDefault();
      this.onSelect(item);
    }
  }
}
