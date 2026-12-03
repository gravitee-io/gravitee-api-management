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
import { ComponentSuggestion } from '../../models/componentSuggestion';
import { ComponentSuggestionConfiguration } from '../../models/componentSuggestionConfiguration';

const apiCatalog: ComponentSuggestion = {
  label: 'API Catalog',
  insertText: `<gmd-api-catalog query="$1" pageSize="8" columns="3" />`,
  detail: 'Embeds a live paginated catalog grid from portal APIs',
};

const apiCatalogByCategory: ComponentSuggestion = {
  label: 'API Catalog (Category)',
  insertText: `<gmd-api-catalog categoryId="$1" pageSize="8" columns="3" />`,
  detail: 'Catalog grid filtered by category id',
};

const apiCatalogHttp: ComponentSuggestion = {
  label: 'API Catalog (HTTP only)',
  insertText: `<gmd-api-catalog apiTypes="HTTP" pageSize="8" columns="3" />`,
  detail: 'Show only HTTP/PROXY APIs',
};

const apiCatalogLlm: ComponentSuggestion = {
  label: 'API Catalog (LLM only)',
  insertText: `<gmd-api-catalog apiTypes="LLM" pageSize="8" columns="3" />`,
  detail: 'Show only LLM_PROXY APIs',
};

const apiCatalogMcp: ComponentSuggestion = {
  label: 'API Catalog (MCP only)',
  insertText: `<gmd-api-catalog apiTypes="MCP" pageSize="8" columns="3" />`,
  detail: 'Show only MCP_PROXY or MCP-enabled APIs',
};

const apiCatalogCustomTile: ComponentSuggestion = {
  label: 'API Catalog (Custom tile)',
  // Prefer single-quoted cardTemplate so markdown images (src="...") cannot break the attribute.
  insertText: `<gmd-api-catalog pageSize="8" columns="2" cardTemplate='![{#api.name}]({#api.picture})

**{#api.name}**

{#api.description}' />`,
  detail: 'Custom per-tile markdown using {#api.*} placeholders',
};

const apiCatalogWithViewToggle: ComponentSuggestion = {
  label: 'API Catalog (Tiles / List toggle)',
  insertText: `<gmd-api-catalog pageSize="20" columns="3" showViewToggle="true" />`,
  detail: 'Catalog with a Tiles / List view switcher',
};

const apiCatalogListView: ComponentSuggestion = {
  label: 'API Catalog (List / table)',
  insertText: `<gmd-api-catalog pageSize="20" view="list" listColumns="name,version,type,owner,status" />`,
  detail: 'Tabular list view with configurable columns',
};

const apiCatalogListViewToggle: ComponentSuggestion = {
  label: 'API Catalog (Tiles + table columns)',
  insertText: `<gmd-api-catalog pageSize="20" columns="3" showViewToggle="true" listColumns="picture,name,version,type,description" />`,
  detail: 'Tiles/List toggle; list mode uses the configured table columns',
};

export const apiCatalogConfiguration: ComponentSuggestionConfiguration = {
  suggestions: [
    apiCatalog,
    apiCatalogByCategory,
    apiCatalogHttp,
    apiCatalogLlm,
    apiCatalogMcp,
    apiCatalogCustomTile,
    apiCatalogWithViewToggle,
    apiCatalogListView,
    apiCatalogListViewToggle,
  ],
  attributeSuggestions: [
    {
      label: 'query="..."',
      insertText: 'query="$1"',
      detail: 'Search query passed to the catalog API',
    },
    {
      label: 'categoryId="..."',
      insertText: 'categoryId="$1"',
      detail: 'Optional category filter',
    },
    {
      label: 'apiTypes="HTTP"',
      insertText: 'apiTypes="$1"',
      detail: 'Comma-separated type filters: HTTP, LLM, MCP',
    },
    {
      label: 'view="tiles"',
      insertText: 'view="tiles"',
      detail: 'Grid/tile layout (default)',
    },
    {
      label: 'view="list"',
      insertText: 'view="list"',
      detail: 'Tabular list layout',
    },
    {
      label: 'listColumns="name,version,type"',
      insertText: 'listColumns="$1"',
      detail: 'Table columns: picture, name, version, description, type, owner, status, labels, mcp',
    },
    {
      label: 'showViewToggle="true"',
      insertText: 'showViewToggle="true"',
      detail: 'Show a Tiles / List toggle above results',
    },
    {
      label: "cardTemplate='...'",
      insertText: "cardTemplate='$1'",
      detail: 'GMD template for each tile with {#api.name}, {#api.picture}, {#api.description}, …',
    },
    {
      label: 'pageSize="8"',
      insertText: 'pageSize="$1"',
      detail: 'Number of items per page',
    },
    {
      label: 'columns="3"',
      insertText: 'columns="$1"',
      detail: 'Desktop grid column count (tiles view)',
    },
  ],
  hoverDocumentation: {
    label: 'API Catalog',
    description:
      'Independent GMD component that searches the portal catalog and renders tiles or a configurable table. Use listColumns for table fields, apiTypes / gmd-api-type-filter, view="tiles|list", showViewToggle, and cardTemplate with {#api.*} EL.',
  },
  attributeHoverDocumentation: {
    query: 'Optional search query',
    categoryId: 'Optional category id filter',
    apiTypes: 'Comma-separated filters: HTTP (PROXY), LLM (LLM_PROXY), MCP (MCP_PROXY or MCP-enabled)',
    view: 'Display mode: tiles (grid) or list (table)',
    listColumns: 'Comma-separated table columns for list view: picture, name, version, description, type, owner, status, labels, mcp',
    showViewToggle: 'Show Tiles / List toggle (true/false)',
    cardTemplate: 'Optional GMD/Markdown tile template using {#api.name}, {#api.picture}, {#api.description}, etc.',
    pageSize: 'Items requested per page',
    columns: 'Number of columns in the desktop grid',
  },
};
