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
import { Injectable } from '@angular/core';
import { createApiReference } from '@scalar/api-reference';

import { readYaml } from '../app/helpers/yaml-parser';

export type ScalarApiReferenceInstance = {
  destroy?: () => void;
  updateConfiguration?: (configuration: Record<string, unknown>) => void;
};

@Injectable({
  providedIn: 'root',
})
export class ScalarService {
  init(content: string | undefined, element: HTMLElement, serverUrl?: string): ScalarApiReferenceInstance | undefined {
    if (!content || !element) {
      return undefined;
    }

    element.replaceChildren();
    const parsedSpec = this.parseContent(content);
    if (!parsedSpec || typeof parsedSpec !== 'object') {
      return undefined;
    }

    const spec = serverUrl
      ? { ...(parsedSpec as Record<string, unknown>), servers: [{ url: serverUrl }] }
      : (parsedSpec as Record<string, unknown>);

    // Embedded portal viewer: no Scalar localhost toolbar / hosting waitlist / Agent chrome.
    return createApiReference(element, {
      content: spec,
      hideModels: false,
      layout: 'classic',
      withDefaultFonts: true,
      showDeveloperTools: 'never',
      agent: { disabled: true },
      telemetry: false,
    }) as ScalarApiReferenceInstance;
  }

  private parseContent(content: string): unknown {
    try {
      return JSON.parse(content);
    } catch {
      return readYaml(content);
    }
  }
}
