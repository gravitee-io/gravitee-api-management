/*
 * Copyright (C) 2015 The Gravitee team (http://gravitee.io)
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
import { MatButtonHarness } from '@angular/material/button/testing';

export class WebhookLogsDetailsHarness extends ComponentHarness {
  static hostSelector = 'webhook-logs-details';

  private readonly backButton = this.locatorFor(MatButtonHarness.with({ text: /back to webhook logs/i }));
  private readonly openSettingsButton = this.locatorForOptional(
    MatButtonHarness.with({ selector: '[data-testId="open-settings-button"]' }),
  );

  private readonly overviewStatus = this.locatorFor('[data-testid="webhook_log_overview_status"]');

  private readonly attemptStatuses = this.locatorForAll('[data-testid="webhook_log_attempt_status"]');

  async getAttemptStatusTexts(): Promise<string[]> {
    const statuses = await this.attemptStatuses();
    return Promise.all(statuses.map(status => status.text()));
  }

  async getOverviewStatusText(): Promise<string> {
    return (await this.overviewStatus()).text();
  }

  async clickBack(): Promise<void> {
    const button = await this.backButton();
    await button.click();
  }
}
