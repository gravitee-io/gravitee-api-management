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
import { render, screen } from '@testing-library/react';

import { ApplicationSubscriptionsTable } from './ApplicationSubscriptionsTable';
import type { ApplicationSubscriptionTableRow } from '../../types/applicationSubscription';

const ROW: ApplicationSubscriptionTableRow = {
    id: 'sub-1',
    planName: 'Gold',
    securityType: 'API Key',
    isSharedApiKey: false,
    apiName: 'Billing API',
    referenceTypeLabel: 'API',
    status: 'ACCEPTED',
    origin: 'MANAGEMENT',
};

function renderTable({ rows = [ROW], readOnly = false, canClose = true } = {}) {
    render(
        <ApplicationSubscriptionsTable
            rows={rows}
            isLoading={false}
            skeletonRowCount={1}
            readOnly={readOnly}
            canViewDetail
            canClose={canClose}
            onView={jest.fn()}
            onClose={jest.fn()}
            page={1}
            pageSize={10}
            totalCount={rows.length}
            onPageChange={jest.fn()}
            onPageSizeChange={jest.fn()}
        />,
    );
}

describe('ApplicationSubscriptionsTable', () => {
    it('offers Close on a subscription created by the Kubernetes Operator when the user may close it', () => {
        renderTable({ rows: [{ ...ROW, origin: 'KUBERNETES' }] });

        expect(screen.getByRole('button', { name: 'Close subscription' })).not.toBeNull();
    });

    it('hides Close on an archived application', () => {
        renderTable({ readOnly: true });

        expect(screen.queryByRole('button', { name: 'Close subscription' })).toBeNull();
    });

    it('hides Close without the permission to close', () => {
        renderTable({ canClose: false });

        expect(screen.queryByRole('button', { name: 'Close subscription' })).toBeNull();
    });
});
