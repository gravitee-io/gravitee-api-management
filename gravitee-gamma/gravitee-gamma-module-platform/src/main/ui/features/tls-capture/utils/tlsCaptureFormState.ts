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

import type { TlsCaptureFormState, TlsCaptureState, UpdateTlsCaptureSettings } from '../types/tlsCapture';

export interface SnapshotDurationOption {
    readonly hours: number;
    readonly label: string;
}

export const DEFAULT_SNAPSHOT_DURATION_HOURS = 24;

export const SNAPSHOT_DURATION_OPTIONS: readonly SnapshotDurationOption[] = [
    { hours: 24, label: '24 hours' },
    { hours: 168, label: '7 days' },
    { hours: 720, label: '30 days' },
];

const UUID_PATTERN = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

export function buildTlsCaptureFormState(state?: TlsCaptureState): TlsCaptureFormState {
    return {
        enabled: state?.enabled ?? false,
        mode: state?.mode ?? 'CONTINUOUS',
        snapshotDurationHours: state?.snapshotDurationHours ?? DEFAULT_SNAPSHOT_DURATION_HOURS,
        includePlainHttp: state?.includePlainHttp ?? true,
        includeCertificateMetadata: state?.includeCertificateMetadata ?? true,
    };
}

export function areTlsCaptureFormStatesEqual(left: TlsCaptureFormState, right: TlsCaptureFormState): boolean {
    return (
        left.enabled === right.enabled &&
        left.mode === right.mode &&
        left.snapshotDurationHours === right.snapshotDurationHours &&
        left.includePlainHttp === right.includePlainHttp &&
        left.includeCertificateMetadata === right.includeCertificateMetadata
    );
}

export function toUpdateTlsCapturePayload(form: TlsCaptureFormState): UpdateTlsCaptureSettings {
    return {
        enabled: form.enabled,
        mode: form.mode,
        snapshotDurationHours: form.mode === 'SNAPSHOT' ? form.snapshotDurationHours : null,
        includePlainHttp: form.includePlainHttp,
        includeCertificateMetadata: form.includeCertificateMetadata,
    };
}

export function formatShortGatewayVersion(version?: string | null): string {
    if (!version) {
        return '-';
    }
    return version.trim().split(/\s+/)[0] || '-';
}

export function formatUpdatedBy(updatedBy?: string | null): string | null {
    const trimmed = updatedBy?.trim();
    if (!trimmed || UUID_PATTERN.test(trimmed)) {
        return null;
    }
    return trimmed;
}
