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

export interface EnvironmentPortalSettings {
    portal?: { entrypoint?: string };
    plan?: {
        security?: {
            apikey?: { enabled?: boolean };
            oauth2?: { enabled?: boolean };
            jwt?: { enabled?: boolean };
            mtls?: { enabled?: boolean };
            keyless?: { enabled?: boolean };
            push?: { enabled?: boolean };
        };
    };
}

/**
 * Subset of GET /environments/{envId}/portal (classic Console EnvSettings).
 * Includes feature flags (API Score, API Review) and primary-owner modes for APIs and API Products.
 */
export interface EnvironmentPortalConfiguration {
    apiScore?: { enabled?: boolean };
    apiReview?: { enabled?: boolean };
    plan?: {
        security?: {
            customApiKey?: { enabled?: boolean };
            sharedApiKey?: { enabled?: boolean };
            apiKeyRenewal?: { previousKeyExpiry?: string };
        };
    };
    api?: { primaryOwnerMode?: string };
    apiProduct?: { primaryOwnerMode?: string };
}

export async function getEnvironmentPortalSettings(environmentId: string): Promise<EnvironmentPortalSettings> {
    return apimFetchJsonV1Env<EnvironmentPortalSettings>(environmentId, '/settings');
}

export async function getEnvironmentPortalConfiguration(environmentId: string): Promise<EnvironmentPortalConfiguration> {
    return apimFetchJsonV1Env<EnvironmentPortalConfiguration>(environmentId, '/portal');
}
