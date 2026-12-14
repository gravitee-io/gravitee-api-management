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
import { APP_BASE_HREF } from '@angular/common';
import { HttpTestingController } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { OAuthService } from 'angular-oauth2-oidc';
import { of } from 'rxjs';

import { AuthService } from './auth.service';
import { IdentityProviderService } from './identity-provider.service';
import { IdentityProvider } from '../entities/configuration/identity-provider';
import { AppTestingModule, IdentityProviderServiceStub, OAuthServiceStub, TESTING_BASE_URL } from '../testing/app-testing.module';

describe('AuthService', () => {
  let service: AuthService;
  let httpTestingController: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [AppTestingModule],
      providers: [{ provide: APP_BASE_HREF, useValue: '/next/' }],
    });
    service = TestBed.inject(AuthService);
    httpTestingController = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    window.history.pushState({}, '', '/');
  });

  it('should call log in endpoint', done => {
    const token = { token: 'token', token_type: 'BEARER' };
    service.login('username', 'password').subscribe(resp => {
      expect(resp).toEqual(token);
      done();
    });

    const req = httpTestingController.expectOne(`${TESTING_BASE_URL}/auth/login`);

    expect(req.request.headers.get('Authorization')).toEqual('Basic dXNlcm5hbWU6cGFzc3dvcmQ=');
    req.flush(token);
  });

  it('should always send the identity provider the same return address, whatever page sign-in started from', () => {
    const configure = jest.spyOn(TestBed.inject(OAuthService) as unknown as OAuthServiceStub, 'configure').mockReturnValue();
    jest.spyOn(service, 'storeProviderId').mockReturnValue();
    jest.spyOn(TestBed.inject(OAuthService) as unknown as OAuthServiceStub, 'initCodeFlow').mockReturnValue();
    window.history.pushState({}, '', '/catalog');

    service.authenticateSSO({ id: 'google', name: 'Google' }, '');

    expect(configure).toHaveBeenCalledWith(expect.objectContaining({ redirectUri: `${window.location.origin}/next/log-in` }));
  });

  it('should keep returning the visitor to the current page after logout', () => {
    const configure = jest.spyOn(TestBed.inject(OAuthService) as unknown as OAuthServiceStub, 'configure').mockReturnValue();
    jest.spyOn(service, 'storeProviderId').mockReturnValue();
    jest.spyOn(TestBed.inject(OAuthService) as unknown as OAuthServiceStub, 'initCodeFlow').mockReturnValue();
    window.history.pushState({}, '', '/catalog');

    service.authenticateSSO({ id: 'google', name: 'Google' }, '');

    expect(configure).toHaveBeenCalledWith(expect.objectContaining({ postLogoutRedirectUri: `${window.location.origin}/catalog` }));
  });

  it('should redirect for SSO', () => {
    const idp = { id: 'google', name: 'Google' };
    const redirectUrl = '/catalog?tag=a%2Fb#details';

    const storeProviderId = jest.spyOn(service, 'storeProviderId').mockReturnValue();
    const initCodeFlow = jest.spyOn(TestBed.inject(OAuthService) as unknown as OAuthServiceStub, 'initCodeFlow').mockReturnValue();

    service.authenticateSSO(idp, redirectUrl);

    expect(initCodeFlow).toHaveBeenCalledWith(redirectUrl);
    expect(storeProviderId).toHaveBeenCalled();
  });

  it('should call /auth/logout and, when providerId exists, call oauthService.logOut and removeProviderId', () => {
    jest.spyOn(service, 'getProviderId').mockReturnValue('google');
    const logOutSpy = jest.spyOn(TestBed.inject(OAuthService) as unknown as OAuthServiceStub, 'logOut').mockReturnValue();
    const removeProviderIdSpy = jest.spyOn(service, 'removeProviderId');

    service.logout().subscribe();

    const req = httpTestingController.expectOne(`${TESTING_BASE_URL}/auth/logout`);
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual({});
    req.flush({});

    expect(logOutSpy).toHaveBeenCalled();
    expect(removeProviderIdSpy).toHaveBeenCalled();
  });

  it('should NOT call logOut nor removeProviderId when providerId is missing', () => {
    jest.spyOn(service, 'getProviderId').mockReturnValue(null);
    const logOutSpy = jest.spyOn(TestBed.inject(OAuthService) as unknown as OAuthServiceStub, 'logOut').mockReturnValue();
    const removeProviderIdSpy = jest.spyOn(service, 'removeProviderId');

    service.logout().subscribe();

    const req = httpTestingController.expectOne(`${TESTING_BASE_URL}/auth/logout`);
    req.flush({});

    expect(logOutSpy).not.toHaveBeenCalled();
    expect(removeProviderIdSpy).not.toHaveBeenCalled();
  });

  it('should not start SSO when the visitor comes back from the provider', done => {
    const idp = { id: 'google', name: 'Google' } as IdentityProvider;
    jest.spyOn(service, 'getProviderId').mockReturnValue(idp.id!);
    jest
      .spyOn(TestBed.inject(IdentityProviderService) as unknown as IdentityProviderServiceStub, 'getPortalIdentityProvider')
      .mockReturnValue(of(idp));
    jest.spyOn(TestBed.inject(OAuthService) as unknown as OAuthServiceStub, 'tryLoginCodeFlow').mockResolvedValue();
    const initCodeFlow = jest.spyOn(TestBed.inject(OAuthService) as unknown as OAuthServiceStub, 'initCodeFlow').mockReturnValue();

    service.load().subscribe(() => {
      expect(initCodeFlow).not.toHaveBeenCalled();
      done();
    });
  });

  it('should not start SSO on logout', () => {
    jest.spyOn(service, 'getProviderId').mockReturnValue('google');
    jest.spyOn(TestBed.inject(OAuthService) as unknown as OAuthServiceStub, 'logOut').mockReturnValue();
    const initCodeFlow = jest.spyOn(TestBed.inject(OAuthService) as unknown as OAuthServiceStub, 'initCodeFlow').mockReturnValue();

    service.logout().subscribe();
    httpTestingController.expectOne(`${TESTING_BASE_URL}/auth/logout`).flush({});

    expect(initCodeFlow).not.toHaveBeenCalled();
  });

  it('should retrieve token on load from SSO provider', done => {
    const idp = { id: 'google', name: 'Google' } as IdentityProvider;

    const getProviderId = jest.spyOn(service, 'getProviderId').mockReturnValue(idp.id!);
    const getPortalIdentityProvider = jest
      .spyOn(TestBed.inject(IdentityProviderService) as unknown as IdentityProviderServiceStub, 'getPortalIdentityProvider')
      .mockReturnValue(of(idp));
    const tryLoginCodeFlow = jest
      .spyOn(TestBed.inject(OAuthService) as unknown as OAuthServiceStub, 'tryLoginCodeFlow')
      .mockResolvedValue();

    service.load().subscribe(() => {
      expect(getProviderId).toHaveBeenCalled();
      expect(getPortalIdentityProvider).toHaveBeenCalledWith(idp.id);
      expect(tryLoginCodeFlow).toHaveBeenCalled();
      done();
    });
  });
});

describe('OIDC return addresses', () => {
  afterEach(() => window.history.replaceState({}, '', '/'));

  it.each(['/', '/next/', '/apim-portal/', '/apim-portal/next/'])('keeps login and logout under %s', base => {
    TestBed.configureTestingModule({
      imports: [AppTestingModule],
      providers: [{ provide: APP_BASE_HREF, useValue: base }],
    });
    const service = TestBed.inject(AuthService);
    const oauth = TestBed.inject(OAuthService) as unknown as OAuthServiceStub;
    const configure = jest.spyOn(oauth, 'configure').mockReturnValue();
    const start = jest.spyOn(oauth, 'initCodeFlow').mockReturnValue();
    jest.spyOn(service, 'storeProviderId').mockReturnValue();
    window.history.replaceState({}, '', base + 'log-out');
    service.authenticateSSO({ id: 'test', name: 'Test' }, '//other.example/path');
    expect(configure).toHaveBeenCalledWith(
      expect.objectContaining({
        redirectUri: window.location.origin + base + 'log-in',
        postLogoutRedirectUri: window.location.origin + base,
      }),
    );
    expect(start).toHaveBeenCalledWith('/');
  });
});
