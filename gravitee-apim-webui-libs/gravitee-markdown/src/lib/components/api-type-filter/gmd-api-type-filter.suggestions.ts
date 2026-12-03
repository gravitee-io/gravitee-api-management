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

const apiTypeFilter: ComponentSuggestion = {
  label: 'API Type Filter',
  insertText: `<gmd-api-type-filter showAll="true" layout="chips" orientation="horizontal" />`,
  detail: 'Filter the catalog by API type (HTTP, LLM, MCP)',
};

const apiTypeFilterHttpLlm: ComponentSuggestion = {
  label: 'API Type Filter (HTTP + LLM only)',
  insertText: `<gmd-api-type-filter types="HTTP,LLM" showAll="true" layout="chips" orientation="horizontal" />`,
  detail: 'Show only HTTP and LLM filter options',
};

const apiTypeFilterDropdown: ComponentSuggestion = {
  label: 'API Type Filter (Dropdown)',
  insertText: `<gmd-api-type-filter types="HTTP,LLM,MCP" showAll="true" layout="dropdown" label="API type" />`,
  detail: 'API type filter as a compact dropdown',
};

const apiTypeFilterCollapsibleList: ComponentSuggestion = {
  label: 'API Type Filter (Collapsible list)',
  insertText: `<gmd-api-type-filter types="HTTP,LLM" showAll="true" layout="list" orientation="vertical" collapsible="true" label="API type" />`,
  detail: 'Vertical list that can collapse to a header row',
};

const apiTypeFilterSidebar: ComponentSuggestion = {
  label: 'API Type Filter (Sidebar with catalog)',
  insertText: `<gmd-grid columnTemplate="220px 1fr">
  <gmd-cell>
    <gmd-category-list showAll="true" layout="list" orientation="vertical" collapsible="true" label="Category" />
    <gmd-api-type-filter types="HTTP,LLM" showAll="true" layout="list" orientation="vertical" collapsible="true" label="API type" />
  </gmd-cell>
  <gmd-cell>
    <gmd-api-catalog pageSize="20" columns="2" showViewToggle="true" />
  </gmd-cell>
</gmd-grid>`,
  detail: 'Collapsible sidebar filters beside the catalog',
};

export const apiTypeFilterConfiguration: ComponentSuggestionConfiguration = {
  suggestions: [apiTypeFilter, apiTypeFilterHttpLlm, apiTypeFilterDropdown, apiTypeFilterCollapsibleList, apiTypeFilterSidebar],
  attributeSuggestions: [
    {
      label: 'types="HTTP,LLM"',
      insertText: 'types="$1"',
      detail: 'Comma-separated options to display: HTTP, LLM, MCP',
    },
    {
      label: 'selected="HTTP"',
      insertText: 'selected="$1"',
      detail: 'Optional selected type highlight',
    },
    {
      label: 'showAll="true"',
      insertText: 'showAll="true"',
      detail: 'Show an All option that clears the type filter',
    },
    {
      label: 'layout="chips"',
      insertText: 'layout="chips"',
      detail: 'Pill buttons (default)',
    },
    {
      label: 'layout="dropdown"',
      insertText: 'layout="dropdown"',
      detail: 'Compact select control',
    },
    {
      label: 'layout="list"',
      insertText: 'layout="list"',
      detail: 'Bordered list panel (alias: sidebar)',
    },
    {
      label: 'orientation="horizontal"',
      insertText: 'orientation="horizontal"',
      detail: 'Lay out chips/list items in a row',
    },
    {
      label: 'orientation="vertical"',
      insertText: 'orientation="vertical"',
      detail: 'Stack chips/list items in a column',
    },
    {
      label: 'collapsible="true"',
      insertText: 'collapsible="true"',
      detail: 'Allow expanding/collapsing chips or list options',
    },
    {
      label: 'collapsed="true"',
      insertText: 'collapsed="true"',
      detail: 'Start collapsed when collapsible is true',
    },
    {
      label: 'label="..."',
      insertText: 'label="$1"',
      detail: 'Label for dropdown and collapse header',
    },
  ],
  hoverDocumentation: {
    label: 'API Type Filter',
    description:
      'Filters the catalog by API type. Use types, layout (chips/dropdown/list), orientation (horizontal/vertical), and collapsible.',
  },
  attributeHoverDocumentation: {
    types: 'Comma-separated API types to show as filter options (HTTP, LLM, MCP)',
    selected: 'API type to highlight as selected',
    showAll: 'Whether to show an All option (true/false)',
    layout: 'Presentation mode: chips, dropdown, or list (sidebar alias)',
    orientation: 'horizontal or vertical item flow for chips/list',
    collapsible: 'Show an expand/collapse control for chips/list',
    collapsed: 'Initial collapsed state when collapsible is true',
    label: 'Label for dropdown and collapse header',
  },
};
