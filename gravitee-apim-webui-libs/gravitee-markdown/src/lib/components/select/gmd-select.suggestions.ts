/*
 * Copyright (C) 2025 The Gravitee team (http://gravitee.io)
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

const basicSelect: ComponentSuggestion = {
  label: 'Select - Basic',
  insertText: `<gmd-select name="$1" label="$2" options="Option 1,Option 2,Option 3"></gmd-select>`,
  detail: 'Basic dropdown select field',
};

const requiredSelect: ComponentSuggestion = {
  label: 'Select - Required',
  insertText: `<gmd-select name="$1" label="$2" required="true" options="Option 1,Option 2,Option 3"></gmd-select>`,
  detail: 'Required dropdown select field',
};

const formSelect: ComponentSuggestion = {
  label: 'Select - Form Field',
  insertText: `<gmd-select name="$1" label="$2" fieldKey="$3" required="true" options="Option 1,Option 2"></gmd-select>`,
  detail: 'Select field with a field key for validation/data collection',
};

const multipleSearchableSelect: ComponentSuggestion = {
  label: 'Select - Multiple, Searchable',
  insertText: `<gmd-select name="$1" label="$2" fieldKey="$3" multiple="true" searchable="true" options="Option 1,Option 2,Option 3"></gmd-select>`,
  detail: 'Several values from a long list, with a search field (sent comma-separated)',
};

const addTagSelect: ComponentSuggestion = {
  label: 'Select - Free Values (add-tag)',
  insertText: `<gmd-select name="$1" label="$2" fieldKey="$3" multiple="true" searchable="true" add-tag="true" options="Suggestion 1,Suggestion 2"></gmd-select>`,
  detail: 'Several values, suggested or typed (values outside the options are accepted)',
};

const checkedAddTagSelect: ComponentSuggestion = {
  label: 'Select - Free Values with a Format',
  insertText: `<gmd-select name="$1" label="$2" fieldKey="$3" multiple="true" searchable="true" add-tag="true" pattern="$4" options="Suggestion 1,Suggestion 2"></gmd-select>`,
  detail: 'Several values, suggested or typed (each typed value must match a regular expression)',
};

export const selectConfiguration: ComponentSuggestionConfiguration = {
  suggestions: [basicSelect, requiredSelect, formSelect, multipleSearchableSelect, addTagSelect, checkedAddTagSelect],
  attributeSuggestions: [
    {
      label: 'name="fieldName"',
      insertText: 'name="$1"',
      detail: 'HTML name/id for label association',
    },
    {
      label: 'label="Label Text"',
      insertText: 'label="$1"',
      detail: 'Display label for the select field',
    },
    {
      label: 'options="Option 1,Option 2,Option 3"',
      insertText: 'options="$1"',
      detail: 'Comma-separated list of options',
    },
    {
      label: 'required="true"',
      insertText: 'required="true"',
      detail: 'Makes the field required',
    },
    {
      label: 'fieldKey="key"',
      insertText: 'fieldKey="$1"',
      detail: 'Field key for validation and data collection',
    },
    {
      label: 'value="Initial selected value"',
      insertText: 'value="$1"',
      detail: 'Initial selected value',
    },
    {
      label: 'disabled="true"',
      insertText: 'disabled="true"',
      detail: 'Disables the field',
    },
    {
      label: 'multiple="true"',
      insertText: 'multiple="true"',
      detail: 'Allows several values, sent as one comma-separated string',
    },
    {
      label: 'searchable="true"',
      insertText: 'searchable="true"',
      detail: 'Adds a search field that filters the options',
    },
    {
      label: 'add-tag="true"',
      insertText: 'add-tag="true"',
      detail: 'Accepts typed values that are not in the options',
    },
    {
      label: 'pattern="[A-Z]{4}"',
      insertText: 'pattern="$1"',
      detail: 'Regular expression each typed value must match (with add-tag)',
    },
  ],
  hoverDocumentation: {
    label: 'Select',
    description:
      'A dropdown select component that allows users to choose from a list of options. Options are provided as a comma-separated string. Add multiple, searchable or add-tag for a list with several values, a search field or free values.',
  },
  attributeHoverDocumentation: {
    name: 'HTML name/id attribute for label association and accessibility',
    label: 'Display label shown above the select field',
    options: 'Comma-separated list of options (e.g., "Option 1,Option 2")',
    required: 'Whether the field is required (true/false)',
    fieldKey: 'Field key used for validation and data collection',
    value: 'Initial selected value',
    disabled: 'Whether the field is disabled (true/false)',
    multiple:
      'Allows several values. They are shown as tags and sent sorted, as one comma-separated string. Adds "Select all", "Clear" and a counter.',
    searchable: 'Adds a search field that filters the options (case-insensitive)',
    'add-tag':
      'Accepts a typed value that is not in the options. Without it, only the options are accepted. A typed value cannot contain a comma.',
    pattern:
      'Regular expression each typed value must match as a whole, checked in the browser only. Only used with add-tag. The listed options are always accepted.',
  },
};
