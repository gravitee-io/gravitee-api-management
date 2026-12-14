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
import { APP_BASE_HREF } from '@angular/common';
import { HttpClientTestingModule } from '@angular/common/http/testing';
import { Router } from '@angular/router';
import { createServiceFactory, SpectatorService } from '@ngneat/spectator/jest';
import { OAuthService } from 'angular-oauth2-oidc';
import { of } from 'rxjs';

import { AuthenticationService } from '../../../projects/portal-webclient-sdk/src/lib';

import { AuthService } from './auth.service';
import { CurrentUserService } from './current-user.service';

describe('AuthService', () => {
  let service: SpectatorService<AuthService>;
  const createService = createServiceFactory({
    service: AuthService,
    imports: [HttpClientTestingModule],
    providers: [
      { provide: AuthenticationService, useValue: { login: () => of({}) } },
      { provide: CurrentUserService, useValue: { load: () => Promise.resolve(true) } },
    ],
  });

  afterEach(() => {
    window.history.replaceState({}, '', '/');
  });

  it.each([
    ['/catalog/api/123?tag=a%2Fb&tag=c#details', '/catalog/api/123?tag=a%2Fb&tag=c#details'],
    ['https://other.example/path', '/'],
    ['//other.example/path', '/'],
    ['/\\other.example', '/'],
    ['/%2e%2e/next', '/'],
    ['/bad%ZZ', '/'],
    ['/%2fother.example', '/'],
    ['/%09/other.example', '/'],
    ['/catalog?value=bad%ZZ', '/'],
    ['/catalog#bad%GG', '/'],
    ['', '/'],
  ])('returns to a local router URL after login with %s', async (redirectUrl, expected) => {
    service = createService();
    jest.spyOn(service.service, 'getProviderId').mockReturnValue(null);
    const navigate = jest.spyOn(service.inject(Router), 'navigateByUrl').mockResolvedValue(true);
    await service.service.load();
    await service.service.login('synthetic-user', 'synthetic-password', redirectUrl);
    expect(navigate).toHaveBeenCalledWith(expected);
  });

  it.each(['/', '/classic/', '/apim-portal/', '/apim-portal/classic/'])('keeps the OIDC callback and logout under %s', base => {
    service = createService({ providers: [{ provide: APP_BASE_HREF, useValue: base }] });
    jest.spyOn(service.service, 'storeProviderId').mockImplementation(() => undefined);
    window.history.replaceState({}, '', base + 'user/logout');
    service.service.authenticate({ id: 'test', scopes: [] }, '/catalog?tag=a%2Fb#details');
    const oauth = service.inject(OAuthService);
    expect(oauth.configure).toHaveBeenCalledWith(
      expect.objectContaining({
        redirectUri: window.location.origin + base + 'user/login',
        postLogoutRedirectUri: window.location.origin + base,
      }),
    );
    expect(oauth.initCodeFlow).toHaveBeenCalledWith('/catalog?tag=a%2Fb#details');
  });
});
