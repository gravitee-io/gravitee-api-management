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
import { deleteCustomPlugin, getCustomPlugin, listCustomPlugins, uploadCustomPlugin } from './customPlugins';
import { gammaFetchJson, resolveOrganizationId } from '../../../shared/api/apimClient';

jest.mock('../../../shared/api/apimClient', () => ({
    ...jest.requireActual('../../../shared/api/apimClient'),
    gammaFetchJson: jest.fn(),
    resolveOrganizationId: jest.fn(),
}));

const mockFetch = jest.mocked(gammaFetchJson);
const BASE = '/organizations/DEFAULT/modules/platform/custom-plugins';

describe('customPlugins service', () => {
    beforeEach(() => {
        jest.clearAllMocks();
        jest.mocked(resolveOrganizationId).mockResolvedValue('DEFAULT');
        mockFetch.mockResolvedValue(undefined as never);
    });

    it('lists every custom plugin of the organization and unwraps data', async () => {
        mockFetch.mockResolvedValue({ data: [{ id: 'p-1' }] } as never);

        await expect(listCustomPlugins()).resolves.toEqual([{ id: 'p-1' }]);
        expect(mockFetch).toHaveBeenCalledWith(BASE);
    });

    it('filters the list by type', async () => {
        mockFetch.mockResolvedValue({ data: [] } as never);

        await listCustomPlugins('RESOURCE');

        expect(mockFetch).toHaveBeenCalledWith(`${BASE}?type=RESOURCE`);
    });

    it('gets one plugin with an encoded id', async () => {
        await getCustomPlugin('a/b');
        expect(mockFetch).toHaveBeenCalledWith(`${BASE}/a%2Fb`);
    });

    it('posts the archive as the multipart file field', async () => {
        // jsdom's File is not the Blob the test runtime's FormData accepts; a browser's is.
        const file = Object.assign(new Blob(['zip'], { type: 'application/zip' }), { name: 'my-policy-1.0.0.zip' }) as File;

        await uploadCustomPlugin(file);

        const [url, init] = mockFetch.mock.calls[0]!;
        expect(url).toBe(BASE);
        expect(init?.method).toBe('POST');
        const body = init?.body as FormData;
        expect(body).toBeInstanceOf(FormData);
        expect((body.get('file') as File).name).toBe('my-policy-1.0.0.zip');
    });

    it('deletes one plugin', async () => {
        await deleteCustomPlugin('p-1');
        expect(mockFetch).toHaveBeenCalledWith(`${BASE}/p-1`, { method: 'DELETE' });
    });
});
