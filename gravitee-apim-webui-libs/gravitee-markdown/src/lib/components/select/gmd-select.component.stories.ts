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
import { importProvidersFrom } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { Meta, moduleMetadata, StoryObj, applicationConfig } from '@storybook/angular';

import { GmdSelectComponent } from './gmd-select.component';
import { GraviteeMarkdownEditorModule } from '../../gravitee-markdown-editor/gravitee-markdown-editor.module';
import { GmdFormEditorComponent } from '../../gravitee-markdown-form-editor/gmd-form-editor.component';
import { GraviteeMarkdownViewerModule } from '../../gravitee-markdown-viewer/gravitee-markdown-viewer.module';
import { provideGmdFormStore } from '../../services/gmd-form-state.store';

const LETTERS = 'ABCDEFGHIJKLMNOPQRSTUVWXYZ';
const AIRPORTS = Array.from(
  { length: 200 },
  (_, index) => `K${LETTERS[Math.floor(index / 26) % 26]}${LETTERS[index % 26]}${index % 10}`,
).join(',');

export default {
  title: 'Gravitee Markdown/Components/Select',
  component: GmdSelectComponent,
  parameters: {
    layout: 'centered',
  },
  decorators: [
    moduleMetadata({
      imports: [GmdSelectComponent, GmdFormEditorComponent, GraviteeMarkdownEditorModule, GraviteeMarkdownViewerModule, FormsModule],
    }),
    applicationConfig({
      providers: [importProvidersFrom(GraviteeMarkdownEditorModule.forRoot({ theme: 'vs', baseUrl: '.' })), provideGmdFormStore()],
    }),
  ],
} as Meta<GmdSelectComponent>;

export const Basic: StoryObj<GmdSelectComponent> = {
  render: () => ({
    template: `
      <div style="width: 400px;">
        <gmd-select name="basic" label="Basic Select" options="Option 1,Option 2,Option 3"></gmd-select>
      </div>
    `,
  }),
};

export const Required: StoryObj<GmdSelectComponent> = {
  render: () => ({
    template: `
      <div style="width: 400px;">
        <gmd-select name="required" label="Required Select" required="true" options="Option 1,Option 2,Option 3"></gmd-select>
      </div>
    `,
  }),
};

export const WithOptions: StoryObj<GmdSelectComponent> = {
  render: () => ({
    template: `
      <div style="width: 400px;">
        <gmd-select name="country" label="Select with Options" options="United States,Canada,Mexico,United Kingdom"></gmd-select>
      </div>
    `,
  }),
};

export const WithDynamicOptionsFallback: StoryObj<GmdSelectComponent> = {
  render: () => ({
    template: `
      <div style="width: 400px;">
        <gmd-select
          name="dynamic"
          label="Country (EL fallback preview)"
          options="{#api.metadata['countries']}:France,Spain,Poland">
        </gmd-select>
      </div>
    `,
  }),
  parameters: {
    docs: {
      description: {
        story:
          'Example of EL options with fallback. In preview contexts, fallback values are displayed. Runtime-resolved options are injected separately.',
      },
    },
  },
};

export const MultipleSearchable: StoryObj<GmdSelectComponent> = {
  render: () => ({
    template: `
      <div style="width: 400px; min-height: 420px; display: flex; flex-direction: column; gap: 16px;">
        <gmd-select name="airports" label="Airports" multiple="true" searchable="true" options="${AIRPORTS}"></gmd-select>
        <gmd-select name="airportsOrOthers" label="Airports, or other codes" multiple="true" searchable="true" addTag="true" options="${AIRPORTS}"></gmd-select>
      </div>
    `,
  }),
  parameters: {
    docs: {
      description: {
        story:
          'Several values from 200 options: search, "Select all" (matching options), "Clear" and a counter. The values are sent sorted and comma-separated. With add-tag, the options become suggestions and a typed value outside them can be added (autocomplete).',
      },
    },
  },
};

export const AddTag: StoryObj<GmdSelectComponent> = {
  render: () => ({
    template: `
      <div style="width: 400px; min-height: 300px; display: flex; flex-direction: column; gap: 16px;">
        <gmd-select name="origins" label="Origin airports" multiple="true" searchable="true" addTag="true" options="KJFK,KLAX,KORD"></gmd-select>
        <gmd-select name="destination" label="Destination airport" addTag="true" options="KJFK,KLAX,KORD"></gmd-select>
      </div>
    `,
  }),
  parameters: {
    docs: {
      description: {
        story: 'Typed values outside the options are accepted with add-tag, with one or several values. A value cannot contain a comma.',
      },
    },
  },
};

