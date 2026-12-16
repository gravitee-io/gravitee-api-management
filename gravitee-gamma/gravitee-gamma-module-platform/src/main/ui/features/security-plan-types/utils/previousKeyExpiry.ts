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
import { PREVIOUS_KEY_EXPIRY_DEFAULT_HOURS, parsePreviousKeyExpiryHours } from '../../../shared/api-key-renewal';

export { PREVIOUS_KEY_EXPIRY_DEFAULT_HOURS, parsePreviousKeyExpiryHours };

export const PREVIOUS_KEY_EXPIRY_MIN_HOURS = 1;
export const PREVIOUS_KEY_EXPIRY_MAX_HOURS = 720;

export function toPreviousKeyExpiryIso(hours: number): string {
    return `PT${hours}H`;
}

/** The message to show under the field, or null when the typed value can be saved. */
export function validatePreviousKeyExpiryHours(value: string): string | null {
    const trimmed = value.trim();
    if (trimmed === '') {
        return 'Enter a duration in hours';
    }

    const hours = Number(trimmed);
    if (Number.isNaN(hours)) {
        return 'Enter a duration in hours';
    }
    if (!Number.isInteger(hours)) {
        return 'Enter a whole number of hours';
    }
    if (hours < PREVIOUS_KEY_EXPIRY_MIN_HOURS) {
        return `Enter at least ${PREVIOUS_KEY_EXPIRY_MIN_HOURS} hour`;
    }
    if (hours > PREVIOUS_KEY_EXPIRY_MAX_HOURS) {
        return `Enter at most ${PREVIOUS_KEY_EXPIRY_MAX_HOURS} hours (30 days)`;
    }
    return null;
}
