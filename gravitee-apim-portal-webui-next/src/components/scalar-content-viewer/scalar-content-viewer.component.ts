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
import { Component, DestroyRef, effect, ElementRef, inject, input } from '@angular/core';

import { ScalarApiReferenceInstance, ScalarService } from '../../services/scalar.service';

const RENDER_DELAY_MS = 0;

@Component({
  selector: 'app-scalar-content-viewer',
  imports: [],
  templateUrl: './scalar-content-viewer.component.html',
  styleUrl: './scalar-content-viewer.component.scss',
})
export class ScalarContentViewerComponent {
  content = input.required<string>();
  tryItUrl = input<string | undefined>(undefined);

  private readonly destroyRef = inject(DestroyRef);
  private readonly element = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly scalarService = inject(ScalarService);
  private pendingTimeoutId: ReturnType<typeof setTimeout> | null = null;
  private apiReference: ScalarApiReferenceInstance | undefined;

  constructor() {
    effect(onCleanup => {
      this.scheduleScalarInit(this.content(), this.tryItUrl());
      onCleanup(() => {
        if (this.pendingTimeoutId !== null) {
          clearTimeout(this.pendingTimeoutId);
          this.pendingTimeoutId = null;
        }
      });
    });

    this.destroyRef.onDestroy(() => {
      this.destroyApiReference();
    });
  }

  private scheduleScalarInit(spec: string, serverUrl?: string): void {
    this.pendingTimeoutId = setTimeout(() => this.initializeScalar(spec, serverUrl), RENDER_DELAY_MS);
  }

  private initializeScalar(spec: string, serverUrl?: string): void {
    this.pendingTimeoutId = null;
    const scalarElement = this.element.nativeElement?.querySelector('.scalar-root') as HTMLElement | null;
    if (!scalarElement || !spec) {
      return;
    }

    this.destroyApiReference();
    this.apiReference = this.scalarService.init(spec, scalarElement, serverUrl);
  }

  private destroyApiReference(): void {
    this.apiReference?.destroy?.();
    this.apiReference = undefined;
    const scalarElement = this.element.nativeElement?.querySelector('.scalar-root') as HTMLElement | null;
    if (scalarElement) {
      scalarElement.replaceChildren();
    }
  }
}
