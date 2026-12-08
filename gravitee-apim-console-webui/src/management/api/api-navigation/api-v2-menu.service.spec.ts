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
import { beforeEach, describe, expect, it } from '@jest/globals';
import { TestBed } from '@angular/core/testing';
import { LICENSE_CONFIGURATION_TESTING } from '@gravitee/ui-particles-angular';

import { ApiV2MenuService } from './api-v2-menu.service';

import { GioTestingModule } from '../../../shared/testing';
import { GioTestingPermissionProvider } from '../../../shared/components/gio-permission/gio-permission.service';
import { EnvironmentSettingsService } from '../../../services-ngx/environment-settings.service';
import { fakeApiV2 } from '../../../entities/management-api-v2';

describe('ApiV2MenuService', () => {
  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        ApiV2MenuService,
        { provide: 'LicenseConfiguration', useValue: LICENSE_CONFIGURATION_TESTING },
        { provide: GioTestingPermissionProvider, useValue: ['api-definition-r'] },
        { provide: EnvironmentSettingsService, useValue: { getSnapshot: () => ({ apiScore: { enabled: false } }) } },
      ],
      imports: [GioTestingModule],
    });
  });

  it('should include Policy Studio menu when user has api-definition-r permission', () => {
    const menu = TestBed.inject(ApiV2MenuService).getMenu(fakeApiV2());

    expect(menu.subMenuItems).toContainEqual({ displayName: 'Policy Studio', routerLink: 'v2/policy-studio' });
  });

  it('should not include Policy Studio menu when user lacks api-definition-r permission', () => {
    TestBed.overrideProvider(GioTestingPermissionProvider, { useValue: ['api-plan-r', 'api-plan-u'] });

    const menu = TestBed.inject(ApiV2MenuService).getMenu(fakeApiV2());

    expect(menu.subMenuItems.some(item => item.displayName === 'Policy Studio')).toBe(false);
  });
});
