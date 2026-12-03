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

export class GmdApiCatalogComponentHarness extends ComponentHarness {
  static hostSelector = 'gmd-api-catalog';

  async getPlaceholderText(): Promise<string | null> {
    const placeholder = await this.locatorForOptional('[data-testid="gmd-api-catalog-placeholder"]')();
    return placeholder ? placeholder.text() : null;
  }

  async getCardCount(): Promise<number> {
    const cards = await this.locatorForAll('[data-testid="gmd-api-catalog-card"]')();
    return cards.length;
  }

  async getPageLabel(): Promise<string | null> {
    const page = await this.locatorForOptional('[data-testid="gmd-api-catalog-page"]')();
    return page ? page.text() : null;
  }

  async clickNext(): Promise<void> {
    const next = await this.locatorFor('[data-testid="gmd-api-catalog-next"]')();
    return next.click();
  }

  async getViewMode(): Promise<string | null> {
    const host = await this.host();
    return host.getAttribute('data-view');
  }

  async hasViewToggle(): Promise<boolean> {
    return !!(await this.locatorForOptional('[data-testid="gmd-api-catalog-view-toggle"]')());
  }

  async clickListView(): Promise<void> {
    const list = await this.locatorFor('[data-testid="gmd-api-catalog-view-list"]')();
    return list.click();
  }

  async getTableHeaders(): Promise<string[]> {
    const headers = await this.locatorForAll('[data-testid="gmd-api-catalog-table"] th')();
    return Promise.all(headers.map(header => header.text()));
  }

  async hasTable(): Promise<boolean> {
    return !!(await this.locatorForOptional('[data-testid="gmd-api-catalog-table"]')());
  }
}
