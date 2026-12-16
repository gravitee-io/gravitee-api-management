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

import { useMutation, useQueryClient } from '@tanstack/react-query';

import { useEnvironment } from '@gravitee/gamma-modules-sdk';

import { notify } from '../../../shared/notify';
import { environmentPortalKeys } from '../../../shared/utils/queryKeys';
import { ENVIRONMENT_PORTAL_CONFIGURATION_QUERY_KEY } from '../../applications/hooks/useEnvironmentPortalConfiguration';
import type { PortalSettings } from '../services/portalSettings';
import { savePortalSettings } from '../services/portalSettings';
import { portalSettingsKeys } from '../utils/queryKeys';

interface SavePortalSettingsOptions {
    readonly successMessage?: string;
    readonly errorMessage?: string;
}

export function useSavePortalSettings(options?: SavePortalSettingsOptions) {
    const env = useEnvironment();
    const queryClient = useQueryClient();

    return useMutation({
        mutationFn: (payload: PortalSettings) => savePortalSettings(env!.id, payload),
        onSuccess: () => {
            const envId = env?.id ?? '';
            queryClient.invalidateQueries({ queryKey: portalSettingsKeys.env(envId) });
            queryClient.invalidateQueries({ queryKey: environmentPortalKeys.detail(envId) });
            queryClient.invalidateQueries({ queryKey: ENVIRONMENT_PORTAL_CONFIGURATION_QUERY_KEY });
            notify.success(options?.successMessage ?? 'Security plan types saved successfully.');
        },
        onError: error => notify.error(error, options?.errorMessage ?? 'Failed to save security plan types.'),
    });
}
