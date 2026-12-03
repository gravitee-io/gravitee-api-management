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
import { ComponentHarness } from '@angular/cdk/testing';

export class GmdApiTypeFilterComponentHarness extends ComponentHarness {
  static hostSelector = 'gmd-api-type-filter';

  async getLayout(): Promise<string | null> {
    const host = await this.host();
    return host.getAttribute('data-layout');
  }

  async getChipLabels(): Promise<string[]> {
    const chips = await this.locatorForAll('.gmd-api-type-filter__chip')();
    return Promise.all(chips.map(chip => chip.text()));
  }

  async getDropdownOptions(): Promise<string[]> {
    const options = await this.locatorForAll('[data-testid="gmd-api-type-filter-select"] option')();
    return Promise.all(options.map(option => option.text()));
  }

  async clickType(apiType: string): Promise<void> {
    const chip = await this.locatorFor(`[data-testid="gmd-api-type-filter-item-${apiType}"]`)();
    return chip.click();
  }

  async clickAll(): Promise<void> {
    const chip = await this.locatorFor('[data-testid="gmd-api-type-filter-all"]')();
    return chip.click();
  }

  async selectDropdownType(apiType: string): Promise<void> {
    const select = await this.locatorFor('[data-testid="gmd-api-type-filter-select"]')();
    await select.setInputValue(apiType);
    return select.dispatchEvent('change');
  }

  async getOrientation(): Promise<string | null> {
    const host = await this.host();
    return host.getAttribute('data-orientation');
  }

  async isCollapsed(): Promise<boolean> {
    const host = await this.host();
    return (await host.getAttribute('data-collapsed')) === 'true';
  }

  async toggleCollapsed(): Promise<void> {
    const toggle = await this.locatorFor('[data-testid="gmd-api-type-filter-collapse"]')();
    return toggle.click();
  }
}
