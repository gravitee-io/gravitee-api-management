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
import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, provideRouter, Router } from '@angular/router';
import { OAuthService } from 'angular-oauth2-oidc';

import { Role } from '../model/role.enum';

import { authGuard, canActivateBasedOnAuth } from './auth-guard.service';
import { CurrentUserService } from './current-user.service';

describe('Classic login callback', () => {
  const user = { get: () => ({ getValue: () => ({}) }) };

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideRouter([]), { provide: OAuthService, useValue: { state: '' } }, { provide: CurrentUserService, useValue: user }],
    });
  });

  it.each([
    [encodeURIComponent('/catalog?tag=a%2Fb&tag=c#details'), '/catalog?tag=a%2Fb&tag=c#details'],
    [encodeURIComponent('//other.example'), '/'],
    ['%ZZ', '/'],
  ])('consumes OAuth state %s only during activation', async (state, expected) => {
    const login = TestBed.inject(ActivatedRoute).snapshot;
    login.data = { expectedRole: Role.GUEST };
    const oauth = TestBed.inject(OAuthService);
    const router = TestBed.inject(Router);
    oauth.state = state;
    await canActivateBasedOnAuth(login, TestBed.inject(CurrentUserService), router, oauth);
    expect(oauth.state).toBe(state);
    const result = await TestBed.runInInjectionContext(() => authGuard(login));
    expect(result.toString()).toBe(expected);
    expect(oauth.state).toBe('');
  });
});
