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
import { GioLicenseService, LicenseOptions } from '@gravitee/ui-particles-angular';
import { Observable, of } from 'rxjs';
import { catchError } from 'rxjs/operators';

import { Constants } from '../../../entities/Constants';
import { ApimFeature } from '../gio-license/gio-license-data';

export const BRANDED_SENDER_LICENSE_OPTIONS: LicenseOptions = { feature: ApimFeature.APIM_BRANDED_SENDER };

export const BRANDED_SENDER_LOCK_MESSAGE =
  'Sending from your own address requires the branded sender feature. Without it, emails are sent from the platform address.';

/**
 * On a multi-tenant installation, only an organization whose license has the branded sender feature may change its
 * email sender; the Management API refuses the change otherwise. A standalone installation is never locked, and a
 * license that cannot be read locks the sender rather than leaving the settings page unable to load.
 */
export const isBrandedSenderLocked$ = (constants: Constants, licenseService: GioLicenseService): Observable<boolean> =>
  constants.org.settings?.management?.installationType === 'multi-tenant'
    ? licenseService.isMissingFeature$(ApimFeature.APIM_BRANDED_SENDER).pipe(catchError(() => of(true)))
    : of(false);
