/*
 * Copyright (C) 2015 The Gravitee team (http://gravitee.io)
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *         http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
import moment from 'moment';

import { Api, IntegrationContext, Subscription, SubscriptionProviderAccessStatus } from '../../../../../entities/management-api-v2';

const STATUS_LABELS: Record<SubscriptionProviderAccessStatus, string> = {
  PENDING_APPROVAL: 'Pending approval',
  APPROVED: 'Approved (not live yet)',
  GRANTED: 'Granted',
  ERROR: 'Error',
  NOT_FOUND: 'Not found in Solace',
  REJECTED: 'Rejected in Solace',
  REVOKED: 'Revoked in Solace',
  UNKNOWN: 'Unknown',
};

export const COULD_NOT_BE_LOADED = 'Could not be loaded';

export interface FederatedAccessFlag {
  label: string;
  explanation: string;
  /** Completes the explanation. */
  until?: Date;
}

export const isSolaceApi = (api: Api): boolean =>
  api.definitionVersion === 'FEDERATED' &&
  api.originContext?.origin === 'INTEGRATION' &&
  (api.originContext as IntegrationContext).provider === 'solace';

export const providerAccessStatusLabel = (status: SubscriptionProviderAccessStatus): string => STATUS_LABELS[status] ?? status;

export const providerAccessLabel = ({ providerAccess, unavailableFacts }: Subscription): string => {
  if (unavailableFacts?.includes('PROVIDER_ACCESS')) {
    return COULD_NOT_BE_LOADED;
  }
  return providerAccess?.status ? providerAccessStatusLabel(providerAccess.status) : 'Not read yet';
};

export const federatedAccessFlags = (subscription: Subscription): FederatedAccessFlag[] => {
  const { providerAccess, certificateFlag, metadata, unavailableFacts } = subscription;
  const flags: FederatedAccessFlag[] = [];

  if (certificateFlag?.type === 'NO_VALID_CERTIFICATE') {
    flags.push({
      label: 'No valid certificate',
      explanation: 'No certificate of the application is within its validity dates, so the broker refuses the connection.',
    });
  }
  if (certificateFlag?.type === 'NO_ACTIVE_CERTIFICATE_IN_GRAVITEE') {
    flags.push({
      label: 'No active certificate in Gravitee',
      explanation: 'No certificate of the application is active in Gravitee, but the broker still accepts one that has not expired.',
      until: certificateFlag.brokerAcceptsUntil,
    });
  }
  if (unavailableFacts?.includes('CERTIFICATE_FLAG')) {
    flags.push({
      label: 'Certificate check could not be loaded',
      explanation: 'Gravitee cannot say whether the certificates of the application still work.',
    });
  }
  if (providerAccess?.status === 'NOT_FOUND') {
    flags.push({
      label: 'Not found in Solace',
      explanation: 'Solace no longer returns the access request of this subscription. The subscription stays open in Gravitee.',
    });
  }
  if (providerAccess?.approvalOverdue) {
    flags.push({
      label: providerAccess.statusSince
        ? `Approved, but not live after ${moment.duration(moment().diff(providerAccess.statusSince)).humanize()}`
        : 'Approved, but not live yet',
      explanation: 'Solace approved the access, but it takes longer than expected to reach the broker.',
    });
  }
  if (providerAccess?.liveAccessOnClosedSince) {
    flags.push({
      label: 'Live access on a closed subscription',
      explanation: 'The subscription is closed in Gravitee, but its access is live in Solace.',
    });
  }
  if (metadata?.closedWithOldAgent) {
    flags.push({
      label: 'Closed with an old agent',
      explanation: 'The federation agent was too old to confirm the removal in Solace. Check in Solace that the access is gone.',
    });
  }
  if (metadata?.closedInGraviteeOnly) {
    flags.push({
      label: 'Closed in Gravitee only',
      explanation: 'Access in Solace may remain: remove it there.',
    });
  }
  if (subscription.brokerAccessStillLive) {
    flags.push({
      label: 'Paused: broker access still live',
      explanation: 'Pausing does not stop the client: the broker still accepts its certificate.',
    });
  }
  return flags;
};
