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
import { Component, computed, inject, input } from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';
import { of } from 'rxjs';

import { GMD_PORTAL_CATALOG } from '../catalog/gmd-portal-catalog.tokens';
import { GmdCatalogItem } from '../../models/gmdPortalCatalog';

@Component({
  selector: 'gmd-api-card',
  standalone: true,
  templateUrl: './gmd-api-card.component.html',
  styleUrl: './gmd-api-card.component.scss',
})
export class GmdApiCardComponent {
  private readonly catalog = inject(GMD_PORTAL_CATALOG, { optional: true });

  /** Catalog item / API id to load and display. */
  apiId = input<string | undefined>();

  protected readonly itemResource = rxResource<GmdCatalogItem | null, string | null>({
    params: () => {
      const apiId = this.apiId()?.trim();
      return apiId && this.catalog ? apiId : null;
    },
    stream: ({ params }) => (params && this.catalog ? this.catalog.getCatalogItem(params) : of(null)),
  });

  protected readonly item = computed(() => this.itemResource.value() ?? null);
  protected readonly isLoading = computed(() => this.itemResource.isLoading());
  protected readonly hasError = computed(() => !!this.itemResource.error());
  protected readonly placeholderMessage = computed(() => {
    if (!this.catalog) {
      return 'Catalog data is unavailable in this preview.';
    }
    if (!this.apiId()?.trim()) {
      return 'Provide an apiId to load a catalog item.';
    }
    if (this.hasError()) {
      return 'Unable to load this catalog item.';
    }
    if (!this.isLoading() && !this.item()) {
      return 'No catalog item found for this apiId.';
    }
    return '';
  });

  onSelect(): void {
    const item = this.item();
    if (item && this.catalog) {
      this.catalog.navigateToItem(item);
    }
  }
}
