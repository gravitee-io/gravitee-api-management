/*
 * Copyright (C) 2024 The Gravitee team (http://gravitee.io)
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
import { MatInputHarness } from '@angular/material/input/testing';

export class SubmitCsrDialogHarness extends ComponentHarness {
  static readonly hostSelector = 'app-submit-csr-dialog';

  protected locateCsrInput = this.locatorForOptional(MatInputHarness.with({ selector: '[data-testid="csr-textarea"]' }));
  protected locateSubmitButton = this.locatorFor(MatButtonHarness.with({ selector: '[data-testid="csr-submit-button"]' }));
  protected locateCancelButton = this.locatorFor(MatButtonHarness.with({ selector: '[data-testid="csr-cancel-button"]' }));
  protected locateCsrError = this.locatorForOptional('[data-testid="csr-error"]');
  protected locateSubmitError = this.locatorForOptional('[data-testid="csr-submit-error"]');

  public async csrInput(): Promise<MatInputHarness | null> {
    return this.locateCsrInput();
  }

  public async clickSubmit(): Promise<void> {
    return (await this.locateSubmitButton()).click();
  }

  public async isSubmitDisabled(): Promise<boolean> {
    return (await this.locateSubmitButton()).isDisabled();
  }

  public async isCancelDisabled(): Promise<boolean> {
    return (await this.locateCancelButton()).isDisabled();
  }

  public async clickCancel(): Promise<void> {
    return (await this.locateCancelButton()).click();
  }

  public async csrErrorText(): Promise<string | null> {
    const element = await this.locateCsrError();
    return element ? element.text() : null;
  }

  public async submitErrorText(): Promise<string | null> {
    const element = await this.locateSubmitError();
    return element ? element.text() : null;
  }
}
