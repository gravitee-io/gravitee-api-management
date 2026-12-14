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
import { toPortalRedirectUrl } from './portal-redirect.util';

import { CONSTANTS_TESTING } from '../testing';

const REDIRECT_URL = 'https://url.test:3000/management/organizations/DEFAULT/environments/DEFAULT/portal/redirect';

describe('toPortalRedirectUrl', () => {
  it.each`
    openNewPortal | defaultPortal | expected
    ${true}       | ${undefined}  | ${`${REDIRECT_URL}?version=next`}
    ${true}       | ${'classic'}  | ${`${REDIRECT_URL}?version=next`}
    ${true}       | ${'next'}     | ${`${REDIRECT_URL}?version=next`}
    ${false}      | ${undefined}  | ${REDIRECT_URL}
    ${false}      | ${'classic'}  | ${REDIRECT_URL}
    ${false}      | ${'next'}     | ${REDIRECT_URL}
  `(
    'should return $expected when openNewPortal is $openNewPortal and the default portal is $defaultPortal',
    ({ openNewPortal, defaultPortal, expected }) => {
      expect(toPortalRedirectUrl({ ...CONSTANTS_TESTING, defaultPortal }, openNewPortal)).toEqual(expected);
    },
  );
});
