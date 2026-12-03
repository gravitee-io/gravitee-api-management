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
import { getApiCatalogListCellValue, parseApiCatalogListColumns } from './gmd-api-catalog-list-columns';
import { GmdCatalogItem } from '../../models/gmdPortalCatalog';

describe('gmd-api-catalog-list-columns', () => {
  it('should default to name, version, type, description', () => {
    expect(parseApiCatalogListColumns(undefined).map(column => column.id)).toEqual([
      'name',
      'version',
      'type',
      'description',
    ]);
  });

  it('should parse and de-duplicate configured columns', () => {
    expect(parseApiCatalogListColumns('picture, name, Name, owner, mcp').map(column => column.id)).toEqual([
      'picture',
      'name',
      'owner',
      'mcp',
    ]);
  });

  it('should ignore unknown column tokens', () => {
    expect(parseApiCatalogListColumns('name,foo,status').map(column => column.id)).toEqual(['name', 'status']);
  });

  it('should resolve cell values from catalog items', () => {
    const item: GmdCatalogItem = {
      type: 'API',
      id: 'api-1',
      name: 'Weather',
      version: '1.0',
      description: 'Forecasts',
      typeLabel: 'PROXY',
      ownerName: 'Alice',
      status: 'Running',
      labels: ['public', 'demo'],
      isMcp: true,
      rootId: 'root',
      navItemId: 'nav',
    };

    expect(getApiCatalogListCellValue(item, 'name')).toBe('Weather');
    expect(getApiCatalogListCellValue(item, 'type')).toBe('PROXY');
    expect(getApiCatalogListCellValue(item, 'labels')).toBe('public, demo');
    expect(getApiCatalogListCellValue(item, 'mcp')).toBe('Yes');
  });
});
