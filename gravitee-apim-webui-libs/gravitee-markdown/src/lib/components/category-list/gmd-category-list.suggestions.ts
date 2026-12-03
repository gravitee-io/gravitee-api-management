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

const categoryList: ComponentSuggestion = {
  label: 'Category List',
  insertText: `<gmd-category-list showAll="true" layout="chips" orientation="horizontal" />`,
  detail: 'Renders live portal category chips that filter the catalog',
};

const categoryListVerticalChips: ComponentSuggestion = {
  label: 'Category List (Vertical chips)',
  insertText: `<gmd-category-list showAll="true" layout="chips" orientation="vertical" />`,
  detail: 'Category chips stacked vertically',
};

const categoryListDropdown: ComponentSuggestion = {
  label: 'Category List (Dropdown)',
  insertText: `<gmd-category-list showAll="true" layout="dropdown" label="Category" />`,
  detail: 'Category filter as a compact dropdown',
};

const categoryListSidebar: ComponentSuggestion = {
  label: 'Category List (Collapsible sidebar)',
  insertText: `<gmd-grid columnTemplate="220px 1fr">
  <gmd-cell>
    <gmd-category-list showAll="true" layout="list" orientation="vertical" collapsible="true" label="Category" />
  </gmd-cell>
  <gmd-cell>
    <gmd-api-catalog pageSize="20" columns="2" showViewToggle="true" />
  </gmd-cell>
</gmd-grid>`,
  detail: 'Collapsible vertical list beside the API catalog',
};

const categoryListSelected: ComponentSuggestion = {
  label: 'Category List (Selected)',
  insertText: `<gmd-category-list selected="$1" showAll="true" layout="chips" orientation="horizontal" />`,
  detail: 'Category chips with a pre-selected category highlight',
};

export const categoryListConfiguration: ComponentSuggestionConfiguration = {
  suggestions: [categoryList, categoryListVerticalChips, categoryListDropdown, categoryListSidebar, categoryListSelected],
  attributeSuggestions: [
    {
      label: 'selected="..."',
      insertText: 'selected="$1"',
      detail: 'Optional selected category id for highlight',
    },
    {
      label: 'showAll="true"',
      insertText: 'showAll="true"',
      detail: 'Show an All option that clears the category filter',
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
    label: 'Category List',
    description:
      'Loads portal categories and filters the catalog. Use layout (chips/dropdown/list), orientation (horizontal/vertical), and collapsible for list/chips.',
  },
  attributeHoverDocumentation: {
    selected: 'Category id to highlight as selected',
    showAll: 'Whether to show an All option (true/false)',
    layout: 'Presentation mode: chips, dropdown, or list (sidebar alias)',
    orientation: 'horizontal or vertical item flow for chips/list',
    collapsible: 'Show an expand/collapse control for chips/list',
    collapsed: 'Initial collapsed state when collapsible is true',
    label: 'Label for dropdown and collapse header',
  },
};
