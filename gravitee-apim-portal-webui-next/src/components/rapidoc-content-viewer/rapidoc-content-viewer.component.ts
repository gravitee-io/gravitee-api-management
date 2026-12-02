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

import { RapiDocService } from '../../services/rapidoc.service';

const RENDER_DELAY_MS = 0;

@Component({
  selector: 'app-rapidoc-content-viewer',
  imports: [],
  templateUrl: './rapidoc-content-viewer.component.html',
  styleUrl: './rapidoc-content-viewer.component.scss',
  schemas: [CUSTOM_ELEMENTS_SCHEMA],
})
export class RapidocContentViewerComponent {
  content = input.required<string>();
  tryItUrl = input<string | undefined>(undefined);

  private readonly destroyRef = inject(DestroyRef);
  private readonly element = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly rapidocService = inject(RapiDocService);
  private pendingTimeoutId: ReturnType<typeof setTimeout> | null = null;

  constructor() {
    effect(onCleanup => {
      this.scheduleRapiDocInit(this.content(), this.tryItUrl());
      onCleanup(() => {
        if (this.pendingTimeoutId !== null) {
          clearTimeout(this.pendingTimeoutId);
          this.pendingTimeoutId = null;
        }
      });
    });

    this.destroyRef.onDestroy(() => {
      const rapidocElement = this.element.nativeElement?.querySelector('rapi-doc') as HTMLElement | null;
      if (rapidocElement) {
        rapidocElement.removeAttribute('spec');
      }
    });
  }

  private scheduleRapiDocInit(spec: string, serverUrl?: string): void {
    this.pendingTimeoutId = setTimeout(() => this.initializeRapiDoc(spec, serverUrl), RENDER_DELAY_MS);
  }

  private initializeRapiDoc(spec: string, serverUrl?: string): void {
    this.pendingTimeoutId = null;
    const rapidocElement = this.element.nativeElement?.querySelector('rapi-doc') as HTMLElement | null;
    if (!rapidocElement || !spec) {
      return;
    }
    this.rapidocService.init(spec, rapidocElement, serverUrl);
  }
}
