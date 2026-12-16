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
import { fireEvent, render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';

import { useHasFeature } from '@gravitee/gamma-modules-sdk';

import { ClientRegistrationPage } from './ClientRegistrationPage';
import { useDeleteClientRegistrationProvider } from '../features/client-registration/hooks/useClientRegistrationMutations';
import { useClientRegistrationPermissions } from '../features/client-registration/hooks/useClientRegistrationPermissions';
import { useClientRegistrationProviders } from '../features/client-registration/hooks/useClientRegistrationProviders';
import type { ClientRegistrationProvider } from '../features/client-registration/types/clientRegistrationProvider';
import { usePortalSettings } from '../features/security-plan-types/hooks/usePortalSettings';
import { useSavePortalSettings } from '../features/security-plan-types/hooks/useSavePortalSettings';
import type { PortalSettings } from '../features/security-plan-types/services/portalSettings';

const mockNavigate = jest.fn();

jest.mock('react-router-dom', () => ({
    ...jest.requireActual('react-router-dom'),
    useNavigate: () => mockNavigate,
}));

jest.mock('@gravitee/gamma-modules-sdk', () => ({
    useHasFeature: jest.fn(),
    useHasPermission: jest.fn(),
    useEnvironment: jest.fn(),
}));

jest.mock('../features/client-registration/hooks/useClientRegistrationPermissions');
jest.mock('../features/client-registration/hooks/useClientRegistrationProviders');
jest.mock('../features/client-registration/hooks/useClientRegistrationMutations');
jest.mock('../features/security-plan-types/hooks/usePortalSettings');
jest.mock('../features/security-plan-types/hooks/useSavePortalSettings');

const mockNotifySuccess = jest.fn();
const mockNotifyError = jest.fn();
jest.mock('../shared/notify', () => ({
    notify: {
        success: (msg: string) => mockNotifySuccess(msg),
        error: (err: unknown, fallback?: string) => mockNotifyError(err, fallback),
    },
}));

const mockUseHasFeature = jest.mocked(useHasFeature);
const mockPermissions = jest.mocked(useClientRegistrationPermissions);
const mockProviders = jest.mocked(useClientRegistrationProviders);
const mockDelete = jest.mocked(useDeleteClientRegistrationProvider);
const mockPortalSettings = jest.mocked(usePortalSettings);
const mockSavePortalSettings = jest.mocked(useSavePortalSettings);

beforeAll(() => {
    global.ResizeObserver = class ResizeObserver {
        observe() {}
        unobserve() {}
        disconnect() {}
    } as typeof ResizeObserver;
});

const SWITCH = 'Create a default application on first login';
const HELP =
    'Applies to this environment only. Users who have already signed in are not affected. Existing default applications stay in the environment.';
const LOCKED_HELP = 'Automatic default applications are disabled for this installation.';

const SETTINGS: PortalSettings = {
    plan: { security: { jwt: { enabled: true } } },
    application: {
        defaultApplication: { enabled: true },
        registration: { enabled: false },
        types: {
            simple: { enabled: true },
            browser: { enabled: true },
            web: { enabled: true },
            native: { enabled: true },
            backend_to_backend: { enabled: true },
        },
    },
};

const SWITCHED_OFF_SETTINGS: PortalSettings = {
    ...SETTINGS,
    application: { ...SETTINGS.application, defaultApplication: { enabled: false } },
};

const LOCKED_SETTINGS: PortalSettings = {
    ...SWITCHED_OFF_SETTINGS,
    metadata: { readonly: ['application.defaultApplication.enabled'] },
};

const PROVIDER: ClientRegistrationProvider = {
    id: 'prov-1',
    name: 'Okta DCR',
    description: 'Prod',
    discovery_endpoint: 'https://idp.example.com/.well-known/openid-configuration',
    initial_access_token_type: 'CLIENT_CREDENTIALS',
};

function renderPage() {
    return render(
        <MemoryRouter>
            <ClientRegistrationPage />
        </MemoryRouter>,
    );
}

function renderWithSettings(settings: PortalSettings) {
    mockPortalSettings.mockReturnValue({
        data: settings,
        isLoading: false,
        isError: false,
        refetch: jest.fn(),
    } as unknown as ReturnType<typeof usePortalSettings>);
    return renderPage();
}

describe('ClientRegistrationPage', () => {
    const mutate = jest.fn();
    const deleteMutate = jest.fn();

    beforeEach(() => {
        jest.clearAllMocks();
        mockNavigate.mockReset();
        mockUseHasFeature.mockReturnValue(true);
        mockPermissions.mockReturnValue({
            canRead: true,
            canCreate: true,
            canUpdate: true,
            canDelete: true,
            canUpdateSettings: true,
        });
        mockPortalSettings.mockReturnValue({
            data: SETTINGS,
            isLoading: false,
            isError: false,
            refetch: jest.fn(),
        } as unknown as ReturnType<typeof usePortalSettings>);
        mockProviders.mockReturnValue({
            data: [],
            isLoading: false,
            isError: false,
            refetch: jest.fn(),
        } as unknown as ReturnType<typeof useClientRegistrationProviders>);
        mockSavePortalSettings.mockReturnValue({ mutate, isPending: false } as unknown as ReturnType<typeof useSavePortalSettings>);
        mockDelete.mockReturnValue({ mutate: deleteMutate, isPending: false } as unknown as ReturnType<
            typeof useDeleteClientRegistrationProvider
        >);
    });

    it('shows the educational empty state when there are no providers', () => {
        renderPage();
        expect(screen.getByText('Why add a DCR provider?')).not.toBeNull();
        expect(screen.getByRole('button', { name: /Add a provider/ })).not.toBeNull();
    });

    it('renders a provider row and disables Add at one provider', () => {
        mockProviders.mockReturnValue({
            data: [PROVIDER],
            isLoading: false,
            isError: false,
            refetch: jest.fn(),
        } as unknown as ReturnType<typeof useClientRegistrationProviders>);
        renderPage();
        expect(screen.getByText('Okta DCR')).not.toBeNull();
        expect(screen.queryByText('Why add a DCR provider?')).toBeNull();
        expect(screen.getByRole('button', { name: /Add a provider/ })).toBeDisabled();
    });

    it('hides Add without create permission', () => {
        mockPermissions.mockReturnValue({
            canRead: true,
            canCreate: false,
            canUpdate: true,
            canDelete: true,
            canUpdateSettings: true,
        });
        renderPage();
        expect(screen.queryByRole('button', { name: /Add a provider/ })).toBeNull();
    });

    it('hides Delete without delete permission', async () => {
        mockPermissions.mockReturnValue({
            canRead: true,
            canCreate: true,
            canUpdate: true,
            canDelete: false,
            canUpdateSettings: true,
        });
        mockProviders.mockReturnValue({
            data: [PROVIDER],
            isLoading: false,
            isError: false,
            refetch: jest.fn(),
        } as unknown as ReturnType<typeof useClientRegistrationProviders>);
        const user = userEvent.setup();
        renderPage();
        await user.click(screen.getByRole('button', { name: 'Provider actions' }));
        expect(screen.queryByText('Delete')).toBeNull();
    });

    it('opens the license dialog when Add is clicked without apim-dcr-registration', async () => {
        mockUseHasFeature.mockReturnValue(false);
        const user = userEvent.setup();
        renderPage();
        await user.click(screen.getByRole('button', { name: /Add a provider/ }));
        expect(mockNavigate).not.toHaveBeenCalled();
        expect(screen.getByText('Dynamic Client Registration')).not.toBeNull();
    });

    it('navigates to the provider when a row is edited and the org is licensed', async () => {
        mockProviders.mockReturnValue({
            data: [PROVIDER],
            isLoading: false,
            isError: false,
            refetch: jest.fn(),
        } as unknown as ReturnType<typeof useClientRegistrationProviders>);
        const user = userEvent.setup();
        renderPage();
        await user.click(screen.getByRole('button', { name: 'Provider actions' }));
        await user.click(screen.getByText('Edit'));
        expect(mockNavigate).toHaveBeenCalledWith('prov-1');
    });

    it('opens the license dialog instead of bouncing when a row is edited without apim-dcr-registration', async () => {
        mockUseHasFeature.mockReturnValue(false);
        mockProviders.mockReturnValue({
            data: [PROVIDER],
            isLoading: false,
            isError: false,
            refetch: jest.fn(),
        } as unknown as ReturnType<typeof useClientRegistrationProviders>);
        const user = userEvent.setup();
        renderPage();
        await user.click(screen.getByRole('button', { name: 'Provider actions' }));
        await user.click(screen.getByText('Edit'));
        expect(mockNavigate).not.toHaveBeenCalled();
        expect(screen.getByText('Dynamic Client Registration')).not.toBeNull();
    });

    it('POSTs the full settings document when a type toggle changes', () => {
        renderPage();
        fireEvent.click(screen.getByLabelText('Simple'));
        expect(mutate).toHaveBeenCalledWith(
            expect.objectContaining({
                plan: SETTINGS.plan,
                application: expect.objectContaining({
                    types: expect.objectContaining({ simple: { enabled: false } }),
                }),
            }),
            expect.any(Object),
        );
    });

    it('ignores a second toggle fired before the first save settles', () => {
        renderPage();
        fireEvent.click(screen.getByLabelText('Simple'));
        fireEvent.click(screen.getByLabelText('Browser'));
        expect(mutate).toHaveBeenCalledTimes(1);
    });

    it('does not clobber an in-progress toggle when settings background-refetches', () => {
        const { rerender } = renderPage();
        fireEvent.click(screen.getByLabelText('Simple'));
        expect(screen.getByLabelText('Simple')).not.toBeChecked();

        mockPortalSettings.mockReturnValue({
            data: { ...SETTINGS },
            isLoading: false,
            isError: false,
            refetch: jest.fn(),
        } as unknown as ReturnType<typeof usePortalSettings>);
        rerender(
            <MemoryRouter>
                <ClientRegistrationPage />
            </MemoryRouter>,
        );

        expect(screen.getByLabelText('Simple')).not.toBeChecked();
    });

    it('disables the DCR toggle when metadata.readonly includes application.registration.enabled', () => {
        mockPortalSettings.mockReturnValue({
            data: { ...SETTINGS, metadata: { readonly: ['application.registration.enabled'] } },
            isLoading: false,
            isError: false,
            refetch: jest.fn(),
        } as unknown as ReturnType<typeof usePortalSettings>);
        renderPage();
        expect(screen.getByLabelText('Enable Dynamic Client Registration')).toBeDisabled();
    });

    it('shows Try again on load error', () => {
        mockProviders.mockReturnValue({
            data: undefined,
            isLoading: false,
            isError: true,
            refetch: jest.fn(),
        } as unknown as ReturnType<typeof useClientRegistrationProviders>);
        renderPage();
        expect(screen.getByText('Could not load client registration.')).not.toBeNull();
        expect(screen.getByRole('button', { name: 'Try again' })).not.toBeNull();
    });

    it('shows the default application switch above the Default application type card', () => {
        renderPage();
        const toggle = screen.getByLabelText(SWITCH);
        const typeCardTitle = screen.getByText('Default application type');
        expect(toggle.compareDocumentPosition(typeCardTitle) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
        expect(screen.getByText(HELP)).not.toBeNull();
    });

    it('POSTs the full settings document when the default application switch changes', () => {
        renderPage();
        fireEvent.click(screen.getByLabelText(SWITCH));
        expect(mutate).toHaveBeenCalledWith(
            expect.objectContaining({
                plan: SETTINGS.plan,
                application: expect.objectContaining({ defaultApplication: { enabled: false }, types: SETTINGS.application?.types }),
            }),
            expect.any(Object),
        );
    });

    it('shows the switch off and disabled with the installation help text while locked', () => {
        renderWithSettings(LOCKED_SETTINGS);
        const toggle = screen.getByLabelText(SWITCH);
        expect(toggle).toBeDisabled();
        expect(toggle).not.toBeChecked();
        expect(toggle.closest('[data-system-readonly="true"]')).not.toBeNull();
        expect(screen.getByText(LOCKED_HELP)).not.toBeNull();
        expect(screen.queryByText(HELP)).toBeNull();
    });

    it("shows the environment's saved value and keeps the switch editable when the environment turned it off itself", () => {
        renderWithSettings(SWITCHED_OFF_SETTINGS);
        const toggle = screen.getByLabelText(SWITCH);
        expect(toggle).not.toBeChecked();
        expect(toggle).toBeEnabled();
        expect(toggle.closest('[data-system-readonly="true"]')).toBeNull();
        expect(screen.getByText(HELP)).not.toBeNull();
    });

    it('keeps the switch read-only without the settings permission', () => {
        mockPermissions.mockReturnValue({ canRead: true, canCreate: false, canUpdate: false, canDelete: false, canUpdateSettings: false });
        renderPage();
        const toggle = screen.getByLabelText(SWITCH);
        expect(toggle).toBeDisabled();
        expect(toggle).toBeChecked();
        fireEvent.click(toggle);
        expect(mutate).not.toHaveBeenCalled();
    });

    it('turns the switch off when the installation lock appears after the page loaded', () => {
        const { rerender } = renderPage();
        mockPortalSettings.mockReturnValue({
            data: LOCKED_SETTINGS,
            isLoading: false,
            isError: false,
            refetch: jest.fn(),
        } as unknown as ReturnType<typeof usePortalSettings>);
        rerender(
            <MemoryRouter>
                <ClientRegistrationPage />
            </MemoryRouter>,
        );

        expect(screen.getByLabelText(SWITCH)).not.toBeChecked();
        fireEvent.click(screen.getByLabelText('Simple'));
        expect(mutate).toHaveBeenCalledWith(
            expect.objectContaining({ application: expect.objectContaining({ defaultApplication: { enabled: false } }) }),
            expect.any(Object),
        );
    });

    it("shows the environment's saved value again when the installation lock is lifted after the page loaded", () => {
        const { rerender } = renderWithSettings(LOCKED_SETTINGS);
        mockPortalSettings.mockReturnValue({
            data: SETTINGS,
            isLoading: false,
            isError: false,
            refetch: jest.fn(),
        } as unknown as ReturnType<typeof usePortalSettings>);
        rerender(
            <MemoryRouter>
                <ClientRegistrationPage />
            </MemoryRouter>,
        );

        expect(screen.getByLabelText(SWITCH)).toBeChecked();
        fireEvent.click(screen.getByLabelText('Simple'));
        expect(mutate).toHaveBeenCalledWith(
            expect.objectContaining({ application: expect.objectContaining({ defaultApplication: { enabled: true } }) }),
            expect.any(Object),
        );
    });

    it('still saves another switch while the installation locks default applications', () => {
        renderWithSettings(LOCKED_SETTINGS);
        fireEvent.click(screen.getByLabelText('Simple'));
        expect(mutate).toHaveBeenCalledWith(
            expect.objectContaining({
                application: expect.objectContaining({
                    defaultApplication: { enabled: false },
                    types: expect.objectContaining({ simple: { enabled: false } }),
                }),
            }),
            expect.any(Object),
        );
    });
});
