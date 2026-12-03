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

export class GmdCategoryListComponentHarness extends ComponentHarness {
  static hostSelector = 'gmd-category-list';

  async getPlaceholderText(): Promise<string | null> {
    const placeholder = await this.locatorForOptional('[data-testid="gmd-category-list-placeholder"]')();
    return placeholder ? placeholder.text() : null;
  }

  async getLayout(): Promise<string | null> {
    const host = await this.host();
    return host.getAttribute('data-layout');
  }

  async getChipLabels(): Promise<string[]> {
    const chips = await this.locatorForAll('.gmd-category-list__chip')();
    return Promise.all(chips.map(chip => chip.text()));
  }

  async getDropdownOptions(): Promise<string[]> {
    const options = await this.locatorForAll('[data-testid="gmd-category-list-select"] option')();
    return Promise.all(options.map(option => option.text()));
  }

  async clickCategory(categoryId: string): Promise<void> {
    const chip = await this.locatorFor(`[data-testid="gmd-category-list-item-${categoryId}"]`)();
    return chip.click();
  }

  async clickAll(): Promise<void> {
    const chip = await this.locatorFor('[data-testid="gmd-category-list-all"]')();
    return chip.click();
  }

  async selectDropdownCategory(categoryId: string): Promise<void> {
    const select = await this.locatorFor('[data-testid="gmd-category-list-select"]')();
    // TestBed harness selectOptions can be flaky with bound native selects; set value directly.
    await select.setInputValue(categoryId);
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
    const toggle = await this.locatorFor('[data-testid="gmd-category-list-collapse"]')();
    return toggle.click();
  }
}
