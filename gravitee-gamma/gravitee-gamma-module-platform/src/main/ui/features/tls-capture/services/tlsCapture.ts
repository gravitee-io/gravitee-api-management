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

import { apimFetchJsonV2 } from '../../../shared/api/apimClient';
import type { TlsCaptureState, UpdateTlsCaptureSettings } from '../types/tlsCapture';

export async function fetchTlsCaptureState(environmentId: string): Promise<TlsCaptureState> {
    return apimFetchJsonV2<TlsCaptureState>(environmentId, '/tls-capture');
}

export async function updateTlsCaptureSettings(environmentId: string, payload: UpdateTlsCaptureSettings): Promise<TlsCaptureState> {
    return apimFetchJsonV2<TlsCaptureState>(environmentId, '/tls-capture', {
        method: 'PUT',
        body: JSON.stringify(payload),
    });
}
