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
import { HttpErrorResponse } from '@angular/common/http';
import { escape } from 'lodash';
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

/** The access of an accepted subscription that Solace no longer shows, once Solace confirmed where its access request lived. */
export const canRecreateInSolace = ({ status, providerAccess, metadata }: Subscription): boolean =>
  status === 'ACCEPTED' &&
  providerAccess?.status === 'NOT_FOUND' &&
  metadata?.identityConfirmed === 'true' &&
  !!metadata.registrationId?.trim();

/** The access of a subscription closed by Solace, until it is released or deleted. */
export const canReleaseInSolace = ({ status, origin, providerAccess }: Subscription): boolean =>
  status === 'CLOSED' &&
  origin !== 'KUBERNETES' &&
  !!providerAccess?.closedBySolace &&
  !providerAccess.releasedAt &&
  providerAccess.deletionState !== 'DONE';

/** No answer, or the one of a proxy: Gravitee answers with a message. */
export const isAnswerLost = (err: HttpErrorResponse): boolean => [0, 502, 503, 504].includes(err.status) && !err.error?.message;

/** HTML for a confirmation dialog. */
export const clientUsernameDeletionNotice = (commonName?: string): string =>
  `The broker client username ${commonName ? `<code>${escape(commonName)}</code> ` : ''}may be deleted. ` +
  'Anything else using it on the same Message VPN loses access. Check the broker first.';

/** HTML for a confirmation dialog. */
export const recreateConfirmation = ({ plan, federatedMtlsCommonName, approvalBrokers }: Subscription): string => {
  const intro = 'Gravitee sends the access request of this subscription to Solace again.';
  if (plan?.security?.type !== 'MTLS') {
    return intro;
  }
  const messageVpns = approvalBrokers?.map(({ msgVpnName, messagingServiceId }) =>
    escape(msgVpnName ?? `Message VPN of ${messagingServiceId ?? 'a broker'} (could not be loaded)`),
  );
  return [
    intro,
    `Client username (certificate CN): ${federatedMtlsCommonName ? `<code>${escape(federatedMtlsCommonName)}</code>` : 'could not be loaded'}`,
    messageVpns?.length
      ? `Message VPNs: ${messageVpns.join(', ')}. Brokers that Gravitee cannot find in Solace Cloud are not named.`
      : 'Message VPNs: could not be loaded',
    'An existing broker client username with this CN is taken over.',
    'A recreation put on hold is sent later, to the Message VPNs the product has at that time. ' +
      'Closing the subscription stops it ("Close in Gravitee only" while it is not found in Solace).',
  ].join('<br/><br/>');
};

/** A refusal older than the end date is about an earlier end date, moved since. */
const isExpiredCloseRefused = ({ status, endingAt, metadata }: Subscription): boolean =>
  status === 'ACCEPTED' && !!endingAt && Number(metadata?.expiredCloseRefusedSince) >= new Date(endingAt).getTime();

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
  if (isExpiredCloseRefused(subscription)) {
    const since = moment(Number(metadata.expiredCloseRefusedSince)).format('MMM D, YYYY');
    const reason = metadata.expiredCloseRefusal ? ` Last refusal: ${metadata.expiredCloseRefusal}` : '';
    flags.push({
      label: 'Expired: Solace access still live',
      explanation: `The end date has passed, but the close is not confirmed by Solace since ${since}. Gravitee tries again after each status sync.${reason}`,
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
  if (subscription.endedBeforeUpgrade) {
    flags.push({
      label: 'Rejected or revoked in Solace before upgrade',
      explanation:
        'Solace had already ended this access when Gravitee first read it after the upgrade. Gravitee does not close the subscription by itself.',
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

/** HTML for the confirmation of a deletion that closes the subscriptions of several APIs or plans. */
export const bulkClientUsernameDeletionNotice = `Any mTLS subscription to a Solace API is closed too. ${clientUsernameDeletionNotice()}`;

export const deletionErrorMessage = (err: HttpErrorResponse): string =>
  isAnswerLost(err)
    ? 'The result is not known: no answer from Gravitee. The page shows the state read again.'
    : (err.error?.message ?? err.message);
