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

import { fetchTlsCaptureState, updateTlsCaptureSettings } from './tlsCapture';
import { apimFetchJsonV2 } from '../../../shared/api/apimClient';

jest.mock('../../../shared/api/apimClient', () => ({
    apimFetchJsonV2: jest.fn(),
}));

const mockApimFetchJsonV2 = jest.mocked(apimFetchJsonV2);

describe('tlsCapture service', () => {
    afterEach(() => jest.clearAllMocks());

    it('fetches TLS capture state from MAPI v2 /tls-capture', async () => {
        const expected = {
            enabled: false,
            expired: false,
            mode: 'CONTINUOUS',
            includePlainHttp: true,
            includeCertificateMetadata: true,
            gateways: [],
        };
        mockApimFetchJsonV2.mockResolvedValue(expected);

        const result = await fetchTlsCaptureState('env-1');

        expect(mockApimFetchJsonV2).toHaveBeenCalledWith('env-1', '/tls-capture');
        expect(result).toEqual(expected);
    });

    it('updates TLS capture settings with a PUT to MAPI v2 /tls-capture', async () => {
        const payload = {
            enabled: true,
            mode: 'SNAPSHOT' as const,
            snapshotDurationHours: 168,
            includePlainHttp: false,
            includeCertificateMetadata: true,
        };
        const expected = { ...payload, expired: false, gateways: [] };
        mockApimFetchJsonV2.mockResolvedValue(expected);

        const result = await updateTlsCaptureSettings('env-1', payload);

        expect(mockApimFetchJsonV2).toHaveBeenCalledWith('env-1', '/tls-capture', {
            method: 'PUT',
            body: JSON.stringify(payload),
        });
        expect(result).toEqual(expected);
    });
});
