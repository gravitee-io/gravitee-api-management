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

import { DeletionOutcome, Pagination, PlanSecurityType, SubscriptionProviderAccessStatus } from '../../entities/management-api-v2';

export const A2A_PROVIDER = 'A2A';
export const SOLACE_PROVIDER = 'solace';

export interface IntegrationNavigationItem {
  routerLink: string;
  displayName: string;
  permissions?: string[];
  icon?: string;
  routerLinkActiveOptions?: { exact: boolean };
  disabled?: boolean;
  providerType: ('API' | 'A2A')[];
}

export interface IntegrationResponse {
  data: Integration[];
  pagination: Pagination;
}
export function isApiIntegration(integration: unknown): integration is ApiIntegration {
  return (integration as ApiIntegration).provider !== undefined && (integration as ApiIntegration).provider !== A2A_PROVIDER;
}

export function isA2aIntegration(integration: unknown): integration is A2aIntegration {
  return (integration as A2aIntegration).provider === A2A_PROVIDER;
}

export type Integration = ApiIntegration | A2aIntegration;

interface IntegrationBase {
  id: string;
  name: string;
  provider: string;
  description: string;
  primaryOwner?: { id: string; displayName: string; email: string };
  groups: string[];
}

export interface ApiIntegration extends IntegrationBase {
  agentStatus: AgentStatus;
  pendingJob?: AsyncJob;
  agentState?: IntegrationAgentState;
  /** Absent when the user may list none of them. */
  reservedPrefixClientIds?: { applicationId: string; applicationName?: string; clientId: string }[];
  reservedPrefixClientIdCount?: number;
  /** The facts that could not be read, absent when all were. */
  unavailableFacts?: ('STATUS_SYNC_ERROR' | 'RESERVED_PREFIX_CLIENT_IDS')[];
}

export interface IntegrationAgentState {
  mtlsSupported?: boolean;
  held?: boolean;
  holdReason?: 'ORGANIZATION_UNREADABLE' | 'ORGANIZATION_MISMATCH';
  holdMessage?: string;
  /** Until Solace accepts a call of the agent again. */
  tokenRefused?: boolean;
  agentUpgradeRequired?: boolean;
  agentDowngraded?: boolean;
  statusSyncError?: boolean;
  statusSyncFailure?: string;
  defaultPlanTypes?: PlanSecurityType[];
  certificateOnlyAccess?: CertificateOnlyAccess[];
  /** The dropped ones too. */
  selfHostedDeclarations?: SelfHostedDeclaration[];
  selfHostedProductCount?: number;
  selfHostedDroppedCount?: number;
}

export interface SelfHostedDeclaration {
  messagingServiceId: string;
  declaredBy?: string;
  /** Absent when the user could not be read. */
  declaredByName?: string;
  declaredAt?: string;
  acceptance?: string;
  /** Set once the broker resolves in Solace Cloud: the declaration no longer holds. */
  droppedAt?: string;
}

export interface CertificateOnlyAccess {
  productId: string;
  confirmed?: boolean;
  notCheckedOnAllBrokers?: string;
  brokers?: {
    messagingServiceId?: string;
    msgVpnName?: string;
    issue: 'BASIC_AUTH_ENABLED' | 'NOT_READ' | 'NOT_RESOLVED';
    message: string;
    since?: string;
  }[];
  brokerReads?: BrokerRead[];
}

export interface BrokerRead {
  messagingServiceId: string;
  msgVpnName?: string;
  /** Absent when the read failed. */
  basicAuthentication?: 'ENABLED' | 'DISABLED';
  source?: 'BROKER' | 'MISSION_CONTROL';
  message?: string;
  readAt?: string;
}

export interface StuckCount {
  count: number;
  oldestSince?: string;
}

export type IntegrationHealthFact = 'PLANS_NOT_FOUND' | 'ACCESSES_LEFT_TO_REMOVE' | 'RESERVED_CNS' | 'UNREAD_ACCESS_REQUESTS';

export interface IntegrationHealth {
  federatedMtlsSubscriptions: number;
  error: StuckCount;
  unknown: StuckCount;
  notFound: StuckCount;
  approvalOverdue: StuckCount;
  heldApprovals: StuckCount;
  liveAccessOnClosed: StuckCount;
  expiredStillLive: StuckCount;
  unreadAccessRequests?: StuckCount;
  oldestSuccessfulRead?: string;
  heldSince?: string;
  couldNotSyncSince?: string;
  plansNotFound?: { apiId: string; planId: string; planName: string; since?: string; subscriptionIds: string[] }[];
  accessesLeftToRemove?: {
    subscriptionId: string;
    kind: 'ACCESS_REQUEST' | 'REGISTRATION';
    state: 'PENDING' | 'LISTED';
    lastOutcome?: 'DELETED' | 'SKIPPED' | 'FAILED';
    listedAt?: string;
  }[];
  /** Of subscriptions closed without Solace confirming it: only a person can remove them. */
  accessesToRemoveByHand?: {
    subscriptionId: string;
    accessRequestId: string;
    /** An access whose identity is not confirmed can be dismissed. */
    identityConfirmed?: boolean;
    /** Absent before any read. */
    lastKnownStatus?: SubscriptionProviderAccessStatus;
    lastReadAt?: string;
  }[];
  reservedCns?: { commonName: string; applicationId?: string; applicationName?: string }[];
  reservedElsewhere?: number;
  unavailableFacts: IntegrationHealthFact[];
}

export interface CnReservationRelease {
  /** False for a call without the acknowledgement: nothing changed. */
  released: boolean;
  commonName: string;
  holder?: { id?: string; name?: string };
  latestCertificateExpiry?: string;
  warning?: string;
}

export interface A2aIntegration extends IntegrationBase {
  provider: 'A2A';
  wellKnownUrls: { url: string }[];
}

export interface IntegrationIngestionRequest {
  apiIds: string[];
}

export interface IntegrationIngestionResponse {
  status: AsyncJobStatus;
  message?: string;
}

export interface AsyncJob {
  id: string;
  status: AsyncJobStatus;
  startedAt: string;
}

export enum AsyncJobStatus {
  SUCCESS = 'SUCCESS',
  PENDING = 'PENDING',
  ERROR = 'ERROR',
}

export enum AgentStatus {
  CONNECTED = 'CONNECTED',
  DISCONNECTED = 'DISCONNECTED',
}

export interface CreateIntegrationPayload {
  name: string;
  description: string;
  provider: string;
  wellKnownUrls?: A2aIntegration['wellKnownUrls'];
}

export interface UpdateIntegrationPayload {
  name: string;
  description: string;
  groups: string[];
  wellKnownUrls?: A2aIntegration['wellKnownUrls'];
}

export interface IntegrationProvider {
  icon: string;
  value: string;
  apimDocsName: string;
}

export interface FederatedAPI {
  id: string;
  name: string;
  version: string;
}

export interface FederatedAPIsResponse {
  data: FederatedAPI[];
  pagination: Pagination;
}

export interface DeletedFederatedAPIsResponse extends DeletionOutcome {
  deleted: number;
  skipped: number;
  errors: number;
}

export enum IntegrationPreviewApisState {
  NEW = 'NEW',
  UPDATE = 'UPDATE',
}

export type IntegrationPreviewApi = FederatedAPI & {
  state: IntegrationPreviewApisState;
};

export interface IntegrationPreview {
  totalCount: number;
  newCount: number;
  updateCount: number;
  apis: IntegrationPreviewApi[];
  isPartiallyDiscovered: boolean;
}
