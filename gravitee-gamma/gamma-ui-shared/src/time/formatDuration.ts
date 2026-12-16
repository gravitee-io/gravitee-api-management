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
const SECONDS_PER_MINUTE = 60;
const SECONDS_PER_HOUR = 60 * SECONDS_PER_MINUTE;
const SECONDS_PER_DAY = 24 * SECONDS_PER_HOUR;

/** Largest first, ending at a unit that divides every whole number of seconds. */
const UNITS = [
    { unit: 'day', seconds: SECONDS_PER_DAY },
    { unit: 'hour', seconds: SECONDS_PER_HOUR },
    { unit: 'minute', seconds: SECONDS_PER_MINUTE },
    { unit: 'second', seconds: 1 },
] as const;

function format(value: number, unit: (typeof UNITS)[number]['unit']): string {
    return new Intl.NumberFormat('en', { style: 'unit', unit, unitDisplay: 'long' }).format(value);
}

/**
 * A duration in words, in the largest unit that divides it exactly: 259200 -> "3 days",
 * 129600 -> "36 hours", 300 -> "5 minutes". It never rounds, so a value reads as days only
 * when it is a whole number of them.
 *
 * @throws RangeError when the duration is not a positive whole number of seconds, rather than
 * printing a figure the caller did not mean.
 */
export function formatDuration(totalSeconds: number): string {
    if (!Number.isInteger(totalSeconds) || totalSeconds <= 0) {
        throw new RangeError(`Expected a positive whole number of seconds, got ${totalSeconds}`);
    }

    const match = UNITS.find(({ seconds }) => totalSeconds % seconds === 0) ?? UNITS[UNITS.length - 1];
    return format(totalSeconds / match.seconds, match.unit);
}
