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
import { previousApiKeyExpiryLabel } from './previousApiKeyExpiry';

import { Constants } from '../entities/Constants';

function constantsWith(previousKeyExpiry?: string): Constants {
  return { env: { settings: { plan: { security: { apiKeyRenewal: { previousKeyExpiry } } } } } } as unknown as Constants;
}

describe('previousApiKeyExpiryLabel', () => {
  it.each([
    ['PT1H', '1 hour'],
    ['PT2H', '2 hours'],
    ['PT72H', '3 days'],
    ['P14D', '14 days'],
    ['P30D', '30 days'],
    ['PT5H', '5 hours'],
  ])('describes %s as %s', (stored, expected) => {
    expect(previousApiKeyExpiryLabel(constantsWith(stored))).toEqual(expected);
  });

  it('accepts the lowercase form the Management API stores verbatim', () => {
    expect(previousApiKeyExpiryLabel(constantsWith('pt2h'))).toEqual('2 hours');
  });

  it.each([undefined, '', 'banana', 'PT90M', 'P1M'])('falls back to two hours for %s', stored => {
    expect(previousApiKeyExpiryLabel(constantsWith(stored))).toEqual('2 hours');
  });

  it('falls back to two hours when the environment has no settings', () => {
    expect(previousApiKeyExpiryLabel({} as Constants)).toEqual('2 hours');
  });
});
