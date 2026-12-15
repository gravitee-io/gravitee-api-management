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

/**
 * The options containing the query, case-insensitively. A blank query keeps every option.
 *
 * @example
 * filterOptions(['KJFK', 'KLAX', 'EGLL'], 'k') → ['KJFK', 'KLAX']
 */
export function filterOptions(options: string[], query: string): string[] {
  const needle = query.trim().toLowerCase();
  if (needle.length === 0) return options;
  return options.filter(option => option.toLowerCase().includes(needle));
}

/**
 * The option equal to the value when case is ignored, if any.
 *
 * @example
 * findOptionIgnoringCase(['KJFK'], 'kjfk') → 'KJFK'
 */
export function findOptionIgnoringCase(options: Iterable<string>, value: string): string | undefined {
  const needle = value.toLowerCase();
  for (const option of options) {
    if (option.toLowerCase() === needle) return option;
  }
  return undefined;
}

/**
 * The distinct values of a comma-separated string, in order.
 *
 * @example
 * splitValues('KJFK, KLAX,,KJFK') → ['KJFK', 'KLAX']
 */
export function splitValues(value: string): string[] {
  const values = value
    .split(',')
    .map(item => item.trim())
    .filter(item => item.length > 0);
  return Array.from(new Set(values));
}

/**
 * The submitted form of several values: sorted and comma-separated, as `gmd-checkbox-group` submits them.
 *
 * @example
 * joinValues(['KLAX', 'KJFK']) → 'KJFK,KLAX'
 */
export function joinValues(values: string[]): string {
  return [...values].sort().join(',');
}
