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
import { GmdCatalogItem } from '../../models/gmdPortalCatalog';

/** Canonical filter tokens used by `gmd-api-catalog` `apiTypes` / `gmd-api-type-filter`. */
export type GmdApiTypeFilter = 'HTTP' | 'LLM' | 'MCP';

export interface GmdApiTypeOption {
  id: GmdApiTypeFilter;
  label: string;
}

/** Default options shown by `gmd-api-type-filter` when `types` is omitted. */
export const GMD_API_TYPE_OPTIONS: readonly GmdApiTypeOption[] = [
  { id: 'HTTP', label: 'HTTP' },
  { id: 'LLM', label: 'LLM' },
  { id: 'MCP', label: 'MCP' },
] as const;

const ALIASES: Record<string, GmdApiTypeFilter> = {
  http: 'HTTP',
  proxy: 'HTTP',
  llm: 'LLM',
  llm_proxy: 'LLM',
  mcp: 'MCP',
  mcp_proxy: 'MCP',
};

/**
 * Parse a comma-separated `apiTypes` attribute into canonical filters.
 * Unknown tokens are ignored.
 */
export function parseApiTypeFilters(raw: string | null | undefined): GmdApiTypeFilter[] {
  if (!raw?.trim()) {
    return [];
  }

  const seen = new Set<GmdApiTypeFilter>();
  for (const part of raw.split(',')) {
    const key = part.trim().toLowerCase().replace(/[\s-]+/g, '_');
    const mapped = ALIASES[key];
    if (mapped) {
      seen.add(mapped);
    }
  }
  return [...seen];
}

export function matchesApiTypeFilter(item: GmdCatalogItem, filters: GmdApiTypeFilter[]): boolean {
  if (!filters.length) {
    return true;
  }
  // API products have no gateway type — exclude when a type filter is active.
  if (item.type !== 'API') {
    return false;
  }

  const typeLabel = (item.typeLabel ?? '').trim().toUpperCase();

  return filters.some(filter => {
    switch (filter) {
      case 'HTTP':
        return typeLabel === 'PROXY';
      case 'LLM':
        return typeLabel === 'LLM_PROXY';
      case 'MCP':
        return typeLabel === 'MCP_PROXY' || !!item.isMcp;
      default:
        return false;
    }
  });
}

export function filterCatalogItemsByApiTypes(items: GmdCatalogItem[], filters: GmdApiTypeFilter[]): GmdCatalogItem[] {
  if (!filters.length) {
    return items;
  }
  return items.filter(item => matchesApiTypeFilter(item, filters));
}
