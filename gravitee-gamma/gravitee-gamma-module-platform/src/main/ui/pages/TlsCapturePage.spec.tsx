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
import { act, fireEvent, render, screen } from '@testing-library/react';
import type { ReactNode } from 'react';

import { useEnvironment, useHasPermission } from '@gravitee/gamma-modules-sdk';

import { TlsCapturePage } from './TlsCapturePage';
import { useTlsCaptureState } from '../features/tls-capture/hooks/useTlsCaptureState';
import { useUpdateTlsCaptureSettings } from '../features/tls-capture/hooks/useUpdateTlsCaptureSettings';
import type { TlsCaptureState } from '../features/tls-capture/types/tlsCapture';
import { tlsCaptureKeys } from '../features/tls-capture/utils/queryKeys';
import { ApimApiError } from '../shared/api/apimClient';
import { useForbiddenResourceRedirect } from '../shared/hooks/useForbiddenResourceRedirect';

jest.mock('@gravitee/gamma-modules-sdk', () => ({
    useHasPermission: jest.fn(),
    useEnvironment: jest.fn(),
}));

jest.mock('../shared/hooks/useForbiddenResourceRedirect');

jest.mock('../features/tls-capture/hooks/useTlsCaptureState', () => ({
    useTlsCaptureState: jest.fn(),
}));

jest.mock('../features/tls-capture/hooks/useUpdateTlsCaptureSettings', () => ({
    useUpdateTlsCaptureSettings: jest.fn(),
}));

const mockUseHasPermission = jest.mocked(useHasPermission);
const mockUseEnvironment = jest.mocked(useEnvironment);
const mockUseTlsCaptureState = jest.mocked(useTlsCaptureState);
const mockUseUpdateTlsCaptureSettings = jest.mocked(useUpdateTlsCaptureSettings);
const mockUseForbiddenResourceRedirect = jest.mocked(useForbiddenResourceRedirect);

const DEFAULT_STATE: TlsCaptureState = {
    enabled: false,
    expired: false,
    mode: 'CONTINUOUS',
    snapshotDurationHours: null,
    expiresAt: null,
    includePlainHttp: true,
    includeCertificateMetadata: true,
    updatedAt: '2026-12-16T10:00:00Z',
    updatedBy: 'admin',
    gateways: [
        {
            id: 'gw-1',
            hostname: 'gw-pqc.internal',
            ip: '10.0.0.10',
            version: '4.15.0-SNAPSHOT (build: 100)',
            javaVersion: '25.0.5.1',
            operatingSystem: 'Linux',
            tags: ['pqc'],
            startedAt: '2026-12-16T08:00:00Z',
            lastHeartbeatAt: '2026-12-16T11:55:00Z',
            state: 'started',
            pqcCapable: true,
            pqcCapabilityReason: 'JDK 25.0.5.1 supports native ML-KEM hybrid key exchange',
            captureHookActive: false,
        },
        {
            id: 'gw-2',
            hostname: 'gw-legacy.internal',
            ip: '10.0.0.11',
            version: '4.14.2',
            javaVersion: '21.0.4',
            operatingSystem: 'Linux',
            tags: [],
            startedAt: '2026-12-16T08:00:00Z',
            lastHeartbeatAt: '2026-12-16T11:50:00Z',
            state: 'started',
            pqcCapable: false,
            pqcCapabilityReason: 'JDK 21.0.4 requires JDK 24+ for ML-KEM',
            captureHookActive: false,
        },
    ],
};

function renderPage(queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } })) {
    function Wrapper({ children }: { children: ReactNode }) {
        return <QueryClientProvider client={queryClient}>{children}</QueryClientProvider>;
    }
    return {
        queryClient,
        ...render(<TlsCapturePage />, { wrapper: Wrapper }),
    };
}

function mockQueryState(
    data: TlsCaptureState | undefined,
    overrides: Partial<{ isLoading: boolean; isError: boolean; error: unknown }> = {},
) {
    mockUseTlsCaptureState.mockReturnValue({
        data,
        isLoading: false,
        isError: false,
        error: null,
        ...overrides,
    } as unknown as ReturnType<typeof useTlsCaptureState>);
}