export const AddTagWithPattern: StoryObj<GmdSelectComponent> = {
  render: () => ({
    template: `
      <div style="width: 400px; min-height: 300px; display: flex; flex-direction: column; gap: 16px;">
        <gmd-select name="origins" label="Origin airports (4 capital letters)" multiple="true" searchable="true" addTag="true" pattern="[A-Z]{4}" options="KJFK,KLAX,any"></gmd-select>
        <gmd-select name="destination" label="Destination airport (4 capital letters)" addTag="true" pattern="[A-Z]{4}" options="KJFK,KLAX,any"></gmd-select>
        <gmd-select name="invalid" label="Initial value with a wrong format" addTag="true" pattern="[A-Z]{4}" value="kjfk1"></gmd-select>
      </div>
    `,
  }),
  parameters: {
    docs: {
      description: {
        story:
          'With pattern, a typed value that does not match shows an error while it is typed and cannot be added. With several values, each one is checked. The listed options are always accepted, like "any" here.',
      },
    },
  },
};

export const CommonUseCases: StoryObj<GmdSelectComponent> = {
  render: () => ({
    template: `
      <div style="width: 400px; display: flex; flex-direction: column; gap: 16px;">
        <gmd-select name="country" label="Country" required="true" options="United States,Canada,Mexico,United Kingdom,Germany,France"></gmd-select>
        <gmd-select name="plan" label="Plan" required="true" options="Basic,Professional,Enterprise"></gmd-select>
        <gmd-select name="region" label="Region" options="North America,Europe,Asia Pacific,South America"></gmd-select>
      </div>
    `,
  }),
};

export const WithFieldKey: StoryObj<GmdSelectComponent> = {
  render: () => ({
    template: `
      <div style="width: 400px; display: flex; flex-direction: column; gap: 16px;">
        <gmd-select
          name="country"
          label="Country"
          fieldKey="country"
          required="true"
          options="United States,Canada,Mexico,United Kingdom">
        </gmd-select>
        <gmd-select
          name="plan"
          label="Plan"
          fieldKey="plan"
          required="true"
          options="Basic,Professional,Enterprise">
        </gmd-select>
      </div>
    `,
  }),
  parameters: {
    docs: {
      description: {
        story: 'Select fields configured with field keys. These fields emit validation events for form state aggregation.',
      },
    },
  },
};

export const WithFormEditor: StoryObj = {
  render: () => ({
    template: `
      <style>
        .form-editor-container {
          height: 600px;
        }
      </style>
      <div style="padding: 20px; display: flex; flex-direction: column; gap: 16px;">
        <h2>Select with Form Editor</h2>
        <p>Edit the markdown content below. The form editor shows real-time validation status and field values:</p>

        <div class="form-editor-container">
          <gmd-form-editor [(ngModel)]="formContent" />
        </div>
      </div>
    `,
    props: {
      formContent: `# User Preferences

Configure your account preferences below.

## Language & Region

<gmd-select
  name="language"
  label="Preferred Language"
  fieldKey="language"
  required="true"
  options="English,Spanish,French,German,Italian,Portuguese,Japanese,Chinese">
</gmd-select>

<gmd-select
  name="timezone"
  label="Timezone"
  fieldKey="timezone"
  required="true"
  options="UTC-8 (PST),UTC-5 (EST),UTC+0 (GMT),UTC+1 (CET),UTC+9 (JST)">
</gmd-select>

## Notification Settings

<gmd-select
  name="frequency"
  label="Email Frequency"
  fieldKey="frequency"
  required="true"
  options="Immediately,Daily Digest,Weekly Digest,Monthly Digest">
</gmd-select>

<gmd-select
  name="format"
  label="Email Format"
  fieldKey="format"
  options="Plain Text,HTML,Rich Text">
</gmd-select>

## Travel

<gmd-select
  name="airports"
  label="Airports"
  fieldKey="airports"
  required="true"
  multiple="true"
  searchable="true"
  options="${AIRPORTS}">
</gmd-select>

<gmd-select
  name="origins"
  label="Origin airports (free values)"
  fieldKey="origins"
  multiple="true"
  searchable="true"
  add-tag="true"
  options="KJFK,KLAX,KORD">
</gmd-select>

<gmd-select
  name="destinations"
  label="Destination airports (free values, 4 capital letters)"
  fieldKey="destinations"
  multiple="true"
  searchable="true"
  add-tag="true"
  pattern="^[A-Z]{4}$"
  options="KJFK,KLAX,KORD">
</gmd-select>`,
    },
  }),
  parameters: {
    docs: {
      description: {
        story:
          'Form editor with live validation tracking. Shows how the gmd-form-editor component tracks field states and displays validation status in real-time.',
      },
    },
  },
};

export const InMarkdownViewer: StoryObj = {
  render: () => ({
    template: `
      <div style="width: 600px;">
        <gmd-viewer [content]="content"></gmd-viewer>
      </div>
    `,
    props: {
      content: `# Select Examples

<gmd-select name="country" label="Country" required="true" options="United States,Canada,Mexico"></gmd-select>

<gmd-select name="plan" label="Plan" options="Basic,Professional,Enterprise"></gmd-select>

<gmd-select name="region" label="Region" options="North America,Europe,Asia"></gmd-select>

<gmd-select name="airports" label="Airports" multiple searchable add-tag options="KJFK,KLAX,KORD"></gmd-select>
`,
    },
  }),
  parameters: {
    docs: {
      description: {
        story: 'Select components rendered within the GMD viewer, showing how they appear in actual markdown content.',
      },
    },
  },
};
