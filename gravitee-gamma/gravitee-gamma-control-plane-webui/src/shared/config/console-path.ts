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

/**
 * The page asked before the login, when it is one of the console's, Home otherwise. The browser decides:
 * an address it resolves outside the console (a full URL, `/\host`, a tab between two slashes) would
 * make the navigation throw.
 */
export function consolePath(redirect: string | null): string {
    if (!redirect) return '/';
    try {
        const url = new URL(redirect, window.location.origin);
        if (url.origin !== window.location.origin) return '/';
        // A pathname such as `//host` (from `/.//host`) would be read as another host by the browser.
        return `${url.pathname.replace(/^\/+/, '/')}${url.search}${url.hash}`;
    } catch {
        return '/';
    }
}
