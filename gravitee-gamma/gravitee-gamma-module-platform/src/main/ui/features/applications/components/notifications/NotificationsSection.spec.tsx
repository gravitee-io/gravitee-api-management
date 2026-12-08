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

import { mapApplicationNotificationsToRows } from './notificationHelpers';
import { NotificationsSection } from './NotificationsSection';
import type { ApplicationNotificationSettings, ApplicationNotifier } from '../../types/applicationNotification';

const NOTIFIERS: ApplicationNotifier[] = [{ id: 'email-notifier', type: 'EMAIL', name: 'Email' }];

const KUBERNETES_NOTIFICATION: ApplicationNotificationSettings = {
    id: 'n1',
    name: 'Subscription alerts',
    referenceType: 'APPLICATION',
    referenceId: 'app-1',
    config_type: 'GENERIC',
    notifier: 'email-notifier',
    config: 'ops@example.com',
    hooks: ['SUBSCRIPTION_NEW'],
    origin: 'KUBERNETES',
};

describe('NotificationsSection', () => {
    it('lets a user with full permissions edit and delete a notification created by the Kubernetes Operator', () => {
        render(
            <NotificationsSection
                rows={mapApplicationNotificationsToRows([KUBERNETES_NOTIFICATION], NOTIFIERS)}
                isLoading={false}
                isError={false}
                canCreate
                canUpdate
                canDelete
                onCreateClick={jest.fn()}
                onEdit={jest.fn()}
                onDelete={jest.fn()}
            />,
        );

        expect(screen.getByRole('button', { name: 'Edit Subscription alerts notification' })).toBeEnabled();
        expect(screen.getByRole('button', { name: 'Delete Subscription alerts notification' })).toBeEnabled();
    });
});
