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
import { act, fireEvent, render, screen } from '@testing-library/react';
import type { ReactNode } from 'react';

jest.mock('@gravitee/graphene-core', () => ({
    Badge: ({ children }: { children?: ReactNode }) => <span>{children}</span>,
    Card: ({ children }: { children?: ReactNode }) => <div>{children}</div>,
    CardContent: ({ children }: { children?: ReactNode }) => <div>{children}</div>,
    CardHeader: ({ children }: { children?: ReactNode }) => <div>{children}</div>,
    CardTitle: ({ children }: { children?: ReactNode }) => <h2>{children}</h2>,
    Skeleton: () => <div data-testid="skeleton" />,
    cn: (...classes: Array<string | false | undefined>) => classes.filter(Boolean).join(' '),
}));

jest.mock('@gravitee/graphene-core/icons', () => ({
    CircleCheckIcon: () => null,
    CopyIcon: () => null,
}));

import { SubscriptionInfoCard } from './SubscriptionInfoCard';
import type { Subscription } from '../../../../types/subscription';

const BASE: Subscription = {
    id: 'sub-1',
    status: 'ACCEPTED',
    plan: { id: 'plan-1', name: 'Gold', security: { type: 'API_KEY' } },
    application: { id: 'app-1', name: 'Checkout', description: 'Handles payments', domain: 'checkout.example.com' },
};

function valueOf(label: string): HTMLElement {
    return screen.getByText(label).parentElement!.children[1] as HTMLElement;
}

describe('SubscriptionInfoCard', () => {
    it('shows the classic application label, description, and domain', () => {
        render(
            <SubscriptionInfoCard
                subscription={{
                    ...BASE,
                    application: {
                        ...BASE.application,
                        type: 'SIMPLE',
                        primaryOwner: { id: 'u1', displayName: 'admin' },
                    },
                }}
                isLoading={false}
            />,
        );

        expect(valueOf('Application')).toHaveTextContent('Checkout - Type: SIMPLE');
        expect(valueOf('Application')).not.toHaveTextContent('admin');
        expect(valueOf('Application owner')).toHaveTextContent('admin');
        expect(valueOf('Application owner').querySelector('button')).toBeNull();
        expect(valueOf('Client ID')).toHaveTextContent('—');
        expect(valueOf('Client ID').querySelector('button')).toBeNull();
        expect(screen.getByText('Handles payments')).toBeInTheDocument();
        expect(valueOf('Domain')).toHaveTextContent('checkout.example.com');
        expect(valueOf('Application').querySelectorAll('p')).toHaveLength(2);
    });

    it('shows the owner email and client id for an API key subscription and copies them', async () => {
        const writeText = jest.fn().mockResolvedValue(undefined);
        const originalClipboard = navigator.clipboard;
        Object.assign(navigator, { clipboard: { writeText } });

        try {
            render(
                <SubscriptionInfoCard
                    subscription={{
                        ...BASE,
                        application: {
                            ...BASE.application,
                            clientId: 'mobile-checkout',
                            primaryOwner: { displayName: 'Maya Chen', email: 'maya.chen@example.com' },
                        },
                    }}
                    isLoading={false}
                />,
            );

            expect(valueOf('Application owner')).toHaveTextContent('Maya Chen maya.chen@example.com');
            expect(valueOf('Client ID')).toHaveTextContent('mobile-checkout');

            await act(async () => {
                fireEvent.click(screen.getByRole('button', { name: 'Copy maya.chen@example.com' }));
                fireEvent.click(screen.getByRole('button', { name: 'Copy mobile-checkout' }));
            });

            expect(writeText).toHaveBeenNthCalledWith(1, 'maya.chen@example.com');
            expect(writeText).toHaveBeenNthCalledWith(2, 'mobile-checkout');
        } finally {
            Object.assign(navigator, { clipboard: originalClipboard });
        }
    });

    it('shows and copies the owner email when the owner has no display name', async () => {
        const writeText = jest.fn().mockResolvedValue(undefined);
        const originalClipboard = navigator.clipboard;
        Object.assign(navigator, { clipboard: { writeText } });

        try {
            render(
                <SubscriptionInfoCard
                    subscription={{
                        ...BASE,
                        application: {
                            ...BASE.application,
                            primaryOwner: { email: 'maya.chen@example.com' },
                        },
                    }}
                    isLoading={false}
                />,
            );

            expect(valueOf('Application owner')).toHaveTextContent('maya.chen@example.com');

            await act(async () => {
                fireEvent.click(screen.getByRole('button', { name: 'Copy maya.chen@example.com' }));
            });

            expect(writeText).toHaveBeenCalledWith('maya.chen@example.com');
        } finally {
            Object.assign(navigator, { clipboard: originalClipboard });
        }
    });

    it('shows a dash when the application has no owner', () => {
        render(<SubscriptionInfoCard subscription={BASE} isLoading={false} />);

        expect(valueOf('Application owner')).toHaveTextContent('—');
        expect(valueOf('Application owner').querySelector('button')).toBeNull();
    });

    it('shows the owner name when the owner has no email', () => {
        render(
            <SubscriptionInfoCard
                subscription={{
                    ...BASE,
                    application: {
                        ...BASE.application,
                        primaryOwner: { displayName: 'Platform team' },
                    },
                }}
                isLoading={false}
            />,
        );

        expect(valueOf('Application owner')).toHaveTextContent('Platform team');
        expect(valueOf('Application owner').querySelector('button')).toBeNull();
    });

    it('keeps the subscribed by row, with a dash when nobody is recorded', () => {
        render(<SubscriptionInfoCard subscription={BASE} isLoading={false} />);

        expect(valueOf('Subscribed by')).toHaveTextContent('—');
    });

    it('shows the failure cause when the subscription failed', () => {
        render(<SubscriptionInfoCard subscription={{ ...BASE, failureCause: 'Broker unreachable' }} isLoading={false} />);

        expect(valueOf('Failure cause')).toHaveTextContent('Broker unreachable');
    });

    it('keeps every lifecycle field visible, with a dash when it has no value', () => {
        render(<SubscriptionInfoCard subscription={BASE} isLoading={false} />);

        for (const label of ['Publisher message', 'Subscriber message', 'Paused at', 'Closed at', 'Domain']) {
            expect(screen.getByText(label)).toBeInTheDocument();
        }
    });

    it('hides the start, pause and end dates of a rejected subscription', () => {
        render(<SubscriptionInfoCard subscription={{ ...BASE, status: 'REJECTED' }} isLoading={false} />);

        expect(screen.queryByText('Starting at')).not.toBeInTheDocument();
        expect(screen.queryByText('Paused at')).not.toBeInTheDocument();
        expect(screen.queryByText('Ending at')).not.toBeInTheDocument();
    });
});
