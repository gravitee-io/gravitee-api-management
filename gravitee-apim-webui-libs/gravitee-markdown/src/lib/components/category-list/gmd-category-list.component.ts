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
import { Component, computed, inject, input, signal } from '@angular/core';
import { rxResource, toSignal } from '@angular/core/rxjs-interop';
import { of, startWith } from 'rxjs';

import {
  GmdFilterLayout,
  GmdFilterOrientation,
  parseBooleanAttr,
  parseFilterLayout,
  parseFilterOrientation,
} from '../catalog/gmd-filter-presentation';
import { GMD_PORTAL_CATALOG } from '../catalog/gmd-portal-catalog.tokens';
import { GmdCatalogCategory, GmdCatalogRouteQuery } from '../../models/gmdPortalCatalog';

/** @deprecated Use `GmdFilterLayout`; `sidebar` remains accepted as an alias of `list`. */
export type GmdCategoryListLayout = 'chips' | 'dropdown' | 'sidebar' | 'list';

@Component({
  selector: 'gmd-category-list',
  standalone: true,
  templateUrl: './gmd-category-list.component.html',
  styleUrl: './gmd-category-list.component.scss',
  host: {
    '[attr.data-layout]': 'layoutMode()',
    '[attr.data-orientation]': 'orientationMode()',
    '[attr.data-collapsed]': 'isCollapsed() ? "true" : "false"',
    '[class.gmd-category-list-host--chips]': 'layoutMode() === "chips"',
    '[class.gmd-category-list-host--dropdown]': 'layoutMode() === "dropdown"',
    '[class.gmd-category-list-host--list]': 'layoutMode() === "list"',
    '[class.gmd-category-list-host--sidebar]': 'layoutMode() === "list"',
    '[class.gmd-category-list-host--horizontal]': 'orientationMode() === "horizontal"',
    '[class.gmd-category-list-host--vertical]': 'orientationMode() === "vertical"',
  },
})
export class GmdCategoryListComponent {
  private readonly catalog = inject(GMD_PORTAL_CATALOG, { optional: true });

  /** Optional currently selected category id (highlight only). Falls back to route query. */
  selected = input<string | undefined>();
  /** When true, include an "All" option that clears the category filter. */
  showAll = input<string | boolean | undefined>('true');
  /**
   * How categories are presented:
   * - chips (default): pill buttons
   * - dropdown: compact select control
   * - list (alias: sidebar): bordered list panel
   */
  layout = input<string | undefined>('chips');
  /**
   * Item flow for chips/list: `horizontal` or `vertical`.
   * Defaults: chips → horizontal, list → vertical.
   */
  orientation = input<string | undefined>();
  /** When true (list/chips), show a control to expand/collapse the options. */
  collapsible = input<string | boolean | undefined>('false');
  /** Initial collapsed state when `collapsible` is true. */
  collapsed = input<string | boolean | undefined>('false');
  /** Optional label (dropdown, and collapse header for list/chips). */
  label = input<string | undefined>('Category');

  private readonly collapsedOverride = signal<boolean | null>(null);

  private readonly routeQuery = toSignal(
    this.catalog?.routeQuery$?.pipe(startWith({} as GmdCatalogRouteQuery)) ?? of({} as GmdCatalogRouteQuery),
    { initialValue: {} as GmdCatalogRouteQuery },
  );

  protected readonly categoriesResource = rxResource<GmdCatalogCategory[] | null, boolean>({
    params: () => !!this.catalog,
    stream: ({ params }) => (params && this.catalog ? this.catalog.getCategories() : of(null)),
  });

  protected readonly categories = computed(() => this.categoriesResource.value() ?? []);
  protected readonly isLoading = computed(() => this.categoriesResource.isLoading());
  protected readonly hasError = computed(() => !!this.categoriesResource.error());
  protected readonly shouldShowAll = computed(() => parseBooleanAttr(this.showAll(), true));
  protected readonly layoutMode = computed<GmdFilterLayout>(() => parseFilterLayout(this.layout(), 'chips'));
  protected readonly orientationMode = computed<GmdFilterOrientation>(() =>
    parseFilterOrientation(this.orientation(), this.layoutMode()),
  );
  protected readonly isListLayout = computed(() => this.layoutMode() === 'list');
  protected readonly isCollapsible = computed(
    () => this.layoutMode() !== 'dropdown' && parseBooleanAttr(this.collapsible(), false),
  );
  protected readonly isCollapsed = computed(() => {
    if (!this.isCollapsible()) {
      return false;
    }
    return this.collapsedOverride() ?? parseBooleanAttr(this.collapsed(), false);
  });
  protected readonly dropdownLabel = computed(() => this.label()?.trim() || 'Category');
  protected readonly selectedId = computed(
    () => this.selected()?.trim() || this.routeQuery().categoryId?.trim() || null,
  );
  protected readonly selectedLabel = computed(() => {
    const id = this.selectedId();
    if (!id) {
      return this.shouldShowAll() ? 'All' : this.dropdownLabel();
    }
    return this.categories().find(category => category.id === id)?.title || id;
  });
  protected readonly placeholderMessage = computed(() => {
    if (!this.catalog) {
      return 'Catalog data is unavailable in this preview.';
    }
    if (this.hasError()) {
      return 'Unable to load categories.';
    }
    if (!this.isLoading() && this.categories().length === 0) {
      return 'No categories are available.';
    }
    return '';
  });

  onSelect(categoryId: string | null): void {
    this.catalog?.navigateToCategory?.(categoryId);
  }

  onDropdownChange(event: Event): void {
    const value = (event.target as HTMLSelectElement | null)?.value ?? '';
    this.onSelect(value.trim() ? value : null);
  }

  toggleCollapsed(): void {
    this.collapsedOverride.set(!this.isCollapsed());
  }
}
