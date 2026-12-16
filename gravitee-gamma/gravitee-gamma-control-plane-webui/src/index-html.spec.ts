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
import { readFileSync } from 'node:fs';
import { join } from 'node:path';

function parseIndexHtml(): Document {
    const html = readFileSync(join(__dirname, 'index.html'), 'utf8');
    return new DOMParser().parseFromString(html, 'text/html');
}

describe('index.html', () => {
    /*
     * Tools outside the console, such as the Gamma Flare feedback extension, recognize the console by this tag.
     * The document title cannot serve: it ends with the installation's Management title once that is set.
     */
    it('names the application with a fixed application-name meta tag', () => {
        const meta = parseIndexHtml().querySelectorAll('meta[name="application-name"]');

        expect(meta).toHaveLength(1);
        expect(meta[0]?.getAttribute('content')).toBe('Gravitee Gamma');
    });
});
