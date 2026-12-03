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

/** Canonical column keys for `gmd-api-catalog` list/table view. */
export type GmdApiCatalogListColumnId =
  | 'picture'
  | 'name'
  | 'version'
  | 'description'
  | 'type'
  | 'owner'
  | 'status'
  | 'labels'
  | 'mcp';

export interface GmdApiCatalogListColumn {
  id: GmdApiCatalogListColumnId;
  label: string;
}

export const GMD_API_CATALOG_LIST_COLUMNS: readonly GmdApiCatalogListColumn[] = [
  { id: 'picture', label: '' },
  { id: 'name', label: 'Name' },
  { id: 'version', label: 'Version' },
  { id: 'description', label: 'Description' },
  { id: 'type', label: 'Type' },
  { id: 'owner', label: 'Owner' },
  { id: 'status', label: 'Status' },
  { id: 'labels', label: 'Labels' },
  { id: 'mcp', label: 'MCP' },
] as const;

const DEFAULT_LIST_COLUMNS: GmdApiCatalogListColumnId[] = ['name', 'version', 'type', 'description'];

const ALIASES: Record<string, GmdApiCatalogListColumnId> = {
  picture: 'picture',
  image: 'picture',
  avatar: 'picture',
  name: 'name',
  title: 'name',
  version: 'version',
  description: 'description',
  desc: 'description',
  type: 'type',
  apitype: 'type',
  owner: 'owner',
  ownername: 'owner',
  status: 'status',
  labels: 'labels',
  mcp: 'mcp',
};

/**
 * Parse a comma-separated `listColumns` attribute into ordered column definitions.
 * Unknown tokens are ignored. Empty/missing values fall back to the default set.
 */
export function parseApiCatalogListColumns(raw: string | null | undefined): GmdApiCatalogListColumn[] {
  const ids: GmdApiCatalogListColumnId[] = [];
  const seen = new Set<GmdApiCatalogListColumnId>();

  if (raw?.trim()) {
    for (const part of raw.split(',')) {
      const key = part.trim().toLowerCase().replace(/[\s_-]+/g, '');
      const mapped = ALIASES[key];
      if (mapped && !seen.has(mapped)) {
        seen.add(mapped);
        ids.push(mapped);
      }
    }
  }

  const resolved = ids.length ? ids : DEFAULT_LIST_COLUMNS;
  return resolved.map(id => GMD_API_CATALOG_LIST_COLUMNS.find(column => column.id === id)!);
}

export function getApiCatalogListCellValue(item: GmdCatalogItem, columnId: GmdApiCatalogListColumnId): string {
  switch (columnId) {
    case 'picture':
      return item.pictureUrl?.trim() || '';
    case 'name':
      return item.name;
    case 'version':
      return item.version?.trim() || '';
    case 'description':
      return item.description?.trim() || '';
    case 'type':
      return (item.typeLabel ?? item.type)?.trim() || '';
    case 'owner':
      return item.ownerName?.trim() || '';
    case 'status':
      return item.status?.trim() || '';
    case 'labels':
      return (item.labels ?? []).filter(Boolean).join(', ');
    case 'mcp':
      return item.isMcp ? 'Yes' : '';
    default:
      return '';
  }
}
