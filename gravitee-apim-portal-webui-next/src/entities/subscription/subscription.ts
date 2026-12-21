/*
 * Copyright (C) 2024 The Gravitee team (http://gravitee.io)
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
import { ApiProductSubscriptionDetails } from './api-product-subscription-details';
import { SubscriptionConsumerConfiguration } from './subscription-consumer-configuration';

export interface Subscription {
  id: string;
  api?: string;
  reference_id?: string;
  reference_type?: SubscriptionReferenceType;
  application: string;
  closed_at?: string;
  created_at?: string;
  start_at?: string;
  end_at?: string;
  updated_at?: string;
  plan: string;
  reason?: string;
  request?: string;
  status: SubscriptionStatusEnum;
  consumerStatus: SubscriptionConsumerStatusEnum;
  failureCause?: string;
  subscribed_by?: string;
  keys?: SubscriptionDataKeys[];
  consumerConfiguration?: SubscriptionConsumerConfiguration;
  apiProduct?: ApiProductSubscriptionDetails;
  certificateFlag?: SubscriptionCertificateFlag;
  federatedMtlsCommonName?: string;
  providerAccess?: SubscriptionProviderAccess;
  approvalHold?: SubscriptionApprovalHold;
}

export interface SubscriptionCertificateFlag {
  type: 'NO_VALID_CERTIFICATE' | 'NO_ACTIVE_CERTIFICATE_IN_GRAVITEE';
  brokerAcceptsUntil?: string;
}

export type FederatedAccessStatus =
  | 'PENDING_APPROVAL'
  | 'APPROVED'
  | 'GRANTED'
  | 'ERROR'
  | 'NOT_FOUND'
  | 'REJECTED'
  | 'REVOKED'
  | 'UNKNOWN';

export interface SubscriptionProviderAccess {
  status: FederatedAccessStatus;
  lastReadAt?: string;
}

export interface SubscriptionApprovalHold {
  since?: string;
}

export type SubscriptionReferenceType = 'API' | 'API_PRODUCT';

export type SubscriptionStatusEnum = 'PENDING' | 'ACCEPTED' | 'CLOSED' | 'REJECTED' | 'PAUSED';

export enum SubscriptionConsumerStatusEnum {
  STARTED = 'STARTED',
  STOPPED = 'STOPPED',
  FAILURE = 'FAILURE',
}

export const SubscriptionStatusEnum = {
  PENDING: 'PENDING',
  ACCEPTED: 'ACCEPTED',
  CLOSED: 'CLOSED',
  REJECTED: 'REJECTED',
  PAUSED: 'PAUSED',
} as const;

export interface SubscriptionDataKeys {
  key?: string;
  id?: string;
  hash?: string;
  created_at?: string;
  revoked_at?: string;
  expire_at?: string;
  application: {
    id: string;
    name: string;
  };
}

export function isActiveApiKey(apiKey: SubscriptionDataKeys): boolean {
  if (apiKey.revoked_at) {
    return false;
  }

  if (!apiKey.expire_at) {
    return true;
  }

  return new Date(apiKey.expire_at).getTime() > Date.now();
}

export interface CreateSubscription {
  api_key_mode?: 'SHARED' | 'EXCLUSIVE' | 'UNSPECIFIED';
  application: string;
  general_conditions_accepted?: boolean;
  general_conditions_content_revision?: {
    pageId?: string;
    revision?: number;
  };
  plan: string;
  request?: string;
  configuration?: SubscriptionConsumerConfiguration;
  metadata?: Record<string, string>;
}

export interface UpdateSubscription extends Omit<Subscription, 'consumerConfiguration'> {
  configuration?: SubscriptionConsumerConfiguration;
}
