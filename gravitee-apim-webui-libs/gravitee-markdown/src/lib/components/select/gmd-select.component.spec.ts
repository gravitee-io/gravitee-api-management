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
import { HarnessLoader } from '@angular/cdk/testing';
import { TestbedHarnessEnvironment } from '@angular/cdk/testing/testbed';
import { Component, input, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { GmdSelectComponent } from './gmd-select.component';
import { GmdSelectComponentHarness } from './gmd-select.component.harness';
import { GMD_FORM_STATE_STORE } from '../../services/gmd-form-state.store';
import { GMD_RESOLVED_OPTIONS } from '../../services/gmd-resolved-options';

@Component({
  template: `
    <gmd-select
      [fieldKey]="fieldKey()"
      [name]="name()"
      [label]="label()"
      [value]="value()"
      [required]="required()"
      [options]="options()"
      [disabled]="disabled()"
      [multiple]="multiple()"
      [searchable]="searchable()"
      [addTag]="addTag()"
      [pattern]="pattern()"
    />
  `,
  standalone: true,
  imports: [GmdSelectComponent],
})
class TestHostComponent {
  fieldKey = input<string | undefined>();
  name = input<string>('test-select');
  label = input<string | undefined>();
  value = input<string | undefined>();
  required = input<boolean>(false);
  options = input<string>('');
  disabled = input<boolean>(false);
  multiple = input<boolean | string | undefined>(undefined);
  searchable = input<boolean | string | undefined>(undefined);
  addTag = input<boolean | string | undefined>(undefined);
  pattern = input<string | undefined>();
}

describe('GmdSelectComponent', () => {
  let fixture: ComponentFixture<TestHostComponent>;
  let component: TestHostComponent;
  let selectComponent: GmdSelectComponent;
  let loader: HarnessLoader;
  let harness: GmdSelectComponentHarness;

  let mockStore: { updateField: jest.Mock; removeField: jest.Mock };
  const resolvedOptions = signal<Record<string, string[]>>({});

  beforeEach(async () => {
    mockStore = {
      updateField: jest.fn(),
      removeField: jest.fn(),
    };
    resolvedOptions.set({});

    await TestBed.configureTestingModule({
      imports: [TestHostComponent],
      providers: [
        { provide: GMD_FORM_STATE_STORE, useValue: mockStore },
        { provide: GMD_RESOLVED_OPTIONS, useValue: resolvedOptions },
      ],
    }).compileComponents();

    fixture = TestBed.createComponent(TestHostComponent);
    component = fixture.componentInstance;
    selectComponent = fixture.debugElement.query(p => p.name === 'gmd-select')?.componentInstance;
    loader = TestbedHarnessEnvironment.loader(fixture);
    harness = await loader.getHarness(GmdSelectComponentHarness);
    fixture.detectChanges();
  });

  it('should create', () => {
    expect(component).toBeTruthy();
    expect(selectComponent).toBeTruthy();
  });

  it('should initialize with default values', () => {
    expect(selectComponent.value()).toBeUndefined();
    expect(selectComponent.required()).toBe(false);
    expect(selectComponent.disabled()).toBe(false);
  });

  it('should display label when provided', async () => {
    fixture.componentRef.setInput('label', 'Test Select');
    fixture.detectChanges();

    const label = await harness.getLabel();
    expect(label).toContain('Test Select');
  });

  it('should show required indicator when required is true', async () => {
    fixture.componentRef.setInput('label', 'Test Select');
    fixture.componentRef.setInput('required', true);
    fixture.detectChanges();

    const hasIndicator = await harness.hasRequiredIndicator();
    expect(hasIndicator).toBe(true);
  });

  describe('Options parsing', () => {
    it('should parse EL fallback options for preview', () => {
      fixture.componentRef.setInput('options', "{#api.metadata['countries']}:France,Spain");
      fixture.detectChanges();

      const options = selectComponent.optionsVM();
      expect(options).toEqual(['France', 'Spain']);
    });

    it('should show the options resolved for its field key instead of the EL fallback', () => {
      resolvedOptions.set({ country: ['France', 'Germany', 'Italy'] });
      fixture.componentRef.setInput('fieldKey', 'country');
      fixture.componentRef.setInput('options', "{#api.metadata['countries']}:France,Spain");
      fixture.detectChanges();

      expect(selectComponent.optionsVM()).toEqual(['France', 'Germany', 'Italy']);
    });

    it('should keep the EL fallback when no options are resolved for its field key', () => {
      resolvedOptions.set({ other: ['Germany'], country: [] });
      fixture.componentRef.setInput('fieldKey', 'country');
      fixture.componentRef.setInput('options', "{#api.metadata['countries']}:France,Spain");
      fixture.detectChanges();

      expect(selectComponent.optionsVM()).toEqual(['France', 'Spain']);
    });

    it('should ignore resolved options when its options are not an EL expression', () => {
      resolvedOptions.set({ country: ['Germany'] });
      fixture.componentRef.setInput('fieldKey', 'country');
      fixture.componentRef.setInput('options', 'France,Spain');
      fixture.detectChanges();

      expect(selectComponent.optionsVM()).toEqual(['France', 'Spain']);
    });

    it('should parse comma-separated options', () => {
      fixture.componentRef.setInput('options', 'option1,option2,option3');
      fixture.detectChanges();

      const options = selectComponent.optionsVM();
      expect(options).toEqual(['option1', 'option2', 'option3']);
    });

    it('should decode HTML entities in options', () => {
      // Test with HTML entities in comma-separated format (as they would appear after DOMParser encoding)
      fixture.componentRef.setInput('options', 'option &quot;one&quot;,option &#39;two&#39;');
      fixture.detectChanges();

      const options = selectComponent.optionsVM();
      expect(options).toEqual(['option "one"', "option 'two'"]);
    });

    it('should handle empty options', () => {
      fixture.componentRef.setInput('options', '');
      fixture.detectChanges();

      const options = selectComponent.optionsVM();
      expect(options).toEqual([]);
    });

    it('should trim whitespace from comma-separated options', () => {
      fixture.componentRef.setInput('options', 'option1 , option2 , option3');
      fixture.detectChanges();

      const options = selectComponent.optionsVM();
      expect(options).toEqual(['option1', 'option2', 'option3']);
    });

    it('should render options in template', async () => {
      fixture.componentRef.setInput('options', 'option1,option2');
      fixture.detectChanges();

      const count = await harness.getOptionCount();
      // +1 for the default "-- Select --" option
      expect(count).toBe(3);
    });
  });

  describe('Config errors', () => {
    it('should return missingElFallback when EL options have no fallback values', () => {
      fixture.componentRef.setInput('fieldKey', 'country');
      fixture.componentRef.setInput('options', "{#api.metadata['countries']}");
      fixture.detectChanges();

      expect(selectComponent.configErrors()).toContainEqual(
        expect.objectContaining({
          code: 'missingElFallback',
          severity: 'error',
          field: 'options',
        }),
      );
    });
  });

  it('should update value when option is selected', async () => {
    fixture.componentRef.setInput('options', 'option1,option2');
    fixture.detectChanges();

    await harness.selectOptionByValue('option1');
    fixture.detectChanges();

    const value = await harness.getValue();
    expect(value).toBe('option1');
  });

  it('should be disabled when disabled input is true', async () => {
    fixture.componentRef.setInput('options', 'option1,option2');
    fixture.componentRef.setInput('disabled', true);
    fixture.detectChanges();

    const isDisabled = await harness.isDisabled();
    expect(isDisabled).toBe(true);
  });

  describe('Validation', () => {
    it('should be valid when not required and empty', () => {
      fixture.componentRef.setInput('required', false);
      fixture.detectChanges();

      expect(selectComponent.valid()).toBe(true);
      expect(selectComponent.validationErrors().length).toBe(0);
    });

    it('should be invalid when required and no option selected', () => {
      fixture.componentRef.setInput('required', true);
      fixture.componentRef.setInput('options', 'option1,option2');
      fixture.detectChanges();

      expect(selectComponent.valid()).toBe(false);
      expect(selectComponent.validationErrors()).toContain('required');
    });

    it('should be valid when required and option selected', () => {
      fixture.componentRef.setInput('required', true);
      fixture.componentRef.setInput('options', 'option1,option2');
      fixture.componentRef.setInput('value', 'option1');
      fixture.detectChanges();

      expect(selectComponent.valid()).toBe(true);
      expect(selectComponent.validationErrors().length).toBe(0);
    });

    it('should show error messages when touched and invalid', async () => {
      fixture.componentRef.setInput('required', true);
      fixture.componentRef.setInput('options', 'option1,option2');
      fixture.detectChanges();

      await harness.blur();
      fixture.detectChanges();

      const errorMessages = await harness.getErrorMessages();
      expect(errorMessages.length).toBeGreaterThan(0);
      expect(errorMessages[0]).toBe('This field is required.');
    });
  });

  describe('Store updates', () => {
    it('should update store when fieldKey is set and value changes', async () => {
      fixture.componentRef.setInput('fieldKey', 'test-key');
      fixture.componentRef.setInput('options', 'option1,option2');
      fixture.detectChanges();

      await harness.selectOptionByValue('option1');
      fixture.detectChanges();

      expect(mockStore.updateField).toHaveBeenLastCalledWith(
        expect.objectContaining({
          fieldKey: 'test-key',
          value: 'option1',
          valid: true,
        }),
      );
    });

    it('should update store with validation errors when invalid', async () => {
      fixture.componentRef.setInput('fieldKey', 'test-key');
      fixture.componentRef.setInput('required', true);
      fixture.componentRef.setInput('options', 'option1,option2');
      fixture.detectChanges();

      await harness.blur();
      fixture.detectChanges();

      expect(mockStore.updateField).toHaveBeenLastCalledWith(
        expect.objectContaining({
          fieldKey: 'test-key',
          valid: false,
          validationErrors: expect.arrayContaining(['required']),
        }),
      );
    });
  });

  describe('Initial value synchronization', () => {
    it('should sync and update value from input', async () => {
      fixture.componentRef.setInput('options', 'option1,option2');
      fixture.componentRef.setInput('value', 'option1');
      fixture.detectChanges();

      expect(await harness.getValue()).toBe('option1');

      fixture.componentRef.setInput('value', 'option2');
      fixture.detectChanges();

      expect(await harness.getValue()).toBe('option2');
    });
  });

  describe('Default rendering', () => {
    it('should keep the native select when no combobox option is set', async () => {
      fixture.componentRef.setInput('fieldKey', 'plan');
      fixture.componentRef.setInput('options', 'Basic,Pro');
      fixture.detectChanges();

      expect(await harness.isCombobox()).toBe(false);
      await harness.selectOptionByValue('Pro');
      fixture.detectChanges();

      expect(mockStore.updateField).toHaveBeenLastCalledWith(expect.objectContaining({ fieldKey: 'plan', value: 'Pro' }));
    });

    it('should keep the native select when combobox options are set to "false"', async () => {
      fixture.componentRef.setInput('options', 'Basic,Pro');
      fixture.componentRef.setInput('multiple', 'false');
      fixture.componentRef.setInput('searchable', 'false');
      fixture.componentRef.setInput('addTag', 'false');
      fixture.detectChanges();

      expect(await harness.isCombobox()).toBe(false);
    });
  });

  describe('multiple', () => {
    beforeEach(() => {
      fixture.componentRef.setInput('fieldKey', 'airport');
      fixture.componentRef.setInput('options', 'KLAX,KJFK,EGLL');
      fixture.componentRef.setInput('multiple', '');
      fixture.detectChanges();
    });

    it('should accept the bare attribute as enabled', async () => {
      expect(await harness.isCombobox()).toBe(true);
    });

    it('should submit the chosen values sorted and comma-separated', async () => {
      await harness.openPanel();
      await harness.clickOption('KLAX');
      await harness.clickOption('EGLL');
      fixture.detectChanges();

      expect(await harness.getTags()).toEqual(['KLAX', 'EGLL']);
      expect(mockStore.updateField).toHaveBeenLastCalledWith(expect.objectContaining({ fieldKey: 'airport', value: 'EGLL,KLAX' }));
    });

    it('should unselect an option chosen twice', async () => {
      await harness.openPanel();
      await harness.clickOption('KLAX');
      await harness.clickOption('KLAX');

      expect(await harness.getTags()).toEqual([]);
      expect(mockStore.updateField).toHaveBeenLastCalledWith(expect.objectContaining({ value: '' }));
    });

    it('should keep the panel open while choosing several options', async () => {
      await harness.openPanel();
      await harness.clickOption('KLAX');

      expect(await harness.isPanelOpen()).toBe(true);
      expect(await harness.getSelectedOptions()).toEqual(['KLAX']);
    });

    it('should remove a value from its tag', async () => {
      fixture.componentRef.setInput('value', 'KLAX,KJFK');
      fixture.detectChanges();

      await harness.removeTag('KLAX');

      expect(await harness.getTags()).toEqual(['KJFK']);
      expect(mockStore.updateField).toHaveBeenLastCalledWith(expect.objectContaining({ value: 'KJFK' }));
    });

    it('should preselect the comma-separated value', async () => {
      fixture.componentRef.setInput('value', 'KJFK, EGLL');
      fixture.detectChanges();

      expect(await harness.getTags()).toEqual(['KJFK', 'EGLL']);
      expect(mockStore.updateField).toHaveBeenLastCalledWith(expect.objectContaining({ value: 'EGLL,KJFK' }));
    });

    it('should select all options and clear them, with a counter', async () => {
      await harness.openPanel();
      expect(await harness.getSelectedCount()).toBe('0 selected');

      await harness.clickSelectAll();
      expect(await harness.getSelectedCount()).toBe('3 selected');
      expect(await (await harness.getSelectAllButton()).getProperty('disabled')).toBe(true);
      expect(mockStore.updateField).toHaveBeenLastCalledWith(expect.objectContaining({ value: 'EGLL,KJFK,KLAX' }));

      await harness.clickClear();
      expect(await harness.getSelectedCount()).toBe('0 selected');
      expect(mockStore.updateField).toHaveBeenLastCalledWith(expect.objectContaining({ value: '' }));
    });

    it('should remove the last value with Backspace in an empty search', async () => {
      fixture.componentRef.setInput('value', 'KLAX,KJFK');
      fixture.detectChanges();

      await harness.pressKey('Backspace');

      expect(await harness.getTags()).toEqual(['KLAX']);
    });

    it('should be invalid when required and nothing is chosen', async () => {
      fixture.componentRef.setInput('required', true);
      fixture.detectChanges();

      await harness.leaveCombobox();
      fixture.detectChanges();

      expect(await harness.getErrorMessages()).toEqual(['This field is required.']);
      expect(mockStore.updateField).toHaveBeenLastCalledWith(
        expect.objectContaining({ valid: false, validationErrors: ['required'], touched: true }),
      );
    });

    it('should show only the first 20 tags and count the others', async () => {
      const options = Array.from({ length: 25 }, (_, index) => `A${String(index).padStart(2, '0')}`);
      fixture.componentRef.setInput('options', options.join(','));
      fixture.componentRef.setInput('value', options.join(','));
      fixture.detectChanges();

      expect((await harness.getTags()).length).toBe(20);
      expect(await harness.getHiddenTagCount()).toBe('+5');
    });

    it('should not accept a typed value', async () => {
      expect(await (await harness.getSearchInput()).getProperty('readOnly')).toBe(true);
    });

    it('should be valid when required and a value is chosen', async () => {
      fixture.componentRef.setInput('required', true);
      fixture.componentRef.setInput('value', 'KJFK');
      fixture.detectChanges();

      expect(mockStore.updateField).toHaveBeenLastCalledWith(expect.objectContaining({ valid: true, validationErrors: [] }));
    });

    it('should keep the tags when Backspace edits a non-empty search', async () => {
      fixture.componentRef.setInput('searchable', true);
      fixture.componentRef.setInput('value', 'KLAX,KJFK');
      fixture.detectChanges();

      await harness.search('K');
      await harness.pressKey('Backspace');

      expect(await harness.getTags()).toEqual(['KLAX', 'KJFK']);
    });

    it('should keep the panel open when the panel itself is clicked', async () => {
      await harness.openPanel();
      const counter: HTMLElement = fixture.nativeElement.querySelector('[data-testid="gmd-select-selected-count"]');
      const mousedown = new MouseEvent('mousedown', { bubbles: true, cancelable: true });

      counter.dispatchEvent(mousedown);

      expect(mousedown.defaultPrevented).toBe(true);
    });

    it('should neither open nor allow removing tags when disabled', async () => {
      fixture.componentRef.setInput('value', 'KLAX');
      fixture.componentRef.setInput('disabled', true);
      fixture.detectChanges();

      await harness.openPanel();

      expect(await harness.isPanelOpen()).toBe(false);
      expect(fixture.nativeElement.querySelector('[data-testid="gmd-select-tag-remove-KLAX"]')).toBeNull();
    });

    it('should give unique ids to selects without a name', async () => {
      fixture.componentRef.setInput('name', '');
      fixture.componentRef.setInput('label', 'Airports');
      fixture.detectChanges();

      const input = await harness.getSearchInput();
      const inputId = await input.getProperty<string>('id');
      expect(inputId).toMatch(/^gmd-select-\d+$/);
      expect(await input.getAttribute('aria-labelledby')).toBe(`${inputId}-label`);
      expect(await input.getAttribute('aria-controls')).toBe(`${inputId}-listbox`);
    });
  });

  describe('searchable', () => {
    const airports = Array.from({ length: 200 }, (_, index) => `K${String(index).padStart(3, '0')}`);

    beforeEach(() => {
      fixture.componentRef.setInput('fieldKey', 'airport');
      fixture.componentRef.setInput('options', airports.join(','));
      fixture.componentRef.setInput('searchable', 'true');
      fixture.detectChanges();
    });

    it('should list every option when the search is empty', async () => {
      await harness.openPanel();

      expect((await harness.getListedOptions()).length).toBe(200);
    });

    it('should filter options case-insensitively', async () => {
      await harness.search('k19');

      expect(await harness.getListedOptions()).toEqual(airports.filter(a => a.startsWith('K19')));
    });

    it('should choose the active option with the keyboard and close the panel', async () => {
      await harness.search('K150');
      await harness.pressKey('Enter');
      fixture.detectChanges();

      expect(await harness.isPanelOpen()).toBe(false);
      expect(await harness.getInputText()).toBe('K150');
      expect(mockStore.updateField).toHaveBeenLastCalledWith(expect.objectContaining({ fieldKey: 'airport', value: 'K150' }));
    });

    it('should choose the exact match rather than the first option containing the search', async () => {
      fixture.componentRef.setInput('options', 'AKJFK,KJFK');
      fixture.detectChanges();

      await harness.search('kjfk');
      await harness.pressKey('Enter');

      expect(mockStore.updateField).toHaveBeenLastCalledWith(expect.objectContaining({ value: 'KJFK' }));
    });

    it('should move the active option with the arrow keys', async () => {
      await harness.search('K00');
      await harness.pressKey('ArrowDown');
      await harness.pressKey('ArrowDown');
      await harness.pressKey('ArrowUp');
      await harness.pressKey('Enter');

      expect(mockStore.updateField).toHaveBeenLastCalledWith(expect.objectContaining({ value: 'K001' }));
    });

    it('should scroll the active option into view', async () => {
      const scrollIntoView = jest.fn();
      const original = Element.prototype.scrollIntoView;
      Element.prototype.scrollIntoView = scrollIntoView;

      try {
        await harness.openPanel();
        await harness.pressKey('ArrowDown');

        expect(scrollIntoView).toHaveBeenCalledWith({ block: 'nearest' });
        expect(scrollIntoView.mock.contexts[0]).toHaveProperty('id', 'test-select-option-1');
      } finally {
        Element.prototype.scrollIntoView = original;
      }
    });

    it('should not choose a value that is not an option', async () => {
      await harness.search('ZZZZ');
      await harness.pressKey('Enter');

      expect(await harness.getListedOptions()).toEqual([]);
      expect(await harness.getAddTagLabel()).toBeNull();
      expect(mockStore.updateField).toHaveBeenLastCalledWith(expect.objectContaining({ value: '' }));
    });

    it('should close the panel with Escape', async () => {
      await harness.openPanel();
      await harness.pressKey('Escape');

      expect(await harness.isPanelOpen()).toBe(false);
    });

    it('should clear the chosen value', async () => {
      fixture.componentRef.setInput('value', 'K001');
      fixture.detectChanges();

      await harness.clickClearValue();

      expect(mockStore.updateField).toHaveBeenLastCalledWith(expect.objectContaining({ value: '' }));
    });

    it('should select all the filtered options in multiple mode', async () => {
      fixture.componentRef.setInput('multiple', true);
      fixture.detectChanges();

      await harness.search('K19');
      await harness.clickSelectAll();

      expect(await harness.getSelectedCount()).toBe('10 selected');
      expect(await harness.getTags()).toEqual(airports.filter(a => a.startsWith('K19')));
    });

    it('should search the options resolved for its field key', async () => {
      resolvedOptions.set({ airport: ['KJFK', 'KLAX'] });
      fixture.componentRef.setInput('options', "{#api.metadata['airports']}:EGLL");
      fixture.detectChanges();

      await harness.search('jf');

      expect(await harness.getListedOptions()).toEqual(['KJFK']);
    });
  });

  describe('add-tag', () => {
    beforeEach(() => {
      fixture.componentRef.setInput('fieldKey', 'airport');
      fixture.componentRef.setInput('options', 'KLAX,KJFK');
      fixture.componentRef.setInput('addTag', '');
      fixture.detectChanges();
    });

    it('should accept a typed value that is not an option', async () => {
      await harness.search('EGLL');

      expect(await harness.getAddTagLabel()).toContain('Add "EGLL"');
      await harness.pressKey('Enter');
      fixture.detectChanges();

      expect(mockStore.updateField).toHaveBeenLastCalledWith(expect.objectContaining({ fieldKey: 'airport', value: 'EGLL' }));
    });

    it('should accept typing without searchable', async () => {
      expect(await (await harness.getSearchInput()).getProperty('readOnly')).toBe(false);
    });

    it('should pick the option matching the typed value ignoring case, not one containing it', async () => {
      fixture.componentRef.setInput('options', 'Europe/Paris,Paris');
      fixture.detectChanges();

      await harness.search('paris');
      await harness.pressKey('Enter');

      expect(mockStore.updateField).toHaveBeenLastCalledWith(expect.objectContaining({ value: 'Paris' }));
    });

    it('should not offer to add a value already chosen in multiple mode', async () => {
      fixture.componentRef.setInput('multiple', true);
      fixture.componentRef.setInput('value', 'LFPG');
      fixture.detectChanges();

      await harness.search('lfpg');

      expect(await harness.getAddTagLabel()).toBeNull();
    });

    it('should not report a comma without add-tag', async () => {
      fixture.componentRef.setInput('addTag', false);
      fixture.componentRef.setInput('searchable', true);
      fixture.detectChanges();

      await harness.search('A,B');

      expect(await harness.getTypedValueError()).toBeNull();
    });

    it('should still suggest the matching options', async () => {
      await harness.search('K');

      expect(await harness.getListedOptions()).toEqual(['KLAX', 'KJFK']);
    });

    it('should not offer to add a value that matches an option ignoring case', async () => {
      await harness.search('kjfk');

      expect(await harness.getAddTagLabel()).toBeNull();
      await harness.pressKey('Enter');
      expect(mockStore.updateField).toHaveBeenLastCalledWith(expect.objectContaining({ value: 'KJFK' }));
    });

    it('should refuse a typed value containing a comma', async () => {
      await harness.search('EGLL,LFPG');

      expect(await harness.getTypedValueError()).toBe('A value cannot contain a comma.');
      expect(await harness.getAddTagLabel()).toBeNull();
      await harness.pressKey('Enter');
      expect(mockStore.updateField).toHaveBeenLastCalledWith(expect.objectContaining({ value: '' }));
    });

    it('should add several typed values in multiple mode', async () => {
      fixture.componentRef.setInput('multiple', true);
      fixture.detectChanges();

      await harness.search('LFPG');
      await harness.clickAddTag();
      await harness.search('EGLL');
      await harness.pressKey('Enter');
      await harness.clickOption('KLAX');

      expect(await harness.getTags()).toEqual(['LFPG', 'EGLL', 'KLAX']);
      expect(await harness.getInputText()).toBe('');
      expect(mockStore.updateField).toHaveBeenLastCalledWith(expect.objectContaining({ value: 'EGLL,KLAX,LFPG' }));
    });

    it('should accept a free value when there are no options', async () => {
      fixture.componentRef.setInput('options', '');
      fixture.detectChanges();

      await harness.search('anything');
      await harness.pressKey('Enter');

      expect(mockStore.updateField).toHaveBeenLastCalledWith(expect.objectContaining({ value: 'anything' }));
    });
  });

  describe('pattern', () => {
    const FORMAT_MESSAGE = 'Value does not match the required format.';

    beforeEach(() => {
      fixture.componentRef.setInput('fieldKey', 'code');
      fixture.componentRef.setInput('options', 'KLAX,other');
      fixture.componentRef.setInput('addTag', true);
      fixture.componentRef.setInput('pattern', '^[A-Z]{4}$');
      fixture.detectChanges();
    });

    it('should report a typed value that does not match while it is typed, and not add it', async () => {
      await harness.search('eg');

      expect(await harness.getTypedValueError()).toBe(FORMAT_MESSAGE);
      expect(await harness.getAddTagLabel()).toBeNull();
      expect(fixture.nativeElement.querySelector('[role="alert"]').textContent).toBe(FORMAT_MESSAGE);
      expect(fixture.nativeElement.textContent).not.toContain('No results');
      await harness.pressKey('Enter');
      expect(mockStore.updateField).toHaveBeenLastCalledWith(expect.objectContaining({ value: '' }));
    });

    it('should add a typed value that matches', async () => {
      await harness.search('EGLL');

      expect(await harness.getTypedValueError()).toBeNull();
      await harness.pressKey('Enter');
      expect(mockStore.updateField).toHaveBeenLastCalledWith(expect.objectContaining({ value: 'EGLL', valid: true }));
    });

    it('should ignore the spaces around the typed value and the pattern', async () => {
      fixture.componentRef.setInput('pattern', ' [A-Z]{4} ');
      fixture.detectChanges();

      await harness.search(' EGLL ');

      expect(await harness.getTypedValueError()).toBeNull();
      expect(await harness.getAddTagLabel()).toContain('Add "EGLL"');
    });

    it.each([true, false])('should not report an empty search (multiple: %s)', async multiple => {
      fixture.componentRef.setInput('multiple', multiple);
      fixture.detectChanges();

      await harness.openPanel();

      expect(await harness.getTypedValueError()).toBeNull();
      expect(await harness.getAddTagLabel()).toBeNull();
    });

    it('should still say that a search without add-tag has no results', async () => {
      fixture.componentRef.setInput('addTag', false);
      fixture.componentRef.setInput('searchable', true);
      fixture.detectChanges();

      await harness.search('zzz');

      expect(fixture.nativeElement.textContent).toContain('No results');
    });

    it('should report the comma rather than the format when the typed value has one', async () => {
      await harness.search('a,b');

      expect(await harness.getTypedValueError()).toBe('A value cannot contain a comma.');
    });

    it('should still list the options matching a typed value that is refused', async () => {
      await harness.search('oth');

      expect(await harness.getListedOptions()).toEqual(['other']);
      expect(await harness.getTypedValueError()).toBe(FORMAT_MESSAGE);
    });

    it('should accept a listed option that does not match', async () => {
      await harness.search('OTHER');

      expect(await harness.getTypedValueError()).toBeNull();
      await harness.pressKey('Enter');
      expect(mockStore.updateField).toHaveBeenLastCalledWith(expect.objectContaining({ value: 'other', valid: true }));
    });

    it('should accept an option resolved for its field key that does not match', () => {
      resolvedOptions.set({ code: ['resolved'] });
      fixture.componentRef.setInput('options', "{#api.metadata['codes']}:KLAX");
      fixture.componentRef.setInput('value', 'resolved');
      fixture.detectChanges();

      expect(selectComponent.validationErrors()).toEqual([]);
    });

    it.each(['EGLLX', 'xEGLL'])('should match the whole value when the pattern has no anchors (%s)', async typed => {
      fixture.componentRef.setInput('pattern', 'EGLL|LFPG');
      fixture.detectChanges();

      await harness.search(typed);

      expect(await harness.getTypedValueError()).toBe(FORMAT_MESSAGE);
    });

    it('should make the field invalid when its initial value does not match', async () => {
      fixture.componentRef.setInput('value', 'egll');
      fixture.detectChanges();
      await harness.leaveCombobox();
      fixture.detectChanges();

      expect(mockStore.updateField).toHaveBeenLastCalledWith(expect.objectContaining({ valid: false, validationErrors: ['pattern'] }));
      expect(await harness.getErrorMessages()).toEqual([FORMAT_MESSAGE]);
    });

    it('should ignore the spaces around the initial value', () => {
      fixture.componentRef.setInput('value', ' EGLL ');
      fixture.detectChanges();

      expect(selectComponent.validationErrors()).toEqual([]);
    });

    it.each([
      { multiple: false, expected: 'EGLL' },
      { multiple: true, expected: 'EGLL,egll' },
    ])(
      'should let the user add a value that differs from a refused one by its case (multiple: $multiple)',
      async ({ multiple, expected }) => {
        fixture.componentRef.setInput('multiple', multiple);
        fixture.componentRef.setInput('value', 'egll');
        fixture.detectChanges();

        await harness.search('EGLL');
        await harness.pressKey('Enter');

        expect(mockStore.updateField).toHaveBeenLastCalledWith(expect.objectContaining({ value: expected }));
      },
    );

    it('should check each value, not the joined string, in multiple mode', () => {
      fixture.componentRef.setInput('multiple', true);
      fixture.componentRef.setInput('value', 'EGLL,LFPG,other');
      fixture.detectChanges();
      expect(selectComponent.validationErrors()).toEqual([]);

      fixture.componentRef.setInput('value', 'EGLL,lfpg');
      fixture.detectChanges();
      expect(selectComponent.validationErrors()).toEqual(['pattern']);
    });

    it('should ignore the pattern without add-tag', () => {
      fixture.componentRef.setInput('addTag', false);
      fixture.componentRef.setInput('pattern', '[invalid');
      fixture.componentRef.setInput('value', 'unknown');
      fixture.detectChanges();

      expect(selectComponent.validationErrors()).toEqual([]);
      expect(selectComponent.configErrors()).toEqual([]);
    });

    it.each(['[invalid', 'a)(b'])(
      'should report an invalid pattern to the form author and check nothing, as gmd-input does (%s)',
      async pattern => {
        fixture.componentRef.setInput('pattern', pattern);
        fixture.detectChanges();

        expect(selectComponent.configErrors()).toEqual([
          expect.objectContaining({ code: 'invalidRegex', severity: 'error', field: 'pattern', value: pattern }),
        ]);
        await harness.search('anything');
        expect(await harness.getTypedValueError()).toBeNull();
        expect(await harness.getAddTagLabel()).toContain('Add "anything"');
      },
    );
  });

  describe('ARIA attributes', () => {
    it('should set aria-required when required', async () => {
      fixture.componentRef.setInput('required', true);
      fixture.detectChanges();

      const ariaRequired = await harness.getAriaRequired();
      expect(ariaRequired).toBe('true');
    });

    it('should set aria-invalid and aria-describedby when has errors', async () => {
      fixture.componentRef.setInput('options', 'option1,option2');
      fixture.componentRef.setInput('required', true);
      fixture.detectChanges();

      await harness.blur();
      fixture.detectChanges();

      const ariaInvalid = await harness.getAriaInvalid();
      const ariaDescribedby = await harness.getAriaDescribedby();
      expect(ariaInvalid).toBe('true');
      expect(ariaDescribedby).toBeTruthy();
    });

    it('should expose the combobox state', async () => {
      fixture.componentRef.setInput('label', 'Airport');
      fixture.componentRef.setInput('options', 'KLAX,KJFK');
      fixture.componentRef.setInput('searchable', true);
      fixture.detectChanges();

      const input = await harness.getSearchInput();
      expect(await input.getAttribute('aria-expanded')).toBe('false');
      expect(await input.getAttribute('aria-labelledby')).toBe('test-select-label');

      await harness.openPanel();

      expect(await input.getAttribute('aria-expanded')).toBe('true');
      expect(await input.getAttribute('aria-controls')).toBe('test-select-listbox');
      expect(await input.getAttribute('aria-activedescendant')).toBe('test-select-option-0');
    });

    it('should not set aria-invalid when valid', async () => {
      fixture.componentRef.setInput('options', 'option1,option2');
      fixture.componentRef.setInput('required', false);
      fixture.detectChanges();

      await harness.blur();
      fixture.detectChanges();

      const ariaInvalid = await harness.getAriaInvalid();
      expect(ariaInvalid).toBeNull();
    });
  });
});
