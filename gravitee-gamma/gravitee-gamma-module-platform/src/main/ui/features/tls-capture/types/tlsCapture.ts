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

export type TlsCaptureMode = 'CONTINUOUS' | 'SNAPSHOT';

export interface GatewayTlsReadiness {
    id: string;
    hostname?: string | null;
    ip?: string | null;
    version?: string | null;
    javaVersion?: string | null;
    operatingSystem?: string | null;
    tags?: string[];
    startedAt?: string | null;
    lastHeartbeatAt?: string | null;
    state: string;
    pqcCapable: boolean;
    pqcCapabilityReason: string;
    captureHookActive: boolean;
}

export interface TlsCaptureState {
    enabled: boolean;
    expired: boolean;
    mode: TlsCaptureMode;
    snapshotDurationHours?: number | null;
    expiresAt?: string | null;
    includePlainHttp: boolean;
    includeCertificateMetadata: boolean;
    updatedAt?: string | null;
    updatedBy?: string | null;
    gateways: GatewayTlsReadiness[];
}

export interface UpdateTlsCaptureSettings {
    enabled: boolean;
    mode: TlsCaptureMode;
    snapshotDurationHours?: number | null;
    includePlainHttp: boolean;
    includeCertificateMetadata: boolean;
}

export interface TlsCaptureFormState {
    enabled: boolean;
    mode: TlsCaptureMode;
    snapshotDurationHours: number;
    includePlainHttp: boolean;
    includeCertificateMetadata: boolean;
}
