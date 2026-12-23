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

import { Alert, AlertDescription, DateCell } from '@gravitee/graphene-core';
import { InfoIcon, TriangleAlertIcon } from '@gravitee/graphene-core/icons';
import { useQueryClient } from '@tanstack/react-query';
import { useEffect, useState } from 'react';

import { useEnvironment, useHasPermission } from '@gravitee/gamma-modules-sdk';

import { OrgSettingsFormShell } from '../features/organization-settings/components/OrgSettingsFormShell';
import { ConnectedGatewaysCard } from '../features/tls-capture/components/ConnectedGatewaysCard';
import { TlsCaptureSettingsCard } from '../features/tls-capture/components/TlsCaptureSettingsCard';
import { useTlsCaptureState } from '../features/tls-capture/hooks/useTlsCaptureState';
import { useUpdateTlsCaptureSettings } from '../features/tls-capture/hooks/useUpdateTlsCaptureSettings';
import type { TlsCaptureFormState } from '../features/tls-capture/types/tlsCapture';
import { tlsCaptureKeys } from '../features/tls-capture/utils/queryKeys';
import {
    areTlsCaptureFormStatesEqual,
    buildTlsCaptureFormState,
    toUpdateTlsCapturePayload,
} from '../features/tls-capture/utils/tlsCaptureFormState';
import { useForbiddenResourceRedirect } from '../shared/hooks/useForbiddenResourceRedirect';
import { isForbiddenApiError } from '../shared/utils/apiErrors';

const MAX_TIMER_DELAY_MS = 2_147_483_647;
const EXPIRY_REFETCH_GRACE_MS = 1_000;

export function TlsCapturePage() {
    const env = useEnvironment();
    if (!env?.id) {
        return null;
    }
    return <EnvironmentTlsCapturePage key={env.id} environmentId={env.id} />;
}

function EnvironmentTlsCapturePage({ environmentId }: Readonly<{ environmentId: string }>) {
    const canEdit = useHasPermission({ anyOf: ['environment-settings-u'] });
    const canReadGateways = useHasPermission({ anyOf: ['environment-instance-r'] });
    const queryClient = useQueryClient();
    const { data: state, isLoading, isError, error } = useTlsCaptureState(environmentId);
    const saveMutation = useUpdateTlsCaptureSettings();

    const [draft, setDraft] = useState<TlsCaptureFormState | null>(null);

    const isForbidden = isForbiddenApiError(isError, error);
    useForbiddenResourceRedirect({
        isForbidden,
        navItemKey: 'tls-capture',
        permissionPrefix: [],
        redirectTo: '../applications',
    });

    const activeSnapshotExpiresAt = state?.enabled && state.mode === 'SNAPSHOT' && !state.expired ? state.expiresAt : null;

    useEffect(() => {
        if (!activeSnapshotExpiresAt) {
            return;
        }
        const remainingMs = Date.parse(activeSnapshotExpiresAt) - Date.now();
        if (Number.isNaN(remainingMs)) {
            return;
        }
        const delayMs = Math.min(Math.max(remainingMs, 0) + EXPIRY_REFETCH_GRACE_MS, MAX_TIMER_DELAY_MS);
        const timerId = window.setTimeout(() => {
            void queryClient.invalidateQueries({ queryKey: tlsCaptureKeys.env(environmentId) });
        }, delayMs);
        return () => window.clearTimeout(timerId);
    }, [activeSnapshotExpiresAt, environmentId, queryClient]);

    const savedState = buildTlsCaptureFormState(state);
    const formState = draft ?? savedState;
    const isDirty = draft !== null && !areTlsCaptureFormStatesEqual(draft, savedState);

    function handleSave() {
        if (!state || !isDirty || saveMutation.isPending) {
            return;
        }
        saveMutation.mutate(
            { environmentId, payload: toUpdateTlsCapturePayload(formState) },
            {
                onSuccess: () => {
                    setDraft(null);
                },
            },
        );
    }

    if (isForbidden) {
        return null;
    }

    return (
        <OrgSettingsFormShell
            title="TLS Capture"
            description="Collect TLS handshake and certificate details from gateway traffic in this environment."
            canEdit={canEdit}
            isDirty={isDirty}
            isSaving={saveMutation.isPending}
            isLoading={isLoading}
            isError={isError}
            showArchitectureOverrideWarning={false}
            onSave={handleSave}
            onDiscard={() => setDraft(null)}
        >
            {state?.expired ? (
                <Alert variant="warning" data-testid="tls-capture-expired-banner">
                    <TriangleAlertIcon className="size-4" aria-hidden />
                    <AlertDescription>
                        Timed capture ended on{' '}
                        {state.expiresAt ? <DateCell value={state.expiresAt} format="absolute" /> : 'the configured time'}. Gateways are no
                        longer recording TLS traffic.
                    </AlertDescription>
                </Alert>
            ) : state?.enabled && state.mode === 'SNAPSHOT' && state.expiresAt ? (
                <Alert data-testid="tls-capture-snapshot-banner">
                    <InfoIcon className="size-4" aria-hidden />
                    <AlertDescription>
                        Timed capture active until <DateCell value={state.expiresAt} format="absolute" />.
                    </AlertDescription>
                </Alert>
            ) : null}

            <TlsCaptureSettingsCard
                value={formState}
                disabled={!canEdit || saveMutation.isPending}
                updatedAt={state?.updatedAt}
                updatedBy={state?.updatedBy}
                onChange={setDraft}
            />

            {canReadGateways ? <ConnectedGatewaysCard gateways={state?.gateways ?? []} captureEnabled={state?.enabled ?? false} /> : null}
        </OrgSettingsFormShell>
    );
}
