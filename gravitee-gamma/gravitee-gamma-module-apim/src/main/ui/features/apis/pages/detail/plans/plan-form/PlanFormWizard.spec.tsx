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
import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';

jest.mock('@gravitee/gamma-modules-sdk', () => ({
    ...jest.requireActual<object>('@gravitee/gamma-modules-sdk'),
    useEnvironment: jest.fn(() => ({ id: 'DEFAULT' })),
}));

jest.mock('@gravitee/graphene-core/icons', () => new Proxy({}, { get: () => () => null }));

jest.mock('../../../../services/plans', () => ({
    getPlan: jest.fn(),
    updatePlan: jest.fn(),
    createPlan: jest.fn(),
    deletePlan: jest.fn(),
    listPlans: jest.fn(),
    transitionPlan: jest.fn(),
}));

jest.mock('../../../../hooks/useGroups', () => ({ useGroups: jest.fn(() => ({ data: undefined })) }));
jest.mock('../../../../hooks/useOrgTags', () => ({ useOrgTags: jest.fn(() => ({ data: [] })) }));
jest.mock('../../../../hooks/useUserTags', () => ({ useUserTags: jest.fn(() => ({ data: [] })) }));
jest.mock('../../../../hooks/useApiDetail', () => ({ useApiDetail: jest.fn(() => ({ data: undefined })) }));
jest.mock('../../../../hooks/useApiResources', () => ({ useResourcePlugins: jest.fn(() => ({ data: [] })) }));

import { PlanFormWizard } from './PlanFormWizard';
import { createPlan, getPlan, updatePlan } from '../../../../services/plans';
import type { ManagedPlan, PlanContext } from '../../../../types/plan';

const mockCreatePlan = createPlan as jest.Mock;
const mockGetPlan = getPlan as jest.Mock;
const mockUpdatePlan = updatePlan as jest.Mock;

const API_CTX: PlanContext = { type: 'api', entityId: 'api-1' };

const V4_PLAN: ManagedPlan = {
    id: 'plan-1',
    name: 'Gold',
    description: 'Natively managed plan',
    status: 'PUBLISHED',
    security: { type: 'API_KEY' },
    order: 1,
    validation: 'AUTO',
    definitionVersion: 'V4',
};

/** A plan whose general conditions page was set in the classic console, the only way to get one. */
const PLAN_WITH_GENERAL_CONDITIONS: ManagedPlan = { ...V4_PLAN, generalConditions: 'page-terms' };

function renderEditWizard(plan: ManagedPlan, ctx: PlanContext = API_CTX, readOnly = false) {
    mockGetPlan.mockResolvedValue(plan);
    mockUpdatePlan.mockImplementation((_envId, _ctx, _planId, payload) => Promise.resolve({ ...plan, ...payload }));
    return render(
        <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false }, mutations: { retry: false } } })}>
            <MemoryRouter initialEntries={['/apis/api-1/plans/plan-1']}>
                <PlanFormWizard ctx={ctx} securityType={plan.security.type} planId="plan-1" readOnly={readOnly} />
            </MemoryRouter>
        </QueryClientProvider>,
    );
}

function renderCreateWizard(ctx: PlanContext = API_CTX) {
    mockCreatePlan.mockImplementation((_envId, _ctx, payload) => Promise.resolve({ id: 'plan-new', order: 1, ...payload }));
    return render(
        <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false }, mutations: { retry: false } } })}>
            <MemoryRouter initialEntries={['/apis/api-1/plans/new/API_KEY']}>
                <PlanFormWizard ctx={ctx} securityType="API_KEY" />
            </MemoryRouter>
        </QueryClientProvider>,
    );
}

async function walkToLastStep(user: ReturnType<typeof userEvent.setup>) {
    // An API Product wizard has one step fewer than an API one — walk to the last step whatever it is.
    // Bounded so a step that blocks Next fails the test instead of hanging it.
    const maxClicks = 5;
    let next = screen.queryByRole('button', { name: 'Next' });
    for (let clicks = 0; next && clicks < maxClicks; clicks++) {
        await user.click(next);
        next = screen.queryByRole('button', { name: 'Next' });
    }
}

