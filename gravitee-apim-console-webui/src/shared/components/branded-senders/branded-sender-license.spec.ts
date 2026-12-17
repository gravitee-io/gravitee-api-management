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
import { GioLicenseService } from '@gravitee/ui-particles-angular';
import { firstValueFrom, Observable, of, throwError } from 'rxjs';

import { isBrandedSenderLocked$ } from './branded-sender-license';

import { Constants } from '../../../entities/Constants';
import { CONSTANTS_TESTING } from '../../testing';

describe('isBrandedSenderLocked$', () => {
  const constants = (installationType: 'standalone' | 'multi-tenant'): Constants => ({
    ...CONSTANTS_TESTING,
    org: { ...CONSTANTS_TESTING.org, settings: { ...CONSTANTS_TESTING.org.settings, management: { installationType } } },
  });
  const licenseService = (isMissingFeature$: (feature: string) => Observable<boolean>) =>
    ({ isMissingFeature$ }) as unknown as GioLicenseService;

  it('should lock a multi-tenant organization whose license lacks the branded sender feature', async () => {
    const locked$ = isBrandedSenderLocked$(
      constants('multi-tenant'),
      licenseService(feature => of(feature === 'apim-branded-sender')),
    );

    expect(await firstValueFrom(locked$)).toEqual(true);
  });

  it('should not lock a multi-tenant organization whose license has the branded sender feature', async () => {
    const locked$ = isBrandedSenderLocked$(
      constants('multi-tenant'),
      licenseService(() => of(false)),
    );

    expect(await firstValueFrom(locked$)).toEqual(false);
  });

  it('should lock a multi-tenant organization when its license cannot be loaded', async () => {
    const locked$ = isBrandedSenderLocked$(
      constants('multi-tenant'),
      licenseService(() => throwError(() => new Error('License unavailable'))),
    );

    expect(await firstValueFrom(locked$)).toEqual(true);
  });

  it('should never lock a standalone installation', async () => {
    const locked$ = isBrandedSenderLocked$(
      constants('standalone'),
      licenseService(() => throwError(() => new Error('The license must not be read'))),
    );

    expect(await firstValueFrom(locked$)).toEqual(false);
  });
});
