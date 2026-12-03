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
import { Component, Input } from '@angular/core';

@Component({
  selector: 'gmd-grid',
  imports: [CommonModule],
  templateUrl: './grid.component.html',
  styleUrl: './grid.component.scss',
})
export class GridComponent {
  private _columns = 1;
  private _columnTemplate: string | null = null;

  get columns(): number {
    return this._columns;
  }
  @Input() set columns(value: number | string) {
    const parsed = typeof value === 'string' ? Number.parseInt(value, 10) : value;
    this._columns = Number.isFinite(parsed) ? Math.max(1, Math.min(6, parsed)) : 1;
  }

  /**
   * Optional CSS grid-template-columns value for asymmetric layouts
   * (e.g. sidebar + catalog: "220px 1fr"). When set, overrides `columns`.
   */
  get columnTemplate(): string | null {
    return this._columnTemplate;
  }
  @Input() set columnTemplate(value: string | null | undefined) {
    this._columnTemplate = sanitizeColumnTemplate(value);
  }
}

function sanitizeColumnTemplate(value: string | null | undefined): string | null {
  const trimmed = value?.trim();
  if (!trimmed) {
    return null;
  }
  // Restrict to a safe grid track list so markdown attributes cannot inject arbitrary CSS.
  if (!/^[0-9a-zA-Z%.\s(),_/frpxminmaxauto-]+$/.test(trimmed)) {
    return null;
  }
  return trimmed;
}
