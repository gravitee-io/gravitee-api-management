/*
 * Copyright (C) 2025 The Gravitee team (http://gravitee.io)
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *         http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
import { filterOptions, findOptionIgnoringCase, joinValues, splitValues } from './gmd-select-options';

describe('gmd-select options', () => {
  it('should filter options containing the query, ignoring case', () => {
    expect(filterOptions(['KJFK', 'KLAX', 'EGLL'], ' k ')).toEqual(['KJFK', 'KLAX']);
  });

  it('should keep every option for a blank query', () => {
    expect(filterOptions(['KJFK', 'KLAX'], '  ')).toEqual(['KJFK', 'KLAX']);
  });

  it('should find an option ignoring case', () => {
    expect(findOptionIgnoringCase(['KJFK'], 'kjfk')).toBe('KJFK');
    expect(findOptionIgnoringCase(['KJFK'], 'KLAX')).toBeUndefined();
  });

  it('should split a comma-separated value into distinct trimmed values', () => {
    expect(splitValues('KJFK, KLAX,,KJFK')).toEqual(['KJFK', 'KLAX']);
  });

  it('should join values sorted', () => {
    expect(joinValues(['KLAX', 'EGLL', 'KJFK'])).toBe('EGLL,KJFK,KLAX');
  });
});
