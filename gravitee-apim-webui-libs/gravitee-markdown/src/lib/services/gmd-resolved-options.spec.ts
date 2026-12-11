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
import { hasElOptionFields } from './gmd-resolved-options';

describe('hasElOptionFields', () => {
  it.each([
    ['checkbox group', `<gmd-checkbox-group fieldKey="facility" options="{#api.metadata['facilities']}:ZAB"></gmd-checkbox-group>`],
    ['select', `<gmd-select fieldKey="plan" options="{#api.metadata['plans']}:Basic"></gmd-select>`],
    ['radio', `# Title\n\n<gmd-radio fieldKey="plan" options="{#api.metadata['plans']}:Basic"></gmd-radio>`],
  ])('should find a %s whose options are an EL expression', (_, content) => {
    expect(hasElOptionFields(content)).toBe(true);
  });

  it.each([
    ['static options', '<gmd-select fieldKey="plan" options="Basic,Pro"></gmd-select>'],
    ['an EL in the text', "Use {#api.metadata['plans']} to list the plans"],
    ['an EL in another attribute', `<gmd-select fieldKey="plan" label="{#api.metadata['plans']}" options="Basic"></gmd-select>`],
    ['an EL in a field without options', `<gmd-input fieldKey="name" value="{#api.metadata['owner']}"></gmd-input>`],
    ['no content', ''],
  ])('should find none with %s', (_, content) => {
    expect(hasElOptionFields(content)).toBe(false);
  });
});
