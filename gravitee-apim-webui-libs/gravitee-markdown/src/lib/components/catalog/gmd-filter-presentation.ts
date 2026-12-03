/*
 * Copyright (C) 2026 The Gravitee team (http://gravitee.io)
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

/** Presentation mode for catalog filter widgets. `sidebar` is accepted as an alias of `list`. */
export type GmdFilterLayout = 'chips' | 'dropdown' | 'list';

export type GmdFilterOrientation = 'horizontal' | 'vertical';

export function parseBooleanAttr(value: string | boolean | undefined, defaultValue: boolean): boolean {
  if (typeof value === 'boolean') {
    return value;
  }
  if (value == null || value === '') {
    return defaultValue;
  }
  return value.toLowerCase() !== 'false';
}

export function parseFilterLayout(raw: string | null | undefined, fallback: GmdFilterLayout = 'chips'): GmdFilterLayout {
  const value = raw?.trim().toLowerCase();
  if (value === 'dropdown') {
    return 'dropdown';
  }
  if (value === 'list' || value === 'sidebar') {
    return 'list';
  }
  if (value === 'chips') {
    return 'chips';
  }
  return fallback;
}

/**
 * Resolve orientation. Explicit `horizontal` / `vertical` win.
 * Defaults: list → vertical, chips → horizontal. Dropdown ignores orientation.
 */
export function parseFilterOrientation(
  raw: string | null | undefined,
  layout: GmdFilterLayout,
): GmdFilterOrientation {
  const value = raw?.trim().toLowerCase();
  if (value === 'horizontal' || value === 'row') {
    return 'horizontal';
  }
  if (value === 'vertical' || value === 'column') {
    return 'vertical';
  }
  return layout === 'list' ? 'vertical' : 'horizontal';
}
