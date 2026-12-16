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
import { parsePreviousKeyExpiryHours, toPreviousKeyExpiryIso, validatePreviousKeyExpiryHours } from './previousKeyExpiry';

describe('parsePreviousKeyExpiryHours', () => {
    it.each([
        ['PT2H', 2],
        ['PT720H', 720],
        ['P14D', 336],
        ['P30D', 720],
        ['PT1H', 1],
    ])('reads %s as %s hours', (value, expected) => {
        expect(parsePreviousKeyExpiryHours(value)).toBe(expected);
    });

    it('accepts the lowercase form the Management API stores verbatim', () => {
        expect(parsePreviousKeyExpiryHours('pt2h')).toBe(2);
        expect(parsePreviousKeyExpiryHours('p14d')).toBe(336);
    });

    it.each(['', undefined, 'banana', '14 days', 'P1M', 'PT90M', 'PT1H30M', 'PT0S'])('returns null for %s', value => {
        expect(parsePreviousKeyExpiryHours(value)).toBeNull();
    });
});

describe('toPreviousKeyExpiryIso', () => {
    it('writes hours back as an ISO-8601 duration', () => {
        expect(toPreviousKeyExpiryIso(2)).toBe('PT2H');
        expect(toPreviousKeyExpiryIso(336)).toBe('PT336H');
    });
});

describe('validatePreviousKeyExpiryHours', () => {
    it.each(['1', '2', '720'])('accepts %s', value => {
        expect(validatePreviousKeyExpiryHours(value)).toBeNull();
    });

    it.each([
        ['', 'Enter a duration in hours'],
        ['   ', 'Enter a duration in hours'],
        ['abc', 'Enter a duration in hours'],
        ['1.5', 'Enter a whole number of hours'],
        ['0', 'Enter at least 1 hour'],
        ['-2', 'Enter at least 1 hour'],
        ['721', 'Enter at most 720 hours (30 days)'],
    ])('rejects %s', (value, message) => {
        expect(validatePreviousKeyExpiryHours(value)).toBe(message);
    });
});
