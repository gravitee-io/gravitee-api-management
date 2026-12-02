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

import { readYaml } from '../app/helpers/yaml-parser';

type StoplightElementsApi = HTMLElement & {
  apiDescriptionDocument?: string | Record<string, unknown>;
};

@Injectable({
  providedIn: 'root',
})
export class StoplightService {
  init(content: string | undefined, element: StoplightElementsApi, serverUrl?: string): void {
    if (!content || !element) {
      return;
    }

    const parsedSpec = this.parseContent(content) as Record<string, unknown>;
    const spec = serverUrl ? { ...parsedSpec, servers: [{ url: serverUrl }] } : parsedSpec;
    element.apiDescriptionDocument = spec;
  }

  private parseContent(content: string): unknown {
    try {
      return JSON.parse(content);
    } catch {
      return readYaml(content);
    }
  }
}
