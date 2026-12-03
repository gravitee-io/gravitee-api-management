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

export class GmdApiCardComponentHarness extends ComponentHarness {
  static hostSelector = 'gmd-api-card';

  async getTitle(): Promise<string | null> {
    const title = await this.locatorForOptional('[data-testid="gmd-api-card-title"]')();
    return title ? title.text() : null;
  }

  async getPlaceholderText(): Promise<string | null> {
    const placeholder = await this.locatorForOptional('[data-testid="gmd-api-card-placeholder"]')();
    return placeholder ? placeholder.text() : null;
  }

  async clickCard(): Promise<void> {
    const card = await this.locatorFor('[data-testid="gmd-api-card"]')();
    return card.click();
  }
}
