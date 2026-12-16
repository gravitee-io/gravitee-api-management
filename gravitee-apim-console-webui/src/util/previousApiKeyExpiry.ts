/*
 * Copyright (C) 2015 The Gravitee team (http://gravitee.io)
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
import { Constants } from '../entities/Constants';

const DEFAULT_PREVIOUS_KEY_EXPIRY_HOURS = 2;
const HOURS_PER_DAY = 24;

/**
 * Matches the java.time.Duration grammar the Management API stores: P[nD]T[nH][nM][n.nS], no calendar periods.
 * Case-insensitive because Duration.parse is, so the API accepts and stores values such as `pt2h` verbatim.
 */
const ISO_8601_DURATION = /^P(?:(\d+)D)?(?:T(?:(\d+)H)?(?:(\d+)M)?(?:(\d+(?:\.\d+)?)S)?)?$/i;

function toNumber(value: string | undefined): number {
  return value ? Number(value) : 0;
}

function parseHours(value: string | undefined): number | null {
  const trimmed = value?.trim();
  if (!trimmed) {
    return null;
  }

  const match = ISO_8601_DURATION.exec(trimmed);
  if (!match) {
    return null;
  }

  const [, days, hours, minutes, seconds] = match;
  const totalSeconds = toNumber(days) * 86400 + toNumber(hours) * 3600 + toNumber(minutes) * 60 + toNumber(seconds);

  return totalSeconds > 0 && totalSeconds % 3600 === 0 ? totalSeconds / 3600 : null;
}

function pluralize(count: number, unit: string): string {
  return `${count} ${unit}${count === 1 ? '' : 's'}`;
}

/** Human phrase for how long the previous API key stays valid, for example "2 hours" or "14 days". */
export function previousApiKeyExpiryLabel(constants: Constants): string {
  const hours = parseHours(constants?.env?.settings?.plan?.security?.apiKeyRenewal?.previousKeyExpiry) ?? DEFAULT_PREVIOUS_KEY_EXPIRY_HOURS;

  return hours % HOURS_PER_DAY === 0 ? pluralize(hours / HOURS_PER_DAY, 'day') : pluralize(hours, 'hour');
}
