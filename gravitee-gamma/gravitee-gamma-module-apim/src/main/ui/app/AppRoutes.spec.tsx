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
import { LayoutSlotsProvider, Toaster, toast } from '@gravitee/graphene-core';
import { act, render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter, Route, Routes } from 'react-router-dom';

import { AppRoutes } from './AppRoutes';

// Jest has no loader for the stylesheets AppRoutes imports.
jest.mock('@gravitee/gamma-lib-observability/styles', () => ({}));
jest.mock('@gravitee/graphene-charts/lineage/styles.css', () => ({}));
// An ES module Jest cannot load; no page under test renders the policy studio.
jest.mock('@gravitee/graphene-policy-studio', () => ({ PolicyStudio: () => null }), { virtual: true });

jest.mock('../features/dashboard/pages/QuickStartPage', () => ({
    QuickStartPage: () => <button type="button">Quick start</button>,
}));

const NOTIFICATIONS = 'section[aria-label^="Notifications"]';

function ModuleUnderShell({ withShellToaster }: { readonly withShellToaster: boolean }) {
    return (
        <>
            {withShellToaster ? <Toaster position="bottom-right" richColors closeButton /> : null}
            <MemoryRouter initialEntries={['/environments/default/apim/quick-start']}>
                <LayoutSlotsProvider>
                    <Routes>
                        <Route path="/environments/:envHrid/apim/*" element={<AppRoutes />} />
                    </Routes>
                </LayoutSlotsProvider>
            </MemoryRouter>
        </>
    );
}

describe('AppRoutes', () => {
    beforeEach(() => {
        toast.dismiss();
    });

    describe('toasts', () => {
        it('mounts no toaster of its own: the shell draws the module toasts', () => {
            const { container } = render(<ModuleUnderShell withShellToaster={false} />);

            expect(screen.getByRole('button', { name: 'Quick start' })).toBeInTheDocument();
            expect(container.ownerDocument.querySelectorAll(NOTIFICATIONS)).toHaveLength(0);
        });

        it('lets Alt+T move the focus from the page into the toast list of the shell', async () => {
            const user = userEvent.setup();
            render(<ModuleUnderShell withShellToaster />);
            act(() => {
                toast('API saved');
            });
            await screen.findByText('API saved');

            act(() => screen.getByRole('button', { name: 'Quick start' }).focus());
            await user.keyboard('{Alt>}t{/Alt}');

            const regions = document.querySelectorAll(NOTIFICATIONS);
            expect(regions).toHaveLength(1);
            await waitFor(() => expect(regions[0]?.querySelector('ol')).toHaveFocus());
            expect(screen.getAllByText('API saved')).toHaveLength(1);
        });
    });
});
