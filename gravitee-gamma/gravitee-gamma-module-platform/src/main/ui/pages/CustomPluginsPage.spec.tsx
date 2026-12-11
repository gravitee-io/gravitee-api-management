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
import { fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';

import { useHasPermission } from '@gravitee/gamma-modules-sdk';

import { CustomPluginsPage } from './CustomPluginsPage';
import { useDeleteCustomPlugin, useUploadCustomPlugin } from '../features/custom-plugins/hooks/useCustomPluginMutations';
import { useCustomPlugin, useCustomPlugins } from '../features/custom-plugins/hooks/useCustomPlugins';
import type { CustomPlugin, CustomPluginDetail } from '../features/custom-plugins/types/customPlugin';
import { ApimApiError } from '../shared/api/apimClient';
import { notify } from '../shared/notify';

jest.mock('@gravitee/gamma-modules-sdk', () => ({
    useHasPermission: jest.fn(),
    useEnvironment: () => ({ id: 'env-1' }),
    permissionService: { load: jest.fn() },
}));
jest.mock('../features/custom-plugins/hooks/useCustomPlugins');
jest.mock('../features/custom-plugins/hooks/useCustomPluginMutations');
jest.mock('../shared/notify', () => ({
    ...jest.requireActual('../shared/notify'),
    notify: { success: jest.fn(), error: jest.fn() },
}));

const mockUseHasPermission = jest.mocked(useHasPermission);
const mockUseCustomPlugins = jest.mocked(useCustomPlugins);
const mockUseCustomPlugin = jest.mocked(useCustomPlugin);
const mockUseUpload = jest.mocked(useUploadCustomPlugin);
const mockUseDelete = jest.mocked(useDeleteCustomPlugin);

const RATE_LIMIT: CustomPlugin = {
    id: 'p-1',
    type: 'POLICY',
    pluginId: 'acme-rate-limit',
    name: 'Acme rate limit',
    version: '1.2.0',
    description: 'Limits calls',
    category: 'security',
    icon: 'data:image/png;base64,AAAA',
    createdAt: '2026-11-01T10:00:00Z',
    updatedAt: '2026-11-02T10:00:00Z',
};

const CACHE: CustomPlugin = {
    id: 'p-2',
    type: 'RESOURCE',
    pluginId: 'acme-cache',
    name: 'Acme cache',
    version: '0.3.0',
    category: null,
    icon: null,
    createdAt: '2026-11-01T10:00:00Z',
    updatedAt: '2026-11-01T10:00:00Z',
};

const RATE_LIMIT_DETAIL: CustomPluginDetail = {
    ...RATE_LIMIT,
    properties: { http_proxy: 'REQUEST', feature: 'apim-custom' },
    schemas: { 'schema-form.json': '{"type":"object","properties":{"limit":{"type":"integer"}}}' },
    documentation: { 'overview.md': '# Acme rate limit\nLimits calls per second.' },
};

let granted: Set<string>;

// eslint-disable-next-line @typescript-eslint/no-explicit-any
function makeMutation(mutateAsync = jest.fn().mockResolvedValue(undefined)): any {
    return { mutateAsync, isPending: false, reset: jest.fn() };
}

function listResult(overrides: Partial<ReturnType<typeof useCustomPlugins>> = {}): ReturnType<typeof useCustomPlugins> {
    return { data: [RATE_LIMIT, CACHE], isLoading: false, isError: false, error: null, ...overrides } as ReturnType<
        typeof useCustomPlugins
    >;
}

function renderPage() {
    return render(
        <QueryClientProvider client={new QueryClient()}>
            <MemoryRouter initialEntries={['/organization/custom-plugins']}>
                <CustomPluginsPage />
            </MemoryRouter>
        </QueryClientProvider>,
    );
}

function chooseArchive(name: string): File {
    const file = new File(['PK'], name, { type: 'application/zip' });
    const input = document.querySelector('input[type="file"]') as HTMLInputElement;
    fireEvent.change(input, { target: { files: [file] } });
    return file;
}

describe('CustomPluginsPage', () => {
    beforeEach(() => {
        granted = new Set(['organization-policies-r', 'organization-policies-c', 'organization-policies-d']);
        mockUseHasPermission.mockImplementation(check => (check.anyOf ?? []).some(permission => granted.has(permission)));
        mockUseCustomPlugins.mockReturnValue(listResult());
        mockUseCustomPlugin.mockReturnValue({ data: undefined, isLoading: false, isError: false } as ReturnType<typeof useCustomPlugin>);
        mockUseUpload.mockReturnValue(makeMutation());
        mockUseDelete.mockReturnValue(makeMutation());
        Element.prototype.scrollIntoView = jest.fn();
        global.ResizeObserver = class ResizeObserver {
            observe() {}
            unobserve() {}
            disconnect() {}
        } as typeof ResizeObserver;
    });

    afterEach(() => jest.clearAllMocks());

    it('tells the operator that custom plugins never run on the Management API', () => {
        renderPage();

        expect(screen.getByRole('heading', { name: 'Custom plugins' })).not.toBeNull();
        expect(
            screen.getByText('Custom plugins are never executed by the Management API. Install the same plugin on your gateways.'),
        ).not.toBeNull();
    });

    it('lists each plugin with its id, type, version and category', () => {
        renderPage();

        const row = screen.getByText('Acme rate limit').closest('tr') as HTMLElement;
        expect(within(row).getByText('acme-rate-limit')).not.toBeNull();
        expect(within(row).getByText('Policy')).not.toBeNull();
        expect(within(row).getByText('1.2.0')).not.toBeNull();
        expect(within(row).getByText('security')).not.toBeNull();
        expect(within(row).getByRole('img', { name: 'Acme rate limit icon' }).getAttribute('src')).toBe(RATE_LIMIT.icon);

        const cacheRow = screen.getByText('Acme cache').closest('tr') as HTMLElement;
        expect(within(cacheRow).getByText('Resource')).not.toBeNull();
    });

    it('asks the server for the selected type only', () => {
        renderPage();
        expect(mockUseCustomPlugins).toHaveBeenLastCalledWith(undefined);

        fireEvent.click(screen.getByRole('radio', { name: 'Resources' }));
        expect(mockUseCustomPlugins).toHaveBeenLastCalledWith('RESOURCE');

        fireEvent.click(screen.getByRole('radio', { name: 'All' }));
        expect(mockUseCustomPlugins).toHaveBeenLastCalledWith(undefined);
    });

    it('shows an empty state when the organization has no custom plugin', () => {
        mockUseCustomPlugins.mockReturnValue(listResult({ data: [] }));
        renderPage();

        expect(screen.getByText('No custom plugins yet')).not.toBeNull();
    });

    it('reports a failed load', () => {
        mockUseCustomPlugins.mockReturnValue(listResult({ data: undefined, isError: true, error: new ApimApiError(500, 'boom') }));
        renderPage();

        expect(screen.getByText('Failed to load custom plugins. Please refresh and try again.')).not.toBeNull();
    });

    describe('upload', () => {
        it('is not offered without organization-policies-c', () => {
            granted.delete('organization-policies-c');
            renderPage();

            expect(screen.queryByRole('button', { name: /Upload plugin/ })).toBeNull();
        });

        it('uploads the chosen archive and closes the dialog', async () => {
            const mutateAsync = jest.fn().mockResolvedValue(RATE_LIMIT);
            mockUseUpload.mockReturnValue(makeMutation(mutateAsync));
            renderPage();

            fireEvent.click(screen.getByRole('button', { name: /Upload plugin/ }));
            const dialog = await screen.findByRole('dialog');
            const upload = within(dialog).getByRole('button', { name: 'Upload' }) as HTMLButtonElement;
            expect(upload.disabled).toBe(true);

            const file = chooseArchive('acme-rate-limit-1.2.0.zip');
            await waitFor(() => expect(upload.disabled).toBe(false));
            fireEvent.click(upload);

            await waitFor(() => expect(mutateAsync).toHaveBeenCalledWith(file));
            await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull());
            expect(notify.success).toHaveBeenCalledWith('Acme rate limit 1.2.0 installed');
        });

        it('shows the server refusal inside the dialog and keeps it open', async () => {
            const mutateAsync = jest
                .fn()
                .mockRejectedValue(new ApimApiError(409, 'A built-in policy already uses the id rate-limit', { message: 'x' }));
            mockUseUpload.mockReturnValue(makeMutation(mutateAsync));
            renderPage();

            fireEvent.click(screen.getByRole('button', { name: /Upload plugin/ }));
            const dialog = await screen.findByRole('dialog');
            chooseArchive('rate-limit.zip');
            const upload = within(dialog).getByRole('button', { name: 'Upload' }) as HTMLButtonElement;
            await waitFor(() => expect(upload.disabled).toBe(false));
            fireEvent.click(upload);

            expect(await within(dialog).findByText('A built-in policy already uses the id rate-limit')).not.toBeNull();
            expect(screen.getByRole('dialog')).not.toBeNull();
            expect(notify.success).not.toHaveBeenCalled();
        });
    });

    describe('delete', () => {
        it('is not offered without organization-policies-d', () => {
            granted.delete('organization-policies-d');
            renderPage();

            expect(screen.queryByRole('button', { name: 'Delete Acme rate limit' })).toBeNull();
        });

        it('warns that APIs using the plugin fail validation, then deletes it', async () => {
            const mutateAsync = jest.fn().mockResolvedValue(undefined);
            mockUseDelete.mockReturnValue(makeMutation(mutateAsync));
            renderPage();

            fireEvent.click(screen.getByRole('button', { name: 'Delete Acme rate limit' }));
            const dialog = await screen.findByRole('dialog');
            expect(within(dialog).getByText(/APIs using it will fail validation until it is reinstalled/)).not.toBeNull();

            fireEvent.click(within(dialog).getByRole('button', { name: 'Delete' }));

            await waitFor(() => expect(mutateAsync).toHaveBeenCalledWith('p-1'));
            expect(notify.success).toHaveBeenCalledWith('Custom plugin deleted');
        });
    });

    describe('details', () => {
        it('opens the manifest, schemas and documentation of a plugin', async () => {
            mockUseCustomPlugin.mockImplementation(
                id =>
                    ({
                        data: id === 'p-1' ? RATE_LIMIT_DETAIL : undefined,
                        isLoading: false,
                        isError: false,
                    }) as ReturnType<typeof useCustomPlugin>,
            );
            renderPage();

            fireEvent.click(screen.getByRole('button', { name: 'Acme rate limit' }));
            const drawer = await screen.findByRole('dialog');

            expect(within(drawer).getByText('http_proxy')).not.toBeNull();
            expect(within(drawer).getByText('REQUEST')).not.toBeNull();
            expect(within(drawer).getByText('schema-form.json')).not.toBeNull();
            expect(within(drawer).getByText(/"limit": \{/)).not.toBeNull();
            expect(within(drawer).getByText('overview.md')).not.toBeNull();
            expect(within(drawer).getByText(/Limits calls per second\./)).not.toBeNull();
        });
    });
});
