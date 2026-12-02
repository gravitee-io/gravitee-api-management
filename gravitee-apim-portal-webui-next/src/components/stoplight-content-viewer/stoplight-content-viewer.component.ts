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
import { Component, CUSTOM_ELEMENTS_SCHEMA, DestroyRef, effect, ElementRef, inject, input } from '@angular/core';

import { StoplightService } from '../../services/stoplight.service';

const RENDER_DELAY_MS = 0;

@Component({
  selector: 'app-stoplight-content-viewer',
  imports: [],
  templateUrl: './stoplight-content-viewer.component.html',
  styleUrl: './stoplight-content-viewer.component.scss',
  schemas: [CUSTOM_ELEMENTS_SCHEMA],
})
export class StoplightContentViewerComponent {
  content = input.required<string>();
  tryItUrl = input<string | undefined>(undefined);

  private readonly destroyRef = inject(DestroyRef);
  private readonly element = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly stoplightService = inject(StoplightService);
  private pendingTimeoutId: ReturnType<typeof setTimeout> | null = null;

  constructor() {
    effect(onCleanup => {
      this.scheduleStoplightInit(this.content(), this.tryItUrl());
      onCleanup(() => {
        if (this.pendingTimeoutId !== null) {
          clearTimeout(this.pendingTimeoutId);
          this.pendingTimeoutId = null;
        }
      });
    });

    this.destroyRef.onDestroy(() => {
      const stoplightElement = this.element.nativeElement?.querySelector('elements-api') as HTMLElement | null;
      if (stoplightElement) {
        // Clear document reference so Stoplight does not retain large specs after unmount.
        (stoplightElement as HTMLElement & { apiDescriptionDocument?: unknown }).apiDescriptionDocument = undefined;
      }
    });
  }

  private scheduleStoplightInit(spec: string, serverUrl?: string): void {
    this.pendingTimeoutId = setTimeout(() => this.initializeStoplight(spec, serverUrl), RENDER_DELAY_MS);
  }

  private initializeStoplight(spec: string, serverUrl?: string): void {
    this.pendingTimeoutId = null;
    const stoplightElement = this.element.nativeElement?.querySelector('elements-api') as HTMLElement | null;
    if (!stoplightElement || !spec) {
      return;
    }
    this.stoplightService.init(spec, stoplightElement, serverUrl);
  }
}