async function renamePlanAndSave(user: ReturnType<typeof userEvent.setup>, newName: string) {
    const nameInput = await screen.findByLabelText(/^Name/);
    await user.clear(nameInput);
    await user.type(nameInput, newName);
    await walkToLastStep(user);
    await user.click(screen.getByRole('button', { name: /save changes/i }));
}

function lastUpdatePayload(): Partial<ManagedPlan> {
    return mockUpdatePlan.mock.calls.at(-1)?.[3] as Partial<ManagedPlan>;
}

describe('PlanFormWizard general conditions', () => {
    const GENERAL_CONDITIONS_NOTICE = /General conditions pages are no longer supported by the Gamma Console/;

    beforeEach(() => {
        jest.clearAllMocks();
    });

    it('offers no general conditions page to choose from when creating a plan', async () => {
        renderCreateWizard();

        await screen.findByLabelText(/^Name/);

        expect(screen.queryByRole('combobox', { name: 'Page of General Conditions' })).not.toBeInTheDocument();
        expect(screen.queryByText(GENERAL_CONDITIONS_NOTICE)).not.toBeInTheDocument();
    });

    it('says nothing about general conditions when editing a plan that has none', async () => {
        renderEditWizard(V4_PLAN);

        await screen.findByLabelText(/^Name/);

        expect(screen.queryByRole('combobox', { name: 'Page of General Conditions' })).not.toBeInTheDocument();
        expect(screen.queryByText(GENERAL_CONDITIONS_NOTICE)).not.toBeInTheDocument();
        expect(screen.queryByRole('button', { name: 'Remove general conditions' })).not.toBeInTheDocument();
    });

    it('offers only to remove the general conditions page a plan already carries', async () => {
        renderEditWizard(PLAN_WITH_GENERAL_CONDITIONS);

        expect(await screen.findByText(GENERAL_CONDITIONS_NOTICE)).toBeInTheDocument();
        expect(screen.getByRole('button', { name: 'Remove general conditions' })).toBeInTheDocument();
        expect(screen.queryByRole('combobox', { name: 'Page of General Conditions' })).not.toBeInTheDocument();
    });

    it('keeps the general conditions page in the payload of a plan saved without removing it', async () => {
        const user = userEvent.setup();
        renderEditWizard(PLAN_WITH_GENERAL_CONDITIONS);

        await renamePlanAndSave(user, 'Renamed by operator');

        await waitFor(() => expect(mockUpdatePlan).toHaveBeenCalled());
        expect(lastUpdatePayload()).toMatchObject({ generalConditions: 'page-terms' });
    });

    it('leaves the general conditions page out of the payload once it is removed', async () => {
        const user = userEvent.setup();
        renderEditWizard(PLAN_WITH_GENERAL_CONDITIONS);

        await screen.findByLabelText(/^Name/);
        await user.click(screen.getByRole('button', { name: 'Remove general conditions' }));
        await walkToLastStep(user);
        await user.click(screen.getByRole('button', { name: /save changes/i }));

        await waitFor(() => expect(mockUpdatePlan).toHaveBeenCalled());
        expect(lastUpdatePayload().generalConditions).toBeUndefined();
        expect(screen.queryByText(GENERAL_CONDITIONS_NOTICE)).not.toBeInTheDocument();
    });

    it('tells a read-only plan about its general conditions page without offering to remove it', async () => {
        renderEditWizard(PLAN_WITH_GENERAL_CONDITIONS, API_CTX, true);

        expect(await screen.findByText(GENERAL_CONDITIONS_NOTICE)).toBeInTheDocument();
        expect(screen.queryByRole('button', { name: 'Remove general conditions' })).not.toBeInTheDocument();
    });
});
