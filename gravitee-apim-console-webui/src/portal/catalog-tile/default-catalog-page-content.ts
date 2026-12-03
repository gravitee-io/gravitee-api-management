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

export const DEFAULT_CATALOG_PAGE_CONTENT = `<gmd-md>
## Explore the catalog
Browse published APIs and API Products. Filter by category, then open an item to view documentation.
</gmd-md>

<gmd-category-list showAll="true" />

<gmd-api-catalog pageSize="20" columns="3" />
`;

/**
 * Prefer saved pageContent; otherwise migrate legacy top/bottom settings into a GMD page.
 */
export function resolveCatalogPageContentForEditor(catalog: {
  pageContent?: string;
  topContent?: string;
  bottomContent?: string;
  categoryFilter?: { enabled?: boolean };
  cardsView?: { enabled?: boolean };
  listView?: { enabled?: boolean };
  defaultDisplayMode?: string;
} | null | undefined): string {
  const existing = catalog?.pageContent?.trim();
  if (existing) {
    return existing;
  }

  const parts: string[] = [];
  if (catalog?.topContent?.trim()) {
    parts.push(catalog.topContent.trim());
  }

  if (catalog?.categoryFilter?.enabled !== false) {
    parts.push('<gmd-category-list showAll="true" />');
  }

  const showList = catalog?.listView?.enabled !== false;
  const showCards = catalog?.cardsView?.enabled !== false;
  const columns = catalog?.defaultDisplayMode === 'list' && showList && !showCards ? 1 : 3;
  parts.push(`<gmd-api-catalog pageSize="20" columns="${columns}" />`);

  if (catalog?.bottomContent?.trim()) {
    parts.push(catalog.bottomContent.trim());
  }

  return parts.join('\n\n') || DEFAULT_CATALOG_PAGE_CONTENT;
}
