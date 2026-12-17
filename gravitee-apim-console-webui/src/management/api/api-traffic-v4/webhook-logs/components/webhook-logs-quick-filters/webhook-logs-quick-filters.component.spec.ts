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
import { beforeEach, describe, expect, it, jest } from '@jest/globals';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { NoopAnimationsModule } from '@angular/platform-browser/animations';
import moment from 'moment';

import { WebhookLogsQuickFiltersComponent } from './webhook-logs-quick-filters.component';

import { Constants } from '../../../../../../entities/Constants';
import { CONSTANTS_TESTING, GioTestingModule } from '../../../../../../shared/testing';
import { NONE_PERIOD } from '../../../runtime-logs/models';

describe('WebhookLogsQuickFiltersComponent', () => {
  let fixture: ComponentFixture<WebhookLogsQuickFiltersComponent>;
  let component: WebhookLogsQuickFiltersComponent;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [WebhookLogsQuickFiltersComponent, NoopAnimationsModule, GioTestingModule],
      providers: [
        {
          provide: Constants,
          useValue: CONSTANTS_TESTING,
        },
      ],
    }).compileComponents();

    fixture = TestBed.createComponent(WebhookLogsQuickFiltersComponent);
    component = fixture.componentInstance;
    component.initialValues = {};
    fixture.detectChanges();
  });

  it('should create', () => {
    expect(component).toBeTruthy();
  });

  it('should initialize form with statuses as strings when initialValues contains number statuses', () => {
    const newFixture = TestBed.createComponent(WebhookLogsQuickFiltersComponent);
    const newComponent = newFixture.componentInstance;
    newComponent.initialValues = {
      statuses: [200, 404, 500],
    };
    newComponent.ngOnInit();
    newFixture.detectChanges();

    const statusesValue = newComponent.quickFiltersForm?.get('statuses')?.value;
    expect(statusesValue).toEqual(['200', '404', '500']);
  });

  it('should emit filters when form changes', () => {
    const filtersSpy = jest.spyOn(component.filtersChanged, 'emit');
    component.onApplicationCache([
      { value: 'app-1', label: 'Application One' },
      { value: 'app-2', label: 'Application Two' },
    ]);
    filtersSpy.mockClear();

    component.quickFiltersForm.setValue({
      statuses: ['200', '500'],
      applications: ['app-1'],
      period: NONE_PERIOD,
    });

    expect(filtersSpy).toHaveBeenCalledWith({
      statuses: [200, 500],
      applications: [{ value: 'app-1', label: 'Application One' }],
    });
  });

  describe('Discarded status', () => {
    it('should offer Discarded first in the status filter', () => {
      const statusSelectTrigger: HTMLElement = fixture.nativeElement.querySelector(
        'mat-select[aria-label="Filter by HTTP Status"] .mat-mdc-select-trigger',
      );
      statusSelectTrigger.click();
      fixture.detectChanges();

      const options = document.querySelectorAll('.quick-filters__status-panel mat-option');
      expect(options[0].textContent?.trim()).toBe('Discarded');
    });

    it('should emit discarded alongside the selected status codes', () => {
      const filtersSpy = jest.spyOn(component.filtersChanged, 'emit');

      component.quickFiltersForm.setValue({ statuses: ['discarded', '500'], applications: [], period: NONE_PERIOD });

      expect(filtersSpy).toHaveBeenLastCalledWith({ statuses: [500], discarded: true, applications: undefined });
    });

    it('should emit discarded alone without status codes', () => {
      const filtersSpy = jest.spyOn(component.filtersChanged, 'emit');

      component.quickFiltersForm.setValue({ statuses: ['discarded'], applications: [], period: NONE_PERIOD });

      expect(filtersSpy).toHaveBeenLastCalledWith({ statuses: undefined, discarded: true, applications: undefined });
    });

    it('should select Discarded when the initial values ask for it', () => {
      const newFixture = TestBed.createComponent(WebhookLogsQuickFiltersComponent);
      newFixture.componentInstance.initialValues = { statuses: [500], discarded: true };
      newFixture.detectChanges();

      expect(newFixture.componentInstance.quickFiltersForm.controls.statuses.value).toEqual(['500', 'discarded']);
    });

    it('should show a Discarded chip that removes the filter', () => {
      const filtersSpy = jest.spyOn(component.filtersChanged, 'emit');
      component.quickFiltersForm.setValue({ statuses: ['discarded', '500'], applications: [], period: NONE_PERIOD });
      fixture.detectChanges();

      const chip: HTMLElement = fixture.nativeElement.querySelector('[data-testid="discarded-filter-chip"]');
      expect(chip.textContent).toContain('Discarded');

      chip.querySelector<HTMLElement>('[matChipRemove]')!.click();
      fixture.detectChanges();

      expect(filtersSpy).toHaveBeenLastCalledWith({ statuses: [500], discarded: undefined, applications: undefined });
      expect(fixture.nativeElement.querySelector('[data-testid="discarded-filter-chip"]')).toBeNull();
    });
  });

  it('should emit active period when selection changes', () => {
    const filtersSpy = jest.spyOn(component.filtersChanged, 'emit');
    const nonDefaultPeriod = component.periods.find(period => period.value !== NONE_PERIOD.value)!;
    component.quickFiltersForm.setValue({
      statuses: [],
      applications: [],
      period: nonDefaultPeriod,
    });

    expect(filtersSpy).toHaveBeenCalledWith({
      statuses: undefined,
      applications: undefined,
      period: nonDefaultPeriod,
    });
  });

  it('should open more filters panel when clicking more button', () => {
    fixture.detectChanges();

    const button: HTMLButtonElement = fixture.nativeElement.querySelector('[data-testid="more-button"]');
    button.click();

    expect(component.showMoreFilters).toBe(true);
  });

  it('should apply more filters and emit values with custom dates', () => {
    const filtersSpy = jest.spyOn(component.filtersChanged, 'emit');
    filtersSpy.mockClear();

    const from = moment('2025-01-01T00:00:00Z');
    const to = moment('2025-01-02T00:00:00Z');
    component.applyMoreFilters({ period: NONE_PERIOD, from, to, callbackUrls: [] });

    expect(filtersSpy).toHaveBeenCalledWith(
      expect.objectContaining({
        from: from.valueOf(),
        to: to.valueOf(),
      }),
    );
  });

  it('should reset filters when clicking reset button', () => {
    const filtersSpy = jest.spyOn(component.filtersChanged, 'emit');
    component.quickFiltersForm.setValue({
      statuses: ['200'],
      applications: ['app-1'],
      period: NONE_PERIOD,
    });
    component.onApplicationCache([{ value: 'app-1', label: 'Acme App' }]);
    filtersSpy.mockClear();

    fixture.detectChanges();

    const resetButton: HTMLButtonElement = fixture.nativeElement.querySelector('[data-testId="reset-filters-button"]');
    resetButton.click();

    expect(component.quickFiltersForm.value).toEqual({
      statuses: [],
      applications: [],
      period: NONE_PERIOD,
    });
    expect(filtersSpy).toHaveBeenCalledWith({
      statuses: undefined,
      applications: undefined,
    });
  });
});
