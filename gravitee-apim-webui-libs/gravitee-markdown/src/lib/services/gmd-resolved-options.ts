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
import { InjectionToken, Signal } from '@angular/core';

import { isElExpression } from '../components/form-helpers';
import { ComponentSelector } from '../models/componentSelector';

/**
 * Option lists resolved for the EL-backed fields of the rendered form, by field key.
 * A field whose options are an EL expression shows these instead of its fallback values.
 */
export const GMD_RESOLVED_OPTIONS = new InjectionToken<Signal<Record<string, string[]>>>('GMD_RESOLVED_OPTIONS');

const OPTION_FIELDS = [ComponentSelector.SELECT, ComponentSelector.RADIO, ComponentSelector.CHECKBOX_GROUP].join(',');

/** Whether the content has a select, radio or checkbox group whose options are an EL expression: the fields resolved options apply to. */
export function hasElOptionFields(content: string): boolean {
  const document = new DOMParser().parseFromString(`<body>${content}</body>`, 'text/html');
  return Array.from(document.querySelectorAll(OPTION_FIELDS)).some(field => isElExpression(field.getAttribute('options') ?? ''));
}
