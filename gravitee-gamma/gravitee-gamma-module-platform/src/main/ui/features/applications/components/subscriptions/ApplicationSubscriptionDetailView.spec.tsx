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
import { TooltipProvider } from '@gravitee/graphene-core';
import { fireEvent, render, screen } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';

import { ApplicationSubscriptionDetailView } from './ApplicationSubscriptionDetailView';
import {
    useApplicationSubscriptionApiKeys,
    useExpireSubscriptionApiKey,
    useRenewSubscriptionApiKey,
    useRevokeSubscriptionApiKey,
} from '../../hooks/useApplicationSubscriptionApiKeys';
import { useApplicationSubscriptionDetail, useUpdateApplicationSubscription } from '../../hooks/useApplicationSubscriptionDetail';
import { useApplicationSubscriptionPermissions } from '../../hooks/useApplicationSubscriptionPermissions';
import { useCloseApplicationSubscription } from '../../hooks/useCloseApplicationSubscription';
import { useEnvironmentPortalConfiguration } from '../../hooks/useEnvironmentPortalConfiguration';
import type { ApplicationListItem } from '../../types/application';
import type { ApplicationSubscriptionDetail, ApplicationSubscriptionEntity } from '../../types/applicationSubscription';

jest.mock('../../hooks/useApplicationSubscriptionApiKeys');
jest.mock('../../hooks/useApplicationSubscriptionDetail');
jest.mock('../../hooks/useApplicationSubscriptionPermissions');
jest.mock('../../hooks/useCloseApplicationSubscription');
jest.mock('../../hooks/useEnvironmentPortalConfiguration');

const APPLICATION: ApplicationListItem = {
    id: 'app-1',
    name: 'Billing',
    status: 'ACTIVE',
    type: 'SIMPLE',
    created_at: 0,
    updated_at: 0,
};

const DETAIL: ApplicationSubscriptionDetail = {
    id: 'sub-1',
    apiDisplay: 'Billing API (1.0)',
    referenceTypeLabel: 'API',
    planName: 'Gold',
    securityType: 'JWT',
    status: 'PENDING',
    subscribedBy: 'Alice',
    origin: 'KUBERNETES',
    isSharedApiKey: false,
};

const ENTITY: ApplicationSubscriptionEntity = { id: 'sub-1', status: 'PENDING', origin: 'KUBERNETES' };

const MUTATION = { mutate: jest.fn(), mutateAsync: jest.fn(), isPending: false };
const RENEW_MUTATION = { mutate: jest.fn(), mutateAsync: jest.fn(), isPending: false };

function givenSubscription(detail: ApplicationSubscriptionDetail) {
    jest.mocked(useApplicationSubscriptionDetail).mockReturnValue({
        data: { detail, entity: ENTITY },
        isLoading: false,
        isError: false,
    } as unknown as ReturnType<typeof useApplicationSubscriptionDetail>);
}

function renderView(application: ApplicationListItem = APPLICATION) {
    render(
        <TooltipProvider>
            <MemoryRouter initialEntries={['/applications/app-1/subscriptions/sub-1']}>
                <ApplicationSubscriptionDetailView application={application} subscriptionId="sub-1" />
            </MemoryRouter>
        </TooltipProvider>,
    );
}

describe('ApplicationSubscriptionDetailView', () => {
    beforeEach(() => {
        jest.mocked(useApplicationSubscriptionPermissions).mockReturnValue({
            permissionsReady: true,
            canRead: true,
            canCreate: true,
            canUpdate: true,
            canDelete: true,
            canViewDetail: true,
        });
        jest.mocked(useUpdateApplicationSubscription).mockReturnValue(MUTATION as never);
        jest.mocked(useCloseApplicationSubscription).mockReturnValue(MUTATION as never);
        jest.mocked(useEnvironmentPortalConfiguration).mockReturnValue({ data: undefined, isSuccess: false } as never);
        jest.mocked(useApplicationSubscriptionApiKeys).mockReturnValue({ data: [], isLoading: false } as never);
        jest.mocked(useRenewSubscriptionApiKey).mockReturnValue(RENEW_MUTATION as never);
        jest.mocked(useRevokeSubscriptionApiKey).mockReturnValue(MUTATION as never);
        jest.mocked(useExpireSubscriptionApiKey).mockReturnValue(MUTATION as never);
    });

    afterEach(() => {
        jest.clearAllMocks();
    });

    it('lets a user with full permissions manage a subscription created by the Kubernetes Operator', () => {
        givenSubscription(DETAIL);
        renderView();

        expect(screen.getByRole('button', { name: 'Edit subscription message' })).not.toBeNull();
        expect(screen.getByRole('button', { name: 'Close' })).not.toBeNull();
        expect(screen.queryByText(/created by the Kubernetes Operator/)).toBeNull();
    });

    it('lets a user with full permissions manage the API keys of a subscription created by the Kubernetes Operator', () => {
        givenSubscription({ ...DETAIL, securityType: 'API Key', status: 'ACCEPTED' });
        jest.mocked(useApplicationSubscriptionApiKeys).mockReturnValue({
            data: [{ id: 'key-1', key: 'abc123', maskedKey: '••••c123', isValid: true }],
            isLoading: false,
        } as never);
        renderView();

        expect(screen.getByRole('button', { name: 'Renew' })).toBeEnabled();
        expect(screen.getByRole('button', { name: 'API key actions' })).not.toBeNull();
    });

    it('asks for confirmation before renewing an API key', () => {
        givenSubscription({ ...DETAIL, securityType: 'API Key', status: 'ACCEPTED' });
        jest.mocked(useApplicationSubscriptionApiKeys).mockReturnValue({
            data: [{ id: 'key-1', key: 'abc123', maskedKey: '••••c123', isValid: true }],
            isLoading: false,
        } as never);
        renderView();

        fireEvent.click(screen.getByRole('button', { name: 'Renew' }));

        expect(RENEW_MUTATION.mutateAsync).not.toHaveBeenCalled();
        expect(screen.getByRole('dialog')).toHaveTextContent('Renew API Key');

        fireEvent.click(screen.getByTestId('api-key-renew-submit'));

        expect(RENEW_MUTATION.mutateAsync).toHaveBeenCalled();
    });

    it('states how long the previous key stays valid once the setting loads', () => {
        givenSubscription({ ...DETAIL, securityType: 'API Key', status: 'ACCEPTED' });
        jest.mocked(useApplicationSubscriptionApiKeys).mockReturnValue({
            data: [{ id: 'key-1', key: 'abc123', maskedKey: '••••c123', isValid: true }],
            isLoading: false,
        } as never);
        jest.mocked(useEnvironmentPortalConfiguration).mockReturnValue({
            data: { plan: { security: { apiKeyRenewal: { previousKeyExpiry: 'PT12H' } } } },
            isSuccess: true,
        } as never);
        renderView();

        fireEvent.click(screen.getByRole('button', { name: 'Renew' }));

        expect(screen.getByTestId('api-key-renew-notice')).toHaveTextContent(
            'The previous key stays valid for 12 hours. You can revoke it from the list.',
        );
    });

    it('keeps a subscription of an archived application read-only', () => {
        givenSubscription(DETAIL);
        renderView({ ...APPLICATION, status: 'ARCHIVED' });

        expect(screen.queryByRole('button', { name: 'Edit subscription message' })).toBeNull();
        expect(screen.queryByRole('button', { name: 'Close' })).toBeNull();
    });
});
