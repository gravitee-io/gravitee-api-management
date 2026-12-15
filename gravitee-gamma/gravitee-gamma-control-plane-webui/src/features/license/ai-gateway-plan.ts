/*
 * Copyright (C) 2026 The Gravitee team (http://gravitee.io)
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
import { useSyncExternalStore } from 'react';

import { licenseService } from '@gravitee/gamma-modules-sdk';

/** The AI Gateway plan an organization is on, by the tier of its license. Only the name shown should need it after DR-338. */
const AI_GATEWAY_PLANS = { 'ai-gateway-free': 'Free', 'ai-gateway-team': 'Team' } as const;

export type AiGatewayPlan = (typeof AI_GATEWAY_PLANS)[keyof typeof AI_GATEWAY_PLANS];

const subscribe = (listener: () => void) => licenseService.subscribe(listener);

const readPlan = (): AiGatewayPlan | undefined => {
    const tier = licenseService.getLicense()?.tier;
    return Object.entries(AI_GATEWAY_PLANS).find(([planTier]) => planTier === tier)?.[1];
};

/** The plan of an organization whose license is for AI Gateway alone; undefined for any other. */
export function useAiGatewayPlan(): AiGatewayPlan | undefined {
    return useSyncExternalStore(subscribe, readPlan);
}
