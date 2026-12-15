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
import { useOptionalExportManager, type ExportManager } from '@gravitee/gamma-lib-observability/export';
import type * as GammaModulesSdk from '@gravitee/gamma-modules-sdk';
import { LayoutSlotsProvider, Toaster, toast } from '@gravitee/graphene-core';
import { act, render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { useEffect } from 'react';
import { MemoryRouter, Route, Routes, useLocation, useNavigate } from 'react-router-dom';

import { AppRoutes } from './AppRoutes';
import { APIM_OVERVIEW_TOUR_ID } from './onboarding/tours';
import type * as ObservabilityConfig from '../config/observability';

// Jest has no loader for the stylesheets AppRoutes imports.
jest.mock('@gravitee/gamma-lib-observability/styles', () => ({}));
jest.mock('@gravitee/graphene-charts/lineage/styles.css', () => ({}));
// An ES module Jest cannot load; no page under test renders the policy studio.
jest.mock('@gravitee/graphene-policy-studio', () => ({ PolicyStudio: () => null }), { virtual: true });

const mockEnvironment = jest.fn<{ id: string; hrids: string[] } | null, []>(() => ({ id: 'DEFAULT', hrids: ['default'] }));

jest.mock('@gravitee/gamma-modules-sdk', () => ({
    ...jest.requireActual<typeof GammaModulesSdk>('@gravitee/gamma-modules-sdk'),
    useEnvironment: () => mockEnvironment(),
}));

jest.mock('@gravitee/gamma-ui-shared/observability', () => ({
    ...jest.requireActual('@gravitee/gamma-ui-shared/observability'),
    useObservabilityBaseUrl: () => ({ baseUrl: 'http://mapi.test/observability', isLoading: false, isError: false, error: null }),
}));

jest.mock('../config/observability', () => {
    const actual = jest.requireActual<typeof ObservabilityConfig>('../config/observability');
    return {
        ...actual,
        observabilityFor: (environmentHrid: string) => ({
            ...actual.observabilityFor(environmentHrid),
            Routes: () => <MockObservabilityPages environmentHrid={environmentHrid} />,
        }),
    };
});

const mockObservabilityMounts: string[] = [];

function MockObservabilityPages({ environmentHrid }: { readonly environmentHrid: string }) {
    const { pathname } = useLocation();
    const navigate = useNavigate();
    useEffect(() => {
        mockObservabilityMounts.push(environmentHrid);
    }, [environmentHrid]);
    return (
        <>
            <p>{`Observability pages for ${environmentHrid}`}</p>
            <p>{`At ${pathname}`}</p>
            <button type="button" onClick={() => navigate('/environments/default/apim/observe/traces')}>
                Open traces
            </button>
        </>
    );
}

const mockManagersSeen: Array<{ page: string; manager: ExportManager | null }> = [];

function mockPage(page: string, next: string) {
    return function MockPage() {
        mockManagersSeen.push({ page, manager: useOptionalExportManager() });
        const navigate = useNavigate();
        return (
            <button type="button" onClick={() => navigate(next)}>
                {`Leave ${page}`}
            </button>
        );
    };
}

jest.mock('../features/dashboard/pages/QuickStartPage', () => ({
    QuickStartPage: mockPage('quick start', '/environments/default/apim/apis'),
}));

jest.mock('../features/apis/pages/ApisPage', () => ({
    ApisPage: mockPage('apis', '/environments/default/apim/quick-start'),
}));

const NOTIFICATIONS = 'section[aria-label^="Notifications"]';

function ModuleUnderShell({
    withShellToaster,
    url = '/environments/default/apim/quick-start',
}: {
    readonly withShellToaster: boolean;
    readonly url?: string;
}) {
    return (
        <>
            {withShellToaster ? <Toaster position="bottom-right" richColors closeButton /> : null}
            <MemoryRouter initialEntries={[url]}>
                <LayoutSlotsProvider>
                    <Routes>
                        <Route path="/environments/:envHrid/apim/*" element={<AppRoutes />} />
                    </Routes>
                </LayoutSlotsProvider>
            </MemoryRouter>
        </>
    );
}

/** Else the overview tour takes a first visit to the quick start page. */
function dismissOverviewTour() {
    localStorage.setItem('gravitee-apim-onboarding', JSON.stringify({ dismissedTours: [APIM_OVERVIEW_TOUR_ID] }));
}

function managersOf(page: string): Array<ExportManager | null> {
    return mockManagersSeen.filter(seen => seen.page === page).map(seen => seen.manager);
}

describe('AppRoutes', () => {
    beforeEach(() => {
        mockManagersSeen.length = 0;
        mockObservabilityMounts.length = 0;
        mockEnvironment.mockReturnValue({ id: 'DEFAULT', hrids: ['default'] });
        toast.dismiss();
        localStorage.clear();
    });

    describe('toasts', () => {
        it('mounts no toaster of its own: the shell draws the module toasts', () => {
            const { container } = render(<ModuleUnderShell withShellToaster={false} />);

            expect(screen.getByRole('button', { name: 'Leave quick start' })).toBeInTheDocument();
            expect(container.ownerDocument.querySelectorAll(NOTIFICATIONS)).toHaveLength(0);
        });

        it('lets Alt+T move the focus from the page into the toast list of the shell', async () => {
            const user = userEvent.setup();
            render(<ModuleUnderShell withShellToaster />);
            act(() => {
                toast('API saved');
            });
            await screen.findByText('API saved');

            act(() => screen.getByRole('button', { name: 'Leave quick start' }).focus());
            await user.keyboard('{Alt>}t{/Alt}');

            const regions = document.querySelectorAll(NOTIFICATIONS);
            expect(regions).toHaveLength(1);
            await waitFor(() => expect(regions[0]?.querySelector('ol')).toHaveFocus());
            expect(screen.getAllByText('API saved')).toHaveLength(1);
        });
    });

    describe('logs export', () => {
        it('keeps one export for the whole module while the user moves between its pages', async () => {
            const user = userEvent.setup();
            render(<ModuleUnderShell withShellToaster />);

            await user.click(screen.getByRole('button', { name: 'Leave quick start' }));
            await user.click(await screen.findByRole('button', { name: 'Leave apis' }));
            await screen.findByRole('button', { name: 'Leave quick start' });

            const [first] = managersOf('quick start');
            expect(first).not.toBeNull();
            expect(managersOf('apis')).toContain(first);
            expect(new Set([...managersOf('quick start'), ...managersOf('apis')])).toEqual(new Set([first]));
        });

        it('starts a new export when the environment changes', () => {
            const { rerender } = render(<ModuleUnderShell withShellToaster />);
            const [before] = managersOf('quick start');

            mockEnvironment.mockReturnValue({ id: 'OTHER', hrids: ['other'] });
            rerender(<ModuleUnderShell withShellToaster />);

            const after = managersOf('quick start').at(-1);
            expect(before).not.toBeNull();
            expect(after).not.toBeNull();
            expect(after).not.toBe(before);
        });

        it('names the file after the first human-readable id of the environment, not its id nor the URL segment', async () => {
            mockEnvironment.mockReturnValue({ id: 'DEFAULT', hrids: ['prod-eu', 'eu-secondary'] });
            dismissOverviewTour();

            render(<ModuleUnderShell withShellToaster url="/environments/eu-secondary/apim/observe/logs" />);

            expect(await screen.findByText('Observability pages for prod-eu')).toBeInTheDocument();
        });

        it('keeps the observability pages mounted when the user moves between them', async () => {
            dismissOverviewTour();
            render(<ModuleUnderShell withShellToaster url="/environments/default/apim/observe/logs" />);
            await userEvent.click(await screen.findByRole('button', { name: 'Open traces' }));

            expect(await screen.findByText('At /environments/default/apim/observe/traces')).toBeInTheDocument();
            expect(mockObservabilityMounts).toEqual(['default']);
        });

        it('names the file after the environment id when it runs without the shell', async () => {
            mockEnvironment.mockReturnValue(null);
            dismissOverviewTour();

            render(
                <MemoryRouter initialEntries={['/observe/logs']}>
                    <LayoutSlotsProvider>
                        <AppRoutes />
                    </LayoutSlotsProvider>
                </MemoryRouter>,
            );

            expect(await screen.findByText('Observability pages for DEFAULT')).toBeInTheDocument();
        });
    });
});
