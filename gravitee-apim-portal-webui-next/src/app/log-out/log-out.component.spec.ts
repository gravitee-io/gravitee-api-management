/*
 * Copyright (C) 2024 The Gravitee team (http://gravitee.io)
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
import { HttpTestingController } from '@angular/common/http/testing';
import { ComponentFixture, fakeAsync, TestBed, tick } from '@angular/core/testing';
import { Router } from '@angular/router';
import { firstValueFrom } from 'rxjs';

import { LogOutComponent } from './log-out.component';
import { fakePortalNavigationLink } from '../../entities/portal-navigation/portal-navigation-item.fixture';
import { fakeUser } from '../../entities/user/user.fixtures';
import { ConfigService } from '../../services/config.service';
import { CurrentUserService } from '../../services/current-user.service';
import { IdentityProviderService } from '../../services/identity-provider.service';
import { PortalNavigationItemsService } from '../../services/portal-navigation-items.service';
import { SignInService } from '../../services/sign-in.service';
import {
  AppTestingModule,
  ConfigServiceStub,
  IdentityProviderServiceStub,
  TESTING_BASE_URL,
  TESTING_PORTAL_BASE_URL,
} from '../../testing/app-testing.module';

describe('LogOutComponent', () => {
  let fixture: ComponentFixture<LogOutComponent>;
  let httpTestingController: HttpTestingController;
  let router: Router;
  let currentUserService: CurrentUserService;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [LogOutComponent, AppTestingModule],
    }).compileComponents();

    fixture = TestBed.createComponent(LogOutComponent);
    httpTestingController = TestBed.inject(HttpTestingController);
    router = TestBed.inject(Router);
    currentUserService = TestBed.inject(CurrentUserService);
  });

  afterEach(() => {
    httpTestingController.verify();
    sessionStorage.clear();
  });

  it('should not send the visitor to the provider again after logging out', async () => {
    (TestBed.inject(ConfigService) as unknown as ConfigServiceStub).configuration = {
      portalNext: { skipLoginWithSingleIdp: { enabled: true } },
      authentication: { localLogin: { enabled: false }, forceLogin: { enabled: true } },
      portal: { userCreation: { enabled: false } },
    };
    (TestBed.inject(IdentityProviderService) as unknown as IdentityProviderServiceStub).providers = [{ id: 'google', name: 'Google' }];
    jest.spyOn(router, 'navigate').mockResolvedValue(true);
    currentUserService.user.set(fakeUser());

    fixture.detectChanges();
    httpTestingController.expectOne(`${TESTING_BASE_URL}/auth/logout`).flush({});
    httpTestingController.expectOne(`${TESTING_PORTAL_BASE_URL}/portal-navigation-items?area=TOP_NAVBAR&loadChildren=false`).flush({});

    expect(await firstValueFrom(TestBed.inject(SignInService).startAutomaticRedirect('/catalog'))).toBe(false);
  });

  it('should logout', () => {
    jest.spyOn(router, 'navigate');
    currentUserService.user.set(fakeUser());
    fixture.detectChanges();

    httpTestingController.expectOne(`${TESTING_BASE_URL}/auth/logout`).flush({});
    httpTestingController.expectOne(`${TESTING_PORTAL_BASE_URL}/portal-navigation-items?area=TOP_NAVBAR&loadChildren=false`).flush({});
    expect(router.navigate).toHaveBeenCalledTimes(1);
    expect(router.navigate).toHaveBeenCalledWith(['']);
    expect(currentUserService.user()).toEqual({});
  });

  it.each([401, 404, 500])(
    'should complete logout and clear stale navigation when navbar reload fails with %p',
    fakeAsync((status: number) => {
      const navigate = jest.spyOn(router, 'navigate').mockResolvedValue(true);
      const navigation = TestBed.inject(PortalNavigationItemsService);
      navigation.topNavbarItems.set([fakePortalNavigationLink()]);
      currentUserService.user.set(fakeUser());
      fixture.detectChanges();

      httpTestingController.expectOne(`${TESTING_BASE_URL}/auth/logout`).flush({});
      httpTestingController
        .expectOne(`${TESTING_PORTAL_BASE_URL}/portal-navigation-items?area=TOP_NAVBAR&loadChildren=false`)
        .flush({}, { status, statusText: 'Navigation reload failed' });
      tick();

      expect(currentUserService.user()).toEqual({});
      expect(navigation.topNavbarItems()).toEqual([]);
      expect(navigate).toHaveBeenCalledWith(['']);
    }),
  );
});
