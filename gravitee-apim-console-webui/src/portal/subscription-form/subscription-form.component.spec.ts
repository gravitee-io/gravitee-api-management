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
import {
  ConfigureTestingGraviteeMarkdownEditor,
  GMD_FORM_STATE_STORE,
  GmdFormEditorHarness,
  GraviteeMarkdownViewerHarness,
  provideGmdFormStore,
} from '@gravitee/gravitee-markdown';

import { HarnessLoader } from '@angular/cdk/testing';
import { TestbedHarnessEnvironment } from '@angular/cdk/testing/testbed';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { NoopAnimationsModule } from '@angular/platform-browser/animations';
import { By } from '@angular/platform-browser';
import { HttpTestingController } from '@angular/common/http/testing';
import { MatButtonHarness } from '@angular/material/button/testing';
import { MatSlideToggleHarness } from '@angular/material/slide-toggle/testing';
import { MatDialogHarness } from '@angular/material/dialog/testing';
import { MatCheckboxHarness } from '@angular/material/checkbox/testing';
import { MatSelectHarness } from '@angular/material/select/testing';
import { MatTooltipHarness } from '@angular/material/tooltip/testing';

import { SubscriptionFormComponent } from './subscription-form.component';

import { GioTestingModule, CONSTANTS_TESTING } from '../../shared/testing';
import { GioPermissionService } from '../../shared/components/gio-permission/gio-permission.service';
import { SnackBarService } from '../../services-ngx/snack-bar.service';
import { fakeSubscriptionForm } from '../../entities/management-api-v2/subscriptionForm/subscriptionForm.fixture';
import { SubscriptionForm } from '../../entities/management-api-v2';

