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
import { CommonModule } from '@angular/common';
import { Component, computed, effect, ElementRef, inject, input, signal, viewChild } from '@angular/core';

import { filterOptions, findOptionIgnoringCase, joinValues, splitValues } from './gmd-select-options';
import { GmdConfigError, GmdFieldErrorCode, GmdFieldState } from '../../models/formField';
import { GMD_RESOLVED_OPTIONS } from '../../services/gmd-resolved-options';
import { GmdFormFieldBase } from '../form-field-base/gmd-form-field-base.component';
import {
  elFallbackErrors,
  elOptions,
  emptyFieldKeyErrors,
  isElExpression,
  parseBoolean,
  parseFlag,
  safeWholeValuePattern,
} from '../form-helpers';

const MAX_VISIBLE_TAGS = 20;
const VALUE_SEPARATOR = ',';
const SEPARATOR_IN_VALUE_MESSAGE = 'A value cannot contain a comma.';
const PATTERN_MISMATCH_MESSAGE = 'Value does not match the required format.';

type ComboboxItem = { kind: 'create'; value: string } | { kind: 'option'; value: string };

@Component({
  selector: 'gmd-select',
  imports: [CommonModule],
  templateUrl: './gmd-select.component.html',
  styleUrl: './gmd-select.component.scss',
  standalone: true,
})
export class GmdSelectComponent extends GmdFormFieldBase {
  private readonly resolvedOptions = inject(GMD_RESOLVED_OPTIONS, { optional: true });
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);

  // Inputs
  fieldKey = input<string | undefined>();
  name = input<string>('');
  label = input<string | undefined>();
  value = input<string | undefined>();
  required = input(false, { transform: parseBoolean });
  options = input<string>('');
  disabled = input(false, { transform: parseBoolean });
  multiple = input(false, { transform: parseFlag });
  searchable = input(false, { transform: parseFlag });
  addTag = input(false, { transform: parseFlag });
  pattern = input<string | undefined>();

  // State
  protected readonly internalValue = signal<string>('');
  protected readonly selectedValues = signal<string[]>([]);
  protected readonly touched = signal<boolean>(false);
  protected readonly isOpen = signal<boolean>(false);
  protected readonly query = signal<string>('');
  protected readonly activeIndex = signal<number>(-1);
  private readonly listbox = viewChild<ElementRef<HTMLElement>>('listbox');

  // Computed
  // Only free values are checked, so the pattern has no effect without add-tag.
  private readonly patternResult = computed(() => safeWholeValuePattern(this.addTag() ? this.pattern() : undefined));

  configErrors = computed<GmdConfigError[]>(() => {
    const errors = [...emptyFieldKeyErrors(this.fieldKey()), ...elFallbackErrors(this.options())];
    const patternError = this.patternResult().error;
    if (patternError) {
      errors.push({
        code: 'invalidRegex',
        message: patternError.message,
        severity: 'error',
        field: 'pattern',
        value: patternError.pattern,
      });
    }
    return errors;
  });

  validationErrors = computed<GmdFieldErrorCode[]>(() => {
    const errs: GmdFieldErrorCode[] = [];
    const values = this.multiple() ? this.selectedValues() : [this.internalValue().trim()].filter(value => value.length > 0);

    if (this.required() && values.length === 0) errs.push('required');
    if (values.some(value => !this.isAcceptedValue(value))) errs.push('pattern');

    return errs;
  });

  valid = computed(() => this.validationErrors().length === 0);

  errorMessages = computed<string[]>(() => {
    const errs = this.validationErrors();
    const msgs: string[] = [];

    for (const e of errs) {
      switch (e) {
        case 'required':
          msgs.push('This field is required.');
          break;
        case 'pattern':
          msgs.push(PATTERN_MISMATCH_MESSAGE);
          break;
      }
    }
    return msgs;
  });

  optionsVM = computed(() => {
    const opts = this.options();
    if (!opts) return [];

    if (isElExpression(opts)) {
      return elOptions(opts, this.resolvedOptions?.()[(this.fieldKey() ?? '').trim()]);
    }

    // Decode HTML entities (Angular should do this automatically, but be safe)
    // The renderer service encodes quotes in options attribute to prevent DOMParser truncation
    const decodedOpts = opts
      .replace(/&quot;/g, '"')
      .replace(/&#39;/g, "'")
      .replace(/&amp;/g, '&')
      .replace(/&lt;/g, '<')
      .replace(/&gt;/g, '>');

    return decodedOpts
      .split(',')
      .map(opt => opt.trim())
      .filter(opt => opt.length > 0);
  });

  // The combobox ids must stay unique when `name` is omitted; the native select keeps its name-based ids.
  protected controlId = computed(() => (this.isCombobox() ? this.name() || `gmd-select-${this.id}` : this.name()));
  protected errorId = computed(() => `${this.controlId()}-error`);
  protected labelId = computed(() => `${this.controlId()}-label`);
  protected listboxId = computed(() => `${this.controlId()}-listbox`);
  protected hasErrors = computed(() => this.touched() && this.errorMessages().length > 0);

  protected readonly isCombobox = computed(() => this.multiple() || this.searchable() || this.addTag());
  protected readonly isTypeable = computed(() => this.searchable() || this.addTag());
  protected readonly selectedSet = computed(() => new Set(this.multiple() ? this.selectedValues() : [this.internalValue()]));
  protected readonly filteredOptions = computed(() => filterOptions(this.optionsVM(), this.query()));
  private readonly typedNewValue = computed<string | null>(() => {
    const typed = this.query().trim();
    if (!this.addTag() || typed.length === 0) return null;
    const acceptedSelectedValues = [...this.selectedSet()].filter(value => this.isAcceptedValue(value));
    const known = [...this.optionsVM(), ...acceptedSelectedValues];
    return findOptionIgnoringCase(known, typed) === undefined ? typed : null;
  });
  protected readonly typedValueError = computed<string | null>(() => {
    if (this.addTag() && this.query().includes(VALUE_SEPARATOR)) return SEPARATOR_IN_VALUE_MESSAGE;
    const typed = this.typedNewValue();
    return typed === null || this.isAcceptedValue(typed) ? null : PATTERN_MISMATCH_MESSAGE;
  });
  protected readonly tagCandidate = computed(() => (this.typedValueError() ? null : this.typedNewValue()));
  protected readonly items = computed<ComboboxItem[]>(() => {
    const candidate = this.tagCandidate();
    const options = this.filteredOptions().map(value => ({ kind: 'option' as const, value }));
    return candidate === null ? options : [{ kind: 'create' as const, value: candidate }, ...options];
  });
  protected readonly initialActiveIndex = computed(() => {
    const typed = this.query().trim().toLowerCase();
    const exactMatch = this.items().findIndex(item => item.kind === 'option' && item.value.toLowerCase() === typed);
    if (typed.length > 0 && exactMatch >= 0) return exactMatch;
    return this.items().length > 0 ? 0 : -1;
  });
  protected readonly activeOptionId = computed(() => {
    const index = this.activeIndex();
    return this.isOpen() && index >= 0 && index < this.items().length ? this.optionId(index) : null;
  });
  protected readonly canSelectAll = computed(() => {
    const selected = this.selectedSet();
    return this.filteredOptions().some(option => !selected.has(option));
  });
  protected readonly visibleTags = computed(() => this.selectedValues().slice(0, MAX_VISIBLE_TAGS));
  protected readonly hiddenTagCount = computed(() => Math.max(0, this.selectedValues().length - MAX_VISIBLE_TAGS));
  protected readonly inputText = computed(() => {
    if (this.isOpen() || this.multiple()) return this.query();
    return this.internalValue();
  });
  protected readonly placeholder = computed(() => {
    if (this.multiple() && this.selectedValues().length > 0 && !this.isOpen()) return '';
    if (this.addTag()) return 'Search or add a value';
    return this.searchable() ? 'Search' : 'Select';
  });

  // Init/sync from provided value
  private readonly valueSync = effect(() => {
    const v = this.value();
    if (v === undefined) return;

    if (this.multiple()) {
      this.selectedValues.set(splitValues(String(v)));
    } else {
      this.internalValue.set(String(v));
    }
  });

  onChange(event: Event) {
    const value = (event.target as HTMLSelectElement | null)?.value ?? '';
    this.internalValue.set(value);
  }

  onBlur() {
    this.touched.set(true);
  }

  open() {
    if (this.disabled() || this.isOpen()) return;
    this.isOpen.set(true);
    this.activeIndex.set(this.initialActiveIndex());
  }

  close() {
    this.isOpen.set(false);
    this.query.set('');
    this.activeIndex.set(-1);
  }

  onFocusOut(event: FocusEvent) {
    if (!this.isCombobox()) return;
    const next = event.relatedTarget as Node | null;
    if (next && this.host.nativeElement.contains(next)) return;
    this.close();
    this.touched.set(true);
  }

  onQueryInput(event: Event) {
    this.query.set((event.target as HTMLInputElement | null)?.value ?? '');
    this.isOpen.set(true);
    this.activeIndex.set(this.initialActiveIndex());
  }

  onKeydown(event: KeyboardEvent) {
    switch (event.key) {
      case 'ArrowDown':
        event.preventDefault();
        if (!this.isOpen()) {
          this.open();
          return;
        }
        this.activeIndex.update(index => Math.min(index + 1, this.items().length - 1));
        this.revealActiveOption();
        return;
      case 'ArrowUp':
        event.preventDefault();
        this.activeIndex.update(index => Math.max(index - 1, 0));
        this.revealActiveOption();
        return;
      case 'Enter':
        event.preventDefault();
        this.chooseActiveItem();
        return;
      case 'Escape':
        if (this.isOpen()) {
          event.preventDefault();
          this.close();
        }
        return;
      case 'Backspace':
        if (this.multiple() && this.query().length === 0 && this.selectedValues().length > 0) {
          this.selectedValues.update(values => values.slice(0, -1));
        }
        return;
    }
  }

  chooseItem(item: ComboboxItem) {
    if (item.kind === 'create') {
      this.addTypedValue(item.value);
      return;
    }
    this.chooseOption(item.value);
  }

  removeValue(value: string) {
    this.selectedValues.update(values => values.filter(v => v !== value));
  }

  selectAllFiltered() {
    const current = this.selectedValues();
    const added = this.filteredOptions().filter(option => !current.includes(option));
    this.selectedValues.set([...current, ...added]);
  }

  clearSelection() {
    if (this.multiple()) {
      this.selectedValues.set([]);
    } else {
      this.internalValue.set('');
    }
  }

  protected optionId(index: number): string {
    return `${this.controlId()}-option-${index}`;
  }

  protected trackProperties(): void {
    this.fieldKey();
    this.internalValue();
    this.selectedValues();
    this.multiple();
    this.required();
    this.pattern();
    this.disabled();
  }

  protected buildFieldState(): GmdFieldState {
    return {
      id: this.id,
      fieldKey: (this.fieldKey() ?? '').trim(),
      value: this.multiple() ? joinValues(this.selectedValues()) : this.internalValue(),
      valid: this.valid(),
      required: this.required(),
      touched: this.touched(),
      validationErrors: this.validationErrors(),
      configErrors: this.configErrors(),
    };
  }

  protected isDisabled(): boolean {
    return this.disabled();
  }

  private isAcceptedValue(value: string): boolean {
    const regex = this.patternResult().regex;
    return !regex || regex.test(value) || this.optionsVM().includes(value);
  }

  private revealActiveOption() {
    const option = this.listbox()?.nativeElement.children.item(this.activeIndex());
    option?.scrollIntoView?.({ block: 'nearest' });
  }

  private chooseActiveItem() {
    const item = this.items()[this.activeIndex()];
    if (this.isOpen() && item) {
      this.chooseItem(item);
    }
  }

  private chooseOption(option: string) {
    if (!this.multiple()) {
      this.internalValue.set(option);
      this.close();
      return;
    }
    this.selectedValues.update(values => (values.includes(option) ? values.filter(v => v !== option) : [...values, option]));
  }

  private addTypedValue(typed: string) {
    if (this.multiple()) {
      this.selectedValues.update(values => (values.includes(typed) ? values : [...values, typed]));
      this.query.set('');
      this.activeIndex.set(this.initialActiveIndex());
      return;
    }
    this.internalValue.set(typed);
    this.close();
  }
}
