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
import { toSignal } from '@angular/core/rxjs-interop';
import { of, startWith } from 'rxjs';

import { GMD_API_TYPE_OPTIONS, GmdApiTypeFilter, parseApiTypeFilters } from '../api-catalog/gmd-api-type-filter';
import {
  GmdFilterLayout,
  GmdFilterOrientation,
  parseBooleanAttr,
  parseFilterLayout,
  parseFilterOrientation,
} from '../catalog/gmd-filter-presentation';
import { GMD_PORTAL_CATALOG } from '../catalog/gmd-portal-catalog.tokens';
import { GmdCatalogRouteQuery } from '../../models/gmdPortalCatalog';

/** @deprecated Use `GmdFilterLayout`; `sidebar` remains accepted as an alias of `list`. */
export type GmdApiTypeFilterLayout = 'chips' | 'dropdown' | 'sidebar' | 'list';

@Component({
  selector: 'gmd-api-type-filter',
  standalone: true,
  templateUrl: './gmd-api-type-filter.component.html',
  styleUrl: './gmd-api-type-filter.component.scss',
  host: {
    '[attr.data-layout]': 'layoutMode()',
    '[attr.data-orientation]': 'orientationMode()',
    '[attr.data-collapsed]': 'isCollapsed() ? "true" : "false"',
    '[class.gmd-api-type-filter-host--chips]': 'layoutMode() === "chips"',
    '[class.gmd-api-type-filter-host--dropdown]': 'layoutMode() === "dropdown"',
    '[class.gmd-api-type-filter-host--list]': 'layoutMode() === "list"',
    '[class.gmd-api-type-filter-host--sidebar]': 'layoutMode() === "list"',
    '[class.gmd-api-type-filter-host--horizontal]': 'orientationMode() === "horizontal"',
    '[class.gmd-api-type-filter-host--vertical]': 'orientationMode() === "vertical"',
  },
})
export class GmdApiTypeFilterComponent {
  private readonly catalog = inject(GMD_PORTAL_CATALOG, { optional: true });

  /** Optional currently selected type (highlight only). Falls back to route query. */
  selected = input<string | undefined>();
  /**
   * Comma-separated allowlist of types to display as options.
   * Example: types="HTTP,LLM" hides MCP. Defaults to HTTP, LLM, MCP.
   */
  types = input<string | undefined>();
  /** When true, include an "All" option that clears the type filter. */
  showAll = input<string | boolean | undefined>('true');
  /**
   * How API types are presented:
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
  label = input<string | undefined>('API type');

  private readonly collapsedOverride = signal<boolean | null>(null);

  private readonly routeQuery = toSignal(
    this.catalog?.routeQuery$?.pipe(startWith({} as GmdCatalogRouteQuery)) ?? of({} as GmdCatalogRouteQuery),
    { initialValue: {} as GmdCatalogRouteQuery },
  );

  protected readonly availableOptions = computed(() => {
    const allowlist = parseApiTypeFilters(this.types());
    if (!allowlist.length) {
      return [...GMD_API_TYPE_OPTIONS];
    }
    const allowed = new Set<GmdApiTypeFilter>(allowlist);
    return GMD_API_TYPE_OPTIONS.filter(option => allowed.has(option.id));
  });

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
  protected readonly dropdownLabel = computed(() => this.label()?.trim() || 'API type');

  protected readonly selectedId = computed(() => {
    const fromInput = parseApiTypeFilters(this.selected())[0];
    const fromRoute = parseApiTypeFilters(this.routeQuery().apiTypes)[0];
    return fromInput ?? fromRoute ?? null;
  });

  protected readonly selectedLabel = computed(() => {
    const id = this.selectedId();
    if (!id) {
      return this.shouldShowAll() ? 'All' : this.dropdownLabel();
    }
    return this.availableOptions().find(option => option.id === id)?.label || id;
  });

  protected readonly placeholderMessage = computed(() => {
    if (!this.catalog) {
      return 'Catalog data is unavailable in this preview.';
    }
    if (this.availableOptions().length === 0) {
      return 'No API type filters are configured.';
    }
    return '';
  });

  onSelect(apiType: string | null): void {
    this.catalog?.navigateToApiTypes?.(apiType);
  }

  onDropdownChange(event: Event): void {
    const value = (event.target as HTMLSelectElement | null)?.value ?? '';
    this.onSelect(value.trim() ? value : null);
  }

  toggleCollapsed(): void {
    this.collapsedOverride.set(!this.isCollapsed());
  }
}