describe('SubscriptionFormComponent', () => {
  let fixture: ComponentFixture<SubscriptionFormComponent>;
  let harnessLoader: HarnessLoader;
  let httpTestingController: HttpTestingController;
  let rootLoader: HarnessLoader;
  let snackBarService: SnackBarService;

  const baseUrl = `${CONSTANTS_TESTING.env.v2BaseURL}/subscription-forms`;

  const init = async (canUpdate: boolean, canDelete = canUpdate) => {
    await TestBed.configureTestingModule({
      imports: [NoopAnimationsModule, GioTestingModule, SubscriptionFormComponent],
      providers: [
        provideGmdFormStore(),
        {
          provide: GioPermissionService,
          useValue: {
            hasAnyMatching: jest.fn((permissions: string[]) => (permissions.includes('environment-metadata-d') ? canDelete : canUpdate)),
          },
        },
      ],
    }).compileComponents();

    ConfigureTestingGraviteeMarkdownEditor();

    fixture = TestBed.createComponent(SubscriptionFormComponent);
    httpTestingController = TestBed.inject(HttpTestingController);
    harnessLoader = TestbedHarnessEnvironment.loader(fixture);
    rootLoader = TestbedHarnessEnvironment.documentRootLoader(fixture);

    snackBarService = TestBed.inject(SnackBarService);
    jest.spyOn(snackBarService, 'success');
    jest.spyOn(snackBarService, 'error');

    fixture.detectChanges();
  };

  afterEach(() => {
    httpTestingController.verify();
  });

  function expectList(forms: SubscriptionForm[]): void {
    const req = httpTestingController.expectOne({ method: 'GET', url: baseUrl });
    req.flush(forms);
    fixture.detectChanges();
  }

  function expectTemplate(gmdContent = 'Template content'): void {
    const req = httpTestingController.expectOne({ method: 'GET', url: `${baseUrl}/_template` });
    req.flush({ gmdContent });
    fixture.detectChanges();
  }

  function expectGet(form: SubscriptionForm): void {
    const req = httpTestingController.expectOne({ method: 'GET', url: `${baseUrl}/${form.id}` });
    req.flush(form);
    fixture.detectChanges();
  }

  /** Answers every pending API search: the name lookup of the mapped APIs and the page of the mapping table. */
  function expectApiSearches(apis: { id: string; name: string; apiVersion?: string }[] = []): void {
    const known = apis.map(api => ({ apiVersion: '1.0', ...api, definitionVersion: 'V4' }));
    httpTestingController
      .match(request => request.method === 'POST' && request.url === `${CONSTANTS_TESTING.env.v2BaseURL}/apis/_search`)
      .forEach(req => {
        const ids: string[] | undefined = req.request.body?.ids;
        const data = ids ? known.filter(api => ids.includes(api.id)) : known;
        req.flush({ data, pagination: { totalCount: data.length } });
      });
    fixture.detectChanges();
  }

  it('should create component', async () => {
    await init(true);
    expectList([]);
    expect(fixture.componentInstance).toBeTruthy();
  });

  it('should render every form and auto-select the first one', async () => {
    await init(true);
    const formA = fakeSubscriptionForm({ id: 'form-a', name: 'Form A', gmdContent: 'Form A content' });
    const formB = fakeSubscriptionForm({ id: 'form-b', name: 'Form B', gmdContent: 'Form B content' });
    expectList([formA, formB]);

    const text = fixture.debugElement.nativeElement.textContent;
    expect(text).toContain('Form A');
    expect(text).toContain('Form B');

    expectGet(formA);
    expect(fixture.componentInstance.nameControl.value).toBe('Form A');
    expect(fixture.componentInstance.contentControl.value).toBe('Form A content');

    const editorHarness = await harnessLoader.getHarness(GmdFormEditorHarness);
    expect((await editorHarness.getEditorValue()).replace(/\s/g, '')).toEqual('FormAcontent');
    // The mapping section of a form under edition loads a page of APIs.
    expectApiSearches();
  });

  it('should show an empty state and select nothing when there are no forms', async () => {
    await init(true);
    expectList([]);

    expect(fixture.debugElement.query(By.css('[data-testid=subscription-form-empty]'))).toBeTruthy();
    expect(fixture.componentInstance.selectedForm()).toBeNull();
  });

  it('should show an error message when loading the list fails', async () => {
    await init(true);
    const req = httpTestingController.expectOne({ method: 'GET', url: baseUrl });
    req.flush({ message: 'Load failed' }, { status: 500, statusText: 'Server Error' });

    expect(snackBarService.error).toHaveBeenCalledWith('Load failed');
  });

  it('should toggle the preview from the editor header', async () => {
    await init(true);
    const form = fakeSubscriptionForm({ id: 'form-a', gmdContent: 'Form A content' });
    expectList([form]);
    expectGet(form);
    expectApiSearches();

    const editorHarness = await harnessLoader.getHarness(GmdFormEditorHarness);
    expect(await editorHarness.isPreviewVisible()).toBe(true);

    const toggleButton = await harnessLoader.getHarness(MatButtonHarness.with({ selector: '[data-testid=toggle-preview-button]' }));
    await toggleButton.click();
    expect(await editorHarness.isPreviewVisible()).toBe(false);

    await toggleButton.click();
    expect(await editorHarness.isPreviewVisible()).toBe(true);
  });

  describe('permissions', () => {
    it('should hide the create button and disable editing when user lacks permission', async () => {
      await init(false);
      const form = fakeSubscriptionForm({ id: 'form-a' });
      expectList([form]);
      expectGet(form);
      expectApiSearches();

      await expect(
        harnessLoader.getHarness(MatButtonHarness.with({ selector: '[data-testid=create-subscription-form-button]' })),
      ).rejects.toThrow();

      const toggle = await harnessLoader.getHarness(MatSlideToggleHarness.with({ selector: '[data-testid=enable-toggle-form-a]' }));
      expect(await toggle.isDisabled()).toBe(true);

      expect(fixture.componentInstance.nameControl.disabled).toBe(true);
      expect(fixture.componentInstance.contentControl.disabled).toBe(true);

      const editorHarness = await harnessLoader.getHarness(GmdFormEditorHarness);
      expect(await editorHarness.isEditorReadOnly()).toBe(true);
    });
  });

  describe('create flow', () => {
    it('should prefill the editor with the default template and enable Save once a name is given', async () => {
      await init(true);
      expectList([]);

      const createButton = await harnessLoader.getHarness(
        MatButtonHarness.with({ selector: '[data-testid=create-subscription-form-button]' }),
      );
      await createButton.click();
      fixture.detectChanges();
      expect(fixture.componentInstance.isCreating()).toBe(true);
      expectTemplate('# Template');
      expect(fixture.componentInstance.contentControl.value).toBe('# Template');

      const saveButton = await harnessLoader.getHarness(MatButtonHarness.with({ selector: '[data-testid=subscription-form-save-button]' }));
      expect(await saveButton.isDisabled()).toBe(true);

      fixture.componentInstance.nameControl.setValue('New Form');
      fixture.detectChanges();
      expect(await saveButton.isDisabled()).toBe(false);
      // The mapping section of a form under edition loads a page of APIs.
      expectApiSearches();
    });

    it('should keep Save disabled until both name and content are provided when the template is unavailable', async () => {
      await init(true);
      expectList([]);

      const createButton = await harnessLoader.getHarness(
        MatButtonHarness.with({ selector: '[data-testid=create-subscription-form-button]' }),
      );
      await createButton.click();
      fixture.detectChanges();
      expect(fixture.componentInstance.isCreating()).toBe(true);
      httpTestingController.expectOne({ method: 'GET', url: `${baseUrl}/_template` }).flush(null, { status: 500, statusText: 'Error' });
      fixture.detectChanges();

      const saveButton = await harnessLoader.getHarness(MatButtonHarness.with({ selector: '[data-testid=subscription-form-save-button]' }));
      expect(await saveButton.isDisabled()).toBe(true);

      fixture.componentInstance.nameControl.setValue('New Form');
      fixture.detectChanges();
      expect(await saveButton.isDisabled()).toBe(true);

      fixture.componentInstance.contentControl.setValue('New content');
      fixture.detectChanges();
      expect(await saveButton.isDisabled()).toBe(false);
      // The mapping section of a form under edition loads a page of APIs.
      expectApiSearches();
    });

    it('should clear a discarded name when starting a new form again', async () => {
      await init(true);
      expectList([]);

      const createButton = await harnessLoader.getHarness(
        MatButtonHarness.with({ selector: '[data-testid=create-subscription-form-button]' }),
      );
      await createButton.click();
      fixture.detectChanges();
      expectTemplate('# Template');
      fixture.componentInstance.nameControl.setValue('Discarded name');
      fixture.detectChanges();

      await createButton.click();
      const dialog = await rootLoader.getHarness(MatDialogHarness);
      await (await dialog.getHarness(MatButtonHarness.with({ text: /Discard/ }))).click();
      expectTemplate('# Template');

      expect(fixture.componentInstance.nameControl.value).toBe('');
      expect(fixture.componentInstance.hasUnsavedChanges()).toBe(false);
      // The mapping section of a form under edition loads a page of APIs.
      expectApiSearches();
    });

    it('should create the form, select it and refresh the list', async () => {
      await init(true);
      expectList([]);

      const createButton = await harnessLoader.getHarness(
        MatButtonHarness.with({ selector: '[data-testid=create-subscription-form-button]' }),
      );
      await createButton.click();
      fixture.detectChanges();
      expectTemplate();

      fixture.componentInstance.nameControl.setValue('New Form');
      fixture.componentInstance.contentControl.setValue('New content');
      fixture.detectChanges();

      const saveButton = await harnessLoader.getHarness(MatButtonHarness.with({ selector: '[data-testid=subscription-form-save-button]' }));
      await saveButton.click();

      const createReq = httpTestingController.expectOne({ method: 'POST', url: baseUrl });
      expect(createReq.request.body).toEqual({ name: 'New Form', gmdContent: 'New content', apiIds: [] });
      const created = fakeSubscriptionForm({ id: 'new-form', name: 'New Form', gmdContent: 'New content' });
      createReq.flush(created);

      expect(snackBarService.success).toHaveBeenCalledWith('Subscription form created successfully.');
      expectList([created]);
      expectGet(created);
      expect(fixture.componentInstance.selectedForm()?.id).toBe('new-form');
      // The mapping section of a form under edition loads a page of APIs.
      expectApiSearches();
    });

    it('should show the backend error when the name is already used', async () => {
      await init(true);
      expectList([]);

      const createButton = await harnessLoader.getHarness(
        MatButtonHarness.with({ selector: '[data-testid=create-subscription-form-button]' }),
      );
      await createButton.click();
      fixture.detectChanges();
      expectTemplate();
      fixture.componentInstance.nameControl.setValue('Default');
      fixture.componentInstance.contentControl.setValue('Content');
      fixture.detectChanges();

      const saveButton = await harnessLoader.getHarness(MatButtonHarness.with({ selector: '[data-testid=subscription-form-save-button]' }));
      await saveButton.click();

      httpTestingController
        .expectOne({ method: 'POST', url: baseUrl })
        .flush(
          { message: "A subscription form named 'Default' already exists in this environment." },
          { status: 409, statusText: 'Conflict' },
        );

      expect(snackBarService.error).toHaveBeenCalledWith("A subscription form named 'Default' already exists in this environment.");
      // The mapping section of a form under edition loads a page of APIs.
      expectApiSearches();
    });
  });

  describe('edit flow', () => {
    it('should load the form on selection, then update name and content on save', async () => {
      await init(true);
      const form = fakeSubscriptionForm({ id: 'form-a', name: 'Form A', gmdContent: 'Original content' });
      expectList([form]);
      expectGet(form);
      expectApiSearches();
      expect(fixture.componentInstance.nameControl.value).toBe('Form A');

      fixture.componentInstance.nameControl.setValue('Updated Form A');
      fixture.componentInstance.contentControl.setValue('Updated content');
      fixture.detectChanges();

      const saveButton = await harnessLoader.getHarness(MatButtonHarness.with({ selector: '[data-testid=subscription-form-save-button]' }));
      await saveButton.click();

      const updateReq = httpTestingController.expectOne({ method: 'PUT', url: `${baseUrl}/form-a` });
      expect(updateReq.request.body).toEqual({ name: 'Updated Form A', gmdContent: 'Updated content', apiIds: [] });
      const updated = { ...form, name: 'Updated Form A', gmdContent: 'Updated content' };
      updateReq.flush(updated);

      expect(snackBarService.success).toHaveBeenCalledWith('Subscription form updated successfully.');
      expectList([updated]);
      expect(fixture.componentInstance.hasUnsavedChanges()).toBe(false);
    });
  });

  describe('selection', () => {
    it('should load a different form when selecting a different row', async () => {
      await init(true);
      const formA = fakeSubscriptionForm({ id: 'form-a', name: 'Form A', gmdContent: 'Content A' });
      const formB = fakeSubscriptionForm({ id: 'form-b', name: 'Form B', gmdContent: 'Content B' });
      expectList([formA, formB]);
      expectGet(formA);

      fixture.debugElement.query(By.css('[data-testid=subscription-form-row-form-b]')).nativeElement.click();
      fixture.detectChanges();

      expectGet(formB);
      expect(fixture.componentInstance.nameControl.value).toBe('Form B');
      // The mapping section of a form under edition loads a page of APIs.
      expectApiSearches();
    });

    it('should clear the editor and keep Save disabled while the selected form is loading', async () => {
      await init(true);
      const formA = fakeSubscriptionForm({ id: 'form-a', name: 'Form A', gmdContent: 'Content A' });
      const formB = fakeSubscriptionForm({ id: 'form-b', name: 'Form B', gmdContent: 'Content B' });
      expectList([formA, formB]);
      expectGet(formA);

      fixture.debugElement.query(By.css('[data-testid=subscription-form-row-form-b]')).nativeElement.click();
      fixture.detectChanges();

      expect(fixture.componentInstance.nameControl.value).toBe('');
      expect(fixture.componentInstance.nameControl.disabled).toBe(true);
      expect(fixture.componentInstance.contentControl.disabled).toBe(true);
      expect(fixture.componentInstance.isSaveDisabled()).toBe(true);

      expectGet(formB);
      expect(fixture.componentInstance.nameControl.value).toBe('Form B');
      expect(fixture.componentInstance.nameControl.enabled).toBe(true);
      // The mapping section of a form under edition loads a page of APIs.
      expectApiSearches();
    });

    it('should never save the previous form over the selected one when loading it fails', async () => {
      await init(true);
      const formA = fakeSubscriptionForm({ id: 'form-a', name: 'Form A', gmdContent: 'Content A' });
      const formB = fakeSubscriptionForm({ id: 'form-b', name: 'Form B', gmdContent: 'Content B' });
      expectList([formA, formB]);
      expectGet(formA);

      fixture.debugElement.query(By.css('[data-testid=subscription-form-row-form-b]')).nativeElement.click();
      fixture.detectChanges();
      httpTestingController
        .expectOne({ method: 'GET', url: `${baseUrl}/form-b` })
        .flush({ message: 'Load failed' }, { status: 500, statusText: 'Server Error' });
      fixture.detectChanges();

      expect(snackBarService.error).toHaveBeenCalledWith('Load failed');
      expect(fixture.componentInstance.nameControl.value).toBe('');
      expect(fixture.componentInstance.contentControl.value).toBe('');
      expect(fixture.componentInstance.nameControl.disabled).toBe(true);
      expect(fixture.componentInstance.contentControl.disabled).toBe(true);

      fixture.componentInstance.save();
      httpTestingController.expectNone({ method: 'PUT' });
      // The mapping section of a form under edition loads a page of APIs.
      expectApiSearches();
    });

    it('should prompt to discard unsaved changes before switching selection', async () => {
      await init(true);
      const formA = fakeSubscriptionForm({ id: 'form-a', name: 'Form A', gmdContent: 'Content A' });
      const formB = fakeSubscriptionForm({ id: 'form-b', name: 'Form B', gmdContent: 'Content B' });
      expectList([formA, formB]);
      expectGet(formA);

      fixture.componentInstance.nameControl.setValue('Dirty name');
      fixture.detectChanges();

      fixture.debugElement.query(By.css('[data-testid=subscription-form-row-form-b]')).nativeElement.click();
      fixture.detectChanges();

      const dialog = await rootLoader.getHarness(MatDialogHarness);
      const discardButton = await dialog.getHarness(MatButtonHarness.with({ text: /Discard/ }));
      await discardButton.click();

      expectGet(formB);
      expect(fixture.componentInstance.nameControl.value).toBe('Form B');
      // The mapping section of a form under edition loads a page of APIs.
      expectApiSearches();
    });
  });

  describe('config errors', () => {
    const fieldStateWithConfigError = (severity: 'error' | 'warning') => ({
      id: 'field-1',
      fieldKey: 'key-1',
      valid: true,
      value: '',
      required: false,
      touched: false,
      validationErrors: [],
      configErrors: [
        severity === 'error'
          ? { code: 'emptyFieldKey' as const, message: 'Missing property', severity: 'error' as const }
          : { code: 'normalizedValue' as const, message: 'Missing property', severity: 'warning' as const },
      ],
    });

    const editLoadedForm = async () => {
      await init(true);
      const form = fakeSubscriptionForm({ id: 'form-a', name: 'Form A', gmdContent: 'Original content' });
      expectList([form]);
      expectGet(form);
      expectApiSearches();
      fixture.componentInstance.contentControl.setValue('Updated content');
      fixture.detectChanges();
      return harnessLoader.getHarness(MatButtonHarness.with({ selector: '[data-testid=subscription-form-save-button]' }));
    };

    it('should disable Save when critical config errors exist', async () => {
      const saveButton = await editLoadedForm();
      expect(await saveButton.isDisabled()).toBe(false);

      fixture.debugElement.injector.get(GMD_FORM_STATE_STORE).updateField(fieldStateWithConfigError('error'));
      fixture.detectChanges();

      expect(await saveButton.isDisabled()).toBe(true);
    });

    it('should keep Save enabled when only config warnings exist', async () => {
      const saveButton = await editLoadedForm();

      fixture.debugElement.injector.get(GMD_FORM_STATE_STORE).updateField(fieldStateWithConfigError('warning'));
      fixture.detectChanges();

      expect(await saveButton.isDisabled()).toBe(false);
    });
  });

  describe('panel resize', () => {
    const pressOnHandle = (key: string) => {
      const handle = fixture.debugElement.query(By.css('[data-testid=subscription-form-resize-handle]')).nativeElement;
      handle.dispatchEvent(new KeyboardEvent('keydown', { key }));
      fixture.detectChanges();
    };

    it('should resize the panel with the arrow keys within its bounds', async () => {
      await init(true);
      expectList([]);
      const initialWidth = fixture.componentInstance.panelWidth();

      pressOnHandle('ArrowLeft');
      expect(fixture.componentInstance.panelWidth()).toBeLessThan(initialWidth);

      pressOnHandle('ArrowRight');
      expect(fixture.componentInstance.panelWidth()).toBe(initialWidth);

      for (let i = 0; i < 50; i++) pressOnHandle('ArrowRight');
      expect(fixture.componentInstance.panelWidth()).toBe(600);
    });
  });

  describe('enable toggle', () => {
    it('should enable the form after confirmation', async () => {
      await init(true);
      const form = fakeSubscriptionForm({ id: 'form-a', name: 'Form A', enabled: false });
      expectList([form]);
      expectGet(form);
      expectApiSearches();

      const toggle = await harnessLoader.getHarness(MatSlideToggleHarness.with({ selector: '[data-testid=enable-toggle-form-a]' }));
      await toggle.toggle();

      const dialog = await rootLoader.getHarness(MatDialogHarness);
      const confirmButton = await dialog.getHarness(MatButtonHarness.with({ text: /Show/ }));
      await confirmButton.click();

      httpTestingController.expectOne({ method: 'POST', url: `${baseUrl}/form-a/_enable` }).flush({ ...form, enabled: true });

      expect(snackBarService.success).toHaveBeenCalledWith('Subscription form "Form A" is now visible to API consumers.');
      expectList([{ ...form, enabled: true }]);
    });

    it('should disable the form after confirmation', async () => {
      await init(true);
      const form = fakeSubscriptionForm({ id: 'form-a', name: 'Form A', enabled: true });
      expectList([form]);
      expectGet(form);
      expectApiSearches();

      const toggle = await harnessLoader.getHarness(MatSlideToggleHarness.with({ selector: '[data-testid=enable-toggle-form-a]' }));
      await toggle.toggle();

      const dialog = await rootLoader.getHarness(MatDialogHarness);
      const confirmButton = await dialog.getHarness(MatButtonHarness.with({ text: /Hide/ }));
      await confirmButton.click();

      httpTestingController.expectOne({ method: 'POST', url: `${baseUrl}/form-a/_disable` }).flush({ ...form, enabled: false });

      expect(snackBarService.success).toHaveBeenCalledWith('Subscription form "Form A" is now hidden from API consumers.');
      expectList([{ ...form, enabled: false }]);
    });

    it('should warn that the dedicated APIs lose their form when disabling a dedicated form', async () => {
      await init(true);
      const form = fakeSubscriptionForm({ id: 'form-a', name: 'Form A', enabled: true, apiIds: ['api-1', 'api-2'] });
      expectList([form]);
      expectGet(form);
      expectApiSearches();

      const toggle = await harnessLoader.getHarness(MatSlideToggleHarness.with({ selector: '[data-testid=enable-toggle-form-a]' }));
      await toggle.toggle();

      const dialog = await rootLoader.getHarness(MatDialogHarness);
      expect(await dialog.getText()).toContain('The 2 APIs it is dedicated to will have no subscription form until it is shown again.');
      await (await dialog.getHarness(MatButtonHarness.with({ text: /Cancel/ }))).click();
    });

    it('should not call the backend when the confirmation dialog is cancelled', async () => {
      await init(true);
      const form = fakeSubscriptionForm({ id: 'form-a', enabled: false });
      expectList([form]);
      expectGet(form);
      expectApiSearches();

      const toggle = await harnessLoader.getHarness(MatSlideToggleHarness.with({ selector: '[data-testid=enable-toggle-form-a]' }));
      await toggle.toggle();

      const dialog = await rootLoader.getHarness(MatDialogHarness);
      await dialog.close();

      expect(await toggle.isChecked()).toBe(false);
    });

    it('should keep the toggle on the current visibility when the backend call fails', async () => {
      await init(true);
      const form = fakeSubscriptionForm({ id: 'form-a', enabled: false });
      expectList([form]);
      expectGet(form);
      expectApiSearches();

      const toggle = await harnessLoader.getHarness(MatSlideToggleHarness.with({ selector: '[data-testid=enable-toggle-form-a]' }));
      await toggle.toggle();

      const dialog = await rootLoader.getHarness(MatDialogHarness);
      const confirmButton = await dialog.getHarness(MatButtonHarness.with({ text: /Show/ }));
      await confirmButton.click();

      httpTestingController
        .expectOne({ method: 'POST', url: `${baseUrl}/form-a/_enable` })
        .flush({ message: 'Boom' }, { status: 500, statusText: 'Internal Server Error' });

      expect(snackBarService.error).toHaveBeenCalledWith('Boom');
      expect(await toggle.isChecked()).toBe(false);
    });
  });

  describe('delete', () => {
    it('should delete a form from its row after confirmation, keeping the form under edition', async () => {
      await init(true);
      const firstForm = fakeSubscriptionForm({ id: 'form-a', name: 'Form A' });
      const otherForm = fakeSubscriptionForm({ id: 'form-b', name: 'Form B', apiIds: ['api-1'] });
      expectList([firstForm, otherForm]);
      expectGet(firstForm);
      expectApiSearches();

      await (await harnessLoader.getHarness(MatButtonHarness.with({ selector: '[data-testid=delete-form-button-form-b]' }))).click();

      const dialog = await rootLoader.getHarness(MatDialogHarness);
      expect(await (await dialog.host()).text()).toContain('The API it was dedicated to will have no subscription form.');
      await (await dialog.getHarness(MatButtonHarness.with({ text: /Delete/ }))).click();

      httpTestingController
        .expectOne({ method: 'DELETE', url: `${baseUrl}/form-b` })
        .flush(null, { status: 204, statusText: 'No Content' });

      expect(snackBarService.success).toHaveBeenCalledWith('Subscription form "Form B" has been deleted.');
      expectList([firstForm]);
      expect(fixture.componentInstance.selectedForm()?.id).toBe('form-a');
    });

    it('should select the first remaining form when the deleted form was the one under edition', async () => {
      await init(true);
      const firstForm = fakeSubscriptionForm({ id: 'form-a', name: 'Form A' });
      const otherForm = fakeSubscriptionForm({ id: 'form-b', name: 'Form B' });
      expectList([firstForm, otherForm]);
      expectGet(firstForm);
      expectApiSearches();
      fixture.debugElement.query(By.css('[data-testid=subscription-form-row-form-b]')).nativeElement.click();
      fixture.detectChanges();
      expectGet(otherForm);
      expectApiSearches();

      await (await harnessLoader.getHarness(MatButtonHarness.with({ selector: '[data-testid=delete-form-button-form-b]' }))).click();
      const dialog = await rootLoader.getHarness(MatDialogHarness);
      await (await dialog.getHarness(MatButtonHarness.with({ text: /Delete/ }))).click();
      httpTestingController
        .expectOne({ method: 'DELETE', url: `${baseUrl}/form-b` })
        .flush(null, { status: 204, statusText: 'No Content' });

      expectList([firstForm]);
      expectGet(firstForm);
      expectApiSearches();
      expect(fixture.componentInstance.selectedForm()?.id).toBe('form-a');
    });

    it('should not offer to delete a form without the delete permission, even with the update one', async () => {
      await init(true, false);
      const form = fakeSubscriptionForm({ id: 'form-a', name: 'Form A' });
      expectList([form]);
      expectGet(form);
      expectApiSearches();

      expect(fixture.debugElement.query(By.css('[data-testid=delete-form-button-form-a]'))).toBeNull();
    });
  });

  describe('mapped APIs', () => {
    const weather = { id: 'api-weather', name: 'Weather API' };
    const payments = { id: 'api-payments', name: 'Payments API' };

    /** The mapping table lives in the Assign APIs dialog: its checkboxes are in the overlay, not in the page. */
    function checkbox(apiId: string): Promise<MatCheckboxHarness> {
      return rootLoader.getHarness(MatCheckboxHarness.with({ selector: `[data-testid=api-checkbox-${apiId}]` }));
    }

    async function openAssignApis(apis = [weather, payments]): Promise<void> {
      await (await harnessLoader.getHarness(MatButtonHarness.with({ selector: '[data-testid=assign-apis-button]' }))).click();
      fixture.detectChanges();
      // The dialog searches the APIs of the environment to fill its table.
      expectApiSearches(apis);
    }

    async function clickInDialog(testId: string): Promise<void> {
      await (await rootLoader.getHarness(MatButtonHarness.with({ selector: `[data-testid=${testId}]` }))).click();
      fixture.detectChanges();
    }

    it('should check the APIs a form is mapped to when assigning them', async () => {
      await init(true);
      const form = fakeSubscriptionForm({ id: 'form-a', apiIds: ['api-weather'] });
      expectList([form]);
      expectGet(form);
      expectApiSearches([weather, payments]);

      await openAssignApis();

      expect(await (await checkbox('api-weather')).isChecked()).toBe(true);
      expect(await (await checkbox('api-payments')).isChecked()).toBe(false);
      expect(fixture.componentInstance.hasUnsavedChanges()).toBe(false);
    });

    it('should apply a mapping change to the edited form, and send it on save', async () => {
      await init(true);
      const form = fakeSubscriptionForm({
        id: 'form-a',
        name: 'Form A',
        gmdContent: 'Content',
        apiIds: ['api-weather'],
      });
      expectList([form]);
      expectGet(form);
      expectApiSearches([weather, payments]);

      await openAssignApis();
      await (await checkbox('api-payments')).check();
      await clickInDialog('assign-apis-apply-button');

      expect(fixture.componentInstance.hasUnsavedChanges()).toBe(true);

      const saveButton = await harnessLoader.getHarness(MatButtonHarness.with({ selector: '[data-testid=subscription-form-save-button]' }));
      await saveButton.click();

      const updateReq = httpTestingController.expectOne({ method: 'PUT', url: `${baseUrl}/form-a` });
      expect(updateReq.request.body).toEqual({ name: 'Form A', gmdContent: 'Content', apiIds: ['api-weather', 'api-payments'] });
      const updated = { ...form, apiIds: ['api-weather', 'api-payments'] };
      updateReq.flush(updated);
      expectList([updated]);
      expect(fixture.componentInstance.hasUnsavedChanges()).toBe(false);
    });

    it('should leave the form untouched when the dialog is cancelled', async () => {
      await init(true);
      const form = fakeSubscriptionForm({ id: 'form-a', name: 'Form A', apiIds: ['api-weather'] });
      expectList([form]);
      expectGet(form);
      expectApiSearches([weather, payments]);

      await openAssignApis();
      await (await checkbox('api-payments')).check();
      await clickInDialog('assign-apis-cancel-button');

      expect(fixture.componentInstance.hasUnsavedChanges()).toBe(false);

      await openAssignApis();
      expect(await (await checkbox('api-payments')).isChecked()).toBe(false);
    });

    it('should not let the APIs be assigned before the selected form has loaded', async () => {
      await init(true);
      const form = fakeSubscriptionForm({ id: 'form-a', apiIds: ['api-weather'] });
      expectList([form]);

      // The detail request is still in flight: the mapping to edit is not known yet.
      const assignButton = await harnessLoader.getHarness(MatButtonHarness.with({ selector: '[data-testid=assign-apis-button]' }));
      expect(await assignButton.isDisabled()).toBe(true);

      expectGet(form);
      expectApiSearches([weather, payments]);

      expect(await assignButton.isDisabled()).toBe(false);
    });

    it('should keep a mapped API the user cannot see when the mapping is changed and saved', async () => {
      await init(true);
      const form = fakeSubscriptionForm({
        id: 'form-a',
        name: 'Form A',
        gmdContent: 'Content',
        apiIds: ['api-weather', 'api-private'],
      });
      expectList([form]);
      expectGet(form);
      // The search only returns the APIs the user can see: 'api-private' exists but is left out.
      expectApiSearches([weather, payments]);

      await openAssignApis();

      const dialog = await rootLoader.getHarness(MatDialogHarness);
      expect(await dialog.getContentText()).toContain('1 mapped API is not listed');

      await (await checkbox('api-payments')).check();
      await clickInDialog('assign-apis-apply-button');

      await (await harnessLoader.getHarness(MatButtonHarness.with({ selector: '[data-testid=subscription-form-save-button]' }))).click();

      const updateReq = httpTestingController.expectOne({ method: 'PUT', url: `${baseUrl}/form-a` });
      expect(updateReq.request.body).toEqual({
        name: 'Form A',
        gmdContent: 'Content',
        apiIds: ['api-weather', 'api-private', 'api-payments'],
      });
      const updated = { ...form, apiIds: ['api-weather', 'api-private', 'api-payments'] };
      updateReq.flush(updated);
      expectList([updated]);
    });

    it('should not report the mapped APIs as not listed when their lookup fails', async () => {
      await init(true);
      const form = fakeSubscriptionForm({ id: 'form-a', apiIds: ['api-weather'] });
      expectList([form]);
      expectGet(form);
      httpTestingController
        .match(request => request.method === 'POST' && request.url === `${CONSTANTS_TESTING.env.v2BaseURL}/apis/_search`)
        .forEach(req => req.flush({ message: 'Internal error' }, { status: 500, statusText: 'Internal Server Error' }));
      fixture.detectChanges();

      await openAssignApis();

      const dialog = await rootLoader.getHarness(MatDialogHarness);
      expect(await dialog.getContentText()).not.toContain('not listed');
    });

    it('should not let an API be mapped when another form already has it', async () => {
      await init(true);
      const form = fakeSubscriptionForm({ id: 'form-a', name: 'Form A', apiIds: [] });
      const partners = fakeSubscriptionForm({ id: 'form-b', name: 'Partners', apiIds: ['api-payments'] });
      expectList([form, partners]);
      expectGet(form);
      expectApiSearches([weather, payments]);

      await openAssignApis();

      expect(await (await checkbox('api-payments')).isDisabled()).toBe(true);
      expect(await (await checkbox('api-weather')).isDisabled()).toBe(false);
    });
  });

  describe('preview for an API', () => {
    const facilityField = `<gmd-checkbox-group fieldKey="facility" options="{#api.metadata['facilities']}:ZAB"></gmd-checkbox-group>`;
    const apis = [
      { id: 'api-1', name: 'Weather' },
      { id: 'api-2', name: 'Payments' },
    ];

    function expectResolvedOptions(form: SubscriptionForm, apiId: string, resolvedOptions: Record<string, string[]>): void {
      fixture.detectChanges();
      const req = httpTestingController.expectOne({ method: 'GET', url: `${baseUrl}/${form.id}?apiId=${apiId}` });
      req.flush({ ...form, resolvedOptions });
      fixture.detectChanges();
    }

    async function renderedPreview(): Promise<string> {
      fixture.detectChanges();
      await fixture.whenStable();
      return (await harnessLoader.getHarness(GraviteeMarkdownViewerHarness)).getRenderedHtml();
    }

    function previewApiSelect(): Promise<MatSelectHarness | null> {
      return harnessLoader.getHarnessOrNull(MatSelectHarness.with({ selector: '[data-testid="subscription-form-preview-api-select"]' }));
    }

    /** Clicks the option itself: the harness would wait for the request the choice sends, which the test answers. */
    async function pickPreviewApi(name: string): Promise<void> {
      await (await previewApiSelect())!.open();
      const option = Array.from(document.querySelectorAll<HTMLElement>('mat-option')).find(element => element.textContent?.trim() === name);
      option!.click();
      fixture.detectChanges();
    }

    it('should preview the options resolved for the first API the form is dedicated to', async () => {
      await init(true);
      const form = fakeSubscriptionForm({ id: 'form-a', gmdContent: facilityField, apiIds: ['api-1', 'api-2'] });
      expectList([form]);
      expectGet(form);
      expectApiSearches(apis);

      expectResolvedOptions(form, 'api-1', { facility: ['ZAB', 'ZBW', 'ZDC'] });

      const preview = await renderedPreview();
      expect(preview).toContain('ZBW');
      expect(preview).toContain('ZDC');
      expect(await (await previewApiSelect())!.getValueText()).toEqual('Weather');
    });

    it('should preview the options resolved for the API picked', async () => {
      await init(true);
      const form = fakeSubscriptionForm({ id: 'form-a', gmdContent: facilityField, apiIds: ['api-1', 'api-2'] });
      expectList([form]);
      expectGet(form);
      expectApiSearches(apis);
      expectResolvedOptions(form, 'api-1', { facility: ['ZAB', 'ZBW'] });

      await pickPreviewApi('Payments');
      expectResolvedOptions(form, 'api-2', { facility: ['ZAB', 'KJFK'] });

      const preview = await renderedPreview();
      expect(preview).toContain('KJFK');
      expect(preview).not.toContain('ZBW');
    });

    it('should preview the fallback values when no API is picked', async () => {
      await init(true);
      const form = fakeSubscriptionForm({ id: 'form-a', gmdContent: facilityField, apiIds: ['api-1'] });
      expectList([form]);
      expectGet(form);
      expectApiSearches(apis);
      expectResolvedOptions(form, 'api-1', { facility: ['ZAB', 'ZBW'] });

      await pickPreviewApi('None (fallback values)');

      const preview = await renderedPreview();
      expect(preview).toContain('ZAB');
      expect(preview).not.toContain('ZBW');
      expect(await (await previewApiSelect())!.getValueText()).toEqual('None (fallback values)');
    });

    it('should preview the fallback values without asking for an API when the form is dedicated to none', async () => {
      await init(true);
      const form = fakeSubscriptionForm({ id: 'form-a', gmdContent: facilityField, apiIds: [] });
      expectList([form]);
      expectGet(form);
      expectApiSearches(apis);

      const preview = await renderedPreview();
      expect(preview).toContain('ZAB');
      const select = (await previewApiSelect())!;
      expect(await select.isDisabled()).toBe(true);
      expect(await select.getValueText()).toEqual('None (fallback values)');
    });

    it('should explain that only the APIs saved with the form can be picked', async () => {
      await init(true);
      const form = fakeSubscriptionForm({ id: 'form-a', gmdContent: facilityField, apiIds: [] });
      expectList([form]);
      expectGet(form);
      expectApiSearches(apis);

      const tooltip = await harnessLoader.getHarness(
        MatTooltipHarness.with({ selector: '[data-testid="subscription-form-preview-api-field"]' }),
      );
      await tooltip.show();
      expect(await tooltip.getTooltipText()).toEqual(
        'EL options are resolved with the metadata of this API. Only the APIs saved with the form are listed: assign an API, then save the form.',
      );
    });

    it('should not offer to preview for an API when the saved form has no EL options', async () => {
      await init(true);
      const form = fakeSubscriptionForm({ id: 'form-a', apiIds: ['api-1'] });
      expectList([form]);
      expectGet(form);
      expectApiSearches(apis);

      expect(await previewApiSelect()).toBeNull();
    });

    it('should not offer the APIs the user cannot see', async () => {
      await init(true);
      const form = fakeSubscriptionForm({ id: 'form-a', gmdContent: facilityField, apiIds: ['api-1', 'api-2'] });
      expectList([form]);
      expectGet(form);
      // The search only returns Payments: Weather is outside the user's scope.
      expectApiSearches([{ id: 'api-2', name: 'Payments' }]);

      expectResolvedOptions(form, 'api-2', { facility: ['ZAB', 'KJFK'] });

      const select = (await previewApiSelect())!;
      await select.open();
      const options = await select.getOptions();
      expect(await Promise.all(options.map(option => option.getText()))).toEqual(['None (fallback values)', 'Payments']);
    });

    it('should preview the first API again when a save unassigns the API picked', async () => {
      await init(true);
      const form = fakeSubscriptionForm({ id: 'form-a', gmdContent: facilityField, apiIds: ['api-1', 'api-2'] });
      expectList([form]);
      expectGet(form);
      expectApiSearches(apis);
      expectResolvedOptions(form, 'api-1', { facility: ['ZAB'] });
      await pickPreviewApi('Payments');
      expectResolvedOptions(form, 'api-2', { facility: ['ZAB', 'KJFK'] });

      fixture.componentInstance.selectedApis.set([{ id: 'api-1', name: 'Weather' }]);
      fixture.componentInstance.save();
      httpTestingController.expectOne({ method: 'PUT', url: `${baseUrl}/form-a` }).flush({ ...form, apiIds: ['api-1'] });
      expectList([{ ...form, apiIds: ['api-1'] }]);

      expectResolvedOptions(form, 'api-1', { facility: ['ZAB', 'ZBW'] });
    });

    it('should resolve the options again once the form is saved', async () => {
      await init(true);
      const form = fakeSubscriptionForm({ id: 'form-a', gmdContent: facilityField, apiIds: ['api-1'] });
      expectList([form]);
      expectGet(form);
      expectApiSearches(apis);
      expectResolvedOptions(form, 'api-1', { facility: ['ZAB'] });

      const savedContent = facilityField.replace('facilities', 'sites');
      fixture.componentInstance.contentControl.setValue(savedContent);
      fixture.componentInstance.save();
      httpTestingController.expectOne({ method: 'PUT', url: `${baseUrl}/form-a` }).flush({ ...form, gmdContent: savedContent });
      expectList([{ ...form, gmdContent: savedContent }]);

      expectResolvedOptions(form, 'api-1', { facility: ['ZAB', 'SITE'] });
    });

    it('should preview the first API of the next form selected, whatever was picked on the previous one', async () => {
      await init(true);
      const formA = fakeSubscriptionForm({ id: 'form-a', name: 'Form A', gmdContent: facilityField, apiIds: ['api-1'] });
      const formB = fakeSubscriptionForm({ id: 'form-b', name: 'Form B', gmdContent: facilityField, apiIds: ['api-2', 'api-1'] });
      expectList([formA, formB]);
      expectGet(formA);
      expectApiSearches(apis);
      expectResolvedOptions(formA, 'api-1', { facility: ['ZAB'] });
      await pickPreviewApi('None (fallback values)');

      fixture.debugElement.query(By.css('[data-testid=subscription-form-row-form-b]')).nativeElement.click();
      fixture.detectChanges();
      expectGet(formB);
      expectApiSearches(apis);

      expectResolvedOptions(formB, 'api-2', { facility: ['ZAB', 'KJFK'] });
    });

    it('should show the error and keep the fallback values when the options cannot be resolved', async () => {
      await init(true);
      const form = fakeSubscriptionForm({ id: 'form-a', gmdContent: facilityField, apiIds: ['api-1'] });
      expectList([form]);
      expectGet(form);
      expectApiSearches(apis);

      fixture.detectChanges();
      httpTestingController
        .expectOne({ method: 'GET', url: `${baseUrl}/form-a?apiId=api-1` })
        .flush({ message: "API 'api-1' is not assigned to the subscription form 'form-a'." }, { status: 400, statusText: 'Bad Request' });
      fixture.detectChanges();

      expect(snackBarService.error).toHaveBeenCalledWith("API 'api-1' is not assigned to the subscription form 'form-a'.");
      expect(await renderedPreview()).toContain('ZAB');
    });

    it('should explain that the metadata of the API cannot be read when the user lacks the right', async () => {
      await init(true);
      const form = fakeSubscriptionForm({ id: 'form-a', gmdContent: facilityField, apiIds: ['api-1'] });
      expectList([form]);
      expectGet(form);
      expectApiSearches(apis);

      fixture.detectChanges();
      httpTestingController
        .expectOne({ method: 'GET', url: `${baseUrl}/form-a?apiId=api-1` })
        .flush({ message: 'You do not have sufficient rights to access this resource' }, { status: 403, statusText: 'Forbidden' });
      fixture.detectChanges();

      expect(snackBarService.error).toHaveBeenCalledWith(
        'You cannot read the metadata of this API: the preview shows the fallback values of its EL options.',
      );
      expect(await renderedPreview()).toContain('ZAB');
    });

    it('should not offer to preview for an API when the EL of the saved form is not in the options of a field', async () => {
      await init(true);
      const form = fakeSubscriptionForm({
        id: 'form-a',
        gmdContent: `Plans: {#api.metadata['plans']}\n\n<gmd-select fieldKey="plan" options="Basic,Pro"></gmd-select>`,
        apiIds: ['api-1'],
      });
      expectList([form]);
      expectGet(form);
      expectApiSearches(apis);

      expect(await previewApiSelect()).toBeNull();
    });

    it('should only offer the APIs the saved form is dedicated to', async () => {
      await init(true);
      const form = fakeSubscriptionForm({ id: 'form-a', gmdContent: facilityField, apiIds: ['api-1'] });
      expectList([form]);
      expectGet(form);
      expectApiSearches(apis);
      expectResolvedOptions(form, 'api-1', { facility: ['ZAB', 'ZBW'] });

      fixture.componentInstance.selectedApis.update(selected => [...selected, { id: 'api-2', name: 'Payments' }]);
      fixture.detectChanges();

      const select = (await previewApiSelect())!;
      await select.open();
      const options = await select.getOptions();
      expect(await Promise.all(options.map(option => option.getText()))).toEqual(['None (fallback values)', 'Weather']);
    });
  });
});
