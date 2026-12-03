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

const apiCard: ComponentSuggestion = {
  label: 'API Card',
  insertText: `<gmd-api-card apiId="$1" />`,
  detail: 'Loads one catalog API/product by id and renders a clickable card',
};

export const apiCardConfiguration: ComponentSuggestionConfiguration = {
  suggestions: [apiCard],
  attributeSuggestions: [
    {
      label: 'apiId="..."',
      insertText: 'apiId="$1"',
      detail: 'Catalog API or API product id to display',
    },
  ],
  hoverDocumentation: {
    label: 'API Card',
    description: 'Independent GMD component that fetches one catalog item via the portal catalog adapter and displays it as a card.',
  },
  attributeHoverDocumentation: {
    apiId: 'The catalog API or API product identifier to load',
  },
};
