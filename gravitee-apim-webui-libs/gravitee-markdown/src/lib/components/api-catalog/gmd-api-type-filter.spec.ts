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
import { filterCatalogItemsByApiTypes, matchesApiTypeFilter, parseApiTypeFilters } from './gmd-api-type-filter';
import { GmdCatalogItem } from '../../models/gmdPortalCatalog';

describe('gmd-api-type-filter', () => {
  const httpApi: GmdCatalogItem = {
    type: 'API',
    id: 'http-1',
    name: 'Echo',
    typeLabel: 'PROXY',
    rootId: 'r1',
    navItemId: 'n1',
  };
  const llmApi: GmdCatalogItem = {
    type: 'API',
    id: 'llm-1',
    name: 'Vendor LLM',
    typeLabel: 'LLM_PROXY',
    rootId: 'r2',
    navItemId: 'n2',
  };
  const mcpProxyApi: GmdCatalogItem = {
    type: 'API',
    id: 'mcp-1',
    name: 'MCP Gateway',
    typeLabel: 'MCP_PROXY',
    rootId: 'r3',
    navItemId: 'n3',
  };
  const proxyWithMcp: GmdCatalogItem = {
    type: 'API',
    id: 'mcp-tools',
    name: 'Tools API',
    typeLabel: 'PROXY',
    isMcp: true,
    rootId: 'r4',
    navItemId: 'n4',
  };
  const product: GmdCatalogItem = {
    type: 'API_PRODUCT',
    id: 'prod-1',
    name: 'Bundle',
    rootId: 'r5',
    navItemId: 'n5',
  };

  it('parses friendly and raw aliases', () => {
    expect(parseApiTypeFilters('HTTP, llm, MCP_PROXY')).toEqual(['HTTP', 'LLM', 'MCP']);
    expect(parseApiTypeFilters('proxy')).toEqual(['HTTP']);
    expect(parseApiTypeFilters('')).toEqual([]);
    expect(parseApiTypeFilters('unknown')).toEqual([]);
  });

  it('matches HTTP, LLM, and MCP filters', () => {
    expect(matchesApiTypeFilter(httpApi, ['HTTP'])).toBe(true);
    expect(matchesApiTypeFilter(llmApi, ['LLM'])).toBe(true);
    expect(matchesApiTypeFilter(mcpProxyApi, ['MCP'])).toBe(true);
    expect(matchesApiTypeFilter(proxyWithMcp, ['MCP'])).toBe(true);
    expect(matchesApiTypeFilter(httpApi, ['MCP'])).toBe(false);
    expect(matchesApiTypeFilter(product, ['HTTP'])).toBe(false);
  });

  it('filters a mixed catalog list', () => {
    const items = [httpApi, llmApi, mcpProxyApi, proxyWithMcp, product];
    expect(filterCatalogItemsByApiTypes(items, ['HTTP']).map(i => i.id)).toEqual(['http-1', 'mcp-tools']);
    expect(filterCatalogItemsByApiTypes(items, ['LLM']).map(i => i.id)).toEqual(['llm-1']);
    expect(filterCatalogItemsByApiTypes(items, ['MCP']).map(i => i.id)).toEqual(['mcp-1', 'mcp-tools']);
    expect(filterCatalogItemsByApiTypes(items, ['HTTP', 'LLM']).map(i => i.id)).toEqual(['http-1', 'llm-1', 'mcp-tools']);
  });
});
