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

// Angular routes are relative to the current entry. Never follow an authority or escape its base.
export function loginRedirect(value: unknown): string {
  if (typeof value !== 'string' || !value.startsWith('/')) {
    return '/';
  }
  try {
    const decoded = decodeURIComponent(value);
    const path = decoded.split(/[?#]/, 1)[0];
    if (
      path.startsWith('//') ||
      /[\t\r\n]/.test(path) ||
      path.includes('\\') ||
      path.split('/').some(segment => segment === '.' || segment === '..')
    ) {
      return '/';
    }
    return value;
  } catch {
    return '/';
  }
}

export function oauthRedirect(state: string): string {
  try {
    // Only OAuth state has an extra encoding layer. Keep escaped query values intact.
    return loginRedirect(decodeURIComponent(state));
  } catch {
    return '/';
  }
}
