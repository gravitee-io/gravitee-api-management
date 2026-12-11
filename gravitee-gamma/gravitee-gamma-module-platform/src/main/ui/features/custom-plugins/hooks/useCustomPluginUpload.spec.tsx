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
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { act, renderHook, waitFor } from '@testing-library/react';
import type { ReactNode } from 'react';

import { useUploadCustomPlugin } from './useCustomPluginMutations';
import { ApimApiError } from '../../../shared/api/apimClient';
import { uploadCustomPlugin } from '../services/customPlugins';
import type { CustomPlugin } from '../types/customPlugin';
import { customPluginKeys } from '../utils/queryKeys';

jest.mock('../services/customPlugins');

const mockUpload = jest.mocked(uploadCustomPlugin);

const PLUGIN: CustomPlugin = {
    id: 'p-1',
    type: 'POLICY',
    pluginId: 'my-policy',
    name: 'My policy',
    version: '1.0.0',
    createdAt: '2026-11-01T10:00:00Z',
    updatedAt: '2026-11-01T10:00:00Z',
};

function setup() {
    const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false }, mutations: { retry: false } } });
    queryClient.setQueryData(customPluginKeys.list(), []);
    const wrapper = ({ children }: { children: ReactNode }) => <QueryClientProvider client={queryClient}>{children}</QueryClientProvider>;
    return { queryClient, ...renderHook(() => useUploadCustomPlugin(), { wrapper }) };
}

describe('useUploadCustomPlugin', () => {
    beforeEach(() => jest.clearAllMocks());

    it('uploads the archive and refreshes the plugin list', async () => {
        mockUpload.mockResolvedValue(PLUGIN);
        const { result, queryClient } = setup();
        const file = new File(['zip'], 'my-policy.zip');

        let uploaded: CustomPlugin | undefined;
        await act(async () => {
            uploaded = await result.current.mutateAsync(file);
        });

        expect(mockUpload).toHaveBeenCalledWith(file);
        expect(uploaded).toEqual(PLUGIN);
        expect(queryClient.getQueryState(customPluginKeys.list())?.isInvalidated).toBe(true);
    });

    it('keeps the list and reports the server error when the archive is refused', async () => {
        mockUpload.mockRejectedValue(new ApimApiError(409, 'A built-in policy already uses the id rate-limit'));
        const { result, queryClient } = setup();

        act(() => result.current.mutate(new File(['zip'], 'rate-limit.zip')));

        await waitFor(() => expect(result.current.isError).toBe(true));
        expect((result.current.error as ApimApiError).status).toBe(409);
        expect(queryClient.getQueryState(customPluginKeys.list())?.isInvalidated).toBe(false);
    });
});
