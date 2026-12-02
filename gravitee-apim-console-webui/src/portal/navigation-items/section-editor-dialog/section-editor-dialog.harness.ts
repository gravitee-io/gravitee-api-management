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
import { MatErrorHarness } from '@angular/material/form-field/testing';
import { MatInputHarness } from '@angular/material/input/testing';
import { DivHarness } from '@gravitee/ui-particles-angular/testing';
import { GioFormFilePickerInputHarness, GioFormSelectionInlineCardHarness } from '@gravitee/ui-particles-angular';
import { MatSlideToggleHarness } from '@angular/material/slide-toggle/testing';

import { NavigationItemSourceEditorHarness } from '../navigation-item-source-editor/navigation-item-source-editor.harness';

export class SectionEditorDialogHarness extends ComponentHarness {
  static hostSelector = 'section-editor-dialog';
  private locateTitleInput = this.locatorFor(MatInputHarness.with({ selector: '[formcontrolname="title"]' }));
  private readonly locateErrors = this.locatorForAll(MatErrorHarness);
  private locateUrlInput = this.locatorFor(MatInputHarness.with({ selector: '[formcontrolname="url"]' }));
  private locateCancelButton = this.locatorFor(MatButtonHarness.with({ text: 'Cancel' }));
  private locateSubmitButton = this.locatorFor(MatButtonHarness.with({ text: /Add|Save/ }));
  private locateFormTitle = this.locatorFor(DivHarness.with({ selector: '[mat-dialog-title]' }));
  private locateAuthenticationToggle = this.locatorFor(MatSlideToggleHarness.with({ selector: '[formcontrolname="isPrivate"]' }));
  private readonly locateContentSourceCards = this.locatorForAll(
    GioFormSelectionInlineCardHarness.with({ ancestor: '.section-editor-dialog__content-sources' }),
  );
  private readonly locateContinueButton = this.locatorForOptional(
    MatButtonHarness.with({ selector: '[data-testid="content-source-continue-button"]' }),
  );
  private readonly locateBackButton = this.locatorForOptional(
    MatButtonHarness.with({ selector: '[data-testid="content-source-back-button"]' }),
  );
  private readonly locateExternalSourceToggle = this.locatorForOptional(
    MatSlideToggleHarness.with({ selector: '[data-testid="external-source-toggle"]' }),
  );
  private readonly locateSourceEditor = this.locatorForOptional(NavigationItemSourceEditorHarness);
  private readonly locateSourceRemovalWarning = this.locatorForOptional('[data-testid="source-removal-warning"]');
  private readonly locateLinkedApiNameInput = this.locatorForOptional(
    MatInputHarness.with({ selector: '[data-testid="linked-api-name"]' }),
  );
  private locatePageTypeCards = this.locatorForAll(
    GioFormSelectionInlineCardHarness.with({ ancestor: '.section-editor-dialog__page-types' }),
  );
  private locatePageTypeSection = this.locatorForOptional('.section-editor-dialog__page-types');
  private readonly locateFilePicker = this.locatorForOptional(GioFormFilePickerInputHarness);

  async getTitleInput(): Promise<MatInputHarness> {
    return this.locateTitleInput();
  }

  async setTitleInputValue(value: string): Promise<void> {
    const titleInput = await this.locateTitleInput();
    return titleInput.setValue(value);
  }

  async getTitleErrorMessages(): Promise<string[]> {
    const titleInput = await this.locateTitleInput();
    await titleInput.blur();
    const errors = await this.locateErrors();
    return Promise.all(errors.map(error => error.getText()));
  }

  async getTitleInputValue(): Promise<string> {
    const titleInput = await this.locateTitleInput();
    return titleInput.getValue();
  }

  async getUrlInputValue(): Promise<string> {
    const urlInput = await this.locateUrlInput();
    return urlInput.getValue();
  }

  async getLinkedApiNameInputValue(): Promise<string | null> {
    const linkedApiInput = await this.locateLinkedApiNameInput();
    return linkedApiInput?.getValue() ?? null;
  }

