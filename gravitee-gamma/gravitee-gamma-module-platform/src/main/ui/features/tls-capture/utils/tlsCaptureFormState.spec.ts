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

import {
    areTlsCaptureFormStatesEqual,
    buildTlsCaptureFormState,
    DEFAULT_SNAPSHOT_DURATION_HOURS,
    formatShortGatewayVersion,
    formatUpdatedBy,
    toUpdateTlsCapturePayload,
} from './tlsCaptureFormState';
import type { TlsCaptureState } from '../types/tlsCapture';

const BASE_STATE: TlsCaptureState = {
    enabled: true,
    expired: false,
    mode: 'SNAPSHOT',
    snapshotDurationHours: 168,
    expiresAt: '2026-12-23T12:00:00Z',
    includePlainHttp: false,
    includeCertificateMetadata: true,
    updatedAt: '2026-12-16T12:00:00Z',
    updatedBy: 'admin',
    gateways: [],
};

describe('tlsCaptureFormState', () => {
    it('returns safe disabled defaults when state is undefined', () => {
        expect(buildTlsCaptureFormState(undefined)).toEqual({
            enabled: false,
            mode: 'CONTINUOUS',
            snapshotDurationHours: DEFAULT_SNAPSHOT_DURATION_HOURS,
            includePlainHttp: true,
            includeCertificateMetadata: true,
        });
    });

    it('maps backend state to form state and falls back to 24 hours when snapshotDurationHours is null', () => {
        expect(buildTlsCaptureFormState(BASE_STATE)).toEqual({
            enabled: true,
            mode: 'SNAPSHOT',
            snapshotDurationHours: 168,
            includePlainHttp: false,
            includeCertificateMetadata: true,
        });

        expect(
            buildTlsCaptureFormState({
                ...BASE_STATE,
                mode: 'CONTINUOUS',
                snapshotDurationHours: null,
            }).snapshotDurationHours,
        ).toBe(24);
    });

    it('detects form state equality across all fields', () => {
        const left = buildTlsCaptureFormState(BASE_STATE);
        const right = { ...left };
        expect(areTlsCaptureFormStatesEqual(left, right)).toBe(true);
        expect(areTlsCaptureFormStatesEqual(left, { ...right, enabled: false })).toBe(false);
        expect(areTlsCaptureFormStatesEqual(left, { ...right, mode: 'CONTINUOUS' })).toBe(false);
        expect(areTlsCaptureFormStatesEqual(left, { ...right, snapshotDurationHours: 720 })).toBe(false);
        expect(areTlsCaptureFormStatesEqual(left, { ...right, includePlainHttp: true })).toBe(false);
        expect(areTlsCaptureFormStatesEqual(left, { ...right, includeCertificateMetadata: false })).toBe(false);
    });

    it('clears snapshotDurationHours when building a CONTINUOUS update payload', () => {
        expect(
            toUpdateTlsCapturePayload({
                enabled: true,
                mode: 'CONTINUOUS',
                snapshotDurationHours: 168,
                includePlainHttp: true,
                includeCertificateMetadata: false,
            }),
        ).toEqual({
            enabled: true,
            mode: 'CONTINUOUS',
            snapshotDurationHours: null,
            includePlainHttp: true,
            includeCertificateMetadata: false,
        });

        expect(
            toUpdateTlsCapturePayload({
                enabled: true,
                mode: 'SNAPSHOT',
                snapshotDurationHours: 720,
                includePlainHttp: false,
                includeCertificateMetadata: true,
            }),
        ).toEqual({
            enabled: true,
            mode: 'SNAPSHOT',
            snapshotDurationHours: 720,
            includePlainHttp: false,
            includeCertificateMetadata: true,
        });
    });

    it('formats short gateway version strings cleanly', () => {
        expect(formatShortGatewayVersion('4.15.0-SNAPSHOT (build: 1234)')).toBe('4.15.0-SNAPSHOT');
        expect(formatShortGatewayVersion('  4.15.0  ')).toBe('4.15.0');
        expect(formatShortGatewayVersion('')).toBe('-');
        expect(formatShortGatewayVersion(null)).toBe('-');
        expect(formatShortGatewayVersion(undefined)).toBe('-');
    });

    it('hides raw UUIDs in updatedBy while preserving display names', () => {
        expect(formatUpdatedBy('admin')).toBe('admin');
        expect(formatUpdatedBy('  marc@graviteesource.com  ')).toBe('marc@graviteesource.com');
        expect(formatUpdatedBy('550e8400-e29b-41d4-a716-446655440000')).toBeNull();
        expect(formatUpdatedBy('')).toBeNull();
        expect(formatUpdatedBy(null)).toBeNull();
    });
});
