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
import { apimFetchJsonV1Env } from '../../../shared/api/apimClient';
import { previousKeyExpiryLabel as toPreviousKeyExpiryLabel } from '../../../shared/api-key-renewal';

/** Subset of GET /environments/{envId}/portal (console EnvSettings). */
export interface EnvironmentPortalConfiguration {
    apiScore?: {
        enabled?: boolean;
    };
    plan?: {
        security?: {
            sharedApiKey?: {
                enabled?: boolean;
            };
            customApiKey?: {
                enabled?: boolean;
            };
            apiKeyRenewal?: {
                previousKeyExpiry?: string;
            };
        };
    };
}

export async function getEnvironmentPortalConfiguration(environmentId: string): Promise<EnvironmentPortalConfiguration> {
    return apimFetchJsonV1Env<EnvironmentPortalConfiguration>(environmentId, '/portal');
}

export function isSharedApiKeyEnabled(config: EnvironmentPortalConfiguration | null | undefined): boolean {
    return Boolean(config?.plan?.security?.sharedApiKey?.enabled);
}

export function isCustomApiKeyEnabled(config: EnvironmentPortalConfiguration | null | undefined): boolean {
    return config?.plan?.security?.customApiKey?.enabled === true;
}

/** How long a previous API key stays valid after a renewal, in words, for the renewal copy. */
export function previousKeyExpiryLabel(config: EnvironmentPortalConfiguration | null | undefined): string {
    return toPreviousKeyExpiryLabel(config?.plan?.security?.apiKeyRenewal?.previousKeyExpiry);
}
