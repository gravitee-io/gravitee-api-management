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
import { TestbedHarnessEnvironment } from '@angular/cdk/testing/testbed';
import { Component, inject, Input, OnDestroy, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { FormControl, ReactiveFormsModule } from '@angular/forms';

import { GmdFormEditorComponent } from './gmd-form-editor.component';
import { ConfigureTestingGmdFormEditor } from './gmd-form-editor.component.harness';
import { GraviteeMarkdownViewerHarness } from '../gravitee-markdown-viewer/gravitee-markdown-viewer.harness';
import { GraviteeMarkdownViewerModule } from '../gravitee-markdown-viewer/gravitee-markdown-viewer.module';
import { GMD_FORM_STATE_STORE, provideGmdFormStore } from '../services/gmd-form-state.store';

@Component({
  selector: 'gmd-monaco-editor',
  template: '<div class="mock-monaco">{{ value }}</div>',
  standalone: true,
})
class MockMonacoEditorComponent {
  @Input() value = '';
  @Input() readOnly = false;
}

@Component({
  selector: 'gmd-viewer',
  template: '<div class="mock-viewer">{{ content }}</div>',
  standalone: true,
})
/** Mimics a rendered GMD field: the preview owns the field, and unregisters it when destroyed. */
class MockGmdViewerComponent implements OnDestroy {
  private readonly store = inject(GMD_FORM_STATE_STORE);

  @Input() content = '';

  ngOnDestroy(): void {
    this.store.removeField('field-1');
  }
}

describe('GmdFormEditorComponent', () => {
  let component: GmdFormEditorComponent;
  let fixture: ComponentFixture<GmdFormEditorComponent>;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [GmdFormEditorComponent, MockMonacoEditorComponent, MockGmdViewerComponent],
      providers: [provideGmdFormStore()],
    })
      .overrideComponent(GmdFormEditorComponent, {
        remove: { imports: [GraviteeMarkdownViewerModule] },
        add: { imports: [MockGmdViewerComponent] },
      })
      .compileComponents();

    fixture = TestBed.createComponent(GmdFormEditorComponent);
    component = fixture.componentInstance;
    fixture.detectChanges();
  });

  it('should create', () => {
    expect(component).toBeTruthy();
  });

  it('should render gmd-form-host component', () => {
    const hostElement = fixture.nativeElement.querySelector('gmd-form-host');
    expect(hostElement).toBeTruthy();
  });

  it('should render gmd-form-validation-panel component', () => {
    const panelElement = fixture.nativeElement.querySelector('gmd-form-validation-panel');
    expect(panelElement).toBeTruthy();
  });

  it('should render gmd-viewer component inside host', () => {
    const viewerElement = fixture.nativeElement.querySelector('gmd-viewer');
    expect(viewerElement).toBeTruthy();
  });

  it('should hide the preview when the consumer turns it off', () => {
    fixture.componentRef.setInput('showPreview', false);
    fixture.detectChanges();

    const preview: HTMLElement = fixture.nativeElement.querySelector('.container__preview');
    expect(preview.hidden).toBe(true);
    expect(fixture.nativeElement.querySelector('gmd-monaco-editor')).toBeTruthy();
  });

  it('should keep the form fields registered when the preview is hidden', () => {
    const store = TestBed.inject(GMD_FORM_STATE_STORE);
    store.updateField({
      id: 'field-1',
      fieldKey: 'app_name',
      valid: false,
      value: '',
      required: true,
      touched: false,
      validationErrors: [],
      configErrors: [],
    });
    expect(store.requiredFieldsCount()).toBe(1);

    fixture.componentRef.setInput('showPreview', false);
    fixture.detectChanges();

    expect(store.requiredFieldsCount()).toBe(1);
    expect(store.formValid()).toBe(false);
  });

  it('should pass content to gmd-form-host', () => {
    component.value = 'test markdown';
    fixture.detectChanges();

    const hostElements = fixture.nativeElement.querySelectorAll('gmd-form-host');
    expect(hostElements.length).toBeGreaterThan(0);
  });

  it('should pass content to gmd-viewer', () => {
    component.value = 'test markdown';
    fixture.detectChanges();

    const viewerElement = fixture.nativeElement.querySelector('gmd-viewer');
    expect(viewerElement).toBeTruthy();
  });

  it('should update value on change', () => {
    const onChangeSpy = jest.fn();
    component.registerOnChange(onChangeSpy);

    component.onValueChange('new content');

    expect(component.value).toBe('new content');
    expect(onChangeSpy).toHaveBeenCalledWith('new content');
  });

  it('should call onTouched when touched', () => {
    const onTouchedSpy = jest.fn();
    component.registerOnTouched(onTouchedSpy);

    component.onTouched();

    expect(onTouchedSpy).toHaveBeenCalled();
  });

  it('should write value', () => {
    component.writeValue('test value');
    expect(component.value).toBe('test value');
  });

  it('should handle null value in writeValue', () => {
    component.writeValue(null);
    // Should not throw error
    expect(component).toBeTruthy();
  });

  it('should set disabled state', () => {
    component.setDisabledState(true);
    expect(component.isDisabled).toBe(true);

    component.setDisabledState(false);
    expect(component.isDisabled).toBe(false);
  });

  it('should have monaco editor with correct bindings', () => {
    component.value = 'test content';
    component.isDisabled = false;
    fixture.detectChanges();

    const monacoElement = fixture.nativeElement.querySelector('gmd-monaco-editor');
    expect(monacoElement).toBeTruthy();
  });

  it('should render validation panel inside the same host as viewer', () => {
    const hostElement = fixture.nativeElement.querySelector('gmd-form-host');
    const viewerElement = fixture.nativeElement.querySelector('gmd-viewer');
    const panelElement = fixture.nativeElement.querySelector('gmd-form-validation-panel');

    // Both viewer and panel should be within the same host
    expect(hostElement).toBeTruthy();
    expect(viewerElement).toBeTruthy();
    expect(panelElement).toBeTruthy();

    // Check that they share the same parent host
    const hostElements = fixture.nativeElement.querySelectorAll('gmd-form-host');
    expect(hostElements.length).toBe(1); // Only one host wrapping both
  });
});

