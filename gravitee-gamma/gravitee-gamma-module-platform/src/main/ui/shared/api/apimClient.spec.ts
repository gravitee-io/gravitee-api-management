/*
 * Copyright © 2015 The Gravitee team (http://gravitee.io)
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
import { gammaFetchJson, resetApimClientForTests } from './apimClient';

const GAMMA_BASE = 'http://localhost/gamma';
const ROOT_CONSTANTS_URL = 'http://localhost/constants.json';

function jsonResponse(body: unknown): Response {
    return new Response(JSON.stringify(body), { status: 200, headers: { 'Content-Type': 'application/json' } });
}

function stubFetch(constantsUrl = ROOT_CONSTANTS_URL): jest.Mock {
    const fetchMock = jest.fn(async (input: RequestInfo | URL) => {
        const url = String(input);
        if (url === constantsUrl) return jsonResponse({ gammaBaseURL: GAMMA_BASE });
        if (url === `${GAMMA_BASE}/ui/bootstrap`) {
            return jsonResponse({ managementBaseURL: 'http://localhost/management', organizationId: 'DEFAULT' });
        }
        return jsonResponse({ ok: true });
    });
    global.fetch = fetchMock as unknown as typeof fetch;
    return fetchMock;
}

function headersOfCallTo(fetchMock: jest.Mock, path: string): Headers {
    const call = fetchMock.mock.calls.find(([input]) => String(input) === `${GAMMA_BASE}${path}`);
    if (!call) throw new Error(`no request to ${path}`);
    return (call[1] as RequestInit).headers as Headers;
}

describe('gammaFetchJson request headers', () => {
    const originalFetch = global.fetch;

    beforeEach(() => {
        resetApimClientForTests();
    });

    afterEach(() => {
        global.fetch = originalFetch;
    });

    it('sends a JSON body as application/json', async () => {
        const fetchMock = stubFetch();

        await gammaFetchJson('/things', { method: 'POST', body: JSON.stringify({ a: 1 }) });

        expect(headersOfCallTo(fetchMock, '/things').get('Content-Type')).toBe('application/json');
    });

    // The browser must write multipart/form-data itself, with the boundary; a forced type drops it.
    it('leaves the Content-Type of a FormData body to the browser', async () => {
        const fetchMock = stubFetch();
        const body = new FormData();
        body.append('file', new Blob(['zip']), 'plugin.zip');

        await gammaFetchJson('/uploads', { method: 'POST', body });

        expect(headersOfCallTo(fetchMock, '/uploads').has('Content-Type')).toBe(false);
    });
});

describe('bootstrap resolution', () => {
    const originalFetch = global.fetch;

    beforeEach(() => {
        resetApimClientForTests();
    });

    afterEach(() => {
        global.fetch = originalFetch;
    });

    it('fetches constants.json under the base href when the console is served from a sub-path', async () => {
        const base = document.createElement('base');
        base.href = '/gamma-console/';
        document.head.prepend(base);
        try {
            const subPathConstantsUrl = 'http://localhost/gamma-console/constants.json';
            const fetchMock = stubFetch(subPathConstantsUrl);

            await gammaFetchJson('/things');

            expect(String(fetchMock.mock.calls[0][0])).toBe(subPathConstantsUrl);
        } finally {
            base.remove();
        }
    });
});
