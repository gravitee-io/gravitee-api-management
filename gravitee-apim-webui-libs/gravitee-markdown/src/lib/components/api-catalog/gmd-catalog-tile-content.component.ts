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
import { Component, effect, input, signal, ViewEncapsulation } from '@angular/core';
import DOMPurify from 'dompurify';
import { marked } from 'marked';
import { DynamicHooksComponent, HookParserEntry } from 'ngx-dynamic-hooks';

import { catalogCardTemplateAllowedTags, catalogCardTemplateParsers } from './gmd-catalog-card-template.parsers';
import { GmdCatalogItem } from '../../models/gmdPortalCatalog';
import { ElContext, resolveElExpressions } from '../../services/el-resolver';

/** Local allowlist — avoid importing component-attribute-selectors (circular with api-catalog). */
const CARD_TEMPLATE_ALLOWED_ATTRS = [
  'backgroundColor',
  'textColor',
  'columns',
  'columnTemplate',
  'appearance',
  'link',
  'target',
  'src',
  'alt',
  'href',
  'class',
  'style',
];

/** Letter avatar used when an API has no picture (or the picture URL fails to load). */
export function generatedCatalogPicture(label: string, size = 48): string {
  const letter = escapeXml((label.trim().charAt(0) || '?').toUpperCase());
  const svg =
    `<svg xmlns="http://www.w3.org/2000/svg" width="${size}" height="${size}" viewBox="0 0 ${size} ${size}">` +
    `<rect width="100%" height="100%" rx="8" fill="#E8EAED"/>` +
    `<text x="50%" y="54%" dominant-baseline="middle" text-anchor="middle" ` +
    `font-family="system-ui,sans-serif" font-size="${Math.floor(size * 0.45)}" font-weight="700" fill="#5F6368">${letter}</text>` +
    `</svg>`;
  return `data:image/svg+xml;base64,${globalThis.btoa(svg)}`;
}

function escapeXml(value: string): string {
  return value.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;').replace(/"/g, '&quot;');
}

export function toCatalogApiElContext(item: GmdCatalogItem, pictureOverride?: string): ElContext {
  const picture =
    pictureOverride?.trim() ||
    item.pictureUrl?.trim() ||
    generatedCatalogPicture(`${item.name} ${item.version ?? ''}`);

  return {
    api: {
      name: item.name,
      version: item.version,
      description: item.description,
      picture,
      type: item.typeLabel ?? item.type,
      status: item.status,
      owner: item.ownerName,
      mcp: item.isMcp,
      labels: item.labels,
    },
  };
}

@Component({
  selector: 'gmd-catalog-tile-content',
  standalone: true,
  imports: [DynamicHooksComponent],
  encapsulation: ViewEncapsulation.ShadowDom,
  template: `<ngx-dynamic-hooks [content]="renderedContent" [parsers]="parsers" [options]="{ sanitize: false }" />`,
  styles: [
    `
      :host {
        display: block;
      }

      img {
        display: inline-block;
        width: 48px;
        height: 48px;
        margin: 0 8px 8px 0;
        vertical-align: middle;
        border-radius: 8px;
        object-fit: cover;
      }
    `,
  ],
})
export class GmdCatalogTileContentComponent {
  template = input.required<string>();
  item = input.required<GmdCatalogItem>();

  parsers: HookParserEntry[] = catalogCardTemplateParsers;
  renderedContent = '';

  /** Resolved picture URL for `{#api.picture}` (real URL or generated fallback). */
  private readonly resolvedPicture = signal('');

  constructor() {
    effect(onCleanup => {
      const item = this.item();
      const fallback = generatedCatalogPicture(`${item.name} ${item.version ?? ''}`);
      const url = item.pictureUrl?.trim();

      if (!url) {
        this.resolvedPicture.set(fallback);
        return;
      }

      this.resolvedPicture.set(url);
      const img = new Image();
      let cancelled = false;
      img.onerror = () => {
        if (!cancelled) {
          this.resolvedPicture.set(fallback);
        }
      };
      img.src = url;
      onCleanup(() => {
        cancelled = true;
      });
    });

    effect(() => {
      const resolved = resolveElExpressions(
        this.template(),
        toCatalogApiElContext(this.item(), this.resolvedPicture()),
      ).trim();
      // Use marked directly (not GraviteeMarkdownRendererService) to avoid a circular
      // import through component-name-selectors → gmd-api-catalog.
      const parsedContent = marked.parse(resolved, { async: false, breaks: true, gfm: true }) as string;
      const document = new DOMParser().parseFromString(parsedContent, 'text/html');
      this.renderedContent = DOMPurify.sanitize(document.body.outerHTML, {
        ADD_TAGS: catalogCardTemplateAllowedTags,
        ADD_ATTR: CARD_TEMPLATE_ALLOWED_ATTRS,
      });
    });
  }
}
