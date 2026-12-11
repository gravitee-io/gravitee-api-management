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
import { ApimApiError } from '../../../shared/api/apimClient';
import type { OrganizationUserQuota } from '../types/user';

export const USER_LIMIT_MESSAGE = "You've reached your user limit. Contact support to add more users.";

export function isUserLimitReached(quota: OrganizationUserQuota | undefined): boolean {
    if (quota?.limit === undefined || quota.limit === null) return false;
    return quota.used >= quota.limit;
}

export function isUserLimitError(error: unknown): boolean {
    if (!(error instanceof ApimApiError) || error.status !== 403) return false;
    const body = error.body;
    return typeof body === 'object' && body !== null && 'technicalCode' in body && body.technicalCode === 'user.limitReached';
}
