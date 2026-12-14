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
import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, CanActivateFn, Router } from '@angular/router';
import { OAuthService } from 'angular-oauth2-oidc';
import { firstValueFrom, Observable } from 'rxjs';

import { authGuard } from './auth.guard';
import { fakeUser } from '../entities/user/user.fixtures';
import { AuthService } from '../services/auth.service';
import { ConfigService } from '../services/config.service';
import { CurrentUserService } from '../services/current-user.service';
import { IdentityProviderService } from '../services/identity-provider.service';
import { SignInService } from '../services/sign-in.service';
import { AppTestingModule, ConfigServiceStub, IdentityProviderServiceStub } from '../testing/app-testing.module';

describe('authGuard', () => {
  let currentUserService: CurrentUserService;
  let oauthService: OAuthService;
  let activatedRoute: ActivatedRoute;
  let configService: ConfigService;
  let router: Router;
  const executeGuard: CanActivateFn = (...guardParameters) => TestBed.runInInjectionContext(() => authGuard(...guardParameters));

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [AppTestingModule],
    });
    currentUserService = TestBed.inject(CurrentUserService);
    oauthService = TestBed.inject(OAuthService);
    activatedRoute = TestBed.inject(ActivatedRoute);
    configService = TestBed.inject(ConfigService);
    router = TestBed.inject(Router);
  });

  it('should allow authenticated user', () => {
    const parseUrl = jest.spyOn(router, 'parseUrl');
    const createUrlTree = jest.spyOn(router, 'createUrlTree');
    currentUserService.user.set(fakeUser());

    expect(executeGuard(activatedRoute.snapshot, { url: '', root: activatedRoute.snapshot })).toBeTruthy();
    expect(parseUrl).not.toHaveBeenCalled();
    expect(createUrlTree).not.toHaveBeenCalled();
  });

  it('should redirect authenticated user coming from SSO', () => {
    const parseUrl = jest.spyOn(router, 'parseUrl');
    const createUrlTree = jest.spyOn(router, 'createUrlTree');
    currentUserService.user.set(fakeUser());
    oauthService.state = encodeURIComponent('/redirectPath');

    expect(executeGuard(activatedRoute.snapshot, { url: '', root: activatedRoute.snapshot })).toBeTruthy();
    expect(oauthService.state).toEqual('');
    expect(parseUrl).toHaveBeenCalledWith('/redirectPath');
    expect(createUrlTree).not.toHaveBeenCalled();
  });

  it.each([
    [encodeURIComponent('/catalog?tag=a%2Fb&tag=c#details'), '/catalog?tag=a%2Fb&tag=c#details'],
    [encodeURIComponent('//other.example'), '/'],
    ['%ZZ', '/'],
  ])('consumes OAuth state %s once and only follows local routes', (state, expected) => {
    currentUserService.user.set(fakeUser());
    oauthService.state = state;
    const snapshot = { url: '/', root: activatedRoute.snapshot };
    expect(executeGuard(activatedRoute.snapshot, snapshot)?.toString()).toBe(expected);
    expect(oauthService.state).toBe('');
    expect(executeGuard(activatedRoute.snapshot, snapshot)).toBe(true);
  });

  it('should redirect unauthenticated user to login', async () => {
    const parseUrl = jest.spyOn(router, 'parseUrl');
    const createUrlTree = jest.spyOn(router, 'createUrlTree');
    configService.configuration.authentication!.forceLogin!.enabled = true;
    const url = '/catalog/api/123?tag=a%2Fb&tag=c#details';

    await firstValueFrom(executeGuard(activatedRoute.snapshot, { url, root: activatedRoute.snapshot }) as Observable<unknown>);

    expect(parseUrl).not.toHaveBeenCalled();
    expect(createUrlTree).toHaveBeenCalledWith(['/log-in'], { queryParams: { redirectUrl: url } });
  });

  describe('when the portal forces authentication and the shortcut applies', () => {
    const GOOGLE = { id: 'google', name: 'Google' };

    beforeEach(() => {
      const config = TestBed.inject(ConfigService) as unknown as ConfigServiceStub;
      config.configuration = {
        portalNext: { skipLoginWithSingleIdp: { enabled: true } },
        authentication: { localLogin: { enabled: false }, forceLogin: { enabled: true } },
        portal: { userCreation: { enabled: false } },
      };
      (TestBed.inject(IdentityProviderService) as unknown as IdentityProviderServiceStub).providers = [GOOGLE];
    });

    afterEach(() => sessionStorage.clear());

    it('should send the visitor straight to the only provider and leave the navigation unanswered', () => {
      const authenticateSSO = jest.spyOn(TestBed.inject(AuthService), 'authenticateSSO').mockReturnValue();
      const createUrlTree = jest.spyOn(router, 'createUrlTree');
      const answers: unknown[] = [];

      (executeGuard(activatedRoute.snapshot, { url: '/test', root: activatedRoute.snapshot }) as Observable<unknown>).subscribe(answer =>
        answers.push(answer),
      );

      expect(authenticateSSO).toHaveBeenCalledWith(GOOGLE, '/test');
      expect(answers).toEqual([]);
      expect(createUrlTree).not.toHaveBeenCalled();
    });

    it('should open the login page once an automatic sign-in has already been attempted', async () => {
      TestBed.inject(SignInService).blockAutomaticRedirect();
      const authenticateSSO = jest.spyOn(TestBed.inject(AuthService), 'authenticateSSO').mockReturnValue();
      const createUrlTree = jest.spyOn(router, 'createUrlTree');

      await firstValueFrom(executeGuard(activatedRoute.snapshot, { url: '/test', root: activatedRoute.snapshot }) as Observable<unknown>);

      expect(authenticateSSO).not.toHaveBeenCalled();
      expect(createUrlTree).toHaveBeenCalledWith(['/log-in'], { queryParams: { redirectUrl: '/test' } });
    });

    it('should allow an automatic sign-in again once the visitor is authenticated', () => {
      TestBed.inject(SignInService).blockAutomaticRedirect();
      currentUserService.user.set(fakeUser());
      executeGuard(activatedRoute.snapshot, { url: '/test', root: activatedRoute.snapshot });
      currentUserService.clear();
      const authenticateSSO = jest.spyOn(TestBed.inject(AuthService), 'authenticateSSO').mockReturnValue();

      (executeGuard(activatedRoute.snapshot, { url: '/test', root: activatedRoute.snapshot }) as Observable<unknown>).subscribe();

      expect(authenticateSSO).toHaveBeenCalledWith(GOOGLE, '/test');
    });

    it('should not start a sign-in when the visitor opens the login page directly', () => {
      const authenticateSSO = jest.spyOn(TestBed.inject(AuthService), 'authenticateSSO').mockReturnValue();

      expect(executeGuard(activatedRoute.snapshot, { url: '/log-in', root: activatedRoute.snapshot })).toBe(true);
      expect(authenticateSSO).not.toHaveBeenCalled();
    });

    it('should not start a sign-in when the portal does not force authentication', () => {
      configService.configuration.authentication!.forceLogin!.enabled = false;
      const authenticateSSO = jest.spyOn(TestBed.inject(AuthService), 'authenticateSSO').mockReturnValue();

      expect(executeGuard(activatedRoute.snapshot, { url: '/test', root: activatedRoute.snapshot })).toBe(true);
      expect(authenticateSSO).not.toHaveBeenCalled();
    });
  });

  it('should allow unauthenticated user, anonymous routes', () => {
    const parseUrl = jest.spyOn(router, 'parseUrl');
    const createUrlTree = jest.spyOn(router, 'createUrlTree');
    configService.configuration.authentication!.forceLogin!.enabled = true;

    expect(executeGuard(activatedRoute.snapshot, { url: '/log-in', root: activatedRoute.snapshot })).toBeTruthy();
    expect(executeGuard(activatedRoute.snapshot, { url: '/sign-up', root: activatedRoute.snapshot })).toBeTruthy();
    expect(executeGuard(activatedRoute.snapshot, { url: '/log-in/reset-password', root: activatedRoute.snapshot })).toBeTruthy();

    expect(parseUrl).not.toHaveBeenCalled();
    expect(createUrlTree).not.toHaveBeenCalled();
  });

  it('should allow unauthenticated user, login not forced', () => {
    const parseUrl = jest.spyOn(router, 'parseUrl');
    const createUrlTree = jest.spyOn(router, 'createUrlTree');
    configService.configuration.authentication!.forceLogin!.enabled = false;

    expect(executeGuard(activatedRoute.snapshot, { url: '/test', root: activatedRoute.snapshot })).toBeTruthy();

    expect(parseUrl).not.toHaveBeenCalled();
    expect(createUrlTree).not.toHaveBeenCalled();
  });
});
