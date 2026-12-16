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
import { formatDuration } from '../time/formatDuration';
import { parseIso8601DurationSeconds } from '../time/iso8601Duration';

/** `plan.security.apikey.renewal.previousKeyExpiry` defaults to PT2H in the Management API. */
export const PREVIOUS_KEY_EXPIRY_DEFAULT_HOURS = 2;

const SECONDS_PER_HOUR = 3600;

/** Hours for a stored duration, or null when it is unparseable or not a whole number of hours. */
export function parsePreviousKeyExpiryHours(value: string | undefined): number | null {
    if (!value) {
        return null;
    }

    // java.time.Duration.parse accepts lowercase, so a value set in configuration can reach us as "pt2h".
    const seconds = parseIso8601DurationSeconds(value.toUpperCase());
    if (seconds === null || seconds % SECONDS_PER_HOUR !== 0) {
        return null;
    }

    return seconds / SECONDS_PER_HOUR;
}

/** How long a previous API key stays valid after a renewal, in words, for renewal copy. */
export function previousKeyExpiryLabel(value: string | undefined): string {
    const hours = parsePreviousKeyExpiryHours(value) ?? PREVIOUS_KEY_EXPIRY_DEFAULT_HOURS;

    return formatDuration(hours * SECONDS_PER_HOUR);
}