  async isLinkedApiNameInputDisabled(): Promise<boolean | null> {
    const linkedApiInput = await this.locateLinkedApiNameInput();
    return linkedApiInput?.isDisabled() ?? null;
  }

  async setUrlInputValue(value: string): Promise<void> {
    const urlInput = await this.locateUrlInput();
    return urlInput.setValue(value);
  }

  async clickCancelButton(): Promise<void> {
    const cancelButton = await this.locateCancelButton();
    return cancelButton.click();
  }

  async isSubmitButtonDisabled(): Promise<boolean> {
    const submitButton = await this.locateSubmitButton();
    return await submitButton.isDisabled();
  }

  async clickSubmitButton(): Promise<void> {
    const submitButton = await this.locateSubmitButton();
    return submitButton.click();
  }

  async getDialogTitle(): Promise<string> {
    const titleElement = await this.locateFormTitle();
    return titleElement.getText();
  }

  async getAuthenticationToggle(): Promise<MatSlideToggleHarness> {
    return await this.locateAuthenticationToggle();
  }

  async toggleAuthentication(): Promise<void> {
    const toggle = await this.locateAuthenticationToggle();
    return toggle.toggle();
  }

  async isPageTypeSelectionVisible(): Promise<boolean> {
    const section = await this.locatePageTypeSection();
    return section != null;
  }

  /**
   * Select a page content type (only when "Add page" dialog shows Page Type section).
   */
  async selectPageType(value: 'GRAVITEE_MARKDOWN' | 'OPENAPI' | 'ASYNCAPI'): Promise<void> {
    const cards = await this.locatePageTypeCards();
    const card = await this.findCardByValue(cards, value);
    if (!card) {
      throw new Error(`Page type card with value "${value}" not found`);
    }
    const host = await card.host();
    await host.click();
  }

  private async findCardByValue(
    cards: GioFormSelectionInlineCardHarness[],
    value: string,
  ): Promise<GioFormSelectionInlineCardHarness | undefined> {
    for (const card of cards) {
      if ((await card.getValue()) === value) {
        return card;
      }
    }
    return undefined;
  }

  // --- External source ---

  async isContentSourceStepVisible(): Promise<boolean> {
    return (await this.locateContinueButton()) !== null;
  }

  async selectContentSource(value: 'FILL' | 'IMPORT_FILE' | 'EXTERNAL'): Promise<void> {
    const cards = await this.locateContentSourceCards();
    const card = await this.findCardByValue(cards, value);
    if (!card) {
      throw new Error(`Content source card with value "${value}" not found`);
    }
    const host = await card.host();
    await host.click();
  }

  async clickContinueButton(): Promise<void> {
    const button = await this.locateContinueButton();
    await button?.click();
  }

  async clickBackButton(): Promise<void> {
    const button = await this.locateBackButton();
    await button?.click();
  }

  async getSourceEditor(): Promise<NavigationItemSourceEditorHarness | null> {
    return this.locateSourceEditor();
  }

  async hasExternalSourceToggle(): Promise<boolean> {
    return (await this.locateExternalSourceToggle()) !== null;
  }

  async isExternalSourceToggleChecked(): Promise<boolean> {
    const toggle = await this.locateExternalSourceToggle();
    return toggle ? toggle.isChecked() : false;
  }

  async toggleExternalSource(): Promise<void> {
    const toggle = await this.locateExternalSourceToggle();
    await toggle?.toggle();
  }

  async isSourceRemovalWarningDisplayed(): Promise<boolean> {
    return (await this.locateSourceRemovalWarning()) !== null;
  }

  // --- File import ---

  async isFilePickerVisible(): Promise<boolean> {
    return (await this.locateFilePicker()) !== null;
  }

  async getFilePickerAccept(): Promise<string | null> {
    const picker = await this.locateFilePicker();
    if (!picker) {
      throw new Error('File picker not found');
    }
    return picker.getInputFileAccept();
  }

  async pickFile(file: File): Promise<void> {
    const picker = await this.locateFilePicker();
    if (!picker) {
      throw new Error('File picker not found');
    }
    return picker.dropFiles([file]);
  }
}