describe('TlsCapturePage', () => {
    let mutate: jest.Mock;

    beforeAll(() => {
        global.ResizeObserver = class ResizeObserver {
            observe() {}
            unobserve() {}
            disconnect() {}
        } as typeof ResizeObserver;
    });

    beforeEach(() => {
        mutate = jest.fn();
        mockUseForbiddenResourceRedirect.mockImplementation(() => undefined);
        mockUseHasPermission.mockReturnValue(true);
        mockUseEnvironment.mockReturnValue({ id: 'env-1' } as ReturnType<typeof useEnvironment>);
        mockQueryState(DEFAULT_STATE);
        mockUseUpdateTlsCaptureSettings.mockReturnValue({
            mutate,
            isPending: false,
        } as unknown as ReturnType<typeof useUpdateTlsCaptureSettings>);
    });

    afterEach(() => {
        jest.useRealTimers();
        jest.clearAllMocks();
    });

    it('renders loading skeletons while fetching state', () => {
        mockQueryState(undefined, { isLoading: true });
        renderPage();

        expect(screen.queryByRole('heading', { name: 'TLS Capture' })).not.toBeInTheDocument();
        expect(screen.queryByTestId('tls-capture-enabled-toggle')).not.toBeInTheDocument();
    });

    it('renders an error fallback when loading fails', () => {
        mockQueryState(undefined, { isError: true, error: new Error('network down') });
        renderPage();

        expect(screen.getByRole('heading', { name: 'TLS Capture' })).toBeInTheDocument();
        expect(screen.getByText(/Failed to load settings/i)).toBeInTheDocument();
    });

    it('redirects and renders nothing on 403 forbidden', () => {
        mockQueryState(undefined, { isError: true, error: new ApimApiError(403, 'Forbidden') });
        renderPage();

        expect(mockUseForbiddenResourceRedirect).toHaveBeenCalledWith(
            expect.objectContaining({
                isForbidden: true,
                navItemKey: 'tls-capture',
                permissionPrefix: [],
            }),
        );
        expect(screen.queryByRole('heading', { name: 'TLS Capture' })).not.toBeInTheDocument();
    });

    it('renders settings, metadata, and connected gateways with PQC readiness warning', () => {
        renderPage();

        expect(screen.getByRole('heading', { name: 'TLS Capture' })).toBeInTheDocument();
        expect(screen.getByLabelText('Enable TLS capture')).toHaveAttribute('aria-checked', 'false');
        expect(screen.getByLabelText('Include plain HTTP traffic')).toHaveAttribute('aria-checked', 'true');
        expect(screen.getByLabelText('Include certificate metadata')).toHaveAttribute('aria-checked', 'true');
        expect(screen.getByTestId('tls-capture-mode-continuous')).toHaveAttribute('aria-checked', 'true');
        expect(screen.queryByTestId('tls-capture-duration-select')).not.toBeInTheDocument();
        expect(screen.getByTestId('tls-capture-updated-meta')).toHaveTextContent('by admin');
        expect(screen.queryByRole('button', { name: /save changes/i })).not.toBeInTheDocument();

        expect(screen.getByTestId('tls-capture-gateway-count')).toHaveTextContent('2');
        expect(screen.getByTestId('tls-capture-non-pqc-warning')).toHaveTextContent(
            '1 gateway does not support post-quantum key exchange (requires JDK 24+).',
        );
        expect(screen.getByTestId('tls-capture-gw-host-gw-1')).toHaveTextContent('gw-pqc.internal');
        expect(screen.getByTestId('tls-capture-gw-version-gw-1')).toHaveTextContent('4.15.0-SNAPSHOT');
        expect(screen.getByTestId('tls-capture-gw-jdk-gw-1')).toHaveTextContent('JDK 25.0.5.1');
        expect(screen.getByTestId('tls-capture-gw-pqc-gw-1')).toHaveTextContent('Supported');
        expect(screen.getByTestId('tls-capture-gw-pqc-gw-2')).toHaveTextContent('Not supported');
        expect(screen.getByTestId('tls-capture-gw-hook-gw-1')).toHaveTextContent('Off');
    });

    it('switches between Continuous and Fixed duration and saves the exact PUT payload with environmentId', () => {
        const { rerender } = renderPage();

        fireEvent.click(screen.getByLabelText('Enable TLS capture'));
        fireEvent.click(screen.getByTestId('tls-capture-mode-snapshot'));
        fireEvent.click(screen.getByLabelText('Include plain HTTP traffic'));

        expect(screen.getByTestId('tls-capture-duration-select')).toBeInTheDocument();
        expect(screen.getByRole('button', { name: /save changes/i })).toBeInTheDocument();

        fireEvent.click(screen.getByRole('button', { name: /save changes/i }));

        expect(mutate).toHaveBeenCalledWith(
            {
                environmentId: 'env-1',
                payload: {
                    enabled: true,
                    mode: 'SNAPSHOT',
                    snapshotDurationHours: 24,
                    includePlainHttp: false,
                    includeCertificateMetadata: true,
                },
            },
            expect.objectContaining({ onSuccess: expect.any(Function) }),
        );

        mockQueryState({
            ...DEFAULT_STATE,
            enabled: true,
            mode: 'SNAPSHOT',
            snapshotDurationHours: 24,
            includePlainHttp: false,
        });
        const options = mutate.mock.calls[0]?.[1] as { onSuccess: () => void };
        act(() => options.onSuccess());
        rerender(<TlsCapturePage />);

        expect(screen.queryByRole('button', { name: /save changes/i })).not.toBeInTheDocument();
    });

    it('sends null snapshotDurationHours when saving Continuous mode', () => {
        mockQueryState({
            ...DEFAULT_STATE,
            enabled: true,
            mode: 'SNAPSHOT',
            snapshotDurationHours: 168,
            expiresAt: '2026-12-23T12:00:00Z',
        });
        renderPage();

        expect(screen.getByTestId('tls-capture-snapshot-banner')).toHaveTextContent('Timed capture active until');

        fireEvent.click(screen.getByTestId('tls-capture-mode-continuous'));
        expect(screen.queryByTestId('tls-capture-duration-select')).not.toBeInTheDocument();

        fireEvent.click(screen.getByRole('button', { name: /save changes/i }));

        expect(mutate).toHaveBeenCalledWith(
            {
                environmentId: 'env-1',
                payload: {
                    enabled: true,
                    mode: 'CONTINUOUS',
                    snapshotDurationHours: null,
                    includePlainHttp: true,
                    includeCertificateMetadata: true,
                },
            },
            expect.any(Object),
        );
    });

    it('resets dirty local edits when switching to another environment', () => {
        const { rerender } = renderPage();

        fireEvent.click(screen.getByLabelText('Enable TLS capture'));
        expect(screen.getByLabelText('Enable TLS capture')).toHaveAttribute('aria-checked', 'true');
        expect(screen.getByRole('button', { name: /save changes/i })).toBeInTheDocument();

        mockUseEnvironment.mockReturnValue({ id: 'env-2' } as ReturnType<typeof useEnvironment>);
        mockQueryState({
            ...DEFAULT_STATE,
            enabled: false,
            includePlainHttp: false,
        });
        rerender(<TlsCapturePage />);

        expect(screen.getByLabelText('Enable TLS capture')).toHaveAttribute('aria-checked', 'false');
        expect(screen.getByLabelText('Include plain HTTP traffic')).toHaveAttribute('aria-checked', 'false');
        expect(screen.queryByRole('button', { name: /save changes/i })).not.toBeInTheDocument();
    });

    it('disables form controls while a save mutation is pending', () => {
        mockUseUpdateTlsCaptureSettings.mockReturnValue({
            mutate,
            isPending: true,
        } as unknown as ReturnType<typeof useUpdateTlsCaptureSettings>);
        renderPage();

        expect(screen.getByLabelText('Enable TLS capture')).toBeDisabled();
        expect(screen.getByLabelText('Include plain HTTP traffic')).toBeDisabled();
        expect(screen.getByLabelText('Include certificate metadata')).toBeDisabled();
        expect(screen.getByTestId('tls-capture-mode-continuous')).toBeDisabled();
    });

    it('schedules query invalidation when an active timed snapshot expires', () => {
        jest.useFakeTimers();
        jest.setSystemTime(new Date('2026-12-16T12:00:00Z'));

        const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
        const invalidateSpy = jest.spyOn(queryClient, 'invalidateQueries').mockResolvedValue();

        mockQueryState({
            ...DEFAULT_STATE,
            enabled: true,
            expired: false,
            mode: 'SNAPSHOT',
            snapshotDurationHours: 1,
            expiresAt: '2026-12-16T12:00:05Z',
        });

        renderPage(queryClient);

        expect(invalidateSpy).not.toHaveBeenCalled();

        act(() => {
            jest.advanceTimersByTime(6_000);
        });

        expect(invalidateSpy).toHaveBeenCalledWith({ queryKey: tlsCaptureKeys.env('env-1') });
    });

    it('discards unsaved local edits', () => {
        renderPage();

        fireEvent.click(screen.getByLabelText('Enable TLS capture'));
        expect(screen.getByLabelText('Enable TLS capture')).toHaveAttribute('aria-checked', 'true');

        fireEvent.click(screen.getByRole('button', { name: /discard/i }));
        expect(screen.getByLabelText('Enable TLS capture')).toHaveAttribute('aria-checked', 'false');
        expect(screen.queryByRole('button', { name: /save changes/i })).not.toBeInTheDocument();
    });

    it('disables controls and hides save bar when the user lacks environment-settings-u', () => {
        mockUseHasPermission.mockImplementation(({ anyOf }) => !anyOf?.includes('environment-settings-u'));
        renderPage();

        expect(screen.getByLabelText('Enable TLS capture')).toBeDisabled();
        expect(screen.getByLabelText('Include plain HTTP traffic')).toBeDisabled();
        expect(screen.getByLabelText('Include certificate metadata')).toBeDisabled();
        expect(screen.getByTestId('tls-capture-mode-continuous')).toBeDisabled();
        expect(screen.queryByRole('button', { name: /save changes/i })).not.toBeInTheDocument();
        expect(screen.getByTestId('tls-capture-gateway-count')).toHaveTextContent('2');
    });

    it('hides connected gateways card when the user lacks environment-instance-r', () => {
        mockUseHasPermission.mockImplementation(({ anyOf }) => !anyOf?.includes('environment-instance-r'));
        mockQueryState({ ...DEFAULT_STATE, gateways: [] });
        renderPage();

        expect(screen.getByLabelText('Enable TLS capture')).toBeEnabled();
        expect(screen.queryByTestId('tls-capture-gateway-count')).not.toBeInTheDocument();
        expect(screen.queryByTestId('tls-capture-no-gateways')).not.toBeInTheDocument();
    });

    it('shows Active and Inactive capture badges when capture is enabled', () => {
        mockQueryState({
            ...DEFAULT_STATE,
            enabled: true,
            expired: false,
            mode: 'CONTINUOUS',
            gateways: [
                { ...DEFAULT_STATE.gateways[0]!, captureHookActive: true },
                { ...DEFAULT_STATE.gateways[1]!, captureHookActive: false },
            ],
        });
        renderPage();

        expect(screen.queryByTestId('tls-capture-expired-banner')).not.toBeInTheDocument();
        expect(screen.getByTestId('tls-capture-gw-hook-gw-1')).toHaveTextContent('Active');
        expect(screen.getByTestId('tls-capture-gw-hook-gw-2')).toHaveTextContent('Inactive');
    });

    it('shows expired banner and Off capture badges when a timed snapshot has expired', () => {
        mockQueryState({
            ...DEFAULT_STATE,
            enabled: false,
            expired: true,
            mode: 'SNAPSHOT',
            expiresAt: '2026-12-15T10:00:00Z',
            gateways: [
                { ...DEFAULT_STATE.gateways[0]!, captureHookActive: false },
                { ...DEFAULT_STATE.gateways[1]!, captureHookActive: false },
            ],
        });
        renderPage();

        expect(screen.getByTestId('tls-capture-expired-banner')).toHaveTextContent('Timed capture ended on');
        expect(screen.getByTestId('tls-capture-gw-hook-gw-1')).toHaveTextContent('Off');
        expect(screen.getByTestId('tls-capture-gw-hook-gw-2')).toHaveTextContent('Off');
    });

    it('shows empty state when no gateways are connected', () => {
        mockQueryState({ ...DEFAULT_STATE, gateways: [] });
        renderPage();

        expect(screen.getByTestId('tls-capture-gateway-count')).toHaveTextContent('0');
        expect(screen.getByTestId('tls-capture-no-gateways')).toHaveTextContent('No connected gateways in this environment.');
        expect(screen.queryByTestId('tls-capture-non-pqc-warning')).not.toBeInTheDocument();
    });
});
