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
import { formatDuration } from './index';

describe('formatDuration', () => {
    it.each([
        [1, '1 second'],
        [45, '45 seconds'],
        [60, '1 minute'],
        [300, '5 minutes'],
        [3600, '1 hour'],
        [43_200, '12 hours'],
        [86_400, '1 day'],
        [259_200, '3 days'],
    ])('describes %i seconds as %s', (seconds, expected) => {
        expect(formatDuration(seconds)).toBe(expected);
    });

    it('uses the largest unit that divides the duration exactly, so it never rounds', () => {
        expect(formatDuration(129_600)).toBe('36 hours');
        expect(formatDuration(5_400)).toBe('90 minutes');
        expect(formatDuration(3_661)).toBe('3,661 seconds');
    });

    it.each([0, -1, 1.5, NaN])('rejects %p rather than printing a figure the caller did not mean', value => {
        expect(() => formatDuration(value)).toThrow(RangeError);
    });
});
