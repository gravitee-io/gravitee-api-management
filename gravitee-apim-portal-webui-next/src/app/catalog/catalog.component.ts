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
import { GraviteeMarkdownViewerModule } from '@gravitee/gravitee-markdown';

import { Component, computed, inject } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute } from '@angular/router';
import { map, startWith } from 'rxjs';

import { ConfigService } from '../../services/config.service';
import { resolveCatalogPageContent } from '../../services/gmd-portal-catalog.provider';

@Component({
  selector: 'app-catalog',
  standalone: true,
  imports: [GraviteeMarkdownViewerModule],
  templateUrl: './catalog.component.html',
  styleUrl: './catalog.component.scss',
})
export class CatalogComponent {
  private readonly configService = inject(ConfigService);
  private readonly route = inject(ActivatedRoute);

  /** Keep shell reactive when filters/view change so nested GMD widgets stay in sync. */
  private readonly routeQuery = toSignal(
    this.route.queryParamMap.pipe(
      map(params => ({
        category: params.get('category'),
        query: params.get('query'),
        apiTypes: params.get('apiTypes'),
        view: params.get('view'),
      })),
    ),
    {
      initialValue: {
        category: null as string | null,
        query: null as string | null,
        apiTypes: null as string | null,
        view: null as string | null,
      },
    },
  );

  /**
   * Reload portal configuration when Catalog opens so Console catalog edits
   * (portalNext.catalog.pageContent) are picked up without a full app restart.
   */
  private readonly catalogConfig = toSignal(
    this.configService.loadConfiguration().pipe(
      map(configuration => configuration.portalNext?.catalog),
      startWith(this.configService.configuration.portalNext?.catalog),
    ),
  );

  readonly pageContent = computed(() => {
    // Touch route query so template re-checks when filters change.
    this.routeQuery();
    return resolveCatalogPageContent(this.catalogConfig());
  });
}