@Component({
  template: `<gmd-form-editor [formControl]="content" [resolvedOptions]="resolvedOptions()" />`,
  imports: [GmdFormEditorComponent, ReactiveFormsModule],
})
class ResolvedOptionsHostComponent {
  readonly content = new FormControl(
    `<gmd-checkbox-group fieldKey="facility" options="{#api.metadata['facilities']}:ZAB"></gmd-checkbox-group>`,
  );
  readonly resolvedOptions = signal<Record<string, string[]>>({});
}

describe('GmdFormEditorComponent preview with resolved options', () => {
  let fixture: ComponentFixture<ResolvedOptionsHostComponent>;

  beforeEach(async () => {
    TestBed.configureTestingModule({
      imports: [ResolvedOptionsHostComponent],
      providers: [provideGmdFormStore()],
    });
    ConfigureTestingGmdFormEditor();
    await TestBed.compileComponents();

    fixture = TestBed.createComponent(ResolvedOptionsHostComponent);
    fixture.detectChanges();
    await fixture.whenStable();
  });

  async function renderedPreview(): Promise<string> {
    fixture.detectChanges();
    await fixture.whenStable();
    const viewer = await TestbedHarnessEnvironment.loader(fixture).getHarness(GraviteeMarkdownViewerHarness);
    return viewer.getRenderedHtml();
  }

  it('should preview the fallback options of an EL field when none are resolved', async () => {
    const preview = await renderedPreview();

    expect(preview).toContain('ZAB');
    expect(preview).not.toContain('ZBW');
  });

  it('should preview the options resolved for the field key of an EL field', async () => {
    fixture.componentInstance.resolvedOptions.set({ facility: ['ZAB', 'ZBW', 'ZDC'] });

    const preview = await renderedPreview();

    expect(preview).toContain('ZBW');
    expect(preview).toContain('ZDC');
  });
});
