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
export type SubscriptionProviderAccessStatus =
  | 'PENDING_APPROVAL'
  | 'APPROVED'
  | 'GRANTED'
  | 'ERROR'
  | 'NOT_FOUND'
  | 'REJECTED'
  | 'REVOKED'
  | 'UNKNOWN';

/** What the provider of a federated API last reported about the access of a subscription. */
export interface SubscriptionProviderAccess {
  /** UNKNOWN when the last read failed or nothing was read yet. */
  status?: SubscriptionProviderAccessStatus;
  lastKnownStatus?: SubscriptionProviderAccessStatus;
  message?: string;
  statusSince?: Date;
  lastReadAt?: Date;
  unreadableSince?: Date;
  approvalOverdue?: boolean;
  closedBySolace?: 'REJECTED' | 'REVOKED';
  liveAccessOnClosedSince?: Date;
  releasedAt?: Date;
  deletionState?: 'PENDING' | 'LISTED' | 'DONE';
}

/** On the answer of an action after which Solace may delete the broker client username of the application. */
export interface DeletionWarning {
  messageVpns?: string[];
  /** False when the Message VPNs could not be computed: the action was still done. */
  computed?: boolean;
  message?: string;
}

/** An access request that may still have to be removed in the provider. */
export interface FederatedAccessRequest {
  subscriptionId?: string;
  registrationId?: string;
  accessRequestId?: string;
  /** False when the ids may belong to another access: search the provider for the subscription id instead. */
  identityConfirmed?: boolean;
}

/** The answer to a close in Gravitee only. Nothing is closed until the warning is acknowledged. */
export interface SubscriptionClosedInGraviteeOnly {
  closed: boolean;
  warning: string;
  accessRequests: FederatedAccessRequest[];
}

/** What the deletion of an application, an API, a plan or the APIs of an integration leaves behind. */
export interface DeletionOutcome {
  deletionWarning?: DeletionWarning;
  accessRequestsToRemove?: FederatedAccessRequest[];
  skippedApis?: { id?: string; name?: string }[];
  failedApis?: { id?: string; name?: string; reason?: string }[];
}

export interface SubscriptionCertificateFlag {
  type?: 'NO_VALID_CERTIFICATE' | 'NO_ACTIVE_CERTIFICATE_IN_GRAVITEE';
  brokerAcceptsUntil?: Date;
}

export interface SubscriptionFederatedCertificate {
  subject?: string;
  issuer?: string;
  /** Absent when the certificate cannot be read. */
  notBefore?: Date;
  notAfter?: Date;
}

export interface SubscriptionApprovalHold {
  reason?: string;
  since?: Date;
  brokers?: { messagingServiceId?: string; msgVpnName?: string; message?: string }[];
}

/** The last read of the basic authentication setting of a broker. What could not be read is absent. */
export interface BrokerBasicAuthenticationRead {
  messagingServiceId?: string;
  msgVpnName?: string;
  basicAuthentication?: 'ENABLED' | 'DISABLED';
  source?: 'BROKER' | 'MISSION_CONTROL';
  readAt?: Date;
}

export type SubscriptionUnavailableFact =
  | 'PROVIDER_ACCESS'
  | 'FEDERATED_CERTIFICATES'
  | 'APPROVAL_HOLD'
  | 'CERTIFICATE_FLAG'
  | 'APPROVAL_BROKERS';
